package com.omnitrack.app.ui.screens.home.views

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.BuildConfig
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.preferences.PerformanceSettings
import com.omnitrack.app.data.preferences.PresentationSettings
import com.omnitrack.app.data.sync.TrackerTokens
import com.omnitrack.app.ui.components.ApiKeyConfigSheet
import com.omnitrack.app.ui.components.BackupRestoreSheet
import com.omnitrack.app.ui.components.BugReportSheet
import com.omnitrack.app.ui.components.PerformanceSettingsSheet
import com.omnitrack.app.ui.components.PosterCustomizationSheet
import com.omnitrack.app.ui.components.ReleaseAlertsSheet
import com.omnitrack.app.ui.components.TrackerAccountsSheet
import com.omnitrack.app.ui.screens.detail.components.EpisodeLayoutSheet
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch

private enum class SettingsSection(val title: String) {
    APPEARANCE("Appearance & Layout"),
    LIBRARY_TRACKING("Library & Tracking"),
    BACKUP_DATA("Backup & Data"),
    ADVANCED("Advanced"),
    ABOUT("About & Updates")
}

private data class SettingRowEntry(
    val icon: ImageVector,
    val title: String,
    val keywords: String,
    val trailingText: String? = null,
    val accentIcon: Boolean = false,
    val toggleChecked: Boolean? = null,
    val onToggleChanged: ((Boolean) -> Unit)? = null,
    val onClick: () -> Unit
)

