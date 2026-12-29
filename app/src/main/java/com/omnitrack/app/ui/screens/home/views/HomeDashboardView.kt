package com.omnitrack.app.ui.screens.home.views

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.HomeHeroSource
import com.omnitrack.app.data.preferences.HomeRowKey
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.ui.components.LocalPerformanceSettings
import kotlin.math.roundToInt
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

@androidx.compose.runtime.Immutable
internal sealed interface HomeHeroSlide {
    data class LocalSlide(val item: MediaCardSummary) : HomeHeroSlide
    data class TrendingSlide(val item: SearchResultItem) : HomeHeroSlide
}

internal fun HomeHeroSlide.slideKey(): String = when (this) {
    is HomeHeroSlide.LocalSlide -> "L_${item.id}"
    is HomeHeroSlide.TrendingSlide -> "T_${item.mediaType.name}_${item.title.lowercase()}"
}

/**
 * Content-identity cache key for hero title logos so a Room row ID reuse or backup restore
 * can never bind a cached logo from one title/media type onto a different entry.
 */
internal fun HomeHeroSlide.logoCacheKey(): String = when (this) {
    is HomeHeroSlide.LocalSlide -> {
        val normTitle = item.title.trim().lowercase()
        "L2_${item.id}_${item.mediaType.name}_${item.tmdbId ?: 0L}_${item.anilistId ?: 0L}_${item.imdbId.orEmpty().trim().lowercase()}_${normTitle.hashCode()}"
    }
    is HomeHeroSlide.TrendingSlide -> {
        val normTitle = item.title.trim().lowercase()
        "T2_${item.mediaType.name}_${item.tmdbId ?: 0L}_${item.anilistId ?: 0L}_${item.imdbId.orEmpty().trim().lowercase()}_${normTitle.hashCode()}"
    }
}

