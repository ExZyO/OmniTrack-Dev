package com.omnitrack.app.ui.screens.audiobook

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.omnitrack.app.data.audiobook.AudiobookChapter
import com.omnitrack.app.data.audiobook.AudiobookOmnibusMatcher
import com.omnitrack.app.data.audiobook.AudiobookPlayerUiState
import com.omnitrack.app.data.audiobook.AudiobookSettings
import com.omnitrack.app.data.audiobook.AudiobookSleepUiState
import com.omnitrack.app.data.audiobook.AudiobookTimeMath
import com.omnitrack.app.data.db.entity.AudiobookBookmarkEntity
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.data.reader.EpubChapterMeta
import com.omnitrack.app.ui.components.TappableSlider
import com.omnitrack.app.ui.screens.reader.ReaderCinematicBackdrop
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlin.math.roundToInt

/**
 * Borderless secondary sheets for the Audiobook Player (Audio FX, Sleep Timer, Chapters/Clips/Volumes).
 * Zero pills, zero emojis, OLED-black / Cinematic-backed, and camera-cutout safe.
 */
@Composable
fun AudiobookAudioFxSheet(
    state: AudiobookPlayerUiState,
    settings: AudiobookSettings,
    coverModel: String? = null,
    onDismiss: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSkipSilence: (Boolean) -> Unit,
    onSetVoiceBoostDb: (Int) -> Unit,
    onSetNightLeveling: (Boolean) -> Unit,
    onSetUsePerBookProfile: (Boolean) -> Unit,
    onUpdateSettings: ((AudiobookSettings) -> AudiobookSettings) -> Unit
) {
    SheetBackdropContainer(
        title = "Speed & Audio FX",
        useCinematicBackdrop = settings.useCinematicBackdrop,
        coverModel = coverModel,
        fullHeight = true,
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Playback Speed", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(formatSpeedLabel(state.playbackSpeed), color = AccentGold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            TappableSlider(
                value = ((state.playbackSpeed - 0.5f) / 2.5f).coerceIn(0f, 1f),
                onValueChange = { frac ->
                    val raw = 0.5f + frac * 2.5f
                    val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.5f, 3.0f)
                    onSetSpeed(snapped)
                },
                activeTrackColor = AccentGold,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f),
                thumbColor = TextPrimary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf(1.0f, 1.25f, 1.5f, 1.75f, 2.0f).forEach { preset ->
                    val selected = kotlin.math.abs(state.playbackSpeed - preset) < 0.03f
                    Text(
                        text = formatSpeedLabel(preset),
                        color = if (selected) AccentGold else TextSecondary,
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier
                            .clickable { onSetSpeed(preset) }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            AudiobookToggleRow(
                title = "Skip Silence",
                subtitle = "Trim long pauses cleanly between narrated sentences",
                checked = state.skipSilence,
                onCheckedChange = onSetSkipSilence
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Voice Boost", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = if (state.voiceBoostDb == 0) "Off" else "+${state.voiceBoostDb} dB",
                        color = if (state.voiceBoostDb > 0) AccentGold else TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                TappableSlider(
                    value = (state.voiceBoostDb / 15f).coerceIn(0f, 1f),
                    onValueChange = { frac -> onSetVoiceBoostDb((frac * 15f).roundToInt().coerceIn(0, 15)) },
                    activeTrackColor = AccentGold,
                    inactiveTrackColor = Color.White.copy(alpha = 0.14f),
                    thumbColor = TextPrimary
                )
            }

            AudiobookToggleRow(
                title = "Night Volume Leveling",
                subtitle = "Soften loud moments and lift whispers for bedtime listening",
                checked = state.nightLeveling,
                onCheckedChange = onSetNightLeveling
            )

            AudiobookToggleRow(
                title = "Save Settings for This Book Only",
                subtitle = "Keep speed and audio FX unique to this audiobook",
                checked = state.usePerBookProfile,
                onCheckedChange = onSetUsePerBookProfile
            )

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            AudiobookToggleRow(
                title = "Smart Rewind on Resume",
                subtitle = "Automatically step back 2-${settings.smartRewindMaxSec}s after a pause",
                checked = settings.smartRewindEnabled,
                onCheckedChange = { on -> onUpdateSettings { it.copy(smartRewindEnabled = on) } }
            )

            SkipIntervalRow(
                label = "Skip Backward",
                currentSec = settings.skipBackSec,
                options = listOf(5, 10, 15, 30, 45, 60),
                onPick = { sec -> onUpdateSettings { it.copy(skipBackSec = sec) } }
            )
            SkipIntervalRow(
                label = "Skip Forward",
                currentSec = settings.skipForwardSec,
                options = listOf(5, 10, 15, 30, 45, 60),
                onPick = { sec -> onUpdateSettings { it.copy(skipForwardSec = sec) } }
            )
            AudiobookToggleRow(
                title = "Hold Skip for Chapter Jump",
                subtitle = "Long-press skip buttons to jump previous / next chapter",
                checked = settings.holdSkipForChapter,
                onCheckedChange = { on -> onUpdateSettings { it.copy(holdSkipForChapter = on) } }
            )
        }
    }
}

