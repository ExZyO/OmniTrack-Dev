package com.omnitrack.app.ui.screens.home.views

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.crossfade
import coil3.size.Scale
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.artwork.ExternalCoverHealRequest
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.HomeHeroSettings
import com.omnitrack.app.data.preferences.HomeHeroSource
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.ui.components.buildBoundedArtworkRequest
import com.omnitrack.app.ui.components.computeHeroBannerBoundsPx
import com.omnitrack.app.ui.components.rememberBoundedArtworkRequest
import com.omnitrack.app.ui.components.focusedAlignment
import com.omnitrack.app.ui.components.HERO_CONTENT_PARALLAX
import com.omnitrack.app.ui.components.HERO_LOOP_ORIGIN_PAGE
import com.omnitrack.app.ui.components.HeroLogoOrTitle
import com.omnitrack.app.ui.components.HeroPageLayer
import com.omnitrack.app.ui.components.LocalPerformanceSettings
import com.omnitrack.app.ui.components.prefetchBackdropFocus
import com.omnitrack.app.ui.components.rememberBackdropFocusState
import com.omnitrack.app.ui.components.heroItemIndexForPage
import com.omnitrack.app.ui.components.heroPageForItem
import com.omnitrack.app.ui.components.heroScrollForegroundAlpha
import com.omnitrack.app.ui.components.heroStretchHeight
import com.omnitrack.app.ui.components.heroStretchZoom
import com.omnitrack.app.ui.components.heroVisibleLayers
import com.omnitrack.app.ui.components.homeHeroPagerGesture
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

