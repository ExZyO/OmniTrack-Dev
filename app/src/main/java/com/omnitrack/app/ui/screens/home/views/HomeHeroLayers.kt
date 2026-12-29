package com.omnitrack.app.ui.screens.home.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.crossfade
import coil3.size.Scale
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.artwork.CoverAutoHealManager
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.artwork.toExternalCoverHealRequest
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.HomeHeroSettings
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.data.preferences.heroRatingsCacheKey
import com.omnitrack.app.ui.components.EditorialTypographicCover
import com.omnitrack.app.ui.components.FanficTypographicCover
import com.omnitrack.app.ui.components.rememberBoundedArtworkRequest
import com.omnitrack.app.ui.components.resolveEditorialCoverBadge
import com.omnitrack.app.ui.components.shouldUseEditorialCoverFallback
import com.omnitrack.app.ui.components.focusedAlignment
import com.omnitrack.app.ui.components.HERO_BACKGROUND_PARALLAX
import com.omnitrack.app.ui.components.LocalPerformanceSettings
import com.omnitrack.app.ui.components.rememberBackdropFocusState
import com.omnitrack.app.ui.components.heroBackgroundOverscan
import com.omnitrack.app.ui.components.heroScrollBackdropAlpha
import com.omnitrack.app.ui.components.heroScrollBackdropScale
import com.omnitrack.app.ui.theme.AccentGold
import java.io.File

