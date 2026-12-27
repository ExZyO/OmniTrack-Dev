package com.omnitrack.app.ui.screens.audiobook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.audiobook.AudiobookChapter
import com.omnitrack.app.data.audiobook.AudiobookOmnibusMatcher
import com.omnitrack.app.data.audiobook.AudiobookPlayerUiState
import com.omnitrack.app.data.audiobook.AudiobookSettings
import com.omnitrack.app.data.audiobook.AudiobookSleepUiState
import com.omnitrack.app.data.audiobook.AudiobookTimeMath
import com.omnitrack.app.data.db.entity.AudiobookBookmarkEntity
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.ui.components.TappableSlider
import com.omnitrack.app.ui.screens.reader.ReaderCinematicBackdrop
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlin.math.roundToInt

/**
 * Borderless secondary sheets for the Audiobook Player (Audio FX, Sleep Timer, Chapters & Clips).
 * Zero pills, zero emojis, zero boxed cards — clean dark surfaces separated by space & hairlines.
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
                subtitle = "Smoothly shorten dead air between spoken lines",
                checked = state.skipSilence,
                onCheckedChange = onSetSkipSilence
            )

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
                onValueChange = { onSetVoiceBoostDb((it * 15f).roundToInt().coerceIn(0, 15)) },
                activeTrackColor = AccentGold,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f),
                thumbColor = TextPrimary
            )

            AudiobookToggleRow(
                title = "Night Volume Leveling",
                subtitle = "Softens loud bursts and lifts quiet whispers",
                checked = state.nightLeveling,
                onCheckedChange = onSetNightLeveling
            )

            AudiobookToggleRow(
                title = "Remember Per-Book Profile",
                subtitle = "Keep speed and audio FX saved separately for this book",
                checked = state.usePerBookProfile,
                onCheckedChange = onSetUsePerBookProfile
            )

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            AudiobookToggleRow(
                title = "Smart Rewind on Resume",
                subtitle = "Rewind 2-8s automatically after longer pauses",
                checked = settings.smartRewindEnabled,
                onCheckedChange = { on -> onUpdateSettings { it.copy(smartRewindEnabled = on) } }
            )

            val skipChoices = listOf(5, 10, 15, 30, 45, 60)
            SkipIntervalRow(
                label = "Rewind Interval",
                currentSec = settings.skipBackSec,
                options = skipChoices,
                onPick = { sec -> onUpdateSettings { it.copy(skipBackSec = sec) } }
            )
            SkipIntervalRow(
                label = "Forward Interval",
                currentSec = settings.skipForwardSec,
                options = skipChoices,
                onPick = { sec -> onUpdateSettings { it.copy(skipForwardSec = sec) } }
            )
            AudiobookToggleRow(
                title = "Hold Skip for Chapter",
                subtitle = "Long-press rewind/forward to jump chapters",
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
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
    activeAudiobookUri: String? = null,
    useCinematicBackdrop: Boolean = false,
    coverModel: String? = null,
    onDismiss: () -> Unit,
    onJumpToChapter: (Int) -> Unit,
    onAddBookmark: (String) -> Unit,
    onJumpToBookmark: (AudiobookBookmarkEntity) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onSwitchVolume: ((LocalAudiobookEntity) -> Unit)? = null
) {
    val sortedVolumes = remember(linkedVolumes) { AudiobookOmnibusMatcher.sortVolumes(linkedVolumes) }
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var clipNote by remember { mutableStateOf("") }

    SheetBackdropContainer(
        title = if (sortedVolumes.size > 1) "Chapters, Clips & Volumes" else "Chapters & Clips",
        useCinematicBackdrop = useCinematicBackdrop,
        coverModel = coverModel,
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                UnderlineTabItem("Chapters (${chapters.size})", activeTab == 0) { activeTab = 0 }
                UnderlineTabItem("Clips (${bookmarks.size})", activeTab == 1) { activeTab = 1 }
                if (sortedVolumes.size > 1) {
                    UnderlineTabItem("Volumes (${sortedVolumes.size})", activeTab == 2) { activeTab = 2 }
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            if (activeTab == 2 && sortedVolumes.size > 1) {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(sortedVolumes, key = { it.uri }) { vol ->
                        val isCurrent = vol.uri == activeAudiobookUri
                        val pct = if (vol.durationMs > 0L) ((vol.positionMs.toFloat() / vol.durationMs) * 100f).toInt().coerceIn(0, 100) else 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSwitchVolume?.invoke(vol)
                                    onDismiss()
                                }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = vol.displayTitle,
                                    color = if (isCurrent) AccentGold else TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${AudiobookOmnibusMatcher.volumeChapterRangeLabel(vol, true)} · $pct%",
                                    color = TextSecondary.copy(alpha = 0.6f),
                                    fontSize = 11.5.sp
                                )
                            }
                            Text(
                                text = AudiobookTimeMath.formatDurationShort(vol.durationMs),
                                color = if (isCurrent) AccentGold else TextSecondary.copy(alpha = 0.6f),
                                fontSize = 11.5.sp
                            )
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                    }
                }
            } else if (activeTab == 0) {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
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
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 12.dp)
                            )
                            Text(
                                text = AudiobookTimeMath.formatTimestamp(ch.durationMs),
                                color = TextSecondary.copy(alpha = 0.6f),
                                fontSize = 12.sp
                            )
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                    }
                }
            } else {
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
                            singleLine = true,
                            textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
                            cursorBrush = SolidColor(AccentGold),
                            decorationBox = { inner ->
                                if (clipNote.isEmpty()) {
                                    Text("Optional note for this moment...", color = TextSecondary.copy(alpha = 0.45f), fontSize = 13.sp)
                                }
                                inner()
                            }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(AccentGold)
                            .clickable {
                                onAddBookmark(clipNote)
                                clipNote = ""
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Text("Save", color = OnAccentColor, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

                if (bookmarks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("No saved audio clips yet", color = TextSecondary.copy(alpha = 0.6f), fontSize = 13.sp)
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        items(bookmarks, key = { it.id }) { bm ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJumpToBookmark(bm) }
                                    .padding(horizontal = 20.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${bm.chapterTitle} · ${AudiobookTimeMath.formatTimestamp(bm.positionMs)}",
                                        color = AccentGold,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (bm.note.isNotBlank()) {
                                        Text(
                                            text = bm.note,
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            maxLines = 2,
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
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter
    ) {
        val inner: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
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
                content()
                Spacer(Modifier.height(10.dp))
            }
        }
        if (useCinematicBackdrop) {
            ReaderCinematicBackdrop(
                coverModel = coverModel,
                topAlpha = 0.34f,
                modifier = Modifier.fillMaxWidth()
            ) {
                inner()
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AmoledBlack)
            ) {
                inner()
            }
        }
    }
}

@Composable
internal fun AudiobookToggleRow(
    title: String,
    subtitle: String,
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
            Text(subtitle, color = TextSecondary.copy(alpha = 0.62f), fontSize = 11.5.sp)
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
