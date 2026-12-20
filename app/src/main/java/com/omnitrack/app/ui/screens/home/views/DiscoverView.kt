package com.omnitrack.app.ui.screens.home.views

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed as lazyRowItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.ai.AiQueryEngine
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.artwork.CoverAutoHealManager
import com.omnitrack.app.data.artwork.toExternalCoverHealRequest
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.DiscoverCustomizationSettings
import com.omnitrack.app.data.preferences.DiscoverLayoutStyle
import com.omnitrack.app.data.preferences.DiscoverShelfCatalog
import com.omnitrack.app.data.preferences.DiscoverShelfDef
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.data.search.OmniSearchRepository
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.ui.components.FanficTypographicCover
import com.omnitrack.app.ui.components.GeminiModelSelectorSection
import com.omnitrack.app.ui.components.HeroLogoOrTitle
import com.omnitrack.app.ui.components.HeroPageLayer
import com.omnitrack.app.ui.components.MediaCard
import com.omnitrack.app.ui.components.NuvioRailPosterCard
import com.omnitrack.app.ui.components.heroPageForItem
import com.omnitrack.app.ui.components.heroPageOffset
import com.omnitrack.app.ui.components.heroVisibleLayers
import com.omnitrack.app.ui.screens.detail.ActiveSiblingHolder
import com.omnitrack.app.ui.screens.detail.EphemeralPreviewHolder
import com.omnitrack.app.ui.screens.detail.components.formatSmartRating
import com.omnitrack.app.ui.screens.home.DiscoverShelfState
import com.omnitrack.app.ui.screens.home.HomeViewModel
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toImmutableSet
import java.util.concurrent.atomic.AtomicLong

@Immutable
private data class DiscoverSubFilterState(
    val manga: String = "ALL",
    val novel: String = "ALL",
    val vnOrigin: String = "ALL",
    val vnLength: String = "ALL",
    val gamePlatform: String = "ALL",
    val bookFormat: String = "ALL",
    val bookCategory: String? = null,
    val comicPublisher: String = "ALL",
    val comicFormat: String = "ALL",
    val fanficRating: String = "ALL",
    val fanficStatus: String = "ALL",
    val fanficCrossoverOnly: Boolean = false
)

