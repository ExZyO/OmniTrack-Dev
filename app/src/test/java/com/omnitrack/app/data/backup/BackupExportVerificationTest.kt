package com.omnitrack.app.data.backup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupExportVerificationTest {

    private val settingsOnlyOptions = BackupModuleOptions(
        includeLibrary = false,
        includeSubEntries = false,
        includeSettings = true,
        includeCredentials = false,
        includeCustomArtwork = false,
        includeCachedCovers = false
    )

    @Test
    fun verifyExportedBackupWith_succeedsForValidFreshSettingsBackup() = runBlocking {
        val now = 1_767_208_000_000L
        val result = verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = now,
            fallbackName = "fallback.omnibk",
            queryMeta = { ExportDocMeta("omnitrack_backup_2026-12-31_1906.omnibk", 167_600L) },
            inspectStream = { _, _ ->
                ExportInspectSummary(
                    valid = true,
                    hasSettings = true,
                    createdAtEpochMs = now + 200L
                )
            },
            retryDelayMs = 0L
        )
        assertNull(result.errorMessage)
        assertEquals("omnitrack_backup_2026-12-31_1906.omnibk", result.displayName)
    }

    @Test
    fun verifyExportedBackupWith_retriesOnceWhenProviderBrieflyReportsZeroSize() = runBlocking {
        var queries = 0
        val now = 1_767_208_000_000L
        val result = verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = now,
            fallbackName = null,
            queryMeta = {
                queries++
                if (queries == 1) ExportDocMeta("settings.omnibk", 0L)
                else ExportDocMeta("settings.omnibk", 164_000L)
            },
            inspectStream = { _, size ->
                assertEquals(164_000L, size)
                ExportInspectSummary(valid = true, hasSettings = true, createdAtEpochMs = now)
            },
            retryDelayMs = 0L
        )
        assertEquals(2, queries)
        assertNull(result.errorMessage)
        assertEquals("settings.omnibk", result.displayName)
    }

    @Test
    fun verifyExportedBackupWith_failsWhenStreamCannotBeReopened() = runBlocking {
        val result = verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = 1_767_208_000_000L,
            fallbackName = "missing.omnibk",
            queryMeta = { null },
            inspectStream = { _, _ -> null },
            retryDelayMs = 0L
        )
        assertNotNull(result.errorMessage)
        assertTrue(result.errorMessage!!.contains("could not be reopened"))
    }

    @Test
    fun verifyExportedBackupWith_failsWhenArchiveInvalid() = runBlocking {
        val result = verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = 1_767_208_000_000L,
            fallbackName = "corrupt.omnibk",
            queryMeta = { ExportDocMeta("corrupt.omnibk", 128L) },
            inspectStream = { _, _ ->
                ExportInspectSummary(valid = false, errorMessage = "missing manifest.json")
            },
            retryDelayMs = 0L
        )
        assertNotNull(result.errorMessage)
        assertTrue(result.errorMessage!!.contains("missing manifest.json"))
    }

    @Test
    fun verifyExportedBackupWith_failsWhenDestinationHoldsStaleBackup() = runBlocking {
        val now = 1_767_208_000_000L
        val result = verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = now,
            fallbackName = "old.omnibk",
            queryMeta = { ExportDocMeta("old.omnibk", 163_670L) },
            inspectStream = { _, _ ->
                ExportInspectSummary(
                    valid = true,
                    hasSettings = true,
                    createdAtEpochMs = now - 60_000L
                )
            },
            retryDelayMs = 0L
        )
        assertNotNull(result.errorMessage)
        assertTrue(result.errorMessage!!.contains("older backup"))
    }

    @Test
    fun verifyExportedBackupWith_failsWhenSelectedModuleMissing() = runBlocking {
        val now = 1_767_208_000_000L
        val result = verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = now,
            fallbackName = "empty_settings.omnibk",
            queryMeta = { ExportDocMeta("empty_settings.omnibk", 4_096L) },
            inspectStream = { _, _ ->
                ExportInspectSummary(
                    valid = true,
                    hasSettings = false,
                    createdAtEpochMs = now
                )
            },
            retryDelayMs = 0L
        )
        assertNotNull(result.errorMessage)
        assertTrue(result.errorMessage!!.contains("missing selected settings"))
    }

    @Test(expected = CancellationException::class)
    fun verifyExportedBackupWith_propagatesCancellationException() = runBlocking {
        verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = 1_767_208_000_000L,
            fallbackName = "cancel.omnibk",
            queryMeta = { ExportDocMeta("cancel.omnibk", 1024L) },
            inspectStream = { _, _ -> throw CancellationException("cancelled") },
            retryDelayMs = 0L
        )
        Unit
    }

    private fun buildTestZip(artworkPayloadSize: Int = 4096): ByteArray {
        val manifest = OmniBackupManifest(
            version = 2,
            appVersion = "1.2.4",
            versionCode = 650,
            device = "TestDevice",
            mediaCount = 1,
            settingsCount = 1,
            cachedArtworkCount = 1,
            includedModules = settingsOnlyOptions.copy(includeCachedCovers = true)
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(OmniBackupManager.json.encodeToString(manifest).toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("preferences.json"))
            zos.write("""{"entries":{"theme":"dark"}}""".toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("artwork/cache/cover_1.jpg"))
            zos.write(kotlin.random.Random(42).nextBytes(artworkPayloadSize))
            zos.closeEntry()
        }
        return out.toByteArray()
    }

    @Test
    fun verifyBackupArchive_failsWhenTruncatedAfterValidManifest() = runBlocking {
        val fullZip = buildTestZip(artworkPayloadSize = 16_384)
        val truncated = fullZip.copyOf(fullZip.size - 2048)
        val result = OmniBackupManager.verifyBackupArchive(
            inputStream = ByteArrayInputStream(truncated),
            sourceName = "truncated.omnibk",
            fileSizeBytes = truncated.size.toLong()
        )
        assertFalse("Truncated archive must NOT verify", result.valid)
        assertNotNull(result.errorMessage)
        assertTrue("Error should name failing entry: ${result.errorMessage}", result.errorMessage!!.contains("artwork/cache/cover_1.jpg"))
        assertFalse("Must not leak raw ZLIB message", result.errorMessage!!.contains("ZLIB", ignoreCase = true))
    }

    @Test
    fun verifyBackupArchive_succeedsForIntactArchiveAndFailsForEmptyOrNonZip() = runBlocking {
        val fullZip = buildTestZip()
        val ok = OmniBackupManager.verifyBackupArchive(ByteArrayInputStream(fullZip), "intact.omnibk", fullZip.size.toLong())
        assertTrue("Intact archive should verify: ${ok.errorMessage}", ok.valid)
        assertTrue(ok.hasSettings)
        assertEquals(3, ok.entryCount)
        val empty = OmniBackupManager.verifyBackupArchive(ByteArrayInputStream(ByteArray(0)), "empty.omnibk", 0L)
        assertFalse(empty.valid)
        assertTrue(empty.errorMessage!!.contains("empty", ignoreCase = true))
        val nonZip = OmniBackupManager.verifyBackupArchive(
            ByteArrayInputStream("not a zip file at all".toByteArray()),
            "plain.txt",
            21L
        )
        assertFalse(nonZip.valid)
        assertTrue(nonZip.errorMessage!!.contains("not a valid .omnibk", ignoreCase = true))
    }

    @Test
    fun verifyExportedBackupWith_failsOnDestinationSizeMismatch() = runBlocking {
        val now = 1_767_208_000_000L
        val result = verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = now,
            fallbackName = "short.omnibk",
            expectedSizeBytes = 200_000L,
            queryMeta = { ExportDocMeta("short.omnibk", 150_000L) },
            inspectStream = { _, _ -> ExportInspectSummary(valid = true, hasSettings = true, createdAtEpochMs = now) },
            retryDelayMs = 0L
        )
        assertNotNull(result.errorMessage)
        assertTrue(result.errorMessage!!.contains("does not match"))
    }
}
