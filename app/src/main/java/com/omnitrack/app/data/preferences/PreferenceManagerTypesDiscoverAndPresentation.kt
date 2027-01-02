package com.omnitrack.app.data.preferences

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.VnNsfwFilterMode
import com.omnitrack.app.data.model.VnSpoilerLevel
import com.omnitrack.app.ui.theme.OmniAppTheme
import com.omnitrack.app.ui.theme.OmniThemeSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException

// Split from PreferenceManager.kt (pure move, no behaviour change).

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "omnitrack_settings")

data class GeminiModelOption(
    val id: String,
    val name: String,
    val description: String
)

val DEFAULT_GEMINI_MODELS = listOf(
    GeminiModelOption("gemini-helium", "Gemini Helium", "Recommended · Fast Next-Gen Workhorse"),
    GeminiModelOption("gemini-2.5-flash", "Gemini 2.5 Flash", "Fast & Reliable · Low Latency"),
    GeminiModelOption("gemini-4-hydrogen", "Gemini 4 Hydrogen", "Flagship Gemini 4"),
    GeminiModelOption("gemini-4-argon", "Gemini 4 Argon", "Balanced Gemini 4 Reasoning & Search"),
    GeminiModelOption("gemini-4-neon", "Gemini 4 Neon", "Flagship Deep Reasoning"),
    GeminiModelOption("gemini-4-carbon", "Gemini 4 Carbon", "Deep Gemini 4 Reasoning"),
    GeminiModelOption("gemini-3.8-flash", "Gemini 3.8 Flash", "Flagship Hybrid & Fast"),
    GeminiModelOption("gemini-3.7-flash", "Gemini 3.7 Flash", "Flagship Hybrid & Fast"),
    GeminiModelOption("gemini-3.5-flash", "Gemini 3.5 Flash", "Ultra Fast"),
    GeminiModelOption("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", "Highest Free Quota"),
    GeminiModelOption("gemini-3.1-flash-lite", "Gemini 3.1 Flash-Lite", "High Quota & Fast"),
    GeminiModelOption("gemini-3.1-pro-preview", "Gemini 3.1 Pro", "Deep Reasoning"),
    GeminiModelOption("gemini-2.5-pro", "Gemini 2.5 Pro", "Deep Reasoning & Analysis"),
    GeminiModelOption("gemini-2.0-flash", "Gemini 2.0 Flash", "Fast Hybrid"),
    GeminiModelOption("gemini-2.0-flash-lite", "Gemini 2.0 Flash-Lite", "High Quota")
)

@Serializable

data class CustomSeriesSeasonConfig(
    val seasonOrder: List<Int> = emptyList(),
    val customNames: Map<Int, String> = emptyMap(),
    val hiddenSeasons: Set<Int> = emptySet(),
    val customPosters: Map<Int, String> = emptyMap()
) {
    fun isEmpty(): Boolean =
        seasonOrder.isEmpty() && customNames.isEmpty() && hiddenSeasons.isEmpty() && customPosters.isEmpty()
}

@Immutable

data class PosterCardStyle(
    val widthDp: Int = 126,
    val cornerRadiusDp: Int = 12,
    val isLandscape: Boolean = false,
    val hideLabels: Boolean = false,
    val alwaysShowLandscapeClearlogo: Boolean = true,
    val cardDepthEnabled: Boolean = true,
    val cardDepthEdgeStrength: Int = 50,
    val cardDepthSheenStrength: Int = 35,
    val cardDepthEdgeCoverage: Int = 100,
    val cardDepthPostersEnabled: Boolean = true,
    val cardDepthContinueWatchingEnabled: Boolean = true,
    val cardDepthEpisodesEnabled: Boolean = true,
    val cardDepthCastEnabled: Boolean = true,
    val cardDepthTrailersEnabled: Boolean = true,
    val showQuickProgressOnCards: Boolean = false
)

