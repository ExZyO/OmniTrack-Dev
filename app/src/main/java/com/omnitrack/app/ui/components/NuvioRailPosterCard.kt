package com.omnitrack.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.artwork.CoverAutoHealManager
import com.omnitrack.app.data.artwork.ExternalCoverHealRequest
import com.omnitrack.app.util.AppLogger
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

/**
 * Unified crisp rail poster card used across Home, Discover, Recommendations,
 * Person filmography, and Network/Studio browse rails.
 * Defaults to a crisp 2:3 aspect ratio derived from [cardWidth] when [cardHeight] is unspecified,
 * and cleanly supports 1:1 square artwork (e.g. Audiobooks) when [cardHeight] == [cardWidth].
 */
@Composable
fun NuvioRailPosterCard(
    title: String,
    coverUrl: String?,
    subtitle: String? = null,
    rating: Float? = null,
    isUserRated: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 135.dp,
    cardHeight: Dp = Dp.Unspecified,
    cornerRadius: Dp = 14.dp,
    inLibraryBadge: Boolean = false,
    fallbackCoverUrl: String? = null,
    healMediaId: Long? = null,
    externalHealRequest: ExternalCoverHealRequest? = null,
    isFanfic: Boolean = false,
    fanficAuthor: String? = null,
    fanficFandom: String? = null,
    fanficSiteCode: String? = null,
    fanficRating: String? = null,
    fanficWordCount: Int? = null,
    fanficIsCrossover: Boolean = false,
    useEditorialFallback: Boolean = false,
    editorialBadge: String? = null,
    editorialFooter: String? = null
) {
    val resolvedHeight = if (cardHeight == Dp.Unspecified) cardWidth * 1.5f else cardHeight
    val perf = LocalPerformanceSettings.current
    val context = LocalContext.current
    val density = LocalDensity.current

    Column(
        modifier = modifier
            .width(cardWidth)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            modifier = Modifier
                .width(cardWidth)
                .height(resolvedHeight)
                .clip(RoundedCornerShape(cornerRadius))
                .background(DarkSurfaceElevated)
                .border(0.6.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(cornerRadius))
        ) {
            val healedCover = CoverAutoHealManager.rememberHealedCoverUrl(
                url1 = coverUrl,
                url2 = fallbackCoverUrl,
                itemKey = externalHealRequest?.let { CoverAutoHealManager.itemKey(it) }
            )
            val imageCandidates = remember(healedCover, coverUrl, fallbackCoverUrl, perf.downsampleGridCovers) {
                buildList {
                    fun addCandidate(raw: String?, preferGrid: Boolean) {
                        val model = ArtworkModelResolver.toCoilModel(raw, preferGridThumbnail = preferGrid)
                        if (model != null && !contains(model)) add(model)
                    }
                    fun addRawHttp(raw: String?) {
                        val trimmed = raw?.trim()?.takeIf {
                            it.startsWith("http://", ignoreCase = true) ||
                                it.startsWith("https://", ignoreCase = true)
                        } ?: return
                        if (!contains(trimmed)) add(trimmed)
                    }
                    addCandidate(healedCover, perf.downsampleGridCovers)
                    if (perf.downsampleGridCovers) {
                        addCandidate(healedCover, false)
                    }
                    addRawHttp(healedCover)
                    addCandidate(coverUrl, perf.downsampleGridCovers)
                    if (perf.downsampleGridCovers) {
                        addCandidate(coverUrl, false)
                    }
                    addRawHttp(coverUrl)
                    addCandidate(fallbackCoverUrl, perf.downsampleGridCovers)
                    if (perf.downsampleGridCovers) {
                        addCandidate(fallbackCoverUrl, false)
                    }
                    addRawHttp(fallbackCoverUrl)
                }
            }
            var attemptIndex by remember(imageCandidates) { mutableIntStateOf(0) }
            val imageModel = imageCandidates.getOrNull(attemptIndex)
            if (!isFanfic && imageModel == null && healedCover == null) {
                androidx.compose.runtime.LaunchedEffect(healMediaId, externalHealRequest, coverUrl) {
                    if (healMediaId != null && healMediaId > 0L) {
                        CoverAutoHealManager.requestHealLibraryCover(
                            context = context,
                            mediaId = healMediaId,
                            failedUrl = coverUrl
                        )
                    } else if (externalHealRequest != null) {
                        CoverAutoHealManager.requestHealExternalCover(
                            context = context,
                            request = externalHealRequest
                        )
                    }
                }
            }
            val railRequest = remember(imageModel, cardWidth, resolvedHeight, perf.hardwareBitmaps, perf.disableCardAnimations) {
                if (imageModel == null) null
                else {
                    val wPx = with(density) { cardWidth.roundToPx() }.coerceIn(180, 600)
                    val hPx = with(density) { resolvedHeight.roundToPx() }.coerceIn(220, 800)
                    ImageRequest.Builder(context)
                        .data(imageModel)
                        .size(wPx, hPx)
                        .scale(Scale.FILL)
                        .precision(Precision.INEXACT)
                        .allowHardware(perf.hardwareBitmaps)
                        .crossfade(!perf.disableCardAnimations)
                        .build()
                }
            }
            var unblurredByTap by remember(coverUrl, title) { androidx.compose.runtime.mutableStateOf(false) }
            val isBlurred = isFanfic && !unblurredByTap &&
                shouldBlurFanficCover(fanficRating, hasActualImageCover = imageModel != null)
            if (isFanfic && imageModel == null) {
                FanficTypographicCover(
                    title = title,
                    author = fanficAuthor,
                    primaryFandom = fanficFandom,
                    sourceSite = fanficSiteCode,
                    ratingCode = fanficRating,
                    wordCount = fanficWordCount,
                    isCrossover = fanficIsCrossover,
                    compact = true,
                    isBlurred = false
                )
            } else if (useEditorialFallback && imageModel == null) {
                EditorialTypographicCover(
                    title = title,
                    author = fanficAuthor,
                    badgeLabel = editorialBadge,
                    footerLabel = editorialFooter,
                    compact = true
                )
            } else if (imageModel != null) {
                AsyncImage(
                    model = railRequest ?: imageModel,
                    contentDescription = title,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (isBlurred) Modifier.blur(16.dp) else Modifier),
                    contentScale = ContentScale.Crop,
                    onError = { err ->
                        (imageModel as? String)?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { badUrl ->
                            (context.applicationContext as? OmniTrackApplication)?.coverCache?.deleteCover(badUrl)
                        }
                        if (attemptIndex + 1 < imageCandidates.size) {
                            attemptIndex += 1
                        } else {
                            if (healMediaId != null && healMediaId > 0L) {
                                CoverAutoHealManager.requestHealLibraryCover(
                                    context = context,
                                    mediaId = healMediaId,
                                    failedUrl = (imageModel as? String) ?: coverUrl
                                )
                            } else if (externalHealRequest != null && !isFanfic) {
                                CoverAutoHealManager.requestHealExternalCover(
                                    context = context,
                                    request = externalHealRequest.copy(
                                        failedUrl = (imageModel as? String) ?: coverUrl
                                    )
                                )
                            }
                            AppLogger.w(
                                "NuvioRailPosterCard",
                                "Failed loading cover for '$title' after ${imageCandidates.size} attempt(s): ${err.result.throwable.message}"
                            )
                        }
                    }
                )
                if (isBlurred) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.55f))
                            .clickable { unblurredByTap = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black.copy(alpha = 0.72f))
                                .border(0.8.dp, Color(0xFFF59E0B).copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "${com.omnitrack.app.data.model.FanficRating.fromRaw(fanficRating).label.uppercase()} \u00B7 TAP",
                                color = Color(0xFFFBBF24),
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.6.sp
                            )
                        }
                    }
                }
            }

            if (inLibraryBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(AmoledBlack.copy(alpha = 0.85f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "LIB",
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AccentGold,
                        letterSpacing = 0.4.sp
                    )
                }
            }

            // Rating badge overlay
            val hideTracker = LocalHideUnratedPosterRatings.current
            val hideUser = LocalHideUserPosterRatings.current
            val showRating = rating != null && rating > 0f && ((isUserRated && !hideUser) || (!isUserRated && !hideTracker))
            if (showRating) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(AmoledBlack.copy(alpha = 0.85f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "\u2605 ${com.omnitrack.app.ui.screens.detail.components.formatSmartRating(rating.toDouble())}",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentGold
                    )
                }
            }
        }

        // Title and Subtitle
        Text(
            text = title,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
