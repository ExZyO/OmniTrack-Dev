package com.omnitrack.app.ui.screens.reader

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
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
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.tts.ReaderTtsController
import com.omnitrack.app.data.reader.tts.ReaderTtsUiState
import com.omnitrack.app.ui.components.TappableSlider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val TTS_SLIDER_BLUE = Color(0xFF3EA6FF)
private val TTS_BUFFER_GREEN = Color(0xFF22D37C)

fun openAndroidTtsSettings(context: Context) {
    val primary = Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val launched = runCatching { context.startActivity(primary); true }.getOrDefault(false)
    if (!launched) {
        val fallback = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(fallback) }
    }
}

/**
 * Hosts Read Aloud side-effects (auto-scroll, debounced slider persistence), the bottom dock,
 * and the optional screen-lock touch absorber outside `OmniReaderScreen` so the main reader
 * stays well below ART's 16,384 DEX instruction limit.
 */
@Composable
fun ReaderTtsDockHost(
    ttsController: ReaderTtsController,
    ttsState: ReaderTtsUiState,
    listState: LazyListState,
    liveReaderSettings: ReaderThemeSettings,
    showTtsControls: Boolean,
    isScreenLocked: Boolean,
    isTtsFingerScrubbing: Boolean = false,
    prefManager: PreferenceManager,
    scope: CoroutineScope,
    onUpdateLiveSettings: (ReaderThemeSettings) -> Unit,
    onOpenVoicePicker: () -> Unit,
    onOpenOptions: () -> Unit,
    onLockScreen: () -> Unit,
    onUnlockScreen: () -> Unit,
    onStopCleanup: () -> Unit,
    modifier: Modifier = Modifier,
    // Readium: visible block derived from chapter progression, not the
    // stale native listState. Null keeps native behavior.
    visibleBlockProvider: (() -> Int)? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var ttsSettingsSaveJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(liveReaderSettings) {
        ttsController.updateSettings(liveReaderSettings)
    }

    val density = androidx.compose.ui.platform.LocalDensity.current
    val scrubTrackState = remember {
        object {
            var wasScrubbing = false
            var lastScrubEndMs = 0L
        }
    }
    // Record scrub-release timestamp synchronously during composition BEFORE LaunchedEffect runs
    // so releasing a downward drag can never race and fire an extra trailing auto-scroll jump.
    if (scrubTrackState.wasScrubbing && !isTtsFingerScrubbing) {
        scrubTrackState.lastScrubEndMs = System.currentTimeMillis()
    }
    scrubTrackState.wasScrubbing = isTtsFingerScrubbing
    LaunchedEffect(
        ttsState.isActive,
        ttsState.currentSegment?.blockIndex,
        ttsState.currentSegment?.index,
        showTtsControls,
        isScreenLocked,
        isTtsFingerScrubbing
    ) {
        if (!ttsState.isActive || isTtsFingerScrubbing) return@LaunchedEffect
        val seg = ttsState.currentSegment ?: return@LaunchedEffect
        val blkIdx = seg.blockIndex
        val visible = listState.layoutInfo.visibleItemsInfo
        val viewportH = listState.layoutInfo.viewportSize.height
        if (viewportH <= 0) return@LaunchedEffect
        val topMargin = with(density) { 52.dp.roundToPx() }
        val bottomMargin = with(density) {
            (if (showTtsControls && !isScreenLocked) 256.dp else 78.dp).roundToPx()
        }
        val safeBottom = (viewportH - bottomMargin).coerceAtLeast(topMargin + 120)
        val safeHeight = (safeBottom - topMargin).coerceAtLeast(120)
        val targetInfo = visible.firstOrNull { it.index == blkIdx }
        val justFinishedScrub = System.currentTimeMillis() - scrubTrackState.lastScrubEndMs < 1_500L
        if (targetInfo == null) {
            runCatching { listState.animateScrollToItem(blkIdx, -topMargin) }
            return@LaunchedEffect
        }
        val blockTop = targetInfo.offset
        val blockBottom = targetInfo.offset + targetInfo.size
        val smoothSpec = tween<Float>(durationMillis = 220, easing = FastOutSlowInEasing)
        if (targetInfo.size <= safeHeight) {
            // If the entire paragraph fits on screen, ensure BOTH its top and bottom sit cleanly
            // inside [topMargin, safeBottom] — both during playback and after swiping up/down.
            val fullyVisible = blockTop >= topMargin && blockBottom <= safeBottom
            if (justFinishedScrub && fullyVisible) {
                return@LaunchedEffect
            }
            when {
                blockBottom > safeBottom -> {
                    val pad = if (justFinishedScrub) (safeHeight * 0.08f).toInt() else (safeHeight * 0.22f).toInt()
                    val needed = (blockBottom - safeBottom) + pad
                    val maxMove = (blockTop - topMargin).coerceAtLeast(0)
                    val delta = minOf(needed, maxMove).toFloat()
                    if (delta > 6f) runCatching { listState.animateScrollBy(delta, smoothSpec) }
                }
                blockTop < topMargin -> {
                    val pad = if (justFinishedScrub) (safeHeight * 0.08f).toInt() else (safeHeight * 0.14f).toInt()
                    val neededUp = (blockTop - topMargin) - pad
                    val minMove = (blockBottom - safeBottom).coerceAtMost(0)
                    val delta = maxOf(neededUp, minMove).toFloat()
                    if (delta < -6f) runCatching { listState.animateScrollBy(delta, smoothSpec) }
                }
            }
        } else {
            // Paragraph is taller than the screen: keep the active spoken sentence comfortably in view.
            val segLen = (seg.endOffsetInBlock - seg.startOffsetInBlock).coerceAtLeast(1)
            val estBlockChars = maxOf(seg.endOffsetInBlock, seg.startOffsetInBlock + segLen + 80)
            val segApproxRatio = (seg.startOffsetInBlock.toFloat() / estBlockChars.toFloat()).coerceIn(0f, 0.88f)
            val approxSegTop = blockTop + (targetInfo.size * segApproxRatio).toInt()
            val approxSegBottom = (approxSegTop + with(density) { 104.dp.roundToPx() }).coerceAtMost(blockBottom)
            if (justFinishedScrub && approxSegTop >= topMargin && approxSegBottom <= safeBottom) {
                return@LaunchedEffect
            }
            when {
                approxSegBottom > safeBottom -> {
                    val pad = if (justFinishedScrub) (safeHeight * 0.08f).toInt() else (safeHeight * 0.20f).toInt()
                    val delta = ((approxSegBottom - safeBottom) + pad).toFloat()
                    if (delta > 6f) runCatching { listState.animateScrollBy(delta, smoothSpec) }
                }
                approxSegTop < topMargin -> {
                    val pad = if (justFinishedScrub) (safeHeight * 0.08f).toInt() else (safeHeight * 0.12f).toInt()
                    val delta = (approxSegTop - topMargin - pad).toFloat()
                    if (delta < -6f) runCatching { listState.animateScrollBy(delta, smoothSpec) }
                }
            }
        }
    }

    if (ttsState.isActive && isScreenLocked) {
        Box(modifier = modifier.fillMaxSize()) {
            // Absorb all taps, swipes, pinches, and long-presses across the reader
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        }
                    }
            )
            // Compact icon-only bottom-right Unlock button sitting above the touch absorber
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 16.dp, bottom = 20.dp)
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xCC101012))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                    .clickable(onClick = onUnlockScreen),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = "Unlock screen",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    } else if (ttsState.isActive && (showTtsControls || (!ttsState.isPlaying && !ttsState.statusNote.isNullOrBlank()) || (ttsState.isBuffering && !ttsState.bufferingNote.isNullOrBlank()))) {
        Box(modifier = modifier.fillMaxSize()) {
            ReaderTtsOverlayDock(
                ttsState = ttsState,
                settings = liveReaderSettings,
                onVolumeChange = { v ->
                    val next = liveReaderSettings.copy(ttsVolume = v)
                    onUpdateLiveSettings(next)
                    ttsController.updateSettings(next)
                    ttsSettingsSaveJob?.cancel()
                    ttsSettingsSaveJob = scope.launch { delay(220L); prefManager.setReaderThemeSettings(next) }
                },
                onPitchChange = { p ->
                    val next = liveReaderSettings.copy(ttsPitch = p)
                    onUpdateLiveSettings(next)
                    ttsController.updateSettings(next)
                    ttsSettingsSaveJob?.cancel()
                    ttsSettingsSaveJob = scope.launch { delay(220L); prefManager.setReaderThemeSettings(next) }
                },
                onSpeedChange = { sp ->
                    val next = liveReaderSettings.copy(ttsSpeed = sp)
                    onUpdateLiveSettings(next)
                    ttsController.updateSettings(next)
                    ttsSettingsSaveJob?.cancel()
                    ttsSettingsSaveJob = scope.launch { delay(220L); prefManager.setReaderThemeSettings(next) }
                },
                onStop = {
                    ttsController.stop()
                    onStopCleanup()
                },
                onPrevPage = { ttsController.prevPage(visibleBlockProvider?.invoke() ?: listState.firstVisibleItemIndex) },
                onPrevSentence = { ttsController.prevSentence() },
                onPlayOrPause = { ttsController.playOrPause() },
                onNextSentence = { ttsController.nextSentence() },
                onNextPage = {
                    val lastVis = visibleBlockProvider?.invoke()
                        ?: listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
                        ?: listState.firstVisibleItemIndex
                    ttsController.nextPage(lastVis)
                },
                onOpenSystemTtsSettings = { openAndroidTtsSettings(context) },
                onOpenVoicePicker = onOpenVoicePicker,
                onOpenOptions = onOpenOptions,
                onLockScreen = onLockScreen,
                onFallbackToEngine = { targetEngine ->
                    val next = liveReaderSettings.copy(ttsEngine = targetEngine)
                    ttsController.switchEngineAndResume(next)
                    onUpdateLiveSettings(next)
                    scope.launch { prefManager.setReaderThemeSettings(next) }
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}

/**
 * Overlaid semi-transparent pure-black Read Aloud dock matching the user-approved layout:
 * live Volume, Pitch(Tone), and Speed sliders with `-` / `+` / Reset right on the main bar,
 * and an exact 8-icon edge-to-edge transport row (Stop, Prev Page, Prev Sentence, Pause/Play,
 * Next Sentence, Next Page, Android TTS Settings gear, More `...` options).
 */
@Composable
fun ReaderTtsOverlayDock(
    ttsState: ReaderTtsUiState,
    settings: ReaderThemeSettings,
    onVolumeChange: (Int) -> Unit,
    onPitchChange: (Int) -> Unit,
    onSpeedChange: (Int) -> Unit,
    onStop: () -> Unit,
    onPrevPage: () -> Unit,
    onPrevSentence: () -> Unit,
    onPlayOrPause: () -> Unit,
    onNextSentence: () -> Unit,
    onNextPage: () -> Unit,
    onOpenSystemTtsSettings: () -> Unit,
    onOpenVoicePicker: () -> Unit,
    onOpenOptions: () -> Unit,
    onLockScreen: () -> Unit,
    onFallbackToEngine: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val engineLabel = when (settings.ttsEngine) {
        "SYSTEM" -> "Android System TTS"
        "FISH_API" -> {
            val voice = settings.ttsFishApiVoiceDisplay.ifBlank {
                settings.ttsFishApiVoiceId.ifBlank { "Default" }
            }
            "Fish API · $voice (${settings.ttsFishApiModel})"
        }
        "MODAL" -> "Modal Fish · ${settings.ttsModalVoiceName.ifBlank { "No voice" }}"
        else -> "Edge-TTS · ${settings.ttsEdgeVoiceDisplay.ifBlank { "Andrew (US)" }}"
    }
    val statusBadge = when {
        !ttsState.statusNote.isNullOrBlank() -> ttsState.statusNote
        ttsState.isBuffering && settings.ttsEngine == "FISH_API" -> "Generating…"
        ttsState.isBuffering && !ttsState.bufferingNote.isNullOrBlank() -> "Waking…"
        ttsState.isBuffering -> "Buffering…"
        ttsState.sleepTimerRemainingSec > 0 -> {
            val mins = (ttsState.sleepTimerRemainingSec + 59) / 60
            "${mins}m timer"
        }
        (settings.ttsEngine == "EDGE" || settings.ttsEngine == "MODAL" || settings.ttsEngine == "FISH_API") &&
            (ttsState.bufferedAhead > 0 || ttsState.bufferedAheadSeconds > 0) -> {
            val sec = ttsState.bufferedAheadSeconds
            val timeStr = if (sec >= 60) "${sec / 60}m ${sec % 60}s" else "${sec}s"
            val target = ttsState.bufferedTarget.coerceAtLeast(ttsState.bufferedAhead)
            if (target > 0) "Buffered ${ttsState.bufferedAhead}/$target · $timeStr" else "Buffered $timeStr"
        }
        else -> ""
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xE8000000))
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // Compact tappable voice strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onOpenVoicePicker)
                    .padding(vertical = 2.dp, horizontal = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                !ttsState.statusNote.isNullOrBlank() -> Color(0xFFEF5350)
                                ttsState.isBuffering -> com.omnitrack.app.ui.theme.AccentGold
                                else -> TTS_BUFFER_GREEN
                            }
                        )
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = engineLabel,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = "Choose voice",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (statusBadge.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = statusBadge,
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(4.dp))
                IconButton(
                    onClick = onLockScreen,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.LockOpen,
                        contentDescription = "Lock screen",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (ttsState.isBuffering && !ttsState.bufferingNote.isNullOrBlank()) {
            Text(
                text = ttsState.bufferingNote,
                color = com.omnitrack.app.ui.theme.AccentGold,
                fontSize = 11.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp)
            )
        }

        if ((ttsState.showModalFallbackActions || ttsState.showFishApiFallbackActions) && !ttsState.statusNote.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = ttsState.statusNote,
                    color = Color(0xFFFF8A80),
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .clickable { onFallbackToEngine("EDGE") }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Use Edge-TTS", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .clickable { onFallbackToEngine("SYSTEM") }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Use System TTS", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (ttsState.showFishApiFallbackActions) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .clickable { onFallbackToEngine("MODAL") }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("Use Modal", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
        Spacer(Modifier.height(2.dp))

        // Live Volume Slider
        TtsDockSliderRow(
            label = "Volume",
            value = settings.ttsVolume,
            min = 0,
            max = 15,
            showReset = false,
            onReset = {},
            onValueChange = onVolumeChange
        )

        // Live Pitch(Tone) Slider
        TtsDockSliderRow(
            label = "Pitch(Tone)",
            value = settings.ttsPitch,
            min = 0,
            max = 20,
            showReset = false,
            onReset = {},
            onValueChange = onPitchChange
        )

        // Live Speed Slider (with Reset icon -> 10 = 1.0x)
        TtsDockSliderRow(
            label = "Speed",
            value = settings.ttsSpeed,
            min = 5,
            max = 35,
            showReset = true,
            onReset = { onSpeedChange(10) },
            onValueChange = onSpeedChange
        )

        // Exact 8-icon edge-to-edge transport & utility row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onStop, modifier = Modifier.weight(1f).height(40.dp)) {
                Icon(Icons.Filled.Stop, contentDescription = "Stop", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onPrevPage, modifier = Modifier.weight(1f).height(40.dp)) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous page", tint = Color.White, modifier = Modifier.size(22.dp))
            }
            IconButton(onClick = onPrevSentence, modifier = Modifier.weight(1f).height(40.dp)) {
                Icon(Icons.Filled.FastRewind, contentDescription = "Previous sentence", tint = Color.White, modifier = Modifier.size(22.dp))
            }
            IconButton(onClick = onPlayOrPause, modifier = Modifier.weight(1f).height(40.dp)) {
                Icon(
                    imageVector = if (ttsState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (ttsState.isPlaying) "Pause" else "Resume",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
            IconButton(onClick = onNextSentence, modifier = Modifier.weight(1f).height(40.dp)) {
                Icon(Icons.Filled.FastForward, contentDescription = "Next sentence", tint = Color.White, modifier = Modifier.size(22.dp))
            }
            IconButton(onClick = onNextPage, modifier = Modifier.weight(1f).height(40.dp)) {
                Icon(Icons.Filled.SkipNext, contentDescription = "Next page", tint = Color.White, modifier = Modifier.size(22.dp))
            }
            IconButton(onClick = onOpenSystemTtsSettings, modifier = Modifier.weight(1f).height(40.dp)) {
                Icon(Icons.Filled.Settings, contentDescription = "Android TTS settings", tint = Color.White, modifier = Modifier.size(19.dp))
            }
            IconButton(onClick = onOpenOptions, modifier = Modifier.weight(1f).height(40.dp)) {
                Icon(Icons.Filled.MoreHoriz, contentDescription = "Read Aloud options", tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun TtsDockSliderRow(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    showReset: Boolean,
    onReset: () -> Unit,
    onValueChange: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            maxLines = 1,
            modifier = Modifier.width(72.dp)
        )
        Text(
            text = value.toString(),
            color = Color.White,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(24.dp)
        )
        TappableSlider(
            value = value.toFloat().coerceIn(min.toFloat(), max.toFloat()),
            onValueChange = { onValueChange(it.roundToInt().coerceIn(min, max)) },
            valueRange = min.toFloat()..max.toFloat(),
            steps = (max - min - 1).coerceAtLeast(0),
            thumbColor = com.omnitrack.app.ui.theme.AccentGold,
            activeTrackColor = com.omnitrack.app.ui.theme.AccentGold,
            inactiveTrackColor = Color.White.copy(alpha = 0.28f),
            modifier = Modifier.weight(1f).height(32.dp)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
            modifier = Modifier.width(if (showReset) 84.dp else 56.dp)
        ) {
            if (showReset) {
                IconButton(onClick = onReset, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Replay,
                        contentDescription = "Reset speed",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            IconButton(
                onClick = { onValueChange((value - 1).coerceIn(min, max)) },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(Icons.Filled.Remove, contentDescription = "Decrease $label", tint = Color.White, modifier = Modifier.size(17.dp))
            }
            IconButton(
                onClick = { onValueChange((value + 1).coerceIn(min, max)) },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Increase $label", tint = Color.White, modifier = Modifier.size(17.dp))
            }
        }
    }
}