enum class DiscoverLayoutStyle(val displayName: String, val description: String) {
    EDITORIAL_SPOTLIGHT("Layout A · Editorial Spotlight", "Clean header, #1 Trending dual-artwork spotlight & infinite 2:3 shelves"),
    HERO_CAROUSEL("Layout B · Full Hero Carousel", "Swipeable multi-slide hero banner at top of Discover above infinite shelves"),
    MINIMAL_RAILS("Layout C · Minimal Search-First", "No top banner — instant search bar, category chips & max visible shelves");

    companion object {
        fun fromName(name: String?): DiscoverLayoutStyle = when (name?.uppercase()) {
            "HERO_CAROUSEL" -> HERO_CAROUSEL
            "MINIMAL_RAILS" -> MINIMAL_RAILS
            else -> EDITORIAL_SPOTLIGHT
        }
    }
}

data class DiscoverShelfDef(
    val id: String,
    val category: MediaType,
    val shelfKey: String,
    val title: String
)

object DiscoverShelfCatalog {
    val allShelves: List<DiscoverShelfDef> = listOf(
        // MediaType.ALL overview shelves
        DiscoverShelfDef("ALL:anime_trending", MediaType.ALL, "anime_trending", "Trending Anime"),
        DiscoverShelfDef("ALL:manga_trending", MediaType.ALL, "manga_trending", "Trending Manga"),
        DiscoverShelfDef("ALL:comic_trending", MediaType.ALL, "comic_trending", "Trending Comics"),
        DiscoverShelfDef("ALL:novel_webnovels", MediaType.ALL, "novel_webnovels", "Popular Web Novels"),
        DiscoverShelfDef("ALL:show_trending", MediaType.ALL, "show_trending", "Trending TV Shows"),
        DiscoverShelfDef("ALL:movie_trending", MediaType.ALL, "movie_trending", "Trending Movies"),
        DiscoverShelfDef("ALL:book_trending", MediaType.ALL, "book_trending", "Trending Books"),
        DiscoverShelfDef("ALL:game_trending", MediaType.ALL, "game_trending", "Trending Games"),
        DiscoverShelfDef("ALL:vn_popular", MediaType.ALL, "vn_popular", "Popular Visual Novels"),

        // Anime
        DiscoverShelfDef("ANIME:trending", MediaType.ANIME, "trending", "Trending Anime Now"),
        DiscoverShelfDef("ANIME:popular", MediaType.ANIME, "popular", "All-Time Popular Anime"),
        DiscoverShelfDef("ANIME:top_rated", MediaType.ANIME, "top_rated", "Top Rated Anime"),

        // Manga
        DiscoverShelfDef("MANGA:trending", MediaType.MANGA, "trending", "Trending Manga"),
        DiscoverShelfDef("MANGA:manhwa", MediaType.MANGA, "manhwa", "Popular Manhwa (Korea)"),
        DiscoverShelfDef("MANGA:top_rated", MediaType.MANGA, "top_rated", "Top Rated Manga"),

        // Comics
        DiscoverShelfDef("COMIC:superhero", MediaType.COMIC, "superhero", "Trending & Acclaimed Runs"),
        DiscoverShelfDef("COMIC:pull_list", MediaType.COMIC, "pull_list", "New This Week (Pull List)"),
        DiscoverShelfDef("COMIC:indie", MediaType.COMIC, "indie", "Iconic Graphic Novels"),

        // Novels
        DiscoverShelfDef("NOVEL:top_webnovels", MediaType.NOVEL, "top_webnovels", "Popular Web Novels"),
        DiscoverShelfDef("NOVEL:wattpad_webnovels", MediaType.NOVEL, "wattpad_webnovels", "Popular on Wattpad"),
        DiscoverShelfDef("NOVEL:progression_webnovels", MediaType.NOVEL, "progression_webnovels", "Progression & LitRPG Web Novels"),
        DiscoverShelfDef("NOVEL:trending_ln", MediaType.NOVEL, "trending_ln", "Trending Light Novels"),
        DiscoverShelfDef("NOVEL:top_rated_ln", MediaType.NOVEL, "top_rated_ln", "Top Rated Light Novels"),

        // Fanfiction (AO3 + Wattpad + Asianfanfics live shelves)
        DiscoverShelfDef("ALL:fanfic_trending", MediaType.ALL, "fanfic_trending", "Popular Fanfiction (AO3)"),
        DiscoverShelfDef("FANFICTION:ao3_kudos", MediaType.FANFICTION, "ao3_kudos", "Most Kudosed on AO3"),
        DiscoverShelfDef("FANFICTION:wattpad_fanfic", MediaType.FANFICTION, "wattpad_fanfic", "Popular on Wattpad"),
        DiscoverShelfDef("FANFICTION:aff_trending", MediaType.FANFICTION, "aff_trending", "Popular on Asianfanfics"),
        DiscoverShelfDef("FANFICTION:aff_updated", MediaType.FANFICTION, "aff_updated", "Recently Updated on Asianfanfics"),
        DiscoverShelfDef("FANFICTION:ao3_updated", MediaType.FANFICTION, "ao3_updated", "Recently Updated on AO3"),
        DiscoverShelfDef("FANFICTION:ao3_complete", MediaType.FANFICTION, "ao3_complete", "Top Completed Works (20k+)"),
        DiscoverShelfDef("FANFICTION:ao3_crossovers", MediaType.FANFICTION, "ao3_crossovers", "Popular Crossovers"),

        // Books
        DiscoverShelfDef("BOOK:trending", MediaType.BOOK, "trending", "Trending This Week"),
        DiscoverShelfDef("BOOK:classics_poetry", MediaType.BOOK, "classics_poetry", "Classics & Epic Poetry"),
        DiscoverShelfDef("BOOK:scifi_fantasy", MediaType.BOOK, "scifi_fantasy", "Sci-Fi & Fantasy"),
        DiscoverShelfDef("BOOK:philosophy_nonfiction", MediaType.BOOK, "philosophy_nonfiction", "Philosophy & Non-Fiction"),
        DiscoverShelfDef("BOOK:audiobooks", MediaType.BOOK, "audiobooks", "Audiobooks"),

        // TV Shows
        DiscoverShelfDef("SHOW:trending", MediaType.SHOW, "trending", "Trending TV Shows"),
        DiscoverShelfDef("SHOW:top_rated", MediaType.SHOW, "top_rated", "Top Rated Series"),

        // Movies
        DiscoverShelfDef("MOVIE:trending", MediaType.MOVIE, "trending", "Trending Movies"),
        DiscoverShelfDef("MOVIE:top_rated", MediaType.MOVIE, "top_rated", "Top Rated Movies"),

        // Games
        DiscoverShelfDef("GAME:trending", MediaType.GAME, "trending", "Trending Now"),
        DiscoverShelfDef("GAME:top_rated", MediaType.GAME, "top_rated", "Top Critically Acclaimed"),
        DiscoverShelfDef("GAME:upcoming", MediaType.GAME, "upcoming", "Upcoming Releases"),

        // Visual Novels
        DiscoverShelfDef("VISUAL_NOVEL:popular", MediaType.VISUAL_NOVEL, "popular", "Popular Visual Novels"),
        DiscoverShelfDef("VISUAL_NOVEL:top_rated", MediaType.VISUAL_NOVEL, "top_rated", "Highest Rated Visual Novels")
    )

