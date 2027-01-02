package com.omnitrack.app.ui.screens.reader

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnitrack.app.data.reader.tts.ModalTtsConfigStore
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshotBuilder
import com.omnitrack.app.data.reader.tts.VmTtsClient
import com.omnitrack.app.data.reader.tts.VmTtsConfigStore
import com.omnitrack.app.data.reader.tts.VmTtsDownloadMode
import com.omnitrack.app.data.reader.tts.VmTtsHealthResponse
import com.omnitrack.app.data.reader.tts.VmTtsPayloadBuilder
import com.omnitrack.app.data.reader.tts.VmTtsWorkerRuntimeConfig
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import kotlinx.coroutines.launch

private const val GIB_BYTES = 1024L * 1024L * 1024L

/**
 * Theme-aware borderless settings screen for configuring the user's self-hosted Remote VM
 * TTS worker (HTTPS URL + encrypted bearer token), phone download preferences, and full
 * manual controls over VM quota, retention, concurrency, and Modal safety limits.
 */
@Composable
fun VmTtsSettingsDialog(
    onDismiss: () -> Unit,
    onSaved: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = rememberTtsMenuPalette()
    val store = remember(context) { VmTtsConfigStore(context) }
    val modalStore = remember(context) { ModalTtsConfigStore(context) }
    val client = remember { VmTtsClient() }

    var baseUrl by remember { mutableStateOf("") }
    var bearerToken by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var downloadMode by remember { mutableStateOf(VmTtsDownloadMode.AUTO_WIFI) }
    var chargingOnly by remember { mutableStateOf(false) }
    var defaultPin by remember { mutableStateOf(true) }
    var autoPoll by remember { mutableStateOf(true) }

    var isTesting by remember { mutableStateOf(false) }
    var health by remember { mutableStateOf<VmTtsHealthResponse?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    // Manual VM worker runtime controls (editable whenever connected)
    var quotaGiB by remember { mutableIntStateOf(20) }
    var readyDays by remember { mutableIntStateOf(14) }
    var downloadedDays by remember { mutableIntStateOf(7) }
    var fishConcurrency by remember { mutableIntStateOf(3) }
    var modalConcurrency by remember { mutableIntStateOf(1) }
    var modalMaxPerJob by remember { mutableIntStateOf(120) }
    var modalMaxPerDay by remember { mutableIntStateOf(300) }
    var deleteTextOnTerminal by remember { mutableStateOf(true) }
    var pauseOnRestart by remember { mutableStateOf(true) }

    fun applyRemoteConfig(cfg: VmTtsWorkerRuntimeConfig) {
        quotaGiB = ((cfg.globalQuotaBytes / GIB_BYTES).toInt()).coerceIn(1, 500)
        readyDays = cfg.readyRetentionDays.coerceIn(1, 365)
        downloadedDays = cfg.downloadedRetentionDays.coerceIn(1, 365)
        fishConcurrency = cfg.fishConcurrency.coerceIn(1, 4)
        modalConcurrency = cfg.modalConcurrency.coerceIn(1, 4)
        modalMaxPerJob = cfg.modalMaxWindowsPerJob.coerceIn(1, 1000)
        modalMaxPerDay = cfg.modalMaxWindowsPerDay.coerceIn(1, 5000)
        deleteTextOnTerminal = cfg.deleteTextOnTerminal
        pauseOnRestart = cfg.pauseOnRestart
    }

    fun runHealthCheck(url: String, tok: String) {
        if (url.isBlank() || tok.isBlank()) {
            statusIsError = true
            statusText = "Enter both your VM Worker HTTPS URL and device bearer token."
            return
        }
        scope.launch {
            isTesting = true
            statusText = "Testing VM worker connection\u2026"
            statusIsError = false
            runCatching { client.getHealth(url, tok) }
                .onSuccess { res ->
                    health = res
                    applyRemoteConfig(res.config)
                    val phoneModalFp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        VmTtsPayloadBuilder.modalServiceFingerprint(modalStore.load().ttsUrl)
                    }
                    val modalMismatch = phoneModalFp.isNotBlank() &&
                        res.modalServiceFingerprint.isNotBlank() &&
                        phoneModalFp != res.modalServiceFingerprint
                    statusIsError = modalMismatch
                    val workerNote = if (res.activeFishWorkers > 0 || res.activeModalWorkers > 0) {
                        " · Active: ${res.activeFishWorkers} Fish, ${res.activeModalWorkers} Modal"
                    } else ""
                    statusText = if (modalMismatch) {
                        "Connected, but your phone and VM point to different Modal endpoints — Modal cache keys will not match."
                    } else {
                        "Connected (v${res.workerVersion}) · Fish: ${if (res.engines.fishApi.configured) "Ready" else "Not set"} · Modal: ${if (res.engines.modalFish.configured) "Ready" else "Not set"}$workerNote"
                    }
                }
                .onFailure { err ->
                    health = null
                    statusIsError = true
                    statusText = err.message ?: "Could not connect to VM worker."
                }
            isTesting = false
        }
    }

    LaunchedEffect(Unit) {
        val loaded = store.loadAsync()
        baseUrl = loaded.baseUrl
        bearerToken = loaded.bearerToken
        downloadMode = loaded.downloadMode
        chargingOnly = loaded.chargingOnlyDownload
        defaultPin = loaded.defaultPinCompletedAudio
        autoPoll = loaded.autoPollWhileOpen
        if (loaded.isConfigured) {
            runHealthCheck(loaded.baseUrl, loaded.bearerToken)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AmoledBlack)
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Remote VM Worker", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Self-hosted VM for Fish API & Modal",
                        color = palette.textSecondary,
                        fontSize = 12.sp
                    )
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 28.dp)
            ) {
                item(key = "connection_section") {
                    VmSectionHeader("CONNECTION (ENCRYPTED ON DEVICE, NEVER BACKED UP)")
                    VmBorderlessInputRow(
                        label = "VM Worker HTTPS URL",
                        value = baseUrl,
                        placeholder = "https://your-private-vm-route",
                        onValueChange = { baseUrl = it }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    VmBorderlessInputRow(
                        label = "Device Bearer Token",
                        value = bearerToken,
                        placeholder = "Paste token created on VM",
                        isSecret = !showToken,
                        trailing = {
                            IconButton(onClick = { showToken = !showToken }) {
                                Icon(
                                    imageVector = if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showToken) "Hide token" else "Show token",
                                    tint = Color.White.copy(alpha = 0.72f)
                                )
                            }
                        },
                        onValueChange = { bearerToken = it }
                    )
                    HorizontalDivider(color = palette.divider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            enabled = !isTesting,
                            onClick = {
                                store.saveConnection(baseUrl, bearerToken).onSuccess { saved ->
                                    baseUrl = saved.baseUrl
                                    bearerToken = saved.bearerToken
                                    onSaved()
                                    runHealthCheck(saved.baseUrl, saved.bearerToken)
                                }.onFailure { err ->
                                    statusIsError = true
                                    statusText = err.message ?: "Invalid connection settings."
                                }
                            }
                        ) {
                            Text("Save & Test", color = palette.accent, fontWeight = FontWeight.Bold)
                        }
                        TextButton(
                            enabled = !isTesting && (baseUrl.isNotBlank() || bearerToken.isNotBlank()),
                            onClick = {
                                store.clearConnection()
                                baseUrl = ""
                                bearerToken = ""
                                health = null
                                statusIsError = false
                                statusText = "VM connection cleared from this phone."
                                onSaved()
                            }
                        ) {
                            Text("Clear", color = palette.danger)
                        }
                    }
                    statusText?.let { msg ->
                        Text(
                            text = msg,
                            color = if (statusIsError) palette.danger else palette.success,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                    health?.let { h ->
                        Text(
                            text = "VM Storage: ${TtsCacheSnapshotBuilder.formatBytes(h.storage.usedBytes)} used / " +
                                "${TtsCacheSnapshotBuilder.formatBytes(h.storage.quotaBytes)} quota · " +
                                "${TtsCacheSnapshotBuilder.formatBytes(h.storage.freeBytes)} free",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    HorizontalDivider(color = palette.dividerStrong)
                }

                item(key = "phone_download_section") {
                    VmSectionHeader("PHONE DOWNLOAD CONTROLS")
                    VmTtsDownloadMode.entries.forEach { mode ->
                        val selected = downloadMode == mode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    downloadMode = mode
                                    store.saveDownloadOptions(mode, chargingOnly, defaultPin, autoPoll)
                                    onSaved()
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = mode.label,
                                color = if (selected) palette.accent else palette.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            )
                            Text(
                                text = if (selected) "Selected" else "",
                                color = palette.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        HorizontalDivider(color = palette.divider)
                    }
                    VmSwitchRow(
                        title = "Charging only for downloads",
                        subtitle = "Wait until phone is plugged in before downloading ready VM audio",
                        checked = chargingOnly,
                        onCheckedChange = {
                            chargingOnly = it
                            store.saveDownloadOptions(downloadMode, it, defaultPin, autoPoll)
                            onSaved()
                        }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    VmSwitchRow(
                        title = "Pin imported audio by default",
                        subtitle = "Protect downloaded VM audio from unpinned 100 MiB cache eviction",
                        checked = defaultPin,
                        onCheckedChange = {
                            defaultPin = it
                            store.saveDownloadOptions(downloadMode, chargingOnly, it, autoPoll)
                            onSaved()
                        }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    VmSwitchRow(
                        title = "Auto-refresh queue while open",
                        subtitle = "Poll VM progress gently only while TTS Audio Cache is open (never wakes Modal GPU)",
                        checked = autoPoll,
                        onCheckedChange = {
                            autoPoll = it
                            store.saveDownloadOptions(downloadMode, chargingOnly, defaultPin, it)
                            onSaved()
                        }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                }

                item(key = "vm_manual_controls_section") {
                    VmSectionHeader("MANUAL VM WORKER LIMITS & RETENTION")
                    VmStepperRow("VM Storage Quota", "$quotaGiB GiB", quotaGiB, 1, 500, step = 5) { quotaGiB = it }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    VmStepperRow("Keep Undownloaded Audio", "$readyDays days", readyDays, 1, 365, step = 1) { readyDays = it }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    VmStepperRow("Keep Downloaded Audio", "$downloadedDays days", downloadedDays, 1, 365, step = 1) { downloadedDays = it }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    VmStepperRow("Fish API Concurrency", "$fishConcurrency workers", fishConcurrency, 1, 4, step = 1) { fishConcurrency = it }
                    HorizontalDivider(color = palette.divider)
                    VmStepperRow("Modal Concurrency", "$modalConcurrency worker${if (modalConcurrency == 1) "" else "s"}", modalConcurrency, 1, 4, step = 1) { modalConcurrency = it }
                    HorizontalDivider(color = palette.divider)
                    VmStepperRow("Modal Max Windows / Job", "$modalMaxPerJob", modalMaxPerJob, 1, 1000, step = 10) { modalMaxPerJob = it }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    VmStepperRow("Modal Max Windows / Day", "$modalMaxPerDay", modalMaxPerDay, 1, 5000, step = 25) { modalMaxPerDay = it }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    VmSwitchRow(
                        title = "Delete chapter text on completion",
                        subtitle = "Wipes queued text from VM immediately once a job completes, cancels, or fails",
                        checked = deleteTextOnTerminal,
                        onCheckedChange = { deleteTextOnTerminal = it }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    VmSwitchRow(
                        title = "Pause running jobs on VM restart",
                        subtitle = "Prevents automatic spend after a VM reboot until you manually tap Resume",
                        checked = pauseOnRestart,
                        onCheckedChange = { pauseOnRestart = it }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TextButton(
                            enabled = !isTesting && baseUrl.isNotBlank() && bearerToken.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    isTesting = true
                                    val quotaBytes = quotaGiB.toLong() * GIB_BYTES
                                    val nextCfg = VmTtsWorkerRuntimeConfig(
                                        globalQuotaBytes = quotaBytes,
                                        fishQuotaBytes = quotaBytes,
                                        modalQuotaBytes = quotaBytes,
                                        readyRetentionDays = readyDays,
                                        downloadedRetentionDays = downloadedDays,
                                        deleteTextOnTerminal = deleteTextOnTerminal,
                                        fishConcurrency = fishConcurrency,
                                        modalConcurrency = modalConcurrency,
                                        modalMaxWindowsPerJob = modalMaxPerJob,
                                        modalMaxWindowsPerDay = modalMaxPerDay,
                                        pauseOnRestart = pauseOnRestart
                                    )
                                    runCatching { client.patchConfig(baseUrl, bearerToken, nextCfg) }
                                        .onSuccess { applied ->
                                            applyRemoteConfig(applied)
                                            statusIsError = false
                                            statusText = "Saved manual controls to VM worker."
                                            Toast.makeText(context, "VM worker settings updated", Toast.LENGTH_SHORT).show()
                                        }
                                        .onFailure { err ->
                                            statusIsError = true
                                            statusText = err.message ?: "Could not update VM worker settings."
                                        }
                                    isTesting = false
                                }
                            }
                        ) {
                            Text("Save to VM", color = palette.accent, fontWeight = FontWeight.Bold)
                        }
                        TextButton(
                            enabled = !isTesting && baseUrl.isNotBlank() && bearerToken.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    isTesting = true
                                    runCatching { client.runCleanup(baseUrl, bearerToken) }
                                        .onSuccess { res ->
                                            statusIsError = false
                                            statusText = "VM cleanup removed ${res.deletedObjects} expired item(s) (${TtsCacheSnapshotBuilder.formatBytes(res.freedBytes)} freed)."
                                        }
                                        .onFailure { err ->
                                            statusIsError = true
                                            statusText = err.message ?: "VM cleanup failed."
                                        }
                                    isTesting = false
                                }
                            }
                        ) {
                            Text("Run VM Cleanup", color = palette.textPrimary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VmSectionHeader(text: String) {
    val palette = rememberTtsMenuPalette()
    Text(
        text = text,
        color = palette.accent,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun VmBorderlessInputRow(
    label: String,
    value: String,
    placeholder: String,
    isSecret: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onValueChange: (String) -> Unit
) {
    val palette = rememberTtsMenuPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, color = palette.textSecondary, fontSize = 11.5.sp)
            Spacer(modifier = Modifier.height(4.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = if (isSecret) PasswordVisualTransformation() else VisualTransformation.None,
                textStyle = TextStyle(color = palette.textPrimary, fontSize = 14.sp),
                cursorBrush = SolidColor(palette.accent),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(placeholder, color = palette.textMuted, fontSize = 14.sp)
                    }
                    inner()
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        trailing?.invoke()
    }
}

@Composable
internal fun VmSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = rememberTtsMenuPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = palette.textSecondary, fontSize = 11.5.sp, lineHeight = 16.sp)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = palette.textSecondary,
                uncheckedTrackColor = palette.dividerStrong
            )
        )
    }
}

@Composable
private fun VmStepperRow(
    title: String,
    valueLabel: String,
    value: Int,
    minValue: Int,
    maxValue: Int,
    step: Int,
    onChange: (Int) -> Unit
) {
    val palette = rememberTtsMenuPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = palette.textPrimary, fontSize = 14.sp)
            Text(valueLabel, color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                enabled = value > minValue,
                onClick = { onChange((value - step).coerceAtLeast(minValue)) }
            ) {
                Text("-", color = if (value > minValue) palette.textPrimary else palette.textMuted, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(
                enabled = value < maxValue,
                onClick = { onChange((value + step).coerceAtMost(maxValue)) }
            ) {
                Text("+", color = if (value < maxValue) palette.accent else palette.textMuted, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
