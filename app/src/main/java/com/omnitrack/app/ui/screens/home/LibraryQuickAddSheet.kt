package com.omnitrack.app.ui.screens.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.ui.components.safeSheetInsets
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

/**
 * Pure AMOLED borderless quick-actions sheet opened from the Library '+' button.
 * Keeps custom entry creation, fanfic/local imports, tracker syncing, Chimanew bridge,
 * and backup/restore one tap away from Library without hunting in Settings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryQuickAddSheet(
    onAddCustomEntry: () -> Unit,
    onImportFanfiction: () -> Unit,
    onImportLocalBooks: () -> Unit,
    onSyncTrackers: () -> Unit,
    onOpenChimanewBridge: () -> Unit,
    onOpenBackupRestore: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        scrimColor = Color.Black.copy(alpha = 0.72f),
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 18.dp, bottom = 12.dp)
        ) {
            Text(
                text = "Add & Sync",
                color = TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Create entries, import books or fanfiction, or sync accounts",
                color = TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

            LibraryQuickAddRow(
                icon = Icons.Default.AddCircleOutline,
                title = "Add Custom Entry",
                subtitle = "Create a book, novel, show, manga, anime, or game",
                onClick = {
                    onDismiss()
                    onAddCustomEntry()
                }
            )
            LibraryQuickAddRow(
                icon = Icons.Default.AutoStories,
                title = "Import Fanfiction",
                subtitle = "Import from AO3, FFN, SpaceBattles, Royal Road, or URL",
                onClick = {
                    onDismiss()
                    onImportFanfiction()
                }
            )
            LibraryQuickAddRow(
                icon = Icons.Outlined.FolderOpen,
                title = "Import Local Books",
                subtitle = "Scan folders and add EPUB, PDF, or local ebook files",
                onClick = {
                    onDismiss()
                    onImportLocalBooks()
                }
            )
            LibraryQuickAddRow(
                icon = Icons.Default.CloudSync,
                title = "Sync Trackers",
                subtitle = "Connect and sync AniList, MAL, TMDb, Trakt, Simkl, Steam, VNDB, Hardcover",
                onClick = {
                    onDismiss()
                    onSyncTrackers()
                }
            )
            LibraryQuickAddRow(
                icon = Icons.Default.Hub,
                title = "Chimanew Live Bridge",
                subtitle = "Sync and link manga from Chimanew or Mihon",
                onClick = {
                    onDismiss()
                    onOpenChimanewBridge()
                }
            )
            LibraryQuickAddRow(
                icon = Icons.Default.Backup,
                title = "Backup & Restore",
                subtitle = "Export or restore your library and reading data",
                showDivider = false,
                onClick = {
                    onDismiss()
                    onOpenBackupRestore()
                }
            )
        }
    }
}

@Composable
private fun LibraryQuickAddRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    showDivider: Boolean = true,
    onClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = AccentGold,
                modifier = Modifier.size(21.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    color = TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = TextMuted,
                modifier = Modifier.size(18.dp)
            )
        }
        if (showDivider) {
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(start = 55.dp)
            )
        }
    }
}
