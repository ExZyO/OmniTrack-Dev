package com.omnitrack.app.ui.screens.home.views

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.enrichment.CalendarReleaseItem
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.ContinueTrackingStyle
import com.omnitrack.app.data.preferences.HomeHeroSettings
import com.omnitrack.app.data.preferences.HomeRowKey
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.collections.immutable.ImmutableList

internal fun LazyListScope.homeDashboardPrimaryRow(
    rowKey: HomeRowKey,
    selectedCategory: MediaType,
    allMedia: List<MediaCardSummary>,
    continueItems: List<MediaCardSummary>,
    recentItems: List<MediaCardSummary>,
    planItems: List<MediaCardSummary>,
    favoriteItems: List<MediaCardSummary>,
    completedItems: List<MediaCardSummary>,
    onHoldItems: List<MediaCardSummary>,
    droppedItems: List<MediaCardSummary>,
    categoryMedia: List<MediaCardSummary>,
    customCategories: List<CategoryEntity>,
    categoryAssignments: Map<Long, Set<Long>>,
    visibleHomeAddonRails: List<com.omnitrack.app.data.addons.AddonCatalogRail>,
    upNextReleases: List<CalendarReleaseItem>,
    upNextReleasesState: androidx.compose.runtime.State<List<CalendarReleaseItem>>,
    heroSettings: HomeHeroSettings,
    heroSettingsState: androidx.compose.runtime.State<HomeHeroSettings>,
    continueTrackingStyle: ContinueTrackingStyle,
    posterStyle: com.omnitrack.app.data.preferences.PosterCardStyle,
    posterWidthDp: Dp,
    posterHeightDp: Dp,
    coverScale: Float,
    shelfLimit: Int,
    statsSnapshot: Triple<Int, Int, Int>,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    actions: HomeDashboardActions,
    onShowActionSheet: (MediaCardSummary) -> Unit
) {
    when (rowKey) {
        HomeRowKey.CONTINUE -> {
            if (continueItems.isNotEmpty()) {
                item(key = "row_continue") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        HomeShelfHeader(
                            title = "Continue Tracking",
                            actionLabel = "Library",
                            onActionClick = { actions.onNavigateToLibraryCategory(selectedCategory) }
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(continueItems, key = { "cont_${it.id}" }) { item ->
                                ContinueTrackingCard(
                                    item = item,
                                    style = continueTrackingStyle,
                                    posterStyle = posterStyle,
                                    coverScale = coverScale,
                                    posterWidthDp = posterWidthDp,
                                    showQuickPlus = heroSettings.showQuickPlusOnContinue,
                                    onClick = {
                                        com.omnitrack.app.ui.screens.detail.ActiveSiblingHolder.setSiblings(continueItems.map { it.id })
                                        actions.onItemClick(item.id)
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onShowActionSheet(item)
                                    },
                                    onQuickProgress = { actions.onQuickProgress(item) }
                                )
                            }
                        }
                    }
                }
            }
        }

        HomeRowKey.UP_NEXT -> {
            if (upNextReleases.isNotEmpty()) {
                item(key = "row_up_next_${heroSettings.homeDashboardStyle}") {
                    val activeUpNext = upNextReleasesState.value
                    val activeHeroSettings = heroSettingsState.value
                    val openRelease: (CalendarReleaseItem) -> Unit = { release ->
                        if (release.localMediaId != null) {
                            val upNextIds = activeUpNext.mapNotNull { it.localMediaId }.distinct()
                            if (upNextIds.size > 1 && release.localMediaId in upNextIds) {
                                com.omnitrack.app.ui.screens.detail.ActiveSiblingHolder.setSiblings(upNextIds)
                            }
                            actions.onItemClick(release.localMediaId)
                        } else {
                            val safeSource = when (release.mediaType) {
                                MediaType.COMIC -> "Metron"
                                MediaType.SHOW -> "TVMaze"
                                MediaType.MOVIE -> "TMDb"
                                MediaType.MANGA -> "MangaDex"
                                MediaType.NOVEL -> if (release.anilistId != null) "AniList" else "RanobeDB"
                                MediaType.BOOK -> "Hardcover"
                                MediaType.GAME -> "Steam"
                                MediaType.VISUAL_NOVEL -> "VNDB"
                                MediaType.FANFICTION -> "AO3"
                                else -> "AniList"
                            }
                            actions.onPreviewSearchItem(
                                SearchResultItem(
                                    title = release.title,
                                    nativeTitle = release.titleNative,
                                    coverUrl = release.coverUrl,
                                    mediaType = release.mediaType,
                                    sourceProvider = safeSource,
                                    anilistId = release.anilistId,
                                    malId = release.malId,
                                    tmdbId = release.tmdbId,
                                    imdbId = release.imdbId,
                                    vndbId = release.vndbId,
                                    steamAppId = release.steamAppId,
                                    igdbId = release.igdbId,
                                    hardcoverId = release.hardcoverId,
                                    mangadexId = release.mangadexId,
                                    metronId = release.metronId,
                                    comicPublisher = if (release.mediaType == MediaType.COMIC) {
                                        release.formatLabel.takeIf { it.isNotBlank() && it != "COMIC" }
                                    } else null
                                )
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        HomeShelfHeader(
                            title = "Up Next & Airing",
                            actionLabel = "Calendar",
                            onActionClick = actions.onOpenCalendar
                        )
                        if (activeHeroSettings.homeDashboardStyle.equals("COMPACT", ignoreCase = true)) {
                            val compactSlice = remember(activeUpNext) { activeUpNext.take(5) }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                            ) {
                                compactSlice.forEachIndexed { idx, release ->
                                    UpNextCompactRow(release = release, onClick = { openRelease(release) })
                                    if (idx < compactSlice.lastIndex) {
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                                    }
                                }
                            }
                        } else {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(activeUpNext, key = { "up_${it.id}" }) { release ->
                                    UpNextCalendarCard(release = release, onClick = { openRelease(release) })
                                }
                            }
                        }
                    }
                }
            }
        }

        HomeRowKey.STATS -> {
            item(key = "row_stats_${heroSettings.homeDashboardStyle}") {
                HomeDashboardStatsStripItem(
                    dashboardStyle = heroSettings.homeDashboardStyle,
                    statsSnapshot = statsSnapshot,
                    onOpenHeatmap = actions.onOpenHeatmap,
                    onNavigateToHistory = actions.onNavigateToHistory
                )
            }
        }

        HomeRowKey.RECENT -> {
            if (recentItems.isNotEmpty()) {
                item(key = "row_recent") {
                    MediaSummaryRail(
                        title = "Recently Updated",
                        actionLabel = "View All",
                        items = recentItems,
                        cardWidth = posterWidthDp,
                        cardHeight = posterHeightDp,
                        onActionClick = { actions.onNavigateToLibraryCategory(selectedCategory) },
                        onItemClick = actions.onItemClick
                    )
                }
            }
        }

        HomeRowKey.PLAN -> {
            if (planItems.isNotEmpty()) {
                item(key = "row_plan") {
                    MediaSummaryRail(
                        title = TrackingStatus.PLAN_TO_TRACK.labelFor(selectedCategory),
                        actionLabel = "Library",
                        items = planItems,
                        cardWidth = posterWidthDp,
                        cardHeight = posterHeightDp,
                        onActionClick = { actions.onNavigateToLibraryCategory(selectedCategory) },
                        onItemClick = actions.onItemClick
                    )
                }
            }
        }

        HomeRowKey.FAVORITES -> {
            if (favoriteItems.isNotEmpty()) {
                item(key = "row_favorites") {
                    MediaSummaryRail(
                        title = "Favorites & Top Rated",
                        actionLabel = "Library",
                        items = favoriteItems,
                        cardWidth = posterWidthDp,
                        cardHeight = posterHeightDp,
                        onActionClick = { actions.onNavigateToLibraryCategory(selectedCategory) },
                        onItemClick = actions.onItemClick
                    )
                }
            }
        }

        HomeRowKey.COMPLETED -> {
            if (completedItems.isNotEmpty()) {
                item(key = "row_completed") {
                    MediaSummaryRail(
                        title = "Completed",
                        actionLabel = "Library",
                        items = completedItems,
                        cardWidth = posterWidthDp,
                        cardHeight = posterHeightDp,
                        onActionClick = { actions.onNavigateToLibraryCategory(selectedCategory) },
                        onItemClick = actions.onItemClick
                    )
                }
            }
        }

        HomeRowKey.ON_HOLD -> {
            if (onHoldItems.isNotEmpty()) {
                item(key = "row_on_hold") {
                    MediaSummaryRail(
                        title = "On Hold",
                        actionLabel = "Library",
                        items = onHoldItems,
                        cardWidth = posterWidthDp,
                        cardHeight = posterHeightDp,
                        onActionClick = { actions.onNavigateToLibraryCategory(selectedCategory) },
                        onItemClick = actions.onItemClick
                    )
                }
            }
        }

        HomeRowKey.DROPPED -> {
            if (droppedItems.isNotEmpty()) {
                item(key = "row_dropped") {
                    MediaSummaryRail(
                        title = "Dropped",
                        actionLabel = "Library",
                        items = droppedItems,
                        cardWidth = posterWidthDp,
                        cardHeight = posterHeightDp,
                        onActionClick = { actions.onNavigateToLibraryCategory(selectedCategory) },
                        onItemClick = actions.onItemClick
                    )
                }
            }
        }

        HomeRowKey.CUSTOM_CATEGORIES -> {
            customCategories.filter { it.isVisible }.forEach { cat ->
                val rawCatItems = categoryMedia.filter { cat.id in categoryAssignments[it.id].orEmpty() }
                    .sortedByDescending { it.lastUpdated }
                val catItems = if (shelfLimit == Int.MAX_VALUE) rawCatItems else rawCatItems.take(shelfLimit)
                if (catItems.isNotEmpty()) {
                    item(key = "row_custom_cat_${cat.id}") {
                        MediaSummaryRail(
                            title = cat.name,
                            actionLabel = "Open",
                            items = catItems,
                            cardWidth = posterWidthDp,
                            cardHeight = posterHeightDp,
                            onActionClick = { actions.onNavigateToCustomCategory(cat.id) },
                            onItemClick = actions.onItemClick
                        )
                    }
                }
            }
        }

        HomeRowKey.CATALOG_ADDONS -> {
            visibleHomeAddonRails.forEach { rail ->
                item(key = "home_${rail.railId}", contentType = "discover_shelf") {
                    HomeDiscoverSearchShelf(
                        title = rail.title,
                        subtitle = rail.addonName,
                        actionLabel = "",
                        items = rail.items,
                        allMedia = allMedia,
                        cardWidth = posterWidthDp,
                        cardHeight = posterHeightDp,
                        onActionClick = actions.onNavigateToDiscover,
                        onItemClick = actions.onItemClick,
                        onPreviewSearchItem = actions.onPreviewSearchItem
                    )
                }
            }
        }

        else -> Unit
    }
}

