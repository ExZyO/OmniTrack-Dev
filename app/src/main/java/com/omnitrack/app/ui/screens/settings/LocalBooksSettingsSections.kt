package com.omnitrack.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.artwork.CoverAutoHealManager
import com.omnitrack.app.data.localbooks.LocalEpubScanner
import com.omnitrack.app.data.preferences.LocalBooksSettings
import com.omnitrack.app.data.preferences.LocalEpubFolderConfig
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun LocalBooksHeaderBar(
    hasFolders: Boolean,
    isScanning: Boolean,
    onBack: () -> Unit,
    onShowTutorial: () -> Unit,
    onRescanAll: () -> Unit
) {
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
            text = "Local Books & Reader (Beta)",
            color = TextPrimary,
            fontSize = 17.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onShowTutorial) {
            Icon(
                Icons.Default.HelpOutline,
                contentDescription = "Setup Guide",
                tint = TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
        if (hasFolders) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .clickable(enabled = !isScanning, onClick = onRescanAll)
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
}

@Composable
internal fun LocalBooksRelinkBanner(
    unlinkedLibraryBooksCount: Int,
    inaccessibleFolderCount: Int,
    pendingRelinkCount: Int,
    hasAccessibleFolders: Boolean,
    isScanning: Boolean,
    onAutoRelinkNow: () -> Unit,
    onPickBooksFolder: () -> Unit
) {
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
            val showAutoRelink = hasAccessibleFolders && pendingRelinkCount > 0
            if (showAutoRelink) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(AccentGold)
                        .clickable(enabled = !isScanning, onClick = onAutoRelinkNow)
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
                    .background(if (showAutoRelink) Color.White.copy(alpha = 0.08f) else AccentGold)
                    .clickable(enabled = !isScanning, onClick = onPickBooksFolder)
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(
                    text = "Pick Books Folder",
                    color = if (showAutoRelink) TextPrimary else AmoledBlack,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
}

@Composable
internal fun LocalBooksBuiltInReaderSection(
    readerThemeSettings: ReaderThemeSettings,
    combineBooksAndNovels: Boolean,
    onOpenReaderSettings: () -> Unit,
    onOpenAudiobookSettings: () -> Unit,
    onOpenLocalBookPicker: () -> Unit,
    onOpenBackupImport: () -> Unit,
    onOpenGlobalNameReplacement: () -> Unit,
    onToggleCombineBooksAndNovels: (Boolean) -> Unit,
    onToggleBuiltInReaderDefault: (Boolean) -> Unit
) {
    Text(
        text = "OMNITRACK BUILT-IN READER (BETA)",
        color = TextMuted,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.9.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp)
    )
    LocalBooksNavRow("Built-in Reader Settings (Beta)", "Open", onOpenReaderSettings)
    LocalBooksNavRow("Audiobook Player Settings (Beta)", "Open", onOpenAudiobookSettings)
    LocalBooksNavRow("Add Local Books (Folder Browser)", "Open", onOpenLocalBookPicker)
    LocalBooksNavRow("Import Reader Data (.mrpro)", "Import", onOpenBackupImport)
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
                text = "Swap names or terms live across all books",
                color = TextSecondary,
                fontSize = 11.5.sp
            )
        }
        Text("Manage", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggleCombineBooksAndNovels(!combineBooksAndNovels) }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "Combine Books, Light Novels & Web Novels",
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f).padding(end = 12.dp)
        )
        Switch(
            checked = combineBooksAndNovels,
            onCheckedChange = onToggleCombineBooksAndNovels,
            colors = SwitchDefaults.colors(checkedThumbColor = AmoledBlack, checkedTrackColor = AccentGold)
        )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "Use Built-in OLED Reader by Default",
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f).padding(end = 12.dp)
        )
        Switch(
            checked = readerThemeSettings.useBuiltInReaderByDefault,
            onCheckedChange = onToggleBuiltInReaderDefault,
            colors = SwitchDefaults.colors(checkedThumbColor = AmoledBlack, checkedTrackColor = AccentGold)
        )
    }
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
}

