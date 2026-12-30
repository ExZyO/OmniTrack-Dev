package com.omnitrack.app.ui.screens.reader

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.preferences.LocalBooksSettings
import com.omnitrack.app.data.preferences.LocalEpubFolderConfig
import com.omnitrack.app.data.reader.LocalBookTreeScanner
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.ScannedBookFile
import com.omnitrack.app.data.reader.ScannedBookFolder
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.util.DebugBreadcrumbLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLDecoder
import java.util.UUID

@Composable
fun LocalBookPickerScreen(
    onBack: () -> Unit,
    initialOnlyInBackup: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val prefManager = app.preferenceManager
    val repository = app.repository
    val scope = rememberCoroutineScope()

    val localBooksSettings by prefManager.localBooksSettings.collectAsState(initial = LocalBooksSettings())
    val importedBackupBookKeys by prefManager.importedBackupBookKeys.collectAsState(initial = emptySet())
    var onlyInBackup by remember(initialOnlyInBackup) { mutableStateOf(initialOnlyInBackup) }

    var activeFolderId by remember { mutableStateOf<String?>(null) }
    var activeFolderUri by remember { mutableStateOf<String?>(null) }
    var activeFolderName by remember { mutableStateOf<String?>(null) }
    var isScanning by remember { mutableStateOf(false) }
    var scannedFolders by remember { mutableStateOf<List<ScannedBookFolder>>(emptyList()) }
    var selectedUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    var searchQuery by remember { mutableStateOf("") }
    var showSortFilterDrawer by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(LocalBookSortMode.TIME) }
    val pickerListState = rememberLazyListState()
    var selectedFormats by remember { mutableStateOf(LocalBookTreeScanner.DEFAULT_SUPPORTED_EXTENSIONS) }
    var minSizeInput by remember { mutableStateOf("") }
    var minSizeInMb by remember { mutableStateOf(false) }
    var ignoreDuplicates by remember { mutableStateOf(true) }
    var importedUriSet by remember { mutableStateOf<Set<String>>(emptySet()) }
    var importedFileNameSet by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isImporting by remember { mutableStateOf(false) }
    var importProgressText by remember { mutableStateOf("") }
    var importProgressFraction by remember { mutableStateOf(0f) }

    LaunchedEffect(scannedFolders) {
        val (uris, names) = withContext(Dispatchers.IO) {
            val u = HashSet<String>()
            val n = HashSet<String>()
            fun recordUri(raw: String?) {
                val trimmed = raw?.trim().orEmpty()
                if (trimmed.isBlank()) return
                u.add(trimmed)
                runCatching { URLDecoder.decode(trimmed, "UTF-8") }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { decoded ->
                        u.add(decoded)
                        val tail = decoded.substringAfterLast('/').substringAfterLast(':').trim().lowercase()
                        if (tail.isNotBlank()) n.add(tail)
                    }
            }
            runCatching { repository.getAllLocalEpubsOnce() }.getOrDefault(emptyList()).forEach { row ->
                recordUri(row.uri)
                row.fileName.trim().lowercase().takeIf { it.isNotBlank() }?.let { n.add(it) }
            }
            runCatching { repository.getAllMediaOnce() }.getOrDefault(emptyList()).forEach { item ->
                recordUri(item.localEpubUri)
            }
            u to n
        }
        importedUriSet = uris
        importedFileNameSet = names
    }

    fun isFileAlreadyImported(file: ScannedBookFile): Boolean {
        if (file.uri in importedUriSet) return true
        val decoded = runCatching { URLDecoder.decode(file.uri, "UTF-8") }.getOrNull()
        if (decoded != null && decoded in importedUriSet) return true
        return file.fileName.trim().lowercase() in importedFileNameSet
    }

    BackHandler(enabled = isImporting) {
        Toast.makeText(context, "Adding books — please wait…", Toast.LENGTH_SHORT).show()
    }
    BackHandler(enabled = !isImporting && selectedUris.isNotEmpty()) {
        DebugBreadcrumbLog.record(
            category = "BACK",
            screen = "LocalBookPicker",
            action = "clear_selection",
            before = "selected=${selectedUris.size}",
            after = "selected=0"
        )
        selectedUris = emptySet()
    }

    fun extractFolderLabel(uri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
        val afterColon = docId.substringAfter(':', docId)
        return afterColon.ifBlank { uri.lastPathSegment ?: "Books Folder" }
    }

    fun scanFolder(treeUriStr: String, folderId: String, folderLabel: String) {
        activeFolderId = folderId
        activeFolderUri = treeUriStr
        activeFolderName = folderLabel
        isScanning = true
        scope.launch {
            scannedFolders = LocalBookTreeScanner.scanRootFolderTree(context, Uri.parse(treeUriStr))
            selectedUris = emptySet()
            isScanning = false
        }
    }

    LaunchedEffect(localBooksSettings.pickerFolderUri, localBooksSettings.folders) {
        if (activeFolderUri == null) {
            val savedPickerUri = localBooksSettings.pickerFolderUri?.takeIf { it.isNotBlank() }
            if (savedPickerUri != null) {
                val matchingFolder = localBooksSettings.folders.firstOrNull { it.treeUri == savedPickerUri }
                scanFolder(
                    savedPickerUri,
                    matchingFolder?.id ?: "local_picker",
                    matchingFolder?.displayName ?: localBooksSettings.pickerFolderName?.ifBlank { "Books Folder" } ?: "Books Folder"
                )
            } else if (localBooksSettings.folders.isNotEmpty()) {
                val first = localBooksSettings.folders.first()
                scanFolder(first.treeUri, first.id, first.displayName)
            }
        }
    }

    val pickFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val label = extractFolderLabel(uri)
        val uriStr = uri.toString()
        scope.launch {
            var resolvedFolderId = localBooksSettings.folders.firstOrNull { it.treeUri == uriStr }?.id
            prefManager.updateLocalBooksSettings { cur ->
                val existing = cur.folders.firstOrNull { it.treeUri == uriStr }
                val folderId = existing?.id ?: UUID.randomUUID().toString()
                resolvedFolderId = folderId
                val updatedFolders = if (existing != null) cur.folders else cur.folders + LocalEpubFolderConfig(id = folderId, treeUri = uriStr, displayName = label)
                cur.copy(folders = updatedFolders, pickerFolderUri = uriStr, pickerFolderName = existing?.displayName ?: label)
            }
            scanFolder(uriStr, resolvedFolderId ?: "local_picker", label)
        }
    }

    val availableFormats = remember(scannedFolders) {
        val discovered = scannedFolders.flatMap { it.files }.map { it.extension }.toSet()
        (linkedSetOf("epub", "txt", "md", "html", "fb2", "rtf") + discovered.sorted()).toList()
    }
    val minBytes = remember(minSizeInput, minSizeInMb) {
        val parsed = minSizeInput.trim().toDoubleOrNull() ?: 0.0
        if (parsed <= 0.0) 0L else if (minSizeInMb) (parsed * 1024.0 * 1024.0).toLong() else (parsed * 1024.0).toLong()
    }
    val backupStemSet = remember(importedBackupBookKeys) { ReaderAnnotationLocator.buildBackupStemSet(importedBackupBookKeys) }

    val filteredFolders = remember(
        scannedFolders, searchQuery, sortMode, selectedFormats, minBytes, ignoreDuplicates, onlyInBackup, importedBackupBookKeys, backupStemSet
    ) {
        filterAndSortBookFolders(
            scannedFolders = scannedFolders,
            searchQuery = searchQuery,
            sortMode = sortMode,
            selectedFormats = selectedFormats,
            minBytes = minBytes,
            ignoreDuplicates = ignoreDuplicates,
            onlyInBackup = onlyInBackup,
            importedBackupBookKeys = importedBackupBookKeys,
            backupStemSet = backupStemSet
        )
    }

    LaunchedEffect(sortMode, searchQuery, selectedFormats, onlyInBackup) {
        pickerListState.scrollToItem(0)
    }

    val allVisibleFiles = remember(filteredFolders) { filteredFolders.flatMap { it.files } }
    val flattenedRows = remember(filteredFolders, sortMode, importedUriSet, importedFileNameSet) {
        flattenPickerRows(filteredFolders, sortMode, ::isFileAlreadyImported)
    }
    val selectedVisibleFiles = remember(allVisibleFiles, selectedUris) {
        allVisibleFiles.filter { it.uri in selectedUris }
    }

    Box(modifier = modifier.fillMaxSize().background(AmoledBlack)) {
        Column(modifier = Modifier.fillMaxSize()) {
            LocalBookPickerHeaderAndSearch(
                isImporting = isImporting,
                searchQuery = searchQuery,
                showSortFilterDrawer = showSortFilterDrawer,
                activeFolderName = activeFolderName,
                onBack = onBack,
                onPickFolder = { pickFolderLauncher.launch(null) },
                onSearchQueryChange = { searchQuery = it },
                onSelectAll = { selectedUris = allVisibleFiles.map { it.uri }.toSet() },
                onSelectNone = { selectedUris = emptySet() },
                onToggleSortFilterDrawer = { showSortFilterDrawer = !showSortFilterDrawer }
            )

            LocalBookPickerFilterDrawer(
                visible = showSortFilterDrawer,
                sortMode = sortMode,
                availableFormats = availableFormats,
                selectedFormats = selectedFormats,
                minSizeInput = minSizeInput,
                minSizeInMb = minSizeInMb,
                ignoreDuplicates = ignoreDuplicates,
                importedBackupBookKeysCount = importedBackupBookKeys.size,
                onlyInBackup = onlyInBackup,
                onSelectSortMode = { sortMode = it },
                onToggleFormat = { ext -> selectedFormats = if (ext in selectedFormats) selectedFormats - ext else selectedFormats + ext },
                onMinSizeInputChange = { minSizeInput = it },
                onMinSizeInMbChange = { minSizeInMb = it },
                onIgnoreDuplicatesChange = { ignoreDuplicates = it },
                onOnlyInBackupChange = { onlyInBackup = it }
            )

            if (onlyInBackup && importedBackupBookKeys.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(horizontal = 18.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "Showing only books found in your imported backup", color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text(
                        text = "Show All",
                        color = AccentGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { onlyInBackup = false }.padding(start = 10.dp)
                    )
                }
            }

            LocalBookPickerBody(
                isScanning = isScanning,
                activeFolderUri = activeFolderUri,
                hasFilteredFolders = filteredFolders.isNotEmpty(),
                pickerListState = pickerListState,
                flattenedRows = flattenedRows,
                selectedUris = selectedUris,
                onPickFolder = { pickFolderLauncher.launch(null) },
                onToggleFolderSelection = { folder ->
                    val uris = folder.files.map { it.uri }.toSet()
                    selectedUris = if (uris.all { it in selectedUris }) selectedUris - uris else selectedUris + uris
                },
                onToggleFileSelection = { uri ->
                    selectedUris = if (uri in selectedUris) selectedUris - uri else selectedUris + uri
                }
            )
        }

        if (selectedVisibleFiles.isNotEmpty() || isImporting) {
            LocalBookPickerBottomBar(
                isImporting = isImporting,
                selectedCount = selectedVisibleFiles.size,
                importProgressText = importProgressText,
                importProgressFraction = importProgressFraction,
                onStartImport = {
                    val fId = activeFolderId ?: "local_picker"
                    val filesSnapshot = selectedVisibleFiles.toList()
                    val appCtx = context.applicationContext
                    isImporting = true
                    importProgressFraction = 0f
                    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                        val (created, imported) = runCatching {
                            LocalBookTreeScanner.importSelectedBooks(
                                context = appCtx,
                                rootFolderId = fId,
                                selectedFiles = filesSnapshot,
                                repository = repository,
                                onProgress = { cur, tot, name ->
                                    scope.launch {
                                        importProgressText = "Adding $cur / $tot · $name"
                                        importProgressFraction = if (tot > 0) cur.toFloat() / tot else 0f
                                    }
                                }
                            )
                        }.getOrDefault(0 to 0)
                        withContext(Dispatchers.Main) {
                            isImporting = false
                            Toast.makeText(
                                appCtx,
                                "Added $imported book${if (imported == 1) "" else "s"} ($created new title${if (created == 1) "" else "s"})",
                                Toast.LENGTH_SHORT
                            ).show()
                            onBack()
                        }
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}