internal fun HomeHeroSlide.toLogoLookupPair(): Pair<String, MediaItemEntity>? = when (this) {
    is HomeHeroSlide.LocalSlide -> {
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val isUpgradableTmdbLogo = (item.mediaType == MediaType.SHOW || item.mediaType == MediaType.MOVIE) &&
            pref != com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE &&
            item.clearartUrl?.contains("image.tmdb.org", ignoreCase = true) == true
        if (!item.clearartUrl.isNullOrBlank() && !isUpgradableTmdbLogo) null
        else logoCacheKey() to MediaItemEntity(
            id = item.id,
            title = item.title,
            mediaType = item.mediaType,
            coverUrl = item.coverUrl,
            bannerUrl = item.bannerUrl,
            clearartUrl = item.clearartUrl,
            imdbId = item.imdbId,
            tmdbId = item.tmdbId,
            anilistId = item.anilistId,
            malId = item.malId
        )
    }
    is HomeHeroSlide.TrendingSlide -> logoCacheKey() to item.toMediaItemEntity()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeDashboardView(
    state: HomeDashboardUiState,
    highlights: HomeDiscoverHighlightsState,
    actions: HomeDashboardActions,
    homeListState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val allMedia = state.allMedia
    val trendingItems = state.trendingItems
    val calendarReleases = state.calendarReleases
    val watchedTimestamps90d = state.watchedTimestamps90d
    val homeRows = state.homeRows
    val heroSettings = state.heroSettings
    val continueTrackingStyle = state.continueTrackingStyle
    val categoryDiscoverShelves = state.categoryDiscoverShelves
    val hasUpdateAvailable = state.hasUpdateAvailable
    val posterStyle = state.posterStyle
    val isInitialLoading = state.isInitialLoading
    val isRefreshing = state.isRefreshing
    val fanfictionEnabled = state.fanfictionEnabled
    val visibleFilterTabs = state.visibleFilterTabs
    val fanficNsfwMode = state.fanficNsfwMode
    val customCategories = state.customCategories
    val categoryAssignments = state.categoryAssignments
    val heroMultiRatingsCache = state.heroMultiRatingsCache
    val tmdbApiKey = state.tmdbApiKey

    val onItemClick = actions.onItemClick
    val onPreviewSearchItem = actions.onPreviewSearchItem
    val onQuickProgress = actions.onQuickProgress
    val onMarkCompleted = actions.onMarkCompleted
    val onSetStatus = actions.onSetStatus
    val onAddSearchItem = actions.onAddSearchItem
    val onAddFromQueue = actions.onAddFromQueue
    val onRequestDiscoverShelf = actions.onRequestDiscoverShelf
    val onLoadMoreDiscoverShelf = actions.onLoadMoreDiscoverShelf
    val onOpenCalendar = actions.onOpenCalendar
    val onOpenCustomizer = actions.onOpenCustomizer
    val onOpenHeatmap = actions.onOpenHeatmap
    val onOpenSearch = actions.onOpenSearch
    val onOpenUpdate = actions.onOpenUpdate
    val onNavigateToLibraryCategory = actions.onNavigateToLibraryCategory
    val onNavigateToCustomCategory = actions.onNavigateToCustomCategory
    val onNavigateToDiscover = actions.onNavigateToDiscover
    val onNavigateToHistory = actions.onNavigateToHistory
    val onRefresh = actions.onRefresh
    val onPrefetchLocalHeroRatings = actions.onPrefetchLocalHeroRatings
    val onPrefetchSearchHeroRatings = actions.onPrefetchSearchHeroRatings

    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val perf = LocalPerformanceSettings.current
    val heroContext = LocalContext.current
    val hiddenRatingSourcesMap = highlights.hiddenRatingSourcesMap
    val homeAddonRails = highlights.addonRails
    val catalogAddonsSettings = highlights.catalogAddonsSettings
    val showHeroTitleLogos = highlights.showHeroTitleLogos
    val heroClearLogos = highlights.heroClearLogos
    val inFlightHeroLogoKeys = highlights.inFlightHeroLogoKeys
    val resolvedEmptyHeroLogoKeys = highlights.resolvedEmptyHeroLogoKeys
    var heroRefreshNonce by remember { mutableIntStateOf(0) }
    var appliedRefreshNonce by remember { mutableIntStateOf(0) }
    val heroRefreshAlpha = remember { Animatable(1f) }
    // Stable daily seed on cold start so Shuffle mode keeps the pre-warmed slide 0 without a swap flash;
    // pull-to-refresh rotates heroSessionSeed immediately.
    var heroSessionSeed by rememberSaveable {
        mutableLongStateOf(java.time.LocalDate.now().toEpochDay() * 2654435761L)
    }
    var lastVisibleHeroKey by remember { mutableStateOf<String?>(null) }
    var avoidFirstHeroKeyOnRefresh by remember { mutableStateOf<String?>(null) }
    var lastHandledRefreshNonce by remember { mutableIntStateOf(0) }
    var localRefreshing by remember { mutableStateOf(false) }

    LaunchedEffect(heroRefreshNonce) {
        if (heroRefreshNonce > 0) {
            heroRefreshAlpha.animateTo(0.28f, tween(durationMillis = 150, easing = FastOutSlowInEasing))
            heroSessionSeed = System.nanoTime() xor (heroRefreshNonce.toLong() * 2654435761L)
            appliedRefreshNonce = heroRefreshNonce
            delay(45L)
            heroRefreshAlpha.animateTo(1f, tween(durationMillis = 320, easing = FastOutSlowInEasing))
        }
    }
    val pullState = rememberPullToRefreshState()
    var selectedCategory by remember { mutableStateOf(heroSettings.defaultCategory) }
    LaunchedEffect(heroSettings.defaultCategory) {
        selectedCategory = heroSettings.defaultCategory
    }
    val lockedInitialHeroKeyRef = remember(
        heroSettings.heroSource,
        heroSettings.heroCategoryMode,
        heroSettings.slideOrder,
        heroSettings.heroCategories,
        heroSettings.heroCustomCategoryIds,
        selectedCategory
    ) { mutableStateOf<String?>(null) }
    val visibleHomeAddonRails = remember(homeAddonRails, selectedCategory, catalogAddonsSettings.disabledHomeAddonRailIds) {
        homeAddonRails.filter { rail ->
            rail.showOnHome &&
                rail.items.isNotEmpty() &&
                rail.railId !in catalogAddonsSettings.disabledHomeAddonRailIds &&
                (selectedCategory == MediaType.ALL || rail.mediaType == selectedCategory)
        }
    }
    val homePrefManager = remember(heroContext) {
        (heroContext.applicationContext as com.omnitrack.app.OmniTrackApplication).preferenceManager
    }
    val homeUnifiedShelfOrder by homePrefManager.homeUnifiedShelfOrder.collectAsState(
        initial = PreferenceManager.cachedHomeUnifiedShelfOrder
    )
    var categoryMenuExpanded by remember { mutableStateOf(false) }
    var actionSheetItem by remember { mutableStateOf<MediaCardSummary?>(null) }
    var showHomeSwipeQueueSheet by remember { mutableStateOf(false) }

    val watchRegionPref = highlights.watchRegionPref
    val streamingProviders = highlights.streamingProviders
    val selectedStreamingProviderId = highlights.selectedStreamingProviderId
    val streamingServiceTitles = highlights.streamingServiceTitles
    val isLoadingStreamingTitles = highlights.isLoadingStreamingTitles
    val top10TodayItems = highlights.top10TodayItems
    val tasteMatchedSeed = highlights.tasteMatchedSeed
    val tasteMatchedItems = highlights.tasteMatchedItems
    val selectedCuratedRowKey = highlights.selectedCuratedRowKey
    val curatedRowItems = highlights.curatedRowItems
    val isLoadingCuratedRow = highlights.isLoadingCuratedRow
    val dailyCriticsPick = highlights.dailyCriticsPick
    val skippedSwipeKeys = highlights.skippedSwipeKeys

    val anyHighlightRowEnabled = remember(homeRows) {
        homeRows.any { row ->
            row.isEnabled && row.key in setOf(
                HomeRowKey.DISCOVER_TASTE_MATCHED,
                HomeRowKey.DISCOVER_TOP_10,
                HomeRowKey.DISCOVER_CRITICS_PICK,
                HomeRowKey.DISCOVER_SWIPE_QUEUE,
                HomeRowKey.DISCOVER_STREAMING,
                HomeRowKey.DISCOVER_CURATED
            )
        }
    }
    LaunchedEffect(anyHighlightRowEnabled, selectedCategory, watchRegionPref, tmdbApiKey, allMedia.size) {
        if (anyHighlightRowEnabled) {
            actions.onLoadDiscoverHighlights(selectedCategory, watchRegionPref, tmdbApiKey)
        }
    }

    val isUnlimitedShelf = heroSettings.shelfItemLimit <= 0
    val shelfLimit = if (isUnlimitedShelf) Int.MAX_VALUE else heroSettings.shelfItemLimit.coerceIn(8, 24)
    val shelfWidthInt = heroSettings.shelfPosterWidthDp.coerceIn(84, 168)
    val posterWidthDp = shelfWidthInt.dp
    val posterHeightDp = (shelfWidthInt * 1.5f).roundToInt().dp
    val coverScale = shelfWidthInt / 114f

    val visibleAllMedia = remember(allMedia, fanfictionEnabled, fanficNsfwMode) {
        allMedia.filterNot { item ->
            item.mediaType == MediaType.FANFICTION &&
                (!fanfictionEnabled || com.omnitrack.app.ui.components.shouldHideFanficItem(item.fanficRating, fanficNsfwMode))
        }
    }
    val visibleTrending = remember(trendingItems, fanfictionEnabled, fanficNsfwMode) {
        trendingItems.filterNot { item ->
            item.mediaType == MediaType.FANFICTION &&
                (!fanfictionEnabled || com.omnitrack.app.ui.components.shouldHideFanficItem(item.fanficRating, fanficNsfwMode))
        }
    }

    val categoryMedia = remember(visibleAllMedia, selectedCategory) {
        if (selectedCategory == MediaType.ALL) visibleAllMedia else visibleAllMedia.filter { it.mediaType == selectedCategory }
    }
    val categoryTrending = remember(visibleTrending, selectedCategory) {
        if (selectedCategory == MediaType.ALL) visibleTrending else visibleTrending.filter { it.mediaType == selectedCategory }
    }

    val allContinueItems = remember(categoryMedia) {
        categoryMedia.filter { it.status == TrackingStatus.IN_PROGRESS && it.lastUpdated > 0L }
            .sortedByDescending { it.lastUpdated }
    }
    val allRecentItems = remember(categoryMedia) {
        categoryMedia.sortedByDescending { it.lastUpdated }
    }
    val allPlanItems = remember(categoryMedia) {
        categoryMedia.filter { it.status == TrackingStatus.PLAN_TO_TRACK }
            .sortedByDescending { it.lastUpdated }
    }
    val allFavoriteItems = remember(categoryMedia) {
        categoryMedia
            .filter { (it.userRating ?: it.communityScore ?: 0f) > 0f }
            .sortedWith(
                compareByDescending<MediaCardSummary> { it.userRating ?: 0f }
                    .thenByDescending { it.communityScore ?: 0f }
            )
    }

    val continueItems = remember(allContinueItems, shelfLimit) {
        if (shelfLimit == Int.MAX_VALUE) allContinueItems else allContinueItems.take(shelfLimit)
    }
    val recentItems = remember(allRecentItems, shelfLimit) {
        if (shelfLimit == Int.MAX_VALUE) allRecentItems else allRecentItems.take(shelfLimit)
    }
    val planItems = remember(allPlanItems, shelfLimit) {
        if (shelfLimit == Int.MAX_VALUE) allPlanItems else allPlanItems.take(shelfLimit)
    }
    val favoriteItems = remember(allFavoriteItems, shelfLimit) {
        if (shelfLimit == Int.MAX_VALUE) allFavoriteItems else allFavoriteItems.take(shelfLimit)
    }
    val completedItems = remember(categoryMedia, shelfLimit) {
        val list = categoryMedia.filter { it.status == TrackingStatus.COMPLETED }.sortedByDescending { it.lastUpdated }
        if (shelfLimit == Int.MAX_VALUE) list else list.take(shelfLimit)
    }
    val onHoldItems = remember(categoryMedia, shelfLimit) {
        val list = categoryMedia.filter { it.status == TrackingStatus.ON_HOLD }.sortedByDescending { it.lastUpdated }
        if (shelfLimit == Int.MAX_VALUE) list else list.take(shelfLimit)
    }
    val droppedItems = remember(categoryMedia, shelfLimit) {
        val list = categoryMedia.filter { it.status == TrackingStatus.DROPPED }.sortedByDescending { it.lastUpdated }
        if (shelfLimit == Int.MAX_VALUE) list else list.take(shelfLimit)
    }

    val upNextReleases = remember(calendarReleases, shelfLimit) {
        val nowSec = System.currentTimeMillis() / 1000L
        val upcoming = calendarReleases.filter { it.airingAtEpochSec >= nowSec - 3600L }
        val libFirst = upcoming.filter { it.localMediaId != null }
        val others = upcoming.filter { it.localMediaId == null }
        val combined = libFirst + others
        if (shelfLimit == Int.MAX_VALUE) combined else combined.take(shelfLimit)
    }

    val heroSlides: ImmutableList<HomeHeroSlide> = remember(
        heroSettings.heroSource,
        heroSettings.heroSources,
        heroSettings.heroCategoryMode,
        heroSettings.heroCategories,
        heroSettings.heroCustomCategoryIds,
        heroSettings.slideCount,
        heroSettings.slideOrder,
        heroSettings.strictMode,
        heroSettings.strictRequirements,
        heroSettings.statusFilters,
        selectedCategory,
        visibleTrending,
        visibleAllMedia,
        customCategories,
        categoryAssignments,
        appliedRefreshNonce,
        heroSessionSeed
    ) {
        fun matchesHeroCategory(type: MediaType, mediaId: Long? = null): Boolean = when (heroSettings.heroCategoryMode.uppercase()) {
            "FOLLOW_HOME" -> selectedCategory == MediaType.ALL || type == selectedCategory
            "CUSTOM" -> heroSettings.heroCategories.isEmpty() || type.name in heroSettings.heroCategories
            "CUSTOM_CATEGORIES" -> {
                if (mediaId == null) false
                else {
                    val assigned = categoryAssignments[mediaId].orEmpty()
                    if (heroSettings.heroCustomCategoryIds.isNotEmpty()) {
                        assigned.any { it in heroSettings.heroCustomCategoryIds }
                    } else {
                        val visibleCatIds = customCategories.filter { it.isVisible }.map { it.id }.toSet()
                        assigned.any { it in visibleCatIds }
                    }
                }
            }
            else -> true // "ALL"
        }

        fun findLocalMatch(s: SearchResultItem): MediaCardSummary? = ArtworkModelResolver.findLibraryMatch(
            library = allMedia,
            mediaType = s.mediaType,
            anilistId = s.anilistId,
            malId = s.malId,
            tmdbId = s.tmdbId,
            imdbId = s.imdbId,
            vndbId = s.vndbId,
            steamAppId = s.steamAppId,
            comicVineId = s.comicVineId,
            metronId = s.metronId,
            openLibraryId = s.openLibraryId,
            fanficWorkId = s.fanficWorkId,
            fanficSourceUrl = s.fanficSourceUrl,
            title = s.title,
            nativeTitle = s.nativeTitle
        )

        val scopedMedia = visibleAllMedia.filter { matchesHeroCategory(it.mediaType, it.id) }
        val scopedTrending = visibleTrending.filter { t ->
            if (heroSettings.heroCategoryMode.equals("CUSTOM_CATEGORIES", ignoreCase = true)) {
                val m = findLocalMatch(t)
                m != null && matchesHeroCategory(m.mediaType, m.id)
            } else {
                matchesHeroCategory(t.mediaType, null)
            }
        }

        val scopedContinue = scopedMedia.filter { it.status == TrackingStatus.IN_PROGRESS }.sortedByDescending { it.lastUpdated }
        val scopedRecent = scopedMedia.sortedByDescending { it.lastUpdated }
        val scopedPlan = scopedMedia.filter { it.status == TrackingStatus.PLAN_TO_TRACK }.sortedByDescending { it.lastUpdated }
        val scopedFavorites = scopedMedia
            .filter { (it.userRating ?: it.communityScore ?: 0f) > 0f }
            .sortedWith(compareByDescending<MediaCardSummary> { it.userRating ?: 0f }.thenByDescending { it.communityScore ?: 0f })

        fun hasAuthenticBanner(slide: HomeHeroSlide): Boolean = when (slide) {
            is HomeHeroSlide.LocalSlide -> ArtworkModelResolver.preferredBanner(slide.item) != null
            is HomeHeroSlide.TrendingSlide -> {
                val matched = findLocalMatch(slide.item)
                if (matched != null) {
                    ArtworkModelResolver.preferredBanner(matched) != null
                } else {
                    !slide.item.bannerUrl.isNullOrBlank() &&
                        slide.item.bannerUrl != slide.item.coverUrl &&
                        !ArtworkModelResolver.isAutoScreenshotUrl(slide.item.bannerUrl)
                }
            }
        }

        fun hasValidCover(slide: HomeHeroSlide): Boolean = when (slide) {
            is HomeHeroSlide.LocalSlide -> ArtworkModelResolver.preferredCover(slide.item).isNotBlank()
            is HomeHeroSlide.TrendingSlide -> {
                val matched = findLocalMatch(slide.item)
                if (matched != null) ArtworkModelResolver.preferredCover(matched).isNotBlank()
                else slide.item.coverUrl.isNotBlank()
            }
        }

        fun matchesFilters(slide: HomeHeroSlide): Boolean {
            if (heroSettings.statusFilters.isNotEmpty()) {
                val statusOk = when (slide) {
                    is HomeHeroSlide.LocalSlide -> slide.item.status.name in heroSettings.statusFilters
                    is HomeHeroSlide.TrendingSlide -> findLocalMatch(slide.item)?.status?.name in heroSettings.statusFilters
                }
                if (!statusOk) return false
            }
            if (heroSettings.strictMode) {
                val reqs = heroSettings.strictRequirements
                if ("banner" in reqs && !hasAuthenticBanner(slide)) return false
                if ("cover" in reqs && !hasValidCover(slide)) return false
            }
            return true
        }

        fun poolForSourceKey(sourceKey: String): List<HomeHeroSlide> = when (sourceKey.uppercase()) {
            "CONTINUE" -> scopedContinue.map { HomeHeroSlide.LocalSlide(it) }
            "FAVORITES" -> scopedFavorites.map { HomeHeroSlide.LocalSlide(it) }
            "PLAN_TO_TRACK" -> scopedPlan.map { HomeHeroSlide.LocalSlide(it) }
            "RECENT" -> scopedRecent.map { HomeHeroSlide.LocalSlide(it) }
            "TRENDING" -> scopedTrending.map { HomeHeroSlide.TrendingSlide(it) }
            else -> emptyList()
        }

        val activePools: List<List<HomeHeroSlide>> = if (heroSettings.heroSource == HomeHeroSource.ALL_MIXED) {
            val enabledKeys = heroSettings.heroSources.ifEmpty { setOf("CONTINUE", "FAVORITES", "TRENDING") }
            listOf("CONTINUE", "FAVORITES", "RECENT", "PLAN_TO_TRACK", "TRENDING")
                .filter { it in enabledKeys }
                .map { poolForSourceKey(it).filter(::matchesFilters) }
                .filter { it.isNotEmpty() }
        } else {
            listOf(poolForSourceKey(heroSettings.heroSource.name).filter(::matchesFilters))
        }

        val mergedRaw: List<HomeHeroSlide> = if (heroSettings.slideOrder.equals("INTERLEAVED", ignoreCase = true)) {
            val poolsToMix = if (activePools.size > 1) {
                activePools
            } else {
                val single = activePools.firstOrNull().orEmpty()
                single.groupBy { slide ->
                    when (slide) {
                        is HomeHeroSlide.LocalSlide -> slide.item.mediaType
                        is HomeHeroSlide.TrendingSlide -> slide.item.mediaType
                    }
                }.values.toList()
            }
            val out = mutableListOf<HomeHeroSlide>()
            val maxLen = poolsToMix.maxOfOrNull { it.size } ?: 0
            for (i in 0 until maxLen) {
                poolsToMix.forEach { pool -> if (i < pool.size) out.add(pool[i]) }
            }
            out.distinctBy { it.slideKey() }
        } else {
            activePools.flatten().distinctBy { it.slideKey() }
        }

        val resolved = if (mergedRaw.isNotEmpty()) {
            mergedRaw
        } else {
            listOf(
                scopedContinue.map { HomeHeroSlide.LocalSlide(it) },
                scopedRecent.map { HomeHeroSlide.LocalSlide(it) },
                scopedTrending.map { HomeHeroSlide.TrendingSlide(it) },
                scopedMedia.map { HomeHeroSlide.LocalSlide(it) }
            ).firstOrNull { pool ->
                pool.any(::matchesFilters)
            }?.filter(::matchesFilters)?.distinctBy { it.slideKey() }
                ?: if (heroSettings.strictMode || heroSettings.statusFilters.isNotEmpty()) emptyList()
                else scopedRecent.map { HomeHeroSlide.LocalSlide(it) }
        }

        fun List<HomeHeroSlide>.shuffleFresh(seed: Long, avoidFirstKey: String?): List<HomeHeroSlide> {
            if (size <= 1) return this
            val out = shuffled(java.util.Random(seed))
            return if (avoidFirstKey != null && out.first().slideKey() == avoidFirstKey) {
                out.drop(1) + out.take(1)
            } else {
                out
            }
        }

        val ordered = when (heroSettings.slideOrder.uppercase()) {
            "RECENT" -> {
                val base = resolved.sortedWith(
                    compareByDescending<HomeHeroSlide> { slide ->
                        when (slide) {
                            is HomeHeroSlide.LocalSlide -> slide.item.lastUpdated
                            is HomeHeroSlide.TrendingSlide -> 0L
                        }
                    }
                )
                if (appliedRefreshNonce > 0) base.shuffleFresh(heroSessionSeed, avoidFirstHeroKeyOnRefresh) else base
            }
            "INTERLEAVED" -> {
                if (appliedRefreshNonce > 0) resolved.shuffleFresh(heroSessionSeed, avoidFirstHeroKeyOnRefresh) else resolved
            }
            "TOP_RATED" -> {
                val base = resolved.sortedByDescending { slide ->
                    when (slide) {
                        is HomeHeroSlide.LocalSlide -> slide.item.userRating ?: slide.item.communityScore ?: 0f
                        is HomeHeroSlide.TrendingSlide -> slide.item.communityScore ?: 0f
                    }
                }
                if (appliedRefreshNonce > 0) base.shuffleFresh(heroSessionSeed, avoidFirstHeroKeyOnRefresh) else base
            }
            "SHUFFLE" -> {
                resolved.shuffleFresh(
                    seed = heroSessionSeed,
                    avoidFirstKey = if (appliedRefreshNonce > 0) avoidFirstHeroKeyOnRefresh else null
                )
            }
            else -> {
                if (appliedRefreshNonce > 0) resolved.shuffleFresh(heroSessionSeed, avoidFirstHeroKeyOnRefresh) else resolved
            }
        }

        val capped = if (heroSettings.slideCount <= 0) ordered else ordered.take(heroSettings.slideCount.coerceIn(1, 50))
        if (appliedRefreshNonce > 0) {
            lockedInitialHeroKeyRef.value = null
        } else if (lockedInitialHeroKeyRef.value == null && capped.isNotEmpty()) {
            // Lock initial slide 0 synchronously on frame 0 so subsequent Room/Trending emissions
            // cannot jump or mix slide 0 during cold start.
            lockedInitialHeroKeyRef.value = capped.first().slideKey()
        }
        val lockedKey = lockedInitialHeroKeyRef.value
        val stabilized = if (appliedRefreshNonce == 0 && lockedKey != null) {
            val pinIdx = ordered.indexOfFirst { it.slideKey() == lockedKey }
            if (pinIdx > 0) {
                val pinned = ordered[pinIdx]
                val rest = capped.filterNot { it.slideKey() == lockedKey }
                (listOf(pinned) + rest).let { list ->
                    if (heroSettings.slideCount <= 0) list else list.take(heroSettings.slideCount.coerceIn(1, 50))
                }
            } else capped
        } else capped
        stabilized.toImmutableList()
    }

    val statsSnapshot = remember(allMedia, watchedTimestamps90d) {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val combinedTs = (watchedTimestamps90d + allMedia.map { it.lastUpdated }).distinct()
        val activeDates = combinedTs.mapNotNull { ts ->
            if (ts > 0L) Instant.ofEpochMilli(ts).atZone(zone).toLocalDate() else null
        }.toSet()
        var streak = 0
        var cursor = if (today in activeDates) today else today.minusDays(1)
        while (streak < 90 && cursor in activeDates) {
            streak++
            cursor = cursor.minusDays(1)
        }
        Triple(
            allMedia.count { it.status == TrackingStatus.IN_PROGRESS },
            streak,
            allMedia.count { it.status == TrackingStatus.COMPLETED }
        )
    }

    val heroSlidesState = rememberUpdatedState(heroSlides)
    val heroSettingsState = rememberUpdatedState(heroSettings)
    val allMediaState = rememberUpdatedState(allMedia)
    val heroRatingsCacheState = rememberUpdatedState(heroMultiRatingsCache)
    val isRefreshingState = rememberUpdatedState(isRefreshing)
    val upNextReleasesState = rememberUpdatedState(upNextReleases)

    PullToRefreshBox(
        isRefreshing = isRefreshing || localRefreshing,
        state = pullState,
        onRefresh = {
            localRefreshing = true
            avoidFirstHeroKeyOnRefresh = lastVisibleHeroKey
            heroRefreshNonce++
            onRefresh()
            scope.launch {
                delay(520L)
                localRefreshing = false
            }
        },
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullState,
                isRefreshing = isRefreshing || localRefreshing,
                containerColor = DarkSurfaceElevated,
                color = AccentGold,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 52.dp)
            )
        },
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
    ) {
        LazyColumn(
            state = homeListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 118.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            if (heroSettings.showHero) {
                item(key = "home_hero_carousel") {
                    HomeHeroCarouselSection(
                        activeHeroSlides = heroSlidesState.value,
                        activeHeroSettings = heroSettingsState.value,
                        activeAllMedia = allMediaState.value,
                        activeHeroRatingsCache = heroRatingsCacheState.value,
                        activeIsRefreshing = isRefreshingState.value,
                        localRefreshing = localRefreshing,
                        isInitialLoading = isInitialLoading,
                        trendingItemsNotEmpty = trendingItems.isNotEmpty(),
                        showHeroTitleLogos = showHeroTitleLogos,
                        heroClearLogos = heroClearLogos,
                        inFlightHeroLogoKeys = inFlightHeroLogoKeys,
                        resolvedEmptyHeroLogoKeys = resolvedEmptyHeroLogoKeys,
                        hiddenRatingSourcesMap = hiddenRatingSourcesMap,
                        appliedRefreshNonce = appliedRefreshNonce,
                        lastHandledRefreshNonce = lastHandledRefreshNonce,
                        onUpdateLastHandledRefreshNonce = { lastHandledRefreshNonce = it },
                        lastVisibleHeroKey = lastVisibleHeroKey,
                        onUpdateLastVisibleHeroKey = { lastVisibleHeroKey = it },
                        heroRefreshAlpha = { heroRefreshAlpha.value },
                        pullDistanceFraction = { pullState.distanceFraction },
                        homeListState = homeListState,
                        actions = actions
                    )
                }
            } else {
                item(key = "home_top_inset") {
                    Spacer(
                        modifier = Modifier
                            .statusBarsPadding()
                            .height(58.dp)
                    )
                }
            }

            // Customizable Ordered Home Shelves (built-in + individual addon catalogs inline)
            val visibleTypesSet = visibleFilterTabs.toSet()
            val rowByName = homeRows.associateBy { it.key.name }
            val addonRailById = visibleHomeAddonRails.associateBy { it.railId }
            val unifiedShelfIds = resolveUnifiedHomeShelfIds(
                baseRows = homeRows,
                unifiedOrder = homeUnifiedShelfOrder,
                addonRailIds = visibleHomeAddonRails.map { it.railId }
            )
            unifiedShelfIds.forEach { shelfId ->
                val addonRail = addonRailById[shelfId]
                if (addonRail != null) {
                    item(key = "home_${addonRail.railId}", contentType = "discover_shelf") {
                        HomeDiscoverSearchShelf(
                            title = addonRail.title,
                            subtitle = addonRail.addonName,
                            actionLabel = "",
                            items = addonRail.items,
                            allMedia = allMedia,
                            cardWidth = posterWidthDp,
                            cardHeight = posterHeightDp,
                            onActionClick = actions.onNavigateToDiscover,
                            onItemClick = actions.onItemClick,
                            onPreviewSearchItem = actions.onPreviewSearchItem
                        )
                    }
                    return@forEach
                }
                val row = rowByName[shelfId] ?: return@forEach
                if (!row.isEnabled) return@forEach
                val allowed = when (row.key) {
                    HomeRowKey.DISCOVER_ANIME -> MediaType.ANIME in visibleTypesSet
                    HomeRowKey.DISCOVER_SHOWS -> MediaType.SHOW in visibleTypesSet
                    HomeRowKey.DISCOVER_MOVIES -> MediaType.MOVIE in visibleTypesSet
                    HomeRowKey.DISCOVER_MANGA -> MediaType.MANGA in visibleTypesSet
                    HomeRowKey.DISCOVER_NOVELS -> MediaType.NOVEL in visibleTypesSet
                    HomeRowKey.DISCOVER_VNS -> MediaType.VISUAL_NOVEL in visibleTypesSet
                    HomeRowKey.DISCOVER_GAMES -> MediaType.GAME in visibleTypesSet
                    HomeRowKey.DISCOVER_BOOKS -> MediaType.BOOK in visibleTypesSet
                    HomeRowKey.DISCOVER_COMICS -> MediaType.COMIC in visibleTypesSet
                    HomeRowKey.DISCOVER_FANFICTION -> fanfictionEnabled && MediaType.FANFICTION in visibleTypesSet
                    HomeRowKey.CATALOG_ADDONS -> visibleHomeAddonRails.isEmpty()
                    else -> true
                }
                if (!allowed) return@forEach
                when (row.key) {
                    HomeRowKey.CONTINUE,
                    HomeRowKey.UP_NEXT,
                    HomeRowKey.STATS,
                    HomeRowKey.RECENT,
                    HomeRowKey.PLAN,
                    HomeRowKey.FAVORITES,
                    HomeRowKey.COMPLETED,
                    HomeRowKey.ON_HOLD,
                    HomeRowKey.DROPPED,
                    HomeRowKey.CUSTOM_CATEGORIES,
                    HomeRowKey.CATALOG_ADDONS -> {
                        homeDashboardPrimaryRow(
                            rowKey = row.key,
                            selectedCategory = selectedCategory,
                            allMedia = allMedia,
                            continueItems = continueItems,
                            recentItems = recentItems,
                            planItems = planItems,
                            favoriteItems = favoriteItems,
                            completedItems = completedItems,
                            onHoldItems = onHoldItems,
                            droppedItems = droppedItems,
                            categoryMedia = categoryMedia,
                            customCategories = customCategories,
                            categoryAssignments = categoryAssignments,
                            visibleHomeAddonRails = visibleHomeAddonRails,
                            upNextReleases = upNextReleases,
                            upNextReleasesState = upNextReleasesState,
                            heroSettings = heroSettings,
                            heroSettingsState = heroSettingsState,
                            continueTrackingStyle = continueTrackingStyle,
                            posterStyle = posterStyle,
                            posterWidthDp = posterWidthDp,
                            posterHeightDp = posterHeightDp,
                            coverScale = coverScale,
                            shelfLimit = shelfLimit,
                            statsSnapshot = statsSnapshot,
                            haptic = haptic,
                            actions = actions,
                            onShowActionSheet = { actionSheetItem = it }
                        )
                    }
                    else -> {
                        homeDashboardDiscoverRow(
                            rowKey = row.key,
                            selectedCategory = selectedCategory,
                            allMedia = allMedia,
                            highlights = highlights,
                            categoryTrending = categoryTrending,
                            categoryDiscoverShelves = categoryDiscoverShelves,
                            fanficNsfwMode = fanficNsfwMode,
                            tmdbApiKey = tmdbApiKey,
                            posterWidthDp = posterWidthDp,
                            posterHeightDp = posterHeightDp,
                            shelfLimit = shelfLimit,
                            isUnlimitedShelf = isUnlimitedShelf,
                            actions = actions,
                            onOpenSwipeQueueSheet = { showHomeSwipeQueueSheet = true }
                        )
                    }
                }
            }
        }

        HomeDashboardTopBar(
            selectedCategory = selectedCategory,
            categoryMenuExpanded = categoryMenuExpanded,
            visibleFilterTabs = visibleFilterTabs,
            fanfictionEnabled = fanfictionEnabled,
            hasUpdateAvailable = hasUpdateAvailable,
            onToggleMenu = { categoryMenuExpanded = it },
            onSelectCategory = { selectedCategory = it },
            onOpenUpdate = onOpenUpdate,
            onOpenCalendar = onOpenCalendar,
            onOpenSearch = onOpenSearch,
            onOpenCustomizer = onOpenCustomizer,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        val sheetTarget = actionSheetItem
        if (sheetTarget != null) {
            HomeDashboardContinueActionSheet(
                sheetTarget = sheetTarget,
                onDismiss = { actionSheetItem = null },
                onItemClick = onItemClick,
                onQuickProgress = onQuickProgress,
                onMarkCompleted = onMarkCompleted,
                onSetStatus = onSetStatus
            )
        }

        if (showHomeSwipeQueueSheet) {
            HomeDashboardSwipeQueueSheet(
                allMedia = allMedia,
                highlights = highlights,
                actions = actions,
                onDismiss = { showHomeSwipeQueueSheet = false }
            )
        }
    }
}

