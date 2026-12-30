package com.omnitrack.app.ui.screens.home

import androidx.activity.compose.BackHandler
import kotlinx.coroutines.flow.firstOrNull
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.LibraryGroupMode
import com.omnitrack.app.data.preferences.MediaTabKey
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.components.LocalPerformanceSettings
import com.omnitrack.app.ui.components.MultiSelectBottomActionDock
import com.omnitrack.app.ui.components.NavDestination
import com.omnitrack.app.ui.components.OmniFloatingNavBar
import com.omnitrack.app.ui.components.rememberOmniNavBarScrollState
import com.omnitrack.app.ui.screens.home.views.DiscoverView
import com.omnitrack.app.ui.screens.home.views.HistoryView
import com.omnitrack.app.ui.screens.home.views.SettingsView
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import com.omnitrack.app.updater.AppRelease
import com.omnitrack.app.updater.AppUpdateChecker
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import android.widget.Toast
import com.omnitrack.app.BuildConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class LibraryGroupTab(
    val key: String,
    val label: String,
    val mediaTypeFilter: MediaType? = null,
    val novelSubtypeFilter: String? = null,
    val categoryId: Long? = null,
    val isUncategorized: Boolean = false,
    val statusFilter: TrackingStatus? = null,
    val trackerKey: String? = null
)

@Stable
internal class HomeLibraryFilterState(
    selectedMangaSubtypeInit: String = "ALL",
    selectedNovelSubtypeInit: String = "ALL",
    selectedVnOriginSubtypeInit: String = "ALL",
    selectedVnLengthSubtypeInit: String = "ALL",
    selectedGamePlatformInit: String = "ALL",
    selectedGameCompletionInit: String = "ALL",
    selectedBookFormatInit: String = "ALL",
    selectedBookCategoryInit: String = "ALL",
    selectedComicPublisherInit: String = "ALL",
    selectedComicFormatInit: String = "ALL",
    selectedFanficSitesRawInit: String = "",
    selectedFanficRatingInit: String = "ALL",
    selectedFanficStatusInit: String = "ALL",
    selectedFanficMinWordsInit: Int = 0,
    fanficCrossoverOnlyInit: Boolean = false,
    fanficTagFilterInit: String = "",
    randomShuffleNonceInit: Int = 0
) {
    var selectedMangaSubtype by mutableStateOf(selectedMangaSubtypeInit)
    var selectedNovelSubtype by mutableStateOf(selectedNovelSubtypeInit)
    var selectedVnOriginSubtype by mutableStateOf(selectedVnOriginSubtypeInit)
    var selectedVnLengthSubtype by mutableStateOf(selectedVnLengthSubtypeInit)
    var selectedGamePlatform by mutableStateOf(selectedGamePlatformInit)
    var selectedGameCompletion by mutableStateOf(selectedGameCompletionInit)
    var selectedBookFormat by mutableStateOf(selectedBookFormatInit)
    var selectedBookCategory by mutableStateOf(selectedBookCategoryInit)
    var selectedComicPublisher by mutableStateOf(selectedComicPublisherInit)
    var selectedComicFormat by mutableStateOf(selectedComicFormatInit)
    var selectedFanficSitesRaw by mutableStateOf(selectedFanficSitesRawInit)
    val selectedFanficSites: Set<String>
        get() = selectedFanficSitesRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    var selectedFanficRating by mutableStateOf(selectedFanficRatingInit)
    var selectedFanficStatus by mutableStateOf(selectedFanficStatusInit)
    var selectedFanficMinWords by mutableIntStateOf(selectedFanficMinWordsInit)
    var fanficCrossoverOnly by mutableStateOf(fanficCrossoverOnlyInit)
    var fanficTagFilter by mutableStateOf(fanficTagFilterInit)
    var randomShuffleNonce by mutableIntStateOf(randomShuffleNonceInit)

    fun resetAll() {
        selectedMangaSubtype = "ALL"
        selectedNovelSubtype = "ALL"
        selectedVnOriginSubtype = "ALL"
        selectedVnLengthSubtype = "ALL"
        selectedGamePlatform = "ALL"
        selectedGameCompletion = "ALL"
        selectedBookFormat = "ALL"
        selectedBookCategory = "ALL"
        selectedComicPublisher = "ALL"
        selectedComicFormat = "ALL"
        selectedFanficSitesRaw = ""
        selectedFanficRating = "ALL"
        selectedFanficStatus = "ALL"
        selectedFanficMinWords = 0
        fanficCrossoverOnly = false
        fanficTagFilter = ""
    }
}

