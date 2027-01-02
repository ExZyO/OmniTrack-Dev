package com.omnitrack.app.data.repository

import com.omnitrack.app.data.db.dao.AudiobookBookmarkDao
import com.omnitrack.app.data.db.dao.BookEntryDao
import com.omnitrack.app.data.db.dao.BookQuoteDao
import com.omnitrack.app.data.db.dao.CategoryDao
import com.omnitrack.app.data.db.dao.ComicIssueDao
import com.omnitrack.app.data.db.dao.EpisodeProgressDao
import com.omnitrack.app.data.db.dao.FanficChapterDao
import com.omnitrack.app.data.db.dao.GameEntryDao
import com.omnitrack.app.data.db.dao.LibraryGroupDao
import com.omnitrack.app.data.db.dao.LocalAudiobookDao
import com.omnitrack.app.data.db.dao.LocalEpubDao
import com.omnitrack.app.data.db.dao.MediaDao
import com.omnitrack.app.data.db.dao.ReaderBookmarkDao
import com.omnitrack.app.data.db.dao.ReaderHighlightDao
import com.omnitrack.app.data.db.dao.ReaderPendingPositionDao
import com.omnitrack.app.data.db.dao.ReaderReplaceRuleDao
import com.omnitrack.app.data.db.dao.ReaderSessionDao
import com.omnitrack.app.data.db.dao.SeasonMetaDao
import com.omnitrack.app.data.db.dao.SyncQueueDao
import com.omnitrack.app.data.db.dao.VnRouteDao
import com.omnitrack.app.data.db.dto.MediaCardSummary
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

// Split from MediaRepository.kt (pure move, no behaviour change).

internal suspend fun MediaRepository.deduplicateAllReaderDataImpl(): MediaRepository.ReaderDeduplicationResult {
    val hlRemoved = deduplicateReaderHighlights()
    val bmRemoved = deduplicateReaderBookmarks()
    val ssRemoved = deduplicateReaderSessions()
    val rrRemoved = deduplicateReaderReplaceRules()
    return MediaRepository.ReaderDeduplicationResult(
        highlightsRemoved = hlRemoved,
        bookmarksRemoved = bmRemoved,
        sessionsRemoved = ssRemoved,
        replaceRulesRemoved = rrRemoved
    )
}

internal suspend fun MediaRepository.deduplicateReaderBookmarksImpl(): Int {
    val dao = readerBookmarkDao ?: return 0
    val toDelete = ArrayList<Long>()
    val bestByKey = HashMap<String, ReaderBookmarkEntity>()
    var afterId = Long.MIN_VALUE
    val pageSize = 500
    while (true) {
        val page = dao.getPageAfterId(afterId, pageSize)
        if (page.isEmpty()) break
        for (bm in page) {
            val key = "${bm.epubUri}|${bm.chapterIndex}|${bm.blockIndex}|${bm.scrollOffsetPx}|${bm.snippet.trim().lowercase()}"
            val prev = bestByKey[key]
            if (prev == null) {
                bestByKey[key] = bm
            } else if (bm.id > prev.id) {
                toDelete.add(prev.id)
                bestByKey[key] = bm
            } else {
                toDelete.add(bm.id)
            }
        }
        val lastId = page.last().id
        if (page.size < pageSize || lastId <= afterId) break
        afterId = lastId
    }
    toDelete.chunked(400).forEach { dao.deleteByIds(it) }
    return toDelete.size
}

