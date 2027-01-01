package com.omnitrack.app.data.backup

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.OpenableColumns
import android.widget.Toast
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.sync.GlobalSyncStatusManager
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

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
            var tempExportFile: File? = null
            try {
                val freeBytes = runCatching { StatFs(appCtx.cacheDir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
                if (freeBytes < MIN_EXPORT_TEMP_FREE_BYTES) {
                    finishError(appCtx, "Not enough free device storage to stage backup. Free up space and try again.")
                    return@launch
                }
                val stagedFile = File(appCtx.cacheDir, "omnitrack_export_stage_${UUID.randomUUID()}.omnibk")
                tempExportFile = stagedFile
                val exportStartedAtMs = System.currentTimeMillis()
                val result = FileOutputStream(stagedFile).use { fos ->
                    val res = OmniBackupManager.createBackup(
                        context = appCtx,
                        database = app.database,
                        coverCache = app.coverCache,
                        outputStream = fos,
                        options = options,
                        credentialsPassword = credentialsPassword,
                        onProgress = { label, prog ->
                            val scaled = prog?.let { it * 0.80f }
                            _state.update { cur -> cur.copy(statusMessage = label, progress = scaled) }
                            GlobalSyncStatusManager.update(id = SYNC_TASK_ID, label = label, progress = scaled)
                        }
                    )
                    runCatching { fos.flush(); fos.fd.sync() }
                    res
                }
                if (!result.success) {
                    finishError(appCtx, result.errorMessage ?: "Failed to export backup")
                    return@launch
                }
                // 1. Full-verify temp archive before publishing to SAF.
                _state.update { cur -> cur.copy(statusMessage = "Verifying backup archive…", progress = 0.84f) }
                GlobalSyncStatusManager.update(id = SYNC_TASK_ID, label = "Verifying backup archive…", progress = 0.84f)
                val localCheck = OmniBackupArchiveVerifier.verifyFileFull(stagedFile, stagedFile.name)
                if (!localCheck.valid) {
                    finishError(appCtx, "Backup export failed: ${localCheck.errorMessage ?: "archive verification failed"}")
                    return@launch
                }
                // 2. Publish verified temp archive to SAF destination.
                _state.update { cur -> cur.copy(statusMessage = "Saving backup to destination…", progress = 0.90f) }
                GlobalSyncStatusManager.update(id = SYNC_TASK_ID, label = "Saving backup to destination…", progress = 0.90f)
                val expectedSize = stagedFile.length()
                val outStream = runCatching { appCtx.contentResolver.openOutputStream(destinationUri, "wt") }.getOrNull()
                    ?: runCatching { appCtx.contentResolver.openOutputStream(destinationUri, "w") }.getOrNull()
                    ?: appCtx.contentResolver.openOutputStream(destinationUri)
                if (outStream == null) {
                    finishError(appCtx, "Could not open selected destination for writing")
                    return@launch
                }
                outStream.use { rawOut ->
                    val bos = BufferedOutputStream(rawOut, 64 * 1024)
                    val buf = ByteArray(64 * 1024)
                    BufferedInputStream(FileInputStream(stagedFile), 64 * 1024).use { inp ->
                        while (true) {
                            val r = inp.read(buf)
                            if (r <= 0) break
                            bos.write(buf, 0, r)
                        }
                    }
                    bos.flush()
                    if (rawOut is FileOutputStream) runCatching { rawOut.fd.sync() }
                }
                // 3. Reopen SAF destination and run full-archive verification.
                _state.update { cur -> cur.copy(statusMessage = "Verifying saved file…", progress = 0.96f) }
                GlobalSyncStatusManager.update(id = SYNC_TASK_ID, label = "Verifying saved file…", progress = 0.96f)
                val verification = verifyExportedBackup(
                    context = appCtx,
                    destinationUri = destinationUri,
                    options = options,
                    exportStartedAtMs = exportStartedAtMs,
                    expectedSizeBytes = expectedSize
                )
                if (verification.errorMessage != null) {
                    finishError(appCtx, verification.errorMessage)
                } else {
                    val summary = buildCreateSummary(
                        options = options,
                        mediaCount = result.mediaCount,
                        displayName = verification.displayName
                    )
                    finishSuccess(appCtx, summary, mode = BackupTaskMode.BACKUP)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                finishError(appCtx, e.message ?: "Failed to export backup")
            } finally {
                runCatching { tempExportFile?.delete() }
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

    private suspend fun verifyExportedBackup(
        context: Context,
        destinationUri: Uri,
        options: BackupModuleOptions,
        exportStartedAtMs: Long,
        expectedSizeBytes: Long? = null
    ): ExportVerification = withContext(Dispatchers.IO) {
        val fallbackName = destinationUri.lastPathSegment
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }

        val result = verifyExportedBackupWith(
            options = options,
            exportStartedAtMs = exportStartedAtMs,
            fallbackName = fallbackName,
            expectedSizeBytes = expectedSizeBytes,
            queryMeta = {
                try {
                    context.contentResolver.query(
                        destinationUri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null, null, null
                    )?.use { cursor ->
                        if (!cursor.moveToFirst()) return@use null
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val name = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx) else null
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else null
                        ExportDocMeta(displayName = name, sizeBytes = size)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            },
            inspectStream = { resolvedName, sizeBytes ->
                try {
                    context.contentResolver.openInputStream(destinationUri)?.use { input ->
                        val full = OmniBackupManager.verifyBackupArchive(input, resolvedName, sizeBytes)
                        ExportInspectSummary(
                            valid = full.valid,
                            errorMessage = full.errorMessage,
                            hasDatabase = full.hasDatabase,
                            hasSettings = full.hasSettings,
                            hasCredentials = full.hasCredentials,
                            createdAtEpochMs = full.manifest?.createdAt?.takeIf { it > 0L }
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        )

        val authority = destinationUri.authority?.takeIf { it.isNotBlank() } ?: "unknown"
        if (result.errorMessage == null) {
            AppLogger.i("BackupManager", "exportVerified authority=$authority")
        } else {
            AppLogger.w("BackupManager", "exportVerifyFailed authority=$authority")
        }
        result
    }

    private fun buildCreateSummary(
        options: BackupModuleOptions,
        mediaCount: Int,
        displayName: String? = null
    ): String {
        val parts = buildList {
            if (options.includeLibrary) add("$mediaCount items")
            if (options.includeSubEntries) add("sub-entries")
            if (options.includeSettings) add("settings")
            if (options.includeCredentials) add("keys")
            if (options.includeCustomArtwork || options.includeCachedCovers) add("artwork")
        }
        val base = "Backup exported (${parts.joinToString(", ")})"
        return if (displayName.isNullOrBlank()) base else "$base — $displayName"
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
        val base = if (parts.isEmpty()) "Selected backup modules restored" else "Restored ${parts.joinToString(", ")}"
        val skippedTotal = result.totalSkippedCorruptArtworkCount
        if (skippedTotal <= 0) return base
        val detail = when {
            result.skippedCorruptCustomArtworkCount > 0 && result.skippedCorruptCachedArtworkCount > 0 ->
                "${result.skippedCorruptCustomArtworkCount} custom and ${result.skippedCorruptCachedArtworkCount} cached artwork files were corrupt and skipped — cached covers will re-download."
            result.skippedCorruptCustomArtworkCount > 0 ->
                "${result.skippedCorruptCustomArtworkCount} custom artwork ${if (result.skippedCorruptCustomArtworkCount == 1) "file was" else "files were"} corrupt and skipped."
            else ->
                "${result.skippedCorruptCachedArtworkCount} cached artwork ${if (result.skippedCorruptCachedArtworkCount == 1) "file was" else "files were"} corrupt and skipped — covers will re-download."
        }
        return "$base. $detail"
    }

    private const val MIN_EXPORT_TEMP_FREE_BYTES = 32L * 1024L * 1024L
}

internal data class ExportDocMeta(
    val displayName: String?,
    val sizeBytes: Long?
)

internal data class ExportInspectSummary(
    val valid: Boolean,
    val errorMessage: String? = null,
    val hasDatabase: Boolean = false,
    val hasSettings: Boolean = false,
    val hasCredentials: Boolean = false,
    val createdAtEpochMs: Long? = null
)

internal data class ExportVerification(
    val displayName: String?,
    val errorMessage: String?
)

internal suspend fun verifyExportedBackupWith(
    options: BackupModuleOptions,
    exportStartedAtMs: Long,
    fallbackName: String?,
    queryMeta: suspend () -> ExportDocMeta?,
    inspectStream: suspend (resolvedName: String?, sizeBytes: Long?) -> ExportInspectSummary?,
    retryDelayMs: Long = 150L,
    expectedSizeBytes: Long? = null
): ExportVerification {
    var meta = queryMeta()
    // Some SAF/Downloads providers report size=0 briefly right after OutputStream.close().
    if (meta == null || meta.sizeBytes == 0L) {
        if (retryDelayMs > 0L) delay(retryDelayMs)
        meta = queryMeta() ?: meta
    }

    val resolvedName = meta?.displayName?.takeIf { it.isNotBlank() } ?: fallbackName
    val sizeBytes = meta?.sizeBytes?.takeIf { it > 0L }

    if (expectedSizeBytes != null && expectedSizeBytes > 0L && sizeBytes != null && sizeBytes != expectedSizeBytes) {
        return ExportVerification(
            displayName = resolvedName,
            errorMessage = "Backup export failed: saved file size ($sizeBytes bytes) does not match exported archive ($expectedSizeBytes bytes). Try a different folder."
        )
    }

    // Stream reopen + full-archive verification is the hard gate; queryMeta() is best-effort
    // so provider cursor quirks never reject a real file, while missing/0-byte files still fail.
    val inspection = inspectStream(resolvedName, sizeBytes ?: expectedSizeBytes)
        ?: return ExportVerification(
            displayName = resolvedName,
            errorMessage = "Backup export failed: saved file could not be reopened for verification. Try again and choose a different folder."
        )

    if (!inspection.valid) {
        return ExportVerification(
            displayName = resolvedName,
            errorMessage = "Backup export failed: saved file did not verify" +
                (inspection.errorMessage?.let { " ($it)" } ?: "") + "."
        )
    }

    val createdAt = inspection.createdAtEpochMs
    if (createdAt != null && exportStartedAtMs > 0L && createdAt < exportStartedAtMs - 5_000L) {
        return ExportVerification(
            displayName = resolvedName,
            errorMessage = "Backup export failed: destination still contains an older backup file. Choose a new filename or folder."
        )
    }

    val missingModule = when {
        options.includeSettings && !inspection.hasSettings -> "settings"
        options.includeCredentials && !inspection.hasCredentials -> "keys"
        options.includeLibrary && !inspection.hasDatabase -> "library"
        else -> null
    }
    if (missingModule != null) {
        return ExportVerification(
            displayName = resolvedName,
            errorMessage = "Backup export failed: verified archive is missing selected $missingModule data."
        )
    }

    return ExportVerification(displayName = resolvedName, errorMessage = null)
}
