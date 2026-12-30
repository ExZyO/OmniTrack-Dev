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

internal suspend fun MediaRepository.cleanupOrphanedDataForDeletedMediaImpl(mediaId: Long) {
    // Only explicit Skip actions inside UntrackedChimanewSheet should add to dismissedChimanewMangaIds;
    // deleting entries from the library (or clearing the library to resync fresh) must not silently hide
    // unlinked Chimanew entries on the next sync.
    val epubs = localEpubDao?.getForMediaOnce(mediaId).orEmpty()
    for (epub in epubs) {
        readerBookmarkDao?.deleteForEpub(epub.uri)
        readerHighlightDao?.deleteAllForEpub(epub.uri)
        readerSessionDao?.deleteAllForEpub(epub.uri)
        val ruleKey = com.omnitrack.app.data.reader.ReaderTextReplacer.normalizeBookRuleKey(epub.fileName)
        if (ruleKey.isNotBlank()) {
            readerReplaceRuleDao?.deleteScope(ruleKey, isTtsFilter = false)
        }
        val normKey = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(epub.fileName)
        if (normKey.isNotBlank()) {
            readerPendingPositionDao?.deleteByFileName(normKey)
        }
    }
    syncQueueDao?.deleteForMedia(mediaId)
    val linkedAudiobooks = localAudiobookDao?.getForMediaOnce(mediaId).orEmpty()
    for (ab in linkedAudiobooks) {
        audiobookBookmarkDao?.deleteForAudiobook(ab.uri)
    }
    localAudiobookDao?.deleteByMediaId(mediaId)
    runCatching {
        val ctrl = com.omnitrack.app.OmniTrackApplication.instance.audiobookController
        if (ctrl.uiState.value.mediaId == mediaId) {
            ctrl.stopAndClose()
        }
    }
}

internal suspend fun MediaRepository.deleteMediaByIdImpl(id: Long) {
    cleanupOrphanedDataForDeletedMedia(id)
    localEpubDao?.deleteByMediaId(id)
    mediaDao.deleteMediaById(id)
}

internal suspend fun MediaRepository.deleteMediaByIdsImpl(ids: Collection<Long>) {
    if (ids.isEmpty()) return
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
        val allIds = LinkedHashSet<Long>()
        val queue = ArrayDeque<Long>()
        ids.forEach { if (it > 0L && allIds.add(it)) queue.add(it) }
        // Expand explicitly merged child seasons/entries so deleting a collapsed card removes all parts in one pass.
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            runCatching { mediaDao.findLinkedChildren(cur) }.getOrDefault(emptyList()).forEach { child ->
                if (allIds.add(child.id)) queue.add(child.id)
            }
        }
        val activeAudioMediaId = runCatching {
            com.omnitrack.app.OmniTrackApplication.instance.audiobookController.uiState.value.mediaId
        }.getOrNull()
        var stopActiveAudio = false
        for (id in allIds) {
            if (activeAudioMediaId == id) stopActiveAudio = true
            cleanupOrphanedDataForDeletedMediaWithoutAudioStop(id)
            localEpubDao?.deleteByMediaId(id)
        }
        val idList = allIds.toList()
        com.omnitrack.app.util.DebugBreadcrumbLog.record(
            category = "DELETE",
            screen = "Library",
            action = "batch_delete_start",
            before = "requested=${ids.size}",
            after = "expanded=${idList.size}"
        )
        idList.chunked(250).forEach { chunk ->
            libraryGroupDao?.removeMediaIdsFromGroups(chunk)
            mediaDao.deleteMediaByIds(chunk)
        }
        com.omnitrack.app.util.DebugBreadcrumbLog.record(
            category = "DELETE",
            screen = "Library",
            action = "batch_delete_done",
            after = "deleted=${idList.size}"
        )
        if (stopActiveAudio) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                runCatching {
                    com.omnitrack.app.OmniTrackApplication.instance.audiobookController.stopAndClose()
                }
            }
        }
    }
}