internal data class ResolvedHomeHeroSlide(
    val slideKey: String = "",
    val logoCacheKey: String = "",
    val title: String,
    val heroClearLogoUrl: String? = null,
    val isResolvingLogo: Boolean = false,
    val categoryBadge: String,
    val posterModel: Any?,
    val posterFallback: (@Composable () -> Unit)? = null,
    val authenticBannerModel: Any?,
    val forceCoverBackdrop: Boolean = false,
    val bannerFocalX: Float = 0f,
    val bannerFocalY: Float = 0f,
    val bannerZoom: Float = 1f,
    val bannerBlurDp: Int = 0,
    val userRating: Float? = null,
    val communityScore: Float? = null,
    val imdbScore: Float? = null,
    val rtScore: Int? = null,
    val metacriticScore: Int? = null,
    val traktScore: Int? = null,
    val audienceScore: Int? = null,
    val cachedRatings: CachedMultiRatings? = null,
    val mediaType: MediaType = MediaType.ALL,
    val hasAnilist: Boolean = false,
    val hasMal: Boolean = false,
    val hasTmdb: Boolean = false,
    val hasVndb: Boolean = false,
    val hasBangumi: Boolean = false,
    val hasIgdb: Boolean = false,
    val hasSteam: Boolean = false,
    val progressLabel: String = "",
    val remainingCount: Int = 0,
    val ratingKey: String = "",
    val localMediaId: Long? = null,
    val rawCoverUrl: String? = null,
    val externalHealRequest: ExternalCoverHealRequest? = null
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeHeroCarouselSection(
    activeHeroSlides: ImmutableList<HomeHeroSlide>,
    activeHeroSettings: HomeHeroSettings,
    activeAllMedia: ImmutableList<MediaCardSummary>,
    activeHeroRatingsCache: ImmutableMap<String, CachedMultiRatings>,
    activeIsRefreshing: Boolean,
    localRefreshing: Boolean,
    isInitialLoading: Boolean,
    trendingItemsNotEmpty: Boolean,
    showHeroTitleLogos: Boolean,
    heroClearLogos: ImmutableMap<String, String>,
    inFlightHeroLogoKeys: ImmutableSet<String>,
    resolvedEmptyHeroLogoKeys: ImmutableSet<String>,
    hiddenRatingSourcesMap: ImmutableMap<String, ImmutableSet<String>>,
    appliedRefreshNonce: Int,
    lastHandledRefreshNonce: Int,
    onUpdateLastHandledRefreshNonce: (Int) -> Unit,
    lastVisibleHeroKey: String?,
    onUpdateLastVisibleHeroKey: (String) -> Unit,
    heroRefreshAlpha: () -> Float,
    pullDistanceFraction: () -> Float,
    homeListState: LazyListState,
    actions: HomeDashboardActions
) {
    val perf = LocalPerformanceSettings.current
    val scope = rememberCoroutineScope()
    val heroContext = LocalContext.current
    val density = LocalDensity.current
    val heroHeightDpInt = when (activeHeroSettings.heroHeightPreset.uppercase()) {
        "COMPACT" -> 336
        "TALL" -> 472
        else -> 404
    }
    val heroHeightDp = heroHeightDpInt.dp
    val (heroBannerW, heroBannerH) = remember(heroContext, heroHeightDpInt) {
        computeHeroBannerBoundsPx(heroContext, heroHeightDpInt)
    }
    val heroPosterW = with(density) { 114.dp.roundToPx() }.coerceIn(200, 480)
    val heroPosterH = with(density) { 170.dp.roundToPx() }.coerceIn(300, 720)

    if (activeHeroSlides.isNotEmpty()) {
        val animateHero = !perf.disableCardAnimations
        val heroHeightPx = with(density) { heroHeightDp.toPx() }
        val heroScrollPx: () -> Float = {
            if (!animateHero) 0f
            else if (homeListState.firstVisibleItemIndex > 0) heroHeightPx.coerceAtLeast(1400f)
            else homeListState.firstVisibleItemScrollOffset.toFloat()
        }
        val pullStretchPx: () -> Float = {
            if (
                !animateHero ||
                activeIsRefreshing ||
                localRefreshing ||
                homeListState.firstVisibleItemIndex > 0 ||
                homeListState.firstVisibleItemScrollOffset > 0
            ) {
                0f
            } else {
                (pullDistanceFraction().coerceIn(0f, 1.2f) * 56f * density.density)
                    .coerceIn(0f, 72f * density.density)
            }
        }
        val isLooping = activeHeroSlides.size > 1
        val virtualCount = if (isLooping) 100_000 else activeHeroSlides.size
        val originPage = if (isLooping) HERO_LOOP_ORIGIN_PAGE else 0
        val startIndex = originPage
        val heroKeys = remember(activeHeroSlides) { activeHeroSlides.map { it.slideKey() } }
        val pagerState = androidx.compose.runtime.key(isLooping) {
            rememberPagerState(
                initialPage = startIndex,
                pageCount = { virtualCount }
            )
        }
        var isDraggingHero by remember { mutableStateOf(false) }
        var lastHeroDragEndMs by remember { mutableLongStateOf(0L) }

        LaunchedEffect(isLooping, activeHeroSlides.size) {
            if (isLooping && pagerState.currentPage < 1000) {
                runCatching { pagerState.scrollToPage(startIndex) }
            }
        }

        LaunchedEffect(heroKeys, appliedRefreshNonce) {
            if (activeHeroSlides.isEmpty()) return@LaunchedEffect
            if (appliedRefreshNonce != lastHandledRefreshNonce) {
                onUpdateLastHandledRefreshNonce(appliedRefreshNonce)
                runCatching { pagerState.scrollToPage(startIndex) }
                return@LaunchedEffect
            }
            if (!isDraggingHero && !pagerState.isScrollInProgress) {
                val preservedIdx = lastVisibleHeroKey?.let { key -> heroKeys.indexOf(key) }?.takeIf { it >= 0 }
                if (preservedIdx != null) {
                    val target = if (isLooping) heroPageForItem(pagerState.currentPage, preservedIdx, activeHeroSlides.size, originPage) else preservedIdx
                    if (pagerState.currentPage != target) {
                        runCatching { pagerState.scrollToPage(target) }
                    }
                } else {
                    val curMod = if (isLooping) heroItemIndexForPage(pagerState.currentPage, activeHeroSlides.size, originPage) else 0
                    val target = if (isLooping) startIndex + curMod else 0
                    if (pagerState.currentPage != target) {
                        runCatching { pagerState.scrollToPage(target) }
                    }
                }
            }
        }

        LaunchedEffect(pagerState) {
            snapshotFlow {
                Triple(isDraggingHero, pagerState.isScrollInProgress, pagerState.currentPageOffsetFraction)
            }.collect { (dragging, scrolling, offset) ->
                if (!dragging && !scrolling && kotlin.math.abs(offset) > 0.002f) {
                    delay(120L)
                    if (!isDraggingHero && !pagerState.isScrollInProgress && kotlin.math.abs(pagerState.currentPageOffsetFraction) > 0.002f) {
                        runCatching { pagerState.animateScrollToPage(pagerState.currentPage) }
                    }
                }
            }
        }

        val lifecycleOwner = LocalLifecycleOwner.current
        var isAppResumed by remember {
            mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }
        DisposableEffect(lifecycleOwner) {
            val obs = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> isAppResumed = true
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isAppResumed = false
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(obs)
            onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
        }
        val isHeroVisible by remember(homeListState) {
            derivedStateOf { homeListState.firstVisibleItemIndex == 0 }
        }

        LaunchedEffect(
            pagerState,
            activeHeroSlides.size,
            activeHeroSettings.autoRotate,
            activeHeroSettings.autoRotateSeconds,
            lastHeroDragEndMs,
            isHeroVisible,
            isAppResumed
        ) {
            val sec = activeHeroSettings.autoRotateSeconds
            if (!isLooping || !activeHeroSettings.autoRotate || sec <= 0 || !isHeroVisible || !isAppResumed) {
                return@LaunchedEffect
            }
            while (isActive) {
                delay(sec * 1000L)
                if (!isDraggingHero && !pagerState.isScrollInProgress && isHeroVisible && isAppResumed) {
                    runCatching { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                }
            }
        }

        val currentActualIndex = if (isLooping) {
            heroItemIndexForPage(pagerState.currentPage, activeHeroSlides.size, originPage)
        } else {
            pagerState.currentPage.coerceIn(0, activeHeroSlides.lastIndex)
        }

        LaunchedEffect(activeHeroSlides, showHeroTitleLogos) {
            if (!showHeroTitleLogos || activeHeroSlides.isEmpty()) return@LaunchedEffect
            val initialPairs = activeHeroSlides.take(5).mapNotNull { it.toLogoLookupPair() }
            if (initialPairs.isNotEmpty()) {
                actions.onResolveHeroClearLogos(initialPairs)
            }
        }

        LaunchedEffect(currentActualIndex, activeHeroSlides, showHeroTitleLogos) {
            if (!showHeroTitleLogos || activeHeroSlides.isEmpty()) return@LaunchedEffect
            val count = activeHeroSlides.size
            val indices = buildList {
                add(currentActualIndex)
                if (count > 1) {
                    add((currentActualIndex + 1) % count)
                    add((currentActualIndex - 1 + count) % count)
                }
                if (count > 2) add((currentActualIndex + 2) % count)
                if (count > 3) add((currentActualIndex + 3) % count)
            }.distinct()
            val lookupPairs = indices.mapNotNull { idx ->
                activeHeroSlides.getOrNull(idx)?.toLogoLookupPair()
            }
            if (lookupPairs.isNotEmpty()) {
                actions.onResolveHeroClearLogos(lookupPairs)
            }
        }

        LaunchedEffect(currentActualIndex, activeHeroSlides, activeAllMedia, heroClearLogos, showHeroTitleLogos, heroBannerW, heroBannerH) {
            if (activeHeroSlides.isEmpty()) return@LaunchedEffect
            val slideCount = activeHeroSlides.size
            val targetIndices = (
                (0 until minOf(5, slideCount)).toList() +
                    listOf(
                        currentActualIndex,
                        (currentActualIndex + 1) % slideCount,
                        (currentActualIndex - 1 + slideCount) % slideCount,
                        (currentActualIndex + 2) % slideCount
                    )
                ).distinct()
            val imageLoader = SingletonImageLoader.get(heroContext)
            val prefLang = PreferenceManager.cachedPreferredTitleLanguage
            // Match HeroLogoOrTitle exact bounds (720 x 58.dp) so every swipe hits RAM cache on Frame 0
            val logoW = 720
            val logoH = with(density) { 58.dp.roundToPx() }.coerceIn(120, 360)
            targetIndices.forEach { idx ->
                val slide = activeHeroSlides.getOrNull(idx) ?: return@forEach
                val localItem = when (slide) {
                    is HomeHeroSlide.LocalSlide -> slide.item
                    is HomeHeroSlide.TrendingSlide -> ArtworkModelResolver.findLibraryMatch(
                        library = activeAllMedia,
                        mediaType = slide.item.mediaType,
                        anilistId = slide.item.anilistId,
                        malId = slide.item.malId,
                        tmdbId = slide.item.tmdbId,
                        imdbId = slide.item.imdbId,
                        vndbId = slide.item.vndbId,
                        steamAppId = slide.item.steamAppId,
                        comicVineId = slide.item.comicVineId,
                        metronId = slide.item.metronId,
                        openLibraryId = slide.item.openLibraryId,
                        fanficWorkId = slide.item.fanficWorkId,
                        fanficSourceUrl = slide.item.fanficSourceUrl,
                        title = slide.item.title,
                        nativeTitle = slide.item.nativeTitle
                    )
                }
                val bannerModel: Any? = if (localItem != null) {
                    ArtworkModelResolver.toHeroBackdropModel(ArtworkModelResolver.preferredBanner(localItem))
                } else {
                    (slide as? HomeHeroSlide.TrendingSlide)?.item?.bannerUrl?.takeIf {
                        it.isNotBlank() && it != slide.item.coverUrl && !ArtworkModelResolver.isAutoScreenshotUrl(it)
                    }?.let { LosslessCoverMapper.toHeroBackdropUrl(it) }
                }
                val posterModel: Any? = if (localItem != null) {
                    ArtworkModelResolver.toCoilModel(ArtworkModelResolver.preferredCover(localItem), preferGridThumbnail = true)
                } else {
                    (slide as? HomeHeroSlide.TrendingSlide)?.item?.coverUrl?.let {
                        ArtworkModelResolver.toCoilModel(it, preferGridThumbnail = true)
                    }
                }
                val logoUrl = if (!showHeroTitleLogos) null else (
                    heroClearLogos[slide.logoCacheKey()]
                        ?: localItem?.clearartUrl?.takeIf {
                            it.isNotBlank() && (!it.contains("thetvdb.com") || prefLang == PreferredTitleLanguage.NATIVE)
                        }
                )
                bannerModel?.let { model ->
                    imageLoader.enqueue(
                        buildBoundedArtworkRequest(
                            context = heroContext,
                            model = model,
                            widthPx = heroBannerW,
                            heightPx = heroBannerH,
                            scale = Scale.FILL,
                            allowHardware = perf.hardwareBitmaps,
                            crossfade = false
                        )
                    )
                    val hasManualFraming = localItem != null && (
                        kotlin.math.abs(localItem.bannerFocalX) > 0.01f ||
                            kotlin.math.abs(localItem.bannerFocalY) > 0.01f ||
                            kotlin.math.abs(localItem.bannerZoom - 1f) > 0.01f
                        )
                    if (!hasManualFraming) {
                        val focusKey = (model as? String) ?: (model as? File)?.absolutePath
                        launch(kotlinx.coroutines.Dispatchers.IO) {
                            prefetchBackdropFocus(heroContext, model, focusKey)
                        }
                    }
                }
                posterModel?.let { model ->
                    imageLoader.enqueue(
                        buildBoundedArtworkRequest(
                            context = heroContext,
                            model = model,
                            widthPx = heroPosterW,
                            heightPx = heroPosterH,
                            scale = Scale.FILL,
                            allowHardware = perf.hardwareBitmaps,
                            crossfade = false
                        )
                    )
                }
                logoUrl?.let { url ->
                    val logoKey = if (url == PreferenceManager.cachedLastHeroLogoUrl) {
                        "hero_logo_0:$url"
                    } else {
                        "hero_logo:$url"
                    }
                    imageLoader.enqueue(
                        buildBoundedArtworkRequest(
                            context = heroContext,
                            model = url,
                            widthPx = logoW,
                            heightPx = logoH,
                            scale = Scale.FIT,
                            allowHardware = perf.hardwareBitmaps,
                            crossfade = false,
                            memoryCacheKey = logoKey
                        )
                    )
                }
            }
        }

        LaunchedEffect(currentActualIndex, activeHeroSlides, activeHeroSettings.showRatings) {
            if (!activeHeroSettings.showRatings || activeHeroSlides.isEmpty()) return@LaunchedEffect
            val count = activeHeroSlides.size
            val targetIndices = buildList {
                add(currentActualIndex)
                if (count > 1) {
                    add((currentActualIndex + 1) % count)
                    add((currentActualIndex - 1 + count) % count)
                }
                if (count > 2) add((currentActualIndex + 2) % count)
                if (count > 3) add((currentActualIndex + 3) % count)
            }.distinct()
            targetIndices.forEach { targetIdx ->
                when (val targetSlide = activeHeroSlides.getOrNull(targetIdx)) {
                    is HomeHeroSlide.LocalSlide -> actions.onPrefetchLocalHeroRatings(targetSlide.item)
                    is HomeHeroSlide.TrendingSlide -> {
                        val match = ArtworkModelResolver.findLibraryMatch(
                            library = activeAllMedia,
                            mediaType = targetSlide.item.mediaType,
                            anilistId = targetSlide.item.anilistId,
                            malId = targetSlide.item.malId,
                            tmdbId = targetSlide.item.tmdbId,
                            imdbId = targetSlide.item.imdbId,
                            vndbId = targetSlide.item.vndbId,
                            steamAppId = targetSlide.item.steamAppId,
                            comicVineId = targetSlide.item.comicVineId,
                            metronId = targetSlide.item.metronId,
                            openLibraryId = targetSlide.item.openLibraryId,
                            title = targetSlide.item.title,
                            nativeTitle = targetSlide.item.nativeTitle
                        )
                        if (match != null) actions.onPrefetchLocalHeroRatings(match)
                        else actions.onPrefetchSearchHeroRatings(targetSlide.item)
                    }
                    null -> Unit
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val rAlpha = heroRefreshAlpha()
                    alpha = rAlpha
                    val rScale = 0.99f + 0.01f * rAlpha
                    scaleX = rScale
                    scaleY = rScale
                }
                .homeHeroPagerGesture(
                    pagerState = pagerState,
                    itemCount = activeHeroSlides.size,
                    coroutineScope = scope,
                    onDragStateChanged = { dragging ->
                        isDraggingHero = dragging
                        if (!dragging) {
                            lastHeroDragEndMs = System.currentTimeMillis()
                        }
                    }
                )
        ) {
            val heroWidthPx = with(density) { maxWidth.toPx() }
            val visibleLayers = if (animateHero) {
                heroVisibleLayers(pagerState, activeHeroSlides.size, originPage)
            } else {
                listOf(HeroPageLayer(currentActualIndex, 1f, 0f))
            }
            // Atomic single-pass slide resolution: Backdrop, Cover, Status, Ratings, and Logo
            // always bind to the exact same ResolvedHomeHeroSlide instance.
            val resolvedVisibleLayers = ArrayList<Pair<HeroPageLayer, ResolvedHomeHeroSlide>>(visibleLayers.size)
            for (layer in visibleLayers) {
                val slide = activeHeroSlides.getOrNull(layer.itemIndex) ?: continue
                val resolved = androidx.compose.runtime.key(slide.slideKey()) {
                    rememberResolvedHomeHeroSlide(
                        slide = slide,
                        allMedia = activeAllMedia,
                        heroMultiRatingsCache = activeHeroRatingsCache,
                        heroSettings = activeHeroSettings,
                        showHeroTitleLogos = showHeroTitleLogos,
                        heroClearLogos = heroClearLogos,
                        inFlightHeroLogoKeys = inFlightHeroLogoKeys,
                        resolvedEmptyHeroLogoKeys = resolvedEmptyHeroLogoKeys
                    )
                }
                resolvedVisibleLayers.add(layer to resolved)
            }
            val activeSlideIndex = visibleLayers.lastOrNull()?.itemIndex ?: currentActualIndex
            val activeSlide = activeHeroSlides.getOrNull(activeSlideIndex)
            val activeSlideKey = activeSlide?.slideKey()
            LaunchedEffect(activeSlideKey) {
                if (!activeSlideKey.isNullOrBlank()) {
                    onUpdateLastVisibleHeroKey(activeSlideKey)
                }
            }
            val activeLibMatch = remember(activeSlide, activeAllMedia) {
                when (activeSlide) {
                    is HomeHeroSlide.LocalSlide -> activeSlide.item
                    is HomeHeroSlide.TrendingSlide -> ArtworkModelResolver.findLibraryMatch(
                        library = activeAllMedia,
                        mediaType = activeSlide.item.mediaType,
                        anilistId = activeSlide.item.anilistId,
                        malId = activeSlide.item.malId,
                        tmdbId = activeSlide.item.tmdbId,
                        imdbId = activeSlide.item.imdbId,
                        vndbId = activeSlide.item.vndbId,
                        steamAppId = activeSlide.item.steamAppId,
                        comicVineId = activeSlide.item.comicVineId,
                        metronId = activeSlide.item.metronId,
                        openLibraryId = activeSlide.item.openLibraryId,
                        title = activeSlide.item.title,
                        nativeTitle = activeSlide.item.nativeTitle
                    )
                    null -> null
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (animateHero) Modifier.heroStretchHeight(heroHeightDp, pullStretchPx)
                        else Modifier.height(heroHeightDp)
                    )
                    .clipToBounds()
                    .clickable(
                        enabled = activeSlide != null,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        if (isDraggingHero || System.currentTimeMillis() - lastHeroDragEndMs <= 280L) {
                            return@clickable
                        }
                        if (activeLibMatch != null) {
                            val heroLibraryIds = activeHeroSlides.mapNotNull { s ->
                                (s as? HomeHeroSlide.LocalSlide)?.item?.id
                            }.distinct()
                            if (heroLibraryIds.size > 1 && activeLibMatch.id in heroLibraryIds) {
                                com.omnitrack.app.ui.screens.detail.ActiveSiblingHolder.setSiblings(heroLibraryIds)
                            }
                            actions.onItemClick(activeLibMatch.id)
                        } else if (activeSlide is HomeHeroSlide.TrendingSlide) {
                            actions.onPreviewSearchItem(activeSlide.item)
                        }
                    }
            ) {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = false,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = 0.01f }
                ) {
                    Box(modifier = Modifier.fillMaxSize())
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(heroHeightDp)
                        .then(if (animateHero) Modifier.heroStretchZoom(pullStretchPx) else Modifier)
                ) {
                    resolvedVisibleLayers.forEach { (layer, resolved) ->
                        androidx.compose.runtime.key(resolved.slideKey) {
                            ChimanewHeroBackdropLayer(
                                data = resolved,
                                heroSettings = activeHeroSettings,
                                visibility = layer.visibility,
                                pageOffset = layer.offset,
                                heroWidthPx = heroWidthPx,
                                heroBannerW = heroBannerW,
                                heroBannerH = heroBannerH,
                                animateHero = animateHero,
                                scrollOffsetPx = heroScrollPx
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(AmoledBlack.copy(alpha = 0.65f), Color.Transparent)
                            )
                        )
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.40f to Color.Transparent,
                                0.80f to AmoledBlack.copy(alpha = 0.86f),
                                1.0f to AmoledBlack
                            )
                        )
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, bottom = 28.dp),
                    contentAlignment = Alignment.BottomStart
                ) {
                    resolvedVisibleLayers.forEach { (layer, resolved) ->
                        androidx.compose.runtime.key(resolved.slideKey) {
                            if (layer.itemIndex == 0 && !resolved.isResolvingLogo) {
                                val snapBanner = (resolved.authenticBannerModel ?: resolved.posterModel)?.toString()
                                val snapLogo = resolved.heroClearLogoUrl.orEmpty()
                                LaunchedEffect(resolved.slideKey, snapBanner, snapLogo) {
                                    if (!snapBanner.isNullOrBlank()) {
                                        actions.onSaveLastHeroSnapshot(snapBanner, snapLogo)
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        val sPx = heroScrollPx()
                                        alpha = layer.visibility * heroScrollForegroundAlpha(sPx, heroHeightPx)
                                        translationX = if (animateHero) -layer.offset * heroWidthPx * HERO_CONTENT_PARALLAX else 0f
                                        translationY = if (animateHero) -sPx * 0.10f else 0f
                                    }
                            ) {
                                ChimanewHeroForegroundRow(
                                    data = resolved,
                                    heroSettings = activeHeroSettings,
                                    showHeroTitleLogos = showHeroTitleLogos,
                                    hiddenSources = hiddenRatingSourcesMap[resolved.ratingKey] ?: emptySet()
                                )
                            }
                        }
                    }
                }

                if (isLooping && activeHeroSettings.slideCount > 0 && activeHeroSlides.size <= 15) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp)
                            .graphicsLayer {
                                alpha = heroScrollForegroundAlpha(heroScrollPx(), heroHeightPx)
                            },
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(activeHeroSlides.size) { index ->
                            val activeFraction = visibleLayers
                                .firstOrNull { it.itemIndex == index }
                                ?.visibility ?: 0f
                            Box(
                                modifier = Modifier
                                    .clickable {
                                        scope.launch {
                                            runCatching {
                                                pagerState.animateScrollToPage(
                                                    heroPageForItem(pagerState.currentPage, index, activeHeroSlides.size, originPage)
                                                )
                                            }
                                        }
                                    }
                                    .width((6f + 14f * activeFraction).dp)
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (activeFraction > 0.5f) AccentGold.copy(alpha = 0.45f + 0.55f * activeFraction)
                                        else Color.White.copy(alpha = 0.35f + 0.50f * activeFraction)
                                    )
                            )
                        }
                    }
                }
            }
        }
    } else if (!isInitialLoading && (activeHeroSettings.heroSource != HomeHeroSource.TRENDING || trendingItemsNotEmpty)) {
        EmptyHomeHeroCard(onDiscoverClick = actions.onNavigateToDiscover)
    } else {
        val cachedBanner = remember { PreferenceManager.cachedLastHeroBannerUrl }
        val cachedLogo = remember { PreferenceManager.cachedLastHeroLogoUrl }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(heroHeightDp)
                .background(AmoledBlack)
        ) {
            if (cachedBanner.isNotBlank()) {
                val snapModel = remember(cachedBanner) {
                    ArtworkModelResolver.toHeroBackdropModel(cachedBanner) ?: cachedBanner
                }
                val snapFocusState = rememberBackdropFocusState(cacheKey = cachedBanner, enabled = true)
                val snapRequest = rememberBoundedArtworkRequest(
                    model = snapModel,
                    widthPx = heroBannerW,
                    heightPx = heroBannerH,
                    scale = Scale.FILL,
                    allowHardware = perf.hardwareBitmaps,
                    crossfade = false,
                    memoryCacheKey = "hero_slide_0:$cachedBanner"
                )
                AsyncImage(
                    model = snapRequest ?: snapModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = snapFocusState.focusedAlignment(Alignment.Center),
                    onSuccess = { state -> snapFocusState.onImageLoaded(state.result.image) },
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.25f),
                                0.55f to Color.Black.copy(alpha = 0.45f),
                                1.0f to AmoledBlack
                            )
                        )
                )
                if (showHeroTitleLogos && cachedLogo.isNotBlank()) {
                    val snapLogoH = with(density) { 58.dp.roundToPx() }.coerceIn(120, 360)
                    val snapLogoRequest = rememberBoundedArtworkRequest(
                        model = cachedLogo,
                        widthPx = 720,
                        heightPx = snapLogoH,
                        scale = Scale.FIT,
                        allowHardware = perf.hardwareBitmaps,
                        crossfade = false,
                        memoryCacheKey = "hero_logo_0:$cachedLogo"
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 146.dp, end = 18.dp, bottom = 58.dp)
                    ) {
                        AsyncImage(
                            model = snapLogoRequest ?: cachedLogo,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.BottomStart,
                            modifier = Modifier
                                .fillMaxWidth(0.92f)
                                .heightIn(max = 58.dp)
                        )
                    }
                }
            }
        }
    }
}

