package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.data.model.MediaSeason
import com.omnitrack.app.data.preferences.EpisodeLayoutMode
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary

internal fun toCoilImageModel(raw: String?): Any? {
    val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return if (trimmed.startsWith("/")) java.io.File(trimmed) else trimmed
}

internal fun extractVolumeBadgeLabel(title: String, fallbackNum: Int): String {
    val enMatch = Regex("""(?:Vol\.?|Volume)\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(title)
    if (enMatch != null) return "Vol. ${enMatch.groupValues[1]}"
    val jpMatch = Regex("""(?:年生編|第)\s*(\d+(?:\.\d+)?)""").find(title)
    if (jpMatch != null) return "Vol. ${jpMatch.groupValues[1]}"
    return "Vol. $fallbackNum"
}

@Stable
class DetailSeriesUiState(
    initialSeasonViewMode: String,
    initialLayoutMode: EpisodeLayoutMode
) {
    var activeActionSheetEpisode by mutableStateOf<MediaEpisode?>(null)
    var activeActionSheetSeason by mutableStateOf<MediaSeason?>(null)
    var fillerPromptEpisode by mutableStateOf<MediaEpisode?>(null)
    var showJumpDialog by mutableStateOf(false)
    var activeFilter by mutableStateOf("ALL")
    var currentSeasonViewMode by mutableStateOf(initialSeasonViewMode)
    var currentLayoutMode by mutableStateOf(initialLayoutMode)
    var horizontalJumpTick by mutableStateOf(0)
    var horizontalJumpTargetIdx by mutableStateOf(0)
}

@Composable
fun rememberDetailSeriesState(
    itemKey: Any?,
    initialSeasonViewMode: String,
    layoutMode: EpisodeLayoutMode
): DetailSeriesUiState {
    val state = remember(itemKey) { DetailSeriesUiState(initialSeasonViewMode, layoutMode) }
    LaunchedEffect(initialSeasonViewMode) {
        state.currentSeasonViewMode = initialSeasonViewMode
    }
    LaunchedEffect(layoutMode) {
        state.currentLayoutMode = layoutMode
    }
    return state
}

internal fun computeResumeEpisodeIndex(
    episodes: List<MediaEpisode>,
    watchedEpisodes: Set<Pair<Int, Int>>,
    seasons: List<MediaSeason>,
    episodesBySeason: Map<Int, List<MediaEpisode>>,
    selectedSeasonNumber: Int,
    useProgressAsWatchedTruth: Boolean,
    currentTotalProgress: Int?,
    isMangaMode: Boolean
): Int {
    if (episodes.isEmpty()) return 0
    if (useProgressAsWatchedTruth) {
        val ch = currentTotalProgress ?: 0
        if (ch <= 0) return 0
        val nextIdx = episodes.indexOfFirst { !it.isExtra && it.episodeNumber > ch }
        if (nextIdx >= 0) return nextIdx
        val lastIdx = episodes.indexOfLast { !it.isExtra && it.episodeNumber <= ch }
        return if (lastIdx >= 0) lastIdx else 0
    }
    val lastWatchedEpNum = episodes
        .filter { !it.isExtra && (it.seasonNumber to it.episodeNumber) in watchedEpisodes }
        .maxOfOrNull { it.episodeNumber }
    if (lastWatchedEpNum != null) {
        val nextIdx = episodes.indexOfFirst { !it.isExtra && it.episodeNumber > lastWatchedEpNum }
        if (nextIdx >= 0) return nextIdx
        return episodes.indexOfLast { !it.isExtra && it.episodeNumber == lastWatchedEpNum }
            .takeIf { it >= 0 } ?: episodes.indexOfLast { !it.isExtra }.coerceAtLeast(0)
    }
    val totalProg = currentTotalProgress ?: 0
    if (isMangaMode && totalProg > 0) {
        val nextIdx = episodes.indexOfFirst { !it.isExtra && it.episodeNumber > totalProg }
        if (nextIdx >= 0) return nextIdx
        val lastIdx = episodes.indexOfLast { !it.isExtra && it.episodeNumber <= totalProg }
        if (lastIdx >= 0) return lastIdx
    }
    if (!isMangaMode && watchedEpisodes.isEmpty() && totalProg > 0 && selectedSeasonNumber > 0) {
        val priorCount = seasons
            .filter { it.seasonNumber in 1 until selectedSeasonNumber }
            .sumOf { s -> maxOf(s.episodeCount, episodesBySeason[s.seasonNumber]?.count { !it.isExtra } ?: 0) }
        val watchedInThisSeason = (totalProg - priorCount).coerceAtLeast(0)
        if (watchedInThisSeason > 0) {
            val nextIdx = episodes.indexOfFirst { !it.isExtra && it.episodeNumber > watchedInThisSeason }
            return if (nextIdx >= 0) nextIdx else episodes.indexOfLast { !it.isExtra }.coerceAtLeast(0)
        }
    }
    return 0
}

/**
 * 1:1 Nuvio Reference Parity: Seasons & Episode Tracking Items emitted directly into the parent
 * LazyColumn so 1,000+ chapters/volumes scroll at locked 120Hz with zero "Show More" slicing.
 */
@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.detailSeriesItems(
    seriesState: DetailSeriesUiState,
    seasons: List<MediaSeason>,
    episodes: List<MediaEpisode>,
    watchedEpisodes: Set<Pair<Int, Int>>, // Set of (seasonNumber, episodeNumber)
    selectedSeasonNumber: Int,
    fallbackBackdropUrl: String?,
    fallbackCoverUrl: String? = null,
    onSelectSeason: (Int) -> Unit,
    onToggleEpisodeWatched: (MediaEpisode) -> Unit,
    onToggleSeasonWatched: (Int) -> Unit,
    onOpenEpisodeDetail: (MediaEpisode) -> Unit,
    episodeMetaMap: Map<Pair<Int, Int>, EpisodeProgressEntity> = emptyMap(),
    seasonMetaMap: Map<Int, com.omnitrack.app.data.db.entity.SeasonMetaEntity> = emptyMap(),
    episodesBySeason: Map<Int, List<MediaEpisode>> = emptyMap(),
    layoutScale: Float = 1.0f,
    onSeasonViewModeChanged: ((String) -> Unit)? = null,
    onLayoutModeChanged: ((EpisodeLayoutMode) -> Unit)? = null,
    onResetLayoutToCategoryDefault: (() -> Unit)? = null,
    onSelectProgressUnit: ((String) -> Unit)? = null,
    isFillerSkipEnabled: Boolean = false,
    onToggleSkipFillers: (() -> Unit)? = null,
    isMangaMode: Boolean = false,
    isMangaSeasonGrouped: Boolean = false,
    isLightNovelVolumeMode: Boolean = false,
    currentTotalProgress: Int? = null,
    onStepProgress: ((Int) -> Unit)? = null,
    onJumpToProgress: ((Int) -> Unit)? = null,
    hiddenSeasonsCount: Int = 0,
    onOpenManageSeasons: (() -> Unit)? = null,
    linkedSeasonEntities: Map<Int, com.omnitrack.app.data.db.entity.MediaItemEntity> = emptyMap(),
    currentMediaId: Long = -1L,
    onJumpToVerticalEpisodeOffset: ((Int) -> Unit)? = null,
    localEpubByVolumeNumber: Map<Int, com.omnitrack.app.data.db.entity.LocalEpubFileEntity> = emptyMap(),
    onOpenLocalEpub: ((com.omnitrack.app.data.db.entity.LocalEpubFileEntity) -> Unit)? = null,
    onLinkLocalEpubToVolume: ((Int) -> Unit)? = null,
    horizontalJumpTick: Int = 0,
    horizontalJumpTargetIdx: Int = 0
) {
    if (seasons.isEmpty() && episodes.isEmpty() && episodesBySeason.isEmpty()) {
        return
    }

    val hasSeasonPosters = seasons.any { !it.posterUrl.isNullOrBlank() }
    val hasDistinctBookPosters = if (isMangaMode && isMangaSeasonGrouped) {
        seasons.mapNotNull { it.posterUrl?.takeIf { u -> u.isNotBlank() } }.distinct().size > 1
    } else {
        hasSeasonPosters
    }
    val totalItemsAcrossSeasons = episodesBySeason.values.sumOf { it.size }.takeIf { it > 0 } ?: episodes.size
    val useProgressAsWatchedTruth = isMangaMode &&
        watchedEpisodes.isEmpty() &&
        (currentTotalProgress ?: 0) > 0
    fun isEpWatched(ep: MediaEpisode): Boolean {
        if (ep.isExtra) {
            return (ep.seasonNumber to ep.episodeNumber) in watchedEpisodes
        }
        return if (useProgressAsWatchedTruth) {
            ep.episodeNumber <= (currentTotalProgress ?: 0)
        } else {
            (ep.seasonNumber to ep.episodeNumber) in watchedEpisodes
        }
    }

    val seasonEpisodes = episodesBySeason[selectedSeasonNumber]
        ?: episodes.filter { it.seasonNumber == selectedSeasonNumber }

    val starredCount = seasonEpisodes.count { episodeMetaMap[it.seasonNumber to it.episodeNumber]?.isBookmarked == true }
    val notedCount = seasonEpisodes.count {
        val m = episodeMetaMap[it.seasonNumber to it.episodeNumber]
        !m?.userNote.isNullOrBlank() || m?.userRating != null || !m?.customLabel.isNullOrBlank()
    }
    val effectiveFilter = when {
        seriesState.activeFilter == "STARRED" && starredCount > 0 -> "STARRED"
        seriesState.activeFilter == "NOTED" && notedCount > 0 -> "NOTED"
        else -> "ALL"
    }
    val filteredSeasonEpisodes = when (effectiveFilter) {
        "STARRED" -> seasonEpisodes.filter { episodeMetaMap[it.seasonNumber to it.episodeNumber]?.isBookmarked == true }
        "NOTED" -> seasonEpisodes.filter {
            val m = episodeMetaMap[it.seasonNumber to it.episodeNumber]
            !m?.userNote.isNullOrBlank() || m?.userRating != null || !m?.customLabel.isNullOrBlank()
        }
        else -> seasonEpisodes
    }

    val handleEpisodeClick: (MediaEpisode) -> Unit = { ep ->
        val isWatched = isEpWatched(ep)
        if (!isWatched && isFillerSkipEnabled) {
            val precedingFillers = seasonEpisodes.filter {
                it.episodeNumber < ep.episodeNumber &&
                    it.isFiller &&
                    (it.seasonNumber to it.episodeNumber) !in watchedEpisodes
            }
            if (precedingFillers.isNotEmpty()) {
                seriesState.fillerPromptEpisode = ep
            } else {
                onToggleEpisodeWatched(ep)
            }
        } else {
            onToggleEpisodeWatched(ep)
        }
    }

    // 1. Seasons Section Header & Poster/Text Selector
    val showSeasonsBlock = seasons.size > 1 || (hiddenSeasonsCount > 0 && onOpenManageSeasons != null)
    if (showSeasonsBlock) {
        item(key = "series_seasons_selector", contentType = "series_seasons") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = tween(280)),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val seasonSectionTitle = when {
                        isLightNovelVolumeMode -> "Volumes"
                        isMangaMode && isMangaSeasonGrouped && seasons.any { it.name.startsWith("Book", ignoreCase = true) } -> "Books & Arcs"
                        isMangaMode && isMangaSeasonGrouped -> "Seasons"
                        isMangaMode -> "Volumes"
                        else -> "Seasons"
                    }
                    Row(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = seasonSectionTitle,
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (hiddenSeasonsCount > 0) {
                            Text(
                                text = "$hiddenSeasonsCount hidden",
                                color = TextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.White.copy(alpha = 0.06f))
                                    .clickable(enabled = onOpenManageSeasons != null) {
                                        onOpenManageSeasons?.invoke()
                                    }
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (onOpenManageSeasons != null && !isMangaMode && !isLightNovelVolumeMode) {
                            IconButton(
                                onClick = onOpenManageSeasons,
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = "Manage & Customize Seasons",
                                    tint = com.omnitrack.app.ui.theme.AccentGold,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        if (hasDistinctBookPosters) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .clickable {
                                        val next = if (seriesState.currentSeasonViewMode == "Posters") "Text" else "Posters"
                                        seriesState.currentSeasonViewMode = next
                                        onSeasonViewModeChanged?.invoke(next)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (seriesState.currentSeasonViewMode == "Posters") "Posters" else "Text",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                Crossfade(
                    targetState = if (hasDistinctBookPosters) seriesState.currentSeasonViewMode else "Text",
                    animationSpec = tween(220),
                    label = "season_view_mode"
                ) { mode ->
                    if (mode == "Posters" && hasDistinctBookPosters) {
                        SeasonPosterScrollRow(
                            seasons = seasons,
                            selectedSeasonNumber = selectedSeasonNumber,
                            episodes = episodes,
                            episodesBySeason = episodesBySeason,
                            watchedEpisodes = watchedEpisodes,
                            seasonMetaMap = seasonMetaMap,
                            fallbackImageUrl = fallbackCoverUrl,
                            useProgressAsWatchedTruth = useProgressAsWatchedTruth,
                            currentTotalProgress = currentTotalProgress,
                            onSelectSeason = onSelectSeason,
                            onLongPressSeason = { seriesState.activeActionSheetSeason = it }
                        )
                    } else {
                        SeasonTextChipScrollRow(
                            seasons = seasons,
                            selectedSeasonNumber = selectedSeasonNumber,
                            episodes = episodes,
                            episodesBySeason = episodesBySeason,
                            watchedEpisodes = watchedEpisodes,
                            seasonMetaMap = seasonMetaMap,
                            useProgressAsWatchedTruth = useProgressAsWatchedTruth,
                            currentTotalProgress = currentTotalProgress,
                            onSelectSeason = onSelectSeason,
                            onLongPressSeason = { seriesState.activeActionSheetSeason = it }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // 2. Episodes / Chapters / Volumes Header + Controls Bar + Dynamic Filter Pills
    item(key = "series_controls_header", contentType = "series_controls") {
        val currentSeason = seasons.firstOrNull { it.seasonNumber == selectedSeasonNumber }
        val totalInSeason = currentSeason?.episodeCount ?: seasonEpisodes.size
        val watchedInSeason = if (useProgressAsWatchedTruth) {
            seasonEpisodes.count { it.episodeNumber <= (currentTotalProgress ?: 0) }
        } else {
            seasonEpisodes.count { (it.seasonNumber to it.episodeNumber) in watchedEpisodes }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val haptic = LocalHapticFeedback.current
                var showUnitMenu by remember { mutableStateOf(false) }
                Column {
                    Box {
                        Text(
                            text = if (isLightNovelVolumeMode) "Volumes" else if (isMangaMode) "Chapters" else "Episodes",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            modifier = if (onSelectProgressUnit != null) {
                                Modifier.combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        showUnitMenu = true
                                    }
                                )
                            } else Modifier
                        )
                        if (onSelectProgressUnit != null) {
                            DropdownMenu(
                                expanded = showUnitMenu,
                                onDismissRequest = { showUnitMenu = false },
                                containerColor = Color(0xFF1A1A1E)
                            ) {
                                listOf("CHAPTERS" to "Chapters", "VOLUMES" to "Volumes").forEach { (unitKey, label) ->
                                    val isSel = (unitKey == "VOLUMES") == isLightNovelVolumeMode
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = label,
                                                color = if (isSel) AccentGold else Color.White,
                                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                            )
                                        },
                                        onClick = {
                                            showUnitMenu = false
                                            onSelectProgressUnit(unitKey)
                                        }
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = if (isMangaMode) "$watchedInSeason of $totalInSeason read" else "$watchedInSeason of $totalInSeason watched",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (!showSeasonsBlock && onOpenManageSeasons != null && !isMangaMode && !isLightNovelVolumeMode) {
                        IconButton(
                            onClick = onOpenManageSeasons,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LibraryAdd,
                                contentDescription = "Merge & Customize Seasons",
                                tint = AccentGold,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onClick = {
                                    val nextMode = if (isLightNovelVolumeMode) {
                                        when (seriesState.currentLayoutMode) {
                                            EpisodeLayoutMode.HORIZONTAL -> EpisodeLayoutMode.LIST
                                            EpisodeLayoutMode.LIST -> EpisodeLayoutMode.VERTICAL_CARD
                                            EpisodeLayoutMode.VERTICAL_CARD -> EpisodeLayoutMode.POSTER_GRID
                                            EpisodeLayoutMode.POSTER_GRID -> EpisodeLayoutMode.TEXT_ONLY
                                            EpisodeLayoutMode.TEXT_ONLY -> EpisodeLayoutMode.HORIZONTAL
                                        }
                                    } else {
                                        when (seriesState.currentLayoutMode) {
                                            EpisodeLayoutMode.HORIZONTAL -> EpisodeLayoutMode.LIST
                                            EpisodeLayoutMode.LIST -> EpisodeLayoutMode.VERTICAL_CARD
                                            EpisodeLayoutMode.VERTICAL_CARD, EpisodeLayoutMode.POSTER_GRID -> EpisodeLayoutMode.TEXT_ONLY
                                            EpisodeLayoutMode.TEXT_ONLY -> EpisodeLayoutMode.HORIZONTAL
                                        }
                                    }
                                    seriesState.currentLayoutMode = nextMode
                                    onLayoutModeChanged?.invoke(nextMode)
                                },
                                onLongClick = onResetLayoutToCategoryDefault?.let { reset ->
                                    {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        reset()
                                    }
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        val displayMode = if (!isLightNovelVolumeMode && seriesState.currentLayoutMode == EpisodeLayoutMode.POSTER_GRID) {
                            EpisodeLayoutMode.LIST
                        } else {
                            seriesState.currentLayoutMode
                        }
                        val iconVector = when (displayMode) {
                            EpisodeLayoutMode.HORIZONTAL -> Icons.Default.ViewStream
                            EpisodeLayoutMode.LIST -> Icons.Default.ViewAgenda
                            EpisodeLayoutMode.VERTICAL_CARD -> Icons.Default.ViewCarousel
                            EpisodeLayoutMode.POSTER_GRID -> Icons.Default.GridView
                            EpisodeLayoutMode.TEXT_ONLY -> Icons.AutoMirrored.Filled.FormatListBulleted
                        }
                        Icon(
                            imageVector = iconVector,
                            contentDescription = "Switch Layout (hold to reset)",
                            tint = AccentJade,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            val effectiveRenderMode = if (!isLightNovelVolumeMode && seriesState.currentLayoutMode == EpisodeLayoutMode.POSTER_GRID) {
                EpisodeLayoutMode.LIST
            } else {
                seriesState.currentLayoutMode
            }
            val resumeEpIdx = computeResumeEpisodeIndex(
                episodes = filteredSeasonEpisodes,
                watchedEpisodes = watchedEpisodes,
                seasons = seasons,
                episodesBySeason = episodesBySeason,
                selectedSeasonNumber = selectedSeasonNumber,
                useProgressAsWatchedTruth = useProgressAsWatchedTruth,
                currentTotalProgress = currentTotalProgress,
                isMangaMode = isMangaMode
            )
            val canJumpNext = when (effectiveRenderMode) {
                EpisodeLayoutMode.HORIZONTAL -> true
                else -> onJumpToVerticalEpisodeOffset != null
            }
            val showNextPill = canJumpNext &&
                resumeEpIdx > 0 &&
                resumeEpIdx < filteredSeasonEpisodes.size &&
                !filteredSeasonEpisodes[resumeEpIdx].isExtra
            val hasFillersInSeason = seasonEpisodes.any { it.isFiller }
            val showCompactControlsRow = (isMangaMode && onStepProgress != null) || showNextPill || hasFillersInSeason

            if (showCompactControlsRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isMangaMode && onStepProgress != null) {
                        val chValue = currentTotalProgress ?: watchedEpisodes.size
                        val unitPrefix = if (isLightNovelVolumeMode) "Vol." else "Ch."
                        Row(
                            modifier = Modifier
                                .height(26.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(Color.White.copy(alpha = 0.08f)),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .height(26.dp)
                                    .clickable { onStepProgress(-1) }
                                    .padding(horizontal = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "−1",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.88f)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(14.dp)
                                    .background(Color.White.copy(alpha = 0.10f))
                            )
                            Row(
                                modifier = Modifier
                                    .height(26.dp)
                                    .then(
                                        if (onJumpToProgress != null) Modifier.clickable { seriesState.showJumpDialog = true }
                                        else Modifier
                                    )
                                    .padding(horizontal = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "$unitPrefix $chValue",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                if (onJumpToProgress != null) {
                                    Icon(
                                        imageVector = Icons.Default.Keyboard,
                                        contentDescription = "Jump",
                                        tint = Color.White.copy(alpha = 0.65f),
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(14.dp)
                                    .background(Color.White.copy(alpha = 0.10f))
                            )
                            Box(
                                modifier = Modifier
                                    .height(26.dp)
                                    .clickable { onStepProgress(1) }
                                    .padding(horizontal = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "+1",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = com.omnitrack.app.ui.theme.AccentGold
                                )
                            }
                        }
                    }

                    if (showNextPill) {
                        val nextEpNum = filteredSeasonEpisodes[resumeEpIdx].episodeNumber
                        val nextLabel = when {
                            isLightNovelVolumeMode -> "Next: Vol $nextEpNum"
                            isMangaMode -> "Next: Ch $nextEpNum"
                            else -> "Next: E$nextEpNum"
                        }
                        Box(
                            modifier = Modifier
                                .height(26.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .clickable {
                                    if (effectiveRenderMode == EpisodeLayoutMode.HORIZONTAL) {
                                        seriesState.horizontalJumpTargetIdx = resumeEpIdx
                                        seriesState.horizontalJumpTick++
                                    } else {
                                        val rowOffset = if (isLightNovelVolumeMode && effectiveRenderMode == EpisodeLayoutMode.POSTER_GRID) {
                                            resumeEpIdx / 3
                                        } else {
                                            resumeEpIdx
                                        }
                                        onJumpToVerticalEpisodeOffset?.invoke(rowOffset)
                                    }
                                }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = nextLabel,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }

                    if (hasFillersInSeason) {
                        Box(
                            modifier = Modifier
                                .height(26.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (isFillerSkipEnabled) AccentJade.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f))
                                .clickable { onToggleSkipFillers?.invoke() }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (isFillerSkipEnabled) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = AccentJade,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                                Text(
                                    text = "Skip fillers",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isFillerSkipEnabled) AccentJade else Color.White.copy(alpha = 0.85f)
                                )
                            }
                        }
                    }
                }
            }

            if (starredCount > 0 || notedCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    @Composable
                    fun FilterChipPill(key: String, label: String, activeColor: Color) {
                        val isSelected = effectiveFilter == key
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (isSelected) activeColor.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.06f))
                                .clickable { seriesState.activeFilter = key }
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSelected) activeColor else Color.White.copy(alpha = 0.72f)
                            )
                        }
                    }

                    FilterChipPill("ALL", "All (${seasonEpisodes.size})", Color.White)
                    if (starredCount > 0) {
                        FilterChipPill("STARRED", "★ Starred ($starredCount)", AccentGold)
                    }
                    if (notedCount > 0) {
                        FilterChipPill("NOTED", "Notes & Ratings ($notedCount)", AccentArctic)
                    }
                }
            }
        }
    }

    // 3. Virtualized Episode / Volume / Chapter Items (Zero "Show More" / "Show Earlier" Buttons)
    val effectiveRenderMode = if (!isLightNovelVolumeMode && seriesState.currentLayoutMode == EpisodeLayoutMode.POSTER_GRID) {
        EpisodeLayoutMode.LIST
    } else {
        seriesState.currentLayoutMode
    }

    if (filteredSeasonEpisodes.isEmpty()) {
        item(key = "series_empty_$selectedSeasonNumber", contentType = "series_empty") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp, horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (effectiveFilter != "ALL") "No matching starred or noted entries" else if (isMangaMode) "No entries listed yet" else "Season in production • Episodes will appear as broadcast dates are announced",
                    color = TextMuted,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    } else if (isLightNovelVolumeMode && effectiveRenderMode == EpisodeLayoutMode.POSTER_GRID) {
        val rows = filteredSeasonEpisodes.chunked(3)
        itemsIndexed(
            items = rows,
            key = { rowIdx, row -> "ln_grid_${selectedSeasonNumber}_${effectiveFilter}_${rowIdx}_${row.firstOrNull()?.episodeNumber}" },
            contentType = { _, _ -> "ln_grid_row" }
        ) { _, rowItems ->
            LightNovelVolumePosterRow(
                rowItems = rowItems,
                isEpWatched = ::isEpWatched,
                fallbackCoverUrl = fallbackCoverUrl,
                episodeMetaMap = episodeMetaMap,
                onToggleWatched = handleEpisodeClick,
                onOpenDetail = onOpenEpisodeDetail,
                onLongPress = { seriesState.activeActionSheetEpisode = it },
                localEpubByVolumeNumber = localEpubByVolumeNumber,
                onOpenLocalEpub = onOpenLocalEpub,
                onLinkLocalEpubToVolume = onLinkLocalEpubToVolume,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )
        }
    } else {
        when (effectiveRenderMode) {
            EpisodeLayoutMode.HORIZONTAL -> {
                item(key = "series_horiz_${currentMediaId}_${selectedSeasonNumber}_$effectiveFilter", contentType = "series_horiz") {
                    EpisodeHorizontalRow(
                        episodes = filteredSeasonEpisodes,
                        watchedEpisodes = watchedEpisodes,
                        seasons = seasons,
                        episodesBySeason = episodesBySeason,
                        selectedSeasonNumber = selectedSeasonNumber,
                        currentMediaId = currentMediaId,
                        filterKey = effectiveFilter,
                        fallbackImageUrl = if (isMangaMode) fallbackCoverUrl else fallbackBackdropUrl,
                        scale = layoutScale,
                        onToggleWatched = handleEpisodeClick,
                        onOpenDetail = onOpenEpisodeDetail,
                        onLongPress = { seriesState.activeActionSheetEpisode = it },
                        episodeMetaMap = episodeMetaMap,
                        useProgressAsWatchedTruth = useProgressAsWatchedTruth,
                        currentTotalProgress = currentTotalProgress,
                        isMangaMode = isMangaMode,
                        isLightNovelVolumeMode = isLightNovelVolumeMode,
                        localEpubByVolumeNumber = localEpubByVolumeNumber,
                        onOpenLocalEpub = onOpenLocalEpub,
                        onLinkLocalEpubToVolume = onLinkLocalEpubToVolume,
                        horizontalJumpTick = seriesState.horizontalJumpTick,
                        horizontalJumpTargetIdx = seriesState.horizontalJumpTargetIdx
                    )
                }
            }

            EpisodeLayoutMode.LIST -> {
                val listCardHeight = if (isLightNovelVolumeMode) (116.dp * layoutScale).coerceAtLeast(98.dp) else (120.dp * layoutScale).coerceAtLeast(96.dp)
                val listImageWidth = if (isLightNovelVolumeMode) (78.dp * layoutScale).coerceAtLeast(66.dp) else (120.dp * layoutScale).coerceAtLeast(96.dp)
                val effectiveFallback = if (isMangaMode) fallbackCoverUrl else fallbackBackdropUrl
                itemsIndexed(
                    items = filteredSeasonEpisodes,
                    key = { idx, ep -> "ep_list_${ep.seasonNumber}_${ep.episodeNumber}_${ep.id}_$idx" },
                    contentType = { _, _ -> "ep_list_card" }
                ) { _, episode ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                    ) {
                        EpisodeListCardItem(
                            episode = episode,
                            isWatched = isEpWatched(episode),
                            fallbackImageUrl = effectiveFallback,
                            cardHeight = listCardHeight,
                            imageWidth = listImageWidth,
                            onToggleWatched = { handleEpisodeClick(episode) },
                            onOpenDetail = { onOpenEpisodeDetail(episode) },
                            onLongPress = { seriesState.activeActionSheetEpisode = episode },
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

            EpisodeLayoutMode.VERTICAL_CARD, EpisodeLayoutMode.POSTER_GRID -> {
                val effectiveFallback = if (isMangaMode) fallbackCoverUrl else fallbackBackdropUrl
                itemsIndexed(
                    items = filteredSeasonEpisodes,
                    key = { idx, ep -> "ep_vcard_${ep.seasonNumber}_${ep.episodeNumber}_${ep.id}_$idx" },
                    contentType = { _, _ -> "ep_vcard" }
                ) { _, episode ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 7.dp)
                    ) {
                        EpisodeVerticalCardItem(
                            episode = episode,
                            isWatched = isEpWatched(episode),
                            fallbackImageUrl = effectiveFallback,
                            scale = layoutScale,
                            onToggleWatched = { handleEpisodeClick(episode) },
                            onOpenDetail = { onOpenEpisodeDetail(episode) },
                            onLongPress = { seriesState.activeActionSheetEpisode = episode },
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

            EpisodeLayoutMode.TEXT_ONLY -> {
                itemsIndexed(
                    items = filteredSeasonEpisodes,
                    key = { idx, ep -> "ep_text_${ep.seasonNumber}_${ep.episodeNumber}_${ep.id}_$idx" },
                    contentType = { _, _ -> "ep_text" }
                ) { idx, episode ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    ) {
                        EpisodeTextOnlyChecklistRow(
                            episode = episode,
                            isWatched = isEpWatched(episode),
                            onToggleWatched = { handleEpisodeClick(episode) },
                            onOpenDetail = { onOpenEpisodeDetail(episode) },
                            onLongPress = { seriesState.activeActionSheetEpisode = episode },
                            meta = episodeMetaMap[episode.seasonNumber to episode.episodeNumber],
                            isMangaMode = isMangaMode,
                            isLightNovelVolumeMode = isLightNovelVolumeMode,
                            matchedLocalEpub = if (isLightNovelVolumeMode) localEpubByVolumeNumber[episode.episodeNumber] else null,
                            onOpenLocalEpub = onOpenLocalEpub,
                            onLinkLocalEpubToVolume = if (isLightNovelVolumeMode) onLinkLocalEpubToVolume else null
                        )
                        if (idx < filteredSeasonEpisodes.lastIndex) {
                            androidx.compose.material3.HorizontalDivider(
                                color = Color.White.copy(alpha = 0.08f),
                                thickness = 0.5.dp
                            )
                        }
                    }
                }
            }
        }
    }

    item(key = "series_end_spacer", contentType = "spacer") {
        Spacer(modifier = Modifier.height(20.dp))
    }
}
