package com.omnitrack.app.ui.screens.home.views

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.crossfade
import coil3.size.Scale
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.ContinueTrackingStyle
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.ui.components.EditorialTypographicCover
import com.omnitrack.app.ui.components.FanficTypographicCover
import com.omnitrack.app.ui.components.rememberBoundedArtworkRequest
import com.omnitrack.app.ui.components.resolveEditorialCoverBadge
import com.omnitrack.app.ui.components.shouldUseEditorialCoverFallback
import com.omnitrack.app.ui.components.LocalPerformanceSettings
import kotlin.math.roundToInt
import com.omnitrack.app.ui.components.glassCardDepth
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
internal fun HomeShelfHeader(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = if (!actionLabel.isNullOrBlank()) 10.dp else 0.dp)) {
            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = if (subtitle.isNullOrBlank()) 1 else 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    color = TextSecondary.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!actionLabel.isNullOrBlank() && onActionClick != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onActionClick)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = actionLabel,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AccentGold,
                    maxLines = 1,
                    softWrap = false
                )
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ContinueTrackingCard(
    item: MediaCardSummary,
    style: ContinueTrackingStyle,
    posterStyle: PosterCardStyle = PosterCardStyle(),
    coverScale: Float = 1f,
    posterWidthDp: Dp = 114.dp,
    showQuickPlus: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onQuickProgress: () -> Unit
) {
    val perf = LocalPerformanceSettings.current
    val density = LocalDensity.current
    val coverModel = remember(item.customCoverPath, item.customBannerPath, item.artworkRole, item.coverUrl, item.bannerUrl) {
        ArtworkModelResolver.toCoilModel(ArtworkModelResolver.preferredCover(item), preferGridThumbnail = true)
    }
    val bannerModel = remember(item.customBannerPath, item.bannerUrl, item.artworkRole, item.customCoverPath, item.coverUrl) {
        ArtworkModelResolver.toHeroBackdropModel(ArtworkModelResolver.preferredBanner(item))
    }
    val hasWideBanner = bannerModel != null
    val progressLabel = remember(item) { formatConciseProgress(item) }
    val fraction = remember(item) { computeProgressFraction(item) }
    val badgeText = progressLabel.ifBlank { item.mediaType.displayName }
    val applyDepth = !perf.disableCardDepthEffects && posterStyle.cardDepthEnabled && posterStyle.cardDepthContinueWatchingEnabled

    when (style) {
        ContinueTrackingStyle.CARD -> {
            // Option A Frameless Editorial 16:9 Artwork + Clean Label Below
            val artShape = RoundedCornerShape(8.dp)
            val cardWidth = (224f * coverScale).roundToInt().coerceIn(168, 330).dp
            Column(
                modifier = Modifier
                    .width(cardWidth)
                    .combinedClickable(onClick = onClick, onLongClick = onLongClick),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(artShape)
                        .background(Color.White.copy(alpha = 0.05f))
                        .glassCardDepth(
                            shape = artShape,
                            edgeStrength = posterStyle.cardDepthEdgeStrength.toFloat(),
                            sheenStrength = posterStyle.cardDepthSheenStrength.toFloat(),
                            edgeCoverage = posterStyle.cardDepthEdgeCoverage.toFloat(),
                            enabled = applyDepth
                        )
                        .then(
                            if (!applyDepth) Modifier.border(0.5.dp, Color.White.copy(alpha = 0.08f), artShape) else Modifier
                        )
                ) {
                    val cardArtModel = bannerModel ?: coverModel
                    val cardW = with(density) { cardWidth.roundToPx() }.coerceIn(360, 960)
                    val cardH = (cardW * 9f / 16f).roundToInt().coerceIn(200, 540)
                    val cardArtRequest = rememberBoundedArtworkRequest(
                        model = cardArtModel,
                        widthPx = cardW,
                        heightPx = cardH,
                        scale = Scale.FILL,
                        allowHardware = perf.hardwareBitmaps,
                        crossfade = !perf.disableCardAnimations
                    )
                    if (cardArtModel != null) {
                        AsyncImage(
                            model = cardArtRequest ?: cardArtModel,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            alignment = if (hasWideBanner) BiasAlignment(item.bannerFocalX, item.bannerFocalY) else Alignment.Center,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (item.mediaType == MediaType.FANFICTION) {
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
                    } else if (shouldUseEditorialCoverFallback(
                            mediaType = item.mediaType,
                            isCustomEntry = item.isCustomEntry,
                            localEpubUri = item.localEpubUri,
                            platform = item.platform
                        )
                    ) {
                        EditorialTypographicCover(
                            title = item.title,
                            author = item.bookAuthor,
                            badgeLabel = resolveEditorialCoverBadge(
                                mediaType = item.mediaType,
                                isCustomEntry = item.isCustomEntry,
                                localEpubUri = item.localEpubUri,
                                platform = item.platform
                            ),
                            footerLabel = item.mediaType.displayName,
                            compact = true
                        )
                    }

                    if (showQuickPlus) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(7.dp)
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(AccentGold)
                                .clickable(onClick = onQuickProgress),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (item.mediaType == MediaType.MOVIE) Icons.Default.Check else Icons.Default.Add,
                                contentDescription = "Increment Progress",
                                tint = OnAccentColor,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }

                    if (fraction > 0f) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .background(Color.White.copy(alpha = 0.22f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .fillMaxHeight()
                                    .background(AccentGold)
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = item.title,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = badgeText,
                        fontSize = 11.5.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        ContinueTrackingStyle.WIDE -> {
            // Frameless Editorial Wide Split Row (zero outer container/border)
            val posterShape = RoundedCornerShape(6.dp)
            val wideTotalW = (286f * coverScale).roundToInt().coerceIn(220, 360).dp
            val wideThumbW = (64f * coverScale).roundToInt().coerceIn(48, 96).dp
            val wideThumbH = (96f * coverScale).roundToInt().coerceIn(72, 144).dp
            Column(
                modifier = Modifier
                    .width(wideTotalW)
                    .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(wideThumbW)
                            .height(wideThumbH)
                            .clip(posterShape)
                            .background(Color.White.copy(alpha = 0.05f))
                            .glassCardDepth(
                                shape = posterShape,
                                edgeStrength = posterStyle.cardDepthEdgeStrength.toFloat(),
                                sheenStrength = posterStyle.cardDepthSheenStrength.toFloat(),
                                edgeCoverage = posterStyle.cardDepthEdgeCoverage.toFloat(),
                                enabled = applyDepth
                            )
                    ) {
                        val thumbW = with(density) { wideThumbW.roundToPx() }.coerceIn(140, 360)
                        val thumbH = with(density) { wideThumbH.roundToPx() }.coerceIn(200, 540)
                        val wideRequest = rememberBoundedArtworkRequest(
                            model = coverModel,
                            widthPx = thumbW,
                            heightPx = thumbH,
                            scale = Scale.FILL,
                            allowHardware = perf.hardwareBitmaps,
                            crossfade = !perf.disableCardAnimations
                        )
                        if (coverModel != null) {
                            AsyncImage(
                                model = wideRequest ?: coverModel,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                alignment = Alignment.TopCenter,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (item.mediaType == MediaType.FANFICTION) {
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
                        } else if (shouldUseEditorialCoverFallback(
                                mediaType = item.mediaType,
                                isCustomEntry = item.isCustomEntry,
                                localEpubUri = item.localEpubUri,
                                platform = item.platform
                            )
                        ) {
                            EditorialTypographicCover(
                                title = item.title,
                                author = item.bookAuthor,
                                badgeLabel = resolveEditorialCoverBadge(
                                    mediaType = item.mediaType,
                                    isCustomEntry = item.isCustomEntry,
                                    localEpubUri = item.localEpubUri,
                                    platform = item.platform
                                ),
                                footerLabel = item.mediaType.displayName,
                                compact = true
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = (wideThumbH - 4.dp).coerceAtLeast(78.dp)),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.title,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (showQuickPlus) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .background(AccentGold)
                                            .clickable(onClick = onQuickProgress),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (item.mediaType == MediaType.MOVIE) Icons.Default.Check else Icons.Default.Add,
                                            contentDescription = "Increment Progress",
                                            tint = OnAccentColor,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = badgeText,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AccentGold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val meta = item.bookAuthor?.takeIf { it.isNotBlank() }
                                ?: item.comicPublisher?.takeIf { it.isNotBlank() }
                                ?: item.mediaType.displayName
                            Text(
                                text = meta,
                                fontSize = 11.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (fraction > 0f || (item.totalProgress != null && item.totalProgress > 0.0)) {
                            Row(
                                modifier = Modifier.padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(2.5.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(Color.White.copy(alpha = 0.14f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(fraction)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(AccentGold)
                                    )
                                }
                                Text(
                                    text = "${(fraction * 100f).roundToInt()}%",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.6.dp)
                        .background(Color.White.copy(alpha = 0.08f))
                )
            }
        }

        ContinueTrackingStyle.POSTER -> {
            // Frameless 2:3 Poster Card with Flush Bottom Progress Bar (no pill wrapper)
            val posterShape = RoundedCornerShape(8.dp)
            Column(
                modifier = Modifier
                    .width(posterWidthDp)
                    .combinedClickable(onClick = onClick, onLongClick = onLongClick),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .clip(posterShape)
                        .background(Color.White.copy(alpha = 0.05f))
                        .glassCardDepth(
                            shape = posterShape,
                            edgeStrength = posterStyle.cardDepthEdgeStrength.toFloat(),
                            sheenStrength = posterStyle.cardDepthSheenStrength.toFloat(),
                            edgeCoverage = posterStyle.cardDepthEdgeCoverage.toFloat(),
                            enabled = applyDepth
                        )
                        .then(
                            if (!applyDepth) Modifier.border(0.5.dp, Color.White.copy(alpha = 0.08f), posterShape) else Modifier
                        )
                ) {
                    val pW = with(density) { posterWidthDp.roundToPx() }.coerceIn(220, 540)
                    val pH = (pW * 1.5f).roundToInt().coerceIn(330, 810)
                    val posterRequest = rememberBoundedArtworkRequest(
                        model = coverModel,
                        widthPx = pW,
                        heightPx = pH,
                        scale = Scale.FILL,
                        allowHardware = perf.hardwareBitmaps,
                        crossfade = !perf.disableCardAnimations
                    )
                    if (coverModel != null) {
                        AsyncImage(
                            model = posterRequest ?: coverModel,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (item.mediaType == MediaType.FANFICTION) {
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
                    } else if (shouldUseEditorialCoverFallback(
                            mediaType = item.mediaType,
                            isCustomEntry = item.isCustomEntry,
                            localEpubUri = item.localEpubUri,
                            platform = item.platform
                        )
                    ) {
                        EditorialTypographicCover(
                            title = item.title,
                            author = item.bookAuthor,
                            badgeLabel = resolveEditorialCoverBadge(
                                mediaType = item.mediaType,
                                isCustomEntry = item.isCustomEntry,
                                localEpubUri = item.localEpubUri,
                                platform = item.platform
                            ),
                            footerLabel = item.mediaType.displayName,
                            compact = true
                        )
                    }

                    if (showQuickPlus) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(AccentGold)
                                .clickable(onClick = onQuickProgress),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (item.mediaType == MediaType.MOVIE) Icons.Default.Check else Icons.Default.Add,
                                contentDescription = "Increment Progress",
                                tint = OnAccentColor,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }

                    if (fraction > 0f) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .background(Color.White.copy(alpha = 0.22f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .fillMaxHeight()
                                    .background(AccentGold)
                            )
                        }
                    }
                }
                Column(modifier = Modifier.padding(horizontal = 2.dp)) {
                    Text(
                        text = item.title,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = badgeText,
                        fontSize = 11.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

