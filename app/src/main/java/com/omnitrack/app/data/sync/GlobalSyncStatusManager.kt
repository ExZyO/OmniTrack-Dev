package com.omnitrack.app.data.sync

import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GlobalSyncTask(
    val id: String,
    val label: String,
    val progress: Float? = null,
    val detail: String? = null,
    val isError: Boolean = false,
    val startedAtMs: Long = System.currentTimeMillis()
)

data class GlobalSyncResult(
    val taskId: String,
    val message: String,
    val isError: Boolean = false,
    val finishedAtMs: Long = System.currentTimeMillis()
)

object GlobalSyncStatusManager {
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobsLock = Any()
    private val runningJobs = HashMap<String, Job>()

    private val _activeTasks = MutableStateFlow<List<GlobalSyncTask>>(emptyList())
    val activeTasks: StateFlow<List<GlobalSyncTask>> = _activeTasks.asStateFlow()

    private val _lastResults = MutableStateFlow<Map<String, GlobalSyncResult>>(emptyMap())
    val lastResults: StateFlow<Map<String, GlobalSyncResult>> = _lastResults.asStateFlow()

    @Volatile
    var onImportCompletedCallback: ((taskId: String) -> Unit)? = null

    fun isRunning(id: String): Boolean = synchronized(jobsLock) {
        runningJobs[id]?.isActive == true
    }

    /**
     * Launches a long-running import or sync task in an application-scoped background coroutine
     * so closing any sheet, switching to another tracker, or navigating elsewhere NEVER cancels it.
     *
     * Multiple distinct [id]s run concurrently in parallel; duplicate taps on the same active [id]
     * are safely ignored.
     *
     * @return true if launched, false if a task with the same [id] is already active.
     */
    fun launchTask(
        id: String,
        label: String,
        initialDetail: String? = null,
        toastContext: Context? = null,
        block: suspend (onProgress: (detail: String, progress: Float?) -> Unit) -> GlobalSyncResult
    ): Boolean {
        val appCtx = toastContext?.applicationContext
        synchronized(jobsLock) {
            if (runningJobs[id]?.isActive == true) return false
            start(id = id, label = label, detail = initialDetail)
            val job = bgScope.launch {
                val result = try {
                    block { detail, progress ->
                        update(id = id, label = label, detail = detail, progress = progress)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    GlobalSyncResult(
                        taskId = id,
                        message = e.message ?: "$label failed",
                        isError = true
                    )
                } finally {
                    synchronized(jobsLock) { runningJobs.remove(id) }
                    finish(id)
                }
                _lastResults.update { it + (id to result) }
                if (!result.isError &&
                    (id.startsWith("tracker_import_") ||
                        id == "tracker_sync_all" ||
                        id == "chimanew_sync" ||
                        id == "chimanew_tachibk" ||
                        id.startsWith("local_import_") ||
                        id.startsWith("fanfic_"))
                ) {
                    runCatching { onImportCompletedCallback?.invoke(id) }
                }
                if (appCtx != null && result.message.isNotBlank()) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            appCtx,
                            result.message,
                            if (result.isError) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            runningJobs[id] = job
            return true
        }
    }

    fun cancelTask(id: String) {
        val job = synchronized(jobsLock) { runningJobs.remove(id) }
        job?.cancel()
        finish(id)
    }

    fun start(
        id: String,
        label: String,
        detail: String? = null,
        progress: Float? = null
    ) {
        val clamped = progress?.coerceIn(0f, 1f)
        _activeTasks.update { current ->
            val without = current.filterNot { it.id == id }
            without + GlobalSyncTask(
                id = id,
                label = label,
                progress = clamped,
                detail = detail,
                isError = false
            )
        }
    }

    fun reportError(
        id: String,
        label: String,
        detail: String? = null
    ) {
        _activeTasks.update { current ->
            val without = current.filterNot { it.id == id }
            without + GlobalSyncTask(
                id = id,
                label = label,
                progress = null,
                detail = detail,
                isError = true
            )
        }
    }

    fun update(
        id: String,
        label: String? = null,
        detail: String? = null,
        progress: Float? = null
    ) {
        val clamped = progress?.coerceIn(0f, 1f)
        _activeTasks.update { current ->
            val existing = current.firstOrNull { it.id == id }
            if (existing == null) {
                current + GlobalSyncTask(
                    id = id,
                    label = label ?: "Syncing...",
                    progress = clamped,
                    detail = detail
                )
            } else {
                current.map { task ->
                    if (task.id == id) {
                        task.copy(
                            label = label ?: task.label,
                            detail = detail ?: task.detail,
                            progress = clamped ?: task.progress
                        )
                    } else task
                }
            }
        }
    }

    fun finish(id: String) {
        _activeTasks.update { current -> current.filterNot { it.id == id } }
    }
}
