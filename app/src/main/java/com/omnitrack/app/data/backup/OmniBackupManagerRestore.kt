package com.omnitrack.app.data.backup

import android.content.Context
import androidx.room.withTransaction
import com.omnitrack.app.data.cache.CoverCache
import com.omnitrack.app.data.db.OmniTrackDatabase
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
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Locale

internal suspend fun OmniBackupManager.restoreBackupImpl(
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
    var stagedFilesDir: File? = null
    var restoreDbSha256: String? = null
    BackgroundWorkGate.isBackupActive = true
    try {
        onProgress?.invoke("Reading backup archive…", 0.08f)
        AppLogger.i(
            "BackupManager",
            "restoreBackup start: mode=$restoreMode lib=${options.includeLibrary}, sub=${options.includeSubEntries}, settings=${options.includeSettings}, creds=${options.includeCredentials}, customArt=${options.includeCustomArtwork}, cachedArt=${options.includeCachedCovers}"
        )
        val archive = restoreReadArchiveImpl(
            context = context,
            inputStream = inputStream,
            options = options,
            restoreMode = restoreMode,
            coverCache = coverCache,
            credentialsPassword = credentialsPassword,
            onProgress = onProgress
        )
        var manifestBytes = archive.manifestBytes
        val prefsBytes = archive.prefsBytes
        val tokensBytes = archive.tokensBytes
        stagedFilesDir = archive.stagedFilesDir
        val customDir = archive.customDir
        val epubCoverDir = archive.epubCoverDir
        val audiobookCoverDir = archive.audiobookCoverDir
        val readerNoteImagesDir = archive.readerNoteImagesDir
        val cacheDir = archive.cacheDir
        tempRestoreDbFile = archive.tempRestoreDbFile
        restoreDbSha256 = archive.restoreDbSha256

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
        val wantsDbRestore = options.includeLibrary || options.includeSubEntries
        if (wantsDbRestore && restoreMode == BackupRestoreMode.REPLACE && (dbFileToRestore == null || !dbFileToRestore.exists())) {
            return@withContext RestoreResult(
                success = false,
                errorMessage = "Full Replace aborted: database_dump.json is missing from the backup archive"
            )
        }
        if (dbFileToRestore != null && dbFileToRestore.exists() && wantsDbRestore) {
            if (dbFileToRestore.length() < 10L) {
                return@withContext RestoreResult(
                    success = false,
                    errorMessage = "Restore aborted: backup database dump is empty or truncated"
                )
            }
            val calculatedChecksum = restoreDbSha256.orEmpty()
            if (manifest.databaseChecksumSha256.isNotBlank() && manifest.databaseChecksumSha256 != calculatedChecksum) {
                return@withContext RestoreResult(
                    success = false,
                    errorMessage = "Integrity check failed: database checksum does not match manifest"
                )
            }
            if (restoreMode == BackupRestoreMode.REPLACE && manifest.databaseChecksumSha256.isBlank()) {
                return@withContext RestoreResult(
                    success = false,
                    errorMessage = "Full Replace requires a verified backup checksum — use Merge mode or create a new backup first"
                )
            }
        }

        // Validate encrypted credentials password BEFORE mutating Room DB or live artwork/sidecar files.
        val prevalidatedV2Credentials = prevalidateRestoredCredentialsImpl(
            options = options,
            tokensBytes = tokensBytes,
            credentialsPassword = credentialsPassword
        )

        var restoredMediaCount = 0
        var restoredCategoryCount = 0
        var restoredEpisodeCount = 0
        var restoredComicCount = 0
        var hasRestoredDb = false
        var backupToTargetMediaIds: Map<Long, Long> = emptyMap()
        val pendingRelinks = ArrayList<PendingEpubRelinkEntry>()

        if (dbFileToRestore != null && dbFileToRestore.exists() && wantsDbRestore) {
            onProgress?.invoke("Verifying backup contents…", 0.50f)
            val dumpPresence = try {
                prescanBackupDumpImpl(dbFileToRestore, json)
            } catch (e: Exception) {
                return@withContext RestoreResult(
                    success = false,
                    errorMessage = "Restore aborted: ${e.message ?: "backup database dump is corrupted or truncated"}"
                )
            }
            if (restoreMode == BackupRestoreMode.REPLACE) {
                val validationError = validateReplaceRestorePrecondition(
                    dbDumpExists = true,
                    dbDumpSizeBytes = dbFileToRestore.length(),
                    expectedChecksumSha256 = manifest.databaseChecksumSha256,
                    actualChecksumSha256 = restoreDbSha256.orEmpty(),
                    manifestMediaCount = manifest.mediaCount,
                    manifestCategoryCount = manifest.categoryCount,
                    parsedMediaCount = dumpPresence.parsedMediaCount,
                    parsedCategoryCount = dumpPresence.parsedCategoryCount
                )
                if (validationError != null) {
                    return@withContext RestoreResult(success = false, errorMessage = validationError)
                }
            }
            onProgress?.invoke("Restoring database…", 0.55f)
            hasRestoredDb = true
            val targetEpubsBeforeRestore = database.localEpubDao().getAllOnce()
            val epubMapCtx = buildBackupEpubMappingImpl(context, dumpPresence.backupEpubs, targetEpubsBeforeRestore)
            val targetEpubByUri = epubMapCtx.targetEpubByUri
            val backupEpubByUri = epubMapCtx.backupEpubByUri
            val backupLocalBookMediaIds = epubMapCtx.backupLocalBookMediaIds
            val backupEpubUriToTargetUri = epubMapCtx.backupEpubUriToTargetUri
            val backupEpubUriToTargetFolderId = epubMapCtx.backupEpubUriToTargetFolderId
            fun canReadUri(rawUri: String): Boolean = restoreCanReadUriImpl(context = context, rawUri = rawUri)
            fun mappedReaderUri(uri: String): String? = restoreMappedReaderUriImpl(
                uri = uri,
                context = context,
                backupEpubUriToTargetUri = backupEpubUriToTargetUri,
                restoreMode = restoreMode,
                targetEpubByUri = targetEpubByUri,
                backupEpubByUri = backupEpubByUri
            )
            val batchSize = 500
            database.withTransaction {
                if (options.includeLibrary && restoreMode == BackupRestoreMode.REPLACE) {
                    database.libraryGroupDao().deleteAllMemberships()
                    database.libraryGroupDao().deleteAllGroups()
                    database.mediaDao().deleteAllMedia()
                    database.categoryDao().deleteAllCategories()
                    database.syncQueueDao().clearQueue()
                    // Only wipe reader & audiobook tables when the backup actually carries them
                    // (protects existing reader data when restoring older public backups), and unlink
                    // stale mediaIds on preserved rows so they never attach to wrong restored titles.
                    if (dumpPresence.hasLocalEpubs) database.localEpubDao().deleteAll()
                    else database.localEpubDao().unlinkAllMediaIds()
                    if (dumpPresence.hasBookmarks) database.readerBookmarkDao().deleteAll()
                    if (dumpPresence.hasHighlights) database.readerHighlightDao().deleteAll()
                    if (dumpPresence.hasSessions) database.readerSessionDao().deleteAll()
                    if (dumpPresence.hasPendingPositions) database.readerPendingPositionDao().deleteAll()
                    if (dumpPresence.hasReplaceRules) database.readerReplaceRuleDao().deleteAll()
                    if (dumpPresence.hasAudiobooks) database.localAudiobookDao().deleteAll()
                    else database.localAudiobookDao().unlinkAll()
                    if (dumpPresence.hasAudiobookBookmarks) database.audiobookBookmarkDao().deleteAll()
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
                val audiobookBuf = ArrayList<LocalAudiobookEntity>(batchSize)
                val audiobookBookmarkBuf = ArrayList<AudiobookBookmarkEntity>(batchSize)
                val targetAudiobookByUri = database.localAudiobookDao().getAllOnce().associateBy { it.uri }
                val audiobookBookmarkKeys = database.audiobookBookmarkDao().getAllOnce()
                    .associate { "${it.audiobookUri}|${it.positionMs}|${it.createdAtMs}" to it.id }
                    .toMutableMap()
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
                fun highlightKey(h: ReaderHighlightEntity): String = restoreHighlightKeyImpl(h = h)
            val bookmarkKeys = database.readerBookmarkDao().getAllOnce().associate { "${it.epubUri}|${it.chapterIndex}|${it.blockIndex}|${it.createdAtMs}" to it.id }.toMutableMap()
                val highlightKeys = database.readerHighlightDao().getAllOnce().associate { highlightKey(it) to it.id }.toMutableMap()
                val sessionKeys = database.readerSessionDao().getAllOnce().associate { "${it.epubUri}|${it.dateEpochDay}" to it.id }.toMutableMap()
                val ruleKeys = database.readerReplaceRuleDao().getAllOnce().associate { "${it.scopeKey}|${it.originalText}|${it.isTtsFilter}|${it.isRegex}|${it.caseSensitive}" to it.id }.toMutableMap()
                fun childKey(vararg parts: String): String = restoreChildKeyImpl(parts = parts)
                val comicIds = if (restoreMode == BackupRestoreMode.MERGE) database.comicIssueDao().getAllIssuesOnce().associate { childKey(it.mediaId.toString(), it.entryType.lowercase(Locale.ROOT), it.issueNumber.trim().lowercase(Locale.ROOT)) to it.id }.toMutableMap() else mutableMapOf()
                val fanficIds = if (restoreMode == BackupRestoreMode.MERGE) database.fanficChapterDao().getAllChaptersOnce().associate { childKey(it.mediaId.toString(), it.chapterNumber.toString(), it.category.lowercase(Locale.ROOT)) to it.id }.toMutableMap() else mutableMapOf()
                val vnIds = if (restoreMode == BackupRestoreMode.MERGE) database.vnRouteDao().getAllRoutesOnce().associate { childKey(it.mediaId.toString(), it.routeName.trim().lowercase(Locale.ROOT), it.routeType.lowercase(Locale.ROOT)) to it.id }.toMutableMap() else mutableMapOf()
                val gameIds = if (restoreMode == BackupRestoreMode.MERGE) database.gameEntryDao().getAllEntriesOnce().associate { childKey(it.mediaId.toString(), it.entryName.trim().lowercase(Locale.ROOT), it.entryType.lowercase(Locale.ROOT), it.igdbExpansionId?.toString().orEmpty()) to it.id }.toMutableMap() else mutableMapOf()
                val bookIds = if (restoreMode == BackupRestoreMode.MERGE) database.bookEntryDao().getAllEntriesOnce().associate { childKey(it.mediaId.toString(), it.entryName.trim().lowercase(Locale.ROOT), it.entryType.lowercase(Locale.ROOT)) to it.id }.toMutableMap() else mutableMapOf()
                val quoteIds = if (restoreMode == BackupRestoreMode.MERGE) database.bookQuoteDao().getAllQuotesOnce().associate { childKey(it.mediaId.toString(), it.quoteText.trim().lowercase(Locale.ROOT), it.locationRef.orEmpty().trim().lowercase(Locale.ROOT), it.createdAtMs.toString()) to it.id }.toMutableMap() else mutableMapOf()
                val syncKeys = database.syncQueueDao().getPendingTasksSnapshot().mapTo(HashSet()) { "${it.mediaId}|${it.trackerType}|${it.action}|${it.timestamp}" }
                var skippedUnmatchedChildren = 0
                var skippedOrphanGroupItems = 0
                var clearedLocalEpubsForSubOnly = options.includeLibrary && dumpPresence.hasLocalEpubs
                var clearedBookmarksForSubOnly = options.includeLibrary && dumpPresence.hasBookmarks
                var clearedHighlightsForSubOnly = options.includeLibrary && dumpPresence.hasHighlights
                var clearedSessionsForSubOnly = options.includeLibrary && dumpPresence.hasSessions
                var clearedPendingPosForSubOnly = options.includeLibrary && dumpPresence.hasPendingPositions
                var clearedReplaceRules = options.includeLibrary && dumpPresence.hasReplaceRules
                var clearedAudiobooksForSubOnly = options.includeLibrary && dumpPresence.hasAudiobooks
                var clearedAudiobookBookmarksForSubOnly = options.includeLibrary && dumpPresence.hasAudiobookBookmarks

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
                                "localAudiobooks" -> flushIfFull(audiobookBuf, force = true) { database.localAudiobookDao().upsertAll(it) }
                                "audiobookBookmarks" -> flushIfFull(audiobookBookmarkBuf, force = true) { database.audiobookBookmarkDao().upsertAll(it) }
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
                                    val imported = if (matched != null && restoreMode == BackupRestoreMode.MERGE) {
                                        mergeMediaItemForRestoreImpl(
                                            existing = matched,
                                            incoming = source,
                                            includeCustomArtwork = options.includeCustomArtwork,
                                            mappedEpubUri = mappedEpubUri
                                        )
                                    } else {
                                        source.copy(
                                            id = targetId,
                                            localEpubUri = matched?.localEpubUri ?: mappedEpubUri,
                                            customCoverPath = if (!options.includeCustomArtwork && matched != null) matched.customCoverPath else source.customCoverPath,
                                            customBannerPath = if (!options.includeCustomArtwork && matched != null) matched.customBannerPath else source.customBannerPath
                                        )
                                    }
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
                                        pendingRelinks.add(source.toPendingEpubRelinkEntry(resolvedMediaId))
                                    }
                                    source.toPendingReaderPositionOrNull()?.let { pendingPos ->
                                        pendingPosBuf.add(pendingPos)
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
                                epubBuf.add(
                                    mergeLocalEpubForRestoreImpl(
                                        existing = targetEpub,
                                        incoming = source,
                                        targetUri = targetUri,
                                        resolvedFolderId = targetEpub?.folderId ?: backupEpubUriToTargetFolderId[source.uri] ?: source.folderId,
                                        resolvedReadablePath = targetEpub?.readablePath ?: source.readablePath,
                                        resolvedMediaId = resolvedMediaId,
                                        restoreMode = restoreMode
                                    )
                                )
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
                                    val stagedNoteImage = imageFile?.let { img ->
                                        stagedFilesDir?.let { stage ->
                                            File(File(stage, "note_images"), img.name)
                                                .takeIf { it.exists() && it.length() > 0L }
                                        }
                                    }
                                    val localImage = imageFile?.takeIf { it.exists() && it.length() > 0L }
                                        ?: imageFile?.let { File(readerNoteImagesDir, it.name).takeIf { file -> file.exists() && file.length() > 0L } }
                                        ?: if (stagedNoteImage != null && imageFile != null) File(readerNoteImagesDir, imageFile.name) else null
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
                            "localAudiobooks" -> if (options.includeLibrary || options.includeSubEntries) {
                                if (restoreMode == BackupRestoreMode.REPLACE && !clearedAudiobooksForSubOnly) {
                                    database.localAudiobookDao().deleteAll()
                                    clearedAudiobooksForSubOnly = true
                                }
                                val source = json.decodeFromString(LocalAudiobookEntity.serializer(), rawElem)
                                val resolvedMediaId = source.mediaId?.let {
                                    backupMediaIdToTargetId[it] ?: if (restoreMode == BackupRestoreMode.REPLACE) it else null
                                }
                                val resolvedEpubUri = source.epubUri?.let { rawEpub ->
                                    backupEpubUriToTargetUri[rawEpub] ?: rawEpub.takeIf { restoreMode == BackupRestoreMode.REPLACE }
                                }
                                audiobookBuf.add(
                                    mergeLocalAudiobookForRestoreImpl(
                                        existing = targetAudiobookByUri[source.uri],
                                        incoming = source,
                                        resolvedMediaId = resolvedMediaId,
                                        resolvedEpubUri = resolvedEpubUri,
                                        restoreMode = restoreMode
                                    )
                                )
                                flushIfFull(audiobookBuf) { database.localAudiobookDao().upsertAll(it) }
                            }
                            "audiobookBookmarks" -> if (options.includeLibrary || options.includeSubEntries) {
                                if (restoreMode == BackupRestoreMode.REPLACE && !clearedAudiobookBookmarksForSubOnly) {
                                    database.audiobookBookmarkDao().deleteAll()
                                    clearedAudiobookBookmarksForSubOnly = true
                                }
                                val source = json.decodeFromString(AudiobookBookmarkEntity.serializer(), rawElem)
                                val mappedMediaId = source.mediaId?.let {
                                    backupMediaIdToTargetId[it] ?: if (restoreMode == BackupRestoreMode.REPLACE) it else null
                                }
                                val row = source.copy(mediaId = mappedMediaId)
                                if (restoreMode == BackupRestoreMode.MERGE) {
                                    val key = "${row.audiobookUri}|${row.positionMs}|${row.createdAtMs}"
                                    val id = database.audiobookBookmarkDao().upsert(row.copy(id = audiobookBookmarkKeys[key] ?: 0L))
                                    audiobookBookmarkKeys[key] = id
                                } else {
                                    audiobookBookmarkBuf.add(row)
                                    flushIfFull(audiobookBookmarkBuf) { database.audiobookBookmarkDao().upsertAll(it) }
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
                flushIfFull(audiobookBuf, force = true) { database.localAudiobookDao().upsertAll(it) }
                flushIfFull(audiobookBookmarkBuf, force = true) { database.audiobookBookmarkDao().upsertAll(it) }
                backupToTargetMediaIds = backupMediaIdToTargetId.toMap()
            }
        }

        // Commit staged artwork & sidecar files only after validation and Room transaction succeed.
        val (restoredArtworkCount, restoredCustomArtworkByArchiveName) = commitStagedRestoreFilesImpl(
            stagedDir = stagedFilesDir,
            restoreMode = restoreMode,
            customDir = customDir,
            epubCoverDir = epubCoverDir,
            audiobookCoverDir = audiobookCoverDir,
            readerNoteImagesDir = readerNoteImagesDir,
            cacheDir = cacheDir,
            filesDir = context.filesDir
        )

        if (options.includeLibrary && hasRestoredDb) {
            restoreRemapLocalArtworkImpl(
                database = database,
                backupToTargetMediaIds = backupToTargetMediaIds,
                restoredCustomArtworkByArchiveName = restoredCustomArtworkByArchiveName,
                restoreMode = restoreMode,
                customDir = customDir,
                epubCoverDir = epubCoverDir,
                audiobookCoverDir = audiobookCoverDir
            )
        }

        coverCache.refreshIndex()
        com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(null)

        if (hasRestoredDb) {
            restorePendingRelinkImpl(
                context = context,
                database = database,
                pendingRelinks = pendingRelinks,
                restoreMode = restoreMode
            )
            runCatching {
                com.omnitrack.app.data.localbooks.LocalEpubLinkHealer.healAllMissingLinks(
                    context = context,
                    database = database
                )
            }
        }

        val (restoredSettings, restoredCredentials) = restorePrefsAndCredentialsImpl(
            context = context,
            options = options,
            restoreMode = restoreMode,
            prefsBytes = prefsBytes,
            tokensBytes = tokensBytes,
            credentialsPassword = credentialsPassword,
            prevalidatedV2Credentials = prevalidatedV2Credentials
        )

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
        runCatching { stagedFilesDir?.deleteRecursively() }
    }
}
