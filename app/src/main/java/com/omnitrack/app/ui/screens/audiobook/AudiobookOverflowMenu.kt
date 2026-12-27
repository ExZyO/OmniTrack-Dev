package com.omnitrack.app.ui.screens.audiobook

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.audiobook.AudiobookPlayerStyle
import com.omnitrack.app.data.audiobook.AudiobookPlayerUiState
import com.omnitrack.app.data.audiobook.AudiobookSettings
import com.omnitrack.app.data.audiobook.AudiobookSyncMode
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

/**
 * Top-right 3-dot overflow menu for the Full Cover Audiobook Player.
 * Houses one-time per-book settings (Chapter Sync Offset, Sync Mode, Player Style, Cinematic
 * Backdrop, Change File, and Close) so the main player stays calm and clutter-free.
 */
@Composable
internal fun AudiobookOverflowMenu(
    expanded: Boolean,
    state: AudiobookPlayerUiState,
    settings: AudiobookSettings,
    onDismiss: () -> Unit,
    onSetChapterSyncOffset: (Int) -> Unit,
    onSetSyncMode: (AudiobookSyncMode) -> Unit,
    onUpdateSettings: ((AudiobookSettings) -> AudiobookSettings) -> Unit,
    onAttachAudiobookFile: (() -> Unit)?,
    onStopAndClose: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = DarkSurface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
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
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
        DropdownMenuItem(
            text = { Text("Sync Mode: ${state.syncMode.label}", color = TextPrimary, fontSize = 13.sp) },
            onClick = {
                val all = AudiobookSyncMode.entries
                val next = all[(all.indexOf(state.syncMode) + 1) % all.size]
                onSetSyncMode(next)
            }
        )
        DropdownMenuItem(
            text = { Text("Player Style: ${settings.playerStyle.label}", color = TextPrimary, fontSize = 13.sp) },
            onClick = {
                val all = AudiobookPlayerStyle.entries
                val next = all[(all.indexOf(settings.playerStyle) + 1) % all.size]
                onUpdateSettings { it.copy(playerStyle = next) }
            }
        )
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
        if (onAttachAudiobookFile != null) {
            DropdownMenuItem(
                text = { Text("Change Audiobook File", color = TextPrimary, fontSize = 13.sp) },
                onClick = {
                    onDismiss()
                    onAttachAudiobookFile()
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