    fun shelvesForCategory(category: MediaType): List<DiscoverShelfDef> =
        allShelves.filter { it.category == category }
}

enum class HeroBannerBlurLevel(val displayName: String, val shortLabel: String, val radiusDp: Int) {
    OFF("Unblurred (Crisp)", "Off", 0),
    SUBTLE("Subtle Blur (6dp)", "Subtle", 6),
    MEDIUM("Medium Blur (14dp)", "Medium", 14),
    HEAVY("Heavy Blur (24dp)", "Heavy", 24);

    companion object {
        fun fromName(name: String?): HeroBannerBlurLevel = when (name?.uppercase()) {
            "SUBTLE" -> SUBTLE
            "MEDIUM" -> MEDIUM
            "HEAVY" -> HEAVY
            else -> OFF
        }

        fun parseOverrides(raw: String?): Map<String, HeroBannerBlurLevel> {
            if (raw.isNullOrBlank()) return emptyMap()
            return raw.split(",")
                .mapNotNull { entry ->
                    val parts = entry.split(":")
                    if (parts.size == 2) {
                        val cat = parts[0].trim().uppercase()
                        val lvl = runCatching { HeroBannerBlurLevel.valueOf(parts[1].trim().uppercase()) }.getOrNull()
                        if (cat.isNotBlank() && lvl != null) cat to lvl else null
                    } else null
                }
                .toMap()
        }

        fun encodeOverrides(map: Map<String, HeroBannerBlurLevel>): String =
            map.entries.joinToString(",") { "${it.key}:${it.value.name}" }

        fun resolveBlurDp(
            mediaType: MediaType?,
            universal: HeroBannerBlurLevel,
            overrides: Map<String, HeroBannerBlurLevel>
        ): Int {
            val level = mediaType?.let { overrides[it.name] } ?: universal
            return level.radiusDp
        }
    }
}

