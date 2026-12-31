package com.omnitrack.app.ui.screens.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.CategoryLibraryFilterState
import com.omnitrack.app.data.preferences.ChimanewLibrarySettings
import com.omnitrack.app.data.preferences.LibraryGroupMode
import com.omnitrack.app.data.preferences.LibrarySortOption
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.TriStateFilter
import com.omnitrack.app.ui.components.StatusFilterChips
import com.omnitrack.app.ui.theme.AccentGold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal fun overlayTabFilters(
    base: ChimanewLibrarySettings,
    tabFilter: CategoryLibraryFilterState?
): ChimanewLibrarySettings {
    val f = tabFilter ?: CategoryLibraryFilterState()
    return base.copy(
        filterStarted = f.filterStarted,
        filterCompleted = f.filterCompleted,
        filterUnread = f.filterUnread,
        filterRated = f.filterRated,
        filterFavorite = f.filterFavorite,
        filterTrackers = f.filterTrackers,
        filterIncludeCategoryIds = f.filterIncludeCategoryIds,
        filterExcludeCategoryIds = f.filterExcludeCategoryIds,
        filterGroupsOnly = f.filterGroupsOnly,
        filterHideGroups = f.filterHideGroups,
        filterLocalEpubsOnly = f.filterLocalEpubsOnly,
        filterMediaTypes = f.filterMediaTypes
    )
}

internal fun resolveTabStatus(
    tabFilter: CategoryLibraryFilterState?,
    fallback: TrackingStatus = TrackingStatus.ALL
): TrackingStatus {
    val raw = tabFilter?.selectedStatus ?: return fallback
    return runCatching { TrackingStatus.valueOf(raw) }.getOrDefault(fallback)
}

