package com.omnitrack.app.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.fanfic.FanficFetchResult
import com.omnitrack.app.data.fanfic.FanficParsedWork
import com.omnitrack.app.data.fanfic.FanficSiteEngine
import com.omnitrack.app.data.model.FanficSite
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.model.extractFirstFanficUrl
import com.omnitrack.app.data.sync.GlobalSyncResult
import com.omnitrack.app.data.sync.GlobalSyncStatusManager
import com.omnitrack.app.data.sync.GlobalSyncTask
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch

/**
 * Full-screen sheet for:
 *  - Tab 0: Importing any Fanfiction URL (AO3, FF.net, SpaceBattles, Sufficient Velocity, QQ)
 *    with automatic FicHub / direct HTTP fetch, interactive WebView fallback, preview, and Add.
 *  - Tab 1: Managing encrypted per-site cookies (AO3, FF.net, SB, SV, QQ) + bulk-importing
 *    AO3 Bookmarks / Subscriptions and SB / SV / QQ Watched Threads.
 */
@Composable
fun FanficImportSheet(
    initialTab: Int = 0,
    initialUrl: String = "",
    onDismiss: () -> Unit,
    onImported: (MediaItemEntity) -> Unit = {},
    onOpenDetail: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as OmniTrackApplication }
    val scope = rememberCoroutineScope()

    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var urlInput by remember(initialUrl) { mutableStateOf(initialUrl) }
    var selectedStatus by remember { mutableStateOf(TrackingStatus.IN_PROGRESS) }
    var targetMediaType by remember { mutableStateOf(MediaType.FANFICTION) }
    var isFetching by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var parsedWork by remember { mutableStateOf<FanficParsedWork?>(null) }
    var webViewPrompt by remember { mutableStateOf<FanficFetchResult.RequiresWebView?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var webViewTarget by remember { mutableStateOf<Triple<FanficSite, String, String?>?>(null) }

    val connectedSites by app.trackerTokenManager.fanficConnectedSites.collectAsState(initial = emptySet())
    val activeSyncTasks by GlobalSyncStatusManager.activeTasks.collectAsState()
    val lastSyncResults by GlobalSyncStatusManager.lastResults.collectAsState()
    val activeFanficTasks = activeSyncTasks.filter { it.id.startsWith("fanfic_") }
    val latestFanficResult = lastSyncResults.values
        .filter { it.taskId.startsWith("fanfic_") }
        .maxByOrNull { it.finishedAtMs }
    var ao3Username by remember { mutableStateOf("") }
    var wattpadUsername by remember { mutableStateOf("") }
    var affUsername by remember { mutableStateOf("") }
    val isBulkImporting = activeFanficTasks.isNotEmpty()
    val bulkImportStatus = activeFanficTasks.lastOrNull()?.let { t ->
        t.detail?.takeIf { it.isNotBlank() } ?: t.label
    } ?: latestFanficResult?.message

    LaunchedEffect(Unit) {
        app.trackerTokenManager.getAo3Username()?.takeIf { it.isNotBlank() }?.let { ao3Username = it }
        app.trackerTokenManager.getWattpadUsername()?.takeIf { it.isNotBlank() }?.let { wattpadUsername = it }
        app.trackerTokenManager.getAffUsername()?.takeIf { it.isNotBlank() }?.let { affUsername = it }
    }

    fun triggerUrlFetch(targetUrl: String) {
        val trimmed = extractFirstFanficUrl(targetUrl) ?: targetUrl.trim()
        if (trimmed.isBlank()) {
            errorMessage = "Paste a fanfiction or Wattpad story URL first"
            return
        }
        urlInput = trimmed
        scope.launch {
            isFetching = true
            errorMessage = null
            webViewPrompt = null
            parsedWork = null
            when (val res = FanficSiteEngine.fetchFromUrl(trimmed) { site -> app.trackerTokenManager.getFanficCookie(site) }) {
                is FanficFetchResult.Success -> {
                    parsedWork = res.work
                    targetMediaType = MediaType.FANFICTION
                }
                is FanficFetchResult.RequiresWebView -> {
                    webViewPrompt = res
                    if (res.site == FanficSite.ASIANFANFICS) {
                        webViewTarget = Triple(res.site, res.url, res.reason)
                    }
                }
                is FanficFetchResult.Error -> errorMessage = res.message
            }
            isFetching = false
        }
    }

    LaunchedEffect(initialUrl) {
        if (initialUrl.isNotBlank() && selectedTab == 0) {
            triggerUrlFetch(initialUrl)
        }
    }

    val detectedSite = remember(urlInput) { FanficSite.fromUrl(urlInput) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(AmoledBlack),
            color = AmoledBlack
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DarkSurfaceCard)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Fanfiction & Wattpad Hub", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("AO3 • FF.net • Wattpad • Asianfanfics • SB • SV • QQ", color = TextSecondary, fontSize = 11.sp)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextPrimary)
                    }
                }

                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = DarkSurfaceCard,
                    contentColor = AccentGold,
                    indicator = { tabPositions ->
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                            color = AccentGold
                        )
                    }
                ) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Import by URL", fontWeight = FontWeight.SemiBold) })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Sites & Bulk Import", fontWeight = FontWeight.SemiBold) })
                }

                if (selectedTab == 0) {
                    FanficImportUrlTabContent(
                        context = context,
                        urlInput = urlInput,
                        detectedSite = detectedSite,
                        isFetching = isFetching,
                        isSaving = isSaving,
                        errorMessage = errorMessage,
                        webViewPrompt = webViewPrompt,
                        parsedWork = parsedWork,
                        selectedStatus = selectedStatus,
                        onUrlInputChange = { urlInput = it },
                        onClearUrl = {
                            urlInput = ""
                            parsedWork = null
                            webViewPrompt = null
                            errorMessage = null
                        },
                        onTriggerFetch = ::triggerUrlFetch,
                        onOpenWebView = { site, url, banner -> webViewTarget = Triple(site, url, banner) },
                        onSelectStatus = { selectedStatus = it },
                        onAddParsedWork = { work ->
                            scope.launch {
                                isSaving = true
                                val (saved, created) = app.repository.saveOrUpdateFanficWork(
                                    work = work,
                                    initialStatus = selectedStatus,
                                    targetMediaType = targetMediaType,
                                    forceTargetMediaType = true,
                                    applyStatusToExisting = true
                                )
                                isSaving = false
                                Toast.makeText(
                                    context,
                                    if (created) "Added \"${saved.title}\" to Fanfiction" else "Updated existing story \"${saved.title}\"",
                                    Toast.LENGTH_SHORT
                                ).show()
                                onImported(saved)
                                onOpenDetail(saved.id)
                                onDismiss()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    FanficSitesAndBulkTabContent(
                        context = context,
                        app = app,
                        scope = scope,
                        connectedSites = connectedSites,
                        activeSyncTasks = activeSyncTasks,
                        ao3Username = ao3Username,
                        wattpadUsername = wattpadUsername,
                        affUsername = affUsername,
                        isBulkImporting = isBulkImporting,
                        bulkImportStatus = bulkImportStatus,
                        onAo3UsernameChange = { ao3Username = it },
                        onWattpadUsernameChange = { wattpadUsername = it },
                        onAffUsernameChange = { affUsername = it },
                        onOpenWebView = { site, url, banner -> webViewTarget = Triple(site, url, banner) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    webViewTarget?.let { (site, url, banner) ->
        FanficWebViewSheet(
            initialUrl = url,
            initialSite = site,
            helperBanner = banner,
            showImportButton = (selectedTab == 0),
            onSessionSaved = { _, _ -> },
            onPageImported = { work ->
                parsedWork = work
                targetMediaType = MediaType.FANFICTION
                webViewPrompt = null
                errorMessage = null
                selectedTab = 0
                webViewTarget = null
            },
            onDismiss = { webViewTarget = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FanficAffAndForumsImportCards(
    affUsername: String,
    onAffUsernameChange: (String) -> Unit,
    connectedSites: Set<String>,
    activeSyncTasks: List<GlobalSyncTask>,
    app: OmniTrackApplication,
    appContext: Context
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DarkSurfaceCard)
            .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Asianfanfics Bookmarks & Subscriptions", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(
            text = "Sign in to Asianfanfics above for Bookmarks & Subscriptions, or enter a username for profile Favorites.",
            color = TextSecondary,
            fontSize = 11.5.sp
        )
        OutlinedTextField(
            value = affUsername,
            onValueChange = onAffUsernameChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Asianfanfics Username (optional)") },
            placeholder = { Text("username") },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AccentGold,
                unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary
            )
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("bookmarks" to "Bookmarks", "subscriptions" to "Subscriptions", "favorites" to "Favorites").forEach { (mode, label) ->
                val taskId = "fanfic_aff_$mode"
                val taskRunning = activeSyncTasks.any { it.id == taskId }
                val canRun = !taskRunning && (
                    FanficSite.ASIANFANFICS.code in connectedSites ||
                        (mode == "favorites" && affUsername.isNotBlank())
                    )
                Button(
                    enabled = canRun,
                    onClick = {
                        val cleanU = affUsername.trim().removePrefix("@")
                        GlobalSyncStatusManager.launchTask(
                            id = taskId,
                            label = "Importing Asianfanfics $mode",
                            initialDetail = "Fetching Asianfanfics $mode...",
                            toastContext = appContext
                        ) { onProgress ->
                            if (cleanU.isNotBlank()) app.trackerTokenManager.saveAffUsername(cleanU)
                            val cookie = app.trackerTokenManager.getFanficCookie(FanficSite.ASIANFANFICS)
                            FanficSiteEngine.fetchAsianfanficsAccountWorks(
                                username = cleanU,
                                mode = mode,
                                cookie = cookie,
                                maxPages = 3,
                                onProgress = { status -> onProgress(status, null) }
                            ).fold(
                                onSuccess = { works ->
                                    var added = 0
                                    var updated = 0
                                    works.forEach { w ->
                                        val (_, created) = app.repository.saveOrUpdateFanficWork(
                                            work = w,
                                            initialStatus = if (mode == "subscriptions") TrackingStatus.IN_PROGRESS else TrackingStatus.PLAN_TO_TRACK,
                                            targetMediaType = MediaType.FANFICTION,
                                            forceTargetMediaType = true
                                        )
                                        if (created) added++ else updated++
                                    }
                                    GlobalSyncResult(taskId, "Asianfanfics $mode: imported $added new, updated $updated existing stories.")
                                },
                                onFailure = { err ->
                                    GlobalSyncResult(taskId, err.message ?: "Failed to fetch Asianfanfics $mode", isError = true)
                                }
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = DarkSurfaceElevated, contentColor = AccentGold)
                ) {
                    Text(if (taskRunning) "..." else label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    val connectedForums = listOf(FanficSite.SB, FanficSite.SV, FanficSite.QQ)
        .filter { it.code in connectedSites }
    if (connectedForums.isNotEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(DarkSurfaceCard)
                .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Forum Watched Threads", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                connectedForums.forEach { forum ->
                    val forumTaskId = "fanfic_forum_${forum.code}"
                    val forumRunning = activeSyncTasks.any { it.id == forumTaskId }
                    Button(
                        enabled = !forumRunning,
                        onClick = {
                            GlobalSyncStatusManager.launchTask(
                                id = forumTaskId,
                                label = "Importing ${forum.shortBadge} Threads",
                                initialDetail = "Scanning ${forum.displayName} watched threads...",
                                toastContext = appContext
                            ) { onProgress ->
                                val cookie = app.trackerTokenManager.getFanficCookie(forum).orEmpty()
                                FanficSiteEngine.fetchXenForoWatchedThreads(forum, cookie).fold(
                                    onSuccess = { links ->
                                        var added = 0
                                        var updated = 0
                                        var skipped = 0
                                        val batch = links.take(30)
                                        for ((idx, pair) in batch.withIndex()) {
                                            onProgress(
                                                "Importing ${forum.shortBadge} (${idx + 1}/${batch.size}): ${pair.second}",
                                                (idx + 1).toFloat() / batch.size.coerceAtLeast(1)
                                            )
                                            when (val fetched = FanficSiteEngine.fetchFromUrl(pair.first) { app.trackerTokenManager.getFanficCookie(it) }) {
                                                is FanficFetchResult.Success -> {
                                                    val (_, created) = app.repository.saveOrUpdateFanficWork(
                                                        work = fetched.work,
                                                        initialStatus = TrackingStatus.IN_PROGRESS,
                                                        targetMediaType = MediaType.FANFICTION,
                                                        forceTargetMediaType = true
                                                    )
                                                    if (created) added++ else updated++
                                                }
                                                else -> skipped++
                                            }
                                        }
                                        GlobalSyncResult(forumTaskId, "${forum.shortBadge}: imported $added new, updated $updated, skipped $skipped.")
                                    },
                                    onFailure = { err ->
                                        GlobalSyncResult(forumTaskId, err.message ?: "Failed to fetch watched threads", isError = true)
                                    }
                                )
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(forum.accentHex), contentColor = Color.White)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (forumRunning) "Importing ${forum.shortBadge} in background..." else "Import ${forum.shortBadge} Watched Threads", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
