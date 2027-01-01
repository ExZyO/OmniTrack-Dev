package com.omnitrack.app.ui.screens.reader

import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.alpha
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
import com.omnitrack.app.data.reader.tts.FishApiClient
import com.omnitrack.app.data.reader.tts.FishApiConfigStore
import com.omnitrack.app.data.reader.tts.FishApiException
import com.omnitrack.app.data.reader.tts.FishApiModelOption
import com.omnitrack.app.data.reader.tts.FishApiProtocol
import com.omnitrack.app.data.reader.tts.FishApiVoiceRecord
import com.omnitrack.app.ui.components.TappableSlider
import com.omnitrack.app.ui.theme.AccentGold
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shared Fish Audio hosted API configuration & voice selection panel used in both
 * `ReaderTtsVoicePickerScreen` and `ReaderSettingsTtsAndToolsSection`.
 *
 * - Keystore API-key encryption and SharedPreferences writes run on Dispatchers.IO.
 * - `Test & Refresh Voices` calls read-only `GET /model?self=true` (zero synthesis spend).
 * - Non-trained workspace voices are disabled with a warning.
 * - S3-managed sliders (temperature, top-p, chunk length) are hidden on S3 models.
 * - Opus is blocked with an explanation on Android 8–9 (API 26–28), defaulting to MP3.
 */