internal suspend fun MediaRepository.deduplicateReaderSessionsImpl(): Int {
    val dao = readerSessionDao ?: return 0
    val toDelete = ArrayList<Long>()
    val bestByKey = HashMap<String, ReaderSessionEntity>()
    val mergedUpdates = HashMap<Long, ReaderSessionEntity>()
    var afterId = Long.MIN_VALUE
    val pageSize = 500
    while (true) {
        val page = dao.getPageAfterId(afterId, pageSize)
        if (page.isEmpty()) break
        for (ss in page) {
            val key = "${ss.epubUri}|${ss.dateEpochDay}"
            val prev = bestByKey[key]
            if (prev == null) {
                bestByKey[key] = ss
            } else {
                val keep = if (ss.id > prev.id) ss else prev
                val drop = if (ss.id > prev.id) prev else ss
                val currentKeep = mergedUpdates[keep.id] ?: keep
                val currentDrop = mergedUpdates.remove(drop.id) ?: drop
                val maxDur = maxOf(currentKeep.durationSeconds, currentDrop.durationSeconds)
                val maxWords = maxOf(currentKeep.wordsRead, currentDrop.wordsRead)
                val maxPct = maxOf(currentKeep.progressPercent, currentDrop.progressPercent)
                val avgWpm = if (maxDur >= 10 && maxWords > 0) {
                    ((maxWords.toDouble() / maxDur.toDouble()) * 60.0).toInt().coerceIn(40, 1500)
                } else maxOf(currentKeep.avgWpm, currentDrop.avgWpm)
                mergedUpdates[keep.id] = currentKeep.copy(
                    durationSeconds = maxDur,
                    wordsRead = maxWords,
                    avgWpm = avgWpm,
                    progressPercent = maxPct,
                    updatedAtMs = maxOf(currentKeep.updatedAtMs, currentDrop.updatedAtMs)
                )
                bestByKey[key] = keep
                toDelete.add(drop.id)
            }
        }
        val lastId = page.last().id
        if (page.size < pageSize || lastId <= afterId) break
        afterId = lastId
    }
    if (mergedUpdates.isNotEmpty()) {
        mergedUpdates.values.chunked(250).forEach { dao.upsertAll(it) }
    }
    toDelete.chunked(400).forEach { dao.deleteByIds(it) }
    return toDelete.size
}

internal suspend fun MediaRepository.deduplicateReaderReplaceRulesImpl(): Int {
    val dao = readerReplaceRuleDao ?: return 0
    val rules = dao.getAllOnce()
    if (rules.isEmpty()) return 0
    val toDelete = ArrayList<Long>()
    val bestByKey = HashMap<String, ReaderReplaceRuleEntity>(rules.size)
    for (rule in rules) {
        val key = "${rule.scopeKey}|${rule.isTtsFilter}|${rule.isRegex}|${rule.caseSensitive}|${rule.originalText}|${rule.replacementText}"
        val prev = bestByKey[key]
        if (prev == null) {
            bestByKey[key] = rule
        } else {
            val keepNew = when {
                rule.isEnabled && !prev.isEnabled -> true
                !rule.isEnabled && prev.isEnabled -> false
                else -> rule.id < prev.id
            }
            if (keepNew) {
                toDelete.add(prev.id)
                bestByKey[key] = rule
            } else {
                toDelete.add(rule.id)
            }
        }
    }
    toDelete.chunked(400).forEach { dao.deleteByIds(it) }
    return toDelete.size
}

