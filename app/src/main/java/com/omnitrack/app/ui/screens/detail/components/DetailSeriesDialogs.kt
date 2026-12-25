package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.data.model.MediaSeason
import com.omnitrack.app.ui.theme.AccentJade

@Composable
fun DetailSeriesDialogs(
    seriesState: DetailSeriesUiState,
    seasons: List<MediaSeason>,
    episodes: List<MediaEpisode>,
    episodesBySeason: Map<Int, List<MediaEpisode>>,
    watchedEpisodes: Set<Pair<Int, Int>>,
    selectedSeasonNumber: Int,
    isFillerSkipEnabled: Boolean,
    isMangaMode: Boolean,
    isLightNovelVolumeMode: Boolean,
    maxTotalProgress: Int?,
    currentTotalProgress: Int?,
    onToggleEpisodeWatched: (MediaEpisode) -> Unit,
    onToggleSingleEpisodeWatched: ((MediaEpisode) -> Unit)? = null,
    onMarkPreviousWatched: (MediaEpisode) -> Unit,
    onToggleSeasonWatched: (Int) -> Unit,
    onMarkPreviousSeasonsWatched: ((Int) -> Unit)? = null,
    onMarkWatchedChoice: ((MediaEpisode, Boolean) -> Unit)? = null,
    onJumpToProgress: ((Int) -> Unit)? = null,
    seasonMetaMap: Map<Int, com.omnitrack.app.data.db.entity.SeasonMetaEntity> = emptyMap(),
    onSaveSeasonMeta: ((Int, Float?, String?) -> Unit)? = null,
    siblingSeasonEntities: Map<Int, com.omnitrack.app.data.db.entity.MediaItemEntity> = emptyMap(),
    currentMediaId: Long = -1L,
    onOpenLinkedSeasonEntry: ((com.omnitrack.app.data.db.entity.MediaItemEntity) -> Unit)? = null,
    onOpenManageSeasons: (() -> Unit)? = null
) {
    val totalItemsAcrossSeasons = remember(episodesBySeason, episodes) {
        val byMap = episodesBySeason.values.sumOf { it.size }
        if (byMap > 0) byMap else episodes.size
    }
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

    // Hold-a-Season Action Sheet (1:1 Nuvio Parity)
    seriesState.activeActionSheetSeason?.let { season ->
        val seasonLabel = season.name.ifBlank { formatSeasonLabel(season.seasonNumber) }
        val seasonEps = episodesBySeason[season.seasonNumber]
            ?: episodes.filter { it.seasonNumber == season.seasonNumber }
        val effectiveCount = maxOf(season.episodeCount, seasonEps.size)
        val watchedCount = if (seasonEps.isNotEmpty()) {
            seasonEps.count { isEpWatched(it) }
        } else {
            watchedEpisodes.count { it.first == season.seasonNumber }
        }
        val isSeasonWatched = effectiveCount > 0 && watchedCount >= effectiveCount
        val canMarkPrevious = seasons.any { it.seasonNumber in 1 until season.seasonNumber }

        val existingMeta = seasonMetaMap[season.seasonNumber]
        val linkedSibling = siblingSeasonEntities[season.seasonNumber]?.takeIf { it.id > 0L && it.id != currentMediaId }
        SeasonWatchedActionSheet(
            seasonLabel = seasonLabel,
            episodeCount = effectiveCount,
            watchedCount = watchedCount,
            isSeasonWatched = isSeasonWatched,
            canMarkPreviousSeasons = canMarkPrevious,
            isReadingMode = isMangaMode,
            initialRating = existingMeta?.userRating,
            initialNote = existingMeta?.userNote,
            onSaveSeasonMeta = onSaveSeasonMeta?.let { cb ->
                { rating, note -> cb(season.seasonNumber, rating, note) }
            },
            linkedEntryTitle = linkedSibling?.title,
            onOpenLinkedEntry = if (linkedSibling != null && onOpenLinkedSeasonEntry != null) {
                { onOpenLinkedSeasonEntry(linkedSibling) }
            } else null,
            onManageSeasons = onOpenManageSeasons,
            onDismiss = { seriesState.activeActionSheetSeason = null },
            onToggleSeasonWatched = { onToggleSeasonWatched(season.seasonNumber) },
            onMarkPreviousSeasonsWatched = { onMarkPreviousSeasonsWatched?.invoke(season.seasonNumber) }
        )
    }

    // Watched Action Sheet
    seriesState.activeActionSheetEpisode?.let { ep ->
        val currentSeasonObj = seasons.firstOrNull { it.seasonNumber == ep.seasonNumber }
        val seasonLabel = currentSeasonObj?.name ?: "Season ${ep.seasonNumber}"
        val isWatched = isEpWatched(ep)
        val seasonEps = episodesBySeason[ep.seasonNumber] ?: episodes.filter { it.seasonNumber == ep.seasonNumber }
        val isSeasonWatched = seasonEps.isNotEmpty() && seasonEps.all { isEpWatched(it) }

        EpisodeWatchedActionSheet(
            episode = ep,
            seasonLabel = seasonLabel,
            isEpisodeWatched = isWatched,
            canMarkPreviousEpisodes = ep.episodeNumber > 1 || ep.seasonNumber > 1,
            isSeasonWatched = isSeasonWatched,
            isReadingMode = isMangaMode,
            onDismiss = { seriesState.activeActionSheetEpisode = null },
            onToggleWatched = {
                if (!isWatched && isFillerSkipEnabled) {
                    val activeEps = episodesBySeason[selectedSeasonNumber]
                        ?: episodes.filter { it.seasonNumber == selectedSeasonNumber }
                    val precedingFillers = activeEps.filter {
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
            },
            onToggleSingleOnly = onToggleSingleEpisodeWatched?.let { cb -> { cb(ep) } },
            onMarkPreviousWatched = { onMarkPreviousWatched(ep) },
            onToggleSeasonWatched = { onToggleSeasonWatched(ep.seasonNumber) }
        )
    }

    // Instant Keypad Jump Dialog for Chapters & Volumes
    if (seriesState.showJumpDialog && onJumpToProgress != null) {
        val currentCh = currentTotalProgress ?: 0
        val unitName = if (isLightNovelVolumeMode) "Volume" else "Chapter"
        var inputText by remember(seriesState.showJumpDialog) { mutableStateOf(currentCh.toString()) }
        val parsedVal = inputText.trim().toIntOrNull()
        val maxVal = maxTotalProgress?.takeIf { it > 0 }
        AlertDialog(
            onDismissRequest = { seriesState.showJumpDialog = false },
            containerColor = Color(0xFF121215),
            titleContentColor = Color.White,
            textContentColor = Color.White.copy(alpha = 0.85f),
            title = {
                Text(
                    text = "Jump to $unitName",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = if (maxVal != null) "Enter $unitName number (0 – $maxVal)" else "Enter $unitName number",
                        fontSize = 12.5.sp,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { raw ->
                            inputText = raw.filter { it.isDigit() }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text(unitName, color = Color.White.copy(alpha = 0.6f)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentJade,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.20f),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            cursorColor = AccentJade
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(10, 50, 100).forEach { delta ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .clickable {
                                        val base = inputText.toIntOrNull() ?: currentCh
                                        val bumped = (base + delta).let { if (maxVal != null) it.coerceAtMost(maxVal) else it }
                                        inputText = bumped.toString()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "+$delta",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = (parsedVal ?: currentCh).coerceAtLeast(0).let {
                            if (maxVal != null) it.coerceAtMost(maxVal) else it
                        }
                        seriesState.showJumpDialog = false
                        onJumpToProgress(target)
                    }
                ) {
                    Text(
                        text = "Jump & Mark Read",
                        color = AccentJade,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { seriesState.showJumpDialog = false }) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.70f))
                }
            }
        )
    }

    // Skip Fillers Confirmation Dialog
    if (seriesState.fillerPromptEpisode != null) {
        val targetEp = seriesState.fillerPromptEpisode!!
        AlertDialog(
            onDismissRequest = { seriesState.fillerPromptEpisode = null },
            containerColor = Color(0xFF141416),
            titleContentColor = Color.White,
            textContentColor = Color.White.copy(alpha = 0.85f),
            title = {
                Text(
                    text = "Skipping Filler Episodes",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Text(
                    text = "You have skipped filler episodes before Episode ${targetEp.episodeNumber}. Would you like to mark those filler episodes as watched on your trackers, or keep them skipped?",
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val ep = targetEp
                        seriesState.fillerPromptEpisode = null
                        if (onMarkWatchedChoice != null) {
                            onMarkWatchedChoice(ep, true)
                        } else {
                            onToggleEpisodeWatched(ep)
                        }
                    }
                ) {
                    Text(
                        text = "Mark All Watched",
                        color = AccentJade,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        val ep = targetEp
                        seriesState.fillerPromptEpisode = null
                        if (onMarkWatchedChoice != null) {
                            onMarkWatchedChoice(ep, false)
                        } else {
                            onToggleEpisodeWatched(ep)
                        }
                    }
                ) {
                    Text(
                        text = "Keep Fillers Skipped",
                        color = Color.White.copy(alpha = 0.70f)
                    )
                }
            }
        )
    }
}
