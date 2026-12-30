package com.omnitrack.app.data.backup

import android.content.Context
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
import com.omnitrack.app.data.db.entity.VnRouteEntity
import com.omnitrack.app.util.AppLogger
import java.io.File
import java.util.Locale

internal data class BackupDbRestoreSummary(
    val mediaCount: Int,
    val categoryCount: Int,
    val episodeCount: Int,
    val comicCount: Int,
    val backupToTargetMediaIds: Map<Long, Long>
)

internal class BackupDbRestoreState(
    val context: Context,
    val database: OmniTrackDatabase,
    val options: BackupModuleOptions,
    val restoreMode: BackupRestoreMode,
    val dumpPresence: BackupDumpPresence,
    val targetEpubsBeforeRestore: List<LocalEpubFileEntity>,
    val epubMapCtx: BackupEpubMappingContext,
    val stagedFilesDir: File?,
    val readerNoteImagesDir: File,
    val pendingRelinks: MutableList<PendingEpubRelinkEntry>,
    val batchSize: Int = 500,
    val targetAudiobookByUri: Map<String, LocalAudiobookEntity>,
    val audiobookBookmarkKeys: MutableMap<String, Long>,
    val targetGroupsForMerge: MutableList<LibraryGroupEntity>,
    val targetMediaForLookup: MutableList<MediaItemEntity>,
    val targetByLocalUri: MutableMap<String, MediaItemEntity>,
    val bookmarkKeys: MutableMap<String, Long>,
    val highlightKeys: MutableMap<String, Long>,
    val sessionKeys: MutableMap<String, Long>,
    val ruleKeys: MutableMap<String, Long>,
    val comicIds: MutableMap<String, Long>,
    val fanficIds: MutableMap<String, Long>,
    val vnIds: MutableMap<String, Long>,
    val gameIds: MutableMap<String, Long>,
    val bookIds: MutableMap<String, Long>,
    val quoteIds: MutableMap<String, Long>,
    val syncKeys: MutableSet<String>
) {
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

    val restoredMediaIds = HashSet<Long>(4096)
    val restoredGroupIds = HashSet<Long>(256)
    val backupMediaIdToTargetId = HashMap<Long, Long>()
    val backupGroupIdToTargetId = HashMap<Long, Long>()
    val backupCategoryIdToTargetId = HashMap<Long, Long>()
    val claimedMergeTargetMediaIds = HashSet<Long>()
    val restoredMappedUrisByTargetMediaId = HashMap<Long, MutableSet<String>>()
    val allRestoredMappedUris = HashSet<String>()

    var restoredMediaCount = 0
    var restoredCategoryCount = 0
    var restoredEpisodeCount = 0
    var restoredComicCount = 0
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

    fun canReadUri(rawUri: String): Boolean =
        OmniBackupManager.restoreCanReadUriImpl(context = context, rawUri = rawUri)

    fun mappedReaderUri(uri: String): String? = OmniBackupManager.restoreMappedReaderUriImpl(
        uri = uri,
        context = context,
        backupEpubUriToTargetUri = epubMapCtx.backupEpubUriToTargetUri,
        restoreMode = restoreMode,
        targetEpubByUri = epubMapCtx.targetEpubByUri,
        backupEpubByUri = epubMapCtx.backupEpubByUri
    )

    fun highlightKey(h: ReaderHighlightEntity): String = OmniBackupManager.restoreHighlightKeyImpl(h = h)
    fun childKey(vararg parts: String): String = OmniBackupManager.restoreChildKeyImpl(parts = parts)

    suspend fun <T> flushIfFull(buf: ArrayList<T>, force: Boolean = false, writer: suspend (List<T>) -> Unit) {
        if (buf.isNotEmpty() && (force || buf.size >= batchSize)) {
            writer(buf.toList())
            buf.clear()
        }
    }

    suspend fun flushGroupItemsFiltered(force: Boolean = false) {
        if (groupItemBuf.isNotEmpty() && (force || groupItemBuf.size >= batchSize)) {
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

    suspend fun flushAllFinalBuffers() {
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
            val toDetach = OmniBackupManager.findEpubRowsToDetachOnMerge(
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
    }

    suspend fun handleArrayEnd(finishedField: String) {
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

    fun toSummary(): BackupDbRestoreSummary = BackupDbRestoreSummary(
        mediaCount = restoredMediaCount,
        categoryCount = restoredCategoryCount,
        episodeCount = restoredEpisodeCount,
        comicCount = restoredComicCount,
        backupToTargetMediaIds = backupMediaIdToTargetId.toMap()
    )
}

internal suspend fun clearBackupTablesForReplaceIfNeeded(
    database: OmniTrackDatabase,
    options: BackupModuleOptions,
    restoreMode: BackupRestoreMode,
    dumpPresence: BackupDumpPresence
) {
    if (options.includeLibrary && restoreMode == BackupRestoreMode.REPLACE) {
        database.libraryGroupDao().deleteAllMemberships()
        database.libraryGroupDao().deleteAllGroups()
        database.mediaDao().deleteAllMedia()
        database.categoryDao().deleteAllCategories()
        database.syncQueueDao().clearQueue()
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
}

internal suspend fun createBackupDbRestoreState(
    context: Context,
    database: OmniTrackDatabase,
    options: BackupModuleOptions,
    restoreMode: BackupRestoreMode,
    dumpPresence: BackupDumpPresence,
    targetEpubsBeforeRestore: List<LocalEpubFileEntity>,
    epubMapCtx: BackupEpubMappingContext,
    stagedFilesDir: File?,
    readerNoteImagesDir: File,
    pendingRelinks: MutableList<PendingEpubRelinkEntry>
): BackupDbRestoreState {
    fun childKey(vararg parts: String): String = OmniBackupManager.restoreChildKeyImpl(parts = parts)
    val targetMedia = if (restoreMode == BackupRestoreMode.MERGE) database.mediaDao().getAllMediaOnce() else emptyList()
    return BackupDbRestoreState(
        context = context,
        database = database,
        options = options,
        restoreMode = restoreMode,
        dumpPresence = dumpPresence,
        targetEpubsBeforeRestore = targetEpubsBeforeRestore,
        epubMapCtx = epubMapCtx,
        stagedFilesDir = stagedFilesDir,
        readerNoteImagesDir = readerNoteImagesDir,
        pendingRelinks = pendingRelinks,
        targetAudiobookByUri = database.localAudiobookDao().getAllOnce().associateBy { it.uri },
        audiobookBookmarkKeys = database.audiobookBookmarkDao().getAllOnce()
            .associate { "${it.audiobookUri}|${it.positionMs}|${it.createdAtMs}" to it.id }
            .toMutableMap(),
        targetGroupsForMerge = if (restoreMode == BackupRestoreMode.MERGE) {
            database.libraryGroupDao().getAllGroupsOnce().toMutableList()
        } else mutableListOf(),
        targetMediaForLookup = targetMedia.toMutableList(),
        targetByLocalUri = targetMedia.mapNotNull { m -> m.localEpubUri?.let { it to m } }.toMap().toMutableMap(),
        bookmarkKeys = database.readerBookmarkDao().getAllOnce()
            .associate { "${it.epubUri}|${it.chapterIndex}|${it.blockIndex}|${it.createdAtMs}" to it.id }
            .toMutableMap(),
        highlightKeys = database.readerHighlightDao().getAllOnce()
            .associate { OmniBackupManager.restoreHighlightKeyImpl(it) to it.id }
            .toMutableMap(),
        sessionKeys = database.readerSessionDao().getAllOnce()
            .associate { "${it.epubUri}|${it.dateEpochDay}" to it.id }
            .toMutableMap(),
        ruleKeys = database.readerReplaceRuleDao().getAllOnce()
            .associate { "${it.scopeKey}|${it.originalText}|${it.isTtsFilter}|${it.isRegex}|${it.caseSensitive}" to it.id }
            .toMutableMap(),
        comicIds = if (restoreMode == BackupRestoreMode.MERGE) {
            database.comicIssueDao().getAllIssuesOnce().associate {
                childKey(it.mediaId.toString(), it.entryType.lowercase(Locale.ROOT), it.issueNumber.trim().lowercase(Locale.ROOT)) to it.id
            }.toMutableMap()
        } else mutableMapOf(),
        fanficIds = if (restoreMode == BackupRestoreMode.MERGE) {
            database.fanficChapterDao().getAllChaptersOnce().associate {
                childKey(it.mediaId.toString(), it.chapterNumber.toString(), it.category.lowercase(Locale.ROOT)) to it.id
            }.toMutableMap()
        } else mutableMapOf(),
        vnIds = if (restoreMode == BackupRestoreMode.MERGE) {
            database.vnRouteDao().getAllRoutesOnce().associate {
                childKey(it.mediaId.toString(), it.routeName.trim().lowercase(Locale.ROOT), it.routeType.lowercase(Locale.ROOT)) to it.id
            }.toMutableMap()
        } else mutableMapOf(),
        gameIds = if (restoreMode == BackupRestoreMode.MERGE) {
            database.gameEntryDao().getAllEntriesOnce().associate {
                childKey(it.mediaId.toString(), it.entryName.trim().lowercase(Locale.ROOT), it.entryType.lowercase(Locale.ROOT), it.igdbExpansionId?.toString().orEmpty()) to it.id
            }.toMutableMap()
        } else mutableMapOf(),
        bookIds = if (restoreMode == BackupRestoreMode.MERGE) {
            database.bookEntryDao().getAllEntriesOnce().associate {
                childKey(it.mediaId.toString(), it.entryName.trim().lowercase(Locale.ROOT), it.entryType.lowercase(Locale.ROOT)) to it.id
            }.toMutableMap()
        } else mutableMapOf(),
        quoteIds = if (restoreMode == BackupRestoreMode.MERGE) {
            database.bookQuoteDao().getAllQuotesOnce().associate {
                childKey(it.mediaId.toString(), it.quoteText.trim().lowercase(Locale.ROOT), it.locationRef.orEmpty().trim().lowercase(Locale.ROOT), it.createdAtMs.toString()) to it.id
            }.toMutableMap()
        } else mutableMapOf(),
        syncKeys = database.syncQueueDao().getPendingTasksSnapshot()
            .mapTo(HashSet()) { "${it.mediaId}|${it.trackerType}|${it.action}|${it.timestamp}" }
    )
}