@Stable
internal class HomeScreenUiModalState(private val viewModel: HomeViewModel) {
    var currentNavDestination: NavDestination
        get() = viewModel.currentNavDestination
        set(value) { viewModel.currentNavDestination = value }
    var showDiagnostics by mutableStateOf(false)
    var availableUpdate by mutableStateOf<AppRelease?>(null)
    var showUpdateSheet by mutableStateOf(false)
    var showDiscordInviteSheet by mutableStateOf(false)
    var showHomeCustomizerSheet by mutableStateOf(false)
    var showDiscoverCustomizerSheet by mutableStateOf(false)
    var showActivityHeatmapSheet by mutableStateOf(false)
    var showLibraryFilterSheet: Boolean
        get() = viewModel.showLibraryFilterSheet
        set(value) { viewModel.showLibraryFilterSheet = value }
    var librarySheetActiveTab: Int
        get() = viewModel.librarySheetActiveTab
        set(value) { viewModel.librarySheetActiveTab = value }
    var showLibraryPosterStyleSheet by mutableStateOf(false)
    var showMultiSelectCategoriesSheet by mutableStateOf(false)
    var showBatchGroupSheet by mutableStateOf(false)
    var pendingOrganizeAdded by mutableStateOf<Triple<Long, String, Boolean>?>(null)
    var showCustomEntrySheet by mutableStateOf(false)
    var customEntryInitTitle by mutableStateOf("")
    var customEntryInitType by mutableStateOf(MediaType.NOVEL)
    var isSearchVisible: Boolean
        get() = viewModel.isLibrarySearchVisible
        set(value) { viewModel.isLibrarySearchVisible = value }
    var searchFocusTrigger by mutableIntStateOf(0)
    var discoverSearchFocusTrigger by mutableIntStateOf(0)
    var settingsSearchFocusTrigger by mutableIntStateOf(0)
    var searchQuery: String
        get() = viewModel.librarySearchQuery
        set(value) { viewModel.librarySearchQuery = value }
    var debouncedSearchQuery: String
        get() = viewModel.libraryDebouncedSearchQuery
        set(value) { viewModel.libraryDebouncedSearchQuery = value }
    var isLibraryMultiSelect by mutableStateOf(false)
    var isHistoryMultiSelect by mutableStateOf(false)
    var selectedLibraryIds by mutableStateOf(setOf<Long>())
    var selectedGroupIds by mutableStateOf(setOf<Long>())
    var artworkPickerMediaId by mutableStateOf<Long?>(null)
    var showBatchDeleteConfirm by mutableStateOf(false)
    var pendingLibraryTabKey: String?
        get() = viewModel.pendingLibraryTabKey
        set(value) { viewModel.pendingLibraryTabKey = value }
    var savedLibraryTabKey: String?
        get() = viewModel.savedLibraryTabKey
        set(value) { viewModel.savedLibraryTabKey = value }
    var showFanficImportSheet by mutableStateOf(false)
    var fanficImportInitialTab by mutableIntStateOf(0)
    var fanficImportInitialUrl by mutableStateOf("")
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onItemClick: (Long) -> Unit,
    onOpenGroupDetail: (Long) -> Unit = {},
    onOpenCalendar: () -> Unit = {},
    onNavigateToArtworkPriority: () -> Unit = {},
    onNavigateToVisualPresentation: () -> Unit = {},
    onNavigateToDetailsPageLayout: () -> Unit = {},
    onNavigateToManageCategories: () -> Unit = {},
    onNavigateToExternalApps: () -> Unit = {},
    onNavigateToLocalBooks: () -> Unit = {},
    onOpenLocalBookPicker: () -> Unit = {},
    onNavigateToChimanewBridge: () -> Unit = {},
    onNavigateToCatalogAddons: () -> Unit = {},
    onOpenOnboarding: () -> Unit = {},
    onOpenAboutLicenses: () -> Unit = {},
    onOpenBuiltInReader: (epubUri: String, mediaId: Long) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val prefManager = remember(context) { (context.applicationContext as com.omnitrack.app.OmniTrackApplication).preferenceManager }
    val posterStyle by prefManager.posterCardStyle.collectAsState(initial = PreferenceManager.cachedPosterCardStyle)
    val catalogAddonsSettings by prefManager.catalogAddonsSettings.collectAsState(
        initial = com.omnitrack.app.data.preferences.CatalogAddonsSettings()
    )
    LaunchedEffect(catalogAddonsSettings) {
        viewModel.loadCatalogAddonRails(catalogAddonsSettings)
    }
    val customPosterPattern by prefManager.customPosterUrlPattern.collectAsState(initial = "")
    val mediaCategoryPrefs by prefManager.mediaCategoryPrefs.collectAsState(
        initial = PreferenceManager.cachedMediaCategoryPrefs
    )
    val fanfictionEnabled = !mediaCategoryPrefs.isHidden(MediaType.FANFICTION)
    val fanficNsfwMode by prefManager.fanficNsfwFilterMode.collectAsState(initial = com.omnitrack.app.data.model.VnNsfwFilterMode.BLUR_TAP)
    val visibleFilterTabs = remember(mediaCategoryPrefs) {
        mediaCategoryPrefs.visibleFilterTabs(includeAll = true)
    }
    val visibleMediaTypes = remember(mediaCategoryPrefs) {
        mediaCategoryPrefs.visibleMediaTypes()
    }
    val modalState = remember(viewModel) { HomeScreenUiModalState(viewModel) }
    val libFilters = remember { HomeLibraryFilterState() }
    val sharedFanficUrl by com.omnitrack.app.SharedFanficUrlBus.pendingUrl.collectAsState()
    LaunchedEffect(sharedFanficUrl) {
        val shared = sharedFanficUrl ?: return@LaunchedEffect
        modalState.fanficImportInitialTab = 0
        modalState.fanficImportInitialUrl = shared
        modalState.showFanficImportSheet = true
        com.omnitrack.app.SharedFanficUrlBus.consume()
    }

    val uiState by viewModel.uiState.collectAsState()
    val allCategories by viewModel.allCategories.collectAsState()
    val allLibraryGroups by viewModel.allLibraryGroups.collectAsState()
    val allLibraryGroupMemberships by viewModel.allLibraryGroupMemberships.collectAsState()
    val promptCategoriesOnAdd by prefManager.promptCategoriesOnAdd.collectAsState(initial = PreferenceManager.cachedPromptCategoriesOnAdd)
    val promptGroupOnAdd by prefManager.promptGroupOnAdd.collectAsState(initial = PreferenceManager.cachedPromptGroupOnAdd)
    val promptCategoriesInQueue by prefManager.promptCategoriesInQueue.collectAsState(initial = PreferenceManager.cachedPromptCategoriesInQueue)
    val promptGroupInQueue by prefManager.promptGroupInQueue.collectAsState(initial = PreferenceManager.cachedPromptGroupInQueue)
    val libSettings by prefManager.chimanewLibrarySettings.collectAsState(initial = PreferenceManager.cachedChimanewLibrarySettings)
    val perTabLibraryFilters by prefManager.perTabLibraryFilters.collectAsState(initial = PreferenceManager.cachedPerTabLibraryFilters)
    val hideUnratedPosterRatings by prefManager.hideUnratedPosterRatings.collectAsState(initial = PreferenceManager.cachedHideUnratedPosterRatings)
    val hideUserPosterRatings by prefManager.hideUserPosterRatings.collectAsState(initial = PreferenceManager.cachedHideUserPosterRatings)
    val combineBooksAndNovels by prefManager.combineBooksAndNovels.collectAsState(initial = PreferenceManager.cachedCombineBooksAndNovels)
    val pinnedMediaIds by prefManager.pinnedMediaIds.collectAsState(initial = PreferenceManager.cachedPinnedMediaIds)
    val pinnedGroupIds by prefManager.pinnedGroupIds.collectAsState(initial = PreferenceManager.cachedPinnedGroupIds)
    val groupGlobalDefaults by prefManager.groupGlobalDefaults.collectAsState(initial = PreferenceManager.cachedGroupGlobalDefaults)
    val perfSettings = LocalPerformanceSettings.current
    val categoryAssignments by prefManager.categoryAssignments.collectAsState(initial = PreferenceManager.cachedCategoryAssignments)
    val homeRows by prefManager.homeRowOrder.collectAsState(initial = PreferenceManager.cachedHomeRows)
    val heroSettings by prefManager.homeHeroSettings.collectAsState(initial = PreferenceManager.cachedHomeHeroSettings)
    val continueTrackingStyle by prefManager.continueTrackingStyle.collectAsState(initial = PreferenceManager.cachedHomeHeroSettings.continueTrackingStyle)
    val tmdbKey by prefManager.tmdbApiKey.collectAsState(initial = "")
    val heroMultiRatingsCache by prefManager.heroMultiRatingsCache.collectAsState(initial = emptyMap())
    val calendarReleases by viewModel.calendarReleases.collectAsState()
    val isLoadingCalendar by viewModel.isLoadingCalendar.collectAsState()
    val isLoadingTrending by viewModel.isLoadingTrending.collectAsState()
    val trendingItems by viewModel.trendingItems.collectAsState()
    val categoryDiscoverShelves by viewModel.categoryDiscoverShelves.collectAsState()
    val watchedTimestamps90d by viewModel.watchedTimestamps90d.collectAsState()
    val homeListState = viewModel.homeListState
    val navScrollState = rememberOmniNavBarScrollState()
    val hazeState = remember { HazeState() }
    val tabGridStates = viewModel.tabGridStates
    val tabListStates = viewModel.tabListStates