@Composable
fun FishApiConfigPanel(
    settings: ReaderThemeSettings,
    onUpdateSettings: (ReaderThemeSettings) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { FishApiConfigStore(context) }

    var apiKey by remember { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var workspaceVoices by remember { mutableStateOf<List<FishApiVoiceRecord>>(emptyList()) }
    var manualVoices by remember { mutableStateOf<List<FishApiVoiceRecord>>(emptyList()) }

    var isSaving by remember { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var showManualIdDialog by remember { mutableStateOf(false) }
    var showCreateVoiceDialog by remember { mutableStateOf(false) }
    var editVoiceTarget by remember { mutableStateOf<FishApiVoiceRecord?>(null) }
    var editManualVoiceTarget by remember { mutableStateOf<FishApiVoiceRecord?>(null) }
    var deleteVoiceTarget by remember { mutableStateOf<FishApiVoiceRecord?>(null) }
    var isManagingVoice by remember { mutableStateOf(false) }
    var dialogError by remember { mutableStateOf<String?>(null) }
    var showAdvanced by remember { mutableStateOf(false) }

    val selectedModel = FishApiModelOption.resolveOrDefault(settings.ttsFishApiModel)
    val opusSupported = remember { FishApiProtocol.isOpusSupported(Build.VERSION.SDK_INT) }
    val effectiveFormat = FishApiProtocol.resolveEffectiveFormat(settings.ttsFishApiFormat, Build.VERSION.SDK_INT)

    // Local draft state for debounced generation tuning
    var draftTemp by remember { mutableFloatStateOf(settings.ttsFishApiTemperature) }
    var draftTopP by remember { mutableFloatStateOf(settings.ttsFishApiTopP) }
    var draftChunkLen by remember { mutableIntStateOf(settings.ttsFishApiChunkLength) }
    var draftMaxTokens by remember { mutableIntStateOf(settings.ttsFishApiMaxNewTokens) }
    var draftRepPenalty by remember { mutableFloatStateOf(settings.ttsFishApiRepetitionPenalty) }
    var draftMinChunk by remember { mutableIntStateOf(settings.ttsFishApiMinChunkLength) }
    var draftEarlyStop by remember { mutableFloatStateOf(settings.ttsFishApiEarlyStopThreshold) }
    var draftLanguage by remember { mutableStateOf(settings.ttsFishApiLanguage) }
    var tuningCommitJob by remember { mutableStateOf<Job?>(null) }
    var hasPendingTuningCommit by remember { mutableStateOf(false) }
    val latestSettings by rememberUpdatedState(settings)
    val latestOnUpdate by rememberUpdatedState(onUpdateSettings)

    LaunchedEffect(
        settings.ttsFishApiTemperature,
        settings.ttsFishApiTopP,
        settings.ttsFishApiChunkLength,
        settings.ttsFishApiMaxNewTokens,
        settings.ttsFishApiRepetitionPenalty,
        settings.ttsFishApiMinChunkLength,
        settings.ttsFishApiEarlyStopThreshold,
        settings.ttsFishApiLanguage
    ) {
        if (!hasPendingTuningCommit) {
            draftTemp = settings.ttsFishApiTemperature
            draftTopP = settings.ttsFishApiTopP
            draftChunkLen = settings.ttsFishApiChunkLength
            draftMaxTokens = settings.ttsFishApiMaxNewTokens
            draftRepPenalty = settings.ttsFishApiRepetitionPenalty
            draftMinChunk = settings.ttsFishApiMinChunkLength
            draftEarlyStop = settings.ttsFishApiEarlyStopThreshold
            draftLanguage = settings.ttsFishApiLanguage
        }
    }

    fun applyDraftTuningTo(base: ReaderThemeSettings): ReaderThemeSettings = base.copy(
        ttsFishApiTemperature = draftTemp,
        ttsFishApiTopP = draftTopP,
        ttsFishApiChunkLength = draftChunkLen,
        ttsFishApiMaxNewTokens = draftMaxTokens,
        ttsFishApiRepetitionPenalty = draftRepPenalty,
        ttsFishApiMinChunkLength = draftMinChunk,
        ttsFishApiEarlyStopThreshold = draftEarlyStop,
        ttsFishApiLanguage = FishApiProtocol.normalizeLanguage(draftLanguage)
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
        val loaded = withContext(Dispatchers.IO) { store.load() }
        apiKey = loaded.apiKey
        workspaceVoices = loaded.cachedWorkspaceVoices
        manualVoices = loaded.manualVoices
    }

    fun saveApiKeyAsync() {
        if (isSaving || isTesting) return
        val rawKeySnapshot = apiKey
        isSaving = true
        scope.launch {
            try {
                val err = withContext(Dispatchers.IO) {
                    store.saveApiKey(rawKeySnapshot).exceptionOrNull()?.message
                }
                if (err != null) {
                    statusMessage = err
                    statusIsError = true
                } else {
                    statusMessage = "Saved Fish API key locally."
                    statusIsError = false
                }
            } finally {
                isSaving = false
            }
        }
    }

    fun testAndRefreshVoices() {
        if (isSaving || isTesting) return
        val rawKeySnapshot = apiKey
        val cleanKey = FishApiProtocol.sanitizeApiKey(rawKeySnapshot)
        val cleanErr = FishApiProtocol.validateApiKey(cleanKey)
        if (cleanErr != null) {
            statusMessage = cleanErr
            statusIsError = true
            return
        }
        isTesting = true
        statusMessage = "Saving key and checking Fish Audio workspace voices…"
        statusIsError = false
        scope.launch {
            try {
                val saveErr = withContext(Dispatchers.IO) {
                    store.saveApiKey(rawKeySnapshot).exceptionOrNull()?.message
                }
                if (saveErr != null) {
                    statusMessage = saveErr
                    statusIsError = true
                    return@launch
                }
                val voices = FishApiClient.listWorkspaceVoices(cleanKey)
                withContext(Dispatchers.IO) { store.saveWorkspaceVoices(voices) }
                workspaceVoices = voices
                val trainedCount = voices.count { FishApiProtocol.isVoiceSelectable(it) }
                val selectedMatch = voices.firstOrNull { it.id == latestSettings.ttsFishApiVoiceId }
                statusMessage = when {
                    selectedMatch != null && !FishApiProtocol.isVoiceSelectable(selectedMatch) ->
                        "Connected, but your currently selected voice \"${selectedMatch.title}\" is ${selectedMatch.state} and not ready yet."
                    voices.isEmpty() ->
                        "Connected · No workspace voices found. You can use Default Voice or add a public voice ID below."
                    trainedCount < voices.size ->
                        "Connected · $trainedCount of ${voices.size} workspace voices trained and ready"
                    else ->
                        "Connected · ${voices.size} workspace voice${if (voices.size == 1) "" else "s"} loaded"
                }
                statusIsError = selectedMatch != null && !FishApiProtocol.isVoiceSelectable(selectedMatch)
            } catch (err: FishApiException) {
                statusMessage = err.userMessage
                statusIsError = true
            } catch (_: Throwable) {
                statusMessage = "Could not reach Fish Audio."
                statusIsError = true
            } finally {
                isTesting = false
            }
        }
    }


    fun validatedSavedKeyOrNull(): String? {
        val cleanKey = FishApiProtocol.sanitizeApiKey(apiKey)
        val err = FishApiProtocol.validateApiKey(cleanKey)
        if (err != null) {
            statusMessage = err
            statusIsError = true
            dialogError = err
            return null
        }
        return cleanKey
    }

    // Refresh workspace list after create/edit/delete; returns refreshed list or null on failure.
    suspend fun refreshWorkspaceVoices(cleanKey: String): List<FishApiVoiceRecord>? = try {
        val voices = FishApiClient.listWorkspaceVoices(cleanKey)
        withContext(Dispatchers.IO) { store.saveWorkspaceVoices(voices) }
        workspaceVoices = voices
        voices
    } catch (_: Throwable) {
        null
    }

    fun createVoiceAsync(
        title: String, description: String, tags: List<String>,
        visibility: String, transcript: String, audioUri: Uri
    ) {
        if (isManagingVoice) return
        val cleanKey = validatedSavedKeyOrNull() ?: return
        isManagingVoice = true
        dialogError = null
        statusMessage = "Creating Fish voice \"$title\"…"
        statusIsError = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { store.saveApiKey(apiKey) }
                val created = FishApiClient.createVoice(
                    context, cleanKey, title, description, tags, visibility, transcript, audioUri
                )
                val refreshed = refreshWorkspaceVoices(cleanKey)
                val effective = refreshed?.firstOrNull { it.id == created.id } ?: created
                if (refreshed == null) {
                    val merged = (listOf(created) + workspaceVoices.filterNot { it.id == created.id })
                    workspaceVoices = merged
                    withContext(Dispatchers.IO) { store.saveWorkspaceVoices(merged) }
                }
                if (FishApiProtocol.isVoiceSelectable(effective)) {
                    tuningCommitJob?.cancel(); hasPendingTuningCommit = false
                    latestOnUpdate(
                        applyDraftTuningTo(latestSettings).copy(
                            ttsEngine = "FISH_API",
                            ttsFishApiVoiceId = effective.id,
                            ttsFishApiVoiceDisplay = effective.title
                        )
                    )
                    statusMessage = "Created and selected \"${effective.title}\" (${effective.visibility})."
                } else {
                    statusMessage = "Created \"${effective.title}\" — state is ${effective.state}, not ready yet. Refresh voices later."
                }
                statusIsError = false
                showCreateVoiceDialog = false
            } catch (err: FishApiException) {
                statusMessage = err.userMessage; statusIsError = true; dialogError = err.userMessage
            } catch (_: Throwable) {
                statusMessage = "Could not create Fish voice."; statusIsError = true; dialogError = "Could not create Fish voice."
            } finally { isManagingVoice = false }
        }
    }

    fun updateVoiceAsync(voice: FishApiVoiceRecord, title: String, description: String, tags: List<String>, visibility: String) {
        if (isManagingVoice || voice.isManual) return
        val cleanKey = validatedSavedKeyOrNull() ?: return
        isManagingVoice = true
        dialogError = null
        statusMessage = "Updating \"${voice.title}\"…"; statusIsError = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { store.saveApiKey(apiKey) }
                FishApiClient.updateVoice(cleanKey, voice.id, title, description, tags, visibility)
                val refreshed = refreshWorkspaceVoices(cleanKey)
                if (refreshed == null) {
                    val merged = workspaceVoices.map {
                        if (it.id == voice.id) it.copy(title = title, description = description, tags = tags, visibility = visibility) else it
                    }
                    workspaceVoices = merged
                    withContext(Dispatchers.IO) { store.saveWorkspaceVoices(merged) }
                }
                if (latestSettings.ttsFishApiVoiceId == voice.id) {
                    latestOnUpdate(latestSettings.copy(ttsFishApiVoiceDisplay = title))
                }
                statusMessage = "Updated \"$title\" ($visibility)."
                statusIsError = false
                editVoiceTarget = null
            } catch (err: FishApiException) {
                statusMessage = err.userMessage; statusIsError = true; dialogError = err.userMessage
            } catch (_: Throwable) {
                statusMessage = "Could not update Fish voice."; statusIsError = true; dialogError = "Could not update Fish voice."
            } finally { isManagingVoice = false }
        }
    }

    fun deleteVoiceAsync(voice: FishApiVoiceRecord) {
        if (isManagingVoice || voice.isManual) return
        val cleanKey = validatedSavedKeyOrNull() ?: return
        isManagingVoice = true
        dialogError = null
        statusMessage = "Deleting \"${voice.title}\"…"; statusIsError = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { store.saveApiKey(apiKey) }
                FishApiClient.deleteVoice(cleanKey, voice.id)
                if (latestSettings.ttsFishApiVoiceId == voice.id) {
                    latestOnUpdate(
                        latestSettings.copy(ttsFishApiVoiceId = "", ttsFishApiVoiceDisplay = "Default Voice")
                    )
                }
                val refreshed = refreshWorkspaceVoices(cleanKey)
                if (refreshed == null) {
                    val merged = workspaceVoices.filterNot { it.id == voice.id }
                    workspaceVoices = merged
                    withContext(Dispatchers.IO) { store.saveWorkspaceVoices(merged) }
                }
                statusMessage = "Deleted \"${voice.title}\"."
                statusIsError = false
                deleteVoiceTarget = null
            } catch (err: FishApiException) {
                statusMessage = err.userMessage; statusIsError = true; dialogError = err.userMessage
            } catch (_: Throwable) {
                statusMessage = "Could not delete Fish voice."; statusIsError = true; dialogError = "Could not delete Fish voice."
            } finally { isManagingVoice = false }
        }
    }

    val controlsEnabled = !isTesting && !isSaving && !isManagingVoice

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "FISH AUDIO HOSTED API",
            color = AccentGold,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Fish Audio API Key (stored encrypted on device)",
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
                                text = "Paste Fish Audio Bearer API key",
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                    .clickable(enabled = controlsEnabled) { saveApiKeyAsync() }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isSaving) "Saving…" else "Save",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AccentGold)
                    .clickable(enabled = controlsEnabled) { testAndRefreshVoices() }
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

        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

        // Model selector with transparent price hints
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "MODEL",
                color = AccentGold,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Text(
                text = "Browse public voices ↗",
                color = AccentGold,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clickable {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://fish.audio/discovery"))
                            )
                        }
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            FishApiModelOption.entries.forEachIndexed { idx, opt ->
                val isSelected = selectedModel == opt
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isSelected) AccentGold.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable {
                            tuningCommitJob?.cancel()
                            hasPendingTuningCommit = false
                            latestOnUpdate(
                                applyDraftTuningTo(latestSettings).copy(
                                    ttsEngine = "FISH_API",
                                    ttsFishApiModel = opt.id
                                )
                            )
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isSelected) {
                        Icon(Icons.Filled.Check, contentDescription = "Selected", tint = AccentGold, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${opt.label} (${opt.id})",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                        Text(
                            text = opt.priceHint,
                            color = if (opt.isFreeTier) Color(0xFF22D37C) else Color.White.copy(alpha = 0.65f),
                            fontSize = 11.5.sp
                        )
                    }
                }
                if (idx < FishApiModelOption.entries.lastIndex) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                }
            }
        }

        Text(
            text = "Chapter text is sent to Fish Audio servers for synthesis and cached locally so replays cost zero API calls. Create, edit and delete your own workspace voices below; public/library voices added by ID can be edited or removed locally.",
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 11.5.sp,
            lineHeight = 16.sp
        )

        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

        // Voice picker header + Manual ID button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "VOICES (${workspaceVoices.size + manualVoices.size})",
                color = AccentGold,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(AccentGold)
                        .clickable(enabled = controlsEnabled) { dialogError = null; showCreateVoiceDialog = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = Color.Black, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Create Voice", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                        .clickable(enabled = controlsEnabled) { showManualIdDialog = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = AccentGold, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Voice ID", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            val isDefaultSelected = settings.ttsFishApiVoiceId.isBlank()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isDefaultSelected) AccentGold.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable {
                        tuningCommitJob?.cancel()
                        hasPendingTuningCommit = false
                        latestOnUpdate(
                            applyDraftTuningTo(latestSettings).copy(
                                ttsEngine = "FISH_API",
                                ttsFishApiVoiceId = "",
                                ttsFishApiVoiceDisplay = "Default Voice"
                            )
                        )
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isDefaultSelected) {
                    Icon(Icons.Filled.Check, contentDescription = "Selected", tint = AccentGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Default Voice",
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = if (isDefaultSelected) FontWeight.Bold else FontWeight.Medium
                    )
                    Text(
                        text = "Built-in model default (no reference ID)",
                        color = Color.White.copy(alpha = 0.62f),
                        fontSize = 11.5.sp
                    )
                }
            }

            val allVoices = remember(manualVoices, workspaceVoices) {
                val manualIds = manualVoices.map { it.id }.toSet()
                manualVoices + workspaceVoices.filterNot { it.id in manualIds }
            }

            allVoices.forEach { voice ->
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                val isSelected = settings.ttsFishApiVoiceId == voice.id
                val selectable = FishApiProtocol.isVoiceSelectable(voice)
                val stateLabel = when {
                    voice.isManual -> "Manual ID"
                    voice.state.equals("trained", ignoreCase = true) -> "trained"
                    voice.state.equals("failed", ignoreCase = true) -> "failed — cannot be used"
                    voice.state.isNotBlank() -> "${voice.state} — not ready yet"
                    else -> "unavailable"
                }
                val stateColor = when {
                    voice.isManual -> Color.White.copy(alpha = 0.70f)
                    voice.state.equals("trained", ignoreCase = true) -> Color(0xFF22D37C)
                    else -> Color(0xFFFF8A80)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (selectable) 1f else 0.50f)
                        .background(if (isSelected) AccentGold.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable(enabled = selectable) {
                            tuningCommitJob?.cancel()
                            hasPendingTuningCommit = false
                            latestOnUpdate(
                                applyDraftTuningTo(latestSettings).copy(
                                    ttsEngine = "FISH_API",
                                    ttsFishApiVoiceId = voice.id,
                                    ttsFishApiVoiceDisplay = voice.title
                                )
                            )
                        }
                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isSelected) {
                        Icon(Icons.Filled.Check, contentDescription = "Selected", tint = AccentGold, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = voice.title,
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val langPart = if (voice.languages.isNotEmpty()) " · ${voice.languages.joinToString(",")}" else ""
                        val visPart = if (!voice.isManual && voice.visibility.isNotBlank()) " · ${voice.visibility}" else ""
                        Text(
                            text = "$stateLabel$langPart$visPart",
                            color = stateColor,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!voice.isManual) {
                        IconButton(
                            onClick = { dialogError = null; editVoiceTarget = voice },
                            enabled = controlsEnabled,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "Edit voice",
                                tint = Color.White.copy(alpha = 0.78f),
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        IconButton(
                            onClick = { dialogError = null; deleteVoiceTarget = voice },
                            enabled = controlsEnabled,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Delete voice",
                                tint = Color(0xFFFF8A80).copy(alpha = 0.85f),
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    if (voice.isManual) {
                        IconButton(
                            onClick = { editManualVoiceTarget = voice },
                            enabled = controlsEnabled,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "Edit saved voice",
                                tint = Color.White.copy(alpha = 0.78f),
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    val updated = withContext(Dispatchers.IO) { store.removeManualVoice(voice.id) }
                                    manualVoices = updated
                                    if (latestSettings.ttsFishApiVoiceId == voice.id) {
                                        latestOnUpdate(
                                            latestSettings.copy(
                                                ttsFishApiVoiceId = "",
                                                ttsFishApiVoiceDisplay = "Default Voice"
                                            )
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Remove saved ID",
                                tint = Color(0xFFFF8A80).copy(alpha = 0.85f),
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

        // Collapsible generation settings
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
            FishApiOptionChipRow(
                title = "Audio Format",
                options = listOf("opus" to "Opus", "mp3" to "MP3"),
                selectedKey = effectiveFormat,
                disabledKeys = if (opusSupported) emptySet() else setOf("opus"),
                onSelect = { fmt ->
                    if (fmt == "opus" && !opusSupported) return@FishApiOptionChipRow
                    latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsFishApiFormat = fmt))
                }
            )
            if (!opusSupported) {
                Text(
                    text = "Opus requires Android 10+ on this device; using MP3 instead.",
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 11.5.sp
                )
            }

            if (effectiveFormat == "opus") {
                FishApiOptionChipRow(
                    title = "Opus Bitrate",
                    options = listOf(
                        "24000" to "24k",
                        "32000" to "32k",
                        "48000" to "48k",
                        "64000" to "64k",
                        "-1000" to "Auto"
                    ),
                    selectedKey = FishApiProtocol.normalizeOpusBitrate(settings.ttsFishApiOpusBitrate).toString(),
                    onSelect = { br ->
                        latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsFishApiOpusBitrate = br.toInt()))
                    }
                )
            } else {
                FishApiOptionChipRow(
                    title = "MP3 Bitrate",
                    options = listOf("64" to "64k", "128" to "128k", "192" to "192k"),
                    selectedKey = FishApiProtocol.normalizeMp3Bitrate(settings.ttsFishApiMp3Bitrate).toString(),
                    onSelect = { br ->
                        latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsFishApiMp3Bitrate = br.toInt()))
                    }
                )
            }

            if (selectedModel.isFreeTier) {
                Text(
                    text = "Latency mode is locked to server defaults on s3-pro-free.",
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 11.5.sp
                )
            } else {
                FishApiOptionChipRow(
                    title = "Latency Mode",
                    options = listOf("low" to "Low", "balanced" to "Balanced", "normal" to "Normal"),
                    selectedKey = FishApiProtocol.normalizeLatency(settings.ttsFishApiLatency),
                    onSelect = { lat ->
                        latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsFishApiLatency = lat))
                    }
                )
            }

            if (selectedModel.isS3Family) {
                Text(
                    text = "Temperature, Top-P, and chunk length are managed automatically by ${selectedModel.label}.",
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 11.5.sp
                )
            } else {
                FishApiTuningSliderRow(
                    label = "Temperature",
                    valueText = String.format(java.util.Locale.US, "%.2f", draftTemp),
                    value = draftTemp,
                    range = 0f..1f,
                    onChange = { v ->
                        val snapped = ((v * 20f).roundToInt() / 20f).coerceIn(0f, 1f)
                        if (snapped != draftTemp) {
                            draftTemp = snapped
                            scheduleTuningCommit()
                        }
                    }
                )
                FishApiTuningSliderRow(
                    label = "Top-P",
                    valueText = String.format(java.util.Locale.US, "%.2f", draftTopP),
                    value = draftTopP,
                    range = 0f..1f,
                    onChange = { v ->
                        val snapped = ((v * 20f).roundToInt() / 20f).coerceIn(0f, 1f)
                        if (snapped != draftTopP) {
                            draftTopP = snapped
                            scheduleTuningCommit()
                        }
                    }
                )
                FishApiTuningSliderRow(
                    label = "Server Chunk Length",
                    valueText = "$draftChunkLen chars",
                    value = draftChunkLen.toFloat(),
                    range = 100f..300f,
                    onChange = { v ->
                        val snapped = ((v / 25f).roundToInt() * 25).coerceIn(100, 300)
                        if (snapped != draftChunkLen) {
                            draftChunkLen = snapped
                            scheduleTuningCommit()
                        }
                    }
                )
            }

            FishApiTuningSliderRow(
                label = "Min Chunk Length",
                valueText = "$draftMinChunk chars",
                value = draftMinChunk.toFloat(),
                range = 0f..100f,
                onChange = { v ->
                    val snapped = ((v / 10f).roundToInt() * 10).coerceIn(0, 100)
                    if (snapped != draftMinChunk) {
                        draftMinChunk = snapped
                        scheduleTuningCommit()
                    }
                }
            )
            FishApiTuningSliderRow(
                label = "Max Tokens per Chunk",
                valueText = "$draftMaxTokens",
                value = draftMaxTokens.toFloat(),
                range = 128f..2048f,
                onChange = { v ->
                    val snapped = ((v / 128f).roundToInt() * 128).coerceIn(128, 2048)
                    if (snapped != draftMaxTokens) {
                        draftMaxTokens = snapped
                        scheduleTuningCommit()
                    }
                }
            )
            FishApiTuningSliderRow(
                label = "Repetition Penalty",
                valueText = String.format(java.util.Locale.US, "%.2f", draftRepPenalty),
                value = draftRepPenalty,
                range = 0.5f..2.0f,
                onChange = { v ->
                    val snapped = ((v * 20f).roundToInt() / 20f).coerceIn(0.5f, 2.0f)
                    if (snapped != draftRepPenalty) {
                        draftRepPenalty = snapped
                        scheduleTuningCommit()
                    }
                }
            )
            FishApiTuningSliderRow(
                label = "Early Stop Threshold",
                valueText = String.format(java.util.Locale.US, "%.2f", draftEarlyStop),
                value = draftEarlyStop,
                range = 0f..1f,
                onChange = { v ->
                    val snapped = ((v * 20f).roundToInt() / 20f).coerceIn(0f, 1f)
                    if (snapped != draftEarlyStop) {
                        draftEarlyStop = snapped
                        scheduleTuningCommit()
                    }
                }
            )

            FishApiToggleRow(
                title = "Normalize text",
                subtitle = "Spell out numbers, dates, and symbols before speaking",
                checked = settings.ttsFishApiNormalize,
                onToggle = { enabled ->
                    latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsFishApiNormalize = enabled))
                }
            )
            FishApiToggleRow(
                title = "Condition on previous chunks",
                subtitle = "Keep voice tone consistent across long chunks",
                checked = settings.ttsFishApiConditionOnPreviousChunks,
                onToggle = { enabled ->
                    latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsFishApiConditionOnPreviousChunks = enabled))
                }
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Normalization Language Tag (optional, blank = auto)",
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
                        value = draftLanguage,
                        onValueChange = {
                            draftLanguage = it
                            scheduleTuningCommit()
                        },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                        cursorBrush = SolidColor(AccentGold),
                        decorationBox = { inner ->
                            if (draftLanguage.isEmpty()) {
                                Text("Auto (e.g. en, ja, es-MX)", color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp)
                            }
                            inner()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showManualIdDialog) {
        AddManualFishVoiceDialog(
            onSave = { refId, label ->
                scope.launch {
                    val result = withContext(Dispatchers.IO) { store.addManualVoice(refId, label) }
                    result.onSuccess { updated ->
                        manualVoices = updated
                        val display = label.trim().ifBlank { refId.trim() }
                        tuningCommitJob?.cancel()
                        hasPendingTuningCommit = false
                        latestOnUpdate(
                            applyDraftTuningTo(latestSettings).copy(
                                ttsEngine = "FISH_API",
                                ttsFishApiVoiceId = refId.trim(),
                                ttsFishApiVoiceDisplay = display
                            )
                        )
                        statusMessage = "Saved voice ID \"$display\"."
                        statusIsError = false
                        showManualIdDialog = false
                    }.onFailure { err ->
                        statusMessage = err.message ?: "Invalid voice ID."
                        statusIsError = true
                    }
                }
            },
            onDismiss = { showManualIdDialog = false }
        )
    }

    editManualVoiceTarget?.let { target ->
        AddManualFishVoiceDialog(
            initialReferenceId = target.id,
            initialLabel = if (target.title == target.id) "" else target.title,
            onSave = { refId, label ->
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        store.updateManualVoice(target.id, refId, label)
                    }
                    result.onSuccess { updated ->
                        manualVoices = updated
                        val display = label.trim().ifBlank { refId.trim() }
                        if (latestSettings.ttsFishApiVoiceId == target.id) {
                            tuningCommitJob?.cancel()
                            hasPendingTuningCommit = false
                            latestOnUpdate(
                                applyDraftTuningTo(latestSettings).copy(
                                    ttsFishApiVoiceId = refId.trim(),
                                    ttsFishApiVoiceDisplay = display
                                )
                            )
                        }
                        statusMessage = "Updated saved voice \"$display\"."
                        statusIsError = false
                        editManualVoiceTarget = null
                    }.onFailure { err ->
                        statusMessage = err.message ?: "Invalid voice ID."
                        statusIsError = true
                    }
                }
            },
            onDismiss = { editManualVoiceTarget = null }
        )
    }

    if (showCreateVoiceDialog) {
        CreateFishVoiceDialog(
            isBusy = isManagingVoice,
            dialogError = dialogError,
            onClearDialogError = { dialogError = null },
            onCreate = { title, description, tags, visibility, transcript, uri ->
                createVoiceAsync(title, description, tags, visibility, transcript, uri)
            },
            onDismiss = { if (!isManagingVoice) { dialogError = null; showCreateVoiceDialog = false } }
        )
    }

    editVoiceTarget?.let { voice ->
        EditFishVoiceDialog(
            voice = voice,
            isBusy = isManagingVoice,
            dialogError = dialogError,
            onClearDialogError = { dialogError = null },
            onSave = { title, description, tags, visibility ->
                updateVoiceAsync(voice, title, description, tags, visibility)
            },
            onDismiss = { if (!isManagingVoice) { dialogError = null; editVoiceTarget = null } }
        )
    }

    deleteVoiceTarget?.let { voice ->
        AlertDialog(
            onDismissRequest = { if (!isManagingVoice) { dialogError = null; deleteVoiceTarget = null } },
            containerColor = Color(0xFF141416),
            title = { Text("Delete Fish Voice?", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Permanently delete \"${voice.title}\" from your Fish Audio workspace? This cannot be undone. Locally cached audio is kept.",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
                if (!dialogError.isNullOrBlank()) {
                    Text(dialogError!!, color = Color(0xFFFF8A80), fontSize = 12.sp)
                }
              }
            },
            dismissButton = {
                TextButton(onClick = { dialogError = null; deleteVoiceTarget = null }, enabled = !isManagingVoice) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.78f))
                }
            },
            confirmButton = {
                TextButton(onClick = { deleteVoiceAsync(voice) }, enabled = !isManagingVoice) {
                    Text(if (isManagingVoice) "Deleting…" else "Delete", color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun FishApiOptionChipRow(
    title: String,
    options: List<Pair<String, String>>,
    selectedKey: String,
    disabledKeys: Set<String> = emptySet(),
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { (key, label) ->
                val selected = selectedKey == key
                val disabled = key in disabledKeys
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .alpha(if (disabled) 0.40f else 1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) AccentGold else Color.White.copy(alpha = 0.08f))
                        .border(1.dp, if (selected) AccentGold else Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                        .clickable(enabled = !disabled) { onSelect(key) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (selected) Color.Black else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun FishApiTuningSliderRow(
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
private fun FishApiToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Color.White.copy(alpha = 0.65f), fontSize = 11.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = AccentGold,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color.White.copy(alpha = 0.18f)
            )
        )
    }
}
