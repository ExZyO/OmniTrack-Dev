package com.omnitrack.app.data.reader.tts

import com.omnitrack.app.crash.CrashRedactor
import com.omnitrack.app.data.backup.OmniBackupManager
import java.io.File
import java.nio.file.Files
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Phase 5 & Phase 6 tests proving atomic Fish & Modal phone import parity, corrupt payload
 * rejection, metadata safety (never storing raw voice IDs), backup key protection, and redaction.
 */
class VmTtsImporterAndSafetyTest {

    private fun fakeOgg(tag: String): ByteArray =
        byteArrayOf(0x4F, 0x67, 0x67, 0x53) + tag.repeat(12).toByteArray(Charsets.UTF_8)

    @Test
    fun fishVmImport_writesExactCacheFileAndPinnedMetadata() {
        val cacheRoot = Files.createTempDirectory("vm_imp_fish_cache").toFile()
        val pinnedRoot = Files.createTempDirectory("vm_imp_fish_pinned").toFile()
        val tmpDir = Files.createTempDirectory("vm_imp_tmp").toFile()
        try {
            val mgr = TtsCacheManager(cacheRootDir = cacheRoot, pinnedRootDir = pinnedRoot)
            val importer = VmTtsPhoneImporter(
                cacheManager = mgr,
                tempDir = tmpDir,
                decodeFishDurationMs = { _, _, _ -> 2_450L }
            )
            val ogg = fakeOgg("chapter1")
            val key = "a".repeat(64)
            val manifest = VmTtsManifestResponse(
                jobId = "job_1",
                engine = "FISH_API",
                bookId = "media:11",
                bookTitle = "Dune",
                voiceDisplay = "7f92f8afb8ec43bf81429cc1c9199cb1", // raw hex ID must be sanitized!
                modelId = "s3-pro-free",
                settingsSummary = "OPUS 32k",
                pinCompletedAudio = true
            )
            val item = VmTtsManifestItem(
                cacheKey = key,
                audioObjectId = "aud_1",
                bytes = ogg.size.toLong(),
                sha256 = VmTtsPayloadBuilder.sha256Hex(ogg),
                chapterId = "idx:0:ch1.xhtml",
                chapterIndex = 0,
                chapterTitle = "Chapter 1",
                partIndex = 0,
                totalParts = 1,
                format = "opus",
                durationMs = 2_000L
            )

            val written = importer.importVerifiedItem(manifest, item, ogg)
            assertTrue(written > 0L)
            assertTrue(mgr.fishApiCache.isStoredInPinnedDir(key))
            val loaded = mgr.fishApiCache.get(key, "opus")
            assertNotNull(loaded)
            assertEquals(2_450L, loaded!!.durationMs)
            assertArrayEquals(ogg, loaded.audioBytes)

            val records = mgr.index.snapshotRecords()
            assertEquals(1, records.size)
            assertEquals("Dune", records.first().bookTitle)
            assertEquals("Custom Voice", records.first().voice)
            assertTrue(records.first().pinned)
        } finally {
            cacheRoot.deleteRecursively()
            pinnedRoot.deleteRecursively()
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun modalVmImport_unpacksValidatedWindowIntoModalDiskCache() {
        val cacheRoot = Files.createTempDirectory("vm_imp_modal_cache").toFile()
        val pinnedRoot = Files.createTempDirectory("vm_imp_modal_pinned").toFile()
        val tmpDir = Files.createTempDirectory("vm_imp_modal_tmp").toFile()
        try {
            val mgr = TtsCacheManager(cacheRootDir = cacheRoot, pinnedRootDir = pinnedRoot)
            val importer = VmTtsPhoneImporter(cacheManager = mgr, tempDir = tmpDir)
            val c0 = fakeOgg("sent0")
            val c1 = fakeOgg("sent1")
            val packedJson = """
                {"version":1,"chunks":[
                    {"index":0,"duration_ms":1300,"audio_b64":"${Base64.getEncoder().encodeToString(c0)}"},
                    {"index":1,"duration_ms":1700,"audio_b64":"${Base64.getEncoder().encodeToString(c1)}"}
                ]}
            """.trimIndent().toByteArray(Charsets.UTF_8)
            val key = "b".repeat(64)
            val manifest = VmTtsManifestResponse(
                jobId = "job_2",
                engine = "MODAL_FISH",
                bookId = "media:22",
                bookTitle = "Hyperion",
                voiceDisplay = "Narrator Warm",
                modelId = "s2-pro",
                settingsSummary = "32 kbps",
                pinCompletedAudio = true
            )
            val item = VmTtsManifestItem(
                cacheKey = key,
                audioObjectId = "aud_2",
                bytes = packedJson.size.toLong(),
                sha256 = VmTtsPayloadBuilder.sha256Hex(packedJson),
                chapterId = "idx:0:ch1.xhtml",
                chapterIndex = 0,
                chapterTitle = "Prologue",
                partIndex = 0,
                totalParts = 1,
                format = "modal_window",
                durationMs = 3_000L
            )

            val written = importer.importVerifiedItem(manifest, item, packedJson)
            assertTrue(written > 0L)
            assertTrue(mgr.modalCache.isStoredInPinnedDir(key))
            val loaded = mgr.modalCache.get(key, expectedChunkCount = 2)
            assertNotNull(loaded)
            assertEquals(2, loaded!!.size)
            assertEquals(1300L, loaded[0].durationMs)
            assertArrayEquals(c0, loaded[0].oggBytes)
            assertEquals(1700L, loaded[1].durationMs)
            assertArrayEquals(c1, loaded[1].oggBytes)
        } finally {
            cacheRoot.deleteRecursively()
            pinnedRoot.deleteRecursively()
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun importer_rejectsCorruptAudioAndMissingMetadataWithoutPollutingCache() {
        val cacheRoot = Files.createTempDirectory("vm_imp_bad_cache").toFile()
        val pinnedRoot = Files.createTempDirectory("vm_imp_bad_pinned").toFile()
        val tmpDir = Files.createTempDirectory("vm_imp_bad_tmp").toFile()
        try {
            val mgr = TtsCacheManager(cacheRootDir = cacheRoot, pinnedRootDir = pinnedRoot)
            val importer = VmTtsPhoneImporter(cacheManager = mgr, tempDir = tmpDir)
            val key = "c".repeat(64)
            val manifest = VmTtsManifestResponse(
                jobId = "job_bad",
                engine = "FISH_API",
                bookId = "media:9",
                bookTitle = "Valid Title",
                voiceDisplay = "Voice",
                pinCompletedAudio = true
            )
            val item = VmTtsManifestItem(cacheKey = key, audioObjectId = "aud_bad", format = "opus", durationMs = 1000L)
            try {
                importer.importVerifiedItem(manifest, item, "NOT_VALID_OGG".toByteArray())
                fail("Expected corrupt Fish audio to be rejected")
            } catch (e: VmTtsApiException) {
                assertEquals("VALIDATION_FAILED", e.code)
            }
            assertEquals(0, mgr.fishApiCache.currentEntryCount())
        } finally {
            cacheRoot.deleteRecursively()
            pinnedRoot.deleteRecursively()
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun backupSensitivityAndCrashRedaction_protectVmSecrets() {
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("vm_tts_enc_base_url"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("vm_worker_bearer_token"))
        val scrubbed = CrashRedactor.redact(
            """{"vmWorkerUrl":"https://private-vm.example","bearerToken":"otvm_secret123456"} Authorization: Bearer otvm_secret123456"""
        )
        assertFalse(scrubbed.contains("private-vm.example"))
        assertFalse(scrubbed.contains("otvm_secret123456"))
    }
}
