package com.omnitrack.app.ui.components

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.backup.BackupInspectionResult
import com.omnitrack.app.data.backup.BackupModuleOptions
import com.omnitrack.app.data.backup.BackupRestoreMode
import com.omnitrack.app.data.backup.BackupTaskManager
import com.omnitrack.app.data.backup.LibraryRepairEngine
import com.omnitrack.app.data.backup.LibraryRepairReport
import com.omnitrack.app.data.backup.OmniBackupManager
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun resolveDocumentMeta(context: Context, uri: Uri): Pair<String, Long?> {
    var displayName: String? = null
    var fileSize: Long? = null
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) fileSize = cursor.getLong(sizeIdx)
            }
        }
    }
    val resolvedName = displayName?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')
        ?: "Selected .omnibk"
    return resolvedName to fileSize
}

@Composable
private fun BackupCreateTabContent(
    createOptions: BackupModuleOptions,
    onCreateOptionsChange: (BackupModuleOptions) -> Unit,
    createCredentialsPassword: String,
    onPasswordChange: (String) -> Unit,
    showCreatePassword: Boolean,
    onToggleShowPassword: () -> Unit,
    isProcessing: Boolean,
    anyCreateSelected: Boolean,
    onLaunchExport: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "PRESETS",
            fontSize = 11.sp,
            fontWeight = FontWeight.Black,
            color = TextSecondary,
            letterSpacing = 1.sp,
            modifier = Modifier.weight(1f)
        )
        PresetPill(
            label = "Select All (1-File Full)",
            isSelected = createOptions.includeLibrary &&
                createOptions.includeSubEntries &&
                createOptions.includeSettings &&
                createOptions.includeCredentials &&
                createOptions.includeCustomArtwork &&
                createOptions.includeCachedCovers,
            onClick = {
                onCreateOptionsChange(
                    BackupModuleOptions(true, true, true, true, true, true)
                )
            }
        )
        PresetPill(
            label = "Essential",
            isSelected = createOptions.includeLibrary &&
                createOptions.includeSubEntries &&
                createOptions.includeSettings &&
                createOptions.includeCredentials &&
                createOptions.includeCustomArtwork &&
                !createOptions.includeCachedCovers,
            onClick = {
                onCreateOptionsChange(
                    BackupModuleOptions(true, true, true, true, true, false)
                )
            }
        )
    }

    BackupModuleList(options = createOptions, onChange = onCreateOptionsChange)

    if (createOptions.includeCredentials) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = createCredentialsPassword,
                onValueChange = onPasswordChange,
                label = { Text("Optional Password", fontSize = 12.sp) },
                placeholder = { Text("Leave blank for no password (any length)", fontSize = 12.sp) },
                singleLine = true,
                visualTransformation = if (showCreatePassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = onToggleShowPassword) {
                        Icon(
                            imageVector = if (showCreatePassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (showCreatePassword) "Hide password" else "Show password",
                            tint = TextSecondary
                        )
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentGold,
                    unfocusedBorderColor = GlassBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedLabelColor = AccentGold,
                    unfocusedLabelColor = TextSecondary
                ),
                modifier = Modifier.fillMaxWidth()
            )
            if (createCredentialsPassword.isBlank()) {
                Text(
                    text = "No password set — tracker tokens and API keys will be stored unencrypted inside this backup file. Set a password if you plan to store or share it in cloud storage.",
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = Color(0xFFF87171),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp)
                )
            }
        }
    }

    Button(
        onClick = {
            val timestamp = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(Date())
            onLaunchExport("omnitrack_backup_$timestamp.omnibk")
        },
        enabled = !isProcessing && anyCreateSelected,
        modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack)
    ) {
        Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = "Create .omnibk Backup", fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupRestoreSheet(
    initialTab: Int = 0,
    onRestoreCompleted: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as OmniTrackApplication
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    val taskState by BackupTaskManager.state.collectAsState()
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var isInspecting by remember { mutableStateOf(false) }
    var localStatusMessage by remember { mutableStateOf<String?>(null) }
    var localErrorMessage by remember { mutableStateOf<String?>(null) }
    val isProcessing = isInspecting || taskState.isRunning
    val statusMessage = if (taskState.isRunning) taskState.statusMessage else localStatusMessage ?: taskState.lastSuccessSummary
    val errorMessage = localErrorMessage ?: if (!taskState.isRunning) taskState.errorMessage else null
    var repairReport by remember { mutableStateOf<LibraryRepairReport?>(null) }
    var isScanningRepair by remember { mutableStateOf(false) }
    var readerCounts by remember { mutableStateOf<MediaRepository.ReaderDataCounts?>(null) }
    var noteImageCount by remember { mutableIntStateOf(0) }
    var clearHighlights by remember { mutableStateOf(false) }
    var clearBookmarks by remember { mutableStateOf(false) }
    var clearSessions by remember { mutableStateOf(false) }
    var clearRules by remember { mutableStateOf(false) }
    var clearPending by remember { mutableStateOf(false) }
    var clearNoteImages by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var isClearingReaderData by remember { mutableStateOf(false) }
    var isDeduplicating by remember { mutableStateOf(false) }
    val initialRestoreCompletedAtMs = remember { taskState.lastRestoreCompletedAtMs }

    // Clear completed success/error feedback when leaving the sheet rather than on open,
    // so a background backup/restore result that finished while closed is still shown once.
    // clearFeedback() is already a no-op while a task is running.
    DisposableEffect(Unit) {
        onDispose {
            if (!BackupTaskManager.state.value.isRunning) {
                BackupTaskManager.clearFeedback()
            }
        }
    }

    LaunchedEffect(taskState.lastRestoreCompletedAtMs) {
        if (taskState.lastRestoreCompletedAtMs > initialRestoreCompletedAtMs && taskState.lastRestoreCompletedAtMs > 0L) {
            onRestoreCompleted()
        }
    }
    LaunchedEffect(taskState.lastRepairOutcome) {
        taskState.lastRepairOutcome?.let { repairReport = it.postScan }
    }

    suspend fun refreshReaderDataCounts() {
        val counts = withContext(Dispatchers.IO) { runCatching { app.repository.getReaderDataCounts() }.getOrNull() }
        val imgCount = withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "reader_note_images")
            if (dir.exists()) dir.listFiles()?.count { it.isFile } ?: 0 else 0
        }
        readerCounts = counts
        noteImageCount = imgCount
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab == 2) {
            if (repairReport == null && !isScanningRepair) {
                isScanningRepair = true
                repairReport = runCatching { LibraryRepairEngine.scan(context, app.database) }.getOrNull()
                isScanningRepair = false
            }
            refreshReaderDataCounts()
        }
    }

    var createOptions by remember { mutableStateOf(BackupModuleOptions()) }
    var createCredentialsPassword by remember { mutableStateOf("") }
    var showCreatePassword by remember { mutableStateOf(false) }
    var selectedSourceName by remember { mutableStateOf<String?>(null) }
    var selectedRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var selectedRestoreFile by remember { mutableStateOf<File?>(null) }
    var inspectedArchive by remember { mutableStateOf<BackupInspectionResult?>(null) }
    var restoreOptions by remember { mutableStateOf(BackupModuleOptions()) }
    var restoreMode by remember { mutableStateOf(BackupRestoreMode.MERGE) }
    var showReplaceRestoreConfirm by remember { mutableStateOf(false) }
    var restoreCredentialsPassword by remember { mutableStateOf("") }
    var showRestorePassword by remember { mutableStateOf(false) }

    fun applyInspection(name: String, uri: Uri?, file: File?, result: BackupInspectionResult) {
        selectedSourceName = name
        selectedRestoreUri = uri
        selectedRestoreFile = file
        inspectedArchive = result
        if (result.valid) {
            restoreOptions = BackupModuleOptions(
                includeLibrary = result.hasDatabase && (result.mediaCount > 0 || result.categoryCount > 0),
                includeSubEntries = result.hasDatabase && (result.episodeProgressCount > 0 || result.comicIssueCount > 0 || result.subEntriesCount > 0),
                includeSettings = result.hasSettings,
                includeCredentials = result.hasCredentials,
                includeCustomArtwork = result.customArtworkCount > 0,
                includeCachedCovers = result.cachedArtworkCount > 0
            )
            localErrorMessage = null
        } else {
            localErrorMessage = result.errorMessage
        }
    }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        if (uri != null) {
            localErrorMessage = null
            localStatusMessage = null
            BackupTaskManager.startBackup(
                app = app,
                destinationUri = uri,
                options = createOptions,
                credentialsPassword = createCredentialsPassword.trim().takeIf { createOptions.includeCredentials && it.isNotEmpty() }
            )
        }
    }

    val inspectUriLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            isInspecting = true
            localErrorMessage = null
            localStatusMessage = "Inspecting .omnibk archive..."
            scope.launch {
                try {
                    val (displayName, fileSize) = withContext(Dispatchers.IO) { resolveDocumentMeta(context, uri) }
                    val inspection = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            OmniBackupManager.inspectBackup(stream, displayName, fileSize)
                        }
                    } ?: BackupInspectionResult(valid = false, errorMessage = "Could not open selected backup file")
                    applyInspection(displayName, uri, null, inspection)
                    localStatusMessage = null
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    localErrorMessage = e.message ?: "Failed to inspect backup file"
                    localStatusMessage = null
                } finally {
                    isInspecting = false
                }
            }
        }
    }

    val anyCreateSelected = createOptions.includeLibrary || createOptions.includeSubEntries ||
        createOptions.includeSettings || createOptions.includeCredentials ||
        createOptions.includeCustomArtwork || createOptions.includeCachedCovers
    val anyRestoreSelected = restoreOptions.includeLibrary || restoreOptions.includeSubEntries ||
        restoreOptions.includeSettings || restoreOptions.includeCredentials ||
        restoreOptions.includeCustomArtwork || restoreOptions.includeCachedCovers

    ModalBottomSheet(
        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        contentColor = TextPrimary,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 780.dp)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier.size(40.dp).clip(CircleShape).background(AccentGold.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(imageVector = Icons.Default.Archive, contentDescription = null, tint = AccentGold, modifier = Modifier.size(21.dp))
                    }
                    Column {
                        Text(text = "Backup & Restore", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text(text = "Modular .omnibk archives with SHA-256 verification", fontSize = 12.sp, color = TextSecondary)
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Close", tint = TextSecondary, modifier = Modifier.size(20.dp))
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("Backup", "Restore", "Repair").forEachIndexed { idx, label ->
                    val active = selectedTab == idx
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = !isProcessing) {
                                selectedTab = idx
                                localErrorMessage = null
                                localStatusMessage = null
                                BackupTaskManager.clearFeedback()
                            }
                            .padding(top = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(text = label, fontSize = 13.5.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = if (active) TextPrimary else TextMuted)
                        Spacer(modifier = Modifier.height(7.dp))
                        Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(if (active) AccentGold else Color.Transparent))
                    }
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

            BackupStatusBanner(
                context = context,
                isProcessing = isProcessing,
                isTaskRunning = taskState.isRunning,
                progress = taskState.progress,
                statusMessage = statusMessage,
                errorMessage = errorMessage
            )

            when (selectedTab) {
                0 -> BackupCreateTabContent(
                    createOptions = createOptions,
                    onCreateOptionsChange = { createOptions = it },
                    createCredentialsPassword = createCredentialsPassword,
                    onPasswordChange = { createCredentialsPassword = it },
                    showCreatePassword = showCreatePassword,
                    onToggleShowPassword = { showCreatePassword = !showCreatePassword },
                    isProcessing = isProcessing,
                    anyCreateSelected = anyCreateSelected,
                    onLaunchExport = { filename ->
                        localStatusMessage = null
                        BackupTaskManager.clearFeedback()
                        exportFileLauncher.launch(filename)
                    }
                )
                1 -> BackupRestoreTabContent(
                    context = context,
                    scope = scope,
                    isProcessing = isProcessing,
                    statusMessage = statusMessage,
                    selectedSourceName = selectedSourceName,
                    selectedRestoreUri = selectedRestoreUri,
                    selectedRestoreFile = selectedRestoreFile,
                    inspectedArchive = inspectedArchive,
                    restoreOptions = restoreOptions,
                    restoreMode = restoreMode,
                    showReplaceRestoreConfirm = showReplaceRestoreConfirm,
                    restoreCredentialsPassword = restoreCredentialsPassword,
                    showRestorePassword = showRestorePassword,
                    anyRestoreSelected = anyRestoreSelected,
                    onPickArchive = { inspectUriLauncher.launch(arrayOf("*/*")) },
                    onRestoreOptionsChange = { restoreOptions = it },
                    onRestoreCredentialsPasswordChange = { restoreCredentialsPassword = it },
                    onToggleShowRestorePassword = { showRestorePassword = !showRestorePassword },
                    onToggleRestoreMode = {
                        restoreMode = if (restoreMode == BackupRestoreMode.MERGE) BackupRestoreMode.REPLACE else BackupRestoreMode.MERGE
                    },
                    onRequestReplaceConfirm = { showReplaceRestoreConfirm = true },
                    onDismissReplaceConfirm = { showReplaceRestoreConfirm = false },
                    onBeginRestore = {
                        if (!isProcessing && (selectedRestoreUri != null || selectedRestoreFile != null)) {
                            localErrorMessage = null
                            localStatusMessage = null
                            BackupTaskManager.startRestore(
                                app = app,
                                sourceUri = selectedRestoreUri,
                                sourceFile = selectedRestoreFile,
                                options = restoreOptions,
                                credentialsPassword = restoreCredentialsPassword.takeIf { restoreOptions.includeCredentials },
                                restoreMode = restoreMode
                            )
                        }
                    },
                    onSetInspecting = { isInspecting = it },
                    onSetLocalStatus = { localStatusMessage = it },
                    onSetLocalError = { localErrorMessage = it },
                    onApplyInspection = ::applyInspection
                )
                else -> BackupRepairTabContent(
                    context = context,
                    app = app,
                    scope = scope,
                    isProcessing = isProcessing,
                    repairReport = repairReport,
                    isScanningRepair = isScanningRepair,
                    isDeduplicating = isDeduplicating,
                    readerCounts = readerCounts,
                    noteImageCount = noteImageCount,
                    clearHighlights = clearHighlights,
                    clearBookmarks = clearBookmarks,
                    clearSessions = clearSessions,
                    clearRules = clearRules,
                    clearPending = clearPending,
                    clearNoteImages = clearNoteImages,
                    isClearingReaderData = isClearingReaderData,
                    onRepairReportChange = { repairReport = it },
                    onSetScanningRepair = { isScanningRepair = it },
                    onSetDeduplicating = { isDeduplicating = it },
                    onSetLocalStatus = { localStatusMessage = it },
                    onSetLocalError = { localErrorMessage = it },
                    onRefreshReaderCounts = { refreshReaderDataCounts() },
                    onToggleHighlights = { clearHighlights = it },
                    onToggleBookmarks = { clearBookmarks = it },
                    onToggleSessions = { clearSessions = it },
                    onToggleRules = { clearRules = it },
                    onTogglePending = { clearPending = it },
                    onToggleNoteImages = { clearNoteImages = it },
                    onSetAllClearFlags = { next ->
                        clearHighlights = next
                        clearBookmarks = next
                        clearSessions = next
                        clearRules = next
                        clearPending = next
                        clearNoteImages = next
                    },
                    onRequestClearConfirm = { showClearConfirm = true }
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }

    if (showClearConfirm) {
        val selectedLabels = buildList {
            if (clearHighlights) add("highlights & notes")
            if (clearBookmarks) add("bookmarks")
            if (clearSessions) add("reading sessions")
            if (clearRules) add("text-replacement rules")
            if (clearPending) add("pending positions")
            if (clearNoteImages) add("note images")
        }
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = DarkSurfaceCard,
            title = { Text(text = "Delete Reader Data?", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "This permanently deletes all ${selectedLabels.joinToString(", ")}. Your library entries, groups, and local EPUB files will not be deleted.",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        isClearingReaderData = true
                        localErrorMessage = null
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    app.repository.clearReaderData(
                                        clearHighlightsAndNotes = clearHighlights,
                                        clearBookmarks = clearBookmarks,
                                        clearSessions = clearSessions,
                                        clearReplaceRules = clearRules,
                                        clearPendingPositions = clearPending
                                    )
                                    if (clearNoteImages) {
                                        val dir = File(context.filesDir, "reader_note_images")
                                        if (dir.exists()) dir.listFiles()?.forEach { runCatching { it.delete() } }
                                    }
                                }
                                refreshReaderDataCounts()
                                localStatusMessage = "Deleted selected reader data (${selectedLabels.joinToString(", ")})"
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                localErrorMessage = e.message ?: "Could not delete reader data"
                            } finally {
                                isClearingReaderData = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626), contentColor = Color.White)
                ) { Text("Delete Permanently", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }
}

@Composable
private fun BackupStatusBanner(
    context: Context,
    isProcessing: Boolean,
    isTaskRunning: Boolean,
    progress: Float?,
    statusMessage: String?,
    errorMessage: String?
) {
    if (isProcessing) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(DarkSurfaceElevated)
                .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = statusMessage ?: "Processing backup...", fontSize = 12.5.sp, color = TextPrimary)
                    if (isTaskRunning) {
                        Text(text = "You can close this sheet — it continues in the background.", fontSize = 11.sp, color = TextSecondary)
                    }
                }
                if (isTaskRunning) {
                    TextButton(onClick = { BackupTaskManager.cancelActiveTask(context) }) {
                        Text(text = "Cancel", color = Color(0xFFEF4444), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (isTaskRunning) {
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                        color = AccentGold,
                        trackColor = Color.White.copy(alpha = 0.1f)
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                        color = AccentGold,
                        trackColor = Color.White.copy(alpha = 0.1f)
                    )
                }
            }
        }
    } else if (errorMessage != null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFEF4444).copy(alpha = 0.14f))
                .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                .padding(14.dp)
        ) {
            Text(text = errorMessage, fontSize = 12.5.sp, color = Color(0xFFEF4444))
        }
    } else if (statusMessage != null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(AccentGold.copy(alpha = 0.14f))
                .border(1.dp, AccentGold.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null, tint = AccentGold, modifier = Modifier.size(18.dp))
            Text(text = statusMessage, fontSize = 12.5.sp, color = TextPrimary)
        }
    }
}

