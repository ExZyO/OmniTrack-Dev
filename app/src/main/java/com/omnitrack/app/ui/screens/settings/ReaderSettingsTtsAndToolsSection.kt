package com.omnitrack.app.ui.screens.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.tts.TtsCacheManager
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshotBuilder
import com.omnitrack.app.data.reader.tts.TtsDivideMode
import com.omnitrack.app.ui.screens.reader.FishApiConfigPanel
import com.omnitrack.app.ui.screens.reader.ReaderTtsCacheManagerDialog
import com.omnitrack.app.ui.screens.reader.ModalTtsConfigPanel
import com.omnitrack.app.ui.screens.reader.openAndroidTtsSettings
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ReaderSettingsTtsAndToolsSection(
    context: Context,
    live: ReaderThemeSettings,
    onLiveChange: (ReaderThemeSettings) -> Unit,
    onCommit: (ReaderThemeSettings) -> Unit,
    ttsFilterRuleCount: Int,
    onOpenTtsCharFilters: () -> Unit,
    onOpenGlobalNameReplacement: () -> Unit,
    onOpenBackupImport: () -> Unit
) {
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    ReaderSettingsSectionHeader("READ ALOUD (TTS)")

    val engineOptions = listOf(
        "EDGE" to "Edge-TTS",
        "FISH_API" to "Fish API",
        "MODAL" to "Modal Fish",
        "SYSTEM" to "System TTS"
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        engineOptions.chunked(2).forEach { rowItems ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { (key, label) ->
                    val selected = live.ttsEngine == key
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) Color.White else Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = if (selected) 1f else 0.16f), RoundedCornerShape(8.dp))
                            .clickable { onCommit(live.copy(ttsEngine = key)) }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (selected) Color.Black else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))

    if (live.ttsEngine == "MODAL") {
        ModalTtsConfigPanel(
            settings = live,
            onUpdateSettings = onCommit,
            modifier = Modifier.padding(vertical = 6.dp)
        )
        Spacer(Modifier.height(8.dp))
    } else if (live.ttsEngine == "FISH_API") {
        FishApiConfigPanel(
            settings = live,
            onUpdateSettings = onCommit,
            modifier = Modifier.padding(vertical = 6.dp)
        )
        Spacer(Modifier.height(8.dp))
    }

    ReaderSettingsSliderRow(
        label = "Volume",
        valueText = "${live.ttsVolume}",
        value = live.ttsVolume.toFloat(),
        range = 0f..15f,
        steps = 14,
        onChange = { onLiveChange(live.copy(ttsVolume = it.roundToInt().coerceIn(0, 15))) },
        onCommit = { finalVal -> onCommit(live.copy(ttsVolume = finalVal.roundToInt().coerceIn(0, 15))) }
    )
    ReaderSettingsSliderRow(
        label = "Pitch(Tone)",
        valueText = "${live.ttsPitch}",
        value = live.ttsPitch.toFloat(),
        range = 0f..20f,
        steps = 19,
        onChange = { onLiveChange(live.copy(ttsPitch = it.roundToInt().coerceIn(0, 20))) },
        onCommit = { finalVal -> onCommit(live.copy(ttsPitch = finalVal.roundToInt().coerceIn(0, 20))) }
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(1f)) {
            ReaderSettingsSliderRow(
                label = "Speed",
                valueText = "${live.ttsSpeed}",
                value = live.ttsSpeed.toFloat(),
                range = 5f..35f,
                steps = 29,
                onChange = { onLiveChange(live.copy(ttsSpeed = it.roundToInt().coerceIn(5, 35))) },
                onCommit = { finalVal -> onCommit(live.copy(ttsSpeed = finalVal.roundToInt().coerceIn(5, 35))) }
            )
        }
        IconButton(onClick = { onCommit(live.copy(ttsSpeed = 10)) }) {
            Icon(Icons.Filled.Replay, contentDescription = "Reset speed", tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }

    var showTtsDivideMenu by remember { mutableStateOf(false) }
    val activeTtsDivide = TtsDivideMode.fromKey(live.ttsDivideBy)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Divide content by", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                    .clickable { showTtsDivideMenu = true }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(activeTtsDivide.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose split mode", tint = Color.White, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(
                expanded = showTtsDivideMenu,
                onDismissRequest = { showTtsDivideMenu = false },
                containerColor = Color(0xFF1A1A1A)
            ) {
                TtsDivideMode.entries.forEach { mode ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = mode.label,
                                color = Color.White,
                                fontWeight = if (mode == activeTtsDivide) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = {
                            showTtsDivideMenu = false
                            onCommit(live.copy(ttsDivideBy = mode.key))
                        }
                    )
                }
            }
        }
    }

    ReaderSettingsSliderRow(
        label = "Speaking interval",
        valueText = "${live.ttsSpeakingIntervalMs} ms",
        value = live.ttsSpeakingIntervalMs.toFloat(),
        range = 0f..1200f,
        onChange = { onLiveChange(live.copy(ttsSpeakingIntervalMs = ((it / 50f).roundToInt() * 50).coerceIn(0, 1200))) },
        onCommit = { finalVal -> onCommit(live.copy(ttsSpeakingIntervalMs = ((finalVal / 50f).roundToInt() * 50).coerceIn(0, 1200))) }
    )
    ReaderSettingsSliderRow(
        label = "Stop after (Sleep timer)",
        valueText = if (live.ttsSleepTimerMinutes <= 0) "Off" else "${live.ttsSleepTimerMinutes} min",
        value = live.ttsSleepTimerMinutes.toFloat(),
        range = 0f..180f,
        onChange = { onLiveChange(live.copy(ttsSleepTimerMinutes = ((it / 5f).roundToInt() * 5).coerceIn(0, 180))) },
        onCommit = { finalVal -> onCommit(live.copy(ttsSleepTimerMinutes = ((finalVal / 5f).roundToInt() * 5).coerceIn(0, 180))) }
    )

    ReaderSettingsToggleRow(
        title = "Confirm before speaking",
        checked = live.ttsConfirmBeforeSpeak,
        onToggle = { onCommit(live.copy(ttsConfirmBeforeSpeak = it)) }
    )
    ReaderSettingsToggleRow(
        title = "Disable AudioFocus",
        subtitle = "Keep reading alongside other audio apps",
        checked = live.ttsDisableAudioFocus,
        onToggle = { onCommit(live.copy(ttsDisableAudioFocus = it)) }
    )
    ReaderSettingsToggleRow(
        title = "Swipe pauses & resumes",
        subtitle = "Drag to pause; release to read from there",
        checked = live.ttsSwipePauseResume,
        onToggle = { onCommit(live.copy(ttsSwipePauseResume = it)) }
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenTtsCharFilters() }
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("TTS Character Filters", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = if (ttsFilterRuleCount == 0) "No active rules" else "$ttsFilterRuleCount active rules",
                color = TextSecondary,
                fontSize = 11.5.sp
            )
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Color.White)
    }

    var showTtsCacheManager by remember { mutableStateOf(false) }
    var ttsCacheSummary by remember { mutableStateOf("Manage cached Modal, Fish API & Edge audio") }
    LaunchedEffect(showTtsCacheManager) {
        if (!showTtsCacheManager) {
            val snap = withContext(Dispatchers.IO) { TtsCacheManager.getInstance(context).loadSnapshot() }
            ttsCacheSummary = "${TtsCacheSnapshotBuilder.formatBytes(snap.grandTotal.totalBytes)} · ${snap.grandTotal.entryCount} cached files"
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { showTtsCacheManager = true }
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("TTS Audio Cache", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(ttsCacheSummary, color = TextSecondary, fontSize = 11.5.sp)
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Color.White)
    }
    if (showTtsCacheManager) {
        ReaderTtsCacheManagerDialog(onDismiss = { showTtsCacheManager = false })
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { openAndroidTtsSettings(context) }
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Android System TTS settings",
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Icon(Icons.Filled.OpenInNew, contentDescription = null, tint = AccentGold, modifier = Modifier.size(18.dp))
    }

    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    ReaderSettingsSectionHeader("TOOLS & DATA")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenGlobalNameReplacement)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Global Name Replacement",
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Text("Open", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenBackupImport)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Import Reader Backup (.mrpro)",
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Text("Import", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
    }

    Spacer(Modifier.height(24.dp))
}
