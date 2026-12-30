package com.omnitrack.app.ui.screens.home

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.omnitrack.app.ui.components.NavDestination
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.data.enrichment.CalendarReleaseItem
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.enrichment.ReleaseCalendarRepository
import com.omnitrack.app.data.model.BookTrackingMode
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.DiscoverShelfCatalog
import com.omnitrack.app.data.preferences.DiscoverShelfDef
import com.omnitrack.app.data.preferences.HomeRowKey
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.data.search.OmniSearchRepository
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.data.search.StreamingProviderChip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// Split from HomeViewModel.kt (pure move, no behaviour change).

internal fun HomeViewModel.loadHomeDiscoverShelfImpl(rowKey: HomeRowKey, tmdbApiKey: String? = null) {
    if (!rowKey.name.startsWith("DISCOVER_")) return
    if (_categoryDiscoverShelves.value.containsKey(rowKey)) return
    if (!loadingDiscoverShelves.add(rowKey)) return
    viewModelScope.launch {
        try {
            val effectiveTmdbKey = tmdbApiKey?.takeIf { it.isNotBlank() } ?: PreferenceManager.cachedTmdbApiKey
            val items = when (rowKey) {
                HomeRowKey.DISCOVER_ANIME -> homeSearchRepository.fetchDiscoverAnimeShelves("trending")
                HomeRowKey.DISCOVER_MANGA -> homeSearchRepository.fetchDiscoverMangaShelves("trending")
                HomeRowKey.DISCOVER_COMICS -> com.omnitrack.app.data.enrichment.ComicEnrichmentSource()
                    .fetchDiscoverComicsShelves("trending")
                HomeRowKey.DISCOVER_NOVELS -> coroutineScope {
                    val wnDef = async { runCatching { homeSearchRepository.fetchDiscoverNovelsShelves("top_webnovels") }.getOrDefault(emptyList()) }
                    val lnDef = async { runCatching { homeSearchRepository.fetchDiscoverNovelsShelves("trending_ln") }.getOrDefault(emptyList()) }
                    val wn = wnDef.await()
                    val ln = lnDef.await()
                    val combined = mutableListOf<SearchResultItem>()
                    val maxLen = maxOf(wn.size, ln.size)
                    for (i in 0 until maxLen) {
                        if (i < wn.size) combined.add(wn[i])
                        if (i < ln.size) combined.add(ln[i])
                    }
                    combined.distinctBy { it.title.trim().lowercase() }
                }
                HomeRowKey.DISCOVER_BOOKS -> homeSearchRepository.fetchDiscoverBooksShelves("trending")
                HomeRowKey.DISCOVER_SHOWS -> homeSearchRepository.fetchDiscoverShowsShelves("trending", effectiveTmdbKey)
                HomeRowKey.DISCOVER_MOVIES -> homeSearchRepository.fetchDiscoverMoviesShelves("trending", effectiveTmdbKey)
                HomeRowKey.DISCOVER_GAMES -> homeSearchRepository.fetchDiscoverGamesShelves("trending")
                HomeRowKey.DISCOVER_VNS -> homeSearchRepository.fetchDiscoverVisualNovelsShelves("popular")
                HomeRowKey.DISCOVER_FANFICTION -> {
                    val ao3Cookie = com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
                        .getFanficCookie(com.omnitrack.app.data.model.FanficSite.AO3)
                    com.omnitrack.app.data.fanfic.FanficSiteEngine.fetchAo3DiscoverShelf("ao3_kudos", page = 1, cookie = ao3Cookie)
                }
                else -> emptyList()
            }
            if (items.isNotEmpty()) {
                _categoryDiscoverShelves.value = _categoryDiscoverShelves.value + (rowKey to items)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        } finally {
            loadingDiscoverShelves.remove(rowKey)
        }
    }
}

internal suspend fun HomeViewModel.fetchShelfByDefImpl(
    def: DiscoverShelfDef,
    page: Int,
    effectiveTmdbKey: String
): List<SearchResultItem> {
    return when (def.category) {
        MediaType.ALL -> when (def.shelfKey) {
            "anime_trending" -> homeSearchRepository.fetchDiscoverAnimeShelves("trending", page)
            "manga_trending" -> homeSearchRepository.fetchDiscoverMangaShelves("trending", page)
            "comic_trending" -> com.omnitrack.app.data.enrichment.ComicEnrichmentSource()
                .fetchDiscoverComicsShelves("trending", page)
            "novel_webnovels" -> homeSearchRepository.fetchDiscoverNovelsShelves("top_webnovels", page)
            "show_trending" -> homeSearchRepository.fetchDiscoverShowsShelves("trending", effectiveTmdbKey, page)
            "movie_trending" -> homeSearchRepository.fetchDiscoverMoviesShelves("trending", effectiveTmdbKey, page)
            "book_trending" -> homeSearchRepository.fetchDiscoverBooksShelves("trending", page)
            "game_trending" -> homeSearchRepository.fetchDiscoverGamesShelves("trending", page)
            "vn_popular" -> homeSearchRepository.fetchDiscoverVisualNovelsShelves("popular", page)
            "fanfic_trending" -> {
                val ao3Cookie = com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
                    .getFanficCookie(com.omnitrack.app.data.model.FanficSite.AO3)
                com.omnitrack.app.data.fanfic.FanficSiteEngine.fetchAo3DiscoverShelf("ao3_kudos", page, ao3Cookie)
            }
            else -> emptyList()
        }
        MediaType.ANIME -> homeSearchRepository.fetchDiscoverAnimeShelves(def.shelfKey, page)
        MediaType.MANGA -> homeSearchRepository.fetchDiscoverMangaShelves(def.shelfKey, page)
        MediaType.COMIC -> com.omnitrack.app.data.enrichment.ComicEnrichmentSource()
            .fetchDiscoverComicsShelves(def.shelfKey, page)
        MediaType.NOVEL -> homeSearchRepository.fetchDiscoverNovelsShelves(def.shelfKey, page)
        MediaType.BOOK -> homeSearchRepository.fetchDiscoverBooksShelves(def.shelfKey, page)
        MediaType.SHOW -> homeSearchRepository.fetchDiscoverShowsShelves(def.shelfKey, effectiveTmdbKey, page)
        MediaType.MOVIE -> homeSearchRepository.fetchDiscoverMoviesShelves(def.shelfKey, effectiveTmdbKey, page)
        MediaType.GAME -> homeSearchRepository.fetchDiscoverGamesShelves(def.shelfKey, page)
        MediaType.VISUAL_NOVEL -> homeSearchRepository.fetchDiscoverVisualNovelsShelves(def.shelfKey, page)
        MediaType.FANFICTION -> {
            when {
                def.shelfKey.startsWith("wattpad_") -> {
                    val wpCookie = com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
                        .getFanficCookie(com.omnitrack.app.data.model.FanficSite.WATTPAD)
                    com.omnitrack.app.data.fanfic.FanficSiteEngine.fetchWattpadDiscoverShelf(def.shelfKey, page, wpCookie)
                }
                def.shelfKey.startsWith("aff_") -> {
                    val affCookie = com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
                        .getFanficCookie(com.omnitrack.app.data.model.FanficSite.ASIANFANFICS)
                    com.omnitrack.app.data.fanfic.FanficSiteEngine.fetchAsianfanficsDiscoverShelf(def.shelfKey, page, affCookie)
                }
                else -> {
                    val ao3Cookie = com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
                        .getFanficCookie(com.omnitrack.app.data.model.FanficSite.AO3)
                    com.omnitrack.app.data.fanfic.FanficSiteEngine.fetchAo3DiscoverShelf(def.shelfKey, page, ao3Cookie)
                }
            }
        }
    }
}

internal fun HomeViewModel.overviewShelfCategoryForAllIdImpl(shelfId: String): MediaType? = when (shelfId) {
    "ALL:anime_trending" -> MediaType.ANIME
    "ALL:manga_trending" -> MediaType.MANGA
    "ALL:comic_trending" -> MediaType.COMIC
    "ALL:novel_webnovels" -> MediaType.NOVEL
    "ALL:show_trending" -> MediaType.SHOW
    "ALL:movie_trending" -> MediaType.MOVIE
    "ALL:book_trending" -> MediaType.BOOK
    "ALL:game_trending" -> MediaType.GAME
    "ALL:vn_popular" -> MediaType.VISUAL_NOVEL
    "ALL:fanfic_trending" -> MediaType.FANFICTION
    else -> null
}

internal fun HomeViewModel.loadDiscoverCategoryShelvesImpl(
    filter: MediaType,
    tmdbApiKey: String? = null,
    disabledCategories: Set<String> = emptySet(),
    disabledShelves: Set<String> = emptySet(),
    titleLanguage: com.omnitrack.app.data.preferences.PreferredTitleLanguage = PreferenceManager.cachedPreferredTitleLanguage
) {
    val targetDefs = DiscoverShelfCatalog.shelvesForCategory(filter).filter { def ->
        if (def.id in disabledShelves) return@filter false
        val mapped = if (filter == MediaType.ALL) overviewShelfCategoryForAllId(def.id) else null
        mapped == null || mapped.name !in disabledCategories
    }
    if (targetDefs.isEmpty()) return

    val languageChanged = loadedDiscoverLanguage != null && loadedDiscoverLanguage != titleLanguage
    loadedDiscoverLanguage = titleLanguage
    if (languageChanged) {
        _discoverShelves.value = emptyMap()
        _dailyCriticsPicksByMedia.value = emptyMap()
    }

    val effectiveTmdbKey = tmdbApiKey?.takeIf { it.isNotBlank() } ?: PreferenceManager.cachedTmdbApiKey
    viewModelScope.launch {
        val pendingDefs = targetDefs.filter { def ->
            val cur = _discoverShelves.value[def.id]
            (languageChanged || cur == null || cur.items.isEmpty()) && loadingDiscoverIds.add(def.id)
        }
        if (pendingDefs.isEmpty()) return@launch
        val loadingUpdates = pendingDefs.associate { def ->
            val prev = _discoverShelves.value[def.id] ?: DiscoverShelfState()
            def.id to prev.copy(isLoading = true)
        }
        _discoverShelves.value = _discoverShelves.value + loadingUpdates

        try {
            val shelfSemaphore = Semaphore(4)
            val pendingFlush = java.util.concurrent.ConcurrentHashMap<String, DiscoverShelfState>()
            val flushJob = launch(Dispatchers.Default) {
                while (true) {
                    kotlinx.coroutines.delay(140L)
                    if (pendingFlush.isNotEmpty()) {
                        val batch = HashMap<String, DiscoverShelfState>()
                        pendingFlush.keys.toList().forEach { k ->
                            pendingFlush.remove(k)?.let { batch[k] = it }
                        }
                        if (batch.isNotEmpty()) {
                            _discoverShelves.update { it + batch }
                        }
                    }
                }
            }
            try {
                coroutineScope {
                    pendingDefs.map { def ->
                        async(Dispatchers.IO) {
                            shelfSemaphore.withPermit {
                                try {
                                    val fetched = fetchShelfByDef(def, 1, effectiveTmdbKey)
                                        .distinctBy { "${it.mediaType}_${it.title.trim().lowercase()}" }
                                    pendingFlush[def.id] = DiscoverShelfState(
                                        items = fetched,
                                        page = 1,
                                        isLoading = false,
                                        hasMore = fetched.size >= 8
                                    )
                                } catch (e: Exception) {
                                    if (e is CancellationException) throw e
                                    val prev = _discoverShelves.value[def.id] ?: DiscoverShelfState()
                                    pendingFlush[def.id] = prev.copy(isLoading = false)
                                } finally {
                                    loadingDiscoverIds.remove(def.id)
                                }
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                flushJob.cancel()
                if (pendingFlush.isNotEmpty()) {
                    val remaining = HashMap(pendingFlush)
                    pendingFlush.clear()
                    _discoverShelves.update { it + remaining }
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) {
                pendingDefs.forEach { loadingDiscoverIds.remove(it.id) }
                throw e
            }
        }
    }
}

internal fun HomeViewModel.loadMoreDiscoverShelfImpl(shelfId: String, tmdbApiKey: String? = null) {
    val def = DiscoverShelfCatalog.allShelves.firstOrNull { it.id == shelfId } ?: return
    val current = _discoverShelves.value[shelfId] ?: DiscoverShelfState()
    if (!current.hasMore || current.isLoading) return
    if (!loadingDiscoverIds.add(shelfId)) return

    val nextPage = current.page + 1
    val effectiveTmdbKey = tmdbApiKey?.takeIf { it.isNotBlank() } ?: PreferenceManager.cachedTmdbApiKey
    _discoverShelves.value = _discoverShelves.value + (shelfId to current.copy(isLoading = true))

    viewModelScope.launch {
        try {
            val more = fetchShelfByDef(def, nextPage, effectiveTmdbKey)
            val existingKeys = current.items.mapTo(HashSet()) { "${it.mediaType}_${it.title.trim().lowercase()}" }
            val uniqueNew = more.filter { "${it.mediaType}_${it.title.trim().lowercase()}" !in existingKeys }
            _discoverShelves.value = _discoverShelves.value + (
                shelfId to DiscoverShelfState(
                    items = current.items + uniqueNew,
                    page = nextPage,
                    isLoading = false,
                    hasMore = uniqueNew.isNotEmpty()
                )
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            _discoverShelves.value = _discoverShelves.value + (shelfId to current.copy(isLoading = false))
        } finally {
            loadingDiscoverIds.remove(shelfId)
        }
    }
}

internal fun HomeViewModel.loadMoreHomeDiscoverShelfImpl(rowKey: HomeRowKey, tmdbApiKey: String? = null) {
    if (!rowKey.name.startsWith("DISCOVER_")) return
    if (!loadingDiscoverShelves.add(rowKey)) return
    val nextPage = (homeDiscoverPages[rowKey] ?: 1) + 1
    viewModelScope.launch {
        try {
            val effectiveTmdbKey = tmdbApiKey?.takeIf { it.isNotBlank() } ?: PreferenceManager.cachedTmdbApiKey
            val more = when (rowKey) {
                HomeRowKey.DISCOVER_ANIME -> homeSearchRepository.fetchDiscoverAnimeShelves("trending", nextPage)
                HomeRowKey.DISCOVER_MANGA -> homeSearchRepository.fetchDiscoverMangaShelves("trending", nextPage)
                HomeRowKey.DISCOVER_COMICS -> com.omnitrack.app.data.enrichment.ComicEnrichmentSource()
                    .fetchDiscoverComicsShelves("trending", nextPage)
                HomeRowKey.DISCOVER_NOVELS -> coroutineScope {
                    val wnDef = async { runCatching { homeSearchRepository.fetchDiscoverNovelsShelves("top_webnovels", nextPage) }.getOrDefault(emptyList()) }
                    val lnDef = async { runCatching { homeSearchRepository.fetchDiscoverNovelsShelves("trending_ln", nextPage) }.getOrDefault(emptyList()) }
                    val wn = wnDef.await()
                    val ln = lnDef.await()
                    val combined = mutableListOf<SearchResultItem>()
                    val maxLen = maxOf(wn.size, ln.size)
                    for (i in 0 until maxLen) {
                        if (i < wn.size) combined.add(wn[i])
                        if (i < ln.size) combined.add(ln[i])
                    }
                    combined.distinctBy { it.title.trim().lowercase() }
                }
                HomeRowKey.DISCOVER_BOOKS -> homeSearchRepository.fetchDiscoverBooksShelves("trending", nextPage)
                HomeRowKey.DISCOVER_SHOWS -> homeSearchRepository.fetchDiscoverShowsShelves("trending", effectiveTmdbKey, nextPage)
                HomeRowKey.DISCOVER_MOVIES -> homeSearchRepository.fetchDiscoverMoviesShelves("trending", effectiveTmdbKey, nextPage)
                HomeRowKey.DISCOVER_GAMES -> homeSearchRepository.fetchDiscoverGamesShelves("trending", nextPage)
                HomeRowKey.DISCOVER_VNS -> homeSearchRepository.fetchDiscoverVisualNovelsShelves("popular", nextPage)
                HomeRowKey.DISCOVER_FANFICTION -> {
                    val ao3Cookie = com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
                        .getFanficCookie(com.omnitrack.app.data.model.FanficSite.AO3)
                    com.omnitrack.app.data.fanfic.FanficSiteEngine.fetchAo3DiscoverShelf("ao3_kudos", nextPage, ao3Cookie)
                }
                else -> emptyList()
            }
            if (more.isNotEmpty()) {
                homeDiscoverPages[rowKey] = nextPage
                val existing = _categoryDiscoverShelves.value[rowKey].orEmpty()
                val seen = existing.mapTo(HashSet()) { "${it.mediaType}_${it.title.trim().lowercase()}" }
                val merged = existing + more.filter { "${it.mediaType}_${it.title.trim().lowercase()}" !in seen }
                _categoryDiscoverShelves.value = _categoryDiscoverShelves.value + (rowKey to merged)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        } finally {
            loadingDiscoverShelves.remove(rowKey)
        }
    }
}

internal fun HomeViewModel.removeFromHistoryImpl(mediaId: Long) {
    viewModelScope.launch {
        val entity = repository.getMediaByIdOnce(mediaId) ?: return@launch
        repository.updateMedia(entity.copy(lastUpdated = 0L))
    }
}

internal fun HomeViewModel.deleteMediaItemImpl(mediaId: Long) {
    viewModelScope.launch {
        repository.deleteMediaById(mediaId)
    }
}

internal fun HomeViewModel.batchMarkCompletedImpl(ids: Collection<Long>) {
    if (ids.isEmpty()) return
    viewModelScope.launch {
        val now = System.currentTimeMillis()
        for (id in ids) {
            val entity = repository.getMediaByIdOnce(id) ?: continue
            val nextProg = if (entity.totalProgress != null && entity.totalProgress > 0.0) {
                entity.totalProgress
            } else if (entity.mediaType == MediaType.MOVIE) {
                1.0
            } else {
                entity.currentProgress
            }
            if (entity.mediaType == MediaType.FANFICTION) {
                runCatching {
                    repository.getFanficChaptersOnce(id).forEach { ch ->
                        if (!ch.isRead) {
                            repository.updateFanficChapter(ch.copy(isRead = true, readAtMs = now))
                        }
                    }
                }
            }
            repository.updateMedia(
                entity.copy(
                    status = TrackingStatus.COMPLETED,
                    currentProgress = nextProg,
                    lastUpdated = now
                )
            )
        }
    }
}

internal fun HomeViewModel.batchMarkUnreadImpl(ids: Collection<Long>) {
    if (ids.isEmpty()) return
    viewModelScope.launch {
        val now = System.currentTimeMillis()
        for (id in ids) {
            val entity = repository.getMediaByIdOnce(id) ?: continue
            if (entity.mediaType == MediaType.FANFICTION) {
                runCatching {
                    repository.getFanficChaptersOnce(id).forEach { ch ->
                        if (ch.isRead) {
                            repository.updateFanficChapter(ch.copy(isRead = false, readAtMs = null))
                        }
                    }
                }
            }
            repository.updateMedia(
                entity.copy(
                    status = TrackingStatus.PLAN_TO_TRACK,
                    currentProgress = 0.0,
                    playtimeHours = 0.0,
                    bookAudioMinutes = if (entity.bookAudioMinutes != null) 0 else null,
                    lastUpdated = now
                )
            )
        }
    }
}

internal fun HomeViewModel.batchIncrementProgressImpl(summaries: Collection<MediaCardSummary>) {
    if (summaries.isEmpty()) return
    summaries.forEach { incrementProgress(it) }
}

internal fun HomeViewModel.batchSetStatusImpl(ids: Collection<Long>, status: TrackingStatus) {
    if (ids.isEmpty()) return
    viewModelScope.launch {
        val now = System.currentTimeMillis()
        for (id in ids) {
            val entity = repository.getMediaByIdOnce(id) ?: continue
            val nextProg = if (status == TrackingStatus.COMPLETED && entity.totalProgress != null && entity.totalProgress > 0.0) {
                entity.totalProgress
            } else {
                entity.currentProgress
            }
            repository.updateMedia(
                entity.copy(
                    status = status,
                    currentProgress = nextProg,
                    lastUpdated = now
                )
            )
        }
    }
}

internal fun HomeViewModel.batchSyncToTrackersImpl(ids: Collection<Long>, onDone: (Int) -> Unit = {}) {
    if (ids.isEmpty()) return
    viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        var syncedCount = 0
        val engine = com.omnitrack.app.OmniTrackApplication.instance.trackerSyncEngine
        for (id in ids) {
            val entity = repository.getMediaByIdOnce(id) ?: continue
            val outcomes = runCatching { engine.pushItemToTrackers(entity) }.getOrDefault(emptyList())
            if (outcomes.any { it.success }) syncedCount++
        }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            onDone(syncedCount)
        }
    }
}

internal fun HomeViewModel.batchRemoveFromHistoryImpl(ids: Collection<Long>) {
    if (ids.isEmpty()) return
    viewModelScope.launch {
        for (id in ids) {
            val entity = repository.getMediaByIdOnce(id) ?: continue
            repository.updateMedia(entity.copy(lastUpdated = 0L))
        }
    }
}

internal fun HomeViewModel.batchDeleteItemsImpl(ids: Collection<Long>) {
    if (ids.isEmpty()) return
    val snapshot = ids.toList()
    viewModelScope.launch(Dispatchers.IO) {
        repository.deleteMediaByIds(snapshot)
    }
}

internal fun HomeViewModel.batchUnlinkOnlineMetadataImpl(ids: Collection<Long>, onDone: (Int) -> Unit = {}) {
    if (ids.isEmpty()) return
    viewModelScope.launch {
        val count = runCatching {
            com.omnitrack.app.data.localbooks.LocalEpubScanner.unlinkOnlineMetadataForLocalEpubs(
                repository = repository,
                targetMediaIds = ids.toSet()
            )
        }.getOrDefault(0)
        onDone(count)
    }
}

internal fun HomeViewModel.createCategoryImpl(name: String, onCreated: (Long) -> Unit = {}) {
    val trimmed = name.trim()
    if (trimmed.isBlank()) return
    viewModelScope.launch {
        val nextOrder = (allCategories.value.maxOfOrNull { it.orderIndex } ?: -1) + 1
        val insertedId = repository.insertCategory(
            CategoryEntity(name = trimmed, orderIndex = nextOrder, isVisible = true)
        )
        onCreated(insertedId)
    }
}

internal fun HomeViewModel.renameCategoryImpl(category: CategoryEntity, newName: String) {
    val trimmed = newName.trim()
    if (trimmed.isBlank()) return
    viewModelScope.launch {
        repository.updateCategory(category.copy(name = trimmed))
    }
}

internal fun HomeViewModel.toggleCategoryVisibilityImpl(category: CategoryEntity) {
    viewModelScope.launch {
        repository.updateCategory(category.copy(isVisible = !category.isVisible))
    }
}

internal fun HomeViewModel.reorderCategoriesImpl(ordered: List<CategoryEntity>) {
    viewModelScope.launch {
        val updated = ordered.mapIndexed { idx, cat -> cat.copy(orderIndex = idx) }
        repository.insertAllCategories(updated)
    }
}

internal fun HomeViewModel.deleteCategoryImpl(category: CategoryEntity, prefManager: PreferenceManager) {
    viewModelScope.launch {
        repository.deleteCategory(category)
        prefManager.removeCategoryFromAllMedia(category.id)
    }
}

internal fun HomeViewModel.createLibraryGroupImpl(name: String, onCreated: (Long) -> Unit = {}, parentGroupId: Long? = null) {
    val clean = name.trim()
    if (clean.isBlank()) return
    viewModelScope.launch {
        val newId = repository.createLibraryGroup(clean, parentGroupId = parentGroupId)
        if (newId != null && newId > 0L) onCreated(newId)
    }
}

internal fun HomeViewModel.renameLibraryGroupImpl(groupId: Long, newName: String) {
    viewModelScope.launch { repository.renameLibraryGroup(groupId, newName) }
}

internal fun HomeViewModel.updateLibraryGroupCoverImpl(groupId: Long, coverPath: String?) {
    viewModelScope.launch { repository.updateLibraryGroupCover(groupId, coverPath) }
}

internal fun HomeViewModel.deleteLibraryGroupImpl(groupId: Long) {
    viewModelScope.launch { repository.deleteLibraryGroup(groupId) }
}

internal fun HomeViewModel.batchDeleteGroupsImpl(
    groupIds: Collection<Long>,
    looseMediaIds: Collection<Long> = emptyList(),
    deleteContainedMedia: Boolean
) {
    if (groupIds.isEmpty() && looseMediaIds.isEmpty()) return
    val gSnapshot = groupIds.toList()
    val mSnapshot = looseMediaIds.toList()
    viewModelScope.launch(Dispatchers.IO) {
        if (gSnapshot.isNotEmpty()) {
            repository.deleteLibraryGroups(gSnapshot, deleteContainedMedia = deleteContainedMedia)
        }
        if (mSnapshot.isNotEmpty()) {
            repository.deleteMediaByIds(mSnapshot)
        }
    }
}

internal fun HomeViewModel.assignMediaToGroupImpl(mediaId: Long, groupId: Long?) {
    viewModelScope.launch { repository.assignMediaToLibraryGroup(mediaId, groupId) }
}

internal fun HomeViewModel.assignMediaListToGroupImpl(mediaIds: List<Long>, groupId: Long?) {
    viewModelScope.launch { repository.assignMediaListToLibraryGroup(mediaIds, groupId) }
}

internal fun HomeViewModel.setMediaGroupsImpl(mediaId: Long, groupIds: Set<Long>) {
    viewModelScope.launch { repository.setLibraryGroupsForMedia(mediaId, groupIds) }
}

internal fun HomeViewModel.updateBatchMediaGroupsImpl(mediaIds: List<Long>, addGroupIds: Set<Long>, removeGroupIds: Set<Long>) {
    viewModelScope.launch { repository.updateBatchMediaGroups(mediaIds, addGroupIds, removeGroupIds) }
}

internal fun HomeViewModel.removeMediaFromGroupImpl(groupId: Long, mediaId: Long) {
    viewModelScope.launch { repository.removeMediaFromSpecificGroup(groupId, mediaId) }
}

internal fun HomeViewModel.removeMediaListFromGroupImpl(groupId: Long, mediaIds: List<Long>) {
    viewModelScope.launch { repository.removeMediaListFromSpecificGroup(groupId, mediaIds) }
}

internal fun HomeViewModel.reorderLibraryGroupMembersImpl(groupId: Long, orderedMediaIds: List<Long>) {
    viewModelScope.launch { repository.reorderLibraryGroupMembers(groupId, orderedMediaIds) }
}

internal fun HomeViewModel.createCustomMediaEntryImpl(
    entity: MediaItemEntity,
    categoryIds: Set<Long> = emptySet(),
    prefManager: PreferenceManager? = null,
    vnRoutes: List<com.omnitrack.app.ui.components.CustomVnRouteDraft> = emptyList(),
    onCreated: (Long) -> Unit = {}
) {
    viewModelScope.launch {
        val now = System.currentTimeMillis()
        val prepared = entity.copy(
            isCustomEntry = true,
            lastUpdated = now
        )
        val insertedId = repository.insertMedia(prepared)
        val pref = prefManager ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
        if (insertedId > 0L && pref != null) {
            val targetCats = if (categoryIds.isNotEmpty()) {
                categoryIds
            } else {
                pref.chimanewLibrarySettings.firstOrNull()?.defaultCategoryId?.let { setOf(it) } ?: emptySet()
            }
            if (targetCats.isNotEmpty()) {
                pref.setMediaCategories(insertedId, targetCats)
            }
        }
        if (insertedId > 0L && prepared.mediaType == MediaType.VISUAL_NOVEL && vnRoutes.isNotEmpty()) {
            val routeEntities = vnRoutes.mapIndexedNotNull { idx, draft ->
                val clean = draft.routeName.trim()
                if (clean.isBlank()) null
                else com.omnitrack.app.data.db.entity.VnRouteEntity(
                    mediaId = insertedId,
                    routeName = clean,
                    routeType = draft.routeType,
                    characterImageUrl = draft.imageUrl,
                    imageFocalX = draft.imageFocalX,
                    imageFocalY = draft.imageFocalY,
                    imageZoom = draft.imageZoom,
                    isCompleted = draft.isCompleted,
                    completedAtMs = if (draft.isCompleted) now else null,
                    isSpoiler = draft.isSpoiler,
                    playtimeHours = draft.playtimeHours?.takeIf { it > 0.0 },
                    userRating = draft.userRating,
                    userNote = draft.userNote,
                    isBookmarked = draft.isBookmarked,
                    sortOrder = idx
                )
            }
            if (routeEntities.isNotEmpty()) {
                repository.insertVnRoutes(routeEntities)
            }
        }
        if (coverCache != null && diskCache != null && prepared.coverUrl.startsWith("http")) {
            coverCache.promoteFromDiskCache(prepared.coverUrl, diskCache)
        }
        onCreated(insertedId)
    }
}

internal fun HomeViewModel.prefetchLocalHeroRatingsImpl(
    item: MediaCardSummary,
    existingCached: CachedMultiRatings?,
    preferenceManager: PreferenceManager
) {
    if (item.isCustomEntry) return
    val key = com.omnitrack.app.data.preferences.heroRatingsCacheKey(item.id, item.mediaType, item.title)
    prefetchHeroRatingsCore(
        cacheKey = key,
        mediaId = item.id,
        mediaType = item.mediaType,
        title = item.title,
        nativeTitle = item.nativeTitle,
        anilistId = item.anilistId,
        malId = item.malId,
        tmdbId = item.tmdbId,
        imdbId = item.imdbId,
        bangumiId = item.bangumiId,
        steamAppId = item.steamAppId,
        igdbId = item.igdbId,
        vndbId = item.vndbId,
        hardcoverId = item.hardcoverId,
        openLibraryId = item.openLibraryId,
        bookAuthor = item.bookAuthor,
        existingCached = existingCached,
        preferenceManager = preferenceManager
    )
}

internal fun HomeViewModel.prefetchSearchHeroRatingsImpl(
    item: SearchResultItem,
    existingCached: CachedMultiRatings?,
    preferenceManager: PreferenceManager
) {
    val key = com.omnitrack.app.data.preferences.heroRatingsCacheKey(null, item.mediaType, item.title)
    prefetchHeroRatingsCore(
        cacheKey = key,
        mediaId = null,
        mediaType = item.mediaType,
        title = item.title,
        nativeTitle = item.nativeTitle,
        anilistId = item.anilistId,
        malId = item.malId,
        tmdbId = item.tmdbId,
        imdbId = item.imdbId,
        bangumiId = item.bangumiId,
        steamAppId = item.steamAppId,
        igdbId = null,
        vndbId = item.vndbId,
        hardcoverId = null,
        openLibraryId = item.openLibraryId,
        bookAuthor = item.bookAuthor,
        existingCached = existingCached,
        preferenceManager = preferenceManager
    )
}
