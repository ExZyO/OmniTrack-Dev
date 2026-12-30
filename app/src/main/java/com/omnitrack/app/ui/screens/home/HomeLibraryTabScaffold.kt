package com.omnitrack.app.ui.screens.home

import androidx.compose.animation.AnimatedVisibility
import kotlin.math.roundToInt
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.ChimanewLibrarySettings
import com.omnitrack.app.data.preferences.LibraryGroupMode
import com.omnitrack.app.data.preferences.LibrarySortOption
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.TriStateFilter
import com.omnitrack.app.ui.components.MultiSelectTopBar
import com.omnitrack.app.ui.components.StatusFilterChips
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch

internal fun overlayTabFilters(
    base: ChimanewLibrarySettings,
    tabFilter: com.omnitrack.app.data.preferences.CategoryLibraryFilterState?
): ChimanewLibrarySettings {
    val f = tabFilter ?: com.omnitrack.app.data.preferences.CategoryLibraryFilterState()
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
    tabFilter: com.omnitrack.app.data.preferences.CategoryLibraryFilterState?,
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
    perTabLibraryFilters: Map<String, com.omnitrack.app.data.preferences.CategoryLibraryFilterState>,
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
    val haptic = LocalHapticFeedback.current
    val combineBooksAndNovels by prefManager.combineBooksAndNovels.collectAsState(initial = PreferenceManager.cachedCombineBooksAndNovels)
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
            val list = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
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
        activeMediaTabType,
        activeNovelTabSplit,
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
        libFilters.fanficTagFilter
    ) {
        buildList<Pair<String, () -> Unit>> {
            when (activeMediaTabType) {
                MediaType.MANGA -> {
                    if (libFilters.selectedMangaSubtype != "ALL") {
                        val activeSubtypes = libFilters.selectedMangaSubtype.split(",")
                            .map { it.trim().uppercase() }
                            .filter { it.isNotEmpty() && it != "ALL" }
                        activeSubtypes.forEach { stKey ->
                            add(stKey.lowercase().replaceFirstChar { it.uppercase() } to {
                                val remaining = activeSubtypes.filter { it != stKey }
                                libFilters.selectedMangaSubtype = if (remaining.isEmpty()) "ALL" else remaining.joinToString(",")
                            })
                        }
                    }
                }
                MediaType.NOVEL -> {
                    if (!activeNovelTabSplit && libFilters.selectedNovelSubtype != "ALL") {
                        add((if (libFilters.selectedNovelSubtype == "LIGHT_NOVEL") "Light Novel" else "Web Novel") to { libFilters.selectedNovelSubtype = "ALL" })
                    }
                }
                MediaType.VISUAL_NOVEL -> {
                    if (libFilters.selectedVnOriginSubtype != "ALL") add(libFilters.selectedVnOriginSubtype to { libFilters.selectedVnOriginSubtype = "ALL" })
                    if (libFilters.selectedVnLengthSubtype != "ALL") add(libFilters.selectedVnLengthSubtype to { libFilters.selectedVnLengthSubtype = "ALL" })
                }
                MediaType.GAME -> {
                    if (libFilters.selectedGamePlatform != "ALL") add(libFilters.selectedGamePlatform to { libFilters.selectedGamePlatform = "ALL" })
                    if (libFilters.selectedGameCompletion != "ALL") add(libFilters.selectedGameCompletion to { libFilters.selectedGameCompletion = "ALL" })
                }
                MediaType.BOOK -> {
                    if (libFilters.selectedBookFormat != "ALL") add(libFilters.selectedBookFormat to { libFilters.selectedBookFormat = "ALL" })
                    if (libFilters.selectedBookCategory != "ALL") {
                        val activeCats = libFilters.selectedBookCategory.split(",").filter { it.isNotBlank() && it != "ALL" }
                        activeCats.forEach { catKey ->
                            val niceLabel = when (catKey) {
                                "BOOK" -> "Books"
                                "LIGHT_NOVEL" -> "Light Novels"
                                "WEB_NOVEL" -> "Web Novels"
                                else -> catKey
                            }
                            add(niceLabel to {
                                val remaining = activeCats.filter { it != catKey }
                                libFilters.selectedBookCategory = if (remaining.isEmpty()) "ALL" else remaining.joinToString(",")
                            })
                        }
                    }
                }
                MediaType.COMIC -> {
                    if (libFilters.selectedComicPublisher != "ALL") add(libFilters.selectedComicPublisher to { libFilters.selectedComicPublisher = "ALL" })
                    if (libFilters.selectedComicFormat != "ALL") add(libFilters.selectedComicFormat.replace("_", " ") to { libFilters.selectedComicFormat = "ALL" })
                }
                MediaType.FANFICTION -> {
                    libFilters.selectedFanficSites.sorted().forEach { site ->
                        add(site to { libFilters.selectedFanficSitesRaw = (libFilters.selectedFanficSites - site).joinToString(",") })
                    }
                    if (libFilters.selectedFanficRating != "ALL") add("Rated ${libFilters.selectedFanficRating}" to { libFilters.selectedFanficRating = "ALL" })
                    if (libFilters.selectedFanficStatus != "ALL") add(libFilters.selectedFanficStatus to { libFilters.selectedFanficStatus = "ALL" })
                    if (libFilters.selectedFanficMinWords > 0) add("${libFilters.selectedFanficMinWords / 1000}k+ words" to { libFilters.selectedFanficMinWords = 0 })
                    if (libFilters.fanficCrossoverOnly) add("Crossovers" to { libFilters.fanficCrossoverOnly = false })
                    if (libFilters.fanficTagFilter.isNotBlank()) add("#${libFilters.fanficTagFilter.trim()}" to { libFilters.fanficTagFilter = "" })
                }
                else -> {
                    if (libFilters.selectedMangaSubtype != "ALL") {
                        val activeSubtypes = libFilters.selectedMangaSubtype.split(",")
                            .map { it.trim().uppercase() }
                            .filter { it.isNotEmpty() && it != "ALL" }
                        activeSubtypes.forEach { stKey ->
                            add("Manga: ${stKey.lowercase().replaceFirstChar { it.uppercase() }}" to {
                                val remaining = activeSubtypes.filter { it != stKey }
                                libFilters.selectedMangaSubtype = if (remaining.isEmpty()) "ALL" else remaining.joinToString(",")
                            })
                        }
                    }
                    if (libFilters.selectedNovelSubtype != "ALL") add((if (libFilters.selectedNovelSubtype == "LIGHT_NOVEL") "Novel: Light" else "Novel: Web") to { libFilters.selectedNovelSubtype = "ALL" })
                    if (libFilters.selectedVnOriginSubtype != "ALL") add("VN: ${libFilters.selectedVnOriginSubtype}" to { libFilters.selectedVnOriginSubtype = "ALL" })
                    if (libFilters.selectedVnLengthSubtype != "ALL") add("VN: ${libFilters.selectedVnLengthSubtype}" to { libFilters.selectedVnLengthSubtype = "ALL" })
                    if (libFilters.selectedGamePlatform != "ALL") add("Game: ${libFilters.selectedGamePlatform}" to { libFilters.selectedGamePlatform = "ALL" })
                    if (libFilters.selectedGameCompletion != "ALL") add("Game: ${libFilters.selectedGameCompletion}" to { libFilters.selectedGameCompletion = "ALL" })
                    if (libFilters.selectedBookFormat != "ALL") add("Book: ${libFilters.selectedBookFormat}" to { libFilters.selectedBookFormat = "ALL" })
                    if (libFilters.selectedBookCategory != "ALL") add("Book: Filtered" to { libFilters.selectedBookCategory = "ALL" })
                    if (libFilters.selectedComicPublisher != "ALL") add("Comic: ${libFilters.selectedComicPublisher}" to { libFilters.selectedComicPublisher = "ALL" })
                    if (libFilters.selectedComicFormat != "ALL") add("Comic: ${libFilters.selectedComicFormat.replace("_", " ")}" to { libFilters.selectedComicFormat = "ALL" })
                    libFilters.selectedFanficSites.sorted().forEach { site ->
                        add("Fanfic: $site" to { libFilters.selectedFanficSitesRaw = (libFilters.selectedFanficSites - site).joinToString(",") })
                    }
                    if (libFilters.selectedFanficRating != "ALL") add("Fanfic: ${libFilters.selectedFanficRating}" to { libFilters.selectedFanficRating = "ALL" })
                    if (libFilters.selectedFanficStatus != "ALL") add("Fanfic: ${libFilters.selectedFanficStatus}" to { libFilters.selectedFanficStatus = "ALL" })
                    if (libFilters.selectedFanficMinWords > 0) add("Fanfic: ${libFilters.selectedFanficMinWords / 1000}k+" to { libFilters.selectedFanficMinWords = 0 })
                    if (libFilters.fanficCrossoverOnly) add("Fanfic: Crossovers" to { libFilters.fanficCrossoverOnly = false })
                    if (libFilters.fanficTagFilter.isNotBlank()) add("Fanfic: #${libFilters.fanficTagFilter.trim()}" to { libFilters.fanficTagFilter = "" })
                }
            }
        }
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
            val hideGroupsFlat = activeTabEffectiveSettings.filterHideGroups ||
                (activeTabEffectiveSettings.filterFavorite == TriStateFilter.INCLUDE && !activeTabEffectiveSettings.filterGroupsOnly)
            val topLevelGroupIdsInTab = if (hideGroupsFlat) emptySet() else remember(activeTabFilteredItems, allLibraryGroups, allLibraryGroupMemberships, modalState.debouncedSearchQuery, activeTab?.key) {
                val visibleIds = activeTabFilteredItems.mapTo(HashSet()) { it.id }
                val q = modalState.debouncedSearchQuery.trim().lowercase()
                val isAllTab = activeTab?.key == "ALL" || activeTab?.key?.endsWith("_ALL") == true
                val childrenByParent = allLibraryGroups.groupBy { it.parentGroupId }
                val membersByGroup = allLibraryGroupMemberships.groupBy { it.groupId }
                fun hasMatchOrEmpty(gid: Long, seen: MutableSet<Long>): Pair<Boolean, Boolean> {
                    if (!seen.add(gid)) return false to false
                    var anyMember = false
                    var anyMatch = false
                    membersByGroup[gid].orEmpty().forEach { m ->
                        anyMember = true
                        if (m.mediaId in visibleIds) anyMatch = true
                    }
                    childrenByParent[gid].orEmpty().forEach { child ->
                        val (cHas, cMatch) = hasMatchOrEmpty(child.id, seen)
                        if (cHas) anyMember = true
                        if (cMatch) anyMatch = true
                    }
                    return anyMember to anyMatch
                }
                val tabAllIds = (unsearchedItemsByTabKey[activeTab?.key] ?: activeTabFilteredItems).mapTo(HashSet()) { it.id }
                allLibraryGroups.filter { it.parentGroupId == null }.filter { g ->
                    val (hasAny, hasMatch) = hasMatchOrEmpty(g.id, HashSet())
                    val hasAnyInTab = isAllTab || run {
                        var found = false
                        val seenCheck = HashSet<Long>()
                        val qCheck = ArrayDeque<Long>()
                        qCheck.add(g.id)
                        while (qCheck.isNotEmpty() && !found) {
                            val cid = qCheck.removeFirst()
                            if (!seenCheck.add(cid)) continue
                            if (membersByGroup[cid].orEmpty().any { it.mediaId in tabAllIds }) found = true
                            else childrenByParent[cid].orEmpty().forEach { qCheck.add(it.id) }
                        }
                        found
                    }
                    val nameMatch = q.isNotEmpty() && g.name.lowercase().contains(q) && hasAnyInTab
                    if (q.isNotEmpty()) nameMatch || hasMatch else hasMatch || (isAllTab && !hasAny)
                }.map { it.id }.toSet()
            }
            val visibleGroupMemberIds = remember(topLevelGroupIdsInTab, allLibraryGroups, allLibraryGroupMemberships) {
                if (topLevelGroupIdsInTab.isEmpty()) emptySet() else {
                    val childrenByParent = allLibraryGroups.groupBy { it.parentGroupId }
                    val membersByGroup = allLibraryGroupMemberships.groupBy { it.groupId }
                    val visited = HashSet<Long>()
                    val queue = ArrayDeque<Long>()
                    topLevelGroupIdsInTab.forEach { queue.add(it) }
                    val ids = HashSet<Long>()
                    while (queue.isNotEmpty()) {
                        val gid = queue.removeFirst()
                        if (!visited.add(gid)) continue
                        membersByGroup[gid].orEmpty().forEach { ids.add(it.mediaId) }
                        childrenByParent[gid].orEmpty().forEach { child ->
                            if (child.id !in visited) queue.add(child.id)
                        }
                    }
                    ids
                }
            }
            val looseItemIdsInTab = remember(
                activeTabFilteredItems,
                visibleGroupMemberIds,
                modalState.debouncedSearchQuery,
                activeTabEffectiveSettings.filterGroupsOnly,
                hideGroupsFlat
            ) {
                when {
                    activeTabEffectiveSettings.filterGroupsOnly -> emptySet()
                    hideGroupsFlat -> activeTabFilteredItems.map { it.id }.toSet()
                    modalState.debouncedSearchQuery.isNotBlank() -> activeTabFilteredItems.map { it.id }.toSet()
                    else -> activeTabFilteredItems.filter { it.id !in visibleGroupMemberIds }.map { it.id }.toSet()
                }
            }
            val uncollapsedItemIdsInTab = remember(
                activeTabEffectiveSettings.groupAnimeSeasonsInLibrary,
                activeTab,
                uiState.allMediaSummaries,
                activeTabEffectiveStatus,
                modalState.debouncedSearchQuery,
                activeTabEffectiveSettings,
                categoryAssignments,
                fanficNsfwMode,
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
                libFilters.selectedFanficSites,
                libFilters.selectedFanficRating,
                libFilters.selectedFanficStatus,
                libFilters.selectedFanficMinWords,
                libFilters.fanficCrossoverOnly,
                libFilters.fanficTagFilter,
                visibleGroupMemberIds,
                hideGroupsFlat
            ) {
                if (!activeTabEffectiveSettings.groupAnimeSeasonsInLibrary || activeTab == null) {
                    emptySet()
                } else {
                    val flat = computeLibraryTabItems(
                        allSummaries = uiState.allMediaSummaries,
                        tab = activeTab,
                        selectedStatus = activeTabEffectiveStatus,
                        searchQuery = modalState.debouncedSearchQuery,
                        libSettings = activeTabEffectiveSettings.copy(groupAnimeSeasonsInLibrary = false),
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
                        sort = false
                    )
                    when {
                        activeTabEffectiveSettings.filterGroupsOnly -> emptySet()
                        hideGroupsFlat -> flat.map { it.id }.toSet()
                        modalState.debouncedSearchQuery.isNotBlank() -> flat.map { it.id }.toSet()
                        else -> flat.filter { it.id !in visibleGroupMemberIds }.map { it.id }.toSet()
                    }
                }
            }
            val selectedContainedEntryCount = remember(
                modalState.selectedGroupIds,
                modalState.selectedLibraryIds,
                allLibraryGroups,
                allLibraryGroupMemberships
            ) {
                if (modalState.selectedGroupIds.isEmpty()) 0 else {
                    val childrenByParent = allLibraryGroups.groupBy { it.parentGroupId }
                    val membersByGroup = allLibraryGroupMemberships.groupBy { it.groupId }
                    val visited = HashSet<Long>()
                    val queue = ArrayDeque<Long>()
                    modalState.selectedGroupIds.forEach { queue.add(it) }
                    val contained = HashSet<Long>()
                    while (queue.isNotEmpty()) {
                        val gid = queue.removeFirst()
                        if (!visited.add(gid)) continue
                        membersByGroup[gid].orEmpty().forEach { contained.add(it.mediaId) }
                        childrenByParent[gid].orEmpty().forEach { child ->
                            if (child.id !in visited) queue.add(child.id)
                        }
                    }
                    contained.count { it !in modalState.selectedLibraryIds }
                }
            }
            val selectedCardsCount = modalState.selectedLibraryIds.size + modalState.selectedGroupIds.size
            val selectedTotalEntries = modalState.selectedLibraryIds.size + selectedContainedEntryCount
            val excludedFromTabCount = (activeTabFilteredItems.size - (looseItemIdsInTab.size + visibleGroupMemberIds.size)).coerceAtLeast(0)
            val collapsedExtrasCount = if (uncollapsedItemIdsInTab.isNotEmpty()) {
                (uncollapsedItemIdsInTab.size - looseItemIdsInTab.size).coerceAtLeast(0)
            } else 0
            val totalLibraryCount = uiState.allMediaSummaries.size
            val filteredOutCount = if (activeTab?.mediaTypeFilter == MediaType.ALL) {
                (totalLibraryCount - selectedTotalEntries).coerceAtLeast(0)
            } else {
                0
            }
            val selectionSubtitle = remember(
                selectedCardsCount,
                modalState.selectedGroupIds.size,
                modalState.selectedLibraryIds.size,
                selectedContainedEntryCount,
                collapsedExtrasCount,
                excludedFromTabCount,
                filteredOutCount
            ) {
                if (selectedCardsCount == 0) null
                else buildList {
                    val gCount = modalState.selectedGroupIds.size
                    val lCount = modalState.selectedLibraryIds.size
                    if (gCount > 0) {
                        add("$lCount item${if (lCount == 1) "" else "s"} + $gCount group${if (gCount == 1) "" else "s"}")
                        add("$selectedContainedEntryCount inside")
                    } else if (collapsedExtrasCount > 0 && lCount >= looseItemIdsInTab.size + collapsedExtrasCount) {
                        add("includes $collapsedExtrasCount folded season${if (collapsedExtrasCount == 1) "" else "s"}")
                    }
                    if (gCount > 0 && selectedTotalEntries != selectedCardsCount) {
                        add("$selectedTotalEntries total entries")
                    }
                    if (gCount > 0 && excludedFromTabCount > 0) {
                        add("$excludedFromTabCount filtered")
                    } else if (activeTab?.mediaTypeFilter == MediaType.ALL && filteredOutCount > 0 && selectedCardsCount >= looseItemIdsInTab.size + topLevelGroupIdsInTab.size) {
                        add("$filteredOutCount hidden/filtered")
                    }
                }.takeIf { it.isNotEmpty() }?.joinToString(" \u00B7 ")
            }
            MultiSelectTopBar(
                selectedCount = selectedCardsCount,
                totalCount = looseItemIdsInTab.size + topLevelGroupIdsInTab.size,
                subtitle = selectionSubtitle,
                onSelectAll = {
                    val nextLibraryIds = if (uncollapsedItemIdsInTab.isNotEmpty()) {
                        looseItemIdsInTab + uncollapsedItemIdsInTab
                    } else {
                        looseItemIdsInTab
                    }
                    modalState.selectedLibraryIds = nextLibraryIds
                    modalState.selectedGroupIds = topLevelGroupIdsInTab
                    com.omnitrack.app.util.DebugBreadcrumbLog.record(
                        category = "SELECT",
                        screen = "Library",
                        action = "select_all",
                        after = "items=${nextLibraryIds.size}_groups=${topLevelGroupIdsInTab.size}",
                        detail = "tabAll=${activeTabFilteredItems.size}_libAll=${uiState.allMediaSummaries.size}"
                    )
                },
                onInvertSelection = {
                    modalState.selectedLibraryIds = (modalState.selectedLibraryIds - looseItemIdsInTab) + (looseItemIdsInTab - modalState.selectedLibraryIds)
                    modalState.selectedGroupIds = (modalState.selectedGroupIds - topLevelGroupIdsInTab) + (topLevelGroupIdsInTab - modalState.selectedGroupIds)
                },
                onClearSelection = {
                    modalState.selectedLibraryIds = emptySet()
                    modalState.selectedGroupIds = emptySet()
                },
                onExitMultiSelect = {
                    modalState.isLibraryMultiSelect = false
                    modalState.selectedLibraryIds = emptySet()
                    modalState.selectedGroupIds = emptySet()
                }
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Library",
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp,
                        color = TextPrimary,
                        letterSpacing = (-0.5).sp
                    )
                    Text(
                        text = "${uiState.allMediaSummaries.size} titles tracked",
                        fontSize = 12.sp,
                        color = TextSecondary,
                        letterSpacing = 0.2.sp
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenLocalBookPicker),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Outlined.FolderOpen,
                            contentDescription = "Add Local Books",
                            tint = AccentGold,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                if (uiState.selectedMediaType == MediaType.FANFICTION) {
                                    modalState.fanficImportInitialTab = 0
                                    modalState.fanficImportInitialUrl = ""
                                    modalState.showFanficImportSheet = true
                                } else {
                                    modalState.customEntryInitTitle = ""
                                    modalState.customEntryInitType = if (uiState.selectedMediaType == MediaType.ALL) MediaType.NOVEL else uiState.selectedMediaType
                                    modalState.showCustomEntrySheet = true
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(imageVector = Icons.Default.Add, contentDescription = "Add Custom Entry", tint = AccentGold, modifier = Modifier.size(20.dp))
                    }

                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Transparent)
                            .clickable { modalState.showLibraryFilterSheet = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FilterList,
                            contentDescription = "Library Settings",
                            tint = if (hasActiveChimanewFilters) com.omnitrack.app.ui.theme.FilterActiveYellow else AccentGold,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (modalState.isSearchVisible) AccentGold.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable {
                                val activeTabKey = dynamicTabs.getOrNull(pagerState.currentPage)?.key
                                if (activeTabKey != null) {
                                    tabGridStates[activeTabKey]?.let { gs ->
                                        coroutineScope.launch { gs.animateScrollToItem(0) }
                                    }
                                    tabListStates[activeTabKey]?.let { ls ->
                                        coroutineScope.launch { ls.animateScrollToItem(0) }
                                    }
                                }
                                val nextVisible = !modalState.isSearchVisible
                                if (!nextVisible) {
                                    focusManager.clearFocus(force = true)
                                    modalState.searchQuery = ""
                                } else {
                                    modalState.searchFocusTrigger++
                                }
                                modalState.isSearchVisible = nextVisible
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (modalState.isSearchVisible) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = "Search",
                            tint = if (modalState.isSearchVisible) AccentGold else TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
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
                } else {
                    emptyMap()
                }
                dynamicTabs.mapNotNull { tab ->
                    val count = unsearchedItemsByTabKey[tab.key]?.size
                        ?: cachedFallback[tab.key]?.size
                    if (count != null) tab.key to count else null
                }.toMap()
            } else {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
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
                        prefManager.updateTabLibraryFilter(activeTabKey) {
                            it.copy(selectedStatus = status.name)
                        }
                    }
                },
                mediaType = activeMediaTabType,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }

        AnimatedVisibility(visible = activeSubFilterPills.isNotEmpty() && !modalState.isLibraryMultiSelect) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 3.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                activeSubFilterPills.forEach { (label, onClear) ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(AccentGold.copy(alpha = 0.16f))
                            .clickable(onClick = onClear)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(text = label, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = AccentGold)
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Remove filter", tint = AccentGold, modifier = Modifier.size(12.dp))
                    }
                }
                Text(
                    text = "Clear",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary,
                    modifier = Modifier
                        .clickable {
                            when (activeMediaTabType) {
                                MediaType.MANGA -> libFilters.selectedMangaSubtype = "ALL"
                                MediaType.NOVEL -> libFilters.selectedNovelSubtype = "ALL"
                                MediaType.VISUAL_NOVEL -> {
                                    libFilters.selectedVnOriginSubtype = "ALL"
                                    libFilters.selectedVnLengthSubtype = "ALL"
                                }
                                MediaType.GAME -> {
                                    libFilters.selectedGamePlatform = "ALL"
                                    libFilters.selectedGameCompletion = "ALL"
                                }
                                MediaType.BOOK -> {
                                    libFilters.selectedBookFormat = "ALL"
                                    libFilters.selectedBookCategory = "ALL"
                                }
                                MediaType.COMIC -> {
                                    libFilters.selectedComicPublisher = "ALL"
                                    libFilters.selectedComicFormat = "ALL"
                                }
                                MediaType.FANFICTION -> {
                                    libFilters.selectedFanficSitesRaw = ""
                                    libFilters.selectedFanficRating = "ALL"
                                    libFilters.selectedFanficStatus = "ALL"
                                    libFilters.selectedFanficMinWords = 0
                                    libFilters.fanficCrossoverOnly = false
                                    libFilters.fanficTagFilter = ""
                                }
                                else -> activeSubFilterPills.forEach { it.second() }
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }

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

