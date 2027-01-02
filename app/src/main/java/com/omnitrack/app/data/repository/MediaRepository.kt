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

// Split: member bodies live in MediaRepositoryPart*.kt as internal extension functions;
// the wrappers below preserve the original API and stored-field order.
class MediaRepository(
    internal val mediaDao: MediaDao,
    internal val categoryDao: CategoryDao,
    internal val syncQueueDao: SyncQueueDao? = null,
    internal val episodeProgressDao: EpisodeProgressDao? = null,
    internal val vnRouteDao: VnRouteDao? = null,
    internal val gameEntryDao: GameEntryDao? = null,
    internal val bookEntryDao: BookEntryDao? = null,
    internal val bookQuoteDao: BookQuoteDao? = null,
    internal val comicIssueDao: ComicIssueDao? = null,
    internal val fanficChapterDao: FanficChapterDao? = null,
    internal val seasonMetaDao: SeasonMetaDao? = null,
    internal val libraryGroupDao: LibraryGroupDao? = null,
    internal val localEpubDao: LocalEpubDao? = null,
    internal val readerBookmarkDao: ReaderBookmarkDao? = null,
    internal val readerHighlightDao: ReaderHighlightDao? = null,
    internal val readerSessionDao: ReaderSessionDao? = null,
    internal val readerReplaceRuleDao: ReaderReplaceRuleDao? = null,
    internal val readerPendingPositionDao: ReaderPendingPositionDao? = null,
    internal val localAudiobookDao: LocalAudiobookDao? = null,
    internal val audiobookBookmarkDao: AudiobookBookmarkDao? = null
) {

    fun observeReaderReplaceRulesForBook(
        bookKey: String,
        isTtsFilter: Boolean = false
    ): Flow<List<ReaderReplaceRuleEntity>> = observeReaderReplaceRulesForBookImpl(bookKey = bookKey, isTtsFilter = isTtsFilter)

    fun observeReaderReplaceRulesForScope(
        scopeKey: String,
        isTtsFilter: Boolean = false
    ): Flow<List<ReaderReplaceRuleEntity>> = observeReaderReplaceRulesForScopeImpl(scopeKey = scopeKey, isTtsFilter = isTtsFilter)

    suspend fun getReaderReplaceRulesForScopeOnce(
        scopeKey: String,
        isTtsFilter: Boolean = false
    ): List<ReaderReplaceRuleEntity> = getReaderReplaceRulesForScopeOnceImpl(scopeKey = scopeKey, isTtsFilter = isTtsFilter)

    suspend fun saveReaderReplaceRulesForScope(
        scopeKey: String,
        isTtsFilter: Boolean,
        rules: List<ReaderReplaceRuleEntity>
    ) = saveReaderReplaceRulesForScopeImpl(scopeKey = scopeKey, isTtsFilter = isTtsFilter, rules = rules)

    suspend fun upsertReaderReplaceRules(rules: List<ReaderReplaceRuleEntity>) = upsertReaderReplaceRulesImpl(rules = rules)

    internal fun tombstoneBookStem(epubUri: String): String = tombstoneBookStemImpl(epubUri = epubUri)

    internal fun bookmarkTombstoneKeys(bm: ReaderBookmarkEntity): List<String> = bookmarkTombstoneKeysImpl(bm = bm)

    internal fun highlightTombstoneKeys(hl: ReaderHighlightEntity): List<String> = highlightTombstoneKeysImpl(hl = hl)

    suspend fun relinkSingleEpubUri(
        oldUri: String,
        newUri: String,
        mediaId: Long,
        newFileName: String? = null
    ) = relinkSingleEpubUriImpl(oldUri = oldUri, newUri = newUri, mediaId = mediaId, newFileName = newFileName)

    suspend fun bulkInsertImportedReaderData(
        bookmarks: List<ReaderBookmarkEntity>,
        highlights: List<ReaderHighlightEntity>,
        sessions: List<ReaderSessionEntity>,
        pendingPositions: List<ReaderPendingPositionEntity>,
        replaceRules: List<ReaderReplaceRuleEntity>
    ) =
        bulkInsertImportedReaderDataImpl(
            bookmarks = bookmarks, highlights = highlights, sessions = sessions, pendingPositions = pendingPositions,
            replaceRules = replaceRules
        )

    internal suspend fun claimBookmarksDeduped(sourceUri: String, targetUri: String): Int = claimBookmarksDedupedImpl(sourceUri = sourceUri, targetUri = targetUri)

    internal suspend fun claimHighlightsDeduped(sourceUri: String, targetUri: String): Int = claimHighlightsDedupedImpl(sourceUri = sourceUri, targetUri = targetUri)

    internal suspend fun claimSessionsDeduped(sourceUri: String, targetUri: String): Int = claimSessionsDedupedImpl(sourceUri = sourceUri, targetUri = targetUri)

    /**
     * Move replace rules from [sourceScopeKey] to [targetScopeKey], dropping rules
     * that already exist at the target (or twice at the source) instead of leaving
     * duplicates behind on every restore/claim cycle. Returns rows moved.
     */
    internal suspend fun claimReplaceRulesDeduped(
        sourceScopeKey: String,
        targetScopeKey: String
    ): Int = claimReplaceRulesDedupedImpl(sourceScopeKey = sourceScopeKey, targetScopeKey = targetScopeKey)

    /**
     * Annotation URIs that no longer have a local EPUB row: the file was renamed,
     * moved, unlinked, or its folder was removed before staging existed. They are
     * claimable by exact filename/title match only, never by the weak prefix rule.
     */
    internal suspend fun orphanAnnotationUris(): Set<String> = orphanAnnotationUrisImpl()

    /**
     * Stage a removed EPUB's reader data as `pending://` before its row is deleted
     * (unlink, folder removal, stale scan row after a rename/move), so relinking or
     * rescanning the same book — same place, new name, or new folder — reattaches
     * highlights, bookmarks, notes, sessions, replace rules, and reading position
     * through the normal claim path instead of orphaning them under a dead URI.
     */
    internal suspend fun stageReaderDataForRemovedEpubs(rows: List<LocalEpubFileEntity>) = stageReaderDataForRemovedEpubsImpl(rows = rows)

    suspend fun claimPendingReaderDataForBook(
        epubUri: String,
        fileName: String,
        displayTitle: String? = null,
        mediaTitle: String? = null
    ) = claimPendingReaderDataForBookImpl(epubUri = epubUri, fileName = fileName, displayTitle = displayTitle, mediaTitle = mediaTitle)

    data class PendingClaimBookTarget(
        val epubUri: String,
        val fileName: String,
        val displayTitle: String? = null,
        val mediaTitle: String? = null
    )

    suspend fun claimPendingReaderDataBatch(
        books: List<PendingClaimBookTarget>,
        onProgress: suspend (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Int = claimPendingReaderDataBatchImpl(books = books, onProgress = onProgress)

    /**
     * Claim staged `pending://` reader data against every scanned local EPUB.
     * Called after `.mrpro` import and `.omnibk` restore so annotations attach immediately
     * instead of waiting for a rescan, reader open, or the next app-start heal pass.
     */
    suspend fun claimPendingReaderDataForAllLocalBooks(): Int = claimPendingReaderDataForAllLocalBooksImpl()

    fun observeTotalWordsReadAllBooks(): Flow<Long> = observeTotalWordsReadAllBooksImpl()

    fun observeReaderHighlights(epubUri: String): Flow<List<ReaderHighlightEntity>> = observeReaderHighlightsImpl(epubUri = epubUri)

    suspend fun getReaderHighlightsOnce(epubUri: String): List<ReaderHighlightEntity> = getReaderHighlightsOnceImpl(epubUri = epubUri)

    suspend fun getAllReaderHighlightsOnce(): List<ReaderHighlightEntity> = getAllReaderHighlightsOnceImpl()

    suspend fun upsertReaderHighlight(highlight: ReaderHighlightEntity): Long = upsertReaderHighlightImpl(highlight = highlight)

    suspend fun updateReaderHighlightStyleAndNote(id: Long, style: String, colorArgb: Int, noteText: String?) =
        updateReaderHighlightStyleAndNoteImpl(id = id, style = style, colorArgb = colorArgb, noteText = noteText)

    suspend fun deleteReaderHighlight(id: Long) = deleteReaderHighlightImpl(id = id)

    /**
     * Opt-in cleanup of exact stacked duplicate highlight rows (same book, chapter, block, offsets,
     * and normalized text). Keeps the row carrying a note/image first, otherwise the newest `id`.
     */
    suspend fun deduplicateReaderHighlights(): Int = deduplicateReaderHighlightsImpl()

    data class ReaderDeduplicationResult(
        val highlightsRemoved: Int = 0,
        val bookmarksRemoved: Int = 0,
        val sessionsRemoved: Int = 0,
        val replaceRulesRemoved: Int = 0
    ) {
        val totalRemoved: Int
            get() = highlightsRemoved + bookmarksRemoved + sessionsRemoved + replaceRulesRemoved
    }

    /**
     * Opt-in cleanup of exact duplicate rows across reader_highlights, reader_bookmarks,
     * reader_sessions, and reader_replace_rules. Uses keyset pagination for large tables.
     */
    data class ReaderDataCounts(
        val highlightsCount: Int = 0,
        val bookmarksCount: Int = 0,
        val sessionsCount: Int = 0,
        val replaceRulesCount: Int = 0,
        val pendingPositionsCount: Int = 0
    )

    suspend fun getReaderDataCounts(): ReaderDataCounts = getReaderDataCountsImpl()

    suspend fun clearReaderData(
        clearHighlightsAndNotes: Boolean,
        clearBookmarks: Boolean,
        clearSessions: Boolean,
        clearReplaceRules: Boolean,
        clearPendingPositions: Boolean
    ) =
        clearReaderDataImpl(
            clearHighlightsAndNotes = clearHighlightsAndNotes, clearBookmarks = clearBookmarks,
            clearSessions = clearSessions, clearReplaceRules = clearReplaceRules,
            clearPendingPositions = clearPendingPositions
        )

    suspend fun deduplicateAllReaderData(): ReaderDeduplicationResult = deduplicateAllReaderDataImpl()

    internal suspend fun deduplicateReaderBookmarks(): Int = deduplicateReaderBookmarksImpl()

    internal suspend fun deduplicateReaderSessions(): Int = deduplicateReaderSessionsImpl()

    internal suspend fun deduplicateReaderReplaceRules(): Int = deduplicateReaderReplaceRulesImpl()

    fun observeReaderSessions(epubUri: String): Flow<List<ReaderSessionEntity>> = observeReaderSessionsImpl(epubUri = epubUri)

    suspend fun getReaderSessionsOnce(epubUri: String): List<ReaderSessionEntity> = getReaderSessionsOnceImpl(epubUri = epubUri)

    suspend fun recordReaderSession(
        epubUri: String,
        durationSecondsDelta: Int,
        wordsReadDelta: Int,
        progressPercent: Float
    ) = recordReaderSessionImpl(epubUri = epubUri, durationSecondsDelta = durationSecondsDelta, wordsReadDelta = wordsReadDelta, progressPercent = progressPercent)

    fun observeChildGroups(parentId: Long): Flow<List<LibraryGroupEntity>> = observeChildGroupsImpl(parentId = parentId)

    suspend fun createOrGetLibraryGroup(name: String, parentGroupId: Long? = null): Long = createOrGetLibraryGroupImpl(name = name, parentGroupId = parentGroupId)

    suspend fun assignMediaIdsToLibraryGroup(groupId: Long, mediaIds: List<Long>) = assignMediaIdsToLibraryGroupImpl(groupId = groupId, mediaIds = mediaIds)
    fun observeLocalEpubsForMedia(mediaId: Long): Flow<List<LocalEpubFileEntity>> = observeLocalEpubsForMediaImpl(mediaId = mediaId)

    suspend fun getLocalEpubsForMediaOnce(mediaId: Long): List<LocalEpubFileEntity> = getLocalEpubsForMediaOnceImpl(mediaId = mediaId)

    suspend fun getLocalEpubsForFolderOnce(folderId: String): List<LocalEpubFileEntity> = getLocalEpubsForFolderOnceImpl(folderId = folderId)

    suspend fun getAllLocalEpubsOnce(): List<LocalEpubFileEntity> = getAllLocalEpubsOnceImpl()

    suspend fun upsertLocalEpubs(items: List<LocalEpubFileEntity>) = upsertLocalEpubsImpl(items = items)

    suspend fun deleteLocalEpubsForFolder(folderId: String) = deleteLocalEpubsForFolderImpl(folderId = folderId)

    suspend fun deleteLocalEpubsByUris(uris: List<String>) = deleteLocalEpubsByUrisImpl(uris = uris)

    suspend fun reassignLocalEpubsMediaId(oldMediaId: Long, newMediaId: Long) = reassignLocalEpubsMediaIdImpl(oldMediaId = oldMediaId, newMediaId = newMediaId)

    suspend fun updateLocalEpubVolumeLabel(uri: String, label: String?, sortKey: Float?) = updateLocalEpubVolumeLabelImpl(uri = uri, label = label, sortKey = sortKey)

    suspend fun updateLocalEpubMoonProgress(uri: String, percent: Float?) = updateLocalEpubMoonProgressImpl(uri = uri, percent = percent)

    suspend fun updateLocalEpubSortOrders(orderedUris: List<String>) = updateLocalEpubSortOrdersImpl(orderedUris = orderedUris)

    suspend fun reassignSingleLocalEpub(uri: String, newMediaId: Long) = reassignSingleLocalEpubImpl(uri = uri, newMediaId = newMediaId)

    suspend fun deleteLocalEpubByUri(uri: String) = deleteLocalEpubByUriImpl(uri = uri)

    suspend fun getLocalEpubByUri(uri: String): LocalEpubFileEntity? = getLocalEpubByUriImpl(uri = uri)

    suspend fun updateLocalEpubPinState(uri: String, isPinned: Boolean) = updateLocalEpubPinStateImpl(uri = uri, isPinned = isPinned)

    suspend fun updateLocalEpubReaderPosition(
        uri: String,
        chapterIndex: Int,
        blockIndex: Int,
        scrollOffsetPx: Int,
        progressPercent: Float,
        lastOpenedMs: Long = System.currentTimeMillis(),
        // null keeps the stored Readium locator; pass JSON to replace it.
        locatorJson: String? = null
    ) =
        updateLocalEpubReaderPositionImpl(
            uri = uri, chapterIndex = chapterIndex, blockIndex = blockIndex, scrollOffsetPx = scrollOffsetPx,
            progressPercent = progressPercent, lastOpenedMs = lastOpenedMs, locatorJson = locatorJson
        )

    /** Per-book engine override: null inherit global, 1 Readium, 0 Native. */
    suspend fun updateReaderEngineOverride(uri: String, engineOverride: Int?) = updateReaderEngineOverrideImpl(uri = uri, engineOverride = engineOverride)

    /** Clears all per-book engine overrides so every book follows the global Settings switch. */
    suspend fun clearAllReaderEngineOverrides() = clearAllReaderEngineOverridesImpl()

    /** Per-book engine override for [uri], or null to inherit the global setting. */
    suspend fun getReaderEngineOverride(uri: String): Int? = getReaderEngineOverrideImpl(uri = uri)

    suspend fun updateLocalEpubWordCountAndPath(uri: String, wordCount: Int?, readablePath: String?) =
        updateLocalEpubWordCountAndPathImpl(uri = uri, wordCount = wordCount, readablePath = readablePath)

    suspend fun updateLocalEpubProgressSettings(
        uri: String,
        progressMode: String,
        chapterOffset: Int,
        manualProgressLocked: Boolean
    ) = updateLocalEpubProgressSettingsImpl(uri = uri, progressMode = progressMode, chapterOffset = chapterOffset, manualProgressLocked = manualProgressLocked)

    fun observeReaderBookmarks(epubUri: String): Flow<List<ReaderBookmarkEntity>> = observeReaderBookmarksImpl(epubUri = epubUri)

    suspend fun getReaderBookmarksOnce(epubUri: String): List<ReaderBookmarkEntity> = getReaderBookmarksOnceImpl(epubUri = epubUri)

    suspend fun getAllReaderBookmarksOnce(): List<ReaderBookmarkEntity> = getAllReaderBookmarksOnceImpl()

    suspend fun insertReaderBookmark(bookmark: ReaderBookmarkEntity): Long = insertReaderBookmarkImpl(bookmark = bookmark)

    suspend fun deleteReaderBookmarkById(id: Long) = deleteReaderBookmarkByIdImpl(id = id)
    fun getFanficChapters(mediaId: Long): Flow<List<FanficChapterEntity>> = getFanficChaptersImpl(mediaId = mediaId)

    suspend fun getFanficChaptersOnce(mediaId: Long): List<FanficChapterEntity> = getFanficChaptersOnceImpl(mediaId = mediaId)

    suspend fun insertFanficChapter(chapter: FanficChapterEntity): Long? = insertFanficChapterImpl(chapter = chapter)

    suspend fun insertFanficChapters(chapters: List<FanficChapterEntity>) = insertFanficChaptersImpl(chapters = chapters)

    suspend fun updateFanficChapter(chapter: FanficChapterEntity) = updateFanficChapterImpl(chapter = chapter)

    suspend fun deleteFanficChapterById(chapterId: Long) = deleteFanficChapterByIdImpl(chapterId = chapterId)

    suspend fun upsertFanficChaptersPreservingReadState(
        mediaId: Long,
        incomingChapters: List<FanficChapterEntity>
    ) = upsertFanficChaptersPreservingReadStateImpl(mediaId = mediaId, incomingChapters = incomingChapters)
    fun getComicIssues(mediaId: Long): Flow<List<ComicIssueEntity>> = getComicIssuesImpl(mediaId = mediaId)

    suspend fun getComicIssuesOnce(mediaId: Long): List<ComicIssueEntity> = getComicIssuesOnceImpl(mediaId = mediaId)

    suspend fun insertComicIssue(issue: ComicIssueEntity): Long? = insertComicIssueImpl(issue = issue)

    suspend fun insertComicIssues(issues: List<ComicIssueEntity>) = insertComicIssuesImpl(issues = issues)

    suspend fun updateComicIssue(issue: ComicIssueEntity) = updateComicIssueImpl(issue = issue)

    suspend fun deleteComicIssueById(issueId: Long) = deleteComicIssueByIdImpl(issueId = issueId)
    fun getBookEntries(mediaId: Long): Flow<List<BookEntryEntity>> = getBookEntriesImpl(mediaId = mediaId)

    suspend fun getBookEntriesOnce(mediaId: Long): List<BookEntryEntity> = getBookEntriesOnceImpl(mediaId = mediaId)

    suspend fun insertBookEntry(entry: BookEntryEntity): Long? = insertBookEntryImpl(entry = entry)

    suspend fun insertBookEntries(entries: List<BookEntryEntity>) = insertBookEntriesImpl(entries = entries)

    suspend fun updateBookEntry(entry: BookEntryEntity) = updateBookEntryImpl(entry = entry)

    suspend fun deleteBookEntryById(entryId: Long) = deleteBookEntryByIdImpl(entryId = entryId)

    fun getBookQuotes(mediaId: Long): Flow<List<BookQuoteEntity>> = getBookQuotesImpl(mediaId = mediaId)

    suspend fun getBookQuotesOnce(mediaId: Long): List<BookQuoteEntity> = getBookQuotesOnceImpl(mediaId = mediaId)

    suspend fun insertBookQuote(quote: BookQuoteEntity): Long? = insertBookQuoteImpl(quote = quote)

    suspend fun insertBookQuotes(quotes: List<BookQuoteEntity>) = insertBookQuotesImpl(quotes = quotes)

    suspend fun updateBookQuote(quote: BookQuoteEntity) = updateBookQuoteImpl(quote = quote)

    suspend fun deleteBookQuoteById(quoteId: Long) = deleteBookQuoteByIdImpl(quoteId = quoteId)
    fun getGameEntries(mediaId: Long): Flow<List<GameEntryEntity>> = getGameEntriesImpl(mediaId = mediaId)

    suspend fun getGameEntriesOnce(mediaId: Long): List<GameEntryEntity> = getGameEntriesOnceImpl(mediaId = mediaId)

    suspend fun insertGameEntry(entry: GameEntryEntity): Long? = insertGameEntryImpl(entry = entry)

    suspend fun insertGameEntries(entries: List<GameEntryEntity>) = insertGameEntriesImpl(entries = entries)

    suspend fun updateGameEntry(entry: GameEntryEntity) = updateGameEntryImpl(entry = entry)

    suspend fun deleteGameEntryById(entryId: Long) = deleteGameEntryByIdImpl(entryId = entryId)

    fun getVnRoutes(mediaId: Long): Flow<List<VnRouteEntity>> = getVnRoutesImpl(mediaId = mediaId)

    suspend fun getVnRoutesOnce(mediaId: Long): List<VnRouteEntity> = getVnRoutesOnceImpl(mediaId = mediaId)

    suspend fun insertVnRoute(route: VnRouteEntity): Long? = insertVnRouteImpl(route = route)

    suspend fun insertVnRoutes(routes: List<VnRouteEntity>) = insertVnRoutesImpl(routes = routes)

    suspend fun updateVnRoute(route: VnRouteEntity) = updateVnRouteImpl(route = route)

    suspend fun deleteVnRouteById(routeId: Long) = deleteVnRouteByIdImpl(routeId = routeId)
    fun getEpisodeProgress(mediaId: Long): Flow<List<EpisodeProgressEntity>> = getEpisodeProgressImpl(mediaId = mediaId)

    suspend fun getEpisodeProgressOnce(mediaId: Long): List<EpisodeProgressEntity> = getEpisodeProgressOnceImpl(mediaId = mediaId)

    /**
     * Merges watched episode pairs into Room without clearing existing local watched states or metadata.
     */
    suspend fun markEpisodesWatchedAdditive(mediaId: Long, episodes: List<Pair<Int, Int>>) = markEpisodesWatchedAdditiveImpl(mediaId = mediaId, episodes = episodes)

    suspend fun findLinkedChildren(parentId: Long): List<MediaItemEntity> = findLinkedChildrenImpl(parentId = parentId)

    suspend fun updateLinkedParent(id: Long, parentId: Long?, seasonNumber: Int?) = updateLinkedParentImpl(id = id, parentId = parentId, seasonNumber = seasonNumber)

    fun observeSeasonMeta(mediaId: Long): Flow<List<SeasonMetaEntity>> = observeSeasonMetaImpl(mediaId = mediaId)

    suspend fun getSeasonMetaOnce(mediaId: Long): List<SeasonMetaEntity> = getSeasonMetaOnceImpl(mediaId = mediaId)

    suspend fun upsertSeasonMeta(mediaId: Long, seasonNumber: Int, rating: Float?, note: String?) =
        upsertSeasonMetaImpl(mediaId = mediaId, seasonNumber = seasonNumber, rating = rating, note = note)

    fun observeCrossMediumEditions(groupId: String?): Flow<List<MediaItemEntity>> = observeCrossMediumEditionsImpl(groupId = groupId)

    suspend fun linkCrossMediumEditions(primaryId: Long, targetId: Long): String? = linkCrossMediumEditionsImpl(primaryId = primaryId, targetId = targetId)

    suspend fun unlinkCrossMediumEdition(itemId: Long) = unlinkCrossMediumEditionImpl(itemId = itemId)

    suspend fun findMediaByAnilistIds(ids: List<Long>): List<MediaItemEntity> = findMediaByAnilistIdsImpl(ids = ids)

    suspend fun findMediaByMalIds(ids: List<Long>): List<MediaItemEntity> = findMediaByMalIdsImpl(ids = ids)

    fun getWatchedTimestampsSince(sinceMs: Long): Flow<List<Long>> = getWatchedTimestampsSinceImpl(sinceMs = sinceMs)

    suspend fun setEpisodeWatched(mediaId: Long, seasonNumber: Int, episodeNumber: Int, isWatched: Boolean) =
        setEpisodeWatchedImpl(mediaId = mediaId, seasonNumber = seasonNumber, episodeNumber = episodeNumber, isWatched = isWatched)

    suspend fun setMultipleEpisodesWatched(mediaId: Long, episodes: List<Pair<Int, Int>>, isWatched: Boolean) =
        setMultipleEpisodesWatchedImpl(mediaId = mediaId, episodes = episodes, isWatched = isWatched)

    suspend fun updateEpisodeMetadata(
        mediaId: Long,
        seasonNumber: Int,
        episodeNumber: Int,
        userRating: Float?,
        userNote: String?,
        isBookmarked: Boolean,
        customLabel: String?,
        isNoteSpoiler: Boolean? = null
    ) =
        updateEpisodeMetadataImpl(
            mediaId = mediaId, seasonNumber = seasonNumber, episodeNumber = episodeNumber, userRating = userRating,
            userNote = userNote, isBookmarked = isBookmarked, customLabel = customLabel, isNoteSpoiler = isNoteSpoiler
        )
    fun getAllMedia(): Flow<List<MediaItemEntity>> = getAllMediaImpl()

    fun getAllMediaSummaries(): Flow<List<MediaCardSummary>> = getAllMediaSummariesImpl()

    fun getMediaById(id: Long): Flow<MediaItemEntity?> = getMediaByIdImpl(id = id)

    suspend fun getMediaByIdOnce(id: Long): MediaItemEntity? = getMediaByIdOnceImpl(id = id)

    suspend fun getAllMediaOnce(): List<MediaItemEntity> = getAllMediaOnceImpl()

    internal suspend fun cleanupOrphanedDataForDeletedMedia(mediaId: Long) = cleanupOrphanedDataForDeletedMediaImpl(mediaId = mediaId)

    suspend fun deleteMediaById(id: Long) = deleteMediaByIdImpl(id = id)

    suspend fun deleteMediaByIds(ids: Collection<Long>) = deleteMediaByIdsImpl(ids = ids)

    suspend fun deletePendingSyncTasksFor(mediaId: Long, trackerType: String) = deletePendingSyncTasksForImpl(mediaId = mediaId, trackerType = trackerType)

    fun getFilteredMedia(type: MediaType, status: TrackingStatus): Flow<List<MediaItemEntity>> = getFilteredMediaImpl(type = type, status = status)

    fun searchMedia(query: String): Flow<List<MediaItemEntity>> = searchMediaImpl(query = query)

    suspend fun findExistingMedia(
        anilistId: Long? = null,
        malId: Long? = null,
        tmdbId: Long? = null,
        vndbId: String? = null,
        igdbId: Long? = null,
        steamAppId: Long? = null,
        openLibraryId: String? = null,
        hardcoverId: String? = null,
        isbn: String? = null,
        comicVineId: Long? = null,
        metronId: Long? = null,
        fanficWorkId: String? = null,
        fanficSourceUrl: String? = null,
        title: String? = null,
        mediaType: MediaType? = null
    ): MediaItemEntity? =
        findExistingMediaImpl(
            anilistId = anilistId, malId = malId, tmdbId = tmdbId, vndbId = vndbId, igdbId = igdbId,
            steamAppId = steamAppId, openLibraryId = openLibraryId, hardcoverId = hardcoverId, isbn = isbn,
            comicVineId = comicVineId, metronId = metronId, fanficWorkId = fanficWorkId, fanficSourceUrl = fanficSourceUrl,
            title = title, mediaType = mediaType
        )

    fun getVisibleCategories(): Flow<List<CategoryEntity>> = getVisibleCategoriesImpl()

    fun getAllCategories(): Flow<List<CategoryEntity>> = getAllCategoriesImpl()

    suspend fun insertMedia(item: MediaItemEntity): Long = insertMediaImpl(item = item)

    suspend fun insertAllMedia(items: List<MediaItemEntity>) = insertAllMediaImpl(items = items)

    suspend fun updateMedia(item: MediaItemEntity) = updateMediaImpl(item = item)

    suspend fun updateMediaList(items: List<MediaItemEntity>) = updateMediaListImpl(items = items)

    suspend fun updateProgress(id: Long, progress: Double) = updateProgressImpl(id = id, progress = progress)

    suspend fun updateCover(id: Long, coverUrl: String) = updateCoverImpl(id = id, coverUrl = coverUrl)

    suspend fun updateBanner(id: Long, bannerUrl: String?) = updateBannerImpl(id = id, bannerUrl = bannerUrl)

    suspend fun updateCustomCover(id: Long, path: String?) = updateCustomCoverImpl(id = id, path = path)

    suspend fun updateCustomBanner(id: Long, path: String?) = updateCustomBannerImpl(id = id, path = path)

    suspend fun updateArtworkRole(id: Long, role: String) = updateArtworkRoleImpl(id = id, role = role)

    suspend fun updateBannerFraming(id: Long, focalX: Float, focalY: Float, zoom: Float) = updateBannerFramingImpl(id = id, focalX = focalX, focalY = focalY, zoom = zoom)

    suspend fun updateEnrichment(id: Long, clearart: String?, score: Float?, imdb: Float?, rt: Int?, meta: Int?, trakt: Int? = null, audience: Int? = null) =
        updateEnrichmentImpl(id = id, clearart = clearart, score = score, imdb = imdb, rt = rt, meta = meta, trakt = trakt, audience = audience)

    suspend fun deleteMedia(item: MediaItemEntity) = deleteMediaImpl(item = item)

    suspend fun insertCategory(category: CategoryEntity): Long = insertCategoryImpl(category = category)

    suspend fun insertAllCategories(categories: List<CategoryEntity>) = insertAllCategoriesImpl(categories = categories)

    suspend fun updateCategory(category: CategoryEntity) = updateCategoryImpl(category = category)

    suspend fun deleteCategory(category: CategoryEntity) = deleteCategoryImpl(category = category)

    fun getPendingSyncTasks(): Flow<List<SyncQueueEntity>> = getPendingSyncTasksImpl()

    suspend fun getPendingSyncTasksSnapshot(): List<SyncQueueEntity> = getPendingSyncTasksSnapshotImpl()

    suspend fun enqueueSyncTask(task: SyncQueueEntity): Long? = enqueueSyncTaskImpl(task = task)

    suspend fun deleteSyncTask(id: Long) = deleteSyncTaskImpl(id = id)

    suspend fun incrementSyncTaskRetryCount(id: Long) = incrementSyncTaskRetryCountImpl(id = id)

    suspend fun deleteAllSyncTasksForTracker(trackerType: String) = deleteAllSyncTasksForTrackerImpl(trackerType = trackerType)

    suspend fun getAllEpisodeProgressOnce(mediaId: Long): List<EpisodeProgressEntity> = getAllEpisodeProgressOnceImpl(mediaId = mediaId)

    suspend fun clearSyncQueue() = clearSyncQueueImpl()

    suspend fun unbindAllTrackersInLibrary(): Int = unbindAllTrackersInLibraryImpl()

    // Library Groups (Room v27 multi-group membership)
    fun getAllLibraryGroups(): Flow<List<LibraryGroupEntity>> = getAllLibraryGroupsImpl()

    suspend fun getAllLibraryGroupsOnce(): List<LibraryGroupEntity> = getAllLibraryGroupsOnceImpl()

    fun observeLibraryGroupById(groupId: Long): Flow<LibraryGroupEntity?> = observeLibraryGroupByIdImpl(groupId = groupId)

    fun getAllLibraryGroupMemberships(): Flow<List<LibraryGroupItemEntity>> = getAllLibraryGroupMembershipsImpl()

    fun observeMembershipsForGroup(groupId: Long): Flow<List<LibraryGroupItemEntity>> = observeMembershipsForGroupImpl(groupId = groupId)

    fun observeGroupMembershipForMedia(mediaId: Long): Flow<LibraryGroupItemEntity?> = observeGroupMembershipForMediaImpl(mediaId = mediaId)

    suspend fun createLibraryGroup(name: String, parentGroupId: Long? = null): Long? = createLibraryGroupImpl(name = name, parentGroupId = parentGroupId)

    suspend fun renameLibraryGroup(groupId: Long, newName: String) = renameLibraryGroupImpl(groupId = groupId, newName = newName)

    suspend fun updateLibraryGroupCover(groupId: Long, coverPath: String?) = updateLibraryGroupCoverImpl(groupId = groupId, coverPath = coverPath)

    suspend fun deleteLibraryGroups(
        groupIds: Collection<Long>,
        deleteContainedMedia: Boolean
    ) = deleteLibraryGroupsImpl(groupIds = groupIds, deleteContainedMedia = deleteContainedMedia)

    suspend fun deleteLibraryGroup(groupId: Long) = deleteLibraryGroupImpl(groupId = groupId)

    suspend fun assignMediaToLibraryGroup(mediaId: Long, groupId: Long?) = assignMediaToLibraryGroupImpl(mediaId = mediaId, groupId = groupId)

    suspend fun assignMediaListToLibraryGroup(mediaIds: List<Long>, groupId: Long?) = assignMediaListToLibraryGroupImpl(mediaIds = mediaIds, groupId = groupId)

    suspend fun setLibraryGroupsForMedia(mediaId: Long, groupIds: Set<Long>) = setLibraryGroupsForMediaImpl(mediaId = mediaId, groupIds = groupIds)

    suspend fun updateBatchMediaGroups(
        mediaIds: List<Long>,
        addGroupIds: Set<Long>,
        removeGroupIds: Set<Long>
    ) = updateBatchMediaGroupsImpl(mediaIds = mediaIds, addGroupIds = addGroupIds, removeGroupIds = removeGroupIds)

    suspend fun removeMediaFromSpecificGroup(groupId: Long, mediaId: Long) = removeMediaFromSpecificGroupImpl(groupId = groupId, mediaId = mediaId)

    suspend fun removeMediaListFromSpecificGroup(groupId: Long, mediaIds: List<Long>) = removeMediaListFromSpecificGroupImpl(groupId = groupId, mediaIds = mediaIds)

    suspend fun reorderLibraryGroupMembers(groupId: Long, orderedMediaIds: List<Long>) =
        reorderLibraryGroupMembersImpl(groupId = groupId, orderedMediaIds = orderedMediaIds)

    /**
     * Saves a parsed fanfiction work into the library or merges its metadata + chapters
     * with an existing matched entry (deduped by workId, canonical URL, or title).
     * Returns (savedEntity, wasNewlyCreated).
     */
    suspend fun saveOrUpdateFanficWork(
        work: com.omnitrack.app.data.fanfic.FanficParsedWork,
        initialStatus: TrackingStatus = TrackingStatus.PLAN_TO_TRACK,
        targetMediaType: MediaType = MediaType.FANFICTION,
        forceTargetMediaType: Boolean = false,
        applyStatusToExisting: Boolean = false
    ): Pair<MediaItemEntity, Boolean> =
        saveOrUpdateFanficWorkImpl(
            work = work,
            initialStatus = initialStatus,
            targetMediaType = targetMediaType,
            forceTargetMediaType = forceTargetMediaType,
            applyStatusToExisting = applyStatusToExisting
        )

    // --- Local Audiobooks & Timestamped Audio Bookmarks ---

    fun observeAllAudiobooks(): Flow<List<LocalAudiobookEntity>> = observeAllAudiobooksImpl()

    suspend fun getAllAudiobooksOnce(): List<LocalAudiobookEntity> = getAllAudiobooksOnceImpl()

    suspend fun getAudiobookByUri(uri: String): LocalAudiobookEntity? = getAudiobookByUriImpl(uri = uri)

    fun observeAudiobooksForMedia(mediaId: Long): Flow<List<LocalAudiobookEntity>> = observeAudiobooksForMediaImpl(mediaId = mediaId)

    fun observeAudiobookForMedia(mediaId: Long): Flow<LocalAudiobookEntity?> = observeAudiobookForMediaImpl(mediaId = mediaId)

    suspend fun getAudiobooksForMediaOnce(mediaId: Long): List<LocalAudiobookEntity> = getAudiobooksForMediaOnceImpl(mediaId = mediaId)

    fun observeAudiobooksForEpub(epubUri: String): Flow<List<LocalAudiobookEntity>> = observeAudiobooksForEpubImpl(epubUri = epubUri)

    suspend fun getAudiobooksForEpubOnce(epubUri: String): List<LocalAudiobookEntity> = getAudiobooksForEpubOnceImpl(epubUri = epubUri)

    fun observeAudiobookForEpub(epubUri: String): Flow<LocalAudiobookEntity?> = observeAudiobookForEpubImpl(epubUri = epubUri)

    suspend fun getAudiobookForEpubOnce(epubUri: String): LocalAudiobookEntity? = getAudiobookForEpubOnceImpl(epubUri = epubUri)

    fun observeAudiobookLinkedMediaIds(): Flow<Set<Long>> = observeAudiobookLinkedMediaIdsImpl()

    suspend fun upsertAudiobook(item: LocalAudiobookEntity) = upsertAudiobookImpl(item = item)

    suspend fun upsertAudiobooks(items: List<LocalAudiobookEntity>) = upsertAudiobooksImpl(items = items)

    suspend fun updateAudiobookPosition(uri: String, positionMs: Long, chapterIndex: Int, lastPlayedMs: Long) =
        updateAudiobookPositionImpl(uri = uri, positionMs = positionMs, chapterIndex = chapterIndex, lastPlayedMs = lastPlayedMs)

    suspend fun updateAudiobookProfile(
        uri: String,
        speed: Float,
        skipSilence: Boolean?,
        voiceBoostDb: Int?,
        nightLeveling: Boolean?,
        usePerBookProfile: Boolean
    ) =
        updateAudiobookProfileImpl(
            uri = uri, speed = speed, skipSilence = skipSilence, voiceBoostDb = voiceBoostDb,
            nightLeveling = nightLeveling, usePerBookProfile = usePerBookProfile
        )

    suspend fun updateAudiobookSyncSettings(uri: String, offset: Int, syncMode: String?) =
        updateAudiobookSyncSettingsImpl(uri = uri, offset = offset, syncMode = syncMode)

    suspend fun updateAudiobookStartChapterOffset(uri: String, offset: Int) = updateAudiobookStartChapterOffsetImpl(uri = uri, offset = offset)

    suspend fun reorderAudiobooks(orderedUris: List<String>) = reorderAudiobooksImpl(orderedUris = orderedUris)

    suspend fun updateAudiobookLinks(uri: String, mediaId: Long?, epubUri: String?) = updateAudiobookLinksImpl(uri = uri, mediaId = mediaId, epubUri = epubUri)

    suspend fun updateAudiobookDuration(uri: String, durationMs: Long) = updateAudiobookDurationImpl(uri = uri, durationMs = durationMs)

    suspend fun unlinkOtherAudiobooksForTarget(mediaId: Long?, epubUri: String?, keepUri: String) =
        unlinkOtherAudiobooksForTargetImpl(mediaId = mediaId, epubUri = epubUri, keepUri = keepUri)

    suspend fun relinkAudiobookUri(
        oldUri: String,
        newUri: String,
        newFileName: String? = null
    ): LocalAudiobookEntity? = relinkAudiobookUriImpl(oldUri = oldUri, newUri = newUri, newFileName = newFileName)

    suspend fun deleteAudiobookByUri(uri: String) = deleteAudiobookByUriImpl(uri = uri)

    suspend fun deleteAudiobooksByFolder(folderId: String) = deleteAudiobooksByFolderImpl(folderId = folderId)

    fun observeAudiobookBookmarks(audiobookUri: String): Flow<List<AudiobookBookmarkEntity>> = observeAudiobookBookmarksImpl(audiobookUri = audiobookUri)

    suspend fun upsertAudiobookBookmark(bookmark: AudiobookBookmarkEntity): Long = upsertAudiobookBookmarkImpl(bookmark = bookmark)

    suspend fun deleteAudiobookBookmarkById(id: Long) = deleteAudiobookBookmarkByIdImpl(id = id)
}
