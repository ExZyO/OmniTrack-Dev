package com.omnitrack.app.data.backup

import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OmniBackupSafetyTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = false
        encodeDefaults = true
    }

    @Test
    fun mergePreservesNewerLocalStateAndUnionsTrackerIdsAndFavorites() {
        val local = MediaItemEntity(
            id = 42L,
            title = "Sample Novel",
            coverUrl = "https://example.com/local.jpg",
            mediaType = MediaType.BOOK,
            status = TrackingStatus.IN_PROGRESS,
            currentProgress = 120.0,
            volumesProgress = 4,
            userRating = 9.0f,
            personalNotes = "Newer local note",
            isFavorite = true,
            categoryNames = "Fantasy, Favorites",
            anilistId = 1001L,
            lastUpdated = 2_000L
        )
        val olderBackup = MediaItemEntity(
            id = 9L,
            title = "Sample Novel",
            coverUrl = "https://example.com/old.jpg",
            mediaType = MediaType.BOOK,
            status = TrackingStatus.PLAN_TO_TRACK,
            currentProgress = 10.0,
            volumesProgress = 1,
            userRating = 7.0f,
            personalNotes = "Old note",
            isFavorite = false,
            categoryNames = "Fantasy, Backlog",
            malId = 5555L,
            hardcoverId = "hc-1",
            lastUpdated = 1_000L
        )

        val merged = OmniBackupManager.mergeMediaItemForRestore(
            existing = local,
            incoming = olderBackup,
            includeCustomArtwork = false,
            mappedEpubUri = null
        )

        assertEquals(42L, merged.id)
        assertEquals(TrackingStatus.IN_PROGRESS, merged.status)
        assertEquals(120.0, merged.currentProgress, 0.001)
        assertEquals(4, merged.volumesProgress)
        assertEquals(9.0f, merged.userRating)
        assertEquals("Newer local note", merged.personalNotes)
        assertTrue(merged.isFavorite)
        assertEquals(1001L, merged.anilistId)
        assertEquals(5555L, merged.malId)
        assertEquals("hc-1", merged.hardcoverId)
        assertTrue(merged.categoryNames.contains("Favorites"))
        assertTrue(merged.categoryNames.contains("Backlog"))
    }

    @Test
    fun inspectBackupDetectsPasswordForLegacyArchiveWithoutManifestFlag() = runBlocking {
        val legacyManifest = OmniBackupManifest(
            version = 2,
            appVersion = "1.0.2-b500",
            versionCode = 500,
            device = "Test",
            mediaCount = 1,
            credentialsCount = 2,
            includedModules = BackupModuleOptions(includeCredentials = true),
            credentialsRequirePassword = null
        )
        val tokens = OmniTrackerTokensDump(
            formatVersion = 2,
            encryptedPayload = "v2:dummy-encrypted-payload"
        )
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(json.encodeToString(legacyManifest).toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("database_dump.json"))
            zos.write("{}".toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("tracker_tokens.json"))
            zos.write(json.encodeToString(tokens).toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
        }

        val result = OmniBackupManager.inspectBackup(ByteArrayInputStream(baos.toByteArray()), "legacy.omnibk")
        assertTrue(result.valid)
        assertTrue(result.hasCredentials)
        assertTrue(result.credentialsRequirePassword)
    }

    @Test
    fun inspectBackupFastExitsUsingManifestPasswordFlag() = runBlocking {
        val modernManifest = OmniBackupManifest(
            version = 2,
            appVersion = "1.0.2-b559",
            versionCode = 559,
            device = "Test",
            mediaCount = 5,
            credentialsCount = 3,
            includedModules = BackupModuleOptions(includeCredentials = true),
            credentialsRequirePassword = true
        )
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(json.encodeToString(modernManifest).toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
        }

        val result = OmniBackupManager.inspectBackup(ByteArrayInputStream(baos.toByteArray()), "modern.omnibk")
        assertTrue(result.valid)
        assertTrue(result.hasCredentials)
        assertTrue(result.credentialsRequirePassword)
    }

    @Test
    fun commitStagedFilesLeavesLiveDirsUntouchedUntilCalled() {
        val root = Files.createTempDirectory("omnitrack_stage_test").toFile()
        try {
            val stageDir = File(root, "stage").apply { mkdirs() }
            val customDir = File(root, "live_custom").apply { mkdirs() }
            val epubDir = File(root, "live_epub").apply { mkdirs() }
            val audioDir = File(root, "live_audio").apply { mkdirs() }
            val noteDir = File(root, "live_notes").apply { mkdirs() }
            val cacheDir = File(root, "live_cache").apply { mkdirs() }
            val filesDir = File(root, "live_files").apply { mkdirs() }

            val stagedCustom = File(File(stageDir, "custom").apply { mkdirs() }, "1_cover.webp")
            stagedCustom.writeText("image-bytes")
            assertFalse(File(customDir, "1_cover.webp").exists())

            val (count, map) = commitStagedRestoreFilesImpl(
                stagedDir = stageDir,
                restoreMode = BackupRestoreMode.REPLACE,
                customDir = customDir,
                epubCoverDir = epubDir,
                audiobookCoverDir = audioDir,
                readerNoteImagesDir = noteDir,
                cacheDir = cacheDir,
                filesDir = filesDir
            )
            assertEquals(1, count)
            assertTrue(File(customDir, "1_cover.webp").exists())
            assertEquals(File(customDir, "1_cover.webp").absolutePath, map["1_cover.webp"]?.absolutePath)
        } finally {
            root.deleteRecursively()
        }
    }
}
