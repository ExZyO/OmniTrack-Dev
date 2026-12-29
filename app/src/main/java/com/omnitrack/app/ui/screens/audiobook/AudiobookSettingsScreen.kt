package com.omnitrack.app.ui.screens.audiobook

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.omnitrack.app.data.audiobook.AudiobookBackgroundMode
import com.omnitrack.app.data.audiobook.AudiobookEarbudAction
import com.omnitrack.app.data.audiobook.AudiobookFolderConfig
import com.omnitrack.app.data.audiobook.AudiobookLibraryTrackingMode
import com.omnitrack.app.data.audiobook.AudiobookPlayerStyle
import com.omnitrack.app.data.audiobook.AudiobookSettings
import com.omnitrack.app.data.audiobook.AudiobookSyncMode
import com.omnitrack.app.data.audiobook.LocalAudiobookScanner
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * Borderless Settings-themed Audiobook Player Settings screen (zero pills, zero emojis, zero
 * unnecessary boxes). Houses every playback, sync, folder, audio FX, sleep timer, and earbud
 * button preference.
 */
@Composable
fun AudiobookSettingsScreen(
    onBack: () -> Unit,
    onOpenMediaDetail: (Long) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val prefManager = app.preferenceManager
    val repository = app.repository
    val scope = rememberCoroutineScope()

    val settings by prefManager.audiobookSettings.collectAsState(initial = AudiobookSettings())
    val allAudiobooks by repository.observeAllAudiobooks().collectAsState(initial = emptyList())
    val allSummaries by repository.getAllMediaSummaries().collectAsState(initial = emptyList())
    val summaryById = remember(allSummaries) { allSummaries.associateBy { it.id } }
    var isScanning by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var pendingRemoveFolder by remember { mutableStateOf<AudiobookFolderConfig?>(null) }
    var linkingTargetBook by remember { mutableStateOf<LocalAudiobookEntity?>(null) }

    fun update(transform: (AudiobookSettings) -> AudiobookSettings) {
        scope.launch { prefManager.updateAudiobookSettings(transform) }
    }

    fun scanFolderNow(folder: AudiobookFolderConfig) {
        scope.launch {
            isScanning = true
            statusText = "Scanning ${folder.displayName}..."
            val res = runCatching {
                LocalAudiobookScanner.scanFolder(
                    context = context,
                    folder = folder,
                    repository = repository,
                    dismissedAutoLinkUris = settings.dismissedAutoLinkUris
                ) { msg -> statusText = msg }
            }.getOrNull()
            if (res != null) {
                prefManager.updateAudiobookSettings { cur ->
                    cur.copy(
                        folders = cur.folders.map {
                            if (it.id == folder.id) it.copy(
                                lastScannedMs = System.currentTimeMillis(),
                                bookCount = res.totalFound
                            ) else it
                        }
                    )
                }
                statusText = "Found ${res.totalFound} audiobook(s) (${res.autoLinkedCount} auto-linked)"
            } else {
                statusText = "Could not scan folder"
            }
            isScanning = false
        }
    }

    val pickFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
        val label = docId.substringAfter(':', docId).ifBlank { uri.lastPathSegment ?: "Audiobooks" }
        val newFolder = AudiobookFolderConfig(
            id = UUID.randomUUID().toString(),
            treeUri = uri.toString(),
            displayName = label
        )
        scope.launch {
            prefManager.updateAudiobookSettings { cur ->
                cur.copy(folders = cur.folders.filterNot { it.treeUri == newFolder.treeUri } + newFolder)
            }
            scanFolderNow(newFolder)
        }
    }

    val pickSingleFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        scope.launch {
            isScanning = true
            statusText = "Reading audiobook chapters..."
            val imported = LocalAudiobookScanner.importSingleAudiobookFile(context, uri, repository)
            isScanning = false
            if (imported != null) {
                statusText = "Imported ${imported.displayTitle}"
                app.audiobookController.openAndPlay(imported, autoPlay = true)
                Toast.makeText(context, "Playing ${imported.displayTitle}", Toast.LENGTH_SHORT).show()
            } else {
                statusText = "Could not open audio file"
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding().displayCutoutPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Text(
                text = "Audiobook Player (Beta)",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (isScanning) {
                CircularProgressIndicator(
                    color = AccentGold,
                    strokeWidth = 2.dp,
                    modifier = Modifier.padding(end = 14.dp).size(18.dp)
                )
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 36.dp)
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

            // Section: Audiobook Folders & Quick Play
            SettingsSectionEyebrow("AUDIOBOOK FOLDERS & FILES")
            settings.folders.forEach { folder ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(folder.displayName, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${folder.bookCount} audiobook(s)", color = TextMuted, fontSize = 12.sp)
                    }
                    Text(
                        text = "Scan",
                        color = AccentGold,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable(enabled = !isScanning) { scanFolderNow(folder) }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                    IconButton(
                        onClick = { pendingRemoveFolder = folder },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove folder", tint = TextMuted, modifier = Modifier.size(18.dp))
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 20.dp))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isScanning) { pickFolderLauncher.launch(null) }
                    .padding(horizontal = 20.dp, vertical = 13.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Add Audiobook Folder", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(".m4b, .m4a, .mp3, .opus, .ogg, .flac, .aac, .wav", color = TextMuted, fontSize = 11.5.sp)
                }
                Text("Add", color = AccentGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isScanning) { pickSingleFileLauncher.launch(arrayOf("audio/*", "*/*")) }
                    .padding(horizontal = 20.dp, vertical = 13.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Play Standalone Audiobook File",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Text("Browse", color = AccentGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            AudiobookScannedLinksSection(
                allAudiobooks = allAudiobooks,
                summaryById = summaryById,
                onPlay = { book -> app.audiobookController.openAndPlay(book, autoPlay = true) },
                onOpenMediaDetail = onOpenMediaDetail,
                onRequestLink = { book -> linkingTargetBook = book },
                onUnlink = { book ->
                    scope.launch {
                        repository.updateAudiobookLinks(book.uri, null, null)
                        prefManager.updateAudiobookSettings { cur ->
                            cur.copy(dismissedAutoLinkUris = cur.dismissedAutoLinkUris + book.uri)
                        }
                        statusText = "Unlinked ${book.displayTitle}"
                    }
                }
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            // Section: Player Style & Appearance
            SettingsSectionEyebrow("PLAYER STYLE & APPEARANCE")
            AudiobookPlayerStyle.entries.forEach { style ->
                val selected = settings.playerStyle == style
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { update { it.copy(playerStyle = style) } }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = style.label,
                        color = if (selected) AccentGold else TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).padding(end = 12.dp)
                    )
                    if (selected) {
                        Icon(Icons.Filled.Check, contentDescription = "Selected", tint = AccentGold, modifier = Modifier.size(18.dp))
                    }
                }
            }
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AudiobookToggleRow(
                    title = "Cinematic Cover Backdrop",
                    checked = settings.useCinematicBackdrop,
                    onCheckedChange = { on -> update { it.copy(useCinematicBackdrop = on) } }
                )
                AudiobookToggleRow(
                    title = "Show Headphones Badge on Covers",
                    checked = settings.showCoverAudioBadge,
                    onCheckedChange = { on -> update { it.copy(showCoverAudioBadge = on) } }
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            // Section: Sync, Tracking & Background Behavior
            SettingsSectionEyebrow("SYNC & PLAYBACK BEHAVIOR")
            CycleChoiceRow(
                title = "Default Chapter Sync (New Books)",
                valueLabel = settings.defaultSyncMode.label,
                subtitle = settings.defaultSyncMode.description,
                onClick = {
                    val all = AudiobookSyncMode.entries
                    update { it.copy(defaultSyncMode = all[(all.indexOf(it.defaultSyncMode) + 1) % all.size]) }
                }
            )
            CycleChoiceRow(
                title = "Library Progress Tracking",
                valueLabel = settings.libraryProgressMode.label,
                onClick = {
                    val all = AudiobookLibraryTrackingMode.entries
                    update { it.copy(libraryProgressMode = all[(all.indexOf(it.libraryProgressMode) + 1) % all.size]) }
                }
            )
            CycleChoiceRow(
                title = "When Leaving the Reader",
                valueLabel = settings.backgroundBehavior.label,
                onClick = {
                    val all = AudiobookBackgroundMode.entries
                    update { it.copy(backgroundBehavior = all[(all.indexOf(it.backgroundBehavior) + 1) % all.size]) }
                }
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            // Section: Earbud & Media Buttons
            SettingsSectionEyebrow("EARBUD & BLUETOOTH CONTROLS")
            CycleChoiceRow(
                title = "Double-Tap / Next Button",
                valueLabel = settings.earbudDoubleTapAction.label,
                onClick = {
                    val all = AudiobookEarbudAction.entries
                    update { it.copy(earbudDoubleTapAction = all[(all.indexOf(it.earbudDoubleTapAction) + 1) % all.size]) }
                }
            )
            CycleChoiceRow(
                title = "Triple-Tap / Previous Button",
                valueLabel = settings.earbudTripleTapAction.label,
                onClick = {
                    val all = AudiobookEarbudAction.entries
                    update { it.copy(earbudTripleTapAction = all[(all.indexOf(it.earbudTripleTapAction) + 1) % all.size]) }
                }
            )
        }
    }

    pendingRemoveFolder?.let { folder ->
        AlertDialog(
            onDismissRequest = { pendingRemoveFolder = null },
            containerColor = DarkSurfaceElevated,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Remove Audiobook Folder?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Remove \"${folder.displayName}\" and clear its scanned audiobooks from OmniTrack? Your actual audio files on disk will not be deleted.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRemoveFolder = null
                        scope.launch {
                            val activeUri = app.audiobookController.uiState.value.audiobookUri
                            val folderRows = repository.getAllAudiobooksOnce().filter { it.folderId == folder.id }
                            if (activeUri != null && folderRows.any { it.uri == activeUri }) {
                                app.audiobookController.stopAndClose()
                            }
                            repository.deleteAudiobooksByFolder(folder.id)
                            prefManager.updateAudiobookSettings { cur ->
                                cur.copy(folders = cur.folders.filterNot { it.id == folder.id })
                            }
                            statusText = "Removed ${folder.displayName}"
                        }
                    }
                ) {
                    Text("Remove", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoveFolder = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    linkingTargetBook?.let { targetBook ->
        LinkAudiobookToLibrarySheet(
            audiobook = targetBook,
            allSummaries = allSummaries,
            onDismiss = { linkingTargetBook = null },
            onSelectLibraryBook = { chosen ->
                linkingTargetBook = null
                scope.launch {
                    val linkedEpubUri = repository.getLocalEpubsForMediaOnce(chosen.id)
                        .firstOrNull()?.uri ?: targetBook.epubUri
                    repository.updateAudiobookLinks(targetBook.uri, chosen.id, linkedEpubUri)
                    prefManager.updateAudiobookSettings { cur ->
                        cur.copy(dismissedAutoLinkUris = cur.dismissedAutoLinkUris - targetBook.uri)
                    }
                    statusText = "Linked \"${targetBook.displayTitle}\" to \"${chosen.title}\""
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionEyebrow(text: String) {
    Text(
        text = text,
        color = TextMuted,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.9.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun CycleChoiceRow(
    title: String,
    valueLabel: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = TextMuted, fontSize = 11.5.sp)
            }
        }
        Text(
            text = valueLabel,
            color = AccentGold,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(DarkSurfaceElevated)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}