@Composable
private fun LocalBooksNavRow(title: String, actionLabel: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f).padding(end = 12.dp)
        )
        Text(actionLabel, color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun LocalBooksEpubFoldersSection(
    settings: LocalBooksSettings,
    folderAccessMap: Map<String, Boolean>,
    isScanning: Boolean,
    onRelinkFolder: (String) -> Unit,
    onSyncFolder: (LocalEpubFolderConfig) -> Unit,
    onRequestRemoveFolder: (LocalEpubFolderConfig) -> Unit,
    onSetCombineSeries: (LocalEpubFolderConfig, Boolean) -> Unit,
    onAddFolder: () -> Unit,
    onToggleAutoLinkOnlineMetadata: (Boolean) -> Unit
) {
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
                            if (!hasFolderAccess) onRelinkFolder(folder.id) else onSyncFolder(folder)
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
                    onClick = { onRequestRemoveFolder(folder) },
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

            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                InlineUnderlineChoice(
                    label = "Combined Series",
                    selected = folder.combineSeries,
                    onClick = { if (!folder.combineSeries) onSetCombineSeries(folder, true) }
                )
                InlineUnderlineChoice(
                    label = "Separate Books",
                    selected = !folder.combineSeries,
                    onClick = { if (folder.combineSeries) onSetCombineSeries(folder, false) }
                )
            }
        }
        HorizontalDivider(
            color = Color.White.copy(alpha = 0.08f),
            thickness = 0.5.dp,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onAddFolder)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "Add EPUB Folder",
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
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
            onCheckedChange = onToggleAutoLinkOnlineMetadata,
            colors = SwitchDefaults.colors(checkedThumbColor = AmoledBlack, checkedTrackColor = AccentGold)
        )
    }
    HorizontalDivider(
        color = Color.White.copy(alpha = 0.08f),
        thickness = 0.5.dp,
        modifier = Modifier.padding(horizontal = 20.dp)
    )
}

@Composable
internal fun LocalBooksMetadataMaintenanceSection(
    settings: LocalBooksSettings,
    prefManager: PreferenceManager,
    repository: MediaRepository,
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
                text = "Fetch missing covers online; off generates a local cover",
                color = TextMuted,
                fontSize = 11.5.sp
            )
        }
        Switch(
            checked = settings.useArtworkPriorityForLocalBooks,
            onCheckedChange = { on ->
                if (!on) CoverAutoHealManager.clearAllHealed()
                scope.launch { prefManager.updateLocalBooksSettings { it.copy(useArtworkPriorityForLocalBooks = on) } }
            },
            colors = SwitchDefaults.colors(checkedThumbColor = AmoledBlack, checkedTrackColor = AccentGold)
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
                text = "Restores embedded titles & covers (keeps files & progress)",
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
internal fun LocalBooksMoonSyncSection(
    settings: LocalBooksSettings,
    prefManager: PreferenceManager,
    isSyncingMoon: Boolean,
    moonShelfCount: Int,
    onSyncMoonNow: () -> Unit,
    onPickMoonFolder: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onImportMrpro: () -> Unit,
    onStatusMessage: (String) -> Unit,
    onUpdateSettings: ((LocalBooksSettings) -> LocalBooksSettings) -> Unit,
    onSetFilterByMoonShelf: (Boolean) -> Unit
) {
    var expanded by remember(settings.moonSyncFolderUri) {
        mutableStateOf(!settings.moonSyncFolderUri.isNullOrBlank())
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = "EXTERNAL MOON+ READER SYNC (ALPHA)",
                color = TextMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp
            )
            if (!settings.moonSyncFolderName.isNullOrBlank()) {
                Text(
                    text = "Linked: ${settings.moonSyncFolderName}",
                    color = TextSecondary,
                    fontSize = 11.5.sp
                )
            }
        }
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            tint = TextSecondary,
            modifier = Modifier.size(20.dp)
        )
    }

    if (!expanded) return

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
                    "Use Import Reader Data (.mrpro) above first to filter your Books folder"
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
            colors = SwitchDefaults.colors(checkedThumbColor = AmoledBlack, checkedTrackColor = AccentGold)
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
                text = "Maps Moon+ shelves to Categories and groups to Groups",
                color = TextMuted,
                fontSize = 11.5.sp
            )
        }
        Switch(
            checked = settings.syncMoonShelvesAsCategories,
            onCheckedChange = { on -> onUpdateSettings { it.copy(syncMoonShelvesAsCategories = on) } },
            colors = SwitchDefaults.colors(checkedThumbColor = AmoledBlack, checkedTrackColor = AccentGold)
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
        Text(
            text = "Auto-Sync on Startup & Return",
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f).padding(end = 12.dp)
        )
        Switch(
            checked = settings.autoSyncOnReturn,
            onCheckedChange = { on -> onUpdateSettings { it.copy(autoSyncOnReturn = on) } },
            colors = SwitchDefaults.colors(checkedThumbColor = AmoledBlack, checkedTrackColor = AccentGold)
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
        Text("External EPUB Reader Fallback", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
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