@Composable
fun SettingsView(
    allMedia: List<MediaCardSummary>,
    onCheckUpdate: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onNavigateToArtworkPriority: () -> Unit = {},
    onNavigateToVisualPresentation: () -> Unit = {},
    onNavigateToDetailsPageLayout: () -> Unit = {},
    onNavigateToManageCategories: () -> Unit = {},
    onNavigateToExternalApps: () -> Unit = {},
    onNavigateToLocalBooks: () -> Unit = {},
    onNavigateToChimanewBridge: () -> Unit = {},
    onNavigateToCatalogAddons: () -> Unit = {},
    onOpenHomeCustomizer: () -> Unit = {},
    onOpenDiscoverCustomizer: () -> Unit = {},
    onOpenFanficSites: () -> Unit = {},
    onOpenOnboarding: () -> Unit = {},
    onOpenAboutLicenses: () -> Unit = {},
    searchFocusTrigger: Int = 0,
    scrollState: ScrollState = rememberScrollState(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as com.omnitrack.app.OmniTrackApplication }
    val prefManager = app.preferenceManager
    val tokenManager = app.trackerTokenManager
    val coroutineScope = rememberCoroutineScope()
    val presentationSettings by prefManager.presentationSettings.collectAsState(initial = PresentationSettings())
    val perfSettings by prefManager.performanceSettings.collectAsState(initial = PerformanceSettings())
    val checkUpdatesOnStartup by prefManager.checkUpdatesOnStartup.collectAsState(initial = true)
    val alertSettings by prefManager.releaseAlertSettings.collectAsState(
        initial = com.omnitrack.app.data.preferences.ReleaseAlertSettings()
    )
    val tokens by tokenManager.tokens.collectAsState(initial = TrackerTokens())
    val mdblistApiKey by prefManager.mdblistApiKey.collectAsState(initial = "")
    val mdblistTrackerEnabled by prefManager.mdblistTrackerEnabled.collectAsState(initial = false)
    val fanficConnectedSites by tokenManager.fanficConnectedSites.collectAsState(initial = emptySet())

    val connectedCount = remember(tokens, mdblistApiKey, mdblistTrackerEnabled) {
        listOf(
            tokens.anilistToken,
            tokens.malToken,
            tokens.traktToken,
            tokens.simklToken,
            tokens.comickToken,
            tokens.vndbToken,
            tokens.steamApiKey ?: tokens.steamId64,
            tokens.bangumiToken,
            tokens.tmdbToken,
            tokens.igdbToken,
            tokens.hardcoverToken,
            tokens.mdblistToken ?: if (mdblistTrackerEnabled && mdblistApiKey.isNotBlank()) mdblistApiKey else null
        ).count { !it.isNullOrBlank() }
    }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val searchFocusRequester = remember { FocusRequester() }
    BackHandler(enabled = searchQuery.isNotEmpty()) {
        searchQuery = ""
        focusManager.clearFocus(force = true)
    }
    LaunchedEffect(searchFocusTrigger) {
        if (searchFocusTrigger > 0) {
            kotlinx.coroutines.delay(60L)
            runCatching { searchFocusRequester.requestFocus() }
        }
    }
    var showApiConfigSheet by remember { mutableStateOf(false) }
    var showBackupRestoreSheet by remember { mutableStateOf(false) }
    var showTrackerAccountsSheet by remember { mutableStateOf(false) }
    var showPosterCustomizationSheet by remember { mutableStateOf(false) }
    var showEpisodeLayoutSheet by remember { mutableStateOf(false) }
    var showPerformanceSheet by remember { mutableStateOf(false) }
    var showReleaseAlertsSheet by remember { mutableStateOf(false) }
    var showBugReportSheet by remember { mutableStateOf(false) }

    val appearanceRows = listOf(
        SettingRowEntry(
            icon = Icons.Default.Home,
            title = "Home & Hero Layout",
            keywords = "home hero carousel customize reorder shelves layout timeline editorial",
            accentIcon = true,
            onClick = onOpenHomeCustomizer
        ),
        SettingRowEntry(
            icon = Icons.Default.Explore,
            title = "Discover Layout & Sections",
            keywords = "discover layout customize hide disable shelves categories banner",
            accentIcon = true,
            onClick = onOpenDiscoverCustomizer
        ),
        SettingRowEntry(
            icon = Icons.Default.Palette,
            title = "Visual Presentation & Colors",
            keywords = "theme colors accent hue hex amoled presentation hero classic backdrop blur",
            trailingText = presentationSettings.detailsPagePresentation.displayName,
            onClick = onNavigateToVisualPresentation
        ),
        SettingRowEntry(
            icon = Icons.Default.ViewCarousel,
            title = "Details Page Layout",
            keywords = "details layout sections reorder drag quick launch button",
            onClick = onNavigateToDetailsPageLayout
        ),
        SettingRowEntry(
            icon = Icons.Default.ViewModule,
            title = "Poster Card Customization",
            keywords = "poster card size corner radius depth landscape clearlogo",
            onClick = { showPosterCustomizationSheet = true }
        ),
        SettingRowEntry(
            icon = Icons.Default.Image,
            title = "Artwork Priority",
            keywords = "artwork priority cover banner provider anilist tmdb openlibrary local epub",
            onClick = onNavigateToArtworkPriority
        ),
        SettingRowEntry(
            icon = Icons.Default.ViewCarousel,
            title = "Episode & Volume Layout",
            keywords = "episode chapter volume layout grid card list scale",
            onClick = { showEpisodeLayoutSheet = true }
        )
    )

    val libraryTrackingRows = listOf(
        SettingRowEntry(
            icon = Icons.Default.CloudSync,
            title = "Tracker Accounts",
            keywords = "anilist mal trakt simkl bangumi vndb steam hardcover sync import login",
            trailingText = if (connectedCount > 0) "$connectedCount linked" else null,
            accentIcon = connectedCount > 0,
            onClick = { showTrackerAccountsSheet = true }
        ),
        SettingRowEntry(
            icon = Icons.Default.Folder,
            title = "Categories & Media Types",
            keywords = "categories media types hide disable reorder games anime comics fanfiction folders tabs library order visibility",
            onClick = onNavigateToManageCategories
        ),
        SettingRowEntry(
            icon = Icons.Default.Public,
            title = "Fanfiction Sites & Import",
            keywords = "fanfic ao3 ffn fanfiction spacebattles sufficient velocity qq cookies bookmarks",
            trailingText = if (fanficConnectedSites.isNotEmpty()) "${fanficConnectedSites.size} sites" else null,
            accentIcon = fanficConnectedSites.isNotEmpty(),
            onClick = onOpenFanficSites
        ),
        SettingRowEntry(
            icon = Icons.Default.NotificationsActive,
            title = "Release Alerts (Discord / Telegram)",
            keywords = "release alerts notifications discord webhook telegram bot episode drop",
            trailingText = when {
                !alertSettings.enabled -> null
                alertSettings.discordWebhookUrl.isNotBlank() ||
                    (alertSettings.telegramBotToken.isNotBlank() && alertSettings.telegramChatId.isNotBlank()) -> "Active"
                else -> "Needs setup"
            },
            accentIcon = alertSettings.enabled && (
                alertSettings.discordWebhookUrl.isNotBlank() ||
                    (alertSettings.telegramBotToken.isNotBlank() && alertSettings.telegramChatId.isNotBlank())
                ),
            onClick = { showReleaseAlertsSheet = true }
        )
    )

    val backupDataRows = listOf(
        SettingRowEntry(
            icon = Icons.Default.Archive,
            title = "Backup, Restore & Repair",
            keywords = "backup restore export import json csv xml artwork repair health check",
            onClick = { showBackupRestoreSheet = true }
        ),
        SettingRowEntry(
            icon = Icons.Default.Key,
            title = "API Keys & Integrations",
            keywords = "api key tmdb igdb gemini steamgriddb omdb mdblist klipy gif secret comic vine metron",
            onClick = { showApiConfigSheet = true }
        )
    )

    val advancedRows = listOf(
        SettingRowEntry(
            icon = Icons.Default.SyncAlt,
            title = "External Apps",
            keywords = "external apps local books epub novels folders moon reader pro sync mrpro chimanew bridge manga chapters categories tachibk backup catalog addons aiometadata bingecat",
            onClick = onNavigateToExternalApps
        ),
        SettingRowEntry(
            icon = Icons.Default.Speed,
            title = "Performance & Smoothness",
            keywords = "performance mode lag fps blur gpu animation cache memory optimization smooth",
            trailingText = if (perfSettings.performanceModeEnabled) "Perf Mode" else "Balanced",
            accentIcon = perfSettings.performanceModeEnabled,
            onClick = { showPerformanceSheet = true }
        ),
        SettingRowEntry(
            icon = Icons.AutoMirrored.Filled.Send,
            title = "Report a Bug",
            keywords = "report bug feedback problem crash broken send",
            accentIcon = true,
            onClick = { showBugReportSheet = true }
        ),
        SettingRowEntry(
            icon = Icons.Default.BugReport,
            title = "Diagnostics & Live Logcat",
            keywords = "diagnostics logs logcat debug crash cache",
            onClick = onOpenDiagnostics
        )
    )

    val aboutRows = listOf(
        SettingRowEntry(
            icon = Icons.Default.SystemUpdate,
            title = "Check for Updates",
            keywords = "update version release github apk actions build",
            trailingText = "v${BuildConfig.VERSION_NAME}",
            accentIcon = true,
            onClick = onCheckUpdate
        ),
        SettingRowEntry(
            icon = Icons.Default.SystemUpdate,
            title = "Check for Updates on Startup",
            keywords = "update startup launch auto check automatic version release disable enable",
            toggleChecked = checkUpdatesOnStartup,
            onToggleChanged = { enabled ->
                coroutineScope.launch { prefManager.setCheckUpdatesOnStartup(enabled) }
            },
            onClick = {
                coroutineScope.launch { prefManager.setCheckUpdatesOnStartup(!checkUpdatesOnStartup) }
            }
        ),
        SettingRowEntry(
            icon = Icons.Default.AutoAwesome,
            title = "Welcome Guide & Tutorial",
            keywords = "welcome onboarding tutorial guide setup getting started help",
            onClick = onOpenOnboarding
        ),
        SettingRowEntry(
            icon = Icons.Default.Info,
            title = "About OmniTrack & Licenses",
            keywords = "about schema version database library count license gpl credits tmdb dantotsu privacy",
            trailingText = "v31",
            onClick = onOpenAboutLicenses
        )
    )

    val allSections = remember(appearanceRows, libraryTrackingRows, backupDataRows, advancedRows, aboutRows) {
        listOf(
            "APPEARANCE & LAYOUT" to appearanceRows,
            "LIBRARY & TRACKING" to libraryTrackingRows,
            "BACKUP & DATA" to backupDataRows,
            "ADVANCED" to advancedRows,
            "ABOUT & UPDATES" to aboutRows
        )
    }

    val deepCatalog = remember(
        onOpenHomeCustomizer,
        onOpenDiscoverCustomizer,
        onNavigateToVisualPresentation,
        onNavigateToDetailsPageLayout,
        onNavigateToArtworkPriority,
        onNavigateToManageCategories,
        onOpenFanficSites,
        onNavigateToExternalApps,
        onNavigateToLocalBooks,
        onNavigateToChimanewBridge,
        onNavigateToCatalogAddons,
        onOpenDiagnostics
    ) {
        buildDeepSettingsSearchCatalog(
            onOpenHomeCustomizer = onOpenHomeCustomizer,
            onOpenDiscoverCustomizer = onOpenDiscoverCustomizer,
            onNavigateToVisualPresentation = onNavigateToVisualPresentation,
            onNavigateToDetailsPageLayout = onNavigateToDetailsPageLayout,
            onOpenPosterCustomization = { showPosterCustomizationSheet = true },
            onNavigateToArtworkPriority = onNavigateToArtworkPriority,
            onOpenEpisodeLayout = { showEpisodeLayoutSheet = true },
            onOpenTrackerAccounts = { showTrackerAccountsSheet = true },
            onNavigateToManageCategories = onNavigateToManageCategories,
            onOpenFanficSites = onOpenFanficSites,
            onOpenReleaseAlerts = { showReleaseAlertsSheet = true },
            onOpenBackupRestore = { showBackupRestoreSheet = true },
            onOpenApiConfig = { showApiConfigSheet = true },
            onNavigateToExternalApps = onNavigateToExternalApps,
            onNavigateToLocalBooks = onNavigateToLocalBooks,
            onNavigateToChimanewBridge = onNavigateToChimanewBridge,
            onNavigateToCatalogAddons = onNavigateToCatalogAddons,
            onOpenPerformanceSheet = { showPerformanceSheet = true },
            onOpenDiagnostics = onOpenDiagnostics
        )
    }

    val q = searchQuery.trim()
    val visibleGroups = remember(q, allSections) {
        if (q.isEmpty()) allSections
        else allSections.mapNotNull { (header, rows) ->
            val matched = rows.filter { row ->
                row.title.contains(q, ignoreCase = true) ||
                    row.keywords.contains(q, ignoreCase = true)
            }
            if (matched.isNotEmpty()) header to matched else null
        }
    }
    val matchedDeepSettings = remember(q, deepCatalog) {
        if (q.isEmpty()) emptyList()
        else {
            val tokens = q.lowercase().split(" ").filter { it.isNotBlank() }
            deepCatalog.filter { entry ->
                val haystack = "${entry.title} ${entry.sectionBreadcrumb} ${entry.keywords}".lowercase()
                tokens.all { tok -> haystack.contains(tok) }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp)
            .padding(bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column(modifier = Modifier.padding(top = 14.dp)) {
            Text(
                text = "Settings",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                letterSpacing = (-0.5).sp
            )
            Text(
                text = "${allMedia.size} tracked \u00B7 $connectedCount connected",
                fontSize = 12.sp,
                color = TextSecondary
            )
        }

        // Clean Flat Search Bar (searches across ALL nested settings)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = AccentGold,
                modifier = Modifier.size(16.dp)
            )
            Box(modifier = Modifier.weight(1f)) {
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
                    cursorBrush = SolidColor(AccentGold),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(searchFocusRequester)
                )
                if (searchQuery.isEmpty()) {
                    Text(
                        text = "Search settings...",
                        color = TextSecondary.copy(alpha = 0.65f),
                        fontSize = 13.5.sp
                    )
                }
            }
            if (searchQuery.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear",
                    tint = TextSecondary,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { searchQuery = "" }
                )
            }
        }

        // Body: Hairline-separated category groups + direct deep-setting jumps when searching
        if (visibleGroups.isEmpty() && matchedDeepSettings.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 40.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No matching settings for \"$searchQuery\"",
                    fontSize = 14.sp,
                    color = TextSecondary
                )
            }
        } else {
            if (matchedDeepSettings.isNotEmpty()) {
                SettingsDeepMatchesGroup(
                    title = "DIRECT SETTING MATCHES",
                    matches = matchedDeepSettings
                )
            }
            visibleGroups.forEach { (sectionTitle, rows) ->
                SettingsHairlineGroup(
                    title = sectionTitle,
                    rows = rows
                )
            }
            if (q.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 18.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .clickable {
                                com.omnitrack.app.ui.components.openDiscordInvite(context)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = com.omnitrack.app.ui.components.DiscordClydeIcon,
                            contentDescription = "Join Discord",
                            tint = AccentGold,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .clickable {
                                com.omnitrack.app.ui.components.openGitHubRepo(context)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = com.omnitrack.app.ui.components.GitHubMarkIcon,
                            contentDescription = "Open GitHub",
                            tint = AccentGold,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }

    if (showApiConfigSheet) {
        ApiKeyConfigSheet(
            preferenceManager = prefManager,
            onDismiss = { showApiConfigSheet = false }
        )
    }

    if (showBackupRestoreSheet) {
        BackupRestoreSheet(
            onDismiss = { showBackupRestoreSheet = false }
        )
    }

    if (showTrackerAccountsSheet) {
        TrackerAccountsSheet(
            onDismiss = { showTrackerAccountsSheet = false }
        )
    }

    if (showPosterCustomizationSheet) {
        PosterCustomizationSheet(
            preferenceManager = prefManager,
            onDismiss = { showPosterCustomizationSheet = false }
        )
    }

    if (showEpisodeLayoutSheet) {
        EpisodeLayoutSheet(
            preferenceManager = prefManager,
            onDismiss = { showEpisodeLayoutSheet = false }
        )
    }

    if (showPerformanceSheet) {
        PerformanceSettingsSheet(
            preferenceManager = prefManager,
            settings = perfSettings,
            onDismiss = { showPerformanceSheet = false }
        )
    }

    if (showBugReportSheet) {
        BugReportSheet(
            onDismiss = { showBugReportSheet = false }
        )
    }

    if (showReleaseAlertsSheet) {
        ReleaseAlertsSheet(
            preferenceManager = prefManager,
            onDismiss = { showReleaseAlertsSheet = false }
        )
    }
}

@Composable
private fun SettingsHairlineGroup(
    title: String,
    rows: List<SettingRowEntry>
) {
    Column {
        Text(
            text = title,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary.copy(alpha = 0.78f),
            letterSpacing = 1.sp,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        rows.forEach { row ->
            val isToggleRow = row.toggleChecked != null && row.onToggleChanged != null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = row.onClick)
                    .padding(vertical = if (isToggleRow) 7.dp else 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = row.icon,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(19.dp)
                )

                Text(
                    text = row.title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (isToggleRow) {
                    Switch(
                        checked = row.toggleChecked == true,
                        onCheckedChange = { row.onToggleChanged?.invoke(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = AmoledBlack,
                            checkedTrackColor = AccentGold,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = Color.White.copy(alpha = 0.10f)
                        )
                    )
                } else {
                    if (!row.trailingText.isNullOrBlank()) {
                        Text(
                            text = row.trailingText,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentGold
                        )
                    }

                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = TextSecondary.copy(alpha = 0.45f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.6.dp
            )
        }
    }
}

@Composable
private fun SettingsDeepMatchesGroup(
    title: String,
    matches: List<DeepSettingSearchItem>
) {
    Column {
        Text(
            text = title,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = AccentGold.copy(alpha = 0.88f),
            letterSpacing = 1.sp,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        matches.forEach { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = item.onClick)
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.sectionBreadcrumb,
                        fontSize = 11.5.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = TextSecondary.copy(alpha = 0.45f),
                    modifier = Modifier.size(18.dp)
                )
            }
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.6.dp
            )
        }
    }
}
