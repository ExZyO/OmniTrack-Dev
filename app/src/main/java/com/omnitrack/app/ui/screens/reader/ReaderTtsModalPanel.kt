package com.omnitrack.app.ui.screens.reader

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.tts.ModalTtsClient
import com.omnitrack.app.data.reader.tts.ModalTtsConfigStore
import com.omnitrack.app.data.reader.tts.ModalTtsException
import com.omnitrack.app.data.reader.tts.ModalTtsProtocol
import com.omnitrack.app.ui.components.TappableSlider
import com.omnitrack.app.ui.theme.AccentGold
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shared Modal Fish TTS setup & voice management panel used inside both
 * `ReaderTtsVoicePickerScreen` and `ReaderSettingsTtsAndToolsSection`.
 *
 * All connection tests, voice refreshes, uploads, and deletes hit the CPU voices URL only,
 * so configuring or refreshing voices never wakes the GPU. Generation-affecting tuning sliders
 * debounce locally (350 ms + flush on exit) and in the controller (800 ms) so dragging never
 * thrashes GPU synthesis.
 */
@Composable
fun ModalTtsConfigPanel(
    settings: ReaderThemeSettings,
    onUpdateSettings: (ReaderThemeSettings) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { ModalTtsConfigStore(context) }

    var ttsUrl by remember { mutableStateOf("") }
    var voicesUrl by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var cachedVoices by remember { mutableStateOf<List<String>>(emptyList()) }
    var voiceAliases by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var isTesting by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var showAddVoiceDialog by remember { mutableStateOf(false) }
    var pendingRenameVoice by remember { mutableStateOf<String?>(null) }
    var pendingDeleteVoice by remember { mutableStateOf<String?>(null) }
    var showAdvanced by remember { mutableStateOf(false) }

    // Local draft state for generation-affecting tuning sliders to avoid thrashing while dragging.
    var draftBitrate by remember { mutableIntStateOf(settings.ttsModalBitrateKbps) }
    var draftTemperature by remember { mutableFloatStateOf(settings.ttsModalTemperature) }
    var draftTopP by remember { mutableFloatStateOf(settings.ttsModalTopP) }
    var draftMaxTokens by remember { mutableIntStateOf(settings.ttsModalMaxNewTokens) }
    var tuningCommitJob by remember { mutableStateOf<Job?>(null) }
    var hasPendingTuningCommit by remember { mutableStateOf(false) }
    val latestSettings by rememberUpdatedState(settings)
    val latestOnUpdate by rememberUpdatedState(onUpdateSettings)

    LaunchedEffect(
        settings.ttsModalBitrateKbps,
        settings.ttsModalTemperature,
        settings.ttsModalTopP,
        settings.ttsModalMaxNewTokens
    ) {
        if (!hasPendingTuningCommit) {
            draftBitrate = settings.ttsModalBitrateKbps
            draftTemperature = settings.ttsModalTemperature
            draftTopP = settings.ttsModalTopP
            draftMaxTokens = settings.ttsModalMaxNewTokens
        }
    }

    fun applyDraftTuningTo(base: ReaderThemeSettings): ReaderThemeSettings = base.copy(
        ttsModalBitrateKbps = draftBitrate,
        ttsModalTemperature = draftTemperature,
        ttsModalTopP = draftTopP,
        ttsModalMaxNewTokens = draftMaxTokens
    )

    fun commitTuningDraftNow() {
        tuningCommitJob?.cancel()
        tuningCommitJob = null
        if (!hasPendingTuningCommit) return
        hasPendingTuningCommit = false
        val cur = latestSettings
        val next = applyDraftTuningTo(cur)
        if (next != cur) {
            latestOnUpdate(next)
        }
    }

    fun scheduleTuningCommit() {
        hasPendingTuningCommit = true
        tuningCommitJob?.cancel()
        tuningCommitJob = scope.launch {
            delay(350L)
            commitTuningDraftNow()
        }
    }

    DisposableEffect(Unit) {
        onDispose { commitTuningDraftNow() }
    }

    LaunchedEffect(Unit) {
        val loaded = store.loadAsync()
        ttsUrl = loaded.ttsUrl; voicesUrl = loaded.voicesUrl; apiKey = loaded.apiKey
        cachedVoices = loaded.cachedVoices; voiceAliases = loaded.voiceAliases
    }

    fun persistInputs(requireTtsUrlValidation: Boolean = false): String? {
        if (requireTtsUrlValidation && ttsUrl.isNotBlank()) {
            ModalTtsProtocol.validateUrl(ttsUrl, "TTS Server URL")?.let { return it }
        }
        if (voicesUrl.isNotBlank()) {
            ModalTtsProtocol.validateUrl(voicesUrl, "Voices URL")?.let { return it }
        }
        store.saveUrls(ttsUrl, voicesUrl)
        val keyResult = store.saveApiKey(apiKey)
        return keyResult.exceptionOrNull()?.message
    }

    fun testAndRefreshVoices() {
        val keyErr = persistInputs(requireTtsUrlValidation = true)
        if (keyErr != null) {
            statusMessage = keyErr
            statusIsError = true
            return
        }
        val voicesErr = ModalTtsProtocol.validateUrl(voicesUrl, "Voices URL")
        if (voicesErr != null) {
            statusMessage = voicesErr
            statusIsError = true
            return
        }
        val cleanKey = ModalTtsProtocol.sanitizeApiKey(apiKey)
        val cleanKeyErr = ModalTtsProtocol.validateApiKey(cleanKey)
        if (cleanKeyErr != null) {
            statusMessage = cleanKeyErr
            statusIsError = true
            return
        }
        isTesting = true
        statusMessage = "Checking voice server (CPU only)…"
        statusIsError = false
        scope.launch {
            try {
                val voices = ModalTtsClient.listVoices(voicesUrl, cleanKey)
                withContext(Dispatchers.IO) { store.saveCachedVoices(voices) }
                cachedVoices = voices
                if (voices.isEmpty()) {
                    statusMessage = "Connected, but no voices exist on this server yet. Add a voice below."
                    statusIsError = true
                } else {
                    statusMessage = "Connected · ${voices.size} voice${if (voices.size == 1) "" else "s"} ready"
                    statusIsError = false
                    if (latestSettings.ttsModalVoiceName !in voices) {
                        tuningCommitJob?.cancel()
                        hasPendingTuningCommit = false
                        latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsModalVoiceName = voices.first()))
                    }
                }
            } catch (err: ModalTtsException) {
                statusMessage = err.userMessage
                statusIsError = true
            } catch (_: Throwable) {
                statusMessage = "Could not reach voices server."
                statusIsError = true
            } finally {
                isTesting = false
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "MODAL SERVER",
            color = AccentGold,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        )

        ModalLabeledField(
            label = "TTS Server URL (HTTPS, GPU synthesis)",
            value = ttsUrl,
            placeholder = "https://your-app--fish-s2pro-tts.modal.run",
            onValueChange = { ttsUrl = it }
        )

        ModalLabeledField(
            label = "Voices URL (HTTPS, CPU only — never wakes GPU)",
            value = voicesUrl,
            placeholder = "https://your-app--fish-s2pro-voices.modal.run",
            onValueChange = { voicesUrl = it }
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "API Key (stored encrypted on device)",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    singleLine = true,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                    cursorBrush = SolidColor(AccentGold),
                    decorationBox = { inner ->
                        if (apiKey.isEmpty()) {
                            Text(
                                text = "Paste Bearer API key",
                                color = Color.White.copy(alpha = 0.45f),
                                fontSize = 13.sp
                            )
                        }
                        inner()
                    },
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { showApiKey = !showApiKey },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (showApiKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (showApiKey) "Hide API key" else "Show API key",
                        tint = Color.White.copy(alpha = 0.78f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Action row: Save + Test Connection / Refresh Voices (CPU only)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                    .clickable(enabled = !isTesting) {
                        val err = persistInputs(requireTtsUrlValidation = true)
                        if (err != null) {
                            statusMessage = err
                            statusIsError = true
                        } else {
                            statusMessage = "Saved server settings locally."
                            statusIsError = false
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Save", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AccentGold)
                    .clickable(enabled = !isTesting) { testAndRefreshVoices() }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = Color.Black
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Testing…", color = Color.Black, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                } else {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Test & Refresh Voices",
                        color = Color.Black,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            Text(
                text = statusMessage!!,
                color = if (statusIsError) Color(0xFFFF8A80) else Color(0xFF22D37C),
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }

        Text(
            text = "First chapter generation wakes the GPU and usually takes 1–2 minutes. Cached chapters replay offline immediately. Reference voices stay on your Modal volume until deleted.",
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 11.5.sp,
            lineHeight = 16.sp
        )

        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

        // Voices header + Add Voice button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "SERVER VOICES (${cachedVoices.size})",
                color = AccentGold,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                    .clickable(enabled = !isTesting) {
                        val err = persistInputs(requireTtsUrlValidation = false)
                        if (err != null) {
                            statusMessage = err
                            statusIsError = true
                            return@clickable
                        }
                        val vErr = ModalTtsProtocol.validateUrl(voicesUrl, "Voices URL")
                        if (vErr != null) {
                            statusMessage = vErr
                            statusIsError = true
                            return@clickable
                        }
                        showAddVoiceDialog = true
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = AccentGold, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add Voice", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        if (cachedVoices.isEmpty()) {
            Text(
                text = "No cached voices yet. Tap \"Test & Refresh Voices\" to load voices from your CPU voices URL.",
                color = Color.White.copy(alpha = 0.62f),
                fontSize = 12.5.sp,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(8.dp))
            ) {
                cachedVoices.forEachIndexed { idx, voiceName ->
                    val isSelected = settings.ttsModalVoiceName == voiceName
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isSelected) AccentGold.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable {
                                tuningCommitJob?.cancel()
                                hasPendingTuningCommit = false
                                latestOnUpdate(
                                    applyDraftTuningTo(latestSettings).copy(
                                        ttsEngine = "MODAL",
                                        ttsModalVoiceName = voiceName
                                    )
                                )
                            }
                            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Selected",
                                tint = AccentGold,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        val displayLabel = voiceAliases[voiceName]?.takeIf { it.isNotBlank() } ?: voiceName
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayLabel,
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (displayLabel != voiceName) {
                                Text(voiceName, color = Color.White.copy(alpha = 0.50f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        IconButton(onClick = { pendingRenameVoice = voiceName }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Filled.Edit, contentDescription = "Rename $displayLabel", tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = { pendingDeleteVoice = voiceName }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete $displayLabel", tint = Color(0xFFFF8A80).copy(alpha = 0.85f), modifier = Modifier.size(17.dp))
                        }
                    }
                    if (idx < cachedVoices.lastIndex) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    }
                }
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

        // Collapsible advanced synthesis controls (debounced to prevent GPU thrashing during playback)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showAdvanced = !showAdvanced }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "GENERATION SETTINGS",
                color = AccentGold,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Text(
                text = if (showAdvanced) "Hide" else "Show",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 12.sp
            )
        }

        if (showAdvanced) {
            ModalTuningSliderRow(
                label = "Audio Bitrate",
                valueText = "$draftBitrate kbps",
                value = draftBitrate.toFloat(),
                range = 16f..96f,
                onChange = { v ->
                    val snapped = ((v / 8f).roundToInt() * 8).coerceIn(16, 96)
                    if (snapped != draftBitrate) {
                        draftBitrate = snapped
                        scheduleTuningCommit()
                    }
                }
            )
            ModalTuningSliderRow(
                label = "Expressiveness (Temperature)", valueText = String.format(java.util.Locale.US, "%.2f", draftTemperature),
                value = draftTemperature, range = 0.1f..1.5f,
                onChange = { v -> val s = ((v * 20f).roundToInt() / 20f).coerceIn(0.1f, 1.5f); if (s != draftTemperature) { draftTemperature = s; scheduleTuningCommit() } }
            )
            ModalTuningSliderRow(
                label = "Sampling Focus (Top-P)", valueText = String.format(java.util.Locale.US, "%.2f", draftTopP),
                value = draftTopP, range = 0.1f..1.0f,
                onChange = { v -> val s = ((v * 20f).roundToInt() / 20f).coerceIn(0.1f, 1.0f); if (s != draftTopP) { draftTopP = s; scheduleTuningCommit() } }
            )
            ModalTuningSliderRow(
                label = "Max Tokens per Chunk", valueText = "$draftMaxTokens",
                value = draftMaxTokens.toFloat(), range = 128f..2048f,
                onChange = { v -> val s = ((v / 128f).roundToInt() * 128).coerceIn(128, 2048); if (s != draftMaxTokens) { draftMaxTokens = s; scheduleTuningCommit() } }
            )
        }
    }

    if (showAddVoiceDialog) {
        AddModalVoiceDialog(
            voicesUrl = voicesUrl,
            apiKey = apiKey,
            onUploaded = { newVoice, updatedList ->
                scope.launch {
                    withContext(Dispatchers.IO) { store.saveCachedVoices(updatedList) }
                    cachedVoices = updatedList
                    tuningCommitJob?.cancel()
                    hasPendingTuningCommit = false
                    latestOnUpdate(
                        applyDraftTuningTo(latestSettings).copy(
                            ttsEngine = "MODAL",
                            ttsModalVoiceName = newVoice
                        )
                    )
                    statusMessage = "Uploaded voice \"$newVoice\"."
                    statusIsError = false
                    showAddVoiceDialog = false
                }
            },
            onDismiss = { showAddVoiceDialog = false }
        )
    }

    pendingRenameVoice?.let { serverName ->
        ModalVoiceRenameDialog(
            serverVoiceName = serverName,
            currentDisplayName = voiceAliases[serverName]?.takeIf { it.isNotBlank() } ?: serverName,
            onDismiss = { pendingRenameVoice = null },
            onSave = { newName ->
                pendingRenameVoice = null
                scope.launch {
                    voiceAliases = withContext(Dispatchers.IO) { store.saveVoiceAlias(serverName, newName) }
                }
            }
        )
    }

    val voiceToDelete = pendingDeleteVoice
    if (voiceToDelete != null) {
        var isDeleting by remember(voiceToDelete) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!isDeleting) pendingDeleteVoice = null },
            containerColor = Color(0xFF141416),
            title = { Text("Delete voice \"$voiceToDelete\"?", color = Color.White, fontSize = 16.sp) },
            text = {
                Text(
                    text = "This removes the reference clip and transcript from your Modal voices volume.",
                    color = Color.White.copy(alpha = 0.80f),
                    fontSize = 13.sp
                )
            },
            dismissButton = {
                TextButton(enabled = !isDeleting, onClick = { pendingDeleteVoice = null }) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.78f))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isDeleting,
                    onClick = {
                        isDeleting = true
                        scope.launch {
                            try {
                                val res = ModalTtsClient.deleteVoice(voicesUrl, apiKey, voiceToDelete)
                                val updated = res.voices.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
                                withContext(Dispatchers.IO) { store.saveCachedVoices(updated) }
                                cachedVoices = updated
                                if (latestSettings.ttsModalVoiceName == voiceToDelete) {
                                    latestOnUpdate(latestSettings.copy(ttsModalVoiceName = updated.firstOrNull().orEmpty()))
                                }
                                statusMessage = "Deleted voice \"$voiceToDelete\"."
                                statusIsError = false
                                pendingDeleteVoice = null
                            } catch (err: ModalTtsException) {
                                statusMessage = err.userMessage
                                statusIsError = true
                                pendingDeleteVoice = null
                            } catch (_: Throwable) {
                                statusMessage = "Could not delete voice."
                                statusIsError = true
                                pendingDeleteVoice = null
                            } finally {
                                isDeleting = false
                            }
                        }
                    }
                ) {
                    Text(if (isDeleting) "Deleting…" else "Delete", color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun ModalLabeledField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.78f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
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
                singleLine = true,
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
private fun ModalTuningSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            Text(valueText, color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        }
        TappableSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            thumbColor = AccentGold,
            activeTrackColor = AccentGold,
            inactiveTrackColor = Color.White.copy(alpha = 0.22f)
        )
    }
}

@Composable
private fun AddModalVoiceDialog(
    voicesUrl: String,
    apiKey: String,
    onUploaded: (String, List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var transcript by remember { mutableStateOf("") }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf("") }
    var overwrite by remember { mutableStateOf(false) }
    var isUploading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        selectedUri = uri
        selectedFileName = resolveDisplayName(context, uri)
        errorText = null
    }

    AlertDialog(
        onDismissRequest = { if (!isUploading) onDismiss() },
        containerColor = Color(0xFF141416),
        title = { Text("Add Reference Voice", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Uploaded reference clips are stored on your Modal voices volume until you delete them. Use a clean 10–15 second clip with no background music.",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )
                ModalLabeledField(
                    label = "Voice Name (letters, digits, _ or -)",
                    value = name,
                    placeholder = "narrator_calm",
                    onValueChange = { name = it; errorText = null }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                        .clickable(enabled = !isUploading) {
                            audioPicker.launch(arrayOf("audio/*", "*/*"))
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null, tint = AccentGold, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = selectedFileName.ifBlank { "Pick audio file (WAV, M4A, MP3, OGG — max 12 MB)" },
                        color = if (selectedFileName.isBlank()) Color.White.copy(alpha = 0.65f) else Color.White,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Exact Spoken Transcript",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        BasicTextField(
                            value = transcript,
                            onValueChange = { transcript = it; errorText = null },
                            textStyle = TextStyle(color = Color.White, fontSize = 13.sp, lineHeight = 18.sp),
                            cursorBrush = SolidColor(AccentGold),
                            decorationBox = { inner ->
                                if (transcript.isEmpty()) {
                                    Text(
                                        text = "Type the exact words spoken in the clip",
                                        color = Color.White.copy(alpha = 0.45f),
                                        fontSize = 13.sp
                                    )
                                }
                                inner()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable(enabled = !isUploading) { overwrite = !overwrite }
                ) {
                    Checkbox(
                        checked = overwrite,
                        onCheckedChange = { if (!isUploading) overwrite = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = AccentGold,
                            checkmarkColor = Color.Black,
                            uncheckedColor = Color.White.copy(alpha = 0.6f)
                        )
                    )
                    Text(
                        text = "Replace existing voice if name matches",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.5.sp
                    )
                }
                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText!!,
                        color = Color(0xFFFF8A80),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !isUploading, onClick = onDismiss) {
                Text("Cancel", color = Color.White.copy(alpha = 0.78f))
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isUploading,
                onClick = {
                    val uri = selectedUri
                    if (uri == null) {
                        errorText = "Select an audio clip first."
                        return@TextButton
                    }
                    ModalTtsProtocol.validateVoiceName(name)?.let {
                        errorText = it
                        return@TextButton
                    }
                    if (transcript.trim().isEmpty()) {
                        errorText = "Enter the exact spoken transcript."
                        return@TextButton
                    }
                    isUploading = true
                    errorText = null
                    scope.launch {
                        try {
                            val res = ModalTtsClient.uploadVoiceFromUri(
                                context = context,
                                voicesUrl = voicesUrl,
                                apiKey = apiKey,
                                voiceName = name.trim(),
                                refText = transcript.trim(),
                                audioUri = uri,
                                overwrite = overwrite
                            )
                            val updated = res.voices.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
                            Toast.makeText(
                                context,
                                "Uploaded ${res.voice} (${String.format(java.util.Locale.US, "%.1fs", res.durationMs / 1000.0)})",
                                Toast.LENGTH_SHORT
                            ).show()
                            onUploaded(res.voice.ifBlank { name.trim() }, updated)
                        } catch (err: ModalTtsException) {
                            errorText = err.userMessage
                        } catch (_: Throwable) {
                            errorText = "Upload failed. Check your voices URL and clip format."
                        } finally {
                            isUploading = false
                        }
                    }
                }
            ) {
                Text(
                    text = if (isUploading) "Uploading…" else "Upload",
                    color = AccentGold,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    )
}

private fun resolveDisplayName(context: android.content.Context, uri: Uri): String {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment.orEmpty().ifBlank { "Selected audio" }
}