@Composable
internal fun rememberResolvedHomeHeroSlide(
    slide: HomeHeroSlide,
    allMedia: List<MediaCardSummary>,
    heroMultiRatingsCache: Map<String, CachedMultiRatings>,
    heroSettings: HomeHeroSettings,
    showHeroTitleLogos: Boolean = false,
    heroClearLogos: Map<String, String> = emptyMap(),
    inFlightHeroLogoKeys: Set<String> = emptySet(),
    resolvedEmptyHeroLogoKeys: Set<String> = emptySet()
): ResolvedHomeHeroSlide {
    val localItem: MediaCardSummary? = remember(slide, allMedia) {
        when (slide) {
            is HomeHeroSlide.LocalSlide -> slide.item
            is HomeHeroSlide.TrendingSlide -> ArtworkModelResolver.findLibraryMatch(
                library = allMedia,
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
    }
    return if (localItem != null) {
        val preferredCoverUrl = ArtworkModelResolver.preferredCover(localItem)
        val healedCover = CoverAutoHealManager.rememberHealedCoverUrl(
            url1 = preferredCoverUrl,
            url2 = localItem.coverUrl,
            itemKey = CoverAutoHealManager.itemKeyForSummary(localItem)
        )
        val coverModel: Any? = remember(healedCover, localItem.customCoverPath, localItem.customBannerPath, localItem.artworkRole, localItem.coverUrl, localItem.bannerUrl) {
            healedCover?.takeIf { it.isNotBlank() }?.let { ArtworkModelResolver.toCoilModel(it, preferGridThumbnail = true) ?: it }
                ?: ArtworkModelResolver.toCoilModel(preferredCoverUrl, preferGridThumbnail = true)
        }
        val authenticBannerModel = remember(localItem.customBannerPath, localItem.bannerUrl, localItem.artworkRole, localItem.customCoverPath, localItem.coverUrl) {
            ArtworkModelResolver.toHeroBackdropModel(ArtworkModelResolver.preferredBanner(localItem))
        }
        val remainingCount = remember(localItem.totalProgress, localItem.currentProgress, localItem.mediaType) {
            val tot = localItem.totalProgress?.toInt() ?: 0
            val cur = localItem.currentProgress.toInt()
            if (localItem.mediaType != MediaType.GAME && localItem.mediaType != MediaType.VISUAL_NOVEL && tot > cur) {
                (tot - cur).coerceAtLeast(0)
            } else 0
        }
        val progressLabel = remember(localItem) { formatConciseProgress(localItem) }
        val cachedRatings = heroMultiRatingsCache[heroRatingsCacheKey(localItem.id, localItem.mediaType, localItem.title)]
        val prefLang = PreferenceManager.cachedPreferredTitleLanguage
        val logoKey = slide.logoCacheKey()
        val resolvedLogo = if (!showHeroTitleLogos) null else (
            heroClearLogos[logoKey]
                ?: localItem.clearartUrl?.takeIf {
                    it.isNotBlank() && (!it.contains("thetvdb.com") || prefLang == PreferredTitleLanguage.NATIVE)
                }
        )
        val resolvingLogo = showHeroTitleLogos &&
            resolvedLogo.isNullOrBlank() &&
            (logoKey in inFlightHeroLogoKeys || (slide.toLogoLookupPair() != null && logoKey !in resolvedEmptyHeroLogoKeys))
        ResolvedHomeHeroSlide(
            slideKey = slide.slideKey(),
            logoCacheKey = logoKey,
            title = localItem.title,
            heroClearLogoUrl = resolvedLogo,
            isResolvingLogo = resolvingLogo,
            categoryBadge = "${localItem.mediaType.displayName.uppercase()} \u00B7 ${localItem.status.labelFor(localItem.mediaType).uppercase()}",
            posterModel = coverModel,
            posterFallback = if (localItem.mediaType == MediaType.FANFICTION && coverModel == null) {
                {
                    FanficTypographicCover(
                        title = localItem.title,
                        author = localItem.bookAuthor,
                        primaryFandom = localItem.fanficPrimaryFandom,
                        sourceSite = localItem.fanficSourceSite,
                        ratingCode = localItem.fanficRating,
                        wordCount = localItem.fanficWordCount,
                        isCrossover = localItem.fanficIsCrossover,
                        compact = true,
                        isBlurred = false
                    )
                }
            } else if (coverModel == null && shouldUseEditorialCoverFallback(
                    mediaType = localItem.mediaType,
                    isCustomEntry = localItem.isCustomEntry,
                    localEpubUri = localItem.localEpubUri,
                    platform = localItem.platform
                )
            ) {
                {
                    EditorialTypographicCover(
                        title = localItem.title,
                        author = localItem.bookAuthor,
                        badgeLabel = resolveEditorialCoverBadge(
                            mediaType = localItem.mediaType,
                            isCustomEntry = localItem.isCustomEntry,
                            localEpubUri = localItem.localEpubUri,
                            platform = localItem.platform
                        ),
                        footerLabel = localItem.mediaType.displayName,
                        compact = true
                    )
                }
            } else null,
            authenticBannerModel = authenticBannerModel,
            forceCoverBackdrop = localItem.mediaType == MediaType.BOOK && !ArtworkModelResolver.isBannerDisabled(localItem),
            bannerFocalX = localItem.bannerFocalX,
            bannerFocalY = localItem.bannerFocalY,
            bannerZoom = localItem.bannerZoom,
            bannerBlurDp = heroSettings.resolveBannerBlurDp(localItem.mediaType),
            userRating = localItem.userRating,
            communityScore = localItem.communityScore,
            imdbScore = localItem.imdbScore,
            rtScore = localItem.rtScore,
            metacriticScore = localItem.metacriticScore,
            traktScore = localItem.traktScore,
            audienceScore = localItem.audienceScore,
            cachedRatings = cachedRatings,
            mediaType = localItem.mediaType,
            hasAnilist = localItem.anilistId != null,
            hasMal = localItem.malId != null,
            hasTmdb = localItem.tmdbId != null,
            hasVndb = localItem.vndbId != null,
            hasBangumi = localItem.bangumiId != null,
            hasIgdb = localItem.igdbId != null,
            hasSteam = localItem.steamAppId != null,
            progressLabel = progressLabel,
            remainingCount = remainingCount,
            ratingKey = PreferenceManager.ratingVisibilityKey(localItem),
            localMediaId = localItem.id,
            rawCoverUrl = localItem.customCoverPath ?: localItem.coverUrl
        )
    } else {
        val item = (slide as HomeHeroSlide.TrendingSlide).item
        val healedCover = CoverAutoHealManager.rememberHealedCoverUrl(
            url1 = item.coverUrl,
            itemKey = CoverAutoHealManager.itemKeyForSearchItem(item)
        )
        val coverModel: Any? = remember(healedCover, item.coverUrl) {
            healedCover?.takeIf { it.isNotBlank() }?.let { ArtworkModelResolver.toCoilModel(it, preferGridThumbnail = true) ?: it }
                ?: ArtworkModelResolver.toCoilModel(item.coverUrl, preferGridThumbnail = true)
        }
        val authenticBannerModel = remember(item.bannerUrl, item.coverUrl) {
            item.bannerUrl?.takeIf {
                it.isNotBlank() && it != item.coverUrl && !ArtworkModelResolver.isAutoScreenshotUrl(it)
            }?.let { LosslessCoverMapper.toHeroBackdropUrl(it) }
        }
        val progressHint = remember(item) {
            listOfNotNull(item.releaseYear, item.bookAuthor).joinToString(" \u00B7 ")
        }
        val cachedRatings = heroMultiRatingsCache[heroRatingsCacheKey(null, item.mediaType, item.title)]
        val logoKey = slide.logoCacheKey()
        val resolvedLogo = if (!showHeroTitleLogos) null else heroClearLogos[logoKey]
        val resolvingLogo = showHeroTitleLogos &&
            resolvedLogo.isNullOrBlank() &&
            (logoKey in inFlightHeroLogoKeys || (slide.toLogoLookupPair() != null && logoKey !in resolvedEmptyHeroLogoKeys))
        ResolvedHomeHeroSlide(
            slideKey = slide.slideKey(),
            logoCacheKey = logoKey,
            title = item.title,
            heroClearLogoUrl = resolvedLogo,
            isResolvingLogo = resolvingLogo,
            categoryBadge = "TRENDING \u00B7 ${item.mediaType.displayName.uppercase()}",
            posterModel = coverModel,
            posterFallback = if (item.mediaType == MediaType.FANFICTION && coverModel == null) {
                {
                    FanficTypographicCover(
                        title = item.title,
                        author = item.bookAuthor,
                        primaryFandom = item.fanficPrimaryFandom,
                        sourceSite = item.fanficSourceSite,
                        ratingCode = item.fanficRating,
                        wordCount = item.fanficWordCount,
                        isCrossover = item.fanficIsCrossover,
                        compact = true,
                        isBlurred = false
                    )
                }
            } else null,
            authenticBannerModel = authenticBannerModel,
            forceCoverBackdrop = item.mediaType == MediaType.BOOK,
            bannerFocalX = 0f,
            bannerFocalY = 0f,
            bannerZoom = 1f,
            bannerBlurDp = heroSettings.resolveBannerBlurDp(item.mediaType),
            userRating = null,
            communityScore = item.communityScore,
            cachedRatings = cachedRatings,
            mediaType = item.mediaType,
            hasAnilist = item.anilistId != null,
            hasMal = item.malId != null,
            hasTmdb = item.tmdbId != null,
            hasVndb = item.vndbId != null,
            hasBangumi = item.bangumiId != null,
            hasIgdb = false,
            hasSteam = item.steamAppId != null,
            progressLabel = progressHint,
            remainingCount = 0,
            ratingKey = PreferenceManager.ratingVisibilityKeyForSearch(item),
            rawCoverUrl = item.coverUrl,
            externalHealRequest = if (item.mediaType != MediaType.FANFICTION) {
                item.toExternalCoverHealRequest(item.coverUrl)
            } else null
        )
    }
}

@Composable
internal fun ChimanewHeroBackdropLayer(
    data: ResolvedHomeHeroSlide,
    heroSettings: HomeHeroSettings,
    visibility: Float,
    pageOffset: Float,
    heroWidthPx: Float,
    heroBannerW: Int,
    heroBannerH: Int,
    animateHero: Boolean,
    scrollOffsetPx: () -> Float
) {
    val context = LocalContext.current
    val perf = LocalPerformanceSettings.current
    val overscanScale = if (animateHero) heroBackgroundOverscan(pageOffset) else 1f
    if (data.authenticBannerModel != null) {
        val baseAlpha = if (heroSettings.dimBanner) 0.56f else 0.94f
        val hasManualFraming = kotlin.math.abs(data.bannerFocalX) > 0.01f ||
            kotlin.math.abs(data.bannerFocalY) > 0.01f ||
            kotlin.math.abs(data.bannerZoom - 1f) > 0.01f
        val focusKey = (data.authenticBannerModel as? String) ?: (data.authenticBannerModel as? File)?.absolutePath
        val focusState = rememberBackdropFocusState(cacheKey = focusKey, enabled = !hasManualFraming)
        // Match both URL strings AND cached local File paths against the pre-warmed startup hero snapshot key.
        val rawBannerKey = (data.authenticBannerModel as? File)?.absolutePath
            ?: (data.authenticBannerModel as? String)?.trim()
        val bannerRequest = rememberBoundedArtworkRequest(
            model = data.authenticBannerModel,
            widthPx = heroBannerW,
            heightPx = heroBannerH,
            scale = Scale.FILL,
            allowHardware = perf.hardwareBitmaps,
            crossfade = false,
            memoryCacheKey = if (!rawBannerKey.isNullOrBlank() && rawBannerKey == PreferenceManager.cachedLastHeroBannerUrl) {
                "hero_slide_0:$rawBannerKey"
            } else null
        )
        val effectiveAlignment = if (hasManualFraming) {
            BiasAlignment(data.bannerFocalX.coerceIn(-1f, 1f), data.bannerFocalY.coerceIn(-1f, 1f))
        } else {
            focusState.focusedAlignment(Alignment.Center)
        }
        key(data.slideKey, data.authenticBannerModel) {
        AsyncImage(
            model = bannerRequest,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = effectiveAlignment,
            onSuccess = { state -> if (!hasManualFraming) focusState.onImageLoaded(state.result.image) },
            onError = { focusState.onImageFailed() },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val fx = data.bannerFocalX.coerceIn(-1f, 1f)
                    val fy = data.bannerFocalY.coerceIn(-1f, 1f)
                    val effZoom = data.bannerZoom.coerceIn(1f, 2.5f)
                    val sPx = scrollOffsetPx()
                    val scrollScale = if (animateHero) heroScrollBackdropScale(sPx) else 1f
                    val totalZoom = effZoom * overscanScale * scrollScale
                    scaleX = totalZoom
                    scaleY = totalZoom
                    translationX = -fx * size.width * (effZoom - 1f) * 0.5f -
                        (if (animateHero) pageOffset * heroWidthPx * HERO_BACKGROUND_PARALLAX else 0f)
                    translationY = -fy * size.height * (effZoom - 1f) * 0.5f +
                        (if (animateHero) sPx * 0.34f else 0f)
                    alpha = baseAlpha * visibility * heroScrollBackdropAlpha(sPx, size.height)
                }
                .then(if (data.bannerBlurDp > 0) Modifier.blur(data.bannerBlurDp.dp) else Modifier)
        )
        }
    } else if ((heroSettings.allowCroppedFallback || data.forceCoverBackdrop) && data.posterModel != null) {
        val baseAlpha = if (heroSettings.dimBanner) 0.56f else 0.94f
        val rawPosterKey = (data.posterModel as? File)?.absolutePath
            ?: (data.posterModel as? String)?.trim()
        val fallbackBannerRequest = rememberBoundedArtworkRequest(
            model = data.posterModel,
            widthPx = heroBannerW,
            heightPx = heroBannerH,
            scale = Scale.FILL,
            allowHardware = perf.hardwareBitmaps,
            crossfade = false,
            memoryCacheKey = if (!rawPosterKey.isNullOrBlank() && rawPosterKey == PreferenceManager.cachedLastHeroBannerUrl) {
                "hero_slide_0:$rawPosterKey"
            } else null
        )
        key(data.slideKey, data.posterModel) {
        AsyncImage(
            model = fallbackBannerRequest ?: data.posterModel,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            onError = {
                (data.posterModel as? String)?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { badUrl ->
                    (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.coverCache?.deleteCover(badUrl)
                }
                if (data.localMediaId != null && data.localMediaId > 0L) {
                    CoverAutoHealManager.requestHealLibraryCover(
                        context = context,
                        mediaId = data.localMediaId,
                        failedUrl = (data.posterModel as? String) ?: data.rawCoverUrl
                    )
                } else if (data.externalHealRequest != null) {
                    CoverAutoHealManager.requestHealExternalCover(
                        context = context,
                        request = data.externalHealRequest.copy(
                            failedUrl = (data.posterModel as? String) ?: data.rawCoverUrl ?: data.externalHealRequest.failedUrl
                        )
                    )
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val sPx = scrollOffsetPx()
                    val scrollScale = if (animateHero) heroScrollBackdropScale(sPx) else 1f
                    val totalZoom = overscanScale * scrollScale
                    scaleX = totalZoom
                    scaleY = totalZoom
                    translationX = if (animateHero) -pageOffset * heroWidthPx * HERO_BACKGROUND_PARALLAX else 0f
                    translationY = if (animateHero) sPx * 0.34f else 0f
                    alpha = baseAlpha * visibility * heroScrollBackdropAlpha(sPx, size.height)
                }
                .then(if (data.bannerBlurDp > 0) Modifier.blur(data.bannerBlurDp.dp) else Modifier)
        )
        }
    } else {
        val auraAlpha = if (heroSettings.dimBanner) 0.24f else 0.42f
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val sPx = scrollOffsetPx()
                    translationY = if (animateHero) sPx * 0.25f else 0f
                    alpha = visibility * heroScrollBackdropAlpha(sPx, size.height)
                }
        ) {
            drawRect(color = Color(0xFF0D0C0B))
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        AccentGold.copy(alpha = auraAlpha),
                        AccentGold.copy(alpha = auraAlpha * 0.30f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.82f, size.height * 0.24f),
                    radius = size.width * 0.88f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFB4692E).copy(alpha = auraAlpha * 0.55f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.16f, size.height * 0.72f),
                    radius = size.width * 0.72f
                )
            )
        }
    }
}

