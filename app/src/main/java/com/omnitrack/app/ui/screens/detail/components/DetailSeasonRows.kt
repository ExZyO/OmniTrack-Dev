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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.data.model.MediaSeason
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextMuted

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SeasonPosterScrollRow(
    seasons: List<MediaSeason>,
    selectedSeasonNumber: Int,
    episodes: List<MediaEpisode>,
    episodesBySeason: Map<Int, List<MediaEpisode>>,
    watchedEpisodes: Set<Pair<Int, Int>>,
    seasonMetaMap: Map<Int, com.omnitrack.app.data.db.entity.SeasonMetaEntity> = emptyMap(),
    fallbackImageUrl: String?,
    useProgressAsWatchedTruth: Boolean = false,
    currentTotalProgress: Int? = null,
    onSelectSeason: (Int) -> Unit,
    onLongPressSeason: ((MediaSeason) -> Unit)? = null
) {
    val listState = rememberLazyListState()

    var hasPositioned by remember { mutableStateOf(false) }

    LaunchedEffect(selectedSeasonNumber, seasons) {
        val idx = seasons.indexOfFirst { it.seasonNumber == selectedSeasonNumber }
        if (idx >= 0) {
            if (!hasPositioned) {
                listState.scrollToItem(idx)
                hasPositioned = true
            } else {
                listState.animateScrollToItem(idx)
            }
        }
    }

    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(seasons, key = { it.seasonNumber }) { season ->
            val isSelected = season.seasonNumber == selectedSeasonNumber
            val seasonEps = episodesBySeason[season.seasonNumber] ?: episodes.filter { it.seasonNumber == season.seasonNumber }
            val watchedCount = if (seasonEps.isNotEmpty()) {
                if (useProgressAsWatchedTruth) {
                    seasonEps.count { !it.isExtra && it.episodeNumber <= (currentTotalProgress ?: 0) }
                } else {
                    seasonEps.count { (it.seasonNumber to it.episodeNumber) in watchedEpisodes }
                }
            } else {
                watchedEpisodes.count { it.first == season.seasonNumber }
            }
            val effectiveTotal = maxOf(season.episodeCount, seasonEps.size)
            val allWatched = effectiveTotal > 0 && watchedCount >= effectiveTotal
            val label = season.name.ifBlank { formatSeasonLabel(season.seasonNumber) }

            Column(
                modifier = Modifier
                    .width(100.dp)
                    .combinedClickable(
                        onClick = { onSelectSeason(season.seasonNumber) },
                        onLongClick = { onLongPressSeason?.invoke(season) }
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(DarkSurfaceElevated)
                        .then(
                            if (isSelected) Modifier.border(2.dp, Color(0xFFE52E5E), RoundedCornerShape(8.dp))
                            else Modifier
                        )
                ) {
                    val episodeStillFallback = seasonEps.firstOrNull { !it.stillUrl.isNullOrBlank() }?.stillUrl
                    val posterModel = season.posterUrl?.takeIf { it.isNotBlank() }
                        ?: fallbackImageUrl?.takeIf { it.isNotBlank() }
                        ?: episodeStillFallback
                    var loadFailed by remember(posterModel) { mutableStateOf(false) }
                    val effectivePoster = if (loadFailed) {
                        fallbackImageUrl?.takeIf { it.isNotBlank() && it != posterModel } ?: episodeStillFallback
                    } else {
                        posterModel
                    }
                    val effectivePosterModel = remember(effectivePoster) { toCoilImageModel(effectivePoster) }
                    if (effectivePosterModel != null) {
                        AsyncImage(
                            model = effectivePosterModel,
                            contentDescription = label,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            onError = { loadFailed = true }
                        )
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = TextMuted,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    if (allWatched) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(AccentJade),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Completed",
                                tint = Color.Black,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                    val sMeta = seasonMetaMap[season.seasonNumber]
                    val sRating = sMeta?.userRating?.takeIf { it > 0f }
                    val hasNote = !sMeta?.userNote.isNullOrBlank()
                    if (sRating != null || hasNote) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.Black.copy(alpha = 0.80f))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (sRating != null) {
                                Icon(
                                    imageVector = androidx.compose.material.icons.Icons.Default.Star,
                                    contentDescription = null,
                                    tint = com.omnitrack.app.ui.theme.AccentGold,
                                    modifier = Modifier.size(10.dp)
                                )
                                Text(
                                    text = String.format(java.util.Locale.US, "%.1f", sRating),
                                    color = com.omnitrack.app.ui.theme.AccentGold,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (hasNote) {
                                Icon(
                                    imageVector = androidx.compose.material.icons.Icons.Default.Edit,
                                    contentDescription = "Season Note",
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(10.dp)
                                )
                            }
                        }
                    }
                }

                Text(
                    text = label,
                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.60f),
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SeasonTextChipScrollRow(
    seasons: List<MediaSeason>,
    selectedSeasonNumber: Int,
    episodes: List<MediaEpisode>,
    episodesBySeason: Map<Int, List<MediaEpisode>>,
    watchedEpisodes: Set<Pair<Int, Int>>,
    seasonMetaMap: Map<Int, com.omnitrack.app.data.db.entity.SeasonMetaEntity> = emptyMap(),
    useProgressAsWatchedTruth: Boolean = false,
    currentTotalProgress: Int? = null,
    onSelectSeason: (Int) -> Unit,
    onLongPressSeason: ((MediaSeason) -> Unit)? = null
) {
    val listState = rememberLazyListState()

    var hasPositioned by remember { mutableStateOf(false) }

    LaunchedEffect(selectedSeasonNumber, seasons) {
        val idx = seasons.indexOfFirst { it.seasonNumber == selectedSeasonNumber }
        if (idx >= 0) {
            if (!hasPositioned) {
                listState.scrollToItem(idx)
                hasPositioned = true
            } else {
                listState.animateScrollToItem(idx)
            }
        }
    }

    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(seasons, key = { it.seasonNumber }) { season ->
            val isSelected = season.seasonNumber == selectedSeasonNumber
            val seasonEps = episodesBySeason[season.seasonNumber] ?: episodes.filter { it.seasonNumber == season.seasonNumber }
            val watchedCount = if (seasonEps.isNotEmpty()) {
                if (useProgressAsWatchedTruth) {
                    seasonEps.count { !it.isExtra && it.episodeNumber <= (currentTotalProgress ?: 0) }
                } else {
                    seasonEps.count { (it.seasonNumber to it.episodeNumber) in watchedEpisodes }
                }
            } else {
                watchedEpisodes.count { it.first == season.seasonNumber }
            }
            val effectiveTotal = maxOf(season.episodeCount, seasonEps.size)
            val allWatched = effectiveTotal > 0 && watchedCount >= effectiveTotal
            val label = season.name.ifBlank { formatSeasonLabel(season.seasonNumber) }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isSelected) Color.White.copy(alpha = 0.16f) else Color.Transparent
                    )
                    .combinedClickable(
                        onClick = { onSelectSeason(season.seasonNumber) },
                        onLongClick = { onLongPressSeason?.invoke(season) }
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (allWatched) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Completed",
                        tint = AccentJade,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = label,
                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.65f),
                    fontSize = 15.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                )
                val sMeta = seasonMetaMap[season.seasonNumber]
                val sRating = sMeta?.userRating?.takeIf { it > 0f }
                val hasNote = !sMeta?.userNote.isNullOrBlank()
                if (sRating != null) {
                    Icon(
                        imageVector = androidx.compose.material.icons.Icons.Default.Star,
                        contentDescription = null,
                        tint = com.omnitrack.app.ui.theme.AccentGold,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = String.format(java.util.Locale.US, "%.1f", sRating),
                        color = com.omnitrack.app.ui.theme.AccentGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (hasNote) {
                    Icon(
                        imageVector = androidx.compose.material.icons.Icons.Default.Edit,
                        contentDescription = "Season Note",
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
    }
}
