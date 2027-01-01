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

class PreferenceManager(internal val context: Context) {
    internal val ratingVisibilityJson = Json { ignoreUnknownKeys = true }

    internal val detailsLayoutJson = Json { ignoreUnknownKeys = true }

    internal val groupViewJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    internal val heroRatingsJson = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    internal val prefJson = Json { ignoreUnknownKeys = true; isLenient = true }

    internal val audiobookJson = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    companion object {
        @Volatile
        var cachedPresentationSettings: PresentationSettings = PresentationSettings()

        @Volatile
        var cachedHomeHeroSettings: HomeHeroSettings = HomeHeroSettings()

        @Volatile
        var cachedPosterCardStyle: PosterCardStyle = PosterCardStyle()

        @Volatile
        var cachedDiscoverCustomizationSettings: DiscoverCustomizationSettings = DiscoverCustomizationSettings()

        @Volatile
        var cachedCombineBooksAndNovels: Boolean = false

        @Volatile
        var cachedPinnedMediaIds: Set<Long> = emptySet()

        @Volatile
        var cachedPinnedGroupIds: Set<Long> = emptySet()

        @Volatile
        var cachedManualTotalProgressIds: Set<Long> = emptySet()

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
        var cachedPerEntryProgressUnits: Map<Long, String> = emptyMap()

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
        internal const val COIL_CACHE_PREFS_NAME = "omnitrack_coil_cache_prefs"
        internal const val COIL_CACHE_LIMIT_MB_KEY = "disk_cache_mb"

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

        internal val ENGLISH_HINT_WORDS = setOf(
            "the", "of", "a", "an", "in", "to", "who", "with", "and", "for", "my", "is", "are",
            "from", "by", "on", "at", "into", "that", "this", "world", "life", "story", "king",
            "lord", "knight", "princess", "prince", "dragon", "hero", "magic", "sword", "return",
            "level", "rank", "tower", "hunter", "player", "system", "dungeon", "dungeons",
            "painter", "artist", "draws", "paints", "villainess", "academy", "chronicles",
            "tale", "legend", "reincarnated", "became", "become", "only", "one", "last", "new",
            "great", "god", "devil", "demon", "saint", "emperor", "empress", "duke", "lady"
        )
        internal val ROMAJI_PENALTY_TOKENS = setOf(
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

    // Delegating wrappers: bodies moved to PreferenceManager*.kt extension files (pure move).
    val presentationSettings: Flow<PresentationSettings> = buildPresentationSettingsFlow()
    val themeSettings: Flow<OmniThemeSettings> = buildThemeSettingsFlow()
    suspend fun ensureDefaultThemeInitialized(isExistingInstall: Boolean) = ensureDefaultThemeInitializedImpl(isExistingInstall)
    suspend fun updateAppTheme(theme: OmniAppTheme) = updateAppThemeImpl(theme)
    suspend fun updateAmoledBlack(enabled: Boolean) = updateAmoledBlackImpl(enabled)
    suspend fun updateCustomThemeFirstHex(hex: String) = updateCustomThemeFirstHexImpl(hex)
    suspend fun updateCustomThemeSecondHex(hex: String) = updateCustomThemeSecondHexImpl(hex)
    suspend fun updateSplashAccentHex(hex: String) = updateSplashAccentHexImpl(hex)
    val discoverLayoutStyle: Flow<DiscoverLayoutStyle> = buildDiscoverLayoutStyleFlow()
    suspend fun updateDiscoverLayoutStyle(style: DiscoverLayoutStyle) = updateDiscoverLayoutStyleImpl(style)
    val discoverCustomizationSettings: Flow<DiscoverCustomizationSettings> = buildDiscoverCustomizationSettingsFlow()
    suspend fun setDiscoverShowSpotlight(enabled: Boolean) = setDiscoverShowSpotlightImpl(enabled)
    suspend fun setDiscoverDimHeroBanner(enabled: Boolean) = setDiscoverDimHeroBannerImpl(enabled)
    suspend fun setDiscoverShowQuickChips(enabled: Boolean) = setDiscoverShowQuickChipsImpl(enabled)
    suspend fun setDiscoverShowSubFilters(enabled: Boolean) = setDiscoverShowSubFiltersImpl(enabled)
    suspend fun setDiscoverShowInLibrary(enabled: Boolean) = setDiscoverShowInLibraryImpl(enabled)
    suspend fun setDiscoverShowCustomEntry(enabled: Boolean) = setDiscoverShowCustomEntryImpl(enabled)
    suspend fun setDiscoverShowAiToggle(enabled: Boolean) = setDiscoverShowAiToggleImpl(enabled)
    suspend fun setDiscoverShowStreamingServices(enabled: Boolean) = setDiscoverShowStreamingServicesImpl(enabled)
    suspend fun setDiscoverShowTop10Today(enabled: Boolean) = setDiscoverShowTop10TodayImpl(enabled)
    suspend fun setDiscoverShowDailyCriticsPick(enabled: Boolean) = setDiscoverShowDailyCriticsPickImpl(enabled)
    suspend fun setDiscoverShowTasteMatched(enabled: Boolean) = setDiscoverShowTasteMatchedImpl(enabled)
    suspend fun setDiscoverShowCuratedRows(enabled: Boolean) = setDiscoverShowCuratedRowsImpl(enabled)
    suspend fun setDiscoverShowSwipeQueueButton(enabled: Boolean) = setDiscoverShowSwipeQueueButtonImpl(enabled)
    suspend fun setDiscoverCategoryEnabled(category: MediaType, enabled: Boolean) = setDiscoverCategoryEnabledImpl(category, enabled)
    suspend fun setDiscoverAllCategoriesEnabled() = setDiscoverAllCategoriesEnabledImpl()
    suspend fun setDiscoverShelfEnabled(shelfId: String, enabled: Boolean) = setDiscoverShelfEnabledImpl(shelfId, enabled)
    suspend fun setDiscoverVerticalShelvesEnabled(category: MediaType, enabled: Boolean) = setDiscoverVerticalShelvesEnabledImpl(category, enabled)
    suspend fun setDiscoverShelvesEnabled(shelfIds: List<String>, enabled: Boolean) = setDiscoverShelvesEnabledImpl(shelfIds, enabled)
    suspend fun setDiscoverShelfOrder(category: MediaType, orderedIds: List<String>) = setDiscoverShelfOrderImpl(category, orderedIds)
    suspend fun resetDiscoverDefaults() = resetDiscoverDefaultsImpl()
    suspend fun updateDetailsPagePresentation(presentation: DetailsPagePresentation) = updateDetailsPagePresentationImpl(presentation)
    suspend fun updateAutoCenterCoverWhenNoBanner(enabled: Boolean) = updateAutoCenterCoverWhenNoBannerImpl(enabled)
    suspend fun updateBannerSizing(sizing: BannerSizing) = updateBannerSizingImpl(sizing)
    suspend fun updateFallbackBackgroundStyle(style: FallbackBackgroundStyle) = updateFallbackBackgroundStyleImpl(style)
    val geminiApiKey: Flow<String> = buildGeminiApiKeyFlow()
    suspend fun updateGeminiApiKey(key: String) = updateGeminiApiKeyImpl(key)
    val geminiModel: Flow<String> = buildGeminiModelFlow()
    suspend fun updateGeminiModel(model: String) = updateGeminiModelImpl(model)

    suspend fun selectPresetGeminiModel(model: String) = selectPresetGeminiModelImpl(model)
    val customGeminiModel: Flow<String> = buildCustomGeminiModelFlow()
    suspend fun updateCustomGeminiModel(customModel: String) = updateCustomGeminiModelImpl(customModel)
    val useCustomGeminiModel: Flow<Boolean> = buildUseCustomGeminiModelFlow()
    suspend fun updateUseCustomGeminiModel(useCustom: Boolean) = updateUseCustomGeminiModelImpl(useCustom)
    val activeGeminiModel: Flow<String> = buildActiveGeminiModelFlow()
    val openRouterApiKey: Flow<String> = buildOpenRouterApiKeyFlow()
    suspend fun updateOpenRouterApiKey(key: String) = updateOpenRouterApiKeyImpl(key)
    val tmdbApiKey: Flow<String> = buildTmdbApiKeyFlow()
    suspend fun updateTmdbApiKey(key: String) = updateTmdbApiKeyImpl(key)
    val fanartApiKey: Flow<String> = buildFanartApiKeyFlow()
    suspend fun updateFanartApiKey(key: String) = updateFanartApiKeyImpl(key)
    val steamGridDbApiKey: Flow<String> = buildSteamGridDbApiKeyFlow()
    suspend fun updateSteamGridDbApiKey(key: String) = updateSteamGridDbApiKeyImpl(key)
    val igdbClientId: Flow<String> = buildIgdbClientIdFlow()
    val igdbClientSecret: Flow<String> = buildIgdbClientSecretFlow()
    val comicVineApiKey: Flow<String> = buildComicVineApiKeyFlow()
    suspend fun updateComicVineApiKey(key: String) = updateComicVineApiKeyImpl(key)
    val metronUsername: Flow<String> = buildMetronUsernameFlow()
    val metronPassword: Flow<String> = buildMetronPasswordFlow()
    suspend fun updateMetronCredentials(username: String, password: String) = updateMetronCredentialsImpl(username, password)
    suspend fun updateIgdbCredentials(clientId: String, clientSecret: String) = updateIgdbCredentialsImpl(clientId, clientSecret)
    val mdblistApiKey: Flow<String> = buildMdblistApiKeyFlow()
    suspend fun updateMdblistApiKey(key: String) = updateMdblistApiKeyImpl(key)
    val omdbApiKey: Flow<String> = buildOmdbApiKeyFlow()
    suspend fun updateOmdbApiKey(key: String) = updateOmdbApiKeyImpl(key)
    val klipyApiKey: Flow<String> = buildKlipyApiKeyFlow()
    suspend fun updateKlipyApiKey(key: String) = updateKlipyApiKeyImpl(key)
    val aiSemanticSearchEnabled: Flow<Boolean> = buildAiSemanticSearchEnabledFlow()
    suspend fun updateAiSemanticSearchEnabled(enabled: Boolean) = updateAiSemanticSearchEnabledImpl(enabled)
    val preferredTitleLanguage: Flow<PreferredTitleLanguage> = buildPreferredTitleLanguageFlow()
    suspend fun updatePreferredTitleLanguage(language: PreferredTitleLanguage) = updatePreferredTitleLanguageImpl(language)
    val anilistEnglishSynonymFallback: Flow<Boolean> = buildAnilistEnglishSynonymFallbackFlow()
    suspend fun updateAniListEnglishSynonymFallback(enabled: Boolean) = updateAniListEnglishSynonymFallbackImpl(enabled)
    val imageDiskCacheLimitMb: Flow<Int> = buildImageDiskCacheLimitMbFlow()
    suspend fun updateImageDiskCacheLimitMb(limitMb: Int) = updateImageDiskCacheLimitMbImpl(limitMb)
    val customTraktClientId: Flow<String> = buildCustomTraktClientIdFlow()
    val customTraktClientSecret: Flow<String> = buildCustomTraktClientSecretFlow()
    val customMalClientId: Flow<String> = buildCustomMalClientIdFlow()
    val customSimklClientId: Flow<String> = buildCustomSimklClientIdFlow()
    val customSimklClientSecret: Flow<String> = buildCustomSimklClientSecretFlow()
    suspend fun updateCustomTrackerCredentials(traktClientId: String, traktClientSecret: String, malClientId: String, simklClientId: String, simklClientSecret: String) = updateCustomTrackerCredentialsImpl(traktClientId, traktClientSecret, malClientId, simklClientId, simklClientSecret)
    val posterCardStyle: Flow<PosterCardStyle> = buildPosterCardStyleFlow()
    suspend fun updatePosterShowQuickProgress(enabled: Boolean) = updatePosterShowQuickProgressImpl(enabled)
    suspend fun updatePosterWidthDp(width: Int) = updatePosterWidthDpImpl(width)
    suspend fun updatePosterCornerRadiusDp(radius: Int) = updatePosterCornerRadiusDpImpl(radius)
    suspend fun updatePosterLandscape(landscape: Boolean) = updatePosterLandscapeImpl(landscape)
    suspend fun updatePosterHideLabels(hide: Boolean) = updatePosterHideLabelsImpl(hide)
    suspend fun updateAlwaysShowLandscapeClearlogo(enabled: Boolean) = updateAlwaysShowLandscapeClearlogoImpl(enabled)
    suspend fun updateCardDepthEnabled(enabled: Boolean) = updateCardDepthEnabledImpl(enabled)
    suspend fun updateCardDepthSettings(edgeStrength: Int, sheenStrength: Int) = updateCardDepthSettingsImpl(edgeStrength, sheenStrength)
    suspend fun updateCardDepthCoverage(coverage: Int) = updateCardDepthCoverageImpl(coverage)
    suspend fun updateCardDepthSurface(surface: String, enabled: Boolean) = updateCardDepthSurfaceImpl(surface, enabled)
    suspend fun resetPosterStyle() = resetPosterStyleImpl()
    val episodeLayoutMode: Flow<EpisodeLayoutMode> = buildEpisodeLayoutModeFlow()
    val episodeLayoutScale: Flow<Float> = buildEpisodeLayoutScaleFlow()
    val seasonViewMode: Flow<String> = buildSeasonViewModeFlow()
    suspend fun updateEpisodeLayoutMode(mode: EpisodeLayoutMode) = updateEpisodeLayoutModeImpl(mode)
    suspend fun updateEpisodeLayoutScale(scale: Float) = updateEpisodeLayoutScaleImpl(scale)
    suspend fun updateSeasonViewMode(mode: String) = updateSeasonViewModeImpl(mode)
    val customPosterUrlPattern: Flow<String> = buildCustomPosterUrlPatternFlow()
    suspend fun updateCustomPosterUrlPattern(pattern: String) = updateCustomPosterUrlPatternImpl(pattern)
    fun getArtSourcePriority(mediaType: MediaType) : Flow<List<String>> = getArtSourcePriorityImpl(mediaType)
    suspend fun updateArtSourcePriority(mediaType: MediaType, sources: List<String>) = updateArtSourcePriorityImpl(mediaType, sources)
    suspend fun resetArtSourcePriority(mediaType: MediaType) = resetArtSourcePriorityImpl(mediaType)
    fun getDisabledArtSources(mediaType: MediaType) : Flow<Set<String>> = getDisabledArtSourcesImpl(mediaType)
    suspend fun updateDisabledArtSources(mediaType: MediaType, disabled: Set<String>) = updateDisabledArtSourcesImpl(mediaType, disabled)
    fun getBannerArtSourcePriority(mediaType: MediaType) : Flow<List<String>> = getBannerArtSourcePriorityImpl(mediaType)
    suspend fun updateBannerArtSourcePriority(mediaType: MediaType, sources: List<String>) = updateBannerArtSourcePriorityImpl(mediaType, sources)
    suspend fun resetBannerArtSourcePriority(mediaType: MediaType) = resetBannerArtSourcePriorityImpl(mediaType)
    fun getBannerDisabledArtSources(mediaType: MediaType) : Flow<Set<String>> = getBannerDisabledArtSourcesImpl(mediaType)
    suspend fun updateBannerDisabledArtSources(mediaType: MediaType, disabled: Set<String>) = updateBannerDisabledArtSourcesImpl(mediaType, disabled)
    val hiddenRatingSourcesMap: Flow<Map<String, Set<String>>> = buildHiddenRatingSourcesMapFlow()
    suspend fun hideRatingSourceForEntry(entryKey: String, sourceKey: String) = hideRatingSourceForEntryImpl(entryKey, sourceKey)
    suspend fun unhideRatingSourceForEntry(entryKey: String, sourceKey: String) = unhideRatingSourceForEntryImpl(entryKey, sourceKey)
    suspend fun resetHiddenRatingSourcesForEntry(entryKey: String) = resetHiddenRatingSourcesForEntryImpl(entryKey)
    val detailsPageSectionOrder: Flow<List<DetailSectionItem>> = buildDetailsPageSectionOrderFlow()
    suspend fun setDetailsPageSectionOrder(items: List<DetailSectionItem>) = setDetailsPageSectionOrderImpl(items)
    val detailsPageSectionOrdersByMedia: Flow<Map<MediaType, List<DetailSectionItem>>> = buildDetailsPageSectionOrdersByMediaFlow()
    suspend fun setDetailsPageSectionOrderForMedia(mediaType: MediaType, items: List<DetailSectionItem>) = setDetailsPageSectionOrderForMediaImpl(mediaType, items)
    suspend fun resetDetailsPageSectionOrderForMedia(mediaType: MediaType) = resetDetailsPageSectionOrderForMediaImpl(mediaType)
    val editionsSwitcherStyle: Flow<EditionsSwitcherStyle> = buildEditionsSwitcherStyleFlow()
    suspend fun setEditionsSwitcherStyle(style: EditionsSwitcherStyle) = setEditionsSwitcherStyleImpl(style)
    val showExternalLaunchButton: Flow<Boolean> = buildShowExternalLaunchButtonFlow()
    suspend fun setShowExternalLaunchButton(enabled: Boolean) = setShowExternalLaunchButtonImpl(enabled)
    val externalLaunchButtonWidth: Flow<ExternalLaunchButtonWidth> = buildExternalLaunchButtonWidthFlow()
    suspend fun setExternalLaunchButtonWidth(width: ExternalLaunchButtonWidth) = setExternalLaunchButtonWidthImpl(width)
    val customEditionLabels: Flow<Map<Long, String>> = buildCustomEditionLabelsFlow()
    suspend fun setCustomEditionLabel(mediaId: Long, label: String?) = setCustomEditionLabelImpl(mediaId, label)
    val customSeriesSeasonConfigs: Flow<Map<Long, CustomSeriesSeasonConfig>> = buildCustomSeriesSeasonConfigsFlow()
    suspend fun updateCustomSeriesSeasonConfig(rootMediaId: Long, transform: (CustomSeriesSeasonConfig) -> CustomSeriesSeasonConfig) = updateCustomSeriesSeasonConfigImpl(rootMediaId, transform)
    suspend fun clearCustomSeriesSeasonConfig(rootMediaId: Long) = clearCustomSeriesSeasonConfigImpl(rootMediaId)
    val homeRowOrder: Flow<List<HomeRowItem>> = buildHomeRowOrderFlow()
    suspend fun setHomeRowOrder(items: List<HomeRowItem>) = setHomeRowOrderImpl(items)
    val homeHeroSource: Flow<HomeHeroSource> = buildHomeHeroSourceFlow()
    suspend fun setHomeHeroSource(source: HomeHeroSource) = setHomeHeroSourceImpl(source)
    val continueTrackingStyle: Flow<ContinueTrackingStyle> = buildContinueTrackingStyleFlow()
    suspend fun setContinueTrackingStyle(style: ContinueTrackingStyle) = setContinueTrackingStyleImpl(style)
    val homeHeroSettings: Flow<HomeHeroSettings> = buildHomeHeroSettingsFlow()
    suspend fun setHomeHeroEnabled(enabled: Boolean) = setHomeHeroEnabledImpl(enabled)
    suspend fun setHomeHeroSources(sources: Set<String>) = setHomeHeroSourcesImpl(sources)
    suspend fun setHomeHeroCategoryMode(mode: String) = setHomeHeroCategoryModeImpl(mode)
    suspend fun setHomeHeroCategories(categories: Set<String>) = setHomeHeroCategoriesImpl(categories)
    suspend fun setHomeHeroCustomCategoryIds(ids: Set<Long>) = setHomeHeroCustomCategoryIdsImpl(ids)
    suspend fun setHomeHeroSlideCount(count: Int) = setHomeHeroSlideCountImpl(count)
    suspend fun setHomeHeroSlideOrder(order: String) = setHomeHeroSlideOrderImpl(order)
    suspend fun setHomeHeroRotateSeconds(seconds: Int) = setHomeHeroRotateSecondsImpl(seconds)
    suspend fun setHomeHeroHeightPreset(preset: String) = setHomeHeroHeightPresetImpl(preset)
    suspend fun setHomeContinueQuickPlus(enabled: Boolean) = setHomeContinueQuickPlusImpl(enabled)
    suspend fun setHomeDashboardStyle(style: String) = setHomeDashboardStyleImpl(style)
    suspend fun setHomeHeroAutoRotate(enabled: Boolean) = setHomeHeroAutoRotateImpl(enabled)
    suspend fun setHomeHeroDimBanner(enabled: Boolean) = setHomeHeroDimBannerImpl(enabled)
    suspend fun setHomeHeroAllowCroppedFallback(enabled: Boolean) = setHomeHeroAllowCroppedFallbackImpl(enabled)
    suspend fun setHomeHeroStrictMode(enabled: Boolean) = setHomeHeroStrictModeImpl(enabled)
    suspend fun setHomeHeroStrictRequirements(reqs: Set<String>) = setHomeHeroStrictRequirementsImpl(reqs)
    suspend fun setHomeHeroMetadataLayout(layout: Int) = setHomeHeroMetadataLayoutImpl(layout)
    suspend fun setHomeHeroShowRatings(enabled: Boolean) = setHomeHeroShowRatingsImpl(enabled)
    suspend fun setHomeHeroRatingFormat(format: Int) = setHomeHeroRatingFormatImpl(format)
    suspend fun setHomeHeroShowUnreadBadge(enabled: Boolean) = setHomeHeroShowUnreadBadgeImpl(enabled)
    suspend fun setHomeHeroStatusFilters(statuses: Set<String>) = setHomeHeroStatusFiltersImpl(statuses)
    suspend fun setHomeShelfPosterSize(size: HomeShelfPosterSize) = setHomeShelfPosterSizeImpl(size)
    suspend fun setHomeShelfPosterWidthDp(widthDp: Int) = setHomeShelfPosterWidthDpImpl(widthDp)
    suspend fun setHomeShelfItemLimit(limit: Int) = setHomeShelfItemLimitImpl(limit)
    suspend fun setHomeDefaultCategory(category: MediaType) = setHomeDefaultCategoryImpl(category)
    suspend fun resetHomeAndHeroDefaults() = resetHomeAndHeroDefaultsImpl()
    val libraryViewMode: Flow<String> = buildLibraryViewModeFlow()
    suspend fun setLibraryViewMode(mode: String) = setLibraryViewModeImpl(mode)
    val librarySortMode: Flow<String> = buildLibrarySortModeFlow()
    suspend fun setLibrarySortMode(mode: String) = setLibrarySortModeImpl(mode)
    val chimanewLibrarySettings: Flow<ChimanewLibrarySettings> = buildChimanewLibrarySettingsFlow()
    val categoryAssignments: Flow<Map<Long, Set<Long>>> = buildCategoryAssignmentsFlow()
    suspend fun setChimanewDisplayMode(mode: LibraryDisplayMode) = setChimanewDisplayModeImpl(mode)
    suspend fun setChimanewPortraitColumns(cols: Int) = setChimanewPortraitColumnsImpl(cols)
    suspend fun setChimanewLandscapeColumns(cols: Int) = setChimanewLandscapeColumnsImpl(cols)
    suspend fun setChimanewGroupMode(mode: LibraryGroupMode) = setChimanewGroupModeImpl(mode)
    suspend fun setChimanewSort(option: LibrarySortOption, ascending: Boolean) = setChimanewSortImpl(option, ascending)
    suspend fun setChimanewTriStateFilter(key: String, state: TriStateFilter) = setChimanewTriStateFilterImpl(key, state)
    suspend fun setChimanewFilterMediaTypes(types: Set<String>) = setChimanewFilterMediaTypesImpl(types)
    suspend fun setChimanewFilterTrackers(trackers: Set<String>) = setChimanewFilterTrackersImpl(trackers)
    suspend fun setChimanewFilterCategorySets(includeIds: Set<Long>, excludeIds: Set<Long>) = setChimanewFilterCategorySetsImpl(includeIds, excludeIds)
    suspend fun setChimanewOverlayToggle(key: String, enabled: Boolean) = setChimanewOverlayToggleImpl(key, enabled)
    suspend fun setDefaultLibraryCategoryId(categoryId: Long?) = setDefaultLibraryCategoryIdImpl(categoryId)
    suspend fun resetChimanewLibraryFilters() = resetChimanewLibraryFiltersImpl()
    suspend fun setFilterGroupsOnly(enabled: Boolean) = setFilterGroupsOnlyImpl(enabled)
    suspend fun setFilterLocalEpubsOnly(enabled: Boolean) = setFilterLocalEpubsOnlyImpl(enabled)
    val localBooksSettings: Flow<LocalBooksSettings> = buildLocalBooksSettingsFlow()
    suspend fun updateLocalBooksSettings(transform: (LocalBooksSettings) -> LocalBooksSettings) = updateLocalBooksSettingsImpl(transform)
    val chimanewBridgeSettings: Flow<ChimanewBridgeSettings> = buildChimanewBridgeSettingsFlow()
    suspend fun updateChimanewBridgeSettings(transform: (ChimanewBridgeSettings) -> ChimanewBridgeSettings) = updateChimanewBridgeSettingsImpl(transform)
    val catalogAddonsSettings: Flow<CatalogAddonsSettings> = buildCatalogAddonsSettingsFlow()
    suspend fun updateCatalogAddonsSettings(transform: (CatalogAddonsSettings) -> CatalogAddonsSettings) = updateCatalogAddonsSettingsImpl(transform)
    suspend fun setHomeAddonRailEnabled(railId: String, enabled: Boolean) = setHomeAddonRailEnabledImpl(railId, enabled)
    suspend fun setLibraryGroupCardStyle(style: LibraryGroupCardStyle) = setLibraryGroupCardStyleImpl(style)
    suspend fun setShowGroupMediumLabels(enabled: Boolean) = setShowGroupMediumLabelsImpl(enabled)
    suspend fun setOpenedGroupGridView(isGrid: Boolean) = setOpenedGroupGridViewImpl(isGrid)
    val groupGlobalDefaults: Flow<GroupViewSettings> = buildGroupGlobalDefaultsFlow()
    val perGroupViewSettings: Flow<Map<Long, GroupViewSettings>> = buildPerGroupViewSettingsFlow()
    suspend fun updateGroupGlobalDefaults(transform: (GroupViewSettings) -> GroupViewSettings) = updateGroupGlobalDefaultsImpl(transform)
    suspend fun applyGroupSettingsAsGlobalDefault(settings: GroupViewSettings) = applyGroupSettingsAsGlobalDefaultImpl(settings)
    suspend fun updatePerGroupSettings(groupId: Long, transform: (GroupViewSettings) -> GroupViewSettings) = updatePerGroupSettingsImpl(groupId, transform)
    suspend fun resetPerGroupSettings(groupId: Long) = resetPerGroupSettingsImpl(groupId)
    suspend fun cleanupDeletedGroups(groupIds: Collection<Long>) = cleanupDeletedGroupsImpl(groupIds)
    val promptCategoriesOnAdd: Flow<Boolean> = buildPromptCategoriesOnAddFlow()
    suspend fun setPromptCategoriesOnAdd(enabled: Boolean) = setPromptCategoriesOnAddImpl(enabled)
    val promptGroupOnAdd: Flow<Boolean> = buildPromptGroupOnAddFlow()
    suspend fun setPromptGroupOnAdd(enabled: Boolean) = setPromptGroupOnAddImpl(enabled)
    val promptCategoriesInQueue: Flow<Boolean> = buildPromptCategoriesInQueueFlow()
    suspend fun setPromptCategoriesInQueue(enabled: Boolean) = setPromptCategoriesInQueueImpl(enabled)
    val promptGroupInQueue: Flow<Boolean> = buildPromptGroupInQueueFlow()
    suspend fun setPromptGroupInQueue(enabled: Boolean) = setPromptGroupInQueueImpl(enabled)
    val showHeroTitleLogos: Flow<Boolean> = buildShowHeroTitleLogosFlow()
    suspend fun setShowHeroTitleLogos(enabled: Boolean) = setShowHeroTitleLogosImpl(enabled)
    val hasCompletedOnboarding: Flow<Boolean> = buildHasCompletedOnboardingFlow()
    suspend fun setHasCompletedOnboarding(completed: Boolean) = setHasCompletedOnboardingImpl(completed)
    val hasAcceptedDantotsuRules: Flow<Boolean> = buildHasAcceptedDantotsuRulesFlow()
    suspend fun setHasAcceptedDantotsuRules(accepted: Boolean) = setHasAcceptedDantotsuRulesImpl(accepted)
    val hasSeenDiscordInvitePrompt: Flow<Boolean> = buildHasSeenDiscordInvitePromptFlow()
    suspend fun setHasSeenDiscordInvitePrompt(seen: Boolean) = setHasSeenDiscordInvitePromptImpl(seen)
    val checkUpdatesOnStartup: Flow<Boolean> = buildCheckUpdatesOnStartupFlow()
    suspend fun setCheckUpdatesOnStartup(enabled: Boolean) = setCheckUpdatesOnStartupImpl(enabled)
    val crossMediumEditionOrders: Flow<Map<String, List<Long>>> = buildCrossMediumEditionOrdersFlow()
    suspend fun updateCrossMediumEditionOrder(groupId: String, orderedMediaIds: List<Long>) = updateCrossMediumEditionOrderImpl(groupId, orderedMediaIds)
    suspend fun setMediaCategories(mediaId: Long, categoryIds: Set<Long>) = setMediaCategoriesImpl(mediaId, categoryIds)
    suspend fun setCategoriesForMediaBatch(mediaIds: Collection<Long>, categoryIds: Set<Long>) = setCategoriesForMediaBatchImpl(mediaIds, categoryIds)
    suspend fun assignCategoriesToMediaBatch(mediaIds: Collection<Long>, addIds: Set<Long>, removeIds: Set<Long>) = assignCategoriesToMediaBatchImpl(mediaIds, addIds, removeIds)
    suspend fun removeCategoryFromAllMedia(categoryId: Long) = removeCategoryFromAllMediaImpl(categoryId)
    val vnSpoilerLevel: Flow<VnSpoilerLevel> = buildVnSpoilerLevelFlow()
    suspend fun updateVnSpoilerLevel(level: VnSpoilerLevel) = updateVnSpoilerLevelImpl(level)
    val vnNsfwFilterMode: Flow<VnNsfwFilterMode> = buildVnNsfwFilterModeFlow()
    suspend fun updateVnNsfwFilterMode(mode: VnNsfwFilterMode) = updateVnNsfwFilterModeImpl(mode)
    val fanfictionEnabled: Flow<Boolean> = buildFanfictionEnabledFlow()
    suspend fun updateFanfictionEnabled(enabled: Boolean) = updateFanfictionEnabledImpl(enabled)
    val fanficNsfwFilterMode: Flow<VnNsfwFilterMode> = buildFanficNsfwFilterModeFlow()
    suspend fun updateFanficNsfwFilterMode(mode: VnNsfwFilterMode) = updateFanficNsfwFilterModeImpl(mode)
    val universalHeroBannerBlur: Flow<HeroBannerBlurLevel> = buildUniversalHeroBannerBlurFlow()
    val categoryHeroBannerBlurOverrides: Flow<Map<String, HeroBannerBlurLevel>> = buildCategoryHeroBannerBlurOverridesFlow()
    suspend fun updateUniversalHeroBannerBlur(level: HeroBannerBlurLevel) = updateUniversalHeroBannerBlurImpl(level)
    suspend fun updateCategoryHeroBannerBlurOverride(type: MediaType, level: HeroBannerBlurLevel?) = updateCategoryHeroBannerBlurOverrideImpl(type, level)
    suspend fun clearAllCategoryHeroBannerBlurOverrides() = clearAllCategoryHeroBannerBlurOverridesImpl()
    val heroMultiRatingsCache: Flow<Map<String, CachedMultiRatings>> = buildHeroMultiRatingsCacheFlow()
    val heroClearLogoCache: Flow<Map<String, String>> = buildHeroClearLogoCacheFlow()
    suspend fun putHeroClearLogo(key: String, url: String) = putHeroClearLogoImpl(key, url)
    suspend fun mergeCachedMultiRatings(key: String, incoming: CachedMultiRatings) = mergeCachedMultiRatingsImpl(key, incoming)
    val performanceSettings: Flow<PerformanceSettings> = buildPerformanceSettingsFlow()
    suspend fun setPerformanceModeEnabled(enabled: Boolean) = setPerformanceModeEnabledImpl(enabled)
    suspend fun setFloatingBarGlassStyle(style: FloatingBarGlassStyle) = setFloatingBarGlassStyleImpl(style)
    suspend fun setPerformanceOption(key: String, enabled: Boolean) = setPerformanceOptionImpl(key, enabled)
    suspend fun resetPerformanceSettings() = resetPerformanceSettingsImpl()
    val mediaCategoryPrefs: Flow<MediaCategoryPrefs> = buildMediaCategoryPrefsFlow()
    suspend fun updateMediaTabOrder(order: List<MediaTabKey>) = updateMediaTabOrderImpl(order)
    suspend fun setMediaTabHidden(tab: MediaTabKey, hidden: Boolean) = setMediaTabHiddenImpl(tab, hidden)
    suspend fun updateMediaTypeOrder(order: List<MediaType>) = updateMediaTypeOrderImpl(order)
    suspend fun setMediaTypeHidden(type: MediaType, hidden: Boolean) = setMediaTypeHiddenImpl(type, hidden)
    suspend fun resetMediaCategoryPrefs() = resetMediaCategoryPrefsImpl()
    val watchProviderRegion: Flow<String> = buildWatchProviderRegionFlow()
    suspend fun setWatchProviderRegion(regionCode: String) = setWatchProviderRegionImpl(regionCode)
    val releaseAlertSettings: Flow<ReleaseAlertSettings> = buildReleaseAlertSettingsFlow()
    suspend fun updateReleaseAlertSettings(enabled: Boolean? = null, discordWebhookUrl: String? = null, telegramBotToken: String? = null, telegramChatId: String? = null, currentlyTrackingOnly: Boolean? = null, includeArtwork: Boolean? = null, enabledMediaTypes: Set<String>? = null) = updateReleaseAlertSettingsImpl(enabled, discordWebhookUrl, telegramBotToken, telegramChatId, currentlyTrackingOnly, includeArtwork, enabledMediaTypes)
    val calendarHideDroppedAndOnHold: Flow<Boolean> = buildCalendarHideDroppedAndOnHoldFlow()
    suspend fun setCalendarHideDroppedAndOnHold(hide: Boolean) = setCalendarHideDroppedAndOnHoldImpl(hide)
    val mdblistTrackerEnabled: Flow<Boolean> = buildMdblistTrackerEnabledFlow()
    suspend fun setMdblistTrackerEnabled(enabled: Boolean) = setMdblistTrackerEnabledImpl(enabled)
    val localEpubFilterByMoonShelf: Flow<Boolean> = buildLocalEpubFilterByMoonShelfFlow()
    suspend fun setLocalEpubFilterByMoonShelf(enabled: Boolean) = setLocalEpubFilterByMoonShelfImpl(enabled)
    suspend fun saveLastHeroSnapshot(bannerUrl: String?, logoUrl: String?) = saveLastHeroSnapshotImpl(bannerUrl, logoUrl)
    suspend fun clearHeroClearLogos() = clearHeroClearLogosImpl()
    suspend fun removeHeroClearLogoKeys(keys: Collection<String>) = removeHeroClearLogoKeysImpl(keys)
    suspend fun removeHeroMultiRatingKeys(keys: Collection<String>) = removeHeroMultiRatingKeysImpl(keys)
    val homeUnifiedShelfOrder: Flow<List<String>> = buildHomeUnifiedShelfOrderFlow()
    suspend fun setHomeUnifiedShelfOrder(ids: List<String>) = setHomeUnifiedShelfOrderImpl(ids)
    val perTabLibraryFilters: Flow<Map<String, CategoryLibraryFilterState>> = buildPerTabLibraryFiltersFlow()
    suspend fun updateTabLibraryFilter(tabKey: String, transform: (CategoryLibraryFilterState) -> CategoryLibraryFilterState) = updateTabLibraryFilterImpl(tabKey, transform)
    suspend fun resetTabLibraryFilter(tabKey: String) = resetTabLibraryFilterImpl(tabKey)
    suspend fun updateAllTabsLibraryFilter(tabKeys: Collection<String>, transform: (CategoryLibraryFilterState) -> CategoryLibraryFilterState) = updateAllTabsLibraryFilterImpl(tabKeys, transform)
    suspend fun resetAllTabsLibraryFilters() = resetAllTabsLibraryFiltersImpl()
    val hideUnratedPosterRatings: Flow<Boolean> = buildHideUnratedPosterRatingsFlow()
    suspend fun setHideUnratedPosterRatings(hide: Boolean) = setHideUnratedPosterRatingsImpl(hide)
    val hideUserPosterRatings: Flow<Boolean> = buildHideUserPosterRatingsFlow()
    suspend fun setHideUserPosterRatings(hide: Boolean) = setHideUserPosterRatingsImpl(hide)
    val unboundTrackerKeys: Flow<Map<Long, Set<String>>> = buildUnboundTrackerKeysFlow()
    suspend fun markAllTrackersUnbound(mediaId: Long) = markAllTrackersUnboundImpl(mediaId)
    suspend fun markAllLibraryTrackersUnbound(mediaIds: Collection<Long>) = markAllLibraryTrackersUnboundImpl(mediaIds)
    suspend fun markTrackerUnbound(mediaId: Long, trackerKey: String) = markTrackerUnboundImpl(mediaId, trackerKey)
    suspend fun markTrackerManuallyBound(mediaId: Long, trackerKey: String) = markTrackerManuallyBoundImpl(mediaId, trackerKey)
    val readerThemeSettings: Flow<ReaderThemeSettings> = buildReaderThemeSettingsFlow()
    suspend fun updateReaderThemeSettings(transform: (ReaderThemeSettings) -> ReaderThemeSettings) = updateReaderThemeSettingsImpl(transform)
    suspend fun setReaderThemeSettings(next: ReaderThemeSettings) = setReaderThemeSettingsImpl(next)
    val combineBooksAndNovels: Flow<Boolean> = buildCombineBooksAndNovelsFlow()
    suspend fun setCombineBooksAndNovels(enabled: Boolean) = setCombineBooksAndNovelsImpl(enabled)
    val readerSearchHistory: Flow<List<String>> = buildReaderSearchHistoryFlow()
    suspend fun addReaderSearchQuery(query: String) = addReaderSearchQueryImpl(query)
    suspend fun removeReaderSearchQuery(query: String) = removeReaderSearchQueryImpl(query)
    suspend fun clearReaderSearchHistory() = clearReaderSearchHistoryImpl()
    val importedBackupBookKeys: Flow<Set<String>> = buildImportedBackupBookKeysFlow()
    suspend fun setImportedBackupBookKeys(keys: Set<String>) = setImportedBackupBookKeysImpl(keys)
    val noCoverEpubSentinels: Flow<Set<String>> = buildNoCoverEpubSentinelsFlow()
    suspend fun addNoCoverEpubSentinel(entry: String) = addNoCoverEpubSentinelImpl(entry)
    val pinnedMediaIds: Flow<Set<Long>> = buildPinnedMediaIdsFlow()
    val pinnedGroupIds: Flow<Set<Long>> = buildPinnedGroupIdsFlow()
    val manualTotalProgressIds: Flow<Set<Long>> = buildManualTotalProgressIdsFlow()
    suspend fun setManualTotalProgressLocked(mediaId: Long, locked: Boolean) = setManualTotalProgressLockedImpl(mediaId, locked)
    val dismissedChimanewMangaIds: Flow<Set<Long>> = buildDismissedChimanewMangaIdsFlow()
    suspend fun addDismissedChimanewMangaId(chimanewMangaId: Long) = addDismissedChimanewMangaIdImpl(chimanewMangaId)
    suspend fun clearDismissedChimanewMangaIds() = clearDismissedChimanewMangaIdsImpl()
    val deletedReaderAnnotationKeys: Flow<Set<String>> = buildDeletedReaderAnnotationKeysFlow()
    val audiobookSettings: Flow<com.omnitrack.app.data.audiobook.AudiobookSettings> = buildAudiobookSettingsFlow()
    suspend fun setAudiobookSettings(settings: com.omnitrack.app.data.audiobook.AudiobookSettings) = setAudiobookSettingsImpl(settings)
    suspend fun updateAudiobookSettings(transform: (com.omnitrack.app.data.audiobook.AudiobookSettings) -> com.omnitrack.app.data.audiobook.AudiobookSettings) = updateAudiobookSettingsImpl(transform)
    suspend fun addDeletedReaderAnnotationKeys(keys: Collection<String>) = addDeletedReaderAnnotationKeysImpl(keys)
    suspend fun removeDeletedReaderAnnotationKeys(keys: Collection<String>) = removeDeletedReaderAnnotationKeysImpl(keys)
    suspend fun togglePinSelection(mediaIds: Set<Long>, groupIds: Set<Long>) : Boolean = togglePinSelectionImpl(mediaIds, groupIds)
    val importedBackupBookTitles: Flow<Map<String, String>> = buildImportedBackupBookTitlesFlow()
    suspend fun setImportedBackupBookTitles(titles: Map<String, String>, merge: Boolean = true) = setImportedBackupBookTitlesImpl(titles, merge)
    val importedMoonGroupOrder: Flow<Map<String, List<String>>> = buildImportedMoonGroupOrderFlow()
    suspend fun setImportedMoonGroupOrder(orderMap: Map<String, List<String>>, merge: Boolean = true) = setImportedMoonGroupOrderImpl(orderMap, merge)
    val perEntryProgressUnits: Flow<Map<Long, String>> = buildPerEntryProgressUnitsFlow()
    suspend fun setEntryProgressUnit(mediaId: Long, unit: String) = setEntryProgressUnitImpl(mediaId, unit)
    val categoryEpisodeLayoutModes: Flow<Map<String, EpisodeLayoutMode>> = buildCategoryEpisodeLayoutModesFlow()
    val perEntryEpisodeLayoutModes: Flow<Map<Long, EpisodeLayoutMode>> = buildPerEntryEpisodeLayoutModesFlow()
    suspend fun setCategoryEpisodeLayoutMode(mediaTypeKey: String, mode: EpisodeLayoutMode?) = setCategoryEpisodeLayoutModeImpl(mediaTypeKey, mode)
    suspend fun setEntryEpisodeLayoutMode(mediaId: Long, mode: EpisodeLayoutMode?) = setEntryEpisodeLayoutModeImpl(mediaId, mode)
    val pinnedSubfolderGroups: Flow<Map<Long, Set<String>>> = buildPinnedSubfolderGroupsFlow()
    suspend fun togglePinnedSubfolderGroup(mediaId: Long, groupName: String) = togglePinnedSubfolderGroupImpl(mediaId, groupName)
    val trackerAutoBindEnabled: Flow<Boolean> = buildTrackerAutoBindEnabledFlow()
    suspend fun setTrackerAutoBindEnabled(enabled: Boolean) = setTrackerAutoBindEnabledImpl(enabled)
    val trackerAutoPullEnabled: Flow<Boolean> = buildTrackerAutoPullEnabledFlow()
    suspend fun setTrackerAutoPullEnabled(enabled: Boolean) = setTrackerAutoPullEnabledImpl(enabled)
    val trackerAutoPushEnabled: Flow<Boolean> = buildTrackerAutoPushEnabledFlow()
    suspend fun setTrackerAutoPushEnabled(enabled: Boolean) = setTrackerAutoPushEnabledImpl(enabled)
    val customMdblistClientId: Flow<String> = buildCustomMdblistClientIdFlow()
    suspend fun updateCustomMdblistClientId(clientId: String) = updateCustomMdblistClientIdImpl(clientId)
    suspend fun loadLastHeroSnapshot() : Pair<String, String> = loadLastHeroSnapshotImpl()
    suspend fun recordNotifiedReleaseKeys(newKeys: Set<String>) = recordNotifiedReleaseKeysImpl(newKeys)

}