@Composable
fun AudiobookSleepTimerSheet(
    sleepState: AudiobookSleepUiState,
    settings: AudiobookSettings,
    coverModel: String? = null,
    onDismiss: () -> Unit,
    onStartMinutes: (Int) -> Unit,
    onStartEndOfChapter: () -> Unit,
    onExtend: () -> Unit,
    onCancel: () -> Unit,
    onUpdateSettings: ((AudiobookSettings) -> AudiobookSettings) -> Unit
) {
    SheetBackdropContainer(
        title = "Sleep Timer",
        useCinematicBackdrop = settings.useCinematicBackdrop,
        coverModel = coverModel,
        fullHeight = false,
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (sleepState.isActive) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (sleepState.endOfChapter) "Stops at end of current chapter"
                        else "Stops in ${AudiobookTimeMath.formatTimestamp(sleepState.remainingMs)}",
                        color = AccentGold,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (!sleepState.endOfChapter) {
                            Text(
                                text = "+10m",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { onExtend() }
                            )
                        }
                        Text(
                            text = "Cancel",
                            color = Color(0xFFFCA5A5),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { onCancel() }
                        )
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf(15, 30, 45, 60, 90).forEach { min ->
                    Text(
                        text = "${min}m",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .clickable {
                                onStartMinutes(min)
                                onDismiss()
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onStartEndOfChapter()
                        onDismiss()
                    }
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("End of Current Chapter", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("Select", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            AudiobookToggleRow(
                title = "Gentle Fade-Out",
                subtitle = "Gradually lower volume over the last 15 seconds",
                checked = settings.sleepTimerFadeOut,
                onCheckedChange = { on -> onUpdateSettings { it.copy(sleepTimerFadeOut = on) } }
            )
            AudiobookToggleRow(
                title = "Shake to Extend",
                subtitle = "Gently shake your phone to reset the sleep timer",
                checked = settings.sleepShakeToExtend,
                onCheckedChange = { on -> onUpdateSettings { it.copy(sleepShakeToExtend = on) } }
            )
            AudiobookToggleRow(
                title = "Auto Night Sleep Timer",
                subtitle = "Automatically set a ${settings.autoNightMinutes}m timer at night (10 PM - 6 AM)",
                checked = settings.autoNightSleepEnabled,
                onCheckedChange = { on -> onUpdateSettings { it.copy(autoNightSleepEnabled = on) } }
            )
        }
    }
}

@Composable
fun AudiobookChaptersAndClipsSheet(
    initialTab: Int,
    chapters: List<AudiobookChapter>,
    currentChapterIndex: Int,
    bookmarks: List<AudiobookBookmarkEntity>,
    linkedVolumes: List<LocalAudiobookEntity> = emptyList(),
    epubChapters: List<EpubChapterMeta> = emptyList(),
    currentReaderChapterIndex: Int = 0,
    activeAudiobookUri: String? = null,
    useCinematicBackdrop: Boolean = false,
    coverModel: String? = null,
    onDismiss: () -> Unit,
    onJumpToChapter: (Int) -> Unit,
    onAddBookmark: (String) -> Unit,
    onJumpToBookmark: (AudiobookBookmarkEntity) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onSwitchVolume: ((LocalAudiobookEntity) -> Unit)? = null,
    onReorderVolumes: ((List<String>) -> Unit)? = null,
    onAssignVolumeStartChapter: ((uri: String, startReaderChIdx: Int) -> Unit)? = null,
    onAutoAlignVolumes: ((List<LocalAudiobookEntity>) -> Unit)? = null,
    onAddAudiobookFiles: (() -> Unit)? = null,
    onUnlinkVolume: ((LocalAudiobookEntity) -> Unit)? = null,
    onRelinkVolume: ((LocalAudiobookEntity) -> Unit)? = null
) {
    val sortedVolumes = remember(linkedVolumes) { AudiobookOmnibusMatcher.sortVolumes(linkedVolumes) }
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var clipNote by remember { mutableStateOf("") }
    var assignTargetVolume by remember { mutableStateOf<LocalAudiobookEntity?>(null) }
    var chapterFilter by remember { mutableStateOf("") }
    var lastUnlinkedVolume by remember { mutableStateOf<LocalAudiobookEntity?>(null) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val haptic = LocalHapticFeedback.current

    SheetBackdropContainer(
        title = when {
            assignTargetVolume != null -> "Assign Start Chapter"
            sortedVolumes.size > 1 -> "Chapters, Clips & Volumes"
            else -> "Chapters & Clips"
        },
        useCinematicBackdrop = useCinematicBackdrop,
        coverModel = coverModel,
        fullHeight = true,
        onDismiss = {
            if (assignTargetVolume != null) assignTargetVolume = null else onDismiss()
        }
    ) {
        val targetVol = assignTargetVolume
        if (targetVol != null && epubChapters.isNotEmpty()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = targetVol.displayTitle,
                        color = TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 10.dp)
                    )
                    Text(
                        text = "Use Current Ch. ${currentReaderChapterIndex + 1}",
                        color = AccentGold,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable {
                                onAssignVolumeStartChapter?.invoke(targetVol.uri, currentReaderChapterIndex)
                                assignTargetVolume = null
                            }
                            .padding(vertical = 4.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    BasicTextField(
                        value = chapterFilter,
                        onValueChange = { chapterFilter = it },
                        singleLine = true,
                        textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
                        cursorBrush = SolidColor(AccentGold),
                        decorationBox = { inner ->
                            if (chapterFilter.isEmpty()) {
                                Text("Filter book chapters...", color = TextSecondary.copy(alpha = 0.48f), fontSize = 13.sp)
                            }
                            inner()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp, modifier = Modifier.padding(top = 6.dp))
                val q = chapterFilter.trim().lowercase()
                val currentAssigned = AudiobookOmnibusMatcher.startReaderChapterOf(targetVol)
                val filteredCh = remember(epubChapters, q) {
                    if (q.isEmpty()) epubChapters.mapIndexed { idx, ch -> idx to ch }
                    else epubChapters.mapIndexedNotNull { idx, ch ->
                        if (ch.title.lowercase().contains(q) || "${idx + 1}".contains(q)) idx to ch else null
                    }
                }
                LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    items(filteredCh, key = { it.first }) { (idx, meta) ->
                        val selected = idx == currentAssigned
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onAssignVolumeStartChapter?.invoke(targetVol.uri, idx)
                                    assignTargetVolume = null
                                }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${idx + 1}. ${meta.title}",
                                color = if (selected) AccentGold else TextPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 10.dp)
                            )
                            if (selected) {
                                Text("Assigned", color = AccentGold, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.05f), thickness = 0.5.dp)
                    }
                }
            }
            return@SheetBackdropContainer
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                UnderlineTabItem("Chapters (${chapters.size})", activeTab == 0) { activeTab = 0 }
                UnderlineTabItem("Clips (${bookmarks.size})", activeTab == 1) { activeTab = 1 }
                if (sortedVolumes.size > 1 || onAddAudiobookFiles != null) {
                    UnderlineTabItem("Volumes (${sortedVolumes.size})", activeTab == 2) { activeTab = 2 }
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            if (activeTab == 2) {
                val volListState = rememberLazyListState()
                val draggableVolumes = remember { mutableStateListOf<LocalAudiobookEntity>() }
                var isDraggingVol by remember { mutableStateOf(false) }
                LaunchedEffect(sortedVolumes) {
                    if (!isDraggingVol) {
                        draggableVolumes.clear()
                        draggableVolumes.addAll(sortedVolumes)
                    }
                }
                val reorderableVolState = rememberReorderableLazyListState(volListState) { from, to ->
                    val fromIdx = draggableVolumes.indexOfFirst { it.uri == from.key }
                    val toIdx = draggableVolumes.indexOfFirst { it.uri == to.key }
                    if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                        draggableVolumes.apply { add(toIdx, removeAt(fromIdx)) }
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }

                if (draggableVolumes.size > 1 || onAddAudiobookFiles != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (draggableVolumes.size > 1 && onAutoAlignVolumes != null) {
                            Text(
                                text = "Auto-Align Chapters",
                                color = AccentGold,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clickable { onAutoAlignVolumes(draggableVolumes.toList()) }
                                    .padding(vertical = 4.dp)
                            )
                        } else {
                            Spacer(Modifier.size(1.dp))
                        }
                        if (onAddAudiobookFiles != null) {
                            Row(
                                modifier = Modifier
                                    .clickable {
                                        onDismiss()
                                        onAddAudiobookFiles()
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp))
                                Text("Add Volume", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                }

                LazyColumn(
                    state = volListState,
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    itemsIndexed(draggableVolumes, key = { _, it -> it.uri }) { _, vol ->
                        val isCurrent = vol.uri == activeAudiobookUri
                        val pct = if (vol.durationMs > 0L) ((vol.positionMs.toFloat() / vol.durationMs) * 100f).toInt().coerceIn(0, 100) else 0
                        ReorderableItem(reorderableVolState, key = vol.uri) { isDragging ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .zIndex(if (isDragging) 10f else 1f)
                                    .background(if (isDragging) Color.White.copy(alpha = 0.07f) else Color.Transparent)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onSwitchVolume?.invoke(vol)
                                            onDismiss()
                                        }
                                        .padding(start = 6.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Left X button: unlink volume safely (never deletes file; Undo bar restores)
                                    if (onUnlinkVolume != null) {
                                        IconButton(
                                            onClick = {
                                                lastUnlinkedVolume = vol
                                                onUnlinkVolume(vol)
                                            },
                                            modifier = Modifier.size(38.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = "Unlink volume",
                                                tint = TextSecondary.copy(alpha = 0.6f),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                                        Text(
                                            text = vol.displayTitle,
                                            color = if (isCurrent) AccentGold else TextPrimary,
                                            fontSize = 13.5.sp,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${AudiobookOmnibusMatcher.volumeChapterRangeLabel(vol, draggableVolumes.size > 1)} · $pct% · ${AudiobookTimeMath.formatDurationShort(vol.durationMs)}",
                                            color = TextSecondary.copy(alpha = 0.62f),
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (epubChapters.isNotEmpty() && onAssignVolumeStartChapter != null) {
                                            Text(
                                                text = "Assign Start Chapter",
                                                color = AccentGold,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier
                                                    .clickable {
                                                        chapterFilter = ""
                                                        assignTargetVolume = vol
                                                    }
                                                    .padding(top = 4.dp, bottom = 2.dp)
                                            )
                                        }
                                    }
                                    // Right drag handle matching Artwork Priority
                                    if (draggableVolumes.size > 1 && onReorderVolumes != null) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .draggableHandle(
                                                    onDragStarted = {
                                                        isDraggingVol = true
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    },
                                                    onDragStopped = {
                                                        isDraggingVol = false
                                                        onReorderVolumes(draggableVolumes.map { it.uri })
                                                    }
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.DragHandle,
                                                contentDescription = "Drag to reorder",
                                                tint = if (isDragging) AccentGold else TextSecondary,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                            }
                        }
                    }
                }

                lastUnlinkedVolume?.let { removed ->
                    if (onRelinkVolume != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color.White.copy(alpha = 0.09f))
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Unlinked ${removed.displayTitle}",
                                color = TextPrimary,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 12.dp)
                            )
                            Text(
                                text = "Undo",
                                color = AccentGold,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clickable {
                                        onRelinkVolume(removed)
                                        lastUnlinkedVolume = null
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            } else if (activeTab == 0) {
                LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    items(chapters, key = { "${it.index}_${it.startMs}" }) { ch ->
                        val isCurrent = ch.index == currentChapterIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onJumpToChapter(ch.index) }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = ch.title,
                                color = if (isCurrent) AccentGold else TextPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 12.dp)
                            )
                            Text(
                                text = AudiobookTimeMath.formatTimestamp(ch.durationMs),
                                color = if (isCurrent) AccentGold else TextSecondary.copy(alpha = 0.6f),
                                fontSize = 11.5.sp
                            )
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                    }
                }
            } else {
                val saveCurrentClip: () -> Unit = {
                    onAddBookmark(clipNote)
                    clipNote = ""
                    keyboardController?.hide()
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        BasicTextField(
                            value = clipNote,
                            onValueChange = { clipNote = it },
                            maxLines = 3,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { saveCurrentClip() }),
                            textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
                            cursorBrush = SolidColor(AccentGold),
                            decorationBox = { inner ->
                                if (clipNote.isEmpty()) {
                                    Text("Optional note for this moment...", color = TextSecondary.copy(alpha = 0.45f), fontSize = 13.sp)
                                }
                                inner()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Text(
                        text = "Save Clip",
                        color = OnAccentColor,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(AccentGold)
                            .clickable { saveCurrentClip() }
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

                if (bookmarks.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No audio clips saved yet",
                            color = TextSecondary.copy(alpha = 0.55f),
                            fontSize = 13.sp
                        )
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        items(bookmarks, key = { it.id }) { bm ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJumpToBookmark(bm) }
                                    .padding(horizontal = 20.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(
                                        text = "${bm.chapterTitle} · ${AudiobookTimeMath.formatTimestamp(bm.positionMs)}",
                                        color = AccentGold,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (bm.note.isNotBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = bm.note,
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                IconButton(onClick = { onDeleteBookmark(bm.id) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete clip", tint = TextSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                            HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetBackdropContainer(
    title: String,
    useCinematicBackdrop: Boolean = false,
    coverModel: String? = null,
    fullHeight: Boolean = false,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    BackHandler { onDismiss() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (fullHeight) AmoledBlack else Color.Black.copy(alpha = 0.65f))
            .clickable(enabled = !fullHeight, onClick = onDismiss)
            .then(if (!fullHeight) Modifier.statusBarsPadding().displayCutoutPadding() else Modifier)
            .imePadding(),
        contentAlignment = Alignment.BottomCenter
    ) {
        val sheetHeightMod = if (fullHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
        val inner: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (fullHeight) Modifier.fillMaxSize().statusBarsPadding().displayCutoutPadding() else Modifier)
                    .clickable(enabled = false) {}
                    .navigationBarsPadding()
            ) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                Box(
                    modifier = if (fullHeight) Modifier.fillMaxWidth().weight(1f)
                    else Modifier.fillMaxWidth().weight(1f, fill = false)
                ) {
                    content()
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        if (useCinematicBackdrop) {
            ReaderCinematicBackdrop(
                coverModel = coverModel,
                topAlpha = 0.34f,
                fillMaxSize = fullHeight,
                modifier = sheetHeightMod
            ) {
                inner()
            }
        } else {
            Box(
                modifier = sheetHeightMod.background(AmoledBlack)
            ) {
                inner()
            }
        }
    }
}

@Composable
internal fun AudiobookToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = TextSecondary.copy(alpha = 0.62f), fontSize = 11.5.sp)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AmoledBlack,
                checkedTrackColor = AccentGold
            )
        )
    }
}

@Composable
private fun SkipIntervalRow(
    label: String,
    currentSec: Int,
    options: List<Int>,
    onPick: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            options.forEach { sec ->
                val selected = sec == currentSec
                Text(
                    text = "${sec}s",
                    color = if (selected) AccentGold else TextSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clickable { onPick(sec) }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun UnderlineTabItem(label: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            color = if (selected) TextPrimary else TextSecondary.copy(alpha = 0.55f),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 2.dp)
                .background(if (selected) AccentGold else Color.Transparent)
        )
    }
}
