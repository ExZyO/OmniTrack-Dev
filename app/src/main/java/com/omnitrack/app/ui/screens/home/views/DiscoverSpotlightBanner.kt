package com.omnitrack.app.ui.screens.home.views

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.crossfade
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.artwork.CoverAutoHealManager
import com.omnitrack.app.data.artwork.toExternalCoverHealRequest
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.ui.components.FanficTypographicCover
import com.omnitrack.app.ui.components.HeroLogoOrTitle
import com.omnitrack.app.ui.screens.detail.components.formatSmartRating
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

internal fun buildSpotlightCandidates(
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
internal fun DiscoverSpotlightBanner(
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
