package com.omnitrack.app.data.enrichment

import com.omnitrack.app.util.AppLogger
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.AnimeAiringSchedule
import com.omnitrack.app.data.model.AnimeCharacterDetail
import com.omnitrack.app.data.model.AnimeCharacterAppearance
import com.omnitrack.app.data.model.AnimeCharacterVoiceActor
import com.omnitrack.app.data.model.AnimeCharacterItem
import com.omnitrack.app.data.model.AnimeEnrichedDetails
import com.omnitrack.app.data.model.AnimeRelationItem
import com.omnitrack.app.data.model.AnimeStaffItem
import com.omnitrack.app.data.model.AnimeVoiceActorDetail
import com.omnitrack.app.data.model.StaffProductionCreditItem
import com.omnitrack.app.data.model.VoiceActorRoleItem
import com.omnitrack.app.data.model.UserProfileData
import com.omnitrack.app.data.model.UserFavoriteMedia
import com.omnitrack.app.data.model.UserFavoriteCharacter
import com.omnitrack.app.data.model.UserFavoriteStaff
import com.omnitrack.app.data.model.UserActivityDay
import com.omnitrack.app.data.model.UserStatSet
import com.omnitrack.app.data.model.UserStatEntry
import com.omnitrack.app.data.model.UserMediaListItem
import com.omnitrack.app.data.network.NetworkPacer
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.sync.TrackerTokenManager
import com.omnitrack.app.ui.screens.detail.components.MediaTrailer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

internal fun JsonElement?.cleanString(): String? {
    if (this == null || this is JsonNull) return null
    val str = try { this.jsonPrimitive.contentOrNull?.trim() } catch (_: Exception) { null } ?: return null
    return if (str.equals("null", ignoreCase = true) || str.equals("N/A", ignoreCase = true) || str.isBlank()) null else str
}

internal fun String?.cleanString(): String? {
    if (this == null) return null
    val trimmed = this.trim()
    return if (trimmed.equals("null", ignoreCase = true) || trimmed.equals("N/A", ignoreCase = true) || trimmed.isBlank()) null else trimmed
}

data class EnrichmentData(
    val clearartUrl: String? = null,
    val tmdbBackdropUrl: String? = null,
    val communityScore: Float? = null,
    val imdbScore: Float? = null,
    val rtScore: Int? = null,
    val metacriticScore: Int? = null,
    val traktScore: Int? = null,
    val audienceScore: Int? = null,
    val trailerYoutubeKey: String? = null,
    val studioOrNetwork: String? = null,
    val runtimeMinutes: Int? = null,
    val contentRating: String? = null,
    val airStatus: String? = null,
    val totalEpisodes: Int? = null,
    val originCountry: String? = null,
    val originalLanguage: String? = null,
    val releaseDate: String? = null,
    val lastAirDate: String? = null,
    val releaseYear: String? = null,
    val tmdbId: Long? = null,
    val videos: List<MediaTrailer> = emptyList(),
    val resolvedTmdbId: Long? = null,
    val resolvedImdbId: String? = null,
    val belongsToCollectionId: Long? = null,
    val belongsToCollectionName: String? = null
)

/**
 * Metadata Enrichment Waterfall.
 * Resolves transparent clearart title logos (Fanart.tv / TMDb logos) and multi-provider ratings
 * (IMDb, TMDb, Trakt, Rotten Tomatoes, Metacritic) for maximum visual fidelity on the Detail canvas.
 */