    LaunchedEffect(modalState.searchQuery) {
        if (modalState.searchQuery == modalState.debouncedSearchQuery) return@LaunchedEffect
        delay(if (modalState.searchQuery.isBlank()) 45L else 120L)
        modalState.debouncedSearchQuery = modalState.searchQuery
    }

    val undoEvent by viewModel.undoEvent.collectAsState()

    LaunchedEffect(Unit) {
        // Defer non-critical background discover/calendar HTTP fan-out past initial home frame
        // so cold start renders cached library & hero instantly without network-decode jank.
        delay(1_100L)
        viewModel.loadHomeTrending()
        delay(350L)
        viewModel.loadReleaseCalendar()
    }

    LaunchedEffect(undoEvent?.createdAtMs) {
        val active = undoEvent ?: return@LaunchedEffect
        delay(4500L)
        if (viewModel.undoEvent.value?.createdAtMs == active.createdAtMs) {
            viewModel.dismissUndoEvent()
        }
    }
    val searchFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    // Automatic background update check (detects ready releases & active CI builds)
    LaunchedEffect(Unit) {
        delay(3_200L)
        val autoCheckUpdates = prefManager.checkUpdatesOnStartup.firstOrNull() ?: true
        if (autoCheckUpdates) {
            val release = AppUpdateChecker().checkForUpdateIfDue(context)
            if (release != null) {
                modalState.availableUpdate = release
                if (!release.isBuilding) {
                    modalState.showUpdateSheet = true
                }
            }
        }
        val seenDiscord = prefManager.hasSeenDiscordInvitePrompt.firstOrNull() ?: true
        if (!seenDiscord && !modalState.showUpdateSheet) {
            modalState.showDiscordInviteSheet = true
        }
    }

    LaunchedEffect(modalState.showUpdateSheet) {
        if (!modalState.showUpdateSheet && !modalState.showDiscordInviteSheet) {
            val seenDiscord = prefManager.hasSeenDiscordInvitePrompt.firstOrNull() ?: true
            if (!seenDiscord) {
                modalState.showDiscordInviteSheet = true
            }
        }
    }

    // Background CI build auto-poller while GitHub Actions is compiling a newer APK
    LaunchedEffect(modalState.availableUpdate?.isBuilding, modalState.availableUpdate?.version) {
        val cur = modalState.availableUpdate
        if (cur == null || !cur.isBuilding) return@LaunchedEffect
        val checker = AppUpdateChecker()
        while (isActive) {
            delay(15_000L)
            val updated = checker.checkForUpdate(context)
            if (updated != null && updated != cur) {
                modalState.availableUpdate = updated
                if (!updated.isBuilding) {
                    modalState.showUpdateSheet = true
                    break
                }
            }
        }
    }

    // Dynamic Chimanew Library Group Tabs
    val dynamicTabs = remember(
        libSettings.groupMode,
        libSettings.showHiddenCategories,
        mediaCategoryPrefs,
        allCategories,
        uiState.allMediaSummaries,
        categoryAssignments,
        combineBooksAndNovels
    ) {
        when (libSettings.groupMode) {
            LibraryGroupMode.BY_MEDIA_TYPE -> buildList {
                add(LibraryGroupTab(key = "MT_ALL", label = "All", mediaTypeFilter = MediaType.ALL))
                val visibleKeys = mediaCategoryPrefs.visibleTabKeys()
                val hasVisibleNovel = visibleKeys.any { it.mediaType == MediaType.NOVEL }
                val hasVisibleBook = visibleKeys.any { it == MediaTabKey.BOOK }
                visibleKeys.forEach { tabKey ->
                    if (combineBooksAndNovels && tabKey.mediaType == MediaType.NOVEL) return@forEach
                    val key = when (tabKey) {
                        MediaTabKey.LIGHT_NOVEL -> "MT_NOVEL_LN"
                        MediaTabKey.WEB_NOVEL -> "MT_NOVEL_WN"
                        else -> "MT_${tabKey.mediaType.name}"
                    }
                    add(
                        LibraryGroupTab(
                            key = key,
                            label = tabKey.displayName,
                            mediaTypeFilter = tabKey.mediaType,
                            novelSubtypeFilter = tabKey.novelSubtypeFilter
                        )
                    )
                }
                if (combineBooksAndNovels && hasVisibleNovel && !hasVisibleBook) {
                    add(
                        LibraryGroupTab(
                            key = "MT_BOOK",
                            label = MediaTabKey.BOOK.displayName,
                            mediaTypeFilter = MediaType.BOOK
                        )
                    )
                }
            }
            LibraryGroupMode.BY_CATEGORY -> buildList {
                add(LibraryGroupTab(key = "CAT_ALL", label = "All"))
                allCategories
                    .filter { libSettings.showHiddenCategories || it.isVisible }
                    .forEach { cat ->
                        add(LibraryGroupTab(key = "CAT_${cat.id}", label = cat.name, categoryId = cat.id))
                    }
                val hasUncategorized = uiState.allMediaSummaries.any { categoryAssignments[it.id].isNullOrEmpty() }
                if (hasUncategorized && allCategories.isNotEmpty()) {
                    add(LibraryGroupTab(key = "CAT_NONE", label = "Uncategorized", isUncategorized = true))
                }
            }
            LibraryGroupMode.BY_STATUS -> buildList {
                add(LibraryGroupTab(key = "ST_ALL", label = "All", statusFilter = TrackingStatus.ALL))
                listOf(
                    TrackingStatus.IN_PROGRESS,
                    TrackingStatus.COMPLETED,
                    TrackingStatus.PLAN_TO_TRACK,
                    TrackingStatus.ON_HOLD,
                    TrackingStatus.DROPPED
                ).forEach { st ->
                    add(LibraryGroupTab(key = "ST_${st.name}", label = st.displayName, statusFilter = st))
                }
            }
            LibraryGroupMode.BY_TRACKER -> listOf(
                LibraryGroupTab(key = "TR_ALL", label = "All"),
                LibraryGroupTab(key = "TR_ANILIST", label = "AniList", trackerKey = "ANILIST"),
                LibraryGroupTab(key = "TR_MAL", label = "MAL", trackerKey = "MAL"),
                LibraryGroupTab(key = "TR_TMDB", label = "TMDb", trackerKey = "TMDB"),
                LibraryGroupTab(key = "TR_TRAKT", label = "Trakt", trackerKey = "TRAKT"),
                LibraryGroupTab(key = "TR_SIMKL", label = "Simkl", trackerKey = "SIMKL"),
                LibraryGroupTab(key = "TR_STEAM", label = "Steam", trackerKey = "STEAM"),
                LibraryGroupTab(key = "TR_VNDB", label = "VNDB", trackerKey = "VNDB"),
                LibraryGroupTab(key = "TR_HARDCOVER", label = "Hardcover", trackerKey = "HARDCOVER"),
                LibraryGroupTab(key = "TR_LOCAL", label = "Local Only", trackerKey = "LOCAL")
            )
            LibraryGroupMode.UNGROUPED -> listOf(LibraryGroupTab(key = "UNGROUPED_ALL", label = "All"))
        }
    }

