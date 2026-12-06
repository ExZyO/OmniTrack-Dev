package com.omnitrack.app.data.sync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class GlobalSyncTask(
    val id: String,
    val label: String,
    val progress: Float? = null,
    val detail: String? = null,
    val isError: Boolean = false,
    val startedAtMs: Long = System.currentTimeMillis()
)

object GlobalSyncStatusManager {
    private val _activeTasks = MutableStateFlow<List<GlobalSyncTask>>(emptyList())
    val activeTasks: StateFlow<List<GlobalSyncTask>> = _activeTasks.asStateFlow()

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
