package com.omnitrack.app.ui.screens.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.ui.components.LocalPerformanceSettings
import com.omnitrack.app.ui.components.MultiSelectCheckBadge
import com.omnitrack.app.ui.screens.detail.components.formatSmartRating
import com.omnitrack.app.ui.screens.home.views.formatConciseProgress
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryListRow(
    item: com.omnitrack.app.data.db.dto.MediaCardSummary,
    showQuickProgressButton: Boolean = false,
    showRemainingBadge: Boolean = true,
    showProgressBadge: Boolean = true,
    showTypeBadge: Boolean = false,
    showScoreBadge: Boolean = false,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    isPinned: Boolean = false,
    groupBadgeLabel: String? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onQuickProgress: () -> Unit
) {
    val perf = LocalPerformanceSettings.current
    val context = LocalContext.current
    val coverModel = remember(item.customCoverPath, item.coverUrl, perf.downsampleGridCovers) {
        item.customCoverPath?.let { if (it.startsWith("http")) it else File(it) }
            ?: if (perf.downsampleGridCovers) LosslessCoverMapper.toGridThumbnailUrl(item.coverUrl)
            else LosslessCoverMapper.toLosslessUrl(item.coverUrl)
    }
    val rowImageRequest = remember(coverModel, perf.hardwareBitmaps, perf.disableCardAnimations) {
        ImageRequest.Builder(context)
            .data(coverModel)
            .size(180, 265)
            .scale(Scale.FILL)
            .precision(Precision.INEXACT)
            .allowHardware(perf.hardwareBitmaps)
            .crossfade(!perf.disableCardAnimations)
            .build()
    }
    val progressLabel = remember(item) { formatConciseProgress(item) }
    val hideTrackerPosterRatings = com.omnitrack.app.ui.components.LocalHideUnratedPosterRatings.current
    val hideUserPosterRatings = com.omnitrack.app.ui.components.LocalHideUserPosterRatings.current
    val rating = (if (!hideUserPosterRatings) item.userRating?.takeIf { it > 0f } else null)
        ?: (if (!hideTrackerPosterRatings) item.communityScore?.takeIf { it > 0f } else null)
    val fraction = remember(item) {
        val cur = if (item.mediaType == MediaType.GAME || item.mediaType == MediaType.VISUAL_NOVEL) {
            (if (item.playtimeHours > 0.0) item.playtimeHours else item.currentProgress).toFloat()
        } else {
            item.currentProgress.toFloat()
        }
        val tot = item.totalProgress?.toFloat() ?: 0f
        if (tot > 0f) (cur / tot).coerceIn(0f, 1f) else 0f
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) AccentGold.copy(alpha = 0.08f) else Color.Transparent)
            .drawBehind {
                drawLine(
                    color = Color.White.copy(alpha = 0.08f),
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 0.6.dp.toPx()
                )
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isSelectionMode) {
            MultiSelectCheckBadge(selected = isSelected)
        }
        val hasThumbImg = coverModel != null && (coverModel !is String || coverModel.isNotBlank())
        Box(
            modifier = Modifier
                .width(50.dp)
                .aspectRatio(0.68f)
                .clip(RoundedCornerShape(8.dp))
                .background(DarkSurfaceCard)
        ) {
            if (item.mediaType == MediaType.FANFICTION && !hasThumbImg) {
                com.omnitrack.app.ui.components.FanficTypographicCover(
                    title = item.title,
                    author = item.bookAuthor,
                    primaryFandom = item.fanficPrimaryFandom,
                    sourceSite = item.fanficSourceSite,
                    ratingCode = item.fanficRating,
                    wordCount = item.fanficWordCount,
                    isCrossover = item.fanficIsCrossover,
                    compact = true
                )
            } else if (!hasThumbImg && com.omnitrack.app.ui.components.shouldUseEditorialCoverFallback(
                    mediaType = item.mediaType,
                    isCustomEntry = item.isCustomEntry,
                    localEpubUri = item.localEpubUri,
                    platform = item.platform
                )
            ) {
                com.omnitrack.app.ui.components.EditorialTypographicCover(
                    title = item.title,
                    author = item.bookAuthor,
                    badgeLabel = com.omnitrack.app.ui.components.resolveEditorialCoverBadge(
                        mediaType = item.mediaType,
                        isCustomEntry = item.isCustomEntry,
                        localEpubUri = item.localEpubUri,
                        platform = item.platform
                    ),
                    footerLabel = item.mediaType.displayName,
                    compact = true
                )
            } else {
                AsyncImage(
                    model = rowImageRequest,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (isPinned) {
                    Icon(
                        imageVector = Icons.Default.PushPin,
                        contentDescription = "Pinned",
                        tint = AccentGold,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = item.title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            val remLeft = remember(item.totalProgress, item.currentProgress, item.mediaType) {
                val tot = item.totalProgress?.toInt() ?: 0
                val cur = item.currentProgress.toInt()
                if (item.mediaType != MediaType.GAME && item.mediaType != MediaType.VISUAL_NOVEL && tot > cur) {
                    (tot - cur).coerceAtLeast(0)
                } else 0
            }
            val subParts = buildList {
                if (!groupBadgeLabel.isNullOrBlank()) add("Group: $groupBadgeLabel")
                if (showTypeBadge) add(item.mediaType.displayName)
                if (showProgressBadge) progressLabel.takeIf { it.isNotBlank() }?.let { add(it) }
                if (showRemainingBadge && remLeft > 0) add("+$remLeft left")
                if (showScoreBadge) rating?.takeIf { it > 0f }?.let { add("\u2605 ${formatSmartRating(it.toDouble())}") }
            }
            if (subParts.isNotEmpty()) {
                Text(
                    text = subParts.joinToString(" \u00B7 "),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(DarkSurfaceCard)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(3.dp)
                            .background(AccentGold)
                    )
                }
            }
        }

        if (showQuickProgressButton) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(AccentGold)
                    .clickable(onClick = onQuickProgress),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (item.mediaType == MediaType.MOVIE) Icons.Default.Check else Icons.Default.Add,
                    contentDescription = "Quick Log",
                    tint = OnAccentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