internal fun MediaRepository.observeReaderSessionsImpl(epubUri: String): Flow<List<ReaderSessionEntity>> =
    (readerSessionDao?.observeForEpub(epubUri) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getReaderSessionsOnceImpl(epubUri: String): List<ReaderSessionEntity> =
    readerSessionDao?.getForEpubOnce(epubUri).orEmpty()

internal suspend fun MediaRepository.recordReaderSessionImpl(
    epubUri: String,
    durationSecondsDelta: Int,
    wordsReadDelta: Int,
    progressPercent: Float
) {
    val dao = readerSessionDao ?: return
    if (durationSecondsDelta <= 0 && wordsReadDelta <= 0) return
    val epochDay = System.currentTimeMillis() / 86_400_000L
    val existing = dao.getForEpubAndDay(epubUri, epochDay)
    val totalSec = (existing?.durationSeconds ?: 0) + durationSecondsDelta.coerceAtLeast(0)
    val totalWords = (existing?.wordsRead ?: 0) + wordsReadDelta.coerceAtLeast(0)
    val avgWpm = if (totalSec >= 10 && totalWords > 0) {
        ((totalWords.toDouble() / totalSec.toDouble()) * 60.0).toInt().coerceIn(40, 1500)
    } else {
        existing?.avgWpm ?: 0
    }
    dao.upsert(
        ReaderSessionEntity(
            id = existing?.id ?: 0L,
            epubUri = epubUri,
            dateEpochDay = epochDay,
            durationSeconds = totalSec,
            wordsRead = totalWords,
            avgWpm = avgWpm,
            progressPercent = progressPercent.coerceIn(0f, 100f),
            updatedAtMs = System.currentTimeMillis()
        )
    )
}

internal fun MediaRepository.observeChildGroupsImpl(parentId: Long): Flow<List<LibraryGroupEntity>> =
    (libraryGroupDao?.observeChildGroups(parentId) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.createOrGetLibraryGroupImpl(name: String, parentGroupId: Long? = null): Long {
    val dao = libraryGroupDao ?: return 0L
    val trimmed = name.trim()
    val existing = dao.getAllGroupsOnce().firstOrNull {
        it.name.equals(trimmed, ignoreCase = true) && it.parentGroupId == parentGroupId
    }
    if (existing != null) return existing.id
    return dao.insertGroup(
        LibraryGroupEntity(
            name = trimmed,
            parentGroupId = parentGroupId
        )
    )
}

internal suspend fun MediaRepository.assignMediaIdsToLibraryGroupImpl(groupId: Long, mediaIds: List<Long>) {
    if (groupId <= 0L || mediaIds.isEmpty()) return
    libraryGroupDao?.assignMediaIdsToGroup(groupId, mediaIds)
}

internal fun MediaRepository.observeLocalEpubsForMediaImpl(mediaId: Long): Flow<List<LocalEpubFileEntity>> =
    (localEpubDao?.observeForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getLocalEpubsForMediaOnceImpl(mediaId: Long): List<LocalEpubFileEntity> =
    localEpubDao?.getForMediaOnce(mediaId).orEmpty()

internal suspend fun MediaRepository.getLocalEpubsForFolderOnceImpl(folderId: String): List<LocalEpubFileEntity> =
    localEpubDao?.getForFolderOnce(folderId).orEmpty()

internal suspend fun MediaRepository.getAllLocalEpubsOnceImpl(): List<LocalEpubFileEntity> =
    localEpubDao?.getAllOnce().orEmpty()

internal suspend fun MediaRepository.upsertLocalEpubsImpl(items: List<LocalEpubFileEntity>) {
    if (items.isNotEmpty()) localEpubDao?.upsertAll(items)
}

internal suspend fun MediaRepository.deleteLocalEpubsForFolderImpl(folderId: String) {
    stageReaderDataForRemovedEpubs(localEpubDao?.getForFolderOnce(folderId).orEmpty())
    localEpubDao?.deleteByFolder(folderId)
}

internal suspend fun MediaRepository.deleteLocalEpubsByUrisImpl(uris: List<String>) {
    if (uris.isEmpty()) return
    val uriSet = uris.toHashSet()
    stageReaderDataForRemovedEpubs(
        localEpubDao?.getAllOnce()?.filter { it.uri in uriSet }.orEmpty()
    )
    localEpubDao?.deleteByUris(uris)
}

internal suspend fun MediaRepository.reassignLocalEpubsMediaIdImpl(oldMediaId: Long, newMediaId: Long) {
    localEpubDao?.reassignMediaId(oldMediaId, newMediaId)
}

internal suspend fun MediaRepository.updateLocalEpubVolumeLabelImpl(uri: String, label: String?, sortKey: Float?) {
    localEpubDao?.updateVolumeLabel(uri, label, sortKey)
}

internal suspend fun MediaRepository.updateLocalEpubMoonProgressImpl(uri: String, percent: Float?) {
    localEpubDao?.updateMoonProgressPercent(uri, percent)
}

internal suspend fun MediaRepository.updateLocalEpubSortOrdersImpl(orderedUris: List<String>) {
    orderedUris.forEachIndexed { idx, uri ->
        localEpubDao?.updateManualSortOrder(uri, idx)
    }
}

internal suspend fun MediaRepository.reassignSingleLocalEpubImpl(uri: String, newMediaId: Long) {
    localEpubDao?.reassignSingleUriMediaId(uri, newMediaId)
}

internal suspend fun MediaRepository.deleteLocalEpubByUriImpl(uri: String) {
    localEpubDao?.getByUri(uri)?.let { stageReaderDataForRemovedEpubs(listOf(it)) }
    localEpubDao?.deleteByUri(uri)
}

internal suspend fun MediaRepository.getLocalEpubByUriImpl(uri: String): LocalEpubFileEntity? =
    localEpubDao?.getByUri(uri)

internal suspend fun MediaRepository.updateLocalEpubPinStateImpl(uri: String, isPinned: Boolean) {
    localEpubDao?.updatePinState(uri, isPinned)
}

internal suspend fun MediaRepository.updateLocalEpubReaderPositionImpl(
    uri: String,
    chapterIndex: Int,
    blockIndex: Int,
    scrollOffsetPx: Int,
    progressPercent: Float,
    lastOpenedMs: Long = System.currentTimeMillis(),
    // null keeps the stored Readium locator; pass JSON to replace it.
    locatorJson: String? = null
) {
    localEpubDao?.updateReaderPosition(
        uri = uri,
        chapterIndex = chapterIndex,
        blockIndex = blockIndex,
        scrollOffsetPx = scrollOffsetPx,
        progressPercent = progressPercent,
        lastOpenedMs = lastOpenedMs,
        locatorJson = locatorJson
    )
}

internal suspend fun MediaRepository.updateReaderEngineOverrideImpl(uri: String, engineOverride: Int?) {
    localEpubDao?.updateReaderEngineOverride(uri, engineOverride)
}

internal suspend fun MediaRepository.clearAllReaderEngineOverridesImpl() {
    localEpubDao?.clearAllReaderEngineOverrides()
}

internal suspend fun MediaRepository.getReaderEngineOverrideImpl(uri: String): Int? =
    localEpubDao?.getByUri(uri)?.readerEngineOverride

internal suspend fun MediaRepository.updateLocalEpubWordCountAndPathImpl(uri: String, wordCount: Int?, readablePath: String?) {
    localEpubDao?.updateWordCountAndPath(uri, wordCount, readablePath)
}

internal suspend fun MediaRepository.updateLocalEpubProgressSettingsImpl(
    uri: String,
    progressMode: String,
    chapterOffset: Int,
    manualProgressLocked: Boolean
) {
    localEpubDao?.updateProgressSettings(uri, progressMode, chapterOffset, manualProgressLocked)
}

internal fun MediaRepository.observeReaderBookmarksImpl(epubUri: String): Flow<List<ReaderBookmarkEntity>> =
    (readerBookmarkDao?.observeForEpub(epubUri) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getReaderBookmarksOnceImpl(epubUri: String): List<ReaderBookmarkEntity> =
    readerBookmarkDao?.getForEpubOnce(epubUri).orEmpty()

internal suspend fun MediaRepository.getAllReaderBookmarksOnceImpl(): List<ReaderBookmarkEntity> =
    readerBookmarkDao?.getAllOnce().orEmpty()

internal suspend fun MediaRepository.insertReaderBookmarkImpl(bookmark: ReaderBookmarkEntity): Long {
    val keys = bookmarkTombstoneKeys(bookmark)
    if (keys.isNotEmpty() && com.omnitrack.app.data.preferences.PreferenceManager.cachedDeletedReaderAnnotationKeys.any { it in keys }) {
        runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager.removeDeletedReaderAnnotationKeys(keys) }
    }
    return readerBookmarkDao?.insert(bookmark) ?: -1L
}

internal suspend fun MediaRepository.deleteReaderBookmarkByIdImpl(id: Long) {
    val existing = runCatching { readerBookmarkDao?.getByIdOnce(id) }.getOrNull()
    if (existing != null) {
        val keys = bookmarkTombstoneKeys(existing)
        if (keys.isNotEmpty()) {
            runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager.addDeletedReaderAnnotationKeys(keys) }
        }
    }
    readerBookmarkDao?.deleteById(id)
}

internal fun MediaRepository.getFanficChaptersImpl(mediaId: Long): Flow<List<FanficChapterEntity>> =
    (fanficChapterDao?.getChaptersForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getFanficChaptersOnceImpl(mediaId: Long): List<FanficChapterEntity> =
    fanficChapterDao?.getChaptersForMediaOnce(mediaId) ?: emptyList()

internal suspend fun MediaRepository.insertFanficChapterImpl(chapter: FanficChapterEntity): Long? =
    fanficChapterDao?.insertChapter(chapter)

internal suspend fun MediaRepository.insertFanficChaptersImpl(chapters: List<FanficChapterEntity>) {
    if (chapters.isNotEmpty()) fanficChapterDao?.insertChapters(chapters)
}

internal suspend fun MediaRepository.updateFanficChapterImpl(chapter: FanficChapterEntity) {
    fanficChapterDao?.updateChapter(chapter)
}

internal suspend fun MediaRepository.deleteFanficChapterByIdImpl(chapterId: Long) {
    fanficChapterDao?.deleteChapterById(chapterId)
}

internal suspend fun MediaRepository.upsertFanficChaptersPreservingReadStateImpl(
    mediaId: Long,
    incomingChapters: List<FanficChapterEntity>
) {
    val dao = fanficChapterDao ?: return
    if (mediaId <= 0L || incomingChapters.isEmpty()) return
    val existing = dao.getChaptersForMediaOnce(mediaId)
    val byUrl = existing.filter { !it.chapterUrl.isNullOrBlank() }.associateBy { it.chapterUrl!!.trim() }
    val byKey = existing.associateBy { it.category to it.chapterNumber }

    val merged = incomingChapters.mapIndexed { idx, inc ->
        val old = inc.chapterUrl?.trim()?.let { byUrl[it] } ?: byKey[inc.category to inc.chapterNumber]
        inc.copy(
            id = old?.id ?: 0L,
            mediaId = mediaId,
            isRead = old?.isRead ?: inc.isRead,
            readAtMs = old?.readAtMs ?: inc.readAtMs,
            userRating = old?.userRating ?: inc.userRating,
            userNote = old?.userNote ?: inc.userNote,
            isBookmarked = old?.isBookmarked ?: inc.isBookmarked,
            sortOrder = if (inc.sortOrder != 0) inc.sortOrder else idx
        )
    }
    dao.deleteChaptersForMedia(mediaId)
    dao.insertChapters(merged)
}

internal fun MediaRepository.getComicIssuesImpl(mediaId: Long): Flow<List<ComicIssueEntity>> =
    (comicIssueDao?.getIssuesForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getComicIssuesOnceImpl(mediaId: Long): List<ComicIssueEntity> =
    comicIssueDao?.getIssuesForMediaOnce(mediaId) ?: emptyList()

internal suspend fun MediaRepository.insertComicIssueImpl(issue: ComicIssueEntity): Long? = comicIssueDao?.insertIssue(issue)

internal suspend fun MediaRepository.insertComicIssuesImpl(issues: List<ComicIssueEntity>) {
    if (issues.isNotEmpty()) comicIssueDao?.insertIssues(issues)
}

internal suspend fun MediaRepository.updateComicIssueImpl(issue: ComicIssueEntity) {
    comicIssueDao?.updateIssue(issue)
}

internal suspend fun MediaRepository.deleteComicIssueByIdImpl(issueId: Long) {
    comicIssueDao?.deleteIssueById(issueId)
}

internal fun MediaRepository.getBookEntriesImpl(mediaId: Long): Flow<List<BookEntryEntity>> =
    (bookEntryDao?.getEntriesForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getBookEntriesOnceImpl(mediaId: Long): List<BookEntryEntity> =
    bookEntryDao?.getEntriesForMediaOnce(mediaId) ?: emptyList()

internal suspend fun MediaRepository.insertBookEntryImpl(entry: BookEntryEntity): Long? = bookEntryDao?.insertEntry(entry)

internal suspend fun MediaRepository.insertBookEntriesImpl(entries: List<BookEntryEntity>) {
    if (entries.isNotEmpty()) bookEntryDao?.insertEntries(entries)
}

internal suspend fun MediaRepository.updateBookEntryImpl(entry: BookEntryEntity) {
    bookEntryDao?.updateEntry(entry)
}

internal suspend fun MediaRepository.deleteBookEntryByIdImpl(entryId: Long) {
    bookEntryDao?.deleteEntryById(entryId)
}

internal fun MediaRepository.getBookQuotesImpl(mediaId: Long): Flow<List<BookQuoteEntity>> =
    (bookQuoteDao?.getQuotesForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getBookQuotesOnceImpl(mediaId: Long): List<BookQuoteEntity> =
    bookQuoteDao?.getQuotesForMediaOnce(mediaId) ?: emptyList()

internal suspend fun MediaRepository.insertBookQuoteImpl(quote: BookQuoteEntity): Long? = bookQuoteDao?.insertQuote(quote)

internal suspend fun MediaRepository.insertBookQuotesImpl(quotes: List<BookQuoteEntity>) {
    if (quotes.isNotEmpty()) bookQuoteDao?.insertQuotes(quotes)
}

internal suspend fun MediaRepository.updateBookQuoteImpl(quote: BookQuoteEntity) {
    bookQuoteDao?.updateQuote(quote)
}

internal suspend fun MediaRepository.deleteBookQuoteByIdImpl(quoteId: Long) {
    bookQuoteDao?.deleteQuoteById(quoteId)
}

internal fun MediaRepository.getGameEntriesImpl(mediaId: Long): Flow<List<GameEntryEntity>> =
    (gameEntryDao?.getEntriesForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getGameEntriesOnceImpl(mediaId: Long): List<GameEntryEntity> =
    gameEntryDao?.getEntriesForMediaOnce(mediaId) ?: emptyList()

internal suspend fun MediaRepository.insertGameEntryImpl(entry: GameEntryEntity): Long? = gameEntryDao?.insertEntry(entry)

internal suspend fun MediaRepository.insertGameEntriesImpl(entries: List<GameEntryEntity>) {
    if (entries.isNotEmpty()) gameEntryDao?.insertEntries(entries)
}

internal suspend fun MediaRepository.updateGameEntryImpl(entry: GameEntryEntity) {
    gameEntryDao?.updateEntry(entry)
}

internal suspend fun MediaRepository.deleteGameEntryByIdImpl(entryId: Long) {
    gameEntryDao?.deleteEntryById(entryId)
}

internal fun MediaRepository.getVnRoutesImpl(mediaId: Long): Flow<List<VnRouteEntity>> =
    (vnRouteDao?.getRoutesForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getVnRoutesOnceImpl(mediaId: Long): List<VnRouteEntity> =
    vnRouteDao?.getRoutesForMediaOnce(mediaId) ?: emptyList()

internal suspend fun MediaRepository.insertVnRouteImpl(route: VnRouteEntity): Long? = vnRouteDao?.insertRoute(route)

internal suspend fun MediaRepository.insertVnRoutesImpl(routes: List<VnRouteEntity>) {
    if (routes.isNotEmpty()) vnRouteDao?.insertRoutes(routes)
}

internal suspend fun MediaRepository.updateVnRouteImpl(route: VnRouteEntity) {
    vnRouteDao?.updateRoute(route)
}

internal suspend fun MediaRepository.deleteVnRouteByIdImpl(routeId: Long) {
    vnRouteDao?.deleteRouteById(routeId)
}

internal fun MediaRepository.getEpisodeProgressImpl(mediaId: Long): Flow<List<EpisodeProgressEntity>> =
    (episodeProgressDao?.getProgressForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getEpisodeProgressOnceImpl(mediaId: Long): List<EpisodeProgressEntity> =
    episodeProgressDao?.getAllProgressForMediaOnce(mediaId) ?: emptyList()

internal suspend fun MediaRepository.markEpisodesWatchedAdditiveImpl(mediaId: Long, episodes: List<Pair<Int, Int>>) {
    if (episodeProgressDao == null || mediaId <= 0L || episodes.isEmpty()) return
    val now = System.currentTimeMillis()
    val existingMap = episodeProgressDao.getAllProgressForMediaOnce(mediaId)
        .associateBy { it.seasonNumber to it.episodeNumber }
    val toUpsert = episodes.distinct().mapNotNull { (s, e) ->
        val existing = existingMap[s to e]
        if (existing?.isWatched == true) {
            null
        } else {
            EpisodeProgressEntity(
                mediaId = mediaId,
                seasonNumber = s,
                episodeNumber = e,
                isWatched = true,
                watchedAtMs = existing?.watchedAtMs ?: now,
                userRating = existing?.userRating,
                userNote = existing?.userNote,
                isBookmarked = existing?.isBookmarked ?: false,
                customLabel = existing?.customLabel
            )
        }
    }
    if (toUpsert.isNotEmpty()) {
        episodeProgressDao.insertOrUpdateAll(toUpsert)
    }
}

internal suspend fun MediaRepository.findLinkedChildrenImpl(parentId: Long): List<MediaItemEntity> =
    if (parentId <= 0L) emptyList() else mediaDao.findLinkedChildren(parentId)

internal suspend fun MediaRepository.updateLinkedParentImpl(id: Long, parentId: Long?, seasonNumber: Int?) {
    if (id > 0L) mediaDao.updateLinkedParent(id, parentId, seasonNumber)
}

internal fun MediaRepository.observeSeasonMetaImpl(mediaId: Long): Flow<List<SeasonMetaEntity>> =
    (seasonMetaDao?.observeForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getSeasonMetaOnceImpl(mediaId: Long): List<SeasonMetaEntity> =
    seasonMetaDao?.getForMediaOnce(mediaId).orEmpty()

internal suspend fun MediaRepository.upsertSeasonMetaImpl(mediaId: Long, seasonNumber: Int, rating: Float?, note: String?) {
    if (seasonMetaDao == null || mediaId <= 0L) return
    val normalizedNote = note?.trim()?.takeIf { it.isNotBlank() }
    seasonMetaDao.upsert(
        SeasonMetaEntity(
            mediaId = mediaId,
            seasonNumber = seasonNumber,
            userRating = rating,
            userNote = normalizedNote,
            updatedAtMs = System.currentTimeMillis()
        )
    )
}

internal fun MediaRepository.observeCrossMediumEditionsImpl(groupId: String?): Flow<List<MediaItemEntity>> =
    if (groupId.isNullOrBlank()) emptyFlow() else mediaDao.observeByCrossMediumGroup(groupId).distinctUntilChanged()

internal suspend fun MediaRepository.linkCrossMediumEditionsImpl(primaryId: Long, targetId: Long): String? {
    if (primaryId <= 0L || targetId <= 0L || primaryId == targetId) return null
    val a = mediaDao.getMediaByIdOnce(primaryId) ?: return null
    val b = mediaDao.getMediaByIdOnce(targetId) ?: return null
    val existingGroup = a.crossMediumGroupId?.takeIf { it.isNotBlank() }
        ?: b.crossMediumGroupId?.takeIf { it.isNotBlank() }
    val groupId = existingGroup ?: "grp_${minOf(a.id, b.id)}_${System.currentTimeMillis()}"
    if (a.crossMediumGroupId != groupId) {
        mediaDao.updateCrossMediumGroupId(a.id, groupId)
    }
    val oldBGroup = b.crossMediumGroupId?.takeIf { it.isNotBlank() && it != groupId }
    if (oldBGroup != null) {
        val siblings = mediaDao.getByCrossMediumGroupOnce(oldBGroup)
        siblings.forEach { s -> mediaDao.updateCrossMediumGroupId(s.id, groupId) }
    } else {
        mediaDao.updateCrossMediumGroupId(b.id, groupId)
    }
    return groupId
}

internal suspend fun MediaRepository.unlinkCrossMediumEditionImpl(itemId: Long) {
    if (itemId <= 0L) return
    val item = mediaDao.getMediaByIdOnce(itemId) ?: return
    val groupId = item.crossMediumGroupId?.takeIf { it.isNotBlank() } ?: return
    mediaDao.updateCrossMediumGroupId(itemId, null)
    val remaining = mediaDao.getByCrossMediumGroupOnce(groupId)
    if (remaining.size <= 1) {
        remaining.forEach { r -> mediaDao.updateCrossMediumGroupId(r.id, null) }
    }
}

internal suspend fun MediaRepository.findMediaByAnilistIdsImpl(ids: List<Long>): List<MediaItemEntity> =
    if (ids.isEmpty()) emptyList() else mediaDao.findByAnilistIds(ids.distinct())

internal suspend fun MediaRepository.findMediaByMalIdsImpl(ids: List<Long>): List<MediaItemEntity> =
    if (ids.isEmpty()) emptyList() else mediaDao.findByMalIds(ids.distinct())

internal fun MediaRepository.getWatchedTimestampsSinceImpl(sinceMs: Long): Flow<List<Long>> =
    (episodeProgressDao?.getWatchedTimestampsSince(sinceMs) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.setEpisodeWatchedImpl(mediaId: Long, seasonNumber: Int, episodeNumber: Int, isWatched: Boolean) {
    if (episodeProgressDao == null) return
    val existing = episodeProgressDao.getEpisodeProgressOnce(mediaId, seasonNumber, episodeNumber)
    val entity = EpisodeProgressEntity(
        mediaId = mediaId,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        isWatched = isWatched,
        watchedAtMs = if (isWatched) (existing?.watchedAtMs ?: System.currentTimeMillis()) else null,
        userRating = existing?.userRating,
        userNote = existing?.userNote,
        isBookmarked = existing?.isBookmarked ?: false,
        customLabel = existing?.customLabel
    )
    episodeProgressDao.insertOrUpdate(entity)
}

internal suspend fun MediaRepository.setMultipleEpisodesWatchedImpl(mediaId: Long, episodes: List<Pair<Int, Int>>, isWatched: Boolean) {
    if (episodeProgressDao == null) return
    val now = System.currentTimeMillis()
    val existingMap = episodeProgressDao.getAllProgressForMediaOnce(mediaId)
        .associateBy { it.seasonNumber to it.episodeNumber }
    val list = episodes.map { (s, e) ->
        val existing = existingMap[s to e]
        EpisodeProgressEntity(
            mediaId = mediaId,
            seasonNumber = s,
            episodeNumber = e,
            isWatched = isWatched,
            watchedAtMs = if (isWatched) (existing?.watchedAtMs ?: now) else null,
            userRating = existing?.userRating,
            userNote = existing?.userNote,
            isBookmarked = existing?.isBookmarked ?: false,
            customLabel = existing?.customLabel
        )
    }
    episodeProgressDao.insertOrUpdateAll(list)
}

internal suspend fun MediaRepository.updateEpisodeMetadataImpl(
    mediaId: Long,
    seasonNumber: Int,
    episodeNumber: Int,
    userRating: Float?,
    userNote: String?,
    isBookmarked: Boolean,
    customLabel: String?,
    isNoteSpoiler: Boolean? = null
) {
    if (episodeProgressDao == null || mediaId <= 0L) return
    val existing = episodeProgressDao.getEpisodeProgressOnce(mediaId, seasonNumber, episodeNumber)
    val entity = EpisodeProgressEntity(
        mediaId = mediaId,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        isWatched = existing?.isWatched ?: false,
        watchedAtMs = existing?.watchedAtMs,
        userRating = userRating,
        userNote = userNote?.trim()?.takeIf { it.isNotBlank() },
        isNoteSpoiler = isNoteSpoiler ?: existing?.isNoteSpoiler ?: false,
        isBookmarked = isBookmarked,
        customLabel = customLabel?.trim()?.takeIf { it.isNotBlank() }
    )
    episodeProgressDao.insertOrUpdate(entity)
}

internal fun MediaRepository.getAllMediaImpl(): Flow<List<MediaItemEntity>> = mediaDao.getAllMedia().distinctUntilChanged()

internal fun MediaRepository.getAllMediaSummariesImpl(): Flow<List<MediaCardSummary>> = mediaDao.getAllMediaSummaries().distinctUntilChanged()

internal fun MediaRepository.getMediaByIdImpl(id: Long): Flow<MediaItemEntity?> = mediaDao.getMediaById(id).distinctUntilChanged()

internal suspend fun MediaRepository.getMediaByIdOnceImpl(id: Long): MediaItemEntity? = mediaDao.getMediaByIdOnce(id)

internal suspend fun MediaRepository.getAllMediaOnceImpl(): List<MediaItemEntity> = mediaDao.getAllMediaOnce()