data class DiscoverCustomizationSettings(
    val layoutStyle: DiscoverLayoutStyle = DiscoverLayoutStyle.EDITORIAL_SPOTLIGHT,
    val showSpotlightBanner: Boolean = true,
    val dimHeroBanner: Boolean = true,
    val showQuickSearchChips: Boolean = true,
    val showSubFilters: Boolean = true,
    val showInYourLibraryShelf: Boolean = true,
    val showCustomEntryCard: Boolean = true,
    val showAiToggle: Boolean = true,
    val showStreamingServices: Boolean = true,
    val showTop10Today: Boolean = true,
    val showDailyCriticsPick: Boolean = true,
    val showTasteMatched: Boolean = true,
    val showCuratedRows: Boolean = true,
    val showSwipeQueueButton: Boolean = true,
    val disabledCategories: Set<String> = emptySet(),
    val disabledShelves: Set<String> = emptySet(),
    val shelfOrders: Map<String, List<String>> = emptyMap(),
    val universalBannerBlur: HeroBannerBlurLevel = HeroBannerBlurLevel.OFF,
    val categoryBannerBlurOverrides: Map<String, HeroBannerBlurLevel> = emptyMap()
) {
    fun resolveBannerBlurDp(mediaType: MediaType?): Int =
        HeroBannerBlurLevel.resolveBlurDp(mediaType, universalBannerBlur, categoryBannerBlurOverrides)
}

val DEFAULT_ALERT_MEDIA_TYPES = setOf(
    "ANIME", "SHOW", "MANGA", "NOVEL", "MOVIE", "COMIC", "BOOK", "GAME", "VISUAL_NOVEL"
)

data class ReleaseAlertSettings(
    val enabled: Boolean = false,
    val discordWebhookUrl: String = "",
    val telegramBotToken: String = "",
    val telegramChatId: String = "",
    val currentlyTrackingOnly: Boolean = true,
    val includeArtwork: Boolean = true,
    val notifiedKeys: Set<String> = emptySet(),
    val enabledMediaTypes: Set<String> = DEFAULT_ALERT_MEDIA_TYPES
)

enum class DetailsPagePresentation(val displayName: String, val description: String) {
    HERO("Hero Layout", "Full-bleed edge-to-edge banner, pure AMOLED canvas"),
    CENTERED_COVER("Centered Cover", "Centered 2:3 cover art with ambient glow, no wide banner"),
    CLASSIC("Classic Poster", "Overlaid Poster, Floating Information");

    companion object {
        fun fromName(name: String?): DetailsPagePresentation = when (name) {
            "CENTERED_COVER" -> CENTERED_COVER
            "CLASSIC" -> CLASSIC
            "HERO", "UNBLOCKED_HERO" -> HERO
            else -> HERO
        }
    }
}

enum class ExternalLaunchButtonWidth(val displayName: String) {
    LEFT("Left"),
    CENTERED("Centered"),
    FULL_WIDTH("Full Width");

    companion object {
        fun fromName(name: String?): ExternalLaunchButtonWidth =
            entries.firstOrNull { it.name == name } ?: CENTERED
    }
}

@Serializable

data class LocalEpubFolderConfig(
    val id: String,
    val treeUri: String,
    val displayName: String,
    val combineSeries: Boolean = true,
    val lastScannedMs: Long = 0L,
    val epubCount: Int = 0
)