@Composable
internal fun LibraryTabScaffoldContent(
    viewModel: HomeViewModel,
    prefManager: PreferenceManager,
    uiState: HomeUiState,
    dynamicTabs: List<LibraryGroupTab>,
    pagerState: androidx.compose.foundation.pager.PagerState,
    libSettings: ChimanewLibrarySettings,
    perTabLibraryFilters: Map<String, CategoryLibraryFilterState>,
    posterStyle: PosterCardStyle,
    perfSettings: com.omnitrack.app.data.preferences.PerformanceSettings,
    categoryAssignments: Map<Long, Set<Long>>,
    allLibraryGroups: List<com.omnitrack.app.data.db.entity.LibraryGroupEntity>,
    allLibraryGroupMemberships: List<com.omnitrack.app.data.db.entity.LibraryGroupItemEntity>,
    fanficNsfwMode: com.omnitrack.app.data.model.VnNsfwFilterMode,
    libFilters: HomeLibraryFilterState,
    modalState: HomeScreenUiModalState,
    tabGridStates: MutableMap<String, androidx.compose.foundation.lazy.grid.LazyGridState>,
    tabListStates: MutableMap<String, LazyListState>,
    searchFocusRequester: FocusRequester,
    onOpenLocalBookPicker: () -> Unit = {},
    onItemClick: (Long) -> Unit,
    onOpenGroupDetail: (Long) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val combineBooksAndNovels by prefManager.combineBooksAndNovels.collectAsState(initial = PreferenceManager.cachedCombineBooksAndNovels)
    val localEpubScanState by com.omnitrack.app.data.localbooks.LocalEpubScanner.scanState.collectAsState()
    val pinnedMediaIds by prefManager.pinnedMediaIds.collectAsState(initial = PreferenceManager.cachedPinnedMediaIds)
    val pinnedGroupIds by prefManager.pinnedGroupIds.collectAsState(initial = PreferenceManager.cachedPinnedGroupIds)

    val libraryBaseKey = remember(
        dynamicTabs,
        uiState.allMediaSummaries,
        uiState.selectedStatus,
        libSettings,
        perTabLibraryFilters,
        categoryAssignments,
        libFilters.selectedMangaSubtype,
        libFilters.selectedNovelSubtype,
        libFilters.selectedVnOriginSubtype,
        libFilters.selectedVnLengthSubtype,
        libFilters.selectedGamePlatform,
        libFilters.selectedGameCompletion,
        libFilters.selectedBookFormat,
        libFilters.selectedBookCategory,
        combineBooksAndNovels,
        libFilters.selectedComicPublisher,
        libFilters.selectedComicFormat,
        libFilters.selectedFanficSitesRaw,
        libFilters.selectedFanficRating,
        libFilters.selectedFanficStatus,
        libFilters.selectedFanficMinWords,
        libFilters.fanficCrossoverOnly,
        libFilters.fanficTagFilter,
        fanficNsfwMode,
        libFilters.randomShuffleNonce
    ) {
        listOf<Any?>(
            dynamicTabs, uiState.allMediaSummaries, uiState.selectedStatus, libSettings,
            perTabLibraryFilters, categoryAssignments, libFilters.selectedMangaSubtype,
            libFilters.selectedNovelSubtype, libFilters.selectedVnOriginSubtype,
            libFilters.selectedVnLengthSubtype, libFilters.selectedGamePlatform,
            libFilters.selectedGameCompletion, libFilters.selectedBookFormat,
            libFilters.selectedBookCategory, combineBooksAndNovels,
            libFilters.selectedComicPublisher, libFilters.selectedComicFormat,
            libFilters.selectedFanficSitesRaw, libFilters.selectedFanficRating,
            libFilters.selectedFanficStatus, libFilters.selectedFanficMinWords,
            libFilters.fanficCrossoverOnly, libFilters.fanficTagFilter,
            fanficNsfwMode, libFilters.randomShuffleNonce
        )
    }

    val unsearchedItemsByTabKey = remember {
        mutableStateMapOf<String, List<com.omnitrack.app.data.db.dto.MediaCardSummary>>().apply {
            if (viewModel.cachedLibraryUnsearchedKey == libraryBaseKey) {
                putAll(viewModel.cachedLibraryUnsearchedItems)
            }
        }
    }
    var unsearchedTabRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(libraryBaseKey) {
        if (viewModel.cachedLibraryUnsearchedKey == libraryBaseKey &&
            viewModel.cachedLibraryUnsearchedItems.keys.containsAll(dynamicTabs.map { it.key })
        ) {
            if (unsearchedItemsByTabKey.isEmpty()) {
                unsearchedItemsByTabKey.putAll(viewModel.cachedLibraryUnsearchedItems)
                unsearchedTabRevision++
            }
            return@LaunchedEffect
        }
        val activeIdx = pagerState.currentPage.coerceIn(0, (dynamicTabs.size - 1).coerceAtLeast(0))
        val orderedTabs = buildList {
            dynamicTabs.getOrNull(activeIdx)?.let(::add)
            dynamicTabs.getOrNull(activeIdx - 1)?.let(::add)
            dynamicTabs.getOrNull(activeIdx + 1)?.let(::add)
            dynamicTabs.forEachIndexed { idx, t ->
                if (idx != activeIdx && idx != activeIdx - 1 && idx != activeIdx + 1) add(t)
            }
        }
        val computed = HashMap<String, List<com.omnitrack.app.data.db.dto.MediaCardSummary>>(orderedTabs.size)
        val activeKeySet = dynamicTabs.mapTo(HashSet()) { it.key }
        for (tab in orderedTabs) {
            val tabFilter = perTabLibraryFilters[tab.key]
            val tabEffectiveSettings = overlayTabFilters(libSettings, tabFilter)
            val tabEffectiveStatus = resolveTabStatus(tabFilter, TrackingStatus.ALL)
            val list = withContext(Dispatchers.Default) {
                computeLibraryTabItems(
                    allSummaries = uiState.allMediaSummaries,
                    tab = tab,
                    selectedStatus = tabEffectiveStatus,
                    searchQuery = "",
                    libSettings = tabEffectiveSettings,
                    categoryAssignments = categoryAssignments,
                    fanficNsfwMode = fanficNsfwMode,
                    selectedMangaSubtype = libFilters.selectedMangaSubtype,
                    selectedNovelSubtype = libFilters.selectedNovelSubtype,
                    selectedVnOriginSubtype = libFilters.selectedVnOriginSubtype,
                    selectedVnLengthSubtype = libFilters.selectedVnLengthSubtype,
                    selectedGamePlatform = libFilters.selectedGamePlatform,
                    selectedGameCompletion = libFilters.selectedGameCompletion,
                    selectedBookFormat = libFilters.selectedBookFormat,
                    selectedBookCategory = libFilters.selectedBookCategory,
                    combineBooksAndNovels = combineBooksAndNovels,
                    selectedComicPublisher = libFilters.selectedComicPublisher,
                    selectedComicFormat = libFilters.selectedComicFormat,
                    selectedFanficSites = libFilters.selectedFanficSites,
                    selectedFanficRating = libFilters.selectedFanficRating,
                    selectedFanficStatus = libFilters.selectedFanficStatus,
                    selectedFanficMinWords = libFilters.selectedFanficMinWords,
                    fanficCrossoverOnly = libFilters.fanficCrossoverOnly,
                    fanficTagFilter = libFilters.fanficTagFilter,
                    randomShuffleNonce = libFilters.randomShuffleNonce
                )
            }
            computed[tab.key] = list
            unsearchedItemsByTabKey[tab.key] = list
            unsearchedTabRevision++
        }
        unsearchedItemsByTabKey.keys.toList().forEach { k ->
            if (k !in activeKeySet) unsearchedItemsByTabKey.remove(k)
        }
        viewModel.cachedLibraryUnsearchedKey = libraryBaseKey
        viewModel.cachedLibraryUnsearchedItems = computed
        unsearchedTabRevision++
    }

    val settledTabIndex = pagerState.settledPage.coerceIn(0, (dynamicTabs.size - 1).coerceAtLeast(0))
    val activeTab = dynamicTabs.getOrNull(settledTabIndex)
    val activeTabKey = activeTab?.key ?: "ALL"
    val activeTabFilterState = perTabLibraryFilters[activeTabKey]
    val activeTabEffectiveSettings = remember(libSettings, activeTabFilterState) {
        overlayTabFilters(libSettings, activeTabFilterState)
    }
    val activeTabEffectiveStatus = remember(activeTabFilterState) {
        resolveTabStatus(activeTabFilterState, TrackingStatus.ALL)
    }
    val sortScrollKey = Triple(libSettings.sortOption, libSettings.sortAscending, libFilters.randomShuffleNonce)
    var lastAppliedSortScrollKey by remember { mutableStateOf(sortScrollKey) }
    LaunchedEffect(sortScrollKey) {
        if (lastAppliedSortScrollKey != sortScrollKey) {
            lastAppliedSortScrollKey = sortScrollKey
            activeTab?.key?.let { k ->
                tabGridStates[k]?.scrollToItem(0)
                tabListStates[k]?.scrollToItem(0)
            }
        }
    }

    val activeTabFilteredItems = remember(activeTab?.key, modalState.debouncedSearchQuery, libraryBaseKey, unsearchedItemsByTabKey[activeTab?.key]) {
        if (activeTab == null) {
            emptyList()
        } else if (modalState.debouncedSearchQuery.isBlank()) {
            unsearchedItemsByTabKey[activeTab.key]
                ?: viewModel.cachedLibraryUnsearchedItems[activeTab.key]
                ?: computeLibraryTabItems(
                    allSummaries = uiState.allMediaSummaries,
                    tab = activeTab,
                    selectedStatus = activeTabEffectiveStatus,
                    searchQuery = "",
                    libSettings = activeTabEffectiveSettings,
                    categoryAssignments = categoryAssignments,
                    fanficNsfwMode = fanficNsfwMode,
                    selectedMangaSubtype = libFilters.selectedMangaSubtype,
                    selectedNovelSubtype = libFilters.selectedNovelSubtype,
                    selectedVnOriginSubtype = libFilters.selectedVnOriginSubtype,
                    selectedVnLengthSubtype = libFilters.selectedVnLengthSubtype,
                    selectedGamePlatform = libFilters.selectedGamePlatform,
                    selectedGameCompletion = libFilters.selectedGameCompletion,
                    selectedBookFormat = libFilters.selectedBookFormat,
                    selectedBookCategory = libFilters.selectedBookCategory,
                    combineBooksAndNovels = combineBooksAndNovels,
                    selectedComicPublisher = libFilters.selectedComicPublisher,
                    selectedComicFormat = libFilters.selectedComicFormat,
                    selectedFanficSites = libFilters.selectedFanficSites,
                    selectedFanficRating = libFilters.selectedFanficRating,
                    selectedFanficStatus = libFilters.selectedFanficStatus,
                    selectedFanficMinWords = libFilters.selectedFanficMinWords,
                    fanficCrossoverOnly = libFilters.fanficCrossoverOnly,
                    fanficTagFilter = libFilters.fanficTagFilter,
                    randomShuffleNonce = libFilters.randomShuffleNonce
                )
        } else {
            computeLibraryTabItems(
                allSummaries = uiState.allMediaSummaries,
                tab = activeTab,
                selectedStatus = activeTabEffectiveStatus,
                searchQuery = modalState.debouncedSearchQuery,
                libSettings = activeTabEffectiveSettings,
                categoryAssignments = categoryAssignments,
                fanficNsfwMode = fanficNsfwMode,
                selectedMangaSubtype = libFilters.selectedMangaSubtype,
                selectedNovelSubtype = libFilters.selectedNovelSubtype,
                selectedVnOriginSubtype = libFilters.selectedVnOriginSubtype,
                selectedVnLengthSubtype = libFilters.selectedVnLengthSubtype,
                selectedGamePlatform = libFilters.selectedGamePlatform,
                selectedGameCompletion = libFilters.selectedGameCompletion,
                selectedBookFormat = libFilters.selectedBookFormat,
                selectedBookCategory = libFilters.selectedBookCategory,
                combineBooksAndNovels = combineBooksAndNovels,
                selectedComicPublisher = libFilters.selectedComicPublisher,
                selectedComicFormat = libFilters.selectedComicFormat,
                selectedFanficSites = libFilters.selectedFanficSites,
                selectedFanficRating = libFilters.selectedFanficRating,
                selectedFanficStatus = libFilters.selectedFanficStatus,
                selectedFanficMinWords = libFilters.selectedFanficMinWords,
                fanficCrossoverOnly = libFilters.fanficCrossoverOnly,
                fanficTagFilter = libFilters.fanficTagFilter,
                randomShuffleNonce = libFilters.randomShuffleNonce
            )
        }
    }

    val activeMediaTabType = activeTab?.mediaTypeFilter
    val activeNovelTabSplit = activeTab?.novelSubtypeFilter != null
    val activeSubFilterPills = remember(
        activeMediaTabType, activeNovelTabSplit, libFilters.selectedMangaSubtype,
        libFilters.selectedNovelSubtype, libFilters.selectedVnOriginSubtype,
        libFilters.selectedVnLengthSubtype, libFilters.selectedGamePlatform,
        libFilters.selectedGameCompletion, libFilters.selectedBookFormat,
        libFilters.selectedBookCategory, combineBooksAndNovels,
        libFilters.selectedComicPublisher, libFilters.selectedComicFormat,
        libFilters.selectedFanficSitesRaw, libFilters.selectedFanficRating,
        libFilters.selectedFanficStatus, libFilters.selectedFanficMinWords,
        libFilters.fanficCrossoverOnly, libFilters.fanficTagFilter
    ) {
        buildActiveSubFilterPills(activeMediaTabType, activeNovelTabSplit, libFilters)
    }
    val hasActiveChimanewFilters = remember(activeTabEffectiveSettings, activeTabEffectiveStatus, activeSubFilterPills) {
        activeTabEffectiveStatus != TrackingStatus.ALL ||
            activeSubFilterPills.isNotEmpty() ||
            activeTabEffectiveSettings.filterStarted != TriStateFilter.OFF ||
            activeTabEffectiveSettings.filterCompleted != TriStateFilter.OFF ||
            activeTabEffectiveSettings.filterUnread != TriStateFilter.OFF ||
            activeTabEffectiveSettings.filterRated != TriStateFilter.OFF ||
            activeTabEffectiveSettings.filterFavorite != TriStateFilter.OFF ||
            activeTabEffectiveSettings.filterMediaTypes.isNotEmpty() ||
            activeTabEffectiveSettings.filterTrackers.isNotEmpty() ||
            activeTabEffectiveSettings.filterIncludeCategoryIds.isNotEmpty() ||
            activeTabEffectiveSettings.filterExcludeCategoryIds.isNotEmpty() ||
            activeTabEffectiveSettings.filterGroupsOnly ||
            activeTabEffectiveSettings.filterHideGroups ||
            activeTabEffectiveSettings.filterLocalEpubsOnly
    }
    val scrollerSortMode = remember(libSettings.sortOption) {
        when (libSettings.sortOption) {
            LibrarySortOption.ALPHA -> "TITLE"
            LibrarySortOption.COMMUNITY_RATING, LibrarySortOption.MY_RATING -> "RATING"
            else -> "RECENT"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        if (modalState.isLibraryMultiSelect) {
            LibraryMultiSelectTopBarHost(
                activeTab = activeTab,
                activeTabFilteredItems = activeTabFilteredItems,
                unsearchedItemsByTabKey = unsearchedItemsByTabKey,
                allMediaSummaries = uiState.allMediaSummaries,
                activeTabEffectiveSettings = activeTabEffectiveSettings,
                activeTabEffectiveStatus = activeTabEffectiveStatus,
                allLibraryGroups = allLibraryGroups,
                allLibraryGroupMemberships = allLibraryGroupMemberships,
                categoryAssignments = categoryAssignments,
                fanficNsfwMode = fanficNsfwMode,
                libFilters = libFilters,
                combineBooksAndNovels = combineBooksAndNovels,
                modalState = modalState
            )
        } else {
            LibraryTopActionHeader(
                totalTrackedCount = uiState.allMediaSummaries.size,
                selectedMediaType = uiState.selectedMediaType,
                hasActiveChimanewFilters = hasActiveChimanewFilters,
                isSearchVisible = modalState.isSearchVisible,
                dynamicTabs = dynamicTabs,
                pagerState = pagerState,
                tabGridStates = tabGridStates,
                tabListStates = tabListStates,
                coroutineScope = coroutineScope,
                focusManager = focusManager,
                modalState = modalState,
                onOpenLocalBookPicker = onOpenLocalBookPicker,
                isScanningNewEntries = localEpubScanState.isScanning,
                onScanLibraryForNewEntries = { viewModel.scanLibraryForNewEntries() },
                onCancelScanLibraryForNewEntries = { viewModel.cancelScanLibraryForNewEntries() }
            )
        }

        AnimatedVisibility(visible = modalState.isSearchVisible && !modalState.isLibraryMultiSelect) {
            IsolatedLibrarySearchBar(
                externalQuery = modalState.searchQuery,
                focusRequester = searchFocusRequester,
                onQueryChange = { modalState.searchQuery = it }
            )
        }

        val tabCounts by produceState(
            initialValue = if (!libSettings.showTabItemCounts) emptyMap() else unsearchedItemsByTabKey.mapValues { it.value.size },
            libSettings.showTabItemCounts,
            modalState.debouncedSearchQuery,
            libraryBaseKey,
            unsearchedItemsByTabKey.size,
            unsearchedTabRevision
        ) {
            value = if (!libSettings.showTabItemCounts) {
                emptyMap()
            } else if (modalState.debouncedSearchQuery.isBlank()) {
                val cachedFallback = if (viewModel.cachedLibraryUnsearchedKey == libraryBaseKey) {
                    viewModel.cachedLibraryUnsearchedItems
                } else emptyMap()
                dynamicTabs.mapNotNull { tab ->
                    val count = unsearchedItemsByTabKey[tab.key]?.size ?: cachedFallback[tab.key]?.size
                    if (count != null) tab.key to count else null
                }.toMap()
            } else {
                withContext(Dispatchers.Default) {
                    dynamicTabs.associate { tab ->
                        val tabFilter = perTabLibraryFilters[tab.key]
                        val tabSettings = overlayTabFilters(libSettings, tabFilter)
                        val tabStatus = resolveTabStatus(tabFilter, TrackingStatus.ALL)
                        tab.key to computeLibraryTabItems(
                            allSummaries = uiState.allMediaSummaries,
                            tab = tab,
                            selectedStatus = tabStatus,
                            searchQuery = modalState.debouncedSearchQuery,
                            libSettings = tabSettings,
                            categoryAssignments = categoryAssignments,
                            fanficNsfwMode = fanficNsfwMode,
                            selectedMangaSubtype = libFilters.selectedMangaSubtype,
                            selectedNovelSubtype = libFilters.selectedNovelSubtype,
                            selectedVnOriginSubtype = libFilters.selectedVnOriginSubtype,
                            selectedVnLengthSubtype = libFilters.selectedVnLengthSubtype,
                            selectedGamePlatform = libFilters.selectedGamePlatform,
                            selectedGameCompletion = libFilters.selectedGameCompletion,
                            selectedBookFormat = libFilters.selectedBookFormat,
                            selectedBookCategory = libFilters.selectedBookCategory,
                            combineBooksAndNovels = combineBooksAndNovels,
                            selectedComicPublisher = libFilters.selectedComicPublisher,
                            selectedComicFormat = libFilters.selectedComicFormat,
                            selectedFanficSites = libFilters.selectedFanficSites,
                            selectedFanficRating = libFilters.selectedFanficRating,
                            selectedFanficStatus = libFilters.selectedFanficStatus,
                            selectedFanficMinWords = libFilters.selectedFanficMinWords,
                            fanficCrossoverOnly = libFilters.fanficCrossoverOnly,
                            fanficTagFilter = libFilters.fanficTagFilter,
                            sort = false,
                            randomShuffleNonce = libFilters.randomShuffleNonce
                        ).size
                    }
                }
            }
        }

        val filteredTabKeys = remember(dynamicTabs, perTabLibraryFilters) {
            dynamicTabs.mapNotNull { tab ->
                val f = perTabLibraryFilters[tab.key] ?: return@mapNotNull null
                val active = f.selectedStatus != "ALL" ||
                    f.filterStarted != TriStateFilter.OFF ||
                    f.filterCompleted != TriStateFilter.OFF ||
                    f.filterUnread != TriStateFilter.OFF ||
                    f.filterRated != TriStateFilter.OFF ||
                    f.filterFavorite != TriStateFilter.OFF ||
                    f.filterMediaTypes.isNotEmpty() ||
                    f.filterTrackers.isNotEmpty() ||
                    f.filterIncludeCategoryIds.isNotEmpty() ||
                    f.filterExcludeCategoryIds.isNotEmpty() ||
                    f.filterGroupsOnly ||
                    f.filterHideGroups ||
                    f.filterLocalEpubsOnly
                if (active) tab.key else null
            }.toSet()
        }

        val tabScrollJobRef = remember { arrayOf<kotlinx.coroutines.Job?>(null) }
        if (libSettings.showCategoryTabs && dynamicTabs.size > 1) {
            ChimanewLibraryGroupTabRow(
                tabs = dynamicTabs,
                selectedPage = pagerState.targetPage.coerceIn(0, dynamicTabs.lastIndex),
                showCounts = libSettings.showTabItemCounts,
                countsByKey = tabCounts,
                filteredTabKeys = filteredTabKeys,
                onTabSelected = { idx ->
                    val target = idx.coerceIn(0, dynamicTabs.lastIndex)
                    if (target != pagerState.targetPage || pagerState.currentPage != target) {
                        tabScrollJobRef[0]?.cancel()
                        tabScrollJobRef[0] = coroutineScope.launch {
                            runCatching {
                                pagerState.animateScrollToPage(
                                    page = target,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            }
                        }
                    }
                }
            )
        }

        if (libSettings.groupMode != LibraryGroupMode.BY_STATUS && !modalState.isLibraryMultiSelect) {
            StatusFilterChips(
                selectedStatus = activeTabEffectiveStatus,
                onStatusSelected = { status ->
                    coroutineScope.launch {
                        prefManager.updateTabLibraryFilter(activeTabKey) { it.copy(selectedStatus = status.name) }
                    }
                },
                mediaType = activeMediaTabType,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }

        LibraryActiveSubFilterRow(
            visible = activeSubFilterPills.isNotEmpty() && !modalState.isLibraryMultiSelect,
            activeSubFilterPills = activeSubFilterPills,
            activeMediaTabType = activeMediaTabType,
            libFilters = libFilters
        )

        Spacer(modifier = Modifier.height(6.dp))

        if (uiState.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AccentGold, modifier = Modifier.size(32.dp), strokeWidth = 2.dp)
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isLandscapeScreen = maxWidth >= 600.dp
                val resolvedCols = when {
                    posterStyle.isLandscape -> if (isLandscapeScreen) 2 else 1
                    isLandscapeScreen -> libSettings.landscapeColumns.coerceIn(4, 8)
                    libSettings.portraitColumns > 0 -> libSettings.portraitColumns.coerceIn(2, 6)
                    else -> ((maxWidth - 28.dp) / (posterStyle.widthDp.dp + 8.dp)).roundToInt().coerceIn(1, 6)
                }
                val isDense = resolvedCols >= 4 && !posterStyle.isLandscape
                val groupById = remember(allLibraryGroups) { allLibraryGroups.associateBy { it.id } }
                val groupIdsByMediaId = remember(allLibraryGroupMemberships) {
                    allLibraryGroupMemberships.groupBy({ it.mediaId }, { it.groupId }).mapValues { it.value.toSet() }
                }
                val orderedMembersByGroupId = remember(allLibraryGroupMemberships) {
                    allLibraryGroupMemberships.groupBy { it.groupId }
                        .mapValues { (_, list) -> list.sortedWith(compareBy({ it.sortOrder }, { it.addedAtMs })) }
                }
                val summaryById = remember(uiState.allMediaSummaries) {
                    uiState.allMediaSummaries.associateBy { it.id }
                }

                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = if (perfSettings.prefetchAdjacentTabs) 1 else 0,
                    key = { idx -> dynamicTabs.getOrNull(idx)?.key ?: "page_$idx" },
                    modifier = Modifier.fillMaxSize()
                ) { pageIndex ->
                    val pageTab = dynamicTabs.getOrNull(pageIndex) ?: LibraryGroupTab("ALL", "All")
                    val pageTabFilter = perTabLibraryFilters[pageTab.key]
                    val pageLibSettings = remember(libSettings, pageTabFilter) {
                        overlayTabFilters(libSettings, pageTabFilter)
                    }
                    val pageStatus = remember(pageTabFilter) {
                        resolveTabStatus(pageTabFilter, TrackingStatus.ALL)
                    }
                    LibraryPagerPageContent(
                        pageIndex = pageIndex,
                        pageTab = pageTab,
                        libraryBaseKey = libraryBaseKey,
                        unsearchedItemsByTabKey = unsearchedItemsByTabKey,
                        viewModel = viewModel,
                        uiState = uiState,
                        libSettings = pageLibSettings,
                        pageStatus = pageStatus,
                        posterStyle = posterStyle,
                        perfSettings = perfSettings,
                        categoryAssignments = categoryAssignments,
                        allLibraryGroups = allLibraryGroups,
                        groupById = groupById,
                        groupIdsByMediaId = groupIdsByMediaId,
                        orderedMembersByGroupId = orderedMembersByGroupId,
                        summaryById = summaryById,
                        fanficNsfwMode = fanficNsfwMode,
                        libFilters = libFilters,
                        modalState = modalState,
                        pagerState = pagerState,
                        resolvedCols = resolvedCols,
                        isDense = isDense,
                        scrollerSortMode = scrollerSortMode,
                        tabGridStates = tabGridStates,
                        tabListStates = tabListStates,
                        combineBooksAndNovels = combineBooksAndNovels,
                        pinnedMediaIds = pinnedMediaIds,
                        pinnedGroupIds = pinnedGroupIds,
                        onItemClick = onItemClick,
                        onOpenGroupDetail = onOpenGroupDetail
                    )
                }
            }
        }
    }
}
