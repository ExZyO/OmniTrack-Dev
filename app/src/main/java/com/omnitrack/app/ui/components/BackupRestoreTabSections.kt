package com.omnitrack.app.ui.components

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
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
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun BackupRestoreTabContent(
    context: Context,
    scope: CoroutineScope,
    isProcessing: Boolean,
    statusMessage: String?,
    selectedSourceName: String?,
    selectedRestoreUri: Uri?,
    selectedRestoreFile: File?,
    inspectedArchive: BackupInspectionResult?,
    restoreOptions: BackupModuleOptions,
    restoreMode: BackupRestoreMode,
    showReplaceRestoreConfirm: Boolean,
    restoreCredentialsPassword: String,
    showRestorePassword: Boolean,
    anyRestoreSelected: Boolean,
    onPickArchive: () -> Unit,
    onRestoreOptionsChange: (BackupModuleOptions) -> Unit,
    onRestoreCredentialsPasswordChange: (String) -> Unit,
    onToggleShowRestorePassword: () -> Unit,
    onToggleRestoreMode: () -> Unit,
    onRequestReplaceConfirm: () -> Unit,
    onDismissReplaceConfirm: () -> Unit,
    onBeginRestore: () -> Unit,
    onSetInspecting: (Boolean) -> Unit,
    onSetLocalStatus: (String?) -> Unit,
    onSetLocalError: (String?) -> Unit,
    onApplyInspection: (String, Uri?, File?, BackupInspectionResult) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DarkSurfaceElevated)
            .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
            .clickable(enabled = !isProcessing, onClick = onPickArchive)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Default.CloudDownload,
            contentDescription = null,
            tint = AccentGold,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = "Pick .omnibk File", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Text(text = "Inspect contents first, then choose which modules to restore", fontSize = 11.5.sp, color = TextSecondary)
        }
    }

    inspectedArchive?.takeIf { it.valid }?.let { info ->
        val formattedDate = if (info.createdAt > 0L) {
            SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault()).format(Date(info.createdAt))
        } else "Unknown date"

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(DarkSurfaceCard)
                .border(1.dp, AccentGold.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = selectedSourceName ?: "Selected Archive",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${info.device.ifBlank { "Device" }} • v${info.appVersion.ifBlank { "?" }} • $formattedDate",
                fontSize = 11.5.sp,
                color = TextSecondary
            )
            Text(
                text = "${info.mediaCount} items • ${info.episodeProgressCount + info.comicIssueCount + info.subEntriesCount} sub-entries • ${info.settingsCount} prefs • ${info.credentialsCount} keys • ${info.customArtworkCount + info.cachedArtworkCount} artwork files",
                fontSize = 11.sp,
                color = AccentGold
            )
        }

        BackupModuleList(options = restoreOptions, inspection = info, onChange = onRestoreOptionsChange)

        if (info.credentialsRequirePassword && restoreOptions.includeCredentials) {
            OutlinedTextField(
                value = restoreCredentialsPassword,
                onValueChange = onRestoreCredentialsPasswordChange,
                label = { Text("Backup Password for Credentials", fontSize = 12.sp) },
                placeholder = { Text("Enter password set during backup", fontSize = 12.sp) },
                singleLine = true,
                visualTransformation = if (showRestorePassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = onToggleShowRestorePassword) {
                        Icon(
                            imageVector = if (showRestorePassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (showRestorePassword) "Hide password" else "Show password",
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
        }

        TextButton(
            onClick = onToggleRestoreMode,
            enabled = !isProcessing,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (restoreMode == BackupRestoreMode.MERGE) "Restore mode: Merge into this library" else "Restore mode: Replace selected data",
                color = if (restoreMode == BackupRestoreMode.MERGE) AccentJade else TextPrimary,
                fontSize = 13.sp
            )
        }

        Button(
            onClick = {
                if (!isProcessing && (selectedRestoreUri != null || selectedRestoreFile != null)) {
                    if (restoreMode == BackupRestoreMode.REPLACE) onRequestReplaceConfirm() else onBeginRestore()
                }
            },
            enabled = !isProcessing && anyRestoreSelected &&
                (!info.credentialsRequirePassword || !restoreOptions.includeCredentials || restoreCredentialsPassword.isNotBlank()),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack)
        ) {
            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = "Restore Selected Modules", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }

        if (showReplaceRestoreConfirm) {
            AlertDialog(
                onDismissRequest = onDismissReplaceConfirm,
                title = { Text("Replace selected data?") },
                text = { Text("This clears the selected data in this app before restoring the backup. Data in unchecked modules stays in place.") },
                confirmButton = {
                    TextButton(onClick = { onDismissReplaceConfirm(); onBeginRestore() }) { Text("Replace") }
                },
                dismissButton = {
                    TextButton(onClick = onDismissReplaceConfirm) { Text("Cancel") }
                }
            )
        }
    }

    var existingBackups by remember { mutableStateOf<List<File>>(emptyList()) }
    LaunchedEffect(context, statusMessage) {
        existingBackups = withContext(Dispatchers.IO) {
            val backupsDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "backups")
            backupsDir.listFiles()
                ?.filter { it.extension == "omnibk" }
                ?.sortedByDescending { it.lastModified() }
                ?: emptyList()
        }
    }

    if (existingBackups.isNotEmpty()) {
        Text(
            text = "DEVICE BACKUP ARCHIVES (${existingBackups.size})",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary,
            letterSpacing = 1.2.sp,
            modifier = Modifier.padding(top = 4.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            existingBackups.take(5).forEach { file ->
                val isSelectedFile = selectedRestoreFile?.absolutePath == file.absolutePath
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(DarkSurfaceElevated)
                        .border(1.dp, if (isSelectedFile) AccentGold else GlassBorder, RoundedCornerShape(10.dp))
                        .clickable(enabled = !isProcessing) {
                            onSetInspecting(true)
                            onSetLocalError(null)
                            onSetLocalStatus("Inspecting ${file.name}...")
                            scope.launch {
                                try {
                                    val inspection = withContext(Dispatchers.IO) {
                                        file.inputStream().use { stream ->
                                            OmniBackupManager.inspectBackup(stream, file.name, file.length())
                                        }
                                    }
                                    onApplyInspection(file.name, null, file, inspection)
                                    onSetLocalStatus(null)
                                } catch (e: Exception) {
                                    if (e is CancellationException) throw e
                                    onSetLocalError(e.message ?: "Could not inspect ${file.name}")
                                    onSetLocalStatus(null)
                                } finally {
                                    onSetInspecting(false)
                                }
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = file.name, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                        Text(
                            text = "${(file.length() / 1024).coerceAtLeast(1)} KB • Tap to inspect & select modules",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Icon(imageVector = Icons.Default.Security, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
internal fun BackupRepairTabContent(
    context: Context,
    app: OmniTrackApplication,
    scope: CoroutineScope,
    isProcessing: Boolean,
    repairReport: LibraryRepairReport?,
    isScanningRepair: Boolean,
    isDeduplicating: Boolean,
    readerCounts: MediaRepository.ReaderDataCounts?,
    noteImageCount: Int,
    clearHighlights: Boolean,
    clearBookmarks: Boolean,
    clearSessions: Boolean,
    clearRules: Boolean,
    clearPending: Boolean,
    clearNoteImages: Boolean,
    isClearingReaderData: Boolean,
    onRepairReportChange: (LibraryRepairReport?) -> Unit,
    onSetScanningRepair: (Boolean) -> Unit,
    onSetDeduplicating: (Boolean) -> Unit,
    onSetLocalStatus: (String?) -> Unit,
    onSetLocalError: (String?) -> Unit,
    onRefreshReaderCounts: suspend () -> Unit,
    onToggleHighlights: (Boolean) -> Unit,
    onToggleBookmarks: (Boolean) -> Unit,
    onToggleSessions: (Boolean) -> Unit,
    onToggleRules: (Boolean) -> Unit,
    onTogglePending: (Boolean) -> Unit,
    onToggleNoteImages: (Boolean) -> Unit,
    onSetAllClearFlags: (Boolean) -> Unit,
    onRequestClearConfirm: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Safe Maintenance Guarantee: Custom entries, custom titles, and all existing cover/banner files remain 100% untouched.",
            color = AccentJade,
            fontSize = 12.sp,
            lineHeight = 16.sp
        )
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

        if (isScanningRepair && repairReport == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Text("Scanning library database & local artwork...", color = TextSecondary, fontSize = 13.sp)
            }
        } else if (repairReport != null) {
            RepairDiagnosticRow("Library & Custom Protection", "${repairReport.totalMediaCount} items (${repairReport.protectedCustomEntries} custom protected)", true)
            RepairDiagnosticRow("Orphaned Sub-Entries", if (repairReport.orphanedSubEntriesCount == 0) "Clean (0)" else "${repairReport.orphanedSubEntriesCount} orphaned rows", repairReport.orphanedSubEntriesCount == 0)
            RepairDiagnosticRow("Missing Local Artwork Links", if (repairReport.brokenLocalArtworkPathsCount == 0) "Valid (0 broken)" else "${repairReport.brokenLocalArtworkPathsCount} broken file links", repairReport.brokenLocalArtworkPathsCount == 0)
            RepairDiagnosticRow("Stale Cross-Medium Groups", if (repairReport.staleCrossMediumGroupsCount == 0) "Clean (0)" else "${repairReport.staleCrossMediumGroupsCount} singletons", repairReport.staleCrossMediumGroupsCount == 0)
            RepairDiagnosticRow("Local EPUB Attachments", if (repairReport.unindexedLocalEpubLinksCount == 0) "Linked (0 missing)" else "${repairReport.unindexedLocalEpubLinksCount} missing attachment(s)", repairReport.unindexedLocalEpubLinksCount == 0)
            RepairDiagnosticRow("SQLite Database Integrity", if (repairReport.sqliteIntegrityOk) "Healthy (${repairReport.sqliteIntegrityDetail})" else repairReport.sqliteIntegrityDetail, repairReport.sqliteIntegrityOk)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    if (!isScanningRepair && !isProcessing) {
                        onSetScanningRepair(true)
                        onSetLocalError(null)
                        onSetLocalStatus(null)
                        scope.launch {
                            onRepairReportChange(runCatching { LibraryRepairEngine.scan(context, app.database) }.getOrNull())
                            onSetScanningRepair(false)
                        }
                    }
                },
                enabled = !isScanningRepair && !isProcessing,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(0.8.dp, GlassBorder),
                modifier = Modifier.weight(1f).height(46.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Scan Library", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }

            var showSafeRepairConfirm by remember { mutableStateOf(false) }
            Button(
                onClick = { if (!isScanningRepair && !isProcessing) showSafeRepairConfirm = true },
                enabled = !isScanningRepair && !isProcessing,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                modifier = Modifier.weight(1.2f).height(46.dp)
            ) {
                Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Run Safe Repair", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            if (showSafeRepairConfirm) {
                AlertDialog(
                    onDismissRequest = { showSafeRepairConfirm = false },
                    containerColor = AmoledBlack,
                    titleContentColor = TextPrimary,
                    textContentColor = TextSecondary,
                    title = { Text("Run Safe Library Repair?") },
                    text = {
                        Text("This cleans orphaned sub-entries, removes broken links to deleted artwork files, removes single-item cross-medium links, and reattaches missing Local EPUB entries. Your custom entries and existing files stay untouched.")
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showSafeRepairConfirm = false
                                onSetLocalError(null)
                                onSetLocalStatus(null)
                                BackupTaskManager.startSafeRepair(app)
                            }
                        ) { Text("Run Repair", color = AccentGold) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showSafeRepairConfirm = false }) { Text("Cancel", color = TextSecondary) }
                    }
                )
            }
        }

        OutlinedButton(
            onClick = {
                if (!isDeduplicating && !isScanningRepair && !isProcessing) {
                    onSetDeduplicating(true)
                    onSetLocalError(null)
                    onSetLocalStatus("Cleaning duplicate reader data...")
                    scope.launch {
                        val res = withContext(Dispatchers.IO) { runCatching { app.repository.deduplicateAllReaderData() }.getOrNull() }
                        onRefreshReaderCounts()
                        onSetDeduplicating(false)
                        if (res == null) {
                            onSetLocalStatus(null)
                            onSetLocalError("Could not clean duplicate reader data")
                            AppLogger.e("BackupRepair", "Could not clean duplicate reader data")
                        } else {
                            val msg = if (res.totalRemoved == 0) {
                                "No duplicate reader rows found"
                            } else {
                                "Removed ${res.totalRemoved} duplicates (${res.highlightsRemoved} highlights, ${res.bookmarksRemoved} bookmarks, ${res.sessionsRemoved} sessions, ${res.replaceRulesRemoved} rules)"
                            }
                            onSetLocalStatus(msg)
                            AppLogger.i("BackupRepair", msg)
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            enabled = !isDeduplicating && !isScanningRepair && !isProcessing,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(0.8.dp, GlassBorder),
            modifier = Modifier.fillMaxWidth().height(44.dp)
        ) {
            Text(
                text = if (isDeduplicating) "Cleaning duplicate reader data..." else "Clean Duplicate Reader Data",
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        BackupReaderModularSection(
            context = context,
            app = app,
            scope = scope,
            isBusy = isProcessing || isScanningRepair || isDeduplicating || isClearingReaderData,
            onSetLocalStatus = onSetLocalStatus,
            onSetLocalError = onSetLocalError,
            onRefreshReaderCounts = onRefreshReaderCounts
        )

        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        Text(text = "CLEAR READER DATA", fontSize = 11.sp, fontWeight = FontWeight.Black, color = Color(0xFFF87171), letterSpacing = 1.1.sp)
        Text(
            text = "Deleting books or groups keeps reader data separate. Use this to wipe selected reader data (for example before a clean re-import).",
            fontSize = 11.5.sp,
            color = TextSecondary,
            lineHeight = 16.sp
        )
        val allClearSelected = clearHighlights && clearBookmarks && clearSessions && clearRules && clearPending && clearNoteImages
        val anyClearSelected = clearHighlights || clearBookmarks || clearSessions || clearRules || clearPending || clearNoteImages

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { onSetAllClearFlags(!allClearSelected) }) {
                Text(text = if (allClearSelected) "Select None" else "Select All", fontSize = 12.sp, color = AccentGold)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(DarkSurfaceElevated)
                .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            ClearReaderCheckRow("Highlights & Notes", readerCounts?.highlightsCount, clearHighlights, onToggleHighlights)
            ClearReaderCheckRow("Bookmarks", readerCounts?.bookmarksCount, clearBookmarks, onToggleBookmarks)
            ClearReaderCheckRow("Reading Sessions & History", readerCounts?.sessionsCount, clearSessions, onToggleSessions)
            ClearReaderCheckRow("Text-Replacement Rules", readerCounts?.replaceRulesCount, clearRules, onToggleRules)
            ClearReaderCheckRow("Pending Reading Positions", readerCounts?.pendingPositionsCount, clearPending, onTogglePending)
            ClearReaderCheckRow("Attached Note Images", noteImageCount, clearNoteImages, onToggleNoteImages)
        }

        Button(
            onClick = onRequestClearConfirm,
            enabled = anyClearSelected && !isClearingReaderData && !isProcessing,
            shape = RoundedCornerShape(8.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626), contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().height(46.dp)
        ) {
            Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = if (isClearingReaderData) "Deleting…" else "Delete Selected Reader Data", fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ClearReaderCheckRow(
    label: String,
    count: Int?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(checkedColor = Color(0xFFDC2626), uncheckedColor = TextSecondary, checkmarkColor = Color.White)
        )
        Text(text = label, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(text = count?.toString() ?: "—", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(end = 8.dp))
    }
}

@Composable
private fun RepairDiagnosticRow(label: String, value: String, ok: Boolean) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(text = value, color = if (ok) AccentJade else AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
    }
}
