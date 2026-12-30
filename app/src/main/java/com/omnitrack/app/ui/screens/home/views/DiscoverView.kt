package com.omnitrack.app.ui.screens.home.views

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.ai.AiQueryEngine
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.DiscoverCustomizationSettings
import com.omnitrack.app.data.preferences.DiscoverShelfDef
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.search.OmniSearchRepository
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.ui.screens.home.DiscoverShelfState
import com.omnitrack.app.ui.screens.home.HomeViewModel
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toImmutableSet
import java.util.concurrent.atomic.AtomicLong

@Immutable
internal data class DiscoverSubFilterState(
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

internal fun filterDiscoverItemsBySubfilters(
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
    val posterStyle by prefManager.posterCardStyle.collectAsState(initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedPosterCardStyle)
    val discoverSettings by prefManager.discoverCustomizationSettings.collectAsState(
        initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedDiscoverCustomizationSettings
    )
    // Also mirror the live emitted value so the next return from Detail starts on the real saved layout on Frame 0.
    LaunchedEffect(discoverSettings) {
        com.omnitrack.app.data.preferences.PreferenceManager.cachedDiscoverCustomizationSettings = discoverSettings
    }
    val mediaCategoryPrefs by prefManager.mediaCategoryPrefs.collectAsState(
        initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedMediaCategoryPrefs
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
    val activeCategoriesKey = remember(visibleCategories) { visibleCategories.joinToString(",") { it.name } }
    LaunchedEffect(activeCategoriesKey, selectedFilter) {
        if (visibleCategories.isNotEmpty() && selectedFilter !in visibleCategories &&
            com.omnitrack.app.data.preferences.PreferenceManager.cachedMediaCategoryPrefs.visibleFilterTabs(includeAll = true).isNotEmpty()
        ) {
            filterFlow.value = visibleCategories.first()
        }
    }

    var localLastDebounceQuery by remember { mutableStateOf(homeViewModel?.discoverLastDebounceQuery) }
    var localLastExecutedQuery by remember { mutableStateOf(homeViewModel?.discoverLastExecutedQuery) }
    var localLastExecutedFilter by remember { mutableStateOf(homeViewModel?.discoverLastExecutedFilter) }
    var localLastExecutedAi by remember { mutableStateOf(homeViewModel?.discoverLastExecutedAi) }
    var localLastExecutedModel by remember { mutableStateOf<String?>(null) }
    var localLastExecutedEnvKey by remember { mutableStateOf<String?>(null) }
    var localLastEffectiveQuery by remember { mutableStateOf(homeViewModel?.discoverLastEffectiveQuery) }
    var localLastEffectiveFilter by remember { mutableStateOf(homeViewModel?.discoverLastEffectiveFilter) }
    val searchGenRef = remember { AtomicLong(0L) }
    val enabledAddonsSignature = remember(catalogAddonsSettings) {
        catalogAddonsSettings.addons
            .filter { it.enabled }
            .joinToString("|") { it.manifestUrl }
    }
    val searchEnvSignature = remember(tmdbKey, geminiKey, openRouterKey, enabledAddonsSignature) {
        "${tmdbKey.isNotBlank()}|${geminiKey.hashCode()}|${openRouterKey.hashCode()}|$enabledAddonsSignature"
    }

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
        // Yield briefly on first open so the tab transition paints Frame 1 before kicking off network/JSON work.
        val hasAnyLoadedForFilter = discoverShelves.keys.any { it.startsWith("${selectedFilter.name}:") }
        if (!hasAnyLoadedForFilter) {
            delay(160L)
        }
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
    LaunchedEffect(searchQuery, selectedFilter, useAiSearch, activeGeminiModel, discoverSettings.showAiToggle, searchEnvSignature) {
        val myGen = searchGenRef.incrementAndGet()
        val trimmed = searchQuery.trim()
        val prevQuery = homeViewModel?.discoverLastExecutedQuery ?: localLastExecutedQuery
        val prevFilter = homeViewModel?.discoverLastExecutedFilter ?: localLastExecutedFilter
        val prevAi = homeViewModel?.discoverLastExecutedAi ?: localLastExecutedAi
        val prevDebounceQuery = homeViewModel?.discoverLastDebounceQuery ?: localLastDebounceQuery

        if (trimmed.length >= 2) {
            val modelChanged = useAiSearch && localLastExecutedModel != null && localLastExecutedModel != activeGeminiModel
            val envChanged = localLastExecutedEnvKey != null && localLastExecutedEnvKey != searchEnvSignature
            if (!modelChanged && !envChanged && resultsFlow.value.isNotEmpty() && trimmed == prevQuery && selectedFilter == prevFilter && useAiSearch == prevAi) {
                return@LaunchedEffect
            }
            localLastExecutedModel = activeGeminiModel
            localLastExecutedEnvKey = searchEnvSignature
            val filterChanged = prevFilter != null && selectedFilter != prevFilter
            if (!filterChanged && !modelChanged && !envChanged && trimmed != prevDebounceQuery) {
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
            if (!envChanged && aiResolvedTitles.size <= 1 && resultsFlow.value.isNotEmpty() && queryToRun == lastEffQuery && filterToRun == lastEffFilter) {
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

        val visibleCategorySet = remember(visibleCategories) {
            visibleCategories.filter { it != MediaType.ALL }.toSet()
        }
        val visibleResults = remember(
            searchResults,
            selectedFilter,
            visibleCategorySet,
            subFilters,
            fanfictionEnabled,
            fanficNsfwMode
        ) {
            val base = if (selectedFilter == MediaType.ALL) {
                if (visibleCategorySet.isEmpty()) searchResults
                else searchResults.filter { it.mediaType in visibleCategorySet }
            } else {
                searchResults.filter { it.mediaType == selectedFilter }
            }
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
                    prefManager.selectPresetGeminiModel(modelId)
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

internal fun findLibraryMatch(allMedia: List<MediaCardSummary>, item: SearchResultItem): MediaCardSummary? =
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

internal sealed interface DiscoverOrderedShelf {
    val shelfId: String
    data class Native(val def: DiscoverShelfDef) : DiscoverOrderedShelf {
        override val shelfId: String get() = def.id
    }
    data class Addon(val rail: com.omnitrack.app.data.addons.AddonCatalogRail) : DiscoverOrderedShelf {
        override val shelfId: String get() = rail.railId
    }
}
