package com.omnitrack.app.data.artwork

import com.omnitrack.app.data.enrichment.IgdbApiClient
import com.omnitrack.app.data.enrichment.toArtworkCandidates
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PreferenceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class ArtworkWaterfallRepository(
    internal val preferenceManager: PreferenceManager? = null,
    internal val client: OkHttpClient = com.omnitrack.app.data.network.NetworkClient.sharedClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .addInterceptor { chain: okhttp3.Interceptor.Chain ->
            val orig = chain.request()
            val builder = orig.newBuilder()
            if (orig.header("User-Agent") == null) {
                builder.header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
                )
            }
            if (orig.header("Accept") == null) {
                builder.header("Accept", "application/json")
            }
            chain.proceed(builder.build())
        }
        .build()
) {

    internal val json = Json { ignoreUnknownKeys = true; isLenient = true }

    internal val jikanClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    internal data class AniListBridgeData(
        val anilistId: Long? = null,
        val malId: Long? = null,
        val countryOfOrigin: String? = null,
        val nativeTitle: String? = null,
        val romajiTitle: String? = null,
        val englishTitle: String? = null,
        val synonyms: List<String> = emptyList(),
        val candidates: List<ArtworkCandidate> = emptyList()
    )

    suspend fun searchArtworkCandidates(
        title: String,
        mediaType: MediaType,
        anilistId: Long? = null,
        malId: Long? = null,
        mangadexId: String? = null,
        nativeTitle: String? = null,
        romajiTitle: String? = null,
        originCountry: String? = null,
        defaultCoverUrl: String? = null,
        forceRefresh: Boolean = false,
        vndbId: String? = null,
        englishTitle: String? = null,
        steamAppId: Long? = null,
        openLibraryId: String? = null,
        hardcoverId: String? = null,
        bookAuthor: String? = null,
        comicVineId: Long? = null,
        initialCandidates: List<ArtworkCandidate> = emptyList(),
        onPartialResults: ((List<ArtworkCandidate>) -> Unit)? = null
    ): List<ArtworkCandidate> =
        searchArtworkCandidatesImpl(
            title = title,
            mediaType = mediaType,
            anilistId = anilistId,
            malId = malId,
            mangadexId = mangadexId,
            nativeTitle = nativeTitle,
            romajiTitle = romajiTitle,
            originCountry = originCountry,
            defaultCoverUrl = defaultCoverUrl,
            forceRefresh = forceRefresh,
            vndbId = vndbId,
            englishTitle = englishTitle,
            steamAppId = steamAppId,
            openLibraryId = openLibraryId,
            hardcoverId = hardcoverId,
            bookAuthor = bookAuthor,
            comicVineId = comicVineId,
            initialCandidates = initialCandidates,
            onPartialResults = onPartialResults
        )

    internal fun fetchAniListRosettaBridge(
        rawTitle: String,
        isAnime: Boolean,
        anilistId: Long? = null,
        malId: Long? = null
    ): AniListBridgeData =
        fetchAniListRosettaBridgeImpl(
            rawTitle = rawTitle,
            isAnime = isAnime,
            anilistId = anilistId,
            malId = malId
        )

    internal fun fetchAniListCovers(title: String, isAnime: Boolean): List<ArtworkCandidate> =
        fetchAniListCoversImpl(
            title = title,
            isAnime = isAnime
        )

    internal fun fetchMangaDexCoversByMangaId(mangaId: String): List<ArtworkCandidate> =
        fetchMangaDexCoversByMangaIdImpl(
            mangaId = mangaId
        )

    internal fun fetchMangaDexCovers(
        rawTitle: String,
        altTitle: String? = null,
        anilistId: Long? = null,
        malId: Long? = null,
        mangadexId: String? = null
    ): List<ArtworkCandidate> =
        fetchMangaDexCoversImpl(
            rawTitle = rawTitle,
            altTitle = altTitle,
            anilistId = anilistId,
            malId = malId,
            mangadexId = mangadexId
        )

    internal fun fetchNaverWebtoonCovers(query: String, globalQuery: String? = null): List<ArtworkCandidate> =
        fetchNaverWebtoonCoversImpl(
            query = query,
            globalQuery = globalQuery
        )

    internal fun fetchKuaikanCovers(query: String): List<ArtworkCandidate> = fetchKuaikanCoversImpl(query = query)

    internal fun fetchBookWalkerCovers(query: String): List<ArtworkCandidate> =
        fetchBookWalkerCoversImpl(
            query = query
        )

    internal fun fetchBangumiCovers(title: String, type: Int): List<ArtworkCandidate> =
        fetchBangumiCoversImpl(
            title = title,
            type = type
        )

    internal fun fetchKitsuCovers(title: String, isAnime: Boolean): List<ArtworkCandidate> =
        fetchKitsuCoversImpl(
            title = title,
            isAnime = isAnime
        )

    internal fun fetchJikanMangaPictures(malId: Long): List<ArtworkCandidate> =
        fetchJikanMangaPicturesImpl(
            malId = malId
        )

    internal fun fetchTvMazeCovers(title: String): List<ArtworkCandidate> = fetchTvMazeCoversImpl(title = title)

    internal data class VndbArtworkBundle(
        val candidates: List<ArtworkCandidate>,
        val steamAppId: Long? = null,
        val englishTitle: String? = null,
        val nativeTitle: String? = null,
        val igdbSlug: String? = null
    )

    internal suspend fun fetchSteamCovers(title: String, knownSteamAppId: Long? = null): List<ArtworkCandidate> =
        fetchSteamCoversImpl(
            title = title,
            knownSteamAppId = knownSteamAppId
        )

    internal suspend fun fetchSteamGridDbArtwork(
        title: String,
        steamAppId: Long?,
        apiKey: String
    ): List<ArtworkCandidate> = fetchSteamGridDbArtworkImpl(title = title, steamAppId = steamAppId, apiKey = apiKey)

    internal suspend fun fetchVndbArtwork(
        title: String,
        vndbId: String?,
        englishTitleHint: String?,
        onBatch: ((List<ArtworkCandidate>) -> Unit)? = null
    ): VndbArtworkBundle? =
        fetchVndbArtworkImpl(
            title = title,
            vndbId = vndbId,
            englishTitleHint = englishTitleHint,
            onBatch = onBatch
        )

    internal suspend fun fetchTmdbArtwork(title: String, isMovie: Boolean): List<ArtworkCandidate> =
        fetchTmdbArtworkImpl(
            title = title,
            isMovie = isMovie
        )

    internal fun fetchAppleBooksCovers(title: String, bookAuthor: String?): List<ArtworkCandidate> =
        fetchAppleBooksCoversImpl(
            title = title,
            bookAuthor = bookAuthor
        )

    internal fun fetchOpenLibraryEditionCovers(title: String, openLibraryId: String?): List<ArtworkCandidate> =
        fetchOpenLibraryEditionCoversImpl(
            title = title,
            openLibraryId = openLibraryId
        )

    internal fun fetchWikimediaBookIllustrations(title: String, bookAuthor: String?): List<ArtworkCandidate> =
        fetchWikimediaBookIllustrationsImpl(
            title = title,
            bookAuthor = bookAuthor
        )

    internal suspend fun fetchHardcoverBookArt(
        title: String,
        bookAuthor: String?,
        token: String,
        hardcoverId: String? = null
    ): List<ArtworkCandidate> =
        fetchHardcoverBookArtImpl(
            title = title,
            bookAuthor = bookAuthor,
            token = token,
            hardcoverId = hardcoverId
        )

    internal fun fetchGoogleBooksCovers(title: String): List<ArtworkCandidate> =
        fetchGoogleBooksCoversImpl(
            title = title
        )

    internal fun fetchComickCovers(title: String): List<ArtworkCandidate> = fetchComickCoversImpl(title = title)

    internal fun fetchWikidataNativeTitlesForArt(title: String): List<String> =
        fetchWikidataNativeTitlesForArtImpl(
            title = title
        )

    internal fun fetchRanobeDbCovers(title: String, nativeTitle: String?): List<ArtworkCandidate> =
        fetchRanobeDbCoversImpl(
            title = title,
            nativeTitle = nativeTitle
        )

    internal fun fetchAniListAdaptationBanners(title: String, nativeTitle: String?): List<ArtworkCandidate> =
        fetchAniListAdaptationBannersImpl(
            title = title,
            nativeTitle = nativeTitle
        )

    companion object {
        internal val candidateCache = ConcurrentHashMap<String, List<ArtworkCandidate>>()

        fun clearMemoryCache() {
            candidateCache.clear()
        }

        internal val MANGA_COVER_PRIORITY = mapOf(
            "BookWalker" to 1,
            "AniList" to 2,
            "Apple Books" to 3,
            "Hardcover" to 4,
            "Bangumi" to 5,
            "Open Library" to 6,
            "MangaDex" to 7,
            "Google Books" to 8,
            "Naver" to 9,
            "Kuaikan" to 10,
            "Kitsu" to 11,
            "MyAnimeList" to 12,
            "Comick" to 13,
            "RanobeDB" to 14,
            "Default" to 15
        )

        internal val MANGA_BANNER_PRIORITY = mapOf(
            "Naver" to 1,
            "Kuaikan" to 2,
            "Bangumi" to 3,
            "AniList" to 4,
            "Kitsu" to 5,
            "Default" to 6
        )

        internal val HANGUL_REGEX = Regex("[\\uAC00-\\uD7AF\\u1100-\\u11FF\\u3130-\\u318F]")
        internal val HANZI_REGEX = Regex("[\\u4E00-\\u9FFF\\u3400-\\u4DBF]")
        internal val JAPANESE_REGEX = Regex("[\\u3040-\\u309F\\u30A0-\\u30FF\\u4E00-\\u9FFF]")

        internal val BOOKWALKER_THUMB_ID_REGEX = Regex("thumbnailImage_([a-zA-Z0-9]+)\\.jpg")
        internal val BOOKWALKER_DATA_ORIGINAL_REGEX = Regex("data-original=[\"'](https://c\\.bookwalker\\.jp/[^\"']+)[\"']")
        internal val NAVER_BACK_IMAGE_REGEX = Regex("src=[\"'](https://[^\"']*backImage_[^\"']+)[\"']")
        internal val OG_IMAGE_REGEX = Regex("<meta\\s+property=[\"']og:image[\"']\\s+content=[\"']([^\"']+)[\"']")
        internal val WEBTOONS_CARD_LINK_REGEX = Regex("<a\\s+href=[\"'](https://www\\.webtoons\\.com/en/[^\"']+/list\\?title_no=\\d+)[\"']")
        internal val WEBTOONS_BG_REGEX = Regex("class=[\"']detail_bg[\"']\\s+style=[\"'][^\"']*url\\(['\"]?([^'\")]+)['\"]?\\)")

        internal val TITLE_STOP_WORDS = setOf(
            "the", "a", "an", "and", "or", "of", "in", "to", "for", "with",
            "on", "at", "by", "from", "is", "it", "s", "no", "not", "i", "me", "my"
        )

        fun containsHangul(text: String): Boolean = HANGUL_REGEX.containsMatchIn(text)
        fun containsHanzi(text: String): Boolean = HANZI_REGEX.containsMatchIn(text)
        fun containsJapanese(text: String): Boolean = JAPANESE_REGEX.containsMatchIn(text)

        fun cleanTitle(title: String): String {
            val cleaned = title
                .replace(Regex("\\s*[(\\[{].*?[)\\]}]"), " ")
                .replace(Regex("(?i)\\s*-\\s*(webtoon|manhwa|manga|comic|scanlations?|scan).*"), " ")
                .replace(Regex("(?i)\\s+(?:season|s)\\s*\\d+.*"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return cleaned.ifBlank { title.trim() }
        }

        fun normalizeForComparison(s: String): String {
            return s.lowercase()
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        fun isTitleMatch(queryTitle: String, candidateTitles: List<String>): Boolean {
            val qNorm = normalizeForComparison(queryTitle)
            if (qNorm.isBlank()) return false
            val qTokens = qNorm.split(" ").filter { it.isNotBlank() && it !in TITLE_STOP_WORDS }.toSet()

            for (candidate in candidateTitles) {
                val cNorm = normalizeForComparison(candidate)
                if (cNorm.isBlank()) continue
                if (qNorm == cNorm) return true
                val cTokens = cNorm.split(" ").filter { it.isNotBlank() && it !in TITLE_STOP_WORDS }.toSet()
                if (qTokens.isNotEmpty() && cTokens.isNotEmpty()) {
                    if (qTokens == cTokens) return true
                    val intersection = qTokens.intersect(cTokens).size
                    val shorterLen = minOf(qTokens.size, cTokens.size)
                    val longerLen = maxOf(qTokens.size, cTokens.size)
                    if (intersection.toFloat() / shorterLen >= 0.75f && intersection.toFloat() / longerLen >= 0.50f) {
                        return true
                    }
                } else if (qNorm.length >= 4 && cNorm.length >= 4 && qNorm == cNorm) {
                    return true
                }
            }
            return false
        }
    }
}