@Composable
internal fun PresetPill(label: String, isSelected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) AccentGold.copy(alpha = 0.16f) else DarkSurfaceElevated)
            .border(1.dp, if (isSelected) AccentGold else GlassBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(text = label, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = if (isSelected) AccentGold else TextSecondary)
    }
}

@Composable
internal fun BackupModuleList(
    options: BackupModuleOptions,
    inspection: BackupInspectionResult? = null,
    onChange: (BackupModuleOptions) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DarkSurfaceElevated)
            .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        BackupModuleRow(
            "Library & Categories",
            if (inspection != null) "${inspection.mediaCount} entries, ${inspection.categoryCount} categories" else "All tracked media entries, categories & sync queue",
            options.includeLibrary,
            inspection == null || (inspection.hasDatabase && (inspection.mediaCount > 0 || inspection.categoryCount > 0))
        ) { onChange(options.copy(includeLibrary = it)) }
        BackupModuleRow(
            "Episodes, Comics & Sub-Entries",
            if (inspection != null) "${inspection.episodeProgressCount} episodes, ${inspection.comicIssueCount} comics, ${inspection.subEntriesCount} notes/routes" else "Watched episodes, read issues, VN routes, books & quotes",
            options.includeSubEntries,
            inspection == null || (inspection.hasDatabase && (inspection.episodeProgressCount > 0 || inspection.comicIssueCount > 0 || inspection.subEntriesCount > 0))
        ) { onChange(options.copy(includeSubEntries = it)) }
        BackupModuleRow(
            "App Settings & Layouts",
            if (inspection != null) "${inspection.settingsCount} preference entries" else "Home builder, Hero banner, Details layout & appearance prefs",
            options.includeSettings,
            inspection == null || inspection.hasSettings
        ) { onChange(options.copy(includeSettings = it)) }
        BackupModuleRow(
            "Tracker Tokens & API Keys",
            if (inspection != null) "${inspection.credentialsCount} signed-in accounts / keys" else "Signed-in tracker sessions & API keys (stored separately)",
            options.includeCredentials,
            inspection == null || inspection.hasCredentials
        ) { onChange(options.copy(includeCredentials = it)) }
        BackupModuleRow(
            "Custom Cover & Banner Art",
            if (inspection != null) "${inspection.customArtworkCount} custom image files" else "Manual & custom entry artwork stored on device",
            options.includeCustomArtwork,
            inspection == null || inspection.customArtworkCount > 0
        ) { onChange(options.copy(includeCustomArtwork = it)) }
        BackupModuleRow(
            "Cached Artwork (Large)",
            if (inspection != null) "${inspection.cachedArtworkCount} cached cover files" else "Offline cached posters (increases archive size)",
            options.includeCachedCovers,
            inspection == null || inspection.cachedArtworkCount > 0
        ) { onChange(options.copy(includeCachedCovers = it)) }
    }
}

@Composable
private fun BackupModuleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) TextPrimary else TextSecondary.copy(alpha = 0.55f))
            Text(text = if (enabled) subtitle else "Not present in archive", fontSize = 11.5.sp, color = if (enabled) TextSecondary else TextSecondary.copy(alpha = 0.45f))
        }
        Switch(
            checked = checked && enabled,
            onCheckedChange = { if (enabled) onCheckedChange(it) },
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedThumbColor = AmoledBlack, checkedTrackColor = AccentGold, uncheckedThumbColor = TextSecondary, uncheckedTrackColor = DarkSurfaceCard)
        )
    }
}
