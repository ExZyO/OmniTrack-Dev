package com.omnitrack.app.data.search

import androidx.compose.runtime.Immutable
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.network.NetworkPacer
import com.omnitrack.app.data.sync.TrackerAccountVerifier
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

@Immutable
data class StreamingProviderChip(
    val providerId: Int,
    val name: String,
    val logoUrl: String
)

/**
 * Universal Multi-Vertical OmniSearch Engine.
 * Runs parallel async queries across AniList, MangaDex, Bangumi, TMDb/TVMaze, Steam, and VNDB.
 * Every call is strictly paced through [NetworkPacer] to avoid HTTP 429 rate limits.
 */
class OmniSearchRepository(
    internal val client: OkHttpClient = com.omnitrack.app.data.network.NetworkClient.getClient()
) {
    companion object {
        internal val providerSearchCache = java.util.concurrent.ConcurrentHashMap<String, List<SearchResultItem>>()
        internal val discoverShelfCache = java.util.concurrent.ConcurrentHashMap<String, List<SearchResultItem>>()
        internal val wikidataAliasCache = java.util.concurrent.ConcurrentHashMap<String, List<Pair<String, String>>>()
        internal val mangaUpdatesAliasCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
        internal val streamingProvidersCache = java.util.concurrent.ConcurrentHashMap<String, List<StreamingProviderChip>>()
        internal val cachedCriticsPickByKey = java.util.concurrent.ConcurrentHashMap<String, SearchResultItem>()

        fun cleanSynopsis(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val stripped = raw
                .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("""</p\s*>""", RegexOption.IGNORE_CASE), "\n\n")
                .replace(Regex("""<[^>]*>"""), "")
            return com.omnitrack.app.util.HtmlEntityDecoder.decode(stripped)
                .replace(Regex("""[ \t]+\n"""), "\n")
                .replace(Regex("""\n[ \t]+"""), "\n")
                .replace(Regex("""\n{3,}"""), "\n\n")
                .replace(Regex("""\s*[\(\[]\s*$"""), "")
                .trim()
                .ifBlank { null }
        }
    }

    internal val json = Json { ignoreUnknownKeys = true; isLenient = true }

    internal val providerPriority = mapOf(
        "AniList" to 1,
        "TVDB" to 2,
        "TMDb" to 3,
        "MAL" to 4,
        "Kitsu" to 5,
        "Cinemeta" to 5,
        "RanobeDB" to 6,
        "Goodreads" to 7,
        "MangaDex" to 7,
        "MangaUpdates" to 8,
        "IGDB" to 8,
        "Steam" to 9,
        "VNDB" to 10,
        "Bangumi" to 11,
        "Hardcover" to 6,
        "Comic Vine" to 6,
        "Metron" to 7,
        "Open Library" to 8,
        "OpenLibrary" to 8,
        "Apple Books" to 9,
        "Apple Audiobooks" to 9,
        "PoetryDB" to 10,
        "Syosetu" to 12,
        "WLNUpdates" to 14,
        "Google Books" to 15
    )

    internal val jikanClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(2500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(4000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    internal val novelAliasMap = mapOf(
        "reverend insanity" to "蛊真人",
        "lord of the mysteries" to "诡秘之主",
        "omniscient reader" to "全知读者视角",
        "omniscient reader's viewpoint" to "全知读者视角",
        "coiling dragon" to "盘龙",
        "against the gods" to "逆天邪神",
        "martial world" to "武极天下",
        "renegade immortal" to "仙逆",
        "a will eternal" to "一念永恒",
        "battle through the heavens" to "斗破苍穹",
        "perfect world" to "完美世界",
        "shrouding the heavens" to "遮天",
        "swallowed star" to "吞噬星空",
        "i shall seal the heavens" to "我欲封天",
        "tales of demons and gods" to "妖神记",
        "solo leveling" to "나 혼자만 레벨업",
        "the beginning after the end" to "The Beginning After the End"
    )

    internal fun JsonElement?.cleanString(): String? {
        if (this == null || this is JsonNull) return null
        val str = try { this.jsonPrimitive.contentOrNull?.trim() } catch (_: Exception) { null } ?: return null
        return if (str.equals("null", ignoreCase = true) || str.isBlank()) null else str
    }

    internal fun String?.cleanString(): String? {
        if (this == null) return null
        val trimmed = this.trim()
        return if (trimmed.equals("null", ignoreCase = true) || trimmed.isBlank()) null else trimmed
    }

    // Delegating wrappers: bodies moved to OmniSearchRepository*.kt extension files (pure move).
    suspend fun searchAll(query: String, filter: MediaType = MediaType.ALL, tmdbApiKey: String? = null, onPartialResults: ((List<SearchResultItem>) -> Unit)? = null) : List<SearchResultItem> = searchAllImpl(query, filter, tmdbApiKey, onPartialResults)
    suspend fun fetchDiscoverGamesShelves(shelf: String, page: Int = 1) : List<SearchResultItem> = fetchDiscoverGamesShelvesImpl(shelf, page)
    suspend fun fetchDiscoverBooksShelves(shelf: String, page: Int = 1) : List<SearchResultItem> = fetchDiscoverBooksShelvesImpl(shelf, page)
    suspend fun fetchDiscoverAnimeShelves(shelf: String, page: Int = 1) : List<SearchResultItem> = fetchDiscoverAnimeShelvesImpl(shelf, page)
    suspend fun fetchDiscoverMangaShelves(shelf: String, page: Int = 1) : List<SearchResultItem> = fetchDiscoverMangaShelvesImpl(shelf, page)
    suspend fun fetchDiscoverNovelsShelves(shelf: String, page: Int = 1) : List<SearchResultItem> = fetchDiscoverNovelsShelvesImpl(shelf, page)
    suspend fun fetchDiscoverShowsShelves(shelf: String, tmdbApiKey: String? = null, page: Int = 1) : List<SearchResultItem> = fetchDiscoverShowsShelvesImpl(shelf, tmdbApiKey, page)
    suspend fun fetchDiscoverMoviesShelves(shelf: String, tmdbApiKey: String? = null, page: Int = 1) : List<SearchResultItem> = fetchDiscoverMoviesShelvesImpl(shelf, tmdbApiKey, page)
    suspend fun fetchDiscoverVisualNovelsShelves(shelf: String, page: Int = 1) : List<SearchResultItem> = fetchDiscoverVisualNovelsShelvesImpl(shelf, page)
    suspend fun fetchDiscoverComicsShelves(shelf: String, page: Int = 1) : List<SearchResultItem> = fetchDiscoverComicsShelvesImpl(shelf, page)
    suspend fun fetchPopularStreamingProviders(regionCode: String, tmdbApiKey: String? = null) : List<StreamingProviderChip> = fetchPopularStreamingProvidersImpl(regionCode, tmdbApiKey)
    suspend fun fetchStreamingServiceTitles(providerId: Int, regionCode: String, mediaFilter: MediaType, tmdbApiKey: String? = null) : List<SearchResultItem> = fetchStreamingServiceTitlesImpl(providerId, regionCode, mediaFilter, tmdbApiKey)
    suspend fun fetchTop10Today(mediaFilter: MediaType, tmdbApiKey: String? = null) : List<SearchResultItem> = fetchTop10TodayImpl(mediaFilter, tmdbApiKey)
    suspend fun fetchCuratedDiscoverRow(rowKey: String, tmdbApiKey: String? = null) : List<SearchResultItem> = fetchCuratedDiscoverRowImpl(rowKey, tmdbApiKey)
    suspend fun fetchTasteMatchedPicks(seed: MediaCardSummary, tmdbApiKey: String? = null) : List<SearchResultItem> = fetchTasteMatchedPicksImpl(seed, tmdbApiKey)
    suspend fun fetchDailyCriticsPick(tmdbApiKey: String? = null, mediaType: MediaType = MediaType.ALL) : SearchResultItem? = fetchDailyCriticsPickImpl(tmdbApiKey, mediaType)

}
