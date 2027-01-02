package com.omnitrack.app.ui.screens.reader

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.omnitrack.app.data.reader.tts.FishApiProtocol
import com.omnitrack.app.data.reader.tts.FishPregenBatteryHelper
import com.omnitrack.app.data.reader.tts.PcmAudioPipeline
import com.omnitrack.app.data.reader.tts.TtsCacheManager
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshotBuilder
import com.omnitrack.app.data.reader.tts.VmTtsApiException
import com.omnitrack.app.data.reader.tts.VmTtsBatchSummary
import com.omnitrack.app.data.reader.tts.VmTtsBookJobSummary
import com.omnitrack.app.data.reader.tts.VmTtsClient
import com.omnitrack.app.data.reader.tts.VmTtsConfigStore
import com.omnitrack.app.data.reader.tts.VmTtsDownloadMode
import com.omnitrack.app.data.reader.tts.VmTtsEngine
import com.omnitrack.app.data.reader.tts.VmTtsLocalConfig
import com.omnitrack.app.data.reader.tts.VmTtsPhoneImporter
import com.omnitrack.app.data.reader.tts.VmTtsStorageSnapshot
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Theme-aware borderless Remote VM Worker queue & storage section embedded inside
 * [ReaderTtsCacheManagerDialog].
 *
 * Fixes:
 * - Zero main-thread Keystore decryption or Battery/Connectivity checks (IO-only).
 * - Responsive two-row header so "Settings" never wraps vertically on narrow phones.
 * - Direct stateless tap navigation to VM settings (clears focus so row never gets stuck selected).
 * - Lifecycle ON_RESUME automatic reconnect + gentle backoff polling (never stops permanently on 1 drop).
 * - Auto-imports DOWNLOAD_READY / completed chunks including multi-window Modal jobs.
 * - Always exposes Resume for PAUSED, PAUSING, and WAITING_* jobs.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VmTtsQueueSection(
    refreshTrigger: Int = 0,
    onJobImportedRefreshCache: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val palette = rememberTtsMenuPalette()
    val scope = rememberCoroutineScope()
    val store = remember(context) { VmTtsConfigStore(context) }
    val client = remember { VmTtsClient() }
    val importer = remember(context) {
        VmTtsPhoneImporter(
            cacheManager = TtsCacheManager.getInstance(context),
            tempDir = File(context.cacheDir, "vm_tts_dl"),
            decodeFishDurationMs = { bytes, format, fallbackMs ->
                val decoded = PcmAudioPipeline.decodeAudioToPcm(bytes, format)
                if (decoded != null) {
                    FishApiProtocol.computePcmDurationMs(decoded.samples.size, decoded.sampleRate, decoded.channelCount)
                        .coerceAtLeast(250L)
                } else {
                    fallbackMs.coerceAtLeast(500L)
                }
            }
        )
    }

    var localCfg by remember { mutableStateOf(TtsCacheUiSessionCache.lastVmConfig ?: VmTtsLocalConfig()) }
    var cfgLoaded by remember { mutableStateOf(TtsCacheUiSessionCache.lastVmConfig != null) }
    var batches by remember { mutableStateOf(TtsCacheUiSessionCache.lastVmBatches ?: emptyList()) }
    var vmStorage by remember { mutableStateOf(TtsCacheUiSessionCache.lastVmStorage) }
    var isRefreshing by remember { mutableStateOf(false) }
    var activeDownloadJobId by remember { mutableStateOf<String?>(null) }
    var downloadProgressLabel by remember { mutableStateOf<String?>(null) }
    var errorBanner by remember { mutableStateOf<String?>(null) }
    var errorIsTransientReconnect by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showMultiBookDialog by remember { mutableStateOf(false) }
    var pendingDeleteVmJob by remember { mutableStateOf<VmTtsBookJobSummary?>(null) }

    var triggerRefreshRef: (() -> Unit)? = null

    fun openVmSettings() {
        focusManager.clearFocus(force = true)
        showSettingsDialog = true
    }

    fun triggerJobImport(job: VmTtsBookJobSummary, silentToast: Boolean = false) {
        if (activeDownloadJobId != null) return
        scope.launch {
            val cfg = store.loadAsync()
            if (!cfg.isConfigured) return@launch
            activeDownloadJobId = job.jobId
            downloadProgressLabel = "Downloading ready audio…"
            runCatching {
                importer.downloadAndImportJob(
                    client = client,
                    baseUrl = cfg.baseUrl,
                    token = cfg.bearerToken,
                    jobId = job.jobId,
                    onItemProgress = { done, total ->
                        downloadProgressLabel = "Importing $done/$total…"
                    }
                )
            }.onSuccess { outcome ->
                if (!silentToast || outcome.importedCount > 0 || outcome.errorMessage != null) {
                    val msg = when {
                        outcome.errorMessage != null && outcome.importedCount == 0 -> outcome.errorMessage
                        outcome.importedCount > 0 -> "Imported ${outcome.importedCount} audio file(s) (${TtsCacheSnapshotBuilder.formatBytes(outcome.bytesImported)})"
                        else -> "All ${outcome.alreadyCachedCount} file(s) already cached on phone"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
                if (outcome.importedCount > 0) {
                    onJobImportedRefreshCache()
                }
                activeDownloadJobId = null
                downloadProgressLabel = null
                triggerRefreshRef?.invoke()
            }.onFailure { err ->
                if (!silentToast) {
                    Toast.makeText(context, err.message ?: "Download failed", Toast.LENGTH_SHORT).show()
                }
                activeDownloadJobId = null
                downloadProgressLabel = null
            }
        }
    }

    fun refreshVmState() {
        if (isRefreshing) return
        scope.launch {
            isRefreshing = true
            try {
                val cfg = store.loadAsync()
                localCfg = cfg
                TtsCacheUiSessionCache.lastVmConfig = cfg
                cfgLoaded = true
                if (!cfg.isConfigured) {
                    batches = emptyList()
                    vmStorage = null
                    TtsCacheUiSessionCache.lastVmBatches = emptyList()
                    TtsCacheUiSessionCache.lastVmStorage = null
                    errorBanner = null
                    errorIsTransientReconnect = false
                    return@launch
                }
                runCatching { client.listBatches(cfg.baseUrl, cfg.bearerToken) }
                    .onSuccess { res ->
                        batches = res.batches
                        vmStorage = res.storage
                        TtsCacheUiSessionCache.lastVmBatches = res.batches
                        TtsCacheUiSessionCache.lastVmStorage = res.storage
                        errorBanner = null
                        errorIsTransientReconnect = false
                        // Honor automatic phone download policy on Dispatchers.IO (zero StrictMode!)
                        if (cfg.downloadMode != VmTtsDownloadMode.MANUAL_ONLY && activeDownloadJobId == null) {
                            val dev = withContext(Dispatchers.IO) {
                                FishPregenBatteryHelper.captureDeviceState(context)
                            }
                            val netOk = when (cfg.downloadMode) {
                                VmTtsDownloadMode.AUTO_WIFI -> dev.isOnline && dev.isUnmetered
                                VmTtsDownloadMode.AUTO_ALWAYS -> dev.isOnline
                                VmTtsDownloadMode.MANUAL_ONLY -> false
                            }
                            val chargeOk = !cfg.chargingOnlyDownload || dev.isCharging
                            if (netOk && chargeOk) {
                                val readyJob = res.batches.asSequence()
                                    .flatMap { it.jobs.asSequence() }
                                    .firstOrNull {
                                        (it.status == "DOWNLOAD_READY" || it.downloadState == "READY") &&
                                            it.completedChunks > it.importedChunks
                                    }
                                if (readyJob != null) {
                                    triggerJobImport(readyJob, silentToast = true)
                                }
                            }
                        }
                    }
                    .onFailure { err ->
                        val apiErr = err as? VmTtsApiException
                        val isAuthOrConfig = apiErr?.httpStatus == 401 || apiErr?.httpStatus == 403 || apiErr?.code == "VALIDATION_FAILED"
                        errorIsTransientReconnect = !isAuthOrConfig
                        errorBanner = if (isAuthOrConfig) {
                            apiErr?.userMessage ?: "VM authentication failed — check your token in Settings."
                        } else if (batches.isNotEmpty()) {
                            "Phone reconnecting to VM — active jobs keep running on the server."
                        } else {
                            apiErr?.userMessage ?: "Could not reach VM worker right now. Tap Refresh to retry."
                        }
                    }
            } finally {
                isRefreshing = false
            }
        }
    }
    triggerRefreshRef = ::refreshVmState

    // Reconnect automatically whenever returning from another app or screen unlock (fixes BUG-09 & BUG-16)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                focusManager.clearFocus(force = true)
                refreshVmState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Sync whenever the parent TTS Audio Cache top-right Refresh button is tapped (single unified Refresh!)
    LaunchedEffect(refreshTrigger) {
        if (refreshTrigger > 0) refreshVmState()
    }

    // Gentle foreground polling while TTS Audio Cache is open — recovers automatically after transient drops
    LaunchedEffect(cfgLoaded, localCfg.isConfigured, localCfg.autoPollWhileOpen) {
        if (!cfgLoaded) {
            refreshVmState()
        }
        while (localCfg.isConfigured && localCfg.autoPollWhileOpen) {
            val pollDelayMs = if (errorIsTransientReconnect) 12_000L else 6_000L
            delay(pollDelayMs)
            val hasWorkOrPendingImport = batches.any { batch ->
                batch.status in setOf("QUEUED", "RUNNING", "PAUSING", "WAITING_PROVIDER", "DOWNLOAD_READY") ||
                    batch.jobs.any { it.completedChunks > it.importedChunks && it.downloadState == "READY" }
            }
            if ((hasWorkOrPendingImport || errorIsTransientReconnect) && !isRefreshing) {
                refreshVmState()
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Row 1: Tappable section header row — always opens VM settings cleanly on tap (fixes BUG-02 & BUG-03)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = ::openVmSettings)
                .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "REMOTE VM WORKER",
                    color = palette.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = when {
                    !localCfg.isConfigured -> "Tap to connect your self-hosted VM for Fish API & Modal"
                    vmStorage != null -> "VM Storage: ${TtsCacheSnapshotBuilder.formatBytes(vmStorage!!.usedBytes)} / ${TtsCacheSnapshotBuilder.formatBytes(vmStorage!!.quotaBytes)} (${TtsCacheSnapshotBuilder.formatBytes(vmStorage!!.freeBytes)} free)"
                    else -> "Tap to manage VM connection, storage, and worker limits"
                }
                Text(
                    text = subtitle,
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = "VM Settings",
                    tint = palette.accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (localCfg.isConfigured) "Settings" else "Set Up",
                    color = palette.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = palette.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Row 2: Dedicated non-cramped action bar (only when configured; top-right Refresh syncs both cache & VM)
        if (localCfg.isConfigured) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = {
                    focusManager.clearFocus(force = true)
                    showMultiBookDialog = true
                }) {
                    Icon(
                        imageVector = Icons.Filled.LibraryAdd,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Queue Books",
                        color = palette.accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                if (isRefreshing) {
                    Text(
                        text = "Syncing VM…",
                        color = palette.textMuted,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            }

            errorBanner?.let { err ->
                Text(
                    text = err,
                    color = if (errorIsTransientReconnect) palette.accent else palette.danger,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            if (batches.isEmpty() && errorBanner == null && !isRefreshing) {
                Text(
                    text = "No VM jobs yet. Tap Queue Books above or choose Remote VM Worker in Pre-generate.",
                    color = palette.textMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
            batches.forEach { batch ->
                HorizontalDivider(color = palette.divider)
                if (batch.totalBooks > 1) {
                    val engLabel = TtsEngineDisplayNames.engineLabel(batch.engine)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Batch (${batch.totalBooks} books) · $engLabel · ${batch.status}",
                                color = palette.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${batch.completedChunks}/${batch.totalChunks} ready · ${batch.cachedChunks} cached",
                                color = palette.textSecondary,
                                fontSize = 11.5.sp
                            )
                        }
                        Row {
                            if (batch.status in setOf("QUEUED", "RUNNING")) {
                                TextButton(onClick = {
                                    scope.launch {
                                        runCatching { client.controlBatch(localCfg.baseUrl, localCfg.bearerToken, batch.batchId, "pause") }
                                        refreshVmState()
                                    }
                                }) { Text("Pause All", color = palette.textPrimary, fontSize = 12.sp, maxLines = 1, softWrap = false) }
                            } else if (batch.status in setOf("PAUSED", "PAUSING")) {
                                TextButton(onClick = {
                                    scope.launch {
                                        runCatching { client.controlBatch(localCfg.baseUrl, localCfg.bearerToken, batch.batchId, "resume") }
                                        refreshVmState()
                                    }
                                }) { Text("Resume All", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
                            }
                        }
                    }
                }
                batch.jobs.forEach { job ->
                    VmBookJobRow(
                        palette = palette,
                        job = job,
                        isDownloadingThis = activeDownloadJobId == job.jobId,
                        downloadLabel = if (activeDownloadJobId == job.jobId) downloadProgressLabel else null,
                        onAction = { action ->
                            scope.launch {
                                runCatching { client.controlJob(localCfg.baseUrl, localCfg.bearerToken, job.jobId, action) }
                                    .onFailure { Toast.makeText(context, it.message ?: "Action failed", Toast.LENGTH_SHORT).show() }
                                refreshVmState()
                            }
                        },
                        onPriority = { dir ->
                            scope.launch {
                                runCatching { client.changeJobPriority(localCfg.baseUrl, localCfg.bearerToken, job.jobId, dir) }
                                    .onSuccess { Toast.makeText(context, "Moved \"${job.bookTitle}\" higher in VM queue", Toast.LENGTH_SHORT).show() }
                                    .onFailure { Toast.makeText(context, it.message ?: "Priority update failed", Toast.LENGTH_SHORT).show() }
                                refreshVmState()
                            }
                        },
                        onDownload = { triggerJobImport(job, silentToast = false) },
                        onRequestDeleteVmCopy = { pendingDeleteVmJob = job }
                    )
                    HorizontalDivider(color = palette.divider)
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(color = palette.dividerStrong)
    }

    if (showSettingsDialog) {
        VmTtsSettingsDialog(
            onDismiss = {
                focusManager.clearFocus(force = true)
                showSettingsDialog = false
            },
            onSaved = {
                focusManager.clearFocus(force = true)
                refreshVmState()
            }
        )
    }

    if (showMultiBookDialog) {
        VmTtsMultiBookEnqueueDialog(
            onDismiss = {
                focusManager.clearFocus(force = true)
                showMultiBookDialog = false
            },
            onSubmitted = {
                focusManager.clearFocus(force = true)
                showMultiBookDialog = false
                refreshVmState()
            }
        )
    }

    pendingDeleteVmJob?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteVmJob = null },
            containerColor = palette.surface,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Delete VM Audio Copy?") },
            text = {
                val warn = if (target.importedChunks < target.completedChunks) {
                    "Some generated audio for \"${target.bookTitle}\" has not been downloaded to this phone yet. Deleting the VM copy will require regenerating it if needed."
                } else {
                    "Deletes only the VM copy for \"${target.bookTitle}\" (${TtsCacheSnapshotBuilder.formatBytes(target.vmAudioBytes)}). Audio already imported to this phone stays untouched."
                }
                Text(warn, fontSize = 13.sp, lineHeight = 18.sp)
            },
            confirmButton = {
                TextButton(onClick = {
                    val jobId = target.jobId
                    pendingDeleteVmJob = null
                    scope.launch {
                        runCatching { client.deleteJobVmAudio(localCfg.baseUrl, localCfg.bearerToken, jobId) }
                            .onSuccess { res ->
                                Toast.makeText(
                                    context,
                                    "Deleted ${res.deletedObjects} VM file(s) (${TtsCacheSnapshotBuilder.formatBytes(res.freedBytes)})",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            .onFailure { Toast.makeText(context, it.message ?: "Delete failed", Toast.LENGTH_SHORT).show() }
                        refreshVmState()
                    }
                }) { Text("Delete VM Copy", color = palette.danger, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteVmJob = null }) { Text("Cancel", color = palette.textSecondary) }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VmBookJobRow(
    palette: TtsMenuPalette,
    job: VmTtsBookJobSummary,
    isDownloadingThis: Boolean,
    downloadLabel: String?,
    onAction: (String) -> Unit,
    onPriority: (String) -> Unit,
    onDownload: () -> Unit,
    onRequestDeleteVmCopy: () -> Unit
) {
    val engLabel = TtsEngineDisplayNames.engineLabel(job.engine)
    val activeWorkersPart = if (job.runningChunks > 0) " · ${job.runningChunks} active" else ""
    val chapterLine = job.currentChapterTitle.takeIf { it.isNotBlank() && it != job.scopeLabel }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(
            text = job.bookTitle,
            color = palette.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "$engLabel · ${job.voiceDisplay}",
            color = palette.textSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (job.scopeLabel.isNotBlank()) {
            Text(
                text = job.scopeLabel,
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (chapterLine != null) {
            Text(
                text = "Current: $chapterLine",
                color = palette.textMuted,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = "${job.status}$activeWorkersPart · ${job.completedChapters}/${job.totalChapters} ch. · ${job.completedChunks}/${job.totalChunks} units" +
                if (job.vmAudioBytes > 0L) " · VM ${TtsCacheSnapshotBuilder.formatBytes(job.vmAudioBytes)}" else "",
            color = if (job.status == "FAILED") palette.danger else palette.accent,
            fontSize = 12.sp
        )
        if (!job.errorMessage.isNullOrBlank()) {
            Text(
                text = job.errorMessage,
                color = if (job.status in setOf("PAUSED", "PAUSING")) palette.textSecondary else palette.danger,
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )
        }
        downloadLabel?.let {
            Text(text = it, color = palette.success, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (job.status in setOf("QUEUED", "RUNNING")) {
                TextButton(onClick = { onAction("pause") }) {
                    Text("Pause", color = palette.textPrimary, fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }
            // Always show Resume in PAUSED, PAUSING, and WAITING_* states (fixes BUG-04!)
            if (job.status in setOf("PAUSED", "PAUSING", "WAITING_PROVIDER", "WAITING_STORAGE", "WAITING_NETWORK")) {
                TextButton(onClick = { onAction("resume") }) {
                    Text("Resume", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
            if (job.status == "FAILED") {
                TextButton(onClick = { onAction("retry") }) {
                    Text("Retry", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
            if (job.status !in setOf("COMPLETED", "CANCELLED", "FAILED")) {
                TextButton(onClick = { onAction("cancel") }) {
                    Text("Cancel", color = palette.danger, fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }
            if (job.status == "QUEUED") {
                TextButton(onClick = { onPriority("UP") }) {
                    Text("Run Next", color = palette.textSecondary, fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }
            if ((job.status == "DOWNLOAD_READY" || job.downloadState == "READY" || job.completedChunks > job.importedChunks) && !isDownloadingThis) {
                TextButton(onClick = onDownload) {
                    Text("Download Now", color = palette.success, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
            if (job.vmAudioBytes > 0L && !isDownloadingThis) {
                TextButton(onClick = onRequestDeleteVmCopy) {
                    Text("Delete VM Copy", color = palette.textMuted, fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
