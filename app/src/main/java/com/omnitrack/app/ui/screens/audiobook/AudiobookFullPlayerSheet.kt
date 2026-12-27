package com.omnitrack.app.ui.screens.audiobook

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.audiobook.AudiobookPlayerStyle
import com.omnitrack.app.data.audiobook.AudiobookPlayerUiState
import com.omnitrack.app.data.audiobook.AudiobookSettings
import com.omnitrack.app.data.audiobook.AudiobookSyncMode
import com.omnitrack.app.data.audiobook.AudiobookTimeMath
import com.omnitrack.app.data.db.entity.AudiobookBookmarkEntity
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.data.reader.EpubChapterMeta
import com.omnitrack.app.ui.components.TappableSlider
import com.omnitrack.app.ui.screens.reader.ReaderCinematicBackdrop
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.io.File

/**
 * Borderless Full Cover Audiobook Player Sheet.
 * - Matches OmniTrack's exact Settings theme accent & dark surface ramp.
 * - Supports live blurred Cinematic Backdrop from the book's cover.
 * - Zero pills, zero emojis, zero outlines around skip buttons.
 * - Chapter Sync Offset & Sync Mode live cleanly inside the top-right 3-dot menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AudiobookFullPlayerSheet(
    state: AudiobookPlayerUiState,
    settings: AudiobookSettings,
    bookmarks: List<AudiobookBookmarkEntity>,
    linkedVolumes: List<LocalAudiobookEntity> = emptyList(),
    epubChapters: List<EpubChapterMeta> = emptyList(),
    currentReaderChapterIndex: Int = 0,
    fallbackCoverModel: String? = null,
    isInsideReader: Boolean = false,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSeekChapterFraction: (Float) -> Unit,
    onUndoJump: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSkipSilence: (Boolean) -> Unit,
    onSetVoiceBoostDb: (Int) -> Unit,
    onSetNightLeveling: (Boolean) -> Unit,
    onSetUsePerBookProfile: (Boolean) -> Unit,
    onSetChapterSyncOffset: (Int) -> Unit,
    onMatchCurrentChapter: (() -> Unit)? = null,
    onSetSyncMode: (AudiobookSyncMode) -> Unit,
    onUpdateSettings: ((AudiobookSettings) -> AudiobookSettings) -> Unit,
    onStartSleepMinutes: (Int) -> Unit,
    onStartSleepEndOfChapter: () -> Unit,
    onExtendSleep: () -> Unit,
    onCancelSleep: () -> Unit,
    onJumpToChapter: (Int) -> Unit,
    onAddBookmark: (String) -> Unit,
    onJumpToBookmark: (AudiobookBookmarkEntity) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onSwitchVolume: ((LocalAudiobookEntity) -> Unit)? = null,
    onReorderVolumes: ((List<String>) -> Unit)? = null,
    onAssignVolumeStartChapter: ((uri: String, startReaderChIdx: Int) -> Unit)? = null,
    onAutoAlignVolumes: ((List<LocalAudiobookEntity>) -> Unit)? = null,
    onAddAudiobookFiles: (() -> Unit)? = null,
    onOpenEbook: (() -> Unit)? = null,
    onLinkEbookFile: (() -> Unit)? = null,
    onOpenMediaDetails: (() -> Unit)? = null,
    onReplaceAudiobookFile: (() -> Unit)? = null,
    onUnlinkActiveVolume: (() -> Unit)? = null,
    onUnlinkVolume: ((LocalAudiobookEntity) -> Unit)? = null,
    onRelinkVolume: ((LocalAudiobookEntity) -> Unit)? = null,
    onRelocateFile: (() -> Unit)? = null,
    onStopAndClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showAudioFxSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var chaptersTabInitial by remember { mutableStateOf<Int?>(null) }
    var dragPreviewFraction by remember { mutableStateOf<Float?>(null) }

    BackHandler {
        when {
            showOverflowMenu -> showOverflowMenu = false
            showAudioFxSheet -> showAudioFxSheet = false
            showSleepSheet -> showSleepSheet = false
            chaptersTabInitial != null -> chaptersTabInitial = null
            else -> onCollapse()
        }
    }

    // Zero main-thread File.exists(): state.coverPath is already validated off-thread by
    // AudiobookPlayerController, and stableImageModel preserves Coil request identity across ticks.
    val coverModel = remember(state.coverPath, fallbackCoverModel) {
        state.coverPath?.takeIf { it.isNotBlank() } ?: fallbackCoverModel?.takeIf { it.isNotBlank() }
    }
    val stableCoverImageModel = remember(coverModel) {
        coverModel?.let { path -> if (path.startsWith("/")) File(path) else path }
    }

    val sheetContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar: Collapse, Context Title, 3-Dot Overflow Menu (houses Chapter Sync Offset!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Minimize player",
                        tint = TextSecondary,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (isInsideReader) "LISTENING IN READER" else "AUDIOBOOK",
                        color = TextSecondary.copy(alpha = 0.54f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = state.title,
                        color = TextSecondary.copy(alpha = 0.85f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!isInsideReader && onOpenEbook != null) {
                    IconButton(onClick = onOpenEbook) {
                        Icon(
                            imageVector = Icons.Filled.MenuBook,
                            contentDescription = "Open ebook",
                            tint = AccentGold,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Box {
                    IconButton(onClick = { showOverflowMenu = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Player options",
                            tint = TextSecondary
                        )
                    }
                    AudiobookOverflowMenu(
                        expanded = showOverflowMenu,
                        state = state,
                        settings = settings,
                        linkedVolumeCount = linkedVolumes.size,
                        onDismiss = { showOverflowMenu = false },
                        onSetChapterSyncOffset = onSetChapterSyncOffset,
                        onMatchCurrentChapter = onMatchCurrentChapter,
                        onSetSyncMode = onSetSyncMode,
                        onUpdateSettings = onUpdateSettings,
                        onOpenVolumePicker = { chaptersTabInitial = 2 },
                        onOpenEbook = if (!isInsideReader) onOpenEbook else null,
                        onLinkEbookFile = if (!isInsideReader) onLinkEbookFile else null,
                        onOpenMediaDetails = if (!isInsideReader) onOpenMediaDetails else null,
                        onAddAudiobookFiles = onAddAudiobookFiles,
                        onReplaceAudiobookFile = onReplaceAudiobookFile,
                        onUnlinkActiveVolume = onUnlinkActiveVolume,
                        onStopAndClose = onStopAndClose
                    )
                }
            }

            // Focal Visual Anchor: Crisp 2:3 Book Poster (zero heavy shadow, 1px whisper edge)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.50f)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(DarkSurfaceElevated)
                        .border(0.75.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (stableCoverImageModel != null) {
                        AsyncImage(
                            model = stableCoverImageModel,
                            contentDescription = state.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Headphones,
                            contentDescription = null,
                            tint = AccentGold.copy(alpha = 0.7f),
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }
            }

            // Lower Thumb Zone Stack: Title + Scrubber + Borderless Transport + 5-Column Utility Row
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                state.errorMessage?.let { err ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = err,
                            color = Color(0xFFFCA5A5),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 10.dp)
                        )
                        val relocate = onRelocateFile ?: onReplaceAudiobookFile
                        if (relocate != null) {
                            Text(
                                text = "Locate File",
                                color = AccentGold,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clickable { relocate() }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = state.currentChapter?.title ?: state.title,
                        color = TextPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val totalCh = state.chapters.size.coerceAtLeast(1)
                        Text(
                            text = "Chapter ${state.currentChapterIndex + 1} of $totalCh",
                            color = TextSecondary.copy(alpha = 0.75f),
                            fontSize = 12.sp
                        )
                        val bookRem = AudiobookTimeMath.formatDurationShort(state.speedAdjustedBookRemainingMs)
                        Text(
                            text = "$bookRem left at ${formatSpeedLabel(state.playbackSpeed)}",
                            color = TextSecondary.copy(alpha = 0.52f),
                            fontSize = 12.sp
                        )
                    }
                }

                // Scrubber + Timestamps + Undo Jump (smooth drag preview, single seek + undo on release)
                val effectiveFraction = dragPreviewFraction ?: state.chapterProgressFraction
                val previewPosMs = if (dragPreviewFraction != null) {
                    (effectiveFraction * state.chapterDurationMs).toLong().coerceIn(0L, state.chapterDurationMs)
                } else {
                    state.chapterPositionMs
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    TappableSlider(
                        value = effectiveFraction,
                        onValueChange = { frac -> dragPreviewFraction = frac },
                        onValueChangeFinished = { finalFrac ->
                            dragPreviewFraction = null
                            onSeekChapterFraction(finalFrac)
                        },
                        activeTrackColor = AccentGold,
                        inactiveTrackColor = Color.White.copy(alpha = 0.14f),
                        thumbColor = TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = AudiobookTimeMath.formatTimestamp(previewPosMs),
                            color = TextSecondary.copy(alpha = 0.56f),
                            fontSize = 11.5.sp
                        )
                        state.undoJumpPoint?.let { jump ->
                            Text(
                                text = "Undo jump (${AudiobookTimeMath.formatTimestamp(jump.positionMs)})",
                                color = AccentGold,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clickable { onUndoJump() }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        val chRem = AudiobookTimeMath.formatTimestamp(
                            (state.chapterDurationMs - previewPosMs).coerceAtLeast(0L)
                        )
                        Text(
                            text = "-$chRem",
                            color = TextSecondary.copy(alpha = 0.56f),
                            fontSize = 11.5.sp
                        )
                    }
                }

                // Natural Thumb Zone Transport (ZERO Outlines on Skip Buttons; ONE Solid Accent Focal Button)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onPrevChapter, modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = Icons.Filled.SkipPrevious,
                            contentDescription = "Previous chapter",
                            tint = TextSecondary,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(10.dp))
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
                            size = 30.dp,
                            tint = TextPrimary
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(AccentGold)
                            .clickable { onTogglePlayPause() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            tint = OnAccentColor,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(10.dp))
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
                            size = 30.dp,
                            tint = TextPrimary
                        )
                    }

                    IconButton(onClick = onNextChapter, modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = Icons.Filled.SkipNext,
                            contentDescription = "Next chapter",
                            tint = TextSecondary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                // Borderless 5-Column Utility Row (Speed, Sleep, Chapters, Clip, Audio FX)
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    FullPlayerUtilityButton(
                        icon = Icons.Filled.Speed,
                        label = formatSpeedLabel(state.playbackSpeed),
                        active = state.playbackSpeed != 1.0f,
                        onClick = { showAudioFxSheet = true },
                        modifier = Modifier.weight(1f)
                    )
                    FullPlayerUtilityButton(
                        icon = Icons.Filled.Bedtime,
                        label = when {
                            state.sleepState.isActive && state.sleepState.endOfChapter -> "End Ch."
                            state.sleepState.isActive -> AudiobookTimeMath.formatDurationShort(state.sleepState.remainingMs)
                            else -> "Sleep"
                        },
                        active = state.sleepState.isActive,
                        onClick = { showSleepSheet = true },
                        modifier = Modifier.weight(1f)
                    )
                    FullPlayerUtilityButton(
                        icon = Icons.AutoMirrored.Filled.List,
                        label = "Chapters",
                        active = false,
                        onClick = { chaptersTabInitial = 0 },
                        modifier = Modifier.weight(1f)
                    )
                    FullPlayerUtilityButton(
                        icon = Icons.Filled.BookmarkBorder,
                        label = if (bookmarks.isNotEmpty()) "Clips (${bookmarks.size})" else "Clip",
                        active = bookmarks.isNotEmpty(),
                        onClick = { chaptersTabInitial = 1 },
                        modifier = Modifier.weight(1f)
                    )
                    FullPlayerUtilityButton(
                        icon = Icons.Filled.Tune,
                        label = "Audio FX",
                        active = state.skipSilence || state.voiceBoostDb > 0 || state.nightLeveling,
                        onClick = { showAudioFxSheet = true },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (settings.useCinematicBackdrop) {
            ReaderCinematicBackdrop(coverModel = coverModel, topAlpha = 0.46f) {
                sheetContent()
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AmoledBlack)
            ) {
                sheetContent()
            }
        }

        if (showAudioFxSheet) {
            AudiobookAudioFxSheet(
                state = state,
                settings = settings,
                coverModel = coverModel,
                onDismiss = { showAudioFxSheet = false },
                onSetSpeed = onSetSpeed,
                onSetSkipSilence = onSetSkipSilence,
                onSetVoiceBoostDb = onSetVoiceBoostDb,
                onSetNightLeveling = onSetNightLeveling,
                onSetUsePerBookProfile = onSetUsePerBookProfile,
                onUpdateSettings = onUpdateSettings
            )
        }

        if (showSleepSheet) {
            AudiobookSleepTimerSheet(
                sleepState = state.sleepState,
                settings = settings,
                coverModel = coverModel,
                onDismiss = { showSleepSheet = false },
                onStartMinutes = onStartSleepMinutes,
                onStartEndOfChapter = onStartSleepEndOfChapter,
                onExtend = onExtendSleep,
                onCancel = onCancelSleep,
                onUpdateSettings = onUpdateSettings
            )
        }

        chaptersTabInitial?.let { startTab ->
            AudiobookChaptersAndClipsSheet(
                initialTab = startTab,
                chapters = state.chapters,
                currentChapterIndex = state.currentChapterIndex,
                bookmarks = bookmarks,
                linkedVolumes = linkedVolumes,
                epubChapters = epubChapters,
                currentReaderChapterIndex = currentReaderChapterIndex,
                activeAudiobookUri = state.audiobookUri,
                useCinematicBackdrop = settings.useCinematicBackdrop,
                coverModel = coverModel,
                onDismiss = { chaptersTabInitial = null },
                onJumpToChapter = { idx ->
                    onJumpToChapter(idx)
                    chaptersTabInitial = null
                },
                onAddBookmark = onAddBookmark,
                onJumpToBookmark = { bm ->
                    onJumpToBookmark(bm)
                    chaptersTabInitial = null
                },
                onDeleteBookmark = onDeleteBookmark,
                onSwitchVolume = onSwitchVolume,
                onReorderVolumes = onReorderVolumes,
                onAssignVolumeStartChapter = onAssignVolumeStartChapter,
                onAutoAlignVolumes = onAutoAlignVolumes,
                onAddAudiobookFiles = onAddAudiobookFiles,
                onUnlinkVolume = onUnlinkVolume,
                onRelinkVolume = onRelinkVolume
            )
        }
    }
}

@Composable
private fun FullPlayerUtilityButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) AccentGold else TextSecondary.copy(alpha = 0.78f),
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            color = if (active) AccentGold else TextSecondary.copy(alpha = 0.72f),
            fontSize = 10.5.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
