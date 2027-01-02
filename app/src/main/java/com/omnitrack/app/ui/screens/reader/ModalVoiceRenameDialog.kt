package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Clean borderless dialog allowing the user to set a friendly local display name for any Modal
 * server voice without changing the server voice ID or invalidating cached audio.
 */
@Composable
internal fun ModalVoiceRenameDialog(
    serverVoiceName: String,
    currentDisplayName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val palette = rememberTtsMenuPalette()
    var draftName by remember(serverVoiceName) { mutableStateOf(currentDisplayName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        titleContentColor = palette.textPrimary,
        textContentColor = palette.textSecondary,
        title = { Text("Rename Modal Voice") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Display name shown in OmniTrack (keeps server voice \"$serverVoiceName\" and all cached audio intact).",
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp
                )
                Spacer(Modifier.height(12.dp))
                BasicTextField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    singleLine = true,
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 15.sp),
                    cursorBrush = SolidColor(palette.accent),
                    decorationBox = { inner ->
                        if (draftName.isEmpty()) {
                            Text(serverVoiceName, color = palette.textMuted, fontSize = 15.sp)
                        }
                        inner()
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = palette.accent.copy(alpha = 0.5f))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textSecondary) }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draftName.trim()) }) {
                Text("Save", color = palette.accent, fontWeight = FontWeight.Bold)
            }
        }
    )
}
