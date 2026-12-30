package com.omnitrack.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.sync.BookCsvImporter
import com.omnitrack.app.data.sync.BookImportSummary
import com.omnitrack.app.data.sync.PkceUtil
import com.omnitrack.app.data.sync.TrackerAccountVerifier
import com.omnitrack.app.data.sync.TrackerTokens
import com.omnitrack.app.data.sync.VerificationState
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class TrackerServiceId(
    val code: String,
    val title: String,
    val subtitle: String,
    val categoryGroup: String
) {
    ANILIST("AL", "AniList", "Anime, Manga & Light Novels", "ANIME & MANGA"),
    MAL("MAL", "MyAnimeList", "Anime & Manga status list", "ANIME & MANGA"),
    BANGUMI("BGM", "Bangumi", "Anime, Manga & Games collection", "ANIME & MANGA"),
    COMICK("CM", "Comick", "Manga & Webtoon reading bridge", "ANIME & MANGA"),
    TRAKT("TR", "Trakt.tv", "Movies & Shows watched history & watchlist", "MOVIES & TV"),
    SIMKL("SK", "SIMKL", "Unified TV, Movies & Anime tracker", "MOVIES & TV"),
    MDBLIST("MD", "MDBList", "Watched progress, watchlist & episode ratings", "MOVIES & TV"),
    TMDB("TM", "TMDb", "Movie & TV metadata & ratings API key", "MOVIES & TV"),
    STEAM("ST", "Steam", "PC games library & playtime", "GAMES & VISUAL NOVELS"),
    VNDB("VN", "VNDB", "Visual Novels tracking & votes", "GAMES & VISUAL NOVELS"),
    HARDCOVER("HC", "Hardcover", "Bookshelf, ratings & reading moods", "BOOKS")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackerAccountsSheet(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as OmniTrackApplication
    val tokenManager = app.trackerTokenManager
    val syncEngine = app.trackerSyncEngine
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    val tokens by tokenManager.tokens.collectAsState(initial = TrackerTokens())
    val mdblistApiKey by app.preferenceManager.mdblistApiKey.collectAsState(initial = "")
    val mdblistTrackerEnabled by app.preferenceManager.mdblistTrackerEnabled.collectAsState(initial = false)
    val customTraktClientId by app.preferenceManager.customTraktClientId.collectAsState(initial = "")
    val customTraktClientSecret by app.preferenceManager.customTraktClientSecret.collectAsState(initial = "")
    val customMalClientId by app.preferenceManager.customMalClientId.collectAsState(initial = "")
    val customMdblistClientId by app.preferenceManager.customMdblistClientId.collectAsState(initial = "")

    var selectedService by remember { mutableStateOf<TrackerServiceId?>(null) }
    val activeGlobalTasks by com.omnitrack.app.data.sync.GlobalSyncStatusManager.activeTasks.collectAsState()
    val lastGlobalResults by com.omnitrack.app.data.sync.GlobalSyncStatusManager.lastResults.collectAsState()
    val isSyncingAll = activeGlobalTasks.any { it.id == "tracker_sync_all" }
    val syncAllActiveTask = activeGlobalTasks.firstOrNull { it.id == "tracker_sync_all" }
    val syncStatusNote = syncAllActiveTask?.detail
        ?: syncAllActiveTask?.label
        ?: lastGlobalResults["tracker_sync_all"]?.message
    var showApiKeyConfigSheet by remember { mutableStateOf(false) }
    var showBackupRestoreSheet by remember { mutableStateOf(false) }
    var pendingDisconnectService by remember { mutableStateOf<TrackerServiceId?>(null) }
    var pendingDisconnectQueuedCount by remember { mutableStateOf(0) }

    // SIMKL PIN Code State
    var showSimklPinDialog by remember { mutableStateOf(false) }
    var simklPinInfo by remember { mutableStateOf<TrackerAccountVerifier.SimklPinCode?>(null) }
    var isPollingSimkl by remember { mutableStateOf(false) }

    // Trakt Device Code State
    var showTraktDeviceDialog by remember { mutableStateOf(false) }
    var traktDeviceInfo by remember { mutableStateOf<TrackerAccountVerifier.TraktDeviceCode?>(null) }
    var isPollingTrakt by remember { mutableStateOf(false) }

    // MDBList Device Code State
    var showMdblistDeviceDialog by remember { mutableStateOf(false) }
    var mdblistDeviceInfo by remember { mutableStateOf<TrackerAccountVerifier.MdblistDeviceCode?>(null) }
    var isPollingMdblist by remember { mutableStateOf(false) }

    // Verification username cache for connected services
    var verifiedNames by remember { mutableStateOf<Map<TrackerServiceId, VerificationState>>(emptyMap()) }

    fun refreshVerification(service: TrackerServiceId, tokenSnapshot: TrackerTokens) {
        if (verifiedNames[service] is VerificationState.Checking) return
        verifiedNames = verifiedNames + (service to VerificationState.Checking)
        scope.launch {
            val state = TrackerAccountVerifier.verifyWithAutoRefresh(
                serviceKey = service.name,
                tokenManager = tokenManager,
                customTraktClientId = customTraktClientId
            )
            verifiedNames = verifiedNames + (service to state)
        }
    }

    LaunchedEffect(tokens, mdblistApiKey, mdblistTrackerEnabled) {
        TrackerServiceId.entries.forEach { svc ->
            if (isServiceConnected(svc, tokens, mdblistApiKey, mdblistTrackerEnabled)) {
                val existing = verifiedNames[svc]
                val needsTmdbReverify = svc == TrackerServiceId.TMDB &&
                    existing is VerificationState.Verified &&
                    existing.username.contains("Read-only", ignoreCase = true) &&
                    !tokens.tmdbSessionId.isNullOrBlank()
                if ((existing == null || existing is VerificationState.Idle) || needsTmdbReverify) {
                    refreshVerification(svc, tokens)
                }
            } else {
                verifiedNames = verifiedNames - svc
            }
        }
    }

    // Local Importers (CSV + XML) — run in app-scoped background so closing the sheet never cancels them
    val isImportingGoodreads = activeGlobalTasks.any { it.id == "local_import_goodreads_csv" }
    val isImportingLetterboxd = activeGlobalTasks.any { it.id == "local_import_letterboxd_csv" }
    val isImportingMalXml = activeGlobalTasks.any { it.id == "local_import_mal_xml" }

    val goodreadsCsvPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val appCtx = context.applicationContext
            com.omnitrack.app.data.sync.GlobalSyncStatusManager.launchTask(
                id = "local_import_goodreads_csv",
                label = "Importing Books CSV",
                toastContext = appCtx
            ) {
                val summary = try {
                    val text = appCtx.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }.orEmpty()
                    BookCsvImporter.importCsv(text, app.repository)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    BookImportSummary(0, 0, e.message ?: "CSV read failed")
                }
                com.omnitrack.app.data.sync.GlobalSyncResult(
                    taskId = "local_import_goodreads_csv",
                    message = summary.error ?: "Books CSV: ${summary.imported} added, ${summary.updated} updated",
                    isError = summary.error != null
                )
            }
        }
    }

    val letterboxdCsvPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val appCtx = context.applicationContext
            com.omnitrack.app.data.sync.GlobalSyncStatusManager.launchTask(
                id = "local_import_letterboxd_csv",
                label = "Importing Letterboxd CSV",
                toastContext = appCtx
            ) {
                val summary = try {
                    val text = appCtx.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }.orEmpty()
                    BookCsvImporter.importLetterboxdCsv(text, app.repository)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    BookImportSummary(0, 0, e.message ?: "Letterboxd CSV failed")
                }
                com.omnitrack.app.data.sync.GlobalSyncResult(
                    taskId = "local_import_letterboxd_csv",
                    message = summary.error ?: "Letterboxd: ${summary.imported} added, ${summary.updated} updated",
                    isError = summary.error != null
                )
            }
        }
    }

    val malXmlPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val appCtx = context.applicationContext
            com.omnitrack.app.data.sync.GlobalSyncStatusManager.launchTask(
                id = "local_import_mal_xml",
                label = "Importing MAL XML",
                toastContext = appCtx
            ) {
                val summary = try {
                    val text = appCtx.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }.orEmpty()
                    BookCsvImporter.importMalXml(text, app.repository)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    BookImportSummary(0, 0, e.message ?: "MAL XML read failed")
                }
                com.omnitrack.app.data.sync.GlobalSyncResult(
                    taskId = "local_import_mal_xml",
                    message = summary.error ?: "MAL XML: ${summary.imported} added, ${summary.updated} updated",
                    isError = summary.error != null
                )
            }
        }
    }

    ModalBottomSheet(

        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        contentColor = TextPrimary,
        dragHandle = null,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false)
    ) {
        BackHandler {
            if (selectedService != null) {
                selectedService = null
            } else {
                scope.launch {
                    try {
                        sheetState.hide()
                    } finally {
                        onDismiss()
                    }
                }
            }
        }
        val listScrollState = rememberScrollState()
        val detailScrollState = rememberScrollState()
        LaunchedEffect(selectedService) {
            if (selectedService != null) {
                detailScrollState.scrollTo(0)
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 780.dp)
                .verticalScroll(if (selectedService == null) listScrollState else detailScrollState)
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val activeService = selectedService
            if (activeService == null) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tracker Accounts",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = syncStatusNote ?: "Sign in to sync libraries & pull your progress",
                            fontSize = 12.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = { showApiKeyConfigSheet = true },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(DarkSurface)
                                .border(1.dp, GlassBorder, RoundedCornerShape(10.dp))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = "AI & Artwork Boosters",
                                tint = AccentGold,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Button(
                            onClick = {
                                val appCtx = context.applicationContext
                                com.omnitrack.app.data.sync.GlobalSyncStatusManager.launchTask(
                                    id = "tracker_sync_all",
                                    label = "Syncing All Trackers",
                                    initialDetail = "Syncing connected accounts...",
                                    toastContext = appCtx
                                ) { onProgress ->
                                    val drain = syncEngine.drainQueueDetailed()
                                    val count = syncEngine.pullRemoteLibraries { status ->
                                        onProgress(status, null)
                                    }
                                    val summaryText = buildString {
                                        append("Sync complete")
                                        if (drain.pushed > 0) append(" · pushed ${drain.pushed}")
                                        if (drain.failed > 0) append(" · ${drain.failed} push failed")
                                        append(" · $count pulled/updated")
                                    }
                                    com.omnitrack.app.data.sync.GlobalSyncResult(
                                        taskId = "tracker_sync_all",
                                        message = summaryText,
                                        isError = drain.failed > 0 || drain.expiredAuth
                                    )
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentGold,
                                contentColor = AmoledBlack
                            ),
                            shape = RoundedCornerShape(10.dp),
                            enabled = !isSyncingAll
                        ) {
                            if (isSyncingAll) {
                                CircularProgressIndicator(
                                    color = AmoledBlack,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(14.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.CloudSync,
                                    contentDescription = null,
                                    tint = AmoledBlack,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Sync All",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Tracker Automation & Safety Controls (Auto-Bind, Auto-Pull, Auto-Push, Unbind All)
                TrackerAutomationControlsSection(app = app)

                // Grouped Service List
                val groups = listOf("ANIME & MANGA", "MOVIES & TV", "GAMES & VISUAL NOVELS", "BOOKS")
                groups.forEach { groupName ->
                    val services = TrackerServiceId.entries.filter { it.categoryGroup == groupName }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = groupName,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            color = TextSecondary
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(DarkSurface)
                                .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                        ) {
                            services.forEachIndexed { index, svc ->
                                val connected = isServiceConnected(svc, tokens, mdblistApiKey, mdblistTrackerEnabled)
                                val verState = verifiedNames[svc]
                                val bgImport = activeGlobalTasks.firstOrNull { it.id == "tracker_import_${svc.name}" }
                                val bgPush = activeGlobalTasks.firstOrNull { it.id == "tracker_push_${svc.name}" }
                                val statusSubtitle = when {
                                    bgImport != null -> bgImport.detail?.takeIf { it.isNotBlank() } ?: "Importing in background..."
                                    bgPush != null -> bgPush.detail?.takeIf { it.isNotBlank() } ?: "Syncing in background..."
                                    !connected -> "Not connected"
                                    verState is VerificationState.Verified -> "Connected · ${verState.username}"
                                    verState is VerificationState.Checking -> "Verifying account..."
                                    verState is VerificationState.Failed -> "Needs attention · ${verState.message}"
                                    else -> "Connected"
                                }
                                TrackerGroupedRow(
                                    code = svc.code,
                                    title = svc.title,
                                    subtitle = statusSubtitle,
                                    isConnected = connected,
                                    onClick = { selectedService = svc }
                                )
                                if (index < services.lastIndex) {
                                    HorizontalDivider(color = GlassBorder, thickness = 0.5.dp, modifier = Modifier.padding(start = 60.dp))
                                }
                            }
                        }
                    }
                }

                // Local Backups & File Imports
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "LOCAL BACKUPS & IMPORTS",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = TextSecondary
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(DarkSurface)
                            .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                    ) {
                        TrackerGroupedRow(
                            code = "CSV",
                            title = "Goodreads & StoryGraph CSV",
                            subtitle = if (isImportingGoodreads) "Importing in background..." else "Import books, shelves, ratings & pages",
                            isConnected = false,
                            onClick = { goodreadsCsvPicker.launch(arrayOf("text/*", "text/csv", "application/csv", "*/*")) }
                        )
                        HorizontalDivider(color = GlassBorder, thickness = 0.5.dp, modifier = Modifier.padding(start = 60.dp))
                        TrackerGroupedRow(
                            code = "LBX",
                            title = "Letterboxd CSV",
                            subtitle = if (isImportingLetterboxd) "Importing in background..." else "Import movies & ratings from Letterboxd export",
                            isConnected = false,
                            onClick = { letterboxdCsvPicker.launch(arrayOf("text/*", "text/csv", "application/csv", "*/*")) }
                        )
                        HorizontalDivider(color = GlassBorder, thickness = 0.5.dp, modifier = Modifier.padding(start = 60.dp))
                        TrackerGroupedRow(
                            code = "XML",
                            title = "MyAnimeList XML Export",
                            subtitle = if (isImportingMalXml) "Importing in background..." else "Import exported MAL anime or manga list",
                            isConnected = false,
                            onClick = { malXmlPicker.launch(arrayOf("text/xml", "application/xml", "text/*", "*/*")) }
                        )
                        HorizontalDivider(color = GlassBorder, thickness = 0.5.dp, modifier = Modifier.padding(start = 60.dp))
                        TrackerGroupedRow(
                            code = "BAK",
                            title = "OmniTrack Backup (.omnibk)",
                            subtitle = "Full compressed library, art & settings restore",
                            isConnected = false,
                            onClick = { showBackupRestoreSheet = true }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
            } else {
                // Per-Account Detail View
                TrackerAccountDetailView(
                    service = activeService,
                    tokens = tokens,
                    mdblistApiKey = mdblistApiKey,
                    mdblistTrackerEnabled = mdblistTrackerEnabled,
                    verificationState = verifiedNames[activeService] ?: VerificationState.Idle,
                    onBack = { selectedService = null },
                    onRefreshCheck = { refreshVerification(activeService, tokens) },
                    onLaunchOAuth = {
                        when (activeService) {
                            TrackerServiceId.ANILIST -> {
                                scope.launch {
                                    val state = com.omnitrack.app.data.sync.OAuthCallbackPolicy.bindState(
                                        "anilist",
                                        TrackerAccountVerifier.generateOAuthState()
                                    )
                                    TrackerAccountVerifier.pendingOAuthState = state
                                    tokenManager.saveOAuthState(state)
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://anilist.co/api/v2/oauth/authorize?client_id=${TrackerAccountVerifier.ANILIST_CLIENT_ID}&response_type=token&state=${Uri.encode(state)}")
                                        )
                                    )
                                }
                            }
                            TrackerServiceId.MAL -> {
                                scope.launch {
                                    val customMal = customMalClientId.takeIf { it.isNotBlank() }
                                    val effectiveClientId = customMal ?: TrackerAccountVerifier.MAL_CLIENT_ID
                                    if (effectiveClientId.isBlank()) {
                                        Toast.makeText(
                                            context,
                                            "MAL Client ID not configured — add MAL_CLIENT_ID in Settings -> API Keys or GitHub Secrets",
                                            Toast.LENGTH_LONG
                                        ).show()
                                        return@launch
                                    }
                                    val verifier = PkceUtil.generateCodeVerifier()
                                    val state = com.omnitrack.app.data.sync.OAuthCallbackPolicy.bindState(
                                        "mal",
                                        TrackerAccountVerifier.generateOAuthState()
                                    )
                                    TrackerAccountVerifier.pendingMalVerifier = verifier
                                    TrackerAccountVerifier.pendingOAuthState = state
                                    tokenManager.saveMalVerifier(verifier)
                                    tokenManager.saveOAuthState(state)
                                    val redirectUri = "omnitrack://auth/mal"
                                    val url = "https://myanimelist.net/v1/oauth2/authorize?response_type=code&client_id=$effectiveClientId&code_challenge=$verifier&code_challenge_method=plain&redirect_uri=$redirectUri&state=${Uri.encode(state)}"
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            }
                            TrackerServiceId.TRAKT -> {
                                scope.launch {
                                    val effectiveClientId = customTraktClientId.takeIf { it.isNotBlank() } ?: TrackerAccountVerifier.TRAKT_CLIENT_ID
                                    val verifier = TrackerAccountVerifier.generatePkceVerifier()
                                    val challenge = TrackerAccountVerifier.generatePkceS256Challenge(verifier)
                                    val state = com.omnitrack.app.data.sync.OAuthCallbackPolicy.bindState(
                                        "trakt",
                                        TrackerAccountVerifier.generateOAuthState()
                                    )
                                    TrackerAccountVerifier.pendingTraktVerifier = verifier
                                    TrackerAccountVerifier.pendingOAuthState = state
                                    tokenManager.saveTraktVerifier(verifier)
                                    tokenManager.saveOAuthState(state)
                                    val authUri = Uri.parse(
                                        "https://trakt.tv/oauth/authorize?response_type=code&client_id=$effectiveClientId&redirect_uri=omnitrack://auth/trakt&code_challenge=$challenge&code_challenge_method=S256&state=${Uri.encode(state)}"
                                    )
                                    context.startActivity(Intent(Intent.ACTION_VIEW, authUri))
                                }
                            }
                            TrackerServiceId.SIMKL -> {
                                scope.launch {
                                    val codeInfo = TrackerAccountVerifier.requestSimklPinCode()
                                    if (codeInfo != null) {
                                        simklPinInfo = codeInfo
                                        showSimklPinDialog = true
                                    } else {
                                        Toast.makeText(context, "Failed to generate SIMKL PIN", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            TrackerServiceId.BANGUMI -> {
                                scope.launch {
                                    if (TrackerAccountVerifier.BANGUMI_CLIENT_ID.isBlank()) {
                                        Toast.makeText(
                                            context,
                                            "Bangumi Client ID not configured — add BANGUMI_CLIENT_ID in GitHub Secrets",
                                            Toast.LENGTH_LONG
                                        ).show()
                                        return@launch
                                    }
                                    val state = com.omnitrack.app.data.sync.OAuthCallbackPolicy.bindState(
                                        "bangumi",
                                        TrackerAccountVerifier.generateOAuthState()
                                    )
                                    TrackerAccountVerifier.pendingOAuthState = state
                                    tokenManager.saveOAuthState(state)
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://bgm.tv/oauth/authorize?client_id=${TrackerAccountVerifier.BANGUMI_CLIENT_ID}&response_type=code&redirect_uri=omnitrack://auth/bangumi&state=${Uri.encode(state)}")
                                        )
                                    )
                                }
                            }
                            TrackerServiceId.COMICK -> {
                                scope.launch {
                                    val pkce = PkceUtil.generateS256Codes()
                                    val state = com.omnitrack.app.data.sync.OAuthCallbackPolicy.bindState(
                                        "comick",
                                        TrackerAccountVerifier.generateOAuthState()
                                    )
                                    TrackerAccountVerifier.pendingComickVerifier = pkce.codeVerifier
                                    TrackerAccountVerifier.pendingOAuthState = state
                                    tokenManager.saveComickVerifier(pkce.codeVerifier)
                                    tokenManager.saveOAuthState(state)
                                    val url = "https://comick.dev/api/auth/oauth2/authorize?client_id=${TrackerAccountVerifier.COMICK_CLIENT_ID}&redirect_uri=${TrackerAccountVerifier.COMICK_REDIRECT_URI}&response_type=code&scope=library:read%20library:write%20offline_access&resource=https://api.comick.dev/integrations/v1&code_challenge=${pkce.codeChallenge}&code_challenge_method=S256&state=${Uri.encode(state)}"
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            }
                            else -> {}
                        }
                    },
                    onTraktDeviceCode = {
                        scope.launch {
                            val codeInfo = TrackerAccountVerifier.requestTraktDeviceCode(customTraktClientId)
                            if (codeInfo != null) {
                                traktDeviceInfo = codeInfo
                                showTraktDeviceDialog = true
                            } else {
                                Toast.makeText(context, "Could not request Trakt TV code", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onMdblistOAuthSignIn = {
                        scope.launch {
                            val effectiveId = TrackerAccountVerifier.MDBLIST_CLIENT_ID.trim()
                            if (effectiveId.isBlank()) {
                                Toast.makeText(
                                    context,
                                    "MDBList account sign-in isn't configured in this build — use your Personal API Key below.",
                                    Toast.LENGTH_LONG
                                ).show()
                                return@launch
                            }
                            val verifier = TrackerAccountVerifier.generatePkceVerifier()
                            val challenge = TrackerAccountVerifier.generatePkceS256Challenge(verifier)
                            val state = TrackerAccountVerifier.generateOAuthState()
                            val started = com.omnitrack.app.data.sync.MdblistLoopbackOAuth.startLoopbackAuth(
                                appContext = context.applicationContext,
                                clientId = effectiveId,
                                codeVerifier = verifier,
                                expectedState = state
                            )
                            if (!started) {
                                Toast.makeText(
                                    context,
                                    "Could not start local sign-in listener. Please try again.",
                                    Toast.LENGTH_LONG
                                ).show()
                                return@launch
                            }
                            val encodedClient = java.net.URLEncoder.encode(effectiveId, "UTF-8")
                            val encodedRedirect = java.net.URLEncoder.encode(
                                com.omnitrack.app.data.sync.MdblistLoopbackOAuth.MDBLIST_LOOPBACK_REDIRECT_URI,
                                "UTF-8"
                            )
                            val encodedScope = java.net.URLEncoder.encode("read write", "UTF-8")
                            val url = "https://mdblist.com/oauth/authorize/?client_id=$encodedClient&redirect_uri=$encodedRedirect&response_type=code&scope=$encodedScope&code_challenge=$challenge&code_challenge_method=S256&state=$state"
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    },
                    onSaveManualToken = { tokenInput ->
                        scope.launch {
                            val clean = tokenInput.trim()
                            when (activeService) {
                                TrackerServiceId.VNDB -> tokenManager.saveVndbToken(clean)
                                TrackerServiceId.TMDB -> {
                                    tokenManager.saveTmdbToken(clean)
                                    if (clean.isNotBlank() && !clean.contains('.')) {
                                        app.preferenceManager.updateTmdbApiKey(clean)
                                    }
                                }
                                TrackerServiceId.HARDCOVER -> tokenManager.saveHardcoverToken(clean)
                                TrackerServiceId.ANILIST -> tokenManager.saveAnilistToken(clean)
                                TrackerServiceId.MAL -> tokenManager.saveMalToken(clean)
                                TrackerServiceId.TRAKT -> tokenManager.saveTraktToken(clean)
                                TrackerServiceId.SIMKL -> tokenManager.saveSimklToken(clean)
                                TrackerServiceId.BANGUMI -> tokenManager.saveBangumiToken(clean)
                                TrackerServiceId.COMICK -> tokenManager.saveComickToken(clean)
                                TrackerServiceId.MDBLIST -> {
                                    val keyToSave = clean.ifBlank { mdblistApiKey.trim() }
                                    if (keyToSave.isNotBlank()) {
                                        app.preferenceManager.updateMdblistApiKey(keyToSave)
                                        app.preferenceManager.setMdblistTrackerEnabled(true)
                                    }
                                }
                                TrackerServiceId.STEAM -> {}
                            }
                            Toast.makeText(context, "${activeService.title} token saved", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onSaveSteam = { apiKey, steamIdInput ->
                        scope.launch {
                            val resolved = TrackerAccountVerifier.resolveSteamId(steamIdInput, apiKey) ?: steamIdInput.trim()
                            tokenManager.saveSteamApiKey(apiKey.trim())
                            tokenManager.saveSteamId64(resolved)
                            Toast.makeText(context, "Steam credentials verified & saved", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onImportLibrary = {
                        val svc = activeService
                        val syncTaskId = "tracker_import_${svc.name}"
                        val appCtx = context.applicationContext
                        com.omnitrack.app.data.sync.GlobalSyncStatusManager.launchTask(
                            id = syncTaskId,
                            label = "Importing ${svc.title}",
                            toastContext = appCtx
                        ) { onProgress ->
                            com.omnitrack.app.util.AppLogger.i("TrackerSync", "ImportLibrary start: ${svc.name}")
                            val onStatusUpdate: (String) -> Unit = { msg -> onProgress(msg, null) }
                            val res = when (svc) {
                                TrackerServiceId.ANILIST -> syncEngine.importAniListLibrary(onStatusUpdate)
                                TrackerServiceId.MAL -> syncEngine.importMalLibrary(onStatusUpdate)
                                TrackerServiceId.TRAKT -> syncEngine.importTraktLibrary(onStatusUpdate)
                                TrackerServiceId.SIMKL -> syncEngine.importSimklLibrary(onStatusUpdate)
                                TrackerServiceId.BANGUMI -> syncEngine.importBangumiLibrary(onStatusUpdate)
                                TrackerServiceId.VNDB -> syncEngine.importVndbLibrary(onStatusUpdate)
                                TrackerServiceId.HARDCOVER -> syncEngine.importHardcoverLibraryDetailed(onStatusUpdate)
                                TrackerServiceId.STEAM -> syncEngine.importSteamLibraryDetailed(onStatusUpdate)
                                TrackerServiceId.MDBLIST -> syncEngine.importMdblistLibrary(onStatusUpdate)
                                TrackerServiceId.COMICK, TrackerServiceId.TMDB -> null
                            }
                            com.omnitrack.app.util.AppLogger.i("TrackerSync", "ImportLibrary finish: ${svc.name} result=$res")
                            val msg = when {
                                res == null -> "${svc.title}: nothing to import"
                                res.error != null -> "${svc.title}: ${res.error}"
                                else -> "${svc.title}: Imported ${res.imported} new · Updated ${res.updated} · Up to date ${res.skipped}"
                            }
                            com.omnitrack.app.data.sync.GlobalSyncResult(
                                taskId = syncTaskId,
                                message = msg,
                                isError = res?.error != null
                            )
                        }
                    },
                    onSyncNow = {
                        val svc = activeService
                        val syncTaskId = "tracker_push_${svc.name}"
                        val appCtx = context.applicationContext
                        val traktCustomIdSnapshot = customTraktClientId
                        com.omnitrack.app.data.sync.GlobalSyncStatusManager.launchTask(
                            id = syncTaskId,
                            label = "Syncing ${svc.title}",
                            toastContext = appCtx
                        ) {
                            val verify = TrackerAccountVerifier.verifyWithAutoRefresh(
                                serviceKey = svc.name,
                                tokenManager = tokenManager,
                                customTraktClientId = traktCustomIdSnapshot
                            )
                            withContext(Dispatchers.Main) {
                                verifiedNames = verifiedNames + (svc to verify)
                            }
                            if (verify is VerificationState.Failed) {
                                val errMsg = "${svc.title}: ${verify.message}"
                                com.omnitrack.app.util.AppLogger.w("TrackerSync", "Verify failed for ${svc.name}: ${verify.message}")
                                com.omnitrack.app.data.sync.GlobalSyncResult(
                                    taskId = syncTaskId,
                                    message = errMsg,
                                    isError = true
                                )
                            } else {
                                val summary = syncEngine.drainQueueDetailed(svc.name)
                                val handle = (verify as? VerificationState.Verified)?.username
                                val msg = when {
                                    summary.expiredAuth -> "${svc.title} session expired — tap Reconnect"
                                    summary.failed > 0 -> "${svc.title}: pushed ${summary.pushed}, ${summary.failed} failed (${summary.lastError ?: "network error"})"
                                    summary.pushed > 0 -> "${svc.title}${handle?.let { " ($it)" }.orEmpty()} · pushed ${summary.pushed} queued change(s)"
                                    else -> "${svc.title} verified${handle?.let { " ($it)" }.orEmpty()} · 0 queued pushes"
                                }
                                com.omnitrack.app.util.AppLogger.i("TrackerSync", "SyncNow ${svc.name}: $msg")
                                com.omnitrack.app.data.sync.GlobalSyncResult(
                                    taskId = syncTaskId,
                                    message = msg,
                                    isError = summary.expiredAuth || summary.failed > 0
                                )
                            }
                        }
                    },
                    onDisconnect = {
                        val svc = activeService
                        scope.launch {
                            val pendingCount = runCatching {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    app.database.syncQueueDao().getPendingTasksSnapshot()
                                        .count { it.trackerType.equals(svc.name, ignoreCase = true) }
                                }
                            }.getOrDefault(0)
                            pendingDisconnectQueuedCount = pendingCount
                            pendingDisconnectService = svc
                        }
                    },
                    onTmdbSignIn = {
                        val key = tokens.tmdbToken?.trim().orEmpty()
                        if (key.isBlank()) {
                            Toast.makeText(context, "Save your TMDb API Key first", Toast.LENGTH_SHORT).show()
                        } else {
                            scope.launch {
                                val reqToken = TrackerAccountVerifier.createTmdbRequestToken(key)
                                if (!reqToken.isNullOrBlank()) {
                                    tokenManager.savePendingTmdbRequestToken(reqToken)
                                    val authUri = Uri.parse(
                                        "https://www.themoviedb.org/authenticate/$reqToken?redirect_to=omnitrack://auth/tmdb"
                                    )
                                    context.startActivity(Intent(Intent.ACTION_VIEW, authUri))
                                } else {
                                    Toast.makeText(context, "Could not start TMDb login — check your API key", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                )
            }
        }
    }

    // SIMKL PIN Code Dialog
    if (showSimklPinDialog && simklPinInfo != null) {
        val info = simklPinInfo!!
        LaunchedEffect(info) {
            isPollingSimkl = true
            while (isPollingSimkl) {
                delay(info.intervalSeconds * 1000L)
                val tokenPair = TrackerAccountVerifier.pollSimklPinToken(info.userCode, info.deviceCode)
                if (tokenPair != null) {
                    tokenManager.saveSimklTokens(tokenPair.accessToken, tokenPair.refreshToken)
                    Toast.makeText(context, "SIMKL connected", Toast.LENGTH_LONG).show()
                    isPollingSimkl = false
                    showSimklPinDialog = false
                    break
                }
            }
        }

        PinAuthorizeDialog(
            title = "Authorize on SIMKL",
            instruction = "Enter this code at simkl.com/pin:",
            codeText = info.userCode,
            verifyUrl = info.verificationUrl,
            onCopy = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("SIMKL PIN", info.userCode))
                Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
            },
            onOpenUrl = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.verificationUrl))) },
            onDismiss = {
                isPollingSimkl = false
                showSimklPinDialog = false
            }
        )
    }

    // Trakt Device Code Dialog
    if (showTraktDeviceDialog && traktDeviceInfo != null) {
        val info = traktDeviceInfo!!
        LaunchedEffect(info) {
            isPollingTrakt = true
            while (isPollingTrakt) {
                delay(info.intervalSeconds * 1000L)
                val tokenPair = TrackerAccountVerifier.pollTraktDeviceToken(
                    deviceCode = info.deviceCode,
                    customClientId = customTraktClientId,
                    customClientSecret = customTraktClientSecret
                )
                if (tokenPair != null) {
                    tokenManager.saveTraktTokens(tokenPair.accessToken, tokenPair.refreshToken)
                    Toast.makeText(context, "Trakt.tv connected", Toast.LENGTH_LONG).show()
                    isPollingTrakt = false
                    showTraktDeviceDialog = false
                    break
                }
            }
        }

        PinAuthorizeDialog(
            title = "Authorize on Trakt.tv",
            instruction = "Enter this 8-character code at trakt.tv/activate:",
            codeText = info.userCode,
            verifyUrl = info.verificationUrl,
            onCopy = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Trakt Code", info.userCode))
                Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
            },
            onOpenUrl = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.verificationUrl))) },
            onDismiss = {
                isPollingTrakt = false
                showTraktDeviceDialog = false
            }
        )
    }

    // MDBList Device Code Dialog
    if (showMdblistDeviceDialog && mdblistDeviceInfo != null) {
        val info = mdblistDeviceInfo!!
        val resumeChannel = remember(info) { Channel<Unit>(Channel.CONFLATED) }
        val lifecycleOwner = context as? LifecycleOwner
        DisposableEffect(lifecycleOwner, info) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    resumeChannel.trySend(Unit)
                }
            }
            lifecycleOwner?.lifecycle?.addObserver(observer)
            onDispose {
                lifecycleOwner?.lifecycle?.removeObserver(observer)
            }
        }
        LaunchedEffect(info) {
            isPollingMdblist = true
            var intervalSec = info.intervalSeconds.coerceAtLeast(3)
            while (isPollingMdblist) {
                withTimeoutOrNull(intervalSec * 1000L) {
                    resumeChannel.receive()
                }
                if (!isPollingMdblist) break
                when (val result = TrackerAccountVerifier.pollMdblistDeviceToken(
                    deviceCode = info.deviceCode,
                    customClientId = info.clientId
                )) {
                    is TrackerAccountVerifier.MdblistDevicePollResult.Authorized -> {
                        tokenManager.saveMdblistTokens(result.tokens.accessToken, result.tokens.refreshToken)
                        app.preferenceManager.setMdblistTrackerEnabled(true)
                        Toast.makeText(context, "MDBList account connected", Toast.LENGTH_LONG).show()
                        isPollingMdblist = false
                        showMdblistDeviceDialog = false
                        break
                    }
                    TrackerAccountVerifier.MdblistDevicePollResult.Pending -> Unit
                    TrackerAccountVerifier.MdblistDevicePollResult.SlowDown -> {
                        intervalSec = (intervalSec + 5).coerceAtMost(30)
                    }
                    TrackerAccountVerifier.MdblistDevicePollResult.Denied -> {
                        Toast.makeText(context, "MDBList sign-in was declined", Toast.LENGTH_LONG).show()
                        isPollingMdblist = false
                        showMdblistDeviceDialog = false
                        break
                    }
                    TrackerAccountVerifier.MdblistDevicePollResult.Expired -> {
                        Toast.makeText(context, "MDBList sign-in code expired — please try again", Toast.LENGTH_LONG).show()
                        isPollingMdblist = false
                        showMdblistDeviceDialog = false
                        break
                    }
                    is TrackerAccountVerifier.MdblistDevicePollResult.Error -> {
                        Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                        isPollingMdblist = false
                        showMdblistDeviceDialog = false
                        break
                    }
                }
            }
        }

        PinAuthorizeDialog(
            title = "Sign in to MDBList",
            instruction = "Approve this code in your MDBList account:",
            codeText = info.userCode,
            verifyUrl = info.verificationUriComplete,
            onCopy = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("MDBList Code", info.userCode))
                Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
            },
            onOpenUrl = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.verificationUriComplete))) },
            onDismiss = {
                isPollingMdblist = false
                showMdblistDeviceDialog = false
            }
        )
    }

    if (showApiKeyConfigSheet) {
        ApiKeyConfigSheet(
            preferenceManager = app.preferenceManager,
            onDismiss = { showApiKeyConfigSheet = false }
        )
    }

    if (showBackupRestoreSheet) {
        BackupRestoreSheet(
            onDismiss = { showBackupRestoreSheet = false }
        )
    }

    pendingDisconnectService?.let { svc ->
        AlertDialog(
            onDismissRequest = { pendingDisconnectService = null },
            containerColor = DarkSurfaceElevated,
            title = {
                Text(
                    text = "Sign out of ${svc.title}?",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                val queueNote = if (pendingDisconnectQueuedCount > 0) {
                    "You have $pendingDisconnectQueuedCount unsynced change(s) queued for ${svc.title}. Signing out will cancel active syncs and clear those queued pushes. Your local library entries stay untouched."
                } else {
                    "This disconnects ${svc.title} on this device. Your local library entries and ratings will stay untouched."
                }
                Text(
                    text = queueNote,
                    color = TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDisconnectService = null
                        com.omnitrack.app.data.sync.GlobalSyncStatusManager.cancelTask("tracker_import_${svc.name}")
                        com.omnitrack.app.data.sync.GlobalSyncStatusManager.cancelTask("tracker_push_${svc.name}")
                        scope.launch {
                            if (svc == TrackerServiceId.MDBLIST) {
                                tokenManager.saveMdblistTokens(null, null)
                                app.preferenceManager.setMdblistTrackerEnabled(false)
                            } else {
                                tokenManager.clearTrackerToken(svc.name)
                            }
                            runCatching { app.repository.deleteAllSyncTasksForTracker(svc.name) }
                            Toast.makeText(context, "${svc.title} disconnected", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Sign Out", color = androidx.compose.ui.graphics.Color(0xFFFCA5A5), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDisconnectService = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}
