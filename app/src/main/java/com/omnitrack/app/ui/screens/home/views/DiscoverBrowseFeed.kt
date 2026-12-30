package com.omnitrack.app.ui.screens.home.views

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed as lazyRowItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.DiscoverCustomizationSettings
import com.omnitrack.app.data.preferences.DiscoverLayoutStyle
import com.omnitrack.app.data.preferences.DiscoverShelfCatalog
import com.omnitrack.app.data.preferences.DiscoverShelfDef
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.ui.screens.detail.EphemeralPreviewHolder
import com.omnitrack.app.ui.screens.home.DiscoverShelfState
import com.omnitrack.app.ui.screens.home.HomeViewModel
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.toImmutableList

@Composable
internal fun DiscoverBrowseFeedSection(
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
                com.omnitrack.app.util.DebugBreadcrumbLog.record(
                    category = "SCROLL",
                    screen = "Discover",
                    action = "reset_top",
                    before = "filter=${prevFilter?.name}_layout=${prevLayout}_idx=${browseListState.firstVisibleItemIndex}",
                    after = "filter=${selectedFilter.name}_layout=${discoverSettings.layoutStyle}_idx=0"
                )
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

    val quickChips = remember(selectedFilter, activeDefs, discoverShelves, categorySpotlight) {
        buildDynamicDiscoverQuickChips(
            selectedFilter = selectedFilter,
            shelfItems = activeDefs.flatMap { def -> discoverShelves[def.id]?.items.orEmpty().take(6) },
            libraryItems = categorySpotlight
        )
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

        if (discoverSettings.showQuickSearchChips && quickChips.isNotEmpty()) {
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
internal fun DiscoverTmdbByokPromptRow(selectedFilter: MediaType) {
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

/**
 * Builds Discover quick-search chips purely from live shelf results and the user's own library
 * titles for the active category — zero hardcoded title names.
 */
internal fun buildDynamicDiscoverQuickChips(
    selectedFilter: MediaType,
    shelfItems: List<SearchResultItem>,
    libraryItems: List<MediaCardSummary>,
    maxChips: Int = 6
): List<String> {
    val seen = LinkedHashSet<String>()
    val result = ArrayList<String>(maxChips)
    fun tryAdd(rawTitle: String?) {
        if (result.size >= maxChips) return
        val cleaned = rawTitle
            ?.trim()
            ?.substringBefore(" — ")
            ?.substringBefore(" - ")
            ?.trim()
            .orEmpty()
        if (cleaned.length !in 2..36) return
        val key = cleaned.lowercase()
        if (seen.add(key)) {
            result.add(cleaned)
        }
    }
    if (selectedFilter == MediaType.ALL) {
        // Interleave live shelf titles across categories so All feels balanced.
        val grouped = shelfItems.groupBy { it.mediaType }.values.toList()
        var idx = 0
        while (result.size < maxChips) {
            var addedAny = false
            for (group in grouped) {
                val candidate = group.getOrNull(idx) ?: continue
                tryAdd(candidate.title)
                addedAny = true
                if (result.size >= maxChips) break
            }
            if (!addedAny) break
            idx++
        }
    } else {
        shelfItems.forEach { tryAdd(it.title) }
    }
    if (result.size < maxChips) {
        libraryItems.forEach { tryAdd(it.title) }
    }
    return result
}
