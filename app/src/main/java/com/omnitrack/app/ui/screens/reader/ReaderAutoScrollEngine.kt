package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import com.omnitrack.app.ui.components.TappableSlider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import kotlinx.coroutines.delay

const val READER_AUTO_SCROLL_SPEED_MIN = 1
const val READER_AUTO_SCROLL_SPEED_MAX = 100
const val READER_RSVP_WPM_MIN = 100
const val READER_RSVP_WPM_MAX = 900

enum class AutoScrollMode(val key: String, val label: String) {
    SCROLL_PIXEL("SCROLL_PIXEL", "Scroll by pixel"),
    SCROLL_LINE("SCROLL_LINE", "Scroll by line"),
    SCROLL_PAGE("SCROLL_PAGE", "Scroll by page"),
    ROLLING_BLIND_PIXEL("ROLLING_BLIND_PIXEL", "Rolling blind by pixel"),
    ROLLING_BLIND_LINE("ROLLING_BLIND_LINE", "Rolling blind by line"),
    RSVP("RSVP", "Speed read (RSVP)");

    companion object {
        fun fromKey(key: String?): AutoScrollMode {
            return entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: SCROLL_PIXEL
        }
    }
}

/**
 * Auto-Scroll control panel with Details cinematic blurred backdrop and a single clean
 * Mode dropdown selector for all 6 auto-scroll modes.
 */