    // Kinematic library pager
    val resolvedInitialPage = remember(dynamicTabs) {
        val byPending = viewModel.pendingLibraryTabKey?.let { key ->
            dynamicTabs.indexOfFirst { it.key == key }.takeIf { it >= 0 }
        }
        val bySaved = viewModel.savedLibraryTabKey?.let { key ->
            dynamicTabs.indexOfFirst { it.key == key }.takeIf { it >= 0 }
        }
        (byPending ?: bySaved ?: viewModel.savedLibraryPageIndex)
            .coerceIn(0, (dynamicTabs.size - 1).coerceAtLeast(0))
    }
    val pagerState = rememberPagerState(
        initialPage = resolvedInitialPage,
        pageCount = { dynamicTabs.size.coerceAtLeast(1) }
    )

    LaunchedEffect(dynamicTabs.size, libSettings.groupMode) {
        if (pagerState.currentPage >= dynamicTabs.size) {
            pagerState.scrollToPage(0)
        }
    }
    LaunchedEffect(modalState.pendingLibraryTabKey, modalState.savedLibraryTabKey, dynamicTabs) {
        val targetKey = modalState.pendingLibraryTabKey
        if (targetKey != null) {
            var targetIdx = dynamicTabs.indexOfFirst { it.key == targetKey }
            if (targetIdx < 0 && combineBooksAndNovels &&
                (targetKey == "MT_NOVEL" || targetKey == "MT_NOVEL_LN" || targetKey == "MT_NOVEL_WN")
            ) {
                targetIdx = dynamicTabs.indexOfFirst { it.key == "MT_BOOK" }
            }
            if (targetIdx < 0 && targetKey == "MT_NOVEL") {
                targetIdx = dynamicTabs.indexOfFirst { it.key == "MT_NOVEL_LN" || it.key == "MT_NOVEL_WN" }
            }
            if (targetIdx >= 0) {
                runCatching { pagerState.scrollToPage(targetIdx) }
                modalState.savedLibraryTabKey = dynamicTabs[targetIdx].key
                viewModel.savedLibraryPageIndex = targetIdx
            }
            modalState.pendingLibraryTabKey = null
        } else {
            val savedKey = modalState.savedLibraryTabKey
            if (savedKey != null) {
                val savedIdx = dynamicTabs.indexOfFirst { it.key == savedKey }
                if (savedIdx >= 0 && pagerState.currentPage != savedIdx) {
                    runCatching { pagerState.scrollToPage(savedIdx) }
                    viewModel.savedLibraryPageIndex = savedIdx
                }
            }
        }
    }
    LaunchedEffect(pagerState) {
        var wasScrolling = false
        androidx.compose.runtime.snapshotFlow { pagerState.isScrollInProgress to pagerState.settledPage }
            .collect { (scrolling, settled) ->
                if (scrolling) {
                    wasScrolling = true
                } else if (wasScrolling) {
                    wasScrolling = false
                    viewModel.savedLibraryPageIndex = settled
                    dynamicTabs.getOrNull(settled)?.key?.let { key ->
                        modalState.savedLibraryTabKey = key
                    }
                }
            }
    }
    // Hard scroll gate: palette precompute never runs during library flings
    LaunchedEffect(pagerState, dynamicTabs) {
        androidx.compose.runtime.snapshotFlow {
            val activeKey = dynamicTabs.getOrNull(pagerState.currentPage)?.key
            pagerState.isScrollInProgress ||
                (activeKey != null && tabGridStates[activeKey]?.isScrollInProgress == true) ||
                (activeKey != null && tabListStates[activeKey]?.isScrollInProgress == true)
        }.collect { scrolling ->
            com.omnitrack.app.ui.components.CoverGlowCache.setScrolling(scrolling)
        }
    }
    LaunchedEffect(pagerState.settledPage, dynamicTabs) {
        val activeTab = dynamicTabs.getOrNull(pagerState.settledPage)
        viewModel.selectMediaType(activeTab?.mediaTypeFilter ?: MediaType.ALL)
        viewModel.savedLibraryPageIndex = pagerState.settledPage
        activeTab?.key?.let { key ->
            if (modalState.pendingLibraryTabKey == null) {
                modalState.savedLibraryTabKey = key
            }
        }
    }

    val pendingFanficTag by com.omnitrack.app.data.model.FanficTagFilterBus.pendingTag.collectAsState()
    LaunchedEffect(pendingFanficTag, dynamicTabs) {
        val tag = pendingFanficTag ?: return@LaunchedEffect
        libFilters.fanficTagFilter = tag
        if (libSettings.groupMode != LibraryGroupMode.BY_MEDIA_TYPE) {
            prefManager.setChimanewGroupMode(LibraryGroupMode.BY_MEDIA_TYPE)
        }
        val targetPage = dynamicTabs.indexOfFirst { it.mediaTypeFilter == MediaType.FANFICTION }.coerceAtLeast(0)
        viewModel.selectMediaType(MediaType.FANFICTION)
        runCatching { pagerState.scrollToPage(targetPage) }
        modalState.pendingLibraryTabKey = "MT_FANFICTION"
        modalState.currentNavDestination = NavDestination.LIBRARY
        com.omnitrack.app.data.model.FanficTagFilterBus.consume()
    }

    val pendingLibSearch by com.omnitrack.app.data.model.LibrarySearchBus.pendingQuery.collectAsState()
    LaunchedEffect(pendingLibSearch) {
        val q = pendingLibSearch ?: return@LaunchedEffect
        modalState.isLibraryMultiSelect = false
        modalState.selectedLibraryIds = emptySet()
        modalState.selectedGroupIds = emptySet()
        modalState.searchQuery = q
        modalState.debouncedSearchQuery = q
        modalState.isSearchVisible = true
        modalState.currentNavDestination = NavDestination.LIBRARY
        runCatching { pagerState.scrollToPage(0) }
        com.omnitrack.app.data.model.LibrarySearchBus.consume()
    }