@Composable
internal fun HomeDashboardStatsStripItem(
    dashboardStyle: String,
    statsSnapshot: Triple<Int, Int, Int>,
    onOpenHeatmap: () -> Unit,
    onNavigateToHistory: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HomeShelfHeader(
            title = "Overview",
            actionLabel = "90d Map",
            onActionClick = onOpenHeatmap
        )
        if (dashboardStyle.equals("COMPACT", ignoreCase = true)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clickable(onClick = onOpenHeatmap)
            ) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "${statsSnapshot.first} Active", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = AccentGold)
                        Text("\u00B7", fontSize = 12.sp, color = TextSecondary.copy(alpha = 0.45f))
                        Text(text = "${statsSnapshot.second}d Streak", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = AccentGold)
                        Text("\u00B7", fontSize = 12.sp, color = TextSecondary.copy(alpha = 0.45f))
                        Text(text = "${statsSnapshot.third} Done", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = AccentGold)
                    }
                    Text(
                        text = "History \u203A",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentGold,
                        modifier = Modifier.clickable(onClick = onNavigateToHistory)
                    )
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clickable(onClick = onOpenHeatmap)
            ) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactStatCell(value = "${statsSnapshot.first}", label = "Active", highlight = true, modifier = Modifier.weight(1f))
                    Box(modifier = Modifier.width(0.6.dp).height(26.dp).background(Color.White.copy(alpha = 0.08f)))
                    CompactStatCell(value = "${statsSnapshot.second}d", label = "Streak", highlight = true, modifier = Modifier.weight(1f))
                    Box(modifier = Modifier.width(0.6.dp).height(26.dp).background(Color.White.copy(alpha = 0.08f)))
                    CompactStatCell(value = "${statsSnapshot.third}", label = "Completed", highlight = true, modifier = Modifier.weight(1f))
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
            }
        }
    }
}

