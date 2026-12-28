package com.omnitrack.app.ui.screens.reader

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.reader.BackupImportOptions
import com.omnitrack.app.data.reader.BackupImportResult
import com.omnitrack.app.data.reader.BackupScanSummary
import com.omnitrack.app.data.reader.ReaderBackupImporter
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen Reader Backup (.mrpro) Importer styled in pure OLED black + cinematic backdrop
 * with frameless selectable categories, crisp white controls, and automatic pending vaulting
 * for books not yet added to OmniTrack.
 */
internal fun shouldAutoOpenBackupPicker(
    autoOpenedPicker: Boolean,
    hasSelectedUri: Boolean,
    isImporting: Boolean,
    hasImportCompleted: Boolean
): Boolean = !autoOpenedPicker && !hasSelectedUri && !isImporting && !hasImportCompleted

@Composable
fun ReaderBackupImportScreen(
    onBack: () -> Unit,
    onImportMatchingEpubs: () -> Unit = {}
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val repository = app.repository
    val scope = rememberCoroutineScope()
    val numFmt = remember { NumberFormat.getIntegerInstance(Locale.US) }

    var selectedUriString by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedUri = remember(selectedUriString) { selectedUriString?.let(Uri::parse) }
    var hasImportCompleted by rememberSaveable { mutableStateOf(false) }
    var isScanning by remember { mutableStateOf(false) }
    var scanSummary by remember { mutableStateOf<BackupScanSummary?>(null) }
    var scanError by remember { mutableStateOf<String?>(null) }

    var options by remember { mutableStateOf(BackupImportOptions()) }

    val activeGlobalTasks by com.omnitrack.app.data.sync.GlobalSyncStatusManager.activeTasks.collectAsState()
    val activeReaderBackupTask = activeGlobalTasks.firstOrNull { it.id == "reader_backup_import" }
    val isImporting = activeReaderBackupTask != null
    val importStageText = activeReaderBackupTask?.detail ?: activeReaderBackupTask?.label ?: ""
    val importProgress = activeReaderBackupTask?.progress ?: 0f
    var importResult by remember { mutableStateOf<BackupImportResult?>(null) }
    var pendingAfterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    var notePhotosFolderStatus by remember { mutableStateOf<String?>(null) }

    val pickNotePhotosFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        runCatching {
            val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        notePhotosFolderStatus = "Folder granted — importing note photos..."
        scope.launch {
            val (healed, remaining) = ReaderBackupImporter.healAllInlineNoteImages(context, repository)
            notePhotosFolderStatus = when {
                healed > 0 && remaining == 0 -> "Imported $healed note photo(s) cleanly"
                healed > 0 -> "Imported $healed photo(s) ($remaining still in another folder)"
                remaining > 0 -> "Folder granted for import ($remaining existing photo(s) not in this folder)"
                else -> "Note photos folder linked — ready for import"
            }
        }
    }

    val imagePermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    val requestImagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        val action = pendingAfterPermission
        pendingAfterPermission = null
        action?.invoke()
    }

    fun runWithNoteImagePermissionIfNeeded(onProceed: () -> Unit) {
        val summary = scanSummary
        val needsPerm = options.importHighlights &&
            (summary?.noteImageRefsCount ?: 0) > 0 &&
            ContextCompat.checkSelfPermission(context, imagePermission) != PackageManager.PERMISSION_GRANTED
        if (needsPerm) {
            pendingAfterPermission = onProceed
            requestImagePermissionLauncher.launch(imagePermission)
        } else {
            onProceed()
        }
    }

    var autoOpenedPicker by rememberSaveable { mutableStateOf(false) }

    val pickBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            if (selectedUri == null && !isImporting && importResult == null && !hasImportCompleted) {
                onBack()
            }
            return@rememberLauncherForActivityResult
        }
        autoOpenedPicker = true
        hasImportCompleted = false
        selectedUriString = uri.toString()
        isScanning = true
        scanError = null
        scanSummary = null
        importResult = null
        scope.launch {
            runCatching {
                ReaderBackupImporter.inspectMrproBackup(context, uri, repository)
            }.onSuccess { summary ->
                scanSummary = summary
                isScanning = false
            }.onFailure { err ->
                scanError = err.message ?: "Could not read backup file"
                isScanning = false
            }
        }
    }

    LaunchedEffect(Unit) {
        if (shouldAutoOpenBackupPicker(
                autoOpenedPicker = autoOpenedPicker,
                hasSelectedUri = selectedUri != null,
                isImporting = isImporting,
                hasImportCompleted = hasImportCompleted
            )
        ) {
            autoOpenedPicker = true
            pickBackupLauncher.launch(arrayOf("*/*"))
        }
    }

    ReaderCinematicBackdrop(coverModel = null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding().displayCutoutPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }
                Text(
                    text = "Import Reader Data",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                // Frameless file picker row (no pill/box borders)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isScanning && !isImporting) {
                            pickBackupLauncher.launch(arrayOf("*/*"))
                        }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = scanSummary?.fileName ?: "Select .mrpro Backup File",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = when {
                                isScanning -> "Scanning backup archive…"
                                scanSummary != null -> {
                                    val s = scanSummary!!
                                    "${numFmt.format(s.totalBooksInBackup)} books found · ${numFmt.format(s.matchedBooksInLibrary)} matched in Library"
                                }
                                else -> "Imports bookmarks, highlights, notes, history, positions, and rules"
                            },
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        text = if (selectedUri == null) "Browse" else "Change File",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp)
                    )
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

                if (isScanning) {
                    Spacer(Modifier.height(24.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Inspecting backup…", color = Color.White, fontSize = 14.sp)
                    }
                }

                scanError?.let { err ->
                    Spacer(Modifier.height(14.dp))
                    Text(text = err, color = Color.White, fontSize = 13.sp)
                }

                val summary = scanSummary
                if (summary != null) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "SELECT DATA TO IMPORT",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.9.sp
                    )
                    Spacer(Modifier.height(6.dp))

                    ImportCategoryRow(
                        title = "Bookmarks",
                        countLabel = numFmt.format(summary.bookmarksCount),
                        subtitle = "Exact chapter and scroll positions across your books",
                        checked = options.importBookmarks,
                        onToggle = { options = options.copy(importBookmarks = !options.importBookmarks) }
                    )
                    ImportCategoryRow(
                        title = "Highlights & Notes",
                        countLabel = numFmt.format(summary.highlightsCount),
                        subtitle = "Preserves highlight colors, underline/strike styles, and written notes",
                        checked = options.importHighlights,
                        onToggle = { options = options.copy(importHighlights = !options.importHighlights) }
                    )
                    if (options.importHighlights && summary.noteImageRefsCount > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { pickNotePhotosFolderLauncher.launch(null) }
                                .padding(start = 32.dp, top = 8.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "Locate Note Photos Folder (${summary.noteImageRefsCount} photo refs)",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = notePhotosFolderStatus
                                        ?: "Grant access to your photo folder (e.g. backgrounds in Internal Storage) so note images load instead of links",
                                    color = Color.White.copy(alpha = 0.68f),
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp
                                )
                            }
                            Text(
                                text = "Choose",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    }
                    ImportCategoryRow(
                        title = "Daily Reading History",
                        countLabel = "${numFmt.format(summary.sessionBooksCount)} books",
                        subtitle = "Total reading hours, daily sessions, reading speed, and completion %",
                        checked = options.importSessions,
                        onToggle = { options = options.copy(importSessions = !options.importSessions) }
                    )
                    ImportCategoryRow(
                        title = "Reading Positions",
                        countLabel = numFmt.format(summary.positionsCount),
                        subtitle = "Last read chapter and position per book",
                        checked = options.importPositions,
                        onToggle = { options = options.copy(importPositions = !options.importPositions) }
                    )

                    if (options.importPositions) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    options = options.copy(onlyUpdateIfFurtherAhead = !options.onlyUpdateIfFurtherAhead)
                                }
                                .padding(start = 32.dp, top = 8.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Only update if further ahead",
                                color = Color.White,
                                fontSize = 13.sp
                            )
                            Switch(
                                checked = options.onlyUpdateIfFurtherAhead,
                                onCheckedChange = {
                                    options = options.copy(onlyUpdateIfFurtherAhead = it)
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.Black,
                                    checkedTrackColor = Color.White,
                                    uncheckedThumbColor = Color.White,
                                    uncheckedTrackColor = Color.White.copy(alpha = 0.22f)
                                )
                            )
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                    }

                    ImportCategoryRow(
                        title = "Name Replacement Rules",
                        countLabel = "${numFmt.format(summary.replaceRulesCount)} rules",
                        subtitle = "Imports both Global and Per-Book text replacement rules",
                        checked = options.importReplaceRules,
                        onToggle = { options = options.copy(importReplaceRules = !options.importReplaceRules) }
                    )
                    ImportCategoryRow(
                        title = "Pronunciation Filters",
                        countLabel = "${numFmt.format(summary.ttsFiltersCount)} rules",
                        subtitle = "Saved cleanly so they are ready for Read Aloud",
                        checked = options.importTtsFilters,
                        onToggle = { options = options.copy(importTtsFilters = !options.importTtsFilters) }
                    )

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Books not yet in your Library are saved quietly by filename and will auto-attach the moment you add those EPUBs.",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }

                if (isImporting) {
                    Spacer(Modifier.height(18.dp))
                    Text(importStageText, color = Color.White, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { importProgress },
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.2f),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                importResult?.let { res ->
                    Spacer(Modifier.height(18.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    Spacer(Modifier.height(12.dp))
                    Text("Import Complete", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${numFmt.format(res.matchedBooksUpdated)} Library books updated · ${numFmt.format(res.pendingBooksSaved)} saved for auto-attach\n" +
                            "${numFmt.format(res.bookmarksImported)} bookmarks · ${numFmt.format(res.highlightsImported)} highlights & notes · ${numFmt.format(res.sessionsImported)} daily sessions\n" +
                            "${numFmt.format(res.replaceRulesImported)} name rules · ${numFmt.format(res.ttsFiltersImported)} pronunciation filters",
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }
            }

            if (scanSummary != null && !isImporting) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.94f))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .clickable {
                                val targetUri = selectedUri
                                if (targetUri != null && importResult == null && !isImporting) {
                                    // Vault bookmarks/highlights/positions/sessions in an app-scoped background task
                                    // so you can leave the screen or pick EPUBs without cancelling the import.
                                    runWithNoteImagePermissionIfNeeded {
                                        val appCtx = context.applicationContext
                                        val chosenOptions = options
                                        com.omnitrack.app.data.sync.GlobalSyncStatusManager.launchTask(
                                            id = "reader_backup_import",
                                            label = "Importing Reader Backup",
                                            initialDetail = "Reading backup...",
                                            toastContext = appCtx
                                        ) { onProgress ->
                                            val res = ReaderBackupImporter.executeImport(
                                                context = appCtx,
                                                uri = targetUri,
                                                options = chosenOptions,
                                                repository = repository,
                                                onProgress = { msg, frac -> onProgress(msg, frac) }
                                            )
                                            withContext(Dispatchers.Main) {
                                                hasImportCompleted = true
                                                autoOpenedPicker = true
                                                importResult = res
                                            }
                                            com.omnitrack.app.data.sync.GlobalSyncResult(
                                                taskId = "reader_backup_import",
                                                message = "Reader backup imported (${res.bookmarksImported} bookmarks, ${res.highlightsImported} highlights)"
                                            )
                                        }
                                        autoOpenedPicker = true
                                        hasImportCompleted = true
                                        onImportMatchingEpubs()
                                    }
                                } else {
                                    onImportMatchingEpubs()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Import Matching EPUBs From Folder",
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .clickable {
                                val targetUri = selectedUri ?: return@clickable
                                runWithNoteImagePermissionIfNeeded {
                                    autoOpenedPicker = true
                                    hasImportCompleted = true
                                    importResult = null
                                    val appCtx = context.applicationContext
                                    val chosenOptions = options
                                    com.omnitrack.app.data.sync.GlobalSyncStatusManager.launchTask(
                                        id = "reader_backup_import",
                                        label = "Importing Reader Backup",
                                        initialDetail = "Reading backup...",
                                        toastContext = appCtx
                                    ) { onProgress ->
                                        val res = ReaderBackupImporter.executeImport(
                                            context = appCtx,
                                            uri = targetUri,
                                            options = chosenOptions,
                                            repository = repository,
                                            onProgress = { msg, frac -> onProgress(msg, frac) }
                                        )
                                        withContext(Dispatchers.Main) {
                                            hasImportCompleted = true
                                            autoOpenedPicker = true
                                            importResult = res
                                        }
                                        com.omnitrack.app.data.sync.GlobalSyncResult(
                                            taskId = "reader_backup_import",
                                            message = "Reader data imported (${res.bookmarksImported} bookmarks, ${res.highlightsImported} highlights)"
                                        )
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Import Selected Data",
                            color = Color.Black,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportCategoryRow(
    title: String,
    countLabel: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (checked) Color.White else Color.Transparent)
                .border(1.5.dp, Color.White, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(countLabel, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
}
