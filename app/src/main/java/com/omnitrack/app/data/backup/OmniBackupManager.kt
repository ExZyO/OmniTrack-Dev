package com.omnitrack.app.data.backup

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.room.withTransaction
import com.omnitrack.app.BuildConfig
import com.omnitrack.app.data.cache.CoverCache
import com.omnitrack.app.data.db.OmniTrackDatabase
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.data.preferences.dataStore
import com.omnitrack.app.data.sync.TrackerAccountVerifier
import com.omnitrack.app.data.sync.TrackerTokenManager
import com.omnitrack.app.util.AppLogger
import com.omnitrack.app.util.BackgroundWorkGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import com.omnitrack.app.data.db.entity.BookEntryEntity
import com.omnitrack.app.data.db.entity.BookQuoteEntity
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.ComicIssueEntity
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.GameEntryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 100% Fidelity Full-App & Modular Backup + Atomic Restore Engine (.omnibk).
 * Bundles selected modules (Room database, sub-entries, DataStore preferences,
 * tracker tokens/API keys, custom artwork, cached covers) into a portable archive.
 */
object OmniBackupManager {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = false
        encodeDefaults = true
    }

    private fun normalizeZipEntryName(rawName: String): String =
        rawName.replace('\\', '/').trimStart('/').removePrefix("./")

    /**
     * Pure one-to-one target lookup for MERGE restores. Any target ID already present in
     * [claimedTargetIds] is excluded so distinct backup entries that share a title+author
     * never collapse onto the same target entry.
     */
    internal fun findMergeTargetMedia(
        source: MediaItemEntity,
        isLocalBook: Boolean,
        mappedEpubUri: String?,
        targetMediaForLookup: List<MediaItemEntity>,
        targetByLocalUri: Map<String, MediaItemEntity>,
        claimedTargetIds: Set<Long>
    ): MediaItemEntity? {
        mappedEpubUri?.let(targetByLocalUri::get)
            ?.takeIf { it.id !in claimedTargetIds }
            ?.let { return it }

        if (isLocalBook && mappedEpubUri == null) {
            return targetMediaForLookup.firstOrNull { target ->
                target.id !in claimedTargetIds &&
                    target.localEpubUri == null &&
                    target.mediaType == source.mediaType &&
                    target.title.trim().equals(source.title.trim(), ignoreCase = true) &&
                    target.bookAuthor.orEmpty().trim().equals(source.bookAuthor.orEmpty().trim(), ignoreCase = true)
            }
        }
        if (!isLocalBook) {
            val byExternalId = targetMediaForLookup.firstOrNull { target ->
                target.id !in claimedTargetIds && target.localEpubUri == null && target.mediaType == source.mediaType && (
                    (source.anilistId != null && target.anilistId == source.anilistId) ||
                        (source.malId != null && target.malId == source.malId) ||
                        (source.traktId != null && target.traktId == source.traktId) ||
                        (source.simklId != null && target.simklId == source.simklId) ||
                        (source.tmdbId != null && target.tmdbId == source.tmdbId) ||
                        (source.imdbId != null && target.imdbId == source.imdbId) ||
                        (source.vndbId != null && target.vndbId == source.vndbId) ||
                        (source.fanficWorkId != null && target.fanficWorkId == source.fanficWorkId) ||
                        (source.fanficSourceUrl != null && target.fanficSourceUrl == source.fanficSourceUrl) ||
                        (source.openLibraryId != null && target.openLibraryId == source.openLibraryId) ||
                        (source.hardcoverId != null && target.hardcoverId == source.hardcoverId) ||
                        (source.isbn != null && target.isbn == source.isbn) ||
                        (source.steamAppId != null && target.steamAppId == source.steamAppId) ||
                        (source.igdbId != null && target.igdbId == source.igdbId) ||
                        (source.comicVineId != null && target.comicVineId == source.comicVineId) ||
                        (source.metronId != null && target.metronId == source.metronId) ||
                        (source.mangaUpdatesId != null && target.mangaUpdatesId == source.mangaUpdatesId) ||
                        (source.kitsuId != null && target.kitsuId == source.kitsuId) ||
                        (source.chimanewMangaId != null && target.chimanewMangaId == source.chimanewMangaId)
                    )
            }
            if (byExternalId != null) return byExternalId
            return targetMediaForLookup.firstOrNull { target ->
                target.id !in claimedTargetIds &&
                    target.localEpubUri == null &&
                    target.mediaType == source.mediaType &&
                    target.title.trim().equals(source.title.trim(), ignoreCase = true)
            }
        }
        return null
    }

    /**
     * Reconciles pre-existing `local_epub_files` rows on MERGE: for any restored target media entry
     * that had mapped EPUBs in the backup, unpinned / non-manually-sorted extra rows previously
     * attached to that target (whose URI is absent from the backup entry's restored URIs) are
     * detached (`mediaId = null`) instead of unioning stale wrong volumes back in.
     */
    internal fun findEpubRowsToDetachOnMerge(
        existingTargetEpubs: List<LocalEpubFileEntity>,
        restoredMappedUrisByTargetMediaId: Map<Long, Set<String>>,
        allRestoredMappedUris: Set<String>
    ): List<LocalEpubFileEntity> {
        if (restoredMappedUrisByTargetMediaId.isEmpty()) return emptyList()
        return existingTargetEpubs.mapNotNull { row ->
            val ownerId = row.mediaId ?: return@mapNotNull null
            val expectedUris = restoredMappedUrisByTargetMediaId[ownerId] ?: return@mapNotNull null
            if (expectedUris.isEmpty()) return@mapNotNull null
            if (row.uri in expectedUris || row.uri in allRestoredMappedUris) return@mapNotNull null
            if (row.isPinned || row.manualSortOrder != null) return@mapNotNull null
            row.copy(mediaId = null)
        }
    }

    private fun isSensitiveCredentialKey(key: String): Boolean {
        val k = key.lowercase(Locale.US)
        return k.startsWith("token_") ||
            k.startsWith("pkce_") ||
            k.startsWith("fanfic_cookie_") ||
            k.contains("tmdb_pending") ||
            k.contains("api_key") ||
            k.contains("client_secret") ||
            k.contains("client_id") ||
            k.endsWith("_password") ||
            k.contains("_password") ||
            k.endsWith("_username") ||
            k.contains("_username") ||
            k.endsWith("_token")
    }

    suspend fun createBackup(
        context: Context,
        database: OmniTrackDatabase,
        coverCache: CoverCache,
        outputStream: OutputStream? = null,
        options: BackupModuleOptions = BackupModuleOptions(),
        credentialsPassword: String? = null,
        onProgress: ((label: String, progress: Float?) -> Unit)? = null
    ): BackupResult = withContext(Dispatchers.IO) {
        var tempDumpFile: File? = null
        val backupStartMs = System.currentTimeMillis()
        BackgroundWorkGate.isBackupActive = true
        try {
            val timestamp = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(Date())
            val backupsDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "backups")
            if (outputStream == null && !backupsDir.exists()) backupsDir.mkdirs()

            val localFile = if (outputStream == null) File(backupsDir, "omnitrack_backup_$timestamp.omnibk") else null
            val targetStream = outputStream ?: FileOutputStream(localFile!!)
            AppLogger.i(
                "BackupManager",
                "createBackup start: lib=${options.includeLibrary}, sub=${options.includeSubEntries}, settings=${options.includeSettings}, creds=${options.includeCredentials}, customArt=${options.includeCustomArtwork}, cachedArt=${options.includeCachedCovers}"
            )

            val mediaItems = if (options.includeLibrary) database.mediaDao().getAllMedia().first() else emptyList()
            val categories = if (options.includeLibrary) database.categoryDao().getAllCategories().first() else emptyList()
            val syncQueue = if (options.includeLibrary) database.syncQueueDao().getPendingTasksSnapshot() else emptyList()
            val libraryGroups = if (options.includeLibrary) database.libraryGroupDao().getAllGroupsOnce() else emptyList()
            val libraryGroupItems = if (options.includeLibrary) database.libraryGroupDao().getAllMembershipsOnce() else emptyList()

            val vnRoutes = if (options.includeSubEntries) database.vnRouteDao().getAllRoutesOnce() else emptyList()
            val gameEntries = if (options.includeSubEntries) database.gameEntryDao().getAllEntriesOnce() else emptyList()
            val bookEntries = if (options.includeSubEntries) database.bookEntryDao().getAllEntriesOnce() else emptyList()
            val bookQuotes = if (options.includeSubEntries) database.bookQuoteDao().getAllQuotesOnce() else emptyList()
            val episodeProgress = if (options.includeSubEntries) database.episodeProgressDao().getAllProgressOnce() else emptyList()
            val comicIssues = if (options.includeSubEntries) database.comicIssueDao().getAllIssuesOnce() else emptyList()
            val fanficChapters = if (options.includeSubEntries) database.fanficChapterDao().getAllChaptersOnce() else emptyList()
            val seasonMeta = if (options.includeSubEntries) database.seasonMetaDao().getAllOnce() else emptyList()
            val localEpubFiles = if (options.includeLibrary || options.includeSubEntries) {
                database.localEpubDao().getAllOnce()
            } else emptyList()
            val readerReplaceRules = if (options.includeLibrary || options.includeSubEntries || options.includeSettings) {
                database.readerReplaceRuleDao().getAllOnce()
            } else emptyList()
            val readerPendingPositions = if (options.includeLibrary || options.includeSubEntries) {
                database.readerPendingPositionDao().getAllOnce()
            } else emptyList()

            val includeDbDump = options.includeLibrary || options.includeSubEntries || readerReplaceRules.isNotEmpty()
            var checksum = ""
            if (includeDbDump) {
                onProgress?.invoke("Exporting database…", 0.06f)
                val dumpFile = File(context.cacheDir, "omnitrack_backup_dump_${UUID.randomUUID()}.json")
                tempDumpFile = dumpFile
                val streamResult = FileOutputStream(dumpFile).use { fos ->
                    OmniDatabaseJsonStreamWriter(fos, json).use { writer ->
                        writer.writeArray("mediaItems", MediaItemEntity.serializer(), mediaItems)
                        writer.writeArray("categories", CategoryEntity.serializer(), categories)
                        writer.writeArray("syncQueue", SyncQueueEntity.serializer(), syncQueue)
                        writer.writeArray("vnRoutes", VnRouteEntity.serializer(), vnRoutes)
                        writer.writeArray("gameEntries", GameEntryEntity.serializer(), gameEntries)
                        writer.writeArray("bookEntries", BookEntryEntity.serializer(), bookEntries)
                        writer.writeArray("bookQuotes", BookQuoteEntity.serializer(), bookQuotes)
                        writer.writeArray("episodeProgress", EpisodeProgressEntity.serializer(), episodeProgress)
                        writer.writeArray("comicIssues", ComicIssueEntity.serializer(), comicIssues)
                        writer.writeArray("fanficChapters", FanficChapterEntity.serializer(), fanficChapters)
                        writer.writeArray("seasonMeta", SeasonMetaEntity.serializer(), seasonMeta)
                        writer.writeArray("libraryGroups", LibraryGroupEntity.serializer(), libraryGroups)
                        writer.writeArray("libraryGroupItems", LibraryGroupItemEntity.serializer(), libraryGroupItems)
                        writer.writeArray("localEpubFiles", LocalEpubFileEntity.serializer(), localEpubFiles)
                        if (options.includeLibrary || options.includeSubEntries) {
                            writer.writePagedArray(
                                fieldName = "readerBookmarks",
                                serializer = ReaderBookmarkEntity.serializer(),
                                pageSize = 500,
                                idOf = { it.id },
                                fetchPage = { afterId, limit -> database.readerBookmarkDao().getPageAfterId(afterId, limit) }
                            )
                            writer.writePagedArray(
                                fieldName = "readerHighlights",
                                serializer = ReaderHighlightEntity.serializer(),
                                pageSize = 500,
                                idOf = { it.id },
                                fetchPage = { afterId, limit -> database.readerHighlightDao().getPageAfterId(afterId, limit) }
                            )
                            writer.writePagedArray(
                                fieldName = "readerSessions",
                                serializer = ReaderSessionEntity.serializer(),
                                pageSize = 500,
                                idOf = { it.id },
                                fetchPage = { afterId, limit -> database.readerSessionDao().getPageAfterId(afterId, limit) }
                            )
                        } else {
                            writer.writeArray("readerBookmarks", ReaderBookmarkEntity.serializer(), emptyList())
                            writer.writeArray("readerHighlights", ReaderHighlightEntity.serializer(), emptyList())
                            writer.writeArray("readerSessions", ReaderSessionEntity.serializer(), emptyList())
                        }
                        writer.writeArray("readerReplaceRules", ReaderReplaceRuleEntity.serializer(), readerReplaceRules)
                        writer.writeArray("readerPendingPositions", ReaderPendingPositionEntity.serializer(), readerPendingPositions)
                        writer.finish()
                    }
                }
                checksum = streamResult.sha256Hex
                val statsSummary = streamResult.tableStats
                    .filter { it.rowCount > 0 }
                    .joinToString(" ") { it.toLogToken() }
                val dumpMs = System.currentTimeMillis() - backupStartMs
                AppLogger.i(
                    "BackupManager",
                    "dump streamed totalBytes=${streamResult.totalBytes} dumpMs=$dumpMs tables=[$statsSummary]"
                )
            }

            val prefsStartMs = System.currentTimeMillis()

            val rawPrefs = if (options.includeSettings || options.includeCredentials) {
                context.dataStore.data.first().asMap()
            } else emptyMap()

            val settingsEntries = if (options.includeSettings) {
                rawPrefs.filterKeys { !isSensitiveCredentialKey(it.name) }
            } else emptyMap()

            val prefsDumpJson = if (options.includeSettings) {
                val prefsMap = settingsEntries.mapKeys { it.key.name }.mapValues { it.value.toString() }
                val typedList = settingsEntries.map { (key, value) ->
                    when (value) {
                        is Int -> OmniPrefEntry(key = key.name, type = "INT", value = value.toString())
                        is Float -> OmniPrefEntry(key = key.name, type = "FLOAT", value = value.toString())
                        is Boolean -> OmniPrefEntry(key = key.name, type = "BOOLEAN", value = value.toString())
                        is Long -> OmniPrefEntry(key = key.name, type = "LONG", value = value.toString())
                        is Set<*> -> OmniPrefEntry(
                            key = key.name,
                            type = "STRING_SET",
                            value = "",
                            stringSet = value.map { it.toString() }
                        )
                        else -> OmniPrefEntry(key = key.name, type = "STRING", value = value.toString())
                    }
                }
                json.encodeToString(OmniPreferencesDump(entries = prefsMap, typedEntries = typedList))
            } else null

            val rawCredentials = if (options.includeCredentials) {
                rawPrefs.filterKeys { isSensitiveCredentialKey(it.name) }
                    .mapKeys { it.key.name }
                    .mapValues { (key, value) ->
                        val strVal = value.toString()
                        if (TrackerTokenManager.isEncryptedTokenKey(key)) {
                            TrackerTokenManager.decrypt(strVal) ?: ""
                        } else {
                            strVal
                        }
                    }
                    .filterValues { it.isNotEmpty() }
            } else emptyMap()

            val tokensDumpJson = if (options.includeCredentials) {
                val pw = credentialsPassword?.trim().orEmpty()
                if (pw.isEmpty()) {
                    json.encodeToString(OmniTrackerTokensDump(formatVersion = 3, encryptedTokens = rawCredentials))
                } else {
                    val plainMapJson = json.encodeToString(rawCredentials)
                    val encryptedBlob = TrackerTokenManager.encryptWithPassword(plainMapJson, pw.toCharArray())
                    json.encodeToString(OmniTrackerTokensDump(formatVersion = 2, encryptedPayload = encryptedBlob))
                }
            } else null

            val artScanStartMs = System.currentTimeMillis()
            val prefsMs = artScanStartMs - prefsStartMs
            val customFiles = if (options.includeCustomArtwork && coverCache.customCoverDir.exists()) {
                coverCache.customCoverDir.listFiles()?.filter { it.isFile }.orEmpty()
            } else emptyList()

            val epubCoverDir = File(context.filesDir, "covers/epub")
            val epubCoverFiles = if (options.includeCustomArtwork && epubCoverDir.exists()) {
                epubCoverDir.listFiles()?.filter { it.isFile && it.length() > 0L }.orEmpty()
            } else emptyList()

            val readerNoteImagesDir = File(context.filesDir, "reader_note_images")
            val readerNoteImageFiles = if ((options.includeSubEntries || options.includeCustomArtwork) && readerNoteImagesDir.exists()) {
                readerNoteImagesDir.listFiles()?.filter { it.isFile && it.length() > 0L }.orEmpty()
            } else emptyList()

            val sidecarFilesToExport = if (options.includeSettings) {
                listOf("chimanew_duplicates_cache.json", "moon_shelf_books.json")
                    .map { File(context.filesDir, it) }
                    .filter { it.exists() && it.isFile && it.length() > 0L }
            } else emptyList()

            val cachedFiles = if (options.includeCachedCovers && coverCache.cacheDir.exists()) {
                val allCacheFiles = coverCache.cacheDir.listFiles()?.filter { it.isFile }.orEmpty()
                if (mediaItems.isNotEmpty()) {
                    val activeHashes = mediaItems.flatMap { item ->
                        listOfNotNull(
                            coverCache.getCoverFile(item.coverUrl)?.name,
                            coverCache.getCoverFile(item.bannerUrl)?.name
                        )
                    }.toSet()
                    allCacheFiles.filter { it.name in activeHashes }
                } else {
                    allCacheFiles
                }
            } else emptyList()

            val subEntriesCount = vnRoutes.size + gameEntries.size + bookEntries.size + bookQuotes.size + fanficChapters.size + localEpubFiles.size
            val manifest = OmniBackupManifest(
                version = 2,
                appVersion = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                device = "${Build.MANUFACTURER} ${Build.MODEL}",
                mediaCount = mediaItems.size,
                categoryCount = categories.size,
                libraryGroupCount = libraryGroups.size,
                databaseChecksumSha256 = checksum,
                episodeProgressCount = episodeProgress.size,
                comicIssueCount = comicIssues.size,
                subEntriesCount = subEntriesCount,
                settingsCount = settingsEntries.size,
                credentialsCount = rawCredentials.size,
                customArtworkCount = customFiles.size + epubCoverFiles.size,
                cachedArtworkCount = cachedFiles.size,
                includedModules = options
            )
            val manifestJson = json.encodeToString(manifest)

            val artScanMs = System.currentTimeMillis() - artScanStartMs
            val zipStartMs = System.currentTimeMillis()
            var zipDumpMs = 0L
            var zipArtMs = 0L
            val copyBuf = ByteArray(64 * 1024)

            ZipOutputStream(BufferedOutputStream(targetStream, 64 * 1024)).use { zipOut ->
                zipOut.setLevel(Deflater.DEFAULT_COMPRESSION)

                onProgress?.invoke("Packaging backup data…", 0.22f)
                writeZipEntry(zipOut, "manifest.json", manifestJson.toByteArray(StandardCharsets.UTF_8))

                if (tempDumpFile != null && tempDumpFile.exists()) {
                    val tDumpZip = System.currentTimeMillis()
                    zipOut.putNextEntry(ZipEntry("database_dump.json"))
                    FileInputStream(tempDumpFile).buffered(64 * 1024).use { inp ->
                        while (true) {
                            val r = inp.read(copyBuf)
                            if (r <= 0) break
                            zipOut.write(copyBuf, 0, r)
                        }
                    }
                    zipOut.closeEntry()
                    zipDumpMs = System.currentTimeMillis() - tDumpZip
                }
                if (prefsDumpJson != null) {
                    writeZipEntry(zipOut, "preferences.json", prefsDumpJson.toByteArray(StandardCharsets.UTF_8))
                }
                if (tokensDumpJson != null) {
                    writeZipEntry(zipOut, "tracker_tokens.json", tokensDumpJson.toByteArray(StandardCharsets.UTF_8))
                }
                for (sidecar in sidecarFilesToExport) {
                    zipOut.putNextEntry(ZipEntry("sidecars/${sidecar.name}"))
                    FileInputStream(sidecar).use { inp ->
                        while (true) {
                            val r = inp.read(copyBuf)
                            if (r <= 0) break
                            zipOut.write(copyBuf, 0, r)
                        }
                    }
                    zipOut.closeEntry()
                }

                val tArtZip = System.currentTimeMillis()
                val totalArtFiles = customFiles.size + epubCoverFiles.size + readerNoteImageFiles.size + cachedFiles.size
                var processedArtFiles = 0
                var currentLevel = Deflater.DEFAULT_COMPRESSION

                fun writeFileEntry(entryName: String, file: File, assumeCompressed: Boolean = true) {
                    val desiredLevel = if (isAlreadyCompressedMediaFile(file, assumeCompressed)) {
                        Deflater.NO_COMPRESSION
                    } else {
                        Deflater.DEFAULT_COMPRESSION
                    }
                    if (currentLevel != desiredLevel) {
                        zipOut.setLevel(desiredLevel)
                        currentLevel = desiredLevel
                    }
                    zipOut.putNextEntry(ZipEntry(entryName))
                    FileInputStream(file).buffered(64 * 1024).use { inp ->
                        while (true) {
                            val r = inp.read(copyBuf)
                            if (r <= 0) break
                            zipOut.write(copyBuf, 0, r)
                        }
                    }
                    zipOut.closeEntry()
                    processedArtFiles++
                    if (onProgress != null && totalArtFiles > 0 &&
                        (processedArtFiles == 1 || processedArtFiles == totalArtFiles || processedArtFiles % 64 == 0)
                    ) {
                        val frac = 0.28f + 0.70f * (processedArtFiles.toFloat() / totalArtFiles.toFloat())
                        onProgress("Packaging artwork ($processedArtFiles/$totalArtFiles)…", frac)
                    }
                }

                for (coverFile in customFiles) {
                    writeFileEntry("artwork/custom/${coverFile.name}", coverFile)
                }

                for (epubCover in epubCoverFiles) {
                    writeFileEntry("artwork/epub/${epubCover.name}", epubCover)
                }

                for (noteImg in readerNoteImageFiles) {
                    writeFileEntry("reader_note_images/${noteImg.name}", noteImg)
                }

                for (cachedFile in cachedFiles) {
                    writeFileEntry("artwork/cache/${cachedFile.name}", cachedFile)
                }
                if (currentLevel != Deflater.DEFAULT_COMPRESSION) {
                    zipOut.setLevel(Deflater.DEFAULT_COMPRESSION)
                }
                zipArtMs = System.currentTimeMillis() - tArtZip
                zipOut.flush()
            }

            val totalMs = System.currentTimeMillis() - backupStartMs
            AppLogger.i(
                "BackupManager",
                "createBackup completed: items=${mediaItems.size}, cats=${categories.size}, customArt=${customFiles.size}, epubArt=${epubCoverFiles.size}, noteImgs=${readerNoteImageFiles.size}, cachedArt=${cachedFiles.size} | prefsMs=$prefsMs artScanMs=$artScanMs zipDumpMs=$zipDumpMs zipArtMs=$zipArtMs zipTotalMs=${System.currentTimeMillis() - zipStartMs} totalMs=$totalMs"
            )
            BackupResult(
                success = true,
                backupFile = localFile,
                mediaCount = mediaItems.size
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e("BackupManager", "createBackup failed: ${e.message}", e)
            BackupResult(
                success = false,
                errorMessage = e.message ?: "Failed to generate .omnibk archive"
            )
        } finally {
            BackgroundWorkGate.isBackupActive = false
            runCatching { tempDumpFile?.delete() }
        }
    }

    suspend fun inspectBackup(
        inputStream: InputStream,
        sourceName: String? = null,
        fileSizeBytes: Long? = null
    ): BackupInspectionResult = withContext(Dispatchers.IO) {
        try {
            var manifestBytes: ByteArray? = null
            var hasDbEntry = false
            var prefsBytes: ByteArray? = null
            var tokensBytes: ByteArray? = null
            var customCount = 0
            var cachedCount = 0
            var entryCount = 0
            var isApk = false
            val sampleEntries = mutableListOf<String>()
            var fastManifestExit = false

            ZipInputStream(BufferedInputStream(inputStream)).use { zipIn ->
                var entry: ZipEntry? = zipIn.nextEntry
                while (entry != null) {
                    entryCount++
                    val name = normalizeZipEntryName(entry.name)
                    if (sampleEntries.size < 8) {
                        sampleEntries.add(name)
                    }
                    if (name == "AndroidManifest.xml" || name == "classes.dex") {
                        isApk = true
                    }
                    when {
                        name == "manifest.json" || (manifestBytes == null && name.endsWith("/manifest.json")) -> {
                            manifestBytes = zipIn.readBytes()
                            zipIn.closeEntry()
                            // `createBackup` writes manifest.json first — exit immediately so huge
                            // `database_dump.json` entries are never decompressed during inspection.
                            fastManifestExit = true
                            break
                        }
                        name == "database_dump.json" || name.endsWith("/database_dump.json") ->
                            hasDbEntry = true
                        name == "preferences.json" || (prefsBytes == null && name.endsWith("/preferences.json")) ->
                            prefsBytes = zipIn.readBytes()
                        name == "tracker_tokens.json" || (tokensBytes == null && name.endsWith("/tracker_tokens.json")) ->
                            tokensBytes = zipIn.readBytes()
                        (name.startsWith("artwork/custom/") || name.startsWith("artwork/epub/")) && !entry.isDirectory -> customCount++
                        name.startsWith("artwork/cache/") && !entry.isDirectory -> cachedCount++
                    }
                    zipIn.closeEntry()
                    entry = zipIn.nextEntry
                }
            }

            if (manifestBytes == null) {
                AppLogger.w(
                    "BackupManager",
                    "inspectBackup missing manifest.json: file=$sourceName size=$fileSizeBytes entries=$entryCount isApk=$isApk sample=$sampleEntries"
                )
                val errorMsg = when {
                    isApk -> "Selected file '${sourceName ?: "archive"}' is an Android APK, not an .omnibk backup. Pick an omnitrack_backup_*.omnibk file."
                    entryCount == 0 -> "Selected file '${sourceName ?: "archive"}'${fileSizeBytes?.let { " ($it bytes)" }.orEmpty()} is empty or not a valid .omnibk ZIP archive."
                    else -> "Invalid .omnibk archive ('${sourceName ?: "archive"}'): missing manifest.json ($entryCount entries found)"
                }
                return@withContext BackupInspectionResult(
                    valid = false,
                    errorMessage = errorMsg
                )
            }

            val manifest = json.decodeFromString<OmniBackupManifest>(String(manifestBytes!!, StandardCharsets.UTF_8))
            val prefsDump = if (prefsBytes != null) {
                runCatching {
                    json.decodeFromString<OmniPreferencesDump>(String(prefsBytes!!, StandardCharsets.UTF_8))
                }.getOrNull()
            } else null

            val tokensDump = if (tokensBytes != null) {
                runCatching {
                    json.decodeFromString<OmniTrackerTokensDump>(String(tokensBytes!!, StandardCharsets.UTF_8))
                }.getOrNull()
            } else null

            val inc = manifest.includedModules
            val mediaCount = manifest.mediaCount
            val categoryCount = manifest.categoryCount
            val libraryGroupCount = manifest.libraryGroupCount
            val episodeCount = manifest.episodeProgressCount
            val comicCount = manifest.comicIssueCount
            val subCount = manifest.subEntriesCount
            val hasDatabase = hasDbEntry ||
                (inc?.let { it.includeLibrary || it.includeSubEntries } == true) ||
                mediaCount > 0 || categoryCount > 0 || episodeCount > 0 || comicCount > 0 || subCount > 0
            val hasSettings = prefsBytes != null ||
                (fastManifestExit && (inc?.includeSettings == true || manifest.settingsCount > 0))
            val hasCredentials = tokensBytes != null ||
                (fastManifestExit && (inc?.includeCredentials == true || manifest.credentialsCount > 0))

            val nonSensitivePrefCount = prefsDump?.let { p ->
                val fromTyped = p.typedEntries.count { !isSensitiveCredentialKey(it.key) }
                if (fromTyped > 0) fromTyped else p.entries.keys.count { !isSensitiveCredentialKey(it) }
            } ?: manifest.settingsCount

            val legacyCredCount = prefsDump?.let { p ->
                val fromTyped = p.typedEntries.count { isSensitiveCredentialKey(it.key) }
                if (fromTyped > 0) fromTyped else p.entries.keys.count { isSensitiveCredentialKey(it) }
            } ?: 0
            val requiresPw = tokensDump?.formatVersion == 2 && !tokensDump.encryptedPayload.isNullOrBlank()
            val totalCredCount = (tokensDump?.encryptedTokens?.size ?: 0) + legacyCredCount

            val resolvedCustomCount = if (fastManifestExit) manifest.customArtworkCount else maxOf(customCount, manifest.customArtworkCount)
            val resolvedCachedCount = if (fastManifestExit) manifest.cachedArtworkCount else maxOf(cachedCount, manifest.cachedArtworkCount)

            AppLogger.i(
                "BackupManager",
                "inspectBackup valid: file=$sourceName v=${manifest.version} app=${manifest.appVersion} items=$mediaCount fastExit=$fastManifestExit"
            )

            BackupInspectionResult(
                valid = true,
                manifestVersion = manifest.version,
                appVersion = manifest.appVersion,
                device = manifest.device,
                createdAt = manifest.createdAt,
                mediaCount = mediaCount,
                categoryCount = categoryCount,
                libraryGroupCount = libraryGroupCount,
                episodeProgressCount = episodeCount,
                comicIssueCount = comicCount,
                subEntriesCount = subCount,
                hasDatabase = hasDatabase,
                hasSettings = hasSettings,
                settingsCount = nonSensitivePrefCount,
                hasCredentials = hasCredentials,
                credentialsCount = if (requiresPw) manifest.credentialsCount.coerceAtLeast(1) else maxOf(totalCredCount, manifest.credentialsCount),
                credentialsRequirePassword = requiresPw,
                customArtworkCount = resolvedCustomCount,
                cachedArtworkCount = resolvedCachedCount
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e("BackupManager", "inspectBackup failed for file=$sourceName: ${e.message}", e)
            BackupInspectionResult(
                valid = false,
                errorMessage = e.message ?: "Unable to read .omnibk archive"
            )
        }
    }

    suspend fun restoreBackup(
        context: Context,
        database: OmniTrackDatabase,
        coverCache: CoverCache,
        inputStream: InputStream,
        options: BackupModuleOptions = BackupModuleOptions(),
        restoreMode: BackupRestoreMode = BackupRestoreMode.MERGE,
        credentialsPassword: String? = null,
        onProgress: ((label: String, progress: Float?) -> Unit)? = null
    ): RestoreResult = withContext(Dispatchers.IO) {
        var tempRestoreDbFile: File? = null
        var restoreDbSha256: String? = null
        BackgroundWorkGate.isBackupActive = true
        try {
            onProgress?.invoke("Reading backup archive…", 0.08f)
            AppLogger.i(
                "BackupManager",
                "restoreBackup start: mode=$restoreMode lib=${options.includeLibrary}, sub=${options.includeSubEntries}, settings=${options.includeSettings}, creds=${options.includeCredentials}, customArt=${options.includeCustomArtwork}, cachedArt=${options.includeCachedCovers}"
            )
            var manifestBytes: ByteArray? = null
            var prefsBytes: ByteArray? = null
            var tokensBytes: ByteArray? = null
            var restoredArtworkCount = 0
            val restoredCustomArtworkByArchiveName = HashMap<String, File>()
            val customDir = coverCache.customCoverDir
            val epubCoverDir = File(context.filesDir, "covers/epub")
            val readerNoteImagesDir = File(context.filesDir, "reader_note_images")
            val cacheDir = coverCache.cacheDir
            if (options.includeCustomArtwork) {
                if (!customDir.exists()) customDir.mkdirs()
                if (!epubCoverDir.exists()) epubCoverDir.mkdirs()
            }
            if (options.includeSubEntries || options.includeCustomArtwork) {
                if (!readerNoteImagesDir.exists()) readerNoteImagesDir.mkdirs()
            }
            if (options.includeCachedCovers && !cacheDir.exists()) {
                cacheDir.mkdirs()
            }

            ZipInputStream(BufferedInputStream(inputStream)).use { zipIn ->
                val copyBuf = ByteArray(16384)
                fun writeStreamToFile(target: File) {
                    FileOutputStream(target).use { fos ->
                        while (true) {
                            val r = zipIn.read(copyBuf)
                            if (r <= 0) break
                            fos.write(copyBuf, 0, r)
                        }
                    }
                }
                var entry: ZipEntry? = zipIn.nextEntry
                while (entry != null) {
                    val name = normalizeZipEntryName(entry.name)
                    when {
                        name == "manifest.json" || (manifestBytes == null && name.endsWith("/manifest.json")) ->
                            manifestBytes = zipIn.readBytes()
                        name == "database_dump.json" || (tempRestoreDbFile == null && name.endsWith("/database_dump.json")) ->
                            if (options.includeLibrary || options.includeSubEntries) {
                                val dbFile = File(context.cacheDir, "omnitrack_restore_dump_${UUID.randomUUID()}.json")
                                tempRestoreDbFile = dbFile
                                val digest = MessageDigest.getInstance("SHA-256")
                                DigestOutputStream(BufferedOutputStream(FileOutputStream(dbFile), 32 * 1024), digest).use { dos ->
                                    while (true) {
                                        val r = zipIn.read(copyBuf)
                                        if (r <= 0) break
                                        dos.write(copyBuf, 0, r)
                                    }
                                    dos.flush()
                                }
                                restoreDbSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                            }
                        name == "preferences.json" || (prefsBytes == null && name.endsWith("/preferences.json")) ->
                            if (options.includeSettings || options.includeCredentials) {
                                prefsBytes = zipIn.readBytes()
                            }
                        name == "tracker_tokens.json" || (tokensBytes == null && name.endsWith("/tracker_tokens.json")) ->
                            if (options.includeCredentials) {
                                tokensBytes = zipIn.readBytes()
                            }
                        name.contains("artwork/custom/") && !entry.isDirectory -> {
                            if (options.includeCustomArtwork) {
                                val fileName = File(name.substringAfter("artwork/custom/")).name
                                if (fileName.isNotBlank()) {
                                    val requested = File(customDir, fileName)
                                    val target = if (restoreMode == BackupRestoreMode.MERGE && requested.exists()) {
                                        val ext = requested.extension.takeIf { it.isNotBlank() }?.let { ".$it" }.orEmpty()
                                        File(customDir, "${requested.nameWithoutExtension}_restore_${System.currentTimeMillis()}$ext")
                                    } else requested
                                    writeStreamToFile(target)
                                    restoredCustomArtworkByArchiveName[fileName] = target
                                    restoredArtworkCount++
                                }
                            }
                        }
                        name.contains("artwork/epub/") && !entry.isDirectory -> {
                            if (options.includeCustomArtwork) {
                                val fileName = File(name.substringAfter("artwork/epub/")).name
                                if (fileName.isNotBlank()) {
                                    val target = File(epubCoverDir, fileName)
                                    if (restoreMode == BackupRestoreMode.REPLACE || !target.exists()) writeStreamToFile(target)
                                    else while (zipIn.read(copyBuf) > 0) { /* preserve existing file */ }
                                    restoredArtworkCount++
                                }
                            }
                        }
                        name.contains("reader_note_images/") && !entry.isDirectory -> {
                            if (options.includeSubEntries || options.includeCustomArtwork) {
                                val fileName = File(name.substringAfter("reader_note_images/")).name
                                if (fileName.isNotBlank()) {
                                    val target = File(readerNoteImagesDir, fileName)
                                    if (restoreMode == BackupRestoreMode.REPLACE || !target.exists()) writeStreamToFile(target)
                                    else while (zipIn.read(copyBuf) > 0) { /* preserve existing file */ }
                                    restoredArtworkCount++
                                }
                            }
                        }
                        name.contains("artwork/cache/") && !entry.isDirectory -> {
                            if (options.includeCachedCovers) {
                                val fileName = File(name.substringAfter("artwork/cache/")).name
                                if (fileName.isNotBlank()) {
                                    val target = File(cacheDir, fileName)
                                    if (restoreMode == BackupRestoreMode.REPLACE || !target.exists()) writeStreamToFile(target)
                                    else while (zipIn.read(copyBuf) > 0) { /* preserve existing file */ }
                                    restoredArtworkCount++
                                    if (restoredArtworkCount % 128 == 0) {
                                        onProgress?.invoke("Restoring artwork ($restoredArtworkCount)…", 0.35f)
                                    }
                                }
                            }
                        }
                        name.contains("sidecars/") && !entry.isDirectory -> {
                            if (options.includeSettings) {
                                val fileName = File(name.substringAfter("sidecars/")).name
                                if (fileName == "chimanew_duplicates_cache.json" || fileName == "moon_shelf_books.json") {
                                    runCatching { writeStreamToFile(File(context.filesDir, fileName)) }
                                }
                            }
                        }
                    }
                    zipIn.closeEntry()
                    entry = zipIn.nextEntry
                }
            }

            if (manifestBytes == null) {
                AppLogger.w("BackupManager", "restoreBackup missing manifest.json")
                return@withContext RestoreResult(
                    success = false,
                    errorMessage = "Invalid .omnibk backup file: manifest.json missing"
                )
            }

            val manifest = json.decodeFromString<OmniBackupManifest>(String(manifestBytes!!, StandardCharsets.UTF_8))
            manifestBytes = null

            val dbFileToRestore = tempRestoreDbFile
            if (dbFileToRestore != null && dbFileToRestore.exists() && (options.includeLibrary || options.includeSubEntries)) {
                val calculatedChecksum = restoreDbSha256.orEmpty()
                if (manifest.databaseChecksumSha256.isNotBlank() && manifest.databaseChecksumSha256 != calculatedChecksum) {
                    return@withContext RestoreResult(
                        success = false,
                        errorMessage = "Integrity check failed: database checksum does not match manifest"
                    )
                }
            }

            var restoredMediaCount = 0
            var restoredCategoryCount = 0
            var restoredEpisodeCount = 0
            var restoredComicCount = 0
            var hasRestoredDb = false
            var backupToTargetMediaIds: Map<Long, Long> = emptyMap()
            val pendingRelinks = ArrayList<PendingEpubRelinkEntry>()

            if (dbFileToRestore != null && dbFileToRestore.exists() && (options.includeLibrary || options.includeSubEntries)) {
                onProgress?.invoke("Restoring database…", 0.55f)
                hasRestoredDb = true
                val backupEpubs = ArrayList<LocalEpubFileEntity>()
                BufferedReader(InputStreamReader(FileInputStream(dbFileToRestore), StandardCharsets.UTF_8), 32 * 1024).use { reader ->
                    OmniDatabaseJsonStreamReader.streamObjectOfArrays(reader, onArrayEnd = {}) { field, rawElem ->
                        if (field == "localEpubFiles") backupEpubs += json.decodeFromString(LocalEpubFileEntity.serializer(), rawElem)
                    }
                }
                fun epubPathKey(epub: LocalEpubFileEntity): String {
                    val rawFolder = epub.readablePath?.substringBeforeLast('/', "")?.takeIf { it.isNotBlank() } ?: epub.folderId
                    val decoded = android.net.Uri.decode(rawFolder.replace('\\', '/')).trim().lowercase(Locale.ROOT)
                    val documentSuffix = when {
                        "/document/" in decoded -> decoded.substringAfterLast("/document/")
                        "/tree/" in decoded -> decoded.substringAfterLast("/tree/")
                        "://" in decoded -> decoded.substringAfter("://").substringAfter('/', "")
                        else -> decoded
                    }
                    val relativeFolder = documentSuffix.substringAfter(':', documentSuffix)
                        .split('/')
                        .filter { it.isNotBlank() && it !in setOf("storage", "emulated", "0", "primary") }
                        .joinToString("/")
                    return "$relativeFolder/${android.net.Uri.decode(epub.fileName.substringAfterLast('/')).trim().lowercase(Locale.ROOT)}"
                }
                val targetEpubsBeforeRestore = database.localEpubDao().getAllOnce()
                val targetEpubsByPath = targetEpubsBeforeRestore.groupBy(::epubPathKey)
                val targetEpubsByNameSize = targetEpubsBeforeRestore.groupBy {
                    "${android.net.Uri.decode(it.fileName.substringAfterLast('/')).trim().lowercase(Locale.ROOT)}|${it.fileSizeBytes}"
                }
                val targetEpubByUri = targetEpubsBeforeRestore.associateBy { it.uri }
                val backupEpubByUri = backupEpubs.associateBy { it.uri }
                val backupLocalBookMediaIds = backupEpubs.mapNotNullTo(HashSet()) { it.mediaId }
                val backupEpubUriToTargetUri = backupEpubs.mapNotNull { source ->
                    val exact = targetEpubsByPath[epubPathKey(source)].orEmpty().singleOrNull()
                    val fallback = if (exact == null) {
                        targetEpubsByNameSize["${android.net.Uri.decode(source.fileName.substringAfterLast('/')).trim().lowercase(Locale.ROOT)}|${source.fileSizeBytes}"].orEmpty().singleOrNull()
                    } else null
                    (exact ?: fallback)?.let { target -> source.uri to target.uri }
                }.toMap().toMutableMap()
                val backupEpubUriToTargetFolderId = backupEpubs.mapNotNull { source ->
                    val target = targetEpubsByPath[epubPathKey(source)].orEmpty().singleOrNull()
                        ?: targetEpubsByNameSize["${android.net.Uri.decode(source.fileName.substringAfterLast('/')).trim().lowercase(Locale.ROOT)}|${source.fileSizeBytes}"].orEmpty().singleOrNull()
                    target?.let { source.uri to it.folderId }
                }.toMap().toMutableMap()
                fun canReadUri(rawUri: String): Boolean = runCatching {
                    context.contentResolver.openAssetFileDescriptor(android.net.Uri.parse(rawUri), "r")?.use { true } ?: false
                }.getOrDefault(false)
                val duplicateTargetFileNames = targetEpubsBeforeRestore
                    .groupBy {
                        com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(it.fileName)
                    }
                    .filterValues { it.size > 1 }
                    .keys
                val duplicateBackupFileNames = backupEpubs
                    .groupBy {
                        com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(it.fileName)
                    }
                    .filterValues { it.size > 1 }
                    .keys
                fun resolveReadableEpubInGrantedTrees(source: LocalEpubFileEntity): Pair<String, String>? {
                    if (source.uri.startsWith("content://", ignoreCase = true) && canReadUri(source.uri)) {
                        return source.uri to source.folderId
                    }
                    val exactCandidates = LinkedHashSet<String>()
                    source.readablePath?.replace('\\', '/')?.trim('/')?.takeIf { it.isNotBlank() }?.let(exactCandidates::add)
                    val documentSuffix = runCatching {
                        android.provider.DocumentsContract.getDocumentId(android.net.Uri.parse(source.uri))
                    }.getOrNull()?.substringAfter(':', "")?.trim('/')
                    documentSuffix?.takeIf { it.isNotBlank() }?.let(exactCandidates::add)
                    val bareFileName = source.fileName.substringAfterLast('/')
                    val normalizedBare = com.omnitrack.app.data.reader.ReaderBackupLineParsers
                        .normalizeFileNameKey(bareFileName)
                    // A bare filename is only safe when it is unique on both sides; with
                    // duplicates (e.g. two RI.epub copies) stage as pending:// instead of
                    // binding annotations to whichever copy is readable first.
                    val bareCandidates = if (
                        normalizedBare.isNotBlank() &&
                        normalizedBare !in duplicateTargetFileNames &&
                        normalizedBare !in duplicateBackupFileNames
                    ) {
                        listOf(bareFileName)
                    } else {
                        emptyList()
                    }
                    val permissions = runCatching { context.contentResolver.persistedUriPermissions }.getOrDefault(emptyList())
                        .filter { it.isReadPermission && android.provider.DocumentsContract.isTreeUri(it.uri) }
                    // Exact relative paths in every granted tree win over a bare filename
                    // at the root of an earlier tree.
                    for (candidates in listOf(exactCandidates.toList(), bareCandidates)) {
                        for (rawPath in candidates) {
                            for (permission in permissions) {
                                val candidate = runCatching {
                                    val treeId = android.provider.DocumentsContract.getTreeDocumentId(permission.uri)
                                    val volume = treeId.substringBefore(':', "primary")
                                    val treeRelative = android.net.Uri.decode(treeId.substringAfter(':', "")).replace('\\', '/').trim('/')
                                    val relative = android.net.Uri.decode(rawPath).replace('\\', '/').trim('/')
                                    val suffix = if (treeRelative.isNotBlank() && relative.startsWith("$treeRelative/", ignoreCase = true)) {
                                        relative.substring(treeRelative.length + 1)
                                    } else relative
                                    if (suffix.isBlank()) return@runCatching null
                                    val docId = if (treeRelative.isBlank()) "$volume:$suffix" else "$volume:$treeRelative/$suffix"
                                    val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(permission.uri, docId)
                                    if (canReadUri(uri.toString())) uri.toString() to permission.uri.toString() else null
                                }.getOrNull()
                                if (candidate != null) return candidate
                            }
                        }
                    }
                    return null
                }
                backupEpubs.forEach { source ->
                    if (source.uri !in backupEpubUriToTargetUri) {
                        resolveReadableEpubInGrantedTrees(source)?.let { (readableUri, folderId) ->
                            backupEpubUriToTargetUri[source.uri] = readableUri
                            backupEpubUriToTargetFolderId[source.uri] = folderId
                        }
                    }
                }
                fun mappedReaderUri(uri: String): String? {
                    backupEpubUriToTargetUri[uri]?.let { return it }
                    if (uri.startsWith("pending://", ignoreCase = true)) return uri
                    if (restoreMode == BackupRestoreMode.REPLACE && canReadUri(uri)) return uri
                    if (uri.startsWith("content://", ignoreCase = true) && targetEpubByUri.containsKey(uri)) return uri
                    val backupEpub = backupEpubByUri[uri]
                    val fileName = backupEpub?.fileName?.takeIf { it.isNotBlank() }
                        ?: backupEpub?.displayTitle?.takeIf { it.isNotBlank() }
                        ?: android.net.Uri.decode(uri).substringAfterLast('/').substringAfterLast(':')
                    val pendingKey = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(fileName)
                    if (pendingKey.isNotBlank()) return "pending://$pendingKey"
                    // Never leave rows under a dead cross-install URI: a pending key at
                    // least stays visible/countable and claimable if the book appears.
                    AppLogger.w("BackupManager", "Reader data staged under fallback pending key for unmapped uri=$uri")
                    return "pending://unmatched-${uri.hashCode().toUInt().toString(16)}"
                }
                val batchSize = 500
                database.withTransaction {
                    if (options.includeLibrary && restoreMode == BackupRestoreMode.REPLACE) {
                        database.libraryGroupDao().deleteAllMemberships()
                        database.libraryGroupDao().deleteAllGroups()
                        database.mediaDao().deleteAllMedia()
                        database.categoryDao().deleteAllCategories()
                        database.syncQueueDao().clearQueue()
                        database.localEpubDao().deleteAll()
                        database.readerBookmarkDao().deleteAll()
                        database.readerHighlightDao().deleteAll()
                        database.readerSessionDao().deleteAll()
                        database.readerPendingPositionDao().deleteAll()
                        database.readerReplaceRuleDao().deleteAll()
                    }
                    if (options.includeSubEntries && restoreMode == BackupRestoreMode.REPLACE) {
                        database.episodeProgressDao().deleteAllProgress()
                        database.comicIssueDao().deleteAllIssues()
                        database.fanficChapterDao().deleteAllChapters()
                        database.vnRouteDao().deleteAllRoutes()
                        database.gameEntryDao().deleteAllEntries()
                        database.bookEntryDao().deleteAllEntries()
                        database.bookQuoteDao().deleteAllQuotes()
                        database.seasonMetaDao().deleteAll()
                    }

                    val mediaBuf = ArrayList<MediaItemEntity>(batchSize)
                    val categoryBuf = ArrayList<CategoryEntity>(batchSize)
                    val groupBuf = ArrayList<LibraryGroupEntity>(batchSize)
                    val groupItemBuf = ArrayList<LibraryGroupItemEntity>(batchSize)
                    val epProgressBuf = ArrayList<EpisodeProgressEntity>(batchSize)
                    val comicBuf = ArrayList<ComicIssueEntity>(batchSize)
                    val fanficBuf = ArrayList<FanficChapterEntity>(batchSize)
                    val vnBuf = ArrayList<VnRouteEntity>(batchSize)
                    val gameBuf = ArrayList<GameEntryEntity>(batchSize)
                    val bookBuf = ArrayList<BookEntryEntity>(batchSize)
                    val quoteBuf = ArrayList<BookQuoteEntity>(batchSize)
                    val seasonBuf = ArrayList<SeasonMetaEntity>(batchSize)
                    val epubBuf = ArrayList<LocalEpubFileEntity>(batchSize)
                    val bookmarkBuf = ArrayList<ReaderBookmarkEntity>(batchSize)
                    val highlightBuf = ArrayList<ReaderHighlightEntity>(batchSize)
                    val sessionBuf = ArrayList<ReaderSessionEntity>(batchSize)
                    val pendingPosBuf = ArrayList<ReaderPendingPositionEntity>(batchSize)
                    val replaceRuleBuf = ArrayList<ReaderReplaceRuleEntity>(batchSize)
                    val restoredMediaIds = HashSet<Long>(4096)
                    val restoredGroupIds = HashSet<Long>(256)
                    val backupMediaIdToTargetId = HashMap<Long, Long>()
                    val backupGroupIdToTargetId = HashMap<Long, Long>()
                    val backupCategoryIdToTargetId = HashMap<Long, Long>()
                    val targetGroupsForMerge = if (restoreMode == BackupRestoreMode.MERGE) database.libraryGroupDao().getAllGroupsOnce().toMutableList() else mutableListOf()
                    val targetMedia = if (restoreMode == BackupRestoreMode.MERGE) database.mediaDao().getAllMediaOnce() else emptyList()
                    val targetMediaForLookup = targetMedia.toMutableList()
                    val targetByLocalUri = targetMedia.mapNotNull { m -> m.localEpubUri?.let { it to m } }.toMap().toMutableMap()
                    val claimedMergeTargetMediaIds = HashSet<Long>()
                    val restoredMappedUrisByTargetMediaId = HashMap<Long, MutableSet<String>>()
                    val allRestoredMappedUris = HashSet<String>()
                    fun highlightKey(h: ReaderHighlightEntity): String = buildString {
                        append(h.epubUri).append('|').append(h.chapterIndex).append('|').append(h.selectedText.trim().lowercase(Locale.ROOT)).append('|')
                        if (h.createdAtMs > 0L) append(h.createdAtMs) else append(h.blockIndex).append('|').append(h.startOffset)
                    }
                val bookmarkKeys = database.readerBookmarkDao().getAllOnce().associate { "${it.epubUri}|${it.chapterIndex}|${it.blockIndex}|${it.createdAtMs}" to it.id }.toMutableMap()
                    val highlightKeys = database.readerHighlightDao().getAllOnce().associate { highlightKey(it) to it.id }.toMutableMap()
                    val sessionKeys = database.readerSessionDao().getAllOnce().associate { "${it.epubUri}|${it.dateEpochDay}" to it.id }.toMutableMap()
                    val ruleKeys = database.readerReplaceRuleDao().getAllOnce().associate { "${it.scopeKey}|${it.originalText}|${it.isTtsFilter}|${it.isRegex}|${it.caseSensitive}" to it.id }.toMutableMap()
                    fun childKey(vararg parts: String): String = parts.joinToString("|")
                    val comicIds = if (restoreMode == BackupRestoreMode.MERGE) database.comicIssueDao().getAllIssuesOnce().associate { childKey(it.mediaId.toString(), it.entryType.lowercase(Locale.ROOT), it.issueNumber.trim().lowercase(Locale.ROOT)) to it.id }.toMutableMap() else mutableMapOf()
                    val fanficIds = if (restoreMode == BackupRestoreMode.MERGE) database.fanficChapterDao().getAllChaptersOnce().associate { childKey(it.mediaId.toString(), it.chapterNumber.toString(), it.category.lowercase(Locale.ROOT)) to it.id }.toMutableMap() else mutableMapOf()
                    val vnIds = if (restoreMode == BackupRestoreMode.MERGE) database.vnRouteDao().getAllRoutesOnce().associate { childKey(it.mediaId.toString(), it.routeName.trim().lowercase(Locale.ROOT), it.routeType.lowercase(Locale.ROOT)) to it.id }.toMutableMap() else mutableMapOf()
                    val gameIds = if (restoreMode == BackupRestoreMode.MERGE) database.gameEntryDao().getAllEntriesOnce().associate { childKey(it.mediaId.toString(), it.entryName.trim().lowercase(Locale.ROOT), it.entryType.lowercase(Locale.ROOT), it.igdbExpansionId?.toString().orEmpty()) to it.id }.toMutableMap() else mutableMapOf()
                    val bookIds = if (restoreMode == BackupRestoreMode.MERGE) database.bookEntryDao().getAllEntriesOnce().associate { childKey(it.mediaId.toString(), it.entryName.trim().lowercase(Locale.ROOT), it.entryType.lowercase(Locale.ROOT)) to it.id }.toMutableMap() else mutableMapOf()
                    val quoteIds = if (restoreMode == BackupRestoreMode.MERGE) database.bookQuoteDao().getAllQuotesOnce().associate { childKey(it.mediaId.toString(), it.quoteText.trim().lowercase(Locale.ROOT), it.locationRef.orEmpty().trim().lowercase(Locale.ROOT), it.createdAtMs.toString()) to it.id }.toMutableMap() else mutableMapOf()
                    val syncKeys = database.syncQueueDao().getPendingTasksSnapshot().mapTo(HashSet()) { "${it.mediaId}|${it.trackerType}|${it.action}|${it.timestamp}" }
                    var skippedUnmatchedChildren = 0
                    var skippedOrphanGroupItems = 0
                    var clearedLocalEpubsForSubOnly = options.includeLibrary
                    var clearedBookmarksForSubOnly = options.includeLibrary
                    var clearedHighlightsForSubOnly = options.includeLibrary
                    var clearedSessionsForSubOnly = options.includeLibrary
                    var clearedPendingPosForSubOnly = options.includeLibrary
                    var clearedReplaceRules = options.includeLibrary

                    suspend fun <T> flushIfFull(buf: ArrayList<T>, force: Boolean = false, writer: suspend (List<T>) -> Unit) {
                        if (buf.isNotEmpty() && (force || buf.size >= batchSize)) {
                            writer(buf.toList())
                            buf.clear()
                        }
                    }

                    suspend fun flushGroupItemsFiltered(force: Boolean = false) {
                        if (groupItemBuf.isNotEmpty() && (force || groupItemBuf.size >= batchSize)) {
                            // Ensure parent tables are always committed before inserting FK children
                            flushIfFull(mediaBuf, force = true) { database.mediaDao().insertAll(it) }
                            flushIfFull(groupBuf, force = true) { database.libraryGroupDao().insertAllGroups(it) }
                            val valid = groupItemBuf.filter { item ->
                                val ok = item.groupId in restoredGroupIds && item.mediaId in restoredMediaIds
                                if (!ok) skippedOrphanGroupItems++
                                ok
                            }
                            if (valid.isNotEmpty()) {
                                database.libraryGroupDao().upsertMemberships(valid)
                            }
                            groupItemBuf.clear()
                        }
                    }

                    suspend fun processGroups() {
                        if (!options.includeLibrary || groupBuf.isEmpty()) return
                        if (restoreMode == BackupRestoreMode.REPLACE) {
                            groupBuf.forEach { group ->
                                backupGroupIdToTargetId[group.id] = group.id
                                restoredGroupIds.add(group.id)
                            }
                            flushIfFull(groupBuf, force = true) { database.libraryGroupDao().insertAllGroups(it) }
                            return
                        }
                        val remaining = groupBuf.toMutableList()
                        groupBuf.clear()
                        while (remaining.isNotEmpty()) {
                            val ready = remaining.filter { it.parentGroupId == null || backupGroupIdToTargetId.containsKey(it.parentGroupId) }
                            val current = if (ready.isNotEmpty()) ready else remaining.toList()
                            current.forEach { source ->
                                val mappedParent = source.parentGroupId?.let { backupGroupIdToTargetId[it] }
                                val existing = targetGroupsForMerge.firstOrNull {
                                    it.name.trim().equals(source.name.trim(), true) && it.parentGroupId == mappedParent
                                }
                                val targetId = existing?.id ?: database.libraryGroupDao().insertGroup(
                                    source.copy(id = 0L, parentGroupId = mappedParent)
                                )
                                if (existing != null) {
                                    database.libraryGroupDao().updateGroup(source.copy(id = targetId, parentGroupId = mappedParent))
                                }
                                backupGroupIdToTargetId[source.id] = targetId
                                restoredGroupIds.add(targetId)
                                targetGroupsForMerge.add(source.copy(id = targetId, parentGroupId = mappedParent))
                                remaining.remove(source)
                            }
                        }
                    }

                    BufferedReader(InputStreamReader(FileInputStream(dbFileToRestore), StandardCharsets.UTF_8), 32 * 1024).use { reader ->
                        OmniDatabaseJsonStreamReader.streamObjectOfArrays(
                            reader = reader,
                            onArrayEnd = { finishedField ->
                                when (finishedField) {
                                    "categories" -> flushIfFull(categoryBuf, force = true) { database.categoryDao().insertAll(it) }
                                    "libraryGroups" -> processGroups()
                                    "mediaItems" -> flushIfFull(mediaBuf, force = true) { database.mediaDao().insertAll(it) }
                                    "libraryGroupItems" -> flushGroupItemsFiltered(force = true)
                                    "episodeProgress" -> flushIfFull(epProgressBuf, force = true) { database.episodeProgressDao().insertOrUpdateAll(it) }
                                    "comicIssues" -> flushIfFull(comicBuf, force = true) { database.comicIssueDao().insertIssues(it) }
                                    "fanficChapters" -> flushIfFull(fanficBuf, force = true) { database.fanficChapterDao().insertChapters(it) }
                                    "vnRoutes" -> flushIfFull(vnBuf, force = true) { database.vnRouteDao().insertRoutes(it) }
                                    "gameEntries" -> flushIfFull(gameBuf, force = true) { database.gameEntryDao().insertEntries(it) }
                                    "bookEntries" -> flushIfFull(bookBuf, force = true) { database.bookEntryDao().insertEntries(it) }
                                    "bookQuotes" -> flushIfFull(quoteBuf, force = true) { database.bookQuoteDao().insertQuotes(it) }
                                    "seasonMeta" -> flushIfFull(seasonBuf, force = true) { database.seasonMetaDao().upsertAll(it) }
                                    "localEpubFiles" -> flushIfFull(epubBuf, force = true) { database.localEpubDao().upsertAll(it) }
                                    "readerBookmarks" -> flushIfFull(bookmarkBuf, force = true) { database.readerBookmarkDao().upsertAll(it) }
                                    "readerHighlights" -> flushIfFull(highlightBuf, force = true) { database.readerHighlightDao().upsertAll(it) }
                                    "readerSessions" -> flushIfFull(sessionBuf, force = true) { database.readerSessionDao().upsertAll(it) }
                                    "readerPendingPositions" -> flushIfFull(pendingPosBuf, force = true) { database.readerPendingPositionDao().upsertAll(it) }
                                    "readerReplaceRules" -> flushIfFull(replaceRuleBuf, force = true) { database.readerReplaceRuleDao().upsertAll(it) }
                                }
                            }
                        ) { field, rawElem ->
                            when (field) {
                                "categories" -> if (options.includeLibrary) {
                                    val source = json.decodeFromString(CategoryEntity.serializer(), rawElem)
                                    val existing = if (restoreMode == BackupRestoreMode.MERGE) database.categoryDao().getAllCategories().first().firstOrNull { it.name.trim().equals(source.name.trim(), true) } else null
                                    val id = existing?.id ?: if (restoreMode == BackupRestoreMode.MERGE) database.categoryDao().insertCategory(source.copy(id = 0L)) else source.id
                                    if (restoreMode == BackupRestoreMode.MERGE) {
                                        if (existing != null) database.categoryDao().updateCategory(source.copy(id = id))
                                    } else categoryBuf.add(source.copy(id = id))
                                    backupCategoryIdToTargetId[source.id] = id
                                    restoredCategoryCount++
                                    flushIfFull(categoryBuf) { database.categoryDao().insertAll(it) }
                                }
                                "libraryGroups" -> if (options.includeLibrary) {
                                    val source = json.decodeFromString(LibraryGroupEntity.serializer(), rawElem)
                                    groupBuf.add(source)
                                }
                                "mediaItems" -> if (options.includeLibrary || options.includeSubEntries) {
                                    val source = json.decodeFromString(MediaItemEntity.serializer(), rawElem)
                                    val isLocalBook = source.localEpubUri != null || source.id in backupLocalBookMediaIds
                                    val mappedEpubUri = source.localEpubUri?.let { rawUri ->
                                        backupEpubUriToTargetUri[rawUri]
                                            ?: rawUri.takeIf { restoreMode == BackupRestoreMode.REPLACE && canReadUri(it) }
                                            ?: rawUri.takeIf { targetByLocalUri.containsKey(it) }
                                    }
                                    val matched = if (restoreMode == BackupRestoreMode.MERGE) {
                                        findMergeTargetMedia(
                                            source = source,
                                            isLocalBook = isLocalBook,
                                            mappedEpubUri = mappedEpubUri,
                                            targetMediaForLookup = targetMediaForLookup,
                                            targetByLocalUri = targetByLocalUri,
                                            claimedTargetIds = claimedMergeTargetMediaIds
                                        )
                                    } else null
                                    val targetId = if (matched != null) matched.id else if (options.includeLibrary && restoreMode == BackupRestoreMode.MERGE) {
                                        database.mediaDao().insertMedia(source.copy(id = 0L, localEpubUri = mappedEpubUri))
                                    } else source.id
                                    if (restoreMode == BackupRestoreMode.MERGE && (options.includeLibrary || matched != null)) {
                                        claimedMergeTargetMediaIds.add(targetId)
                                    }
                                    if (options.includeLibrary) {
                                        val imported = source.copy(
                                            id = targetId,
                                            localEpubUri = matched?.localEpubUri ?: mappedEpubUri,
                                            customCoverPath = if (!options.includeCustomArtwork && matched != null) matched.customCoverPath else source.customCoverPath,
                                            customBannerPath = if (!options.includeCustomArtwork && matched != null) matched.customBannerPath else source.customBannerPath
                                        )
                                        if (matched != null) database.mediaDao().updateMedia(imported)
                                        else if (restoreMode == BackupRestoreMode.REPLACE) database.mediaDao().insertMedia(imported)
                                        if (restoreMode == BackupRestoreMode.MERGE) {
                                            targetMediaForLookup.removeAll { it.id == targetId }
                                            targetMediaForLookup.add(imported)
                                            imported.localEpubUri?.let { targetByLocalUri[it] = imported }
                                        }
                                    }
                                    if (options.includeLibrary || matched != null) backupMediaIdToTargetId[source.id] = targetId
                                    if (options.includeLibrary) {
                                        restoredMediaIds.add(targetId)
                                        restoredMediaCount++
                                    }
                                }
                                "libraryGroupItems" -> if (options.includeLibrary) {
                                    val source = json.decodeFromString(LibraryGroupItemEntity.serializer(), rawElem)
                                    val mappedMediaId = backupMediaIdToTargetId[source.mediaId]
                                    val mappedGroupId = backupGroupIdToTargetId[source.groupId]
                                    if (restoreMode == BackupRestoreMode.MERGE && (mappedMediaId == null || mappedGroupId == null)) {
                                        skippedOrphanGroupItems++
                                    } else {
                                        groupItemBuf.add(source.copy(
                                            mediaId = mappedMediaId ?: source.mediaId,
                                            groupId = mappedGroupId ?: source.groupId
                                        ))
                                        flushGroupItemsFiltered(force = false)
                                    }
                                }
                                "syncQueue" -> if (options.includeLibrary) {
                                    val source = json.decodeFromString(SyncQueueEntity.serializer(), rawElem)
                                    val targetId = backupMediaIdToTargetId[source.mediaId]
                                    if (targetId != null) {
                                        val row = source.copy(id = 0L, mediaId = targetId)
                                        if (syncKeys.add("${row.mediaId}|${row.trackerType}|${row.action}|${row.timestamp}")) database.syncQueueDao().enqueue(row)
                                    } else skippedUnmatchedChildren++
                                }
                                "episodeProgress" -> if (options.includeSubEntries) {
                                    val source = json.decodeFromString(EpisodeProgressEntity.serializer(), rawElem)
                                    val targetId = backupMediaIdToTargetId[source.mediaId]
                                    if (targetId != null || restoreMode == BackupRestoreMode.REPLACE) epProgressBuf.add(source.copy(mediaId = targetId ?: source.mediaId)) else skippedUnmatchedChildren++
                                    restoredEpisodeCount++
                                    flushIfFull(epProgressBuf) { database.episodeProgressDao().insertOrUpdateAll(it) }
                                }
                                "comicIssues" -> if (options.includeSubEntries) {
                                    val source = json.decodeFromString(ComicIssueEntity.serializer(), rawElem)
                                    val targetId = backupMediaIdToTargetId[source.mediaId]
                                    if (restoreMode == BackupRestoreMode.MERGE && targetId != null) {
                                        val row = source.copy(mediaId = targetId)
                                        val key = childKey(targetId.toString(), row.entryType.lowercase(Locale.ROOT), row.issueNumber.trim().lowercase(Locale.ROOT))
                                        val id = database.comicIssueDao().insertIssue(row.copy(id = comicIds[key] ?: 0L))
                                        comicIds[key] = id
                                        restoredComicCount++
                                    } else if (restoreMode == BackupRestoreMode.REPLACE) {
                                        comicBuf.add(source)
                                        restoredComicCount++
                                        flushIfFull(comicBuf) { database.comicIssueDao().insertIssues(it) }
                                    } else skippedUnmatchedChildren++
                                }
                                "fanficChapters" -> if (options.includeSubEntries) {
                                    val source = json.decodeFromString(FanficChapterEntity.serializer(), rawElem)
                                    val targetId = backupMediaIdToTargetId[source.mediaId]
                                    if (restoreMode == BackupRestoreMode.MERGE && targetId != null) {
                                        val row = source.copy(mediaId = targetId)
                                        val key = childKey(targetId.toString(), row.chapterNumber.toString(), row.category.lowercase(Locale.ROOT))
                                        val id = database.fanficChapterDao().insertChapter(row.copy(id = fanficIds[key] ?: 0L))
                                        fanficIds[key] = id
                                    } else if (restoreMode == BackupRestoreMode.REPLACE) {
                                        fanficBuf.add(source)
                                        flushIfFull(fanficBuf) { database.fanficChapterDao().insertChapters(it) }
                                    } else skippedUnmatchedChildren++
                                }
                                "vnRoutes" -> if (options.includeSubEntries) {
                                    val source = json.decodeFromString(VnRouteEntity.serializer(), rawElem)
                                    val targetId = backupMediaIdToTargetId[source.mediaId]
                                    if (restoreMode == BackupRestoreMode.MERGE && targetId != null) {
                                        val row = source.copy(mediaId = targetId)
                                        val key = childKey(targetId.toString(), row.routeName.trim().lowercase(Locale.ROOT), row.routeType.lowercase(Locale.ROOT))
                                        val id = database.vnRouteDao().insertRoute(row.copy(id = vnIds[key] ?: 0L))
                                        vnIds[key] = id
                                    } else if (restoreMode == BackupRestoreMode.REPLACE) {
                                        vnBuf.add(source)
                                        flushIfFull(vnBuf) { database.vnRouteDao().insertRoutes(it) }
                                    } else skippedUnmatchedChildren++
                                }
                                "gameEntries" -> if (options.includeSubEntries) {
                                    val source = json.decodeFromString(GameEntryEntity.serializer(), rawElem)
                                    val targetId = backupMediaIdToTargetId[source.mediaId]
                                    if (restoreMode == BackupRestoreMode.MERGE && targetId != null) {
                                        val row = source.copy(mediaId = targetId)
                                        val key = childKey(targetId.toString(), row.entryName.trim().lowercase(Locale.ROOT), row.entryType.lowercase(Locale.ROOT), row.igdbExpansionId?.toString().orEmpty())
                                        val id = database.gameEntryDao().insertEntry(row.copy(id = gameIds[key] ?: 0L))
                                        gameIds[key] = id
                                    } else if (restoreMode == BackupRestoreMode.REPLACE) {
                                        gameBuf.add(source)
                                        flushIfFull(gameBuf) { database.gameEntryDao().insertEntries(it) }
                                    } else skippedUnmatchedChildren++
                                }
                                "bookEntries" -> if (options.includeSubEntries) {
                                    val source = json.decodeFromString(BookEntryEntity.serializer(), rawElem)
                                    val targetId = backupMediaIdToTargetId[source.mediaId]
                                    if (restoreMode == BackupRestoreMode.MERGE && targetId != null) {
                                        val row = source.copy(mediaId = targetId)
                                        val key = childKey(targetId.toString(), row.entryName.trim().lowercase(Locale.ROOT), row.entryType.lowercase(Locale.ROOT))
                                        val id = database.bookEntryDao().insertEntry(row.copy(id = bookIds[key] ?: 0L))
                                        bookIds[key] = id
                                    } else if (restoreMode == BackupRestoreMode.REPLACE) {
                                        bookBuf.add(source)
                                        flushIfFull(bookBuf) { database.bookEntryDao().insertEntries(it) }
                                    } else skippedUnmatchedChildren++
                                }
                                "bookQuotes" -> if (options.includeSubEntries) {
                                    val source = json.decodeFromString(BookQuoteEntity.serializer(), rawElem)
                                    val targetId = backupMediaIdToTargetId[source.mediaId]
                                    if (restoreMode == BackupRestoreMode.MERGE && targetId != null) {
                                        val row = source.copy(mediaId = targetId)
                                        val key = childKey(targetId.toString(), row.quoteText.trim().lowercase(Locale.ROOT), row.locationRef.orEmpty().trim().lowercase(Locale.ROOT), row.createdAtMs.toString())
                                        val id = database.bookQuoteDao().insertQuote(row.copy(id = quoteIds[key] ?: 0L))
                                        quoteIds[key] = id
                                    } else if (restoreMode == BackupRestoreMode.REPLACE) {
                                        quoteBuf.add(source)
                                        flushIfFull(quoteBuf) { database.bookQuoteDao().insertQuotes(it) }
                                    } else skippedUnmatchedChildren++
                                }
                                "seasonMeta" -> if (options.includeSubEntries) {
                                    val source = json.decodeFromString(SeasonMetaEntity.serializer(), rawElem)
                                    val targetId = backupMediaIdToTargetId[source.mediaId]
                                    if (targetId != null || restoreMode == BackupRestoreMode.REPLACE) seasonBuf.add(source.copy(mediaId = targetId ?: source.mediaId)) else skippedUnmatchedChildren++
                                    flushIfFull(seasonBuf) { database.seasonMetaDao().upsertAll(it) }
                                }
                                "localEpubFiles" -> {
                                    if (restoreMode == BackupRestoreMode.REPLACE && !clearedLocalEpubsForSubOnly) {
                                        database.localEpubDao().deleteAll()
                                        clearedLocalEpubsForSubOnly = true
                                    }
                                    val source = json.decodeFromString(LocalEpubFileEntity.serializer(), rawElem)
                                    val mappedUri = backupEpubUriToTargetUri[source.uri]
                                        ?: source.uri.takeIf { restoreMode == BackupRestoreMode.REPLACE && canReadUri(it) }
                                    val resolvedMediaId = source.mediaId?.let {
                                        backupMediaIdToTargetId[it] ?: if (restoreMode == BackupRestoreMode.REPLACE) it else null
                                    }
                                    if (mappedUri == null) {
                                        if (resolvedMediaId != null) {
                                            pendingRelinks.add(
                                                PendingEpubRelinkEntry(
                                                    mediaId = resolvedMediaId,
                                                    fileName = source.fileName,
                                                    displayTitle = source.displayTitle,
                                                    seriesTitle = source.seriesTitle,
                                                    readablePath = source.readablePath,
                                                    oldUri = source.uri,
                                                    readerChapterIndex = source.readerChapterIndex,
                                                    readerBlockIndex = source.readerBlockIndex,
                                                    readerScrollOffsetPx = source.readerScrollOffsetPx,
                                                    readerProgressPercent = source.readerProgressPercent,
                                                    readerLastOpenedMs = source.readerLastOpenedMs,
                                                    readerLocatorJson = source.readerLocatorJson,
                                                    progressMode = source.progressMode,
                                                    chapterOffset = source.chapterOffset,
                                                    manualProgressLocked = source.manualProgressLocked,
                                                    readerEngineOverride = source.readerEngineOverride,
                                                    isPinned = source.isPinned,
                                                    moonProgressPercent = source.moonProgressPercent,
                                                    moonChapterIndex = source.moonChapterIndex,
                                                    moonLastReadMs = source.moonLastReadMs
                                                )
                                            )
                                        }
                                        val normKey = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(source.fileName)
                                        if (normKey.isNotBlank() && (source.readerProgressPercent > 0f || source.readerChapterIndex > 0 || !source.readerLocatorJson.isNullOrBlank())) {
                                            pendingPosBuf.add(
                                                ReaderPendingPositionEntity(
                                                    normalizedFileName = normKey,
                                                    chapterIndex = source.readerChapterIndex,
                                                    charOffset = source.readerBlockIndex,
                                                    progressPercent = source.readerProgressPercent,
                                                    updatedAtMs = source.readerLastOpenedMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                                                    locatorJson = source.readerLocatorJson
                                                )
                                            )
                                            flushIfFull(pendingPosBuf) { database.readerPendingPositionDao().upsertAll(it) }
                                        }
                                        skippedUnmatchedChildren++
                                        return@streamObjectOfArrays
                                    }
                                    val targetUri = mappedUri
                                    val targetEpub = targetEpubByUri[targetUri]
                                    allRestoredMappedUris.add(targetUri)
                                    if (resolvedMediaId != null) {
                                        restoredMappedUrisByTargetMediaId
                                            .getOrPut(resolvedMediaId) { HashSet() }
                                            .add(targetUri)
                                    }
                                    epubBuf.add(source.copy(
                                        uri = targetUri,
                                        folderId = targetEpub?.folderId ?: backupEpubUriToTargetFolderId[source.uri] ?: source.folderId,
                                        readablePath = targetEpub?.readablePath ?: source.readablePath,
                                        mediaId = resolvedMediaId
                                    ))
                                    flushIfFull(epubBuf) { database.localEpubDao().upsertAll(it) }
                                }
                                "readerBookmarks" -> {
                                    if (restoreMode == BackupRestoreMode.REPLACE && !clearedBookmarksForSubOnly) {
                                        database.readerBookmarkDao().deleteAll()
                                        clearedBookmarksForSubOnly = true
                                    }
                                    val source = json.decodeFromString(ReaderBookmarkEntity.serializer(), rawElem)
                                    val epubUri = mappedReaderUri(source.epubUri)
                                    if (epubUri == null) {
                                        skippedUnmatchedChildren++
                                    } else {
                                        val mappedMediaId = source.mediaId?.let { backupMediaIdToTargetId[it] ?: if (restoreMode == BackupRestoreMode.REPLACE) it else null }
                                        val row = source.copy(epubUri = epubUri, mediaId = mappedMediaId)
                                        val key = "${row.epubUri}|${row.chapterIndex}|${row.blockIndex}|${row.createdAtMs}"
                                        if (restoreMode == BackupRestoreMode.MERGE) {
                                            val id = database.readerBookmarkDao().insert(row.copy(id = bookmarkKeys[key] ?: 0L))
                                            bookmarkKeys[key] = id
                                        } else {
                                            bookmarkBuf.add(row)
                                            flushIfFull(bookmarkBuf) { database.readerBookmarkDao().upsertAll(it) }
                                        }
                                    }
                                }
                                "readerHighlights" -> {
                                    if (restoreMode == BackupRestoreMode.REPLACE && !clearedHighlightsForSubOnly) {
                                        database.readerHighlightDao().deleteAll()
                                        clearedHighlightsForSubOnly = true
                                    }
                                    val source = json.decodeFromString(ReaderHighlightEntity.serializer(), rawElem)
                                    val epubUri = mappedReaderUri(source.epubUri)
                                    if (epubUri == null) {
                                        skippedUnmatchedChildren++
                                    } else {
                                        val rawImage = source.imagePath
                                        val imageFile = rawImage?.let { File(it.removePrefix("file://")) }
                                        val localImage = imageFile?.takeIf { it.exists() && it.length() > 0L }
                                            ?: imageFile?.let { File(readerNoteImagesDir, it.name).takeIf { file -> file.exists() && file.length() > 0L } }
                                        val stalePrivateImagePath = localImage == null && rawImage?.removePrefix("file://")?.let {
                                            it.startsWith("/data/user/") || it.startsWith("/data/data/")
                                        } == true
                                        val row = source.copy(
                                            epubUri = epubUri,
                                            imagePath = localImage?.absolutePath ?: if (stalePrivateImagePath) null else source.imagePath
                                        )
                                        if (restoreMode == BackupRestoreMode.MERGE) {
                                            val key = highlightKey(row)
                                            val id = database.readerHighlightDao().upsert(row.copy(id = highlightKeys[key] ?: 0L))
                                            highlightKeys[key] = id
                                        } else {
                                            highlightBuf.add(row)
                                            flushIfFull(highlightBuf) { database.readerHighlightDao().upsertAll(it) }
                                        }
                                    }
                                }
                                "readerSessions" -> {
                                    if (restoreMode == BackupRestoreMode.REPLACE && !clearedSessionsForSubOnly) {
                                        database.readerSessionDao().deleteAll()
                                        clearedSessionsForSubOnly = true
                                    }
                                    val source = json.decodeFromString(ReaderSessionEntity.serializer(), rawElem)
                                    val epubUri = mappedReaderUri(source.epubUri)
                                    if (epubUri == null) {
                                        skippedUnmatchedChildren++
                                    } else {
                                        val row = source.copy(epubUri = epubUri)
                                        if (restoreMode == BackupRestoreMode.MERGE) {
                                            val key = "${row.epubUri}|${row.dateEpochDay}"
                                            val id = database.readerSessionDao().upsert(row.copy(id = sessionKeys[key] ?: 0L))
                                            sessionKeys[key] = id
                                        } else {
                                            sessionBuf.add(row)
                                            flushIfFull(sessionBuf) { database.readerSessionDao().upsertAll(it) }
                                        }
                                    }
                                }
                                "readerPendingPositions" -> {
                                    if (restoreMode == BackupRestoreMode.REPLACE && !clearedPendingPosForSubOnly) {
                                        database.readerPendingPositionDao().deleteAll()
                                        clearedPendingPosForSubOnly = true
                                    }
                                    pendingPosBuf.add(json.decodeFromString(ReaderPendingPositionEntity.serializer(), rawElem))
                                    flushIfFull(pendingPosBuf) { database.readerPendingPositionDao().upsertAll(it) }
                                }
                                "readerReplaceRules" -> if (options.includeLibrary || options.includeSubEntries || options.includeSettings) {
                                    if (restoreMode == BackupRestoreMode.REPLACE && !clearedReplaceRules) {
                                        database.readerReplaceRuleDao().deleteAll()
                                        clearedReplaceRules = true
                                    }
                                    val source = json.decodeFromString(ReaderReplaceRuleEntity.serializer(), rawElem)
                                    val mappedScope = if (source.scopeKey.startsWith("content://", ignoreCase = true)) {
                                        val mapped = mappedReaderUri(source.scopeKey)
                                        when {
                                            mapped == null -> source.scopeKey
                                            mapped.startsWith("pending://", ignoreCase = true) -> mapped
                                            else -> {
                                                val targetFileName = targetEpubByUri[mapped]?.fileName
                                                    ?: backupEpubByUri[source.scopeKey]?.fileName
                                                if (!targetFileName.isNullOrBlank()) {
                                                    com.omnitrack.app.data.reader.ReaderTextReplacer
                                                        .normalizeBookRuleKey(targetFileName)
                                                } else mapped
                                            }
                                        }
                                    } else source.scopeKey
                                    val row = source.copy(scopeKey = mappedScope)
                                    if (restoreMode == BackupRestoreMode.MERGE) {
                                        val key = "${row.scopeKey}|${row.originalText}|${row.isTtsFilter}|${row.isRegex}|${row.caseSensitive}"
                                        val id = database.readerReplaceRuleDao().upsert(row.copy(id = ruleKeys[key] ?: 0L))
                                        ruleKeys[key] = id
                                    } else {
                                        replaceRuleBuf.add(row)
                                        flushIfFull(replaceRuleBuf) { database.readerReplaceRuleDao().upsertAll(it) }
                                    }
                                }
                            }
                        }
                    }

                    flushIfFull(categoryBuf, force = true) { database.categoryDao().insertAll(it) }
                    flushIfFull(groupBuf, force = true) { database.libraryGroupDao().insertAllGroups(it) }
                    flushIfFull(mediaBuf, force = true) { database.mediaDao().insertAll(it) }
                    flushGroupItemsFiltered(force = true)
                    if (skippedOrphanGroupItems > 0) {
                        AppLogger.w("BackupManager", "restoreBackup skipped $skippedOrphanGroupItems orphaned libraryGroupItems")
                    }
                    AppLogger.i(
                        "BackupManager",
                        "restore merge summary: media=$restoredMediaCount categories=$restoredCategoryCount groups=${restoredGroupIds.size} skippedUnmatchedReaderOrChildren=$skippedUnmatchedChildren"
                    )
                    flushIfFull(epProgressBuf, force = true) { database.episodeProgressDao().insertOrUpdateAll(it) }
                    flushIfFull(comicBuf, force = true) { database.comicIssueDao().insertIssues(it) }
                    flushIfFull(fanficBuf, force = true) { database.fanficChapterDao().insertChapters(it) }
                    flushIfFull(vnBuf, force = true) { database.vnRouteDao().insertRoutes(it) }
                    flushIfFull(gameBuf, force = true) { database.gameEntryDao().insertEntries(it) }
                    flushIfFull(bookBuf, force = true) { database.bookEntryDao().insertEntries(it) }
                    flushIfFull(quoteBuf, force = true) { database.bookQuoteDao().insertQuotes(it) }
                    flushIfFull(seasonBuf, force = true) { database.seasonMetaDao().upsertAll(it) }
                    flushIfFull(epubBuf, force = true) { database.localEpubDao().upsertAll(it) }
                    if (restoreMode == BackupRestoreMode.MERGE && restoredMappedUrisByTargetMediaId.isNotEmpty()) {
                        val toDetach = findEpubRowsToDetachOnMerge(
                            existingTargetEpubs = targetEpubsBeforeRestore,
                            restoredMappedUrisByTargetMediaId = restoredMappedUrisByTargetMediaId,
                            allRestoredMappedUris = allRestoredMappedUris
                        )
                        if (toDetach.isNotEmpty()) {
                            database.localEpubDao().upsertAll(toDetach)
                            AppLogger.i(
                                "BackupManager",
                                "MERGE reconcile detached ${toDetach.size} stale local EPUB volume attachment(s)"
                            )
                        }
                    }
                    flushIfFull(bookmarkBuf, force = true) { database.readerBookmarkDao().upsertAll(it) }
                    flushIfFull(highlightBuf, force = true) { database.readerHighlightDao().upsertAll(it) }
                    flushIfFull(sessionBuf, force = true) { database.readerSessionDao().upsertAll(it) }
                    flushIfFull(pendingPosBuf, force = true) { database.readerPendingPositionDao().upsertAll(it) }
                    flushIfFull(replaceRuleBuf, force = true) { database.readerReplaceRuleDao().upsertAll(it) }
                    backupToTargetMediaIds = backupMediaIdToTargetId.toMap()
                }
            }

            if (options.includeLibrary && hasRestoredDb) {
                fun remapOrClearLocalArt(rawPath: String?, targetMediaId: Long? = null): String? {
                    val raw = rawPath?.trim()?.takeIf { it.isNotBlank() } ?: return rawPath
                    if (raw == "NONE" ||
                        raw.startsWith("http://", ignoreCase = true) ||
                        raw.startsWith("https://", ignoreCase = true) ||
                        raw.startsWith("content://", ignoreCase = true)
                    ) {
                        return rawPath
                    }
                    val stripped = if (raw.startsWith("file://", ignoreCase = true)) {
                        raw.substring("file://".length)
                    } else {
                        raw
                    }
                    val originalFile = File(stripped)
                    val archiveMediaId = originalFile.name.substringBefore('_').toLongOrNull()
                    val ownsExtractedCustom = targetMediaId != null && targetMediaId in backupToTargetMediaIds.values &&
                        archiveMediaId?.let { backupToTargetMediaIds[it] == targetMediaId } == true
                    val extractedCustomFile = if (ownsExtractedCustom) restoredCustomArtworkByArchiveName[originalFile.name] else null
                    val existing = extractedCustomFile ?: originalFile.takeIf { it.exists() }
                        ?: if (restoreMode == BackupRestoreMode.REPLACE) File(customDir, originalFile.name) else originalFile
                    val prefixId = existing.name.substringBefore('_').toLongOrNull()
                    val mappedId = prefixId?.let { backupToTargetMediaIds[it] }
                    if (extractedCustomFile != null && targetMediaId != null && mappedId == targetMediaId && mappedId != prefixId && existing.exists()) {
                        val renamedName = "${mappedId}_${existing.name.substringAfter('_')}"
                        var mappedFile = File(customDir, renamedName)
                        if (mappedFile.exists()) {
                            val ext = mappedFile.extension.takeIf { it.isNotBlank() }?.let { ".$it" }.orEmpty()
                            mappedFile = File(customDir, "${mappedId}_restored_${System.currentTimeMillis()}$ext")
                        }
                        existing.copyTo(mappedFile, overwrite = false)
                        existing.delete()
                        restoredCustomArtworkByArchiveName[originalFile.name] = mappedFile
                        return mappedFile.absolutePath
                    }
                    if ((extractedCustomFile != null || originalFile.exists()) && existing.exists() && existing.length() > 0L) {
                        return if (existing == originalFile) rawPath else existing.absolutePath
                    }
                    val customCandidate = File(customDir, existing.name)
                    if (restoreMode == BackupRestoreMode.REPLACE && customCandidate.exists() && customCandidate.length() > 0L) {
                        return customCandidate.absolutePath
                    }
                    val epubCandidate = File(epubCoverDir, existing.name)
                    return if (epubCandidate.exists() && epubCandidate.length() > 0L) {
                        epubCandidate.absolutePath
                    } else {
                        null
                    }
                }
                for (mediaItem in database.mediaDao().getAllMediaOnce()) {
                    val nextCover = remapOrClearLocalArt(mediaItem.customCoverPath, mediaItem.id)
                    val nextBanner = remapOrClearLocalArt(mediaItem.customBannerPath, mediaItem.id)
                    val nextMainCover = if (mediaItem.coverUrl.isNotBlank() &&
                        !mediaItem.coverUrl.startsWith("http://", ignoreCase = true) &&
                        !mediaItem.coverUrl.startsWith("https://", ignoreCase = true) &&
                        !mediaItem.coverUrl.startsWith("content://", ignoreCase = true)
                    ) {
                        remapOrClearLocalArt(mediaItem.coverUrl, mediaItem.id).orEmpty()
                    } else {
                        mediaItem.coverUrl
                    }
                    if (nextCover != mediaItem.customCoverPath ||
                        nextBanner != mediaItem.customBannerPath ||
                        nextMainCover != mediaItem.coverUrl
                    ) {
                        database.mediaDao().updateMedia(
                            mediaItem.copy(
                                coverUrl = nextMainCover,
                                customCoverPath = nextCover,
                                customBannerPath = nextBanner
                            )
                        )
                    }
                }
                val remappedEpubs = database.localEpubDao().getAllOnce().mapNotNull { epub ->
                    val nextPath = remapOrClearLocalArt(epub.coverPath, epub.mediaId)
                    if (nextPath != epub.coverPath) epub.copy(coverPath = nextPath) else null
                }
                if (remappedEpubs.isNotEmpty()) {
                    database.localEpubDao().upsertAll(remappedEpubs)
                }
                com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(null)
            }

            coverCache.refreshIndex()
            com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(null)

            if (hasRestoredDb) {
                PendingEpubRelinkStore.saveEntries(
                    context = context,
                    entries = pendingRelinks,
                    replace = restoreMode == BackupRestoreMode.REPLACE
                )
                if (pendingRelinks.isNotEmpty()) {
                    AppLogger.i("BackupManager", "Saved ${pendingRelinks.size} pending EPUB relink(s) for next folder sync")
                }
                // Attach reader data staged as pending:// during the merge to scanned
                // books immediately (filename/title/stem), instead of waiting for a
                // rescan, reader open, or the next app-start heal pass. Ambiguous
                // duplicate matches stay staged until the right copy is opened.
                runCatching {
                    MediaRepository(
                        mediaDao = database.mediaDao(),
                        categoryDao = database.categoryDao(),
                        localEpubDao = database.localEpubDao(),
                        readerBookmarkDao = database.readerBookmarkDao(),
                        readerHighlightDao = database.readerHighlightDao(),
                        readerSessionDao = database.readerSessionDao(),
                        readerReplaceRuleDao = database.readerReplaceRuleDao(),
                        readerPendingPositionDao = database.readerPendingPositionDao()
                    ).claimPendingReaderDataForAllLocalBooks()
                }.onFailure { err ->
                    AppLogger.w("BackupManager", "Post-restore pending claim failed: ${err.message}")
                }
            }

            val prefsDump = if (prefsBytes != null) {
                runCatching {
                    json.decodeFromString<OmniPreferencesDump>(String(prefsBytes!!, StandardCharsets.UTF_8))
                }.getOrNull()
            } else null

            val tokensDump = if (tokensBytes != null) {
                runCatching {
                    json.decodeFromString<OmniTrackerTokensDump>(String(tokensBytes!!, StandardCharsets.UTF_8))
                }.getOrNull()
            } else null

            var restoredSettings = false
            var restoredCredentials = false

            if ((options.includeSettings && prefsDump != null) || (options.includeCredentials && (tokensDump != null || prefsDump != null))) {
                val knownBooleanKeys = setOf(
                    "ai_semantic_search_enabled",
                    "poster_card_landscape",
                    "poster_card_hide_labels",
                    "poster_always_landscape_clearlogo",
                    "poster_card_depth_enabled",
                    "poster_card_depth_posters",
                    "poster_card_depth_continue_watching",
                    "poster_card_depth_episodes",
                    "poster_card_depth_cast",
                    "poster_card_depth_trailers",
                    "mdblist_tracker_enabled",
                    "calendar_hide_dropped_on_hold",
                    "local_epub_filter_by_moon_shelf",
                    "show_external_launch_button",
                    "lib_filter_groups_only",
                    "lib_filter_local_epubs_only",
                    "prompt_categories_on_add",
                    "prompt_group_on_add",
                    "prompt_categories_in_queue",
                    "prompt_group_in_queue"
                )
                val knownIntKeys = setOf(
                    "poster_card_width_dp",
                    "poster_card_corner_radius_dp",
                    "poster_card_depth_edge_strength",
                    "poster_card_depth_sheen_strength",
                    "poster_card_depth_edge_coverage",
                    "vn_spoiler_level"
                )
                val knownFloatKeys = setOf("episode_layout_scale")

                context.dataStore.edit { prefs ->
                    if (options.includeSettings && prefsDump != null) {
                        prefs.asMap().keys.toList().forEach { k ->
                            if (!isSensitiveCredentialKey(k.name)) {
                                prefs.remove(k)
                            }
                        }
                        if (prefsDump.typedEntries.isNotEmpty()) {
                            for (entry in prefsDump.typedEntries) {
                                val key = entry.key
                                if (isSensitiveCredentialKey(key)) continue
                                when {
                                    entry.type == "STRING_SET" -> {
                                        prefs[stringSetPreferencesKey(key)] = (entry.stringSet ?: emptyList()).toSet()
                                    }
                                    key in knownBooleanKeys || entry.type == "BOOLEAN" -> {
                                        prefs[booleanPreferencesKey(key)] = entry.value.toBoolean()
                                    }
                                    key in knownIntKeys || entry.type == "INT" -> {
                                        entry.value.toIntOrNull()?.let { prefs[intPreferencesKey(key)] = it }
                                    }
                                    key in knownFloatKeys || entry.type == "FLOAT" -> {
                                        entry.value.toFloatOrNull()?.let { prefs[floatPreferencesKey(key)] = it }
                                    }
                                    entry.type == "LONG" -> {
                                        entry.value.toLongOrNull()?.let { prefs[longPreferencesKey(key)] = it }
                                    }
                                    else -> {
                                        prefs[stringPreferencesKey(key)] = entry.value
                                    }
                                }
                            }
                        } else {
                            for ((key, value) in prefsDump.entries) {
                                if (isSensitiveCredentialKey(key)) continue
                                when {
                                    key in knownBooleanKeys || value.equals("true", ignoreCase = true) || value.equals("false", ignoreCase = true) -> {
                                        prefs[booleanPreferencesKey(key)] = value.toBoolean()
                                    }
                                    key in knownIntKeys || key.endsWith("_dp") || key.endsWith("_strength") || key.endsWith("_coverage") -> {
                                        value.toIntOrNull()?.let { prefs[intPreferencesKey(key)] = it }
                                            ?: run { prefs[stringPreferencesKey(key)] = value }
                                    }
                                    key in knownFloatKeys || key.endsWith("_scale") -> {
                                        value.toFloatOrNull()?.let { prefs[floatPreferencesKey(key)] = it }
                                            ?: run { prefs[stringPreferencesKey(key)] = value }
                                    }
                                    else -> {
                                        prefs[stringPreferencesKey(key)] = value
                                    }
                                }
                            }
                        }
                        restoredSettings = true
                        // Mirror restored image disk cache limit into Coil's startup SharedPreferences
                        // so the restored budget takes effect on next launch without touching the slider.
                        val restoredCacheMb = prefs[intPreferencesKey("image_disk_cache_limit_mb")]
                        if (restoredCacheMb != null) {
                            PreferenceManager.mirrorImageDiskCacheLimitMbSync(context, restoredCacheMb)
                        }
                    }

                    if (options.includeCredentials) {
                        val legacyTyped = prefsDump?.typedEntries?.filter { isSensitiveCredentialKey(it.key) }.orEmpty()
                        val legacyMap = prefsDump?.entries?.filterKeys { isSensitiveCredentialKey(it) }.orEmpty()
                        val v2Payload = tokensDump?.takeIf { it.formatVersion == 2 }?.encryptedPayload

                        val decryptedV2Map: Map<String, String>? = if (!v2Payload.isNullOrBlank()) {
                            val pw = credentialsPassword?.trim().orEmpty()
                            if (pw.isBlank()) {
                                throw IllegalArgumentException("Enter the backup password to decrypt credentials")
                            }
                            val decryptedJson = TrackerTokenManager.decryptWithPassword(v2Payload, pw.toCharArray())
                                ?: throw IllegalArgumentException("Incorrect backup password — could not decrypt credentials")
                            json.decodeFromString<Map<String, String>>(decryptedJson)
                        } else null

                        val isPlainV3 = tokensDump?.formatVersion == 3
                        val tokenEntries = tokensDump?.encryptedTokens.orEmpty()
                        if (decryptedV2Map != null || tokenEntries.isNotEmpty() || legacyTyped.isNotEmpty() || legacyMap.isNotEmpty()) {
                            prefs.asMap().keys.toList().forEach { k ->
                                if (isSensitiveCredentialKey(k.name)) {
                                    prefs.remove(k)
                                }
                            }
                            fun storeRestoredCredential(k: String, rawVal: String, isAlreadyPlain: Boolean) {
                                val finalVal = if (TrackerTokenManager.isEncryptedTokenKey(k)) {
                                    val plain = if (isAlreadyPlain) rawVal else TrackerTokenManager.decrypt(rawVal)
                                    if (!plain.isNullOrBlank()) TrackerTokenManager.encrypt(plain) else null
                                } else rawVal
                                if (!finalVal.isNullOrBlank()) {
                                    prefs[stringPreferencesKey(k)] = finalVal
                                }
                            }
                            for ((key, value) in legacyMap) {
                                storeRestoredCredential(key, value, isAlreadyPlain = false)
                            }
                            for (entry in legacyTyped) {
                                storeRestoredCredential(entry.key, entry.value, isAlreadyPlain = false)
                            }
                            for ((key, value) in tokenEntries) {
                                storeRestoredCredential(key, value, isAlreadyPlain = isPlainV3)
                            }
                            decryptedV2Map?.forEach { (key, plainVal) ->
                                storeRestoredCredential(key, plainVal, isAlreadyPlain = true)
                            }
                            restoredCredentials = true
                        }
                    }
                }

                rehydrateCaches(context)
            }

            AppLogger.i(
                "BackupManager",
                "restoreBackup completed: items=$restoredMediaCount cats=$restoredCategoryCount eps=$restoredEpisodeCount comics=$restoredComicCount settings=$restoredSettings creds=$restoredCredentials art=$restoredArtworkCount"
            )
            RestoreResult(
                success = true,
                mediaCount = restoredMediaCount,
                categoryCount = restoredCategoryCount,
                episodeProgressCount = restoredEpisodeCount,
                comicIssueCount = restoredComicCount,
                restoredSettings = restoredSettings,
                restoredCredentials = restoredCredentials,
                restoredArtworkCount = restoredArtworkCount
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.e("BackupManager", "restoreBackup failed: ${e.message}", e)
            RestoreResult(
                success = false,
                errorMessage = e.message ?: "Failed to restore .omnibk backup"
            )
        } finally {
            BackgroundWorkGate.isBackupActive = false
            runCatching { tempRestoreDbFile?.delete() }
        }
    }

    private suspend fun rehydrateCaches(context: Context) {
        val pm = PreferenceManager(context)
        PreferenceManager.cachedPreferredTitleLanguage = pm.preferredTitleLanguage.first()
        PreferenceManager.cachedVnSpoilerLevel = pm.vnSpoilerLevel.first()
        PreferenceManager.cachedVnNsfwFilterMode = pm.vnNsfwFilterMode.first()
        PreferenceManager.cachedShowHeroTitleLogos = pm.showHeroTitleLogos.first()
        PreferenceManager.cachedHeroClearLogos = pm.heroClearLogoCache.first()
        PreferenceManager.cachedTmdbApiKey = pm.tmdbApiKey.first()
        PreferenceManager.cachedSteamGridDbApiKey = pm.steamGridDbApiKey.first()
        PreferenceManager.cachedIgdbClientId = pm.igdbClientId.first()
        PreferenceManager.cachedIgdbClientSecret = pm.igdbClientSecret.first()
        PreferenceManager.cachedComicVineApiKey = pm.comicVineApiKey.first()
        PreferenceManager.cachedMetronUsername = pm.metronUsername.first()
        PreferenceManager.cachedMetronPassword = pm.metronPassword.first()
        PreferenceManager.cachedMdblistApiKey = pm.mdblistApiKey.first()
        PreferenceManager.cachedMdblistTrackerEnabled = pm.mdblistTrackerEnabled.first()
        PreferenceManager.cachedWatchProviderRegion = pm.watchProviderRegion.first()
        PreferenceManager.cachedCategoryAssignments = pm.categoryAssignments.first()
        PreferenceManager.cachedGroupGlobalDefaults = pm.groupGlobalDefaults.first()
        PreferenceManager.cachedPerGroupViewSettings = pm.perGroupViewSettings.first()

        TrackerAccountVerifier.customTraktClientId = pm.customTraktClientId.first()
        TrackerAccountVerifier.customTraktClientSecret = pm.customTraktClientSecret.first()
        TrackerAccountVerifier.customMalClientId = pm.customMalClientId.first()
        TrackerAccountVerifier.customSimklClientId = pm.customSimklClientId.first()
        TrackerAccountVerifier.customSimklClientSecret = pm.customSimklClientSecret.first()
        TrackerAccountVerifier.customMdblistClientId = pm.customMdblistClientId.first()

        val restoredTokens = TrackerTokenManager(context).tokens.first()
        TrackerTokenManager.cachedHardcoverToken = restoredTokens.hardcoverToken.orEmpty().trim()
        PreferenceManager.cachedMdblistAccessToken = restoredTokens.mdblistToken.orEmpty().trim()
    }

    private fun isAlreadyCompressedMediaFile(file: File, assumeCompressedIfNoExt: Boolean): Boolean {
        val ext = file.extension.lowercase(Locale.US)
        if (ext.isEmpty()) return assumeCompressedIfNoExt
        return when (ext) {
            "jpg", "jpeg", "png", "webp", "avif", "gif", "heic", "heif" -> true
            "json", "txt", "xml", "svg", "bmp", "csv", "html", "css" -> false
            else -> assumeCompressedIfNoExt
        }
    }

    private fun writeZipEntry(zipOut: ZipOutputStream, name: String, data: ByteArray) {
        val entry = ZipEntry(name)
        zipOut.putNextEntry(entry)
        zipOut.write(data)
        zipOut.closeEntry()
    }

    private fun sha256(input: String): String =
        sha256Bytes(input.toByteArray(StandardCharsets.UTF_8))

    private fun sha256Bytes(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(bytes)
        return hash.joinToString("") { "%02x".format(it) }
    }
}
