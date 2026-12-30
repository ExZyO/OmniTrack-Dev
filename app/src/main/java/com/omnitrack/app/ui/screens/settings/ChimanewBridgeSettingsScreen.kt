package com.omnitrack.app.ui.screens.settings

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.omnitrack.app.data.chimanew.ChimanewBridgeManager
import com.omnitrack.app.data.chimanew.UntrackedChimanewEntry
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.launcher.ExternalAppLauncher
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.ChimanewBridgeSettings
import com.omnitrack.app.data.sync.GlobalSyncStatusManager
import com.omnitrack.app.ui.screens.detail.components.UntrackedChimanewSheet
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ChimanewBridgeSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val prefManager = app.preferenceManager
    val repository = app.repository
    val scope = rememberCoroutineScope()

    val settings by prefManager.chimanewBridgeSettings.collectAsState(initial = ChimanewBridgeSettings())
    val dismissedChimanewIds by prefManager.dismissedChimanewMangaIds.collectAsState(initial = emptySet())
    val isInstalled = remember(context) { ExternalAppLauncher.findInstalledChimanewPackage(context) != null }
    val globalTasks by GlobalSyncStatusManager.activeTasks.collectAsState()
    val globalResults by GlobalSyncStatusManager.lastResults.collectAsState()
    val activeSyncTask = globalTasks.firstOrNull { it.id == "chimanew_sync" || it.id == "chimanew_tachibk" }
    val isSyncing = activeSyncTask != null
    val latestFinishedResult = listOfNotNull(
        globalResults["chimanew_sync"],
        globalResults["chimanew_tachibk"]
    ).maxByOrNull { it.finishedAtMs }
    val liveStatusMessage = activeSyncTask?.detail ?: latestFinishedResult?.message
    var statusMessage by remember(liveStatusMessage) { mutableStateOf(liveStatusMessage) }
    var untrackedEntries by remember { mutableStateOf<List<UntrackedChimanewEntry>>(emptyList()) }
    LaunchedEffect(
        isSyncing,
        settings.lastSyncedMs,
        globalResults["chimanew_sync"]?.finishedAtMs,
        globalResults["chimanew_tachibk"]?.finishedAtMs
    ) {
        if (!isSyncing) {
            untrackedEntries = withContext(Dispatchers.IO) { ChimanewBridgeManager.loadUntrackedEntries(context) }
        }
    }
    var showUntrackedSheet by remember { mutableStateOf(false) }
    var showTutorialSheet by remember { mutableStateOf(false) }
    var checkedFirstTutorial by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!checkedFirstTutorial) {
            checkedFirstTutorial = true
            val actual = runCatching { prefManager.chimanewBridgeSettings.first() }.getOrNull()
            if (actual != null && !actual.hasSeenChimanewTutorial) {
                showTutorialSheet = true
            }
        }
    }

    val importTachibkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val appCtx = context.applicationContext
        statusMessage = "Importing .tachibk backup..."
        GlobalSyncStatusManager.launchTask(
            id = "chimanew_tachibk",
            label = "Chimanew Backup",
            initialDetail = "Importing .tachibk backup...",
            toastContext = appCtx
        ) {
            val res = ChimanewBridgeManager.importTachibkBackup(appCtx, uri, repository, prefManager)
            res.fold(
                onSuccess = { report ->
                    val msg = ChimanewBridgeManager.formatSyncSummary(report, sourceWord = "backup")
                    com.omnitrack.app.data.sync.GlobalSyncResult(
                        taskId = "chimanew_tachibk",
                        message = msg,
                        isError = false
                    )
                },
                onFailure = { err ->
                    com.omnitrack.app.data.sync.GlobalSyncResult(
                        taskId = "chimanew_tachibk",
                        message = err.message ?: "Import failed",
                        isError = true
                    )
                }
            )
        }
    }

    fun triggerBackgroundChimanewSync() {
        val appCtx = context.applicationContext
        statusMessage = "Syncing with Chimanew..."
        GlobalSyncStatusManager.launchTask(
            id = "chimanew_sync",
            label = "Chimanew Sync",
            initialDetail = "Syncing with Chimanew...",
            toastContext = appCtx
        ) {
            val res = ChimanewBridgeManager.syncFromInstalledChimanew(appCtx, repository, prefManager)
            res.fold(
                onSuccess = { report ->
                    val msg = ChimanewBridgeManager.formatSyncSummary(report, sourceWord = "Chimanew")
                    com.omnitrack.app.data.sync.GlobalSyncResult(
                        taskId = "chimanew_sync",
                        message = msg,
                        isError = false
                    )
                },
                onFailure = { err ->
                    com.omnitrack.app.data.sync.GlobalSyncResult(
                        taskId = "chimanew_sync",
                        message = err.message ?: "Could not sync",
                        isError = true
                    )
                }
            )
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
                .padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Text(
                text = "Chimanew Live Bridge (Beta)",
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
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .clickable(enabled = !isSyncing) { triggerBackgroundChimanewSync() }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                } else {
                    Text("Sync Now", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
            statusMessage?.let { msg ->
                Text(
                    text = msg,
                    color = AccentGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            }

            settings.lastStartupError?.takeIf { it.isNotBlank() }?.let { startupErr ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Last startup sync didn't finish",
                            color = Color(0xFFFBBF24),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = startupErr,
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        text = "Retry",
                        color = AccentGold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable(enabled = !isSyncing) { triggerBackgroundChimanewSync() }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            }

            // Connection Status
            Text(
                text = "CONNECTION",
                color = TextMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (isInstalled) AccentJade else TextMuted)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isInstalled) "Chimanew Installed" else "Chimanew Not Detected",
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (settings.lastSyncSummary.isNotBlank()) {
                        Text(
                            text = settings.lastSyncSummary,
                            color = TextMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                    }
                }
                Text(
                    text = if (isInstalled) "Active" else "Offline",
                    color = if (isInstalled) AccentJade else TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            // Prominent Unlinked & Skipped Review rows right below Connection so they are never hidden at the bottom
            if (untrackedEntries.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showUntrackedSheet = true }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Unlinked in OmniTrack (${untrackedEntries.size})",
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Titles in Chimanew waiting for manual linking, adding, or skipping",
                            color = AccentGold,
                            fontSize = 12.sp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(AccentGold.copy(alpha = 0.16f))
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text("Review", color = AccentGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            }

            if (dismissedChimanewIds.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isSyncing) {
                            scope.launch {
                                prefManager.clearDismissedChimanewMangaIds()
                                Toast.makeText(context, "Restored skipped Chimanew titles — re-syncing...", Toast.LENGTH_SHORT).show()
                                triggerBackgroundChimanewSync()
                            }
                        }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Skipped Chimanew Titles (${dismissedChimanewIds.size})",
                            color = TextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Hidden from Unlinked review — tap Restore to show and link them",
                            color = TextMuted,
                            fontSize = 11.5.sp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text("Restore", color = AccentGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            }

            // Sync Options
            Text(
                text = "SYNC OPTIONS",
                color = TextMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp)
            )

            BridgeToggleRow(
                title = "Instant Chapter Sync",
                checked = settings.instantChapterSync,
                onCheckedChange = { on ->
                    scope.launch { prefManager.updateChimanewBridgeSettings { it.copy(instantChapterSync = on) } }
                }
            )
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            BridgeToggleRow(
                title = "Sync Manga Categories Only",
                checked = settings.syncMangaCategoriesOnly,
                onCheckedChange = { on ->
                    scope.launch { prefManager.updateChimanewBridgeSettings { it.copy(syncMangaCategoriesOnly = on) } }
                }
            )
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            BridgeToggleRow(
                title = "Auto-Sync on Startup",
                checked = settings.autoSyncOnStartup,
                onCheckedChange = { on ->
                    scope.launch { prefManager.updateChimanewBridgeSettings { it.copy(autoSyncOnStartup = on) } }
                }
            )
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            BridgeToggleRow(
                title = "Keep Highest Chapter Across Duplicates",
                checked = settings.keepHighestAcrossDuplicates,
                onCheckedChange = { on ->
                    scope.launch { prefManager.updateChimanewBridgeSettings { it.copy(keepHighestAcrossDuplicates = on) } }
                }
            )
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            BridgeToggleRow(
                title = "Auto-Add New Chimanew Titles",
                checked = settings.autoImportNewChimanewTitles,
                onCheckedChange = { on ->
                    scope.launch { prefManager.updateChimanewBridgeSettings { it.copy(autoImportNewChimanewTitles = on) } }
                }
            )
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            BridgeToggleRow(
                title = "Auto-Match by Title Name",
                subtitle = "Off keeps no-tracker manga in Unlinked for manual matching with cover preview",
                checked = settings.autoMatchByNameOnly,
                onCheckedChange = { on ->
                    scope.launch { prefManager.updateChimanewBridgeSettings { it.copy(autoMatchByNameOnly = on) } }
                }
            )
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            var showResetRememberedConfirm by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showResetRememberedConfirm = true }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Reset Remembered Sources",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Tip: You can also long-press Open in Chimanew on any manga's Details page",
                        color = TextMuted,
                        fontSize = 11.5.sp
                    )
                }
            }
            if (showResetRememberedConfirm) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { showResetRememberedConfirm = false },
                    containerColor = AmoledBlack,
                    titleContentColor = TextPrimary,
                    textContentColor = TextSecondary,
                    title = { Text("Reset Remembered Sources?") },
                    text = {
                        Text("This clears the remembered Chimanew manga link across all entries in your library. The next sync will re-match entries automatically.")
                    },
                    confirmButton = {
                        androidx.compose.material3.TextButton(
                            onClick = {
                                showResetRememberedConfirm = false
                                scope.launch {
                                    val cleared = ChimanewBridgeManager.resetAllRememberedSources(repository)
                                    val msg = if (cleared > 0) {
                                        "Reset remembered Chimanew source on $cleared ${if (cleared == 1) "entry" else "entries"}"
                                    } else {
                                        "No remembered Chimanew sources to reset"
                                    }
                                    statusMessage = msg
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) { Text("Reset", color = AccentGold) }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { showResetRememberedConfirm = false }) {
                            Text("Cancel", color = TextSecondary)
                        }
                    }
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            // Cross-device backup import
            Text(
                text = "CROSS-DEVICE BACKUP",
                color = TextMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isSyncing) {
                        importTachibkLauncher.launch(arrayOf("*/*"))
                    }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Import Chimanew Backup (.tachibk)",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Text("Import", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showUntrackedSheet && untrackedEntries.isNotEmpty()) {
        UntrackedChimanewSheet(
            entries = untrackedEntries,
            onLinkMatch = { entry, match ->
                scope.launch(Dispatchers.IO) {
                    val allManga = repository.getAllMediaOnce().filter { it.mediaType == MediaType.MANGA }
                    val normMatchTitle = com.omnitrack.app.data.localbooks.LocalEpubScanner.normalizeMatchKey(match.title)
                    val existing = allManga.firstOrNull { lib ->
                        (match.anilistId != null && lib.anilistId == match.anilistId) ||
                            (match.malId != null && lib.malId == match.malId) ||
                            (!match.mangaUpdatesId.isNullOrBlank() && lib.mangaUpdatesId.equals(match.mangaUpdatesId, ignoreCase = true)) ||
                            (normMatchTitle.isNotBlank() && com.omnitrack.app.data.localbooks.LocalEpubScanner.normalizeMatchKey(lib.title) == normMatchTitle)
                    }
                    val targetId: Long
                    if (existing != null) {
                        val mergedAliases = listOfNotNull(
                            existing.searchAliases,
                            entry.title.takeIf { !it.equals(existing.title, ignoreCase = true) }
                        ).flatMap { it.split("|") }
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                            .distinct()
                            .joinToString("|")
                            .ifBlank { null }
                        val nextProg = maxOf(existing.currentProgress, entry.highestChapterRead)
                        val updated = existing.copy(
                            currentProgress = nextProg,
                            totalProgress = existing.totalProgress
                                ?: match.totalProgress
                                ?: entry.totalChapters.takeIf { it > 0 }?.toDouble(),
                            status = if (nextProg > 0.0 && existing.status == TrackingStatus.PLAN_TO_TRACK) TrackingStatus.IN_PROGRESS else existing.status,
                            chimanewMangaId = existing.chimanewMangaId ?: entry.chimanewMangaId.takeIf { it > 0L },
                            searchAliases = mergedAliases,
                            startedAtMs = existing.startedAtMs ?: if (nextProg > 0.0) System.currentTimeMillis() else null,
                            lastUpdated = System.currentTimeMillis()
                        )
                        repository.updateMedia(updated)
                        targetId = existing.id
                    } else {
                        val aliases = listOfNotNull(
                            match.nativeTitle,
                            match.searchAliases,
                            entry.title.takeIf { !it.equals(match.title, ignoreCase = true) }
                        ).flatMap { it.split("|") }
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                            .distinct()
                            .joinToString("|")
                            .ifBlank { null }
                        val entity = match.toMediaItemEntity().copy(
                            currentProgress = entry.highestChapterRead,
                            totalProgress = match.totalProgress ?: entry.totalChapters.takeIf { it > 0 }?.toDouble(),
                            status = if (entry.highestChapterRead > 0.0) TrackingStatus.IN_PROGRESS else TrackingStatus.PLAN_TO_TRACK,
                            chimanewMangaId = entry.chimanewMangaId.takeIf { it > 0L },
                            searchAliases = aliases,
                            startedAtMs = if (entry.highestChapterRead > 0.0) System.currentTimeMillis() else null,
                            lastUpdated = System.currentTimeMillis()
                        )
                        targetId = repository.insertMedia(entity)
                    }
                    if (targetId > 0L && entry.categories.isNotEmpty()) {
                        ChimanewBridgeManager.syncMangaCategories(targetId, entry.categories, repository, prefManager)
                    }
                    ChimanewBridgeManager.removeUntrackedEntry(context, entry.title, entry.chimanewMangaId)
                    val remaining = ChimanewBridgeManager.loadUntrackedEntries(context)
                    withContext(Dispatchers.Main) {
                        untrackedEntries = remaining
                        if (remaining.isEmpty()) showUntrackedSheet = false
                        Toast.makeText(context, "Linked ${match.title}", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onTrackOffline = { entry ->
                scope.launch(Dispatchers.IO) {
                    repository.insertMedia(
                        MediaItemEntity(
                            title = entry.title,
                            coverUrl = entry.coverUrl.orEmpty(),
                            mediaType = MediaType.MANGA,
                            status = if (entry.highestChapterRead > 0.0) TrackingStatus.IN_PROGRESS else TrackingStatus.PLAN_TO_TRACK,
                            currentProgress = entry.highestChapterRead,
                            totalProgress = entry.totalChapters.takeIf { it > 0 }?.toDouble(),
                            platform = entry.sourceName,
                            chimanewMangaId = entry.chimanewMangaId.takeIf { it > 0L },
                            lastUpdated = System.currentTimeMillis()
                        )
                    )
                    ChimanewBridgeManager.removeUntrackedEntry(context, entry.title, entry.chimanewMangaId)
                    val remaining = ChimanewBridgeManager.loadUntrackedEntries(context)
                    withContext(Dispatchers.Main) {
                        untrackedEntries = remaining
                        if (remaining.isEmpty()) showUntrackedSheet = false
                    }
                }
            },
            onSkip = { entry ->
                scope.launch(Dispatchers.IO) {
                    if (entry.chimanewMangaId > 0L) {
                        prefManager.addDismissedChimanewMangaId(entry.chimanewMangaId)
                    }
                    ChimanewBridgeManager.removeUntrackedEntry(context, entry.title, entry.chimanewMangaId)
                    val remaining = ChimanewBridgeManager.loadUntrackedEntries(context)
                    withContext(Dispatchers.Main) {
                        untrackedEntries = remaining
                        if (remaining.isEmpty()) showUntrackedSheet = false
                    }
                }
            },
            onDismiss = { showUntrackedSheet = false }
        )
    }

    if (showTutorialSheet) {
        ChimanewTutorialSheet(
            onDismiss = {
                showTutorialSheet = false
                if (!settings.hasSeenChimanewTutorial) {
                    scope.launch { prefManager.updateChimanewBridgeSettings { it.copy(hasSeenChimanewTutorial = true) } }
                }
            },
            onDontShowAgain = {
                showTutorialSheet = false
                scope.launch { prefManager.updateChimanewBridgeSettings { it.copy(hasSeenChimanewTutorial = true) } }
            }
        )
    }
}

@Composable
private fun BridgeToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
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
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = TextMuted,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AmoledBlack,
                checkedTrackColor = AccentGold
            )
        )
    }
}
