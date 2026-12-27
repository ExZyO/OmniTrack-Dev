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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LinkOff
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.audiobook.AudiobookOmnibusMatcher
import com.omnitrack.app.data.audiobook.AudiobookTimeMath
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.ui.screens.reader.ReaderCinematicBackdrop
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

/**
 * Unified Read Aloud (TTS) & Audiobook chooser opened from the reader's bottom Speak/Listen button.
 * Borderless, OLED-pure / Cinematic-backed, zero pills, zero emojis.
 * Supports single audiobooks and multi-volume Omnibus EPUBs cleanly.
 */
@Composable
fun ReaderListenChooserSheet(
    currentReaderChapterIndex: Int,
    ttsActive: Boolean,
    activeAudiobookUri: String?,
    isAudiobookPlaying: Boolean,
    linkedVolumes: List<LocalAudiobookEntity>,
    allScannedAudiobooks: List<LocalAudiobookEntity>,
    useCinematicBackdrop: Boolean,
    coverModel: String?,
    onDismiss: () -> Unit,
    onStartOrFocusTts: () -> Unit,
    onStopTts: () -> Unit,
    onPlayAudiobook: (LocalAudiobookEntity) -> Unit,
    onAddAudiobookFiles: () -> Unit,
    onLinkExistingAudiobook: (LocalAudiobookEntity) -> Unit,
    onUnlinkAudiobook: (LocalAudiobookEntity) -> Unit
) {
    val sortedVolumes = remember(linkedVolumes) { AudiobookOmnibusMatcher.sortVolumes(linkedVolumes) }
    val recommendedVolume = remember(sortedVolumes, currentReaderChapterIndex) {
        AudiobookOmnibusMatcher.findBestVolumeForReaderChapter(sortedVolumes, currentReaderChapterIndex)
    }
    var showScannedPicker by remember { mutableStateOf(false) }
    val linkedUris = remember(sortedVolumes) { sortedVolumes.map { it.uri }.toSet() }
    val unlinkedScanned = remember(allScannedAudiobooks, linkedUris) {
        allScannedAudiobooks.filter { it.uri !in linkedUris }
    }
    val expandToFullScreen = (showScannedPicker && unlinkedScanned.size >= 6) ||
        (!showScannedPicker && sortedVolumes.size >= 6)

    BackHandler {
        if (showScannedPicker) showScannedPicker = false else onDismiss()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (expandToFullScreen) AmoledBlack else Color.Black.copy(alpha = 0.65f))
            .clickable(enabled = !expandToFullScreen, onClick = onDismiss)
            .then(if (!expandToFullScreen) Modifier.statusBarsPadding().displayCutoutPadding() else Modifier),
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (expandToFullScreen) Modifier.fillMaxSize() else Modifier)
                .clickable(enabled = false) {}
        ) {
            val innerContent: @Composable () -> Unit = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (expandToFullScreen) {
                                Modifier.fillMaxSize().statusBarsPadding().displayCutoutPadding()
                            } else Modifier
                        )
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
                        Text(
                            text = if (showScannedPicker) "Connect Scanned Audiobook" else "Listen & Read Aloud",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        IconButton(onClick = { if (showScannedPicker) showScannedPicker = false else onDismiss() }) {
                            Icon(Icons.Filled.Close, contentDescription = "Close", tint = TextSecondary)
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

                    if (showScannedPicker) {
                        if (unlinkedScanned.isEmpty()) {
                            Text(
                                text = "No other scanned audiobooks found. Add a folder in Audiobook Settings or pick a file directly.",
                                color = TextSecondary.copy(alpha = 0.62f),
                                fontSize = 13.sp,
                                modifier = Modifier.padding(20.dp)
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = false)
                            ) {
                                items(unlinkedScanned, key = { it.uri }) { ab ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                onLinkExistingAudiobook(ab)
                                                showScannedPicker = false
                                                onDismiss()
                                            }
                                            .padding(horizontal = 20.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(Icons.Filled.Headphones, contentDescription = null, tint = AccentGold, modifier = Modifier.size(18.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(ab.displayTitle, color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                text = AudiobookTimeMath.formatDurationShort(ab.durationMs),
                                                color = TextSecondary.copy(alpha = 0.6f),
                                                fontSize = 11.5.sp
                                            )
                                        }
                                        Text("Link", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                                }
                            }
                        }
                    } else {
                        // 1. Read Aloud (TTS) option
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onDismiss()
                                    onStartOrFocusTts()
                                }
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = null,
                                tint = if (ttsActive) AccentGold else TextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (ttsActive) "Read Aloud (Active)" else "Read Aloud (TTS)",
                                    color = if (ttsActive) AccentGold else TextPrimary,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (ttsActive) "Open voice controls or pause speech" else "Speak text from your current screen spot",
                                    color = TextSecondary.copy(alpha = 0.62f),
                                    fontSize = 12.sp
                                )
                            }
                            if (ttsActive) {
                                Text(
                                    text = "Stop",
                                    color = Color(0xFFFCA5A5),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clickable {
                                            onStopTts()
                                            onDismiss()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

                        // 2. Linked Audiobook(s) — supports single book OR multi-volume Omnibus
                        if (sortedVolumes.isNotEmpty()) {
                            Text(
                                text = if (sortedVolumes.size > 1) "LINKED AUDIOBOOKS (${sortedVolumes.size} VOLUMES)" else "LINKED AUDIOBOOK",
                                color = TextSecondary.copy(alpha = 0.55f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp)
                            )
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = false)
                            ) {
                                items(sortedVolumes, key = { it.uri }) { vol ->
                                    val isActive = vol.uri == activeAudiobookUri
                                    val isMatch = sortedVolumes.size > 1 && vol.uri == recommendedVolume?.uri
                                    val rangeLabel = AudiobookOmnibusMatcher.volumeChapterRangeLabel(vol, sortedVolumes.size > 1)
                                    val pct = if (vol.durationMs > 0L) ((vol.positionMs.toFloat() / vol.durationMs) * 100f).toInt().coerceIn(0, 100) else 0
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                onDismiss()
                                                onPlayAudiobook(vol)
                                            }
                                            .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Headphones,
                                            contentDescription = null,
                                            tint = if (isActive || isMatch) AccentGold else TextSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = vol.displayTitle,
                                                color = if (isActive) AccentGold else TextPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = if (isActive || isMatch) FontWeight.SemiBold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val tag = when {
                                                isActive && isAudiobookPlaying -> "Playing now · $pct%"
                                                isMatch -> "Matches Ch. ${currentReaderChapterIndex + 1} · $rangeLabel · $pct%"
                                                else -> "$rangeLabel · $pct% · ${AudiobookTimeMath.formatDurationShort(vol.durationMs)}"
                                            }
                                            Text(
                                                text = tag,
                                                color = if (isActive || isMatch) AccentGold.copy(alpha = 0.85f) else TextSecondary.copy(alpha = 0.6f),
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = { onUnlinkAudiobook(vol) }, modifier = Modifier.size(36.dp)) {
                                            Icon(
                                                imageVector = Icons.Filled.LinkOff,
                                                contentDescription = "Unlink volume",
                                                tint = TextSecondary.copy(alpha = 0.55f),
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                    }
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.05f), thickness = 0.5.dp)
                                }
                            }
                        }

                        // 3. Connect / Add Audiobook File(s)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onDismiss()
                                    onAddAudiobookFiles()
                                }
                                .padding(horizontal = 20.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, tint = AccentGold, modifier = Modifier.size(20.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (sortedVolumes.isEmpty()) "Connect Audiobook File(s)" else "Add Another Audiobook (Omnibus)",
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Pick one or multiple .m4b / .mp3 files from storage",
                                    color = TextSecondary.copy(alpha = 0.6f),
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                        if (unlinkedScanned.isNotEmpty()) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.05f), thickness = 0.5.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showScannedPicker = true }
                                    .padding(horizontal = 20.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(20.dp))
                                Text(
                                    text = "Pick from Scanned Audiobooks (${unlinkedScanned.size})",
                                    color = TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }

            if (useCinematicBackdrop) {
                ReaderCinematicBackdrop(
                    coverModel = coverModel,
                    topAlpha = 0.32f,
                    fillMaxSize = expandToFullScreen,
                    modifier = if (expandToFullScreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
                ) {
                    innerContent()
                }
            } else {
                Box(
                    modifier = (if (expandToFullScreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
                        .background(AmoledBlack)
                ) {
                    innerContent()
                }
            }
        }
    }
}