private suspend fun MediaRepository.cleanupOrphanedDataForDeletedMediaWithoutAudioStop(mediaId: Long) {
    val epubs = localEpubDao?.getForMediaOnce(mediaId).orEmpty()
    for (epub in epubs) {
        readerBookmarkDao?.deleteForEpub(epub.uri)
        readerHighlightDao?.deleteAllForEpub(epub.uri)
        readerSessionDao?.deleteAllForEpub(epub.uri)
        val ruleKey = com.omnitrack.app.data.reader.ReaderTextReplacer.normalizeBookRuleKey(epub.fileName)
        if (ruleKey.isNotBlank()) {
            readerReplaceRuleDao?.deleteScope(ruleKey, isTtsFilter = false)
        }
        val normKey = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(epub.fileName)
        if (normKey.isNotBlank()) {
            readerPendingPositionDao?.deleteByFileName(normKey)
        }
    }
    syncQueueDao?.deleteForMedia(mediaId)
    val linkedAudiobooks = localAudiobookDao?.getForMediaOnce(mediaId).orEmpty()
    for (ab in linkedAudiobooks) {
        audiobookBookmarkDao?.deleteForAudiobook(ab.uri)
    }
    localAudiobookDao?.deleteByMediaId(mediaId)
}

internal suspend fun MediaRepository.deletePendingSyncTasksForImpl(mediaId: Long, trackerType: String) {
    syncQueueDao?.deletePendingFor(mediaId, trackerType)
}

internal fun MediaRepository.getFilteredMediaImpl(type: MediaType, status: TrackingStatus): Flow<List<MediaItemEntity>> =
    (if (type == MediaType.ALL && status == TrackingStatus.ALL) {
        mediaDao.getAllMedia()
    } else {
        mediaDao.getFilteredMedia(type, status)
    }).distinctUntilChanged()

internal fun MediaRepository.searchMediaImpl(query: String): Flow<List<MediaItemEntity>> = mediaDao.searchMedia(query).distinctUntilChanged()

internal suspend fun MediaRepository.findExistingMediaImpl(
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
): MediaItemEntity? {
    if (!fanficWorkId.isNullOrBlank()) {
        val found = mediaDao.findByFanficWorkId(fanficWorkId.trim())
        if (found != null) return found
    }
    if (!fanficSourceUrl.isNullOrBlank()) {
        val found = mediaDao.findByFanficUrl(fanficSourceUrl.trim())
        if (found != null) return found
    }
    if (!vndbId.isNullOrBlank()) {
        val found = mediaDao.findByVndbId(vndbId.trim())
        if (found != null) return found
    }
    if (mediaType == MediaType.COMIC) {
        if (comicVineId != null && comicVineId > 0) {
            val found = mediaDao.findByComicVineId(comicVineId, MediaType.COMIC)
            if (found != null) return found
        }
        if (metronId != null && metronId > 0) {
            val found = mediaDao.findByMetronId(metronId, MediaType.COMIC)
            if (found != null) return found
        }
    }
    if (mediaType == MediaType.BOOK) {
        if (!hardcoverId.isNullOrBlank()) {
            val found = mediaDao.findByHardcoverId(hardcoverId.trim(), MediaType.BOOK)
            if (found != null) return found
        }
        if (!openLibraryId.isNullOrBlank()) {
            val found = mediaDao.findByOpenLibraryId(openLibraryId.trim(), MediaType.BOOK)
            if (found != null) return found
        }
        if (!isbn.isNullOrBlank()) {
            val found = mediaDao.findByIsbn(isbn.trim(), MediaType.BOOK)
            if (found != null) return found
        }
    }
    if (igdbId != null && igdbId > 0 && mediaType == MediaType.GAME) {
        val found = mediaDao.findByIgdbId(igdbId, MediaType.GAME)
        if (found != null) return found
    }
    if (steamAppId != null && steamAppId > 0 && mediaType == MediaType.GAME) {
        val found = mediaDao.findBySteamAppId(steamAppId, MediaType.GAME)
        if (found != null) return found
    }
    if (anilistId != null && anilistId > 0) {
        val found = mediaDao.findByAnilistId(anilistId)
        if (found != null) return found
    }
    if (malId != null && malId > 0) {
        val found = mediaDao.findByMalId(malId)
        if (found != null) return found
    }
    if (tmdbId != null && tmdbId > 0) {
        val found = mediaDao.findByTmdbId(tmdbId)
        if (found != null) return found
    }
    if (!title.isNullOrBlank() && mediaType != null) {
        val found = mediaDao.findByTitleAndType(title.trim(), mediaType)
        if (found != null) return found
    }
    return null
}

