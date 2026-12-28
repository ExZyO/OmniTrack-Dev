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

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "omnitrack_settings")

data class GeminiModelOption(
    val id: String,
    val name: String,
    val description: String
)

val DEFAULT_GEMINI_MODELS = listOf(
    GeminiModelOption("gemini-4-hydrogen", "Gemini 4 Hydrogen", "Recommended Default · Fastest Flagship Gemini 4"),
    GeminiModelOption("gemini-4-argon", "Gemini 4 Argon", "Balanced Gemini 4 Reasoning & Search"),
    GeminiModelOption("gemini-4-neon", "Gemini 4 Neon", "Lightweight Gemini 4 · High Quota"),
    GeminiModelOption("gemini-4-carbon", "Gemini 4 Carbon", "Deep Gemini 4 Reasoning"),
    GeminiModelOption("gemini-3.8-flash", "Gemini 3.8 Flash", "Flagship Hybrid & Fast"),
    GeminiModelOption("gemini-3.7-flash", "Gemini 3.7 Flash", "Flagship Hybrid & Fast"),
    GeminiModelOption("gemini-3.5-flash", "Gemini 3.5 Flash", "Ultra Fast"),
    GeminiModelOption("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", "Highest Free Quota"),
    GeminiModelOption("gemini-3.1-flash-lite", "Gemini 3.1 Flash-Lite", "High Quota & Fast"),
    GeminiModelOption("gemini-3.1-pro-preview", "Gemini 3.1 Pro", "Deep Reasoning"),
    GeminiModelOption("gemini-2.5-flash", "Gemini 2.5 Flash", "Recommended · Fast & Intelligent"),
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

@Immutable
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
    val slideCount: Int = 10, // 5, 8, 12, 15, 20, 0 = Unlimited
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

@Immutable
@Serializable
data class CachedMultiRatings(
    val imdbScore: Float? = null,
    val tmdbScore: Float? = null,
    val traktScore: Int? = null,
    val audienceScore: Int? = null,
    val rtScore: Int? = null,
    val metacriticScore: Int? = null,
    val anilistScore: Float? = null,
    val malScore: Float? = null,
    val bangumiScore: Float? = null,
    val kitsuScore: Float? = null,
    val mangaUpdatesScore: Float? = null,
    val igdbUserScore: Float? = null,
    val igdbCriticScore: Int? = null,
    val steamPositivePct: Int? = null,
    val vndbScore: Float? = null,
    val hardcoverRating: Float? = null,
    val openLibraryRating: Float? = null,
    val appleBooksRating: Float? = null,
    val updatedAtMs: Long = 0L
) {
    fun mergeWith(other: CachedMultiRatings): CachedMultiRatings = CachedMultiRatings(
        imdbScore = other.imdbScore?.takeIf { it > 0f } ?: imdbScore,
        tmdbScore = other.tmdbScore?.takeIf { it > 0f } ?: tmdbScore,
        traktScore = other.traktScore?.takeIf { it > 0 } ?: traktScore,
        audienceScore = other.audienceScore?.takeIf { it > 0 } ?: audienceScore,
        rtScore = other.rtScore?.takeIf { it > 0 } ?: rtScore,
        metacriticScore = other.metacriticScore?.takeIf { it > 0 } ?: metacriticScore,
        anilistScore = other.anilistScore?.takeIf { it > 0f } ?: anilistScore,
        malScore = other.malScore?.takeIf { it > 0f } ?: malScore,
        bangumiScore = other.bangumiScore?.takeIf { it > 0f } ?: bangumiScore,
        kitsuScore = other.kitsuScore?.takeIf { it > 0f } ?: kitsuScore,
        mangaUpdatesScore = other.mangaUpdatesScore?.takeIf { it > 0f } ?: mangaUpdatesScore,
        igdbUserScore = other.igdbUserScore?.takeIf { it > 0f } ?: igdbUserScore,
        igdbCriticScore = other.igdbCriticScore?.takeIf { it > 0 } ?: igdbCriticScore,
        steamPositivePct = other.steamPositivePct?.takeIf { it > 0 } ?: steamPositivePct,
        vndbScore = other.vndbScore?.takeIf { it > 0f } ?: vndbScore,
        hardcoverRating = other.hardcoverRating?.takeIf { it > 0f } ?: hardcoverRating,
        openLibraryRating = other.openLibraryRating?.takeIf { it > 0f } ?: openLibraryRating,
        appleBooksRating = other.appleBooksRating?.takeIf { it > 0f } ?: appleBooksRating,
        updatedAtMs = maxOf(updatedAtMs, other.updatedAtMs)
    )

    fun hasAnyScore(): Boolean = listOfNotNull(
        imdbScore, tmdbScore, anilistScore, malScore, bangumiScore, kitsuScore,
        mangaUpdatesScore, igdbUserScore, vndbScore, hardcoverRating, openLibraryRating, appleBooksRating
    ).any { it > 0f } || listOfNotNull(
        traktScore, audienceScore, rtScore, metacriticScore, igdbCriticScore, steamPositivePct
    ).any { it > 0 }
}

fun heroRatingsCacheKey(mediaId: Long?, mediaType: MediaType, title: String): String =
    if (mediaId != null && mediaId > 0L) "id:$mediaId" else "${mediaType.name}:${title.trim().lowercase()}"

@Serializable
data class CategoryLibraryFilterState(
    val selectedStatus: String = "ALL",
    val filterStarted: TriStateFilter = TriStateFilter.OFF,
    val filterCompleted: TriStateFilter = TriStateFilter.OFF,
    val filterUnread: TriStateFilter = TriStateFilter.OFF,
    val filterRated: TriStateFilter = TriStateFilter.OFF,
    val filterFavorite: TriStateFilter = TriStateFilter.OFF,
    val filterTrackers: Set<String> = emptySet(),
    val filterIncludeCategoryIds: Set<Long> = emptySet(),
    val filterExcludeCategoryIds: Set<Long> = emptySet(),
    val filterGroupsOnly: Boolean = false,
    val filterLocalEpubsOnly: Boolean = false,
    val filterMediaTypes: Set<String> = emptySet()
)

@Immutable
data class ChimanewLibrarySettings(
    val displayMode: LibraryDisplayMode = LibraryDisplayMode.COMPACT_GRID,
    val portraitColumns: Int = 4, // 0 = Auto, 2..6
    val landscapeColumns: Int = 6, // 4..8
    val groupMode: LibraryGroupMode = LibraryGroupMode.BY_MEDIA_TYPE,
    val sortOption: LibrarySortOption = LibrarySortOption.RECENT,
    val sortAscending: Boolean = false,
    val filterStarted: TriStateFilter = TriStateFilter.OFF,
    val filterCompleted: TriStateFilter = TriStateFilter.OFF,
    val filterUnread: TriStateFilter = TriStateFilter.OFF,
    val filterRated: TriStateFilter = TriStateFilter.OFF,
    val filterFavorite: TriStateFilter = TriStateFilter.OFF,
    val filterMediaTypes: Set<String> = emptySet(),
    val filterTrackers: Set<String> = emptySet(),
    val filterIncludeCategoryIds: Set<Long> = emptySet(),
    val filterExcludeCategoryIds: Set<Long> = emptySet(),
    val showRemainingBadge: Boolean = true,
    val showProgressBadge: Boolean = true,
    val showTypeBadge: Boolean = false,
    val showScoreBadge: Boolean = false,
    val showQuickContinue: Boolean = false,
    val showCategoryTabs: Boolean = true,
    val showTabItemCounts: Boolean = true,
    val showHiddenCategories: Boolean = false,
    val groupAnimeSeasonsInLibrary: Boolean = false,
    val defaultCategoryId: Long? = null,
    val filterGroupsOnly: Boolean = false,
    val filterLocalEpubsOnly: Boolean = false,
    val groupCardStyle: LibraryGroupCardStyle = LibraryGroupCardStyle.STACK_PEEK,
    val showGroupMediumLabels: Boolean = false,
    val openedGroupGridView: Boolean = false
)

@Serializable
@Immutable
data class GroupViewSettings(
    val displayMode: String = LibraryDisplayMode.COMFORTABLE_GRID.name,
    val portraitColumns: Int = 3,
    val landscapeColumns: Int = 5,
    val sortOption: String = "CUSTOM_ORDER",
    val sortAscending: Boolean = true,
    val selectedStatus: String = "ALL",
    val filterStarted: String = TriStateFilter.OFF.name,
    val filterCompleted: String = TriStateFilter.OFF.name,
    val filterUnread: String = TriStateFilter.OFF.name,
    val filterRated: String = TriStateFilter.OFF.name,
    val filterFavorite: String = TriStateFilter.OFF.name,
    val filterMediaTypes: Set<String> = emptySet(),
    val filterTrackers: Set<String> = emptySet(),
    val showTypeBadge: Boolean = false,
    val showScoreBadge: Boolean = true,
    val showRemainingBadge: Boolean = true,
    val showQuickContinue: Boolean = false
) {
    fun resolvedDisplayMode(): LibraryDisplayMode = LibraryDisplayMode.fromName(displayMode)
}

@Immutable
data class PerformanceSettings(
    val performanceModeEnabled: Boolean = false,
    val liveNavBarBlur: Boolean = true,
    val autoPauseBlurOnScroll: Boolean = true,
    val downsampleGridCovers: Boolean = true,
    val disableCardDepthEffects: Boolean = false,
    val disableCardAnimations: Boolean = false,
    val prefetchAdjacentTabs: Boolean = false,
    val hardwareBitmaps: Boolean = true,
    val autoPreCacheLibraryCovers: Boolean = true
)

enum class MediaTabKey(
    val displayName: String,
    val mediaType: MediaType,
    val novelSubtypeFilter: String? = null
) {
    ANIME("Anime", MediaType.ANIME),
    MANGA("Manga", MediaType.MANGA),
    COMIC("Comics", MediaType.COMIC),
    LIGHT_NOVEL("Light Novels", MediaType.NOVEL, "LIGHT_NOVEL"),
    WEB_NOVEL("Web Novels", MediaType.NOVEL, "WEB_NOVEL"),
    FANFICTION("Fanfiction", MediaType.FANFICTION),
    BOOK("Books", MediaType.BOOK),
    SHOW("Shows", MediaType.SHOW),
    MOVIE("Movies", MediaType.MOVIE),
    VISUAL_NOVEL("Visual Novels", MediaType.VISUAL_NOVEL),
    GAME("Games", MediaType.GAME);
}

val DEFAULT_MEDIA_TYPE_ORDER: List<MediaType> = MediaType.filterTabs.filter { it != MediaType.ALL }
val DEFAULT_MEDIA_TAB_ORDER: List<MediaTabKey> = MediaTabKey.entries

@Immutable
data class MediaCategoryPrefs(
    val orderedTabs: List<MediaTabKey> = DEFAULT_MEDIA_TAB_ORDER,
    val hiddenTabs: Set<MediaTabKey> = emptySet()
) {
    val orderedTypes: List<MediaType>
        get() = orderedTabs.map { it.mediaType }.distinct()

    val hiddenTypes: Set<MediaType>
        get() = DEFAULT_MEDIA_TYPE_ORDER.filter { mt ->
            val tabsForType = MediaTabKey.entries.filter { it.mediaType == mt }
            tabsForType.isNotEmpty() && tabsForType.all { it in hiddenTabs }
        }.toSet()

    fun visibleTabKeys(): List<MediaTabKey> =
        orderedTabs.filter { it !in hiddenTabs }.ifEmpty { listOf(MediaTabKey.ANIME) }

    fun visibleMediaTypes(): List<MediaType> =
        visibleTabKeys().map { it.mediaType }.distinct().ifEmpty { listOf(MediaType.ANIME) }

    fun visibleFilterTabs(includeAll: Boolean = true): List<MediaType> =
        if (includeAll) listOf(MediaType.ALL) + visibleMediaTypes() else visibleMediaTypes()

    fun isHidden(type: MediaType): Boolean = type in hiddenTypes

    fun isTabHidden(tab: MediaTabKey): Boolean = tab in hiddenTabs
}

@Serializable
data class ReaderThemeSettings(
    val useEmbeddedFonts: Boolean = true,
    val customFontFolderUri: String? = null,
    val overrideFontName: String? = null,
    val bgColorHex: String = "#000000",
    val textColorHex: String = "#FFFFFF",
    val footerColorHex: String = "#B8BCC6",
    val highlightColorHex: String = "#A65C9C",
    val fontSizeSp: Float = 21f,
    val lineHeightMultiplier: Float = 1.56f,
    val paragraphSpacingDp: Float = 18f,
    val horizontalMarginDp: Float = 22f,
    val italicBody: Boolean = false,
    val fontWeight: Int = 400,
    val useBuiltInReaderByDefault: Boolean = true,
    /** Phase 0 spike: render EPUBs with Readium EpubNavigatorFragment instead of the native Compose reader. */
    val useReadiumBetaEngine: Boolean = false,
    /** Readium engine layout: true = continuous scroll, false = paginated. */
    val readiumScrollMode: Boolean = true,
    val textJustified: Boolean = true,
    val hyphenateWords: Boolean = false,
    val paragraphIndent: Boolean = true,
    val chapterPullToSwitch: Boolean = true,
    val continuousChapterScroll: Boolean = false,
    val readerMenuLayoutJson: String = "",
    val chapterSwipeToSwitch: Boolean = true,
    val useCinematicReaderBackground: Boolean = false,
    val enableHtmlBoxStyling: Boolean = true,
    val autoScrollMode: String = "SCROLL_PIXEL",
    val autoScrollSpeed: Int = 62,
    val rsvpWpm: Int = 300,
    val rsvpWordsPerChunk: Int = 1,
    val keepScreenAwake: Boolean = true,
    val customHighlightColorArgb: Int = 0xFFA65C9C.toInt(),
    val ttsEngine: String = "EDGE",
    val ttsEdgeVoiceName: String = "en-US-AndrewNeural",
    val ttsEdgeVoiceDisplay: String = "Andrew (US)",
    val ttsFavoriteVoices: List<String> = listOf(
        "en-US-AndrewNeural",
        "en-US-AndrewMultilingualNeural",
        "en-US-AvaNeural",
        "en-US-GuyNeural"
    ),
    val ttsVoiceMigratedV2: Boolean = false,
    val ttsVolume: Int = 10,
    val ttsPitch: Int = 10,
    val ttsSpeed: Int = 15,
    val ttsDivideBy: String = "FULL_STOP",
    val ttsSpeakingIntervalMs: Int = 300,
    val ttsSleepTimerMinutes: Int = 0,
    val ttsConfirmBeforeSpeak: Boolean = false,
    val ttsDisableAudioFocus: Boolean = false,
    val ttsSwipePauseResume: Boolean = true,
    val ttsHighlightColorArgb: Int = 0xFF0E5E5D.toInt(),
    val dictUseGoogleDefine: Boolean = false
)

class PreferenceManager(private val context: Context) {

    private object PreferencesKeys {
        val APP_THEME = stringPreferencesKey("app_theme")
        val APP_AMOLED_BLACK = booleanPreferencesKey("app_amoled_black")
        val APP_CUSTOM_FIRST_HEX = stringPreferencesKey("app_custom_first_hex")
        val APP_CUSTOM_SECOND_HEX = stringPreferencesKey("app_custom_second_hex")
        val APP_SPLASH_ACCENT_HEX = stringPreferencesKey("app_splash_accent_hex")
        val DETAILS_PAGE_PRESENTATION = stringPreferencesKey("details_page_presentation")
        val AUTO_CENTER_COVER_WHEN_NO_BANNER = booleanPreferencesKey("auto_center_cover_when_no_banner")
        val BANNER_SIZING = stringPreferencesKey("banner_sizing")
        val FALLBACK_BACKGROUND_STYLE = stringPreferencesKey("fallback_background_style")
        val DETAILS_PAGE_SECTION_ORDER = stringPreferencesKey("details_page_section_order")
        val DETAILS_PAGE_SECTION_ORDER_BY_MEDIA = stringPreferencesKey("details_page_section_order_by_media")
        val EDITIONS_SWITCHER_STYLE = stringPreferencesKey("editions_switcher_style")
        val SHOW_EXTERNAL_LAUNCH_BUTTON = booleanPreferencesKey("show_external_launch_button")
        val EXTERNAL_LAUNCH_BUTTON_WIDTH = stringPreferencesKey("external_launch_button_width")
        val CUSTOM_EDITION_LABELS_JSON = stringPreferencesKey("custom_edition_labels_json")
        val CUSTOM_SERIES_SEASON_CONFIGS_JSON = stringPreferencesKey("custom_series_season_configs_json")
        val DISCOVER_LAYOUT_STYLE = stringPreferencesKey("discover_layout_style")
        val DISCOVER_SHOW_SPOTLIGHT = booleanPreferencesKey("discover_show_spotlight")
        val DISCOVER_DIM_HERO_BANNER = booleanPreferencesKey("discover_dim_hero_banner")
        val DISCOVER_SHOW_QUICK_CHIPS = booleanPreferencesKey("discover_show_quick_chips")
        val DISCOVER_SHOW_SUB_FILTERS = booleanPreferencesKey("discover_show_sub_filters")
        val DISCOVER_SHOW_IN_LIBRARY = booleanPreferencesKey("discover_show_in_library")
        val DISCOVER_SHOW_CUSTOM_ENTRY = booleanPreferencesKey("discover_show_custom_entry")
        val DISCOVER_SHOW_AI_TOGGLE = booleanPreferencesKey("discover_show_ai_toggle")
        val DISCOVER_SHOW_STREAMING_SERVICES = booleanPreferencesKey("discover_show_streaming_services")
        val DISCOVER_SHOW_TOP10 = booleanPreferencesKey("discover_show_top10")
        val DISCOVER_SHOW_CRITICS_PICK = booleanPreferencesKey("discover_show_critics_pick")
        val DISCOVER_SHOW_TASTE_MATCHED = booleanPreferencesKey("discover_show_taste_matched")
        val DISCOVER_SHOW_CURATED_ROWS = booleanPreferencesKey("discover_show_curated_rows")
        val DISCOVER_SHOW_SWIPE_QUEUE = booleanPreferencesKey("discover_show_swipe_queue")
        val DISCOVER_DISABLED_CATEGORIES = stringSetPreferencesKey("discover_disabled_categories")
        val DISCOVER_DISABLED_SHELVES = stringSetPreferencesKey("discover_disabled_shelves")
        val DISCOVER_SHELF_ORDERS_JSON = stringPreferencesKey("discover_shelf_orders_json")
        val HOME_ROW_ORDER = stringPreferencesKey("home_row_order")
        val HOME_HERO_SOURCE = stringPreferencesKey("home_hero_source")
        val HOME_HERO_SOURCES = stringSetPreferencesKey("home_hero_sources")
        val HOME_HERO_CATEGORY_MODE = stringPreferencesKey("home_hero_category_mode")
        val HOME_HERO_CATEGORIES = stringSetPreferencesKey("home_hero_categories")
        val HOME_HERO_CUSTOM_CATEGORY_IDS = stringSetPreferencesKey("home_hero_custom_category_ids")
        val HOME_HERO_SLIDE_COUNT = intPreferencesKey("home_hero_slide_count")
        val HOME_HERO_SLIDE_ORDER = stringPreferencesKey("home_hero_slide_order")
        val HOME_HERO_ROTATE_SECONDS = intPreferencesKey("home_hero_rotate_seconds")
        val HOME_HERO_HEIGHT_PRESET = stringPreferencesKey("home_hero_height_preset")
        val HOME_HERO_ENABLED = booleanPreferencesKey("home_hero_enabled")
        val HOME_HERO_AUTO_ROTATE = booleanPreferencesKey("home_hero_auto_rotate")
        val HOME_HERO_DIM_BANNER = booleanPreferencesKey("home_hero_dim_banner")
        val HOME_HERO_ALLOW_CROPPED_FALLBACK = booleanPreferencesKey("home_hero_allow_cropped_fallback")
        val HOME_HERO_STRICT_MODE = booleanPreferencesKey("home_hero_strict_mode")
        val HOME_HERO_STRICT_REQS = stringSetPreferencesKey("home_hero_strict_reqs")
        val HOME_HERO_METADATA_LAYOUT = intPreferencesKey("home_hero_metadata_layout")
        val HOME_HERO_SHOW_RATINGS = booleanPreferencesKey("home_hero_show_ratings")
        val HOME_HERO_RATING_FORMAT = intPreferencesKey("home_hero_rating_format")
        val HOME_HERO_SHOW_UNREAD_BADGE = booleanPreferencesKey("home_hero_show_unread_badge")
        val HOME_HERO_STATUS_FILTERS = stringSetPreferencesKey("home_hero_status_filters")
        val HOME_CONTINUE_STYLE = stringPreferencesKey("home_continue_style")
        val HOME_DASHBOARD_STYLE = stringPreferencesKey("home_dashboard_style")
        val HOME_CONTINUE_QUICK_PLUS = booleanPreferencesKey("home_continue_quick_plus")
        val HOME_SHELF_POSTER_SIZE = stringPreferencesKey("home_shelf_poster_size")
        val HOME_SHELF_POSTER_WIDTH_DP = intPreferencesKey("home_shelf_poster_width_dp")
        val HOME_SHELF_ITEM_LIMIT = intPreferencesKey("home_shelf_item_limit")
        val HOME_DEFAULT_CATEGORY = stringPreferencesKey("home_default_category")
        val LIBRARY_VIEW_MODE = stringPreferencesKey("library_view_mode")
        val LIBRARY_SORT_MODE = stringPreferencesKey("library_sort_mode")

        // Chimanew Library & Categories System
        val CHIMANEW_LIB_DISPLAY_MODE = stringPreferencesKey("chimanew_lib_display_mode")
        val CHIMANEW_LIB_PORTRAIT_COLS = intPreferencesKey("chimanew_lib_portrait_cols")
        val CHIMANEW_LIB_LANDSCAPE_COLS = intPreferencesKey("chimanew_lib_landscape_cols")
        val CHIMANEW_LIB_GROUP_MODE = stringPreferencesKey("chimanew_lib_group_mode")
        val CHIMANEW_LIB_SORT_OPTION = stringPreferencesKey("chimanew_lib_sort_option")
        val CHIMANEW_LIB_SORT_ASC = booleanPreferencesKey("chimanew_lib_sort_asc")
        val CHIMANEW_LIB_FILTER_STARTED = stringPreferencesKey("chimanew_lib_filter_started")
        val CHIMANEW_LIB_FILTER_COMPLETED = stringPreferencesKey("chimanew_lib_filter_completed")
        val CHIMANEW_LIB_FILTER_UNREAD = stringPreferencesKey("chimanew_lib_filter_unread")
        val CHIMANEW_LIB_FILTER_RATED = stringPreferencesKey("chimanew_lib_filter_rated")
        val CHIMANEW_LIB_FILTER_FAVORITE = stringPreferencesKey("chimanew_lib_filter_favorite")
        val CHIMANEW_LIB_FILTER_MEDIA_TYPES = stringSetPreferencesKey("chimanew_lib_filter_media_types")
        val CHIMANEW_LIB_FILTER_TRACKERS = stringSetPreferencesKey("chimanew_lib_filter_trackers")
        val CHIMANEW_LIB_FILTER_CAT_INC = stringSetPreferencesKey("chimanew_lib_filter_cat_inc")
        val CHIMANEW_LIB_FILTER_CAT_EXC = stringSetPreferencesKey("chimanew_lib_filter_cat_exc")
        val CHIMANEW_LIB_SHOW_REMAINING_BADGE = booleanPreferencesKey("chimanew_lib_show_remaining_badge")
        val CHIMANEW_LIB_SHOW_PROGRESS_BADGE = booleanPreferencesKey("chimanew_lib_show_progress_badge")
        val CHIMANEW_LIB_SHOW_TYPE_BADGE = booleanPreferencesKey("chimanew_lib_show_type_badge")
        val CHIMANEW_LIB_SHOW_SCORE_BADGE = booleanPreferencesKey("chimanew_lib_show_score_badge")
        val CHIMANEW_LIB_SHOW_QUICK_CONTINUE = booleanPreferencesKey("chimanew_lib_show_quick_continue")
        val CHIMANEW_LIB_SHOW_CATEGORY_TABS = booleanPreferencesKey("chimanew_lib_show_category_tabs")
        val CHIMANEW_LIB_SHOW_TAB_COUNTS = booleanPreferencesKey("chimanew_lib_show_tab_counts")
        val CHIMANEW_LIB_SHOW_HIDDEN_CATS = booleanPreferencesKey("chimanew_lib_show_hidden_cats")
        val CHIMANEW_LIB_GROUP_ANIME_SEASONS = booleanPreferencesKey("chimanew_lib_group_anime_seasons")
        val CHIMANEW_LIB_DEFAULT_CATEGORY_ID = longPreferencesKey("chimanew_lib_default_category_id")
        val CHIMANEW_CATEGORY_ASSIGNMENTS = stringPreferencesKey("chimanew_category_assignments")
        val LIB_FILTER_GROUPS_ONLY = booleanPreferencesKey("lib_filter_groups_only")
        val LIB_FILTER_LOCAL_EPUBS_ONLY = booleanPreferencesKey("lib_filter_local_epubs_only")
        val LOCAL_BOOKS_SETTINGS_JSON = stringPreferencesKey("local_books_settings_json")
        val CHIMANEW_BRIDGE_SETTINGS_JSON = stringPreferencesKey("chimanew_bridge_settings_json")
        val CATALOG_ADDONS_SETTINGS_JSON = stringPreferencesKey("catalog_addons_settings_json")
        val LIB_GROUP_CARD_STYLE = stringPreferencesKey("lib_group_card_style")
        val LIB_SHOW_GROUP_MEDIUM_LABELS = booleanPreferencesKey("lib_show_group_medium_labels")
        val LIB_OPENED_GROUP_GRID_VIEW = booleanPreferencesKey("lib_opened_group_grid_view")
        val GROUP_GLOBAL_DEFAULTS = stringPreferencesKey("group_global_defaults")
        val PER_GROUP_VIEW_SETTINGS = stringPreferencesKey("per_group_view_settings")
        val PROMPT_CATEGORIES_ON_ADD = booleanPreferencesKey("prompt_categories_on_add")
        val PROMPT_GROUP_ON_ADD = booleanPreferencesKey("prompt_group_on_add")
        val PROMPT_CATEGORIES_IN_QUEUE = booleanPreferencesKey("prompt_categories_in_queue")
        val PROMPT_GROUP_IN_QUEUE = booleanPreferencesKey("prompt_group_in_queue")
        val SHOW_HERO_TITLE_LOGOS = booleanPreferencesKey("show_hero_title_logos")
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        val HAS_ACCEPTED_DANTOTSU_RULES = booleanPreferencesKey("has_accepted_dantotsu_rules")
        val HAS_SEEN_DISCORD_INVITE_PROMPT = booleanPreferencesKey("has_seen_discord_invite_prompt")
        val HOME_UNIFIED_SHELF_ORDER = stringPreferencesKey("home_unified_shelf_order_json")
        val PER_TAB_LIBRARY_FILTERS_JSON = stringPreferencesKey("per_tab_library_filters_json")
        val HIDE_UNRATED_POSTER_RATINGS = booleanPreferencesKey("hide_unrated_poster_ratings")
        val HIDE_USER_POSTER_RATINGS = booleanPreferencesKey("hide_user_poster_ratings")
        val UNBOUND_TRACKER_KEYS_JSON = stringPreferencesKey("unbound_tracker_keys_json")
        val READER_THEME_SETTINGS_JSON = stringPreferencesKey("reader_theme_settings_json")
        val AUDIOBOOK_SETTINGS_JSON = stringPreferencesKey("audiobook_settings_json")
        val PINNED_SUBFOLDER_GROUPS_JSON = stringPreferencesKey("pinned_subfolder_groups_json")
        val COMBINE_BOOKS_AND_NOVELS = booleanPreferencesKey("combine_books_and_novels")
        val READER_SEARCH_HISTORY_JSON = stringPreferencesKey("reader_search_history_json")
        val IMPORTED_BACKUP_BOOK_KEYS_JSON = stringPreferencesKey("imported_backup_book_keys_json")
        val IMPORTED_BACKUP_BOOK_TITLES_JSON = stringPreferencesKey("imported_backup_book_titles_json")
        val NO_COVER_EPUB_SENTINELS = stringSetPreferencesKey("no_cover_epub_sentinels")
        val PINNED_MEDIA_IDS = stringSetPreferencesKey("pinned_media_ids")
        val PINNED_GROUP_IDS = stringSetPreferencesKey("pinned_group_ids")
        val DISMISSED_CHIMANEW_MANGA_IDS = stringSetPreferencesKey("dismissed_chimanew_manga_ids")
        val DELETED_READER_ANNOTATION_KEYS = stringSetPreferencesKey("deleted_reader_annotation_keys")
        val IMPORTED_MOON_GROUP_ORDER_JSON = stringPreferencesKey("imported_moon_group_order_json")
        val PER_ENTRY_PROGRESS_UNIT_JSON = stringPreferencesKey("per_entry_progress_unit_json")
        val CATEGORY_EPISODE_LAYOUT_MODES_JSON = stringPreferencesKey("category_episode_layout_modes_json")
        val PER_ENTRY_EPISODE_LAYOUT_MODES_JSON = stringPreferencesKey("per_entry_episode_layout_modes_json")
        val TRACKER_AUTO_BIND_ENABLED = booleanPreferencesKey("tracker_auto_bind_enabled")
        val TRACKER_AUTO_PULL_ENABLED = booleanPreferencesKey("tracker_auto_pull_enabled")
        val TRACKER_AUTO_PUSH_ENABLED = booleanPreferencesKey("tracker_auto_push_enabled")
        val CROSS_MEDIUM_EDITION_ORDERS = stringPreferencesKey("cross_medium_edition_orders")
        val HERO_CLEAR_LOGO_CACHE = stringPreferencesKey("hero_clear_logo_cache")
        val HERO_MULTI_RATINGS_CACHE = stringPreferencesKey("hero_multi_ratings_cache")
        val WATCH_PROVIDER_REGION = stringPreferencesKey("watch_provider_region")
        val ALERT_ENABLED = booleanPreferencesKey("release_alert_enabled")
        val ALERT_DISCORD_WEBHOOK = stringPreferencesKey("release_alert_discord_webhook")
        val ALERT_TELEGRAM_BOT = stringPreferencesKey("release_alert_telegram_bot")
        val ALERT_TELEGRAM_CHAT_ID = stringPreferencesKey("release_alert_telegram_chat_id")
        val ALERT_TRACKING_ONLY = booleanPreferencesKey("release_alert_tracking_only")
        val ALERT_INCLUDE_ART = booleanPreferencesKey("release_alert_include_art")
        val ALERT_NOTIFIED_KEYS = stringSetPreferencesKey("release_alert_notified_keys")
        val ALERT_ENABLED_MEDIA_TYPES = stringSetPreferencesKey("release_alert_enabled_media_types")
        val LAST_HERO_BANNER_URL = stringPreferencesKey("last_hero_banner_url")
        val LAST_HERO_LOGO_URL = stringPreferencesKey("last_hero_logo_url")

        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        val GEMINI_MODEL = stringPreferencesKey("gemini_model")
        val CUSTOM_GEMINI_MODEL = stringPreferencesKey("custom_gemini_model")
        val USE_CUSTOM_GEMINI_MODEL = booleanPreferencesKey("use_custom_gemini_model")
        val OPENROUTER_API_KEY = stringPreferencesKey("openrouter_api_key")
        val TMDB_API_KEY = stringPreferencesKey("tmdb_api_key")
        val FANART_API_KEY = stringPreferencesKey("fanart_api_key")
        val STEAMGRIDDB_API_KEY = stringPreferencesKey("steamgriddb_api_key")
        val IGDB_CLIENT_ID = stringPreferencesKey("igdb_client_id")
        val IGDB_CLIENT_SECRET = stringPreferencesKey("igdb_client_secret")
        val MDBLIST_API_KEY = stringPreferencesKey("mdblist_api_key")
        val MDBLIST_TRACKER_ENABLED = booleanPreferencesKey("mdblist_tracker_enabled")
        val CALENDAR_HIDE_DROPPED_ON_HOLD = booleanPreferencesKey("calendar_hide_dropped_on_hold")
        val LOCAL_EPUB_FILTER_BY_MOON_SHELF = booleanPreferencesKey("local_epub_filter_by_moon_shelf")
        val OMDB_API_KEY = stringPreferencesKey("omdb_api_key")
        val KLIPY_API_KEY = stringPreferencesKey("klipy_api_key")
        val COMIC_VINE_API_KEY = stringPreferencesKey("comic_vine_api_key")
        val METRON_USERNAME = stringPreferencesKey("metron_username")
        val METRON_PASSWORD = stringPreferencesKey("metron_password")
        val AI_SEMANTIC_SEARCH_ENABLED = booleanPreferencesKey("ai_semantic_search_enabled")

        val CUSTOM_TRAKT_CLIENT_ID = stringPreferencesKey("custom_trakt_client_id")
        val CUSTOM_TRAKT_CLIENT_SECRET = stringPreferencesKey("custom_trakt_client_secret")
        val CUSTOM_MAL_CLIENT_ID = stringPreferencesKey("custom_mal_client_id")
        val CUSTOM_SIMKL_CLIENT_ID = stringPreferencesKey("custom_simkl_client_id")
        val CUSTOM_SIMKL_CLIENT_SECRET = stringPreferencesKey("custom_simkl_client_secret")
        val CUSTOM_MDBLIST_CLIENT_ID = stringPreferencesKey("custom_mdblist_client_id")

        val POSTER_WIDTH_DP = intPreferencesKey("poster_card_width_dp")
        val POSTER_CORNER_RADIUS_DP = intPreferencesKey("poster_card_corner_radius_dp")
        val POSTER_LANDSCAPE = booleanPreferencesKey("poster_card_landscape")
        val POSTER_HIDE_LABELS = booleanPreferencesKey("poster_card_hide_labels")
        val POSTER_ALWAYS_LANDSCAPE_CLEARLOGO = booleanPreferencesKey("poster_always_landscape_clearlogo")
        val POSTER_CARD_DEPTH_ENABLED = booleanPreferencesKey("poster_card_depth_enabled")
        val POSTER_CARD_DEPTH_EDGE_STRENGTH = intPreferencesKey("poster_card_depth_edge_strength")
        val POSTER_CARD_DEPTH_SHEEN_STRENGTH = intPreferencesKey("poster_card_depth_sheen_strength")
        val POSTER_CARD_DEPTH_EDGE_COVERAGE = intPreferencesKey("poster_card_depth_edge_coverage")
        val POSTER_CARD_DEPTH_POSTERS = booleanPreferencesKey("poster_card_depth_posters")
        val POSTER_CARD_DEPTH_CONTINUE_WATCHING = booleanPreferencesKey("poster_card_depth_continue_watching")
        val POSTER_CARD_DEPTH_EPISODES = booleanPreferencesKey("poster_card_depth_episodes")
        val POSTER_CARD_DEPTH_CAST = booleanPreferencesKey("poster_card_depth_cast")
        val POSTER_CARD_DEPTH_TRAILERS = booleanPreferencesKey("poster_card_depth_trailers")
        val POSTER_SHOW_QUICK_PROGRESS = booleanPreferencesKey("poster_show_quick_progress")

        val EPISODE_LAYOUT_MODE = stringPreferencesKey("episode_layout_mode")
        val EPISODE_LAYOUT_SCALE = floatPreferencesKey("episode_layout_scale")
        val SEASON_VIEW_MODE = stringPreferencesKey("season_view_mode")
        val CUSTOM_POSTER_URL_PATTERN = stringPreferencesKey("custom_poster_url_pattern")
        val PREFERRED_TITLE_LANGUAGE = stringPreferencesKey("preferred_title_language")
        val ANILIST_ENGLISH_SYNONYM_FALLBACK = booleanPreferencesKey("anilist_english_synonym_fallback")
        val IMAGE_DISK_CACHE_LIMIT_MB = intPreferencesKey("image_disk_cache_limit_mb")
        val VN_SPOILER_LEVEL = intPreferencesKey("vn_spoiler_level")
        val VN_NSFW_FILTER_MODE = stringPreferencesKey("vn_nsfw_filter_mode")
        val FANFICTION_ENABLED = booleanPreferencesKey("fanfiction_enabled")
        val MEDIA_TYPE_ORDER = stringPreferencesKey("media_type_order")
        val HIDDEN_MEDIA_TYPES = stringSetPreferencesKey("hidden_media_types")
        val FANFIC_NSFW_FILTER_MODE = stringPreferencesKey("fanfic_nsfw_filter_mode")
        val UNIVERSAL_HERO_BANNER_BLUR = stringPreferencesKey("universal_hero_banner_blur")
        val CATEGORY_HERO_BANNER_BLUR_OVERRIDES = stringPreferencesKey("category_hero_banner_blur_overrides")
        val HIDDEN_RATING_SOURCES_MAP = stringPreferencesKey("hidden_rating_sources_map")

        // Performance & Smoothness
        val PERF_MODE_ENABLED = booleanPreferencesKey("perf_mode_enabled")
        val PERF_LIVE_NAV_BLUR = booleanPreferencesKey("perf_live_nav_blur")
        val PERF_AUTO_PAUSE_BLUR_SCROLL = booleanPreferencesKey("perf_auto_pause_blur_scroll")
        val PERF_DOWNSAMPLE_GRID_COVERS = booleanPreferencesKey("perf_downsample_grid_covers")
        val PERF_DISABLE_CARD_DEPTH = booleanPreferencesKey("perf_disable_card_depth")
        val PERF_DISABLE_CARD_ANIMS = booleanPreferencesKey("perf_disable_card_anims")
        val PERF_PREFETCH_ADJACENT_TABS = booleanPreferencesKey("perf_prefetch_adjacent_tabs")
        val PERF_AUTO_PRECACHE_LIBRARY_COVERS = booleanPreferencesKey("perf_auto_precache_library_covers")
        val PERF_HARDWARE_BITMAPS = booleanPreferencesKey("perf_hardware_bitmaps")

        fun priorityKey(mediaType: MediaType) = stringPreferencesKey("priority_${mediaType.name.lowercase()}")
        fun disabledSourcesKey(mediaType: MediaType) = stringPreferencesKey("disabled_sources_${mediaType.name.lowercase()}")
        fun bannerPriorityKey(mediaType: MediaType) = stringPreferencesKey("banner_priority_${mediaType.name.lowercase()}")
        fun bannerDisabledSourcesKey(mediaType: MediaType) = stringPreferencesKey("banner_disabled_sources_${mediaType.name.lowercase()}")
    }

    val presentationSettings: Flow<PresentationSettings> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException || exception is ClassCastException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val resolved = PresentationSettings(
                detailsPagePresentation = prefs[PreferencesKeys.DETAILS_PAGE_PRESENTATION]?.let {
                    DetailsPagePresentation.fromName(it)
                } ?: DetailsPagePresentation.HERO,
                autoCenterCoverWhenNoBanner = prefs[PreferencesKeys.AUTO_CENTER_COVER_WHEN_NO_BANNER] ?: true,
                // Cinema Showcase was retired; always coerce to Full-Bleed Hero cleanly.
                bannerSizing = BannerSizing.FULL_BLEED,
                fallbackBackgroundStyle = prefs[PreferencesKeys.FALLBACK_BACKGROUND_STYLE]?.let {
                    runCatching { FallbackBackgroundStyle.valueOf(it) }.getOrNull()
                } ?: FallbackBackgroundStyle.CINEMATIC_BLUR,
                universalBannerBlur = HeroBannerBlurLevel.fromName(prefs[PreferencesKeys.UNIVERSAL_HERO_BANNER_BLUR]),
                categoryBannerBlurOverrides = HeroBannerBlurLevel.parseOverrides(prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES])
            )
            cachedPresentationSettings = resolved
            resolved
        }
        .distinctUntilChanged()

    val themeSettings: Flow<OmniThemeSettings> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException || exception is ClassCastException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs ->
            val savedThemeName = prefs[PreferencesKeys.APP_THEME]
            val resolvedTheme = if (savedThemeName != null) {
                OmniAppTheme.fromName(savedThemeName)
            } else {
                val isExistingInstall = prefs[PreferencesKeys.HAS_COMPLETED_ONBOARDING] == true ||
                    prefs.asMap().isNotEmpty()
                if (isExistingInstall) OmniAppTheme.GOLD else OmniAppTheme.WHITE
            }
            val resolved = OmniThemeSettings(
                theme = resolvedTheme,
                amoledBlack = prefs[PreferencesKeys.APP_AMOLED_BLACK] ?: true,
                customFirstHex = prefs[PreferencesKeys.APP_CUSTOM_FIRST_HEX] ?: "#E8C26A",
                customSecondHex = prefs[PreferencesKeys.APP_CUSTOM_SECOND_HEX] ?: "#35D6E8",
                splashAccentHex = prefs[PreferencesKeys.APP_SPLASH_ACCENT_HEX] ?: ""
            )
            cachedThemeSettings = resolved
            resolved
        }
        .distinctUntilChanged()

    suspend fun ensureDefaultThemeInitialized(isExistingInstall: Boolean) {
        context.dataStore.edit { prefs ->
            if (prefs[PreferencesKeys.APP_THEME] == null) {
                val existing = isExistingInstall ||
                    prefs[PreferencesKeys.HAS_COMPLETED_ONBOARDING] == true ||
                    prefs.asMap().isNotEmpty()
                prefs[PreferencesKeys.APP_THEME] = if (existing) {
                    OmniAppTheme.GOLD.name
                } else {
                    OmniAppTheme.WHITE.name
                }
            }
        }
    }

    suspend fun updateAppTheme(theme: OmniAppTheme) {
        context.dataStore.edit { it[PreferencesKeys.APP_THEME] = theme.name }
    }

    suspend fun updateAmoledBlack(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.APP_AMOLED_BLACK] = enabled }
    }

    suspend fun updateCustomThemeFirstHex(hex: String) {
        context.dataStore.edit { it[PreferencesKeys.APP_CUSTOM_FIRST_HEX] = hex.trim().uppercase() }
    }

    suspend fun updateCustomThemeSecondHex(hex: String) {
        context.dataStore.edit { it[PreferencesKeys.APP_CUSTOM_SECOND_HEX] = hex.trim().uppercase() }
    }

    suspend fun updateSplashAccentHex(hex: String) {
        context.dataStore.edit { it[PreferencesKeys.APP_SPLASH_ACCENT_HEX] = hex.trim().uppercase() }
    }

    val discoverLayoutStyle: Flow<DiscoverLayoutStyle> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> DiscoverLayoutStyle.fromName(prefs[PreferencesKeys.DISCOVER_LAYOUT_STYLE]) }
        .distinctUntilChanged()

    suspend fun updateDiscoverLayoutStyle(style: DiscoverLayoutStyle) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.DISCOVER_LAYOUT_STYLE] = style.name
        }
    }

    val discoverCustomizationSettings: Flow<DiscoverCustomizationSettings> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            DiscoverCustomizationSettings(
                layoutStyle = DiscoverLayoutStyle.fromName(prefs[PreferencesKeys.DISCOVER_LAYOUT_STYLE]),
                showSpotlightBanner = prefs[PreferencesKeys.DISCOVER_SHOW_SPOTLIGHT] ?: true,
                dimHeroBanner = prefs[PreferencesKeys.DISCOVER_DIM_HERO_BANNER] ?: true,
                showQuickSearchChips = prefs[PreferencesKeys.DISCOVER_SHOW_QUICK_CHIPS] ?: true,
                showSubFilters = prefs[PreferencesKeys.DISCOVER_SHOW_SUB_FILTERS] ?: true,
                showInYourLibraryShelf = prefs[PreferencesKeys.DISCOVER_SHOW_IN_LIBRARY] ?: true,
                showCustomEntryCard = prefs[PreferencesKeys.DISCOVER_SHOW_CUSTOM_ENTRY] ?: true,
                showAiToggle = prefs[PreferencesKeys.DISCOVER_SHOW_AI_TOGGLE] ?: true,
                showStreamingServices = prefs[PreferencesKeys.DISCOVER_SHOW_STREAMING_SERVICES] ?: true,
                showTop10Today = prefs[PreferencesKeys.DISCOVER_SHOW_TOP10] ?: true,
                showDailyCriticsPick = prefs[PreferencesKeys.DISCOVER_SHOW_CRITICS_PICK] ?: true,
                showTasteMatched = prefs[PreferencesKeys.DISCOVER_SHOW_TASTE_MATCHED] ?: true,
                showCuratedRows = prefs[PreferencesKeys.DISCOVER_SHOW_CURATED_ROWS] ?: true,
                showSwipeQueueButton = prefs[PreferencesKeys.DISCOVER_SHOW_SWIPE_QUEUE] ?: true,
                disabledCategories = prefs[PreferencesKeys.DISCOVER_DISABLED_CATEGORIES] ?: emptySet(),
                disabledShelves = prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] ?: emptySet(),
                shelfOrders = prefs[PreferencesKeys.DISCOVER_SHELF_ORDERS_JSON]
                    ?.takeIf { it.isNotBlank() }
                    ?.let { raw ->
                        runCatching {
                            kotlinx.serialization.json.Json.decodeFromString<Map<String, List<String>>>(raw)
                        }.getOrDefault(emptyMap())
                    } ?: emptyMap(),
                universalBannerBlur = HeroBannerBlurLevel.fromName(prefs[PreferencesKeys.UNIVERSAL_HERO_BANNER_BLUR]),
                categoryBannerBlurOverrides = HeroBannerBlurLevel.parseOverrides(prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES])
            )
        }
        .distinctUntilChanged()

    suspend fun setDiscoverShowSpotlight(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_SPOTLIGHT] = enabled }
    }

    suspend fun setDiscoverDimHeroBanner(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.DISCOVER_DIM_HERO_BANNER] = enabled }
    }

    suspend fun setDiscoverShowQuickChips(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_QUICK_CHIPS] = enabled }
    }

    suspend fun setDiscoverShowSubFilters(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_SUB_FILTERS] = enabled }
    }

    suspend fun setDiscoverShowInLibrary(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_IN_LIBRARY] = enabled }
    }

    suspend fun setDiscoverShowCustomEntry(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_CUSTOM_ENTRY] = enabled }
    }

    suspend fun setDiscoverShowAiToggle(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_AI_TOGGLE] = enabled }
    }

    suspend fun setDiscoverShowStreamingServices(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_STREAMING_SERVICES] = enabled }
    }

    suspend fun setDiscoverShowTop10Today(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_TOP10] = enabled }
    }

    suspend fun setDiscoverShowDailyCriticsPick(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_CRITICS_PICK] = enabled }
    }

    suspend fun setDiscoverShowTasteMatched(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_TASTE_MATCHED] = enabled }
    }

    suspend fun setDiscoverShowCuratedRows(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_CURATED_ROWS] = enabled }
    }

    suspend fun setDiscoverShowSwipeQueueButton(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_SWIPE_QUEUE] = enabled }
    }

    suspend fun setDiscoverCategoryEnabled(category: MediaType, enabled: Boolean) {
        context.dataStore.edit { prefs ->
            val current = (prefs[PreferencesKeys.DISCOVER_DISABLED_CATEGORIES] ?: emptySet()).toMutableSet()
            if (enabled) current.remove(category.name) else current.add(category.name)
            prefs[PreferencesKeys.DISCOVER_DISABLED_CATEGORIES] = current
        }
    }

    suspend fun setDiscoverAllCategoriesEnabled() {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.DISCOVER_DISABLED_CATEGORIES] = emptySet()
        }
    }

    suspend fun setDiscoverShelfEnabled(shelfId: String, enabled: Boolean) {
        context.dataStore.edit { prefs ->
            val current = (prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] ?: emptySet()).toMutableSet()
            if (enabled) current.remove(shelfId) else current.add(shelfId)
            prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] = current
        }
    }

    suspend fun setDiscoverVerticalShelvesEnabled(category: MediaType, enabled: Boolean) {
        val ids = DiscoverShelfCatalog.shelvesForCategory(category).map { it.id }
        context.dataStore.edit { prefs ->
            val current = (prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] ?: emptySet()).toMutableSet()
            if (enabled) current.removeAll(ids.toSet()) else current.addAll(ids)
            prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] = current
        }
    }

    suspend fun setDiscoverShelvesEnabled(shelfIds: List<String>, enabled: Boolean) {
        if (shelfIds.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = (prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] ?: emptySet()).toMutableSet()
            if (enabled) current.removeAll(shelfIds.toSet()) else current.addAll(shelfIds)
            prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] = current
        }
    }

    suspend fun setDiscoverShelfOrder(category: MediaType, orderedIds: List<String>) {
        context.dataStore.edit { prefs ->
            val currentMap = prefs[PreferencesKeys.DISCOVER_SHELF_ORDERS_JSON]
                ?.takeIf { it.isNotBlank() }
                ?.let { raw ->
                    runCatching {
                        kotlinx.serialization.json.Json.decodeFromString<Map<String, List<String>>>(raw)
                    }.getOrDefault(emptyMap())
                }?.toMutableMap() ?: mutableMapOf()
            currentMap[category.name] = orderedIds.distinct()
            prefs[PreferencesKeys.DISCOVER_SHELF_ORDERS_JSON] =
                kotlinx.serialization.json.Json.encodeToString(currentMap)
        }
    }

    suspend fun resetDiscoverDefaults() {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.DISCOVER_LAYOUT_STYLE] = DiscoverLayoutStyle.EDITORIAL_SPOTLIGHT.name
            prefs[PreferencesKeys.DISCOVER_SHOW_SPOTLIGHT] = true
            prefs[PreferencesKeys.DISCOVER_DIM_HERO_BANNER] = true
            prefs[PreferencesKeys.DISCOVER_SHOW_QUICK_CHIPS] = true
            prefs[PreferencesKeys.DISCOVER_SHOW_SUB_FILTERS] = true
            prefs[PreferencesKeys.DISCOVER_SHOW_IN_LIBRARY] = true
            prefs[PreferencesKeys.DISCOVER_SHOW_CUSTOM_ENTRY] = true
            prefs[PreferencesKeys.DISCOVER_SHOW_AI_TOGGLE] = true
            prefs[PreferencesKeys.DISCOVER_SHOW_STREAMING_SERVICES] = true
            prefs[PreferencesKeys.DISCOVER_SHOW_TOP10] = true
            prefs[PreferencesKeys.DISCOVER_SHOW_CRITICS_PICK] = true
            prefs[PreferencesKeys.DISCOVER_SHOW_TASTE_MATCHED] = true
            prefs[PreferencesKeys.DISCOVER_SHOW_CURATED_ROWS] = true
            prefs[PreferencesKeys.DISCOVER_SHOW_SWIPE_QUEUE] = true
            prefs[PreferencesKeys.DISCOVER_DISABLED_CATEGORIES] = emptySet()
            prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] = emptySet()
            prefs.remove(PreferencesKeys.DISCOVER_SHELF_ORDERS_JSON)
        }
    }

    suspend fun updateDetailsPagePresentation(presentation: DetailsPagePresentation) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.DETAILS_PAGE_PRESENTATION] = presentation.name
        }
    }

    suspend fun updateAutoCenterCoverWhenNoBanner(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.AUTO_CENTER_COVER_WHEN_NO_BANNER] = enabled
        }
    }

    suspend fun updateBannerSizing(sizing: BannerSizing) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.BANNER_SIZING] = sizing.name
        }
    }

    suspend fun updateFallbackBackgroundStyle(style: FallbackBackgroundStyle) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.FALLBACK_BACKGROUND_STYLE] = style.name
        }
    }

    val geminiApiKey: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.GEMINI_API_KEY] ?: "" }

    suspend fun updateGeminiApiKey(key: String) {
        context.dataStore.edit { it[PreferencesKeys.GEMINI_API_KEY] = key }
    }

    val geminiModel: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.GEMINI_MODEL] ?: "gemini-4-hydrogen" }

    suspend fun updateGeminiModel(model: String) {
        context.dataStore.edit { it[PreferencesKeys.GEMINI_MODEL] = model }
    }

    val customGeminiModel: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.CUSTOM_GEMINI_MODEL] ?: "" }

    suspend fun updateCustomGeminiModel(customModel: String) {
        context.dataStore.edit { it[PreferencesKeys.CUSTOM_GEMINI_MODEL] = customModel }
    }

    val useCustomGeminiModel: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.USE_CUSTOM_GEMINI_MODEL] ?: false }

    suspend fun updateUseCustomGeminiModel(useCustom: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.USE_CUSTOM_GEMINI_MODEL] = useCustom }
    }

    val activeGeminiModel: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val useCustom = prefs[PreferencesKeys.USE_CUSTOM_GEMINI_MODEL] ?: false
            val custom = prefs[PreferencesKeys.CUSTOM_GEMINI_MODEL] ?: ""
            val preset = prefs[PreferencesKeys.GEMINI_MODEL] ?: "gemini-4-hydrogen"
            if (useCustom && custom.isNotBlank()) custom.trim() else preset
        }

    val openRouterApiKey: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.OPENROUTER_API_KEY] ?: "" }

    suspend fun updateOpenRouterApiKey(key: String) {
        context.dataStore.edit { it[PreferencesKeys.OPENROUTER_API_KEY] = key }
    }

    val tmdbApiKey: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.TMDB_API_KEY] ?: "" }

    suspend fun updateTmdbApiKey(key: String) {
        cachedTmdbApiKey = key
        context.dataStore.edit { it[PreferencesKeys.TMDB_API_KEY] = key }
    }

    val fanartApiKey: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.FANART_API_KEY] ?: "" }

    suspend fun updateFanartApiKey(key: String) {
        context.dataStore.edit { it[PreferencesKeys.FANART_API_KEY] = key }
    }

    val steamGridDbApiKey: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.STEAMGRIDDB_API_KEY] ?: "" }

    suspend fun updateSteamGridDbApiKey(key: String) {
        cachedSteamGridDbApiKey = key
        context.dataStore.edit { it[PreferencesKeys.STEAMGRIDDB_API_KEY] = key }
    }

    val igdbClientId: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.IGDB_CLIENT_ID] ?: "" }

    val igdbClientSecret: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.IGDB_CLIENT_SECRET] ?: "" }

    val comicVineApiKey: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.COMIC_VINE_API_KEY] ?: "" }

    suspend fun updateComicVineApiKey(key: String) {
        cachedComicVineApiKey = key
        context.dataStore.edit { it[PreferencesKeys.COMIC_VINE_API_KEY] = key }
    }

    val metronUsername: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.METRON_USERNAME] ?: "" }

    val metronPassword: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.METRON_PASSWORD] ?: "" }

    suspend fun updateMetronCredentials(username: String, password: String) {
        cachedMetronUsername = username
        cachedMetronPassword = password
        context.dataStore.edit {
            it[PreferencesKeys.METRON_USERNAME] = username
            it[PreferencesKeys.METRON_PASSWORD] = password
        }
    }

    suspend fun updateIgdbCredentials(clientId: String, clientSecret: String) {
        cachedIgdbClientId = clientId
        cachedIgdbClientSecret = clientSecret
        context.dataStore.edit {
            it[PreferencesKeys.IGDB_CLIENT_ID] = clientId
            it[PreferencesKeys.IGDB_CLIENT_SECRET] = clientSecret
        }
    }

    val mdblistApiKey: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.MDBLIST_API_KEY] ?: "" }

    suspend fun updateMdblistApiKey(key: String) {
        cachedMdblistApiKey = key
        context.dataStore.edit { it[PreferencesKeys.MDBLIST_API_KEY] = key }
    }

    val omdbApiKey: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.OMDB_API_KEY] ?: "" }

    suspend fun updateOmdbApiKey(key: String) {
        cachedOmdbApiKey = key
        context.dataStore.edit { it[PreferencesKeys.OMDB_API_KEY] = key }
    }

    val klipyApiKey: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.KLIPY_API_KEY] ?: "" }

    suspend fun updateKlipyApiKey(key: String) {
        cachedKlipyApiKey = key
        context.dataStore.edit { it[PreferencesKeys.KLIPY_API_KEY] = key }
    }

    val aiSemanticSearchEnabled: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.AI_SEMANTIC_SEARCH_ENABLED] ?: false }

    suspend fun updateAiSemanticSearchEnabled(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.AI_SEMANTIC_SEARCH_ENABLED] = enabled }
    }

    val preferredTitleLanguage: Flow<PreferredTitleLanguage> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.PREFERRED_TITLE_LANGUAGE]
            val resolved = try {
                if (raw != null) PreferredTitleLanguage.valueOf(raw) else PreferredTitleLanguage.ROMAJI
            } catch (_: Exception) {
                PreferredTitleLanguage.ROMAJI
            }
            cachedPreferredTitleLanguage = resolved
            resolved
        }

    suspend fun updatePreferredTitleLanguage(language: PreferredTitleLanguage) {
        cachedPreferredTitleLanguage = language
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.PREFERRED_TITLE_LANGUAGE] = language.name
        }
    }

    val anilistEnglishSynonymFallback: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val enabled = prefs[PreferencesKeys.ANILIST_ENGLISH_SYNONYM_FALLBACK] ?: true
            cachedAniListEnglishSynonymFallback = enabled
            enabled
        }

    suspend fun updateAniListEnglishSynonymFallback(enabled: Boolean) {
        cachedAniListEnglishSynonymFallback = enabled
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.ANILIST_ENGLISH_SYNONYM_FALLBACK] = enabled
        }
    }

    val imageDiskCacheLimitMb: Flow<Int> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            (prefs[PreferencesKeys.IMAGE_DISK_CACHE_LIMIT_MB] ?: DEFAULT_IMAGE_DISK_CACHE_MB)
                .coerceIn(MIN_IMAGE_DISK_CACHE_MB, MAX_IMAGE_DISK_CACHE_MB)
        }

    suspend fun updateImageDiskCacheLimitMb(limitMb: Int) {
        val clamped = limitMb.coerceIn(MIN_IMAGE_DISK_CACHE_MB, MAX_IMAGE_DISK_CACHE_MB)
        runCatching {
            context.getSharedPreferences(COIL_CACHE_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(COIL_CACHE_LIMIT_MB_KEY, clamped)
                .apply()
        }
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.IMAGE_DISK_CACHE_LIMIT_MB] = clamped
        }
    }

    val customTraktClientId: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.CUSTOM_TRAKT_CLIENT_ID] ?: "" }

    val customTraktClientSecret: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.CUSTOM_TRAKT_CLIENT_SECRET] ?: "" }

    val customMalClientId: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { 
            val id = it[PreferencesKeys.CUSTOM_MAL_CLIENT_ID] ?: ""
            if (id == "2db7880d919b9231be3031ec80e77f15") "" else id
        }

    val customSimklClientId: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.CUSTOM_SIMKL_CLIENT_ID] ?: "" }

    val customSimklClientSecret: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.CUSTOM_SIMKL_CLIENT_SECRET] ?: "" }

    suspend fun updateCustomTrackerCredentials(
        traktClientId: String,
        traktClientSecret: String,
        malClientId: String,
        simklClientId: String,
        simklClientSecret: String
    ) {
        context.dataStore.edit {
            it[PreferencesKeys.CUSTOM_TRAKT_CLIENT_ID] = traktClientId.trim()
            it[PreferencesKeys.CUSTOM_TRAKT_CLIENT_SECRET] = traktClientSecret.trim()
            it[PreferencesKeys.CUSTOM_MAL_CLIENT_ID] = malClientId.trim()
            it[PreferencesKeys.CUSTOM_SIMKL_CLIENT_ID] = simklClientId.trim()
            it[PreferencesKeys.CUSTOM_SIMKL_CLIENT_SECRET] = simklClientSecret.trim()
        }
    }

    val posterCardStyle: Flow<PosterCardStyle> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            try {
                PosterCardStyle(
                    widthDp = prefs[PreferencesKeys.POSTER_WIDTH_DP] ?: 126,
                    cornerRadiusDp = prefs[PreferencesKeys.POSTER_CORNER_RADIUS_DP] ?: 12,
                    isLandscape = prefs[PreferencesKeys.POSTER_LANDSCAPE] ?: false,
                    hideLabels = prefs[PreferencesKeys.POSTER_HIDE_LABELS] ?: false,
                    alwaysShowLandscapeClearlogo = prefs[PreferencesKeys.POSTER_ALWAYS_LANDSCAPE_CLEARLOGO] ?: true,
                    cardDepthEnabled = prefs[PreferencesKeys.POSTER_CARD_DEPTH_ENABLED] ?: true,
                    cardDepthEdgeStrength = prefs[PreferencesKeys.POSTER_CARD_DEPTH_EDGE_STRENGTH] ?: 50,
                    cardDepthSheenStrength = prefs[PreferencesKeys.POSTER_CARD_DEPTH_SHEEN_STRENGTH] ?: 35,
                    cardDepthEdgeCoverage = prefs[PreferencesKeys.POSTER_CARD_DEPTH_EDGE_COVERAGE] ?: 100,
                    cardDepthPostersEnabled = prefs[PreferencesKeys.POSTER_CARD_DEPTH_POSTERS] ?: true,
                    cardDepthContinueWatchingEnabled = prefs[PreferencesKeys.POSTER_CARD_DEPTH_CONTINUE_WATCHING] ?: true,
                    cardDepthEpisodesEnabled = prefs[PreferencesKeys.POSTER_CARD_DEPTH_EPISODES] ?: true,
                    cardDepthCastEnabled = prefs[PreferencesKeys.POSTER_CARD_DEPTH_CAST] ?: true,
                    cardDepthTrailersEnabled = prefs[PreferencesKeys.POSTER_CARD_DEPTH_TRAILERS] ?: true,
                    showQuickProgressOnCards = prefs[PreferencesKeys.POSTER_SHOW_QUICK_PROGRESS]
                        ?: prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_QUICK_CONTINUE]
                        ?: false
                )
            } catch (_: Exception) {
                PosterCardStyle()
            }
        }
        .onEach { cachedPosterCardStyle = it }
        .distinctUntilChanged()

    suspend fun updatePosterShowQuickProgress(enabled: Boolean) {
        context.dataStore.edit {
            it[PreferencesKeys.POSTER_SHOW_QUICK_PROGRESS] = enabled
            it[PreferencesKeys.CHIMANEW_LIB_SHOW_QUICK_CONTINUE] = enabled
        }
    }

    suspend fun updatePosterWidthDp(width: Int) {
        context.dataStore.edit { it[PreferencesKeys.POSTER_WIDTH_DP] = width }
    }

    suspend fun updatePosterCornerRadiusDp(radius: Int) {
        context.dataStore.edit { it[PreferencesKeys.POSTER_CORNER_RADIUS_DP] = radius }
    }

    suspend fun updatePosterLandscape(landscape: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.POSTER_LANDSCAPE] = landscape }
    }

    suspend fun updatePosterHideLabels(hide: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.POSTER_HIDE_LABELS] = hide }
    }

    suspend fun updateAlwaysShowLandscapeClearlogo(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.POSTER_ALWAYS_LANDSCAPE_CLEARLOGO] = enabled }
    }

    suspend fun updateCardDepthEnabled(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.POSTER_CARD_DEPTH_ENABLED] = enabled }
    }

    suspend fun updateCardDepthSettings(edgeStrength: Int, sheenStrength: Int) {
        context.dataStore.edit {
            it[PreferencesKeys.POSTER_CARD_DEPTH_EDGE_STRENGTH] = edgeStrength
            it[PreferencesKeys.POSTER_CARD_DEPTH_SHEEN_STRENGTH] = sheenStrength
        }
    }

    suspend fun updateCardDepthCoverage(coverage: Int) {
        context.dataStore.edit {
            it[PreferencesKeys.POSTER_CARD_DEPTH_EDGE_COVERAGE] = coverage
        }
    }

    suspend fun updateCardDepthSurface(surface: String, enabled: Boolean) {
        context.dataStore.edit {
            when (surface.lowercase()) {
                "posters" -> it[PreferencesKeys.POSTER_CARD_DEPTH_POSTERS] = enabled
                "continue_watching", "continuewatching" -> it[PreferencesKeys.POSTER_CARD_DEPTH_CONTINUE_WATCHING] = enabled
                "episodes" -> it[PreferencesKeys.POSTER_CARD_DEPTH_EPISODES] = enabled
                "cast" -> it[PreferencesKeys.POSTER_CARD_DEPTH_CAST] = enabled
                "trailers" -> it[PreferencesKeys.POSTER_CARD_DEPTH_TRAILERS] = enabled
            }
        }
    }

    suspend fun resetPosterStyle() {
        context.dataStore.edit {
            it.remove(PreferencesKeys.POSTER_WIDTH_DP)
            it.remove(PreferencesKeys.POSTER_CORNER_RADIUS_DP)
            it.remove(PreferencesKeys.POSTER_LANDSCAPE)
            it.remove(PreferencesKeys.POSTER_HIDE_LABELS)
            it.remove(PreferencesKeys.POSTER_ALWAYS_LANDSCAPE_CLEARLOGO)
            it.remove(PreferencesKeys.POSTER_CARD_DEPTH_ENABLED)
            it.remove(PreferencesKeys.POSTER_CARD_DEPTH_EDGE_STRENGTH)
            it.remove(PreferencesKeys.POSTER_CARD_DEPTH_SHEEN_STRENGTH)
            it.remove(PreferencesKeys.POSTER_CARD_DEPTH_EDGE_COVERAGE)
            it.remove(PreferencesKeys.POSTER_CARD_DEPTH_POSTERS)
            it.remove(PreferencesKeys.POSTER_CARD_DEPTH_CONTINUE_WATCHING)
            it.remove(PreferencesKeys.POSTER_CARD_DEPTH_EPISODES)
            it.remove(PreferencesKeys.POSTER_CARD_DEPTH_CAST)
            it.remove(PreferencesKeys.POSTER_CARD_DEPTH_TRAILERS)
            it.remove(PreferencesKeys.POSTER_SHOW_QUICK_PROGRESS)
            it.remove(PreferencesKeys.CHIMANEW_LIB_SHOW_QUICK_CONTINUE)
        }
    }

    val episodeLayoutMode: Flow<EpisodeLayoutMode> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            EpisodeLayoutMode.fromName(prefs[PreferencesKeys.EPISODE_LAYOUT_MODE])
        }

    val episodeLayoutScale: Flow<Float> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            try {
                prefs[PreferencesKeys.EPISODE_LAYOUT_SCALE] ?: 1.0f
            } catch (_: Exception) {
                1.0f
            }
        }

    val seasonViewMode: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            prefs[PreferencesKeys.SEASON_VIEW_MODE] ?: "Posters"
        }

    suspend fun updateEpisodeLayoutMode(mode: EpisodeLayoutMode) {
        context.dataStore.edit { it[PreferencesKeys.EPISODE_LAYOUT_MODE] = mode.name }
    }

    suspend fun updateEpisodeLayoutScale(scale: Float) {
        context.dataStore.edit { it[PreferencesKeys.EPISODE_LAYOUT_SCALE] = scale.coerceIn(0.75f, 1.4f) }
    }

    suspend fun updateSeasonViewMode(mode: String) {
        context.dataStore.edit { it[PreferencesKeys.SEASON_VIEW_MODE] = mode }
    }

    val customPosterUrlPattern: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.CUSTOM_POSTER_URL_PATTERN] ?: "" }

    suspend fun updateCustomPosterUrlPattern(pattern: String) {
        context.dataStore.edit { it[PreferencesKeys.CUSTOM_POSTER_URL_PATTERN] = pattern.trim() }
    }

    fun getArtSourcePriority(mediaType: MediaType): Flow<List<String>> {
        val defaultSources = getDefaultSourcesFor(mediaType)
        return context.dataStore.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .map { prefs ->
                val raw = prefs[PreferencesKeys.priorityKey(mediaType)]
                if (raw.isNullOrBlank()) {
                    defaultSources
                } else {
                    val saved = raw.split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && !it.equals("NovelUpdates", ignoreCase = true) }
                        .map { token ->
                            if (token.equals("AniList", ignoreCase = true)) "AniList GraphQL" else token
                        }
                    val seen = LinkedHashMap<String, String>()
                    saved.forEach { src ->
                        val key = src.lowercase()
                        if (key !in seen) seen[key] = src
                    }
                    defaultSources.forEach { src ->
                        val key = src.lowercase()
                        if (key !in seen) seen[key] = src
                    }
                    seen.values.toList()
                }
            }
    }

    suspend fun updateArtSourcePriority(mediaType: MediaType, sources: List<String>) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.priorityKey(mediaType)] = sources.joinToString(",")
        }
    }

    suspend fun resetArtSourcePriority(mediaType: MediaType) {
        context.dataStore.edit { prefs ->
            prefs.remove(PreferencesKeys.priorityKey(mediaType))
            prefs.remove(PreferencesKeys.disabledSourcesKey(mediaType))
        }
    }

    fun getDisabledArtSources(mediaType: MediaType): Flow<Set<String>> {
        return context.dataStore.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .map { prefs ->
                val raw = prefs[PreferencesKeys.disabledSourcesKey(mediaType)]
                if (raw.isNullOrBlank()) {
                    emptySet()
                } else {
                    raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                }
            }
    }

    suspend fun updateDisabledArtSources(mediaType: MediaType, disabled: Set<String>) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.disabledSourcesKey(mediaType)] = disabled.joinToString(",")
        }
    }

    fun getBannerArtSourcePriority(mediaType: MediaType): Flow<List<String>> {
        val defaultSources = getDefaultBannerSourcesFor(mediaType)
        return context.dataStore.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .map { prefs ->
                val raw = prefs[PreferencesKeys.bannerPriorityKey(mediaType)]
                if (raw.isNullOrBlank()) {
                    defaultSources
                } else {
                    val saved = raw.split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && !it.equals("NovelUpdates", ignoreCase = true) }
                        .map { token ->
                            if (token.equals("AniList", ignoreCase = true)) "AniList GraphQL" else token
                        }
                    val seen = LinkedHashMap<String, String>()
                    saved.forEach { src ->
                        val key = src.lowercase()
                        if (key !in seen) seen[key] = src
                    }
                    defaultSources.forEach { src ->
                        val key = src.lowercase()
                        if (key !in seen) seen[key] = src
                    }
                    seen.values.toList()
                }
            }
    }

    suspend fun updateBannerArtSourcePriority(mediaType: MediaType, sources: List<String>) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.bannerPriorityKey(mediaType)] = sources.joinToString(",")
        }
    }

    suspend fun resetBannerArtSourcePriority(mediaType: MediaType) {
        context.dataStore.edit { prefs ->
            prefs.remove(PreferencesKeys.bannerPriorityKey(mediaType))
            prefs.remove(PreferencesKeys.bannerDisabledSourcesKey(mediaType))
        }
    }

    fun getBannerDisabledArtSources(mediaType: MediaType): Flow<Set<String>> {
        return context.dataStore.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .map { prefs ->
                val raw = prefs[PreferencesKeys.bannerDisabledSourcesKey(mediaType)]
                if (raw.isNullOrBlank()) {
                    emptySet()
                } else {
                    raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                }
            }
    }

    suspend fun updateBannerDisabledArtSources(mediaType: MediaType, disabled: Set<String>) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.bannerDisabledSourcesKey(mediaType)] = disabled.joinToString(",")
        }
    }

    private val ratingVisibilityJson = Json { ignoreUnknownKeys = true }

    val hiddenRatingSourcesMap: Flow<Map<String, Set<String>>> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP]
            if (raw.isNullOrBlank()) {
                emptyMap()
            } else {
                try {
                    ratingVisibilityJson.decodeFromString<Map<String, List<String>>>(raw)
                        .mapValues { (_, list) -> list.map { it.lowercase().trim() }.toSet() }
                } catch (_: Exception) {
                    emptyMap()
                }
            }
        }
        .distinctUntilChanged()

    suspend fun hideRatingSourceForEntry(entryKey: String, sourceKey: String) {
        val normKey = entryKey.trim()
        val normSource = sourceKey.trim().lowercase()
        if (normKey.isBlank() || normSource.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = try {
                prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP]
                    ?.takeIf { it.isNotBlank() }
                    ?.let { ratingVisibilityJson.decodeFromString<Map<String, List<String>>>(it) }
                    ?.mapValues { it.value.toMutableSet() }
                    ?.toMutableMap()
                    ?: mutableMapOf()
            } catch (_: Exception) {
                mutableMapOf()
            }
            val set = current.getOrPut(normKey) { mutableSetOf() }
            set.add(normSource)
            prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP] =
                ratingVisibilityJson.encodeToString(current.mapValues { it.value.toList() })
        }
    }

    suspend fun unhideRatingSourceForEntry(entryKey: String, sourceKey: String) {
        val normKey = entryKey.trim()
        val normSource = sourceKey.trim().lowercase()
        if (normKey.isBlank() || normSource.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = try {
                prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP]
                    ?.takeIf { it.isNotBlank() }
                    ?.let { ratingVisibilityJson.decodeFromString<Map<String, List<String>>>(it) }
                    ?.mapValues { it.value.toMutableSet() }
                    ?.toMutableMap()
                    ?: mutableMapOf()
            } catch (_: Exception) {
                mutableMapOf()
            }
            val set = current[normKey] ?: return@edit
            set.remove(normSource)
            if (set.isEmpty()) current.remove(normKey)
            if (current.isEmpty()) {
                prefs.remove(PreferencesKeys.HIDDEN_RATING_SOURCES_MAP)
            } else {
                prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP] =
                    ratingVisibilityJson.encodeToString(current.mapValues { it.value.toList() })
            }
        }
    }

    suspend fun resetHiddenRatingSourcesForEntry(entryKey: String) {
        val normKey = entryKey.trim()
        if (normKey.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = try {
                prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP]
                    ?.takeIf { it.isNotBlank() }
                    ?.let { ratingVisibilityJson.decodeFromString<Map<String, List<String>>>(it) }
                    ?.toMutableMap()
                    ?: return@edit
            } catch (_: Exception) {
                return@edit
            }
            if (current.remove(normKey) != null) {
                if (current.isEmpty()) {
                    prefs.remove(PreferencesKeys.HIDDEN_RATING_SOURCES_MAP)
                } else {
                    prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP] =
                        ratingVisibilityJson.encodeToString(current)
                }
            }
        }
    }

    private val detailsLayoutJson = Json { ignoreUnknownKeys = true }

    private fun parseLegacyDetailsSectionOrder(raw: String?): List<DetailSectionItem> {
        if (raw.isNullOrBlank()) return DetailsPageLayoutDefaults.defaultSections
        return try {
            val parsed = detailsLayoutJson.decodeFromString<List<DetailSectionItem>>(raw)
            val existingKeys = parsed.map { it.key }.toSet()
            val missingTop = DetailsPageLayoutDefaults.defaultSections
                .filter {
                    (it.key == DetailSectionKey.CROSS_MEDIUM_EDITIONS ||
                        it.key == DetailSectionKey.PERSONAL_NOTES) &&
                        it.key !in existingKeys
                }
            val missingTail = DetailsPageLayoutDefaults.defaultSections
                .filter {
                    it.key != DetailSectionKey.CROSS_MEDIUM_EDITIONS &&
                        it.key != DetailSectionKey.PERSONAL_NOTES &&
                        it.key !in existingKeys
                }
            missingTop + parsed + missingTail
        } catch (_: Exception) {
            DetailsPageLayoutDefaults.defaultSections
        }
    }

    val detailsPageSectionOrder: Flow<List<DetailSectionItem>> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> parseLegacyDetailsSectionOrder(prefs[PreferencesKeys.DETAILS_PAGE_SECTION_ORDER]) }
        .distinctUntilChanged()

    suspend fun setDetailsPageSectionOrder(items: List<DetailSectionItem>) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.DETAILS_PAGE_SECTION_ORDER] = Json.encodeToString(items)
        }
    }

    val detailsPageSectionOrdersByMedia: Flow<Map<MediaType, List<DetailSectionItem>>> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val legacy = parseLegacyDetailsSectionOrder(prefs[PreferencesKeys.DETAILS_PAGE_SECTION_ORDER])
            val byMediaRaw = prefs[PreferencesKeys.DETAILS_PAGE_SECTION_ORDER_BY_MEDIA]
            val decodedMap: Map<String, List<DetailSectionItem>> = if (byMediaRaw.isNullOrBlank()) {
                emptyMap()
            } else {
                runCatching {
                    detailsLayoutJson.decodeFromString<Map<String, List<DetailSectionItem>>>(byMediaRaw)
                }.getOrDefault(emptyMap())
            }
            MediaType.entries.filter { it != MediaType.ALL }.associateWith { type ->
                val savedForType = decodedMap[type.name] ?: legacy
                DetailsPageLayoutDefaults.normalizeForMedia(type, savedForType)
            }
        }
        .distinctUntilChanged()

    suspend fun setDetailsPageSectionOrderForMedia(mediaType: MediaType, items: List<DetailSectionItem>) {
        context.dataStore.edit { prefs ->
            val existingRaw = prefs[PreferencesKeys.DETAILS_PAGE_SECTION_ORDER_BY_MEDIA]
            val currentMap = if (existingRaw.isNullOrBlank()) {
                mutableMapOf()
            } else {
                runCatching {
                    detailsLayoutJson.decodeFromString<Map<String, List<DetailSectionItem>>>(existingRaw).toMutableMap()
                }.getOrDefault(mutableMapOf())
            }
            currentMap[mediaType.name] = DetailsPageLayoutDefaults.normalizeForMedia(mediaType, items)
            prefs[PreferencesKeys.DETAILS_PAGE_SECTION_ORDER_BY_MEDIA] = Json.encodeToString(currentMap)
        }
    }

    suspend fun resetDetailsPageSectionOrderForMedia(mediaType: MediaType) {
        setDetailsPageSectionOrderForMedia(
            mediaType = mediaType,
            items = DetailsPageLayoutDefaults.defaultSectionsFor(mediaType)
        )
    }

    val editionsSwitcherStyle: Flow<EditionsSwitcherStyle> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> EditionsSwitcherStyle.fromName(prefs[PreferencesKeys.EDITIONS_SWITCHER_STYLE]) }
        .distinctUntilChanged()

    suspend fun setEditionsSwitcherStyle(style: EditionsSwitcherStyle) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.EDITIONS_SWITCHER_STYLE] = style.name
        }
    }

    val showExternalLaunchButton: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[PreferencesKeys.SHOW_EXTERNAL_LAUNCH_BUTTON] ?: false }
        .distinctUntilChanged()

    suspend fun setShowExternalLaunchButton(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.SHOW_EXTERNAL_LAUNCH_BUTTON] = enabled
        }
    }

    val externalLaunchButtonWidth: Flow<ExternalLaunchButtonWidth> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> ExternalLaunchButtonWidth.fromName(prefs[PreferencesKeys.EXTERNAL_LAUNCH_BUTTON_WIDTH]) }
        .distinctUntilChanged()

    suspend fun setExternalLaunchButtonWidth(width: ExternalLaunchButtonWidth) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.EXTERNAL_LAUNCH_BUTTON_WIDTH] = width.name
        }
    }

    val customEditionLabels: Flow<Map<Long, String>> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.CUSTOM_EDITION_LABELS_JSON]
            if (raw.isNullOrBlank()) {
                emptyMap()
            } else {
                runCatching {
                    detailsLayoutJson.decodeFromString<Map<String, String>>(raw)
                        .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v } }
                        .toMap()
                }.getOrDefault(emptyMap())
            }
        }
        .distinctUntilChanged()

    suspend fun setCustomEditionLabel(mediaId: Long, label: String?) {
        if (mediaId <= 0L) return
        context.dataStore.edit { prefs ->
            val raw = prefs[PreferencesKeys.CUSTOM_EDITION_LABELS_JSON]
            val map = if (raw.isNullOrBlank()) {
                mutableMapOf()
            } else {
                runCatching {
                    detailsLayoutJson.decodeFromString<Map<String, String>>(raw).toMutableMap()
                }.getOrDefault(mutableMapOf())
            }
            val cleaned = label?.trim()?.takeIf { it.isNotBlank() }
            if (cleaned == null) {
                map.remove(mediaId.toString())
            } else {
                map[mediaId.toString()] = cleaned
            }
            if (map.isEmpty()) {
                prefs.remove(PreferencesKeys.CUSTOM_EDITION_LABELS_JSON)
            } else {
                prefs[PreferencesKeys.CUSTOM_EDITION_LABELS_JSON] = Json.encodeToString(map)
            }
        }
    }

    val customSeriesSeasonConfigs: Flow<Map<Long, CustomSeriesSeasonConfig>> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.CUSTOM_SERIES_SEASON_CONFIGS_JSON]
            if (raw.isNullOrBlank()) {
                emptyMap()
            } else {
                runCatching {
                    detailsLayoutJson.decodeFromString<Map<String, CustomSeriesSeasonConfig>>(raw)
                        .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v } }
                        .toMap()
                }.getOrDefault(emptyMap())
            }
        }
        .distinctUntilChanged()

    suspend fun updateCustomSeriesSeasonConfig(
        rootMediaId: Long,
        transform: (CustomSeriesSeasonConfig) -> CustomSeriesSeasonConfig
    ) {
        if (rootMediaId <= 0L) return
        context.dataStore.edit { prefs ->
            val raw = prefs[PreferencesKeys.CUSTOM_SERIES_SEASON_CONFIGS_JSON]
            val map = if (raw.isNullOrBlank()) {
                mutableMapOf()
            } else {
                runCatching {
                    detailsLayoutJson.decodeFromString<Map<String, CustomSeriesSeasonConfig>>(raw).toMutableMap()
                }.getOrDefault(mutableMapOf())
            }
            val current = map[rootMediaId.toString()] ?: CustomSeriesSeasonConfig()
            val updated = transform(current)
            if (updated.isEmpty()) {
                map.remove(rootMediaId.toString())
            } else {
                map[rootMediaId.toString()] = updated
            }
            if (map.isEmpty()) {
                prefs.remove(PreferencesKeys.CUSTOM_SERIES_SEASON_CONFIGS_JSON)
            } else {
                prefs[PreferencesKeys.CUSTOM_SERIES_SEASON_CONFIGS_JSON] = detailsLayoutJson.encodeToString(map)
            }
        }
    }

    suspend fun clearCustomSeriesSeasonConfig(rootMediaId: Long) {
        if (rootMediaId <= 0L) return
        updateCustomSeriesSeasonConfig(rootMediaId) { CustomSeriesSeasonConfig() }
    }

    val homeRowOrder: Flow<List<HomeRowItem>> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.HOME_ROW_ORDER]
            val resolved = if (raw.isNullOrBlank()) {
                HomeLayoutDefaults.defaultRows
            } else {
                try {
                    val arr = Json.parseToJsonElement(raw).jsonArray
                    val parsed = arr.mapNotNull { elem ->
                        val obj = elem.jsonObject
                        val keyStr = obj["key"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                        val key = runCatching { HomeRowKey.valueOf(keyStr) }.getOrNull() ?: return@mapNotNull null
                        val enabled = obj["isEnabled"]?.jsonPrimitive?.booleanOrNull ?: true
                        HomeRowItem(key = key, isEnabled = enabled)
                    }.distinctBy { it.key }
                    val existingKeys = parsed.map { it.key }.toSet()
                    val missing = HomeLayoutDefaults.defaultRows.filter { it.key !in existingKeys }
                    parsed + missing
                } catch (_: Exception) {
                    HomeLayoutDefaults.defaultRows
                }
            }
            cachedHomeRows = resolved
            resolved
        }
        .distinctUntilChanged()

    suspend fun setHomeRowOrder(items: List<HomeRowItem>) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.HOME_ROW_ORDER] = Json.encodeToString(items)
        }
    }

    val homeHeroSource: Flow<HomeHeroSource> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> HomeHeroSource.fromName(prefs[PreferencesKeys.HOME_HERO_SOURCE]) }

    suspend fun setHomeHeroSource(source: HomeHeroSource) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.HOME_HERO_SOURCE] = source.name
        }
    }

    val continueTrackingStyle: Flow<ContinueTrackingStyle> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs -> ContinueTrackingStyle.fromName(prefs[PreferencesKeys.HOME_CONTINUE_STYLE]) }

    suspend fun setContinueTrackingStyle(style: ContinueTrackingStyle) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.HOME_CONTINUE_STYLE] = style.name
        }
    }

    val homeHeroSettings: Flow<HomeHeroSettings> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val autoRotateBool = prefs[PreferencesKeys.HOME_HERO_AUTO_ROTATE] ?: true
            val rawRotateSecs = prefs[PreferencesKeys.HOME_HERO_ROTATE_SECONDS]
                ?: if (autoRotateBool) 6 else 0
            val resolved = HomeHeroSettings(
                showHero = prefs[PreferencesKeys.HOME_HERO_ENABLED] ?: true,
                heroSource = HomeHeroSource.fromName(prefs[PreferencesKeys.HOME_HERO_SOURCE]),
                heroSources = prefs[PreferencesKeys.HOME_HERO_SOURCES] ?: setOf("CONTINUE", "FAVORITES", "TRENDING"),
                heroCategoryMode = prefs[PreferencesKeys.HOME_HERO_CATEGORY_MODE] ?: "ALL",
                heroCategories = prefs[PreferencesKeys.HOME_HERO_CATEGORIES] ?: emptySet(),
                heroCustomCategoryIds = (prefs[PreferencesKeys.HOME_HERO_CUSTOM_CATEGORY_IDS] ?: emptySet())
                    .mapNotNull { it.toLongOrNull() }
                    .toSet(),
                slideCount = (prefs[PreferencesKeys.HOME_HERO_SLIDE_COUNT] ?: 10).let {
                    if (it in listOf(0, 5, 8, 10, 12, 15, 20)) it else 10
                },
                slideOrder = prefs[PreferencesKeys.HOME_HERO_SLIDE_ORDER] ?: "RECENT",
                autoRotate = rawRotateSecs > 0,
                autoRotateSeconds = if (rawRotateSecs in listOf(0, 4, 6, 9, 12)) rawRotateSecs else 6,
                heroHeightPreset = prefs[PreferencesKeys.HOME_HERO_HEIGHT_PRESET] ?: "STANDARD",
                dimBanner = prefs[PreferencesKeys.HOME_HERO_DIM_BANNER] ?: true,
                allowCroppedFallback = prefs[PreferencesKeys.HOME_HERO_ALLOW_CROPPED_FALLBACK] ?: false,
                strictMode = prefs[PreferencesKeys.HOME_HERO_STRICT_MODE] ?: false,
                strictRequirements = prefs[PreferencesKeys.HOME_HERO_STRICT_REQS] ?: setOf("banner", "cover"),
                metadataLayout = prefs[PreferencesKeys.HOME_HERO_METADATA_LAYOUT] ?: 0,
                showRatings = prefs[PreferencesKeys.HOME_HERO_SHOW_RATINGS] ?: true,
                ratingFormat = prefs[PreferencesKeys.HOME_HERO_RATING_FORMAT] ?: 0,
                showUnreadBadge = prefs[PreferencesKeys.HOME_HERO_SHOW_UNREAD_BADGE] ?: true,
                statusFilters = prefs[PreferencesKeys.HOME_HERO_STATUS_FILTERS] ?: emptySet(),
                continueTrackingStyle = ContinueTrackingStyle.fromName(prefs[PreferencesKeys.HOME_CONTINUE_STYLE]),
                homeDashboardStyle = prefs[PreferencesKeys.HOME_DASHBOARD_STYLE] ?: "EDITORIAL",
                showQuickPlusOnContinue = prefs[PreferencesKeys.HOME_CONTINUE_QUICK_PLUS] ?: true,
                shelfPosterSize = HomeShelfPosterSize.fromName(prefs[PreferencesKeys.HOME_SHELF_POSTER_SIZE]),
                shelfPosterWidthDp = (prefs[PreferencesKeys.HOME_SHELF_POSTER_WIDTH_DP]
                    ?: HomeShelfPosterSize.fromName(prefs[PreferencesKeys.HOME_SHELF_POSTER_SIZE]).widthDp)
                    .coerceIn(84, 168),
                shelfItemLimit = (prefs[PreferencesKeys.HOME_SHELF_ITEM_LIMIT] ?: 0).let {
                    if (it in listOf(0, 8, 12, 20)) it else 0
                },
                defaultCategory = runCatching {
                    prefs[PreferencesKeys.HOME_DEFAULT_CATEGORY]?.let { MediaType.valueOf(it) } ?: MediaType.ALL
                }.getOrDefault(MediaType.ALL),
                universalBannerBlur = HeroBannerBlurLevel.fromName(prefs[PreferencesKeys.UNIVERSAL_HERO_BANNER_BLUR]),
                categoryBannerBlurOverrides = HeroBannerBlurLevel.parseOverrides(prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES])
            )
            cachedHomeHeroSettings = resolved
            resolved
        }
        .distinctUntilChanged()

    suspend fun setHomeHeroEnabled(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_ENABLED] = enabled }
    }

    suspend fun setHomeHeroSources(sources: Set<String>) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_SOURCES] = sources }
    }

    suspend fun setHomeHeroCategoryMode(mode: String) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_CATEGORY_MODE] = mode }
    }

    suspend fun setHomeHeroCategories(categories: Set<String>) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_CATEGORIES] = categories }
    }

    suspend fun setHomeHeroCustomCategoryIds(ids: Set<Long>) {
        context.dataStore.edit {
            it[PreferencesKeys.HOME_HERO_CUSTOM_CATEGORY_IDS] = ids.map { id -> id.toString() }.toSet()
        }
    }

    suspend fun setHomeHeroSlideCount(count: Int) {
        val safe = if (count in listOf(0, 5, 8, 10, 12, 15, 20)) count else 10
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_SLIDE_COUNT] = safe }
    }

    suspend fun setHomeHeroSlideOrder(order: String) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_SLIDE_ORDER] = order }
    }

    suspend fun setHomeHeroRotateSeconds(seconds: Int) {
        val safe = if (seconds in listOf(0, 4, 6, 9, 12)) seconds else 6
        context.dataStore.edit {
            it[PreferencesKeys.HOME_HERO_ROTATE_SECONDS] = safe
            it[PreferencesKeys.HOME_HERO_AUTO_ROTATE] = safe > 0
        }
    }

    suspend fun setHomeHeroHeightPreset(preset: String) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_HEIGHT_PRESET] = preset }
    }

    suspend fun setHomeContinueQuickPlus(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.HOME_CONTINUE_QUICK_PLUS] = enabled }
    }

    suspend fun setHomeDashboardStyle(style: String) {
        context.dataStore.edit { it[PreferencesKeys.HOME_DASHBOARD_STYLE] = style.uppercase() }
    }

    suspend fun setHomeHeroAutoRotate(enabled: Boolean) {
        context.dataStore.edit {
            it[PreferencesKeys.HOME_HERO_AUTO_ROTATE] = enabled
            val current = it[PreferencesKeys.HOME_HERO_ROTATE_SECONDS] ?: 6
            it[PreferencesKeys.HOME_HERO_ROTATE_SECONDS] = if (enabled) (if (current > 0) current else 6) else 0
        }
    }

    suspend fun setHomeHeroDimBanner(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_DIM_BANNER] = enabled }
    }

    suspend fun setHomeHeroAllowCroppedFallback(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_ALLOW_CROPPED_FALLBACK] = enabled }
    }

    suspend fun setHomeHeroStrictMode(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_STRICT_MODE] = enabled }
    }

    suspend fun setHomeHeroStrictRequirements(reqs: Set<String>) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_STRICT_REQS] = reqs }
    }

    suspend fun setHomeHeroMetadataLayout(layout: Int) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_METADATA_LAYOUT] = layout.coerceIn(0, 3) }
    }

    suspend fun setHomeHeroShowRatings(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_SHOW_RATINGS] = enabled }
    }

    suspend fun setHomeHeroRatingFormat(format: Int) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_RATING_FORMAT] = format.coerceIn(0, 3) }
    }

    suspend fun setHomeHeroShowUnreadBadge(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_SHOW_UNREAD_BADGE] = enabled }
    }

    suspend fun setHomeHeroStatusFilters(statuses: Set<String>) {
        context.dataStore.edit { it[PreferencesKeys.HOME_HERO_STATUS_FILTERS] = statuses }
    }

    suspend fun setHomeShelfPosterSize(size: HomeShelfPosterSize) {
        context.dataStore.edit {
            it[PreferencesKeys.HOME_SHELF_POSTER_SIZE] = size.name
            it[PreferencesKeys.HOME_SHELF_POSTER_WIDTH_DP] = size.widthDp
        }
    }

    suspend fun setHomeShelfPosterWidthDp(widthDp: Int) {
        val safe = widthDp.coerceIn(84, 168)
        context.dataStore.edit {
            it[PreferencesKeys.HOME_SHELF_POSTER_WIDTH_DP] = safe
            it[PreferencesKeys.HOME_SHELF_POSTER_SIZE] = when {
                safe <= 102 -> HomeShelfPosterSize.COMPACT.name
                safe >= 130 -> HomeShelfPosterSize.LARGE.name
                else -> HomeShelfPosterSize.STANDARD.name
            }
        }
    }

    suspend fun setHomeShelfItemLimit(limit: Int) {
        val safe = if (limit in listOf(0, 8, 12, 20)) limit else 0
        context.dataStore.edit { it[PreferencesKeys.HOME_SHELF_ITEM_LIMIT] = safe }
    }

    suspend fun setHomeDefaultCategory(category: MediaType) {
        context.dataStore.edit { it[PreferencesKeys.HOME_DEFAULT_CATEGORY] = category.name }
    }

    suspend fun resetHomeAndHeroDefaults() {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.HOME_ROW_ORDER] = Json.encodeToString(HomeLayoutDefaults.defaultRows)
            prefs[PreferencesKeys.HOME_HERO_SOURCE] = HomeHeroSource.CONTINUE.name
            prefs[PreferencesKeys.HOME_HERO_SOURCES] = setOf("CONTINUE", "FAVORITES", "TRENDING")
            prefs[PreferencesKeys.HOME_HERO_CATEGORY_MODE] = "ALL"
            prefs[PreferencesKeys.HOME_HERO_CATEGORIES] = emptySet()
            prefs[PreferencesKeys.HOME_HERO_CUSTOM_CATEGORY_IDS] = emptySet()
            prefs[PreferencesKeys.HOME_HERO_SLIDE_COUNT] = 10
            prefs[PreferencesKeys.HOME_HERO_SLIDE_ORDER] = "RECENT"
            prefs[PreferencesKeys.HOME_HERO_ROTATE_SECONDS] = 6
            prefs[PreferencesKeys.HOME_HERO_HEIGHT_PRESET] = "STANDARD"
            prefs[PreferencesKeys.HOME_HERO_ENABLED] = true
            prefs[PreferencesKeys.HOME_HERO_AUTO_ROTATE] = true
            prefs[PreferencesKeys.HOME_HERO_DIM_BANNER] = true
            prefs[PreferencesKeys.HOME_HERO_ALLOW_CROPPED_FALLBACK] = false
            prefs[PreferencesKeys.HOME_HERO_STRICT_MODE] = false
            prefs[PreferencesKeys.HOME_HERO_STRICT_REQS] = setOf("banner", "cover")
            prefs[PreferencesKeys.HOME_HERO_METADATA_LAYOUT] = 0
            prefs[PreferencesKeys.HOME_HERO_SHOW_RATINGS] = true
            prefs[PreferencesKeys.HOME_HERO_RATING_FORMAT] = 0
            prefs[PreferencesKeys.HOME_HERO_SHOW_UNREAD_BADGE] = true
            prefs[PreferencesKeys.HOME_HERO_STATUS_FILTERS] = emptySet()
            prefs[PreferencesKeys.HOME_CONTINUE_STYLE] = ContinueTrackingStyle.CARD.name
            prefs[PreferencesKeys.HOME_DASHBOARD_STYLE] = "EDITORIAL"
            prefs[PreferencesKeys.HOME_CONTINUE_QUICK_PLUS] = true
            prefs[PreferencesKeys.HOME_SHELF_POSTER_SIZE] = HomeShelfPosterSize.STANDARD.name
            prefs[PreferencesKeys.HOME_SHELF_POSTER_WIDTH_DP] = 114
            prefs[PreferencesKeys.HOME_SHELF_ITEM_LIMIT] = 0
            prefs[PreferencesKeys.HOME_DEFAULT_CATEGORY] = MediaType.ALL.name
        }
    }

    val libraryViewMode: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[PreferencesKeys.LIBRARY_VIEW_MODE] ?: "GRID_3" }

    suspend fun setLibraryViewMode(mode: String) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.LIBRARY_VIEW_MODE] = mode
        }
    }

    val librarySortMode: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[PreferencesKeys.LIBRARY_SORT_MODE] ?: "RECENT" }

    suspend fun setLibrarySortMode(mode: String) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.LIBRARY_SORT_MODE] = mode
        }
    }

    private fun parseCategoryAssignments(raw: String?): Map<Long, Set<Long>> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val decoded = Json { ignoreUnknownKeys = true }.decodeFromString<Map<String, List<Long>>>(raw)
            decoded.mapNotNull { (k, v) ->
                val mid = k.toLongOrNull() ?: return@mapNotNull null
                val set = v.toSet()
                if (set.isEmpty()) null else mid to set
            }.toMap()
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun encodeCategoryAssignments(map: Map<Long, Set<Long>>): String {
        val serializable = map.entries
            .filter { it.value.isNotEmpty() }
            .associate { it.key.toString() to it.value.sorted() }
        return Json.encodeToString(serializable)
    }

    val chimanewLibrarySettings: Flow<ChimanewLibrarySettings> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val rawDefCat = prefs[PreferencesKeys.CHIMANEW_LIB_DEFAULT_CATEGORY_ID]
            ChimanewLibrarySettings(
                displayMode = LibraryDisplayMode.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_DISPLAY_MODE]),
                portraitColumns = (prefs[PreferencesKeys.CHIMANEW_LIB_PORTRAIT_COLS] ?: 4).let {
                    if (it == 0 || it in 2..6) it else 4
                },
                landscapeColumns = (prefs[PreferencesKeys.CHIMANEW_LIB_LANDSCAPE_COLS] ?: 6).coerceIn(4, 8),
                groupMode = LibraryGroupMode.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_GROUP_MODE]),
                sortOption = LibrarySortOption.fromName(
                    prefs[PreferencesKeys.CHIMANEW_LIB_SORT_OPTION] ?: prefs[PreferencesKeys.LIBRARY_SORT_MODE]
                ),
                sortAscending = prefs[PreferencesKeys.CHIMANEW_LIB_SORT_ASC] ?: false,
                filterStarted = TriStateFilter.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_STARTED]),
                filterCompleted = TriStateFilter.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_COMPLETED]),
                filterUnread = TriStateFilter.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_UNREAD]),
                filterRated = TriStateFilter.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_RATED]),
                filterFavorite = TriStateFilter.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_FAVORITE]),
                filterMediaTypes = prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_MEDIA_TYPES] ?: emptySet(),
                filterTrackers = prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_TRACKERS] ?: emptySet(),
                filterIncludeCategoryIds = (prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_INC] ?: emptySet())
                    .mapNotNull { it.toLongOrNull() }.toSet(),
                filterExcludeCategoryIds = (prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_EXC] ?: emptySet())
                    .mapNotNull { it.toLongOrNull() }.toSet(),
                showRemainingBadge = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_REMAINING_BADGE] ?: true,
                showProgressBadge = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_PROGRESS_BADGE] ?: true,
                showTypeBadge = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_TYPE_BADGE] ?: false,
                showScoreBadge = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_SCORE_BADGE] ?: false,
                showQuickContinue = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_QUICK_CONTINUE]
                    ?: prefs[PreferencesKeys.POSTER_SHOW_QUICK_PROGRESS]
                    ?: false,
                showCategoryTabs = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_CATEGORY_TABS] ?: true,
                showTabItemCounts = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_TAB_COUNTS] ?: true,
                showHiddenCategories = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_HIDDEN_CATS] ?: false,
                groupAnimeSeasonsInLibrary = prefs[PreferencesKeys.CHIMANEW_LIB_GROUP_ANIME_SEASONS] ?: false,
                defaultCategoryId = rawDefCat?.takeIf { it > 0L },
                filterGroupsOnly = prefs[PreferencesKeys.LIB_FILTER_GROUPS_ONLY] ?: false,
                filterLocalEpubsOnly = prefs[PreferencesKeys.LIB_FILTER_LOCAL_EPUBS_ONLY] ?: false,
                groupCardStyle = LibraryGroupCardStyle.fromName(prefs[PreferencesKeys.LIB_GROUP_CARD_STYLE]),
                showGroupMediumLabels = prefs[PreferencesKeys.LIB_SHOW_GROUP_MEDIUM_LABELS] ?: false,
                openedGroupGridView = prefs[PreferencesKeys.LIB_OPENED_GROUP_GRID_VIEW] ?: false
            ).also { cachedChimanewLibrarySettings = it }
        }
        .distinctUntilChanged()

    val categoryAssignments: Flow<Map<Long, Set<Long>>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            parseCategoryAssignments(prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS])
                .also { cachedCategoryAssignments = it }
        }
        .distinctUntilChanged()

    suspend fun setChimanewDisplayMode(mode: LibraryDisplayMode) {
        context.dataStore.edit { it[PreferencesKeys.CHIMANEW_LIB_DISPLAY_MODE] = mode.name }
    }

    suspend fun setChimanewPortraitColumns(cols: Int) {
        val safe = if (cols == 0) 0 else cols.coerceIn(2, 6)
        context.dataStore.edit { it[PreferencesKeys.CHIMANEW_LIB_PORTRAIT_COLS] = safe }
    }

    suspend fun setChimanewLandscapeColumns(cols: Int) {
        context.dataStore.edit { it[PreferencesKeys.CHIMANEW_LIB_LANDSCAPE_COLS] = cols.coerceIn(4, 8) }
    }

    suspend fun setChimanewGroupMode(mode: LibraryGroupMode) {
        context.dataStore.edit { it[PreferencesKeys.CHIMANEW_LIB_GROUP_MODE] = mode.name }
    }

    suspend fun setChimanewSort(option: LibrarySortOption, ascending: Boolean) {
        context.dataStore.edit {
            it[PreferencesKeys.CHIMANEW_LIB_SORT_OPTION] = option.name
            it[PreferencesKeys.CHIMANEW_LIB_SORT_ASC] = ascending
        }
    }

    suspend fun setChimanewTriStateFilter(key: String, state: TriStateFilter) {
        context.dataStore.edit { prefs ->
            val prefKey = when (key.uppercase()) {
                "STARTED" -> PreferencesKeys.CHIMANEW_LIB_FILTER_STARTED
                "COMPLETED" -> PreferencesKeys.CHIMANEW_LIB_FILTER_COMPLETED
                "UNREAD" -> PreferencesKeys.CHIMANEW_LIB_FILTER_UNREAD
                "RATED" -> PreferencesKeys.CHIMANEW_LIB_FILTER_RATED
                "FAVORITE" -> PreferencesKeys.CHIMANEW_LIB_FILTER_FAVORITE
                else -> return@edit
            }
            prefs[prefKey] = state.name
        }
    }

    suspend fun setChimanewFilterMediaTypes(types: Set<String>) {
        context.dataStore.edit { it[PreferencesKeys.CHIMANEW_LIB_FILTER_MEDIA_TYPES] = types }
    }

    suspend fun setChimanewFilterTrackers(trackers: Set<String>) {
        context.dataStore.edit { it[PreferencesKeys.CHIMANEW_LIB_FILTER_TRACKERS] = trackers }
    }

    suspend fun setChimanewFilterCategorySets(includeIds: Set<Long>, excludeIds: Set<Long>) {
        context.dataStore.edit {
            it[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_INC] = includeIds.map { id -> id.toString() }.toSet()
            it[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_EXC] = excludeIds.map { id -> id.toString() }.toSet()
        }
    }

    suspend fun setChimanewOverlayToggle(key: String, enabled: Boolean) {
        context.dataStore.edit { prefs ->
            when (key.uppercase()) {
                "REMAINING" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_REMAINING_BADGE] = enabled
                "PROGRESS" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_PROGRESS_BADGE] = enabled
                "TYPE" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_TYPE_BADGE] = enabled
                "SCORE" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_SCORE_BADGE] = enabled
                "CONTINUE" -> {
                    prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_QUICK_CONTINUE] = enabled
                    prefs[PreferencesKeys.POSTER_SHOW_QUICK_PROGRESS] = enabled
                }
                "TABS" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_CATEGORY_TABS] = enabled
                "COUNTS" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_TAB_COUNTS] = enabled
                "HIDDEN" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_HIDDEN_CATS] = enabled
                "GROUP_ANIME_SEASONS" -> prefs[PreferencesKeys.CHIMANEW_LIB_GROUP_ANIME_SEASONS] = enabled
            }
        }
    }

    suspend fun setDefaultLibraryCategoryId(categoryId: Long?) {
        context.dataStore.edit { prefs ->
            if (categoryId == null || categoryId <= 0L) {
                prefs.remove(PreferencesKeys.CHIMANEW_LIB_DEFAULT_CATEGORY_ID)
            } else {
                prefs[PreferencesKeys.CHIMANEW_LIB_DEFAULT_CATEGORY_ID] = categoryId
            }
        }
    }

    suspend fun resetChimanewLibraryFilters() {
        context.dataStore.edit {
            it[PreferencesKeys.CHIMANEW_LIB_FILTER_STARTED] = TriStateFilter.OFF.name
            it[PreferencesKeys.CHIMANEW_LIB_FILTER_COMPLETED] = TriStateFilter.OFF.name
            it[PreferencesKeys.CHIMANEW_LIB_FILTER_UNREAD] = TriStateFilter.OFF.name
            it[PreferencesKeys.CHIMANEW_LIB_FILTER_RATED] = TriStateFilter.OFF.name
            it[PreferencesKeys.CHIMANEW_LIB_FILTER_FAVORITE] = TriStateFilter.OFF.name
            it[PreferencesKeys.CHIMANEW_LIB_FILTER_MEDIA_TYPES] = emptySet()
            it[PreferencesKeys.CHIMANEW_LIB_FILTER_TRACKERS] = emptySet()
            it[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_INC] = emptySet()
            it[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_EXC] = emptySet()
            it[PreferencesKeys.LIB_FILTER_GROUPS_ONLY] = false
            it[PreferencesKeys.LIB_FILTER_LOCAL_EPUBS_ONLY] = false
        }
    }

    suspend fun setFilterGroupsOnly(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.LIB_FILTER_GROUPS_ONLY] = enabled }
    }

    suspend fun setFilterLocalEpubsOnly(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.LIB_FILTER_LOCAL_EPUBS_ONLY] = enabled }
    }

    val localBooksSettings: Flow<LocalBooksSettings> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.LOCAL_BOOKS_SETTINGS_JSON].orEmpty()
            val resolved = if (raw.isBlank()) LocalBooksSettings()
            else runCatching {
                kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
                    .decodeFromString<LocalBooksSettings>(raw)
            }.getOrDefault(LocalBooksSettings())
            cachedLocalBooksSettings = resolved
            resolved
        }
        .distinctUntilChanged()

    suspend fun updateLocalBooksSettings(transform: (LocalBooksSettings) -> LocalBooksSettings) {
        val codec = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
        context.dataStore.edit { prefs ->
            val raw = prefs[PreferencesKeys.LOCAL_BOOKS_SETTINGS_JSON].orEmpty()
            val current = if (raw.isBlank()) LocalBooksSettings()
            else runCatching { codec.decodeFromString<LocalBooksSettings>(raw) }.getOrDefault(LocalBooksSettings())
            val next = transform(current)
            cachedLocalBooksSettings = next
            prefs[PreferencesKeys.LOCAL_BOOKS_SETTINGS_JSON] = codec.encodeToString(LocalBooksSettings.serializer(), next)
        }
    }

    val chimanewBridgeSettings: Flow<ChimanewBridgeSettings> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.CHIMANEW_BRIDGE_SETTINGS_JSON].orEmpty()
            if (raw.isBlank()) ChimanewBridgeSettings()
            else runCatching {
                kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
                    .decodeFromString<ChimanewBridgeSettings>(raw)
            }.getOrDefault(ChimanewBridgeSettings())
        }
        .distinctUntilChanged()

    suspend fun updateChimanewBridgeSettings(transform: (ChimanewBridgeSettings) -> ChimanewBridgeSettings) {
        val codec = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
        context.dataStore.edit { prefs ->
            val raw = prefs[PreferencesKeys.CHIMANEW_BRIDGE_SETTINGS_JSON].orEmpty()
            val current = if (raw.isBlank()) ChimanewBridgeSettings()
            else runCatching { codec.decodeFromString<ChimanewBridgeSettings>(raw) }.getOrDefault(ChimanewBridgeSettings())
            val next = transform(current)
            prefs[PreferencesKeys.CHIMANEW_BRIDGE_SETTINGS_JSON] = codec.encodeToString(ChimanewBridgeSettings.serializer(), next)
        }
    }

    val catalogAddonsSettings: Flow<CatalogAddonsSettings> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.CATALOG_ADDONS_SETTINGS_JSON].orEmpty()
            if (raw.isBlank()) CatalogAddonsSettings()
            else runCatching {
                kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
                    .decodeFromString<CatalogAddonsSettings>(raw)
            }.getOrDefault(CatalogAddonsSettings())
        }
        .distinctUntilChanged()

    suspend fun updateCatalogAddonsSettings(transform: (CatalogAddonsSettings) -> CatalogAddonsSettings) {
        val codec = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
        context.dataStore.edit { prefs ->
            val raw = prefs[PreferencesKeys.CATALOG_ADDONS_SETTINGS_JSON].orEmpty()
            val current = if (raw.isBlank()) CatalogAddonsSettings()
            else runCatching { codec.decodeFromString<CatalogAddonsSettings>(raw) }.getOrDefault(CatalogAddonsSettings())
            val next = transform(current)
            prefs[PreferencesKeys.CATALOG_ADDONS_SETTINGS_JSON] = codec.encodeToString(CatalogAddonsSettings.serializer(), next)
        }
    }

    suspend fun setHomeAddonRailEnabled(railId: String, enabled: Boolean) {
        updateCatalogAddonsSettings { current ->
            val nextDisabled = if (enabled) {
                current.disabledHomeAddonRailIds - railId
            } else {
                current.disabledHomeAddonRailIds + railId
            }
            current.copy(disabledHomeAddonRailIds = nextDisabled)
        }
    }

    suspend fun setLibraryGroupCardStyle(style: LibraryGroupCardStyle) {
        context.dataStore.edit { it[PreferencesKeys.LIB_GROUP_CARD_STYLE] = style.name }
    }

    suspend fun setShowGroupMediumLabels(enabled: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.LIB_SHOW_GROUP_MEDIUM_LABELS] = enabled }
    }

    suspend fun setOpenedGroupGridView(isGrid: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.LIB_OPENED_GROUP_GRID_VIEW] = isGrid }
    }

    private val groupViewJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val groupGlobalDefaults: Flow<GroupViewSettings> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.GROUP_GLOBAL_DEFAULTS]
            val parsed = if (raw.isNullOrBlank()) {
                GroupViewSettings(
                    displayMode = if (prefs[PreferencesKeys.LIB_OPENED_GROUP_GRID_VIEW] == true) {
                        LibraryDisplayMode.COMFORTABLE_GRID.name
                    } else {
                        LibraryDisplayMode.LIST.name
                    },
                    showTypeBadge = prefs[PreferencesKeys.LIB_SHOW_GROUP_MEDIUM_LABELS] ?: false
                )
            } else {
                runCatching { groupViewJson.decodeFromString<GroupViewSettings>(raw) }
                    .getOrDefault(GroupViewSettings())
            }
            parsed.also { cachedGroupGlobalDefaults = it }
        }
        .distinctUntilChanged()

    val perGroupViewSettings: Flow<Map<Long, GroupViewSettings>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.PER_GROUP_VIEW_SETTINGS]
            val decoded = if (raw.isNullOrBlank()) {
                emptyMap()
            } else {
                runCatching {
                    groupViewJson.decodeFromString<Map<String, GroupViewSettings>>(raw)
                        .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v } }
                        .toMap()
                }.getOrDefault(emptyMap())
            }
            decoded.also { cachedPerGroupViewSettings = it }
        }
        .distinctUntilChanged()

    suspend fun updateGroupGlobalDefaults(transform: (GroupViewSettings) -> GroupViewSettings) {
        context.dataStore.edit { prefs ->
            val current = prefs[PreferencesKeys.GROUP_GLOBAL_DEFAULTS]?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { groupViewJson.decodeFromString<GroupViewSettings>(raw) }.getOrNull()
            } ?: cachedGroupGlobalDefaults
            val updated = transform(current)
            cachedGroupGlobalDefaults = updated
            prefs[PreferencesKeys.GROUP_GLOBAL_DEFAULTS] = groupViewJson.encodeToString(updated)
            prefs[PreferencesKeys.LIB_SHOW_GROUP_MEDIUM_LABELS] = updated.showTypeBadge
            prefs[PreferencesKeys.LIB_OPENED_GROUP_GRID_VIEW] = updated.displayMode != LibraryDisplayMode.LIST.name
        }
    }

    suspend fun applyGroupSettingsAsGlobalDefault(settings: GroupViewSettings) {
        val cleanDefault = settings.copy(
            selectedStatus = "ALL",
            filterStarted = TriStateFilter.OFF.name,
            filterCompleted = TriStateFilter.OFF.name,
            filterUnread = TriStateFilter.OFF.name,
            filterRated = TriStateFilter.OFF.name,
            filterFavorite = TriStateFilter.OFF.name,
            filterMediaTypes = emptySet(),
            filterTrackers = emptySet()
        )
        updateGroupGlobalDefaults { cleanDefault }
    }

    suspend fun updatePerGroupSettings(groupId: Long, transform: (GroupViewSettings) -> GroupViewSettings) {
        context.dataStore.edit { prefs ->
            val map = prefs[PreferencesKeys.PER_GROUP_VIEW_SETTINGS]?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { groupViewJson.decodeFromString<Map<String, GroupViewSettings>>(raw) }.getOrNull()
            }?.toMutableMap() ?: mutableMapOf()
            val key = groupId.toString()
            val base = map[key] ?: cachedPerGroupViewSettings[groupId] ?: cachedGroupGlobalDefaults
            val updated = transform(base)
            map[key] = updated
            prefs[PreferencesKeys.PER_GROUP_VIEW_SETTINGS] = groupViewJson.encodeToString(map)
        }
    }

    suspend fun resetPerGroupSettings(groupId: Long) {
        context.dataStore.edit { prefs ->
            val map = prefs[PreferencesKeys.PER_GROUP_VIEW_SETTINGS]?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { groupViewJson.decodeFromString<Map<String, GroupViewSettings>>(raw) }.getOrNull()
            }?.toMutableMap() ?: return@edit
            if (map.remove(groupId.toString()) != null) {
                prefs[PreferencesKeys.PER_GROUP_VIEW_SETTINGS] = groupViewJson.encodeToString(map)
            }
        }
    }

    val promptCategoriesOnAdd: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { (it[PreferencesKeys.PROMPT_CATEGORIES_ON_ADD] ?: true).also { v -> cachedPromptCategoriesOnAdd = v } }
        .distinctUntilChanged()

    suspend fun setPromptCategoriesOnAdd(enabled: Boolean) {
        cachedPromptCategoriesOnAdd = enabled
        context.dataStore.edit { it[PreferencesKeys.PROMPT_CATEGORIES_ON_ADD] = enabled }
    }

    val promptGroupOnAdd: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { (it[PreferencesKeys.PROMPT_GROUP_ON_ADD] ?: true).also { v -> cachedPromptGroupOnAdd = v } }
        .distinctUntilChanged()

    suspend fun setPromptGroupOnAdd(enabled: Boolean) {
        cachedPromptGroupOnAdd = enabled
        context.dataStore.edit { it[PreferencesKeys.PROMPT_GROUP_ON_ADD] = enabled }
    }

    val promptCategoriesInQueue: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { (it[PreferencesKeys.PROMPT_CATEGORIES_IN_QUEUE] ?: true).also { v -> cachedPromptCategoriesInQueue = v } }
        .distinctUntilChanged()

    suspend fun setPromptCategoriesInQueue(enabled: Boolean) {
        cachedPromptCategoriesInQueue = enabled
        context.dataStore.edit { it[PreferencesKeys.PROMPT_CATEGORIES_IN_QUEUE] = enabled }
    }

    val promptGroupInQueue: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { (it[PreferencesKeys.PROMPT_GROUP_IN_QUEUE] ?: true).also { v -> cachedPromptGroupInQueue = v } }
        .distinctUntilChanged()

    suspend fun setPromptGroupInQueue(enabled: Boolean) {
        cachedPromptGroupInQueue = enabled
        context.dataStore.edit { it[PreferencesKeys.PROMPT_GROUP_IN_QUEUE] = enabled }
    }

    val showHeroTitleLogos: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { (it[PreferencesKeys.SHOW_HERO_TITLE_LOGOS] ?: true).also { v -> cachedShowHeroTitleLogos = v } }
        .distinctUntilChanged()

    suspend fun setShowHeroTitleLogos(enabled: Boolean) {
        cachedShowHeroTitleLogos = enabled
        context.dataStore.edit { it[PreferencesKeys.SHOW_HERO_TITLE_LOGOS] = enabled }
    }

    val hasCompletedOnboarding: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { (it[PreferencesKeys.HAS_COMPLETED_ONBOARDING] ?: false).also { v -> cachedHasCompletedOnboarding = v } }
        .distinctUntilChanged()

    suspend fun setHasCompletedOnboarding(completed: Boolean) {
        cachedHasCompletedOnboarding = completed
        context.dataStore.edit { it[PreferencesKeys.HAS_COMPLETED_ONBOARDING] = completed }
    }

    val hasAcceptedDantotsuRules: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { (it[PreferencesKeys.HAS_ACCEPTED_DANTOTSU_RULES] ?: false).also { v -> cachedHasAcceptedDantotsuRules = v } }
        .distinctUntilChanged()

    suspend fun setHasAcceptedDantotsuRules(accepted: Boolean) {
        cachedHasAcceptedDantotsuRules = accepted
        context.dataStore.edit { it[PreferencesKeys.HAS_ACCEPTED_DANTOTSU_RULES] = accepted }
    }

    val hasSeenDiscordInvitePrompt: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { it[PreferencesKeys.HAS_SEEN_DISCORD_INVITE_PROMPT] ?: false }
        .distinctUntilChanged()

    suspend fun setHasSeenDiscordInvitePrompt(seen: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.HAS_SEEN_DISCORD_INVITE_PROMPT] = seen }
    }

    private fun parseEditionOrders(raw: String?): Map<String, List<Long>> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            Json { ignoreUnknownKeys = true }.decodeFromString<Map<String, List<Long>>>(raw)
        }.getOrDefault(emptyMap())
    }

    val crossMediumEditionOrders: Flow<Map<String, List<Long>>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { parseEditionOrders(it[PreferencesKeys.CROSS_MEDIUM_EDITION_ORDERS]) }
        .distinctUntilChanged()

    suspend fun updateCrossMediumEditionOrder(groupId: String, orderedMediaIds: List<Long>) {
        if (groupId.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = parseEditionOrders(prefs[PreferencesKeys.CROSS_MEDIUM_EDITION_ORDERS]).toMutableMap()
            if (orderedMediaIds.isEmpty()) current.remove(groupId) else current[groupId] = orderedMediaIds.distinct()
            prefs[PreferencesKeys.CROSS_MEDIUM_EDITION_ORDERS] = Json.encodeToString(current)
        }
    }

    suspend fun setMediaCategories(mediaId: Long, categoryIds: Set<Long>) {
        if (mediaId <= 0L) return
        context.dataStore.edit { prefs ->
            val current = parseCategoryAssignments(prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS]).toMutableMap()
            if (categoryIds.isEmpty()) current.remove(mediaId) else current[mediaId] = categoryIds
            prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS] = encodeCategoryAssignments(current)
        }
    }

    suspend fun setCategoriesForMediaBatch(mediaIds: Collection<Long>, categoryIds: Set<Long>) {
        if (mediaIds.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = parseCategoryAssignments(prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS]).toMutableMap()
            for (mediaId in mediaIds) {
                if (mediaId <= 0L) continue
                if (categoryIds.isEmpty()) current.remove(mediaId) else current[mediaId] = categoryIds
            }
            prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS] = encodeCategoryAssignments(current)
        }
    }

    suspend fun assignCategoriesToMediaBatch(
        mediaIds: Collection<Long>,
        addIds: Set<Long>,
        removeIds: Set<Long>
    ) {
        if (mediaIds.isEmpty() || (addIds.isEmpty() && removeIds.isEmpty())) return
        context.dataStore.edit { prefs ->
            val current = parseCategoryAssignments(prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS]).toMutableMap()
            for (mediaId in mediaIds) {
                if (mediaId <= 0L) continue
                val next = ((current[mediaId].orEmpty() - removeIds) + addIds)
                if (next.isEmpty()) current.remove(mediaId) else current[mediaId] = next
            }
            prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS] = encodeCategoryAssignments(current)
        }
    }

    suspend fun removeCategoryFromAllMedia(categoryId: Long) {
        context.dataStore.edit { prefs ->
            val current = parseCategoryAssignments(prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS])
                .mapValues { (_, cats) -> cats - categoryId }
                .filterValues { it.isNotEmpty() }
            prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS] = encodeCategoryAssignments(current)
            val inc = (prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_INC] ?: emptySet()) - categoryId.toString()
            val exc = (prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_EXC] ?: emptySet()) - categoryId.toString()
            val heroCats = (prefs[PreferencesKeys.HOME_HERO_CUSTOM_CATEGORY_IDS] ?: emptySet()) - categoryId.toString()
            prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_INC] = inc
            prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_EXC] = exc
            prefs[PreferencesKeys.HOME_HERO_CUSTOM_CATEGORY_IDS] = heroCats
            if (prefs[PreferencesKeys.CHIMANEW_LIB_DEFAULT_CATEGORY_ID] == categoryId) {
                prefs.remove(PreferencesKeys.CHIMANEW_LIB_DEFAULT_CATEGORY_ID)
            }
        }
    }

    val vnSpoilerLevel: Flow<VnSpoilerLevel> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            VnSpoilerLevel.fromLevel(prefs[PreferencesKeys.VN_SPOILER_LEVEL])
        }

    suspend fun updateVnSpoilerLevel(level: VnSpoilerLevel) {
        cachedVnSpoilerLevel = level
        context.dataStore.edit { it[PreferencesKeys.VN_SPOILER_LEVEL] = level.level }
    }

    val vnNsfwFilterMode: Flow<VnNsfwFilterMode> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            VnNsfwFilterMode.fromName(prefs[PreferencesKeys.VN_NSFW_FILTER_MODE])
        }

    suspend fun updateVnNsfwFilterMode(mode: VnNsfwFilterMode) {
        cachedVnNsfwFilterMode = mode
        context.dataStore.edit { it[PreferencesKeys.VN_NSFW_FILTER_MODE] = mode.name }
    }

    val fanfictionEnabled: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[PreferencesKeys.FANFICTION_ENABLED] ?: true }
        .distinctUntilChanged()

    suspend fun updateFanfictionEnabled(enabled: Boolean) {
        setMediaTabHidden(MediaTabKey.FANFICTION, !enabled)
    }

    val fanficNsfwFilterMode: Flow<VnNsfwFilterMode> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            VnNsfwFilterMode.fromName(prefs[PreferencesKeys.FANFIC_NSFW_FILTER_MODE])
        }
        .distinctUntilChanged()

    suspend fun updateFanficNsfwFilterMode(mode: VnNsfwFilterMode) {
        cachedFanficNsfwFilterMode = mode
        context.dataStore.edit { it[PreferencesKeys.FANFIC_NSFW_FILTER_MODE] = mode.name }
    }

    val universalHeroBannerBlur: Flow<HeroBannerBlurLevel> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> HeroBannerBlurLevel.fromName(prefs[PreferencesKeys.UNIVERSAL_HERO_BANNER_BLUR]) }
        .distinctUntilChanged()

    val categoryHeroBannerBlurOverrides: Flow<Map<String, HeroBannerBlurLevel>> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> HeroBannerBlurLevel.parseOverrides(prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES]) }
        .distinctUntilChanged()

    suspend fun updateUniversalHeroBannerBlur(level: HeroBannerBlurLevel) {
        context.dataStore.edit { it[PreferencesKeys.UNIVERSAL_HERO_BANNER_BLUR] = level.name }
    }

    suspend fun updateCategoryHeroBannerBlurOverride(type: MediaType, level: HeroBannerBlurLevel?) {
        context.dataStore.edit { prefs ->
            val current = HeroBannerBlurLevel.parseOverrides(prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES]).toMutableMap()
            if (level == null) {
                current.remove(type.name)
            } else {
                current[type.name] = level
            }
            prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES] = HeroBannerBlurLevel.encodeOverrides(current)
        }
    }

    suspend fun clearAllCategoryHeroBannerBlurOverrides() {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES] = ""
        }
    }

    private val heroRatingsJson = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    val heroMultiRatingsCache: Flow<Map<String, CachedMultiRatings>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.HERO_MULTI_RATINGS_CACHE]
            if (raw.isNullOrBlank()) emptyMap()
            else try {
                heroRatingsJson.decodeFromString<Map<String, CachedMultiRatings>>(raw)
            } catch (_: Exception) {
                emptyMap()
            }
        }
        .distinctUntilChanged()

    val heroClearLogoCache: Flow<Map<String, String>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.HERO_CLEAR_LOGO_CACHE]
            val parsed = if (raw.isNullOrBlank()) emptyMap()
            else try {
                heroRatingsJson.decodeFromString<Map<String, String>>(raw)
            } catch (_: Exception) {
                emptyMap()
            }
            cachedHeroClearLogos = parsed
            parsed
        }
        .distinctUntilChanged()

    suspend fun putHeroClearLogo(key: String, url: String) {
        if (key.isBlank() || url.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = prefs[PreferencesKeys.HERO_CLEAR_LOGO_CACHE]
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { heroRatingsJson.decodeFromString<Map<String, String>>(it) }.getOrNull() }
                ?.toMutableMap()
                ?: mutableMapOf()
            if (current[key] == url) return@edit
            current[key] = url
            val trimmed = if (current.size > 200) {
                current.entries.drop(current.size - 200).associate { it.key to it.value }
            } else current
            cachedHeroClearLogos = trimmed
            prefs[PreferencesKeys.HERO_CLEAR_LOGO_CACHE] = heroRatingsJson.encodeToString(trimmed)
        }
    }

    suspend fun mergeCachedMultiRatings(key: String, incoming: CachedMultiRatings) {
        if (key.isBlank() || !incoming.hasAnyScore()) return
        val stamped = if (incoming.updatedAtMs > 0L) incoming else incoming.copy(updatedAtMs = System.currentTimeMillis())
        context.dataStore.edit { prefs ->
            val current = prefs[PreferencesKeys.HERO_MULTI_RATINGS_CACHE]
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { heroRatingsJson.decodeFromString<Map<String, CachedMultiRatings>>(it) }.getOrNull() }
                ?.toMutableMap()
                ?: mutableMapOf()
            val merged = current[key]?.mergeWith(stamped) ?: stamped
            current[key] = merged
            val trimmed = if (current.size > 250) {
                current.entries
                    .sortedByDescending { it.value.updatedAtMs }
                    .take(250)
                    .associate { it.key to it.value }
            } else {
                current
            }
            prefs[PreferencesKeys.HERO_MULTI_RATINGS_CACHE] = heroRatingsJson.encodeToString(trimmed)
        }
    }

    val performanceSettings: Flow<PerformanceSettings> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            // Zero-downside optimizations are always active automatically:
            // autoPauseBlurOnScroll = true, downsampleGridCovers = true,
            // prefetchAdjacentTabs = false (limit offscreen tabs), hardwareBitmaps = true.
            val perfMode = prefs[PreferencesKeys.PERF_MODE_ENABLED] ?: false
            val resolved = PerformanceSettings(
                performanceModeEnabled = perfMode,
                liveNavBarBlur = if (perfMode) false else (prefs[PreferencesKeys.PERF_LIVE_NAV_BLUR] ?: true),
                autoPauseBlurOnScroll = true,
                downsampleGridCovers = true,
                disableCardDepthEffects = if (perfMode) true else (prefs[PreferencesKeys.PERF_DISABLE_CARD_DEPTH] ?: false),
                disableCardAnimations = if (perfMode) true else (prefs[PreferencesKeys.PERF_DISABLE_CARD_ANIMS] ?: false),
                prefetchAdjacentTabs = false,
                hardwareBitmaps = true,
                autoPreCacheLibraryCovers = prefs[PreferencesKeys.PERF_AUTO_PRECACHE_LIBRARY_COVERS] ?: true
            )
            cachedPerformanceSettings = resolved
            resolved
        }
        .distinctUntilChanged()

    suspend fun setPerformanceModeEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.PERF_MODE_ENABLED] = enabled
            if (enabled) {
                prefs[PreferencesKeys.PERF_LIVE_NAV_BLUR] = false
                prefs[PreferencesKeys.PERF_DISABLE_CARD_DEPTH] = true
                prefs[PreferencesKeys.PERF_DISABLE_CARD_ANIMS] = true
            } else {
                prefs[PreferencesKeys.PERF_LIVE_NAV_BLUR] = true
                prefs[PreferencesKeys.PERF_DISABLE_CARD_DEPTH] = false
                prefs[PreferencesKeys.PERF_DISABLE_CARD_ANIMS] = false
            }
        }
    }

    suspend fun setPerformanceOption(key: String, enabled: Boolean) {
        context.dataStore.edit { prefs ->
            when (key.uppercase()) {
                "LIVE_BLUR" -> prefs[PreferencesKeys.PERF_LIVE_NAV_BLUR] = enabled
                "DISABLE_CARD_DEPTH" -> prefs[PreferencesKeys.PERF_DISABLE_CARD_DEPTH] = enabled
                "DISABLE_ANIMS" -> prefs[PreferencesKeys.PERF_DISABLE_CARD_ANIMS] = enabled
                "AUTO_PRECACHE_COVERS" -> prefs[PreferencesKeys.PERF_AUTO_PRECACHE_LIBRARY_COVERS] = enabled
            }
            val liveBlur = prefs[PreferencesKeys.PERF_LIVE_NAV_BLUR] ?: true
            val noDepth = prefs[PreferencesKeys.PERF_DISABLE_CARD_DEPTH] ?: false
            val noAnims = prefs[PreferencesKeys.PERF_DISABLE_CARD_ANIMS] ?: false
            prefs[PreferencesKeys.PERF_MODE_ENABLED] = !liveBlur && noDepth && noAnims
        }
    }

    suspend fun resetPerformanceSettings() {
        context.dataStore.edit { prefs ->
            prefs.remove(PreferencesKeys.PERF_MODE_ENABLED)
            prefs.remove(PreferencesKeys.PERF_LIVE_NAV_BLUR)
            prefs.remove(PreferencesKeys.PERF_AUTO_PAUSE_BLUR_SCROLL)
            prefs.remove(PreferencesKeys.PERF_DOWNSAMPLE_GRID_COVERS)
            prefs.remove(PreferencesKeys.PERF_DISABLE_CARD_DEPTH)
            prefs.remove(PreferencesKeys.PERF_DISABLE_CARD_ANIMS)
            prefs.remove(PreferencesKeys.PERF_PREFETCH_ADJACENT_TABS)
            prefs.remove(PreferencesKeys.PERF_HARDWARE_BITMAPS)
            prefs.remove(PreferencesKeys.PERF_AUTO_PRECACHE_LIBRARY_COVERS)
        }
    }

    private fun decodeMediaTabTokens(tokens: Iterable<String>): List<MediaTabKey> =
        tokens.flatMap { raw ->
            when (raw.trim().uppercase()) {
                "", "ALL" -> emptyList()
                "NOVEL" -> listOf(MediaTabKey.LIGHT_NOVEL, MediaTabKey.WEB_NOVEL)
                else -> listOfNotNull(runCatching { MediaTabKey.valueOf(raw.trim().uppercase()) }.getOrNull())
            }
        }

    val mediaCategoryPrefs: Flow<MediaCategoryPrefs> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val savedOrder = prefs[PreferencesKeys.MEDIA_TYPE_ORDER]
                ?.split(",")
                ?.let(::decodeMediaTabTokens)
                ?.distinct()
                .orEmpty()
            val fullOrder = buildList {
                addAll(savedOrder)
                DEFAULT_MEDIA_TAB_ORDER.forEach { tab -> if (tab !in this) add(tab) }
            }
            val savedHidden = prefs[PreferencesKeys.HIDDEN_MEDIA_TYPES]
                ?.let(::decodeMediaTabTokens)
                ?.toMutableSet()
                ?: mutableSetOf()
            if (prefs[PreferencesKeys.FANFICTION_ENABLED] == false) {
                savedHidden.add(MediaTabKey.FANFICTION)
            }
            // Never allow all categories to be hidden at once
            if (savedHidden.size >= fullOrder.size) {
                savedHidden.remove(fullOrder.first())
            }
            MediaCategoryPrefs(orderedTabs = fullOrder, hiddenTabs = savedHidden)
                .also { cachedMediaCategoryPrefs = it }
        }
        .distinctUntilChanged()

    suspend fun updateMediaTabOrder(order: List<MediaTabKey>) {
        val clean = buildList {
            order.distinct().forEach { add(it) }
            DEFAULT_MEDIA_TAB_ORDER.forEach { if (it !in this) add(it) }
        }
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.MEDIA_TYPE_ORDER] = clean.joinToString(",") { it.name }
        }
    }

    suspend fun setMediaTabHidden(tab: MediaTabKey, hidden: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[PreferencesKeys.HIDDEN_MEDIA_TYPES]
                ?.let(::decodeMediaTabTokens)
                ?.toMutableSet()
                ?: mutableSetOf()
            if (prefs[PreferencesKeys.FANFICTION_ENABLED] == false) {
                current.add(MediaTabKey.FANFICTION)
            }
            if (hidden) {
                // Keep at least 1 category visible
                if (current.size < DEFAULT_MEDIA_TAB_ORDER.size - 1) {
                    current.add(tab)
                }
            } else {
                current.remove(tab)
            }
            prefs[PreferencesKeys.HIDDEN_MEDIA_TYPES] = current.map { it.name }.toSet()
            if (tab == MediaTabKey.FANFICTION) {
                prefs[PreferencesKeys.FANFICTION_ENABLED] = !hidden
            }
        }
    }

    suspend fun updateMediaTypeOrder(order: List<MediaType>) {
        val tabs = order.filter { it != MediaType.ALL }.distinct().flatMap { mt ->
            if (mt == MediaType.NOVEL) listOf(MediaTabKey.LIGHT_NOVEL, MediaTabKey.WEB_NOVEL)
            else listOfNotNull(MediaTabKey.entries.firstOrNull { it.mediaType == mt })
        }
        updateMediaTabOrder(tabs)
    }

    suspend fun setMediaTypeHidden(type: MediaType, hidden: Boolean) {
        if (type == MediaType.ALL) return
        MediaTabKey.entries.filter { it.mediaType == type }.forEach { tab ->
            setMediaTabHidden(tab, hidden)
        }
    }

    suspend fun resetMediaCategoryPrefs() {
        context.dataStore.edit { prefs ->
            prefs.remove(PreferencesKeys.MEDIA_TYPE_ORDER)
            prefs.remove(PreferencesKeys.HIDDEN_MEDIA_TYPES)
            prefs[PreferencesKeys.FANFICTION_ENABLED] = true
        }
    }

    val watchProviderRegion: Flow<String> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            (prefs[PreferencesKeys.WATCH_PROVIDER_REGION]?.trim()?.uppercase()?.ifBlank { "AUTO" } ?: "AUTO")
                .also { cachedWatchProviderRegion = it }
        }
        .distinctUntilChanged()

    suspend fun setWatchProviderRegion(regionCode: String) {
        val clean = regionCode.trim().uppercase().ifBlank { "AUTO" }
        cachedWatchProviderRegion = clean
        context.dataStore.edit { it[PreferencesKeys.WATCH_PROVIDER_REGION] = clean }
    }

    val releaseAlertSettings: Flow<ReleaseAlertSettings> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            ReleaseAlertSettings(
                enabled = prefs[PreferencesKeys.ALERT_ENABLED] ?: false,
                discordWebhookUrl = prefs[PreferencesKeys.ALERT_DISCORD_WEBHOOK].orEmpty(),
                telegramBotToken = prefs[PreferencesKeys.ALERT_TELEGRAM_BOT].orEmpty(),
                telegramChatId = prefs[PreferencesKeys.ALERT_TELEGRAM_CHAT_ID].orEmpty(),
                currentlyTrackingOnly = prefs[PreferencesKeys.ALERT_TRACKING_ONLY] ?: true,
                includeArtwork = prefs[PreferencesKeys.ALERT_INCLUDE_ART] ?: true,
                notifiedKeys = prefs[PreferencesKeys.ALERT_NOTIFIED_KEYS] ?: emptySet(),
                enabledMediaTypes = prefs[PreferencesKeys.ALERT_ENABLED_MEDIA_TYPES] ?: DEFAULT_ALERT_MEDIA_TYPES
            )
        }
        .distinctUntilChanged()

    suspend fun updateReleaseAlertSettings(
        enabled: Boolean? = null,
        discordWebhookUrl: String? = null,
        telegramBotToken: String? = null,
        telegramChatId: String? = null,
        currentlyTrackingOnly: Boolean? = null,
        includeArtwork: Boolean? = null,
        enabledMediaTypes: Set<String>? = null
    ) {
        context.dataStore.edit { prefs ->
            enabled?.let { prefs[PreferencesKeys.ALERT_ENABLED] = it }
            discordWebhookUrl?.let { prefs[PreferencesKeys.ALERT_DISCORD_WEBHOOK] = it.trim() }
            telegramBotToken?.let { prefs[PreferencesKeys.ALERT_TELEGRAM_BOT] = it.trim() }
            telegramChatId?.let { prefs[PreferencesKeys.ALERT_TELEGRAM_CHAT_ID] = it.trim() }
            currentlyTrackingOnly?.let { prefs[PreferencesKeys.ALERT_TRACKING_ONLY] = it }
            includeArtwork?.let { prefs[PreferencesKeys.ALERT_INCLUDE_ART] = it }
            enabledMediaTypes?.let { prefs[PreferencesKeys.ALERT_ENABLED_MEDIA_TYPES] = it }
        }
    }

    val calendarHideDroppedAndOnHold: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[PreferencesKeys.CALENDAR_HIDE_DROPPED_ON_HOLD] ?: false }
        .distinctUntilChanged()

    suspend fun setCalendarHideDroppedAndOnHold(hide: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.CALENDAR_HIDE_DROPPED_ON_HOLD] = hide
        }
    }

    val mdblistTrackerEnabled: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val enabled = prefs[PreferencesKeys.MDBLIST_TRACKER_ENABLED] ?: false
            cachedMdblistTrackerEnabled = enabled
            enabled
        }
        .distinctUntilChanged()

    suspend fun setMdblistTrackerEnabled(enabled: Boolean) {
        cachedMdblistTrackerEnabled = enabled
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.MDBLIST_TRACKER_ENABLED] = enabled
        }
    }

    val localEpubFilterByMoonShelf: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[PreferencesKeys.LOCAL_EPUB_FILTER_BY_MOON_SHELF] ?: false }
        .distinctUntilChanged()

    suspend fun setLocalEpubFilterByMoonShelf(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.LOCAL_EPUB_FILTER_BY_MOON_SHELF] = enabled
        }
    }

    suspend fun saveLastHeroSnapshot(bannerUrl: String?, logoUrl: String?) {
        val cleanBanner = bannerUrl?.trim().orEmpty()
        val cleanLogo = logoUrl?.trim().orEmpty()
        if (cleanBanner == cachedLastHeroBannerUrl && cleanLogo == cachedLastHeroLogoUrl) return
        if (cleanBanner.isNotBlank()) cachedLastHeroBannerUrl = cleanBanner
        if (cleanLogo.isNotBlank()) cachedLastHeroLogoUrl = cleanLogo
        context.dataStore.edit { prefs ->
            if (cleanBanner.isNotBlank()) prefs[PreferencesKeys.LAST_HERO_BANNER_URL] = cleanBanner
            if (cleanLogo.isNotBlank()) prefs[PreferencesKeys.LAST_HERO_LOGO_URL] = cleanLogo
        }
    }

    suspend fun clearHeroClearLogos() {
        cachedHeroClearLogos = emptyMap()
        cachedLastHeroLogoUrl = ""
        context.dataStore.edit { prefs ->
            prefs.remove(PreferencesKeys.HERO_CLEAR_LOGO_CACHE)
            prefs.remove(PreferencesKeys.LAST_HERO_LOGO_URL)
        }
    }

    private val prefJson = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun removeHeroClearLogoKeys(keys: Collection<String>) {
        if (keys.isEmpty()) return
        val keySet = keys.toSet()
        cachedHeroClearLogos = cachedHeroClearLogos - keySet
        context.dataStore.edit { prefs ->
            val raw = prefs[PreferencesKeys.HERO_CLEAR_LOGO_CACHE] ?: return@edit
            val decoded = runCatching { prefJson.decodeFromString<Map<String, String>>(raw) }.getOrNull() ?: return@edit
            val updated = decoded - keySet
            cachedHeroClearLogos = updated
            if (updated.isEmpty()) prefs.remove(PreferencesKeys.HERO_CLEAR_LOGO_CACHE)
            else prefs[PreferencesKeys.HERO_CLEAR_LOGO_CACHE] = prefJson.encodeToString(updated)
        }
    }

    suspend fun removeHeroMultiRatingKeys(keys: Collection<String>) {
        if (keys.isEmpty()) return
        val keySet = keys.toSet()
        context.dataStore.edit { prefs ->
            val raw = prefs[PreferencesKeys.HERO_MULTI_RATINGS_CACHE] ?: return@edit
            val decoded = runCatching { heroRatingsJson.decodeFromString<Map<String, CachedMultiRatings>>(raw) }.getOrNull() ?: return@edit
            val updated = decoded - keySet
            if (updated.isEmpty()) prefs.remove(PreferencesKeys.HERO_MULTI_RATINGS_CACHE)
            else prefs[PreferencesKeys.HERO_MULTI_RATINGS_CACHE] = heroRatingsJson.encodeToString(updated)
        }
    }

    val homeUnifiedShelfOrder: Flow<List<String>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.HOME_UNIFIED_SHELF_ORDER]
            val parsed = if (raw.isNullOrBlank()) emptyList()
            else runCatching { prefJson.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
            cachedHomeUnifiedShelfOrder = parsed
            parsed
        }

    suspend fun setHomeUnifiedShelfOrder(ids: List<String>) {
        val clean = ids.distinct()
        cachedHomeUnifiedShelfOrder = clean
        context.dataStore.edit { prefs ->
            if (clean.isEmpty()) prefs.remove(PreferencesKeys.HOME_UNIFIED_SHELF_ORDER)
            else prefs[PreferencesKeys.HOME_UNIFIED_SHELF_ORDER] = prefJson.encodeToString(clean)
        }
    }

    val perTabLibraryFilters: Flow<Map<String, CategoryLibraryFilterState>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON]
            val parsed = if (raw.isNullOrBlank()) emptyMap()
            else runCatching { prefJson.decodeFromString<Map<String, CategoryLibraryFilterState>>(raw) }.getOrDefault(emptyMap())
            cachedPerTabLibraryFilters = parsed
            parsed
        }

    suspend fun updateTabLibraryFilter(
        tabKey: String,
        transform: (CategoryLibraryFilterState) -> CategoryLibraryFilterState
    ) {
        val curMap = cachedPerTabLibraryFilters.toMutableMap()
        val nextState = transform(curMap[tabKey] ?: CategoryLibraryFilterState())
        curMap[tabKey] = nextState
        cachedPerTabLibraryFilters = curMap.toMap()
        context.dataStore.edit { prefs ->
            val existing = prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON]?.let {
                runCatching { prefJson.decodeFromString<Map<String, CategoryLibraryFilterState>>(it) }.getOrNull()
            }.orEmpty().toMutableMap()
            existing[tabKey] = transform(existing[tabKey] ?: CategoryLibraryFilterState())
            cachedPerTabLibraryFilters = existing.toMap()
            prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON] = prefJson.encodeToString(existing)
        }
    }

    suspend fun resetTabLibraryFilter(tabKey: String) {
        val curMap = cachedPerTabLibraryFilters.toMutableMap()
        curMap.remove(tabKey)
        cachedPerTabLibraryFilters = curMap.toMap()
        context.dataStore.edit { prefs ->
            val existing = prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON]?.let {
                runCatching { prefJson.decodeFromString<Map<String, CategoryLibraryFilterState>>(it) }.getOrNull()
            }.orEmpty().toMutableMap()
            existing.remove(tabKey)
            cachedPerTabLibraryFilters = existing.toMap()
            if (existing.isEmpty()) prefs.remove(PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON)
            else prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON] = prefJson.encodeToString(existing)
        }
    }

    suspend fun updateAllTabsLibraryFilter(
        tabKeys: Collection<String>,
        transform: (CategoryLibraryFilterState) -> CategoryLibraryFilterState
    ) {
        if (tabKeys.isEmpty()) return
        val curMap = cachedPerTabLibraryFilters.toMutableMap()
        tabKeys.forEach { k -> curMap[k] = transform(curMap[k] ?: CategoryLibraryFilterState()) }
        cachedPerTabLibraryFilters = curMap.toMap()
        context.dataStore.edit { prefs ->
            val existing = prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON]?.let {
                runCatching { prefJson.decodeFromString<Map<String, CategoryLibraryFilterState>>(it) }.getOrNull()
            }.orEmpty().toMutableMap()
            tabKeys.forEach { k -> existing[k] = transform(existing[k] ?: CategoryLibraryFilterState()) }
            cachedPerTabLibraryFilters = existing.toMap()
            prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON] = prefJson.encodeToString(existing)
        }
    }

    suspend fun resetAllTabsLibraryFilters() {
        cachedPerTabLibraryFilters = emptyMap()
        context.dataStore.edit { prefs ->
            prefs.remove(PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON)
        }
    }

    val hideUnratedPosterRatings: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val v = prefs[PreferencesKeys.HIDE_UNRATED_POSTER_RATINGS] ?: false
            cachedHideUnratedPosterRatings = v
            v
        }

    suspend fun setHideUnratedPosterRatings(hide: Boolean) {
        cachedHideUnratedPosterRatings = hide
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.HIDE_UNRATED_POSTER_RATINGS] = hide
        }
    }

    val hideUserPosterRatings: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val v = prefs[PreferencesKeys.HIDE_USER_POSTER_RATINGS] ?: false
            cachedHideUserPosterRatings = v
            v
        }

    suspend fun setHideUserPosterRatings(hide: Boolean) {
        cachedHideUserPosterRatings = hide
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.HIDE_USER_POSTER_RATINGS] = hide
        }
    }

    val unboundTrackerKeys: Flow<Map<Long, Set<String>>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.UNBOUND_TRACKER_KEYS_JSON]
            val parsed: Map<Long, Set<String>> = if (raw.isNullOrBlank()) {
                emptyMap()
            } else {
                runCatching {
                    prefJson.decodeFromString<Map<String, List<String>>>(raw)
                        .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v.map { it.uppercase() }.toSet() } }
                        .toMap()
                }.getOrDefault(emptyMap())
            }
            cachedUnboundTrackerKeys = parsed
            parsed
        }

    private suspend fun mutateUnboundTrackerKeys(transform: (MutableMap<Long, Set<String>>) -> Unit) {
        val mem = cachedUnboundTrackerKeys.toMutableMap()
        transform(mem)
        cachedUnboundTrackerKeys = mem.toMap()
        context.dataStore.edit { prefs ->
            val existing = prefs[PreferencesKeys.UNBOUND_TRACKER_KEYS_JSON]?.let { raw ->
                runCatching {
                    prefJson.decodeFromString<Map<String, List<String>>>(raw)
                        .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v.map { it.uppercase() }.toSet() } }
                        .toMap()
                }.getOrNull()
            }.orEmpty().toMutableMap()
            transform(existing)
            cachedUnboundTrackerKeys = existing.toMap()
            if (existing.isEmpty()) {
                prefs.remove(PreferencesKeys.UNBOUND_TRACKER_KEYS_JSON)
            } else {
                val encoded = existing.mapKeys { it.key.toString() }.mapValues { it.value.toList() }
                prefs[PreferencesKeys.UNBOUND_TRACKER_KEYS_JSON] = prefJson.encodeToString(encoded)
            }
        }
    }

    suspend fun markAllTrackersUnbound(mediaId: Long) {
        if (mediaId <= 0L) return
        mutateUnboundTrackerKeys { map -> map[mediaId] = setOf("*") }
    }

    suspend fun markAllLibraryTrackersUnbound(mediaIds: Collection<Long>) {
        val valid = mediaIds.filter { it > 0L }
        if (valid.isEmpty()) return
        mutateUnboundTrackerKeys { map -> valid.forEach { id -> map[id] = setOf("*") } }
    }

    suspend fun markTrackerUnbound(mediaId: Long, trackerKey: String) {
        if (mediaId <= 0L) return
        val key = trackerKey.trim().uppercase()
        if (key.isBlank()) return
        mutateUnboundTrackerKeys { map ->
            val cur = map[mediaId].orEmpty()
            if ("*" !in cur) map[mediaId] = cur + key
        }
    }

    suspend fun markTrackerManuallyBound(mediaId: Long, trackerKey: String) {
        if (mediaId <= 0L) return
        val key = trackerKey.trim().uppercase()
        if (key.isBlank()) return
        mutateUnboundTrackerKeys { map ->
            val cur = map[mediaId] ?: return@mutateUnboundTrackerKeys
            val next = if ("*" in cur) {
                ALL_TRACKER_SYNC_KEYS - key
            } else {
                cur - key
            }
            if (next.isEmpty()) map.remove(mediaId) else map[mediaId] = next
        }
    }

    val readerThemeSettings: Flow<ReaderThemeSettings> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.READER_THEME_SETTINGS_JSON]
            val rawParsed = if (raw.isNullOrBlank()) {
                ReaderThemeSettings()
            } else {
                runCatching { prefJson.decodeFromString<ReaderThemeSettings>(raw) }
                    .getOrDefault(ReaderThemeSettings())
            }
            val parsed = if (!rawParsed.ttsVoiceMigratedV2 &&
                rawParsed.ttsEdgeVoiceName == "en-US-AndrewMultilingualNeural"
            ) {
                rawParsed.copy(
                    ttsEdgeVoiceName = "en-US-AndrewNeural",
                    ttsEdgeVoiceDisplay = "Andrew (US)",
                    ttsFavoriteVoices = listOf(
                        "en-US-AndrewNeural",
                        "en-US-AndrewMultilingualNeural",
                        "en-US-AvaNeural",
                        "en-US-GuyNeural"
                    ),
                    ttsVoiceMigratedV2 = true
                )
            } else {
                rawParsed
            }
            cachedReaderThemeSettings = parsed
            parsed
        }

    suspend fun updateReaderThemeSettings(transform: (ReaderThemeSettings) -> ReaderThemeSettings) {
        val nextMem = transform(cachedReaderThemeSettings)
        cachedReaderThemeSettings = nextMem
        context.dataStore.edit { prefs ->
            val current = prefs[PreferencesKeys.READER_THEME_SETTINGS_JSON]?.let { raw ->
                runCatching { prefJson.decodeFromString<ReaderThemeSettings>(raw) }.getOrNull()
            } ?: ReaderThemeSettings()
            val updated = transform(current)
            cachedReaderThemeSettings = updated
            prefs[PreferencesKeys.READER_THEME_SETTINGS_JSON] = prefJson.encodeToString(updated)
        }
    }

    suspend fun setReaderThemeSettings(next: ReaderThemeSettings) {
        updateReaderThemeSettings { next.copy(ttsVoiceMigratedV2 = true) }
    }

    val combineBooksAndNovels: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[PreferencesKeys.COMBINE_BOOKS_AND_NOVELS] ?: false }
        .onEach { cachedCombineBooksAndNovels = it }

    suspend fun setCombineBooksAndNovels(enabled: Boolean) {
        cachedCombineBooksAndNovels = enabled
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.COMBINE_BOOKS_AND_NOVELS] = enabled
        }
    }

    val readerSearchHistory: Flow<List<String>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.READER_SEARCH_HISTORY_JSON]
            if (raw.isNullOrBlank()) emptyList()
            else runCatching { prefJson.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
        }

    suspend fun addReaderSearchQuery(query: String) {
        val clean = query.trim()
        if (clean.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = prefs[PreferencesKeys.READER_SEARCH_HISTORY_JSON]?.let { raw ->
                runCatching { prefJson.decodeFromString<List<String>>(raw) }.getOrNull()
            }.orEmpty()
            val updated = (listOf(clean) + current.filterNot { it.equals(clean, ignoreCase = true) }).take(50)
            prefs[PreferencesKeys.READER_SEARCH_HISTORY_JSON] = prefJson.encodeToString(updated)
        }
    }

    suspend fun removeReaderSearchQuery(query: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[PreferencesKeys.READER_SEARCH_HISTORY_JSON]?.let { raw ->
                runCatching { prefJson.decodeFromString<List<String>>(raw) }.getOrNull()
            }.orEmpty()
            val updated = current.filterNot { it == query }
            if (updated.isEmpty()) prefs.remove(PreferencesKeys.READER_SEARCH_HISTORY_JSON)
            else prefs[PreferencesKeys.READER_SEARCH_HISTORY_JSON] = prefJson.encodeToString(updated)
        }
    }

    suspend fun clearReaderSearchHistory() {
        context.dataStore.edit { prefs ->
            prefs.remove(PreferencesKeys.READER_SEARCH_HISTORY_JSON)
        }
    }

    val importedBackupBookKeys: Flow<Set<String>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.IMPORTED_BACKUP_BOOK_KEYS_JSON]
            if (raw.isNullOrBlank()) emptySet()
            else runCatching { prefJson.decodeFromString<List<String>>(raw).toSet() }.getOrDefault(emptySet())
        }

    suspend fun setImportedBackupBookKeys(keys: Set<String>) {
        context.dataStore.edit { prefs ->
            if (keys.isEmpty()) prefs.remove(PreferencesKeys.IMPORTED_BACKUP_BOOK_KEYS_JSON)
            else prefs[PreferencesKeys.IMPORTED_BACKUP_BOOK_KEYS_JSON] = prefJson.encodeToString(keys.toList())
        }
    }

    val noCoverEpubSentinels: Flow<Set<String>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[PreferencesKeys.NO_COVER_EPUB_SENTINELS].orEmpty() }

    suspend fun addNoCoverEpubSentinel(entry: String) {
        if (entry.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = prefs[PreferencesKeys.NO_COVER_EPUB_SENTINELS].orEmpty()
            if (entry !in current) {
                prefs[PreferencesKeys.NO_COVER_EPUB_SENTINELS] = current + entry
            }
        }
    }

    val pinnedMediaIds: Flow<Set<Long>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            prefs[PreferencesKeys.PINNED_MEDIA_IDS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        }
        .onEach { cachedPinnedMediaIds = it }

    val pinnedGroupIds: Flow<Set<Long>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            prefs[PreferencesKeys.PINNED_GROUP_IDS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        }
        .onEach { cachedPinnedGroupIds = it }

    val dismissedChimanewMangaIds: Flow<Set<Long>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            prefs[PreferencesKeys.DISMISSED_CHIMANEW_MANGA_IDS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        }

    suspend fun addDismissedChimanewMangaId(chimanewMangaId: Long) {
        if (chimanewMangaId <= 0L) return
        context.dataStore.edit { prefs ->
            val cur = prefs[PreferencesKeys.DISMISSED_CHIMANEW_MANGA_IDS].orEmpty()
            prefs[PreferencesKeys.DISMISSED_CHIMANEW_MANGA_IDS] = cur + chimanewMangaId.toString()
        }
    }

    val deletedReaderAnnotationKeys: Flow<Set<String>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[PreferencesKeys.DELETED_READER_ANNOTATION_KEYS].orEmpty() }
        .onEach { cachedDeletedReaderAnnotationKeys = it }

    private val audiobookJson = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val audiobookSettings: Flow<com.omnitrack.app.data.audiobook.AudiobookSettings> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.AUDIOBOOK_SETTINGS_JSON]
            if (raw.isNullOrBlank()) {
                com.omnitrack.app.data.audiobook.AudiobookSettings()
            } else {
                runCatching {
                    audiobookJson.decodeFromString(com.omnitrack.app.data.audiobook.AudiobookSettings.serializer(), raw)
                }.getOrDefault(com.omnitrack.app.data.audiobook.AudiobookSettings())
            }
        }
        .onEach { cachedAudiobookSettings = it }

    suspend fun setAudiobookSettings(settings: com.omnitrack.app.data.audiobook.AudiobookSettings) {
        cachedAudiobookSettings = settings
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.AUDIOBOOK_SETTINGS_JSON] =
                audiobookJson.encodeToString(com.omnitrack.app.data.audiobook.AudiobookSettings.serializer(), settings)
        }
    }

    suspend fun updateAudiobookSettings(
        transform: (com.omnitrack.app.data.audiobook.AudiobookSettings) -> com.omnitrack.app.data.audiobook.AudiobookSettings
    ) {
        val next = transform(cachedAudiobookSettings)
        setAudiobookSettings(next)
    }

    suspend fun addDeletedReaderAnnotationKeys(keys: Collection<String>) {
        val clean = keys.map { it.trim() }.filter { it.isNotBlank() }
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            val merged = (prefs[PreferencesKeys.DELETED_READER_ANNOTATION_KEYS].orEmpty() + clean)
            val capped = if (merged.size > 2000) merged.drop(merged.size - 2000).toSet() else merged
            cachedDeletedReaderAnnotationKeys = capped
            prefs[PreferencesKeys.DELETED_READER_ANNOTATION_KEYS] = capped
        }
    }

    suspend fun removeDeletedReaderAnnotationKeys(keys: Collection<String>) {
        val clean = keys.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            val cur = prefs[PreferencesKeys.DELETED_READER_ANNOTATION_KEYS].orEmpty()
            val next = cur - clean
            if (next.size != cur.size) {
                cachedDeletedReaderAnnotationKeys = next
                if (next.isEmpty()) prefs.remove(PreferencesKeys.DELETED_READER_ANNOTATION_KEYS)
                else prefs[PreferencesKeys.DELETED_READER_ANNOTATION_KEYS] = next
            }
        }
    }

    suspend fun togglePinSelection(mediaIds: Set<Long>, groupIds: Set<Long>): Boolean {
        if (mediaIds.isEmpty() && groupIds.isEmpty()) return false
        var nowPinned = true
        context.dataStore.edit { prefs ->
            val curMedia = prefs[PreferencesKeys.PINNED_MEDIA_IDS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
            val curGroups = prefs[PreferencesKeys.PINNED_GROUP_IDS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
            val allAlreadyPinned = mediaIds.all { it in curMedia } && groupIds.all { it in curGroups }
            nowPinned = !allAlreadyPinned
            val nextMedia = if (nowPinned) curMedia + mediaIds else curMedia - mediaIds
            val nextGroups = if (nowPinned) curGroups + groupIds else curGroups - groupIds
            cachedPinnedMediaIds = nextMedia
            cachedPinnedGroupIds = nextGroups
            if (nextMedia.isEmpty()) prefs.remove(PreferencesKeys.PINNED_MEDIA_IDS)
            else prefs[PreferencesKeys.PINNED_MEDIA_IDS] = nextMedia.map { it.toString() }.toSet()
            if (nextGroups.isEmpty()) prefs.remove(PreferencesKeys.PINNED_GROUP_IDS)
            else prefs[PreferencesKeys.PINNED_GROUP_IDS] = nextGroups.map { it.toString() }.toSet()
        }
        return nowPinned
    }

    val importedBackupBookTitles: Flow<Map<String, String>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.IMPORTED_BACKUP_BOOK_TITLES_JSON]
            if (raw.isNullOrBlank()) emptyMap()
            else runCatching { prefJson.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
        }

    suspend fun setImportedBackupBookTitles(titles: Map<String, String>, merge: Boolean = true) {
        if (titles.isEmpty() && merge) return
        context.dataStore.edit { prefs ->
            val existing = if (merge) {
                prefs[PreferencesKeys.IMPORTED_BACKUP_BOOK_TITLES_JSON]?.let { raw ->
                    runCatching { prefJson.decodeFromString<Map<String, String>>(raw) }.getOrNull()
                }.orEmpty()
            } else emptyMap()
            val merged = LinkedHashMap<String, String>(existing.size + titles.size)
            merged.putAll(existing)
            titles.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) merged[k] = v
            }
            if (merged.isEmpty()) prefs.remove(PreferencesKeys.IMPORTED_BACKUP_BOOK_TITLES_JSON)
            else prefs[PreferencesKeys.IMPORTED_BACKUP_BOOK_TITLES_JSON] = prefJson.encodeToString(merged)
        }
    }

    val importedMoonGroupOrder: Flow<Map<String, List<String>>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.IMPORTED_MOON_GROUP_ORDER_JSON]
            if (raw.isNullOrBlank()) emptyMap()
            else runCatching { prefJson.decodeFromString<Map<String, List<String>>>(raw) }.getOrDefault(emptyMap())
        }

    suspend fun setImportedMoonGroupOrder(orderMap: Map<String, List<String>>, merge: Boolean = true) {
        if (orderMap.isEmpty() && merge) return
        context.dataStore.edit { prefs ->
            val existing = if (merge) {
                prefs[PreferencesKeys.IMPORTED_MOON_GROUP_ORDER_JSON]?.let { raw ->
                    runCatching { prefJson.decodeFromString<Map<String, List<String>>>(raw) }.getOrNull()
                }.orEmpty()
            } else emptyMap()
            val merged = LinkedHashMap<String, List<String>>(existing.size + orderMap.size)
            merged.putAll(existing)
            orderMap.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotEmpty()) merged[k] = v
            }
            if (merged.isEmpty()) prefs.remove(PreferencesKeys.IMPORTED_MOON_GROUP_ORDER_JSON)
            else prefs[PreferencesKeys.IMPORTED_MOON_GROUP_ORDER_JSON] = prefJson.encodeToString(merged)
        }
    }

    val perEntryProgressUnits: Flow<Map<Long, String>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.PER_ENTRY_PROGRESS_UNIT_JSON]
            if (raw.isNullOrBlank()) emptyMap()
            else runCatching {
                prefJson.decodeFromString<Map<String, String>>(raw)
                    .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v } }
                    .toMap()
            }.getOrDefault(emptyMap())
        }

    suspend fun setEntryProgressUnit(mediaId: Long, unit: String) {
        if (mediaId <= 0L) return
        val norm = unit.uppercase()
        context.dataStore.edit { prefs ->
            val existing = prefs[PreferencesKeys.PER_ENTRY_PROGRESS_UNIT_JSON]?.let { raw ->
                runCatching { prefJson.decodeFromString<Map<String, String>>(raw) }.getOrNull()
            }.orEmpty().toMutableMap()
            existing[mediaId.toString()] = norm
            prefs[PreferencesKeys.PER_ENTRY_PROGRESS_UNIT_JSON] = prefJson.encodeToString(existing)
        }
    }

    val categoryEpisodeLayoutModes: Flow<Map<String, EpisodeLayoutMode>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.CATEGORY_EPISODE_LAYOUT_MODES_JSON]
            if (raw.isNullOrBlank()) emptyMap()
            else runCatching {
                prefJson.decodeFromString<Map<String, String>>(raw)
                    .mapValues { (_, v) -> EpisodeLayoutMode.fromName(v) }
            }.getOrDefault(emptyMap())
        }

    val perEntryEpisodeLayoutModes: Flow<Map<Long, EpisodeLayoutMode>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.PER_ENTRY_EPISODE_LAYOUT_MODES_JSON]
            if (raw.isNullOrBlank()) emptyMap()
            else runCatching {
                prefJson.decodeFromString<Map<String, String>>(raw)
                    .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to EpisodeLayoutMode.fromName(v) } }
                    .toMap()
            }.getOrDefault(emptyMap())
        }

    suspend fun setCategoryEpisodeLayoutMode(mediaTypeKey: String, mode: EpisodeLayoutMode?) {
        val key = mediaTypeKey.uppercase().trim()
        if (key.isBlank()) return
        context.dataStore.edit { prefs ->
            val existing = prefs[PreferencesKeys.CATEGORY_EPISODE_LAYOUT_MODES_JSON]?.let { raw ->
                runCatching { prefJson.decodeFromString<Map<String, String>>(raw) }.getOrNull()
            }.orEmpty().toMutableMap()
            if (mode == null) existing.remove(key) else existing[key] = mode.name
            if (existing.isEmpty()) prefs.remove(PreferencesKeys.CATEGORY_EPISODE_LAYOUT_MODES_JSON)
            else prefs[PreferencesKeys.CATEGORY_EPISODE_LAYOUT_MODES_JSON] = prefJson.encodeToString(existing)
        }
    }

    suspend fun setEntryEpisodeLayoutMode(mediaId: Long, mode: EpisodeLayoutMode?) {
        if (mediaId <= 0L) return
        context.dataStore.edit { prefs ->
            val existing = prefs[PreferencesKeys.PER_ENTRY_EPISODE_LAYOUT_MODES_JSON]?.let { raw ->
                runCatching { prefJson.decodeFromString<Map<String, String>>(raw) }.getOrNull()
            }.orEmpty().toMutableMap()
            if (mode == null) existing.remove(mediaId.toString()) else existing[mediaId.toString()] = mode.name
            if (existing.isEmpty()) prefs.remove(PreferencesKeys.PER_ENTRY_EPISODE_LAYOUT_MODES_JSON)
            else prefs[PreferencesKeys.PER_ENTRY_EPISODE_LAYOUT_MODES_JSON] = prefJson.encodeToString(existing)
        }
    }

    val pinnedSubfolderGroups: Flow<Map<Long, Set<String>>> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.PINNED_SUBFOLDER_GROUPS_JSON]
            val parsed: Map<Long, Set<String>> = if (raw.isNullOrBlank()) {
                emptyMap()
            } else {
                runCatching {
                    prefJson.decodeFromString<Map<String, List<String>>>(raw)
                        .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v.toSet() } }
                        .toMap()
                }.getOrDefault(emptyMap())
            }
            cachedPinnedSubfolderGroups = parsed
            parsed
        }

    suspend fun togglePinnedSubfolderGroup(mediaId: Long, groupName: String) {
        if (mediaId <= 0L || groupName.isBlank()) return
        val key = groupName.trim()
        val mem = cachedPinnedSubfolderGroups.toMutableMap()
        val curMem = mem[mediaId].orEmpty()
        val nextMem = if (key in curMem) curMem - key else curMem + key
        if (nextMem.isEmpty()) mem.remove(mediaId) else mem[mediaId] = nextMem
        cachedPinnedSubfolderGroups = mem.toMap()
        context.dataStore.edit { prefs ->
            val existing = prefs[PreferencesKeys.PINNED_SUBFOLDER_GROUPS_JSON]?.let { raw ->
                runCatching {
                    prefJson.decodeFromString<Map<String, List<String>>>(raw)
                        .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v.toSet() } }
                        .toMap()
                }.getOrNull()
            }.orEmpty().toMutableMap()
            val cur = existing[mediaId].orEmpty()
            val next = if (key in cur) cur - key else cur + key
            if (next.isEmpty()) existing.remove(mediaId) else existing[mediaId] = next
            cachedPinnedSubfolderGroups = existing.toMap()
            if (existing.isEmpty()) {
                prefs.remove(PreferencesKeys.PINNED_SUBFOLDER_GROUPS_JSON)
            } else {
                val encoded = existing.mapKeys { it.key.toString() }.mapValues { it.value.toList() }
                prefs[PreferencesKeys.PINNED_SUBFOLDER_GROUPS_JSON] = prefJson.encodeToString(encoded)
            }
        }
    }

    val trackerAutoBindEnabled: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val v = prefs[PreferencesKeys.TRACKER_AUTO_BIND_ENABLED] ?: true
            cachedTrackerAutoBindEnabled = v
            v
        }

    suspend fun setTrackerAutoBindEnabled(enabled: Boolean) {
        cachedTrackerAutoBindEnabled = enabled
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.TRACKER_AUTO_BIND_ENABLED] = enabled
        }
    }

    val trackerAutoPullEnabled: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val v = prefs[PreferencesKeys.TRACKER_AUTO_PULL_ENABLED] ?: true
            cachedTrackerAutoPullEnabled = v
            v
        }

    suspend fun setTrackerAutoPullEnabled(enabled: Boolean) {
        cachedTrackerAutoPullEnabled = enabled
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.TRACKER_AUTO_PULL_ENABLED] = enabled
        }
    }

    val trackerAutoPushEnabled: Flow<Boolean> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val v = prefs[PreferencesKeys.TRACKER_AUTO_PUSH_ENABLED] ?: true
            cachedTrackerAutoPushEnabled = v
            v
        }

    suspend fun setTrackerAutoPushEnabled(enabled: Boolean) {
        cachedTrackerAutoPushEnabled = enabled
        context.dataStore.edit { prefs ->
            prefs[PreferencesKeys.TRACKER_AUTO_PUSH_ENABLED] = enabled
        }
    }

    val customMdblistClientId: Flow<String> = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val v = prefs[PreferencesKeys.CUSTOM_MDBLIST_CLIENT_ID].orEmpty()
            cachedCustomMdblistClientId = v
            v
        }

    suspend fun updateCustomMdblistClientId(clientId: String) {
        val clean = clientId.trim()
        cachedCustomMdblistClientId = clean
        context.dataStore.edit { prefs ->
            if (clean.isBlank()) prefs.remove(PreferencesKeys.CUSTOM_MDBLIST_CLIENT_ID)
            else prefs[PreferencesKeys.CUSTOM_MDBLIST_CLIENT_ID] = clean
        }
    }

    suspend fun loadLastHeroSnapshot(): Pair<String, String> {
        val prefs = context.dataStore.data
            .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
            .first()
        val banner = prefs[PreferencesKeys.LAST_HERO_BANNER_URL].orEmpty()
        val logo = prefs[PreferencesKeys.LAST_HERO_LOGO_URL].orEmpty()
        if (banner.isNotBlank()) cachedLastHeroBannerUrl = banner
        if (logo.isNotBlank()) cachedLastHeroLogoUrl = logo
        return banner to logo
    }

    suspend fun recordNotifiedReleaseKeys(newKeys: Set<String>) {
        if (newKeys.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = (prefs[PreferencesKeys.ALERT_NOTIFIED_KEYS] ?: emptySet()).toMutableList()
            newKeys.forEach { k -> if (k !in current) current.add(k) }
            val trimmed = if (current.size > 200) current.takeLast(200).toSet() else current.toSet()
            prefs[PreferencesKeys.ALERT_NOTIFIED_KEYS] = trimmed
        }
    }

    companion object {
        @Volatile
        var cachedPresentationSettings: PresentationSettings = PresentationSettings()

        @Volatile
        var cachedHomeHeroSettings: HomeHeroSettings = HomeHeroSettings()

        @Volatile
        var cachedPosterCardStyle: PosterCardStyle = PosterCardStyle()

        @Volatile
        var cachedCombineBooksAndNovels: Boolean = false

        @Volatile
        var cachedPinnedMediaIds: Set<Long> = emptySet()

        @Volatile
        var cachedPinnedGroupIds: Set<Long> = emptySet()

        @Volatile
        var cachedDeletedReaderAnnotationKeys: Set<String> = emptySet()

        @Volatile
        var cachedAudiobookSettings: com.omnitrack.app.data.audiobook.AudiobookSettings =
            com.omnitrack.app.data.audiobook.AudiobookSettings()

        @Volatile
        var cachedLastHeroBannerUrl: String = ""

        @Volatile
        var cachedLastHeroLogoUrl: String = ""

        @Volatile
        var cachedMdblistTrackerEnabled: Boolean = false

        @Volatile
        var cachedStartupSummaries: List<com.omnitrack.app.data.db.dto.MediaCardSummary> = emptyList()

        @Volatile
        var cachedHomeRows: List<HomeRowItem> = HomeLayoutDefaults.defaultRows

        @Volatile
        var cachedHomeUnifiedShelfOrder: List<String> = emptyList()

        @Volatile
        var cachedPerTabLibraryFilters: Map<String, CategoryLibraryFilterState> = emptyMap()

        @Volatile
        var cachedHideUnratedPosterRatings: Boolean = false

        @Volatile
        var cachedHideUserPosterRatings: Boolean = false

        @Volatile
        var cachedUnboundTrackerKeys: Map<Long, Set<String>> = emptyMap()

        @Volatile
        var cachedReaderThemeSettings: ReaderThemeSettings = ReaderThemeSettings()

        @Volatile
        var cachedPinnedSubfolderGroups: Map<Long, Set<String>> = emptyMap()

        val ALL_TRACKER_SYNC_KEYS: Set<String> = setOf(
            "ANILIST", "MAL", "BANGUMI", "SIMKL", "TRAKT",
            "MDBLIST", "TMDB", "HARDCOVER", "VNDB", "COMICK", "STEAM", "IGDB", "OPENLIBRARY"
        )

        fun resolveEpisodeLayoutMode(
            mediaId: Long,
            mediaType: MediaType,
            perEntryMap: Map<Long, EpisodeLayoutMode>,
            perCategoryMap: Map<String, EpisodeLayoutMode>,
            globalDefault: EpisodeLayoutMode
        ): EpisodeLayoutMode =
            perEntryMap[mediaId] ?: perCategoryMap[mediaType.name] ?: globalDefault

        fun isTrackerUnbound(mediaId: Long, trackerKey: String): Boolean {
            if (mediaId <= 0L) return false
            val set = cachedUnboundTrackerKeys[mediaId] ?: return false
            return "*" in set || trackerKey.trim().uppercase() in set
        }

        @Volatile
        var cachedTrackerAutoBindEnabled: Boolean = true

        @Volatile
        var cachedTrackerAutoPullEnabled: Boolean = true

        @Volatile
        var cachedTrackerAutoPushEnabled: Boolean = true

        @Volatile
        var cachedThemeSettings: OmniThemeSettings = OmniThemeSettings()

        @Volatile
        var cachedPerformanceSettings: PerformanceSettings = PerformanceSettings()

        @Volatile
        var cachedChimanewLibrarySettings: ChimanewLibrarySettings = ChimanewLibrarySettings()

        @Volatile
        var cachedGroupGlobalDefaults: GroupViewSettings = GroupViewSettings()

        @Volatile
        var cachedPerGroupViewSettings: Map<Long, GroupViewSettings> = emptyMap()

        @Volatile
        var cachedMediaCategoryPrefs: MediaCategoryPrefs = MediaCategoryPrefs()

        @Volatile
        var cachedWatchProviderRegion: String = "AUTO"

        fun resolveEffectiveWatchRegion(explicitOverride: String? = null): String {
            val raw = (explicitOverride ?: cachedWatchProviderRegion).trim().uppercase()
            if (raw.isNotBlank() && raw != "AUTO" && raw.length == 2) return raw
            return java.util.Locale.getDefault().country.trim().uppercase().takeIf { it.length == 2 } ?: "US"
        }

        @Volatile
        var cachedPreferredTitleLanguage: PreferredTitleLanguage = PreferredTitleLanguage.ROMAJI

        @Volatile
        var cachedAniListEnglishSynonymFallback: Boolean = true

        const val MIN_IMAGE_DISK_CACHE_MB = 100
        const val MAX_IMAGE_DISK_CACHE_MB = 5120
        const val DEFAULT_IMAGE_DISK_CACHE_MB = 350
        private const val COIL_CACHE_PREFS_NAME = "omnitrack_coil_cache_prefs"
        private const val COIL_CACHE_LIMIT_MB_KEY = "disk_cache_mb"

        fun getImageDiskCacheLimitMbSync(context: Context): Int {
            return runCatching {
                context.getSharedPreferences(COIL_CACHE_PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(COIL_CACHE_LIMIT_MB_KEY, DEFAULT_IMAGE_DISK_CACHE_MB)
                    .coerceIn(MIN_IMAGE_DISK_CACHE_MB, MAX_IMAGE_DISK_CACHE_MB)
            }.getOrDefault(DEFAULT_IMAGE_DISK_CACHE_MB)
        }

        fun mirrorImageDiskCacheLimitMbSync(context: Context, limitMb: Int) {
            runCatching {
                context.getSharedPreferences(COIL_CACHE_PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putInt(
                        COIL_CACHE_LIMIT_MB_KEY,
                        limitMb.coerceIn(MIN_IMAGE_DISK_CACHE_MB, MAX_IMAGE_DISK_CACHE_MB)
                    )
                    .apply()
            }
        }

        private val ENGLISH_HINT_WORDS = setOf(
            "the", "of", "a", "an", "in", "to", "who", "with", "and", "for", "my", "is", "are",
            "from", "by", "on", "at", "into", "that", "this", "world", "life", "story", "king",
            "lord", "knight", "princess", "prince", "dragon", "hero", "magic", "sword", "return",
            "level", "rank", "tower", "hunter", "player", "system", "dungeon", "dungeons",
            "painter", "artist", "draws", "paints", "villainess", "academy", "chronicles",
            "tale", "legend", "reincarnated", "became", "become", "only", "one", "last", "new",
            "great", "god", "devil", "demon", "saint", "emperor", "empress", "duke", "lady"
        )
        private val ROMAJI_PENALTY_TOKENS = setOf(
            "no", "wa", "ga", "wo", "ni", "de", "kara", "made", "datta", "shite", "sekai",
            "maou", "isekai", "monogatari", "densetsu", "eul", "reul", "eun", "neun", "ui",
            "hwaga", "geurineun", "hyeonja", "cheol"
        )

        /**
         * Resolves the best English title for AniList entries.
         * Returns [officialEnglish] when present; otherwise, if [fallbackEnabled] is true,
         * selects the most natural English-language Latin-script synonym from [synonyms].
         */
        fun resolvePreferredEnglishTitle(
            officialEnglish: String?,
            romaji: String?,
            synonyms: List<String>,
            fallbackEnabled: Boolean = cachedAniListEnglishSynonymFallback
        ): String? {
            val direct = officialEnglish?.trim()?.takeIf { it.isNotBlank() }
            if (direct != null) return direct
            if (!fallbackEnabled || synonyms.isEmpty()) return null
            val normRomaji = romaji?.trim()?.lowercase()
            var bestCandidate: String? = null
            var bestScore = Int.MIN_VALUE
            for (raw in synonyms) {
                val cand = raw.trim()
                if (cand.length < 4) continue
                if (normRomaji != null && cand.lowercase() == normRomaji) continue
                var letters = 0
                var asciiLatin = 0
                var hasNonLatinScript = false
                for (ch in cand) {
                    if (ch.isLetter()) {
                        letters++
                        if ((ch in 'A'..'Z') || (ch in 'a'..'z')) {
                            asciiLatin++
                        } else if (ch.code > 0x024F) {
                            hasNonLatinScript = true
                            break
                        }
                    }
                }
                if (hasNonLatinScript || letters < 3) continue
                if (asciiLatin * 100 / letters < 85) continue
                // Skip bare short acronyms like "ORV" or "LOTM"
                val hasSpace = cand.contains(' ')
                if (!hasSpace && cand == cand.uppercase() && cand.length <= 6) continue

                val tokens = cand.lowercase()
                    .split(Regex("[^a-z0-9]+"))
                    .filter { it.isNotEmpty() }
                if (tokens.isEmpty()) continue
                var score = 0
                if (hasSpace) score += 6
                val englishHits = tokens.count { it in ENGLISH_HINT_WORDS }
                score += englishHits * 8
                val romajiPenalty = tokens.count { tok ->
                    tok in ROMAJI_PENALTY_TOKENS ||
                        tok.endsWith("eul") || tok.endsWith("reul") || tok.endsWith("neun")
                }
                score -= romajiPenalty * 10
                if (cand.contains('-')) score -= 2
                // Require either at least one English hint word or a clean multi-word non-romanized title
                if (englishHits == 0 && (romajiPenalty > 0 || !hasSpace)) continue
                if (score > bestScore) {
                    bestScore = score
                    bestCandidate = cand
                }
            }
            return bestCandidate
        }

        @Volatile
        var cachedCategoryAssignments: Map<Long, Set<Long>> = emptyMap()

        @Volatile
        var cachedPromptCategoriesOnAdd: Boolean = true

        @Volatile
        var cachedPromptGroupOnAdd: Boolean = true

        @Volatile
        var cachedPromptCategoriesInQueue: Boolean = true

        @Volatile
        var cachedPromptGroupInQueue: Boolean = true

        @Volatile
        var cachedShowHeroTitleLogos: Boolean = true

        @Volatile
        var cachedHeroClearLogos: Map<String, String> = emptyMap()

        @Volatile
        var cachedHasCompletedOnboarding: Boolean = false

        @Volatile
        var cachedHasAcceptedDantotsuRules: Boolean = false

        @Volatile
        var cachedVnSpoilerLevel: VnSpoilerLevel = VnSpoilerLevel.MINOR

        @Volatile
        var cachedVnNsfwFilterMode: VnNsfwFilterMode = VnNsfwFilterMode.BLUR_TAP

        @Volatile
        var cachedFanficNsfwFilterMode: VnNsfwFilterMode = VnNsfwFilterMode.BLUR_TAP

        @Volatile
        var cachedLocalBooksSettings: LocalBooksSettings = LocalBooksSettings()

        @Volatile
        var cachedSteamGridDbApiKey: String = ""

        @Volatile
        var cachedTmdbApiKey: String = ""

        @Volatile
        var cachedMdblistApiKey: String = ""

        @Volatile
        var cachedMdblistAccessToken: String = ""

        @Volatile
        var cachedCustomMdblistClientId: String = ""

        @Volatile
        var cachedOmdbApiKey: String = ""

        @Volatile
        var cachedKlipyApiKey: String = ""

        @Volatile
        var cachedIgdbClientId: String = ""

        @Volatile
        var cachedIgdbClientSecret: String = ""

        @Volatile
        var cachedComicVineApiKey: String = ""

        @Volatile
        var cachedMetronUsername: String = ""

        @Volatile
        var cachedMetronPassword: String = ""

        fun ratingVisibilityKey(item: com.omnitrack.app.data.db.entity.MediaItemEntity): String {
            if (item.id > 0L) return "id:${item.id}"
            item.tmdbId?.takeIf { it > 0L }?.let { return "tmdb:${item.mediaType.name}:$it" }
            item.anilistId?.takeIf { it > 0L }?.let { return "al:${item.mediaType.name}:$it" }
            item.malId?.takeIf { it > 0L }?.let { return "mal:${item.mediaType.name}:$it" }
            item.igdbId?.takeIf { it > 0L }?.let { return "igdb:${item.mediaType.name}:$it" }
            item.steamAppId?.takeIf { it > 0L }?.let { return "steam:${item.mediaType.name}:$it" }
            item.vndbId?.takeIf { it.isNotBlank() }?.let { return "vndb:${item.mediaType.name}:$it" }
            item.hardcoverId?.takeIf { it.isNotBlank() }?.let { return "hc:${item.mediaType.name}:$it" }
            item.comicVineId?.takeIf { it > 0L }?.let { return "cv:${item.mediaType.name}:$it" }
            return "title:${item.mediaType.name}:${item.title.lowercase().trim()}"
        }

        fun ratingVisibilityKey(item: com.omnitrack.app.data.db.dto.MediaCardSummary): String {
            if (item.id > 0L) return "id:${item.id}"
            item.tmdbId?.takeIf { it > 0L }?.let { return "tmdb:${item.mediaType.name}:$it" }
            item.anilistId?.takeIf { it > 0L }?.let { return "al:${item.mediaType.name}:$it" }
            item.malId?.takeIf { it > 0L }?.let { return "mal:${item.mediaType.name}:$it" }
            item.igdbId?.takeIf { it > 0L }?.let { return "igdb:${item.mediaType.name}:$it" }
            item.steamAppId?.takeIf { it > 0L }?.let { return "steam:${item.mediaType.name}:$it" }
            item.vndbId?.takeIf { it.isNotBlank() }?.let { return "vndb:${item.mediaType.name}:$it" }
            item.hardcoverId?.takeIf { it.isNotBlank() }?.let { return "hc:${item.mediaType.name}:$it" }
            item.comicVineId?.takeIf { it > 0L }?.let { return "cv:${item.mediaType.name}:$it" }
            return "title:${item.mediaType.name}:${item.title.lowercase().trim()}"
        }

        fun ratingVisibilityKeyForSearch(item: com.omnitrack.app.data.search.SearchResultItem): String {
            item.tmdbId?.takeIf { it > 0L }?.let { return "tmdb:${item.mediaType.name}:$it" }
            item.anilistId?.takeIf { it > 0L }?.let { return "al:${item.mediaType.name}:$it" }
            item.malId?.takeIf { it > 0L }?.let { return "mal:${item.mediaType.name}:$it" }
            item.igdbId?.takeIf { it > 0L }?.let { return "igdb:${item.mediaType.name}:$it" }
            item.steamAppId?.takeIf { it > 0L }?.let { return "steam:${item.mediaType.name}:$it" }
            item.vndbId?.takeIf { it.isNotBlank() }?.let { return "vndb:${item.mediaType.name}:$it" }
            item.hardcoverId?.takeIf { it.isNotBlank() }?.let { return "hc:${item.mediaType.name}:$it" }
            item.comicVineId?.takeIf { it > 0L }?.let { return "cv:${item.mediaType.name}:$it" }
            return "title:${item.mediaType.name}:${item.title.lowercase().trim()}"
        }

        fun getDefaultSourcesFor(mediaType: MediaType): List<String> = when (mediaType) {
            MediaType.ANIME -> listOf("AniList GraphQL", "TMDb", "Bangumi", "Kitsu", "MangaDex API")
            MediaType.MANGA -> listOf("MangaDex API", "AniList GraphQL", "BookWalker", "Comick", "Naver", "Kuaikan", "Bangumi", "Kitsu", "MyAnimeList")
            MediaType.COMIC -> listOf("Comic Vine", "Metron", "Apple Books", "Open Library")
            MediaType.NOVEL -> listOf("BookWalker", "AniList GraphQL", "Apple Books", "Hardcover", "Open Library", "Google Books", "Bangumi", "MangaDex API", "RanobeDB", "Naver", "Kuaikan", "Kitsu", "MyAnimeList", "Local EPUB")
            MediaType.BOOK -> listOf("Apple Books", "Hardcover", "Open Library", "Wikimedia Commons", "Google Books", "Local EPUB")
            MediaType.SHOW -> listOf("TMDb", "TheTVDB", "TVMaze", "Bangumi")
            MediaType.MOVIE -> listOf("TMDb", "RPDB", "Bangumi")
            MediaType.GAME -> listOf("SteamGridDB", "IGDB", "Steam", "Bangumi")
            MediaType.VISUAL_NOVEL -> listOf("VNDB Kana", "SteamGridDB", "Steam", "Bangumi", "AniList GraphQL", "IGDB")
            MediaType.FANFICTION -> listOf("AniList GraphQL", "TMDb", "SteamGridDB", "Hardcover", "IGDB", "Open Library")
            MediaType.ALL -> listOf("Default")
        }

        fun getDefaultBannerSourcesFor(mediaType: MediaType): List<String> = when (mediaType) {
            MediaType.ANIME -> listOf("TMDb", "AniList GraphQL", "Kitsu", "Bangumi", "MangaDex API")
            MediaType.MANGA -> listOf("AniList GraphQL", "Naver", "Kuaikan", "Kitsu", "MangaDex API", "Bangumi", "BookWalker", "Comick", "MyAnimeList")
            MediaType.COMIC -> listOf("Comic Vine", "Metron", "Apple Books", "Open Library")
            MediaType.NOVEL -> listOf("AniList GraphQL", "Kitsu", "Naver", "Kuaikan", "Bangumi", "BookWalker", "MangaDex API", "RanobeDB", "MyAnimeList")
            MediaType.BOOK -> listOf("Hardcover", "Wikimedia Commons", "Apple Books", "Open Library", "Google Books")
            MediaType.SHOW -> listOf("TMDb", "TheTVDB", "TVMaze", "Bangumi")
            MediaType.MOVIE -> listOf("TMDb", "Bangumi", "RPDB")
            MediaType.GAME -> listOf("SteamGridDB", "Steam", "IGDB", "Bangumi")
            MediaType.VISUAL_NOVEL -> listOf("SteamGridDB", "Steam", "VNDB Kana", "AniList GraphQL", "IGDB", "Bangumi")
            MediaType.FANFICTION -> listOf("TMDb", "AniList GraphQL", "SteamGridDB", "IGDB", "Hardcover", "Open Library")
            MediaType.ALL -> listOf("Default")
        }
    }
}