@Serializable

data class LocalBooksSettings(
    val folders: List<LocalEpubFolderConfig> = emptyList(),
    val moonSyncFolderUri: String? = null,
    val moonSyncFolderName: String? = null,
    val moonLastSyncedMs: Long = 0L,
    val autoSyncOnReturn: Boolean = true,
    val autoLinkOnlineMetadata: Boolean = false,
    val useArtworkPriorityForLocalBooks: Boolean = true,
    val preferMoonReader: Boolean = true,
    val syncMoonShelvesAsCategories: Boolean = false,
    val hasSeenLocalBooksTutorial: Boolean = false,
    val hideSyncLoadingBanner: Boolean = false,
    val moonCreatedCategoryIds: Set<Long> = emptySet(),
    val pickerFolderUri: String? = null,
    val pickerFolderName: String? = null
)

@Serializable

data class ChimanewBridgeSettings(
    val instantChapterSync: Boolean = true,
    val syncMangaCategoriesOnly: Boolean = true,
    val keepHighestAcrossDuplicates: Boolean = true,
    val autoSyncOnStartup: Boolean = true,
    val autoImportNewChimanewTitles: Boolean = false,
    val autoMatchByNameOnly: Boolean = false,
    val lastSyncedMs: Long = 0L,
    val lastSyncSummary: String = "",
    val lastStartupError: String? = null,
    val hasSeenChimanewTutorial: Boolean = false
)

@Serializable

data class CatalogAddonCatalogDef(
    val type: String,
    val id: String,
    val name: String,
    val supportsSearch: Boolean = false,
    val isSearchOnly: Boolean = false
)

@Serializable

data class InstalledCatalogAddon(
    val id: String,
    val name: String,
    val manifestUrl: String,
    val baseUrl: String,
    val queryString: String = "",
    val enabled: Boolean = true,
    val showOnHome: Boolean = true,
    val showInDiscover: Boolean = true,
    val supportsMeta: Boolean = false,
    val catalogs: List<CatalogAddonCatalogDef> = emptyList()
)


@Immutable
@Serializable
data class CatalogAddonsSettings(
    val addons: List<InstalledCatalogAddon> = emptyList(),
    val useAddonsForDetailsMeta: Boolean = true,
    val disabledHomeAddonRailIds: Set<String> = emptySet()
)

enum class BannerSizing(val displayName: String, val description: String) {
    CINEMA_SHOWCASE("Cinema Showcase Card", "Widescreen 16:9 + Ambient Aura"),
    FULL_BLEED("Full-Bleed Hero", "Edge-to-edge tall showcase")
}

enum class FallbackBackgroundStyle(val displayName: String, val description: String) {
    CINEMATIC_BLUR("Cinematic Blur", "Gentle ambient micro-blurred glow"),
    DOMINANT_COLOR("Ambient Palette Glow", "Dynamic dominant color extraction"),
    SOLID_BLACK("Solid AMOLED", "Pure OLED black without aura")
}

enum class EpisodeLayoutMode(val displayName: String, val description: String) {
    HORIZONTAL("Horizontal Carousel", "16:9 widescreen scrolling cards with in-image metadata"),
    LIST("Vertical Compact List", "Classic Nuvio side-by-side list with thumbnail on left"),
    VERTICAL_CARD("Vertical Hero Cards", "Full-width 16:9 vertical cards with in-image metadata"),
    POSTER_GRID("Poster Grid", "3-column cover art poster grid for Light Novels & Volumes"),
    TEXT_ONLY("Text Checklist", "Clean text-only rows inspired by Books layout — zero thumbnails");

    companion object {
        fun fromName(name: String?): EpisodeLayoutMode = when (name?.uppercase()) {
            "HORIZONTAL" -> HORIZONTAL
            "VERTICAL_CARD" -> VERTICAL_CARD
            "POSTER_GRID" -> POSTER_GRID
            "TEXT_ONLY" -> TEXT_ONLY
            else -> LIST
        }
    }
}

@Serializable