internal fun MediaRepository.getVisibleCategoriesImpl(): Flow<List<CategoryEntity>> = categoryDao.getVisibleCategories().distinctUntilChanged()

internal fun MediaRepository.getAllCategoriesImpl(): Flow<List<CategoryEntity>> = categoryDao.getAllCategories().distinctUntilChanged()

internal suspend fun MediaRepository.insertMediaImpl(item: MediaItemEntity): Long = mediaDao.insertMedia(item)

internal suspend fun MediaRepository.insertAllMediaImpl(items: List<MediaItemEntity>) = mediaDao.insertAll(items)

internal suspend fun MediaRepository.updateMediaImpl(item: MediaItemEntity) = mediaDao.updateMedia(item)

internal suspend fun MediaRepository.updateMediaListImpl(items: List<MediaItemEntity>) {
    if (items.isNotEmpty()) mediaDao.updateMediaList(items)
}

internal suspend fun MediaRepository.updateProgressImpl(id: Long, progress: Double) = mediaDao.updateProgress(id, progress)

internal suspend fun MediaRepository.updateCoverImpl(id: Long, coverUrl: String) = mediaDao.updateCover(id, coverUrl)

internal suspend fun MediaRepository.updateBannerImpl(id: Long, bannerUrl: String?) = mediaDao.updateBanner(id, bannerUrl)

internal suspend fun MediaRepository.updateCustomCoverImpl(id: Long, path: String?) = mediaDao.updateCustomCoverPath(id, path)

internal suspend fun MediaRepository.updateCustomBannerImpl(id: Long, path: String?) = mediaDao.updateCustomBannerPath(id, path)

internal suspend fun MediaRepository.updateArtworkRoleImpl(id: Long, role: String) = mediaDao.updateArtworkRole(id, role)

internal suspend fun MediaRepository.updateBannerFramingImpl(id: Long, focalX: Float, focalY: Float, zoom: Float) =
    mediaDao.updateBannerFraming(id, focalX, focalY, zoom)

internal suspend fun MediaRepository.updateEnrichmentImpl(id: Long, clearart: String?, score: Float?, imdb: Float?, rt: Int?, meta: Int?, trakt: Int? = null, audience: Int? = null) =
    mediaDao.updateEnrichment(id, clearart, score, imdb, rt, meta, trakt, audience)

internal suspend fun MediaRepository.deleteMediaImpl(item: MediaItemEntity) {
    cleanupOrphanedDataForDeletedMedia(item.id)
    localEpubDao?.deleteByMediaId(item.id)
    mediaDao.deleteMedia(item)
}

internal suspend fun MediaRepository.insertCategoryImpl(category: CategoryEntity): Long = categoryDao.insertCategory(category)

internal suspend fun MediaRepository.insertAllCategoriesImpl(categories: List<CategoryEntity>) = categoryDao.insertAll(categories)

internal suspend fun MediaRepository.updateCategoryImpl(category: CategoryEntity) = categoryDao.updateCategory(category)

internal suspend fun MediaRepository.deleteCategoryImpl(category: CategoryEntity) = categoryDao.deleteCategory(category)

internal fun MediaRepository.getPendingSyncTasksImpl(): Flow<List<SyncQueueEntity>> = syncQueueDao?.getPendingTasks() ?: emptyFlow()

internal suspend fun MediaRepository.getPendingSyncTasksSnapshotImpl(): List<SyncQueueEntity> = syncQueueDao?.getPendingTasksSnapshot() ?: emptyList()

