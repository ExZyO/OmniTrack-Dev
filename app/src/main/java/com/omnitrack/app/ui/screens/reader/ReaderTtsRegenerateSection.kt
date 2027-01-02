package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.tts.FishApiModelOption

/**
 * Borderless regenerate-cached-audio rows + spend/GPU confirmation dialog shared inside
 * Read Aloud Options so users can redo a mispronounced line or an entire chapter on demand.
 */
@Composable
internal fun ReaderTtsRegenerateSection(
    onRequestRedoLine: (() -> Unit)?,
    onRequestRedoChapter: (() -> Unit)?
) {
    if (onRequestRedoLine == null && onRequestRedoChapter == null) return
    val palette = rememberTtsMenuPalette()
    HorizontalDivider(color = palette.divider)
    Text(
        text = "REGENERATE CACHED AUDIO",
        color = palette.accent,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)
    )
    if (onRequestRedoLine != null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onRequestRedoLine)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Redo Current Line / Segment", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("Clears cached audio for this line only and generates a fresh take", color = palette.textSecondary, fontSize = 12.sp)
            }
            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = palette.textPrimary)
        }
        HorizontalDivider(color = palette.divider)
    }
    if (onRequestRedoChapter != null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onRequestRedoChapter)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Redo Entire Current Chapter", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("Clears cached audio for this chapter and regenerates from here", color = palette.textSecondary, fontSize = 12.sp)
            }
            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = palette.textPrimary)
        }
        HorizontalDivider(color = palette.divider)
    }
}

@Composable
internal fun ReaderTtsRegenerateConfirmDialog(
    scopeTarget: String,
    settings: ReaderThemeSettings,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val palette = rememberTtsMenuPalette()
    val isChapter = scopeTarget == "chapter"
    val engineLabel = TtsEngineDisplayNames.engineLabel(settings.ttsEngine)
    val costNote = when (settings.ttsEngine) {
        "MODAL" -> " This will wake your Modal GPU if needed."
        "FISH_API" -> {
            val opt = FishApiModelOption.resolveOrDefault(settings.ttsFishApiModel)
            if (opt.isFreeTier) " Using ${opt.label} ($0.00)." else " Using paid model ${opt.label} (${opt.priceHint})."
        }
        else -> ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        titleContentColor = palette.textPrimary,
        textContentColor = palette.textSecondary,
        title = { Text(if (isChapter) "Redo Entire Chapter?" else "Redo Current Line?") },
        text = {
            Text(
                text = "Delete the cached $engineLabel audio for ${if (isChapter) "this chapter" else "the current line/chunk"} and generate a fresh take?$costNote",
                fontSize = 13.sp
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textSecondary) }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Regenerate", color = palette.accent, fontWeight = FontWeight.Bold)
            }
        }
    )
}
