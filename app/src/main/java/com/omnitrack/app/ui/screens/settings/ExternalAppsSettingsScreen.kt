package com.omnitrack.app.ui.screens.settings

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.launcher.ExternalAppLauncher
import com.omnitrack.app.data.preferences.CatalogAddonsSettings
import com.omnitrack.app.data.preferences.ChimanewBridgeSettings
import com.omnitrack.app.data.preferences.LocalBooksSettings
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@Composable
fun ExternalAppsSettingsScreen(
    onBack: () -> Unit,
    onNavigateToLocalBooks: () -> Unit,
    onNavigateToChimanewBridge: () -> Unit,
    onNavigateToCatalogAddons: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val prefManager = app.preferenceManager

    val localBooks by prefManager.localBooksSettings.collectAsState(initial = LocalBooksSettings())
    val chimanew by prefManager.chimanewBridgeSettings.collectAsState(initial = ChimanewBridgeSettings())
    val addons by prefManager.catalogAddonsSettings.collectAsState(initial = CatalogAddonsSettings())
    val isChimanewInstalled = remember(context) {
        ExternalAppLauncher.findInstalledChimanewPackage(context) != null
    }

    var showMoonTutorial by remember { mutableStateOf(false) }
    var showChimanewTutorial by remember { mutableStateOf(false) }

    val localBooksActive = localBooks.folders.isNotEmpty() || !localBooks.moonSyncFolderUri.isNullOrBlank()
    val localBooksSubtitle = buildString {
        if (localBooks.folders.isNotEmpty()) {
            append("${localBooks.folders.size} ${if (localBooks.folders.size == 1) "folder" else "folders"}")
        } else {
            append("No folders")
        }
        if (!localBooks.moonSyncFolderUri.isNullOrBlank()) {
            append(" · Moon+ linked")
            if (localBooks.syncMoonShelvesAsCategories) append(" · Shelves synced")
        }
    }

    val hasChimanewStartupErr = !chimanew.lastStartupError.isNullOrBlank()
    val chimanewSubtitle = when {
        hasChimanewStartupErr -> "Last startup sync failed — tap to review"
        isChimanewInstalled && chimanew.autoSyncOnStartup -> "Live bridge ready · Auto-syncs on startup"
        isChimanewInstalled -> "Live bridge ready"
        chimanew.lastSyncedMs > 0L -> "Synced via .tachibk backup"
        else -> "Not connected yet"
    }

    val enabledAddons = addons.addons.filter { it.enabled }
    val addonsSubtitle = if (enabledAddons.isEmpty()) {
        "No catalog addons enabled"
    } else {
        val totalCatalogs = enabledAddons.sumOf { it.catalogs.size }
        val names = enabledAddons.take(2).joinToString(", ") { it.name }
        if (totalCatalogs > 0) "$names · $totalCatalogs catalogs" else names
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
                .padding(start = 8.dp, end = 18.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Text(
                text = "External Apps",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Guides",
                color = AccentGold,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable { showMoonTutorial = true }
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            )
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp)
        ) {
            Text(
                text = "CONNECTED READERS & BRIDGES",
                color = TextMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp)
            )

            ExternalAppRow(
                icon = Icons.Default.AutoStories,
                title = "Local Books & Moon+ Reader",
                subtitle = localBooksSubtitle,
                dotColor = if (localBooksActive) AccentGold else null,
                subtitleColor = if (localBooksActive) TextSecondary else TextMuted,
                onClick = onNavigateToLocalBooks
            )
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            ExternalAppRow(
                icon = Icons.Default.SyncAlt,
                title = "Chimanew Live Bridge",
                subtitle = chimanewSubtitle,
                dotColor = when {
                    hasChimanewStartupErr -> Color(0xFFF59E0B)
                    isChimanewInstalled || chimanew.lastSyncedMs > 0L -> AccentGold
                    else -> null
                },
                subtitleColor = if (hasChimanewStartupErr) Color(0xFFFBBF24) else TextSecondary,
                onClick = onNavigateToChimanewBridge
            )
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            ExternalAppRow(
                icon = Icons.Default.Explore,
                title = "Catalog Addons",
                subtitle = addonsSubtitle,
                dotColor = if (enabledAddons.isNotEmpty()) AccentGold else null,
                subtitleColor = if (enabledAddons.isNotEmpty()) TextSecondary else TextMuted,
                onClick = onNavigateToCatalogAddons
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            Text(
                text = "SETUP TUTORIALS",
                color = TextMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp)
            )

            ExternalTutorialLinkRow(
                title = "How to link Moon+ Reader Pro",
                subtitle = "3-step guide for folders, backups & shelves",
                onClick = { showMoonTutorial = true }
            )
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            ExternalTutorialLinkRow(
                title = "How to link Chimanew",
                subtitle = "Live bridge, backup import & switching sources",
                onClick = { showChimanewTutorial = true }
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
        }
    }

    if (showMoonTutorial) {
        MoonReaderTutorialSheet(
            onDismiss = { showMoonTutorial = false },
            onDontShowAgain = null
        )
    }

    if (showChimanewTutorial) {
        ChimanewTutorialSheet(
            onDismiss = { showChimanewTutorial = false },
            onDontShowAgain = null
        )
    }
}