internal suspend fun MediaRepository.enqueueSyncTaskImpl(task: SyncQueueEntity): Long? = syncQueueDao?.enqueue(task)

internal suspend fun MediaRepository.deleteSyncTaskImpl(id: Long) = syncQueueDao?.deleteTask(id)

internal suspend fun MediaRepository.incrementSyncTaskRetryCountImpl(id: Long) = syncQueueDao?.incrementRetryCount(id)

internal suspend fun MediaRepository.deleteAllSyncTasksForTrackerImpl(trackerType: String) = syncQueueDao?.deleteAllForTracker(trackerType)

internal suspend fun MediaRepository.getAllEpisodeProgressOnceImpl(mediaId: Long): List<EpisodeProgressEntity> =
    episodeProgressDao?.getAllProgressForMediaOnce(mediaId) ?: emptyList()

internal suspend fun MediaRepository.clearSyncQueueImpl() = syncQueueDao?.clearQueue()

internal suspend fun MediaRepository.unbindAllTrackersInLibraryImpl(): Int {
    val all = mediaDao.getAllMediaOnce()
    val toUpdate = all.mapNotNull { item ->
        val hasAnyBinding = item.anilistId != null ||
            item.malId != null ||
            item.traktId != null ||
            item.simklId != null ||
            item.tmdbId != null ||
            !item.imdbId.isNullOrBlank() ||
            !item.vndbId.isNullOrBlank() ||
            !item.comickId.isNullOrBlank() ||
            !item.hardcoverId.isNullOrBlank() ||
            !item.mangadexId.isNullOrBlank() ||
            item.bangumiId != null ||
            item.igdbId != null ||
            item.steamAppId != null ||
            !item.openLibraryId.isNullOrBlank() ||
            item.comicVineId != null ||
            item.metronId != null ||
            !item.mangaUpdatesId.isNullOrBlank() ||
            item.kitsuId != null
        if (!hasAnyBinding) null
        else item.copy(
            anilistId = null,
            malId = null,
            traktId = null,
            simklId = null,
            tmdbId = null,
            imdbId = null,
            vndbId = null,
            comickId = null,
            hardcoverId = null,
            mangadexId = null,
            bangumiId = null,
            igdbId = null,
            steamAppId = null,
            openLibraryId = null,
            comicVineId = null,
            metronId = null,
            mangaUpdatesId = null,
            kitsuId = null,
            isSimklStatusLocked = false,
            simklStatus = null,
            isAnilistStatusLocked = false,
            anilistStatus = null,
            isMalStatusLocked = false,
            malStatus = null,
            isBangumiStatusLocked = false,
            bangumiStatus = null,
            isTraktStatusLocked = false,
            traktStatus = null,
            isComickStatusLocked = false,
            comickStatus = null,
            matchedTrackerMetaJson = null,
            trackerOverridesJson = null,
            trackerProgressOverrides = null,
            lastUpdated = System.currentTimeMillis()
        )
    }
    if (toUpdate.isNotEmpty()) {
        mediaDao.updateMediaList(toUpdate)
        syncQueueDao?.clearQueue()
    }
    return toUpdate.size
}

