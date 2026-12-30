package com.omnitrack.app.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.backup.PendingEpubRelinkStore
import com.omnitrack.app.data.localbooks.LocalEpubScanner
import com.omnitrack.app.data.localbooks.MoonReaderSyncParser
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.LocalBooksSettings
import com.omnitrack.app.data.preferences.LocalEpubFolderConfig
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
fun LocalBooksSettingsScreen(
    onBack: () -> Unit,
    onOpenLocalBookPicker: () -> Unit = {},
    onOpenBackupImport: () -> Unit = {},
    onOpenGlobalNameReplacement: () -> Unit = {},
    onOpenReaderSettings: () -> Unit = {},
    onOpenAudiobookSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val prefManager = app.preferenceManager
    val repository = app.repository
    val scope = rememberCoroutineScope()

    val settings by prefManager.localBooksSettings.collectAsState(initial = LocalBooksSettings())
    val readerThemeSettings by prefManager.readerThemeSettings.collectAsState(
        initial = PreferenceManager.cachedReaderThemeSettings
    )
    val combineBooksAndNovels by prefManager.combineBooksAndNovels.collectAsState(initial = false)
    val scanState by LocalEpubScanner.scanState.collectAsState()
    val isScanning = scanState.isScanning
    var isSyncingMoon by remember { mutableStateOf(false) }
    var localStatusText by remember { mutableStateOf<String?>(null) }
    val statusText = if (scanState.isScanning) scanState.statusText else (localStatusText ?: scanState.statusText)
    var moonShelfCount by remember { mutableStateOf(0) }
    LaunchedEffect(context, scanState.isScanning, isSyncingMoon) {
        moonShelfCount = withContext(Dispatchers.IO) {
            runCatching { MoonReaderSyncParser.loadMoonShelfBooks(context).size }.getOrDefault(0)
        }
    }
    var pendingRelinkCount by remember { mutableStateOf(0) }
    var unlinkedLibraryBooksCount by remember { mutableStateOf(0) }
    var relinkingFolderId by remember { mutableStateOf<String?>(null) }
    var permissionRefreshNonce by remember { mutableStateOf(0) }
    var pendingRemoveFolder by remember { mutableStateOf<LocalEpubFolderConfig?>(null) }
    var showTutorialSheet by remember { mutableStateOf(false) }

    val folderAccessMap = remember(settings.folders, permissionRefreshNonce, scanState.isScanning) {
        settings.folders.associate { f ->
            f.id to LocalEpubScanner.hasFolderReadPermission(context, f.treeUri)
        }
    }
    val inaccessibleFolderCount = remember(folderAccessMap) { folderAccessMap.values.count { !it } }
    val accessibleFolders = remember(settings.folders, folderAccessMap) {
        settings.folders.filter { folderAccessMap[it.id] == true }
    }

    LaunchedEffect(settings.folders, scanState.isScanning, permissionRefreshNonce) {
        val pending = withContext(Dispatchers.IO) {
            runCatching { PendingEpubRelinkStore.loadEntries(context).size }.getOrDefault(0)
        }
        val unlinked = runCatching {
            repository.getAllMediaOnce().count { item ->
                val isBookType = item.mediaType == MediaType.BOOK ||
                    item.mediaType == MediaType.NOVEL ||
                    item.mediaType == MediaType.FANFICTION
                val isLocalOrigin = item.isCustomEntry ||
                    item.platform.equals("Local EPUB", ignoreCase = true) ||
                    item.platform.equals("WEB_NOVEL", ignoreCase = true)
                isBookType && isLocalOrigin && item.localEpubUri.isNullOrBlank()
            }
        }.getOrDefault(0)
        pendingRelinkCount = pending
        unlinkedLibraryBooksCount = maxOf(pending, unlinked)
    }

    fun extractFolderLabel(uri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
        val afterColon = docId.substringAfter(':', docId)
        return afterColon.ifBlank { uri.lastPathSegment ?: "EPUB Folder" }
    }

    fun scanSingleFolder(folder: LocalEpubFolderConfig, currentSettings: LocalBooksSettings) {
        localStatusText = null
        LocalEpubScanner.startScanFoldersInBackground(
            context = context,
            folders = listOf(folder),
            settings = currentSettings,
            repository = repository,
            prefManager = prefManager
        )
    }

    val addFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val replacingId = relinkingFolderId
        relinkingFolderId = null
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        permissionRefreshNonce++
        val existingTarget = replacingId?.let { id -> settings.folders.firstOrNull { it.id == id } }
        val newFolder = LocalEpubFolderConfig(
            id = existingTarget?.id ?: UUID.randomUUID().toString(),
            treeUri = uri.toString(),
            displayName = extractFolderLabel(uri),
            combineSeries = existingTarget?.combineSeries ?: true
        )
        scope.launch {
            var updatedSettings = settings
            prefManager.updateLocalBooksSettings { cur ->
                val withoutDup = cur.folders.filterNot { it.id == newFolder.id || it.treeUri == newFolder.treeUri }
                updatedSettings = cur.copy(folders = withoutDup + newFolder)
                updatedSettings
            }
            scanSingleFolder(newFolder, updatedSettings)
        }
    }

    val pickMoonFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val label = extractFolderLabel(uri)
        scope.launch {
            prefManager.updateLocalBooksSettings { cur ->
                cur.copy(moonSyncFolderUri = uri.toString(), moonSyncFolderName = label)
            }
            isSyncingMoon = true
            localStatusText = "Syncing Moon+ Reader Pro progress..."
            var syncErr: String? = null
            val res = runCatching {
                MoonReaderSyncParser.syncFromMoonFolder(context, uri.toString(), repository, prefManager)
            }.onFailure { syncErr = it.message }.getOrNull()
            if (res != null) {
                moonShelfCount = MoonReaderSyncParser.loadMoonShelfBooks(context).size
                prefManager.updateLocalBooksSettings { it.copy(moonLastSyncedMs = System.currentTimeMillis()) }
                localStatusText = "Synced: ${res.shelfBooksFound} Moon+ books \u00B7 ${res.matchedBooks} matched \u00B7 ${res.updatedEntries} updated"
            } else {
                localStatusText = syncErr?.takeIf { it.isNotBlank() }?.let { "Moon+ sync failed: $it" }
                    ?: "Moon+ sync failed — check folder permissions and try again"
            }
            isSyncingMoon = false
        }
    }

    val importMrproLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isSyncingMoon = true
            localStatusText = "Reading .mrpro backup..."
            val res = runCatching {
                MoonReaderSyncParser.syncFromMrproFile(context, uri, repository, prefManager)
            }.getOrNull()
            if (res != null) {
                moonShelfCount = MoonReaderSyncParser.loadMoonShelfBooks(context).size
                prefManager.updateLocalBooksSettings { it.copy(moonLastSyncedMs = System.currentTimeMillis()) }
                localStatusText = "Imported backup: ${res.shelfBooksFound} Moon+ books \u00B7 ${res.matchedBooks} matched \u00B7 ${res.updatedEntries} updated"
                Toast.makeText(context, localStatusText, Toast.LENGTH_SHORT).show()
            } else {
                localStatusText = "Could not read .mrpro backup"
            }
            isSyncingMoon = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        LocalBooksHeaderBar(
            hasFolders = settings.folders.isNotEmpty(),
            isScanning = isScanning,
            onBack = onBack,
            onShowTutorial = { showTutorialSheet = true },
            onRescanAll = {
                localStatusText = null
                LocalEpubScanner.startScanFoldersInBackground(
                    context = context,
                    folders = settings.folders,
                    settings = settings,
                    repository = repository,
                    prefManager = prefManager
                )
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp)
        ) {
            statusText?.let { msg ->
                Text(
                    text = msg,
                    color = AccentGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            }

            if (unlinkedLibraryBooksCount > 0 || inaccessibleFolderCount > 0) {
                LocalBooksRelinkBanner(
                    unlinkedLibraryBooksCount = unlinkedLibraryBooksCount,
                    inaccessibleFolderCount = inaccessibleFolderCount,
                    pendingRelinkCount = pendingRelinkCount,
                    hasAccessibleFolders = accessibleFolders.isNotEmpty(),
                    isScanning = isScanning,
                    onAutoRelinkNow = {
                        localStatusText = null
                        LocalEpubScanner.startScanFoldersInBackground(
                            context = context,
                            folders = accessibleFolders,
                            settings = settings,
                            repository = repository,
                            prefManager = prefManager
                        )
                    },
                    onPickBooksFolder = {
                        relinkingFolderId = settings.folders.firstOrNull { folderAccessMap[it.id] == false }?.id
                        addFolderLauncher.launch(null)
                    }
                )
            }

            LocalBooksBuiltInReaderSection(
                readerThemeSettings = readerThemeSettings,
                combineBooksAndNovels = combineBooksAndNovels,
                onOpenReaderSettings = onOpenReaderSettings,
                onOpenAudiobookSettings = onOpenAudiobookSettings,
                onOpenLocalBookPicker = onOpenLocalBookPicker,
                onOpenBackupImport = onOpenBackupImport,
                onOpenGlobalNameReplacement = onOpenGlobalNameReplacement,
                onToggleCombineBooksAndNovels = { enabled ->
                    scope.launch { prefManager.setCombineBooksAndNovels(enabled) }
                },
                onToggleBuiltInReaderDefault = { enabled ->
                    scope.launch {
                        prefManager.updateReaderThemeSettings { it.copy(useBuiltInReaderByDefault = enabled) }
                    }
                }
            )

            LocalBooksEpubFoldersSection(
                settings = settings,
                folderAccessMap = folderAccessMap,
                isScanning = isScanning,
                onRelinkFolder = { id ->
                    relinkingFolderId = id
                    addFolderLauncher.launch(null)
                },
                onSyncFolder = { folder -> scanSingleFolder(folder, settings) },
                onRequestRemoveFolder = { pendingRemoveFolder = it },
                onSetCombineSeries = { folder, combine ->
                    scope.launch {
                        var next = settings
                        prefManager.updateLocalBooksSettings { cur ->
                            next = cur.copy(
                                folders = cur.folders.map {
                                    if (it.id == folder.id) it.copy(combineSeries = combine) else it
                                }
                            )
                            next
                        }
                        scanSingleFolder(folder.copy(combineSeries = combine), next)
                    }
                },
                onAddFolder = { addFolderLauncher.launch(null) },
                onToggleAutoLinkOnlineMetadata = { on ->
                    scope.launch { prefManager.updateLocalBooksSettings { it.copy(autoLinkOnlineMetadata = on) } }
                }
            )

            LocalBooksMetadataMaintenanceSection(
                settings = settings,
                prefManager = prefManager,
                repository = repository,
                onStatusMessage = { msg ->
                    localStatusText = msg
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            LocalBooksMoonSyncSection(
                settings = settings,
                prefManager = prefManager,
                isSyncingMoon = isSyncingMoon,
                moonShelfCount = moonShelfCount,
                onSyncMoonNow = {
                    scope.launch {
                        isSyncingMoon = true
                        localStatusText = "Syncing Moon+ Reader Pro..."
                        var syncErr: String? = null
                        val res = runCatching {
                            MoonReaderSyncParser.syncFromMoonFolder(
                                context,
                                settings.moonSyncFolderUri!!,
                                repository,
                                prefManager
                            )
                        }.onFailure { syncErr = it.message }.getOrNull()
                        if (res != null) {
                            moonShelfCount = MoonReaderSyncParser.loadMoonShelfBooks(context).size
                            prefManager.updateLocalBooksSettings { it.copy(moonLastSyncedMs = System.currentTimeMillis()) }
                            localStatusText = "Synced: ${res.shelfBooksFound} Moon+ books \u00B7 ${res.matchedBooks} matched \u00B7 ${res.updatedEntries} updated"
                        } else {
                            localStatusText = syncErr?.takeIf { it.isNotBlank() }?.let { "Moon+ sync failed: $it" }
                                ?: "Moon+ sync failed — check folder permissions and try again"
                        }
                        isSyncingMoon = false
                    }
                },
                onPickMoonFolder = { pickMoonFolderLauncher.launch(null) },
                onImportMrpro = { importMrproLauncher.launch(arrayOf("*/*")) },
                onStatusMessage = { localStatusText = it },
                onUpdateSettings = { transform ->
                    scope.launch { prefManager.updateLocalBooksSettings(transform) }
                },
                onSetFilterByMoonShelf = { on ->
                    scope.launch { prefManager.setLocalEpubFilterByMoonShelf(on) }
                }
            )
        }
    }

    pendingRemoveFolder?.let { folder ->
        AlertDialog(
            onDismissRequest = { pendingRemoveFolder = null },
            containerColor = AmoledBlack,
            title = {
                Text(
                    text = "Remove \"${folder.displayName}\"?",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "This removes the folder from OmniTrack and clears its scanned local book index. Your EPUB files on device storage will not be deleted.",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRemoveFolder = null
                        scope.launch {
                            repository.deleteLocalEpubsForFolder(folder.id)
                            prefManager.updateLocalBooksSettings { cur ->
                                cur.copy(folders = cur.folders.filterNot { it.id == folder.id })
                            }
                            localStatusText = "Removed ${folder.displayName}"
                        }
                    }
                ) {
                    Text("Remove", color = Color(0xFFFCA5A5), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoveFolder = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showTutorialSheet) {
        MoonReaderTutorialSheet(
            onDismiss = {
                showTutorialSheet = false
                if (!settings.hasSeenLocalBooksTutorial) {
                    scope.launch { prefManager.updateLocalBooksSettings { it.copy(hasSeenLocalBooksTutorial = true) } }
                }
            },
            onDontShowAgain = {
                showTutorialSheet = false
                scope.launch { prefManager.updateLocalBooksSettings { it.copy(hasSeenLocalBooksTutorial = true) } }
            }
        )
    }
}
