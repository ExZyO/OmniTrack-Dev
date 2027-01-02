package com.omnitrack.app.ui.screens.reader

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.reader.tts.FishApiProtocol
import com.omnitrack.app.data.reader.tts.FishPregenBatteryHelper
import com.omnitrack.app.data.reader.tts.PcmAudioPipeline
import com.omnitrack.app.data.reader.tts.TtsCacheManager
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshotBuilder
import com.omnitrack.app.data.reader.tts.VmTtsBatchSummary
import com.omnitrack.app.data.reader.tts.VmTtsBookJobSummary
import com.omnitrack.app.data.reader.tts.VmTtsClient
import com.omnitrack.app.data.reader.tts.VmTtsConfigStore
import com.omnitrack.app.data.reader.tts.VmTtsDownloadMode
import com.omnitrack.app.data.reader.tts.VmTtsEngine
import com.omnitrack.app.data.reader.tts.VmTtsPhoneImporter
import com.omnitrack.app.data.reader.tts.VmTtsStorageSnapshot
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pure AMOLED borderless VM Background Worker queue & storage section embedded inside
 * [ReaderTtsCacheManagerDialog]. Displays VM storage separately from phone storage, lists
 * parent batches & child book jobs, and offers Pause/Resume/Cancel/Retry/Priority/Download/
 * Delete-VM-Copy controls plus Multi-Book Queueing and VM Settings.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VmTtsQueueSection(
    onJobImportedRefreshCache: () -> Unit
) {
    val context = LocalContext.current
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

    var localCfg by remember { mutableStateOf(store.load()) }
    var batches by remember { mutableStateOf<List<VmTtsBatchSummary>>(emptyList()) }
    var vmStorage by remember { mutableStateOf<VmTtsStorageSnapshot?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }
    var activeDownloadJobId by remember { mutableStateOf<String?>(null) }
    var downloadProgressLabel by remember { mutableStateOf<String?>(null) }
    var errorBanner by remember { mutableStateOf<String?>(null) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showMultiBookDialog by remember { mutableStateOf(false) }
    var pendingDeleteVmJob by remember { mutableStateOf<VmTtsBookJobSummary?>(null) }

    var triggerRefreshRef: (() -> Unit)? = null

    fun triggerJobImport(job: VmTtsBookJobSummary) {
        val cfg = store.load()
        if (!cfg.isConfigured || activeDownloadJobId != null) return
        scope.launch {
            activeDownloadJobId = job.jobId
            downloadProgressLabel = "Starting download\u2026"
            runCatching {
                importer.downloadAndImportJob(
                    client = client,
                    baseUrl = cfg.baseUrl,
                    token = cfg.bearerToken,
                    jobId = job.jobId,
                    onItemProgress = { done, total ->
                        downloadProgressLabel = "Importing $done/$total\u2026"
                    }
                )
            }.onSuccess { outcome ->
                val msg = when {
                    outcome.errorMessage != null && outcome.importedCount == 0 -> outcome.errorMessage
                    outcome.importedCount > 0 -> "Imported ${outcome.importedCount} audio file(s) (${TtsCacheSnapshotBuilder.formatBytes(outcome.bytesImported)})"
                    else -> "All ${outcome.alreadyCachedCount} file(s) already cached on phone"
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                onJobImportedRefreshCache()
                triggerRefreshRef?.invoke()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "Download failed", Toast.LENGTH_LONG).show()
            }
            activeDownloadJobId = null
            downloadProgressLabel = null
        }
    }

    fun refreshVmState() {
        val cfg = store.load()
        localCfg = cfg
        if (!cfg.isConfigured) {
            batches = emptyList()
            vmStorage = null
            errorBanner = null
            return
        }
        scope.launch {
            isRefreshing = true
            runCatching { client.listBatches(cfg.baseUrl, cfg.bearerToken) }
                .onSuccess { res ->
                    batches = res.batches
                    vmStorage = res.storage
                    errorBanner = null
                    // Honor automatic phone download policy (Wi-Fi only / always / charging-only)
                    if (cfg.downloadMode != VmTtsDownloadMode.MANUAL_ONLY && activeDownloadJobId == null) {
                        val dev = FishPregenBatteryHelper.captureDeviceState(context)
                        val netOk = when (cfg.downloadMode) {
                            VmTtsDownloadMode.AUTO_WIFI -> dev.isOnline && dev.isUnmetered
                            VmTtsDownloadMode.AUTO_ALWAYS -> dev.isOnline
                            VmTtsDownloadMode.MANUAL_ONLY -> false
                        }
                        val chargeOk = !cfg.chargingOnlyDownload || dev.isCharging
                        if (netOk && chargeOk) {
                            val readyJob = res.batches.asSequence()
                                .flatMap { it.jobs.asSequence() }
                                .firstOrNull { it.downloadState == "READY" && it.completedChunks > it.importedChunks }
                            if (readyJob != null) {
                                triggerJobImport(readyJob)
                            }
                        }
                    }
                }
                .onFailure { err ->
                    errorBanner = err.message ?: "Could not reach VM worker."
                }
            isRefreshing = false
        }
    }
    triggerRefreshRef = ::refreshVmState

    // Gentle foreground polling only while TTS Audio Cache is open and active jobs exist.
    LaunchedEffect(localCfg.isConfigured, localCfg.autoPollWhileOpen) {
        refreshVmState()
        while (localCfg.isConfigured && localCfg.autoPollWhileOpen) {
            delay(8_000L)
            if (errorBanner != null) break
            val hasActive = batches.any { it.status in setOf("QUEUED", "RUNNING", "PAUSING", "WAITING_PROVIDER") }
            if (hasActive && !isRefreshing) {
                refreshVmState()
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "VM BACKGROUND WORKER",
                color = AccentGold,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (localCfg.isConfigured) {
                    TextButton(onClick = { showMultiBookDialog = true }) {
                        Text("Queue Books", color = AccentGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    TextButton(enabled = !isRefreshing, onClick = { refreshVmState() }) {
                        Text(if (isRefreshing) "Syncing\u2026" else "Refresh", color = Color.White, fontSize = 12.sp)
                    }
                }
                TextButton(onClick = { showSettingsDialog = true }) {
                    Text(
                        text = if (localCfg.isConfigured) "Settings" else "Set Up VM",
                        color = if (localCfg.isConfigured) Color.White.copy(alpha = 0.8f) else AccentGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (!localCfg.isConfigured) {
            Text(
                text = "Optional: connect your self-hosted Oracle VM worker to generate Fish Audio & Modal Fish books while your phone is closed or offline.",
                color = Color.White.copy(alpha = 0.56f),
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        } else {
            vmStorage?.let { st ->
                Text(
                    text = "VM Storage: ${TtsCacheSnapshotBuilder.formatBytes(st.usedBytes)} / ${TtsCacheSnapshotBuilder.formatBytes(st.quotaBytes)} " +
                        "(${TtsCacheSnapshotBuilder.formatBytes(st.freeBytes)} free)",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
            errorBanner?.let { err ->
                Text(
                    text = err,
                    color = Color(0xFFF87171),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            if (batches.isEmpty() && errorBanner == null && !isRefreshing) {
                Text(
                    text = "No VM jobs yet. Tap Queue Books above or choose VM Worker in Read Aloud Pre-generate.",
                    color = Color.White.copy(alpha = 0.56f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
            batches.forEach { batch ->
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                if (batch.totalBooks > 1) {
                    val engLabel = VmTtsEngine.fromWire(batch.engine)?.label ?: batch.engine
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
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${batch.completedChunks}/${batch.totalChunks} ready · ${batch.cachedChunks} cached",
                                color = Color.White.copy(alpha = 0.6f),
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
                                }) { Text("Pause All", color = Color.White, fontSize = 12.sp) }
                            } else if (batch.status == "PAUSED") {
                                TextButton(onClick = {
                                    scope.launch {
                                        runCatching { client.controlBatch(localCfg.baseUrl, localCfg.bearerToken, batch.batchId, "resume") }
                                        refreshVmState()
                                    }
                                }) { Text("Resume All", color = AccentGold, fontSize = 12.sp) }
                            }
                        }
                    }
                }
                batch.jobs.forEach { job ->
                    VmBookJobRow(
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
                                refreshVmState()
                            }
                        },
                        onDownload = { triggerJobImport(job) },
                        onRequestDeleteVmCopy = { pendingDeleteVmJob = job }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
    }

    if (showSettingsDialog) {
        VmTtsSettingsDialog(
            onDismiss = { showSettingsDialog = false },
            onSaved = { refreshVmState() }
        )
    }

    if (showMultiBookDialog) {
        VmTtsMultiBookEnqueueDialog(
            onDismiss = { showMultiBookDialog = false },
            onSubmitted = {
                showMultiBookDialog = false
                refreshVmState()
            }
        )
    }

    pendingDeleteVmJob?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteVmJob = null },
            containerColor = AmoledBlack,
            titleContentColor = Color.White,
            textContentColor = Color.White.copy(alpha = 0.8f),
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
                }) { Text("Delete VM Copy", color = Color(0xFFF87171), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteVmJob = null }) { Text("Cancel", color = Color.White.copy(alpha = 0.7f)) }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VmBookJobRow(
    job: VmTtsBookJobSummary,
    isDownloadingThis: Boolean,
    downloadLabel: String?,
    onAction: (String) -> Unit,
    onPriority: (String) -> Unit,
    onDownload: () -> Unit,
    onRequestDeleteVmCopy: () -> Unit
) {
    val engLabel = VmTtsEngine.fromWire(job.engine)?.label ?: job.engine
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(
            text = job.bookTitle,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "$engLabel · ${job.voiceDisplay} · ${job.scopeLabel}",
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${job.status} · ${job.completedChapters}/${job.totalChapters} ch. · ${job.completedChunks}/${job.totalChunks} units" +
                if (job.vmAudioBytes > 0L) " · VM ${TtsCacheSnapshotBuilder.formatBytes(job.vmAudioBytes)}" else "",
            color = if (job.status == "FAILED") Color(0xFFF87171) else AccentGold,
            fontSize = 12.sp
        )
        if (!job.errorMessage.isNullOrBlank()) {
            Text(
                text = job.errorMessage,
                color = Color(0xFFF87171),
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )
        }
        downloadLabel?.let {
            Text(text = it, color = Color(0xFF81C784), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (job.status in setOf("QUEUED", "RUNNING")) {
                TextButton(onClick = { onAction("pause") }) { Text("Pause", color = Color.White, fontSize = 12.sp) }
            }
            if (job.status in setOf("PAUSED", "WAITING_PROVIDER", "WAITING_STORAGE", "WAITING_NETWORK")) {
                TextButton(onClick = { onAction("resume") }) { Text("Resume", color = AccentGold, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
            }
            if (job.status == "FAILED") {
                TextButton(onClick = { onAction("retry") }) { Text("Retry", color = AccentGold, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
            }
            if (job.status !in setOf("COMPLETED", "CANCELLED", "FAILED")) {
                TextButton(onClick = { onAction("cancel") }) { Text("Cancel", color = Color(0xFFF87171), fontSize = 12.sp) }
            }
            if (job.status == "QUEUED") {
                TextButton(onClick = { onPriority("UP") }) { Text("Priority +", color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp) }
            }
            if ((job.downloadState == "READY" || job.completedChunks > job.importedChunks) && !isDownloadingThis) {
                TextButton(onClick = onDownload) {
                    Text("Download Now", color = Color(0xFF81C784), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (job.vmAudioBytes > 0L) {
                TextButton(onClick = onRequestDeleteVmCopy) {
                    Text("Delete VM Copy", color = Color(0xFFF87171), fontSize = 12.sp)
                }
            }
        }
    }
}