enum class HomeRowKey(val displayName: String, val description: String) {
    CONTINUE("Continue Tracking", "Active items you are watching, reading, or playing"),
    UP_NEXT("Up Next & Release Radar", "Live airing episodes & upcoming calendar releases"),
    STATS("Compact Stats Strip", "Active count, streak & tap for 90-day insights"),
    RECENT("Recently Updated", "Latest additions and progress updates"),
    PLAN("Plan to Track", "Your queued backlog across all media"),
    FAVORITES("Favorites & Top Rated", "Your highest-rated and favorite titles"),
    COMPLETED("Completed", "Finished titles in your collection"),
    ON_HOLD("On Hold", "Paused entries waiting to be resumed"),
    DROPPED("Dropped", "Titles you decided to stop tracking"),
    CUSTOM_CATEGORIES("Custom Categories", "Horizontal shelves for your visible custom categories"),
    CATALOG_ADDONS("Catalog Addon Shelves", "Custom catalog rows from your installed addons"),
    DISCOVER_TASTE_MATCHED("Because You Liked", "Personalized picks matched to your highest-rated titles"),
    DISCOVER_TOP_10("Top 10 Today", "Numbered countdown of today's most popular titles"),
    DISCOVER_CRITICS_PICK("Daily Critics' Pick", "Acclaimed spotlight recommendation updated daily"),
    TRENDING("Trending Now", "Live trending anime, shows, movies & books"),
    DISCOVER_SWIPE_QUEUE("Discovery Queue", "Quick-swipe card deck of personalized picks"),
    DISCOVER_STREAMING("Browse by Streaming Service", "Filter catalogs by Netflix, Crunchyroll, Max & more"),
    DISCOVER_CURATED("Curated Spotlight Lists", "Under 90 Min, Hidden Gems, Limited Series & decade rails"),
    DISCOVER_ANIME("Trending Anime", "Live trending anime from AniList"),
    DISCOVER_MANGA("Trending Manga", "Live trending manga & manhwa"),
    DISCOVER_COMICS("Trending Comics", "Acclaimed comic runs & weekly pull list"),
    DISCOVER_NOVELS("Top Web & Light Novels", "Popular web novels & light novels"),
    DISCOVER_BOOKS("Trending Books", "Trending fiction, classics & sci-fi"),
    DISCOVER_SHOWS("Trending TV Shows", "Popular & top-rated TV series"),
    DISCOVER_MOVIES("Trending Movies", "Popular & top-rated films"),
    DISCOVER_GAMES("Trending Games", "Trending & acclaimed games"),
    DISCOVER_VNS("Top Visual Novels", "Popular & top-rated visual novels"),
    DISCOVER_FANFICTION("Popular Fanfiction", "Most-kudosed AO3 works & crossovers")
}


@Serializable
data class HomeRowItem(
    val key: HomeRowKey,
    val isEnabled: Boolean = true
)

object HomeLayoutDefaults {
    private val defaultEnabledHighlightKeys = setOf(
        HomeRowKey.DISCOVER_TASTE_MATCHED,
        HomeRowKey.DISCOVER_TOP_10,
        HomeRowKey.DISCOVER_CRITICS_PICK
    )

    val defaultRows: List<HomeRowItem> = HomeRowKey.entries.map { key ->
        val enabled = !key.name.startsWith("DISCOVER_") || key in defaultEnabledHighlightKeys
        HomeRowItem(key = key, isEnabled = enabled)
    }
}

enum class HomeShelfPosterSize(val displayName: String, val widthDp: Int, val heightDp: Int) {
    COMPACT("Compact", 96, 144),
    STANDARD("Standard", 114, 170),
    LARGE("Large", 136, 204);

    companion object {
        fun fromName(name: String?): HomeShelfPosterSize = when (name?.uppercase()) {
            "COMPACT" -> COMPACT
            "LARGE" -> LARGE
            else -> STANDARD
        }
    }
}

enum class HomeHeroSource(val displayName: String) {
    ALL_MIXED("All Sources Mixed"),
    CONTINUE("Continue Tracking"),
    FAVORITES("Favorites"),
    PLAN_TO_TRACK("Plan to Track"),
    RECENT("Recently Updated"),
    TRENDING("Trending");

