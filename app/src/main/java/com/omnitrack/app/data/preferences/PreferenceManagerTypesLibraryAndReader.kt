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
    val filterHideGroups: Boolean = false,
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
    val filterHideGroups: Boolean = false,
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
    val showQuickContinue: Boolean = false,
    val overridesDisplayLayout: Boolean = true
) {
    fun resolvedDisplayMode(): LibraryDisplayMode = LibraryDisplayMode.fromName(displayMode)

    fun resolveWithGlobalDefaults(global: GroupViewSettings): GroupViewSettings =
        if (overridesDisplayLayout) this
        else global.copy(
            selectedStatus = selectedStatus,
            filterStarted = filterStarted,
            filterCompleted = filterCompleted,
            filterUnread = filterUnread,
            filterRated = filterRated,
            filterFavorite = filterFavorite,
            filterMediaTypes = filterMediaTypes,
            filterTrackers = filterTrackers,
            overridesDisplayLayout = false
        )
}

enum class FloatingBarGlassStyle(val key: String, val label: String) {
    OFF("OFF", "Off"),
    FROSTED_BLUR("FROSTED_BLUR", "Frosted Blur"),
    LIQUID_GLASS("LIQUID_GLASS", "Liquid Glass");

    companion object {
        fun fromKey(raw: String?, fallbackLiveBlur: Boolean = true): FloatingBarGlassStyle {
            val norm = raw?.trim()?.uppercase()
            return entries.firstOrNull { it.key == norm }
                ?: if (fallbackLiveBlur) FROSTED_BLUR else OFF
        }
    }
}

@Immutable

data class PerformanceSettings(
    val performanceModeEnabled: Boolean = false,
    val floatingBarGlassStyle: FloatingBarGlassStyle = FloatingBarGlassStyle.FROSTED_BLUR,
    val liveNavBarBlur: Boolean = floatingBarGlassStyle != FloatingBarGlassStyle.OFF,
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
    val hiddenCustomFontFamilies: Set<String> = emptySet(),
    val overrideFontName: String? = null,
    val bgColorHex: String = "#000000",
    val textColorHex: String = "#FFFFFF",
    val footerColorHex: String = "#B8BCC6",
    val highlightColorHex: String = "#A65C9C",
    val fontSizeSp: Float = 21f,
    val lineHeightMultiplier: Float = 1.56f,
    val usePublisherLineHeight: Boolean = true,
    val paragraphSpacingDp: Float = 18f,
    val usePublisherParagraphSpacing: Boolean = true,
    val horizontalMarginDp: Float = 22f,
    val italicBody: Boolean = false,
    val fontWeight: Int = 400,
    val useBuiltInReaderByDefault: Boolean = true,
    /** Phase 0 spike: render EPUBs with Readium EpubNavigatorFragment instead of the native Compose reader. */
    val useReadiumBetaEngine: Boolean = false,
    /** Readium engine layout: true = continuous scroll, false = paginated. */
    val readiumScrollMode: Boolean = true,
    val textJustified: Boolean = true,
    val textAlignMode: String = "PUBLISHER",
    val hyphenateWords: Boolean = false,
    val hyphenationMode: String = "PUBLISHER",
    val paragraphIndent: Boolean = true,
    val paragraphIndentMode: String = "PUBLISHER",
    val typographyPublisherMigratedV1: Boolean = false,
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
    val highlightSlotColors: List<Int> = emptyList(),
    val ttsEngine: String = "EDGE",
    val ttsEdgeVoiceName: String = "en-US-AndrewNeural",
    val ttsEdgeVoiceDisplay: String = "Andrew (US)",
    val ttsModalVoiceName: String = "",
    val ttsModalBitrateKbps: Int = 32,
    val ttsModalTemperature: Float = 0.7f,
    val ttsModalTopP: Float = 0.8f,
    val ttsModalMaxNewTokens: Int = 1024,
    val ttsFishApiModel: String = "s3-pro-free",
    val ttsFishApiVoiceId: String = "",
    val ttsFishApiVoiceDisplay: String = "Default Voice",
    val ttsSystemVoiceName: String = "",
    val ttsSystemVoiceDisplay: String = "System default",
    val ttsFishApiFormat: String = "opus",
    val ttsFishApiOpusBitrate: Int = 32000,
    val ttsFishApiMp3Bitrate: Int = 128,
    val ttsFishApiTemperature: Float = 0.7f,
    val ttsFishApiTopP: Float = 0.7f,
    val ttsFishApiChunkLength: Int = 300,
    val ttsFishApiNormalize: Boolean = true,
    val ttsFishApiLanguage: String = "",
    val ttsFishApiLatency: String = "balanced",
    val ttsFishApiMaxNewTokens: Int = 1024,
    val ttsFishApiRepetitionPenalty: Float = 1.2f,
    val ttsFishApiMinChunkLength: Int = 50,
    val ttsFishApiConditionOnPreviousChunks: Boolean = true,
    val ttsFishApiEarlyStopThreshold: Float = 1.0f,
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
