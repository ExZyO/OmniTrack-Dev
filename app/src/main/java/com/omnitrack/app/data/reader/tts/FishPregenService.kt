package com.omnitrack.app.data.reader.tts

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground Service (`dataSync`) that keeps user-initiated Fish Audio pre-generation alive
 * when the user leaves the reader screen, backgrounds the app, or turns the screen off.
 *
 * - Runs ONLY while `needsForegroundService == true`. Observer stops the service ONLY on a
 *   `needsForegroundService: true -> false` transition so `onCreate()` never kills the service
 *   before `onStartCommand(ACTION_RESUME)` flips a `PAUSED` job to `QUEUED`.
 * - Refreshes a bounded 15-minute `PARTIAL_WAKE_LOCK` every 10 minutes while actively running.
 * - Handles Android 15 `onTimeout(startId, fgsType)` cleanly within ~2.5s.
 */
class FishPregenService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val coordinator by lazy { FishPregenCoordinator.getInstance(applicationContext) }

    private var stateObserverJob: Job? = null
    private var wakeLockRefreshJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var hasObservedNeedsFgs = false
    @Volatile
    private var latestStartId = 0
    private var promotionFailureHandled = false

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        FishPregenNotifications.ensureChannels(this)
        startObservingCoordinator()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        val action = intent?.action ?: ACTION_START_OR_SYNC
        val jobId = intent?.getStringExtra(EXTRA_JOB_ID)

        val snap = coordinator.uiState.value
        val displayJob = snap.activeJob
            ?: snap.jobs.firstOrNull { it.status == FishPregenJobStatus.QUEUED }
            ?: jobId?.let { id -> snap.jobs.firstOrNull { it.jobId == id } }
        val notif = FishPregenNotifications.buildOngoingNotification(
            context = this,
            job = displayJob,
            queuedCount = snap.jobs.count { it.status.isActiveExecution || it.status == FishPregenJobStatus.QUEUED }
        )
        val promoted = promoteForegroundSafely(notif)
        if (!promoted) {
            promotionFailureHandled = true
            // Promotion failed: abort the spend gate. Pause/cancel are spend-safe and
            // still dispatch; resume/start must not run the runner without an FGS.
            when (action) {
                ACTION_PAUSE -> coordinator.pauseJob(jobId)
                ACTION_CANCEL -> coordinator.cancelJob(jobId)
                ACTION_RESUME, ACTION_START_OR_SYNC -> {
                    if (jobId != null || coordinator.uiState.value.needsForegroundService) {
                        coordinator.onForegroundServiceUnavailable(jobId)
                    }
                }
                else -> Unit
            }
            stopServiceCleanly(force = true)
            return START_NOT_STICKY
        }

        when (action) {
            ACTION_PAUSE -> {
                coordinator.pauseJob(jobId)
                if (!coordinator.uiState.value.needsForegroundService) {
                    stopServiceCleanly()
                }
            }
            ACTION_RESUME -> {
                coordinator.resumeJob(jobId, overrideBatteryGuard = true, fromService = true)
                if (!coordinator.uiState.value.needsForegroundService) {
                    stopServiceCleanly()
                }
            }
            ACTION_CANCEL -> {
                coordinator.cancelJob(jobId)
                if (!coordinator.uiState.value.needsForegroundService) {
                    stopServiceCleanly()
                }
            }
            ACTION_STOP_IF_IDLE -> {
                if (!coordinator.uiState.value.needsForegroundService) {
                    stopServiceCleanly()
                }
            }
            else -> {
                if (!coordinator.uiState.value.needsForegroundService) {
                    stopServiceCleanly()
                } else {
                    coordinator.ensureRunnerStarted()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        AppLogger.w("FishPregen", "Android 15 dataSync FGS timeout reached (type=$fgsType); pausing cleanly")
        serviceScope.launch(Dispatchers.IO) {
            runCatching { coordinator.handleServiceTimeout() }
            // Android requires stopping after onTimeout even if a resume raced in;
            // the coordinator halted/gated that resume, so stopping is spend-safe.
            stopServiceCleanly(force = true)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        stateObserverJob?.cancel()
        stopWakeLockHeartbeatAndRelease()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startObservingCoordinator() {
        stateObserverJob?.cancel()
        stateObserverJob = serviceScope.launch {
            coordinator.uiState.collectLatest { snap ->
                val active = snap.activeJob
                if (active != null && active.status.isActiveExecution) {
                    ensureWakeLockHeartbeatRunning()
                } else {
                    stopWakeLockHeartbeatAndRelease()
                }

                if (snap.needsForegroundService) {
                    hasObservedNeedsFgs = true
                    val primary = active ?: snap.jobs.firstOrNull { it.status == FishPregenJobStatus.QUEUED }
                    if (primary != null) {
                        val queuedCnt = if (snap.queueHalted) {
                            snap.jobs.count { it.status.isActiveExecution }
                        } else {
                            snap.jobs.count { it.status.isActiveExecution || it.status == FishPregenJobStatus.QUEUED }
                        }
                        val notif = FishPregenNotifications.buildOngoingNotification(
                            context = this@FishPregenService,
                            job = primary,
                            queuedCount = queuedCnt
                        )
                        if (!promoteForegroundSafely(notif) && !promotionFailureHandled) {
                            promotionFailureHandled = true
                            coordinator.onForegroundServiceUnavailable(primary.jobId)
                            stopServiceCleanly(force = true)
                        }
                    }
                } else if (hasObservedNeedsFgs) {
                    // Rechecked inside stopServiceCleanly: if new work arrived after
                    // this snapshot, the service stays up and we keep observing.
                    if (stopServiceCleanly()) {
                        hasObservedNeedsFgs = false
                    }
                }
            }
        }
    }

    /** Returns false if promotion failed; callers must abort any spend gate. */
    private fun promoteForegroundSafely(notification: Notification): Boolean {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        return try {
            ServiceCompat.startForeground(
                this,
                FishPregenNotifications.NOTIFICATION_ID_PROGRESS,
                notification,
                fgsType
            )
            promotionFailureHandled = false
            true
        } catch (e: Throwable) {
            AppLogger.w("FishPregen", "startForeground failed: ${e.javaClass.simpleName}")
            false
        }
    }

    /**
     * Stops only if the coordinator still does not need the FGS at stop time (recheck,
     * unless [force]), and via `stopSelf(startId)` so a start command that arrived after
     * the recheck is not killed. Returns whether the service will stop.
     */
    private fun stopServiceCleanly(force: Boolean = false): Boolean {
        val startIdAtCheck = latestStartId
        if (!force && coordinator.uiState.value.needsForegroundService) {
            return false
        }
        val willStop = if (startIdAtCheck > 0) {
            stopSelfResult(startIdAtCheck)
        } else {
            stopSelf()
            true
        }
        if (willStop) {
            stopWakeLockHeartbeatAndRelease()
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        }
        return willStop
    }

    private fun stopIfIdleFromCoordinator() {
        stopServiceCleanly()
    }

    private fun ensureWakeLockHeartbeatRunning() {
        refreshWakeLockSlice()
        if (wakeLockRefreshJob?.isActive == true) return
        wakeLockRefreshJob = serviceScope.launch {
            while (isActive) {
                delay(WAKE_LOCK_REFRESH_MS)
                val stillActive = coordinator.uiState.value.activeJob?.status?.isActiveExecution == true
                if (!stillActive) {
                    releaseWakeLock()
                    break
                }
                refreshWakeLockSlice()
            }
        }
    }

    private fun stopWakeLockHeartbeatAndRelease() {
        wakeLockRefreshJob?.cancel()
        wakeLockRefreshJob = null
        releaseWakeLock()
    }

    private fun refreshWakeLockSlice() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OmniTrack:FishPregen")
                    .apply { setReferenceCounted(false) }
            }
            wakeLock?.acquire(WAKE_LOCK_SLICE_MS)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    companion object {
        const val ACTION_START_OR_SYNC = "com.omnitrack.app.action.FISH_PREGEN_START"
        const val ACTION_PAUSE = "com.omnitrack.app.action.FISH_PREGEN_PAUSE"
        const val ACTION_RESUME = "com.omnitrack.app.action.FISH_PREGEN_RESUME"
        const val ACTION_CANCEL = "com.omnitrack.app.action.FISH_PREGEN_CANCEL"
        const val ACTION_STOP_IF_IDLE = "com.omnitrack.app.action.FISH_PREGEN_STOP_IF_IDLE"
        const val EXTRA_JOB_ID = "extra_job_id"

        @Volatile
        private var activeInstance: FishPregenService? = null

        private const val WAKE_LOCK_SLICE_MS = 15L * 60L * 1000L
        private const val WAKE_LOCK_REFRESH_MS = 10L * 60L * 1000L

        fun startOrSync(context: Context): Boolean {
            val intent = Intent(context, FishPregenService::class.java).apply {
                action = ACTION_START_OR_SYNC
            }
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Throwable) {
                val isStartBlocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                AppLogger.w(
                    "FishPregen",
                    "Could not start FishPregenService (bgBlocked=$isStartBlocked): ${e.javaClass.simpleName}"
                )
                false
            }
        }

        fun stopIfIdle(context: Context) {
            // Recheck inside the running service instead of blindly stopService()-ing,
            // which could kill a service that just started for new work. If no instance
            // is running there is nothing to stop; a starting service rechecks
            // needsForegroundService in onStartCommand itself.
            activeInstance?.stopIfIdleFromCoordinator()
        }
    }
}
