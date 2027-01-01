package com.omnitrack.app.data.backup

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omnitrack.app.data.cache.CoverCache
import com.omnitrack.app.data.db.OmniTrackDatabase
import com.omnitrack.app.data.db.entity.AudiobookBookmarkEntity
import com.omnitrack.app.data.db.entity.BookEntryEntity
import com.omnitrack.app.data.db.entity.BookQuoteEntity
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.ComicIssueEntity
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.GameEntryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.db.entity.ReaderPendingPositionEntity
import com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity
import com.omnitrack.app.data.db.entity.ReaderSessionEntity
import com.omnitrack.app.data.db.entity.SeasonMetaEntity
import com.omnitrack.app.data.db.entity.SyncQueueEntity
import com.omnitrack.app.data.db.entity.VnRouteEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OmniBackupRestoreIntegrationTest {

    private lateinit var context: Context
    private lateinit var db: OmniTrackDatabase
    private lateinit var coverCache: CoverCache

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = false
        encodeDefaults = true
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, OmniTrackDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        coverCache = CoverCache(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun buildBackupZip(
        dumpJson: String,
        mediaCountOverride: Int? = null,
        categoryCountOverride: Int? = null,
        checksumOverride: String? = null,
        includeManifest: Boolean = true,
        includeDbDump: Boolean = true
    ): ByteArray {
        val dumpBytes = dumpJson.toByteArray(StandardCharsets.UTF_8)
        val parsed = runCatching { json.decodeFromString<OmniDatabaseDump>(dumpJson) }.getOrNull()
        val manifest = OmniBackupManifest(
            version = 2,
            appVersion = "1.0.2-test",
            versionCode = 602,
            device = "Robolectric",
            mediaCount = mediaCountOverride ?: parsed?.mediaItems?.size ?: 0,
            categoryCount = categoryCountOverride ?: parsed?.categories?.size ?: 0,
            libraryGroupCount = parsed?.libraryGroups?.size ?: 0,
            databaseChecksumSha256 = checksumOverride ?: sha256(dumpBytes),
            includedModules = BackupModuleOptions(
                includeLibrary = true,
                includeSubEntries = true,
                includeSettings = false,
                includeCredentials = false,
                includeCustomArtwork = false,
                includeCachedCovers = false
            )
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            if (includeManifest) {
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(json.encodeToString(manifest).toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
            if (includeDbDump) {
                zos.putNextEntry(ZipEntry("database_dump.json"))
                zos.write(dumpBytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun sampleFullDump(): OmniDatabaseDump = OmniDatabaseDump(
        categories = listOf(
            CategoryEntity(id = 1L, name = "Favorites", orderIndex = 0),
            CategoryEntity(id = 2L, name = "Reading", orderIndex = 1)
        ),
        libraryGroups = listOf(
            LibraryGroupEntity(id = 10L, name = "Cosmere", parentGroupId = null),
            LibraryGroupEntity(id = 11L, name = "Stormlight", parentGroupId = 10L)
        ),
        mediaItems = listOf(
            MediaItemEntity(
                id = 100L,
                title = "The Way of Kings",
                coverUrl = "https://example.com/wok.jpg",
                mediaType = MediaType.BOOK,
                status = TrackingStatus.IN_PROGRESS,
                currentProgress = 50.0,
                bookAuthor = "Brandon Sanderson",
                categoryNames = "Favorites, Reading",
                hardcoverId = "hc-wok",
                lastUpdated = 5_000L
            ),
            MediaItemEntity(
                id = 101L,
                title = "Sample Anime",
                coverUrl = "https://example.com/anime.jpg",
                mediaType = MediaType.ANIME,
                status = TrackingStatus.IN_PROGRESS,
                currentProgress = 12.0,
                anilistId = 9001L,
                lastUpdated = 5_000L
            )
        ),
        libraryGroupItems = listOf(
            LibraryGroupItemEntity(mediaId = 100L, groupId = 11L, sortOrder = 0),
            // Orphan membership must be skipped cleanly without failing the transaction
            LibraryGroupItemEntity(mediaId = 9999L, groupId = 11L, sortOrder = 1)
        ),
        syncQueue = listOf(
            SyncQueueEntity(id = 1L, mediaId = 101L, trackerType = "ANILIST", action = "PROGRESS", progressValue = 12.0, timestamp = 1234L)
        ),
        episodeProgress = listOf(
            EpisodeProgressEntity(mediaId = 101L, seasonNumber = 1, episodeNumber = 12, isWatched = true)
        ),
        comicIssues = listOf(
            ComicIssueEntity(id = 1L, mediaId = 100L, issueNumber = "1", isRead = true)
        ),
        fanficChapters = listOf(
            FanficChapterEntity(id = 1L, mediaId = 100L, chapterNumber = 1, title = "Ch 1", isRead = true)
        ),
        vnRoutes = listOf(
            VnRouteEntity(id = 1L, mediaId = 100L, routeName = "True Route", routeType = "TRUE", isCompleted = true)
        ),
        gameEntries = listOf(
            GameEntryEntity(id = 1L, mediaId = 100L, entryName = "DLC 1", entryType = "DLC", isCompleted = true)
        ),
        bookEntries = listOf(
            BookEntryEntity(id = 1L, mediaId = 100L, entryName = "Part One", isCompleted = true)
        ),
        bookQuotes = listOf(
            BookQuoteEntity(id = 1L, mediaId = 100L, quoteText = "Life before death.", createdAtMs = 500L)
        ),
        seasonMeta = listOf(
            SeasonMetaEntity(mediaId = 101L, seasonNumber = 1, userRating = 9.0f)
        ),
        localEpubFiles = listOf(
            LocalEpubFileEntity(
                uri = "content://old/wok.epub",
                folderId = "old_folder",
                mediaId = 100L,
                fileName = "The_Way_of_Kings.epub",
                displayTitle = "The Way of Kings",
                seriesTitle = "Stormlight",
                readerChapterIndex = 4,
                readerBlockIndex = 12,
                readerProgressPercent = 0.25f,
                readerLastOpenedMs = 5_000L
            )
        ),
        readerBookmarks = listOf(
            ReaderBookmarkEntity(
                id = 1L,
                epubUri = "content://old/wok.epub",
                mediaId = 100L,
                chapterIndex = 4,
                blockIndex = 12,
                progressPercent = 0.25f,
                createdAtMs = 6_000L
            )
        ),
        readerHighlights = listOf(
            ReaderHighlightEntity(
                id = 1L,
                epubUri = "content://old/wok.epub",
                chapterIndex = 4,
                blockIndex = 12,
                selectedText = "Journey before destination",
                imagePath = "/data/user/0/com.omnitrack.app/files/reader_note_images/missing.png",
                createdAtMs = 6_100L
            )
        ),
        readerSessions = listOf(
            ReaderSessionEntity(
                id = 1L,
                epubUri = "content://old/wok.epub",
                dateEpochDay = 20_000L,
                durationSeconds = 900,
                wordsRead = 3000
            )
        ),
        readerPendingPositions = listOf(
            ReaderPendingPositionEntity(
                normalizedFileName = "unlinked_book",
                chapterIndex = 2,
                charOffset = 40,
                progressPercent = 0.1f,
                updatedAtMs = 7_000L
            )
        ),
        readerReplaceRules = listOf(
            ReaderReplaceRuleEntity(
                id = 1L,
                scopeKey = "GLOBAL",
                originalText = "teh",
                replacementText = "the"
            ),
            ReaderReplaceRuleEntity(
                id = 2L,
                scopeKey = "content://old/wok.epub",
                originalText = "Kaladin",
                replacementText = "Kal"
            )
        ),
        localAudiobooks = listOf(
            LocalAudiobookEntity(
                uri = "content://audio/wok.m4b",
                mediaId = 100L,
                epubUri = "content://old/wok.epub",
                fileName = "wok.m4b",
                displayTitle = "The Way of Kings Audio",
                positionMs = 120_000L,
                lastPlayedMs = 5_000L
            )
        ),
        audiobookBookmarks = listOf(
            AudiobookBookmarkEntity(
                id = 1L,
                audiobookUri = "content://audio/wok.m4b",
                mediaId = 100L,
                positionMs = 120_000L,
                note = "Bridge Four",
                createdAtMs = 6_200L
            )
        )
    )

    @Test
    fun replaceRestore_restoresAllTablesSkipsOrphansAndScrubsDeadNoteImages() = runBlocking {
        // Seed pre-existing data that REPLACE must clear.
        db.mediaDao().insertMedia(
            MediaItemEntity(id = 1L, title = "Old Entry", coverUrl = "", mediaType = MediaType.MOVIE, status = TrackingStatus.COMPLETED)
        )

        val zip = buildBackupZip(json.encodeToString(sampleFullDump()))
        val result = OmniBackupManager.restoreBackup(
            context = context,
            database = db,
            coverCache = coverCache,
            inputStream = ByteArrayInputStream(zip),
            options = BackupModuleOptions(includeLibrary = true, includeSubEntries = true, includeSettings = false, includeCredentials = false, includeCustomArtwork = false),
            restoreMode = BackupRestoreMode.REPLACE
        )

        assertTrue("Expected REPLACE success, got: ${result.errorMessage}", result.success)
        assertEquals(2, result.mediaCount)
        assertEquals(2, result.categoryCount)
        assertEquals(1, result.episodeProgressCount)
        assertEquals(1, result.comicIssueCount)

        assertEquals(2, db.mediaDao().getAllMediaOnce().size)
        assertEquals(2, db.categoryDao().getAllCategories().first().size)
        assertEquals(2, db.libraryGroupDao().getAllGroupsOnce().size)
        assertEquals(1, db.libraryGroupDao().getAllMembershipsOnce().size)
        assertEquals(1, db.syncQueueDao().getPendingTasksSnapshot().size)
        assertEquals(1, db.episodeProgressDao().getAllProgressOnce().size)
        assertEquals(1, db.comicIssueDao().getAllIssuesOnce().size)
        assertEquals(1, db.fanficChapterDao().getAllChaptersOnce().size)
        assertEquals(1, db.vnRouteDao().getAllRoutesOnce().size)
        assertEquals(1, db.gameEntryDao().getAllEntriesOnce().size)
        assertEquals(1, db.bookEntryDao().getAllEntriesOnce().size)
        assertEquals(1, db.bookQuoteDao().getAllQuotesOnce().size)
        assertEquals(1, db.seasonMetaDao().getAllOnce().size)
        assertEquals(1, db.readerBookmarkDao().getAllOnce().size)
        assertEquals(1, db.readerHighlightDao().getAllOnce().size)
        assertNull("Dead private image path must be scrubbed", db.readerHighlightDao().getAllOnce().single().imagePath)
        assertEquals(1, db.readerSessionDao().getAllOnce().size)
        assertTrue(db.readerPendingPositionDao().getAllOnce().any { it.normalizedFileName == "unlinked_book" })
        assertEquals(2, db.readerReplaceRuleDao().getAllOnce().size)
        assertEquals(1, db.localAudiobookDao().getAllOnce().size)
        assertEquals(1, db.audiobookBookmarkDao().getAllOnce().size)
        // Missing content://old/wok.epub becomes pending:// key for reader data and pending position.
        assertTrue(db.readerBookmarkDao().getAllOnce().single().epubUri.startsWith("pending://"))
        assertTrue(db.readerReplaceRuleDao().getAllOnce().any { it.scopeKey.startsWith("pending://") })
    }

    @Test
    fun mergeRestore_mergesNestedGroupsUnionsMediaAndDeduplicatesOnReimport() = runBlocking {
        // Seed local media that is newer than backup, plus an existing nested group structure.
        val localCatId = db.categoryDao().insertCategory(CategoryEntity(name = "Favorites", orderIndex = 0))
        assertTrue(localCatId > 0L)
        val localRootId = db.libraryGroupDao().insertGroup(LibraryGroupEntity(name = "Cosmere", parentGroupId = null))
        val localChildId = db.libraryGroupDao().insertGroup(LibraryGroupEntity(name = "Stormlight", parentGroupId = localRootId))
        val localAnimeId = db.mediaDao().insertMedia(
            MediaItemEntity(
                title = "Sample Anime",
                coverUrl = "https://example.com/local-anime.jpg",
                mediaType = MediaType.ANIME,
                status = TrackingStatus.IN_PROGRESS,
                currentProgress = 18.0,
                anilistId = 9001L,
                isFavorite = true,
                categoryNames = "Favorites",
                lastUpdated = 10_000L
            )
        )
        assertTrue(localChildId > 0L)

        val zip = buildBackupZip(json.encodeToString(sampleFullDump()))
        val opts = BackupModuleOptions(includeLibrary = true, includeSubEntries = true, includeSettings = false, includeCredentials = false, includeCustomArtwork = false)

        val first = OmniBackupManager.restoreBackup(context, db, coverCache, ByteArrayInputStream(zip), opts, BackupRestoreMode.MERGE)
        assertTrue("First MERGE failed: ${first.errorMessage}", first.success)

        val mergedAnime = db.mediaDao().getAllMediaOnce().single { it.anilistId == 9001L }
        assertEquals(localAnimeId, mergedAnime.id)
        assertEquals(18.0, mergedAnime.currentProgress, 0.001)
        assertTrue(mergedAnime.isFavorite)
        assertEquals(2, db.libraryGroupDao().getAllGroupsOnce().size)
        assertEquals(1, db.episodeProgressDao().getAllProgressOnce().count { it.mediaId == localAnimeId })
        assertEquals(1, db.syncQueueDao().getPendingTasksSnapshot().count { it.mediaId == localAnimeId })

        // Re-importing the exact same backup in MERGE must not duplicate groups or child rows.
        val second = OmniBackupManager.restoreBackup(context, db, coverCache, ByteArrayInputStream(zip), opts, BackupRestoreMode.MERGE)
        assertTrue("Second MERGE failed: ${second.errorMessage}", second.success)
        assertEquals(2, db.mediaDao().getAllMediaOnce().size)
        assertEquals(2, db.libraryGroupDao().getAllGroupsOnce().size)
        assertEquals(1, db.comicIssueDao().getAllIssuesOnce().size)
        assertEquals(1, db.fanficChapterDao().getAllChaptersOnce().size)
        assertEquals(1, db.vnRouteDao().getAllRoutesOnce().size)
        assertEquals(1, db.gameEntryDao().getAllEntriesOnce().size)
        assertEquals(1, db.bookEntryDao().getAllEntriesOnce().size)
        assertEquals(1, db.bookQuoteDao().getAllQuotesOnce().size)
        assertEquals(1, db.readerBookmarkDao().getAllOnce().size)
        assertEquals(1, db.readerHighlightDao().getAllOnce().size)
        assertEquals(1, db.readerSessionDao().getAllOnce().size)
        assertEquals(2, db.readerReplaceRuleDao().getAllOnce().size)
        assertEquals(1, db.audiobookBookmarkDao().getAllOnce().size)
        assertEquals(1, db.syncQueueDao().getPendingTasksSnapshot().size)
    }

    @Test
    fun replaceRestore_withoutReaderTablesPreservesExistingReaderDataAndUnlinksStaleIds() = runBlocking {
        db.localEpubDao().upsertAll(
            listOf(
                LocalEpubFileEntity(
                    uri = "content://local/keep.epub",
                    folderId = "f1",
                    mediaId = 55L,
                    fileName = "keep.epub",
                    displayTitle = "Keep Me",
                    seriesTitle = "Keep"
                )
            )
        )
        db.readerBookmarkDao().upsertAll(
            listOf(
                ReaderBookmarkEntity(
                    epubUri = "content://local/keep.epub",
                    mediaId = 55L,
                    chapterIndex = 2,
                    blockIndex = 5,
                    createdAtMs = 1_000L
                )
            )
        )
        val minimalDump = OmniDatabaseDump(
            categories = listOf(CategoryEntity(id = 1L, name = "All")),
            mediaItems = listOf(
                MediaItemEntity(id = 1L, title = "Fresh Entry", coverUrl = "", mediaType = MediaType.ANIME, status = TrackingStatus.PLAN_TO_TRACK)
            )
        )
        val zip = buildBackupZip(json.encodeToString(minimalDump))
        val res = OmniBackupManager.restoreBackup(
            context, db, coverCache, ByteArrayInputStream(zip),
            BackupModuleOptions(includeLibrary = true, includeSubEntries = true, includeSettings = false, includeCredentials = false, includeCustomArtwork = false),
            BackupRestoreMode.REPLACE
        )
        assertTrue(res.success)
        val keptEpub = db.localEpubDao().getAllOnce().single()
        assertEquals("content://local/keep.epub", keptEpub.uri)
        assertNull("Stale mediaId must be unlinked when backup omits localEpubFiles", keptEpub.mediaId)
        assertEquals(1, db.readerBookmarkDao().getAllOnce().size)
    }

    @Test
    fun subEntriesOnlyRestore_keepsLibraryIntactAndAttachesSubEntriesToMatchedEntries() = runBlocking {
        val localAnimeId = db.mediaDao().insertMedia(
            MediaItemEntity(
                title = "Local Anime",
                coverUrl = "",
                mediaType = MediaType.ANIME,
                status = TrackingStatus.IN_PROGRESS,
                anilistId = 9001L
            )
        )
        val untouchedId = db.mediaDao().insertMedia(
            MediaItemEntity(
                title = "Untouched Show",
                coverUrl = "",
                mediaType = MediaType.SHOW,
                status = TrackingStatus.COMPLETED
            )
        )
        val zip = buildBackupZip(json.encodeToString(sampleFullDump()))
        val res = OmniBackupManager.restoreBackup(
            context, db, coverCache, ByteArrayInputStream(zip),
            BackupModuleOptions(includeLibrary = false, includeSubEntries = true, includeSettings = false, includeCredentials = false, includeCustomArtwork = false),
            BackupRestoreMode.MERGE
        )
        assertTrue(res.success)
        assertEquals(2, db.mediaDao().getAllMediaOnce().size)
        assertTrue(db.mediaDao().getAllMediaOnce().any { it.id == untouchedId })
        assertTrue(db.episodeProgressDao().getAllProgressOnce().any { it.mediaId == localAnimeId && it.episodeNumber == 12 })
        assertEquals(1, db.seasonMetaDao().getAllOnce().count { it.mediaId == localAnimeId })
    }

    @Test
    fun replaceRestore_abortsWithoutWipingOnMissingManifestBadChecksumTruncatedJsonOrShortCounts() = runBlocking {
        db.mediaDao().insertMedia(
            MediaItemEntity(id = 7L, title = "Must Survive", coverUrl = "", mediaType = MediaType.BOOK, status = TrackingStatus.IN_PROGRESS)
        )
        val opts = BackupModuleOptions(includeLibrary = true, includeSubEntries = true, includeSettings = false, includeCredentials = false, includeCustomArtwork = false)
        val validJson = json.encodeToString(sampleFullDump())

        val badCases = listOf(
            "missing manifest" to buildBackupZip(validJson, includeManifest = false),
            "missing db dump" to buildBackupZip(validJson, includeDbDump = false),
            "bad checksum" to buildBackupZip(validJson, checksumOverride = "0000"),
            "blank checksum" to buildBackupZip(validJson, checksumOverride = ""),
            "truncated json" to buildBackupZip("""{"mediaItems":[{"id":1}""", mediaCountOverride = 1),
            "short media count" to buildBackupZip(validJson, mediaCountOverride = 10)
        )

        for ((label, zip) in badCases) {
            val res = OmniBackupManager.restoreBackup(context, db, coverCache, ByteArrayInputStream(zip), opts, BackupRestoreMode.REPLACE)
            assertFalse("Expected REPLACE abort for $label", res.success)
            assertNotNull("Expected error message for $label", res.errorMessage)
            val survivors = db.mediaDao().getAllMediaOnce()
            assertEquals("DB must stay intact after $label", 1, survivors.size)
            assertEquals("Must Survive", survivors.single().title)
        }
    }

    @Test
    fun mergeRestore_preservesNewerLocalAudiobookProgressAndLinksPendingRelink() = runBlocking {
        db.localAudiobookDao().upsertAll(
            listOf(
                LocalAudiobookEntity(
                    uri = "content://audio/wok.m4b",
                    fileName = "wok.m4b",
                    displayTitle = "The Way of Kings Audio",
                    positionMs = 999_000L,
                    chapterIndex = 7,
                    lastPlayedMs = 50_000L
                )
            )
        )
        val zip = buildBackupZip(json.encodeToString(sampleFullDump()))
        val opts = BackupModuleOptions(includeLibrary = true, includeSubEntries = true, includeSettings = false, includeCredentials = false, includeCustomArtwork = false)
        val res = OmniBackupManager.restoreBackup(context, db, coverCache, ByteArrayInputStream(zip), opts, BackupRestoreMode.MERGE)
        assertTrue(res.success)

        val audio = db.localAudiobookDao().getAllOnce().single { it.uri == "content://audio/wok.m4b" }
        assertEquals("Newer local playback position must win on MERGE", 999_000L, audio.positionMs)
        assertEquals(7, audio.chapterIndex)
        assertEquals(50_000L, audio.lastPlayedMs)
    }

    @Test
    fun replaceRestore_withEmptyDumpAndZeroManifestCountsSucceedsAndClearsOldData() = runBlocking {
        db.mediaDao().insertMedia(
            MediaItemEntity(id = 1L, title = "Old Entry", coverUrl = "", mediaType = MediaType.MOVIE, status = TrackingStatus.COMPLETED)
        )
        val emptyDump = OmniDatabaseDump()
        val zip = buildBackupZip(json.encodeToString(emptyDump), mediaCountOverride = 0, categoryCountOverride = 0)
        val opts = BackupModuleOptions(includeLibrary = true, includeSubEntries = true, includeSettings = false, includeCredentials = false, includeCustomArtwork = false)
        val res = OmniBackupManager.restoreBackup(context, db, coverCache, ByteArrayInputStream(zip), opts, BackupRestoreMode.REPLACE)
        assertTrue("Expected empty valid REPLACE backup to succeed, got: ${res.errorMessage}", res.success)
        assertEquals(0, db.mediaDao().getAllMediaOnce().size)
    }

    private fun buildBackupZipWithArtwork(
        dumpJson: String,
        cachedArtwork: List<Pair<String, ByteArray>>
    ): ByteArray {
        val dumpBytes = dumpJson.toByteArray(StandardCharsets.UTF_8)
        val parsed = json.decodeFromString<OmniDatabaseDump>(dumpJson)
        val manifest = OmniBackupManifest(
            version = 2,
            appVersion = "1.2.4",
            versionCode = 650,
            device = "Robolectric",
            mediaCount = parsed.mediaItems.size,
            categoryCount = parsed.categories.size,
            libraryGroupCount = parsed.libraryGroups.size,
            databaseChecksumSha256 = sha256(dumpBytes),
            cachedArtworkCount = cachedArtwork.size,
            includedModules = BackupModuleOptions(
                includeLibrary = true,
                includeSubEntries = true,
                includeSettings = false,
                includeCredentials = false,
                includeCustomArtwork = false,
                includeCachedCovers = true
            )
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(json.encodeToString(manifest).toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("database_dump.json"))
            zos.write(dumpBytes)
            zos.closeEntry()
            for ((name, bytes) in cachedArtwork) {
                zos.putNextEntry(ZipEntry("artwork/cache/$name"))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun restoreBackup_salvagesDbWhenTruncatedMidArtwork() = runBlocking {
        val fullZip = buildBackupZipWithArtwork(
            dumpJson = json.encodeToString(sampleFullDump()),
            cachedArtwork = listOf(
                "ok.jpg" to ByteArray(4096) { 0x11 },
                "cut.jpg" to kotlin.random.Random(7).nextBytes(16_384)
            )
        )
        val truncated = fullZip.copyOf(fullZip.size - 1500)
        val opts = BackupModuleOptions(
            includeLibrary = true, includeSubEntries = true, includeSettings = false,
            includeCredentials = false, includeCustomArtwork = false, includeCachedCovers = true
        )
        val res = OmniBackupManager.restoreBackup(context, db, coverCache, ByteArrayInputStream(truncated), opts, BackupRestoreMode.REPLACE)
        assertTrue("Expected salvage restore to succeed, got: ${res.errorMessage}", res.success)
        assertEquals(2, db.mediaDao().getAllMediaOnce().size)
        assertTrue("Expected at least 1 skipped cached artwork", res.skippedCorruptCachedArtworkCount >= 1)
    }

    @Test
    fun restoreBackup_abortsWithFriendlyErrorWhenTruncatedMidDatabaseDump() = runBlocking {
        db.mediaDao().insertMedia(
            MediaItemEntity(id = 9L, title = "Existing Survivor", coverUrl = "", mediaType = MediaType.BOOK, status = TrackingStatus.IN_PROGRESS)
        )
        val fullZip = buildBackupZip(json.encodeToString(sampleFullDump()))
        val truncated = fullZip.copyOf(fullZip.size / 2)
        val opts = BackupModuleOptions(includeLibrary = true, includeSubEntries = true, includeSettings = false, includeCredentials = false, includeCustomArtwork = false)
        val res = OmniBackupManager.restoreBackup(context, db, coverCache, ByteArrayInputStream(truncated), opts, BackupRestoreMode.REPLACE)
        assertFalse("Truncated database_dump.json must abort", res.success)
        assertNotNull(res.errorMessage)
        assertTrue("Error should name database_dump.json: ${res.errorMessage}", res.errorMessage!!.contains("database_dump.json"))
        assertFalse("Must not leak raw ZLIB message", res.errorMessage!!.contains("ZLIB", ignoreCase = true))
        assertEquals("Existing DB must remain untouched", 1, db.mediaDao().getAllMediaOnce().size)
        assertEquals("Existing Survivor", db.mediaDao().getAllMediaOnce().single().title)
    }

    @Test
    fun restoreBackup_skipsCrcCorruptArtworkAndRestoresRest() = runBlocking {
        val payload = kotlin.random.Random(11).nextBytes(4096)
        val zip = buildBackupZipWithArtwork(
            dumpJson = json.encodeToString(sampleFullDump()),
            cachedArtwork = listOf("bad_crc.jpg" to payload)
        )
        val marker = "artwork/cache/bad_crc.jpg".toByteArray(StandardCharsets.UTF_8)
        var pos = -1
        for (i in 0..(zip.size - marker.size)) {
            if ((marker.indices).all { zip[i + it] == marker[it] }) { pos = i + marker.size + 40; break }
        }
        assertTrue(pos in zip.indices)
        zip[pos] = (zip[pos].toInt() xor 0xFF).toByte()
        val opts = BackupModuleOptions(
            includeLibrary = true, includeSubEntries = true, includeSettings = false,
            includeCredentials = false, includeCustomArtwork = false, includeCachedCovers = true
        )
        val res = OmniBackupManager.restoreBackup(context, db, coverCache, ByteArrayInputStream(zip), opts, BackupRestoreMode.REPLACE)
        assertTrue("CRC-corrupt artwork should be skipped, got: ${res.errorMessage}", res.success)
        assertEquals(2, db.mediaDao().getAllMediaOnce().size)
        assertEquals(1, res.skippedCorruptCachedArtworkCount)
    }
}
