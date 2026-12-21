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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.sync.BookCsvImporter
import com.omnitrack.app.data.sync.BookImportSummary
import com.omnitrack.app.data.sync.PkceUtil
import com.omnitrack.app.data.sync.TrackerAccountVerifier
import com.omnitrack.app.data.sync.TrackerImportResult
import com.omnitrack.app.data.sync.TrackerTokens
import com.omnitrack.app.data.sync.VerificationState
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class TrackerServiceId(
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
    var isSyncingAll by remember { mutableStateOf(false) }
    var syncStatusNote by remember { mutableStateOf<String?>(null) }
    var showApiKeyConfigSheet by remember { mutableStateOf(false) }
    var showBackupRestoreSheet by remember { mutableStateOf(false) }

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
                if (existing !is VerificationState.Verified || needsTmdbReverify) {
                    refreshVerification(svc, tokens)
                }
            } else {
                verifiedNames = verifiedNames - svc
            }
        }
    }

    // Local Importers (CSV + XML)
    var isImportingLocal by remember { mutableStateOf(false) }

    val goodreadsCsvPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !isImportingLocal) {
            scope.launch {
                isImportingLocal = true
                val summary = withContext(Dispatchers.IO) {
                    try {
                        val text = context.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }.orEmpty()
                        BookCsvImporter.importCsv(text, app.repository)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        BookImportSummary(0, 0, e.message ?: "CSV read failed")
                    }
                }
                isImportingLocal = false
                val msg = summary.error ?: "Books CSV: ${summary.imported} added, ${summary.updated} updated"
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val letterboxdCsvPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !isImportingLocal) {
            scope.launch {
                isImportingLocal = true
                val summary = withContext(Dispatchers.IO) {
                    try {
                        val text = context.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }.orEmpty()
                        BookCsvImporter.importLetterboxdCsv(text, app.repository)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        BookImportSummary(0, 0, e.message ?: "Letterboxd CSV failed")
                    }
                }
                isImportingLocal = false
                val msg = summary.error ?: "Letterboxd: ${summary.imported} added, ${summary.updated} updated"
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val malXmlPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !isImportingLocal) {
            scope.launch {
                isImportingLocal = true
                val summary = withContext(Dispatchers.IO) {
                    try {
                        val text = context.contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }.orEmpty()
                        BookCsvImporter.importMalXml(text, app.repository)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        BookImportSummary(0, 0, e.message ?: "MAL XML read failed")
                    }
                }
                isImportingLocal = false
                val msg = summary.error ?: "MAL XML: ${summary.imported} added, ${summary.updated} updated"
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DarkSurface,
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
                                .background(DarkSurfaceElevated)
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
                                if (!isSyncingAll) {
                                    isSyncingAll = true
                                    syncStatusNote = "Syncing connected accounts..."
                                    scope.launch {
                                        try {
                                            val drain = syncEngine.drainQueueDetailed()
                                            val count = syncEngine.pullRemoteLibraries { status ->
                                                syncStatusNote = status
                                            }
                                            val summaryText = buildString {
                                                append("Sync complete")
                                                if (drain.pushed > 0) append(" · pushed ${drain.pushed}")
                                                if (drain.failed > 0) append(" · ${drain.failed} push failed")
                                                append(" · $count pulled/updated")
                                            }
                                            syncStatusNote = summaryText
                                            Toast.makeText(context, summaryText, Toast.LENGTH_LONG).show()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            syncStatusNote = "Sync error: ${e.message}"
                                            Toast.makeText(context, "Sync error: ${e.message}", Toast.LENGTH_SHORT).show()
                                        } finally {
                                            isSyncingAll = false
                                        }
                                    }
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
                                .background(DarkSurfaceElevated)
                                .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                        ) {
                            services.forEachIndexed { index, svc ->
                                val connected = isServiceConnected(svc, tokens, mdblistApiKey, mdblistTrackerEnabled)
                                val verState = verifiedNames[svc]
                                val statusSubtitle = when {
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
                            .background(DarkSurfaceElevated)
                            .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                    ) {
                        TrackerGroupedRow(
                            code = "CSV",
                            title = "Goodreads & StoryGraph CSV",
                            subtitle = if (isImportingLocal) "Importing..." else "Import books, shelves, ratings & pages",
                            isConnected = false,
                            onClick = { goodreadsCsvPicker.launch(arrayOf("text/*", "text/csv", "application/csv", "*/*")) }
                        )
                        HorizontalDivider(color = GlassBorder, thickness = 0.5.dp, modifier = Modifier.padding(start = 60.dp))
                        TrackerGroupedRow(
                            code = "LBX",
                            title = "Letterboxd CSV",
                            subtitle = "Import movies & ratings from Letterboxd export",
                            isConnected = false,
                            onClick = { letterboxdCsvPicker.launch(arrayOf("text/*", "text/csv", "application/csv", "*/*")) }
                        )
                        HorizontalDivider(color = GlassBorder, thickness = 0.5.dp, modifier = Modifier.padding(start = 60.dp))
                        TrackerGroupedRow(
                            code = "XML",
                            title = "MyAnimeList XML Export",
                            subtitle = "Import exported MAL anime or manga list",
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
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://anilist.co/api/v2/oauth/authorize?client_id=${TrackerAccountVerifier.ANILIST_CLIENT_ID}&response_type=token")
                                    )
                                )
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
                                    val state = TrackerAccountVerifier.generateOAuthState()
                                    TrackerAccountVerifier.pendingMalVerifier = verifier
                                    TrackerAccountVerifier.pendingOAuthState = state
                                    tokenManager.saveMalVerifier(verifier)
                                    tokenManager.saveOAuthState(state)
                                    val redirectUri = "omnitrack://auth/mal"
                                    val url = "https://myanimelist.net/v1/oauth2/authorize?response_type=code&client_id=$effectiveClientId&code_challenge=$verifier&code_challenge_method=plain&redirect_uri=$redirectUri&state=$state"
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            }
                            TrackerServiceId.TRAKT -> {
                                scope.launch {
                                    val effectiveClientId = customTraktClientId.takeIf { it.isNotBlank() } ?: TrackerAccountVerifier.TRAKT_CLIENT_ID
                                    val verifier = TrackerAccountVerifier.generatePkceVerifier()
                                    val challenge = TrackerAccountVerifier.generatePkceS256Challenge(verifier)
                                    val state = TrackerAccountVerifier.generateOAuthState()
                                    TrackerAccountVerifier.pendingTraktVerifier = verifier
                                    TrackerAccountVerifier.pendingOAuthState = state
                                    tokenManager.saveTraktVerifier(verifier)
                                    tokenManager.saveOAuthState(state)
                                    val authUri = Uri.parse(
                                        "https://trakt.tv/oauth/authorize?response_type=code&client_id=$effectiveClientId&redirect_uri=omnitrack://auth/trakt&code_challenge=$challenge&code_challenge_method=S256&state=$state"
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
                                    val state = TrackerAccountVerifier.generateOAuthState()
                                    TrackerAccountVerifier.pendingOAuthState = state
                                    tokenManager.saveOAuthState(state)
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://bgm.tv/oauth/authorize?client_id=${TrackerAccountVerifier.BANGUMI_CLIENT_ID}&response_type=code&redirect_uri=omnitrack://auth/bangumi&state=$state")
                                        )
                                    )
                                }
                            }
                            TrackerServiceId.COMICK -> {
                                scope.launch {
                                    val pkce = PkceUtil.generateS256Codes()
                                    val state = TrackerAccountVerifier.generateOAuthState()
                                    TrackerAccountVerifier.pendingComickVerifier = pkce.codeVerifier
                                    TrackerAccountVerifier.pendingOAuthState = state
                                    tokenManager.saveComickVerifier(pkce.codeVerifier)
                                    tokenManager.saveOAuthState(state)
                                    val url = "https://comick.dev/api/auth/oauth2/authorize?client_id=${TrackerAccountVerifier.COMICK_CLIENT_ID}&redirect_uri=${TrackerAccountVerifier.COMICK_REDIRECT_URI}&response_type=code&scope=library:read%20library:write%20offline_access&resource=https://api.comick.dev/integrations/v1&code_challenge=${pkce.codeChallenge}&code_challenge_method=S256&state=$state"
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
                                TrackerServiceId.TMDB -> tokenManager.saveTmdbToken(clean)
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
                        com.omnitrack.app.util.AppLogger.i("TrackerSync", "ImportLibrary start: ${activeService.name}")
                        val syncTaskId = "tracker_import_${activeService.name}"
                        com.omnitrack.app.data.sync.GlobalSyncStatusManager.start(
                            id = syncTaskId,
                            label = "Syncing ${activeService.title}"
                        )
                        try {
                            val onStatusUpdate: (String) -> Unit = { msg ->
                                com.omnitrack.app.data.sync.GlobalSyncStatusManager.update(
                                    id = syncTaskId,
                                    label = "Syncing ${activeService.title}",
                                    detail = msg
                                )
                            }
                            val res = when (activeService) {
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
                            com.omnitrack.app.util.AppLogger.i("TrackerSync", "ImportLibrary finish: ${activeService.name} result=$res")
                            res
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            com.omnitrack.app.util.AppLogger.e("TrackerSync", "ImportLibrary error: ${activeService.name}: ${e.message}", e)
                            throw e
                        } finally {
                            com.omnitrack.app.data.sync.GlobalSyncStatusManager.finish(syncTaskId)
                        }
                    },
                    onSyncNow = {
                        val syncTaskId = "tracker_push_${activeService.name}"
                        com.omnitrack.app.data.sync.GlobalSyncStatusManager.start(
                            id = syncTaskId,
                            label = "Syncing ${activeService.title}"
                        )
                        try {
                            val verify = TrackerAccountVerifier.verifyWithAutoRefresh(
                                serviceKey = activeService.name,
                                tokenManager = tokenManager,
                                customTraktClientId = customTraktClientId
                            )
                            verifiedNames = verifiedNames + (activeService to verify)
                            if (verify is VerificationState.Failed) {
                                val errMsg = "${activeService.title}: ${verify.message}"
                                com.omnitrack.app.util.AppLogger.w("TrackerSync", "Verify failed for ${activeService.name}: ${verify.message}")
                                Toast.makeText(context, errMsg, Toast.LENGTH_LONG).show()
                                errMsg
                            } else {
                                val summary = syncEngine.drainQueueDetailed(activeService.name)
                                val handle = (verify as? VerificationState.Verified)?.username
                                val msg = when {
                                    summary.expiredAuth -> "${activeService.title} session expired — tap Reconnect"
                                    summary.failed > 0 -> "${activeService.title}: pushed ${summary.pushed}, ${summary.failed} failed (${summary.lastError ?: "network error"})"
                                    summary.pushed > 0 -> "${activeService.title}${handle?.let { " ($it)" }.orEmpty()} · pushed ${summary.pushed} queued change(s)"
                                    else -> "${activeService.title} verified${handle?.let { " ($it)" }.orEmpty()} · 0 queued pushes"
                                }
                                com.omnitrack.app.util.AppLogger.i("TrackerSync", "SyncNow ${activeService.name}: $msg")
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                msg
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val err = "Sync error: ${e.message}"
                            com.omnitrack.app.util.AppLogger.e("TrackerSync", "SyncNow ${activeService.name} error: ${e.message}", e)
                            Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                            err
                        } finally {
                            com.omnitrack.app.data.sync.GlobalSyncStatusManager.finish(syncTaskId)
                        }
                    },
                    onDisconnect = {
                        scope.launch {
                            if (activeService == TrackerServiceId.MDBLIST) {
                                tokenManager.saveMdblistTokens(null, null)
                                app.preferenceManager.setMdblistTrackerEnabled(false)
                            } else {
                                tokenManager.clearTrackerToken(activeService.name)
                            }
                            Toast.makeText(context, "${activeService.title} disconnected", Toast.LENGTH_SHORT).show()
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
}

private fun isServiceConnected(
    service: TrackerServiceId,
    tokens: TrackerTokens,
    mdblistApiKey: String = "",
    mdblistTrackerEnabled: Boolean = false
): Boolean = when (service) {
    TrackerServiceId.ANILIST -> !tokens.anilistToken.isNullOrBlank()
    TrackerServiceId.MAL -> !tokens.malToken.isNullOrBlank()
    TrackerServiceId.BANGUMI -> !tokens.bangumiToken.isNullOrBlank()
    TrackerServiceId.COMICK -> !tokens.comickToken.isNullOrBlank()
    TrackerServiceId.TRAKT -> !tokens.traktToken.isNullOrBlank()
    TrackerServiceId.SIMKL -> !tokens.simklToken.isNullOrBlank()
    TrackerServiceId.MDBLIST -> !tokens.mdblistToken.isNullOrBlank() || (mdblistTrackerEnabled && mdblistApiKey.isNotBlank())
    TrackerServiceId.TMDB -> !tokens.tmdbToken.isNullOrBlank()
    TrackerServiceId.STEAM -> !tokens.steamApiKey.isNullOrBlank() && !tokens.steamId64.isNullOrBlank()
    TrackerServiceId.VNDB -> !tokens.vndbToken.isNullOrBlank()
    TrackerServiceId.HARDCOVER -> !tokens.hardcoverToken.isNullOrBlank()
}

@Composable
private fun TrackerGroupedRow(
    code: String,
    title: String,
    subtitle: String,
    isConnected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TrackerBrandLogo(
            serviceKey = code,
            size = 30.dp,
            cornerRadius = 6.dp
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isConnected) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(AccentGold)
                    )
                }
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = TextSecondary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun TrackerAccountDetailView(
    service: TrackerServiceId,
    tokens: TrackerTokens,
    mdblistApiKey: String = "",
    mdblistTrackerEnabled: Boolean = false,
    verificationState: VerificationState,
    onBack: () -> Unit,
    onRefreshCheck: () -> Unit,
    onLaunchOAuth: () -> Unit,
    onTraktDeviceCode: () -> Unit,
    onMdblistOAuthSignIn: () -> Unit = {},
    onSaveManualToken: (String) -> Unit,
    onSaveSteam: (String, String) -> Unit,
    onImportLibrary: suspend () -> TrackerImportResult?,
    onSyncNow: suspend () -> String,
    onDisconnect: () -> Unit,
    onTmdbSignIn: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val connected = isServiceConnected(service, tokens, mdblistApiKey, mdblistTrackerEnabled)

    var isImporting by remember(service) { mutableStateOf(false) }
    var lastImportResult by remember(service) { mutableStateOf<TrackerImportResult?>(null) }
    var isSyncingNow by remember(service) { mutableStateOf(false) }
    var lastSyncMessage by remember(service) { mutableStateOf<String?>(null) }

    var manualTokenInput by remember(service, mdblistApiKey) {
        mutableStateOf(if (service == TrackerServiceId.MDBLIST) mdblistApiKey else "")
    }
    var showTokenText by remember { mutableStateOf(false) }

    var steamKeyInput by remember(service, tokens.steamApiKey) { mutableStateOf(tokens.steamApiKey.orEmpty()) }
    var steamIdInput by remember(service, tokens.steamId64) { mutableStateOf(tokens.steamId64.orEmpty()) }
    var showSteamKey by remember { mutableStateOf(false) }

    // Back Header
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = TextPrimary
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        TrackerBrandLogo(
            serviceKey = service.name.lowercase(),
            size = 28.dp,
            cornerRadius = 6.dp
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = service.title,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = service.subtitle,
                fontSize = 12.sp,
                color = TextSecondary
            )
        }
        if (connected) {
            IconButton(onClick = onRefreshCheck, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Re-check connection",
                    tint = AccentGold,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    // Connected Summary Panel
    if (connected) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(DarkSurfaceElevated)
                .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(AccentGold)
                )
                val statusLabel = when (verificationState) {
                    is VerificationState.Verified -> "Signed in as ${verificationState.username}"
                    is VerificationState.Checking -> "Verifying account..."
                    is VerificationState.Failed -> "Verification warning: ${verificationState.message}"
                    VerificationState.Idle -> "Connected"
                }
                Text(
                    text = statusLabel,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
            }

            if (service == TrackerServiceId.TMDB || service == TrackerServiceId.COMICK) {
                if (service == TrackerServiceId.TMDB) {
                    val hasTmdbSession = !tokens.tmdbSessionId.isNullOrBlank()
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (hasTmdbSession) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (hasTmdbSession) "Write sync active" else "Read-only API key",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (hasTmdbSession) AccentGold else TextSecondary
                        )
                    }
                    Text(
                        text = if (hasTmdbSession) {
                            "Signed in with TMDb user session — ratings push automatically and metadata/adaptations stay synced."
                        } else {
                            "API key handles Movie & Show metadata automatically. Sign in to TMDb to push personal ratings."
                        },
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                    Button(
                        onClick = onTmdbSignIn,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (hasTmdbSession) DarkSurfaceCard else AccentGold,
                            contentColor = if (hasTmdbSession) TextPrimary else AmoledBlack
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(42.dp)
                    ) {
                        Text(
                            text = if (hasTmdbSession) "Re-authorize TMDb Session" else "Sign in to TMDb (Enable Sync)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Text(
                        text = "Connected for chapter progress syncing while reading Manga.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            } else {
                Button(
                    onClick = {
                        if (!isImporting) {
                            scope.launch {
                                isImporting = true
                                try {
                                    val result = onImportLibrary()
                                    lastImportResult = result
                                    result?.error?.let { error ->
                                        Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    val result = TrackerImportResult(0, 0, 0, e.message ?: "Import failed")
                                    lastImportResult = result
                                    Toast.makeText(context, result.error ?: "Import failed", Toast.LENGTH_LONG).show()
                                } finally {
                                    isImporting = false
                                }
                            }
                        }
                    },
                    enabled = !isImporting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentGold,
                        contentColor = AmoledBlack
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    if (isImporting) {
                        CircularProgressIndicator(
                            color = AmoledBlack,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Importing ${service.title} Library...", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Import Full Library", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            lastImportResult?.let { res ->
                val summaryMsg = res.error
                    ?: "Imported ${res.imported} new · Updated ${res.updated} · Up to date ${res.skipped}"
                Text(
                    text = summaryMsg,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (res.error != null) Color(0xFFFCA5A5) else AccentGold
                )
            }

            if (verificationState is VerificationState.Failed &&
                (verificationState.message.contains("expired", ignoreCase = true) ||
                    verificationState.message.contains("401") ||
                    verificationState.message.contains("403")) &&
                service in listOf(
                    TrackerServiceId.ANILIST,
                    TrackerServiceId.MAL,
                    TrackerServiceId.TRAKT,
                    TrackerServiceId.SIMKL,
                    TrackerServiceId.BANGUMI,
                    TrackerServiceId.COMICK
                )
            ) {
                Button(
                    onClick = onLaunchOAuth,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    Text("Reconnect ${service.title}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }

            lastSyncMessage?.let { msg ->
                val isError = msg.contains("failed", ignoreCase = true) ||
                    msg.contains("error", ignoreCase = true) ||
                    msg.contains("expired", ignoreCase = true)
                Text(
                    text = msg,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isError) Color(0xFFFCA5A5) else AccentGold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (!isSyncingNow) {
                            scope.launch {
                                isSyncingNow = true
                                try {
                                    lastSyncMessage = onSyncNow()
                                } finally {
                                    isSyncingNow = false
                                }
                            }
                        }
                    },
                    enabled = !isSyncingNow,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    if (isSyncingNow) {
                        CircularProgressIndicator(
                            color = AccentGold,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Syncing...", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Text("Sync Now", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                OutlinedButton(
                    onClick = onDisconnect,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFF7F1D1D)),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Sign Out", color = Color(0xFFFCA5A5), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    // Connect / Credentials Form
    if (service == TrackerServiceId.STEAM) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(DarkSurfaceElevated)
                .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (connected) "Update Steam Credentials" else "Connect Steam",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = "Make sure Steam Profile & Game Details are public so owned games and playtime can import.",
                fontSize = 12.sp,
                color = TextSecondary
            )

            DetailTextInputRow(
                label = "Steam Web API Key",
                value = steamKeyInput,
                onValueChange = { steamKeyInput = it },
                placeholder = "32-character key from steamcommunity.com/dev/apikey",
                isMasked = !showSteamKey,
                onToggleMask = { showSteamKey = !showSteamKey }
            )

            DetailTextInputRow(
                label = "SteamID64 or Profile URL",
                value = steamIdInput,
                onValueChange = { steamIdInput = it },
                placeholder = "76561198... or custom profile name",
                isMasked = false,
                onToggleMask = null
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://steamcommunity.com/dev/apikey")))
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Get API Key", color = TextPrimary, fontSize = 12.sp)
                }
                Button(
                    onClick = { onSaveSteam(steamKeyInput, steamIdInput) },
                    enabled = steamKeyInput.isNotBlank() && steamIdInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Save & Verify", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    } else if (!connected) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(DarkSurfaceElevated)
                .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val supportsBrowserSignIn = service in listOf(
                TrackerServiceId.ANILIST,
                TrackerServiceId.MAL,
                TrackerServiceId.TRAKT,
                TrackerServiceId.SIMKL,
                TrackerServiceId.BANGUMI,
                TrackerServiceId.COMICK
            )

            if (supportsBrowserSignIn) {
                Button(
                    onClick = onLaunchOAuth,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text(
                        text = if (service == TrackerServiceId.SIMKL) "Connect with SIMKL PIN" else "Sign in with ${service.title}",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (service == TrackerServiceId.TRAKT) {
                    OutlinedButton(
                        onClick = onTraktDeviceCode,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Use 8-Character TV Activation Code", color = TextPrimary, fontSize = 12.5.sp)
                    }
                }
            } else {
                val tokenUrl = when (service) {
                    TrackerServiceId.VNDB -> "https://vndb.org/u/tokens"
                    TrackerServiceId.TMDB -> "https://www.themoviedb.org/settings/api"
                    TrackerServiceId.MDBLIST -> "https://mdblist.com/preferences/"
                    TrackerServiceId.HARDCOVER -> "https://hardcover.app/account/api"
                    else -> ""
                }
                if (service == TrackerServiceId.MDBLIST) {
                    Button(
                        onClick = { onMdblistOAuthSignIn() },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Sign in with MDBList Account", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "Connect directly with your MDBList account, or paste a personal API key below.",
                        fontSize = 11.5.sp,
                        color = TextSecondary
                    )
                }
                DetailTextInputRow(
                    label = if (service == TrackerServiceId.MDBLIST) "Personal API Key (Optional)" else "${service.title} Personal Token",
                    value = manualTokenInput,
                    onValueChange = { manualTokenInput = it },
                    placeholder = if (service == TrackerServiceId.MDBLIST) "Paste MDBList API key" else "Paste personal API token",
                    isMasked = !showTokenText,
                    onToggleMask = { showTokenText = !showTokenText }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (tokenUrl.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tokenUrl))) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = if (service == TrackerServiceId.MDBLIST) "Get API Key" else "Create Token",
                                color = TextPrimary,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Button(
                        onClick = { onSaveManualToken(manualTokenInput) },
                        enabled = manualTokenInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save & Connect", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(14.dp))
}

@Composable
private fun DetailTextInputRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    isMasked: Boolean,
    onToggleMask: (() -> Unit)?
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(DarkSurfaceCard)
                .border(1.dp, GlassBorder, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = if (isMasked) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier.weight(1f),
                textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
                cursorBrush = SolidColor(AccentGold),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(placeholder, color = TextSecondary.copy(alpha = 0.6f), fontSize = 12.sp)
                    }
                    inner()
                }
            )
            if (onToggleMask != null) {
                IconButton(onClick = onToggleMask, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = if (isMasked) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PinAuthorizeDialog(
    title: String,
    instruction: String,
    codeText: String,
    verifyUrl: String,
    onCopy: () -> Unit,
    onOpenUrl: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(DarkSurfaceElevated)
                .border(1.dp, GlassBorder, RoundedCornerShape(20.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = "$instruction ($verifyUrl)",
                fontSize = 12.sp,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(AmoledBlack)
                    .border(1.dp, AccentGold.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = codeText,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Black,
                    color = AccentGold,
                    letterSpacing = 4.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCopy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, GlassBorder)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy", color = TextPrimary, fontSize = 12.sp)
                }
                Button(
                    onClick = onOpenUrl,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Link", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun TrackerAutomationControlsSection(
    app: OmniTrackApplication
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefManager = app.preferenceManager
    val autoBindEnabled by prefManager.trackerAutoBindEnabled.collectAsState(
        initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedTrackerAutoBindEnabled
    )
    val autoPullEnabled by prefManager.trackerAutoPullEnabled.collectAsState(
        initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedTrackerAutoPullEnabled
    )
    val autoPushEnabled by prefManager.trackerAutoPushEnabled.collectAsState(
        initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedTrackerAutoPushEnabled
    )
    var showUnbindAllDialog by remember { mutableStateOf(false) }
    var isUnbinding by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "AUTOMATION & SYNC CONTROLS",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            color = TextSecondary
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(DarkSurfaceElevated)
                .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp)
        ) {
            TrackerAutomationToggleRow(
                title = "Auto-Bind Trackers",
                subtitle = "Automatically match and link tracker IDs when opening details",
                checked = autoBindEnabled,
                onCheckedChange = { enabled ->
                    scope.launch { prefManager.setTrackerAutoBindEnabled(enabled) }
                }
            )
            HorizontalDivider(color = GlassBorder, thickness = 0.5.dp)
            TrackerAutomationToggleRow(
                title = "Auto-Pull from Trackers",
                subtitle = "Automatically fetch progress updates on details open or app return",
                checked = autoPullEnabled,
                onCheckedChange = { enabled ->
                    scope.launch { prefManager.setTrackerAutoPullEnabled(enabled) }
                }
            )
            HorizontalDivider(color = GlassBorder, thickness = 0.5.dp)
            TrackerAutomationToggleRow(
                title = "Auto-Push to Trackers",
                subtitle = "Automatically send progress, status, and ratings to linked trackers",
                checked = autoPushEnabled,
                onCheckedChange = { enabled ->
                    scope.launch { prefManager.setTrackerAutoPushEnabled(enabled) }
                }
            )
            HorizontalDivider(color = GlassBorder, thickness = 0.5.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isUnbinding) { showUnbindAllDialog = true }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Unbind All Trackers (Entire Library)",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFEF4444)
                    )
                    Text(
                        text = "Unlink tracker IDs from every library entry without deleting local progress or files",
                        fontSize = 11.5.sp,
                        color = TextSecondary
                    )
                }
                if (isUnbinding) {
                    CircularProgressIndicator(
                        color = Color(0xFFEF4444),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }

    if (showUnbindAllDialog) {
        AlertDialog(
            onDismissRequest = { showUnbindAllDialog = false },
            containerColor = DarkSurfaceElevated,
            title = {
                Text(
                    text = "Unbind All Library Trackers?",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "This removes all linked tracker IDs from every entry in your library. Your entries, watch/read progress, ratings, notes, and local files will stay untouched.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showUnbindAllDialog = false
                    isUnbinding = true
                    scope.launch {
                        val count = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            val allIds = app.repository.getAllMediaOnce().map { it.id }
                            app.preferenceManager.markAllLibraryTrackersUnbound(allIds)
                            app.repository.unbindAllTrackersInLibrary()
                        }
                        isUnbinding = false
                        Toast.makeText(
                            context,
                            if (count > 0) "Unbound trackers from $count entries" else "No entries had bound trackers",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }) {
                    Text("Unbind All", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnbindAllDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun TrackerAutomationToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                color = TextSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AmoledBlack,
                checkedTrackColor = AccentGold,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
    }
}