internal fun LazyListScope.homeDashboardDiscoverRow(
    rowKey: HomeRowKey,
    selectedCategory: MediaType,
    allMedia: ImmutableList<MediaCardSummary>,
    highlights: HomeDiscoverHighlightsState,
    categoryTrending: List<SearchResultItem>,
    categoryDiscoverShelves: Map<HomeRowKey, List<SearchResultItem>>,
    fanficNsfwMode: com.omnitrack.app.data.model.VnNsfwFilterMode,
    tmdbApiKey: String,
    posterWidthDp: Dp,
    posterHeightDp: Dp,
    shelfLimit: Int,
    isUnlimitedShelf: Boolean,
    actions: HomeDashboardActions,
    onOpenSwipeQueueSheet: () -> Unit
) {
    when (rowKey) {
        HomeRowKey.DISCOVER_TASTE_MATCHED -> {
            if (highlights.tasteMatchedSeed != null && highlights.tasteMatchedItems.isNotEmpty()) {
                item(key = "row_discover_taste_matched") {
                    TasteMatchedDiscoverSection(
                        seed = highlights.tasteMatchedSeed,
                        items = highlights.tasteMatchedItems,
                        allMedia = allMedia,
                        onItemClick = actions.onItemClick,
                        horizontalPadding = 20.dp
                    )
                }
            }
        }

        HomeRowKey.DISCOVER_TOP_10 -> {
            if (highlights.top10TodayItems.isNotEmpty()) {
                item(key = "row_discover_top_10") {
                    Top10TodayDiscoverSection(
                        items = highlights.top10TodayItems,
                        allMedia = allMedia,
                        onItemClick = actions.onItemClick,
                        horizontalPadding = 20.dp
                    )
                }
            }
        }

        HomeRowKey.DISCOVER_CRITICS_PICK -> {
            val pick = highlights.dailyCriticsPick
            if (pick != null) {
                item(key = "row_discover_critics_pick") {
                    val libMatch = remember(allMedia, pick) {
                        ArtworkModelResolver.findLibraryMatch(
                            library = allMedia,
                            mediaType = pick.mediaType,
                            anilistId = pick.anilistId,
                            malId = pick.malId,
                            tmdbId = pick.tmdbId,
                            imdbId = pick.imdbId,
                            vndbId = pick.vndbId,
                            openLibraryId = pick.openLibraryId,
                            title = pick.title
                        )
                    }
                    DailyCriticsPickCard(
                        item = pick,
                        libraryMatch = libMatch,
                        onOpenDetails = {
                            if (libMatch != null) actions.onItemClick(libMatch.id)
                            else actions.onPreviewSearchItem(pick)
                        },
                        onAddToLibrary = { actions.onAddSearchItem(pick) },
                        horizontalPadding = 20.dp
                    )
                }
            }
        }

        HomeRowKey.DISCOVER_SWIPE_QUEUE -> {
            item(key = "row_discover_swipe_queue") {
                val queuePreview = remember(
                    allMedia,
                    highlights.top10TodayItems,
                    highlights.tasteMatchedItems,
                    highlights.curatedRowItems,
                    highlights.streamingServiceTitles,
                    highlights.skippedSwipeKeys
                ) {
                    actions.onBuildSwipeQueue(allMedia)
                }
                DiscoveryQueueLauncherCard(
                    queueItems = queuePreview,
                    onStartSwiping = onOpenSwipeQueueSheet,
                    horizontalPadding = 20.dp
                )
            }
        }

        HomeRowKey.DISCOVER_STREAMING -> {
            val showStreamingOnHome = selectedCategory == MediaType.ALL ||
                selectedCategory == MediaType.MOVIE ||
                selectedCategory == MediaType.SHOW ||
                selectedCategory == MediaType.ANIME
            if (showStreamingOnHome && (highlights.streamingProviders.isNotEmpty() || highlights.streamingServiceTitles.isNotEmpty())) {
                item(key = "row_discover_streaming") {
                    StreamingServiceDiscoverSection(
                        providers = highlights.streamingProviders,
                        selectedProviderId = highlights.selectedStreamingProviderId,
                        regionPref = highlights.watchRegionPref,
                        titles = highlights.streamingServiceTitles,
                        isLoadingTitles = highlights.isLoadingStreamingTitles,
                        allMedia = allMedia,
                        onSelectProvider = { provId ->
                            actions.onSelectStreamingProvider(provId, highlights.watchRegionPref, selectedCategory, tmdbApiKey)
                        },
                        onSelectRegionPref = actions.onSelectWatchRegion,
                        onItemClick = actions.onItemClick,
                        horizontalPadding = 20.dp
                    )
                }
            }
        }

        HomeRowKey.DISCOVER_CURATED -> {
            val showCuratedOnHome = selectedCategory == MediaType.ALL ||
                selectedCategory == MediaType.MOVIE ||
                selectedCategory == MediaType.SHOW
            if (showCuratedOnHome) {
                item(key = "row_discover_curated") {
                    CuratedFilterDiscoverSection(
                        selectedRowKey = highlights.selectedCuratedRowKey,
                        items = highlights.curatedRowItems,
                        isLoading = highlights.isLoadingCuratedRow,
                        allMedia = allMedia,
                        onSelectRow = { rk -> actions.onSelectCuratedRow(rk, tmdbApiKey) },
                        onItemClick = actions.onItemClick,
                        horizontalPadding = 20.dp
                    )
                }
            }
        }

        HomeRowKey.TRENDING -> {
            val shownTrending = if (shelfLimit == Int.MAX_VALUE) categoryTrending else categoryTrending.take(shelfLimit)
            if (shownTrending.isNotEmpty()) {
                item(key = "row_trending") {
                    HomeDiscoverSearchShelf(
                        title = "Trending Now",
                        actionLabel = "Discover",
                        items = shownTrending,
                        allMedia = allMedia,
                        cardWidth = posterWidthDp,
                        cardHeight = posterHeightDp,
                        onActionClick = actions.onNavigateToDiscover,
                        onItemClick = actions.onItemClick,
                        onPreviewSearchItem = actions.onPreviewSearchItem
                    )
                }
            }
        }

        HomeRowKey.DISCOVER_ANIME,
        HomeRowKey.DISCOVER_MANGA,
        HomeRowKey.DISCOVER_COMICS,
        HomeRowKey.DISCOVER_NOVELS,
        HomeRowKey.DISCOVER_BOOKS,
        HomeRowKey.DISCOVER_SHOWS,
        HomeRowKey.DISCOVER_MOVIES,
        HomeRowKey.DISCOVER_GAMES,
        HomeRowKey.DISCOVER_VNS,
        HomeRowKey.DISCOVER_FANFICTION -> {
            item(key = "row_${rowKey.name}") {
                LaunchedEffect(rowKey) {
                    actions.onRequestDiscoverShelf(rowKey)
                }
                val rawShelfItems = categoryDiscoverShelves[rowKey].orEmpty().filterNot { item ->
                    item.mediaType == MediaType.FANFICTION &&
                        com.omnitrack.app.ui.components.shouldHideFanficItem(item.fanficRating, fanficNsfwMode)
                }
                val shelfItems = if (shelfLimit == Int.MAX_VALUE) rawShelfItems else rawShelfItems.take(shelfLimit)
                if (shelfItems.isEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        HomeShelfHeader(
                            title = rowKey.displayName,
                            actionLabel = "Discover",
                            onActionClick = actions.onNavigateToDiscover
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(4, key = { "hskel_${rowKey.name}_$it" }) {
                                Box(
                                    modifier = Modifier
                                        .width(posterWidthDp)
                                        .height(posterHeightDp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.06f))
                                )
                            }
                        }
                    }
                } else {
                    HomeDiscoverSearchShelf(
                        title = rowKey.displayName,
                        actionLabel = "Discover",
                        items = shelfItems,
                        allMedia = allMedia,
                        cardWidth = posterWidthDp,
                        cardHeight = posterHeightDp,
                        onActionClick = actions.onNavigateToDiscover,
                        onItemClick = actions.onItemClick,
                        onPreviewSearchItem = actions.onPreviewSearchItem,
                        onLoadMore = if (isUnlimitedShelf) ({ actions.onLoadMoreDiscoverShelf(rowKey) }) else null
                    )
                }
            }
        }
        else -> Unit
    }
}

