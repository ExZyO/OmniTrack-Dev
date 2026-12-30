package com.omnitrack.app.ui.screens.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.enrichment.CalendarReleaseItem
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.ContinueTrackingStyle
import com.omnitrack.app.data.preferences.HomeHeroSettings
import com.omnitrack.app.data.preferences.HomeRowItem
import com.omnitrack.app.data.preferences.HomeRowKey
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.heroRatingsCacheKey
import com.omnitrack.app.ui.screens.detail.EphemeralPreviewHolder
import com.omnitrack.app.ui.screens.home.views.HomeDashboardActions
import com.omnitrack.app.ui.screens.home.views.HomeDashboardUiState
import com.omnitrack.app.ui.screens.home.views.HomeDiscoverHighlightsState
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toImmutableSet
import com.omnitrack.app.ui.screens.home.views.HomeDashboardView
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import kotlinx.coroutines.launch

@Composable
internal fun ChimanewLibraryGroupTabRow(
    tabs: List<LibraryGroupTab>,
    selectedPage: Int,
    showCounts: Boolean,
    countsByKey: Map<String, Int>,
    filteredTabKeys: Set<String> = emptySet(),
    tabListState: LazyListState = rememberLazyListState(),
    onTabSelected: (Int) -> Unit
) {
    val density = LocalDensity.current
    val edgePaddingPx = remember(density) { with(density) { 20.dp.roundToPx() } }
    val tabKeys = remember(tabs) { tabs.map { it.key } }
    val isUserDragging by tabListState.interactionSource.collectIsDraggedAsState()
    val revealScope = rememberCoroutineScope()
    val revealJobRef = remember { arrayOf<kotlinx.coroutines.Job?>(null) }

    // User drag immediately cancels any active programmatic tab-row reveal animation.
    LaunchedEffect(isUserDragging) {
        if (isUserDragging) {
            revealJobRef[0]?.cancel()
            revealJobRef[0] = null
        }
    }

    // Reveal the selected tab with minimal delta instead of pinning it to the left edge.
    LaunchedEffect(selectedPage, tabKeys) {
        if (isUserDragging || tabs.isEmpty()) return@LaunchedEffect
        if (tabListState.layoutInfo.visibleItemsInfo.isEmpty()) {
            snapshotFlow { tabListState.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
        }
        if (isUserDragging) return@LaunchedEffect
        val info = tabListState.layoutInfo
        val plan = LibraryTabNavigationPolicy.computeTabRevealPlan(
            selectedIndex = selectedPage.coerceIn(0, tabs.lastIndex),
            tabCount = tabs.size,
            viewportStartPx = info.viewportStartOffset,
            viewportEndPx = info.viewportEndOffset,
            visibleItems = info.visibleItemsInfo.map {
                TabVisibleItemBounds(index = it.index, offsetPx = it.offset, sizePx = it.size)
            },
            edgePaddingPx = edgePaddingPx
        )
        if (plan is TabRevealPlan.NoScroll) return@LaunchedEffect
        revealJobRef[0]?.cancel()
        revealJobRef[0] = revealScope.launch {
            runCatching {
                when (plan) {
                    TabRevealPlan.NoScroll -> Unit
                    is TabRevealPlan.ScrollBy -> tabListState.animateScrollBy(plan.deltaPx)
                    is TabRevealPlan.ScrollToItem -> tabListState.animateScrollToItem(plan.index, plan.offsetPx)
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        androidx.compose.foundation.lazy.LazyRow(
            state = tabListState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            items(tabs.size, key = { idx -> tabs[idx].key }) { idx ->
                val tab = tabs[idx]
                val isSelected = selectedPage == idx
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) TextPrimary else TextMuted,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "libTabText"
                )
                val barColor by animateColorAsState(
                    targetValue = if (isSelected) AccentGold else Color.Transparent,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "libTabBar"
                )
                val countSuffix = if (showCounts) {
                    countsByKey[tab.key]?.let { " $it" }.orEmpty()
                } else ""

                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .clickable { onTabSelected(idx) }
                        .padding(top = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        if (tab.key in filteredTabKeys) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(AccentGold)
                            )
                        }
                        Text(
                            text = tab.label,
                            color = textColor,
                            fontSize = 13.5.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (countSuffix.isNotEmpty()) {
                            Text(
                                text = countSuffix,
                                color = if (isSelected) AccentGold else TextMuted.copy(alpha = 0.7f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(barColor)
                    )
                }
            }
        }
        HorizontalDivider(
            color = Color.White.copy(alpha = 0.08f),
            thickness = 0.6.dp
        )
    }
}

internal fun itemMatchesTrackerKey(
    item: com.omnitrack.app.data.db.dto.MediaCardSummary,
    trackerKey: String
): Boolean = when (trackerKey.uppercase()) {
    "ANILIST" -> item.anilistId != null && item.anilistId > 0L
    "MAL" -> item.malId != null && item.malId > 0L
    "TMDB" -> item.tmdbId != null && item.tmdbId > 0L
    "TRAKT" -> item.traktId != null && item.traktId > 0L
    "SIMKL" -> item.simklId != null && item.simklId > 0L
    "STEAM" -> item.steamAppId != null && item.steamAppId > 0L
    "VNDB" -> !item.vndbId.isNullOrBlank()
    "HARDCOVER" -> !item.hardcoverId.isNullOrBlank()
    "LOCAL" -> item.anilistId == null && item.malId == null && item.tmdbId == null &&
        item.traktId == null && item.simklId == null && item.steamAppId == null &&
        item.vndbId.isNullOrBlank() && item.hardcoverId.isNullOrBlank() &&
        item.comicVineId == null && item.metronId == null
    else -> true
}

@Composable
internal fun HomeTabContent(
    viewModel: HomeViewModel,
    prefManager: PreferenceManager,
    allMedia: List<com.omnitrack.app.data.db.dto.MediaCardSummary>,
    allCategories: List<com.omnitrack.app.data.db.entity.CategoryEntity>,
    categoryAssignments: Map<Long, Set<Long>>,
    homeRows: List<HomeRowItem>,
    heroSettings: HomeHeroSettings,
    continueTrackingStyle: ContinueTrackingStyle,
    tmdbKey: String,
    heroMultiRatingsCache: Map<String, CachedMultiRatings>,
    calendarReleases: List<CalendarReleaseItem>,
    isLoadingCalendar: Boolean,
    isLoadingTrending: Boolean,
    isInitialLoading: Boolean = false,
    trendingItems: List<SearchResultItem>,
    categoryDiscoverShelves: Map<HomeRowKey, List<SearchResultItem>>,
    watchedTimestamps90d: List<Long>,
    homeListState: LazyListState,
    hasUpdateAvailable: Boolean,
    posterStyle: PosterCardStyle,
    fanfictionEnabled: Boolean,
    visibleFilterTabs: List<MediaType>,
    fanficNsfwMode: com.omnitrack.app.data.model.VnNsfwFilterMode,
    onItemClick: (Long) -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenCustomizer: () -> Unit,
    onOpenHeatmap: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenUpdate: () -> Unit,
    onNavigateToLibraryCategory: (MediaType) -> Unit,
    onNavigateToCustomCategory: (Long) -> Unit,
    onNavigateToDiscover: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onAddSearchResult: (SearchResultItem) -> Unit = { viewModel.addMediaFromSearch(it) },
    onAddFromQueue: ((SearchResultItem) -> Unit)? = null
) {
    val scope = rememberCoroutineScope()

    val hiddenRatingSourcesMap by prefManager.hiddenRatingSourcesMap.collectAsState(initial = emptyMap())
    val homeAddonRails by viewModel.addonRails.collectAsState()
    val catalogAddonsSettings by prefManager.catalogAddonsSettings.collectAsState(
        initial = com.omnitrack.app.data.preferences.CatalogAddonsSettings()
    )
    val showHeroTitleLogos by prefManager.showHeroTitleLogos.collectAsState(
        initial = PreferenceManager.cachedShowHeroTitleLogos
    )
    val heroClearLogos by viewModel.heroClearLogos.collectAsState()
    val inFlightHeroLogoKeys by viewModel.inFlightHeroLogoKeys.collectAsState()
    val resolvedEmptyHeroLogoKeys by viewModel.resolvedEmptyHeroLogoKeys.collectAsState()
    val watchRegionPref by prefManager.watchProviderRegion.collectAsState(
        initial = PreferenceManager.cachedWatchProviderRegion
    )
    val streamingProviders by viewModel.streamingProviders.collectAsState()
    val selectedStreamingProviderId by viewModel.selectedStreamingProviderId.collectAsState()
    val streamingServiceTitles by viewModel.streamingServiceTitles.collectAsState()
    val isLoadingStreamingTitles by viewModel.isLoadingStreamingTitles.collectAsState()
    val top10TodayItems by viewModel.top10TodayItems.collectAsState()
    val tasteMatchedSeed by viewModel.tasteMatchedSeed.collectAsState()
    val tasteMatchedItems by viewModel.tasteMatchedItems.collectAsState()
    val selectedCuratedRowKey by viewModel.selectedCuratedRowKey.collectAsState()
    val curatedRowItems by viewModel.curatedRowItems.collectAsState()
    val isLoadingCuratedRow by viewModel.isLoadingCuratedRow.collectAsState()
    val dailyCriticsPick by viewModel.dailyCriticsPick.collectAsState()
    val skippedSwipeKeys by viewModel.skippedSwipeKeys.collectAsState()
    val promptCategoriesInQueue by prefManager.promptCategoriesInQueue.collectAsState(
        initial = PreferenceManager.cachedPromptCategoriesInQueue
    )
    val promptGroupInQueue by prefManager.promptGroupInQueue.collectAsState(
        initial = PreferenceManager.cachedPromptGroupInQueue
    )

    val immAllMedia = remember(allMedia) { allMedia.toImmutableList() }
    val immTrending = remember(trendingItems) { trendingItems.toImmutableList() }
    val immCalendar = remember(calendarReleases) { calendarReleases.toImmutableList() }
    val immTimestamps = remember(watchedTimestamps90d) { watchedTimestamps90d.toImmutableList() }
    val immHomeRows = remember(homeRows) { homeRows.toImmutableList() }
    val immDiscoverShelves = remember(categoryDiscoverShelves) {
        categoryDiscoverShelves.mapValues { it.value.toImmutableList() }.toImmutableMap()
    }
    val immVisibleTabs = remember(visibleFilterTabs) { visibleFilterTabs.toImmutableList() }
    val immCategories = remember(allCategories) { allCategories.toImmutableList() }
    val immCategoryAssignments = remember(categoryAssignments) {
        categoryAssignments.mapValues { it.value.toImmutableSet() }.toImmutableMap()
    }
    val immHeroRatingsCache = remember(heroMultiRatingsCache) { heroMultiRatingsCache.toImmutableMap() }

    val dashboardUiState = remember(
        immAllMedia,
        immTrending,
        immCalendar,
        immTimestamps,
        immHomeRows,
        immDiscoverShelves,
        immVisibleTabs,
        immCategories,
        immCategoryAssignments,
        immHeroRatingsCache,
        heroSettings,
        continueTrackingStyle,
        posterStyle,
        hasUpdateAvailable,
        isInitialLoading,
        fanfictionEnabled,
        fanficNsfwMode,
        tmdbKey
    ) {
        HomeDashboardUiState(
            allMedia = immAllMedia,
            trendingItems = immTrending,
            calendarReleases = immCalendar,
            watchedTimestamps90d = immTimestamps,
            homeRows = immHomeRows,
            categoryDiscoverShelves = immDiscoverShelves,
            visibleFilterTabs = immVisibleTabs,
            customCategories = immCategories,
            categoryAssignments = immCategoryAssignments,
            heroMultiRatingsCache = immHeroRatingsCache,
            heroSettings = heroSettings,
            continueTrackingStyle = continueTrackingStyle,
            posterStyle = posterStyle,
            hasUpdateAvailable = hasUpdateAvailable,
            isInitialLoading = isInitialLoading,
            isRefreshing = false,
            fanfictionEnabled = fanfictionEnabled,
            fanficNsfwMode = fanficNsfwMode,
            tmdbApiKey = tmdbKey
        )
    }

    val immAddonRails = remember(homeAddonRails) { homeAddonRails.toImmutableList() }
    val immClearLogos = remember(heroClearLogos) { heroClearLogos.toImmutableMap() }
    val immInFlightLogos = remember(inFlightHeroLogoKeys) { inFlightHeroLogoKeys.toImmutableSet() }
    val immResolvedEmptyLogos = remember(resolvedEmptyHeroLogoKeys) { resolvedEmptyHeroLogoKeys.toImmutableSet() }
    val immHiddenRatingSources = remember(hiddenRatingSourcesMap) {
        hiddenRatingSourcesMap.mapValues { it.value.toImmutableSet() }.toImmutableMap()
    }
    val immStreamingProviders = remember(streamingProviders) { streamingProviders.toImmutableList() }
    val immStreamingTitles = remember(streamingServiceTitles) { streamingServiceTitles.toImmutableList() }
    val immTop10Today = remember(top10TodayItems) { top10TodayItems.toImmutableList() }
    val immTasteMatched = remember(tasteMatchedItems) { tasteMatchedItems.toImmutableList() }
    val immCuratedItems = remember(curatedRowItems) { curatedRowItems.toImmutableList() }
    val immSkippedSwipeKeys = remember(skippedSwipeKeys) { skippedSwipeKeys.toImmutableSet() }

    val highlightsState = remember(
        immAddonRails,
        catalogAddonsSettings,
        showHeroTitleLogos,
        immClearLogos,
        immInFlightLogos,
        immResolvedEmptyLogos,
        immHiddenRatingSources,
        watchRegionPref,
        immStreamingProviders,
        selectedStreamingProviderId,
        immStreamingTitles,
        isLoadingStreamingTitles,
        immTop10Today,
        tasteMatchedSeed,
        immTasteMatched,
        selectedCuratedRowKey,
        immCuratedItems,
        isLoadingCuratedRow,
        dailyCriticsPick,
        immSkippedSwipeKeys,
        promptCategoriesInQueue,
        promptGroupInQueue
    ) {
        HomeDiscoverHighlightsState(
            addonRails = immAddonRails,
            catalogAddonsSettings = catalogAddonsSettings,
            showHeroTitleLogos = showHeroTitleLogos,
            heroClearLogos = immClearLogos,
            inFlightHeroLogoKeys = immInFlightLogos,
            resolvedEmptyHeroLogoKeys = immResolvedEmptyLogos,
            hiddenRatingSourcesMap = immHiddenRatingSources,
            watchRegionPref = watchRegionPref,
            streamingProviders = immStreamingProviders,
            selectedStreamingProviderId = selectedStreamingProviderId,
            streamingServiceTitles = immStreamingTitles,
            isLoadingStreamingTitles = isLoadingStreamingTitles,
            top10TodayItems = immTop10Today,
            tasteMatchedSeed = tasteMatchedSeed,
            tasteMatchedItems = immTasteMatched,
            selectedCuratedRowKey = selectedCuratedRowKey,
            curatedRowItems = immCuratedItems,
            isLoadingCuratedRow = isLoadingCuratedRow,
            dailyCriticsPick = dailyCriticsPick,
            skippedSwipeKeys = immSkippedSwipeKeys,
            promptCategoriesInQueue = promptCategoriesInQueue,
            promptGroupInQueue = promptGroupInQueue
        )
    }

    val latestHeroRatingsCache = androidx.compose.runtime.rememberUpdatedState(heroMultiRatingsCache)
    val dashboardActions = remember(
        viewModel,
        prefManager,
        tmdbKey,
        heroSettings,
        onItemClick,
        onOpenCalendar,
        onOpenCustomizer,
        onOpenHeatmap,
        onOpenSearch,
        onOpenUpdate,
        onNavigateToLibraryCategory,
        onNavigateToCustomCategory,
        onNavigateToDiscover,
        onNavigateToHistory,
        onAddSearchResult,
        onAddFromQueue
    ) {
        HomeDashboardActions(
            onItemClick = onItemClick,
            onPreviewSearchItem = { searchItem ->
                EphemeralPreviewHolder.previewItem = searchItem.toMediaItemEntity()
                onItemClick(-1L)
            },
            onQuickProgress = { viewModel.incrementProgress(it) },
            onMarkCompleted = { viewModel.markCompleted(it) },
            onSetStatus = { summary, status -> viewModel.setMediaStatus(summary, status) },
            onAddSearchItem = { onAddSearchResult(it) },
            onAddFromQueue = onAddFromQueue,
            onRequestDiscoverShelf = { rowKey -> viewModel.loadHomeDiscoverShelf(rowKey, tmdbKey) },
            onLoadMoreDiscoverShelf = { rowKey -> viewModel.loadMoreHomeDiscoverShelf(rowKey, tmdbKey) },
            onOpenCalendar = onOpenCalendar,
            onOpenCustomizer = onOpenCustomizer,
            onOpenHeatmap = onOpenHeatmap,
            onOpenSearch = onOpenSearch,
            onOpenUpdate = onOpenUpdate,
            onNavigateToLibraryCategory = onNavigateToLibraryCategory,
            onNavigateToCustomCategory = onNavigateToCustomCategory,
            onNavigateToDiscover = onNavigateToDiscover,
            onNavigateToHistory = onNavigateToHistory,
            onRefresh = {
                viewModel.loadHomeTrending(force = true)
                viewModel.loadReleaseCalendar(force = true)
                viewModel.loadDiscoverHighlights(
                    mediaFilter = heroSettings.defaultCategory,
                    regionPref = PreferenceManager.cachedWatchProviderRegion,
                    tmdbApiKey = tmdbKey,
                    force = true
                )
            },
            onPrefetchLocalHeroRatings = { heroItem ->
                val cached = latestHeroRatingsCache.value[
                    heroRatingsCacheKey(heroItem.id, heroItem.mediaType, heroItem.title)
                ]
                viewModel.prefetchLocalHeroRatings(heroItem, cached, prefManager)
            },
            onPrefetchSearchHeroRatings = { searchItem ->
                val cached = latestHeroRatingsCache.value[
                    heroRatingsCacheKey(null, searchItem.mediaType, searchItem.title)
                ]
                viewModel.prefetchSearchHeroRatings(searchItem, cached, prefManager)
            },
            onResolveHeroClearLogos = { pairs -> viewModel.resolveHeroClearLogos(pairs) },
            onLoadDiscoverHighlights = { mediaFilter, regionPref, key ->
                viewModel.loadDiscoverHighlights(mediaFilter, regionPref, key)
            },
            onBuildSwipeQueue = { items -> viewModel.buildSwipeQueue(items) },
            onSelectStreamingProvider = { provId, regionPref, cat, key ->
                viewModel.selectStreamingProvider(provId, regionPref, cat, key)
            },
            onSelectWatchRegion = { chosen ->
                scope.launch { prefManager.setWatchProviderRegion(chosen) }
            },
            onSelectCuratedRow = { rowKey, key -> viewModel.selectCuratedRow(rowKey, key) },
            onSkipSwipeQueueItem = { picked -> viewModel.skipSwipeQueueItem(picked) },
            onUnskipSwipeQueueItem = { restored -> viewModel.unskipSwipeQueueItem(restored) },
            onUndoAddSwipeQueueItem = { undone -> viewModel.undoAddSwipeQueueItem(undone) },
            onTogglePromptCategoriesInQueue = { enabled ->
                scope.launch { prefManager.setPromptCategoriesInQueue(enabled) }
            },
            onTogglePromptGroupInQueue = { enabled ->
                scope.launch { prefManager.setPromptGroupInQueue(enabled) }
            },
            onSaveLastHeroSnapshot = { banner, logo ->
                scope.launch { prefManager.saveLastHeroSnapshot(banner, logo) }
            }
        )
    }

    HomeDashboardView(
        state = dashboardUiState,
        highlights = highlightsState,
        actions = dashboardActions,
        homeListState = homeListState
    )
}