@Composable
private fun ExternalAppRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    dotColor: Color?,
    subtitleColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = TextPrimary.copy(alpha = 0.88f),
            modifier = Modifier.size(21.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (dotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                }
                Text(
                    text = subtitle,
                    color = subtitleColor,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ExternalTutorialLinkRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = TextMuted,
                fontSize = 12.sp
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoonReaderTutorialSheet(
    onDismiss: () -> Unit,
    onDontShowAgain: (() -> Unit)? = null
) {
    SimpleSetupTutorialSheet(
        title = "How to Connect Moon+ Reader Pro",
        subtitle = "Keep your EPUB reading progress and shelves synced in 3 simple steps.",
        steps = listOf(
            "01" to ("Turn on sync in Moon+ Reader Pro" to "Open Moon+ Reader Pro -> Options -> Sync / Backup, and keep your reading progress saved to your folder or cloud backup."),
            "02" to ("Link your .Moon+ folder or backup" to "Tap Link Folder to pick your .Moon+ folder directly, or tap Import Backup File to pick your .mrpro file from Google Drive or your device."),
            "03" to ("Read as usual" to "Whenever you open OmniTrack, return from Moon+ Reader Pro, or open a book's Details page, your progress and shelves update automatically.")
        ),
        onDismiss = onDismiss,
        onDontShowAgain = onDontShowAgain
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChimanewTutorialSheet(
    onDismiss: () -> Unit,
    onDontShowAgain: (() -> Unit)? = null
) {
    SimpleSetupTutorialSheet(
        title = "How to Connect Chimanew",
        subtitle = "Keep your manga chapters, reading progress, and categories synced cleanly.",
        steps = listOf(
            "01" to ("Tap Sync Now" to "If Chimanew is installed on this phone, OmniTrack connects directly — no manual backup exports needed."),
            "02" to ("Or import a .tachibk backup" to "Using another fork or device? Tap Import Backup to pick any .tachibk file from your phone or Google Drive."),
            "03" to ("Auto-sync & switching sources" to "OmniTrack quietly syncs on startup. Long-press Open in Chimanew on any Details page anytime you want to switch a remembered source.")
        ),
        onDismiss = onDismiss,
        onDontShowAgain = onDontShowAgain
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SimpleSetupTutorialSheet(
    title: String,
    subtitle: String,
    steps: List<Pair<String, Pair<String, String>>>,
    onDismiss: () -> Unit,
    onDontShowAgain: (() -> Unit)?
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        contentColor = TextPrimary,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.20f))
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 16.5.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = TextSecondary,
                fontSize = 12.5.sp
            )
            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            steps.forEachIndexed { idx, (num, content) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 13.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = num,
                        color = AccentGold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 1.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = content.first,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = content.second,
                            color = TextSecondary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
                if (idx < steps.lastIndex) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onDontShowAgain != null) {
                    Text(
                        text = "Don't show again",
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .clickable(onClick = onDontShowAgain)
                            .padding(vertical = 6.dp)
                    )
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }
                Text(
                    text = "Got it",
                    color = AccentGold,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 6.dp, horizontal = 4.dp)
                )
            }
        }
    }
}
