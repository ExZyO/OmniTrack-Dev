package com.omnitrack.app.data.backup

import android.content.Context
import android.os.Build
import com.omnitrack.app.BuildConfig
import com.omnitrack.app.data.cache.CoverCache
import com.omnitrack.app.data.db.OmniTrackDatabase
import com.omnitrack.app.data.preferences.dataStore
import com.omnitrack.app.data.sync.TrackerTokenManager
import com.omnitrack.app.util.AppLogger
import com.omnitrack.app.util.BackgroundWorkGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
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
import kotlinx.serialization.encodeToString
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal fun OmniBackupManager.findMergeTargetMediaImpl(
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

internal fun OmniBackupManager.findEpubRowsToDetachOnMergeImpl(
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

internal suspend fun OmniBackupManager.createBackupImpl(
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
        val localAudiobooks = if (options.includeLibrary || options.includeSubEntries) {
            database.localAudiobookDao().getAllOnce()
        } else emptyList()
        val audiobookBookmarks = if (options.includeLibrary || options.includeSubEntries) {
            database.audiobookBookmarkDao().getAllOnce()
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
                    writer.writeArray("localAudiobooks", LocalAudiobookEntity.serializer(), localAudiobooks)
                    writer.writeArray("audiobookBookmarks", AudiobookBookmarkEntity.serializer(), audiobookBookmarks)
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

        val audiobookCoverDir = File(context.filesDir, "covers/audiobooks")
        val audiobookCoverFiles = if (options.includeCustomArtwork && audiobookCoverDir.exists()) {
            audiobookCoverDir.listFiles()?.filter { it.isFile && it.length() > 0L }.orEmpty()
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

        val subEntriesCount = vnRoutes.size + gameEntries.size + bookEntries.size + bookQuotes.size + fanficChapters.size + localEpubFiles.size + localAudiobooks.size + audiobookBookmarks.size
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
            customArtworkCount = customFiles.size + epubCoverFiles.size + audiobookCoverFiles.size,
            cachedArtworkCount = cachedFiles.size,
            includedModules = options,
            credentialsRequirePassword = options.includeCredentials && !credentialsPassword.isNullOrBlank()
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
            val totalArtFiles = customFiles.size + epubCoverFiles.size + audiobookCoverFiles.size + readerNoteImageFiles.size + cachedFiles.size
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

            for (audioCover in audiobookCoverFiles) {
                writeFileEntry("artwork/audiobooks/${audioCover.name}", audioCover)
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

internal suspend fun OmniBackupManager.inspectBackupImpl(
    inputStream: InputStream,
    sourceName: String? = null,
    fileSizeBytes: Long? = null
): BackupInspectionResult = withContext(Dispatchers.IO) {
    var entryCount = 0
    var currentEntryName: String? = null
    var parsedManifest: OmniBackupManifest? = null
    try {
        var manifestBytes: ByteArray? = null
        var hasDbEntry = false
        var prefsBytes: ByteArray? = null
        var tokensBytes: ByteArray? = null
        var customCount = 0
        var cachedCount = 0
        var isApk = false
        var fastManifestExit = false

        ZipInputStream(BufferedInputStream(inputStream)).use { zipIn ->
            var entry: ZipEntry? = zipIn.nextEntry
            while (entry != null) {
                entryCount++
                val name = normalizeZipEntryName(entry.name)
                currentEntryName = name
                if (name == "AndroidManifest.xml" || name == "classes.dex") {
                    isApk = true
                }
                when {
                    name == "manifest.json" || (manifestBytes == null && name.endsWith("/manifest.json")) -> {
                        manifestBytes = zipIn.readBytes()
                        parsedManifest = runCatching {
                            json.decodeFromString<OmniBackupManifest>(String(manifestBytes!!, StandardCharsets.UTF_8))
                        }.getOrNull()
                        val m = parsedManifest
                        val hasCredsInManifest = m != null && (m.includedModules?.includeCredentials == true || m.credentialsCount > 0)
                        val canFastExitNow = m != null && (!hasCredsInManifest || m.credentialsRequirePassword != null)
                        if (canFastExitNow) {
                            zipIn.closeEntry()
                            // `createBackup` writes manifest.json first — exit immediately when we
                            // already know whether credentials require a password.
                            fastManifestExit = true
                            break
                        }
                    }
                    name == "database_dump.json" || name.endsWith("/database_dump.json") ->
                        // Never buffer huge database_dump.json during inspection.
                        hasDbEntry = true
                    name == "preferences.json" || (prefsBytes == null && name.endsWith("/preferences.json")) ->
                        prefsBytes = zipIn.readBytes()
                    name == "tracker_tokens.json" || (tokensBytes == null && name.endsWith("/tracker_tokens.json")) -> {
                        tokensBytes = zipIn.readBytes()
                        if (parsedManifest != null) {
                            zipIn.closeEntry()
                            // Older backup without manifest.credentialsRequirePassword: we now have
                            // tracker_tokens.json, so skip decompressing artwork entries.
                            fastManifestExit = true
                            break
                        }
                    }
                    (name.startsWith("artwork/custom/") || name.startsWith("artwork/epub/") || name.startsWith("artwork/audiobooks/")) && !entry.isDirectory -> customCount++
                    name.startsWith("artwork/cache/") && !entry.isDirectory -> cachedCount++
                }
                zipIn.closeEntry()
                currentEntryName = null
                entry = zipIn.nextEntry
            }
        }

        if (manifestBytes == null) {
            AppLogger.w(
                "BackupManager",
                "inspectBackup missing manifest.json: size=$fileSizeBytes entries=$entryCount isApk=$isApk"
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

        val manifest = parsedManifest ?: json.decodeFromString<OmniBackupManifest>(String(manifestBytes!!, StandardCharsets.UTF_8))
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
        val requiresPw = manifest.credentialsRequirePassword
            ?: (tokensDump?.formatVersion == 2 && !tokensDump.encryptedPayload.isNullOrBlank())
        val totalCredCount = (tokensDump?.encryptedTokens?.size ?: 0) + legacyCredCount

        val resolvedCustomCount = if (fastManifestExit) manifest.customArtworkCount else maxOf(customCount, manifest.customArtworkCount)
        val resolvedCachedCount = if (fastManifestExit) manifest.cachedArtworkCount else maxOf(cachedCount, manifest.cachedArtworkCount)

        AppLogger.i(
            "BackupManager",
            "inspectBackup valid: v=${manifest.version} app=${manifest.appVersion} items=$mediaCount fastExit=$fastManifestExit"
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
        AppLogger.e("BackupManager", "inspectBackup failed: ${e.javaClass.simpleName}")
        BackupInspectionResult(
            valid = false,
            errorMessage = OmniBackupArchiveVerifier.formatFriendlyArchiveError(
                throwable = e,
                entryName = currentEntryName,
                entryIndex = entryCount,
                estimatedTotalEntries = OmniBackupArchiveVerifier.estimateTotalEntries(parsedManifest),
                sourceName = sourceName
            )
        )
    }
}
