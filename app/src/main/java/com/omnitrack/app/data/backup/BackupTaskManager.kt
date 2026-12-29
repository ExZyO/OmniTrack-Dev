package com.omnitrack.app.data.backup

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.sync.GlobalSyncStatusManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class BackupTaskMode {
    IDLE,
    BACKUP,
    RESTORE,
    REPAIR
}

data class BackupTaskState(
    val isRunning: Boolean = false,
    val mode: BackupTaskMode = BackupTaskMode.IDLE,
    val statusMessage: String? = null,
    val progress: Float? = null,
    val errorMessage: String? = null,
    val lastSuccessSummary: String? = null,
    val lastRestoreCompletedAtMs: Long = 0L,
    val lastRepairOutcome: LibraryRepairOutcome? = null
)

/**
 * Application-scoped runner for backup export, restore, and safe repair so users can freely
 * dismiss the Backup & Restore sheet or press Back while work completes in the background.
 */
object BackupTaskManager {
    private const val SYNC_TASK_ID = "backup_restore_task"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var activeJob: kotlinx.coroutines.Job? = null

    private val _state = MutableStateFlow(BackupTaskState())
    val state: StateFlow<BackupTaskState> = _state.asStateFlow()

    fun cancelActiveTask(context: Context) {
        val job = activeJob
        activeJob = null
        job?.cancel()
        if (_state.value.isRunning) {
            _state.value = BackupTaskState(
                isRunning = false,
                mode = BackupTaskMode.IDLE,
                errorMessage = "Cancelled by user"
            )
            GlobalSyncStatusManager.finish(SYNC_TASK_ID)
            mainHandler.post {
                Toast.makeText(context.applicationContext, "Backup task cancelled", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun clearFeedback() {
        _state.update { cur ->
            if (cur.isRunning) cur
            else cur.copy(statusMessage = null, errorMessage = null, lastSuccessSummary = null)
        }
    }

    fun startBackup(
        app: OmniTrackApplication,
        destinationUri: Uri,
        options: BackupModuleOptions,
        credentialsPassword: String?
    ) {
        if (_state.value.isRunning) return
        val appCtx = app.applicationContext
        _state.value = BackupTaskState(
            isRunning = true,
            mode = BackupTaskMode.BACKUP,
            statusMessage = "Creating .omnibk backup…",
            progress = 0.02f
        )
        GlobalSyncStatusManager.start(
            id = SYNC_TASK_ID,
            label = "Creating backup…",
            progress = 0.02f
        )
        activeJob = scope.launch {
            try {
                val stream = appCtx.contentResolver.openOutputStream(destinationUri)
                if (stream == null) {
                    finishError(appCtx, "Could not open selected destination for writing")
                    return@launch
                }
                val result = stream.use { out ->
                    OmniBackupManager.createBackup(
                        context = appCtx,
                        database = app.database,
                        coverCache = app.coverCache,
                        outputStream = out,
                        options = options,
                        credentialsPassword = credentialsPassword,
                        onProgress = { label, prog ->
                            _state.update { cur ->
                                cur.copy(statusMessage = label, progress = prog)
                            }
                            GlobalSyncStatusManager.update(
                                id = SYNC_TASK_ID,
                                label = label,
                                progress = prog
                            )
                        }
                    )
                }
                if (result.success) {
                    val summary = buildCreateSummary(options, result.mediaCount)
                    finishSuccess(appCtx, summary, mode = BackupTaskMode.BACKUP)
                } else {
                    finishError(appCtx, result.errorMessage ?: "Failed to export backup")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                finishError(appCtx, e.message ?: "Failed to export backup")
            }
        }
    }

    fun startRestore(
        app: OmniTrackApplication,
        sourceUri: Uri?,
        sourceFile: File?,
        options: BackupModuleOptions,
        credentialsPassword: String?,
        restoreMode: BackupRestoreMode = BackupRestoreMode.MERGE
    ) {
        if (_state.value.isRunning || (sourceUri == null && sourceFile == null)) return
        val appCtx = app.applicationContext
        _state.value = BackupTaskState(
            isRunning = true,
            mode = BackupTaskMode.RESTORE,
            statusMessage = "Restoring selected modules…",
            progress = 0.05f
        )
        GlobalSyncStatusManager.start(
            id = SYNC_TASK_ID,
            label = "Restoring backup…",
            progress = 0.05f
        )
        activeJob = scope.launch {
            try {
                val result = when {
                    sourceUri != null -> {
                        appCtx.contentResolver.openInputStream(sourceUri)?.use { stream ->
                            OmniBackupManager.restoreBackup(
                                context = appCtx,
                                database = app.database,
                                coverCache = app.coverCache,
                                inputStream = stream,
                                options = options,
                                restoreMode = restoreMode,
                                credentialsPassword = credentialsPassword,
                                onProgress = { label, prog ->
                                    _state.update { cur ->
                                        cur.copy(statusMessage = label, progress = prog)
                                    }
                                    GlobalSyncStatusManager.update(
                                        id = SYNC_TASK_ID,
                                        label = label,
                                        progress = prog
                                    )
                                }
                            )
                        }
                    }
                    sourceFile != null -> {
                        sourceFile.inputStream().use { stream ->
                            OmniBackupManager.restoreBackup(
                                context = appCtx,
                                database = app.database,
                                coverCache = app.coverCache,
                                inputStream = stream,
                                options = options,
                                restoreMode = restoreMode,
                                credentialsPassword = credentialsPassword,
                                onProgress = { label, prog ->
                                    _state.update { cur ->
                                        cur.copy(statusMessage = label, progress = prog)
                                    }
                                    GlobalSyncStatusManager.update(
                                        id = SYNC_TASK_ID,
                                        label = label,
                                        progress = prog
                                    )
                                }
                            )
                        }
                    }
                    else -> null
                }
                if (result == null) {
                    finishError(appCtx, "Could not open selected archive stream")
                } else if (result.success) {
                    val summary = buildRestoreSummary(result)
                    finishSuccess(
                        appCtx,
                        summary,
                        mode = BackupTaskMode.RESTORE,
                        restoreCompletedAtMs = System.currentTimeMillis()
                    )
                } else {
                    finishError(appCtx, result.errorMessage ?: "Failed to restore archive")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                finishError(appCtx, e.message ?: "Failed to restore archive")
            }
        }
    }

    fun startSafeRepair(app: OmniTrackApplication) {
        if (_state.value.isRunning) return
        val appCtx = app.applicationContext
        _state.value = BackupTaskState(
            isRunning = true,
            mode = BackupTaskMode.REPAIR,
            statusMessage = "Running safe library repair…",
            progress = null
        )
        GlobalSyncStatusManager.start(
            id = SYNC_TASK_ID,
            label = "Repairing library…"
        )
        activeJob = scope.launch {
            try {
                val outcome = LibraryRepairEngine.runSafeRepair(appCtx, app.database)
                val fixedTotal = outcome.removedOrphans + outcome.clearedBrokenArtworkPaths +
                    outcome.cleanedSingletonGroups + outcome.healedLocalEpubLinks
                val summary = if (fixedTotal == 0) {
                    "Library checked — already clean (${outcome.postScan.protectedCustomEntries} custom entries preserved)"
                } else {
                    val parts = buildList {
                        if (outcome.removedOrphans > 0) add("${outcome.removedOrphans} orphans")
                        if (outcome.clearedBrokenArtworkPaths > 0) add("${outcome.clearedBrokenArtworkPaths} broken paths")
                        if (outcome.cleanedSingletonGroups > 0) add("${outcome.cleanedSingletonGroups} stale links")
                        if (outcome.healedLocalEpubLinks > 0) add("${outcome.healedLocalEpubLinks} local EPUB attachments")
                    }
                    "Fixed ${parts.joinToString(", ")}"
                }
                GlobalSyncStatusManager.finish(SYNC_TASK_ID)
                _state.value = BackupTaskState(
                    isRunning = false,
                    mode = BackupTaskMode.REPAIR,
                    statusMessage = summary,
                    lastSuccessSummary = summary,
                    lastRepairOutcome = outcome
                )
                showToast(appCtx, summary)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                finishError(appCtx, e.message ?: "Safe repair failed")
            }
        }
    }

    private fun finishSuccess(
        context: Context,
        summary: String,
        mode: BackupTaskMode,
        restoreCompletedAtMs: Long = 0L
    ) {
        GlobalSyncStatusManager.finish(SYNC_TASK_ID)
        _state.update { cur ->
            BackupTaskState(
                isRunning = false,
                mode = mode,
                statusMessage = summary,
                lastSuccessSummary = summary,
                lastRestoreCompletedAtMs = if (restoreCompletedAtMs > 0L) restoreCompletedAtMs else cur.lastRestoreCompletedAtMs
            )
        }
        showToast(context, summary)
    }

    private fun finishError(context: Context, message: String) {
        GlobalSyncStatusManager.reportError(
            id = SYNC_TASK_ID,
            label = "Backup error",
            detail = message
        )
        _state.update { cur ->
            cur.copy(
                isRunning = false,
                statusMessage = null,
                progress = null,
                errorMessage = message
            )
        }
        showToast(context, message)
    }

    private fun showToast(context: Context, message: String) {
        mainHandler.post {
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun buildCreateSummary(options: BackupModuleOptions, mediaCount: Int): String {
        val parts = buildList {
            if (options.includeLibrary) add("$mediaCount items")
            if (options.includeSubEntries) add("sub-entries")
            if (options.includeSettings) add("settings")
            if (options.includeCredentials) add("keys")
            if (options.includeCustomArtwork || options.includeCachedCovers) add("artwork")
        }
        return "Backup exported (${parts.joinToString(", ")})"
    }

    private fun buildRestoreSummary(result: RestoreResult): String {
        val parts = buildList {
            if (result.mediaCount > 0) add("${result.mediaCount} items")
            if (result.episodeProgressCount > 0) add("${result.episodeProgressCount} episodes")
            if (result.comicIssueCount > 0) add("${result.comicIssueCount} comics")
            if (result.restoredSettings) add("settings")
            if (result.restoredCredentials) add("keys")
            if (result.restoredArtworkCount > 0) add("${result.restoredArtworkCount} artwork")
        }
        return if (parts.isEmpty()) "Selected backup modules restored" else "Restored ${parts.joinToString(", ")}"
    }
}
