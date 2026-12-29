package com.omnitrack.app.ui.screens.audiobook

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.audiobook.AudiobookPlayerUiState
import com.omnitrack.app.data.audiobook.AudiobookSettings
import com.omnitrack.app.data.audiobook.AudiobookTimeMath
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import androidx.compose.ui.unit.Dp
import java.io.File
import java.util.Locale

/**
 * Borderless docked audiobook bars (Compact Dock, Minimal Strip, and Library Global Mini-Bar).
 * Zero pills, zero emojis, zero harsh outlines — synced live to OmniTrack Settings themes and
 * translucent glass over Cinematic mode.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AudiobookCompactDock(
    state: AudiobookPlayerUiState,
    settings: AudiobookSettings,
    onTogglePlayPause: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onCycleSpeed: () -> Unit,
    onOpenSleep: () -> Unit,
    onExpand: () -> Unit,
    onStopAndClose: (() -> Unit)? = null,
    onRelocateFile: (() -> Unit)? = null,
    onBarHeightChanged: (Dp) -> Unit = {},
    bottomFooterClearanceDp: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val surfaceBg = if (settings.useCinematicBackdrop) AmoledBlack.copy(alpha = 0.88f) else AmoledBlack

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = bottomFooterClearanceDp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surfaceBg)
                .onGloballyPositioned { coords ->
                    val hDp = with(density) { coords.size.height.toDp() }
                    if (hDp > 0.dp) onBarHeightChanged(hDp)
                }
        ) {
        AudiobookProgressHairline(progress = state.chapterProgressFraction)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onExpand() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.currentChapter?.title ?: state.title,
                        color = TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    val chPos = AudiobookTimeMath.formatTimestamp(state.chapterPositionMs)
                    val chDur = AudiobookTimeMath.formatTimestamp(state.chapterDurationMs)
                    val rem = AudiobookTimeMath.formatDurationShort(state.speedAdjustedBookRemainingMs)
                    Text(
                        text = state.errorMessage ?: "$chPos / $chDur · $rem left",
                        color = if (state.errorMessage != null) Color(0xFFFCA5A5) else TextSecondary.copy(alpha = 0.65f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state.errorMessage != null && onRelocateFile != null) {
                    Text(
                        text = "Locate",
                        color = AccentGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable { onRelocateFile() }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
                IconButton(onClick = onExpand, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowUp,
                        contentDescription = "Expand player",
                        tint = TextSecondary
                    )
                }
                if (onStopAndClose != null) {
                    IconButton(onClick = onStopAndClose, modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close audiobook player",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatSpeedLabel(state.playbackSpeed),
                    color = if (state.playbackSpeed != 1.0f) AccentGold else TextSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onCycleSpeed() }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .combinedClickable(
                                onClick = onSkipBack,
                                onLongClick = {
                                    if (settings.holdSkipForChapter) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onPrevChapter()
                                    }
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        AudiobookSkipIcon(
                            seconds = settings.skipBackSec,
                            forward = false,
                            size = 24.dp,
                            tint = TextPrimary
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onTogglePlayPause() },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(AccentGold),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause" else "Play",
                                tint = OnAccentColor,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .combinedClickable(
                                onClick = onSkipForward,
                                onLongClick = {
                                    if (settings.holdSkipForChapter) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onNextChapter()
                                    }
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        AudiobookSkipIcon(
                            seconds = settings.skipForwardSec,
                            forward = true,
                            size = 24.dp,
                            tint = TextPrimary
                        )
                    }
                }

                IconButton(onClick = onOpenSleep, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Bedtime,
                        contentDescription = "Sleep Timer",
                        tint = if (state.sleepState.isActive) AccentGold else TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        }
    }
}

@Composable
fun AudiobookMinimalStrip(
    state: AudiobookPlayerUiState,
    settings: AudiobookSettings,
    onTogglePlayPause: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    onExpand: () -> Unit,
    onStopAndClose: (() -> Unit)? = null,
    onBarHeightChanged: (Dp) -> Unit = {},
    bottomFooterClearanceDp: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val surfaceBg = if (settings.useCinematicBackdrop) AmoledBlack.copy(alpha = 0.86f) else AmoledBlack

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = bottomFooterClearanceDp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surfaceBg)
                .onGloballyPositioned { coords ->
                    val hDp = with(density) { coords.size.height.toDp() }
                    if (hDp > 0.dp) onBarHeightChanged(hDp)
                }
        ) {
        AudiobookProgressHairline(progress = state.chapterProgressFraction)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onExpand() }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(onClick = onExpand, modifier = Modifier.size(42.dp)) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Expand player", tint = TextSecondary, modifier = Modifier.size(22.dp))
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp)
            ) {
                Text(
                    text = state.currentChapter?.title ?: state.title,
                    color = TextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${AudiobookTimeMath.formatTimestamp(state.chapterPositionMs)} / ${AudiobookTimeMath.formatTimestamp(state.chapterDurationMs)} · ${formatSpeedLabel(state.playbackSpeed)}",
                    color = TextSecondary.copy(alpha = 0.62f),
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Shared equal-box transport controls (42dp hit boxes + 2dp uniform gap, filled Play centered inside its box)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(onClick = onSkipBack, modifier = Modifier.size(42.dp)) {
                    AudiobookSkipIcon(seconds = settings.skipBackSec, forward = false, size = 22.dp, tint = TextPrimary)
                }
                IconButton(onClick = onSkipForward, modifier = Modifier.size(42.dp)) {
                    AudiobookSkipIcon(seconds = settings.skipForwardSec, forward = true, size = 22.dp, tint = TextPrimary)
                }
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onTogglePlayPause() },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(AccentGold),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            tint = OnAccentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                if (onStopAndClose != null) {
                    IconButton(onClick = onStopAndClose, modifier = Modifier.size(42.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close audiobook player",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
        }
    }
}

@Composable
fun AudiobookGlobalMiniBar(
    state: AudiobookPlayerUiState,
    settings: AudiobookSettings,
    onTogglePlayPause: () -> Unit,
    onSkipBack: () -> Unit,
    onOpenFullPlayer: () -> Unit,
    onOpenEbook: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (!state.hasActiveBook) return
    val surfaceBg = if (settings.useCinematicBackdrop) AmoledBlack.copy(alpha = 0.92f) else AmoledBlack

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(surfaceBg)
            .clickable { onOpenFullPlayer() }
    ) {
        AudiobookProgressHairline(progress = state.chapterProgressFraction)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 32.dp, height = 44.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(DarkSurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                val coverPath = state.coverPath?.takeIf { it.isNotBlank() }
                val stableFile = androidx.compose.runtime.remember(coverPath) { coverPath?.let { File(it) } }
                if (stableFile != null) {
                    AsyncImage(
                        model = stableFile,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Headphones,
                        contentDescription = null,
                        tint = AccentGold,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val chTitle = state.currentChapter?.title.orEmpty()
                val rem = AudiobookTimeMath.formatDurationShort(state.speedAdjustedBookRemainingMs)
                Text(
                    text = if (chTitle.isNotBlank()) "$chTitle · $rem left" else "$rem left",
                    color = TextSecondary.copy(alpha = 0.65f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (onOpenEbook != null) {
                    IconButton(onClick = onOpenEbook, modifier = Modifier.size(42.dp)) {
                        Icon(
                            imageVector = Icons.Filled.MenuBook,
                            contentDescription = "Open linked ebook",
                            tint = AccentGold,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                IconButton(onClick = onSkipBack, modifier = Modifier.size(42.dp)) {
                    AudiobookSkipIcon(seconds = settings.skipBackSec, forward = false, size = 22.dp, tint = TextPrimary)
                }

                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onTogglePlayPause() },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(AccentGold),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            tint = OnAccentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AudiobookProgressHairline(progress: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp)
            .background(Color.White.copy(alpha = 0.08f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(2.dp)
                .background(AccentGold)
        )
    }
}

@Composable
internal fun AudiobookSkipIcon(
    seconds: Int,
    forward: Boolean,
    size: androidx.compose.ui.unit.Dp,
    tint: Color
) {
    // Use mirrored Replay glyph for both back and forward so both skip icons share identical
    // ring diameter, stroke weight, arrowhead balance, and optical vertical baseline.
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.Replay,
            contentDescription = if (forward) "Forward ${seconds}s" else "Rewind ${seconds}s",
            tint = tint,
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = if (forward) -1f else 1f
                    // Shift slightly upward so the drop-centered Replay ring optically centers
                    // against Play/Pause and Close icons in the same transport row.
                    translationY = -1f * density
                }
        )
        Text(
            text = seconds.toString(),
            color = tint,
            fontSize = (size.value * 0.30f).coerceIn(7f, 9.5f).sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 1.5.dp)
        )
    }
}

internal fun formatSpeedLabel(speed: Float): String {
    val rounded = (speed * 100f).toInt() / 100f
    return if (rounded % 1f == 0f) String.format(Locale.US, "%.1fx", rounded)
    else if ((rounded * 10f) % 1f == 0f) String.format(Locale.US, "%.1fx", rounded)
    else String.format(Locale.US, "%.2fx", rounded)
}
