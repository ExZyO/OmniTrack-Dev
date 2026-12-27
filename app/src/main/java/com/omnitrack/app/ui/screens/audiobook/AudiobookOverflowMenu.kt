package com.omnitrack.app.ui.screens.audiobook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.audiobook.AudiobookPlayerStyle
import com.omnitrack.app.data.audiobook.AudiobookPlayerUiState
import com.omnitrack.app.data.audiobook.AudiobookSettings
import com.omnitrack.app.data.audiobook.AudiobookSyncMode
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

/**
 * Top-right 3-dot overflow menu for the Full Cover Audiobook Player.
 * Uses pure OLED / Settings canvas background (zero muddy gray) and houses one-time per-book
 * settings: Chapter Sync Offset (with 1-tap Match Current Chapter), Sync Mode, Player Style,
 * Cinematic Backdrop, Omnibus Volume actions, and Close.
 */
@Composable
internal fun AudiobookOverflowMenu(
    expanded: Boolean,
    state: AudiobookPlayerUiState,
    settings: AudiobookSettings,
    linkedVolumeCount: Int = 1,
    onDismiss: () -> Unit,
    onSetChapterSyncOffset: (Int) -> Unit,
    onMatchCurrentChapter: (() -> Unit)? = null,
    onSetSyncMode: (AudiobookSyncMode) -> Unit,
    onUpdateSettings: ((AudiobookSettings) -> AudiobookSettings) -> Unit,
    onOpenVolumePicker: (() -> Unit)? = null,
    onOpenEbook: (() -> Unit)? = null,
    onLinkEbookFile: (() -> Unit)? = null,
    onOpenMediaDetails: (() -> Unit)? = null,
    onAddAudiobookFiles: (() -> Unit)? = null,
    onReplaceAudiobookFile: (() -> Unit)? = null,
    onUnlinkActiveVolume: (() -> Unit)? = null,
    onStopAndClose: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = AmoledBlack
    ) {
        if (onOpenEbook != null || onLinkEbookFile != null || onOpenMediaDetails != null) {
            if (onOpenEbook != null) {
                DropdownMenuItem(
                    text = { Text("Open Ebook", color = AccentGold, fontSize = 13.5.sp, fontWeight = FontWeight.Bold) },
                    onClick = {
                        onDismiss()
                        onOpenEbook()
                    }
                )
            } else if (onLinkEbookFile != null) {
                DropdownMenuItem(
                    text = { Text("Link Ebook (EPUB)", color = AccentGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) },
                    onClick = {
                        onDismiss()
                        onLinkEbookFile()
                    }
                )
            }
            if (onOpenMediaDetails != null) {
                DropdownMenuItem(
                    text = { Text("View Book Details", color = TextPrimary, fontSize = 13.sp) },
                    onClick = {
                        onDismiss()
                        onOpenMediaDetails()
                    }
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.padding(end = 12.dp)) {
                    Text("Chapter Sync Offset", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Align audio vs book chapters", color = TextSecondary.copy(alpha = 0.6f), fontSize = 11.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "-",
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable { onSetChapterSyncOffset(state.chapterSyncOffset - 1) }
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                    Text(
                        text = if (state.chapterSyncOffset > 0) "+${state.chapterSyncOffset}" else "${state.chapterSyncOffset}",
                        color = AccentGold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "+",
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable { onSetChapterSyncOffset(state.chapterSyncOffset + 1) }
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            if (onMatchCurrentChapter != null) {
                Text(
                    text = "Match to Current Book Chapter",
                    color = AccentGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable {
                            onMatchCurrentChapter()
                            onDismiss()
                        }
                        .padding(vertical = 3.dp)
                )
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
        DropdownMenuItem(
            text = { Text("Sync Mode: ${state.syncMode.label}", color = TextPrimary, fontSize = 13.sp) },
            onClick = {
                val all = AudiobookSyncMode.entries
                val next = all[(all.indexOf(state.syncMode) + 1) % all.size]
                onSetSyncMode(next)
            }
        )
        val haptic = LocalHapticFeedback.current
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Player Style",
                    color = TextSecondary.copy(alpha = 0.65f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = settings.playerStyle.label,
                    color = AccentGold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AudiobookPlayerStyle.entries.forEach { style ->
                    val active = settings.playerStyle == style
                    val shortLabel = when (style) {
                        AudiobookPlayerStyle.COMPACT_DOCK -> "Compact"
                        AudiobookPlayerStyle.FULL_SHEET -> "Full Cover"
                        AudiobookPlayerStyle.MINIMAL_STRIP -> "Minimal"
                    }
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .clickable {
                                if (!active) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateSettings { it.copy(playerStyle = style) }
                                }
                            }
                            .padding(top = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = shortLabel,
                            color = if (active) AccentGold else TextSecondary.copy(alpha = 0.45f),
                            fontSize = 12.5.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (active) AccentGold else Color.Transparent)
                        )
                    }
                }
            }
        }
        DropdownMenuItem(
            text = {
                Text(
                    text = "Cinematic Backdrop: ${if (settings.useCinematicBackdrop) "On" else "Off"}",
                    color = TextPrimary,
                    fontSize = 13.sp
                )
            },
            onClick = {
                onUpdateSettings { it.copy(useCinematicBackdrop = !it.useCinematicBackdrop) }
            }
        )
        if (linkedVolumeCount > 1 && onOpenVolumePicker != null) {
            DropdownMenuItem(
                text = { Text("Linked Volumes ($linkedVolumeCount)", color = AccentGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) },
                onClick = {
                    onDismiss()
                    onOpenVolumePicker()
                }
            )
        }
        if (onAddAudiobookFiles != null) {
            DropdownMenuItem(
                text = { Text("Add Another Audiobook (Omnibus)", color = TextPrimary, fontSize = 13.sp) },
                onClick = {
                    onDismiss()
                    onAddAudiobookFiles()
                }
            )
        }
        if (onReplaceAudiobookFile != null) {
            DropdownMenuItem(
                text = { Text("Replace Current Audiobook File", color = TextPrimary, fontSize = 13.sp) },
                onClick = {
                    onDismiss()
                    onReplaceAudiobookFile()
                }
            )
        }
        if (onUnlinkActiveVolume != null) {
            DropdownMenuItem(
                text = { Text("Unlink This Audiobook", color = TextSecondary, fontSize = 13.sp) },
                onClick = {
                    onDismiss()
                    onUnlinkActiveVolume()
                }
            )
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
        DropdownMenuItem(
            text = { Text("Close Audiobook Player", color = Color(0xFFFCA5A5), fontSize = 13.sp) },
            onClick = {
                onDismiss()
                onStopAndClose()
            }
        )
    }
}