internal fun MediaRepository.getAllLibraryGroupsImpl(): Flow<List<LibraryGroupEntity>> =
    (libraryGroupDao?.getAllGroups() ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getAllLibraryGroupsOnceImpl(): List<LibraryGroupEntity> =
    libraryGroupDao?.getAllGroupsOnce() ?: emptyList()

internal fun MediaRepository.observeLibraryGroupByIdImpl(groupId: Long): Flow<LibraryGroupEntity?> =
    (libraryGroupDao?.observeGroupById(groupId) ?: emptyFlow()).distinctUntilChanged()

internal fun MediaRepository.getAllLibraryGroupMembershipsImpl(): Flow<List<LibraryGroupItemEntity>> =
    (libraryGroupDao?.getAllMemberships() ?: emptyFlow()).distinctUntilChanged()

internal fun MediaRepository.observeMembershipsForGroupImpl(groupId: Long): Flow<List<LibraryGroupItemEntity>> =
    (libraryGroupDao?.observeMembershipsForGroup(groupId) ?: emptyFlow()).distinctUntilChanged()

internal fun MediaRepository.observeGroupMembershipForMediaImpl(mediaId: Long): Flow<LibraryGroupItemEntity?> =
    (libraryGroupDao?.observeMembershipForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.createLibraryGroupImpl(name: String, parentGroupId: Long? = null): Long? {
    val clean = name.trim()
    if (clean.isBlank()) return null
    val existingSibling = libraryGroupDao?.getAllGroupsOnce()
        ?.firstOrNull { it.parentGroupId == parentGroupId && it.name.trim().equals(clean, ignoreCase = true) }
    if (existingSibling != null) return existingSibling.id
    val now = System.currentTimeMillis()
    return libraryGroupDao?.insertGroup(
        LibraryGroupEntity(
            name = clean,
            parentGroupId = parentGroupId,
            createdAtMs = now,
            updatedAtMs = now
        )
    )
}

internal suspend fun MediaRepository.renameLibraryGroupImpl(groupId: Long, newName: String) {
    val clean = newName.trim()
    if (clean.isBlank()) return
    val current = libraryGroupDao?.getGroupByIdOnce(groupId)
    val duplicateSibling = libraryGroupDao?.getAllGroupsOnce()?.any {
        it.id != groupId &&
            it.parentGroupId == current?.parentGroupId &&
            it.name.trim().equals(clean, ignoreCase = true)
    } == true
    if (!duplicateSibling) {
        libraryGroupDao?.renameGroup(groupId, clean)
    }
}

internal suspend fun MediaRepository.updateLibraryGroupCoverImpl(groupId: Long, coverPath: String?) {
    val oldPath = libraryGroupDao?.getGroupByIdOnce(groupId)?.customCoverPath
    libraryGroupDao?.updateGroupCover(groupId, coverPath?.takeIf { it.isNotBlank() }, System.currentTimeMillis())
    if (!oldPath.isNullOrBlank() && oldPath != coverPath && oldPath.contains("group_covers")) {
        runCatching { java.io.File(oldPath).delete() }
    }
}

internal suspend fun MediaRepository.deleteLibraryGroupsImpl(
    groupIds: Collection<Long>,
    deleteContainedMedia: Boolean
) {
    if (groupIds.isEmpty()) return
    val dao = libraryGroupDao ?: return
    val visited = HashSet<Long>()
    val queue = ArrayDeque<Long>()
    groupIds.forEach { if (it > 0L) queue.add(it) }
    val toDelete = ArrayList<Long>()
    while (queue.isNotEmpty()) {
        val cur = queue.removeFirst()
        if (!visited.add(cur)) continue
        toDelete.add(cur)
        dao.getChildGroupIdsOnce(cur).forEach { childId ->
            if (childId !in visited) queue.add(childId)
        }
    }
    if (toDelete.isEmpty()) return
    toDelete.forEach { gid ->
        val oldCover = dao.getGroupByIdOnce(gid)?.customCoverPath
        if (!oldCover.isNullOrBlank() && oldCover.contains("group_covers")) {
            runCatching { java.io.File(oldCover).delete() }
        }
    }
    val containedMediaIds = if (deleteContainedMedia) {
        val ids = LinkedHashSet<Long>()
        toDelete.forEach { gid ->
            ids.addAll(dao.getMemberIdsForGroupOnce(gid))
        }
        ids
    } else {
        emptySet()
    }
    toDelete.asReversed().forEach { gid ->
        dao.deleteGroupById(gid)
    }
    runCatching {
        com.omnitrack.app.OmniTrackApplication.instance.preferenceManager.cleanupDeletedGroups(toDelete)
    }
    if (containedMediaIds.isNotEmpty()) {
        deleteMediaByIdsImpl(containedMediaIds)
    }
}

internal suspend fun MediaRepository.deleteLibraryGroupImpl(groupId: Long) {
    deleteLibraryGroups(listOf(groupId), deleteContainedMedia = false)
}

internal suspend fun MediaRepository.assignMediaToLibraryGroupImpl(mediaId: Long, groupId: Long?) {
    if (mediaId <= 0L) return
    val dao = libraryGroupDao ?: return
    if (groupId == null || groupId <= 0L) {
        dao.removeMediaFromGroup(mediaId)
    } else {
        dao.assignMediaIdsToGroup(groupId, listOf(mediaId))
    }
}

internal suspend fun MediaRepository.assignMediaListToLibraryGroupImpl(mediaIds: List<Long>, groupId: Long?) {
    val validIds = mediaIds.filter { it > 0L }.distinct()
    if (validIds.isEmpty()) return
    val dao = libraryGroupDao ?: return
    if (groupId == null || groupId <= 0L) {
        dao.removeMediaIdsFromGroups(validIds)
    } else {
        dao.assignMediaIdsToGroup(groupId, validIds)
    }
}

internal suspend fun MediaRepository.setLibraryGroupsForMediaImpl(mediaId: Long, groupIds: Set<Long>) {
    if (mediaId <= 0L) return
    libraryGroupDao?.setGroupsForMedia(mediaId, groupIds)
}

internal suspend fun MediaRepository.updateBatchMediaGroupsImpl(
    mediaIds: List<Long>,
    addGroupIds: Set<Long>,
    removeGroupIds: Set<Long>
) {
    libraryGroupDao?.updateGroupsForMediaList(mediaIds, addGroupIds, removeGroupIds)
}

internal suspend fun MediaRepository.removeMediaFromSpecificGroupImpl(groupId: Long, mediaId: Long) {
    if (groupId <= 0L || mediaId <= 0L) return
    val dao = libraryGroupDao ?: return
    dao.removeMediaFromSpecificGroup(groupId, mediaId)
    dao.touchGroup(groupId)
}

internal suspend fun MediaRepository.removeMediaListFromSpecificGroupImpl(groupId: Long, mediaIds: List<Long>) {
    val cleanIds = mediaIds.filter { it > 0L }.distinct()
    if (groupId <= 0L || cleanIds.isEmpty()) return
    val dao = libraryGroupDao ?: return
    dao.removeMediaIdsFromSpecificGroup(groupId, cleanIds)
    dao.touchGroup(groupId)
}

internal suspend fun MediaRepository.reorderLibraryGroupMembersImpl(groupId: Long, orderedMediaIds: List<Long>) {
    if (groupId <= 0L || orderedMediaIds.isEmpty()) return
    libraryGroupDao?.reorderGroupMembers(groupId, orderedMediaIds)
}

internal suspend fun MediaRepository.saveOrUpdateFanficWorkImpl(
    work: com.omnitrack.app.data.fanfic.FanficParsedWork,
    initialStatus: TrackingStatus = TrackingStatus.PLAN_TO_TRACK,
    targetMediaType: MediaType = MediaType.FANFICTION,
    forceTargetMediaType: Boolean = false,
    applyStatusToExisting: Boolean = false
): Pair<MediaItemEntity, Boolean> {
    val existing = findExistingMedia(
        fanficWorkId = work.workId,
        fanficSourceUrl = work.canonicalUrl,
        title = work.title,
        mediaType = targetMediaType
    )
    return if (existing != null) {
        val merged = work.toMediaItemEntity(
            status = if (applyStatusToExisting) initialStatus else existing.status,
            existing = existing,
            targetMediaType = if (forceTargetMediaType) targetMediaType else existing.mediaType,
            forceTargetMediaType = forceTargetMediaType
        )
        updateMedia(merged)
        val chaps = work.toChapterEntities(existing.id)
        if (chaps.isNotEmpty()) {
            upsertFanficChaptersPreservingReadState(existing.id, chaps)
        }
        merged to false
    } else {
        val draft = work.toMediaItemEntity(
            status = initialStatus,
            existing = null,
            targetMediaType = targetMediaType
        )
        val newId = insertMedia(draft)
        val saved = draft.copy(id = newId)
        val chaps = work.toChapterEntities(newId)
        if (chaps.isNotEmpty()) {
            upsertFanficChaptersPreservingReadState(newId, chaps)
        }
        saved to true
    }
}

internal fun MediaRepository.observeAllAudiobooksImpl(): Flow<List<LocalAudiobookEntity>> =
    (localAudiobookDao?.observeAll() ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getAllAudiobooksOnceImpl(): List<LocalAudiobookEntity> =
    localAudiobookDao?.getAllOnce().orEmpty()

internal suspend fun MediaRepository.getAudiobookByUriImpl(uri: String): LocalAudiobookEntity? =
    localAudiobookDao?.getByUri(uri)

internal fun MediaRepository.observeAudiobooksForMediaImpl(mediaId: Long): Flow<List<LocalAudiobookEntity>> =
    (localAudiobookDao?.observeAllForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

internal fun MediaRepository.observeAudiobookForMediaImpl(mediaId: Long): Flow<LocalAudiobookEntity?> =
    (localAudiobookDao?.observeForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getAudiobooksForMediaOnceImpl(mediaId: Long): List<LocalAudiobookEntity> =
    localAudiobookDao?.getForMediaOnce(mediaId).orEmpty()

internal fun MediaRepository.observeAudiobooksForEpubImpl(epubUri: String): Flow<List<LocalAudiobookEntity>> =
    (localAudiobookDao?.observeAllForEpub(epubUri) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getAudiobooksForEpubOnceImpl(epubUri: String): List<LocalAudiobookEntity> =
    localAudiobookDao?.getAllForEpubOnce(epubUri).orEmpty()

internal fun MediaRepository.observeAudiobookForEpubImpl(epubUri: String): Flow<LocalAudiobookEntity?> =
    (localAudiobookDao?.observeForEpub(epubUri) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getAudiobookForEpubOnceImpl(epubUri: String): LocalAudiobookEntity? =
    localAudiobookDao?.getForEpubOnce(epubUri)

internal fun MediaRepository.observeAudiobookLinkedMediaIdsImpl(): Flow<Set<Long>> =
    (localAudiobookDao?.observeLinkedMediaIds() ?: emptyFlow())
        .map { it.toSet() }
        .distinctUntilChanged()

internal suspend fun MediaRepository.upsertAudiobookImpl(item: LocalAudiobookEntity) {
    localAudiobookDao?.upsert(item)
}

internal suspend fun MediaRepository.upsertAudiobooksImpl(items: List<LocalAudiobookEntity>) {
    if (items.isNotEmpty()) localAudiobookDao?.upsertAll(items)
}

internal suspend fun MediaRepository.updateAudiobookPositionImpl(uri: String, positionMs: Long, chapterIndex: Int, lastPlayedMs: Long) {
    localAudiobookDao?.updatePosition(uri, positionMs, chapterIndex, lastPlayedMs)
}

internal suspend fun MediaRepository.updateAudiobookProfileImpl(
    uri: String,
    speed: Float,
    skipSilence: Boolean?,
    voiceBoostDb: Int?,
    nightLeveling: Boolean?,
    usePerBookProfile: Boolean
) {
    localAudiobookDao?.updateAudioProfile(uri, speed, skipSilence, voiceBoostDb, nightLeveling, usePerBookProfile)
}

internal suspend fun MediaRepository.updateAudiobookSyncSettingsImpl(uri: String, offset: Int, syncMode: String?) {
    localAudiobookDao?.updateSyncSettings(uri, offset, syncMode)
}

internal suspend fun MediaRepository.updateAudiobookStartChapterOffsetImpl(uri: String, offset: Int) {
    localAudiobookDao?.updateChapterSyncOffset(uri, offset.coerceIn(-5000, 5000))
}

internal suspend fun MediaRepository.reorderAudiobooksImpl(orderedUris: List<String>) {
    orderedUris.forEachIndexed { idx, uri ->
        localAudiobookDao?.updateSortOrder(uri, idx + 1)
    }
}

internal suspend fun MediaRepository.updateAudiobookLinksImpl(uri: String, mediaId: Long?, epubUri: String?) {
    localAudiobookDao?.updateLinks(uri, mediaId, epubUri)
}

internal suspend fun MediaRepository.updateAudiobookDurationImpl(uri: String, durationMs: Long) {
    if (durationMs > 0L) localAudiobookDao?.updateDuration(uri, durationMs)
}

internal suspend fun MediaRepository.unlinkOtherAudiobooksForTargetImpl(mediaId: Long?, epubUri: String?, keepUri: String) {
    if (mediaId != null && mediaId > 0L) {
        localAudiobookDao?.unlinkMediaIdExcept(mediaId, keepUri)
    }
    if (!epubUri.isNullOrBlank()) {
        localAudiobookDao?.unlinkEpubUriExcept(epubUri, keepUri)
    }
}

internal suspend fun MediaRepository.relinkAudiobookUriImpl(
    oldUri: String,
    newUri: String,
    newFileName: String? = null
): LocalAudiobookEntity? {
    if (oldUri.isBlank() || newUri.isBlank()) return null
    val oldRow = localAudiobookDao?.getByUri(oldUri) ?: return null
    if (oldUri == newUri) return oldRow
    val existingNew = localAudiobookDao?.getByUri(newUri)
    val migrated = (existingNew ?: oldRow).copy(
        uri = newUri,
        fileName = newFileName?.takeIf { it.isNotBlank() } ?: existingNew?.fileName ?: oldRow.fileName,
        mediaId = existingNew?.mediaId ?: oldRow.mediaId,
        epubUri = existingNew?.epubUri ?: oldRow.epubUri,
        positionMs = maxOf(existingNew?.positionMs ?: 0L, oldRow.positionMs),
        chapterIndex = if ((existingNew?.positionMs ?: 0L) >= oldRow.positionMs && existingNew != null) existingNew.chapterIndex else oldRow.chapterIndex,
        playbackSpeed = oldRow.playbackSpeed,
        chapterSyncOffset = oldRow.chapterSyncOffset,
        syncMode = oldRow.syncMode,
        skipSilence = oldRow.skipSilence,
        voiceBoostDb = oldRow.voiceBoostDb,
        nightLeveling = oldRow.nightLeveling,
        usePerBookProfile = oldRow.usePerBookProfile,
        lastPlayedMs = maxOf(existingNew?.lastPlayedMs ?: 0L, oldRow.lastPlayedMs)
    )
    localAudiobookDao?.upsert(migrated)
    audiobookBookmarkDao?.reassignAudiobookUri(oldUri, newUri)
    localAudiobookDao?.deleteByUri(oldUri)
    return migrated
}

internal suspend fun MediaRepository.deleteAudiobookByUriImpl(uri: String) {
    audiobookBookmarkDao?.deleteForAudiobook(uri)
    localAudiobookDao?.deleteByUri(uri)
}

internal suspend fun MediaRepository.deleteAudiobooksByFolderImpl(folderId: String) {
    val rows = localAudiobookDao?.getAllOnce().orEmpty().filter { it.folderId == folderId }
    rows.forEach { audiobookBookmarkDao?.deleteForAudiobook(it.uri) }
    localAudiobookDao?.deleteByFolder(folderId)
}

internal fun MediaRepository.observeAudiobookBookmarksImpl(audiobookUri: String): Flow<List<AudiobookBookmarkEntity>> =
    (audiobookBookmarkDao?.observeForAudiobook(audiobookUri) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.upsertAudiobookBookmarkImpl(bookmark: AudiobookBookmarkEntity): Long =
    audiobookBookmarkDao?.upsert(bookmark) ?: -1L

internal suspend fun MediaRepository.deleteAudiobookBookmarkByIdImpl(id: Long) {
    audiobookBookmarkDao?.deleteById(id)
}
