package com.omnitrack.app.data.reader.tts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.omnitrack.app.util.AppLogger
import java.io.File
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal interface FishPregenServiceBridge {
    /** Starts/syncs the foreground service. Returns false if Android 12+ blocked background FGS start. */
    fun requestStartOrSync(): Boolean
    fun onOngoingProgressChanged(job: FishPregenJobRecord, queuedCount: Int)
    fun onJobCompleted(job: FishPregenJobRecord)
    fun onJobPausedOrFailed(job: FishPregenJobRecord, title: String, message: String, allowResumeAction: Boolean)
    fun clearJobNotification(jobId: String)
    fun setConstraintMonitoringActive(active: Boolean)
    fun onQueueIdle()
}

/**
 * Process-wide coordinator for background Fish Audio pre-generation.
 *
 * - Runs strictly one job at a time (FIFO) via PR1's shared [FishApiChunkFetcher] at [FishFetchPriority.PREGEN].
 * - [queueHalted] ensures manual pause or Android 15 FGS timeout stops the queue instead of
 *   advancing to the next `QUEUED` job and spending without a Foreground Service.
 * - Runner lifecycle is synchronized under [stateLock] to eliminate lost wakeups.
 * - All-cached jobs pin and complete 100% offline without requiring an API key.
 */
class FishPregenCoordinator internal constructor(
    private val queueStore: FishPregenQueueStore,
    private val cacheManager: TtsCacheManager,
    private val chunkFetcher: FishApiChunkFetcher,
    private val apiKeyProvider: () -> String,
    private val deviceStateProvider: () -> FishPregenDeviceState,
    private val notificationsEnabledProvider: () -> Boolean,
    private val serviceBridge: FishPregenServiceBridge,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val modalConfigProvider: () -> ModalTtsServerConfig = { ModalTtsServerConfig() },
    private val modalBatchSynthesizer: ModalPregenBatchSynthesizer = DefaultModalPregenBatchSynthesizer
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val stateLock = Any()

    private val _uiState = MutableStateFlow(FishPregenUiSnapshot())
    val uiState: StateFlow<FishPregenUiSnapshot> = _uiState.asStateFlow()

    private var runnerJob: Job? = null
    private var activeExecutionJob: Job? = null
    @Volatile
    private var activeJobId: String? = null
    @Volatile
    private var activeProvider: TtsCacheProvider = TtsCacheProvider.FISH_API
    private val queueHalted = AtomicBoolean(false)
    private val recoveryCompleted = AtomicBoolean(false)
    private val serviceTimeoutInProgress = AtomicBoolean(false)
    private val persistFailureNotified = AtomicBoolean(false)
    private val pauseRequested = AtomicBoolean(false)
    private val cancelRequested = AtomicBoolean(false)
    private val ignoreLowBatteryForActiveRun = AtomicBoolean(false)
    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()
    private val completedNotifiedJobIds = ConcurrentHashMap.newKeySet<String>()
    private val activeOwnerId = "fish_pregen"

    init {
        // Recovery is synchronous and happens exactly once, before the first snapshot is
        // published: no UI, service, or runner can ever observe (or resume/spend on) a
        // pre-restart QUEUED/RUNNING job. There is no async recovery race.
        queueStore.recoverAfterProcessRestart(clockMs())
        recoveryCompleted.set(true)
        refreshSnapshotFromStore()
    }

    /**
     * Idempotent and synchronous. Recovery already ran in `init` before the first snapshot,
     * so this never re-recovers (which would wrongly pause jobs queued since startup) and
     * never launches async work that could race enqueue/resume.
     */
    fun recoverOnAppStart() {
        if (recoveryCompleted.compareAndSet(false, true)) {
            queueStore.recoverAfterProcessRestart(clockMs())
        }
        refreshSnapshotFromStore()
    }

    fun refreshUiState() {
        refreshSnapshotFromStore()
    }

    fun updateDefaultOptions(options: FishPregenOptions) {
        queueStore.updateDefaultOptions(options)
        refreshSnapshotFromStore()
    }

    fun dismissBatteryTip() {
        queueStore.setBatteryTipDismissed(true)
        refreshSnapshotFromStore()
    }

    fun enqueueJob(
        plan: FishPregenPreparedPlan,
        options: FishPregenOptions,
        confirmedUncachedChunks: Int
    ): Result<FishPregenJobRecord> {
        if (plan.payloadChunks.isEmpty()) {
            return Result.failure(IllegalArgumentException("No readable text chunks found in selected chapters."))
        }
        if (plan.estimate.uncachedChunks > confirmedUncachedChunks) {
            return Result.failure(
                IllegalStateException(
                    "Selected scope (${plan.estimate.uncachedChunks} uncached chunks) exceeds confirmed limit ($confirmedUncachedChunks). Confirm again before generating."
                )
            )
        }
        val now = clockMs()
        val jobId = "fish_pg_${UUID.randomUUID().toString().take(12)}"
        val safeVoice = FishPregenEstimator.sanitizeVoiceDisplay(plan.voiceDisplay, plan.params.referenceId)
        val record = FishPregenJobRecord(
            jobId = jobId,
            bookId = plan.bookId,
            bookTitle = plan.bookTitle,
            epubUri = plan.epubUri,
            mediaId = plan.mediaId,
            scopeLabel = plan.scopeLabel,
            voiceDisplay = safeVoice,
            modelId = plan.params.model.id,
            modelLabel = plan.params.model.label,
            isFreeTier = plan.params.model.isFreeTier,
            settingsSummary = FishApiChunkFetcher.fishSettingsSummary(plan.params),
            paramsSnapshot = FishPregenParamsSnapshot.fromParams(plan.params),
            options = options,
            status = FishPregenJobStatus.QUEUED,
            totalChunks = plan.payloadChunks.size,
            completedChunks = plan.estimate.cachedChunks,
            skippedCachedChunks = plan.estimate.cachedChunks,
            confirmedUncachedChunks = confirmedUncachedChunks,
            confirmedUncachedChars = plan.estimate.uncachedChars,
            confirmedUncachedUtf8Bytes = plan.estimate.uncachedUtf8Bytes,
            confirmedEstimatedCostUsd = plan.estimate.estimatedCostUsd,
            currentChapterTitle = plan.chapters.firstOrNull()?.chapterTitle.orEmpty(),
            statusDetail = if (plan.estimate.allAlreadyCached) "Pinning cached audio…" else "Queued",
            createdAtMs = now,
            updatedAtMs = now,
            chapters = plan.chapters
        )
        val payload = FishPregenJobPayload(jobId = jobId, chunks = plan.payloadChunks)
        if (!queueStore.saveJobWithPayload(record, payload)) {
            return Result.failure(IllegalStateException("Could not persist pre-generation queue to device storage."))
        }
        queueStore.updateDefaultOptions(options)
        // Clear the halt before requesting the FGS so the service's onStartCommand observes
        // needsForegroundService=true; if the start is blocked we re-halt below and never
        // start the runner, so no chunk can spend without a foreground service.
        queueHalted.set(false)
        refreshSnapshotFromStore()
        if (serviceTimeoutInProgress.get() || !serviceBridge.requestStartOrSync()) {
            haltQueueForForegroundServiceUnavailable(record.jobId)
            val gated = queueStore.loadSnapshot().jobs.firstOrNull { it.jobId == record.jobId } ?: record
            return Result.success(gated)
        }
        persistFailureNotified.set(false)
        ensureRunnerStarted()
        return Result.success(record)
    }

    fun enqueueModalJob(
        plan: ModalPregenPreparedPlan,
        options: FishPregenOptions,
        confirmedUncachedWindows: Int
    ): Result<FishPregenJobRecord> {
        if (plan.payloadChunks.isEmpty()) {
            return Result.failure(IllegalArgumentException("No readable text batches found in selected chapters."))
        }
        if (plan.estimate.uncachedWindows > confirmedUncachedWindows) {
            return Result.failure(
                IllegalStateException(
                    "Selected scope (${plan.estimate.uncachedWindows} uncached batches) exceeds confirmed limit ($confirmedUncachedWindows). Confirm again before generating."
                )
            )
        }
        val now = clockMs()
        val jobId = "modal_pg_${UUID.randomUUID().toString().take(12)}"
        val safeVoice = FishPregenEstimator.sanitizeVoiceDisplay(plan.voiceDisplay, null)
        val record = FishPregenJobRecord(
            jobId = jobId,
            bookId = plan.bookId,
            bookTitle = plan.bookTitle,
            epubUri = plan.epubUri,
            mediaId = plan.mediaId,
            scopeLabel = plan.scopeLabel,
            voiceDisplay = safeVoice,
            modelId = "s2-pro",
            modelLabel = "Fish S2 Pro",
            isFreeTier = true,
            settingsSummary = plan.params.settingsSummary(),
            paramsSnapshot = FishPregenParamsSnapshot(modelId = "s2-pro"),
            options = options,
            status = FishPregenJobStatus.QUEUED,
            totalChunks = plan.payloadChunks.size,
            completedChunks = plan.estimate.cachedWindows,
            skippedCachedChunks = plan.estimate.cachedWindows,
            confirmedUncachedChunks = confirmedUncachedWindows,
            confirmedUncachedChars = plan.estimate.uncachedChars,
            confirmedUncachedUtf8Bytes = 0L,
            confirmedEstimatedCostUsd = 0.0,
            currentChapterTitle = plan.chapters.firstOrNull()?.chapterTitle.orEmpty(),
            statusDetail = if (plan.estimate.allAlreadyCached) "Pinning cached audio\u2026" else "Queued",
            createdAtMs = now,
            updatedAtMs = now,
            chapters = plan.chapters,
            providerKey = TtsCacheProvider.MODAL.key,
            modalParams = plan.params
        )
        val payload = FishPregenJobPayload(jobId = jobId, chunks = plan.payloadChunks)
        if (!queueStore.saveJobWithPayload(record, payload)) {
            return Result.failure(IllegalStateException("Could not persist pre-generation queue to device storage."))
        }
        queueStore.updateDefaultOptions(options)
        queueHalted.set(false)
        refreshSnapshotFromStore()
        if (serviceTimeoutInProgress.get() || !serviceBridge.requestStartOrSync()) {
            haltQueueForForegroundServiceUnavailable(record.jobId)
            val gated = queueStore.loadSnapshot().jobs.firstOrNull { it.jobId == record.jobId } ?: record
            return Result.success(gated)
        }
        persistFailureNotified.set(false)
        ensureRunnerStarted()
        return Result.success(record)
    }

    /**
     * Spend-safe pause: stops launching new requests immediately and halts the queue so subsequent
     * `QUEUED` jobs do not start spending automatically. Already-in-flight POSTs finish and cache.
     */
    fun pauseJob(jobId: String? = null) {
        val targetId = jobId ?: activeJobId ?: return
        val isCurrentActive = synchronized(stateLock) {
            activeJobId == targetId && activeExecutionJob?.isCompleted == false
        }
        if (isCurrentActive) {
            queueHalted.set(true)
            pauseRequested.set(true)
            val updated = queueStore.updateJob(targetId) {
                // QUEUED covers the selection window: the runner picked this job but
                // executeSingleJob has not flipped it to RUNNING yet. Its conditional
                // start transition will see PAUSING/halt and abort without spending.
                if (it.status == FishPregenJobStatus.RUNNING || it.status == FishPregenJobStatus.QUEUED) {
                    val inflight = inFlightKeys.size
                    it.copy(
                        status = FishPregenJobStatus.PAUSING,
                        statusDetail = if (inflight > 0) "Pausing (saving $inflight active chunk${if (inflight == 1) "" else "s"})…" else "Pausing…",
                        updatedAtMs = clockMs()
                    )
                } else it
            }
            if (updated == null) {
                haltQueueForPersistFailure(targetId, stopActive = true)
                return
            }
            refreshSnapshotFromStore()
            if (updated.status.isActiveExecution) {
                serviceBridge.onOngoingProgressChanged(updated, runnableQueueCount())
            }
        } else {
            val before = queueStore.loadSnapshot().jobs.firstOrNull { it.jobId == targetId } ?: return
            val updated = queueStore.updateJob(targetId) {
                if (it.status == FishPregenJobStatus.QUEUED ||
                    it.status == FishPregenJobStatus.PAUSED ||
                    it.status.isWaitingConstraint
                ) {
                    it.copy(status = FishPregenJobStatus.PAUSED, statusDetail = "Paused", updatedAtMs = clockMs())
                } else it
            }
            if (updated == null) {
                // The job may still be QUEUED and runnable: halt (and stop any active
                // execution from launching more spend) rather than letting it run
                // despite the user's pause.
                haltQueueForPersistFailure(targetId, stopActive = before.status == FishPregenJobStatus.QUEUED)
                return
            }
            if (updated.status == FishPregenJobStatus.RUNNING || updated.status == FishPregenJobStatus.PAUSING) {
                // Selection-window race: it started between our check and the update.
                // Treat as an active pause now.
                queueHalted.set(true)
                pauseRequested.set(true)
                val pausing = queueStore.updateJob(targetId) {
                    if (it.status == FishPregenJobStatus.RUNNING || it.status == FishPregenJobStatus.QUEUED) {
                        it.copy(status = FishPregenJobStatus.PAUSING, statusDetail = "Pausing…", updatedAtMs = clockMs())
                    } else it
                }
                if (pausing == null) {
                    haltQueueForPersistFailure(targetId, stopActive = true)
                    return
                }
                refreshSnapshotFromStore()
                if (pausing.status.isActiveExecution) {
                    serviceBridge.onOngoingProgressChanged(pausing, runnableQueueCount())
                }
                return
            }
            refreshSnapshotFromStore()
            if (updated.status == FishPregenJobStatus.PAUSED && before.status != FishPregenJobStatus.PAUSED) {
                serviceBridge.onJobPausedOrFailed(
                    job = updated,
                    title = "${updated.engineLabel} paused · ${updated.bookTitle}",
                    message = "Tap Resume to continue from cached progress",
                    allowResumeAction = true
                )
            }
            if (!uiState.value.needsForegroundService) {
                serviceBridge.onQueueIdle()
            }
        }
    }

    fun resumeJob(
        jobId: String? = null,
        overrideBatteryGuard: Boolean = true,
        fromService: Boolean = false
    ) {
        val env = queueStore.loadSnapshot()
        val target = if (jobId != null) {
            env.jobs.firstOrNull { it.jobId == jobId }
        } else {
            env.jobs.firstOrNull { it.status.isResumable || it.status == FishPregenJobStatus.QUEUED }
        } ?: return
        if (target.status.isTerminal) return
        // Guard: a genuinely executing RUNNING/PAUSING job must never be flipped back to
        // QUEUED (duplicate execution / double spend). A RUNNING/PAUSING record with no
        // live execution is a stuck record (e.g. final persist failed) and may be re-queued.
        val executing = synchronized(stateLock) {
            activeJobId == target.jobId && activeExecutionJob?.isCompleted == false
        }
        if ((target.status == FishPregenJobStatus.RUNNING || target.status == FishPregenJobStatus.PAUSING) && executing) {
            return
        }
        // Persist QUEUED first; the halt is cleared only after that write succeeds, so a
        // persist failure cannot unhalt the queue and let other jobs spend.
        val allowStuckRequeue = !executing &&
            (target.status == FishPregenJobStatus.RUNNING || target.status == FishPregenJobStatus.PAUSING)
        val updated = queueStore.updateJob(target.jobId) {
            if (it.status.isTerminal ||
                ((it.status == FishPregenJobStatus.RUNNING || it.status == FishPregenJobStatus.PAUSING) &&
                    !allowStuckRequeue)
            ) {
                it
            } else {
                it.copy(
                    status = FishPregenJobStatus.QUEUED,
                    statusDetail = "Resuming…",
                    errorMessage = null,
                    failedChunkKey = null,
                    failedChunkIndex = -1,
                    updatedAtMs = clockMs()
                )
            }
        }
        if (updated == null) {
            haltQueueForPersistFailure(target.jobId, stopActive = false)
            return
        }
        if (updated.status != FishPregenJobStatus.QUEUED) {
            // Lost a race: it started (or finished) between selection and update.
            refreshSnapshotFromStore()
            return
        }
        serviceBridge.clearJobNotification(target.jobId)
        // Clear halt before the FGS request so onStartCommand sees needsForegroundService;
        // re-halt and never start the runner if the FGS start/promotion is unavailable.
        // fromService means FishPregenService already promoted itself before dispatching.
        queueHalted.set(false)
        refreshSnapshotFromStore()
        if (serviceTimeoutInProgress.get() || (!fromService && !serviceBridge.requestStartOrSync())) {
            haltQueueForForegroundServiceUnavailable(target.jobId)
            return
        }
        if (overrideBatteryGuard) {
            ignoreLowBatteryForActiveRun.set(true)
        }
        persistFailureNotified.set(false)
        ensureRunnerStarted()
    }

    fun cancelJob(jobId: String? = null) {
        val targetId = jobId ?: activeJobId ?: return
        val isCurrentActive = synchronized(stateLock) {
            activeJobId == targetId && activeExecutionJob?.isCompleted == false
        }
        if (isCurrentActive) {
            cancelRequested.set(true)
            synchronized(stateLock) {
                activeExecutionJob?.cancel()
            }
        }
        val removed = queueStore.removeJob(targetId)
        if (!removed) {
            val stillExists = queueStore.loadSnapshot().jobs.any { it.jobId == targetId }
            if (stillExists) {
                // A cancelled job that could not be removed must never run again:
                // halt the queue so the runner cannot re-select it.
                haltQueueForPersistFailure(targetId, stopActive = isCurrentActive)
            } else {
                refreshSnapshotFromStore()
            }
            return
        }
        serviceBridge.clearJobNotification(targetId)
        refreshSnapshotFromStore()
        if (uiState.value.needsForegroundService) {
            if (serviceTimeoutInProgress.get() || !serviceBridge.requestStartOrSync()) {
                val nextQueued = queueStore.loadSnapshot().jobs
                    .firstOrNull { it.status == FishPregenJobStatus.QUEUED }?.jobId
                haltQueueForForegroundServiceUnavailable(nextQueued)
            } else {
                ensureRunnerStarted()
            }
        } else if (!isCurrentActive) {
            serviceBridge.onQueueIdle()
        }
    }

    fun dismissJob(jobId: String) {
        val job = queueStore.loadSnapshot().jobs.firstOrNull { it.jobId == jobId } ?: return
        if (job.status.isTerminal || job.status == FishPregenJobStatus.FAILED) {
            if (queueStore.removeJob(jobId)) {
                serviceBridge.clearJobNotification(jobId)
            }
            refreshSnapshotFromStore()
        }
    }

    fun onDeviceConstraintsChanged() {
        if (queueHalted.get() || serviceTimeoutInProgress.get()) return
        val state = deviceStateProvider()
        val env = queueStore.loadSnapshot()
        val readyJobs = env.jobs.filter { job ->
            when (job.status) {
                FishPregenJobStatus.WAITING_WIFI -> state.isUnmetered
                FishPregenJobStatus.WAITING_CHARGING -> state.isCharging
                FishPregenJobStatus.WAITING_NETWORK -> state.isOnline
                else -> false
            }
        }
        if (readyJobs.isEmpty()) return

        // Persist QUEUED before requesting the FGS so the service's onStartCommand
        // observes needsForegroundService=true instead of stopping itself; the runner
        // is only started after the FGS gate below succeeds.
        var persistFailedJobId: String? = null
        for (job in readyJobs) {
            val updated = queueStore.updateJob(job.jobId) {
                if (it.status.isWaitingConstraint) {
                    it.copy(status = FishPregenJobStatus.QUEUED, statusDetail = "Resuming…", updatedAtMs = clockMs())
                } else it
            }
            if (updated == null) {
                persistFailedJobId = job.jobId
                break
            }
        }
        if (persistFailedJobId != null) {
            haltQueueForPersistFailure(persistFailedJobId, stopActive = false)
            return
        }
        refreshSnapshotFromStore()
        if (serviceTimeoutInProgress.get() || !serviceBridge.requestStartOrSync()) {
            haltQueueForForegroundServiceUnavailable(readyJobs.first().jobId)
            return
        }
        for (job in readyJobs) {
            serviceBridge.clearJobNotification(job.jobId)
        }
        persistFailureNotified.set(false)
        ensureRunnerStarted()
    }

    /**
     * Called by [FishPregenService.onTimeout] on Android 15 (6-hour dataSync limit).
     * Halts the entire queue and pauses both the active job and any queued jobs so nothing can
     * start spending after the Foreground Service stops.
     */
    suspend fun handleServiceTimeout() {
        serviceTimeoutInProgress.set(true)
        try {
            queueHalted.set(true)
            pauseRequested.set(true)
            val curId = activeJobId
            val running = synchronized(stateLock) { activeExecutionJob }
            if (running != null && !running.isCompleted) {
                withTimeoutOrNull(2_500L) { running.join() }
                if (!running.isCompleted) running.cancel()
            }
            val now = clockMs()
            val env = queueStore.loadSnapshot()
            var primaryPaused: FishPregenJobRecord? = null
            var persistFailedJobId: String? = null
            for (job in env.jobs) {
                if (job.status == FishPregenJobStatus.RUNNING ||
                    job.status == FishPregenJobStatus.PAUSING ||
                    job.status == FishPregenJobStatus.QUEUED
                ) {
                    val updated = queueStore.updateJob(job.jobId) {
                        // Conditional: a job that completed/failed in the selection window
                        // keeps its final state; only runnable states are paused.
                        if (it.status == FishPregenJobStatus.RUNNING ||
                            it.status == FishPregenJobStatus.PAUSING ||
                            it.status == FishPregenJobStatus.QUEUED
                        ) {
                            it.copy(
                                status = FishPregenJobStatus.PAUSED,
                                statusDetail = "Paused by Android 6h background limit — open OmniTrack to resume",
                                updatedAtMs = now
                            )
                        } else it
                    }
                    if (updated == null) {
                        if (persistFailedJobId == null) persistFailedJobId = job.jobId
                        continue
                    }
                    if (updated.status == FishPregenJobStatus.PAUSED &&
                        (job.jobId == curId || primaryPaused == null)
                    ) {
                        primaryPaused = updated
                    }
                }
            }
            refreshSnapshotFromStore()
            if (persistFailedJobId != null) {
                haltQueueForPersistFailure(persistFailedJobId, stopActive = true)
            } else if (primaryPaused != null) {
                serviceBridge.onJobPausedOrFailed(
                    job = primaryPaused,
                    title = "${primaryPaused.engineLabel} paused · ${primaryPaused.bookTitle}",
                    message = "Android 6-hour background limit reached. Open OmniTrack to resume from cached progress.",
                    allowResumeAction = false
                )
            }
        } finally {
            serviceTimeoutInProgress.set(false)
        }
    }

    /**
     * Foreground-service promotion/start failed: abort the spend gate. The queue is halted
     * (and any active execution is told to stop launching new chunks) so nothing generates
     * without a foreground service. The target job stays QUEUED-while-halted, which the UI
     * and notification present as paused with a Resume action.
     */
    fun onForegroundServiceUnavailable(jobId: String? = null) {
        haltQueueForForegroundServiceUnavailable(jobId, stopActiveExecution = true)
    }

    private fun haltQueueForForegroundServiceUnavailable(
        jobId: String?,
        stopActiveExecution: Boolean = false
    ) {
        queueHalted.set(true)
        if (stopActiveExecution) {
            pauseRequested.set(true)
        }
        var target: FishPregenJobRecord? = null
        if (jobId != null) {
            target = queueStore.updateJob(jobId) {
                if (it.status == FishPregenJobStatus.QUEUED) {
                    it.copy(
                        statusDetail = "Paused — open OmniTrack and tap Resume to continue",
                        updatedAtMs = clockMs()
                    )
                } else it
            } ?: queueStore.loadSnapshot().jobs.firstOrNull { it.jobId == jobId }
        }
        refreshSnapshotFromStore()
        // If an execution is actively draining, its own pause transition notifies; avoid
        // a duplicate notification here.
        val activeDraining = synchronized(stateLock) {
            activeJobId != null && activeExecutionJob?.isCompleted == false
        }
        if (target != null && !activeDraining &&
            (target.status == FishPregenJobStatus.QUEUED || target.status == FishPregenJobStatus.PAUSED)
        ) {
            serviceBridge.onJobPausedOrFailed(
                job = target,
                title = "${target.engineLabel} paused · ${target.bookTitle}",
                message = "Background generation could not start. Open OmniTrack and tap Resume to continue from cached progress.",
                allowResumeAction = true
            )
        }
        if (!uiState.value.needsForegroundService) {
            serviceBridge.onQueueIdle()
        }
    }

    /**
     * A queue persist failure is spend-unsafe: halt the queue so the runner cannot spin
     * re-selecting the same job or advance to the next QUEUED job, and optionally stop the
     * active execution from launching further (unrecorded) spend.
     */
    private fun haltQueueForPersistFailure(jobId: String?, stopActive: Boolean) {
        if (jobId != null && queueStore.loadSnapshot().jobs.none { it.jobId == jobId }) {
            // Job was cancelled/removed concurrently; updateJob returned null for
            // absence, not a persist failure. Do not halt the rest of the queue.
            refreshSnapshotFromStore()
            if (!uiState.value.needsForegroundService) {
                serviceBridge.onQueueIdle()
            }
            return
        }
        queueHalted.set(true)
        if (stopActive) {
            pauseRequested.set(true)
        }
        refreshSnapshotFromStore()
        if (jobId != null && persistFailureNotified.compareAndSet(false, true)) {
            val job = queueStore.loadSnapshot().jobs.firstOrNull { it.jobId == jobId }
            if (job != null && !job.status.isTerminal) {
                serviceBridge.onJobPausedOrFailed(
                    job = job,
                    title = "${job.engineLabel} paused · ${job.bookTitle}",
                    message = "Could not save the pre-generation queue to device storage. Free space, then tap Resume to continue from cached progress.",
                    allowResumeAction = true
                )
            }
        }
        if (!uiState.value.needsForegroundService) {
            serviceBridge.onQueueIdle()
        }
    }

    fun ensureRunnerStarted() {
        synchronized(stateLock) {
            // A LAZY job reports isActive=false until started, so isActive cannot be the
            // duplicate guard: any not-yet-completed runner (including a LAZY one that
            // another caller just created) blocks creating a second runner.
            if (runnerJob?.isCompleted == false) return
            if (queueHalted.get() || serviceTimeoutInProgress.get() || nextRunnableJobLocked() == null) {
                if (!uiState.value.needsForegroundService) {
                    serviceBridge.onQueueIdle()
                }
                return
            }
            val fresh = scope.launch(start = CoroutineStart.LAZY) {
                runQueueLoop()
            }
            runnerJob = fresh
            // Start inside the lock so there is no window where runnerJob is assigned
            // but not yet started for a concurrent ensureRunnerStarted() to duplicate.
            fresh.start()
        }
    }

    private fun nextRunnableJobLocked(): FishPregenJobRecord? =
        queueStore.loadSnapshot().jobs.firstOrNull { it.status == FishPregenJobStatus.QUEUED }

    private suspend fun runQueueLoop() {
        val selfJob = coroutineContext[Job]
        try {
            while (scope.isActive) {
                val nextJob = synchronized(stateLock) {
                    if (queueHalted.get() || serviceTimeoutInProgress.get()) {
                        if (runnerJob === selfJob) runnerJob = null
                        null
                    } else {
                        val candidate = nextRunnableJobLocked()
                        if (candidate == null && runnerJob === selfJob) {
                            runnerJob = null
                        }
                        candidate
                    }
                } ?: break

                activeJobId = nextJob.jobId
                pauseRequested.set(false)
                cancelRequested.set(false)
                val child = scope.launch { executeSingleJob(nextJob) }
                synchronized(stateLock) { activeExecutionJob = child }
                try {
                    child.join()
                } finally {
                    synchronized(stateLock) {
                        if (activeExecutionJob === child) activeExecutionJob = null
                    }
                }
                activeJobId = null
                ignoreLowBatteryForActiveRun.set(false)
                inFlightKeys.clear()
                TtsActivePlaybackRegistry.clearOwner(activeOwnerId)
                refreshSnapshotFromStore()
            }
        } finally {
            activeJobId = null
            inFlightKeys.clear()
            TtsActivePlaybackRegistry.clearOwner(activeOwnerId)
            refreshSnapshotFromStore()
            var restartNeeded = false
            synchronized(stateLock) {
                if (runnerJob === selfJob) {
                    runnerJob = null
                }
                if (runnerJob == null && !queueHalted.get() && !serviceTimeoutInProgress.get() &&
                    nextRunnableJobLocked() != null
                ) {
                    restartNeeded = true
                }
            }
            if (restartNeeded) {
                ensureRunnerStarted()
            } else if (!uiState.value.needsForegroundService) {
                serviceBridge.onQueueIdle()
            }
        }
    }

    private suspend fun executeSingleJob(initialJob: FishPregenJobRecord) {
        activeProvider = initialJob.provider
        if (initialJob.provider == TtsCacheProvider.MODAL) {
            executeSingleModalJob(initialJob)
            return
        }
        val jobId = initialJob.jobId
        val payload = queueStore.loadPayload(jobId)
        if (payload == null || payload.chunks.isEmpty()) {
            failJob(jobId, "Queued chapter text is missing. Re-queue from the reader.", -1, null)
            return
        }

        val params = initialJob.paramsSnapshot.toFishRequestParamsOrNull()
        if (params == null) {
            failJob(jobId, "Unsupported Fish Audio model in queued job.", -1, null)
            return
        }

        // Conditional start transition: only QUEUED -> RUNNING, and only while the queue
        // is unhalted. If pause/timeout/FGS-failure landed in the selection window (after
        // the runner picked this job, before this transition), abort without spending
        // instead of resurrecting a paused job to RUNNING.
        var job = queueStore.updateJob(jobId) {
            if (it.status == FishPregenJobStatus.QUEUED &&
                !queueHalted.get() && !pauseRequested.get() && !cancelRequested.get() &&
                !serviceTimeoutInProgress.get()
            ) {
                it.copy(
                    status = FishPregenJobStatus.RUNNING,
                    totalChunks = payload.chunks.size,
                    statusDetail = "Checking cached audio…",
                    errorMessage = null,
                    updatedAtMs = clockMs()
                )
            } else it
        } ?: run {
            haltQueueForPersistFailure(jobId, stopActive = true)
            return
        }
        if (job.status != FishPregenJobStatus.RUNNING) {
            if (!cancelRequested.get() &&
                (job.status == FishPregenJobStatus.PAUSING ||
                    (job.status == FishPregenJobStatus.QUEUED &&
                        (queueHalted.get() || pauseRequested.get() || serviceTimeoutInProgress.get())))
            ) {
                val detail = if (serviceTimeoutInProgress.get()) {
                    "Paused by Android 6h background limit — open OmniTrack to resume"
                } else {
                    "Paused"
                }
                val paused = queueStore.updateJob(jobId) {
                    if (it.status == FishPregenJobStatus.PAUSING || it.status == FishPregenJobStatus.QUEUED) {
                        it.copy(status = FishPregenJobStatus.PAUSED, statusDetail = detail, updatedAtMs = clockMs())
                    } else it
                }
                if (paused == null) {
                    haltQueueForPersistFailure(jobId, stopActive = true)
                    return
                }
                refreshSnapshotFromStore()
                if (paused.status == FishPregenJobStatus.PAUSED && !serviceTimeoutInProgress.get()) {
                    serviceBridge.onJobPausedOrFailed(
                        job = paused,
                        title = "Fish Audio paused · ${paused.bookTitle}",
                        message = "Tap Resume to continue without re-paying",
                        allowResumeAction = true
                    )
                }
            } else {
                refreshSnapshotFromStore()
            }
            return
        }
        refreshSnapshotFromStore()
        serviceBridge.onOngoingProgressChanged(job, runnableQueueCount())

        val uniqueChunks = payload.chunks.distinctBy { it.cacheKey }
        val completedKeys = ConcurrentHashMap.newKeySet<String>()

        // Fast offline pass BEFORE API key validation: all-cached jobs pin & complete offline.
        for (chunk in uniqueChunks) {
            if (cancelRequested.get()) return
            if (chunkFetcher.peekDiskMeta(chunk.cacheKey, params.format) != null) {
                completedKeys.add(chunk.cacheKey)
                if (job.options.pinCompletedAudio &&
                    !cacheManager.index.isPinned(TtsCacheProvider.FISH_API, chunk.cacheKey)
                ) {
                    cacheManager.setPinned(
                        listOf(TtsCacheMetadataIndex.entryId(TtsCacheProvider.FISH_API.key, chunk.cacheKey)),
                        true
                    )
                }
            }
        }

        val initialCachedOccurrences = payload.chunks.count { it.cacheKey in completedKeys }
        job = updateProgressFromCompletedKeys(jobId, payload, completedKeys, initialCachedOccurrences, null) ?: return
        serviceBridge.onOngoingProgressChanged(job, runnableQueueCount())

        val remaining = uniqueChunks.withIndex().filter { it.value.cacheKey !in completedKeys }
        if (remaining.isEmpty()) {
            completeJob(jobId, payload, completedKeys, initialCachedOccurrences)
            return
        }

        // Uncached chunks remain -> enforce confirmed budget ceiling & validate API key.
        if (remaining.size > job.confirmedUncachedChunks) {
            failJob(
                jobId,
                "Uncached chunk count (${remaining.size}) exceeded confirmed budget (${job.confirmedUncachedChunks}). Re-confirm before generating.",
                remaining.first().index,
                remaining.first().value.cacheKey
            )
            return
        }

        val apiKey = FishApiProtocol.sanitizeApiKey(apiKeyProvider())
        FishApiProtocol.validateApiKey(apiKey)?.let { keyErr ->
            failJob(jobId, keyErr, -1, null)
            return
        }
        if (params.referenceId.isNotEmpty()) {
            FishApiProtocol.validateReferenceId(params.referenceId)?.let { refErr ->
                failJob(jobId, refErr, -1, null)
                return
            }
        }

        job = queueStore.updateJob(jobId) {
            it.copy(statusDetail = "Generating…", updatedAtMs = clockMs())
        } ?: run {
            haltQueueForPersistFailure(jobId, stopActive = true)
            return
        }
        refreshSnapshotFromStore()

        val queueCursorLock = Any()
        var nextIdx = 0
        val fatalError = AtomicReference<ChunkFailure?>(null)
        val constraintPause = AtomicReference<Pair<FishPregenJobStatus, String>?>(null)

        fun hasMoreWork(): Boolean = synchronized(queueCursorLock) {
            nextIdx < remaining.size &&
                !pauseRequested.get() && !cancelRequested.get() && !serviceTimeoutInProgress.get() &&
                fatalError.get() == null && constraintPause.get() == null
        }

        fun pollNextItem(): IndexedValue<FishPregenPayloadChunk>? = synchronized(queueCursorLock) {
            if (pauseRequested.get() || cancelRequested.get() || serviceTimeoutInProgress.get() ||
                fatalError.get() != null || constraintPause.get() != null
            ) {
                return@synchronized null
            }
            if (nextIdx >= remaining.size) return@synchronized null
            remaining[nextIdx++]
        }

        try {
            coroutineScope {
                val workerCount = minOf(FishAdaptiveConcurrencyGate.HARD_CAP_CONCURRENCY, remaining.size)
                val workers = (0 until workerCount).map { workerIdx ->
                    async(ioDispatcher) {
                        while (isActive) {
                            val limit = chunkFetcher.currentConcurrencyLimit().coerceIn(1, workerCount)
                            if (workerIdx >= limit) {
                                if (!hasMoreWork()) break
                                delay(200L)
                                continue
                            }

                            val item = pollNextItem() ?: break
                            val chunk = item.value

                            if (chunkFetcher.peekDiskMeta(chunk.cacheKey, params.format) != null) {
                                if (job.options.pinCompletedAudio &&
                                    !cacheManager.index.isPinned(TtsCacheProvider.FISH_API, chunk.cacheKey)
                                ) {
                                    cacheManager.setPinned(
                                        listOf(TtsCacheMetadataIndex.entryId(TtsCacheProvider.FISH_API.key, chunk.cacheKey)),
                                        true
                                    )
                                }
                                completedKeys.add(chunk.cacheKey)
                                val updated = updateProgressFromCompletedKeys(
                                    jobId, payload, completedKeys, initialCachedOccurrences, chunk.chapterTitle
                                )
                                if (updated != null) serviceBridge.onOngoingProgressChanged(updated, runnableQueueCount())
                                continue
                            }

                            val violation = checkConstraints(job.options)
                            if (violation != null) {
                                constraintPause.compareAndSet(null, violation)
                                break
                            }

                            inFlightKeys.add(chunk.cacheKey)
                            syncActiveRegistry()
                            refreshSnapshotFromStore()
                            try {
                                val pbCtx = TtsPlaybackContext(
                                    bookId = job.bookId,
                                    bookTitle = job.bookTitle,
                                    chapterId = chunk.chapterId,
                                    chapterIndex = chunk.chapterIndex,
                                    chapterTitle = chunk.chapterTitle
                                )
                                chunkFetcher.fetchOrLoadChunk(
                                    cacheKey = chunk.cacheKey,
                                    text = chunk.text,
                                    apiKey = apiKey,
                                    params = params,
                                    playbackContext = pbCtx,
                                    voiceDisplay = job.voiceDisplay,
                                    partIndex = chunk.partIndex,
                                    totalParts = chunk.totalParts,
                                    priority = FishFetchPriority.PREGEN,
                                    pinOnWrite = job.options.pinCompletedAudio
                                )
                                completedKeys.add(chunk.cacheKey)
                                val updated = updateProgressFromCompletedKeys(
                                    jobId, payload, completedKeys, initialCachedOccurrences, chunk.chapterTitle
                                )
                                if (updated != null) serviceBridge.onOngoingProgressChanged(updated, runnableQueueCount())
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (err: Throwable) {
                                val preConnectNetworkLoss = isPreConnectNetworkLoss(err)
                                if (preConnectNetworkLoss) {
                                    constraintPause.compareAndSet(
                                        null,
                                        FishPregenJobStatus.WAITING_NETWORK to "Connection lost — waiting for network to resume"
                                    )
                                } else {
                                    val userMsg = (err as? FishApiException)?.userMessage
                                        ?: "Fish Audio generation failed. Tap Retry to continue from cached progress."
                                    fatalError.compareAndSet(null, ChunkFailure(item.index, chunk.cacheKey, userMsg))
                                }
                                AppLogger.w(
                                    "FishPregen",
                                    "Chunk #${item.index} error preConnect=$preConnectNetworkLoss err=${err.javaClass.simpleName}"
                                )
                                break
                            } finally {
                                inFlightKeys.remove(chunk.cacheKey)
                                syncActiveRegistry()
                                refreshSnapshotFromStore()
                            }
                        }
                    }
                }
                workers.awaitAll()
            }
        } catch (ce: CancellationException) {
            if (cancelRequested.get()) {
                AppLogger.i("FishPregen", "Job $jobId cancelled cleanly")
                return
            }
            throw ce
        }

        if (cancelRequested.get()) return

        val failure = fatalError.get()
        if (failure != null) {
            failJob(jobId, failure.message, failure.chunkIndex, failure.cacheKey)
            return
        }

        val cPause = constraintPause.get()
        if (cPause != null) {
            val (status, reason) = cPause
            val paused = queueStore.updateJob(jobId) {
                if (it.status.isTerminal) it
                else it.copy(status = status, statusDetail = reason, updatedAtMs = clockMs())
            }
            if (paused == null) {
                haltQueueForPersistFailure(jobId, stopActive = true)
                return
            }
            refreshSnapshotFromStore()
            if (paused != null && !paused.status.isTerminal) {
                val title = when (status) {
                    FishPregenJobStatus.WAITING_WIFI -> "Waiting for Wi-Fi · ${paused.bookTitle}"
                    FishPregenJobStatus.WAITING_CHARGING -> "Waiting for charger · ${paused.bookTitle}"
                    FishPregenJobStatus.WAITING_NETWORK -> "Waiting for network · ${paused.bookTitle}"
                    else -> "Fish Audio paused · ${paused.bookTitle}"
                }
                serviceBridge.onJobPausedOrFailed(paused, title, reason, allowResumeAction = true)
            }
            return
        }

        if (pauseRequested.get()) {
            val paused = queueStore.updateJob(jobId) {
                if (it.status.isTerminal) it
                else it.copy(
                    status = FishPregenJobStatus.PAUSED,
                    statusDetail = "Paused (${it.completedChunks}/${it.totalChunks} cached)",
                    updatedAtMs = clockMs()
                )
            }
            if (paused == null) {
                haltQueueForPersistFailure(jobId, stopActive = true)
                return
            }
            refreshSnapshotFromStore()
            if (paused != null && !paused.status.isTerminal) {
                serviceBridge.onJobPausedOrFailed(
                    job = paused,
                    title = "Fish Audio paused · ${paused.bookTitle}",
                    message = "Tap Resume to continue without re-paying",
                    allowResumeAction = true
                )
            }
            return
        }

        val completedOccurrences = payload.chunks.count { it.cacheKey in completedKeys }
        if (completedOccurrences >= payload.chunks.size) {
            completeJob(jobId, payload, completedKeys, initialCachedOccurrences)
        } else {
            // Defensive: workers stopped without a failure/constraint/pause reason.
            // Pause and halt rather than leaving the job RUNNING while the runner
            // advances to spend on the next queued job.
            queueHalted.set(true)
            val paused = queueStore.updateJob(jobId) {
                it.copy(
                    status = FishPregenJobStatus.PAUSED,
                    statusDetail = "Paused (${it.completedChunks}/${it.totalChunks} cached) — tap Resume to continue",
                    updatedAtMs = clockMs()
                )
            }
            if (paused == null) {
                haltQueueForPersistFailure(jobId, stopActive = true)
                return
            }
            refreshSnapshotFromStore()
            serviceBridge.onJobPausedOrFailed(
                job = paused,
                title = "${paused.engineLabel} paused · ${paused.bookTitle}",
                message = "Tap Resume to continue without re-paying",
                allowResumeAction = true
            )
        }
    }

    private suspend fun executeSingleModalJob(initialJob: FishPregenJobRecord) {
        val jobId = initialJob.jobId
        val payload = queueStore.loadPayload(jobId)
        if (payload == null || payload.chunks.isEmpty()) {
            failJob(jobId, "Queued chapter text is missing. Re-queue from the reader.", -1, null)
            return
        }
        val modalParams = initialJob.modalParams
        if (modalParams == null || modalParams.voiceName.isBlank()) {
            failJob(jobId, "Missing Modal voice settings in queued job.", -1, null)
            return
        }

        var job = queueStore.updateJob(jobId) {
            if (it.status == FishPregenJobStatus.QUEUED &&
                !queueHalted.get() && !pauseRequested.get() && !cancelRequested.get() &&
                !serviceTimeoutInProgress.get()
            ) {
                it.copy(
                    status = FishPregenJobStatus.RUNNING,
                    totalChunks = payload.chunks.size,
                    statusDetail = "Checking cached audio\u2026",
                    errorMessage = null,
                    updatedAtMs = clockMs()
                )
            } else it
        } ?: run {
            haltQueueForPersistFailure(jobId, stopActive = true)
            return
        }
        if (job.status != FishPregenJobStatus.RUNNING) {
            if (!cancelRequested.get() &&
                (job.status == FishPregenJobStatus.PAUSING ||
                    (job.status == FishPregenJobStatus.QUEUED &&
                        (queueHalted.get() || pauseRequested.get() || serviceTimeoutInProgress.get())))
            ) {
                val detail = if (serviceTimeoutInProgress.get()) {
                    "Paused by Android 6h background limit \u2014 open OmniTrack to resume"
                } else {
                    "Paused"
                }
                val paused = queueStore.updateJob(jobId) {
                    if (it.status == FishPregenJobStatus.PAUSING || it.status == FishPregenJobStatus.QUEUED) {
                        it.copy(status = FishPregenJobStatus.PAUSED, statusDetail = detail, updatedAtMs = clockMs())
                    } else it
                }
                if (paused == null) {
                    haltQueueForPersistFailure(jobId, stopActive = true)
                    return
                }
                refreshSnapshotFromStore()
                if (paused.status == FishPregenJobStatus.PAUSED && !serviceTimeoutInProgress.get()) {
                    serviceBridge.onJobPausedOrFailed(
                        job = paused,
                        title = "${paused.engineLabel} paused · ${paused.bookTitle}",
                        message = "Tap Resume to continue from cached progress",
                        allowResumeAction = true
                    )
                }
            } else {
                refreshSnapshotFromStore()
            }
            return
        }
        refreshSnapshotFromStore()
        serviceBridge.onOngoingProgressChanged(job, runnableQueueCount())

        val uniqueWindows = payload.chunks.distinctBy { it.cacheKey }
        val completedKeys = ConcurrentHashMap.newKeySet<String>()
        val modalCache = cacheManager.modalCache

        // Fast offline pass BEFORE GPU/key validation: all-cached jobs pin & complete offline.
        for (windowChunk in uniqueWindows) {
            if (cancelRequested.get()) return
            val expectedCount = windowChunk.batchTexts.size.coerceAtLeast(1)
            if (modalCache.peekMeta(windowChunk.cacheKey, expectedCount) != null) {
                completedKeys.add(windowChunk.cacheKey)
                if (job.options.pinCompletedAudio &&
                    !cacheManager.index.isPinned(TtsCacheProvider.MODAL, windowChunk.cacheKey)
                ) {
                    cacheManager.setPinned(
                        listOf(TtsCacheMetadataIndex.entryId(TtsCacheProvider.MODAL.key, windowChunk.cacheKey)),
                        true
                    )
                }
            }
        }

        val initialCachedOccurrences = payload.chunks.count { it.cacheKey in completedKeys }
        job = updateProgressFromCompletedKeys(jobId, payload, completedKeys, initialCachedOccurrences, null) ?: return
        serviceBridge.onOngoingProgressChanged(job, runnableQueueCount())

        val remaining = uniqueWindows.withIndex().filter { it.value.cacheKey !in completedKeys }
        if (remaining.isEmpty()) {
            completeJob(jobId, payload, completedKeys, initialCachedOccurrences)
            return
        }

        if (remaining.size > job.confirmedUncachedChunks) {
            failJob(
                jobId,
                "Uncached batch count (${remaining.size}) exceeded confirmed limit (${job.confirmedUncachedChunks}). Confirm again before waking GPU.",
                remaining.first().index,
                remaining.first().value.cacheKey
            )
            return
        }

        job = queueStore.updateJob(jobId) {
            it.copy(statusDetail = "Waking GPU & generating\u2026", updatedAtMs = clockMs())
        } ?: run {
            haltQueueForPersistFailure(jobId, stopActive = true)
            return
        }
        refreshSnapshotFromStore()
        serviceBridge.onOngoingProgressChanged(job, runnableQueueCount())

        val outcome = ModalPregenRunner.runRemainingWindows(
            job = job,
            params = modalParams,
            remaining = remaining,
            serverConfig = modalConfigProvider(),
            cacheManager = cacheManager,
            synthesizer = modalBatchSynthesizer,
            checkConstraints = ::checkConstraints,
            isPauseOrTimeoutRequested = { pauseRequested.get() || serviceTimeoutInProgress.get() },
            isCancelRequested = { cancelRequested.get() },
            onWindowInFlightChange = { key, active ->
                if (active) inFlightKeys.add(key) else inFlightKeys.remove(key)
                syncActiveRegistry()
                refreshSnapshotFromStore()
            },
            onWindowCompleted = { key, chTitle ->
                completedKeys.add(key)
                val updated = updateProgressFromCompletedKeys(
                    jobId, payload, completedKeys, initialCachedOccurrences, chTitle
                )
                if (updated != null) {
                    serviceBridge.onOngoingProgressChanged(updated, runnableQueueCount())
                    true
                } else {
                    false
                }
            }
        )

        if (cancelRequested.get() || outcome is ModalPregenRunOutcome.Cancelled) return

        when (outcome) {
            is ModalPregenRunOutcome.Failed -> {
                failJob(jobId, outcome.message, outcome.chunkIndex, outcome.cacheKey)
            }
            is ModalPregenRunOutcome.ConstraintPause -> {
                val paused = queueStore.updateJob(jobId) {
                    it.copy(status = outcome.status, statusDetail = outcome.reason, updatedAtMs = clockMs())
                }
                if (paused == null) {
                    haltQueueForPersistFailure(jobId, stopActive = true)
                    return
                }
                refreshSnapshotFromStore()
                val title = when (outcome.status) {
                    FishPregenJobStatus.WAITING_WIFI -> "Waiting for Wi-Fi · ${paused.bookTitle}"
                    FishPregenJobStatus.WAITING_CHARGING -> "Waiting for charger · ${paused.bookTitle}"
                    FishPregenJobStatus.WAITING_NETWORK -> "Waiting for network · ${paused.bookTitle}"
                    else -> "${paused.engineLabel} paused · ${paused.bookTitle}"
                }
                serviceBridge.onJobPausedOrFailed(paused, title, outcome.reason, allowResumeAction = true)
            }
            is ModalPregenRunOutcome.Paused -> {
                val paused = queueStore.updateJob(jobId) {
                    it.copy(
                        status = FishPregenJobStatus.PAUSED,
                        statusDetail = "Paused (${it.completedChunks}/${it.totalChunks} cached)",
                        updatedAtMs = clockMs()
                    )
                }
                if (paused == null) {
                    haltQueueForPersistFailure(jobId, stopActive = true)
                    return
                }
                refreshSnapshotFromStore()
                if (!serviceTimeoutInProgress.get()) {
                    serviceBridge.onJobPausedOrFailed(
                        job = paused,
                        title = "${paused.engineLabel} paused · ${paused.bookTitle}",
                        message = "Tap Resume to continue from cached progress",
                        allowResumeAction = true
                    )
                }
            }
            is ModalPregenRunOutcome.CompletedAll -> {
                val completedOccurrences = payload.chunks.count { it.cacheKey in completedKeys }
                if (completedOccurrences >= payload.chunks.size) {
                    completeJob(jobId, payload, completedKeys, initialCachedOccurrences)
                } else {
                    queueHalted.set(true)
                    val paused = queueStore.updateJob(jobId) {
                        it.copy(
                            status = FishPregenJobStatus.PAUSED,
                            statusDetail = "Paused (${it.completedChunks}/${it.totalChunks} cached) \u2014 tap Resume to continue",
                            updatedAtMs = clockMs()
                        )
                    } ?: run {
                        haltQueueForPersistFailure(jobId, stopActive = true)
                        return
                    }
                    refreshSnapshotFromStore()
                    serviceBridge.onJobPausedOrFailed(
                        job = paused,
                        title = "${paused.engineLabel} paused · ${paused.bookTitle}",
                        message = "Tap Resume to continue from cached progress",
                        allowResumeAction = true
                    )
                }
            }
            is ModalPregenRunOutcome.Cancelled -> Unit
        }
    }

    private fun checkConstraints(options: FishPregenOptions): Pair<FishPregenJobStatus, String>? {
        val dev = deviceStateProvider()
        if (dev.availableStorageBytes < FishPregenBatteryHelper.MIN_FREE_STORAGE_BYTES) {
            return FishPregenJobStatus.PAUSED to "Low device storage (<64 MB free) — free space and tap Resume"
        }
        if (!dev.isOnline) {
            return FishPregenJobStatus.WAITING_NETWORK to "Offline — waiting for internet connection"
        }
        if (options.wifiOnly && !dev.isUnmetered) {
            return FishPregenJobStatus.WAITING_WIFI to "Waiting for Wi-Fi (unmetered network)"
        }
        if (options.chargingOnly && !dev.isCharging) {
            return FishPregenJobStatus.WAITING_CHARGING to "Waiting for charger"
        }
        if (!ignoreLowBatteryForActiveRun.get()) {
            if (dev.isLowBattery) {
                return FishPregenJobStatus.PAUSED to "Paused due to low battery (≤${FishPregenBatteryHelper.LOW_BATTERY_THRESHOLD_PCT}%)"
            }
            if (dev.isPowerSaveMode) {
                return FishPregenJobStatus.PAUSED to "Paused while Battery Saver is on — tap Resume to continue"
            }
        }
        return null
    }

    private fun isPreConnectNetworkLoss(err: Throwable): Boolean {
        var cur: Throwable? = err
        while (cur != null) {
            if (cur is UnknownHostException || cur is ConnectException) return true
            cur = cur.cause
        }
        return false
    }

    private fun updateProgressFromCompletedKeys(
        jobId: String,
        payload: FishPregenJobPayload,
        completedKeys: Set<String>,
        skippedCached: Int,
        activeChapterTitle: String?
    ): FishPregenJobRecord? {
        val doneByChapter = HashMap<Int, Int>()
        var totalCompletedOccurrences = 0
        for (c in payload.chunks) {
            if (c.cacheKey in completedKeys) {
                totalCompletedOccurrences++
                doneByChapter[c.chapterIndex] = (doneByChapter[c.chapterIndex] ?: 0) + 1
            }
        }
        val updated = queueStore.updateJob(jobId) { cur ->
            val updatedChapters = cur.chapters.map { ch ->
                ch.copy(completedChunks = doneByChapter[ch.chapterIndex] ?: 0)
            }
            val allComplete = totalCompletedOccurrences >= payload.chunks.size
            cur.copy(
                totalChunks = payload.chunks.size,
                completedChunks = totalCompletedOccurrences,
                skippedCachedChunks = skippedCached,
                currentChapterTitle = activeChapterTitle ?: cur.currentChapterTitle,
                chapters = updatedChapters,
                // Full progress is terminal in this same atomic update: the job must
                // never sit RUNNING/Generating at N/N while workers drain/exit.
                status = if (allComplete && cur.status == FishPregenJobStatus.RUNNING) {
                    FishPregenJobStatus.COMPLETED
                } else {
                    cur.status
                },
                statusDetail = if (allComplete && cur.status == FishPregenJobStatus.RUNNING) {
                    if (cur.options.pinCompletedAudio) "Completed \u00b7 Pinned" else "Completed \u00b7 Cached"
                } else {
                    cur.statusDetail
                },
                errorMessage = if (allComplete) null else cur.errorMessage,
                updatedAtMs = clockMs()
            )
        }
        if (updated == null) {
            // Progress could not be recorded: stop launching further spend and halt
            // the queue instead of generating unrecorded chunks or spinning.
            haltQueueForPersistFailure(jobId, stopActive = true)
            return null
        }
        refreshSnapshotFromStore()
        return updated
    }

    private fun completeJob(
        jobId: String,
        payload: FishPregenJobPayload,
        completedKeys: Set<String>,
        skippedCached: Int
    ) {
        // If final progress cannot be persisted, halt (inside updateProgress...) and do
        // not mark completed on top of a failed write.
        updateProgressFromCompletedKeys(jobId, payload, completedKeys, skippedCached, null) ?: return
        val completed = queueStore.updateJob(jobId) {
            if (it.status == FishPregenJobStatus.COMPLETED) {
                it
            } else {
                it.copy(
                    status = FishPregenJobStatus.COMPLETED,
                    totalChunks = payload.chunks.size,
                    completedChunks = payload.chunks.size,
                    statusDetail = if (it.options.pinCompletedAudio) "Completed \u00b7 Pinned" else "Completed \u00b7 Cached",
                    errorMessage = null,
                    updatedAtMs = clockMs()
                )
            }
        }
        if (completed == null) {
            haltQueueForPersistFailure(jobId, stopActive = true)
            return
        }
        refreshSnapshotFromStore()
        // Notify exactly once, including when the final progress update already
        // transitioned the job to COMPLETED before workers drained.
        if (completedNotifiedJobIds.add(jobId)) {
            AppLogger.i("FishPregen", "Job $jobId completed chunks=${completed.totalChunks}")
            serviceBridge.onJobCompleted(completed)
        }
    }

    private fun failJob(jobId: String, message: String, chunkIndex: Int, chunkKey: String?) {
        val failed = queueStore.updateJob(jobId) {
            if (it.status.isTerminal || it.status == FishPregenJobStatus.PAUSED || it.status.isWaitingConstraint) {
                // Paused/finished in the selection window; keep that state.
                return@updateJob it
            }
            it.copy(
                status = FishPregenJobStatus.FAILED,
                statusDetail = "Stopped on error",
                errorMessage = message,
                failedChunkIndex = chunkIndex,
                failedChunkKey = chunkKey,
                updatedAtMs = clockMs()
            )
        }
        if (failed == null) {
            // Final-state persist failed: halt so the runner cannot spin re-selecting
            // this job (if still QUEUED) or advance to spend on the next one.
            haltQueueForPersistFailure(jobId, stopActive = true)
            return
        }
        refreshSnapshotFromStore()
        if (failed.status != FishPregenJobStatus.FAILED) return
        serviceBridge.onJobPausedOrFailed(
            job = failed,
            title = "${failed.engineLabel} paused on error · ${failed.bookTitle}",
            message = message,
            allowResumeAction = true
        )
    }

    private fun syncActiveRegistry() {
        val snapshot = inFlightKeys.toList()
        if (snapshot.isEmpty()) {
            TtsActivePlaybackRegistry.clearOwner(activeOwnerId)
        } else {
            TtsActivePlaybackRegistry.setActiveKeys(activeOwnerId, activeProvider, snapshot)
        }
    }

    private fun runnableQueueCount(): Int {
        val jobs = queueStore.loadSnapshot().jobs
        return if (queueHalted.get()) {
            jobs.count { it.status.isActiveExecution }
        } else {
            jobs.count { it.status.isActiveExecution || it.status == FishPregenJobStatus.QUEUED }
        }
    }

    private fun refreshSnapshotFromStore() {
        val snap = synchronized(stateLock) {
            val env = queueStore.loadSnapshot()
            FishPregenUiSnapshot(
                jobs = env.jobs, activeJobId = activeJobId, inFlightChunkCount = inFlightKeys.size,
                queueHalted = queueHalted.get(), defaultOptions = env.defaultOptions,
                batteryTipDismissed = env.batteryTipDismissed, notificationsEnabled = notificationsEnabledProvider()
            ).also { _uiState.value = it }
        }
        serviceBridge.setConstraintMonitoringActive(snap.hasWaitingConstraintJobs)
    }

    private data class ChunkFailure(val chunkIndex: Int, val cacheKey: String, val message: String)

    companion object {
        @Volatile
        private var instance: FishPregenCoordinator? = null

        fun getInstance(context: Context): FishPregenCoordinator {
            return instance ?: synchronized(this) {
                instance ?: createProductionInstance(context.applicationContext).also { instance = it }
            }
        }

        private fun createProductionInstance(appContext: Context): FishPregenCoordinator {
            val pinnedRoot = File(appContext.filesDir, TtsCacheManager.PINNED_ROOT_DIR_NAME)
            val configStore = FishApiConfigStore(appContext)
            val modalConfigStore = ModalTtsConfigStore(appContext)
            val bridge = AndroidFishPregenServiceBridge(appContext)
            val coordinator = FishPregenCoordinator(
                queueStore = FishPregenQueueStore(pinnedRoot),
                cacheManager = TtsCacheManager.getInstance(appContext),
                chunkFetcher = FishApiChunkFetcher.getInstance(appContext),
                apiKeyProvider = { configStore.load().apiKey },
                deviceStateProvider = { FishPregenBatteryHelper.captureDeviceState(appContext) },
                notificationsEnabledProvider = { FishPregenBatteryHelper.areNotificationsAllowed(appContext) },
                serviceBridge = bridge,
                modalConfigProvider = { modalConfigStore.load() }
            )
            bridge.bindCoordinator(coordinator)
            return coordinator
        }
    }
}

private class AndroidFishPregenServiceBridge(
    private val appContext: Context
) : FishPregenServiceBridge {

    private val monitorLock = Any()
    @Volatile
    private var coordinator: FishPregenCoordinator? = null
    private var monitoringActive = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var powerReceiverRegistered = false

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            coordinator?.onDeviceConstraintsChanged()
        }
    }

    fun bindCoordinator(c: FishPregenCoordinator) {
        coordinator = c
        // The coordinator's init snapshot ran before this bridge knew its coordinator;
        // refresh now so constraint monitoring is (re)evaluated with the binding live.
        c.refreshUiState()
    }

    override fun requestStartOrSync(): Boolean = FishPregenService.startOrSync(appContext)

    override fun onOngoingProgressChanged(job: FishPregenJobRecord, queuedCount: Int) {
        FishPregenNotifications.updateOngoingIfAllowed(appContext, job, queuedCount)
    }

    override fun onJobCompleted(job: FishPregenJobRecord) {
        FishPregenNotifications.postCompletionNotification(appContext, job)
    }

    override fun onJobPausedOrFailed(
        job: FishPregenJobRecord,
        title: String,
        message: String,
        allowResumeAction: Boolean
    ) {
        FishPregenNotifications.postFailureOrPauseNotification(appContext, job, title, message, allowResumeAction)
    }

    override fun clearJobNotification(jobId: String) {
        FishPregenNotifications.cancelResultNotification(appContext, jobId)
    }

    override fun setConstraintMonitoringActive(active: Boolean) = synchronized(monitorLock) {
        if (active == monitoringActive) return@synchronized
        monitoringActive = active
        if (active) registerMonitorsLocked() else unregisterMonitorsLocked()
    }

    override fun onQueueIdle() {
        FishPregenService.stopIfIdle(appContext)
    }

    private fun registerMonitorsLocked() {
        runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return@runCatching
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    coordinator?.onDeviceConstraintsChanged()
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    coordinator?.onDeviceConstraintsChanged()
                }
            }
            cm.registerNetworkCallback(NetworkRequest.Builder().build(), cb)
            networkCallback = cb
        }
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            ContextCompat.registerReceiver(appContext, powerReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            powerReceiverRegistered = true
        }
    }

    private fun unregisterMonitorsLocked() {
        networkCallback?.let { cb ->
            runCatching {
                val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            }
        }
        networkCallback = null
        if (powerReceiverRegistered) {
            runCatching { appContext.unregisterReceiver(powerReceiver) }
            powerReceiverRegistered = false
        }
    }
}
