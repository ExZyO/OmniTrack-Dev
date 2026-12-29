package com.omnitrack.app.ui.screens.home

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.ChimanewLibrarySettings
import com.omnitrack.app.data.preferences.LibrarySortOption
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.components.DiagnosticsSheet
import com.omnitrack.app.ui.components.UpdateBottomSheet
import com.omnitrack.app.ui.screens.home.views.ActivityHeatmapSheet
import com.omnitrack.app.ui.screens.home.views.ChimanewLibrarySheet
import com.omnitrack.app.ui.screens.home.views.DiscoverCustomizerSheet
import com.omnitrack.app.ui.screens.home.views.HomeCustomizerSheet
import com.omnitrack.app.ui.screens.home.views.LibraryCategorySubFilters
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScreenPrimaryModalsHost(
    viewModel: HomeViewModel,
    prefManager: PreferenceManager,
    uiState: HomeUiState,
    allCategories: List<com.omnitrack.app.data.db.entity.CategoryEntity>,
    categoryAssignments: Map<Long, Set<Long>>,
    libSettings: ChimanewLibrarySettings,
    perTabLibraryFilters: Map<String, com.omnitrack.app.data.preferences.CategoryLibraryFilterState>,
    hideUnratedPosterRatings: Boolean,
    hideUserPosterRatings: Boolean,
    groupGlobalDefaults: com.omnitrack.app.data.preferences.GroupViewSettings,
    dynamicTabs: List<LibraryGroupTab>,
    pagerState: androidx.compose.foundation.pager.PagerState,
    fanfictionEnabled: Boolean,
    visibleMediaTypes: List<MediaType>,
    watchedTimestamps90d: List<Long>,
    promptCategoriesOnAdd: Boolean,
    promptGroupOnAdd: Boolean,
    promptCategoriesInQueue: Boolean,
    promptGroupInQueue: Boolean,
    libFilters: HomeLibraryFilterState,
    modalState: HomeScreenUiModalState,
    onNavigateToManageCategories: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()

    if (modalState.showDiagnostics) {
        DiagnosticsSheet(
            onDismiss = { modalState.showDiagnostics = false },
            onUpdateFound = {
                modalState.availableUpdate = it
                modalState.showUpdateSheet = true
            }
        )
    }

    if (modalState.showUpdateSheet && modalState.availableUpdate != null) {
        UpdateBottomSheet(
            release = modalState.availableUpdate!!,
            onDismiss = { modalState.showUpdateSheet = false },
            onUpdateStateChanged = { modalState.availableUpdate = it }
        )
    }

    if (modalState.showHomeCustomizerSheet) {
        HomeCustomizerSheet(
            preferenceManager = prefManager,
            onDismiss = { modalState.showHomeCustomizerSheet = false },
            customCategories = allCategories,
            onOpenManageCategories = {
                modalState.showHomeCustomizerSheet = false
                onNavigateToManageCategories()
            }
        )
    }

    if (modalState.showDiscoverCustomizerSheet) {
        DiscoverCustomizerSheet(
            preferenceManager = prefManager,
            onDismiss = { modalState.showDiscoverCustomizerSheet = false }
        )
    }

    if (modalState.showActivityHeatmapSheet) {
        ActivityHeatmapSheet(
            watchedTimestamps90d = watchedTimestamps90d,
            allMedia = uiState.allMediaSummaries,
            onDismiss = { modalState.showActivityHeatmapSheet = false }
        )
    }

    if (modalState.showLibraryFilterSheet) {
        val activeSheetTab = dynamicTabs.getOrNull(pagerState.currentPage)
        val activeSheetTabKey = activeSheetTab?.key ?: "ALL"
        val activeSheetTabFilter = perTabLibraryFilters[activeSheetTabKey]
        val activeSheetSettings = overlayTabFilters(libSettings, activeSheetTabFilter)
        val activeSheetStatus = resolveTabStatus(activeSheetTabFilter, TrackingStatus.ALL)
        val activeSheetMediaTab = activeSheetTab?.mediaTypeFilter
        var applyFilterToAllTabs by remember(activeSheetTabKey) { mutableStateOf(false) }
        val allTabKeys = remember(dynamicTabs) { dynamicTabs.map { it.key } }
        fun applyFilterMutation(transform: (com.omnitrack.app.data.preferences.CategoryLibraryFilterState) -> com.omnitrack.app.data.preferences.CategoryLibraryFilterState) {
            coroutineScope.launch {
                if (applyFilterToAllTabs) {
                    prefManager.updateAllTabsLibraryFilter(allTabKeys, transform)
                } else {
                    prefManager.updateTabLibraryFilter(activeSheetTabKey, transform)
                }
            }
        }
        ChimanewLibrarySheet(
            settings = activeSheetSettings,
            selectedStatus = activeSheetStatus,
            categories = allCategories,
            fanfictionEnabled = fanfictionEnabled,
            visibleMediaTypes = visibleMediaTypes,
            subFilters = LibraryCategorySubFilters(
                activeMediaTabType = activeSheetMediaTab,
                isNovelTabSplit = activeSheetTab?.novelSubtypeFilter != null,
                mangaSubtype = libFilters.selectedMangaSubtype,
                onMangaSubtype = { libFilters.selectedMangaSubtype = it },
                novelSubtype = libFilters.selectedNovelSubtype,
                onNovelSubtype = { libFilters.selectedNovelSubtype = it },
                vnOrigin = libFilters.selectedVnOriginSubtype,
                onVnOrigin = { libFilters.selectedVnOriginSubtype = it },
                vnLength = libFilters.selectedVnLengthSubtype,
                onVnLength = { libFilters.selectedVnLengthSubtype = it },
                gamePlatform = libFilters.selectedGamePlatform,
                onGamePlatform = { libFilters.selectedGamePlatform = it },
                gameCompletion = libFilters.selectedGameCompletion,
                onGameCompletion = { libFilters.selectedGameCompletion = it },
                bookFormat = libFilters.selectedBookFormat,
                onBookFormat = { libFilters.selectedBookFormat = it },
                bookCategory = libFilters.selectedBookCategory,
                onBookCategory = { libFilters.selectedBookCategory = it },
                comicPublisher = libFilters.selectedComicPublisher,
                onComicPublisher = { libFilters.selectedComicPublisher = it },
                comicFormat = libFilters.selectedComicFormat,
                onComicFormat = { libFilters.selectedComicFormat = it },
                fanficSites = libFilters.selectedFanficSites,
                onToggleFanficSite = { site ->
                    val next = if (site in libFilters.selectedFanficSites) libFilters.selectedFanficSites - site else libFilters.selectedFanficSites + site
                    libFilters.selectedFanficSitesRaw = next.joinToString(",")
                },
                onClearFanficSites = { libFilters.selectedFanficSitesRaw = "" },
                fanficRating = libFilters.selectedFanficRating,
                onFanficRating = { libFilters.selectedFanficRating = it },
                fanficStatus = libFilters.selectedFanficStatus,
                onFanficStatus = { libFilters.selectedFanficStatus = it },
                fanficMinWords = libFilters.selectedFanficMinWords,
                onFanficMinWords = { libFilters.selectedFanficMinWords = it },
                fanficCrossoverOnly = libFilters.fanficCrossoverOnly,
                onFanficCrossoverToggle = { libFilters.fanficCrossoverOnly = !libFilters.fanficCrossoverOnly },
                fanficTagFilter = libFilters.fanficTagFilter,
                onFanficTagFilter = { libFilters.fanficTagFilter = it },
                onOpenFanficImport = {
                    modalState.showLibraryFilterSheet = false
                    modalState.fanficImportInitialTab = 0
                    modalState.fanficImportInitialUrl = ""
                    modalState.showFanficImportSheet = true
                }
            ),
            onSelectStatus = { status ->
                applyFilterMutation { it.copy(selectedStatus = status.name) }
            },
            onToggleTriStateFilter = { key, next ->
                applyFilterMutation { cur ->
                    when (key) {
                        "STARTED" -> cur.copy(filterStarted = next)
                        "COMPLETED" -> cur.copy(filterCompleted = next)
                        "UNREAD" -> cur.copy(filterUnread = next)
                        "RATED" -> cur.copy(filterRated = next)
                        "FAVORITE" -> cur.copy(filterFavorite = next)
                        else -> cur
                    }
                }
            },
            onSetFilterMediaTypes = { types ->
                applyFilterMutation { it.copy(filterMediaTypes = types) }
            },
            onSetFilterTrackers = { trackers ->
                applyFilterMutation { it.copy(filterTrackers = trackers) }
            },
            onSetCategoryFilterSets = { inc, exc ->
                applyFilterMutation {
                    it.copy(filterIncludeCategoryIds = inc, filterExcludeCategoryIds = exc)
                }
            },
            onSelectSort = { opt, asc ->
                if (opt == LibrarySortOption.RANDOM) {
                    libFilters.randomShuffleNonce++
                }
                coroutineScope.launch { prefManager.setChimanewSort(opt, asc) }
            },
            onSelectDisplayMode = { mode -> coroutineScope.launch { prefManager.setChimanewDisplayMode(mode) } },
            onSetPortraitColumns = { cols -> coroutineScope.launch { prefManager.setChimanewPortraitColumns(cols) } },
            onSetLandscapeColumns = { cols -> coroutineScope.launch { prefManager.setChimanewLandscapeColumns(cols) } },
            onToggleOverlay = { key, enabled -> coroutineScope.launch { prefManager.setChimanewOverlayToggle(key, enabled) } },
            onSelectGroupMode = { mode -> coroutineScope.launch { prefManager.setChimanewGroupMode(mode) } },
            onToggleGroupsOnly = { enabled ->
                applyFilterMutation {
                    it.copy(
                        filterGroupsOnly = enabled,
                        filterHideGroups = if (enabled) false else it.filterHideGroups
                    )
                }
            },
            onToggleHideGroups = { enabled ->
                applyFilterMutation {
                    it.copy(
                        filterHideGroups = enabled,
                        filterGroupsOnly = if (enabled) false else it.filterGroupsOnly
                    )
                }
            },
            onToggleLocalEpubsOnly = { enabled ->
                applyFilterMutation { it.copy(filterLocalEpubsOnly = enabled) }
            },
            onSelectGroupCardStyle = { style -> coroutineScope.launch { prefManager.setLibraryGroupCardStyle(style) } },
            onToggleShowGroupMediumLabels = { enabled -> coroutineScope.launch { prefManager.setShowGroupMediumLabels(enabled) } },
            promptCategoriesOnAdd = promptCategoriesOnAdd,
            onTogglePromptCategoriesOnAdd = { enabled -> coroutineScope.launch { prefManager.setPromptCategoriesOnAdd(enabled) } },
            promptGroupOnAdd = promptGroupOnAdd,
            onTogglePromptGroupOnAdd = { enabled -> coroutineScope.launch { prefManager.setPromptGroupOnAdd(enabled) } },
            promptCategoriesInQueue = promptCategoriesInQueue,
            onTogglePromptCategoriesInQueue = { enabled -> coroutineScope.launch { prefManager.setPromptCategoriesInQueue(enabled) } },
            promptGroupInQueue = promptGroupInQueue,
            onTogglePromptGroupInQueue = { enabled -> coroutineScope.launch { prefManager.setPromptGroupInQueue(enabled) } },
            onOpenManageCategories = onNavigateToManageCategories,
            onOpenPosterCardStyle = { modalState.showLibraryPosterStyleSheet = true },
            tabScrollStates = viewModel.librarySheetTabScrollStates,
            activeTab = modalState.librarySheetActiveTab,
            onTabChange = { modalState.librarySheetActiveTab = it },
            activeTabTitle = activeSheetTab?.label,
            applyFilterToAllTabs = applyFilterToAllTabs,
            onToggleApplyFilterToAllTabs = { applyFilterToAllTabs = it },
            hideUnratedPosterRatings = hideUnratedPosterRatings,
            onToggleHideUnratedPosterRatings = { hide -> coroutineScope.launch { prefManager.setHideUnratedPosterRatings(hide) } },
            hideUserPosterRatings = hideUserPosterRatings,
            onToggleHideUserPosterRatings = { hide -> coroutineScope.launch { prefManager.setHideUserPosterRatings(hide) } },
            groupGlobalDefaults = groupGlobalDefaults,
            onUpdateGroupGlobalDefaults = { transform -> coroutineScope.launch { prefManager.updateGroupGlobalDefaults(transform) } },
            onResetFilters = {
                libFilters.resetAll()
                coroutineScope.launch {
                    if (applyFilterToAllTabs) prefManager.resetAllTabsLibraryFilters()
                    else prefManager.resetTabLibraryFilter(activeSheetTabKey)
                }
            },
            onDismiss = { modalState.showLibraryFilterSheet = false }
        )
    }

    if (modalState.showLibraryPosterStyleSheet) {
        com.omnitrack.app.ui.components.PosterCustomizationSheet(
            preferenceManager = prefManager,
            onDismiss = { modalState.showLibraryPosterStyleSheet = false }
        )
    }
}