    // Auto-focus search text field when opened
    LaunchedEffect(modalState.searchFocusTrigger) {
        if (modalState.searchFocusTrigger > 0 && modalState.isSearchVisible) {
            delay(120)
            try {
                searchFocusRequester.requestFocus()
            } catch (_: Exception) {}
        }
    }

    // System Back Gesture handling:
    // 1. If search is open -> close search
    // 2. If on another tab (Discover, History, Settings) -> return to Library (Home page)
    BackHandler(enabled = modalState.isLibraryMultiSelect || modalState.isSearchVisible || modalState.currentNavDestination != NavDestination.HOME) {
        if (modalState.isLibraryMultiSelect) {
            modalState.isLibraryMultiSelect = false
            modalState.selectedLibraryIds = emptySet()
            modalState.selectedGroupIds = emptySet()
        } else if (modalState.isSearchVisible) {
            modalState.isSearchVisible = false
            modalState.searchQuery = ""
        } else if (modalState.currentNavDestination != NavDestination.HOME) {
            modalState.currentNavDestination = NavDestination.HOME
        }
    }

    val effectiveNavBarGlassStyle = if (perfSettings.performanceModeEnabled) {
        com.omnitrack.app.data.preferences.FloatingBarGlassStyle.OFF
    } else {
        perfSettings.floatingBarGlassStyle
    }
    val enableLiveNavBlur = effectiveNavBarGlassStyle != com.omnitrack.app.data.preferences.FloatingBarGlassStyle.OFF

