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

data class ProgressUndoEvent(
    val mediaId: Long,
    val title: String,
    val deltaLabel: String,
    val previousProgress: Double,
    val previousStatus: TrackingStatus,
    val previousAudioMinutes: Int? = null,
    val previousPlaytimeHours: Double = 0.0,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Immutable
data class HomeUiState(
    val mediaSummaries: List<MediaCardSummary> = emptyList(),
    val allMediaSummaries: List<MediaCardSummary> = emptyList(),
    val selectedMediaType: MediaType = MediaType.ALL,
    val selectedStatus: TrackingStatus = TrackingStatus.ALL,
    val isLoading: Boolean = true,
    val isSeeded: Boolean = false
)

@Immutable
data class DiscoverShelfState(
    val items: List<SearchResultItem> = emptyList(),
    val page: Int = 1,
    val isLoading: Boolean = false,
    val hasMore: Boolean = true
)

// Split: member bodies live in HomeViewModelPart*.kt as internal extension functions;
// the wrappers below preserve the original API and stored-field order.
class HomeViewModel(
    internal val repository: MediaRepository,
    internal val coverCache: com.omnitrack.app.data.cache.CoverCache? = null,
    internal val diskCache: coil3.disk.DiskCache? = null
) : ViewModel() {

    internal val _selectedMediaType = MutableStateFlow(MediaType.ALL)
    internal val _selectedStatus = MutableStateFlow(TrackingStatus.ALL)
    internal val _isLoading = MutableStateFlow(true)

    // Persistent Discover Search State (survives navigation to detail screen & back)
    val discoverSearchQuery = MutableStateFlow("")
    val discoverSelectedFilter = MutableStateFlow(MediaType.ALL)
    val discoverSearchResults = MutableStateFlow<List<com.omnitrack.app.data.search.SearchResultItem>>(emptyList())
    val discoverIsSearching = MutableStateFlow(false)
    val discoverAiResolutionBanner = MutableStateFlow<String?>(null)
    val discoverUseAiSearch = MutableStateFlow<Boolean?>(null)

    internal val releaseCalendarRepository = ReleaseCalendarRepository()
    internal val homeSearchRepository = OmniSearchRepository()
    internal val heroEnrichmentRepository = EnrichmentRepository()
    internal val heroPrefetchedKeys = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    internal val _rawCalendarReleases = MutableStateFlow<List<CalendarReleaseItem>>(emptyList())
    internal val _isLoadingCalendar = MutableStateFlow(false)
    val isLoadingCalendar: StateFlow<Boolean> = _isLoadingCalendar.asStateFlow()

    internal val _trendingItems = MutableStateFlow<List<SearchResultItem>>(emptyList())
    val trendingItems: StateFlow<List<SearchResultItem>> = _trendingItems.asStateFlow()
    internal val _isLoadingTrending = MutableStateFlow(false)
    val isLoadingTrending: StateFlow<Boolean> = _isLoadingTrending.asStateFlow()

    internal val _categoryDiscoverShelves = MutableStateFlow<Map<HomeRowKey, List<SearchResultItem>>>(emptyMap())
    val categoryDiscoverShelves: StateFlow<Map<HomeRowKey, List<SearchResultItem>>> = _categoryDiscoverShelves.asStateFlow()

    internal val _addonRails = MutableStateFlow<List<com.omnitrack.app.data.addons.AddonCatalogRail>>(emptyList())
    val addonRails: StateFlow<List<com.omnitrack.app.data.addons.AddonCatalogRail>> = _addonRails.asStateFlow()
    internal var lastAddonSettingsSignature: String = ""

    fun loadCatalogAddonRails(
        settings: com.omnitrack.app.data.preferences.CatalogAddonsSettings,
        force: Boolean = false
    ) = loadCatalogAddonRailsImpl(settings = settings, force = force)
    internal val loadingDiscoverShelves = java.util.Collections.synchronizedSet(mutableSetOf<HomeRowKey>())
    internal val homeDiscoverPages = java.util.concurrent.ConcurrentHashMap<HomeRowKey, Int>()

    internal val _discoverShelves = MutableStateFlow<Map<String, DiscoverShelfState>>(emptyMap())
    val discoverShelves: StateFlow<Map<String, DiscoverShelfState>> = _discoverShelves.asStateFlow()
    internal val loadingDiscoverIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    // Discover Overhaul state flows (Critics' Pick, Streaming Services, Top 10 Today, Taste-Matched, Curated Rows, Swipe Queue)
    internal val _streamingProviders = MutableStateFlow<List<StreamingProviderChip>>(emptyList())
    val streamingProviders: StateFlow<List<StreamingProviderChip>> = _streamingProviders.asStateFlow()
    internal val _selectedStreamingProviderId = MutableStateFlow<Int?>(null)
    val selectedStreamingProviderId: StateFlow<Int?> = _selectedStreamingProviderId.asStateFlow()
    internal val _streamingServiceTitles = MutableStateFlow<List<SearchResultItem>>(emptyList())
    val streamingServiceTitles: StateFlow<List<SearchResultItem>> = _streamingServiceTitles.asStateFlow()
    internal val _isLoadingStreamingTitles = MutableStateFlow(false)
    val isLoadingStreamingTitles: StateFlow<Boolean> = _isLoadingStreamingTitles.asStateFlow()
    internal val _top10TodayItems = MutableStateFlow<List<SearchResultItem>>(emptyList())
    val top10TodayItems: StateFlow<List<SearchResultItem>> = _top10TodayItems.asStateFlow()
    internal val _tasteMatchedSeed = MutableStateFlow<MediaCardSummary?>(null)
    val tasteMatchedSeed: StateFlow<MediaCardSummary?> = _tasteMatchedSeed.asStateFlow()
    internal val _tasteMatchedItems = MutableStateFlow<List<SearchResultItem>>(emptyList())
    val tasteMatchedItems: StateFlow<List<SearchResultItem>> = _tasteMatchedItems.asStateFlow()
    internal val _selectedCuratedRowKey = MutableStateFlow("under_90")
    val selectedCuratedRowKey: StateFlow<String> = _selectedCuratedRowKey.asStateFlow()
    internal val _curatedRowItems = MutableStateFlow<List<SearchResultItem>>(emptyList())
    val curatedRowItems: StateFlow<List<SearchResultItem>> = _curatedRowItems.asStateFlow()
    internal val _isLoadingCuratedRow = MutableStateFlow(false)
    val isLoadingCuratedRow: StateFlow<Boolean> = _isLoadingCuratedRow.asStateFlow()
    internal val _dailyCriticsPick = MutableStateFlow<SearchResultItem?>(null)
    val dailyCriticsPick: StateFlow<SearchResultItem?> = _dailyCriticsPick.asStateFlow()
    internal val _dailyCriticsPicksByMedia = MutableStateFlow<Map<MediaType, SearchResultItem>>(emptyMap())
    val dailyCriticsPicksByMedia: StateFlow<Map<MediaType, SearchResultItem>> = _dailyCriticsPicksByMedia.asStateFlow()
    internal val inFlightCriticsPickMedia = java.util.Collections.synchronizedSet(mutableSetOf<MediaType>())
    internal val _skippedSwipeKeys = MutableStateFlow<Set<String>>(emptySet())
    val skippedSwipeKeys: StateFlow<Set<String>> = _skippedSwipeKeys.asStateFlow()
    internal var loadedHighlightsKey: String? = null
    internal var loadedCalendarWindowDays: Int = 14
    internal var loadedDiscoverLanguage: com.omnitrack.app.data.preferences.PreferredTitleLanguage? = null

    internal val _undoEvent = MutableStateFlow<ProgressUndoEvent?>(null)
    val undoEvent: StateFlow<ProgressUndoEvent?> = _undoEvent.asStateFlow()

    val watchedTimestamps90d: StateFlow<List<Long>> = repository
        .getWatchedTimestampsSince(System.currentTimeMillis() - 90L * 24L * 60L * 60L * 1000L)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allCategories: StateFlow<List<CategoryEntity>> = repository
        .getAllCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allLibraryGroups: StateFlow<List<LibraryGroupEntity>> = repository
        .getAllLibraryGroups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allLibraryGroupMemberships: StateFlow<List<LibraryGroupItemEntity>> = repository
        .getAllLibraryGroupMemberships()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    internal val _heroClearLogos = MutableStateFlow<Map<String, String>>(PreferenceManager.cachedHeroClearLogos)
    val heroClearLogos: StateFlow<Map<String, String>> = _heroClearLogos.asStateFlow()
    internal val _inFlightHeroLogoKeys = MutableStateFlow<Set<String>>(emptySet())
    val inFlightHeroLogoKeys: StateFlow<Set<String>> = _inFlightHeroLogoKeys.asStateFlow()
    internal val _resolvedEmptyHeroLogoKeys = MutableStateFlow<Set<String>>(emptySet())
    val resolvedEmptyHeroLogoKeys: StateFlow<Set<String>> = _resolvedEmptyHeroLogoKeys.asStateFlow()
    internal val inFlightHeroLogos = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    internal val heroLogoSemaphore = Semaphore(4)
    var discoverLastDebounceQuery: String? = null
    var discoverLastExecutedQuery: String? = null
    var discoverLastExecutedFilter: MediaType? = null
    var discoverLastExecutedAi: Boolean? = null
    var discoverLastEffectiveQuery: String? = null
    var discoverLastEffectiveFilter: MediaType? = null
    var discoverGridScrollIndex: Int = 0
    var discoverGridScrollOffset: Int = 0
    var discoverLastResetFilter: MediaType? = null
    var discoverLastResetLayout: Any? = null

    // Hoisted navigation, active tab, & scroll states so Back navigation preserves exact screen and scroll offset everywhere
    var currentNavDestination by mutableStateOf(NavDestination.HOME)
    var pendingLibraryTabKey by mutableStateOf<String?>(null)
    var savedLibraryTabKey by mutableStateOf<String?>(null)
    var savedLibraryPageIndex by mutableIntStateOf(0)
    var isLibrarySearchVisible by mutableStateOf(false)
    var librarySearchQuery by mutableStateOf("")
    var libraryDebouncedSearchQuery by mutableStateOf("")
    var showLibraryFilterSheet by mutableStateOf(false)
    var librarySheetActiveTab by mutableIntStateOf(0)
    val librarySheetTabScrollStates = List(4) { androidx.compose.foundation.ScrollState(initial = 0) }
    val homeListState = androidx.compose.foundation.lazy.LazyListState()
    val discoverBrowseListState = androidx.compose.foundation.lazy.LazyListState()
    val discoverGridState = androidx.compose.foundation.lazy.grid.LazyGridState()
    val historyListState = androidx.compose.foundation.lazy.LazyListState()
    val settingsScrollState = androidx.compose.foundation.ScrollState(initial = 0)
    val releaseCalendarUiState = com.omnitrack.app.ui.screens.home.views.ReleaseCalendarUiState()
    val tabGridStates = mutableMapOf<String, androidx.compose.foundation.lazy.grid.LazyGridState>()
    val tabListStates = mutableMapOf<String, androidx.compose.foundation.lazy.LazyListState>()
    var cachedLibraryUnsearchedKey: Any? = null
    var cachedLibraryUnsearchedItems: Map<String, List<MediaCardSummary>> = emptyMap()

    val uiState: StateFlow<HomeUiState> = buildHomeUiStateFlow()

    init {
        initializeLibraryMaintenance()
    }

    internal fun launchQuietStartupExternalSync() = launchQuietStartupExternalSyncImpl()

    fun scanLibraryForNewEntries() = scanLibraryForNewEntriesImpl()

    fun cancelScanLibraryForNewEntries() =
        com.omnitrack.app.data.localbooks.LocalEpubScanner.cancelScanNewEntries()

    private fun initializeLibraryMaintenance() = initializeLibraryMaintenanceImpl()

    fun selectMediaType(type: MediaType) = selectMediaTypeImpl(type = type)

    fun selectStatus(status: TrackingStatus) = selectStatusImpl(status = status)

    internal val preferredTitleLanguageFlow: Flow<PreferredTitleLanguage> = runCatching {
        com.omnitrack.app.OmniTrackApplication.instance.preferenceManager.preferredTitleLanguage
    }.getOrElse {
        kotlinx.coroutines.flow.flowOf(PreferenceManager.cachedPreferredTitleLanguage)
    }

    val calendarReleases: StateFlow<List<CalendarReleaseItem>> = buildHomeCalendarReleasesFlow()

    fun loadReleaseCalendar(force: Boolean = false, daysAhead: Int = 14) = loadReleaseCalendarImpl(force = force, daysAhead = daysAhead)

    fun loadHomeTrending(force: Boolean = false) = loadHomeTrendingImpl(force = force)

    fun incrementProgress(id: Long, mediaType: MediaType, currentProgress: Double, totalProgress: Double?) =
        incrementProgressImpl(id = id, mediaType = mediaType, currentProgress = currentProgress, totalProgress = totalProgress)

    fun undoLastProgress() = undoLastProgressImpl()

    fun dismissUndoEvent() = dismissUndoEventImpl()

    fun incrementProgress(summary: MediaCardSummary) = incrementProgressImpl(summary = summary)

    fun incrementProgress(item: MediaItemEntity) = incrementProgressImpl(item = item)

    fun setMediaStatus(summary: MediaCardSummary, status: TrackingStatus) = setMediaStatusImpl(summary = summary, status = status)

    fun markCompleted(summary: MediaCardSummary) = markCompletedImpl(summary = summary)

    fun addMediaFromSearch(
        searchResult: SearchResultItem,
        status: TrackingStatus = TrackingStatus.PLAN_TO_TRACK,
        onAdded: (Long) -> Unit = {}
    ) = addMediaFromSearchImpl(searchResult = searchResult, status = status, onAdded = onAdded)

    fun resolveHeroClearLogos(entries: List<Pair<String, MediaItemEntity>>) = resolveHeroClearLogosImpl(entries = entries)

    fun loadHomeDiscoverShelf(rowKey: HomeRowKey, tmdbApiKey: String? = null) = loadHomeDiscoverShelfImpl(rowKey = rowKey, tmdbApiKey = tmdbApiKey)

    internal suspend fun fetchShelfByDef(
        def: DiscoverShelfDef,
        page: Int,
        effectiveTmdbKey: String
    ): List<SearchResultItem> = fetchShelfByDefImpl(def = def, page = page, effectiveTmdbKey = effectiveTmdbKey)

    internal fun overviewShelfCategoryForAllId(shelfId: String): MediaType? = overviewShelfCategoryForAllIdImpl(shelfId = shelfId)

    fun loadDiscoverCategoryShelves(
        filter: MediaType,
        tmdbApiKey: String? = null,
        disabledCategories: Set<String> = emptySet(),
        disabledShelves: Set<String> = emptySet(),
        titleLanguage: com.omnitrack.app.data.preferences.PreferredTitleLanguage = PreferenceManager.cachedPreferredTitleLanguage
    ) =
        loadDiscoverCategoryShelvesImpl(
            filter = filter, tmdbApiKey = tmdbApiKey, disabledCategories = disabledCategories,
            disabledShelves = disabledShelves, titleLanguage = titleLanguage
        )

    fun loadMoreDiscoverShelf(shelfId: String, tmdbApiKey: String? = null) = loadMoreDiscoverShelfImpl(shelfId = shelfId, tmdbApiKey = tmdbApiKey)

    fun loadMoreHomeDiscoverShelf(rowKey: HomeRowKey, tmdbApiKey: String? = null) = loadMoreHomeDiscoverShelfImpl(rowKey = rowKey, tmdbApiKey = tmdbApiKey)

    fun removeFromHistory(mediaId: Long) = removeFromHistoryImpl(mediaId = mediaId)

    fun deleteMediaItem(mediaId: Long) = deleteMediaItemImpl(mediaId = mediaId)

    fun batchMarkCompleted(ids: Collection<Long>) = batchMarkCompletedImpl(ids = ids)

    fun batchMarkUnread(ids: Collection<Long>) = batchMarkUnreadImpl(ids = ids)

    fun batchIncrementProgress(summaries: Collection<MediaCardSummary>) = batchIncrementProgressImpl(summaries = summaries)

    fun batchSetStatus(ids: Collection<Long>, status: TrackingStatus) = batchSetStatusImpl(ids = ids, status = status)

    fun batchSyncToTrackers(ids: Collection<Long>, onDone: (Int) -> Unit = {}) = batchSyncToTrackersImpl(ids = ids, onDone = onDone)

    fun batchRemoveFromHistory(ids: Collection<Long>) = batchRemoveFromHistoryImpl(ids = ids)

    fun batchDeleteItems(ids: Collection<Long>) = batchDeleteItemsImpl(ids = ids)

    fun batchUnlinkOnlineMetadata(ids: Collection<Long>, onDone: (Int) -> Unit = {}) = batchUnlinkOnlineMetadataImpl(ids = ids, onDone = onDone)

    fun createCategory(name: String, onCreated: (Long) -> Unit = {}) = createCategoryImpl(name = name, onCreated = onCreated)

    fun renameCategory(category: CategoryEntity, newName: String) = renameCategoryImpl(category = category, newName = newName)

    fun toggleCategoryVisibility(category: CategoryEntity) = toggleCategoryVisibilityImpl(category = category)

    fun reorderCategories(ordered: List<CategoryEntity>) = reorderCategoriesImpl(ordered = ordered)

    fun deleteCategory(category: CategoryEntity, prefManager: PreferenceManager) = deleteCategoryImpl(category = category, prefManager = prefManager)

    fun createLibraryGroup(name: String, onCreated: (Long) -> Unit = {}, parentGroupId: Long? = null) =
        createLibraryGroupImpl(name = name, onCreated = onCreated, parentGroupId = parentGroupId)

    fun renameLibraryGroup(groupId: Long, newName: String) = renameLibraryGroupImpl(groupId = groupId, newName = newName)

    fun updateLibraryGroupCover(groupId: Long, coverPath: String?) = updateLibraryGroupCoverImpl(groupId = groupId, coverPath = coverPath)

    fun deleteLibraryGroup(groupId: Long) = deleteLibraryGroupImpl(groupId = groupId)

    fun batchDeleteGroups(
        groupIds: Collection<Long>,
        looseMediaIds: Collection<Long> = emptyList(),
        deleteContainedMedia: Boolean
    ) = batchDeleteGroupsImpl(groupIds = groupIds, looseMediaIds = looseMediaIds, deleteContainedMedia = deleteContainedMedia)

    fun assignMediaToGroup(mediaId: Long, groupId: Long?) = assignMediaToGroupImpl(mediaId = mediaId, groupId = groupId)

    fun assignMediaListToGroup(mediaIds: List<Long>, groupId: Long?) = assignMediaListToGroupImpl(mediaIds = mediaIds, groupId = groupId)

    fun setMediaGroups(mediaId: Long, groupIds: Set<Long>) = setMediaGroupsImpl(mediaId = mediaId, groupIds = groupIds)

    fun updateBatchMediaGroups(mediaIds: List<Long>, addGroupIds: Set<Long>, removeGroupIds: Set<Long>) =
        updateBatchMediaGroupsImpl(mediaIds = mediaIds, addGroupIds = addGroupIds, removeGroupIds = removeGroupIds)

    fun removeMediaFromGroup(groupId: Long, mediaId: Long) = removeMediaFromGroupImpl(groupId = groupId, mediaId = mediaId)

    fun removeMediaListFromGroup(groupId: Long, mediaIds: List<Long>) = removeMediaListFromGroupImpl(groupId = groupId, mediaIds = mediaIds)

    fun reorderLibraryGroupMembers(groupId: Long, orderedMediaIds: List<Long>) = reorderLibraryGroupMembersImpl(groupId = groupId, orderedMediaIds = orderedMediaIds)

    fun createCustomMediaEntry(
        entity: MediaItemEntity,
        categoryIds: Set<Long> = emptySet(),
        prefManager: PreferenceManager? = null,
        vnRoutes: List<com.omnitrack.app.ui.components.CustomVnRouteDraft> = emptyList(),
        onCreated: (Long) -> Unit = {}
    ) = createCustomMediaEntryImpl(entity = entity, categoryIds = categoryIds, prefManager = prefManager, vnRoutes = vnRoutes, onCreated = onCreated)

    fun prefetchLocalHeroRatings(
        item: MediaCardSummary,
        existingCached: CachedMultiRatings?,
        preferenceManager: PreferenceManager
    ) = prefetchLocalHeroRatingsImpl(item = item, existingCached = existingCached, preferenceManager = preferenceManager)

    fun prefetchSearchHeroRatings(
        item: SearchResultItem,
        existingCached: CachedMultiRatings?,
        preferenceManager: PreferenceManager
    ) = prefetchSearchHeroRatingsImpl(item = item, existingCached = existingCached, preferenceManager = preferenceManager)

    internal fun prefetchHeroRatingsCore(
        cacheKey: String,
        mediaId: Long?,
        mediaType: MediaType,
        title: String,
        nativeTitle: String?,
        anilistId: Long?,
        malId: Long?,
        tmdbId: Long?,
        imdbId: String?,
        bangumiId: Long?,
        steamAppId: Long?,
        igdbId: Long?,
        vndbId: String?,
        hardcoverId: String?,
        openLibraryId: String?,
        bookAuthor: String?,
        existingCached: CachedMultiRatings?,
        preferenceManager: PreferenceManager
    ) =
        prefetchHeroRatingsCoreImpl(
            cacheKey = cacheKey, mediaId = mediaId, mediaType = mediaType, title = title, nativeTitle = nativeTitle,
            anilistId = anilistId, malId = malId, tmdbId = tmdbId, imdbId = imdbId, bangumiId = bangumiId,
            steamAppId = steamAppId, igdbId = igdbId, vndbId = vndbId, hardcoverId = hardcoverId,
            openLibraryId = openLibraryId, bookAuthor = bookAuthor, existingCached = existingCached,
            preferenceManager = preferenceManager
        )

    fun observeMediaById(id: Long): Flow<MediaItemEntity?> = observeMediaByIdImpl(id = id)

    internal fun deleteLocalArtFileIfNeeded(path: String?) = deleteLocalArtFileIfNeededImpl(path = path)

    fun updateItemCover(mediaId: Long, newCoverUrl: String) = updateItemCoverImpl(mediaId = mediaId, newCoverUrl = newCoverUrl)

    fun updateItemCustomCoverPath(mediaId: Long, path: String?) = updateItemCustomCoverPathImpl(mediaId = mediaId, path = path)

    fun updateItemBanner(mediaId: Long, newBannerUrl: String) = updateItemBannerImpl(mediaId = mediaId, newBannerUrl = newBannerUrl)

    fun updateItemCustomBannerPath(mediaId: Long, path: String?) = updateItemCustomBannerPathImpl(mediaId = mediaId, path = path)

    fun resetItemCover(mediaId: Long) = resetItemCoverImpl(mediaId = mediaId)

    fun resetItemBanner(mediaId: Long) = resetItemBannerImpl(mediaId = mediaId)

    fun toggleItemDisableBanner(mediaId: Long) = toggleItemDisableBannerImpl(mediaId = mediaId)

    fun updateItemArtworkRole(mediaId: Long, role: String) = updateItemArtworkRoleImpl(mediaId = mediaId, role = role)

    fun updateItemBannerFraming(mediaId: Long, focalX: Float, focalY: Float, zoom: Float) =
        updateItemBannerFramingImpl(mediaId = mediaId, focalX = focalX, focalY = focalY, zoom = zoom)

    fun updateItemExcludedArtSources(mediaId: Long, sources: Set<String>) = updateItemExcludedArtSourcesImpl(mediaId = mediaId, sources = sources)

    fun loadDiscoverHighlights(
        mediaFilter: MediaType,
        regionPref: String,
        tmdbApiKey: String? = null,
        force: Boolean = false
    ) = loadDiscoverHighlightsImpl(mediaFilter = mediaFilter, regionPref = regionPref, tmdbApiKey = tmdbApiKey, force = force)

    fun selectStreamingProvider(providerId: Int, regionPref: String, mediaFilter: MediaType, tmdbApiKey: String? = null) =
        selectStreamingProviderImpl(providerId = providerId, regionPref = regionPref, mediaFilter = mediaFilter, tmdbApiKey = tmdbApiKey)

    fun loadDailyCriticsPickForMedia(mediaType: MediaType, tmdbApiKey: String? = null) = loadDailyCriticsPickForMediaImpl(mediaType = mediaType, tmdbApiKey = tmdbApiKey)

    fun selectCuratedRow(rowKey: String, tmdbApiKey: String? = null) = selectCuratedRowImpl(rowKey = rowKey, tmdbApiKey = tmdbApiKey)

    internal fun swipeQueueKey(item: SearchResultItem): String = swipeQueueKeyImpl(item = item)

    fun skipSwipeQueueItem(item: SearchResultItem) = skipSwipeQueueItemImpl(item = item)

    fun unskipSwipeQueueItem(item: SearchResultItem) = unskipSwipeQueueItemImpl(item = item)

    fun undoAddSwipeQueueItem(item: SearchResultItem) = undoAddSwipeQueueItemImpl(item = item)

    fun buildSwipeQueue(allMedia: List<MediaCardSummary>): List<SearchResultItem> = buildSwipeQueueImpl(allMedia = allMedia)

    companion object {
        @Volatile
        internal var hasRunStartupExternalSync: Boolean = false

        @Volatile
        internal var hasRunLegacyMaintenance: Boolean = false

        fun factory(
            repository: MediaRepository,
            coverCache: com.omnitrack.app.data.cache.CoverCache? = null,
            diskCache: coil3.disk.DiskCache? = null
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return HomeViewModel(repository, coverCache, diskCache) as T
                }
            }
        }
    }
}
