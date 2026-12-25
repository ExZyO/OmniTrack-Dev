package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.data.model.MediaSeason
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade

/**
 * Mode 1: Nuvio Horizontal Carousel Row (1:1 Nuvio Phone Metrics: 296dp x 184dp, 12dp spacing, 12dp corners)
 */
@Composable
internal fun EpisodeHorizontalRow(
    episodes: List<MediaEpisode>,
    watchedEpisodes: Set<Pair<Int, Int>>,
    seasons: List<MediaSeason>,
    episodesBySeason: Map<Int, List<MediaEpisode>>,
    selectedSeasonNumber: Int,
    currentMediaId: Long,
    filterKey: String,
    fallbackImageUrl: String?,
    scale: Float,
    onToggleWatched: (MediaEpisode) -> Unit,
    onOpenDetail: (MediaEpisode) -> Unit,
    onLongPress: (MediaEpisode) -> Unit,
    episodeMetaMap: Map<Pair<Int, Int>, EpisodeProgressEntity> = emptyMap(),
    useProgressAsWatchedTruth: Boolean = false,
    currentTotalProgress: Int? = null,
    isMangaMode: Boolean = false,
    isLightNovelVolumeMode: Boolean = false,
    localEpubByVolumeNumber: Map<Int, com.omnitrack.app.data.db.entity.LocalEpubFileEntity> = emptyMap(),
    onOpenLocalEpub: ((com.omnitrack.app.data.db.entity.LocalEpubFileEntity) -> Unit)? = null,
    onLinkLocalEpubToVolume: ((Int) -> Unit)? = null,
    horizontalJumpTick: Int = 0,
    horizontalJumpTargetIdx: Int = 0
) {
    val cardWidth = if (isLightNovelVolumeMode) {
        (146.dp * scale).coerceAtLeast(124.dp)
    } else {
        (296.dp * scale).coerceAtLeast(220.dp)
    }
    val cardHeight = if (isLightNovelVolumeMode) {
        (214.dp * scale).coerceAtLeast(180.dp)
    } else {
        (184.dp * scale).coerceAtLeast(136.dp)
    }
    val targetIdx = remember(
        episodes,
        watchedEpisodes,
        seasons,
        episodesBySeason,
        selectedSeasonNumber,
        useProgressAsWatchedTruth,
        currentTotalProgress,
        isMangaMode
    ) {
        computeResumeEpisodeIndex(
            episodes = episodes,
            watchedEpisodes = watchedEpisodes,
            seasons = seasons,
            episodesBySeason = episodesBySeason,
            selectedSeasonNumber = selectedSeasonNumber,
            useProgressAsWatchedTruth = useProgressAsWatchedTruth,
            currentTotalProgress = currentTotalProgress,
            isMangaMode = isMangaMode
        )
    }
    val initialIdx = targetIdx.coerceIn(0, episodes.lastIndex.coerceAtLeast(0))
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIdx)
    var userInteracted by remember(currentMediaId, selectedSeasonNumber, filterKey) { mutableStateOf(false) }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            userInteracted = true
        }
    }

    LaunchedEffect(targetIdx, episodes.size, currentMediaId, selectedSeasonNumber, filterKey) {
        if (!userInteracted && episodes.isNotEmpty()) {
            val safeIdx = targetIdx.coerceIn(0, episodes.lastIndex)
            if (listState.firstVisibleItemIndex != safeIdx) {
                listState.scrollToItem(safeIdx)
            }
        }
    }

    LaunchedEffect(horizontalJumpTick) {
        if (horizontalJumpTick > 0 && episodes.isNotEmpty()) {
            val safeIdx = horizontalJumpTargetIdx.coerceIn(0, episodes.lastIndex)
            listState.animateScrollToItem(safeIdx)
        }
    }

    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        itemsIndexed(episodes, key = { idx, it -> "${it.seasonNumber}_${it.episodeNumber}_${it.id}_$idx" }) { _, episode ->
            val isWatched = if (episode.isExtra) {
                (episode.seasonNumber to episode.episodeNumber) in watchedEpisodes
            } else if (useProgressAsWatchedTruth) {
                episode.episodeNumber <= (currentTotalProgress ?: 0)
            } else {
                (episode.seasonNumber to episode.episodeNumber) in watchedEpisodes
            }
            EpisodeHorizontalCard(
                episode = episode,
                isWatched = isWatched,
                fallbackImageUrl = fallbackImageUrl,
                cardWidth = cardWidth,
                cardHeight = cardHeight,
                onToggleWatched = {
                    userInteracted = true
                    onToggleWatched(episode)
                },
                onOpenDetail = {
                    userInteracted = true
                    onOpenDetail(episode)
                },
                onLongPress = {
                    userInteracted = true
                    onLongPress(episode)
                },
                meta = episodeMetaMap[episode.seasonNumber to episode.episodeNumber],
                isMangaMode = isMangaMode,
                isLightNovelVolumeMode = isLightNovelVolumeMode,
                matchedLocalEpub = if (isLightNovelVolumeMode) localEpubByVolumeNumber[episode.episodeNumber] else null,
                onOpenLocalEpub = onOpenLocalEpub,
                onLinkLocalEpubToVolume = if (isLightNovelVolumeMode) onLinkLocalEpubToVolume else null
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LightNovelVolumePosterRow(
    rowItems: List<MediaEpisode>,
    isEpWatched: (MediaEpisode) -> Boolean,
    fallbackCoverUrl: String?,
    episodeMetaMap: Map<Pair<Int, Int>, EpisodeProgressEntity>,
    onToggleWatched: (MediaEpisode) -> Unit,
    onOpenDetail: (MediaEpisode) -> Unit,
    onLongPress: (MediaEpisode) -> Unit,
    localEpubByVolumeNumber: Map<Int, com.omnitrack.app.data.db.entity.LocalEpubFileEntity> = emptyMap(),
    onOpenLocalEpub: ((com.omnitrack.app.data.db.entity.LocalEpubFileEntity) -> Unit)? = null,
    onLinkLocalEpubToVolume: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        rowItems.forEach { vol ->
            val isRead = isEpWatched(vol)
            val meta = episodeMetaMap[vol.seasonNumber to vol.episodeNumber]
            val primaryUrl = vol.stillUrl?.takeIf { it.isNotBlank() }
            val fallbackUrl = fallbackCoverUrl?.takeIf { it.isNotBlank() && it != primaryUrl }
            var primaryFailed by remember(primaryUrl) { mutableStateOf(false) }
            var fallbackFailed by remember(fallbackUrl) { mutableStateOf(false) }
            val activeRaw = when {
                primaryUrl != null && !primaryFailed -> primaryUrl
                fallbackUrl != null && !fallbackFailed -> fallbackUrl
                else -> null
            }
            val coverModel = remember(activeRaw) { toCoilImageModel(activeRaw) }
            val volBadge = remember(vol.title, vol.episodeNumber) {
                extractVolumeBadgeLabel(vol.title, vol.episodeNumber)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .combinedClickable(
                        onClick = { onOpenDetail(vol) },
                        onLongClick = { onLongPress(vol) }
                    ),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF141416))
                        .then(
                            if (isRead) Modifier.border(1.5.dp, AccentJade.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
                            else Modifier.border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                        )
                ) {
                    if (coverModel != null) {
                        AsyncImage(
                            model = coverModel,
                            contentDescription = vol.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            onError = {
                                if (activeRaw == primaryUrl) primaryFailed = true else fallbackFailed = true
                            }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    0.55f to Color.Transparent,
                                    1f to Color.Black.copy(alpha = 0.88f)
                                )
                            )
                    )
                    val matchedEpub = localEpubByVolumeNumber[vol.episodeNumber]
                    if (matchedEpub != null && onOpenLocalEpub != null) {
                        VolumeOpenEpubBadge(
                            onClick = { onOpenLocalEpub(matchedEpub) },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                        )
                    } else if (onLinkLocalEpubToVolume != null) {
                        VolumeLinkEpubBadge(
                            onClick = { onLinkLocalEpubToVolume(vol.episodeNumber) },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                        )
                    } else if (meta?.isBookmarked == true || !meta?.userNote.isNullOrBlank() || meta?.userRating != null) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (meta?.isBookmarked == true) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = "Starred",
                                    tint = AccentGold,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            if (!meta?.userNote.isNullOrBlank()) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Has Note",
                                    tint = AccentArctic,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                    NuvioAnimatedWatchedBadge(
                        isWatched = isRead,
                        onClick = { onToggleWatched(vol) },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                    )
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 7.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = volBadge,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1
                        )
                        val hideTracker = com.omnitrack.app.ui.components.LocalHideUnratedPosterRatings.current
                        val hideUser = com.omnitrack.app.ui.components.LocalHideUserPosterRatings.current
                        val scoreToShow = (if (!hideUser) meta?.userRating?.takeIf { it > 0f } else null)
                            ?: (if (!hideTracker) vol.voteAverage?.takeIf { it > 0f } else null)
                        if (scoreToShow != null && scoreToShow > 0f) {
                            Text(
                                text = "★${String.format(java.util.Locale.US, "%.1f", scoreToShow)}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (meta?.userRating != null) AccentJade else AccentGold
                            )
                        }
                    }
                }
                val formattedDate = remember(vol.airDate) { formatEpisodeAirDate(vol.airDate) }
                Text(
                    text = meta?.customLabel?.takeIf { it.isNotBlank() } ?: formattedDate ?: vol.title,
                    fontSize = 10.5.sp,
                    color = Color.White.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        repeat(3 - rowItems.size) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
internal fun EpisodeThumbnailLayer(
    episode: MediaEpisode,
    placeholderBg: Color = Color(0xFF141416),
    fallbackCoverUrl: String? = null,
    isMangaMode: Boolean = false,
    isLightNovelVolumeMode: Boolean = false
) {
    val primaryUrl = episode.stillUrl?.takeIf { it.isNotBlank() }
    val fallbackUrl = fallbackCoverUrl?.takeIf { it.isNotBlank() && it != primaryUrl }
    var primaryFailed by remember(primaryUrl) { mutableStateOf(false) }
    var fallbackFailed by remember(fallbackUrl) { mutableStateOf(false) }

    val activeRaw = when {
        primaryUrl != null && !primaryFailed -> primaryUrl
        fallbackUrl != null && !fallbackFailed -> fallbackUrl
        else -> null
    }
    val isUsingFallback = activeRaw != null && activeRaw == fallbackUrl && !isMangaMode && !isLightNovelVolumeMode
    val activeModel = remember(activeRaw) { toCoilImageModel(activeRaw) }

    if (activeModel != null) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = activeModel,
                contentDescription = episode.title,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (isUsingFallback) 0.42f else 1f),
                contentScale = ContentScale.Crop,
                onError = {
                    if (activeRaw == primaryUrl) primaryFailed = true else fallbackFailed = true
                }
            )
            if (isUsingFallback) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = formatEpisodeBadge(episode.seasonNumber, episode.episodeNumber),
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(placeholderBg),
            contentAlignment = Alignment.Center
        ) {
            val badgeTxt = when {
                episode.isExtra -> episode.displayNumber ?: "Extra"
                isLightNovelVolumeMode -> extractVolumeBadgeLabel(episode.title, episode.episodeNumber)
                isMangaMode -> "Ch.${episode.episodeNumber}"
                else -> formatEpisodeBadge(episode.seasonNumber, episode.episodeNumber)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = badgeTxt,
                    color = Color.White.copy(alpha = 0.80f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