    companion object {
        fun fromName(name: String?): HomeHeroSource = when (name?.uppercase()) {
            "ALL_MIXED" -> ALL_MIXED
            "FAVORITES" -> FAVORITES
            "PLAN_TO_TRACK" -> PLAN_TO_TRACK
            "RECENT" -> RECENT
            "TRENDING" -> TRENDING
            else -> CONTINUE
        }
    }
}

enum class ContinueTrackingStyle(val displayName: String, val description: String) {
    CARD("16:9 Card", "Full-bleed widescreen artwork with overlay & bottom bar"),
    WIDE("Wide Split", "Left artwork strip with right-side details & progress"),
    POSTER("Vertical Poster", "2:3 poster with floating progress pill & title below");

    companion object {
        fun fromName(name: String?): ContinueTrackingStyle = when (name?.uppercase()) {
            "WIDE" -> WIDE
            "POSTER" -> POSTER
            else -> CARD
        }
    }
}

@Immutable

data class HomeHeroSettings(
    val showHero: Boolean = true,
    val heroSource: HomeHeroSource = HomeHeroSource.CONTINUE,
    val heroSources: Set<String> = setOf("CONTINUE", "FAVORITES", "TRENDING"),
    val heroCategoryMode: String = "ALL", // "ALL", "FOLLOW_HOME", "CUSTOM", "CUSTOM_CATEGORIES"
    val heroCategories: Set<String> = emptySet(),
    val heroCustomCategoryIds: Set<Long> = emptySet(),
    val slideCount: Int = 8, // 5, 8, 12, 20, 0 = Unlimited
    val slideOrder: String = "RECENT", // "RECENT", "SHUFFLE", "TOP_RATED", "INTERLEAVED"
    val autoRotate: Boolean = true,
    val autoRotateSeconds: Int = 6, // 0 = Off, 4, 6, 9, 12
    val heroHeightPreset: String = "STANDARD", // "COMPACT", "STANDARD", "TALL"
    val dimBanner: Boolean = true,
    val allowCroppedFallback: Boolean = false,
    val strictMode: Boolean = false,
    val strictRequirements: Set<String> = setOf("banner", "cover"),
    val metadataLayout: Int = 0, // 0 = Clean Separation, 1 = Stacked, 2 = Compact, 3 = Button-Integrated
    val showRatings: Boolean = true,
    val ratingFormat: Int = 0, // 0 = Golden Star, 1 = Percentage, 2 = Star + Source, 3 = Multi-Source
    val showUnreadBadge: Boolean = true,
    val statusFilters: Set<String> = emptySet(),
    val continueTrackingStyle: ContinueTrackingStyle = ContinueTrackingStyle.CARD,
    val homeDashboardStyle: String = "EDITORIAL", // "EDITORIAL" (Option A) or "COMPACT" (Option C)
    val showQuickPlusOnContinue: Boolean = true,
    val shelfPosterSize: HomeShelfPosterSize = HomeShelfPosterSize.STANDARD,
    val shelfPosterWidthDp: Int = 114,
    val shelfItemLimit: Int = 0, // 0 = Unlimited (Infinite), or 8 / 12 / 20
    val defaultCategory: MediaType = MediaType.ALL,
    val universalBannerBlur: HeroBannerBlurLevel = HeroBannerBlurLevel.OFF,
    val categoryBannerBlurOverrides: Map<String, HeroBannerBlurLevel> = emptyMap()
) {
    fun resolveBannerBlurDp(mediaType: MediaType?): Int =
        HeroBannerBlurLevel.resolveBlurDp(mediaType, universalBannerBlur, categoryBannerBlurOverrides)
}

enum class PreferredTitleLanguage(val displayName: String, val description: String) {
    ENGLISH("English", "Prefer official English localization (e.g. The Apothecary Diaries)"),
    ROMAJI("Romaji", "Prefer Japanese romanized titles (e.g. Kusuriya no Hitorigoto)"),
    NATIVE("Native Japanese", "Prefer original Japanese kanji / kana script")
}

