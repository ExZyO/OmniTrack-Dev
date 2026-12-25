package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextSecondary

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodeHorizontalCard(
    episode: MediaEpisode,
    isWatched: Boolean,
    fallbackImageUrl: String?,
    cardWidth: Dp,
    cardHeight: Dp,
    onToggleWatched: () -> Unit,
    onOpenDetail: () -> Unit,
    onLongPress: () -> Unit,
    meta: EpisodeProgressEntity? = null,
    isMangaMode: Boolean = false,
    isLightNovelVolumeMode: Boolean = false,
    matchedLocalEpub: com.omnitrack.app.data.db.entity.LocalEpubFileEntity? = null,
    onOpenLocalEpub: ((com.omnitrack.app.data.db.entity.LocalEpubFileEntity) -> Unit)? = null,
    onLinkLocalEpubToVolume: ((Int) -> Unit)? = null
) {
    val cardShape = RoundedCornerShape(12.dp)

    Box(
        modifier = Modifier
            .width(cardWidth)
            .height(cardHeight)
            .clip(cardShape)
            .background(DarkSurfaceElevated)
            .combinedClickable(
                onClick = onOpenDetail,
                onLongClick = onLongPress
            )
    ) {
        EpisodeThumbnailLayer(
            episode = episode,
            fallbackCoverUrl = fallbackImageUrl,
            isMangaMode = isMangaMode,
            isLightNovelVolumeMode = isLightNovelVolumeMode
        )

        // 1:1 Nuvio Multi-Stop Dark Bottom Gradient
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.42f to Color.Transparent,
                        0.56f to Color.Black.copy(alpha = 0.20f),
                        0.70f to Color.Black.copy(alpha = 0.45f),
                        0.84f to Color.Black.copy(alpha = 0.68f),
                        1f to Color.Black.copy(alpha = 0.92f)
                    )
                )
        )

        // Always-Visible Watched Badge Circle on Top Right
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (matchedLocalEpub != null && onOpenLocalEpub != null) {
                VolumeOpenEpubBadge(onClick = { onOpenLocalEpub(matchedLocalEpub) })
            } else if (isLightNovelVolumeMode && onLinkLocalEpubToVolume != null) {
                VolumeLinkEpubBadge(onClick = { onLinkLocalEpubToVolume(episode.episodeNumber) })
            }
            NuvioAnimatedWatchedBadge(
                isWatched = isWatched,
                onClick = onToggleWatched
            )
        }

        // Bookmark / Note / Filler Top-Start Indicators
        if (episode.isFiller || episode.isRecap || meta?.isBookmarked == true || !meta?.userNote.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (episode.isFiller || episode.isRecap) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (episode.isRecap) "RECAP" else "FILLER",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.Black,
                            letterSpacing = 0.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (meta?.isBookmarked == true) {
                    Icon(Icons.Default.Star, contentDescription = "Starred", tint = AccentGold, modifier = Modifier.size(13.dp))
                }
                if (!meta?.userNote.isNullOrBlank()) {
                    Icon(Icons.Default.Edit, contentDescription = "Has Note", tint = AccentArctic, modifier = Modifier.size(12.dp))
                }
            }
        }

        // 1:1 Nuvio Availability Badge ("UNAVAILABLE" for unaired episodes)
        EpisodeAvailabilityBadge(
            episode = episode,
            modifier = Modifier
                .align(if (episode.isFiller || episode.isRecap) Alignment.BottomEnd else Alignment.TopStart)
                .padding(8.dp)
        )

        // In-Image Content Overlay at Bottom Start (1:1 Nuvio Phone Metrics)
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val formattedDate = remember(episode.airDate) { formatEpisodeAirDate(episode.airDate) }
            val epBadge = remember(episode.seasonNumber, episode.episodeNumber, episode.isExtra, episode.displayNumber) {
                if (episode.isExtra) episode.displayNumber ?: "Extra"
                else formatEpisodeBadge(episode.seasonNumber, episode.episodeNumber)
            }
            if ((!isMangaMode && !isLightNovelVolumeMode && epBadge.isNotBlank()) || !formattedDate.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!isMangaMode && !isLightNovelVolumeMode && epBadge.isNotBlank()) {
                        EpisodeCodeBadge(
                            text = epBadge,
                            textSize = 10.sp,
                            backgroundAlpha = 0.58f
                        )
                    }
                    if (!formattedDate.isNullOrBlank()) {
                        Text(
                            text = formattedDate,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.70f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            val titleText = meta?.customLabel?.takeIf { it.isNotBlank() }
                ?: episode.title.ifBlank { "Episode ${episode.episodeNumber}" }
            Text(
                text = titleText,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 19.sp,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (!episode.overview.isNullOrBlank()) {
                Text(
                    text = episode.overview,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = Color.White.copy(alpha = 0.86f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Bottom Metadata Line: Runtime, IMDb/Community Rating, User Rating, Air Date
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (episode.runtimeMinutes != null && episode.runtimeMinutes > 0) {
                    Text(
                        text = "${episode.runtimeMinutes}m",
                        fontSize = 10.sp,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
                if (meta?.userRating != null) {
                    Text(
                        text = "★ ${String.format(java.util.Locale.US, "%.1f", meta.userRating)}",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentJade
                    )
                } else if (episode.voteAverage != null && episode.voteAverage > 0) {
                    if (isMangaMode) {
                        Text(
                            text = "★ ${String.format(java.util.Locale.US, "%.1f", episode.voteAverage)}",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentGold
                        )
                    } else {
                        EpisodeRatingBadge(
                            rating = episode.voteAverage,
                            ratingSource = episode.ratingSource,
                            logoWidth = 22.dp,
                            logoHeight = 11.dp,
                            textSize = 10.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                val bottomDate = remember(episode.airDate) { formatEpisodeAirDate(episode.airDate) }
                if (!bottomDate.isNullOrBlank()) {
                    Text(
                        text = bottomDate,
                        fontSize = 10.sp,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
            }
        }
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodeTextOnlyChecklistRow(
    episode: MediaEpisode,
    isWatched: Boolean,
    onToggleWatched: () -> Unit,
    onOpenDetail: () -> Unit,
    onLongPress: () -> Unit,
    meta: EpisodeProgressEntity? = null,
    isMangaMode: Boolean = false,
    isLightNovelVolumeMode: Boolean = false,
    matchedLocalEpub: com.omnitrack.app.data.db.entity.LocalEpubFileEntity? = null,
    onOpenLocalEpub: ((com.omnitrack.app.data.db.entity.LocalEpubFileEntity) -> Unit)? = null,
    onLinkLocalEpubToVolume: ((Int) -> Unit)? = null
) {
    val numberPrefix = when {
        episode.isExtra -> episode.displayNumber ?: "Extra"
        isLightNovelVolumeMode -> "Vol. ${episode.episodeNumber}"
        isMangaMode -> "Ch. ${episode.episodeNumber}"
        episode.seasonNumber > 0 -> "S${episode.seasonNumber} E${episode.episodeNumber}"
        else -> "E${episode.episodeNumber}"
    }
    val rawTitle = meta?.customLabel?.takeIf { it.isNotBlank() } ?: episode.title.trim()
    val defaultUnitTitle = if (isLightNovelVolumeMode) "Volume ${episode.episodeNumber}" else if (isMangaMode) "Chapter ${episode.episodeNumber}" else "Episode ${episode.episodeNumber}"
    val displayTitle = if (rawTitle.isBlank() || rawTitle.equals(defaultUnitTitle, ignoreCase = true)) {
        numberPrefix
    } else {
        "$numberPrefix · $rawTitle"
    }
    val formattedDate = remember(episode.airDate) { formatEpisodeAirDate(episode.airDate) }
    val subtitleParts = buildList {
        if (!formattedDate.isNullOrBlank()) add(formattedDate)
        episode.runtimeMinutes?.takeIf { it > 0 }?.let { add("${it}m") }
        if (!isMangaMode && episode.voteAverage != null && episode.voteAverage > 0) {
            add("★ ${String.format(java.util.Locale.US, "%.1f", episode.voteAverage)}")
        }
        if (episode.isRecap) add("RECAP") else if (episode.isFiller) add("FILLER")
        meta?.userNote?.takeIf { it.isNotBlank() }?.let { add(it) }
    }.joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onOpenDetail,
                onLongClick = onLongPress
            )
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(if (isWatched) AccentJade else Color.Transparent)
                .border(
                    1.5.dp,
                    if (isWatched) AccentJade else Color.White.copy(alpha = 0.34f),
                    CircleShape
                )
                .clickable { onToggleWatched() },
            contentAlignment = Alignment.Center
        ) {
            if (isWatched) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Completed",
                    tint = Color.Black,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = displayTitle,
                color = if (isWatched) Color.White.copy(alpha = 0.65f) else Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitleParts.isNotBlank()) {
                Text(
                    text = subtitleParts,
                    color = if (!meta?.userNote.isNullOrBlank()) AccentArctic.copy(alpha = 0.85f) else TextSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (matchedLocalEpub != null && onOpenLocalEpub != null) {
            VolumeOpenEpubBadge(onClick = { onOpenLocalEpub(matchedLocalEpub) })
        } else if (isLightNovelVolumeMode && onLinkLocalEpubToVolume != null) {
            VolumeLinkEpubBadge(onClick = { onLinkLocalEpubToVolume(episode.episodeNumber) })
        }
        if (meta?.isBookmarked == true) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = "Starred",
                tint = AccentGold,
                modifier = Modifier.size(14.dp)
            )
        }
        if (meta?.userRating != null) {
            Text(
                text = String.format(java.util.Locale.US, "%.1f", meta.userRating),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = AccentJade
            )
        }
    }
}
