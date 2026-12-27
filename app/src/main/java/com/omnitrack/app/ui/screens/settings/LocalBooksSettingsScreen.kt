package com.omnitrack.app.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import com.omnitrack.app.data.localbooks.LocalEpubScanner
import com.omnitrack.app.data.localbooks.MoonReaderSyncParser
import com.omnitrack.app.data.preferences.LocalBooksSettings
import com.omnitrack.app.data.preferences.LocalEpubFolderConfig
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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
    val scanState by LocalEpubScanner.scanState.collectAsState()
    val isScanning = scanState.isScanning
    var isSyncingMoon by remember { mutableStateOf(false) }
    var localStatusText by remember { mutableStateOf<String?>(null) }
    val statusText = if (scanState.isScanning) scanState.statusText else (localStatusText ?: scanState.statusText)
    var moonShelfCount by remember { mutableStateOf(MoonReaderSyncParser.loadMoonShelfBooks(context).size) }
    var pendingRelinkCount by remember { mutableStateOf(0) }
    var unlinkedLibraryBooksCount by remember { mutableStateOf(0) }
    var relinkingFolderId by remember { mutableStateOf<String?>(null) }
    var permissionRefreshNonce by remember { mutableStateOf(0) }

    val folderAccessMap = remember(settings.folders, permissionRefreshNonce, scanState.isScanning) {
        settings.folders.associate { f ->
            f.id to LocalEpubScanner.hasFolderReadPermission(context, f.treeUri)
        }
    }
    val inaccessibleFolderCount = remember(folderAccessMap) {
        folderAccessMap.values.count { !it }
    }
    val accessibleFolders = remember(settings.folders, folderAccessMap) {
        settings.folders.filter { folderAccessMap[it.id] == true }
    }

    LaunchedEffect(settings.folders, scanState.isScanning, permissionRefreshNonce) {
        val pending = com.omnitrack.app.data.backup.PendingEpubRelinkStore.loadEntries(context).size
        val unlinked = runCatching {
            val allMedia = repository.getAllMediaOnce()
            allMedia.count { item ->
                val isBookType = item.mediaType == com.omnitrack.app.data.model.MediaType.BOOK ||
                    item.mediaType == com.omnitrack.app.data.model.MediaType.NOVEL ||
                    item.mediaType == com.omnitrack.app.data.model.MediaType.FANFICTION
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
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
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
                val withoutDup = cur.folders.filterNot {
                    it.id == newFolder.id || it.treeUri == newFolder.treeUri
                }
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
            val res = runCatching {
                MoonReaderSyncParser.syncFromMoonFolder(context, uri.toString(), repository, prefManager)
            }.getOrNull()
            if (res != null) {
                moonShelfCount = MoonReaderSyncParser.loadMoonShelfBooks(context).size
                prefManager.updateLocalBooksSettings { it.copy(moonLastSyncedMs = System.currentTimeMillis()) }
                localStatusText = "Synced: ${res.shelfBooksFound} Moon+ books \u00B7 ${res.matchedBooks} matched \u00B7 ${res.updatedEntries} updated"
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

    var showTutorialSheet by remember { mutableStateOf(false) }
    var checkedFirstTutorial by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!checkedFirstTutorial) {
            checkedFirstTutorial = true
            val actual = runCatching { prefManager.localBooksSettings.first() }.getOrNull()
            if (actual != null && !actual.hasSeenLocalBooksTutorial) {
                showTutorialSheet = true
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Text(
                text = "Local Books & Moon+",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { showTutorialSheet = true }) {
                Icon(
                    Icons.Default.HelpOutline,
                    contentDescription = "Setup Guide",
                    tint = TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
            if (settings.folders.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable(enabled = !isScanning) {
                            localStatusText = null
                            LocalEpubScanner.startScanFoldersInBackground(
                                context = context,
                                folders = settings.folders,
                                settings = settings,
                                repository = repository,
                                prefManager = prefManager
                            )
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    } else {
                        Text("Rescan", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF141417))
                        .border(0.75.dp, AccentGold.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val headline = when {
                        unlinkedLibraryBooksCount > 0 && inaccessibleFolderCount > 0 ->
                            "$unlinkedLibraryBooksCount restored book${if (unlinkedLibraryBooksCount == 1) "" else "s"} need folder access to relink"
                        unlinkedLibraryBooksCount > 0 ->
                            "$unlinkedLibraryBooksCount unlinked book${if (unlinkedLibraryBooksCount == 1) "" else "s"} ready to auto-relink"
                        else ->
                            "$inaccessibleFolderCount saved folder${if (inaccessibleFolderCount == 1) "" else "s"} need access on this device"
                    }
                    Text(
                        text = headline,
                        color = TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Pick your Books folder to reconnect EPUBs with your saved progress, bookmarks, and notes. Books not on this device stay safely in your Library untouched.",
                        color = TextSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (accessibleFolders.isNotEmpty() && pendingRelinkCount > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(AccentGold)
                                    .clickable(enabled = !isScanning) {
                                        localStatusText = null
                                        LocalEpubScanner.startScanFoldersInBackground(
                                            context = context,
                                            folders = accessibleFolders,
                                            settings = settings,
                                            repository = repository,
                                            prefManager = prefManager
                                        )
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = "Auto-Relink Now",
                                    color = AmoledBlack,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (accessibleFolders.isNotEmpty() && pendingRelinkCount > 0) Color.White.copy(alpha = 0.08f)
                                    else AccentGold
                                )
                                .clickable(enabled = !isScanning) {
                                    relinkingFolderId = settings.folders.firstOrNull { folderAccessMap[it.id] == false }?.id
                                    addFolderLauncher.launch(null)
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "Pick Books Folder",
                                color = if (accessibleFolders.isNotEmpty() && pendingRelinkCount > 0) TextPrimary else AmoledBlack,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            }

            // Section 0: OmniTrack Built-in Reader & Storage Folder Tree
            val readerThemeSettings by prefManager.readerThemeSettings.collectAsState(
                initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedReaderThemeSettings
            )
            val combineBooksAndNovels by prefManager.combineBooksAndNovels.collectAsState(initial = false)
            Text(
                text = "OMNITRACK BUILT-IN READER",
                color = TextMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenReaderSettings)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Built-in Reader Settings", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Fonts, sizing, spacing, OLED/Cinematic canvas, swipe & pull gestures, and auto-scroll",
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Text("Open", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAudiobookSettings)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Audiobook Player Settings", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "M4B folders, player style, Cinematic backdrop, chapter sync, Audio FX, sleep timer, and earbuds",
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Text("Open", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenLocalBookPicker)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Add Local Books (Folder Browser)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Browse A-Z storage tree, multi-select ebooks, and auto-group subfolders",
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Text("Open", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenBackupImport)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Import Reader Data (.mrpro)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Import bookmarks, highlights, notes, daily history, positions, and rules",
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Text("Import", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenGlobalNameReplacement)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Global Name Replacement", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Manage live text replacement rules across all books in OmniTrack",
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Text("Manage", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        scope.launch { prefManager.setCombineBooksAndNovels(!combineBooksAndNovels) }
                    }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Combine Books, Light Novels & Web Novels", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Show Books, Light Novels, and Web Novels together under Books with subcategory filters",
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Switch(
                    checked = combineBooksAndNovels,
                    onCheckedChange = { enabled ->
                        scope.launch { prefManager.setCombineBooksAndNovels(enabled) }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = AmoledBlack,
                        checkedTrackColor = AccentGold
                    )
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Use Built-in OLED Reader by Default", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Open linked EPUBs directly inside OmniTrack's native reader",
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Switch(
                    checked = readerThemeSettings.useBuiltInReaderByDefault,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            prefManager.updateReaderThemeSettings { it.copy(useBuiltInReaderByDefault = enabled) }
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = AmoledBlack,
                        checkedTrackColor = AccentGold
                    )
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            // Section 1: EPUB Library Folders
            Text(
                text = "EPUB LIBRARY FOLDERS",
                color = TextMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)
            )

            settings.folders.forEach { folder ->
                val hasFolderAccess = folderAccessMap[folder.id] ?: true
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = folder.displayName,
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (!hasFolderAccess) {
                                    "Access needed (restored from another device or folder moved)"
                                } else {
                                    buildString {
                                        append("${folder.epubCount} EPUBs")
                                        if (folder.lastScannedMs > 0L) {
                                            val fmt = SimpleDateFormat("MMM d, h:mm a", Locale.US)
                                            append(" \u00B7 ${fmt.format(Date(folder.lastScannedMs))}")
                                        }
                                    }
                                },
                                color = if (!hasFolderAccess) AccentGold else TextMuted,
                                fontSize = 12.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (!hasFolderAccess) AccentGold else Color.White.copy(alpha = 0.08f))
                                .clickable(enabled = !isScanning) {
                                    if (!hasFolderAccess) {
                                        relinkingFolderId = folder.id
                                        addFolderLauncher.launch(null)
                                    } else {
                                        scanSingleFolder(folder, settings)
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (!hasFolderAccess) "Relink" else "Sync",
                                color = if (!hasFolderAccess) AmoledBlack else TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    repository.deleteLocalEpubsForFolder(folder.id)
                                    prefManager.updateLocalBooksSettings { cur ->
                                        cur.copy(folders = cur.folders.filterNot { it.id == folder.id })
                                    }
                                    localStatusText = "Removed ${folder.displayName}"
                                }
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Remove folder",
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Per-folder borderless underline toggle: Combined Series / Separate Books
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        InlineUnderlineChoice(
                            label = "Combined Series",
                            selected = folder.combineSeries,
                            onClick = {
                                if (!folder.combineSeries) {
                                    scope.launch {
                                        var next = settings
                                        prefManager.updateLocalBooksSettings { cur ->
                                            next = cur.copy(
                                                folders = cur.folders.map {
                                                    if (it.id == folder.id) it.copy(combineSeries = true) else it
                                                }
                                            )
                                            next
                                        }
                                        scanSingleFolder(folder.copy(combineSeries = true), next)
                                    }
                                }
                            }
                        )
                        InlineUnderlineChoice(
                            label = "Separate Books",
                            selected = !folder.combineSeries,
                            onClick = {
                                if (folder.combineSeries) {
                                    scope.launch {
                                        var next = settings
                                        prefManager.updateLocalBooksSettings { cur ->
                                            next = cur.copy(
                                                folders = cur.folders.map {
                                                    if (it.id == folder.id) it.copy(combineSeries = false) else it
                                                }
                                            )
                                            next
                                        }
                                        scanSingleFolder(folder.copy(combineSeries = false), next)
                                    }
                                }
                            }
                        )
                    }
                }
                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.08f),
                    thickness = 0.5.dp,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }

            // Add Folder row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { addFolderLauncher.launch(null) }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Add EPUB Folder", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Files appear in your normal Library", color = TextMuted, fontSize = 12.sp)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text("+ Add", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            // Online Metadata Auto-Link toggle (default OFF)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Auto-Link Online Metadata",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Switch(
                    checked = settings.autoLinkOnlineMetadata,
                    onCheckedChange = { on ->
                        scope.launch { prefManager.updateLocalBooksSettings { it.copy(autoLinkOnlineMetadata = on) } }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = AmoledBlack,
                        checkedTrackColor = AccentGold
                    )
                )
            }
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 20.dp)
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
                        val res = runCatching {
                            MoonReaderSyncParser.syncFromMoonFolder(
                                context,
                                settings.moonSyncFolderUri!!,
                                repository,
                                prefManager
                            )
                        }.getOrNull()
                        if (res != null) {
                            moonShelfCount = MoonReaderSyncParser.loadMoonShelfBooks(context).size
                            prefManager.updateLocalBooksSettings { it.copy(moonLastSyncedMs = System.currentTimeMillis()) }
                            localStatusText = "Synced: ${res.shelfBooksFound} Moon+ books \u00B7 ${res.matchedBooks} matched \u00B7 ${res.updatedEntries} updated"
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

@Composable
private fun LocalBooksMetadataMaintenanceSection(
    settings: LocalBooksSettings,
    prefManager: com.omnitrack.app.data.preferences.PreferenceManager,
    repository: com.omnitrack.app.data.repository.MediaRepository,
    onStatusMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var showUnlinkAllConfirm by remember { mutableStateOf(false) }
    var isUnlinkingAll by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = "Use Artwork Priority for Local Books",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Auto-fetch missing covers online; when off, generates a local book cover instead",
                color = TextMuted,
                fontSize = 11.5.sp
            )
        }
        Switch(
            checked = settings.useArtworkPriorityForLocalBooks,
            onCheckedChange = { on ->
                if (!on) {
                    com.omnitrack.app.data.artwork.CoverAutoHealManager.clearAllHealed()
                }
                scope.launch { prefManager.updateLocalBooksSettings { it.copy(useArtworkPriorityForLocalBooks = on) } }
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = AmoledBlack,
                checkedTrackColor = AccentGold
            )
        )
    }
    HorizontalDivider(
        color = Color.White.copy(alpha = 0.08f),
        thickness = 0.5.dp,
        modifier = Modifier.padding(horizontal = 20.dp)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isUnlinkingAll) { showUnlinkAllConfirm = true }
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Unlink All Online Metadata",
                color = Color(0xFFFCA5A5),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Reset local EPUBs back to embedded titles & covers (keeps files and progress)",
                color = TextMuted,
                fontSize = 11.5.sp
            )
        }
        if (isUnlinkingAll) {
            CircularProgressIndicator(
                color = AccentGold,
                strokeWidth = 2.dp,
                modifier = Modifier.size(16.dp)
            )
        }
    }
    if (showUnlinkAllConfirm) {
        AlertDialog(
            onDismissRequest = { showUnlinkAllConfirm = false },
            containerColor = AmoledBlack,
            title = {
                Text("Unlink All Online Metadata?", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "This will unlink online metadata from all local EPUB entries and restore their local titles and covers. Your EPUB files and reading progress will not be deleted.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUnlinkAllConfirm = false
                        scope.launch {
                            isUnlinkingAll = true
                            val count = runCatching {
                                LocalEpubScanner.unlinkOnlineMetadataForLocalEpubs(repository, null)
                            }.getOrDefault(0)
                            isUnlinkingAll = false
                            val msg = if (count > 0) {
                                "Unlinked online metadata from $count local EPUB ${if (count == 1) "entry" else "entries"}"
                            } else {
                                "No local EPUB entries had linked online metadata"
                            }
                            onStatusMessage(msg)
                        }
                    }
                ) {
                    Text("Unlink All", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnlinkAllConfirm = false }) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }
}

@Composable
private fun LocalBooksMoonSyncSection(
    settings: LocalBooksSettings,
    prefManager: com.omnitrack.app.data.preferences.PreferenceManager,
    isSyncingMoon: Boolean,
    moonShelfCount: Int,
    onSyncMoonNow: () -> Unit,
    onPickMoonFolder: () -> Unit,
    onImportMrpro: () -> Unit,
    onStatusMessage: (String) -> Unit,
    onUpdateSettings: ((LocalBooksSettings) -> LocalBooksSettings) -> Unit,
    onSetFilterByMoonShelf: (Boolean) -> Unit
) {
    Text(
        text = "EXTERNAL READER PROGRESS SYNC",
        color = TextMuted,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.9.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Moon+ Reader Pro (.Moon+)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = settings.moonSyncFolderName ?: "Not linked yet",
                color = if (settings.moonSyncFolderUri != null) TextSecondary else TextMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (settings.moonSyncFolderUri != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .clickable(enabled = !isSyncingMoon, onClick = onSyncMoonNow)
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                if (isSyncingMoon) {
                    CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                } else {
                    Text("Sync Now", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .clickable(onClick = onPickMoonFolder)
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Text(
                text = if (settings.moonSyncFolderUri != null) "Change" else "Link",
                color = TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
    HorizontalDivider(
        color = Color.White.copy(alpha = 0.08f),
        thickness = 0.5.dp,
        modifier = Modifier.padding(horizontal = 20.dp)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isSyncingMoon, onClick = onImportMrpro)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Import .mrpro Backup File", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text("Pick from device or Google Drive", color = TextMuted, fontSize = 12.sp)
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Text("Import", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    HorizontalDivider(
        color = Color.White.copy(alpha = 0.08f),
        thickness = 0.5.dp,
        modifier = Modifier.padding(horizontal = 20.dp)
    )

    val filterByMoonShelf by prefManager.localEpubFilterByMoonShelf.collectAsState(initial = false)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = "Only include books in Moon+ Reader",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = if (moonShelfCount > 0) {
                    "$moonShelfCount books detected from your latest backup"
                } else {
                    "Import a .mrpro backup first to filter your Books folder"
                },
                color = TextMuted,
                fontSize = 11.5.sp
            )
        }
        Switch(
            checked = filterByMoonShelf,
            enabled = moonShelfCount > 0 || filterByMoonShelf,
            onCheckedChange = { on ->
                onSetFilterByMoonShelf(on)
                onStatusMessage("Tap Rescan above to apply the Moon+ Reader filter")
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = AmoledBlack,
                checkedTrackColor = AccentGold
            )
        )
    }
    HorizontalDivider(
        color = Color.White.copy(alpha = 0.08f),
        thickness = 0.5.dp,
        modifier = Modifier.padding(horizontal = 20.dp)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = "Sync Moon+ Shelves & Groups",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Syncs Moon+ custom shelves as Library Categories and Moon+ book groups as Library Groups",
                color = TextMuted,
                fontSize = 11.5.sp
            )
        }
        Switch(
            checked = settings.syncMoonShelvesAsCategories,
            onCheckedChange = { on -> onUpdateSettings { it.copy(syncMoonShelvesAsCategories = on) } },
            colors = SwitchDefaults.colors(
                checkedThumbColor = AmoledBlack,
                checkedTrackColor = AccentGold
            )
        )
    }
    HorizontalDivider(
        color = Color.White.copy(alpha = 0.08f),
        thickness = 0.5.dp,
        modifier = Modifier.padding(horizontal = 20.dp)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = "Auto-Sync on Startup & Return",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Quietly updates progress and shelves in the background",
                color = TextMuted,
                fontSize = 11.5.sp
            )
        }
        Switch(
            checked = settings.autoSyncOnReturn,
            onCheckedChange = { on -> onUpdateSettings { it.copy(autoSyncOnReturn = on) } },
            colors = SwitchDefaults.colors(
                checkedThumbColor = AmoledBlack,
                checkedTrackColor = AccentGold
            )
        )
    }
    HorizontalDivider(
        color = Color.White.copy(alpha = 0.08f),
        thickness = 0.5.dp,
        modifier = Modifier.padding(horizontal = 20.dp)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = "Hide Sync Loading Banner",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Hides the top syncing bar during background syncs; errors still appear",
                color = TextMuted,
                fontSize = 11.5.sp
            )
        }
        Switch(
            checked = settings.hideSyncLoadingBanner,
            onCheckedChange = { on -> onUpdateSettings { it.copy(hideSyncLoadingBanner = on) } },
            colors = SwitchDefaults.colors(
                checkedThumbColor = AmoledBlack,
                checkedTrackColor = AccentGold
            )
        )
    }
    HorizontalDivider(
        color = Color.White.copy(alpha = 0.08f),
        thickness = 0.5.dp,
        modifier = Modifier.padding(horizontal = 20.dp)
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Text("Default EPUB Reader", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            InlineUnderlineChoice(
                label = "Moon+ Reader Pro",
                selected = settings.preferMoonReader,
                onClick = { onUpdateSettings { it.copy(preferMoonReader = true) } }
            )
            InlineUnderlineChoice(
                label = "System Chooser",
                selected = !settings.preferMoonReader,
                onClick = { onUpdateSettings { it.copy(preferMoonReader = false) } }
            )
        }
    }
}

@Composable
private fun InlineUnderlineChoice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(IntrinsicSize.Max)
            .clickable(onClick = onClick)
            .padding(top = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            color = if (selected) TextPrimary else TextMuted,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
        Spacer(modifier = Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(if (selected) AccentGold else Color.Transparent)
        )
    }
}
