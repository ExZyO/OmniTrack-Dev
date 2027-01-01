package com.omnitrack.app.ui.screens.reader

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.reader.tts.FishApiProtocol
import com.omnitrack.app.data.reader.tts.FishApiVoiceRecord
import com.omnitrack.app.ui.theme.AccentGold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Fish voice management dialogs, split out of ReaderTtsFishApiPanel to keep
 * both files under the size cap. API failures are surfaced inside the active
 * dialog via [dialogError], not only in the panel status line behind the scrim.
 */
@Composable
internal fun AddManualFishVoiceDialog(
    onSave: (referenceId: String, label: String) -> Unit,
    onDismiss: () -> Unit,
    initialReferenceId: String = "",
    initialLabel: String = ""
) {
    val isEdit = initialReferenceId.isNotBlank()
    var refId by remember(initialReferenceId) { mutableStateOf(initialReferenceId) }
    var label by remember(initialReferenceId, initialLabel) { mutableStateOf(initialLabel) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141416),
        title = {
            Text(
                if (isEdit) "Edit Saved Fish Voice" else "Add Fish Voice ID",
                color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isEdit) {
                        "Change the saved name or voice model ID. This only updates the local entry; cached audio for the old ID is kept."
                    } else {
                        "Paste a public or library voice model ID from fish.audio to use it as your narrator."
                    },
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                FishDialogField(
                    label = "Voice Reference ID",
                    value = refId,
                    placeholder = "Paste voice ID",
                    onValueChange = { refId = it; errorText = null }
                )
                FishDialogField(
                    label = "Display Name (optional)",
                    value = label,
                    placeholder = "e.g. Calm Narrator",
                    onValueChange = { label = it }
                )
                if (!errorText.isNullOrBlank()) {
                    Text(errorText!!, color = Color(0xFFFF8A80), fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = Color.White.copy(alpha = 0.78f))
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val err = FishApiProtocol.validateReferenceId(refId)
                    if (err != null) {
                        errorText = err
                    } else {
                        onSave(refId.trim(), label.trim())
                    }
                }
            ) {
                Text("Save", color = AccentGold, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
internal fun FishDialogField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    singleLine: Boolean = true,
    enabled: Boolean = true
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = singleLine,
                textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                cursorBrush = SolidColor(AccentGold),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(placeholder, color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp)
                    }
                    inner()
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun FishVisibilityChips(
    selected: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    enabled: Boolean = true
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text("Visibility", color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (key, label) ->
                val isSelected = selected == key
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) AccentGold else Color.White.copy(alpha = 0.08f))
                        .clickable(enabled = enabled) { onSelect(key) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) Color.Black else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
internal fun CreateFishVoiceDialog(
    isBusy: Boolean,
    dialogError: String? = null,
    onClearDialogError: () -> Unit = {},
    onCreate: (title: String, description: String, tags: List<String>, visibility: String, transcript: String, audioUri: Uri) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var tagsText by remember { mutableStateOf("") }
    var transcript by remember { mutableStateOf("") }
    var visibility by remember { mutableStateOf("private") }
    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var audioName by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pickAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            audioUri = uri
            errorText = null
            onClearDialogError()
            // ContentResolver query is IPC/disk work: keep it off the main thread.
            scope.launch {
                val name = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                            ?.use { if (it.moveToFirst()) it.getString(0) else null }
                    }.getOrNull()
                } ?: "Selected audio"
                audioName = name
                if (title.isBlank()) {
                    title = name.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim()
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141416),
        title = { Text("Create Fish Voice", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Upload a clean 10–15 second reference clip to your Fish Audio workspace. Private by default.",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable(enabled = !isBusy) {
                            pickAudioLauncher.launch(arrayOf("audio/*", "application/ogg"))
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = audioName ?: "Choose reference audio file…",
                        color = if (audioName == null) AccentGold else Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FishDialogField("Voice Name", title, "e.g. Calm Narrator", { title = it; errorText = null; onClearDialogError() }, enabled = !isBusy)
                FishDialogField(
                    "Transcript (optional, exact spoken words)",
                    transcript,
                    "Leave blank to auto-transcribe",
                    { transcript = it; onClearDialogError() },
                    singleLine = false,
                    enabled = !isBusy
                )
                FishDialogField("Description (optional)", description, "", { description = it; onClearDialogError() }, singleLine = false, enabled = !isBusy)
                FishDialogField("Tags (optional, comma separated)", tagsText, "e.g. narrator, fantasy", { tagsText = it; onClearDialogError() }, enabled = !isBusy)
                FishVisibilityChips(
                    selected = visibility,
                    options = listOf("private" to "Private", "unlist" to "Unlisted"),
                    onSelect = { visibility = it; onClearDialogError() },
                    enabled = !isBusy
                )
                Text(
                    text = "Public publishing is done on fish.audio; API-created voices start private or unlisted.",
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
                val shownError = errorText ?: dialogError
                if (!shownError.isNullOrBlank()) {
                    Text(shownError, color = Color(0xFFFF8A80), fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Cancel", color = Color.White.copy(alpha = 0.78f))
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val titleErr = FishApiProtocol.validateVoiceTitle(title)
                    when {
                        audioUri == null -> errorText = "Choose a reference audio file first."
                        titleErr != null -> errorText = titleErr
                        else -> onCreate(
                            title.trim(), description.trim(),
                            FishApiProtocol.parseVoiceTags(tagsText),
                            visibility, transcript.trim(), audioUri!!
                        )
                    }
                },
                enabled = !isBusy
            ) {
                Text(if (isBusy) "Creating…" else "Create", color = AccentGold, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
internal fun EditFishVoiceDialog(
    voice: FishApiVoiceRecord,
    isBusy: Boolean,
    dialogError: String? = null,
    onClearDialogError: () -> Unit = {},
    onSave: (title: String, description: String, tags: List<String>, visibility: String) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember(voice.id) { mutableStateOf(voice.title) }
    var description by remember(voice.id) { mutableStateOf(voice.description) }
    var tagsText by remember(voice.id) { mutableStateOf(voice.tags.joinToString(", ")) }
    var visibility by remember(voice.id) { mutableStateOf(FishApiProtocol.normalizeVisibility(voice.visibility)) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141416),
        title = { Text("Edit Fish Voice", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FishDialogField("Voice Name", title, "", { title = it; errorText = null; onClearDialogError() }, enabled = !isBusy)
                FishDialogField("Description", description, "", { description = it; onClearDialogError() }, singleLine = false, enabled = !isBusy)
                FishDialogField("Tags (comma separated)", tagsText, "e.g. narrator, fantasy", { tagsText = it; onClearDialogError() }, enabled = !isBusy)
                FishVisibilityChips(
                    selected = visibility,
                    options = listOf("private" to "Private", "unlist" to "Unlisted", "public" to "Public"),
                    onSelect = { visibility = it; onClearDialogError() },
                    enabled = !isBusy
                )
                val shownError = errorText ?: dialogError
                if (!shownError.isNullOrBlank()) {
                    Text(shownError, color = Color(0xFFFF8A80), fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Cancel", color = Color.White.copy(alpha = 0.78f))
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val err = FishApiProtocol.validateVoiceTitle(title)
                    if (err != null) errorText = err
                    else onSave(title.trim(), description.trim(), FishApiProtocol.parseVoiceTags(tagsText), visibility)
                },
                enabled = !isBusy
            ) {
                Text(if (isBusy) "Saving…" else "Save", color = AccentGold, fontWeight = FontWeight.Bold)
            }
        }
    )
}
