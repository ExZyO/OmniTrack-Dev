package com.omnitrack.app.ui.screens.home.views

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed as lazyRowItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.artwork.toExternalCoverHealRequest
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.DiscoverCustomizationSettings
import com.omnitrack.app.data.preferences.DiscoverLayoutStyle
import com.omnitrack.app.data.preferences.DiscoverShelfDef
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.ui.components.NuvioRailPosterCard
import com.omnitrack.app.ui.screens.detail.ActiveSiblingHolder
import com.omnitrack.app.ui.screens.detail.EphemeralPreviewHolder
import com.omnitrack.app.ui.screens.home.DiscoverShelfState
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet

@Composable
internal fun DiscoverTopShowcaseItem(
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
internal fun DiscoverAllShelvesDisabledEmptyState(onOpenCustomizer: () -> Unit) {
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
internal fun DiscoverNativeShelfRow(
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
                    cardWidth = com.omnitrack.app.ui.components.LocalHomeShelfPosterWidthDp.current,
                    cardHeight = if (isAudiobooks) com.omnitrack.app.ui.components.LocalHomeShelfPosterWidthDp.current else androidx.compose.ui.unit.Dp.Unspecified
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
internal fun DiscoverAddonShelfRow(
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
                    cardWidth = com.omnitrack.app.ui.components.LocalHomeShelfPosterWidthDp.current
                )
            }
        }
    }
}

@Composable
internal fun DiscoverLibrarySpotlightSection(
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
                    cardWidth = com.omnitrack.app.ui.components.LocalHomeShelfPosterWidthDp.current
                )
            }
        }
    }
}