class EnrichmentRepository(
    internal val client: OkHttpClient = com.omnitrack.app.data.network.NetworkClient.getClient()
) {
    companion object {
        internal val clearartMemoryCache = java.util.concurrent.ConcurrentHashMap<String, String>()
        internal val aniZipLogoMemoryCache = java.util.concurrent.ConcurrentHashMap<Long, String>()
        internal val aniZipRootCache = java.util.concurrent.ConcurrentHashMap<Long, JsonObject>()
        internal val aniZipMissTimestamps = java.util.concurrent.ConcurrentHashMap<Long, Long>()
        internal val tmdbImagesCoalescer = com.omnitrack.app.data.network.InFlightCoalescer<Pair<String?, String?>>()
        internal val tmdbStringCoalescer = com.omnitrack.app.data.network.InFlightCoalescer<String?>()
        internal val tmdbFloatCoalescer = com.omnitrack.app.data.network.InFlightCoalescer<Float?>()
        internal val tmdbAnimeSearchCoalescer = com.omnitrack.app.data.network.InFlightCoalescer<Pair<Long, Boolean>?>()
        internal val tmdbDetailsCoalescer = com.omnitrack.app.data.network.InFlightCoalescer<ExtraDetails?>()
        internal val tmdbCollectionCoalescer = com.omnitrack.app.data.network.InFlightCoalescer<TmdbCollectionData?>()
        internal val omdbRatingsCoalescer = com.omnitrack.app.data.network.InFlightCoalescer<MdbRatings?>()
        internal val episodeFillerMemoryCache = java.util.concurrent.ConcurrentHashMap<Long, Map<Int, com.omnitrack.app.data.model.EpisodeFillerInfo>>()
        internal val seriesGraphSeasonCache = java.util.concurrent.ConcurrentHashMap<Long, List<ExternalEpisodeRating>>()
        @Volatile internal var jikanCircuitBreakerUntil = 0L

        fun getCachedFillerInfo(malId: Long): Map<Int, com.omnitrack.app.data.model.EpisodeFillerInfo>? {
            return episodeFillerMemoryCache[malId]
        }

        fun cacheKeyFor(item: MediaItemEntity): String {
            return when {
                item.tmdbId != null -> "tmdb_${item.mediaType}_${item.tmdbId}"
                item.anilistId != null -> "anilist_${item.mediaType}_${item.anilistId}"
                item.malId != null -> "mal_${item.mediaType}_${item.malId}"
                item.id > 0 -> "id_${item.id}"
                else -> "title_${item.mediaType}_${item.title.lowercase().trim()}"
            }
        }

        fun getCachedClearart(item: MediaItemEntity): String? {
            val key = cacheKeyFor(item)
            return clearartMemoryCache[key]
        }

        fun putCachedClearart(item: MediaItemEntity, url: String) {
            if (url.isNotBlank()) {
                val key = cacheKeyFor(item)
                clearartMemoryCache[key] = url
            }
        }

        fun clearMemoryCaches() {
            clearartMemoryCache.clear()
            aniZipLogoMemoryCache.clear()
            aniZipRootCache.clear()
            aniZipMissTimestamps.clear()
            episodeFillerMemoryCache.clear()
            seriesGraphSeasonCache.clear()
        }

        fun clearCachesForItem(item: MediaItemEntity) {
            clearartMemoryCache.remove(cacheKeyFor(item))
            if (item.id > 0L) clearartMemoryCache.remove("id_${item.id}")
            clearartMemoryCache.remove("title_${item.mediaType}_${item.title.lowercase().trim()}")
            item.tmdbId?.let { clearartMemoryCache.remove("tmdb_${item.mediaType}_$it") }
            item.anilistId?.let { id ->
                clearartMemoryCache.remove("anilist_${item.mediaType}_$id")
                aniZipLogoMemoryCache.remove(id)
                aniZipRootCache.remove(id)
                aniZipMissTimestamps.remove(id)
            }
            item.malId?.let { id ->
                clearartMemoryCache.remove("mal_${item.mediaType}_$id")
                episodeFillerMemoryCache.remove(id)
            }
            item.tmdbId?.let { seriesGraphSeasonCache.remove(it) }
        }
    }

    internal val json = Json { ignoreUnknownKeys = true; isLenient = true }

    internal val jikanClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(2500, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(4000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    internal data class TmdbRawSeasonMeta(
        val seasonNumber: Int,
        val rawName: String,
        val episodeCount: Int,
        val posterUrl: String?,
        val airDate: String?
    )

    internal data class SkyHookShowData(
        val tvdbId: Long,
        val seasonPosters: Map<Int, String>,
        val episodesBySeason: Map<Int, List<com.omnitrack.app.data.model.MediaEpisode>>
    )

    internal data class TmdbEpisodeGroupSeason(
        val seasonNumber: Int,
        val name: String,
        val airDate: String?,
        val episodes: List<com.omnitrack.app.data.model.MediaEpisode>
    )

    internal data class ExternalEpisodeRating(
        val season: Int,
        val episode: Int,
        val title: String,
        val airDate: String?,
        val rating: Float,
        val votes: Int?,
        val source: String
    )

    internal val cinemetaVideosCache = java.util.concurrent.ConcurrentHashMap<String, List<com.omnitrack.app.data.model.MediaEpisode>>()

    internal val cinemetaTvdbIdCache = java.util.concurrent.ConcurrentHashMap<String, Long>()

    internal val tmdbTvdbIdCache = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    internal val skyHookShowCache = java.util.concurrent.ConcurrentHashMap<Long, SkyHookShowData>()

    internal val tmdbSeason1StillsCache = java.util.concurrent.ConcurrentHashMap<Long, List<com.omnitrack.app.data.model.MediaEpisode>>()

    internal val tmdbSeasonMetaCache = java.util.concurrent.ConcurrentHashMap<Long, List<TmdbRawSeasonMeta>>()

    internal val tmdbSeasonRawEpisodesCache = java.util.concurrent.ConcurrentHashMap<String, List<com.omnitrack.app.data.model.MediaEpisode>>()

    internal val tmdbAnimeEpisodeGroupCache = java.util.concurrent.ConcurrentHashMap<Long, List<TmdbEpisodeGroupSeason>>()

    internal val omdbSeasonRatingsCache = java.util.concurrent.ConcurrentHashMap<String, List<ExternalEpisodeRating>>()

    internal val traktSeasonRatingsCache = java.util.concurrent.ConcurrentHashMap<String, List<ExternalEpisodeRating>>()

    internal val aniListSeasonPosterCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    internal val aniListSubSeriesCoursCache = java.util.concurrent.ConcurrentHashMap<String, List<Pair<Long, String?>>>()

    internal val kitsuSeasonDataCache = java.util.concurrent.ConcurrentHashMap<String, KitsuSeasonData>()

    internal val userMediaListCache = java.util.concurrent.ConcurrentHashMap<String, List<UserMediaListItem>>()

    internal data class MdbRatings(
        val imdbScore: Float? = null,
        val rtScore: Int? = null,
        val metacriticScore: Int? = null,
        val traktScore: Int? = null,
        val audienceScore: Int? = null,
        val tmdbScore: Float? = null
    )

    internal data class SteamDetails(
        val communityScore: Float? = null,
        val metacriticScore: Int? = null
    )

    data class ExtraDetails(
        val trailerKey: String? = null,
        val studio: String? = null,
        val runtime: Int? = null,
        val status: String? = null,
        val totalEpisodes: Int? = null,
        val originCountry: String? = null,
        val originalLanguage: String? = null,
        val releaseDate: String? = null,
        val lastAirDate: String? = null,
        val releaseYear: String? = null,
        val contentRating: String? = null,
        val videos: List<MediaTrailer> = emptyList(),
        val belongsToCollectionId: Long? = null,
        val belongsToCollectionName: String? = null,
        val backdropPath: String? = null
    )

    data class TmdbCollectionData(
        val name: String,
        val parts: List<com.omnitrack.app.ui.screens.detail.components.RecommendationItem>
    )

    internal val tmdbTvAnimeCompatCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    data class KitsuSeasonData(
        val posterUrl: String? = null,
        val stills: Map<Int, String> = emptyMap()
    )

    data class MangaUpdatesSeriesInfo(
        val seriesId: Long,
        val latestChapter: Int?,
        val totalVolumes: Int?,
        val seasons: List<Triple<Int, String, IntRange>>,
        val publishers: List<String>,
        val bayesianRating: Float? = null,
        val totalStatusChapters: Int? = null
    )

    data class MangaSeriesContent(
        val seasons: List<com.omnitrack.app.data.model.MediaSeason>,
        val episodesBySeason: Map<Int, List<com.omnitrack.app.data.model.MediaEpisode>>,
        val isSeasonGrouped: Boolean,
        val resolvedMangaDexId: String? = null,
        val totalChapters: Int? = null,
        val publishers: List<String> = emptyList()
    )

    data class WikidataNativeTitles(
        val zh: String? = null,
        val ko: String? = null,
        val ja: String? = null
    ) {
        fun allDistinct(): List<String> = listOfNotNull(zh, ko, ja).distinct()
    }

    data class RanobeDbVolume(
        val number: Int,
        val title: String,
        val coverUrl: String?,
        val releaseDate: String?,
        val synopsis: String?,
        val label: String? = null,
        val titleOrig: String? = null,
        val romajiOrig: String? = null,
        val bookType: String? = null,
        val bookId: Long? = null
    )

    data class RanobeDbBookLink(
        val label: String,
        val url: String
    )

    data class RanobeDbBookDetail(
        val bookId: Long,
        val title: String,
        val titleOrig: String?,
        val synopsis: String?,
        val ratingScore: Float?,
        val ratingCount: Int?,
        val jpReleaseDate: String?,
        val enReleaseDate: String?,
        val printPages: Int?,
        val digitalPages: Int?,
        val isbn13: String?,
        val publishers: List<String>,
        val staff: List<AnimeStaffItem>,
        val links: List<RanobeDbBookLink>
    )

    data class RanobeDbSeriesDetails(
        val seriesId: Long,
        val title: String,
        val nativeTitle: String?,
        val synopsis: String?,
        val anilistId: Long?,
        val malId: Long?,
        val rating: Float?,
        val originCountry: String?,
        val volumes: List<RanobeDbVolume>,
        val publishers: List<String>,
        val staff: List<AnimeStaffItem>
    )

    data class KitsuNovelDetails(
        val kitsuId: String,
        val title: String,
        val synopsis: String?,
        val chapterCount: Int?,
        val volumeCount: Int?,
        val status: String?,
        val score: Float?,
        val posterUrl: String?,
        val bannerUrl: String?,
        val categories: List<String>
    )

    data class NovelSeriesContent(
        val isLightNovel: Boolean,
        val seasons: List<com.omnitrack.app.data.model.MediaSeason>,
        val episodesBySeason: Map<Int, List<com.omnitrack.app.data.model.MediaEpisode>>,
        val hasBookSplits: Boolean,
        val totalCount: Int?,
        val publishers: List<String> = emptyList(),
        val ranobeDetails: RanobeDbSeriesDetails? = null,
        val kitsuDetails: KitsuNovelDetails? = null,
        val mangaUpdatesRating: Float? = null,
        val bangumiScore: Float? = null,
        val originCountry: String? = null
    )

    internal val mangaSeriesContentCache = java.util.concurrent.ConcurrentHashMap<String, MangaSeriesContent>()

    internal val novelSeriesContentCache = java.util.concurrent.ConcurrentHashMap<String, NovelSeriesContent>()

    internal val wikidataNativeCache = java.util.concurrent.ConcurrentHashMap<String, WikidataNativeTitles>()

    internal val ranobeDbSeriesCache = java.util.concurrent.ConcurrentHashMap<String, RanobeDbSeriesDetails>()

    internal val ranobeDbBookCache = java.util.concurrent.ConcurrentHashMap<Long, RanobeDbBookDetail>()

    internal val kitsuNovelDetailsCache = java.util.concurrent.ConcurrentHashMap<String, KitsuNovelDetails>()

    internal val characterDetailCache = java.util.concurrent.ConcurrentHashMap<Long, AnimeCharacterDetail>()

    internal val voiceActorDetailCache = java.util.concurrent.ConcurrentHashMap<Long, AnimeVoiceActorDetail>()

    internal val aniZipEpisodesMemoryCache = java.util.concurrent.ConcurrentHashMap<Long, List<com.omnitrack.app.data.model.MediaEpisode>>()

    suspend fun resolveWikidataNativeTitles(title: String): WikidataNativeTitles? = resolveWikidataNativeTitlesImpl(title)

    suspend fun fetchRanobeDbSeriesDetails(title: String, nativeTitle: String? = null): RanobeDbSeriesDetails? =
        fetchRanobeDbSeriesDetailsImpl(title, nativeTitle)

    suspend fun fetchRanobeDbBookDetails(bookId: Long): RanobeDbBookDetail? = fetchRanobeDbBookDetailsImpl(bookId)

    suspend fun fetchKitsuNovelDetails(title: String): KitsuNovelDetails? = fetchKitsuNovelDetailsImpl(title)

    suspend fun fetchAniListAdaptationBridge(title: String, nativeTitle: String? = null): AnimeEnrichedDetails? =
        fetchAniListAdaptationBridgeImpl(title, nativeTitle)

    suspend fun fetchNovelVolumesAndChapters(item: MediaItemEntity, knownTotalChapters: Int? = null, knownTotalVolumes: Int? = null): NovelSeriesContent =
        fetchNovelVolumesAndChaptersImpl(item, knownTotalChapters, knownTotalVolumes)

    suspend fun fetchKitsuNovelReactions(kitsuId: String): List<NovelReviewItem> = fetchKitsuNovelReactionsImpl(kitsuId)

    suspend fun fetchJikanMangaReviews(malId: Long): List<NovelReviewItem> = fetchJikanMangaReviewsImpl(malId)

    suspend fun fetchAnimeCharacterDetail(characterId: Long): AnimeCharacterDetail? = fetchAnimeCharacterDetailImpl(characterId)

    suspend fun fetchVoiceActorDetails(staffId: Long): AnimeVoiceActorDetail? = fetchVoiceActorDetailsImpl(staffId)

    suspend fun fetchAniListUserProfile(username: String? = null, userId: Int? = null, userAuthToken: String? = null): UserProfileData? =
        fetchAniListUserProfileImpl(username, userId, userAuthToken)

    suspend fun fetchUserMediaList(userId: Int, isAnime: Boolean): List<UserMediaListItem> = fetchUserMediaListImpl(userId, isAnime)

    suspend fun toggleFollowUser(userId: Int, userAuthToken: String): Boolean = toggleFollowUserImpl(userId, userAuthToken)

    suspend fun sendDirectMessage(recipientId: Int, message: String, userAuthToken: String): Boolean = sendDirectMessageImpl(recipientId, message, userAuthToken)

    suspend fun fetchAniListSeasonId(baseTitle: String, seasonNumber: Int, rootAniListId: Long? = null): Long? =
        fetchAniListSeasonIdImpl(baseTitle, seasonNumber, rootAniListId)

    suspend fun fetchAniZipClearlogo(anilistId: Long, tmdbKey: String? = null): String? = fetchAniZipClearlogoImpl(anilistId, tmdbKey)

    suspend fun searchAniListForAnime(title: String, nativeTitle: String? = null): Long? = searchAniListForAnimeImpl(title, nativeTitle)

    suspend fun fetchAniZipMapping(anilistId: Long): AniZipMappingInfo? = fetchAniZipMappingImpl(anilistId)

    suspend fun fetchAniZipTmdbId(anilistId: Long): Long? = fetchAniZipTmdbIdImpl(anilistId)

    suspend fun fetchAniZipTvdbId(anilistId: Long): Long? = fetchAniZipTvdbIdImpl(anilistId)

    suspend fun fetchAniZipImdbId(anilistId: Long): String? = fetchAniZipImdbIdImpl(anilistId)

    suspend fun fetchAniZipEpisodes(anilistId: Long): List<com.omnitrack.app.data.model.MediaEpisode> = fetchAniZipEpisodesImpl(anilistId)

    suspend fun fetchEpisodeFillers(malId: Long, showTitle: String? = null): Map<Int, com.omnitrack.app.data.model.EpisodeFillerInfo> =
        fetchEpisodeFillersImpl(malId, showTitle)

    // Delegating wrappers: bodies moved to EnrichmentRepositorySplit*.kt extension files (pure move).
    suspend fun resolveClearartFast(item: MediaItemEntity, fanartApiKey: String? = null, tmdbApiKey: String? = null) : String? = resolveClearartFastImpl(item, fanartApiKey, tmdbApiKey)
    suspend fun enrich(item: MediaItemEntity, fanartApiKey: String? = null, tmdbApiKey: String? = null, mdblistApiKey: String? = null, omdbApiKey: String? = null, force: Boolean = false, onClearartResolved: (suspend (String, Long?) -> Unit)? = null) : EnrichmentData = enrichImpl(item, fanartApiKey, tmdbApiKey, mdblistApiKey, omdbApiKey, force, onClearartResolved)
    suspend fun fetchTmdbImdbId(tmdbId: Long, isMovie: Boolean, apiKey: String) : String? = fetchTmdbImdbIdImpl(tmdbId, isMovie, apiKey)
    suspend fun searchTmdbForAnime(title: String, apiKey: String, nativeTitle: String? = null) : Pair<Long, Boolean>? = searchTmdbForAnimeImpl(title, apiKey, nativeTitle)
    suspend fun fetchTmdbCollection(collectionId: Long, tmdbKey: String) : TmdbCollectionData? = fetchTmdbCollectionImpl(collectionId, tmdbKey)
    suspend fun fetchCinemetaVideos(imdbId: String) : List<com.omnitrack.app.data.model.MediaEpisode> = fetchCinemetaVideosImpl(imdbId)
    suspend fun enrichEpisodesWithAccurateRatings(episodes: List<com.omnitrack.app.data.model.MediaEpisode>, imdbId: String?, seasonNumber: Int, omdbApiKey: String? = null, showTitle: String? = null, tmdbId: Long? = null, mdblistApiKey: String? = null) : List<com.omnitrack.app.data.model.MediaEpisode> = enrichEpisodesWithAccurateRatingsImpl(episodes, imdbId, seasonNumber, omdbApiKey, showTitle, tmdbId, mdblistApiKey)
    suspend fun fetchTvSeasons(tmdbId: Long, apiKey: String, showTitle: String? = null, imdbId: String? = null, anilistId: Long? = null) : List<com.omnitrack.app.data.model.MediaSeason> = fetchTvSeasonsImpl(tmdbId, apiKey, showTitle, imdbId, anilistId)
    suspend fun fetchTvSeasonEpisodes(tmdbId: Long, seasonNumber: Int, apiKey: String, imdbId: String? = null, showTitle: String? = null, anilistId: Long? = null) : List<com.omnitrack.app.data.model.MediaEpisode> = fetchTvSeasonEpisodesImpl(tmdbId, seasonNumber, apiKey, imdbId, showTitle, anilistId)
    suspend fun fetchKitsuSeasonData(title: String, seasonNumber: Int) : KitsuSeasonData? = fetchKitsuSeasonDataImpl(title, seasonNumber)
    suspend fun fetchAniListSeasonPoster(title: String, seasonNumber: Int) : String? = fetchAniListSeasonPosterImpl(title, seasonNumber)
    suspend fun fetchAniListNextAiring(title: String, seasonNumber: Int? = null) : com.omnitrack.app.data.model.NextAiringEpisode? = fetchAniListNextAiringImpl(title, seasonNumber)
    suspend fun fetchAnimeDetails(anilistId: Long? = null, malId: Long? = null, title: String? = null, existingSeasonsCount: Int = 1, mediaType: MediaType = MediaType.ANIME) : AnimeEnrichedDetails? = fetchAnimeDetailsImpl(anilistId, malId, title, existingSeasonsCount, mediaType)
    fun invalidateMangaCache(title: String? = null, anilistId: Long? = null, malId: Long? = null, mangadexId: String? = null) = invalidateMangaCacheImpl(title, anilistId, malId, mangadexId)
    fun clearMangaSeriesCacheFor(item: com.omnitrack.app.data.db.entity.MediaItemEntity) = clearMangaSeriesCacheForImpl(item)
    suspend fun fetchMangaVolumesAndChapters(title: String, anilistId: Long? = null, malId: Long? = null, mangadexId: String? = null, knownTotalChapters: Int? = null, knownTotalVolumes: Int? = null, fallbackCoverUrl: String? = null, englishTitle: String? = null, romajiTitle: String? = null, nativeTitle: String? = null, currentProgressFloor: Int = 0, mangaUpdatesId: String? = null, aliases: List<String> = emptyList(), preferKnownTotalOnly: Boolean = false, hasAniListAuthority: Boolean = false) : MangaSeriesContent = fetchMangaVolumesAndChaptersImpl(title = title, anilistId = anilistId, malId = malId, mangadexId = mangadexId, knownTotalChapters = knownTotalChapters, knownTotalVolumes = knownTotalVolumes, fallbackCoverUrl = fallbackCoverUrl, englishTitle = englishTitle, romajiTitle = romajiTitle, nativeTitle = nativeTitle, currentProgressFloor = currentProgressFloor, mangaUpdatesId = mangaUpdatesId, aliases = aliases, preferKnownTotalOnly = preferKnownTotalOnly, hasAniListAuthority = hasAniListAuthority)
    fun getCachedRanobeBookDetail(bookId: Long): RanobeDbBookDetail? = ranobeDbBookCache[bookId]
    fun clearNovelSeriesCacheFor(item: MediaItemEntity) {
        val cleanTitle = stripNovelEditionSuffix(item.title).lowercase()
        val prefix = "novel:${item.anilistId ?: item.malId ?: item.bangumiId ?: "${item.platform ?: "AUTO"}:$cleanTitle"}"
        novelSeriesContentCache.keys.removeAll { it.startsWith(prefix) || (cleanTitle.isNotBlank() && it.contains(cleanTitle)) }
    }
    suspend fun fetchHeroMultiRatings(mediaType: MediaType, title: String, nativeTitle: String? = null, anilistId: Long? = null, malId: Long? = null, tmdbId: Long? = null, imdbId: String? = null, bangumiId: Long? = null, steamAppId: Long? = null, igdbId: Long? = null, vndbId: String? = null, hardcoverId: String? = null, openLibraryId: String? = null, bookAuthor: String? = null, tmdbApiKey: String = PreferenceManager.cachedTmdbApiKey, mdblistApiKey: String = PreferenceManager.cachedMdblistApiKey, omdbApiKey: String = PreferenceManager.cachedOmdbApiKey) : CachedMultiRatings = fetchHeroMultiRatingsImpl(mediaType = mediaType, title = title, nativeTitle = nativeTitle, anilistId = anilistId, malId = malId, tmdbId = tmdbId, imdbId = imdbId, bangumiId = bangumiId, steamAppId = steamAppId, igdbId = igdbId, vndbId = vndbId, hardcoverId = hardcoverId, openLibraryId = openLibraryId, bookAuthor = bookAuthor, tmdbApiKey = tmdbApiKey, mdblistApiKey = mdblistApiKey, omdbApiKey = omdbApiKey)

}