data class PresentationSettings(
    val detailsPagePresentation: DetailsPagePresentation = DetailsPagePresentation.HERO,
    val autoCenterCoverWhenNoBanner: Boolean = true,
    val bannerSizing: BannerSizing = BannerSizing.FULL_BLEED,
    val fallbackBackgroundStyle: FallbackBackgroundStyle = FallbackBackgroundStyle.CINEMATIC_BLUR,
    val universalBannerBlur: HeroBannerBlurLevel = HeroBannerBlurLevel.OFF,
    val categoryBannerBlurOverrides: Map<String, HeroBannerBlurLevel> = emptyMap()
) {
    fun resolveBannerBlurDp(mediaType: MediaType?): Int =
        HeroBannerBlurLevel.resolveBlurDp(mediaType, universalBannerBlur, categoryBannerBlurOverrides)
}

enum class LibraryDisplayMode(val displayName: String) {
    COMPACT_GRID("Compact Grid"),
    COMFORTABLE_GRID("Comfortable Grid"),
    COVER_ONLY_GRID("Cover-Only Grid"),
    LIST("List");

    companion object {
        fun fromName(name: String?): LibraryDisplayMode = when (name?.uppercase()) {
            "COMFORTABLE_GRID" -> COMFORTABLE_GRID
            "COVER_ONLY_GRID" -> COVER_ONLY_GRID
            "LIST" -> LIST
            else -> COMPACT_GRID
        }
    }
}

enum class LibraryGroupCardStyle(val title: String) {
    STACK_PEEK("Layered Stack"),
    SPLIT_SHOWCASE("Split Collage"),
    BENTO_GRID("Bento Mosaic");

    companion object {
        fun fromName(name: String?): LibraryGroupCardStyle = when (name?.uppercase()) {
            "SPLIT_SHOWCASE" -> SPLIT_SHOWCASE
            "BENTO_GRID" -> BENTO_GRID
            else -> STACK_PEEK
        }
    }
}

enum class LibraryGroupMode(val displayName: String, val subtitle: String) {
    BY_MEDIA_TYPE("By Media Type", "Tabs for All, Anime, Manga, TV, Books..."),
    BY_CATEGORY("By Custom Category", "Tabs for your visible custom categories"),
    BY_STATUS("By Tracking Status", "Tabs for In Progress, Completed, Planned, Hold, Dropped"),
    BY_TRACKER("By Tracker / Source", "Tabs for AniList, MAL, TMDb, Trakt, Steam, VNDB, Local"),
    UNGROUPED("Ungrouped", "Single unified grid without tabs");

    companion object {
        fun fromName(name: String?): LibraryGroupMode = when (name?.uppercase()) {
            "BY_CATEGORY" -> BY_CATEGORY
            "BY_STATUS" -> BY_STATUS
            "BY_TRACKER" -> BY_TRACKER
            "UNGROUPED" -> UNGROUPED
            else -> BY_MEDIA_TYPE
        }
    }
}

enum class LibrarySortOption(val displayName: String) {
    RECENT("Last Updated"),
    ALPHA("Alphabetical"),
    COMMUNITY_RATING("Community Rating"),
    MY_RATING("My Rating"),
    TOTAL("Total Count"),
    REMAINING("Remaining Left"),
    PROGRESS("Progress %"),
    RANDOM("Random");

    companion object {
        fun fromName(name: String?): LibrarySortOption = when (name?.uppercase()) {
            "ALPHA", "TITLE" -> ALPHA
            "COMMUNITY_RATING", "RATING" -> COMMUNITY_RATING
            "MY_RATING" -> MY_RATING
            "TOTAL" -> TOTAL
            "REMAINING" -> REMAINING
            "PROGRESS" -> PROGRESS
            "RANDOM" -> RANDOM
            else -> RECENT
        }
    }
}

enum class TriStateFilter {
    OFF,
    INCLUDE,
    EXCLUDE;

    fun next(): TriStateFilter = when (this) {
        OFF -> INCLUDE
        INCLUDE -> EXCLUDE
        EXCLUDE -> OFF
    }

    companion object {
        fun fromName(name: String?): TriStateFilter = when (name?.uppercase()) {
            "INCLUDE" -> INCLUDE
            "EXCLUDE" -> EXCLUDE
            else -> OFF
        }
    }
}

