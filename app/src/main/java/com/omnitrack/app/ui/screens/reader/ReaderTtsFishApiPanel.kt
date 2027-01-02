package com.omnitrack.app.ui.screens.reader

import android.net.Uri
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.tts.FishApiClient
import com.omnitrack.app.data.reader.tts.FishApiConfigStore
import com.omnitrack.app.data.reader.tts.FishApiException
import com.omnitrack.app.data.reader.tts.FishApiModelOption
import com.omnitrack.app.data.reader.tts.FishApiProtocol
import com.omnitrack.app.data.reader.tts.FishApiVoiceRecord
import com.omnitrack.app.data.reader.tts.FishPregenEstimator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Single-source Fish API configuration & voice management panel hosted inside
 * `Voices & Engine` (`ReaderTtsVoicePickerScreen`).
 *
 * - Keystore API-key encryption and SharedPreferences writes run on Dispatchers.IO.
 * - `Test & Refresh Voices` calls read-only `GET /model?self=true` (zero synthesis spend).
 * - Never exposes raw Fish voice IDs in rows or settings summaries.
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
    val palette = rememberTtsMenuPalette()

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
        if (next != cur) latestOnUpdate(next)
    }

    fun scheduleTuningCommit() {
        hasPendingTuningCommit = true
        tuningCommitJob?.cancel()
        tuningCommitJob = scope.launch {
            delay(350L)
            commitTuningDraftNow()
        }
    }

    DisposableEffect(Unit) { onDispose { commitTuningDraftNow() } }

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
                val err = withContext(Dispatchers.IO) { store.saveApiKey(rawKeySnapshot).exceptionOrNull()?.message }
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
                val saveErr = withContext(Dispatchers.IO) { store.saveApiKey(rawKeySnapshot).exceptionOrNull()?.message }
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
                    val merged = listOf(created) + workspaceVoices.filterNot { it.id == created.id }
                    workspaceVoices = merged
                    withContext(Dispatchers.IO) { store.saveWorkspaceVoices(merged) }
                }
                if (FishApiProtocol.isVoiceSelectable(effective)) {
                    tuningCommitJob?.cancel(); hasPendingTuningCommit = false
                    val safeTitle = FishPregenEstimator.sanitizeVoiceDisplay(effective.title, effective.id)
                    latestOnUpdate(
                        applyDraftTuningTo(latestSettings).copy(
                            ttsEngine = "FISH_API",
                            ttsFishApiVoiceId = effective.id,
                            ttsFishApiVoiceDisplay = safeTitle
                        )
                    )
                    statusMessage = "Created and selected \"$safeTitle\" (${effective.visibility})."
                } else {
                    statusMessage = "Created \"${effective.title}\" — state is ${effective.state}, not ready yet."
                }
                statusIsError = false
                showCreateVoiceDialog = false
            } catch (err: FishApiException) {
                statusMessage = err.userMessage; statusIsError = true; dialogError = err.userMessage
            } catch (_: Throwable) {
                statusMessage = "Could not create Fish voice."; statusIsError = true; dialogError = "Could not create Fish voice."
            } finally {
                isManagingVoice = false
            }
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
                    latestOnUpdate(latestSettings.copy(ttsFishApiVoiceDisplay = FishPregenEstimator.sanitizeVoiceDisplay(title, voice.id)))
                }
                statusMessage = "Updated \"$title\" ($visibility)."
                statusIsError = false
                editVoiceTarget = null
            } catch (err: FishApiException) {
                statusMessage = err.userMessage; statusIsError = true; dialogError = err.userMessage
            } catch (_: Throwable) {
                statusMessage = "Could not update Fish voice."; statusIsError = true; dialogError = "Could not update Fish voice."
            } finally {
                isManagingVoice = false
            }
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
                    latestOnUpdate(latestSettings.copy(ttsFishApiVoiceId = "", ttsFishApiVoiceDisplay = "Default Voice"))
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
            } finally {
                isManagingVoice = false
            }
        }
    }

    val controlsEnabled = !isTesting && !isSaving && !isManagingVoice
    val allVoices = remember(manualVoices, workspaceVoices) {
        val manualIds = manualVoices.map { it.id }.toSet()
        manualVoices + workspaceVoices.filterNot { it.id in manualIds }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FishApiCredentialsSection(
            palette = palette,
            apiKey = apiKey,
            showApiKey = showApiKey,
            controlsEnabled = controlsEnabled,
            isSaving = isSaving,
            isTesting = isTesting,
            statusMessage = statusMessage,
            statusIsError = statusIsError,
            onApiKeyChange = { apiKey = it },
            onToggleShowApiKey = { showApiKey = !showApiKey },
            onSave = ::saveApiKeyAsync,
            onTestAndRefresh = ::testAndRefreshVoices
        )

        HorizontalDivider(color = palette.divider)

        FishApiModelPickerSection(
            palette = palette,
            selectedModel = selectedModel,
            onSelectModel = { opt ->
                tuningCommitJob?.cancel(); hasPendingTuningCommit = false
                latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsEngine = "FISH_API", ttsFishApiModel = opt.id))
            }
        )

        HorizontalDivider(color = palette.divider)

        FishApiVoiceListSection(
            palette = palette,
            selectedVoiceId = settings.ttsFishApiVoiceId,
            allVoices = allVoices,
            controlsEnabled = controlsEnabled,
            onCreateVoice = { dialogError = null; showCreateVoiceDialog = true },
            onAddManualId = { showManualIdDialog = true },
            onSelectDefault = {
                tuningCommitJob?.cancel(); hasPendingTuningCommit = false
                latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsEngine = "FISH_API", ttsFishApiVoiceId = "", ttsFishApiVoiceDisplay = "Default Voice"))
            },
            onSelectVoice = { voice ->
                tuningCommitJob?.cancel(); hasPendingTuningCommit = false
                val safeTitle = FishPregenEstimator.sanitizeVoiceDisplay(voice.title, voice.id)
                latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsEngine = "FISH_API", ttsFishApiVoiceId = voice.id, ttsFishApiVoiceDisplay = safeTitle))
            },
            onEditWorkspaceVoice = { dialogError = null; editVoiceTarget = it },
            onDeleteWorkspaceVoice = { dialogError = null; deleteVoiceTarget = it },
            onEditManualVoice = { editManualVoiceTarget = it },
            onRemoveManualVoice = { voice ->
                scope.launch {
                    val updated = withContext(Dispatchers.IO) { store.removeManualVoice(voice.id) }
                    manualVoices = updated
                    if (latestSettings.ttsFishApiVoiceId == voice.id) {
                        latestOnUpdate(latestSettings.copy(ttsFishApiVoiceId = "", ttsFishApiVoiceDisplay = "Default Voice"))
                    }
                }
            }
        )

        HorizontalDivider(color = palette.divider)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showAdvanced = !showAdvanced }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("GENERATION SETTINGS", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Text(if (showAdvanced) "Hide" else "Show", color = palette.textSecondary, fontSize = 12.sp)
        }

        if (showAdvanced) {
            FishApiAdvancedTuningSection(
                palette = palette,
                settings = settings,
                selectedModel = selectedModel,
                opusSupported = opusSupported,
                effectiveFormat = effectiveFormat,
                draftTemp = draftTemp,
                draftTopP = draftTopP,
                draftChunkLen = draftChunkLen,
                draftMaxTokens = draftMaxTokens,
                draftRepPenalty = draftRepPenalty,
                draftMinChunk = draftMinChunk,
                draftEarlyStop = draftEarlyStop,
                draftLanguage = draftLanguage,
                onDraftTempChange = { if (it != draftTemp) { draftTemp = it; scheduleTuningCommit() } },
                onDraftTopPChange = { if (it != draftTopP) { draftTopP = it; scheduleTuningCommit() } },
                onDraftChunkLenChange = { if (it != draftChunkLen) { draftChunkLen = it; scheduleTuningCommit() } },
                onDraftMaxTokensChange = { if (it != draftMaxTokens) { draftMaxTokens = it; scheduleTuningCommit() } },
                onDraftRepPenaltyChange = { if (it != draftRepPenalty) { draftRepPenalty = it; scheduleTuningCommit() } },
                onDraftMinChunkChange = { if (it != draftMinChunk) { draftMinChunk = it; scheduleTuningCommit() } },
                onDraftEarlyStopChange = { if (it != draftEarlyStop) { draftEarlyStop = it; scheduleTuningCommit() } },
                onDraftLanguageChange = { draftLanguage = it; scheduleTuningCommit() },
                onSelectFormat = { latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsFishApiFormat = it)) },
                onSelectOpusBitrate = { latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsFishApiOpusBitrate = it)) },
                onSelectMp3Bitrate = { latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsFishApiMp3Bitrate = it)) },
                onSelectLatency = { latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsFishApiLatency = it)) },
                onToggleNormalize = { latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsFishApiNormalize = it)) },
                onToggleConditionPrev = { latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsFishApiConditionOnPreviousChunks = it)) }
            )
        }
    }

    if (showManualIdDialog) {
        AddManualFishVoiceDialog(
            onSave = { refId, label ->
                scope.launch {
                    val result = withContext(Dispatchers.IO) { store.addManualVoice(refId, label) }
                    result.onSuccess { updated ->
                        manualVoices = updated
                        val display = FishPregenEstimator.sanitizeVoiceDisplay(label, refId)
                        tuningCommitJob?.cancel(); hasPendingTuningCommit = false
                        latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsEngine = "FISH_API", ttsFishApiVoiceId = refId.trim(), ttsFishApiVoiceDisplay = display))
                        statusMessage = "Saved voice \"$display\"."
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
                    val result = withContext(Dispatchers.IO) { store.updateManualVoice(target.id, refId, label) }
                    result.onSuccess { updated ->
                        manualVoices = updated
                        val display = FishPregenEstimator.sanitizeVoiceDisplay(label, refId)
                        if (latestSettings.ttsFishApiVoiceId == target.id) {
                            tuningCommitJob?.cancel(); hasPendingTuningCommit = false
                            latestOnUpdate(applyDraftTuningTo(latestSettings).copy(ttsFishApiVoiceId = refId.trim(), ttsFishApiVoiceDisplay = display))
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
            onCreate = ::createVoiceAsync,
            onDismiss = { if (!isManagingVoice) { dialogError = null; showCreateVoiceDialog = false } }
        )
    }

    editVoiceTarget?.let { voice ->
        EditFishVoiceDialog(
            voice = voice,
            isBusy = isManagingVoice,
            dialogError = dialogError,
            onClearDialogError = { dialogError = null },
            onSave = { title, description, tags, visibility -> updateVoiceAsync(voice, title, description, tags, visibility) },
            onDismiss = { if (!isManagingVoice) { dialogError = null; editVoiceTarget = null } }
        )
    }

    deleteVoiceTarget?.let { voice ->
        val safeTitle = FishPregenEstimator.sanitizeVoiceDisplay(voice.title, voice.id)
        AlertDialog(
            onDismissRequest = { if (!isManagingVoice) { dialogError = null; deleteVoiceTarget = null } },
            containerColor = palette.surface,
            title = { Text("Delete Fish Voice?", color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Permanently delete \"$safeTitle\" from your Fish Audio workspace? This cannot be undone. Locally cached audio is kept.",
                        color = palette.textSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                    if (!dialogError.isNullOrBlank()) {
                        Text(dialogError!!, color = palette.danger, fontSize = 12.sp)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { dialogError = null; deleteVoiceTarget = null }, enabled = !isManagingVoice) {
                    Text("Cancel", color = palette.textSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = { deleteVoiceAsync(voice) }, enabled = !isManagingVoice) {
                    Text(if (isManagingVoice) "Deleting…" else "Delete", color = palette.danger, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}