private fun filterDiscoverItemsBySubfilters(
    items: List<SearchResultItem>,
    targetType: MediaType,
    fanfictionEnabled: Boolean,
    fanficNsfwMode: com.omnitrack.app.data.model.VnNsfwFilterMode,
    subFilters: DiscoverSubFilterState
): List<SearchResultItem> {
    val nsfwSafe = items.filterNot { item ->
        item.mediaType == MediaType.FANFICTION &&
            (!fanfictionEnabled || com.omnitrack.app.ui.components.shouldHideFanficItem(item.fanficRating, fanficNsfwMode))
    }
    return when {
        targetType == MediaType.MANGA && subFilters.manga != "ALL" -> nsfwSafe.filter {
            com.omnitrack.app.ui.screens.home.inferMangaSubtype(it.originCountry, it.nativeTitle) == subFilters.manga
        }
        targetType == MediaType.NOVEL && subFilters.novel != "ALL" -> nsfwSafe.filter {
            com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                it.platform, it.originCountry, it.anilistId, it.malId, it.totalProgress, it.title
            ) == subFilters.novel
        }
        targetType == MediaType.VISUAL_NOVEL -> nsfwSafe.filter {
            (subFilters.vnOrigin == "ALL" || com.omnitrack.app.data.model.inferVnOriginGroup(it.originCountry, it.nativeTitle) == subFilters.vnOrigin) &&
                (subFilters.vnLength == "ALL" || com.omnitrack.app.data.model.inferVnLengthGroup(it.runtimeMinutes) == subFilters.vnLength)
        }
        targetType == MediaType.GAME && subFilters.gamePlatform != "ALL" -> nsfwSafe.filter {
            val groups = com.omnitrack.app.data.model.normalizeGamePlatformGroup(it.platform, null)
            groups.isEmpty() || subFilters.gamePlatform in groups
        }
        targetType == MediaType.BOOK -> nsfwSafe.filter { item ->
            val fmtOk = subFilters.bookFormat == "ALL" ||
                com.omnitrack.app.data.model.normalizeBookFormatGroup(item.bookFormat) == subFilters.bookFormat
            val catOk = subFilters.bookCategory == null ||
                subFilters.bookCategory == "ALL" ||
                com.omnitrack.app.data.model.inferBookCategoryGroup(item.title, item.platform, item.synopsis) == subFilters.bookCategory
            fmtOk && catOk
        }
        targetType == MediaType.COMIC -> nsfwSafe.filter { item ->
            val pubOk = subFilters.comicPublisher == "ALL" ||
                com.omnitrack.app.data.model.normalizeComicPublisherGroup(item.comicPublisher, item.platform) == subFilters.comicPublisher
            val fmtOk = subFilters.comicFormat == "ALL" ||
                com.omnitrack.app.data.model.normalizeComicFormatGroup(item.comicFormat) == subFilters.comicFormat
            pubOk && fmtOk
        }
        targetType == MediaType.FANFICTION -> nsfwSafe.filter { item ->
            val ratingOk = subFilters.fanficRating == "ALL" ||
                com.omnitrack.app.data.model.FanficRating.fromRaw(item.fanficRating).code == subFilters.fanficRating
            val statusOk = subFilters.fanficStatus == "ALL" ||
                com.omnitrack.app.data.model.FanficWorkStatus.fromRaw(item.fanficWorkStatus).name == subFilters.fanficStatus
            val xoOk = !subFilters.fanficCrossoverOnly || item.fanficIsCrossover
            ratingOk && statusOk && xoOk
        }
        else -> nsfwSafe
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun DiscoverView(
    allMedia: List<MediaCardSummary>,
    onItemClick: (Long) -> Unit,
    onAddMedia: (SearchResultItem) -> Unit,
    onAddFromQueue: ((SearchResultItem) -> Unit)? = null,
    onCreateCustomEntry: (String, MediaType) -> Unit = { _, _ -> },
    onOpenCustomizer: () -> Unit = {},
    onOpenFanficImport: (initialUrl: String, initialTab: Int) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    homeViewModel: HomeViewModel? = null,
    initialSearchQuery: String = "",
    searchFocusTrigger: Int = 0,
    onBack: (() -> Unit)? = null,
    searchRepository: OmniSearchRepository = remember { OmniSearchRepository() },
    aiEngine: AiQueryEngine = remember { AiQueryEngine() }
) {
    val context = LocalContext.current
    val prefManager = remember(context) {
        (context.applicationContext as OmniTrackApplication).preferenceManager
    }
    val scope = rememberCoroutineScope()

    val geminiKey by prefManager.geminiApiKey.collectAsState(initial = "")
    val geminiModel by prefManager.geminiModel.collectAsState(initial = "gemini-4-hydrogen")
    val customGeminiModel by prefManager.customGeminiModel.collectAsState(initial = "")
    val useCustomGeminiModel by prefManager.useCustomGeminiModel.collectAsState(initial = false)
    val activeGeminiModel by prefManager.activeGeminiModel.collectAsState(initial = "gemini-4-hydrogen")
    var showModelPickerSheet by remember { mutableStateOf(false) }
    val openRouterKey by prefManager.openRouterApiKey.collectAsState(initial = "")
    val tmdbKey by prefManager.tmdbApiKey.collectAsState(initial = "")
    val aiSearchSetting by prefManager.aiSemanticSearchEnabled.collectAsState(initial = false)
    val posterStyle by prefManager.posterCardStyle.collectAsState(initial = PosterCardStyle())
    val discoverSettings by prefManager.discoverCustomizationSettings.collectAsState(
        initial = DiscoverCustomizationSettings()
    )
    val mediaCategoryPrefs by prefManager.mediaCategoryPrefs.collectAsState(
        initial = com.omnitrack.app.data.preferences.MediaCategoryPrefs()
    )
    val fanfictionEnabled = !mediaCategoryPrefs.isHidden(MediaType.FANFICTION)
    val fanficNsfwMode by prefManager.fanficNsfwFilterMode.collectAsState(
        initial = com.omnitrack.app.data.model.VnNsfwFilterMode.BLUR_TAP
    )

    val queryFlow = remember(homeViewModel, initialSearchQuery) {
        homeViewModel?.discoverSearchQuery ?: MutableStateFlow(initialSearchQuery)
    }
    val filterFlow = remember(homeViewModel) { homeViewModel?.discoverSelectedFilter ?: MutableStateFlow(MediaType.ALL) }
    val isSearchingFlow = remember(homeViewModel) { homeViewModel?.discoverIsSearching ?: MutableStateFlow(false) }
    val resultsFlow = remember(homeViewModel) { homeViewModel?.discoverSearchResults ?: MutableStateFlow<List<SearchResultItem>>(emptyList()) }
    val bannerFlow = remember(homeViewModel) { homeViewModel?.discoverAiResolutionBanner ?: MutableStateFlow<String?>(null) }
    val useAiFlow = remember(homeViewModel) { homeViewModel?.discoverUseAiSearch ?: MutableStateFlow<Boolean?>(null) }
    val shelvesFlow = remember(homeViewModel) {
        homeViewModel?.discoverShelves ?: MutableStateFlow<Map<String, DiscoverShelfState>>(emptyMap())
    }

    val searchQuery by queryFlow.collectAsState()
    val selectedFilter by filterFlow.collectAsState()
    val isSearching by isSearchingFlow.collectAsState()
    val searchResults by resultsFlow.collectAsState()
    val aiResolutionBanner by bannerFlow.collectAsState()
    val storedUseAi by useAiFlow.collectAsState()
    val discoverShelves by shelvesFlow.collectAsState()
    val addonRailsFlow = remember(homeViewModel) {
        homeViewModel?.addonRails ?: MutableStateFlow<List<com.omnitrack.app.data.addons.AddonCatalogRail>>(emptyList())
    }
    val addonRails by addonRailsFlow.collectAsState()
    val visibleDiscoverAddonRails = remember(addonRails, selectedFilter, discoverSettings.disabledShelves) {
        addonRails.filter { rail ->
            rail.showInDiscover &&
                rail.items.isNotEmpty() &&
                rail.railId !in discoverSettings.disabledShelves &&
                (selectedFilter == MediaType.ALL || rail.mediaType == selectedFilter)
        }
    }
    val catalogAddonsSettings by prefManager.catalogAddonsSettings.collectAsState(
        initial = com.omnitrack.app.data.preferences.CatalogAddonsSettings()
    )
    val useAiSearch = storedUseAi ?: aiSearchSetting
    val watchRegionPref by prefManager.watchProviderRegion.collectAsState(
        initial = PreferenceManager.cachedWatchProviderRegion
    )
    val preferredTitleLang by prefManager.preferredTitleLanguage.collectAsState(
        initial = PreferenceManager.cachedPreferredTitleLanguage
    )
    val showHeroTitleLogos by prefManager.showHeroTitleLogos.collectAsState(
        initial = PreferenceManager.cachedShowHeroTitleLogos
    )
    val heroClearLogosFlow = remember(homeViewModel) { homeViewModel?.heroClearLogos ?: MutableStateFlow(emptyMap()) }
    val heroClearLogos by heroClearLogosFlow.collectAsState()
    val inFlightLogoKeysFlow = remember(homeViewModel) { homeViewModel?.inFlightHeroLogoKeys ?: MutableStateFlow(emptySet()) }
    val inFlightHeroLogoKeys by inFlightLogoKeysFlow.collectAsState()
    val resolvedEmptyLogoKeysFlow = remember(homeViewModel) { homeViewModel?.resolvedEmptyHeroLogoKeys ?: MutableStateFlow(emptySet()) }
    val resolvedEmptyHeroLogoKeys by resolvedEmptyLogoKeysFlow.collectAsState()
    val streamingProvidersFlow = remember(homeViewModel) { homeViewModel?.streamingProviders ?: MutableStateFlow(emptyList()) }
    val selectedStreamingProviderIdFlow = remember(homeViewModel) { homeViewModel?.selectedStreamingProviderId ?: MutableStateFlow(null) }
    val streamingServiceTitlesFlow = remember(homeViewModel) { homeViewModel?.streamingServiceTitles ?: MutableStateFlow(emptyList()) }
    val isLoadingStreamingTitlesFlow = remember(homeViewModel) { homeViewModel?.isLoadingStreamingTitles ?: MutableStateFlow(false) }
    val top10TodayFlow = remember(homeViewModel) { homeViewModel?.top10TodayItems ?: MutableStateFlow(emptyList()) }
    val tasteMatchedSeedFlow = remember(homeViewModel) { homeViewModel?.tasteMatchedSeed ?: MutableStateFlow(null) }
    val tasteMatchedItemsFlow = remember(homeViewModel) { homeViewModel?.tasteMatchedItems ?: MutableStateFlow(emptyList()) }
    val selectedCuratedRowFlow = remember(homeViewModel) { homeViewModel?.selectedCuratedRowKey ?: MutableStateFlow("under_90") }
    val curatedRowItemsFlow = remember(homeViewModel) { homeViewModel?.curatedRowItems ?: MutableStateFlow(emptyList()) }
    val isLoadingCuratedRowFlow = remember(homeViewModel) { homeViewModel?.isLoadingCuratedRow ?: MutableStateFlow(false) }
    val dailyCriticsPickFlow = remember(homeViewModel) { homeViewModel?.dailyCriticsPick ?: MutableStateFlow(null) }
    val dailyCriticsPicksByMediaFlow = remember(homeViewModel) { homeViewModel?.dailyCriticsPicksByMedia ?: MutableStateFlow(emptyMap()) }
    val skippedSwipeKeysFlow = remember(homeViewModel) { homeViewModel?.skippedSwipeKeys ?: MutableStateFlow(emptySet()) }

    val streamingProviders by streamingProvidersFlow.collectAsState()
    val selectedStreamingProviderId by selectedStreamingProviderIdFlow.collectAsState()
    val streamingServiceTitles by streamingServiceTitlesFlow.collectAsState()
    val isLoadingStreamingTitles by isLoadingStreamingTitlesFlow.collectAsState()
    val top10TodayItems by top10TodayFlow.collectAsState()
    val tasteMatchedSeed by tasteMatchedSeedFlow.collectAsState()
    val tasteMatchedItems by tasteMatchedItemsFlow.collectAsState()
    val selectedCuratedRowKey by selectedCuratedRowFlow.collectAsState()
    val curatedRowItems by curatedRowItemsFlow.collectAsState()
    val isLoadingCuratedRow by isLoadingCuratedRowFlow.collectAsState()
    val dailyCriticsPick by dailyCriticsPickFlow.collectAsState()
    val dailyCriticsPicksByMedia by dailyCriticsPicksByMediaFlow.collectAsState()
    val skippedSwipeKeys by skippedSwipeKeysFlow.collectAsState()
    var showSwipeQueueSheet by remember { mutableStateOf(false) }

    LaunchedEffect(aiSearchSetting) {
        if (useAiFlow.value == null) {
            useAiFlow.value = aiSearchSetting
        }
    }

    val allCategories = remember(mediaCategoryPrefs) {
        mediaCategoryPrefs.visibleFilterTabs(includeAll = true)
    }
    val visibleCategories = remember(allCategories, discoverSettings.disabledCategories) {
        allCategories.filter { it.name !in discoverSettings.disabledCategories }.ifEmpty { listOf(MediaType.ALL) }
    }
    LaunchedEffect(visibleCategories, selectedFilter) {
        if (selectedFilter !in visibleCategories) {
            filterFlow.value = visibleCategories.first()
        }
    }

    var localLastDebounceQuery by remember { mutableStateOf(homeViewModel?.discoverLastDebounceQuery) }
    var localLastExecutedQuery by remember { mutableStateOf(homeViewModel?.discoverLastExecutedQuery) }
    var localLastExecutedFilter by remember { mutableStateOf(homeViewModel?.discoverLastExecutedFilter) }
    var localLastExecutedAi by remember { mutableStateOf(homeViewModel?.discoverLastExecutedAi) }
    var localLastExecutedModel by remember { mutableStateOf<String?>(null) }
    var localLastEffectiveQuery by remember { mutableStateOf(homeViewModel?.discoverLastEffectiveQuery) }
    var localLastEffectiveFilter by remember { mutableStateOf(homeViewModel?.discoverLastEffectiveFilter) }
    val searchGenRef = remember { AtomicLong(0L) }

    var subFilters by remember { mutableStateOf(DiscoverSubFilterState()) }

    // Hoisted parallel Discover category shelf loading (skips disabled shelves/categories)
    LaunchedEffect(
        selectedFilter,
        tmdbKey,
        discoverSettings.disabledCategories,
        discoverSettings.disabledShelves,
        watchRegionPref,
        preferredTitleLang
    ) {
        homeViewModel?.loadDiscoverCategoryShelves(
            filter = selectedFilter,
            tmdbApiKey = tmdbKey,
            disabledCategories = discoverSettings.disabledCategories,
            disabledShelves = discoverSettings.disabledShelves,
            titleLanguage = preferredTitleLang
        )
        homeViewModel?.loadDiscoverHighlights(
            mediaFilter = selectedFilter,
            regionPref = watchRegionPref,
            tmdbApiKey = tmdbKey
        )
        homeViewModel?.loadDailyCriticsPickForMedia(
            mediaType = selectedFilter,
            tmdbApiKey = tmdbKey
        )
    }

    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var isSearchFieldFocused by remember { mutableStateOf(false) }
    val gridState = homeViewModel?.discoverGridState ?: rememberLazyGridState(
        initialFirstVisibleItemIndex = homeViewModel?.discoverGridScrollIndex ?: 0,
        initialFirstVisibleItemScrollOffset = homeViewModel?.discoverGridScrollOffset ?: 0
    )
    LaunchedEffect(searchFocusTrigger) {
        if (searchFocusTrigger > 0) {
            if (homeViewModel?.discoverBrowseListState?.let { it.firstVisibleItemIndex > 0 || it.firstVisibleItemScrollOffset > 0 } == true) {
                launch { runCatching { homeViewModel.discoverBrowseListState.animateScrollToItem(0) } }
            }
            if (gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0) {
                launch { runCatching { gridState.animateScrollToItem(0) } }
            }
            if (isSearchFieldFocused && searchQuery.isEmpty()) {
                focusManager.clearFocus(force = true)
                keyboardController?.hide()
            } else {
                delay(80)
                runCatching { searchFocusRequester.requestFocus() }
                runCatching { keyboardController?.show() }
            }
        }
    }

    DisposableEffect(gridState) {
        onDispose {
            homeViewModel?.discoverGridScrollIndex = gridState.firstVisibleItemIndex
            homeViewModel?.discoverGridScrollOffset = gridState.firstVisibleItemScrollOffset
        }
    }

    // Multi-Vertical OmniSearch Trigger (strictly guarded by monotonic searchGenRef)
    LaunchedEffect(searchQuery, selectedFilter, useAiSearch, activeGeminiModel, discoverSettings.showAiToggle) {
        val myGen = searchGenRef.incrementAndGet()
        val trimmed = searchQuery.trim()
        val prevQuery = homeViewModel?.discoverLastExecutedQuery ?: localLastExecutedQuery
        val prevFilter = homeViewModel?.discoverLastExecutedFilter ?: localLastExecutedFilter
        val prevAi = homeViewModel?.discoverLastExecutedAi ?: localLastExecutedAi
        val prevDebounceQuery = homeViewModel?.discoverLastDebounceQuery ?: localLastDebounceQuery

        if (trimmed.length >= 2) {
            val modelChanged = useAiSearch && localLastExecutedModel != null && localLastExecutedModel != activeGeminiModel
            if (!modelChanged && resultsFlow.value.isNotEmpty() && trimmed == prevQuery && selectedFilter == prevFilter && useAiSearch == prevAi) {
                return@LaunchedEffect
            }
            localLastExecutedModel = activeGeminiModel
            val filterChanged = prevFilter != null && selectedFilter != prevFilter
            if (!filterChanged && !modelChanged && trimmed != prevDebounceQuery) {
                delay(380)
                if (searchGenRef.get() != myGen) return@LaunchedEffect
                localLastDebounceQuery = trimmed
                homeViewModel?.discoverLastDebounceQuery = trimmed
            } else if (trimmed != prevDebounceQuery) {
                localLastDebounceQuery = trimmed
                homeViewModel?.discoverLastDebounceQuery = trimmed
            }

            var queryToRun = trimmed
            var filterToRun = selectedFilter
            var resolvedBanner: String? = null
            var aiResolvedTitles: List<String> = emptyList()

            if (useAiSearch && discoverSettings.showAiToggle) {
                isSearchingFlow.value = true
                bannerFlow.value = "Asking AI..."
                val aiResult = aiEngine.resolveQuery(
                    rawQuery = trimmed,
                    geminiApiKey = geminiKey.ifBlank { null },
                    openRouterApiKey = openRouterKey.ifBlank { null },
                    geminiModel = activeGeminiModel
                )
                if (searchGenRef.get() != myGen) return@LaunchedEffect
                if (aiResult.isAiResolved) {
                    aiResolvedTitles = aiResult.resolvedTitles
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .take(5)
                    queryToRun = aiResolvedTitles.firstOrNull() ?: aiResult.resolvedTitle
                    if (selectedFilter == MediaType.ALL && aiResult.detectedType != null) {
                        filterToRun = aiResult.detectedType
                    }
                    val previewTitles = aiResolvedTitles.take(4).joinToString(" \u2022 ")
                    resolvedBanner = "AI [${aiResult.usedModel ?: activeGeminiModel}]: $previewTitles" +
                        (aiResult.explanation?.let { "\n$it" } ?: "")
                } else {
                    if (aiResult.resolvedTitle != trimmed) {
                        queryToRun = aiResult.resolvedTitle
                    }
                    if (selectedFilter == MediaType.ALL && aiResult.detectedType != null) {
                        filterToRun = aiResult.detectedType
                    }
                    resolvedBanner = when {
                        !aiResult.errorMessage.isNullOrBlank() -> "ERR::${aiResult.errorMessage}"
                        geminiKey.isBlank() && openRouterKey.isBlank() -> {
                            if (aiResult.resolvedTitle != trimmed || aiResult.detectedType != null) {
                                "Smart Match: \"${aiResult.resolvedTitle}\"" +
                                    (aiResult.detectedType?.let { " (${it.displayName})" } ?: "") +
                                    " \u2022 Add a Gemini/OpenRouter key in Settings for full AI"
                            } else {
                                "AI Smart Mode (No API key in Settings) \u2014 Try natural phrases or add a Gemini key."
                            }
                        }
                        else -> "AI Mode [$activeGeminiModel]: searching \"$queryToRun\""
                    }
                }
            }
            bannerFlow.value = resolvedBanner

            val lastEffQuery = homeViewModel?.discoverLastEffectiveQuery ?: localLastEffectiveQuery
            val lastEffFilter = homeViewModel?.discoverLastEffectiveFilter ?: localLastEffectiveFilter
            if (aiResolvedTitles.size <= 1 && resultsFlow.value.isNotEmpty() && queryToRun == lastEffQuery && filterToRun == lastEffFilter) {
                localLastExecutedQuery = trimmed
                localLastExecutedFilter = selectedFilter
                localLastExecutedAi = useAiSearch
                homeViewModel?.discoverLastExecutedQuery = trimmed
                homeViewModel?.discoverLastExecutedFilter = selectedFilter
                homeViewModel?.discoverLastExecutedAi = useAiSearch
                isSearchingFlow.value = false
                return@LaunchedEffect
            }

            val effCacheKey = if (aiResolvedTitles.size > 1) {
                aiResolvedTitles.joinToString("|")
            } else {
                queryToRun
            }
            if (effCacheKey != lastEffQuery) {
                resultsFlow.value = emptyList()
            } else if (filterToRun != MediaType.ALL) {
                resultsFlow.value = resultsFlow.value.filter { it.mediaType == filterToRun }
            }

            localLastExecutedQuery = trimmed
            localLastExecutedFilter = selectedFilter
            localLastExecutedAi = useAiSearch
            localLastEffectiveQuery = effCacheKey
            localLastEffectiveFilter = filterToRun
            homeViewModel?.discoverLastExecutedQuery = trimmed
            homeViewModel?.discoverLastExecutedFilter = selectedFilter
            homeViewModel?.discoverLastExecutedAi = useAiSearch
            homeViewModel?.discoverLastEffectiveQuery = effCacheKey
            homeViewModel?.discoverLastEffectiveFilter = filterToRun

            isSearchingFlow.value = true
            try {
                if (aiResolvedTitles.size > 1) {
                    val perTitleBatches = coroutineScope {
                        aiResolvedTitles.mapIndexed { idx, candidateTitle ->
                            async {
                                val direct = searchRepository.searchAll(
                                    query = candidateTitle,
                                    filter = filterToRun,
                                    tmdbApiKey = tmdbKey.ifBlank { null },
                                    onPartialResults = if (idx == 0) {
                                        { partial ->
                                            if (myGen == searchGenRef.get() && filterFlow.value == selectedFilter) {
                                                resultsFlow.value = if (filterToRun == MediaType.ALL) partial
                                                else partial.filter { it.mediaType == filterToRun }
                                            }
                                        }
                                    } else {
                                        {}
                                    }
                                )
                                val filteredDirect = if (filterToRun == MediaType.ALL) {
                                    direct
                                } else {
                                    direct.filter { it.mediaType == filterToRun }
                                }
                                if (idx == 0 && filteredDirect.isEmpty() && filterToRun != MediaType.ALL && selectedFilter == MediaType.ALL) {
                                    searchRepository.searchAll(
                                        query = candidateTitle,
                                        filter = MediaType.ALL,
                                        tmdbApiKey = tmdbKey.ifBlank { null }
                                    )
                                } else {
                                    filteredDirect
                                }
                            }
                        }.awaitAll()
                    }
                    if (myGen == searchGenRef.get() && filterFlow.value == selectedFilter) {
                        val seenKeys = HashSet<String>()
                        val merged = ArrayList<SearchResultItem>()
                        perTitleBatches.forEachIndexed { rankIdx, batch ->
                            val limitForTitle = if (rankIdx == 0) 6 else 3
                            batch.take(limitForTitle).forEach { entry ->
                                val dedupKey = "${entry.mediaType.name}|${entry.anilistId ?: ""}|${entry.tmdbId ?: ""}|${entry.malId ?: ""}|${entry.vndbId ?: ""}|${entry.openLibraryId ?: ""}|${entry.steamAppId ?: ""}|${entry.title.trim().lowercase()}"
                                if (seenKeys.add(dedupKey)) {
                                    merged.add(entry)
                                }
                            }
                        }
                        resultsFlow.value = merged
                    }
                } else {
                    var results = searchRepository.searchAll(
                        query = queryToRun,
                        filter = filterToRun,
                        tmdbApiKey = tmdbKey.ifBlank { null },
                        onPartialResults = { partial ->
                            if (myGen == searchGenRef.get() && filterFlow.value == selectedFilter) {
                                resultsFlow.value = if (filterToRun == MediaType.ALL) partial else partial.filter { it.mediaType == filterToRun }
                            }
                        }
                    )
                    if (useAiSearch && filterToRun != MediaType.ALL && selectedFilter == MediaType.ALL && results.isEmpty()) {
                        results = searchRepository.searchAll(
                            query = queryToRun,
                            filter = MediaType.ALL,
                            tmdbApiKey = tmdbKey.ifBlank { null }
                        )
                    } else if (filterToRun != MediaType.ALL) {
                        results = results.filter { it.mediaType == filterToRun }
                    }
                    if (catalogAddonsSettings.addons.any { it.enabled }) {
                        val addonHits = runCatching {
                            com.omnitrack.app.data.addons.CatalogAddonRepository.searchEnabledAddons(
                                settings = catalogAddonsSettings,
                                query = queryToRun,
                                mediaType = filterToRun
                            )
                        }.getOrDefault(emptyList())
                        if (addonHits.isNotEmpty()) {
                            val existingKeys = results.mapTo(HashSet()) {
                                "${it.mediaType.name}_${it.imdbId ?: it.tmdbId ?: it.anilistId ?: it.title.trim().lowercase()}"
                            }
                            val extra = addonHits.filter { hit ->
                                val k = "${hit.mediaType.name}_${hit.imdbId ?: hit.tmdbId ?: hit.anilistId ?: hit.title.trim().lowercase()}"
                                existingKeys.add(k)
                            }
                            results = results + extra
                        }
                    }
                    if (myGen == searchGenRef.get() && filterFlow.value == selectedFilter) {
                        resultsFlow.value = results
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (myGen == searchGenRef.get()) {
                    resultsFlow.value = emptyList()
                }
            } finally {
                if (myGen == searchGenRef.get()) {
                    isSearchingFlow.value = false
                }
            }
        } else {
            localLastDebounceQuery = null
            localLastExecutedQuery = null
            localLastExecutedFilter = null
            localLastExecutedAi = null
            localLastEffectiveQuery = null
            localLastEffectiveFilter = null
            homeViewModel?.discoverLastDebounceQuery = null
            homeViewModel?.discoverLastExecutedQuery = null
            homeViewModel?.discoverLastExecutedFilter = null
            homeViewModel?.discoverLastExecutedAi = null
            homeViewModel?.discoverLastEffectiveQuery = null
            homeViewModel?.discoverLastEffectiveFilter = null
            resultsFlow.value = emptyList()
            if (!useAiSearch) {
                bannerFlow.value = null
            }
            isSearchingFlow.value = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
    ) {
        DiscoverSearchHeaderAndFilters(
            onBack = onBack,
            searchFocusRequester = searchFocusRequester,
            discoverSettings = discoverSettings,
            hasHomeViewModel = homeViewModel != null,
            fanfictionEnabled = fanfictionEnabled,
            searchQuery = searchQuery,
            useAiSearch = useAiSearch,
            activeGeminiModel = activeGeminiModel,
            geminiKey = geminiKey,
            openRouterKey = openRouterKey,
            visibleCategories = visibleCategories.toImmutableList(),
            selectedFilter = selectedFilter,
            subFilters = subFilters,
            aiResolutionBanner = aiResolutionBanner,
            onQueryChange = { queryFlow.value = it },
            onSelectFilter = { filterFlow.value = it },
            onUpdateSubFilters = { subFilters = it },
            onToggleAiSearch = { nextAi ->
                useAiFlow.value = nextAi
                scope.launch { prefManager.updateAiSemanticSearchEnabled(nextAi) }
                if (nextAi && geminiKey.isBlank() && openRouterKey.isBlank()) {
                    bannerFlow.value = "AI Smart Mode (Local) \u2014 Add a Gemini or OpenRouter key in Settings for full AI"
                } else if (!nextAi) {
                    bannerFlow.value = null
                }
            },
            onOpenModelPicker = { showModelPickerSheet = true },
            onOpenSwipeQueue = { showSwipeQueueSheet = true },
            onOpenFanficImport = onOpenFanficImport,
            onOpenCustomizer = onOpenCustomizer,
            onSearchFocusChanged = { isSearchFieldFocused = it },
            searchFocusTrigger = searchFocusTrigger
        )

        Spacer(modifier = Modifier.height(10.dp))

        val visibleResults = remember(
            searchResults,
            selectedFilter,
            subFilters,
            fanfictionEnabled,
            fanficNsfwMode
        ) {
            val base = if (selectedFilter == MediaType.ALL) searchResults else searchResults.filter { it.mediaType == selectedFilter }
            filterDiscoverItemsBySubfilters(base, selectedFilter, fanfictionEnabled, fanficNsfwMode, subFilters)
        }

        val topSearchResultKey = remember(visibleResults) {
            visibleResults.firstOrNull()?.let { "${it.sourceProvider}_${it.mediaType.name}_${it.title}" }
        }
        var lastDiscoverScrollQueryKey by remember { mutableStateOf("") }
        LaunchedEffect(searchQuery.trim(), selectedFilter, topSearchResultKey) {
            val trimmed = searchQuery.trim()
            if (trimmed.length >= 2 && visibleResults.isNotEmpty()) {
                val queryKey = "$trimmed|${selectedFilter.name}"
                val queryChanged = queryKey != lastDiscoverScrollQueryKey
                if (queryChanged || isSearching || gridState.firstVisibleItemIndex <= 3) {
                    runCatching { gridState.scrollToItem(0) }
                }
                lastDiscoverScrollQueryKey = queryKey
            }
        }

        val detectedFanficUrl = remember(searchQuery, fanfictionEnabled) {
            val extracted = com.omnitrack.app.data.model.extractFirstFanficUrl(searchQuery) ?: return@remember null
            val site = com.omnitrack.app.data.model.FanficSite.fromUrl(extracted)
            if (site == com.omnitrack.app.data.model.FanficSite.WATTPAD || fanfictionEnabled) extracted else null
        }
        if (detectedFanficUrl != null) {
            val detectedSite = com.omnitrack.app.data.model.FanficSite.fromUrl(detectedFanficUrl)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AccentGold.copy(alpha = 0.16f))
                    .clickable { onOpenFanficImport(detectedFanficUrl, 0) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = AccentGold, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${detectedSite.displayName} link detected",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Tap to fetch metadata, chapters & track in OmniTrack",
                        color = AccentGold,
                        fontSize = 11.5.sp
                    )
                }
                Text("Import", color = AccentGold, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
            }
        }

        if (searchQuery.trim().length >= 2) {
            DiscoverSearchResultsSection(
                isSearching = isSearching,
                visibleResults = visibleResults.toImmutableList(),
                allMedia = allMedia.toImmutableList(),
                searchQuery = searchQuery,
                selectedFilter = selectedFilter,
                posterStyle = posterStyle,
                discoverSettings = discoverSettings,
                gridState = gridState,
                onItemClick = onItemClick,
                onAddMedia = onAddMedia,
                onCreateCustomEntry = onCreateCustomEntry
            )
        } else {
            DiscoverBrowseFeedSection(
                allMedia = allMedia.toImmutableList(),
                selectedFilter = selectedFilter,
                subFilters = subFilters,
                discoverSettings = discoverSettings,
                fanfictionEnabled = fanfictionEnabled,
                fanficNsfwMode = fanficNsfwMode,
                tmdbKey = tmdbKey,
                watchRegionPref = watchRegionPref,
                preferredTitleLang = preferredTitleLang,
                showHeroTitleLogos = showHeroTitleLogos,
                discoverShelves = discoverShelves.toImmutableMap(),
                visibleDiscoverAddonRails = visibleDiscoverAddonRails.toImmutableList(),
                heroClearLogos = heroClearLogos.toImmutableMap(),
                inFlightHeroLogoKeys = inFlightHeroLogoKeys.toImmutableSet(),
                resolvedEmptyHeroLogoKeys = resolvedEmptyHeroLogoKeys.toImmutableSet(),
                streamingProviders = streamingProviders.toImmutableList(),
                selectedStreamingProviderId = selectedStreamingProviderId,
                streamingServiceTitles = streamingServiceTitles.toImmutableList(),
                isLoadingStreamingTitles = isLoadingStreamingTitles,
                top10TodayItems = top10TodayItems.toImmutableList(),
                tasteMatchedSeed = tasteMatchedSeed,
                tasteMatchedItems = tasteMatchedItems.toImmutableList(),
                selectedCuratedRowKey = selectedCuratedRowKey,
                curatedRowItems = curatedRowItems.toImmutableList(),
                isLoadingCuratedRow = isLoadingCuratedRow,
                dailyCriticsPick = dailyCriticsPick,
                dailyCriticsPicksByMedia = dailyCriticsPicksByMedia.toImmutableMap(),
                gridState = gridState,
                homeViewModel = homeViewModel,
                onSelectQueryChip = { queryFlow.value = it },
                onHideShelf = { shelfId -> scope.launch { prefManager.setDiscoverShelfEnabled(shelfId, false) } },
                onSelectRegionPref = { chosen -> scope.launch { prefManager.setWatchProviderRegion(chosen) } },
                onItemClick = onItemClick,
                onAddMedia = onAddMedia,
                onOpenCustomizer = onOpenCustomizer
            )
        }

        DiscoverModalsHost(
            showModelPickerSheet = showModelPickerSheet,
            onDismissModelPicker = { showModelPickerSheet = false },
            geminiModel = geminiModel,
            customGeminiModel = customGeminiModel,
            useCustomGeminiModel = useCustomGeminiModel,
            onSelectPresetModel = { modelId ->
                scope.launch {
                    prefManager.updateUseCustomGeminiModel(false)
                    prefManager.updateGeminiModel(modelId)
                }
            },
            onSelectCustomModelMode = { scope.launch { prefManager.updateUseCustomGeminiModel(true) } },
            onCustomModelChange = { valTrim -> scope.launch { prefManager.updateCustomGeminiModel(valTrim) } },
            showSwipeQueueSheet = showSwipeQueueSheet,
            onDismissSwipeQueue = { showSwipeQueueSheet = false },
            homeViewModel = homeViewModel,
            prefManager = prefManager,
            allMedia = allMedia.toImmutableList(),
            top10TodayItems = top10TodayItems.toImmutableList(),
            tasteMatchedItems = tasteMatchedItems.toImmutableList(),
            curatedRowItems = curatedRowItems.toImmutableList(),
            streamingServiceTitles = streamingServiceTitles.toImmutableList(),
            discoverShelves = discoverShelves.toImmutableMap(),
            skippedSwipeKeys = skippedSwipeKeys.toImmutableSet(),
            onAddFromQueue = onAddFromQueue ?: onAddMedia,
            onItemClick = onItemClick
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DiscoverSearchHeaderAndFilters(
    onBack: (() -> Unit)?,
    searchFocusRequester: FocusRequester,
    discoverSettings: DiscoverCustomizationSettings,
    hasHomeViewModel: Boolean,
    fanfictionEnabled: Boolean,
    searchQuery: String,
    useAiSearch: Boolean,
    activeGeminiModel: String,
    geminiKey: String,
    openRouterKey: String,
    visibleCategories: ImmutableList<MediaType>,
    selectedFilter: MediaType,
    subFilters: DiscoverSubFilterState,
    aiResolutionBanner: String?,
    onQueryChange: (String) -> Unit,
    onSelectFilter: (MediaType) -> Unit,
    onUpdateSubFilters: (DiscoverSubFilterState) -> Unit,
    onToggleAiSearch: (Boolean) -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenSwipeQueue: () -> Unit,
    onOpenFanficImport: (String, Int) -> Unit,
    onOpenCustomizer: () -> Unit,
    onSearchFocusChanged: (Boolean) -> Unit = {},
    searchFocusTrigger: Int = 0
) {
    var searchFieldValue by remember {
        mutableStateOf(TextFieldValue(text = searchQuery, selection = TextRange(searchQuery.length)))
    }
    LaunchedEffect(searchQuery) {
        if (searchFieldValue.text != searchQuery) {
            searchFieldValue = TextFieldValue(text = searchQuery, selection = TextRange(searchQuery.length))
        }
    }
    LaunchedEffect(searchFocusTrigger) {
        if (searchFocusTrigger > 0) {
            searchFieldValue = searchFieldValue.copy(selection = TextRange(searchFieldValue.text.length))
        }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        // Editorial Header + Back button (when pushed from Details title tap) + Customize button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (onBack != null) 6.dp else 16.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (onBack != null) "Search Discover" else "Discover",
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                    color = TextPrimary,
                    letterSpacing = (-0.5).sp
                )
                Text(
                    text = if (onBack != null) "Cross-source lookup \u00B7 tap Back to return to Details" else "Live search & curated rails across all verticals",
                    fontSize = 11.5.sp,
                    color = TextSecondary
                )
            }
            if (discoverSettings.showSwipeQueueButton && hasHomeViewModel) {
                Row(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable(onClick = onOpenSwipeQueue)
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ViewCarousel,
                        contentDescription = "Swipe Discovery Queue",
                        tint = AccentGold,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Queue",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
            }
            if (fanfictionEnabled) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(AccentGold.copy(alpha = 0.14f))
                        .clickable { onOpenFanficImport("", 0) }
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Import Fanfic URL",
                        tint = AccentGold,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Import URL",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentGold
                    )
                }
            }
            IconButton(
                onClick = onOpenCustomizer,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = "Customize Discover",
                    tint = AccentGold,
                    modifier = Modifier.size(21.dp)
                )
            }
        }

        // Clean Flat Search Bar (Option A)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = if (useAiSearch) AccentGold else TextSecondary,
                modifier = Modifier.size(20.dp)
            )
            BasicTextField(
                value = searchFieldValue,
                onValueChange = { next ->
                    searchFieldValue = next
                    if (next.text != searchQuery) {
                        onQueryChange(next.text)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(searchFocusRequester)
                    .onFocusChanged { state ->
                        onSearchFocusChanged(state.isFocused)
                        if (state.isFocused && searchFieldValue.text.isNotEmpty() && searchFieldValue.selection == TextRange.Zero) {
                            searchFieldValue = searchFieldValue.copy(selection = TextRange(searchFieldValue.text.length))
                        }
                    },
                singleLine = true,
                textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
                cursorBrush = SolidColor(AccentGold),
                decorationBox = { innerTextField ->
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = if (useAiSearch && discoverSettings.showAiToggle) {
                                "Ask AI or describe (e.g. 'dark fantasy web novel')"
                            } else {
                                "Search anime, comics, web novels, games, books..."
                            },
                            color = TextSecondary.copy(alpha = 0.72f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
            )

            if (discoverSettings.showAiToggle) {
                val shortModelLabel = remember(activeGeminiModel) {
                    activeGeminiModel
                        .removePrefix("gemini-")
                        .replace("-preview", "")
                        .replace("flash-lite", "FL")
                        .replace("flash", "F")
                        .take(12)
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (useAiSearch) AccentGold.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.06f))
                        .combinedClickable(
                            onClick = { onToggleAiSearch(!useAiSearch) },
                            onLongClick = onOpenModelPicker
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "AI Mode",
                        tint = if (useAiSearch) AccentGold else TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (useAiSearch) "AI \u00B7 $shortModelLabel" else "AI",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (useAiSearch) AccentGold else TextSecondary
                    )
                    Icon(
                        imageVector = Icons.Default.ExpandMore,
                        contentDescription = "Select AI Model",
                        tint = if (useAiSearch) AccentGold else TextSecondary,
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenModelPicker)
                    )
                }
            }

            if (searchQuery.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear",
                    tint = TextSecondary,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable {
                            searchFieldValue = TextFieldValue("")
                            onQueryChange("")
                        }
                )
            }
        }

        // Option A Underline Category Tabs (respects disabledCategories)
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            lazyRowItemsIndexed(visibleCategories, key = { _, t -> "dcat_${t.name}" }) { _, type ->
                val isSelected = selectedFilter == type
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .clickable { onSelectFilter(type) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (type == MediaType.ALL) "All" else type.displayName,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) TextPrimary else TextSecondary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (isSelected) AccentGold else Color.Transparent)
                    )
                }
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

        // Optional Sub-Filter Bars (respects showSubFilters)
        if (discoverSettings.showSubFilters) {
            if (selectedFilter == MediaType.MANGA) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("ALL" to "All", "MANGA" to "Manga", "MANHWA" to "Manhwa", "MANHUA" to "Manhua").forEach { (key, label) ->
                        val isSubSelected = subFilters.manga == key
                        Column(
                            modifier = Modifier
                                .width(IntrinsicSize.Max)
                                .clickable { onUpdateSubFilters(subFilters.copy(manga = key)) },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (isSubSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSubSelected) AccentGold else TextSecondary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.5.dp)
                                    .background(if (isSubSelected) AccentGold else Color.Transparent)
                            )
                        }
                    }
                }
            }

            if (selectedFilter == MediaType.NOVEL) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("ALL" to "All", "LIGHT_NOVEL" to "Light Novel", "WEB_NOVEL" to "Web Novel").forEach { (key, label) ->
                        val isSubSelected = subFilters.novel == key
                        Column(
                            modifier = Modifier
                                .width(IntrinsicSize.Max)
                                .clickable { onUpdateSubFilters(subFilters.copy(novel = key)) },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (isSubSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSubSelected) AccentGold else TextSecondary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.5.dp)
                                    .background(if (isSubSelected) AccentGold else Color.Transparent)
                            )
                        }
                    }
                }
            }

            if (selectedFilter == MediaType.VISUAL_NOVEL) {
                com.omnitrack.app.ui.screens.home.VnUnderlineFilterBar(
                    selectedOrigin = subFilters.vnOrigin,
                    selectedLength = subFilters.vnLength,
                    onOriginSelected = { onUpdateSubFilters(subFilters.copy(vnOrigin = it)) },
                    onLengthSelected = { onUpdateSubFilters(subFilters.copy(vnLength = it)) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            if (selectedFilter == MediaType.GAME) {
                com.omnitrack.app.ui.screens.home.GameUnderlineFilterBar(
                    selectedPlatform = subFilters.gamePlatform,
                    selectedCompletion = null,
                    onPlatformSelected = { onUpdateSubFilters(subFilters.copy(gamePlatform = it)) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            if (selectedFilter == MediaType.BOOK) {
                com.omnitrack.app.ui.screens.home.BookUnderlineFilterBar(
                    selectedFormat = subFilters.bookFormat,
                    selectedCategory = subFilters.bookCategory,
                    onFormatSelected = { onUpdateSubFilters(subFilters.copy(bookFormat = it)) },
                    onCategorySelected = { onUpdateSubFilters(subFilters.copy(bookCategory = it)) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            if (selectedFilter == MediaType.COMIC) {
                com.omnitrack.app.ui.screens.home.ComicUnderlineFilterBar(
                    selectedPublisher = subFilters.comicPublisher,
                    selectedFormat = subFilters.comicFormat,
                    onPublisherSelected = { onUpdateSubFilters(subFilters.copy(comicPublisher = it)) },
                    onFormatSelected = { onUpdateSubFilters(subFilters.copy(comicFormat = it)) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            if (selectedFilter == MediaType.FANFICTION) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(AccentGold.copy(alpha = 0.18f))
                            .clickable { onOpenFanficImport("", 0) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = AccentGold, modifier = Modifier.size(13.dp))
                        Text("Import URL / Sites", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AccentGold)
                    }
                    listOf("ALL" to "Any Rating", "G" to "G", "T" to "T", "M" to "M", "E" to "E").forEach { (k, lbl) ->
                        val sel = subFilters.fanficRating == k
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (sel) AccentGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                                .clickable { onUpdateSubFilters(subFilters.copy(fanficRating = k)) }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(lbl, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) AccentGold else TextSecondary)
                        }
                    }
                    listOf("ALL" to "Any Status", "COMPLETE" to "Complete", "ONGOING" to "Ongoing").forEach { (k, lbl) ->
                        val sel = subFilters.fanficStatus == k
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (sel) AccentGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                                .clickable { onUpdateSubFilters(subFilters.copy(fanficStatus = k)) }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(lbl, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) AccentGold else TextSecondary)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (subFilters.fanficCrossoverOnly) AccentGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                            .clickable { onUpdateSubFilters(subFilters.copy(fanficCrossoverOnly = !subFilters.fanficCrossoverOnly)) }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text("Crossovers", fontSize = 11.sp, fontWeight = if (subFilters.fanficCrossoverOnly) FontWeight.Bold else FontWeight.Medium, color = if (subFilters.fanficCrossoverOnly) AccentGold else TextSecondary)
                    }
                }
            }
        }

        // AI Resolution / Error Banner
        if (aiResolutionBanner != null && discoverSettings.showAiToggle) {
            val isErrorBanner = aiResolutionBanner.startsWith("ERR::")
            val displayBanner = if (isErrorBanner) aiResolutionBanner.removePrefix("ERR::") else aiResolutionBanner
            val bannerBg = if (isErrorBanner) Color(0xFFEF4444).copy(alpha = 0.12f) else AccentGold.copy(alpha = 0.12f)
            val bannerFg = if (isErrorBanner) Color(0xFFFCA5A5) else AccentGold
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(bannerBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = bannerFg,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = displayBanner,
                    fontSize = 11.5.sp,
                    color = bannerFg,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DiscoverSearchResultsSection(
    isSearching: Boolean,
    visibleResults: ImmutableList<SearchResultItem>,
    allMedia: ImmutableList<MediaCardSummary>,
    searchQuery: String,
    selectedFilter: MediaType,
    posterStyle: PosterCardStyle,
    discoverSettings: DiscoverCustomizationSettings,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    onItemClick: (Long) -> Unit,
    onAddMedia: (SearchResultItem) -> Unit,
    onCreateCustomEntry: (String, MediaType) -> Unit
) {
    when {
        isSearching && visibleResults.isEmpty() -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp)
            }
        }
        visibleResults.isNotEmpty() -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Results (${visibleResults.size})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary
                )
                if (isSearching) {
                    CircularProgressIndicator(
                        color = AccentGold,
                        strokeWidth = 1.8.dp,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isPhone = maxWidth < 600.dp
                val discoverColumns = if (posterStyle.isLandscape) {
                    if (isPhone) GridCells.Fixed(1) else GridCells.Adaptive(minSize = 340.dp)
                } else {
                    GridCells.Adaptive(minSize = posterStyle.widthDp.dp)
                }
                LazyVerticalGrid(
                    state = gridState,
                    columns = discoverColumns,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 110.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        visibleResults,
                        key = {
                            "${it.sourceProvider}_${it.mediaType}_${it.platform ?: ""}_${it.title}_${it.anilistId ?: it.bangumiId ?: it.malId ?: it.tmdbId ?: it.igdbId ?: it.steamAppId ?: it.vndbId ?: it.openLibraryId ?: it.hardcoverId ?: it.comicVineId ?: it.metronId ?: 0L}"
                        },
                        contentType = { "discover_grid_card" }
                    ) { item ->
                        val itemNovelSub = if (item.mediaType == MediaType.NOVEL) {
                            com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                                item.platform, item.originCountry, item.anilistId, item.malId, item.totalProgress, item.title
                            )
                        } else null

                        val existingInLibrary = allMedia.firstOrNull { summary ->
                            if (summary.mediaType != item.mediaType) return@firstOrNull false
                            val matchesIdOrTitle = when {
                                item.fanficWorkId != null && summary.fanficWorkId == item.fanficWorkId -> true
                                item.fanficSourceUrl != null && summary.fanficSourceUrl.equals(item.fanficSourceUrl, ignoreCase = true) -> true
                                item.anilistId != null && summary.anilistId == item.anilistId -> true
                                item.malId != null && summary.malId == item.malId -> true
                                item.tmdbId != null && summary.tmdbId == item.tmdbId -> true
                                item.vndbId != null && summary.vndbId.equals(item.vndbId, ignoreCase = true) -> true
                                item.steamAppId != null && summary.steamAppId == item.steamAppId -> true
                                item.comicVineId != null && summary.comicVineId == item.comicVineId -> true
                                item.metronId != null && summary.metronId == item.metronId -> true
                                item.openLibraryId != null && summary.openLibraryId == item.openLibraryId -> true
                                summary.title.equals(item.title, ignoreCase = true) -> true
                                item.nativeTitle != null && summary.nativeTitle.equals(item.nativeTitle, ignoreCase = true) -> true
                                else -> false
                            }
                            if (!matchesIdOrTitle) return@firstOrNull false
                            if (itemNovelSub == null) return@firstOrNull true
                            com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                                summary.platform, summary.originCountry, summary.anilistId, summary.malId, summary.totalProgress, summary.title
                            ) == itemNovelSub
                        }

                        val summary = existingInLibrary ?: MediaCardSummary(
                            id = 0L,
                            title = item.title,
                            nativeTitle = item.nativeTitle,
                            coverUrl = item.coverUrl,
                            bannerUrl = item.bannerUrl?.takeUnless { ArtworkModelResolver.isAutoScreenshotUrl(it) },
                            mediaType = item.mediaType,
                            status = TrackingStatus.PLAN_TO_TRACK,
                            currentProgress = 0.0,
                            totalProgress = item.totalProgress?.toDouble(),
                            userRating = null,
                            communityScore = item.communityScore,
                            customCoverPath = null,
                            customBannerPath = null,
                            artworkRole = "DEFAULT",
                            imdbId = item.imdbId,
                            tmdbId = item.tmdbId,
                            anilistId = item.anilistId,
                            malId = item.malId,
                            originCountry = item.originCountry,
                            platform = item.platform,
                            runtimeMinutes = item.runtimeMinutes,
                            steamAppId = item.steamAppId,
                            vndbId = item.vndbId,
                            hardcoverId = item.hardcoverId,
                            bangumiId = item.bangumiId,
                            igdbId = item.igdbId,
                            openLibraryId = item.openLibraryId,
                            bookAuthor = item.bookAuthor,
                            bookFormat = item.bookFormat,
                            comicVineId = item.comicVineId,
                            metronId = item.metronId,
                            comicPublisher = item.comicPublisher,
                            comicFormat = item.comicFormat,
                            fanficSourceSite = item.fanficSourceSite,
                            fanficSourceUrl = item.fanficSourceUrl,
                            fanficWorkId = item.fanficWorkId,
                            fanficPrimaryFandom = item.fanficPrimaryFandom,
                            fanficWordCount = item.fanficWordCount,
                            fanficRating = item.fanficRating,
                            fanficWorkStatus = item.fanficWorkStatus,
                            fanficIsCrossover = item.fanficIsCrossover,
                            fanficTagsSearch = item.fanficTagsSearch,
                            lastUpdated = System.currentTimeMillis()
                        )

                        val cardBadgeText = when {
                            existingInLibrary != null -> "IN LIBRARY"
                            itemNovelSub != null -> {
                                val tag = if (itemNovelSub == "LIGHT_NOVEL") "LN" else "WN"
                                "$tag \u00B7 ${item.sourceProvider}"
                            }
                            else -> item.sourceProvider
                        }

                        MediaCard(
                            item = summary,
                            cornerRadiusDp = posterStyle.cornerRadiusDp,
                            isLandscape = posterStyle.isLandscape,
                            hideLabels = posterStyle.hideLabels,
                            cardDepthEnabled = posterStyle.cardDepthEnabled && posterStyle.cardDepthPostersEnabled,
                            cardDepthEdgeStrength = posterStyle.cardDepthEdgeStrength.toFloat(),
                            cardDepthSheenStrength = posterStyle.cardDepthSheenStrength.toFloat(),
                            cardDepthEdgeCoverage = posterStyle.cardDepthEdgeCoverage.toFloat(),
                            badgeText = cardBadgeText,
                            badgeColor = AccentGold,
                            isDiscoverCard = true,
                            showLandscapeClearlogo = posterStyle.alwaysShowLandscapeClearlogo,
                            onCardClick = {
                                if (existingInLibrary != null) {
                                    onItemClick(existingInLibrary.id)
                                } else {
                                    EphemeralPreviewHolder.previewItem = item.toMediaItemEntity()
                                    onItemClick(-1L)
                                }
                            },
                            onQuickProgress = {
                                if (existingInLibrary != null) {
                                    onItemClick(existingInLibrary.id)
                                } else {
                                    onAddMedia(item)
                                }
                            }
                        )
                    }
                    if (discoverSettings.showCustomEntryCard) {
                        item(
                            key = "discover_custom_entry_footer",
                            span = { GridItemSpan(maxLineSpan) }
                        ) {
                            DiscoverCustomEntryCard(
                                query = searchQuery.trim(),
                                suggestedType = if (selectedFilter == MediaType.ALL) MediaType.NOVEL else selectedFilter,
                                onClick = {
                                    onCreateCustomEntry(
                                        searchQuery.trim(),
                                        if (selectedFilter == MediaType.ALL) MediaType.NOVEL else selectedFilter
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
        else -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "No media found matching \"${searchQuery.trim()}\"",
                        fontSize = 13.5.sp,
                        color = TextPrimary
                    )
                    if (discoverSettings.showCustomEntryCard) {
                        DiscoverCustomEntryCard(
                            query = searchQuery.trim(),
                            suggestedType = if (selectedFilter == MediaType.ALL) MediaType.NOVEL else selectedFilter,
                            onClick = {
                                onCreateCustomEntry(
                                    searchQuery.trim(),
                                    if (selectedFilter == MediaType.ALL) MediaType.NOVEL else selectedFilter
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverBrowseFeedSection(
    allMedia: ImmutableList<MediaCardSummary>,
    selectedFilter: MediaType,
    subFilters: DiscoverSubFilterState,
    discoverSettings: DiscoverCustomizationSettings,
    fanfictionEnabled: Boolean,
    fanficNsfwMode: com.omnitrack.app.data.model.VnNsfwFilterMode,
    tmdbKey: String,
    watchRegionPref: String,
    preferredTitleLang: PreferredTitleLanguage,
    showHeroTitleLogos: Boolean,
    discoverShelves: ImmutableMap<String, DiscoverShelfState>,
    visibleDiscoverAddonRails: ImmutableList<com.omnitrack.app.data.addons.AddonCatalogRail>,
    heroClearLogos: ImmutableMap<String, String>,
    inFlightHeroLogoKeys: ImmutableSet<String>,
    resolvedEmptyHeroLogoKeys: ImmutableSet<String>,
    streamingProviders: ImmutableList<com.omnitrack.app.data.search.StreamingProviderChip>,
    selectedStreamingProviderId: Int?,
    streamingServiceTitles: ImmutableList<SearchResultItem>,
    isLoadingStreamingTitles: Boolean,
    top10TodayItems: ImmutableList<SearchResultItem>,
    tasteMatchedSeed: MediaCardSummary?,
    tasteMatchedItems: ImmutableList<SearchResultItem>,
    selectedCuratedRowKey: String,
    curatedRowItems: ImmutableList<SearchResultItem>,
    isLoadingCuratedRow: Boolean,
    dailyCriticsPick: SearchResultItem?,
    dailyCriticsPicksByMedia: ImmutableMap<MediaType, SearchResultItem>,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    homeViewModel: HomeViewModel?,
    onSelectQueryChip: (String) -> Unit,
    onHideShelf: (String) -> Unit,
    onSelectRegionPref: (String) -> Unit,
    onItemClick: (Long) -> Unit,
    onAddMedia: (SearchResultItem) -> Unit,
    onOpenCustomizer: () -> Unit
) {
    val browseListState = homeViewModel?.discoverBrowseListState ?: rememberLazyListState()
    var localLastResetKey by rememberSaveable { mutableStateOf("${selectedFilter.name}|${discoverSettings.layoutStyle.name}") }
    LaunchedEffect(selectedFilter, discoverSettings.layoutStyle) {
        if (homeViewModel != null) {
            val prevFilter = homeViewModel.discoverLastResetFilter
            val prevLayout = homeViewModel.discoverLastResetLayout
            homeViewModel.discoverLastResetFilter = selectedFilter
            homeViewModel.discoverLastResetLayout = discoverSettings.layoutStyle
            if ((prevFilter != null && prevFilter != selectedFilter) ||
                (prevLayout != null && prevLayout != discoverSettings.layoutStyle)
            ) {
                browseListState.scrollToItem(0)
                gridState.scrollToItem(0)
            }
        } else {
            val nextKey = "${selectedFilter.name}|${discoverSettings.layoutStyle.name}"
            if (localLastResetKey != nextKey) {
                localLastResetKey = nextKey
                browseListState.scrollToItem(0)
                gridState.scrollToItem(0)
            }
        }
    }

    val activeDefs: List<DiscoverShelfDef> = remember(
        selectedFilter,
        discoverSettings.disabledCategories,
        discoverSettings.disabledShelves,
        discoverSettings.shelfOrders,
        subFilters.manga,
        subFilters.novel
    ) {
        val filtered = DiscoverShelfCatalog.shelvesForCategory(selectedFilter).filter { def ->
            if (def.id in discoverSettings.disabledShelves) return@filter false
            if (selectedFilter == MediaType.ALL) {
                val mappedCat = when (def.id) {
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
                if (mappedCat == MediaType.FANFICTION && !fanfictionEnabled) {
                    return@filter false
                }
                if (mappedCat != null && mappedCat.name in discoverSettings.disabledCategories) {
                    return@filter false
                }
            }
            if (selectedFilter == MediaType.MANGA && subFilters.manga == "MANHWA" && def.id == "MANGA:top_rated") {
                return@filter false
            }
            if (selectedFilter == MediaType.NOVEL) {
                when (subFilters.novel) {
                    "WEB_NOVEL" -> if (def.id !in setOf("NOVEL:top_webnovels", "NOVEL:progression_webnovels", "NOVEL:wattpad_webnovels")) return@filter false
                    "LIGHT_NOVEL" -> if (def.id !in setOf("NOVEL:trending_ln", "NOVEL:top_rated_ln")) return@filter false
                }
            }
            true
        }
        val savedOrder = discoverSettings.shelfOrders[selectedFilter.name].orEmpty()
        if (savedOrder.isEmpty()) {
            filtered
        } else {
            val orderIndex = savedOrder.withIndex().associate { (idx, id) -> id to idx }
            filtered.withIndex()
                .sortedWith(compareBy<IndexedValue<DiscoverShelfDef>> { orderIndex[it.value.id] ?: Int.MAX_VALUE }.thenBy { it.index })
                .map { it.value }
        }
    }

    val orderedDiscoverShelves = remember(activeDefs, visibleDiscoverAddonRails, discoverSettings.shelfOrders, selectedFilter) {
        val combined: List<DiscoverOrderedShelf> =
            activeDefs.map { DiscoverOrderedShelf.Native(it) } +
                visibleDiscoverAddonRails.map { DiscoverOrderedShelf.Addon(it) }
        val savedOrder = discoverSettings.shelfOrders[selectedFilter.name].orEmpty()
        if (savedOrder.isEmpty()) combined
        else {
            val rank = savedOrder.withIndex().associate { (i, id) -> id to i }
            combined.withIndex()
                .sortedWith(compareBy<IndexedValue<DiscoverOrderedShelf>> { rank[it.value.shelfId] ?: Int.MAX_VALUE }.thenBy { it.index })
                .map { it.value }
        }
    }

    val heroPool = remember(activeDefs, discoverShelves, allMedia) {
        val raw = activeDefs.flatMap { def ->
            discoverShelves[def.id]?.items?.take(4).orEmpty()
        }.distinctBy { "${it.mediaType}_${it.title.lowercase()}" }
        val withBanner = raw.filter { item ->
            findLibraryMatch(allMedia, item)?.let { ArtworkModelResolver.preferredBanner(it) != null }
                ?: (!item.bannerUrl.isNullOrBlank() &&
                    item.bannerUrl != item.coverUrl &&
                    !ArtworkModelResolver.isAutoScreenshotUrl(item.bannerUrl))
        }
        val withoutBanner = raw.filterNot { item -> item in withBanner }
        (withBanner + withoutBanner).take(6)
    }
    val isAnyActiveShelfLoading = remember(activeDefs, discoverShelves) {
        activeDefs.any { discoverShelves[it.id] == null || discoverShelves[it.id]?.isLoading == true }
    }
    val filterCacheKey = "${selectedFilter.name}_${subFilters.manga}_${subFilters.novel}"
    var settledHeroPool by remember(filterCacheKey) { mutableStateOf(heroPool) }
    LaunchedEffect(heroPool, filterCacheKey) {
        if (heroPool.isNotEmpty()) {
            settledHeroPool = heroPool
        }
    }
    val displayHeroPool = heroPool.ifEmpty { settledHeroPool }
    LaunchedEffect(displayHeroPool, showHeroTitleLogos) {
        if (showHeroTitleLogos && displayHeroPool.isNotEmpty() && homeViewModel != null) {
            val pairs = displayHeroPool.map { item ->
                "T_${item.mediaType.name}_${item.title.lowercase()}" to item.toMediaItemEntity()
            }
            homeViewModel.resolveHeroClearLogos(pairs)
        }
    }
    LaunchedEffect(selectedFilter, displayHeroPool.isNotEmpty()) {
        if (displayHeroPool.isNotEmpty() && browseListState.firstVisibleItemIndex <= 1) {
            browseListState.scrollToItem(0)
        }
    }

    val categorySpotlight = remember(
        allMedia,
        selectedFilter,
        subFilters.manga,
        subFilters.novel,
        subFilters.vnOrigin,
        subFilters.vnLength
    ) {
        val byType = if (selectedFilter == MediaType.ALL) {
            allMedia
        } else {
            allMedia.filter { it.mediaType == selectedFilter }
        }
        when {
            selectedFilter == MediaType.MANGA && subFilters.manga != "ALL" -> byType.filter {
                com.omnitrack.app.ui.screens.home.inferMangaSubtype(it.originCountry, it.nativeTitle) == subFilters.manga
            }
            selectedFilter == MediaType.NOVEL && subFilters.novel != "ALL" -> byType.filter {
                com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                    it.platform, it.originCountry, it.anilistId, it.malId, it.totalProgress, it.title, it.fanficSourceSite
                ) == subFilters.novel
            }
            selectedFilter == MediaType.VISUAL_NOVEL -> byType.filter {
                (subFilters.vnOrigin == "ALL" || com.omnitrack.app.data.model.inferVnOriginGroup(it.originCountry, it.nativeTitle) == subFilters.vnOrigin) &&
                    (subFilters.vnLength == "ALL" || com.omnitrack.app.data.model.inferVnLengthGroup(it.runtimeMinutes) == subFilters.vnLength)
            }
            else -> byType
        }.take(16)
    }

    val quickChips = when (selectedFilter) {
        MediaType.ANIME -> listOf("Frieren", "Dandadan", "Bleach", "Solo Leveling", "Steins;Gate")
        MediaType.MANGA -> listOf("Berserk", "Vagabond", "One Piece", "Omniscient Reader", "Kagurabachi")
        MediaType.COMIC -> listOf("Batman", "Invincible", "Saga", "Ultimate Spider-Man", "Hellboy")
        MediaType.NOVEL -> listOf("The Hundred Reigns", "Shadow Slave", "Lord of the Mysteries", "The Perfect Run", "Mother of Learning", "86")
        MediaType.BOOK -> listOf("Dune", "The Iliad", "Meditations", "Project Hail Mary", "The Hobbit")
        MediaType.SHOW -> listOf("Severance", "Andor", "Breaking Bad", "Arcane", "Shogun")
        MediaType.MOVIE -> listOf("Dune", "Oppenheimer", "Interstellar", "Spider-Verse", "Parasite")
        MediaType.GAME -> listOf("Elden Ring", "Baldur's Gate 3", "Hades II", "Hollow Knight", "Disco Elysium")
        MediaType.VISUAL_NOVEL -> listOf("Steins;Gate", "Clannad", "The House in Fata Morgana", "Umineko", "Muv-Luv")
        MediaType.FANFICTION -> listOf("Worm", "Harry Potter", "Naruto", "My Hero Academia", "One Piece", "Crossover")
        else -> listOf("The Hundred Reigns", "Audiobook", "Invincible", "Dune", "Frieren", "Elden Ring")
    }

    LazyColumn(
        state = browseListState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 114.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        if (tmdbKey.isBlank() && (selectedFilter == MediaType.MOVIE || selectedFilter == MediaType.SHOW)) {
            item(key = "discover_tmdb_byok_prompt") {
                DiscoverTmdbByokPromptRow(selectedFilter = selectedFilter)
            }
        }
        if (discoverSettings.showSpotlightBanner &&
            discoverSettings.layoutStyle != DiscoverLayoutStyle.MINIMAL_RAILS &&
            (displayHeroPool.isNotEmpty() || isAnyActiveShelfLoading)
        ) {
            item(key = "discover_top_showcase") {
                DiscoverTopShowcaseItem(
                    displayHeroPool = displayHeroPool,
                    allMedia = allMedia,
                    discoverSettings = discoverSettings,
                    filterCacheKey = filterCacheKey,
                    heroClearLogos = heroClearLogos,
                    inFlightHeroLogoKeys = inFlightHeroLogoKeys,
                    resolvedEmptyHeroLogoKeys = resolvedEmptyHeroLogoKeys,
                    hasHeroLogoResolver = homeViewModel != null,
                    showHeroTitleLogos = showHeroTitleLogos,
                    preferredTitleLang = preferredTitleLang,
                    onItemClick = onItemClick
                )
            }
        }

        if (discoverSettings.showQuickSearchChips) {
            item(key = "discover_quick_chips") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    lazyRowItemsIndexed(quickChips, key = { idx, ch -> "qchip_${idx}_$ch" }) { _, chip ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .clickable { onSelectQueryChip(chip) }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = chip,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }
        }

        val activeCriticsPick = dailyCriticsPicksByMedia[selectedFilter]
            ?: if (selectedFilter == MediaType.ALL) dailyCriticsPick else null
        if (discoverSettings.showDailyCriticsPick && activeCriticsPick != null) {
            item(key = "discover_daily_critics_pick_${selectedFilter.name}") {
                val libMatch = findLibraryMatch(allMedia, activeCriticsPick)
                DailyCriticsPickCard(
                    item = activeCriticsPick,
                    libraryMatch = libMatch,
                    mediumLabel = if (selectedFilter == MediaType.ALL) null else selectedFilter.displayName,
                    onOpenDetails = {
                        if (libMatch != null) {
                            onItemClick(libMatch.id)
                        } else {
                            EphemeralPreviewHolder.previewItem = activeCriticsPick.toMediaItemEntity()
                            onItemClick(-1L)
                        }
                    },
                    onAddToLibrary = { onAddMedia(activeCriticsPick) }
                )
            }
        }

        val showStreamingBar = discoverSettings.showStreamingServices &&
            (selectedFilter == MediaType.ALL || selectedFilter == MediaType.MOVIE || selectedFilter == MediaType.SHOW || selectedFilter == MediaType.ANIME)
        if (showStreamingBar && (streamingProviders.isNotEmpty() || streamingServiceTitles.isNotEmpty())) {
            item(key = "discover_streaming_services") {
                StreamingServiceDiscoverSection(
                    providers = streamingProviders,
                    selectedProviderId = selectedStreamingProviderId,
                    regionPref = watchRegionPref,
                    titles = streamingServiceTitles,
                    isLoadingTitles = isLoadingStreamingTitles,
                    allMedia = allMedia,
                    onSelectProvider = { provId ->
                        homeViewModel?.selectStreamingProvider(provId, watchRegionPref, selectedFilter, tmdbKey)
                    },
                    onSelectRegionPref = onSelectRegionPref,
                    onItemClick = onItemClick
                )
            }
        }

        if (discoverSettings.showTop10Today && top10TodayItems.isNotEmpty()) {
            item(key = "discover_top_10_today") {
                Top10TodayDiscoverSection(
                    items = top10TodayItems,
                    allMedia = allMedia,
                    onItemClick = onItemClick
                )
            }
        }

        if (discoverSettings.showTasteMatched && tasteMatchedSeed != null && tasteMatchedItems.isNotEmpty()) {
            item(key = "discover_taste_matched") {
                TasteMatchedDiscoverSection(
                    seed = tasteMatchedSeed,
                    items = tasteMatchedItems,
                    allMedia = allMedia,
                    onItemClick = onItemClick
                )
            }
        }

        val showCurated = discoverSettings.showCuratedRows &&
            (selectedFilter == MediaType.ALL || selectedFilter == MediaType.MOVIE || selectedFilter == MediaType.SHOW)
        if (showCurated) {
            item(key = "discover_curated_filter_rows") {
                CuratedFilterDiscoverSection(
                    selectedRowKey = selectedCuratedRowKey,
                    items = curatedRowItems,
                    isLoading = isLoadingCuratedRow,
                    allMedia = allMedia,
                    onSelectRow = { rowKey -> homeViewModel?.selectCuratedRow(rowKey, tmdbKey) },
                    onItemClick = onItemClick
                )
            }
        }

        if (orderedDiscoverShelves.isEmpty()) {
            item(key = "discover_all_disabled") {
                DiscoverAllShelvesDisabledEmptyState(onOpenCustomizer = onOpenCustomizer)
            }
        }

        orderedDiscoverShelves.forEach { orderedEntry ->
            when (orderedEntry) {
                is DiscoverOrderedShelf.Native -> {
                    val def = orderedEntry.def
                    val state = discoverShelves[def.id]
                    val rawItems = state?.items.orEmpty()
                    val filteredItems = filterDiscoverItemsBySubfilters(
                        rawItems,
                        if (def.category == MediaType.ALL) selectedFilter else def.category,
                        fanfictionEnabled,
                        fanficNsfwMode,
                        subFilters
                    )
                    val isAudiobooks = def.id == "BOOK:audiobooks"

                    if (state == null || (state.isLoading && rawItems.isEmpty())) {
                        item(key = "skel_${def.id}") {
                            DiscoverShelfSkeletonRow(
                                title = def.title,
                                isSquare = isAudiobooks,
                                onHideShelf = { onHideShelf(def.id) }
                            )
                        }
                    } else if (filteredItems.isNotEmpty()) {
                        item(key = "shelf_${def.id}") {
                            DiscoverNativeShelfRow(
                                def = def,
                                filteredItems = filteredItems.toImmutableList(),
                                state = state,
                                isAudiobooks = isAudiobooks,
                                allMedia = allMedia,
                                onLoadMore = { homeViewModel?.loadMoreDiscoverShelf(def.id, tmdbKey) },
                                onHideShelf = { onHideShelf(def.id) },
                                onItemClick = onItemClick
                            )
                        }
                    }
                }
                is DiscoverOrderedShelf.Addon -> {
                    val rail = orderedEntry.rail
                    item(key = "discover_${rail.railId}") {
                        DiscoverAddonShelfRow(
                            rail = rail,
                            allMedia = allMedia,
                            onHideShelf = { onHideShelf(rail.railId) },
                            onItemClick = onItemClick
                        )
                    }
                }
            }
        }

        if (discoverSettings.showInYourLibraryShelf && categorySpotlight.isNotEmpty()) {
            item(key = "discover_lib_spotlight") {
                DiscoverLibrarySpotlightSection(
                    selectedFilter = selectedFilter,
                    categorySpotlight = categorySpotlight.toImmutableList(),
                    onItemClick = onItemClick
                )
            }
        }
    }
}

@Composable
private fun DiscoverTmdbByokPromptRow(selectedFilter: MediaType) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(DarkSurfaceElevated)
            .border(1.dp, AccentGold.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Default.AutoAwesome,
            contentDescription = null,
            tint = AccentGold,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "TMDb API Key Needed",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = "Add your free personal TMDb API key in Settings → API Keys & Integrations to load ${selectedFilter.displayName} shelves and metadata.",
                fontSize = 11.5.sp,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun DiscoverTopShowcaseItem(
    displayHeroPool: List<SearchResultItem>,
    allMedia: ImmutableList<MediaCardSummary>,
    discoverSettings: DiscoverCustomizationSettings,
    filterCacheKey: String,
    heroClearLogos: ImmutableMap<String, String>,
    inFlightHeroLogoKeys: ImmutableSet<String>,
    resolvedEmptyHeroLogoKeys: ImmutableSet<String>,
    hasHeroLogoResolver: Boolean,
    showHeroTitleLogos: Boolean,
    preferredTitleLang: PreferredTitleLanguage,
    onItemClick: (Long) -> Unit
) {
    var lastNonEmptyHeroPool by remember { mutableStateOf(displayHeroPool) }
    if (displayHeroPool.isNotEmpty()) {
        lastNonEmptyHeroPool = displayHeroPool
    }
    val showcaseKey = Triple(displayHeroPool.isEmpty(), discoverSettings.layoutStyle, filterCacheKey)
    Crossfade(
        targetState = showcaseKey,
        animationSpec = tween(durationMillis = 300),
        label = "discoverShowcaseCrossfade"
    ) { (isEmptyPool, activeLayoutStyle, _) ->
        val pool = if (displayHeroPool.isNotEmpty()) displayHeroPool else lastNonEmptyHeroPool
        if (isEmptyPool || pool.isEmpty()) {
            DiscoverHeroSkeletonBanner()
        } else {
            when (activeLayoutStyle) {
                DiscoverLayoutStyle.EDITORIAL_SPOTLIGHT -> {
                    val lead = pool.firstOrNull() ?: return@Crossfade
                    val match = findLibraryMatch(allMedia, lead)
                    val logoKey = "T_${lead.mediaType.name}_${lead.title.lowercase()}"
                    val leadLogoUrl = if (!showHeroTitleLogos) null else (
                        heroClearLogos[logoKey]
                            ?: match?.clearartUrl?.takeIf {
                                it.isNotBlank() && (!it.contains("thetvdb.com") || preferredTitleLang == PreferredTitleLanguage.NATIVE)
                            }
                    )
                    val leadEligible = (lead.mediaType == MediaType.MOVIE || lead.mediaType == MediaType.SHOW || lead.mediaType == MediaType.ANIME) &&
                        ((lead.tmdbId ?: 0L) > 0L || (lead.anilistId ?: 0L) > 0L)
                    val isResolvingLeadLogo = showHeroTitleLogos && leadLogoUrl.isNullOrBlank() && hasHeroLogoResolver &&
                        (logoKey in inFlightHeroLogoKeys || (leadEligible && logoKey !in resolvedEmptyHeroLogoKeys))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        DiscoverSpotlightBanner(
                            item = lead,
                            libraryMatch = match,
                            heroClearLogoUrl = leadLogoUrl,
                            showHeroTitleLogos = showHeroTitleLogos,
                            isResolvingLogo = isResolvingLeadLogo,
                            dimBanner = discoverSettings.dimHeroBanner,
                            bannerBlurDp = discoverSettings.resolveBannerBlurDp(lead.mediaType),
                            onDetails = {
                                if (match != null) {
                                    onItemClick(match.id)
                                } else {
                                    EphemeralPreviewHolder.previewItem = lead.toMediaItemEntity()
                                    onItemClick(-1L)
                                }
                            }
                        )
                    }
                }
                DiscoverLayoutStyle.HERO_CAROUSEL -> {
                    DiscoverHeroCarousel(
                        items = pool,
                        allMedia = allMedia,
                        heroClearLogos = heroClearLogos,
                        inFlightHeroLogoKeys = inFlightHeroLogoKeys,
                        resolvedEmptyHeroLogoKeys = resolvedEmptyHeroLogoKeys,
                        hasHeroLogoResolver = hasHeroLogoResolver,
                        showHeroTitleLogos = showHeroTitleLogos,
                        preferredTitleLang = preferredTitleLang,
                        categoryKey = filterCacheKey,
                        dimBanner = discoverSettings.dimHeroBanner,
                        resolveBlurDp = { type -> discoverSettings.resolveBannerBlurDp(type) },
                        onItemClick = onItemClick
                    )
                }
                DiscoverLayoutStyle.MINIMAL_RAILS -> Unit
            }
        }
    }
}

@Composable
private fun DiscoverAllShelvesDisabledEmptyState(onOpenCustomizer: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "All shelves are hidden in this category.",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
        Text(
            text = "Customize Discover",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = AccentGold,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(AccentGold.copy(alpha = 0.14f))
                .clickable(onClick = onOpenCustomizer)
                .padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun DiscoverNativeShelfRow(
    def: DiscoverShelfDef,
    filteredItems: ImmutableList<SearchResultItem>,
    state: DiscoverShelfState,
    isAudiobooks: Boolean,
    allMedia: ImmutableList<MediaCardSummary>,
    onLoadMore: () -> Unit,
    onHideShelf: () -> Unit,
    onItemClick: (Long) -> Unit
) {
    val rowState = rememberLazyListState()
    LaunchedEffect(rowState, filteredItems.size, state.hasMore, state.isLoading) {
        snapshotFlow {
            rowState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        }.collect { lastIdx ->
            if (state.hasMore && !state.isLoading && lastIdx >= (filteredItems.lastIndex - 3).coerceAtLeast(0)) {
                onLoadMore()
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = def.title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Default.VisibilityOff,
                contentDescription = "Hide Shelf",
                tint = TextSecondary.copy(alpha = 0.55f),
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onHideShelf)
            )
        }

        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            lazyRowItemsIndexed(
                items = filteredItems,
                key = { idx, item ->
                    "${def.id}_${idx}_${item.mediaType}_${item.sourceProvider}_${item.anilistId ?: item.vndbId ?: item.tmdbId ?: item.steamAppId ?: item.openLibraryId ?: item.comicVineId ?: item.metronId ?: item.title}"
                }
            ) { _, item ->
                val inLib = findLibraryMatch(allMedia, item)
                val inLibUserRating = inLib?.userRating?.takeIf { it > 0f }
                NuvioRailPosterCard(
                    title = item.title,
                    coverUrl = inLib?.let { ArtworkModelResolver.preferredCover(it) } ?: item.coverUrl,
                    fallbackCoverUrl = item.coverUrl,
                    healMediaId = inLib?.id,
                    externalHealRequest = if (inLib == null && item.mediaType != MediaType.FANFICTION) {
                        item.toExternalCoverHealRequest(item.coverUrl)
                    } else null,
                    subtitle = item.bookAuthor ?: item.comicPublisher ?: item.releaseYear ?: item.mediaType.displayName,
                    rating = (if (!com.omnitrack.app.ui.components.LocalHideUserPosterRatings.current) inLibUserRating else null)
                        ?: (if (!com.omnitrack.app.ui.components.LocalHideUnratedPosterRatings.current) item.communityScore else null),
                    isUserRated = !com.omnitrack.app.ui.components.LocalHideUserPosterRatings.current && inLibUserRating != null,
                    inLibraryBadge = inLib != null,
                    isFanfic = item.mediaType == MediaType.FANFICTION,
                    fanficAuthor = item.bookAuthor,
                    fanficFandom = item.fanficPrimaryFandom,
                    fanficSiteCode = item.fanficSourceSite,
                    fanficRating = item.fanficRating,
                    fanficWordCount = item.fanficWordCount,
                    fanficIsCrossover = item.fanficIsCrossover,
                    onClick = {
                        if (inLib != null) {
                            onItemClick(inLib.id)
                        } else {
                            EphemeralPreviewHolder.previewItem = item.toMediaItemEntity()
                            onItemClick(-1L)
                        }
                    },
                    cardWidth = 114.dp,
                    cardHeight = if (isAudiobooks) 114.dp else androidx.compose.ui.unit.Dp.Unspecified
                )
            }

            if (state.isLoading) {
                item(key = "tail_load_${def.id}") {
                    Box(
                        modifier = Modifier
                            .width(48.dp)
                            .height(if (isAudiobooks) 114.dp else 171.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = AccentGold,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverAddonShelfRow(
    rail: com.omnitrack.app.data.addons.AddonCatalogRail,
    allMedia: ImmutableList<MediaCardSummary>,
    onHideShelf: () -> Unit,
    onItemClick: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = rail.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = rail.addonName,
                    fontSize = 11.5.sp,
                    color = TextSecondary.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.VisibilityOff,
                contentDescription = "Hide Shelf",
                tint = TextSecondary.copy(alpha = 0.55f),
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onHideShelf)
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            lazyRowItemsIndexed(
                items = rail.items,
                key = { idx, item -> "${rail.railId}_${idx}_${item.imdbId ?: item.tmdbId ?: item.anilistId ?: item.title}" }
            ) { _, item ->
                val inLib = findLibraryMatch(allMedia, item)
                val inLibUserRating = inLib?.userRating?.takeIf { it > 0f }
                NuvioRailPosterCard(
                    title = item.title,
                    coverUrl = inLib?.let { ArtworkModelResolver.preferredCover(it) } ?: item.coverUrl,
                    fallbackCoverUrl = item.coverUrl,
                    healMediaId = inLib?.id,
                    subtitle = item.releaseYear ?: item.mediaType.displayName,
                    rating = (if (!com.omnitrack.app.ui.components.LocalHideUserPosterRatings.current) inLibUserRating else null)
                        ?: (if (!com.omnitrack.app.ui.components.LocalHideUnratedPosterRatings.current) item.communityScore else null),
                    isUserRated = !com.omnitrack.app.ui.components.LocalHideUserPosterRatings.current && inLibUserRating != null,
                    inLibraryBadge = inLib != null,
                    onClick = {
                        if (inLib != null) {
                            onItemClick(inLib.id)
                        } else {
                            EphemeralPreviewHolder.previewItem = item.toMediaItemEntity()
                            onItemClick(-1L)
                        }
                    },
                    cardWidth = 114.dp
                )
            }
        }
    }
}

@Composable
private fun DiscoverLibrarySpotlightSection(
    selectedFilter: MediaType,
    categorySpotlight: ImmutableList<MediaCardSummary>,
    onItemClick: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = if (selectedFilter == MediaType.ALL) "In Your Library" else "In Your ${selectedFilter.displayName} Library",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            lazyRowItemsIndexed(categorySpotlight, key = { idx, s -> "lib_spot_${idx}_${s.id}" }) { _, summary ->
                val summaryUserRating = summary.userRating?.takeIf { it > 0f }
                NuvioRailPosterCard(
                    title = summary.title,
                    coverUrl = ArtworkModelResolver.preferredCover(summary),
                    fallbackCoverUrl = summary.coverUrl,
                    healMediaId = summary.id,
                    subtitle = summary.bookAuthor ?: summary.comicPublisher ?: summary.mediaType.displayName,
                    rating = (if (!com.omnitrack.app.ui.components.LocalHideUserPosterRatings.current) summaryUserRating else null)
                        ?: (if (!com.omnitrack.app.ui.components.LocalHideUnratedPosterRatings.current) summary.communityScore else null),
                    isUserRated = !com.omnitrack.app.ui.components.LocalHideUserPosterRatings.current && summaryUserRating != null,
                    isFanfic = summary.mediaType == MediaType.FANFICTION,
                    fanficAuthor = summary.bookAuthor,
                    fanficFandom = summary.fanficPrimaryFandom,
                    fanficSiteCode = summary.fanficSourceSite,
                    fanficRating = summary.fanficRating,
                    fanficWordCount = summary.fanficWordCount,
                    fanficIsCrossover = summary.fanficIsCrossover,
                    onClick = {
                        ActiveSiblingHolder.setSiblings(categorySpotlight.map { it.id })
                        onItemClick(summary.id)
                    },
                    cardWidth = 114.dp
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiscoverModalsHost(
    showModelPickerSheet: Boolean,
    onDismissModelPicker: () -> Unit,
    geminiModel: String,
    customGeminiModel: String,
    useCustomGeminiModel: Boolean,
    onSelectPresetModel: (String) -> Unit,
    onSelectCustomModelMode: () -> Unit,
    onCustomModelChange: (String) -> Unit,
    showSwipeQueueSheet: Boolean,
    onDismissSwipeQueue: () -> Unit,
    homeViewModel: HomeViewModel?,
    prefManager: PreferenceManager,
    allMedia: ImmutableList<MediaCardSummary>,
    top10TodayItems: ImmutableList<SearchResultItem>,
    tasteMatchedItems: ImmutableList<SearchResultItem>,
    curatedRowItems: ImmutableList<SearchResultItem>,
    streamingServiceTitles: ImmutableList<SearchResultItem>,
    discoverShelves: ImmutableMap<String, DiscoverShelfState>,
    skippedSwipeKeys: ImmutableSet<String>,
    onAddFromQueue: (SearchResultItem) -> Unit,
    onItemClick: (Long) -> Unit
) {
    val scope = rememberCoroutineScope()
    if (showModelPickerSheet) {
        ModalBottomSheet(
            onDismissRequest = onDismissModelPicker,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = AmoledBlack
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = AccentGold,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Search AI Model",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
                GeminiModelSelectorSection(
                    geminiModel = geminiModel,
                    customGeminiModel = customGeminiModel,
                    useCustomGeminiModel = useCustomGeminiModel,
                    onSelectPreset = onSelectPresetModel,
                    onSelectCustomMode = onSelectCustomModelMode,
                    onCustomModelChange = onCustomModelChange
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
    if (showSwipeQueueSheet && homeViewModel != null) {
        val queue = remember(
            allMedia,
            top10TodayItems,
            tasteMatchedItems,
            curatedRowItems,
            streamingServiceTitles,
            discoverShelves,
            skippedSwipeKeys
        ) {
            homeViewModel.buildSwipeQueue(allMedia)
        }
        val queuePromptCats by prefManager.promptCategoriesInQueue.collectAsState(
            initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedPromptCategoriesInQueue
        )
        val queuePromptGrps by prefManager.promptGroupInQueue.collectAsState(
            initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedPromptGroupInQueue
        )
        SwipeDiscoveryQueueSheet(
            queueItems = queue,
            onAddPlanToWatch = { picked ->
                onAddFromQueue(picked)
                homeViewModel.skipSwipeQueueItem(picked)
            },
            onSkip = { skipped -> homeViewModel.skipSwipeQueueItem(skipped) },
            onUndoSkip = { restored -> homeViewModel.unskipSwipeQueueItem(restored) },
            onUndoAdd = { undone -> homeViewModel.undoAddSwipeQueueItem(undone) },
            promptCategoriesInQueue = queuePromptCats,
            promptGroupInQueue = queuePromptGrps,
            onTogglePromptCategoriesInQueue = { enabled ->
                scope.launch { prefManager.setPromptCategoriesInQueue(enabled) }
            },
            onTogglePromptGroupInQueue = { enabled ->
                scope.launch { prefManager.setPromptGroupInQueue(enabled) }
            },
            onOpenDetails = { picked ->
                val inLib = findLibraryMatch(allMedia, picked)
                if (inLib != null) {
                    onItemClick(inLib.id)
                } else {
                    EphemeralPreviewHolder.previewItem = picked.toMediaItemEntity()
                    onItemClick(-1L)
                }
            },
            onDismiss = onDismissSwipeQueue
        )
    }
}

private fun findLibraryMatch(allMedia: List<MediaCardSummary>, item: SearchResultItem): MediaCardSummary? =
    ArtworkModelResolver.findLibraryMatch(
        library = allMedia,
        mediaType = item.mediaType,
        anilistId = item.anilistId,
        malId = item.malId,
        tmdbId = item.tmdbId,
        imdbId = item.imdbId,
        vndbId = item.vndbId,
        steamAppId = item.steamAppId,
        comicVineId = item.comicVineId,
        metronId = item.metronId,
        openLibraryId = item.openLibraryId,
        fanficWorkId = item.fanficWorkId,
        fanficSourceUrl = item.fanficSourceUrl,
        title = item.title,
        nativeTitle = item.nativeTitle
    )

@Composable
private fun DiscoverHeroSkeletonBanner() {
    val pulse = rememberInfiniteTransition(label = "discover_hero_skeleton")
    val alpha by pulse.animateFloat(
        initialValue = 0.05f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hero_skel_alpha"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(224.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = alpha))
    )
}

private fun buildSpotlightCandidates(
    vararg rawUrls: String?,
    isBanner: Boolean = false
): List<Any> = buildList {
    for (raw in rawUrls) {
        val model = if (isBanner) {
            ArtworkModelResolver.toHeroBackdropModel(raw)
        } else {
            ArtworkModelResolver.toCoilModel(raw, preferGridThumbnail = true)
        }
        if (model != null && !contains(model)) add(model)
        val trimmed = raw?.trim()?.takeIf {
            it.startsWith("http://", ignoreCase = true) ||
                it.startsWith("https://", ignoreCase = true)
        }
        if (trimmed != null && !contains(trimmed)) add(trimmed)
    }
}

@Composable
private fun DiscoverSpotlightBanner(
    item: SearchResultItem,
    libraryMatch: MediaCardSummary? = null,
    heroClearLogoUrl: String? = null,
    showHeroTitleLogos: Boolean = false,
    isResolvingLogo: Boolean = false,
    dimBanner: Boolean = true,
    bannerBlurDp: Int = 0,
    onDetails: () -> Unit
) {
    val context = LocalContext.current
    val bannerDisabled = libraryMatch != null && ArtworkModelResolver.isBannerDisabled(libraryMatch)
    val itemKey = remember(item) { CoverAutoHealManager.itemKeyForSearchItem(item) }
    val preferredLibCover = libraryMatch?.let { ArtworkModelResolver.preferredCover(it) }
    val healedCover = CoverAutoHealManager.rememberHealedCoverUrl(
        url1 = preferredLibCover,
        url2 = libraryMatch?.coverUrl,
        url3 = item.coverUrl,
        itemKey = itemKey
    )
    val coverCandidates = remember(
        healedCover,
        libraryMatch?.customCoverPath,
        libraryMatch?.customBannerPath,
        libraryMatch?.artworkRole,
        libraryMatch?.coverUrl,
        item.coverUrl
    ) {
        buildSpotlightCandidates(
            healedCover,
            preferredLibCover,
            libraryMatch?.coverUrl,
            item.coverUrl
        )
    }
    var coverAttempt by remember(coverCandidates) { mutableIntStateOf(0) }
    val coverModel = coverCandidates.getOrNull(coverAttempt)
    val triggerCoverHeal: (String?) -> Unit = { failedUrl ->
        if (libraryMatch != null && libraryMatch.id > 0L) {
            CoverAutoHealManager.requestHealLibraryCover(
                context = context,
                mediaId = libraryMatch.id,
                failedUrl = failedUrl ?: preferredLibCover ?: libraryMatch.coverUrl
            )
        } else if (item.mediaType != MediaType.FANFICTION) {
            CoverAutoHealManager.requestHealExternalCover(
                context = context,
                request = item.toExternalCoverHealRequest(failedUrl ?: item.coverUrl)
            )
        }
    }

    val bannerCandidates = remember(
        libraryMatch?.customBannerPath,
        libraryMatch?.bannerUrl,
        libraryMatch?.artworkRole,
        libraryMatch?.customCoverPath,
        libraryMatch?.coverUrl,
        item.bannerUrl,
        item.coverUrl,
        bannerDisabled
    ) {
        if (bannerDisabled) emptyList()
        else buildSpotlightCandidates(
            libraryMatch?.let { ArtworkModelResolver.preferredBanner(it) },
            item.bannerUrl?.takeIf {
                it.isNotBlank() && it != item.coverUrl && !ArtworkModelResolver.isAutoScreenshotUrl(it)
            },
            isBanner = true
        )
    }
    var bannerAttempt by remember(bannerCandidates) { mutableIntStateOf(0) }
    val bannerModel = bannerCandidates.getOrNull(bannerAttempt)

    val density = androidx.compose.ui.platform.LocalDensity.current
    val spotlightBannerW = (context.resources.displayMetrics.widthPixels).coerceIn(720, 1280)
    val spotlightBannerH = with(density) { 224.dp.roundToPx() }.coerceIn(400, 900)
    val bannerRequest = com.omnitrack.app.ui.components.rememberBoundedArtworkRequest(
        model = bannerModel,
        widthPx = spotlightBannerW,
        heightPx = spotlightBannerH,
        scale = coil3.size.Scale.FILL,
        crossfade = false
    )
    val coverRequest = com.omnitrack.app.ui.components.rememberBoundedArtworkRequest(
        model = coverModel,
        widthPx = with(density) { 72.dp.roundToPx() }.coerceIn(160, 320),
        heightPx = with(density) { 108.dp.roundToPx() }.coerceIn(240, 480),
        scale = coil3.size.Scale.FILL,
        crossfade = false
    )
    LaunchedEffect(itemKey, libraryMatch?.id, coverRequest, healedCover) {
        if (coverRequest == null && healedCover == null && item.mediaType != MediaType.FANFICTION) {
            triggerCoverHeal(null)
        }
    }
    val focalX = libraryMatch?.bannerFocalX ?: 0f
    val focalY = libraryMatch?.bannerFocalY ?: 0f
    val zoom = (libraryMatch?.bannerZoom ?: 1f).coerceIn(1f, 2.5f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(224.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF0E0E12))
            .clickable(onClick = onDetails)
    ) {
        if (bannerRequest != null) {
            AsyncImage(
                model = bannerRequest,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                alignment = BiasAlignment(focalX.coerceIn(-1f, 1f), focalY.coerceIn(-1f, 1f)),
                onError = {
                    (bannerModel as? String)?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { badUrl ->
                        (context.applicationContext as? OmniTrackApplication)?.coverCache?.deleteCover(badUrl)
                    }
                    bannerAttempt += 1
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val fx = focalX.coerceIn(-1f, 1f)
                        val fy = focalY.coerceIn(-1f, 1f)
                        val effZoom = zoom.coerceIn(1f, 2.5f)
                        scaleX = effZoom
                        scaleY = effZoom
                        translationX = -fx * size.width * (effZoom - 1f) * 0.5f
                        translationY = -fy * size.height * (effZoom - 1f) * 0.5f
                    }
                    .then(if (bannerBlurDp > 0) Modifier.blur(bannerBlurDp.dp) else Modifier)
            )
        } else if (!bannerDisabled && coverRequest != null) {
            AsyncImage(
                model = coverRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                onError = {
                    (coverModel as? String)?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { badUrl ->
                        (context.applicationContext as? OmniTrackApplication)?.coverCache?.deleteCover(badUrl)
                    }
                    if (coverAttempt + 1 < coverCandidates.size) {
                        coverAttempt += 1
                    } else {
                        triggerCoverHeal(coverModel as? String)
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (bannerBlurDp > 0) Modifier.blur(bannerBlurDp.dp) else Modifier)
                    .alpha(
                        if (bannerBlurDp > 0) {
                            if (dimBanner) 0.55f else 0.86f
                        } else {
                            if (dimBanner) 0.78f else 0.96f
                        }
                    )
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(AccentGold.copy(alpha = 0.22f), Color(0xFF0E0E12))
                        )
                    )
            )
        }
        if (dimBanner) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.42f to AmoledBlack.copy(alpha = 0.35f),
                            0.78f to AmoledBlack.copy(alpha = 0.82f),
                            1.0f to AmoledBlack.copy(alpha = 0.96f)
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to AmoledBlack.copy(alpha = 0.62f),
                            0.48f to AmoledBlack.copy(alpha = 0.18f),
                            1.0f to Color.Transparent
                        )
                    )
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.60f to Color.Transparent,
                            0.86f to AmoledBlack.copy(alpha = 0.46f),
                            1.0f to AmoledBlack.copy(alpha = 0.76f)
                        )
                    )
            )
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Box(
                modifier = Modifier
                    .width(72.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.08f))
            ) {
                if (coverRequest != null) {
                    AsyncImage(
                        model = coverRequest,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        onError = {
                            (coverModel as? String)?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { badUrl ->
                                (context.applicationContext as? OmniTrackApplication)?.coverCache?.deleteCover(badUrl)
                            }
                            if (coverAttempt + 1 < coverCandidates.size) {
                                coverAttempt += 1
                            } else {
                                triggerCoverHeal(coverModel as? String)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (item.mediaType == MediaType.FANFICTION) {
                    FanficTypographicCover(
                        title = item.title,
                        author = libraryMatch?.bookAuthor ?: item.bookAuthor,
                        primaryFandom = libraryMatch?.fanficPrimaryFandom ?: item.fanficPrimaryFandom,
                        sourceSite = libraryMatch?.fanficSourceSite ?: item.fanficSourceSite,
                        ratingCode = libraryMatch?.fanficRating ?: item.fanficRating,
                        wordCount = libraryMatch?.fanficWordCount ?: item.fanficWordCount,
                        isCrossover = libraryMatch?.fanficIsCrossover ?: item.fanficIsCrossover,
                        compact = true,
                        isBlurred = false
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "TRENDING SPOTLIGHT \u00B7 ${item.mediaType.displayName.uppercase()}",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentGold,
                    letterSpacing = 0.9.sp
                )
                HeroLogoOrTitle(
                    title = item.title,
                    logoUrl = heroClearLogoUrl,
                    showLogoArt = showHeroTitleLogos,
                    isResolvingLogo = isResolvingLogo,
                    maxLogoHeight = 46.dp,
                    maxLogoWidthFraction = 0.88f,
                    alignment = Alignment.CenterStart
                ) {
                    Text(
                        text = item.title,
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val meta = listOfNotNull(
                    item.releaseYear,
                    item.communityScore?.takeIf { it > 0f }?.let { "\u2605 ${formatSmartRating(it.toDouble())}" },
                    item.sourceProvider
                ).joinToString(" \u00B7 ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        fontSize = 11.5.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoverHeroCarousel(
    items: List<SearchResultItem>,
    allMedia: List<MediaCardSummary>,
    heroClearLogos: Map<String, String> = emptyMap(),
    inFlightHeroLogoKeys: Set<String> = emptySet(),
    resolvedEmptyHeroLogoKeys: Set<String> = emptySet(),
    hasHeroLogoResolver: Boolean = false,
    showHeroTitleLogos: Boolean = false,
    preferredTitleLang: PreferredTitleLanguage = PreferredTitleLanguage.ENGLISH,
    categoryKey: String = "",
    dimBanner: Boolean,
    resolveBlurDp: (MediaType?) -> Int = { 0 },
    onItemClick: (Long) -> Unit
) {
    if (items.isEmpty()) return
    val isLooping = items.size > 1
    val virtualCount = if (isLooping) 100_000 else items.size
    val startIndex = remember(categoryKey, items.size) {
        if (isLooping) 50_000 - (50_000 % items.size) else 0
    }
    val pagerState = androidx.compose.runtime.key(categoryKey, isLooping, items.size) {
        rememberPagerState(initialPage = startIndex, pageCount = { virtualCount })
    }
    LaunchedEffect(categoryKey, isLooping, items.size) {
        if (isLooping && pagerState.currentPage < 1000) {
            runCatching { pagerState.scrollToPage(startIndex) }
        }
    }
    val perf = com.omnitrack.app.ui.components.LocalPerformanceSettings.current
    val animateHero = !perf.disableCardAnimations
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val currentActualIdx = if (isLooping) {
        ((pagerState.currentPage % items.size) + items.size) % items.size
    } else {
        pagerState.currentPage.coerceIn(0, items.lastIndex)
    }

    LaunchedEffect(
        currentActualIdx,
        items,
        allMedia,
        heroClearLogos,
        showHeroTitleLogos,
        preferredTitleLang
    ) {
        if (items.isEmpty()) return@LaunchedEffect
        val slideCount = items.size
        val targetIndices = (
            (0 until minOf(5, slideCount)).toList() +
                listOf(
                    currentActualIdx,
                    (currentActualIdx + 1) % slideCount,
                    (currentActualIdx - 1 + slideCount) % slideCount,
                    (currentActualIdx + 2) % slideCount
                )
            ).distinct()
        val imageLoader = SingletonImageLoader.get(context)
        val spotlightBannerW = context.resources.displayMetrics.widthPixels.coerceIn(720, 1280)
        val spotlightBannerH = (224f * context.resources.displayMetrics.density).toInt().coerceIn(400, 900)
        val spotlightCoverW = (72f * context.resources.displayMetrics.density).toInt().coerceIn(160, 320)
        val spotlightCoverH = (108f * context.resources.displayMetrics.density).toInt().coerceIn(240, 480)
        targetIndices.forEach { idx ->
            val item = items.getOrNull(idx) ?: return@forEach
            val match = findLibraryMatch(allMedia, item)
            val bannerDisabled = match != null && ArtworkModelResolver.isBannerDisabled(match)
            val coverModel = ArtworkModelResolver.toCoilModel(
                match?.let { ArtworkModelResolver.preferredCover(it) } ?: item.coverUrl,
                preferGridThumbnail = true
            )
            val bannerModel = if (bannerDisabled) null else ArtworkModelResolver.toHeroBackdropModel(
                match?.let { ArtworkModelResolver.preferredBanner(it) }
                    ?: item.bannerUrl?.takeIf {
                        it.isNotBlank() && it != item.coverUrl && !ArtworkModelResolver.isAutoScreenshotUrl(it)
                    }
            )
            val logoKey = "T_${item.mediaType.name}_${item.title.lowercase()}"
            val carouselLogoUrl = if (!showHeroTitleLogos) null else (
                heroClearLogos[logoKey]
                    ?: match?.clearartUrl?.takeIf {
                        it.isNotBlank() && (!it.contains("thetvdb.com") || preferredTitleLang == PreferredTitleLanguage.NATIVE)
                    }
            )
            bannerModel?.let { model ->
                imageLoader.enqueue(
                    com.omnitrack.app.ui.components.buildBoundedArtworkRequest(
                        context = context,
                        model = model,
                        widthPx = spotlightBannerW,
                        heightPx = spotlightBannerH,
                        scale = coil3.size.Scale.FILL,
                        crossfade = false
                    )
                )
            }
            coverModel?.let { model ->
                imageLoader.enqueue(
                    com.omnitrack.app.ui.components.buildBoundedArtworkRequest(
                        context = context,
                        model = model,
                        widthPx = spotlightCoverW,
                        heightPx = spotlightCoverH,
                        scale = coil3.size.Scale.FILL,
                        crossfade = false
                    )
                )
            }
            carouselLogoUrl?.let { url ->
                imageLoader.enqueue(
                    com.omnitrack.app.ui.components.buildBoundedArtworkRequest(
                        context = context,
                        model = url,
                        widthPx = 720,
                        heightPx = 180,
                        scale = coil3.size.Scale.FIT,
                        crossfade = false
                    )
                )
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = isLooping,
            beyondViewportPageCount = 1,
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 12.dp,
            flingBehavior = PagerDefaults.flingBehavior(
                state = pagerState,
                pagerSnapDistance = PagerSnapDistance.atMost(1)
            ),
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val idx = if (isLooping) {
                ((page % items.size) + items.size) % items.size
            } else {
                page.coerceIn(0, items.lastIndex)
            }
            val item = items[idx]
            val match = findLibraryMatch(allMedia, item)
            val logoKey = "T_${item.mediaType.name}_${item.title.lowercase()}"
            val carouselLogoUrl = if (!showHeroTitleLogos) null else (
                heroClearLogos[logoKey]
                    ?: match?.clearartUrl?.takeIf {
                        it.isNotBlank() && (!it.contains("thetvdb.com") || preferredTitleLang == PreferredTitleLanguage.NATIVE)
                    }
            )
            val eligibleLogo = (item.mediaType == MediaType.MOVIE || item.mediaType == MediaType.SHOW || item.mediaType == MediaType.ANIME) &&
                ((item.tmdbId ?: 0L) > 0L || (item.anilistId ?: 0L) > 0L)
            val isResolvingCarouselLogo = showHeroTitleLogos && carouselLogoUrl.isNullOrBlank() && hasHeroLogoResolver &&
                (logoKey in inFlightHeroLogoKeys || (eligibleLogo && logoKey !in resolvedEmptyHeroLogoKeys))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        if (animateHero) {
                            val absOffset = kotlin.math.abs(heroPageOffset(pagerState, page)).coerceIn(0f, 1f)
                            val scale = 1f - 0.04f * absOffset
                            scaleX = scale
                            scaleY = scale
                            alpha = 1f - 0.18f * absOffset
                        }
                    }
            ) {
                DiscoverSpotlightBanner(
                    item = item,
                    libraryMatch = match,
                    heroClearLogoUrl = carouselLogoUrl,
                    showHeroTitleLogos = showHeroTitleLogos,
                    isResolvingLogo = isResolvingCarouselLogo,
                    dimBanner = dimBanner,
                    bannerBlurDp = resolveBlurDp(item.mediaType),
                    onDetails = {
                        if (match != null) onItemClick(match.id) else {
                            EphemeralPreviewHolder.previewItem = item.toMediaItemEntity()
                            onItemClick(-1L)
                        }
                    }
                )
            }
        }
        if (items.size > 1) {
            val visibleForDots = if (animateHero) {
                heroVisibleLayers(pagerState, items.size)
            } else {
                listOf(HeroPageLayer(currentActualIdx, 1f, 0f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(items.size) { idx ->
                    val frac = visibleForDots.firstOrNull { it.itemIndex == idx }?.visibility ?: 0f
                    Box(
                        modifier = Modifier
                            .clickable {
                                scope.launch {
                                    runCatching {
                                        pagerState.animateScrollToPage(
                                            heroPageForItem(
                                                pagerState.currentPage, idx, items.size
                                            )
                                        )
                                    }
                                }
                            }
                            .padding(horizontal = 3.dp)
                            .width((5f + 13f * frac).dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(AccentGold.copy(alpha = 0.30f + 0.70f * frac))
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoverShelfSkeletonRow(
    title: String,
    isSquare: Boolean,
    onHideShelf: () -> Unit
) {
    val pulse = rememberInfiniteTransition(label = "discover_skeleton")
    val alpha by pulse.animateFloat(
        initialValue = 0.05f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeleton_alpha"
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Icon(
                imageVector = Icons.Default.VisibilityOff,
                contentDescription = "Hide Shelf",
                tint = TextSecondary.copy(alpha = 0.55f),
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onHideShelf)
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(5) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .width(114.dp)
                            .height(if (isSquare) 114.dp else 171.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = alpha))
                    )
                    Box(
                        modifier = Modifier
                            .width(86.dp)
                            .height(10.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White.copy(alpha = alpha))
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoverCustomEntryCard(
    query: String,
    suggestedType: MediaType,
    onClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.04f))
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(AccentGold.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(19.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (query.isNotBlank()) "Can't find \"$query\"?" else "Create Custom Entry",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Add manually as ${suggestedType.displayName} with custom cover, synopsis & progress",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
            Text(
                text = "Create",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = AccentGold
            )
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
    }
}

private sealed interface DiscoverOrderedShelf {
    val shelfId: String
    data class Native(val def: DiscoverShelfDef) : DiscoverOrderedShelf {
        override val shelfId: String get() = def.id
    }
    data class Addon(val rail: com.omnitrack.app.data.addons.AddonCatalogRail) : DiscoverOrderedShelf {
        override val shelfId: String get() = rail.railId
    }
}
