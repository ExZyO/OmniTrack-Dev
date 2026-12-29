package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodeListCardItem(
    episode: MediaEpisode,
    isWatched: Boolean,
    fallbackImageUrl: String?,
    cardHeight: Dp,
    imageWidth: Dp,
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
    val cardShape = RoundedCornerShape(8.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(cardHeight)
            .clip(cardShape)
            .background(Color(0xFF222224).copy(alpha = 0.45f))
            .combinedClickable(
                onClick = onOpenDetail,
                onLongClick = onLongPress
            )
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Left: Thumbnail Still / Volume Cover with Top-Right Watched Circle
            Box(
                modifier = Modifier
                    .width(imageWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp))
                    .background(Color(0xFF0D0D0D))
            ) {
                EpisodeThumbnailLayer(
                    episode = episode,
                    fallbackCoverUrl = fallbackImageUrl,
                    isMangaMode = isMangaMode,
                    isLightNovelVolumeMode = isLightNovelVolumeMode
                )

                // Always-Visible Top-Right Watched Circle
                NuvioAnimatedWatchedBadge(
                    isWatched = isWatched,
                    onClick = onToggleWatched,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 8.dp)
                )

                // 1:1 Nuvio Episode Code Badge ("S1 E1") pinned at Top Start
                val epBadge = remember(episode.seasonNumber, episode.episodeNumber, episode.isExtra, episode.displayNumber) {
                    if (episode.isExtra) episode.displayNumber ?: "Extra"
                    else formatEpisodeBadge(episode.seasonNumber, episode.episodeNumber)
                }
                if (!isMangaMode && !isLightNovelVolumeMode && epBadge.isNotBlank()) {
                    EpisodeCodeBadge(
                        text = epBadge,
                        textSize = 9.5.sp,
                        backgroundAlpha = 0.82f,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(top = 8.dp, start = 8.dp)
                    )
                }

                // Solid White FILLER / RECAP Badge (below TopStart if epBadge present)
                if (episode.isFiller || episode.isRecap) {
                    Box(
                        modifier = Modifier
                            .align(if (!isMangaMode && !isLightNovelVolumeMode && epBadge.isNotBlank()) Alignment.BottomStart else Alignment.TopStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White)
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (episode.isRecap) "RECAP" else "FILLER",
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.Black,
                            letterSpacing = 0.5.sp
                        )
                    }
                }

                // 1:1 Nuvio Availability Badge ("UNAVAILABLE" for unaired episodes)
                EpisodeAvailabilityBadge(
                    episode = episode,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                )
            }

            // Right: Episode Metadata Column (1:1 Nuvio Metrics: 15sp title, 12sp subtitle row, 13sp overview)
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val displayTitle = meta?.customLabel?.takeIf { it.isNotBlank() }
                    ?: episode.title.ifBlank { "Episode ${episode.episodeNumber}" }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = displayTitle,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 18.sp,
                        letterSpacing = 0.sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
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
                    if (!meta?.userNote.isNullOrBlank()) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Has Note",
                            tint = AccentArctic,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    if (meta?.userRating != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(AccentJade.copy(alpha = 0.16f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = String.format(java.util.Locale.US, "%.1f", meta.userRating),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = AccentJade,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                val formattedDate = remember(episode.airDate) { formatEpisodeAirDate(episode.airDate) }
                if (!formattedDate.isNullOrBlank() || (episode.voteAverage != null && episode.voteAverage > 0)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!formattedDate.isNullOrBlank()) {
                            Text(
                                text = formattedDate,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.65f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (episode.voteAverage != null && episode.voteAverage > 0) {
                            if (isMangaMode) {
                                Text(
                                    text = "★ ${String.format(java.util.Locale.US, "%.1f", episode.voteAverage)}",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AccentGold
                                )
                            } else {
                                EpisodeRatingBadge(
                                    rating = episode.voteAverage,
                                    ratingSource = episode.ratingSource,
                                    logoWidth = 24.dp,
                                    logoHeight = 12.dp,
                                    textSize = 12.sp
                                )
                            }
                        }
                    }
                }

                val notePreview = meta?.userNote?.takeIf { it.isNotBlank() } ?: episode.overview
                if (!notePreview.isNullOrBlank()) {
                    Text(
                        text = notePreview,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = if (!meta?.userNote.isNullOrBlank()) AccentArctic.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.60f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodeVerticalCardItem(
    episode: MediaEpisode,
    isWatched: Boolean,
    fallbackImageUrl: String?,
    scale: Float,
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
    val cardShape = RoundedCornerShape(16.dp)
    val scaledHeight = (210.dp * scale).coerceIn(168.dp, 290.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(scaledHeight)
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

        // Multi-Stop Gradient inside image
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.35f to Color.Transparent,
                        0.55f to Color.Black.copy(alpha = 0.25f),
                        0.72f to Color.Black.copy(alpha = 0.55f),
                        0.88f to Color.Black.copy(alpha = 0.80f),
                        1f to Color.Black.copy(alpha = 0.95f)
                    )
                )
        )

        // Always-Visible Top-Right Watched Circle (+ Open EPUB badge when linked)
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
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.Black,
                            letterSpacing = 0.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (meta?.isBookmarked == true) {
                    Icon(Icons.Default.Star, contentDescription = "Starred", tint = AccentGold, modifier = Modifier.size(14.dp))
                }
                if (!meta?.userNote.isNullOrBlank()) {
                    Icon(Icons.Default.Edit, contentDescription = "Has Note", tint = AccentArctic, modifier = Modifier.size(13.dp))
                }
            }
        }

        // 1:1 Nuvio Availability Badge ("UNAVAILABLE" for unaired episodes)
        EpisodeAvailabilityBadge(
            episode = episode,
            modifier = Modifier
                .align(if (isWatched || episode.isFiller || episode.isRecap) Alignment.BottomEnd else Alignment.TopEnd)
                .padding(8.dp)
        )

        // In-Image Metadata Overlay at Bottom
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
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
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            val overviewOrNote = meta?.userNote?.takeIf { it.isNotBlank() } ?: episode.overview
            if (!overviewOrNote.isNullOrBlank()) {
                Text(
                    text = overviewOrNote,
                    fontSize = 12.sp,
                    color = if (!meta?.userNote.isNullOrBlank()) AccentArctic.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.86f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 16.sp
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (episode.runtimeMinutes != null && episode.runtimeMinutes > 0) {
                    Text(text = "${episode.runtimeMinutes}m", fontSize = 11.sp, color = Color.White.copy(alpha = 0.75f))
                }
                if (meta?.userRating != null) {
                    Text(
                        text = "You: ★ ${String.format(java.util.Locale.US, "%.1f", meta.userRating)}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentJade
                    )
                } else if (episode.voteAverage != null && episode.voteAverage > 0) {
                    if (isMangaMode) {
                        Text(
                            text = "★ ${String.format(java.util.Locale.US, "%.1f", episode.voteAverage)}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentGold
                        )
                    } else {
                        EpisodeRatingBadge(
                            rating = episode.voteAverage,
                            ratingSource = episode.ratingSource
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                val bottomDate = remember(episode.airDate) { formatEpisodeAirDate(episode.airDate) }
                if (!bottomDate.isNullOrBlank()) {
                    Text(text = bottomDate, fontSize = 11.sp, color = Color.White.copy(alpha = 0.75f))
                }
            }
        }
    }
}
