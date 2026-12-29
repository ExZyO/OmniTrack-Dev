package com.omnitrack.app.ui.screens.home.views

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.ui.graphics.vector.ImageVector

internal data class DeepSettingSearchItem(
    val icon: ImageVector,
    val title: String,
    val sectionBreadcrumb: String,
    val keywords: String,
    val onClick: () -> Unit
)

/**
 * Modular deep-search index for individual sub-settings across OmniTrack+.
 * Typing any nested toggle, slider, or feature in Settings immediately surfaces
 * direct one-tap jumps with section breadcrumbs.
 */
internal fun buildDeepSettingsSearchCatalog(
    onOpenHomeCustomizer: () -> Unit,
    onOpenDiscoverCustomizer: () -> Unit,
    onNavigateToVisualPresentation: () -> Unit,
    onNavigateToDetailsPageLayout: () -> Unit,
    onOpenPosterCustomization: () -> Unit,
    onNavigateToArtworkPriority: () -> Unit,
    onOpenEpisodeLayout: () -> Unit,
    onOpenTrackerAccounts: () -> Unit,
    onNavigateToManageCategories: () -> Unit,
    onOpenFanficSites: () -> Unit,
    onOpenReleaseAlerts: () -> Unit,
    onOpenBackupRestore: () -> Unit,
    onOpenApiConfig: () -> Unit,
    onNavigateToExternalApps: () -> Unit,
    onNavigateToLocalBooks: () -> Unit,
    onNavigateToChimanewBridge: () -> Unit,
    onNavigateToCatalogAddons: () -> Unit,
    onOpenPerformanceSheet: () -> Unit,
    onOpenDiagnostics: () -> Unit
): List<DeepSettingSearchItem> = listOf(
    // Performance & Smoothness
    DeepSettingSearchItem(
        icon = Icons.Default.Palette,
        title = "Startup Splash Color & Preview",
        sectionBreadcrumb = "Visual Presentation & Colors",
        keywords = "startup splash screen color accent launch animation preview logo theme",
        onClick = onNavigateToVisualPresentation
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Speed,
        title = "Hide Sync Progress Banner",
        sectionBreadcrumb = "Performance & Smoothness",
        keywords = "hide sync banner loading bar top progress status omnitrack sync",
        onClick = onOpenPerformanceSheet
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Speed,
        title = "Image Cache Limit (100 MB - 5 GB)",
        sectionBreadcrumb = "Performance & Smoothness",
        keywords = "image cache limit coil disk cache mb gb storage size slider budget",
        onClick = onOpenPerformanceSheet
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Speed,
        title = "Auto-Cache Library Covers & Retry Failed",
        sectionBreadcrumb = "Performance & Smoothness",
        keywords = "cache covers precache background cover download failed retry offline artwork",
        onClick = onOpenPerformanceSheet
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Speed,
        title = "Performance Mode & Smoothness",
        sectionBreadcrumb = "Performance & Smoothness",
        keywords = "performance mode lag fps stutter blur glass animations hardware bitmaps downsample prefetch",
        onClick = onOpenPerformanceSheet
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Speed,
        title = "Disable Glass Blur & Card Depth",
        sectionBreadcrumb = "Performance & Smoothness",
        keywords = "haze blur liquid glass card depth shadows glow reduce motion",
        onClick = onOpenPerformanceSheet
    ),

    // Visual Presentation & Language
    DeepSettingSearchItem(
        icon = Icons.Default.Palette,
        title = "Accent Color & App Theme",
        sectionBreadcrumb = "Visual Presentation & Colors",
        keywords = "accent color gold theme hex hue amoled palette ui colors",
        onClick = onNavigateToVisualPresentation
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Palette,
        title = "Preferred Title Language & English Fallback",
        sectionBreadcrumb = "Visual Presentation & Colors",
        keywords = "title language english romaji native anilist synonym alternate fallback korean japanese",
        onClick = onNavigateToVisualPresentation
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Palette,
        title = "Details Page Style (Hero / Centered / Classic)",
        sectionBreadcrumb = "Visual Presentation & Colors",
        keywords = "hero layout centered cover classic poster details style backdrop",
        onClick = onNavigateToVisualPresentation
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Palette,
        title = "Hide Poster Ratings (Tracker / User)",
        sectionBreadcrumb = "Poster Card Customization",
        keywords = "hide poster ratings stars score badge unrated top right",
        onClick = onOpenPosterCustomization
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.ViewModule,
        title = "Poster Size, Corner Radius & Landscape Mode",
        sectionBreadcrumb = "Poster Card Customization",
        keywords = "poster width columns corner radius landscape clearlogo labels hide titles",
        onClick = onOpenPosterCustomization
    ),

    // Built-in Reader, Local Books & External Apps
    DeepSettingSearchItem(
        icon = Icons.Default.AutoStories,
        title = "Readium Reader Engine (Beta)",
        sectionBreadcrumb = "External Apps > Local Books",
        keywords = "readium engine beta epub reader webview native renderer switch toggle",
        onClick = onNavigateToLocalBooks
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.AutoStories,
        title = "Hyphenate Split Words (Wrap Whole Words)",
        sectionBreadcrumb = "External Apps > Local Books > Built-in Reader Settings",
        keywords = "hyphenate hyphen split words wrap whole word newline justify reader typography",
        onClick = onNavigateToLocalBooks
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.AutoStories,
        title = "Continuous Chapter Scroll (Native only)",
        sectionBreadcrumb = "External Apps > Local Books > Built-in Reader Settings",
        keywords = "continuous chapter scroll seamless flow merge front matter pages break wall native only",
        onClick = onNavigateToLocalBooks
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.AutoStories,
        title = "Dict. Button Googles \"define + word\"",
        sectionBreadcrumb = "External Apps > Local Books > Built-in Reader Settings",
        keywords = "dict dictionary define word google search wiktionary lookup selection reader",
        onClick = onNavigateToLocalBooks
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.AutoStories,
        title = "Audiobook Player (.m4b, Style, Cinematic & Sync)",
        sectionBreadcrumb = "External Apps > Local Books > Audiobook Player Settings",
        keywords = "audiobook m4b mp3 player style compact full cover minimal cinematic backdrop chapter sync offset headphones badge",
        onClick = onNavigateToLocalBooks
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.AutoStories,
        title = "Audiobook Audio FX, Sleep Timer & Earbud Controls",
        sectionBreadcrumb = "External Apps > Local Books > Audiobook Player Settings",
        keywords = "audiobook skip silence voice boost night volume leveling sleep timer fade out shake extend smart rewind earbud bluetooth",
        onClick = onNavigateToLocalBooks
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.AutoStories,
        title = "Local Books Folder & EPUB Sync",
        sectionBreadcrumb = "External Apps > Local Books",
        keywords = "local books folder epub scan sync relink storage import reader backup",
        onClick = onNavigateToLocalBooks
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.AutoStories,
        title = "Reader Backup Import & Note Photos",
        sectionBreadcrumb = "External Apps > Local Books",
        keywords = "reader backup import mrpro highlights bookmarks notes photos folder",
        onClick = onNavigateToLocalBooks
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.SyncAlt,
        title = "Chimanew Bridge Sync, Auto-Add & Sources",
        sectionBreadcrumb = "External Apps > Chimanew Bridge",
        keywords = "chimanew bridge manga anime chapters sync auto add import unlinked migration tachibk backup",
        onClick = onNavigateToChimanewBridge
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.SyncAlt,
        title = "Catalog Addons (AIOMetadata / BingeCat)",
        sectionBreadcrumb = "External Apps > Catalog Addons",
        keywords = "catalog addons aiometadata bingecat stremio manifest",
        onClick = onNavigateToCatalogAddons
    ),

    // Categories, Home, Discover, Artwork & Details
    DeepSettingSearchItem(
        icon = Icons.Default.Folder,
        title = "Combine Books & Novels Tab",
        sectionBreadcrumb = "Categories & Media Types",
        keywords = "combine books novels light novel web novel subcategories merge tabs",
        onClick = onNavigateToManageCategories
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Folder,
        title = "Hide, Reorder & Manage Categories",
        sectionBreadcrumb = "Categories & Media Types",
        keywords = "hide category disable reorder tabs games anime manga comics fanfiction custom categories",
        onClick = onNavigateToManageCategories
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Home,
        title = "Home Shelves, Hero Carousel & Continue Tracking",
        sectionBreadcrumb = "Home & Hero Layout",
        keywords = "home shelves reorder hero banner carousel continue watching reading",
        onClick = onOpenHomeCustomizer
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Explore,
        title = "Discover Shelves, Spotlight & Blur",
        sectionBreadcrumb = "Discover Layout & Sections",
        keywords = "discover spotlight banner blur top 10 swipe queue ai toggle streaming",
        onClick = onOpenDiscoverCustomizer
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.ViewCarousel,
        title = "Details Sections & Quick Launch Button",
        sectionBreadcrumb = "Details Page Layout",
        keywords = "details sections reorder cast reviews recommendations trailers quick launch",
        onClick = onNavigateToDetailsPageLayout
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Image,
        title = "Cover & Banner Provider Priority",
        sectionBreadcrumb = "Artwork Priority",
        keywords = "cover priority banner priority anilist tmdb steamgriddb openlibrary bookwalker",
        onClick = onNavigateToArtworkPriority
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.ViewCarousel,
        title = "Episode, Chapter & Volume Grid Style",
        sectionBreadcrumb = "Episode & Volume Layout",
        keywords = "episode layout chapter list volume grid card scale",
        onClick = onOpenEpisodeLayout
    ),

    // Trackers, Backup, APIs, Alerts & Diagnostics
    DeepSettingSearchItem(
        icon = Icons.Default.CloudSync,
        title = "AniList, MAL, Trakt, Simkl, VNDB, Steam & Hardcover",
        sectionBreadcrumb = "Tracker Accounts",
        keywords = "anilist myanimelist mal trakt simkl bangumi vndb steam hardcover mdblist comick oauth",
        onClick = onOpenTrackerAccounts
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Public,
        title = "AO3, FanFiction.net & Forum Site Logins",
        sectionBreadcrumb = "Fanfiction Sites & Import",
        keywords = "ao3 archive of our own ffn fanfiction spacebattles sufficient velocity qq wattpad cookies",
        onClick = onOpenFanficSites
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Archive,
        title = "Create Backup, Restore, Repair & Clean Duplicate Reader Data",
        sectionBreadcrumb = "Backup, Restore & Repair",
        keywords = "backup restore omnibk export import artwork repair health deduplicate duplicate highlights bookmarks clean reader",
        onClick = onOpenBackupRestore
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.Key,
        title = "TMDb, IGDB, Gemini, SteamGridDB & OMDb Keys",
        sectionBreadcrumb = "API Keys & Integrations",
        keywords = "api key tmdb igdb gemini ai steamgriddb omdb mdblist klipy comic vine metron",
        onClick = onOpenApiConfig
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.NotificationsActive,
        title = "Discord Webhook & Telegram Release Alerts",
        sectionBreadcrumb = "Release Alerts (Discord / Telegram)",
        keywords = "discord webhook telegram bot notifications episode release drop alerts",
        onClick = onOpenReleaseAlerts
    ),
    DeepSettingSearchItem(
        icon = Icons.Default.BugReport,
        title = "Live Logcat, Crash Logs & Cache Tools",
        sectionBreadcrumb = "Diagnostics & Live Logcat",
        keywords = "logcat debug logs crash export clear cache storage",
        onClick = onOpenDiagnostics
    )
)