    // Auto-pause live glass blur & liquid refraction while scrolling on ANY of the 5 main tabs
    // (Home, Library, Discover, History, Settings) so 120Hz scrolling stays consistently smooth.
    var isNestedTabScrolling by remember { mutableStateOf(false) }
    LaunchedEffect(navScrollState.lastScrollEventNanos, enableLiveNavBlur) {
        if (!enableLiveNavBlur || navScrollState.lastScrollEventNanos == 0L) {
            isNestedTabScrolling = false
            return@LaunchedEffect
        }
        isNestedTabScrolling = true
        delay(180L)
        isNestedTabScrolling = false
    }
    val isAnyTabScrolling by remember(
        enableLiveNavBlur,
        modalState.currentNavDestination,
        pagerState,
        dynamicTabs,
        homeListState,
        viewModel.settingsScrollState
    ) {
        derivedStateOf {
            if (!enableLiveNavBlur) {
                false
            } else {
                val directScroll = when (modalState.currentNavDestination) {
                    NavDestination.HOME -> homeListState.isScrollInProgress
                    NavDestination.LIBRARY -> {
                        val activeKey = dynamicTabs.getOrNull(pagerState.currentPage)?.key
                        val gridScrolling = activeKey != null && tabGridStates[activeKey]?.isScrollInProgress == true
                        val listScrolling = activeKey != null && tabListStates[activeKey]?.isScrollInProgress == true
                        gridScrolling || listScrolling || pagerState.isScrollInProgress
                    }
                    NavDestination.SETTINGS -> viewModel.settingsScrollState.isScrollInProgress
                    else -> false
                }
                directScroll || isNestedTabScrolling
            }
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        com.omnitrack.app.ui.components.LocalCustomPosterPattern provides customPosterPattern
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(AmoledBlack)
                .nestedScroll(navScrollState.nestedScrollConnection)
        ) {
        AnimatedContent(
            targetState = modalState.currentNavDestination,
            transitionSpec = {
                fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(180))
            },
            label = "navDestinationSwitch",
            modifier = Modifier
                .fillMaxSize()
                .then(if (enableLiveNavBlur) Modifier.hazeSource(hazeState) else Modifier)
        ) { destination ->
            when (destination) {
                NavDestination.HOME -> {
                    HomeTabContent(
                        viewModel = viewModel,
                        prefManager = prefManager,
                        allMedia = uiState.allMediaSummaries,
                        allCategories = allCategories,
                        categoryAssignments = categoryAssignments,
                        homeRows = homeRows,
                        heroSettings = heroSettings,
                        continueTrackingStyle = continueTrackingStyle,
                        tmdbKey = tmdbKey,
                        heroMultiRatingsCache = heroMultiRatingsCache,
                        calendarReleases = calendarReleases,
                        isLoadingCalendar = isLoadingCalendar,
                        isLoadingTrending = isLoadingTrending,
                        isInitialLoading = uiState.isLoading,
                        trendingItems = trendingItems,
                        categoryDiscoverShelves = categoryDiscoverShelves,
                        watchedTimestamps90d = watchedTimestamps90d,
                        homeListState = homeListState,
                        hasUpdateAvailable = modalState.availableUpdate != null,
                        posterStyle = posterStyle,
                        fanfictionEnabled = fanfictionEnabled,
                        visibleFilterTabs = visibleFilterTabs,
                        fanficNsfwMode = fanficNsfwMode,
                        onItemClick = onItemClick,
                        onOpenCalendar = onOpenCalendar,
                        onOpenCustomizer = { modalState.showHomeCustomizerSheet = true },
                        onOpenHeatmap = { modalState.showActivityHeatmapSheet = true },
                        onOpenSearch = {
                            modalState.currentNavDestination = NavDestination.LIBRARY
                            modalState.isSearchVisible = true
                            modalState.searchFocusTrigger++
                        },
                        onOpenUpdate = {
                            if (modalState.availableUpdate != null) {
                                modalState.showUpdateSheet = true
                            }
                        },
                        onNavigateToLibraryCategory = { type ->
                            coroutineScope.launch {
                                prefManager.setChimanewGroupMode(LibraryGroupMode.BY_MEDIA_TYPE)
                            }
                            modalState.pendingLibraryTabKey = "MT_${type.name}"
                            viewModel.selectMediaType(type)
                            modalState.currentNavDestination = NavDestination.LIBRARY
                        },
                        onNavigateToCustomCategory = { catId ->
                            coroutineScope.launch {
                                prefManager.setChimanewGroupMode(LibraryGroupMode.BY_CATEGORY)
                            }
                            modalState.pendingLibraryTabKey = "CAT_$catId"
                            modalState.currentNavDestination = NavDestination.LIBRARY
                        },
                        onNavigateToDiscover = { modalState.currentNavDestination = NavDestination.DISCOVER },
                        onNavigateToHistory = { modalState.currentNavDestination = NavDestination.HISTORY },
                        onAddSearchResult = { searchItem ->
                            viewModel.addMediaFromSearch(searchItem) { newId ->
                                if (promptCategoriesOnAdd || promptGroupOnAdd) {
                                    modalState.pendingOrganizeAdded = Triple(newId, searchItem.title, false)
                                }
                            }
                        },
                        onAddFromQueue = { searchItem ->
                            viewModel.addMediaFromSearch(searchItem) { newId ->
                                val askCat = promptCategoriesInQueue
                                val askGrp = promptGroupInQueue
                                if (askCat || askGrp) {
                                    modalState.pendingOrganizeAdded = Triple(newId, searchItem.title, true)
                                }
                            }
                        }
                    )
                }

                NavDestination.LIBRARY -> {
                    LibraryTabScaffoldContent(
                        viewModel = viewModel,
                        prefManager = prefManager,
                        uiState = uiState,
                        dynamicTabs = dynamicTabs,
                        pagerState = pagerState,
                        libSettings = libSettings,
                        perTabLibraryFilters = perTabLibraryFilters,
                        posterStyle = posterStyle,
                        perfSettings = perfSettings,
                        categoryAssignments = categoryAssignments,
                        allLibraryGroups = allLibraryGroups,
                        allLibraryGroupMemberships = allLibraryGroupMemberships,
                        fanficNsfwMode = fanficNsfwMode,
                        libFilters = libFilters,
                        modalState = modalState,
                        tabGridStates = tabGridStates,
                        tabListStates = tabListStates,
                        searchFocusRequester = searchFocusRequester,
                        onOpenLocalBookPicker = onOpenLocalBookPicker,
                        onItemClick = onItemClick,
                        onOpenGroupDetail = onOpenGroupDetail
                    )
                }

                NavDestination.DISCOVER -> {
                    DiscoverView(
                        allMedia = uiState.allMediaSummaries,
                        searchFocusTrigger = modalState.discoverSearchFocusTrigger,
                        onItemClick = onItemClick,
                        onAddMedia = { searchItem ->
                            viewModel.addMediaFromSearch(searchItem) { newId ->
                                if (promptCategoriesOnAdd || promptGroupOnAdd) {
                                    modalState.pendingOrganizeAdded = Triple(newId, searchItem.title, false)
                                }
                            }
                        },
                        onAddFromQueue = { searchItem ->
                            viewModel.addMediaFromSearch(searchItem) { newId ->
                                val askCat = promptCategoriesInQueue
                                val askGrp = promptGroupInQueue
                                if (askCat || askGrp) {
                                    modalState.pendingOrganizeAdded = Triple(newId, searchItem.title, true)
                                }
                            }
                        },
                        onCreateCustomEntry = { initialTitle, suggestedType ->
                            modalState.customEntryInitTitle = initialTitle
                            modalState.customEntryInitType = suggestedType
                            modalState.showCustomEntrySheet = true
                        },
                        onOpenCustomizer = { modalState.showDiscoverCustomizerSheet = true },
                        onOpenFanficImport = { url, tab ->
                            modalState.fanficImportInitialUrl = url
                            modalState.fanficImportInitialTab = tab
                            modalState.showFanficImportSheet = true
                        },
                        modifier = Modifier.statusBarsPadding(),
                        homeViewModel = viewModel
                    )
                }

                NavDestination.HISTORY -> {
                    val historyTimestamps by viewModel.watchedTimestamps90d.collectAsState()
                    HistoryView(
                        allMedia = uiState.allMediaSummaries,
                        onItemClick = onItemClick,
                        onQuickProgress = { viewModel.incrementProgress(it) },
                        onMarkCompleted = { viewModel.markCompleted(it) },
                        onSetStatus = { summary, status -> viewModel.setMediaStatus(summary, status) },
                        onRemoveFromHistory = { summary -> viewModel.removeFromHistory(summary.id) },
                        onDeleteItem = { summary -> viewModel.deleteMediaItem(summary.id) },
                        onBatchMarkCompleted = { ids -> viewModel.batchMarkCompleted(ids) },
                        onBatchMarkUnread = { ids -> viewModel.batchMarkUnread(ids) },
                        onBatchIncrementProgress = { summaries -> viewModel.batchIncrementProgress(summaries) },
                        onBatchSetStatus = { ids, status -> viewModel.batchSetStatus(ids, status) },
                        onBatchSyncTrackers = { ids ->
                            Toast.makeText(context, "Syncing ${ids.size} items...", Toast.LENGTH_SHORT).show()
                            viewModel.batchSyncToTrackers(ids) { count ->
                                Toast.makeText(context, "Synced $count / ${ids.size} items to connected trackers", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onBatchRemoveFromHistory = { ids -> viewModel.batchRemoveFromHistory(ids) },
                        onBatchDeleteItems = { ids -> viewModel.batchDeleteItems(ids) },
                        watchedTimestamps90d = historyTimestamps,
                        visibleFilterTabs = visibleFilterTabs,
                        onOpenHeatmap = { modalState.showActivityHeatmapSheet = true },
                        onMultiSelectChanged = { modalState.isHistoryMultiSelect = it },
                        listState = viewModel.historyListState
                    )
                }

                NavDestination.SETTINGS -> {
                    SettingsView(
                        allMedia = uiState.allMediaSummaries,
                        onCheckUpdate = {
                            coroutineScope.launch {
                                Toast.makeText(context, "Checking for updates...", Toast.LENGTH_SHORT).show()
                                val release = AppUpdateChecker().checkForUpdate(context)
                                if (release != null) {
                                    modalState.availableUpdate = release
                                    modalState.showUpdateSheet = true
                                    if (release.isBuilding) {
                                        Toast.makeText(
                                            context,
                                            "Build v${release.version} is compiling on GitHub Actions...",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                } else {
                                    Toast.makeText(
                                        context,
                                        "You're on the latest version (v${BuildConfig.VERSION_NAME})",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        },
                        onOpenDiagnostics = { modalState.showDiagnostics = true },
                        onNavigateToArtworkPriority = onNavigateToArtworkPriority,
                        onNavigateToVisualPresentation = onNavigateToVisualPresentation,
                        onNavigateToDetailsPageLayout = onNavigateToDetailsPageLayout,
                        onNavigateToManageCategories = onNavigateToManageCategories,
                        onNavigateToExternalApps = onNavigateToExternalApps,
                        onNavigateToLocalBooks = onNavigateToLocalBooks,
                        onNavigateToChimanewBridge = onNavigateToChimanewBridge,
                        onNavigateToCatalogAddons = onNavigateToCatalogAddons,
                        onOpenHomeCustomizer = { modalState.showHomeCustomizerSheet = true },
                        onOpenDiscoverCustomizer = { modalState.showDiscoverCustomizerSheet = true },
                        onOpenFanficSites = {
                            modalState.fanficImportInitialUrl = ""
                            modalState.fanficImportInitialTab = 1
                            modalState.showFanficImportSheet = true
                        },
                        onOpenOnboarding = onOpenOnboarding,
                        onOpenAboutLicenses = onOpenAboutLicenses,
                        searchFocusTrigger = modalState.settingsSearchFocusTrigger,
                        scrollState = viewModel.settingsScrollState
                    )
                }
            }
        }

        // Flat Global Audiobook Mini-Bar + Floating Liquid Glass Navigation Dock
        val hideNavForMultiSelect = (modalState.isLibraryMultiSelect && modalState.currentNavDestination == NavDestination.LIBRARY) ||
            (modalState.isHistoryMultiSelect && modalState.currentNavDestination == NavDestination.HISTORY)
        val homeApp = remember(context) { context.applicationContext as com.omnitrack.app.OmniTrackApplication }
        val globalAudioState by homeApp.audiobookController.uiState.collectAsState()
        val globalAudioSettings by homeApp.preferenceManager.audiobookSettings.collectAsState(
            initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedAudiobookSettings
        )
        if (!hideNavForMultiSelect) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                if (globalAudioState.hasActiveBook) {
                    val hasLinkedBookTarget = !globalAudioState.epubUri.isNullOrBlank() ||
                        (globalAudioState.mediaId ?: 0L) > 0L
                    com.omnitrack.app.ui.screens.audiobook.AudiobookGlobalMiniBar(
                        state = globalAudioState,
                        settings = globalAudioSettings,
                        onTogglePlayPause = { homeApp.audiobookController.togglePlayPause() },
                        onSkipBack = { homeApp.audiobookController.skipBack() },
                        onOpenFullPlayer = { homeApp.audiobookController.openGlobalFullPlayer() },
                        onOpenEbook = if (hasLinkedBookTarget) {
                            {
                                val directUri = globalAudioState.epubUri?.takeIf { it.isNotBlank() }
                                val mId = globalAudioState.mediaId ?: -1L
                                if (directUri != null) {
                                    onOpenBuiltInReader(directUri, mId)
                                } else if (mId > 0L) {
                                    coroutineScope.launch {
                                        val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            runCatching {
                                                val epubs = homeApp.repository.getLocalEpubsForMediaOnce(mId)
                                                com.omnitrack.app.data.audiobook.AudiobookOmnibusMatcher
                                                    .pickBestEpubForAudiobook(epubs, globalAudioState.title)
                                                    ?.uri
                                            }.getOrNull()
                                        }
                                        if (!found.isNullOrBlank()) {
                                            globalAudioState.audiobookUri?.let { abUri ->
                                                homeApp.repository.updateAudiobookLinks(abUri, mId, found)
                                            }
                                            homeApp.audiobookController.updateLinkedBook(mId, found)
                                            onOpenBuiltInReader(found, mId)
                                        } else {
                                            onItemClick(mId)
                                        }
                                    }
                                }
                            }
                        } else null
                    )
                }
                OmniFloatingNavBar(
                    selectedDestination = modalState.currentNavDestination,
                    onDestinationSelected = { destination ->
                        if (destination != NavDestination.DISCOVER && modalState.discoverSearchFocusTrigger != 0) {
                            modalState.discoverSearchFocusTrigger = 0
                        }
                        if (destination != NavDestination.SETTINGS && modalState.settingsSearchFocusTrigger != 0) {
                            modalState.settingsSearchFocusTrigger = 0
                        }
                        modalState.currentNavDestination = destination
                    },
                    scrollState = navScrollState,
                    hazeState = if (enableLiveNavBlur) hazeState else null,
                    glassStyle = effectiveNavBarGlassStyle,
                    pauseLiveBlur = isAnyTabScrolling,
                    onActiveTabReSelected = { destination ->
                        if (destination == NavDestination.LIBRARY) {
                            val activeKey = dynamicTabs.getOrNull(pagerState.currentPage)?.key
                            val activeGridState = activeKey?.let { tabGridStates[it] }
                            val activeListState = activeKey?.let { tabListStates[it] }
                            coroutineScope.launch {
                                activeGridState?.animateScrollToItem(0)
                                activeListState?.animateScrollToItem(0)
                            }
                            val nextVisible = !modalState.isSearchVisible
                            if (!nextVisible) {
                                focusManager.clearFocus(force = true)
                                modalState.searchQuery = ""
                            } else {
                                modalState.searchFocusTrigger++
                            }
                            modalState.isSearchVisible = nextVisible
                        } else if (destination == NavDestination.DISCOVER) {
                            modalState.discoverSearchFocusTrigger++
                        } else if (destination == NavDestination.SETTINGS) {
                            coroutineScope.launch { viewModel.settingsScrollState.animateScrollTo(0) }
                            modalState.settingsSearchFocusTrigger++
                        }
                    }
                )
            }
        }

        AnimatedVisibility(
            visible = undoEvent != null,
            enter = fadeIn(animationSpec = tween(160)) + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut(animationSpec = tween(160)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp)
                .padding(bottom = 104.dp)
        ) {
            val activeUndo = undoEvent
            if (activeUndo != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(DarkSurface)
                        .border(1.dp, AccentGold.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "${activeUndo.title} (${activeUndo.deltaLabel})",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "UNDO",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AccentGold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(AccentGold.copy(alpha = 0.14f))
                            .clickable { viewModel.undoLastProgress() }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss",
                        tint = TextSecondary,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { viewModel.dismissUndoEvent() }
                    )
                }
            }
        }

        val singleSelectedType = remember(modalState.selectedLibraryIds, uiState.allMediaSummaries) {
            if (modalState.selectedLibraryIds.size != 1) null
            else uiState.allMediaSummaries.firstOrNull { it.id in modalState.selectedLibraryIds }?.mediaType
        }

        AnimatedVisibility(
            visible = modalState.isLibraryMultiSelect && modalState.currentNavDestination == NavDestination.LIBRARY,
            enter = fadeIn(animationSpec = tween(160)) + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut(animationSpec = tween(160)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            val totalSelectedCount = modalState.selectedLibraryIds.size + modalState.selectedGroupIds.size
            val groupsOnly = modalState.selectedGroupIds.isNotEmpty() && modalState.selectedLibraryIds.isEmpty()
            val allSelectedPinned = totalSelectedCount > 0 &&
                modalState.selectedLibraryIds.all { it in pinnedMediaIds } &&
                modalState.selectedGroupIds.all { it in pinnedGroupIds }
            MultiSelectBottomActionDock(
                selectedCount = totalSelectedCount,
                singleMediaType = singleSelectedType,
                groupsOnlyMode = groupsOnly,
                isSelectionPinned = allSelectedPinned,
                onTogglePin = {
                    val mIds = modalState.selectedLibraryIds
                    val gIds = modalState.selectedGroupIds
                    coroutineScope.launch {
                        val nowPinned = prefManager.togglePinSelection(mIds, gIds)
                        Toast.makeText(
                            context,
                            if (nowPinned) "Pinned to top" else "Unpinned",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    modalState.isLibraryMultiSelect = false
                    modalState.selectedLibraryIds = emptySet()
                    modalState.selectedGroupIds = emptySet()
                },
                onOpenCategories = { modalState.showMultiSelectCategoriesSheet = true },
                onMoveToGroup = { modalState.showBatchGroupSheet = true },
                onOpenDetails = {
                    val singleId = modalState.selectedLibraryIds.firstOrNull()
                    if (singleId != null && modalState.selectedLibraryIds.size == 1 && modalState.selectedGroupIds.isEmpty()) {
                        modalState.isLibraryMultiSelect = false
                        modalState.selectedLibraryIds = emptySet()
                        modalState.selectedGroupIds = emptySet()
                        onItemClick(singleId)
                    }
                },
                onCustomizeArtwork = {
                    val singleId = modalState.selectedLibraryIds.firstOrNull()
                    if (singleId != null && modalState.selectedLibraryIds.size == 1 && modalState.selectedGroupIds.isEmpty()) {
                        modalState.isLibraryMultiSelect = false
                        modalState.selectedLibraryIds = emptySet()
                        modalState.selectedGroupIds = emptySet()
                        modalState.artworkPickerMediaId = singleId
                    }
                },
                onMarkCompleted = {
                    val ids = modalState.selectedLibraryIds
                    viewModel.batchMarkCompleted(ids)
                    Toast.makeText(context, "Marked ${ids.size} items completed", Toast.LENGTH_SHORT).show()
                    modalState.isLibraryMultiSelect = false
                    modalState.selectedLibraryIds = emptySet()
                    modalState.selectedGroupIds = emptySet()
                },
                onMarkUnread = {
                    val ids = modalState.selectedLibraryIds
                    viewModel.batchMarkUnread(ids)
                    Toast.makeText(context, "Reset ${ids.size} items to unread (0)", Toast.LENGTH_SHORT).show()
                    modalState.isLibraryMultiSelect = false
                    modalState.selectedLibraryIds = emptySet()
                    modalState.selectedGroupIds = emptySet()
                },
                onIncrementProgress = {
                    val ids = modalState.selectedLibraryIds
                    val targets = uiState.allMediaSummaries.filter { it.id in ids }
                    viewModel.batchIncrementProgress(targets)
                    Toast.makeText(context, "Incremented progress on ${targets.size} items", Toast.LENGTH_SHORT).show()
                },
                onSetStatus = { st ->
                    val ids = modalState.selectedLibraryIds
                    viewModel.batchSetStatus(ids, st)
                    Toast.makeText(context, "Updated ${ids.size} items to ${st.labelFor(singleSelectedType)}", Toast.LENGTH_SHORT).show()
                    modalState.isLibraryMultiSelect = false
                    modalState.selectedLibraryIds = emptySet()
                    modalState.selectedGroupIds = emptySet()
                },
                onSyncTrackers = {
                    val ids = modalState.selectedLibraryIds
                    Toast.makeText(context, "Syncing ${ids.size} items...", Toast.LENGTH_SHORT).show()
                    viewModel.batchSyncToTrackers(ids) { count ->
                        Toast.makeText(context, "Synced $count / ${ids.size} items to trackers", Toast.LENGTH_SHORT).show()
                    }
                    modalState.isLibraryMultiSelect = false
                    modalState.selectedLibraryIds = emptySet()
                    modalState.selectedGroupIds = emptySet()
                },
                onUnlinkOnlineMetadata = if (uiState.allMediaSummaries.any {
                        it.id in modalState.selectedLibraryIds &&
                            (it.mediaType == MediaType.NOVEL ||
                                it.mediaType == MediaType.BOOK ||
                                it.platform.equals("Local EPUB", ignoreCase = true))
                    }
                ) {
                    {
                        val ids = modalState.selectedLibraryIds
                        viewModel.batchUnlinkOnlineMetadata(ids) { count ->
                            val msg = if (count > 0) {
                                "Unlinked online metadata from $count ${if (count == 1) "entry" else "entries"}"
                            } else {
                                "No selected entries had linked online metadata"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                        modalState.isLibraryMultiSelect = false
                        modalState.selectedLibraryIds = emptySet()
                        modalState.selectedGroupIds = emptySet()
                    }
                } else null,
                onDeleteSelected = {
                    if (modalState.selectedLibraryIds.isNotEmpty() || modalState.selectedGroupIds.isNotEmpty()) {
                        modalState.showBatchDeleteConfirm = true
                    }
                }
            )
        }

        HomeScreenPrimaryModalsHost(
            viewModel = viewModel,
            prefManager = prefManager,
            uiState = uiState,
            allCategories = allCategories,
            categoryAssignments = categoryAssignments,
            libSettings = libSettings,
            perTabLibraryFilters = perTabLibraryFilters,
            hideUnratedPosterRatings = hideUnratedPosterRatings,
            hideUserPosterRatings = hideUserPosterRatings,
            groupGlobalDefaults = groupGlobalDefaults,
            dynamicTabs = dynamicTabs,
            pagerState = pagerState,
            fanfictionEnabled = fanfictionEnabled,
            visibleMediaTypes = visibleMediaTypes,
            watchedTimestamps90d = watchedTimestamps90d,
            promptCategoriesOnAdd = promptCategoriesOnAdd,
            promptGroupOnAdd = promptGroupOnAdd,
            promptCategoriesInQueue = promptCategoriesInQueue,
            promptGroupInQueue = promptGroupInQueue,
            libFilters = libFilters,
            modalState = modalState,
            onNavigateToManageCategories = onNavigateToManageCategories
        )

        HomeScreenSecondaryModalsHost(
            viewModel = viewModel,
            prefManager = prefManager,
            uiState = uiState,
            allCategories = allCategories,
            categoryAssignments = categoryAssignments,
            allLibraryGroups = allLibraryGroups,
            allLibraryGroupMemberships = allLibraryGroupMemberships,
            libSettings = libSettings,
            visibleMediaTypes = visibleMediaTypes,
            promptCategoriesOnAdd = promptCategoriesOnAdd,
            promptGroupOnAdd = promptGroupOnAdd,
            promptCategoriesInQueue = promptCategoriesInQueue,
            promptGroupInQueue = promptGroupInQueue,
            modalState = modalState,
            onNavigateToManageCategories = onNavigateToManageCategories,
            onItemClick = onItemClick
        )
        }
    }
}