@Composable
fun ReaderAutoScrollSheet(
    coverModel: String?,
    settings: ReaderThemeSettings,
    isRunning: Boolean,
    onUpdateSettings: (ReaderThemeSettings) -> Unit,
    onToggleRunning: () -> Unit,
    onDismiss: () -> Unit
) {
    val activeMode = AutoScrollMode.fromKey(settings.autoScrollMode)
    var showModeMenu by remember { mutableStateOf(false) }
    val accent = com.omnitrack.app.ui.theme.AccentGold
    // Keep local slider drafts so async DataStore emissions never pull the thumb backward mid-drag.
    var draftRsvpWpm by remember(settings.rsvpWpm) {
        mutableIntStateOf(settings.rsvpWpm.coerceIn(READER_RSVP_WPM_MIN, READER_RSVP_WPM_MAX))
    }
    var draftScrollSpeed by remember(settings.autoScrollSpeed) {
        mutableIntStateOf(settings.autoScrollSpeed.coerceIn(READER_AUTO_SCROLL_SPEED_MIN, READER_AUTO_SCROLL_SPEED_MAX))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .clickable(enabled = false) {}
        ) {
            ReaderCinematicBackdrop(
                coverModel = coverModel,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Auto-Scroll",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    Spacer(Modifier.height(14.dp))

                    // Single clean Mode dropdown row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Mode",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Box {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                                    .clickable { showModeMenu = true }
                                    .padding(horizontal = 14.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    text = activeMode.label,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Filled.ArrowDropDown,
                                    contentDescription = "Choose mode",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = showModeMenu,
                                onDismissRequest = { showModeMenu = false },
                                containerColor = Color(0xFF1A1A1A)
                            ) {
                                AutoScrollMode.entries.forEach { mode ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = mode.label,
                                                color = Color.White,
                                                fontWeight = if (mode == activeMode) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            showModeMenu = false
                                            onUpdateSettings(settings.copy(autoScrollMode = mode.key))
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    if (activeMode == AutoScrollMode.RSVP) {
                        // RSVP WPM control
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Reading Speed", color = Color.White, fontSize = 14.sp)
                            Text("$draftRsvpWpm WPM", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                val next = (draftRsvpWpm - 25).coerceIn(READER_RSVP_WPM_MIN, READER_RSVP_WPM_MAX)
                                draftRsvpWpm = next
                                onUpdateSettings(settings.copy(rsvpWpm = next))
                            }) {
                                Icon(Icons.Filled.Remove, contentDescription = "Slower", tint = Color.White)
                            }
                            TappableSlider(
                                value = draftRsvpWpm.toFloat(),
                                onValueChange = { draftRsvpWpm = it.toInt().coerceIn(READER_RSVP_WPM_MIN, READER_RSVP_WPM_MAX) },
                                onValueChangeFinished = { finalVal ->
                                    val clamped = finalVal.toInt().coerceIn(READER_RSVP_WPM_MIN, READER_RSVP_WPM_MAX)
                                    draftRsvpWpm = clamped
                                    onUpdateSettings(settings.copy(rsvpWpm = clamped))
                                },
                                valueRange = READER_RSVP_WPM_MIN.toFloat()..READER_RSVP_WPM_MAX.toFloat(),
                                thumbColor = accent,
                                activeTrackColor = accent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = {
                                val next = (draftRsvpWpm + 25).coerceIn(READER_RSVP_WPM_MIN, READER_RSVP_WPM_MAX)
                                draftRsvpWpm = next
                                onUpdateSettings(settings.copy(rsvpWpm = next))
                            }) {
                                Icon(Icons.Filled.Add, contentDescription = "Faster", tint = Color.White)
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Words per flash", color = Color.White, fontSize = 14.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(1, 2, 3).forEach { count ->
                                    val sel = settings.rsvpWordsPerChunk == count
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (sel) accent else Color.White.copy(alpha = 0.12f))
                                            .clickable { onUpdateSettings(settings.copy(rsvpWordsPerChunk = count)) }
                                            .padding(horizontal = 14.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "$count",
                                            color = if (sel) Color.Black else Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        // Standard Speed slider (1..100)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Scroll Speed", color = Color.White, fontSize = 14.sp)
                            Text("$draftScrollSpeed", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                val next = (draftScrollSpeed - 5).coerceIn(READER_AUTO_SCROLL_SPEED_MIN, READER_AUTO_SCROLL_SPEED_MAX)
                                draftScrollSpeed = next
                                onUpdateSettings(settings.copy(autoScrollSpeed = next))
                            }) {
                                Icon(Icons.Filled.Remove, contentDescription = "Slower", tint = Color.White)
                            }
                            TappableSlider(
                                value = draftScrollSpeed.toFloat(),
                                onValueChange = { draftScrollSpeed = it.toInt().coerceIn(READER_AUTO_SCROLL_SPEED_MIN, READER_AUTO_SCROLL_SPEED_MAX) },
                                onValueChangeFinished = { finalVal ->
                                    val clamped = finalVal.toInt().coerceIn(READER_AUTO_SCROLL_SPEED_MIN, READER_AUTO_SCROLL_SPEED_MAX)
                                    draftScrollSpeed = clamped
                                    onUpdateSettings(settings.copy(autoScrollSpeed = clamped))
                                },
                                valueRange = READER_AUTO_SCROLL_SPEED_MIN.toFloat()..READER_AUTO_SCROLL_SPEED_MAX.toFloat(),
                                thumbColor = accent,
                                activeTrackColor = accent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = {
                                val next = (draftScrollSpeed + 5).coerceIn(READER_AUTO_SCROLL_SPEED_MIN, READER_AUTO_SCROLL_SPEED_MAX)
                                draftScrollSpeed = next
                                onUpdateSettings(settings.copy(autoScrollSpeed = next))
                            }) {
                                Icon(Icons.Filled.Add, contentDescription = "Faster", tint = Color.White)
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // Start / Pause button
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .clickable {
                                onToggleRunning()
                                onDismiss()
                            },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isRunning) "Pause Auto-Scroll" else "Start Auto-Scroll",
                            color = Color.Black,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

/**
 * OLED Speed Read (RSVP) overlay displaying 1–3 words at a time at the user's configured WPM.
 */
@Composable
fun ReaderRsvpOverlay(
    words: List<String>,
    wpm: Int,
    wordsPerChunk: Int,
    onClose: () -> Unit,
    initialCursor: Int = 0
) {
    var isPaused by remember { mutableStateOf(false) }
    var cursor by remember(words) {
        mutableIntStateOf(initialCursor.coerceIn(0, (words.size - 1).coerceAtLeast(0)))
    }
    val step = wordsPerChunk.coerceIn(1, 3)

    LaunchedEffect(isPaused, wpm, step, words.size) {
        if (isPaused || words.isEmpty()) return@LaunchedEffect
        val delayMs = ((60_000.0 / wpm.coerceIn(100, 900)) * step).toLong().coerceAtLeast(60L)
        while (!isPaused && cursor < words.size) {
            delay(delayMs)
            cursor = (cursor + step).coerceAtMost(words.lastIndex)
            if (cursor >= words.lastIndex) {
                isPaused = true
            }
        }
    }

    val chunkText = if (words.isEmpty()) {
        "No text in chapter"
    } else {
        words.subList(cursor.coerceIn(0, words.lastIndex), (cursor + step).coerceAtMost(words.size)).joinToString(" ")
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable { isPaused = !isPaused }
            .padding(24.dp)
    ) {
        IconButton(
            onClick = onClose,
            modifier = Modifier.align(Alignment.TopEnd)
        ) {
            Icon(Icons.Filled.Close, contentDescription = "Close RSVP", tint = Color.White)
        }

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = chunkText,
                color = Color.White,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            if (isPaused) {
                Spacer(Modifier.height(20.dp))
                Text(
                    text = "Paused \u00B7 $wpm WPM \u00B7 Tap to Resume",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 13.sp
                )
            }
        }
    }
}

/**
 * Rolling blind reading curtain overlay (top region softly dimmed as reading advances).
 */
@Composable
fun ReaderRollingBlindOverlay(
    progressFraction: Float,
    modifier: Modifier = Modifier
) {
    val clamped = progressFraction.coerceIn(0f, 1f)
    Box(modifier = modifier.fillMaxSize()) {
        if (clamped > 0.01f) {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(clamped)
                        .background(Color.Black.copy(alpha = 0.72f))
                )
                HorizontalDivider(
                    thickness = 1.5.dp,
                    color = Color.White.copy(alpha = 0.65f)
                )
            }
        }
    }
}
