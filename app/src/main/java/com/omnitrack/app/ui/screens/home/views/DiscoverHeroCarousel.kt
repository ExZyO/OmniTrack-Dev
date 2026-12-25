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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.crossfade
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.ui.components.HeroPageLayer
import com.omnitrack.app.ui.components.heroPageForItem
import com.omnitrack.app.ui.components.heroPageOffset
import com.omnitrack.app.ui.components.heroVisibleLayers
import com.omnitrack.app.ui.screens.detail.EphemeralPreviewHolder
import com.omnitrack.app.ui.theme.AccentGold
import kotlinx.coroutines.launch

@Composable
internal fun DiscoverHeroCarousel(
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
