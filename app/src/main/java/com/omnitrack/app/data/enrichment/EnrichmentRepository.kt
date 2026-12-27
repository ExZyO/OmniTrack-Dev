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
        private val clearartMemoryCache = java.util.concurrent.ConcurrentHashMap<String, String>()
        internal val aniZipLogoMemoryCache = java.util.concurrent.ConcurrentHashMap<Long, String>()
        internal val aniZipRootCache = java.util.concurrent.ConcurrentHashMap<Long, JsonObject>()
        internal val episodeFillerMemoryCache = java.util.concurrent.ConcurrentHashMap<Long, Map<Int, com.omnitrack.app.data.model.EpisodeFillerInfo>>()
        private val seriesGraphSeasonCache = java.util.concurrent.ConcurrentHashMap<Long, List<ExternalEpisodeRating>>()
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

    private data class TmdbRawSeasonMeta(
        val seasonNumber: Int,
        val rawName: String,
        val episodeCount: Int,
        val posterUrl: String?,
        val airDate: String?
    )

    private data class SkyHookShowData(
        val tvdbId: Long,
        val seasonPosters: Map<Int, String>,
        val episodesBySeason: Map<Int, List<com.omnitrack.app.data.model.MediaEpisode>>
    )

    private data class TmdbEpisodeGroupSeason(
        val seasonNumber: Int,
        val name: String,
        val airDate: String?,
        val episodes: List<com.omnitrack.app.data.model.MediaEpisode>
    )

    private data class ExternalEpisodeRating(
        val season: Int,
        val episode: Int,
        val title: String,
        val airDate: String?,
        val rating: Float,
        val votes: Int?,
        val source: String
    )

    private val cinemetaVideosCache = java.util.concurrent.ConcurrentHashMap<String, List<com.omnitrack.app.data.model.MediaEpisode>>()
    private val cinemetaTvdbIdCache = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val tmdbTvdbIdCache = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    private val skyHookShowCache = java.util.concurrent.ConcurrentHashMap<Long, SkyHookShowData>()
    private val tmdbSeason1StillsCache = java.util.concurrent.ConcurrentHashMap<Long, List<com.omnitrack.app.data.model.MediaEpisode>>()
    private val tmdbSeasonMetaCache = java.util.concurrent.ConcurrentHashMap<Long, List<TmdbRawSeasonMeta>>()
    private val tmdbSeasonRawEpisodesCache = java.util.concurrent.ConcurrentHashMap<String, List<com.omnitrack.app.data.model.MediaEpisode>>()
    private val tmdbAnimeEpisodeGroupCache = java.util.concurrent.ConcurrentHashMap<Long, List<TmdbEpisodeGroupSeason>>()
    private val omdbSeasonRatingsCache = java.util.concurrent.ConcurrentHashMap<String, List<ExternalEpisodeRating>>()
    private val traktSeasonRatingsCache = java.util.concurrent.ConcurrentHashMap<String, List<ExternalEpisodeRating>>()
    private val aniListSeasonPosterCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val aniListSubSeriesCoursCache = java.util.concurrent.ConcurrentHashMap<String, List<Pair<Long, String?>>>()
    private val kitsuSeasonDataCache = java.util.concurrent.ConcurrentHashMap<String, KitsuSeasonData>()
    internal val userMediaListCache = java.util.concurrent.ConcurrentHashMap<String, List<UserMediaListItem>>()

    suspend fun resolveClearartFast(
        item: MediaItemEntity,
        fanartApiKey: String? = null,
        tmdbApiKey: String? = null
    ): String? = withContext(Dispatchers.IO) {
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val initialImdb = item.imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }
        val effectiveTmdbKey = tmdbApiKey?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim()
        val canQueryTmdb = effectiveTmdbKey.isNotBlank() && (item.tmdbId != null || item.mediaType == MediaType.ANIME)
        val existingClearart = item.clearartUrl?.takeIf { it.isNotBlank() }
        val isUpgradableMetahubLogo = canQueryTmdb &&
            existingClearart?.contains("images.metahub.space", ignoreCase = true) == true
        val isStaleTvdbLogo = existingClearart?.contains("thetvdb.com") == true && !existingClearart.contains("tmdb.org")
        if (!existingClearart.isNullOrBlank() && !isUpgradableMetahubLogo && (!isStaleTvdbLogo || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)) {
            putCachedClearart(item, existingClearart)
            return@withContext existingClearart
        }
        val cached = getCachedClearart(item)
        val isUpgradableCachedMetahub = canQueryTmdb &&
            cached?.contains("images.metahub.space", ignoreCase = true) == true
        if (!cached.isNullOrBlank() && !isUpgradableCachedMetahub && (!cached.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)) {
            return@withContext cached
        }

        var effectiveTmdbId = item.tmdbId
        var isMovie = item.mediaType == MediaType.MOVIE

        if (effectiveTmdbId == null && item.mediaType == MediaType.ANIME) {
            if (item.anilistId != null && item.anilistId > 0) {
                val azMap = fetchAniZipMapping(item.anilistId)
                if (azMap?.tmdbId != null) {
                    effectiveTmdbId = azMap.tmdbId
                    isMovie = azMap.isMovie
                }
            }
            if (effectiveTmdbId == null && item.title.isNotBlank()) {
                val animeTmdb = searchTmdbForAnime(item.title, effectiveTmdbKey, item.nativeTitle)
                if (animeTmdb != null) {
                    effectiveTmdbId = animeTmdb.first
                    isMovie = animeTmdb.second
                }
            }
        } else if (item.mediaType == MediaType.ANIME && item.anilistId != null && item.anilistId > 0) {
            val azMap = fetchAniZipMapping(item.anilistId)
            if (azMap != null && azMap.isMovie) isMovie = true
        }

        // 1:1 Nuvio Mobile priority: TMDB /images first (overwrites Metahub/Cinemeta when available),
        // then Fanart (movies), then Metahub fallback, then AniZip (anime).
        var clearart: String? = null
        if (effectiveTmdbId != null) {
            if (effectiveTmdbKey.isNotBlank()) {
                clearart = fetchTmdbClearart(effectiveTmdbId, isMovie, effectiveTmdbKey)
            }
            if (clearart.isNullOrBlank() && !fanartApiKey.isNullOrBlank() && isMovie) {
                clearart = fetchFanartClearart(effectiveTmdbId, true, fanartApiKey)
            }
        }
        if (clearart.isNullOrBlank() && isUpgradableMetahubLogo) {
            clearart = existingClearart
        }
        if (clearart.isNullOrBlank()) {
            val effectiveImdb = initialImdb ?: if (effectiveTmdbId != null && effectiveTmdbKey.isNotBlank()) {
                fetchTmdbImdbId(effectiveTmdbId, isMovie, effectiveTmdbKey)?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }
            } else null
            if (effectiveImdb != null) {
                clearart = fetchMetahubClearart(effectiveImdb)
            }
        }
        if (clearart.isNullOrBlank() && item.anilistId != null && item.anilistId > 0) {
            clearart = fetchAniZipClearlogo(item.anilistId, effectiveTmdbKey)
        }

        if (!clearart.isNullOrBlank()) {
            putCachedClearart(item, clearart)
        }
        clearart
    }

    suspend fun enrich(
        item: MediaItemEntity,
        fanartApiKey: String? = null,
        tmdbApiKey: String? = null,
        mdblistApiKey: String? = null,
        omdbApiKey: String? = null,
        force: Boolean = false,
        onClearartResolved: (suspend (String, Long?) -> Unit)? = null
    ): EnrichmentData = withContext(Dispatchers.IO) {
        if (item.mediaType !in setOf(MediaType.ANIME, MediaType.SHOW, MediaType.MOVIE)) {
            return@withContext EnrichmentData(
                clearartUrl = item.clearartUrl,
                communityScore = item.communityScore,
                releaseYear = item.releaseYear
            )
        }
        var clearart: String? = item.clearartUrl
        var tmdbBackdropUrl: String? = null
        var communityScore: Float? = item.communityScore
        var imdbScore: Float? = item.imdbScore
        var rtScore: Int? = item.rtScore
        var metacriticScore: Int? = item.metacriticScore
        var traktScore: Int? = item.traktScore
        var audienceScore: Int? = item.audienceScore
        val effectiveTmdbKey = tmdbApiKey?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim()

        var effectiveTmdbId = item.tmdbId
        var isMovie = item.mediaType == MediaType.MOVIE
        var isShow = item.mediaType == MediaType.SHOW

        // Auto-resolve TMDb ID for Anime if missing via AniZip or TMDb search
        if (effectiveTmdbId == null && item.mediaType == MediaType.ANIME) {
            if (item.anilistId != null && item.anilistId > 0) {
                val azMap = fetchAniZipMapping(item.anilistId)
                if (azMap?.tmdbId != null) {
                    effectiveTmdbId = azMap.tmdbId
                    isMovie = azMap.isMovie
                    isShow = !azMap.isMovie
                }
            }
            if (effectiveTmdbId == null && item.title.isNotBlank()) {
                val animeTmdb = searchTmdbForAnime(item.title, effectiveTmdbKey, item.nativeTitle)
                if (animeTmdb != null) {
                    effectiveTmdbId = animeTmdb.first
                    isMovie = animeTmdb.second
                    isShow = !animeTmdb.second
                }
            }
        } else if (item.mediaType == MediaType.ANIME && item.anilistId != null && item.anilistId > 0) {
            val azMap = fetchAniZipMapping(item.anilistId)
            if (azMap != null && azMap.isMovie) {
                isMovie = true
                isShow = false
            }
        }

        // 1. Resolve Transparent Clearart Logo (TMDb / Fanart first with language matching; replace stale TVDB logos)
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val isStaleTvdbLogo = clearart?.contains("thetvdb.com") == true &&
            !clearart.contains("tmdb.org") &&
            pref != com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
        if (isStaleTvdbLogo) {
            clearart = null
        }
        val isUpgradableMetahubLogo = !clearart.isNullOrBlank() &&
            clearart.contains("images.metahub.space", ignoreCase = true) &&
            effectiveTmdbId != null &&
            effectiveTmdbKey.isNotBlank()
        val shouldQueryTmdbImages = effectiveTmdbId != null && effectiveTmdbKey.isNotBlank() && (
            clearart.isNullOrBlank() || force || isUpgradableMetahubLogo || (
                item.mediaType in setOf(MediaType.ANIME, MediaType.SHOW, MediaType.MOVIE) &&
                    item.customBannerPath.isNullOrBlank() &&
                    item.artworkRole == "DEFAULT"
                )
            )
        val tmdbImages = if (shouldQueryTmdbImages && effectiveTmdbId != null) {
            fetchTmdbImages(effectiveTmdbId, isMovie, effectiveTmdbKey)
        } else {
            null
        }
        if (tmdbImages?.second != null) {
            tmdbBackdropUrl = tmdbImages.second
        }
        var resolvedImdbId: String? = null
        if (effectiveTmdbId != null) {
            resolvedImdbId = fetchTmdbImdbId(effectiveTmdbId, isMovie, effectiveTmdbKey)
        }
        val imdb = item.imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }
            ?: resolvedImdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }
        if (clearart.isNullOrBlank() || force || isUpgradableMetahubLogo) {
            var newClearart: String? = null
            // 1:1 Nuvio Mobile priority: TMDB /images first (replaces stale Metahub logos), then Fanart, then Metahub fallback.
            if (effectiveTmdbId != null) {
                if (effectiveTmdbKey.isNotBlank()) {
                    newClearart = tmdbImages?.first ?: fetchTmdbClearart(effectiveTmdbId, isMovie, effectiveTmdbKey)
                }
                if (newClearart.isNullOrBlank() && !fanartApiKey.isNullOrBlank() && isMovie) {
                    newClearart = fetchFanartClearart(effectiveTmdbId, true, fanartApiKey)
                }
            }
            if (newClearart.isNullOrBlank() && imdb != null && !isUpgradableMetahubLogo) {
                newClearart = fetchMetahubClearart(imdb)
            }
            if (newClearart.isNullOrBlank() && item.anilistId != null && item.anilistId > 0 && !isUpgradableMetahubLogo) {
                newClearart = fetchAniZipClearlogo(item.anilistId, effectiveTmdbKey)
            }
            if (!newClearart.isNullOrBlank()) {
                clearart = newClearart
            }
        }

        if (!clearart.isNullOrBlank()) {
            val isAllowedClearart = !clearart.contains("thetvdb.com") ||
                pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
            if (isAllowedClearart) {
                putCachedClearart(item, clearart)
                if (clearart != item.clearartUrl) {
                    onClearartResolved?.invoke(clearart, effectiveTmdbId)
                }
            }
        }

        // 2. Resolve Multi-Score Aggregation (IMDb, Rotten Tomatoes, Metacritic, Trakt, Audience)
        // Check if cached scores are stale or missing (e.g. The Mentalist movie collision with imdb=6.7)
        val hasStaleScores = imdbScore == 6.7f || (imdbScore != null && rtScore != null && traktScore == null)
        val needsRatings = imdbScore == null || rtScore == null || metacriticScore == null || traktScore == null || audienceScore == null || hasStaleScores

        val hasMdbAuth = !mdblistApiKey.isNullOrBlank() || PreferenceManager.cachedMdblistAccessToken.isNotBlank()
        if (hasMdbAuth && needsRatings && (resolvedImdbId != null || effectiveTmdbId != null || item.title.isNotBlank())) {
            val mdbRatings = fetchMdbListRatings(resolvedImdbId, effectiveTmdbId, isMovie, item.title, mdblistApiKey.orEmpty(), item.nativeTitle)
            if (mdbRatings != null) {
                if (mdbRatings.imdbScore != null) imdbScore = mdbRatings.imdbScore
                if (mdbRatings.rtScore != null) rtScore = mdbRatings.rtScore
                if (mdbRatings.metacriticScore != null) metacriticScore = mdbRatings.metacriticScore
                if (mdbRatings.traktScore != null) traktScore = mdbRatings.traktScore
                if (mdbRatings.audienceScore != null) audienceScore = mdbRatings.audienceScore
                if (mdbRatings.tmdbScore != null && (isMovie || isShow || item.mediaType == MediaType.ANIME)) communityScore = mdbRatings.tmdbScore
            }
        }

        // Optional Free OMDb Backup (IMDb, Rotten Tomatoes & Metascore)
        val effectiveOmdbKey = omdbApiKey?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedOmdbApiKey.trim().takeIf { it.isNotBlank() }
        if (effectiveOmdbKey != null &&
            (imdbScore == null || rtScore == null || metacriticScore == null) &&
            (resolvedImdbId != null || effectiveTmdbId != null)
        ) {
            val omdbImdbId = resolvedImdbId ?: effectiveTmdbId?.let { fetchTmdbImdbId(it, isMovie, effectiveTmdbKey) }
            if (omdbImdbId != null) {
                resolvedImdbId = omdbImdbId
                val omdb = fetchOmdbRatings(omdbImdbId, effectiveOmdbKey)
                if (omdb != null) {
                    if (imdbScore == null && omdb.imdbScore != null) imdbScore = omdb.imdbScore
                    if (rtScore == null && omdb.rtScore != null) rtScore = omdb.rtScore
                    if (metacriticScore == null && omdb.metacriticScore != null) metacriticScore = omdb.metacriticScore
                }
            }
        }
        // Per user BYOK policy: if neither MDBList nor OMDb key is configured, omit IMDb/RT/Metacritic ratings.

        // 3. Fallback / Native vertical rating enrichment
        if (communityScore == null) {
            when (item.mediaType) {
                MediaType.GAME -> {
                    if (item.igdbId != null) {
                        val steamData = fetchSteamAppDetails(item.igdbId)
                        if (steamData != null) {
                            if (metacriticScore == null) metacriticScore = steamData.metacriticScore
                            if (communityScore == null) communityScore = steamData.communityScore
                        }
                    }
                }
                MediaType.ANIME, MediaType.MANGA, MediaType.NOVEL -> {
                    if (item.malId != null) {
                        communityScore = fetchJikanScore(item.malId, isManga = item.mediaType != MediaType.ANIME)
                    }
                    if (communityScore == null && item.bangumiId != null) {
                        communityScore = fetchBangumiScore(item.bangumiId)
                    }
                }
                MediaType.SHOW, MediaType.MOVIE -> {
                    if (item.tmdbId != null) {
                        communityScore = fetchTmdbVote(item.tmdbId, item.mediaType == MediaType.MOVIE, effectiveTmdbKey)
                    }
                }
                else -> {}
            }
        }

        var trailerKey = item.trailerYoutubeKey
        var studio = item.studioOrNetwork
        var runtime = item.runtimeMinutes
        var airStatus = item.airStatus
        var contentRating = item.contentRating
        var totalEpisodes: Int? = null
        var originCountry: String? = null
        var originalLanguage: String? = null
        var releaseDate: String? = null
        var lastAirDate: String? = null
        var releaseYear: String? = item.releaseYear
        var videoList: List<MediaTrailer> = emptyList()
        var belongsToCollectionId: Long? = null
        var belongsToCollectionName: String? = null

        if (effectiveTmdbId != null) {
            val details = fetchTmdbDetails(effectiveTmdbId, isMovie, effectiveTmdbKey)
            if (details != null) {
                if (tmdbBackdropUrl == null && !details.backdropPath.isNullOrBlank()) {
                    tmdbBackdropUrl = "https://image.tmdb.org/t/p/original${details.backdropPath}"
                }
                if (trailerKey == null) trailerKey = details.trailerKey
                if (studio == null) studio = details.studio
                if (runtime == null) runtime = details.runtime
                if (airStatus == null) airStatus = details.status
                if (contentRating == null) contentRating = details.contentRating
                totalEpisodes = details.totalEpisodes
                originCountry = details.originCountry
                originalLanguage = details.originalLanguage
                releaseDate = details.releaseDate
                lastAirDate = details.lastAirDate
                if (releaseYear == null) releaseYear = details.releaseYear
                videoList = details.videos
                belongsToCollectionId = details.belongsToCollectionId
                belongsToCollectionName = details.belongsToCollectionName
            }
        }

        EnrichmentData(
            clearartUrl = clearart,
            tmdbBackdropUrl = tmdbBackdropUrl,
            communityScore = communityScore,
            imdbScore = imdbScore,
            rtScore = rtScore,
            metacriticScore = metacriticScore,
            traktScore = traktScore,
            audienceScore = audienceScore,
            trailerYoutubeKey = trailerKey,
            studioOrNetwork = studio,
            runtimeMinutes = runtime,
            contentRating = contentRating,
            airStatus = airStatus,
            totalEpisodes = totalEpisodes,
            originCountry = originCountry,
            originalLanguage = originalLanguage,
            releaseDate = releaseDate,
            lastAirDate = lastAirDate,
            releaseYear = releaseYear,
            videos = videoList,
            resolvedTmdbId = effectiveTmdbId,
            resolvedImdbId = resolvedImdbId,
            belongsToCollectionId = belongsToCollectionId,
            belongsToCollectionName = belongsToCollectionName
        )
    }

    private suspend fun fetchFanartClearart(tmdbId: Long, isMovie: Boolean, apiKey: String): String? =
        NetworkPacer.withGeneralPacing {
            try {
                val endpoint = if (isMovie) "movies" else "tv"
                val url = "https://webservice.fanart.tv/v3/$endpoint/$tmdbId?api_key=$apiKey"
                val request = Request.Builder().url(url).get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withGeneralPacing null
                    val body = response.body?.string() ?: return@withGeneralPacing null
                    val root = json.parseToJsonElement(body).jsonObject
                    val logos = if (isMovie) {
                        root["hdmovielogo"]?.jsonArray ?: root["movielogo"]?.jsonArray
                    } else {
                        root["hdtvlogo"]?.jsonArray ?: root["clearlogo"]?.jsonArray
                    } ?: return@withGeneralPacing null

                    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
                    val best = when (pref) {
                        com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE -> {
                            logos.firstOrNull { it.jsonObject["lang"]?.jsonPrimitive?.content == "ja" }
                                ?: logos.firstOrNull { it.jsonObject["lang"]?.jsonPrimitive?.content == "en" }
                                ?: logos.firstOrNull()
                        }
                        else -> {
                            logos.firstOrNull { it.jsonObject["lang"]?.jsonPrimitive?.content == "en" }
                                ?: logos.firstOrNull { it.jsonObject["lang"]?.jsonPrimitive?.content == "ja" }
                                ?: logos.firstOrNull()
                        }
                    }

                    best?.jsonObject?.get("url")?.jsonPrimitive?.content
                }
            } catch (_: Exception) {
                null
            }
        }

    private suspend fun fetchMetahubClearart(imdbId: String): String? =
        NetworkPacer.withGeneralPacing {
            val clean = imdbId.trim().substringBefore(':')
            if (!clean.startsWith("tt", ignoreCase = true)) return@withGeneralPacing null
            val url = "https://images.metahub.space/logo/medium/$clean/img"
            try {
                val req = Request.Builder().url(url).head().build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) url else null
                }
            } catch (_: Exception) {
                null
            }
        }

    private suspend fun fetchTmdbImages(tmdbId: Long, isMovie: Boolean, apiKey: String): Pair<String?, String?> {
        if (apiKey.isBlank()) return null to null
        return NetworkPacer.withTmdbPacing {
            try {
                val typeStr = if (isMovie) "movie" else "tv"
                val url = "https://api.themoviedb.org/3/$typeStr/$tmdbId/images?api_key=$apiKey&include_image_language=en,null,xx,ja"
                val request = Request.Builder().url(url).get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withTmdbPacing (null to null)
                    val body = response.body?.string() ?: return@withTmdbPacing (null to null)
                    val root = json.parseToJsonElement(body).jsonObject

                    val logos = root["logos"]?.jsonArray
                    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
                    data class TmdbLogoCandidate(
                        val path: String,
                        val iso6391: String?,
                        val iso31661: String?,
                        val isSvg: Boolean
                    )
                    val logoCandidates = logos?.mapNotNull { el ->
                        val obj = el.jsonObject
                        val path = obj["file_path"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.trim()
                        if (path.isNullOrBlank()) return@mapNotNull null
                        val iso6391 = obj["iso_639_1"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                        val iso31661 = obj["iso_3166_1"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                        TmdbLogoCandidate(
                            path = path,
                            iso6391 = iso6391,
                            iso31661 = iso31661,
                            isSvg = path.endsWith(".svg", ignoreCase = true)
                        )
                    }.orEmpty()
                    // 1:1 Nuvio Mobile selectBestLocalizedImagePath ordering (stable sort preserves TMDB's native order)
                    val logoPath = when (pref) {
                        com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE -> {
                            logoCandidates.sortedWith(
                                compareByDescending<TmdbLogoCandidate> { it.iso6391 == "ja" && it.iso31661 == null }
                                    .thenByDescending { it.iso6391 == "ja" }
                                    .thenByDescending { it.iso6391 == "en" && it.iso31661 == null }
                                    .thenByDescending { it.iso6391 == "en" }
                                    .thenByDescending { it.iso6391 == null }
                                    .thenByDescending { !it.isSvg }
                            ).firstOrNull()?.path
                        }
                        else -> {
                            logoCandidates.sortedWith(
                                compareByDescending<TmdbLogoCandidate> { it.iso6391 == "en" && it.iso31661 == null }
                                    .thenByDescending { it.iso6391 == "en" }
                                    .thenByDescending { it.iso6391 == null }
                                    .thenByDescending { !it.isSvg }
                            ).firstOrNull()?.path
                        }
                    }
                    val logoUrl = if (!logoPath.isNullOrBlank()) "https://image.tmdb.org/t/p/w500$logoPath" else null

                    val backdrops = root["backdrops"]?.jsonArray
                    val bestBackdropPath = backdrops
                        ?.mapNotNull { elem ->
                            val obj = elem.jsonObject
                            val path = obj["file_path"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.trim()
                            if (path.isNullOrBlank()) return@mapNotNull null
                            val iso = obj["iso_639_1"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull
                            val isTextless = iso.isNullOrBlank() || iso.equals("null", ignoreCase = true) || iso.equals("xx", ignoreCase = true)
                            val aspect = obj["aspect_ratio"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: 0f
                            val width = obj["width"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                            val voteAvg = obj["vote_average"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: 0f
                            val voteCount = obj["vote_count"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                            Triple(
                                path,
                                Triple(isTextless && aspect >= 1.5f && width >= 1280, isTextless && aspect >= 1.4f, aspect >= 1.4f),
                                Triple(voteAvg, voteCount, width)
                            )
                        }
                        ?.sortedWith(
                            compareByDescending<Triple<String, Triple<Boolean, Boolean, Boolean>, Triple<Float, Int, Int>>> { it.second.first }
                                .thenByDescending { it.second.second }
                                .thenByDescending { it.second.third }
                                .thenByDescending { it.third.first }
                                .thenByDescending { it.third.second }
                                .thenByDescending { it.third.third }
                        )
                        ?.firstOrNull()
                        ?.first
                    val backdropUrl = if (!bestBackdropPath.isNullOrBlank()) "https://image.tmdb.org/t/p/original$bestBackdropPath" else null

                    logoUrl to backdropUrl
                }
            } catch (_: Exception) {
                null to null
            }
        }
    }

    internal suspend fun fetchTmdbClearart(tmdbId: Long, isMovie: Boolean, apiKey: String): String? =
        fetchTmdbImages(tmdbId, isMovie, apiKey).first

    suspend fun fetchTmdbImdbId(tmdbId: Long, isMovie: Boolean, apiKey: String): String? {
        if (apiKey.isBlank()) return null
        return NetworkPacer.withTmdbPacing {
            try {
                val typeStr = if (isMovie) "movie" else "tv"
                val endpoint = if (isMovie) "external_ids" else "external_ids"
                val url = "https://api.themoviedb.org/3/$typeStr/$tmdbId/$endpoint?api_key=$apiKey"
                val request = Request.Builder().url(url).get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withTmdbPacing null
                    val body = response.body?.string() ?: return@withTmdbPacing null
                    val root = json.parseToJsonElement(body).jsonObject
                    root["tvdb_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()?.takeIf { it > 0L }?.let {
                        tmdbTvdbIdCache[tmdbId] = it
                    }
                    root["imdb_id"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    internal data class MdbRatings(
        val imdbScore: Float? = null,
        val rtScore: Int? = null,
        val metacriticScore: Int? = null,
        val traktScore: Int? = null,
        val audienceScore: Int? = null,
        val tmdbScore: Float? = null
    )

    suspend fun searchTmdbForAnime(title: String, apiKey: String, nativeTitle: String? = null): Pair<Long, Boolean>? {
        if (apiKey.isBlank()) return null
        return NetworkPacer.withTmdbPacing {
            try {
                val cleanTitle = title
                    .replace(Regex("(?i)\\b(season|part|cour|act)\\s*\\d+.*$"), "")
                    .replace(Regex("(?i)\\s*-\\s*(season|part|cour)\\s*\\d+.*$"), "")
                    .trim()
                val queryTitle = cleanTitle.ifBlank { title }

                val searchTitles = listOfNotNull(
                    queryTitle,
                    nativeTitle?.takeIf { it.isNotBlank() && it != queryTitle }
                )

                for (searchQ in searchTitles) {
                    // 1. Search TV & Movie â€” prefer animated (genre 16) matches so anime movies never bind to unrelated live-action TV
                    val tvUrl = "https://api.themoviedb.org/3/search/tv?api_key=$apiKey&query=${URLEncoder.encode(searchQ, "UTF-8")}"
                    val tvReq = Request.Builder().url(tvUrl).get().build()
                    val bestAnimatedTvId = client.newCall(tvReq).execute().use { resp ->
                        if (!resp.isSuccessful) null
                        else {
                            val body = resp.body?.string() ?: return@use null
                            val results = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray ?: return@use null
                            val candidates = results.mapNotNull { it as? JsonObject }
                            val animated = candidates.firstOrNull { cand ->
                                val gIds = cand["genre_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull?.toIntOrNull() }.orEmpty()
                                16 in gIds
                            }
                            animated?.get("id")?.jsonPrimitive?.content?.toLongOrNull()
                        }
                    }
                    if (bestAnimatedTvId != null) return@withTmdbPacing Pair(bestAnimatedTvId, false)

                    // 2. Search Movie (for anime movies) â€” prefer animated movie matches
                    val movieUrl = "https://api.themoviedb.org/3/search/movie?api_key=$apiKey&query=${URLEncoder.encode(searchQ, "UTF-8")}"
                    val movieReq = Request.Builder().url(movieUrl).get().build()
                    val bestAnimatedMovieId = client.newCall(movieReq).execute().use { resp ->
                        if (!resp.isSuccessful) null
                        else {
                            val body = resp.body?.string() ?: return@use null
                            val results = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray ?: return@use null
                            val candidates = results.mapNotNull { it as? JsonObject }
                            val animated = candidates.firstOrNull { cand ->
                                val gIds = cand["genre_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull?.toIntOrNull() }.orEmpty()
                                16 in gIds
                            } ?: candidates.firstOrNull()
                            animated?.get("id")?.jsonPrimitive?.content?.toLongOrNull()
                        }
                    }
                    if (bestAnimatedMovieId != null) return@withTmdbPacing Pair(bestAnimatedMovieId, true)
                }
                null
            } catch (_: Exception) {
                null
            }
        }
    }

    internal suspend fun fetchOmdbRatings(
        imdbId: String,
        apiKey: String
    ): MdbRatings? = NetworkPacer.withGeneralPacing {
        try {
            val url = "https://www.omdbapi.com/?i=${URLEncoder.encode(imdbId, "UTF-8")}&apikey=${URLEncoder.encode(apiKey, "UTF-8")}"
            val request = Request.Builder().url(url).get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withGeneralPacing null
                val body = response.body?.string() ?: return@withGeneralPacing null
                val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                    ?: return@withGeneralPacing null
                if (!root["Response"]?.jsonPrimitive?.contentOrNull.equals("True", ignoreCase = true)) {
                    return@withGeneralPacing null
                }
                val imdb = root["imdbRating"]?.jsonPrimitive?.contentOrNull
                    ?.takeIf { !it.equals("N/A", ignoreCase = true) }
                    ?.toFloatOrNull()
                    ?.takeIf { it > 0f }
                var rt: Int? = null
                var meta: Int? = root["Metascore"]?.jsonPrimitive?.contentOrNull
                    ?.takeIf { !it.equals("N/A", ignoreCase = true) }
                    ?.toIntOrNull()
                    ?.takeIf { it > 0 }
                val ratingsArr = root["Ratings"] as? JsonArray
                ratingsArr?.forEach { node ->
                    val obj = node as? JsonObject ?: return@forEach
                    val source = obj["Source"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val valStr = obj["Value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    when {
                        source.equals("Rotten Tomatoes", ignoreCase = true) -> {
                            rt = valStr.removeSuffix("%").trim().toIntOrNull()?.takeIf { it in 1..100 }
                        }
                        source.equals("Metacritic", ignoreCase = true) && meta == null -> {
                            meta = valStr.substringBefore("/").trim().toIntOrNull()?.takeIf { it in 1..100 }
                        }
                    }
                }
                if (imdb == null && rt == null && meta == null) null
                else MdbRatings(imdbScore = imdb, rtScore = rt, metacriticScore = meta)
            }
        } catch (_: Exception) {
            null
        }
    }

    internal suspend fun fetchMdbListRatings(
        imdbId: String?,
        tmdbId: Long?,
        isMovie: Boolean,
        title: String,
        apiKey: String,
        nativeTitle: String? = null
    ): MdbRatings? = NetworkPacer.withGeneralPacing {
        try {
            val cleanKey = apiKey.trim()
            val bearerToken = if (cleanKey.isBlank()) PreferenceManager.cachedMdblistAccessToken.trim().takeIf { it.isNotBlank() } else null
            if (cleanKey.isBlank() && bearerToken == null) return@withGeneralPacing null
            val mediaType = if (isMovie) "movie" else "show"
            if (bearerToken != null) {
                val cleanImdb = imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }
                if (cleanImdb != null) {
                    val res = parseMdbListUrl("https://api.mdblist.com/imdb/$mediaType/$cleanImdb/", bearerToken = bearerToken)
                    if (res != null) return@withGeneralPacing res
                }
                if (tmdbId != null) {
                    val res = parseMdbListUrl("https://api.mdblist.com/tmdb/$mediaType/$tmdbId/", bearerToken = bearerToken)
                    if (res != null) return@withGeneralPacing res
                }
                return@withGeneralPacing null
            }
            val queryParam = if (!imdbId.isNullOrBlank()) {
                "i=$imdbId&m=$mediaType"
            } else if (tmdbId != null) {
                "tm=$tmdbId&m=$mediaType"
            } else {
                "s=${URLEncoder.encode(title, "UTF-8")}&m=$mediaType"
            }
            var res = parseMdbListUrl("https://mdblist.com/api/?apikey=$cleanKey&$queryParam")
            if (res == null && tmdbId != null) {
                // Try without &m= constraint in case type was mismatched
                res = parseMdbListUrl("https://mdblist.com/api/?apikey=$cleanKey&tm=$tmdbId")
            }
            if (res == null) {
                // Fallback to title search without media type constraint
                res = parseMdbListUrl("https://mdblist.com/api/?apikey=$cleanKey&s=${URLEncoder.encode(title, "UTF-8")}")
                if (res == null && !nativeTitle.isNullOrBlank()) {
                    res = parseMdbListUrl("https://mdblist.com/api/?apikey=$cleanKey&s=${URLEncoder.encode(nativeTitle, "UTF-8")}")
                }
            }
            res
        } catch (_: Exception) {
            null
        }
    }

    private fun parseMdbListUrl(url: String, bearerToken: String? = null): MdbRatings? {
        val reqBuilder = Request.Builder().url(url).get()
        if (!bearerToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $bearerToken")
            reqBuilder.header("Accept", "application/json")
        }
        val request = reqBuilder.build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            val root = try {
                json.parseToJsonElement(body).jsonObject
            } catch (_: Exception) {
                return null
            }

            // If MDBList returned a search result wrapper {"search": [...]}, resolve the top candidate directly
            if (root.containsKey("search")) {
                val searchList = root["search"]?.jsonArray
                val firstMatch = searchList?.firstOrNull()?.jsonObject
                if (firstMatch != null) {
                    val foundImdb = firstMatch["imdbid"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    val foundTmdb = firstMatch["tmdbid"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    val foundId = firstMatch["id"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    val apiKey = url.substringAfter("apikey=").substringBefore("&")
                    val subParam = when {
                        foundImdb != null -> "i=$foundImdb"
                        foundTmdb != null -> "tm=$foundTmdb"
                        foundId != null -> "id=$foundId"
                        else -> null
                    }
                    if (subParam != null) {
                        return parseMdbListUrl("https://mdblist.com/api/?apikey=$apiKey&$subParam")
                    }
                }
                return null
            }

            val ratings = root["ratings"]?.jsonArray ?: return null

            var imdb: Float? = null
            var rt: Int? = null
            var meta: Int? = null
            var trakt: Int? = null
            var audience: Int? = null
            var tmdb: Float? = null

            for (node in ratings) {
                val obj = node.jsonObject
                val source = obj["source"]?.jsonPrimitive?.content?.lowercase() ?: continue
                val value = obj["value"]?.jsonPrimitive?.content?.toFloatOrNull() ?: continue
                when (source) {
                    "imdb" -> imdb = value
                    "tomatoes" -> rt = value.toInt()
                    "metacritic" -> meta = value.toInt()
                    "trakt" -> trakt = value.toInt()
                    "tomatoesaudience", "audience", "popcorn" -> audience = value.toInt()
                    "tmdb" -> tmdb = if (value > 10f) value / 10f else value
                }
            }
            MdbRatings(
                imdbScore = imdb,
                rtScore = rt,
                metacriticScore = meta,
                traktScore = trakt,
                audienceScore = audience,
                tmdbScore = tmdb
            )
        }
    }

    internal data class SteamDetails(
        val communityScore: Float? = null,
        val metacriticScore: Int? = null
    )

    internal suspend fun fetchSteamAppDetails(appId: Long): SteamDetails? = NetworkPacer.withSteamPacing {
        try {
            val url = "https://store.steampowered.com/api/appdetails?appids=$appId"
            val request = Request.Builder().url(url).get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withSteamPacing null
                val body = response.body?.string() ?: return@withSteamPacing null
                val root = json.parseToJsonElement(body).jsonObject
                val appNode = root[appId.toString()]?.jsonObject
                val success = appNode?.get("success")?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                if (!success) return@withSteamPacing null

                val data = appNode["data"]?.jsonObject ?: return@withSteamPacing null
                val metaScore = data["metacritic"]?.jsonObject?.get("score")?.jsonPrimitive?.content?.toIntOrNull()

                SteamDetails(metacriticScore = metaScore)
            }
        } catch (_: Exception) {
            null
        }
    }

    internal suspend fun fetchBangumiScore(bangumiId: Long): Float? = NetworkPacer.withBangumiPacing {
        try {
            val url = "https://api.bgm.tv/v0/subjects/$bangumiId"
            val request = Request.Builder().url(url).get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withBangumiPacing null
                val body = response.body?.string() ?: return@withBangumiPacing null
                val root = json.parseToJsonElement(body).jsonObject
                val score = root["rating"]?.jsonObject?.get("score")?.jsonPrimitive?.content?.toFloatOrNull()
                score
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchCinemetaImdbById(imdbId: String, isMovie: Boolean): Float? {
        return try {
            val cinemetaType = if (isMovie) "movie" else "series"
            val cinemetaUrl = "https://v3-cinemeta.strem.io/meta/$cinemetaType/$imdbId.json"
            val req2 = Request.Builder().url(cinemetaUrl).get().build()
            client.newCall(req2).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                val root = json.parseToJsonElement(body).jsonObject
                val meta = root["meta"]?.jsonObject
                meta?.get("imdbRating")?.jsonPrimitive?.content?.toFloatOrNull()
            }
        } catch (_: Exception) {
            null
        }
    }

    internal suspend fun fetchJikanScore(malId: Long, isManga: Boolean = false): Float? {
        return try {
            val host = "https://jikanfortheweebs.midnightignite.me/v4"
            val path = if (isManga) "manga" else "anime"
            val url = "$host/$path/$malId"
            val req = Request.Builder().url(url).get().build()
            jikanClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                val root = json.parseToJsonElement(body).jsonObject
                root["data"]?.jsonObject?.get("score")?.jsonPrimitive?.content?.toFloatOrNull()
            }
        } catch (_: Exception) {
            null
        }
    }

    internal suspend fun fetchTmdbVote(tmdbId: Long, isMovie: Boolean, tmdbKey: String): Float? {
        if (tmdbKey.isBlank()) return null
        return try {
            val apiKey = tmdbKey
            val type = if (isMovie) "movie" else "tv"
            val url = "https://api.themoviedb.org/3/$type/$tmdbId?api_key=$apiKey"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                val root = json.parseToJsonElement(body).jsonObject
                root["vote_average"]?.jsonPrimitive?.content?.toFloatOrNull()
            }
        } catch (_: Exception) {
            null
        }
    }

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

    suspend fun fetchTmdbCollection(collectionId: Long, tmdbKey: String): TmdbCollectionData? = withContext(Dispatchers.IO) {
        if (tmdbKey.isBlank()) return@withContext null
        NetworkPacer.withTmdbPacing {
            try {
                val url = "https://api.themoviedb.org/3/collection/$collectionId?api_key=$tmdbKey"
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) return@withTmdbPacing null
                    val body = response.body?.string() ?: return@withTmdbPacing null
                    val root = json.parseToJsonElement(body).jsonObject
                    val name = root["name"]?.jsonPrimitive?.content ?: "Collection"
                    val partsArray = root["parts"]?.jsonArray ?: return@withTmdbPacing null
                    val parts = partsArray.mapNotNull { node ->
                        val obj = node.jsonObject
                        val id = obj["id"]?.jsonPrimitive?.content?.toLongOrNull() ?: return@mapNotNull null
                        val title = obj["title"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        val poster = obj["poster_path"]?.jsonPrimitive?.content
                        val release = obj["release_date"]?.jsonPrimitive?.content
                        val rating = obj["vote_average"]?.jsonPrimitive?.content?.toFloatOrNull()
                        val backdrop = obj["backdrop_path"]?.jsonPrimitive?.content
                        val synopsis = obj["overview"]?.jsonPrimitive?.content
                        com.omnitrack.app.ui.screens.detail.components.RecommendationItem(
                            title = title,
                            coverUrl = if (!poster.isNullOrBlank()) "https://image.tmdb.org/t/p/w500$poster" else "",
                            releaseYear = release?.take(4),
                            rating = rating,
                            mediaType = com.omnitrack.app.data.model.MediaType.MOVIE,
                            synopsis = synopsis,
                            tmdbId = id,
                            bannerUrl = backdrop?.let { "https://image.tmdb.org/t/p/original$it" }
                        )
                    }.sortedBy { it.releaseYear ?: "" }
                    TmdbCollectionData(name = name, parts = parts)
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    private suspend fun fetchTmdbDetails(tmdbId: Long, isMovie: Boolean, tmdbKey: String): ExtraDetails? {
        if (tmdbKey.isBlank()) return null
        return try {
            val apiKey = tmdbKey
            val type = if (isMovie) "movie" else "tv"
            val append = if (isMovie) "videos,release_dates" else "videos,content_ratings"
            val url = "https://api.themoviedb.org/3/$type/$tmdbId?api_key=$apiKey&append_to_response=$append&include_video_language=en,ja,null"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                val root = json.parseToJsonElement(body).jsonObject

                val runtime = if (isMovie) {
                    root["runtime"]?.jsonPrimitive?.content?.toIntOrNull()
                } else {
                    root["episode_run_time"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.content?.toIntOrNull()
                }
                val status = root["status"]?.jsonPrimitive?.content
                val studio = root["production_companies"]?.jsonArray?.firstOrNull()?.jsonObject?.get("name")?.jsonPrimitive?.content
                    ?: root["networks"]?.jsonArray?.firstOrNull()?.jsonObject?.get("name")?.jsonPrimitive?.content

                val totalEpisodes = if (!isMovie) {
                    root["number_of_episodes"]?.jsonPrimitive?.content?.toIntOrNull()
                } else null

                val originCountry = root["origin_country"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.content
                    ?: root["production_countries"]?.jsonArray?.firstOrNull()?.jsonObject?.get("iso_3166_1")?.jsonPrimitive?.content

                val originalLanguage = root["original_language"]?.jsonPrimitive?.content

                val releaseDate = root["first_air_date"]?.jsonPrimitive?.content
                    ?: root["release_date"]?.jsonPrimitive?.content

                val lastAirDate = root["last_air_date"]?.jsonPrimitive?.content

                // Parse US content rating certification
                val contentRating = if (isMovie) {
                    val releaseDates = root["release_dates"]?.jsonObject?.get("results")?.jsonArray
                    releaseDates?.firstOrNull { it.jsonObject["iso_3166_1"]?.jsonPrimitive?.content == "US" }
                        ?.jsonObject?.get("release_dates")?.jsonArray?.firstNotNullOfOrNull {
                            it.jsonObject["certification"]?.jsonPrimitive?.content?.takeIf { c -> c.isNotBlank() }
                        }
                } else {
                    val contentRatings = root["content_ratings"]?.jsonObject?.get("results")?.jsonArray
                    contentRatings?.firstOrNull { it.jsonObject["iso_3166_1"]?.jsonPrimitive?.content == "US" }
                        ?.jsonObject?.get("rating")?.jsonPrimitive?.content?.takeIf { r -> r.isNotBlank() }
                }

                // Parse rich video items
                val videos = root["videos"]?.jsonObject?.get("results")?.jsonArray
                val videoList = mutableListOf<MediaTrailer>()
                var trailerKey: String? = null
                if (videos != null) {
                    for (v in videos) {
                        val site = v.jsonObject["site"]?.jsonPrimitive?.content
                        val typeStr = v.jsonObject["type"]?.jsonPrimitive?.content ?: "Trailer"
                        val name = v.jsonObject["name"]?.jsonPrimitive?.content ?: "Trailer"
                        val key = v.jsonObject["key"]?.jsonPrimitive?.content
                        if (site == "YouTube" && !key.isNullOrBlank()) {
                            videoList.add(MediaTrailer(title = name, youtubeKey = key, type = typeStr))
                            if (trailerKey == null && (typeStr == "Trailer" || typeStr == "Teaser")) {
                                trailerKey = key
                            }
                        }
                    }
                }
                if (trailerKey == null && videoList.isNotEmpty()) {
                    trailerKey = videoList.first().youtubeKey
                }

                val releaseYear = when {
                    !isMovie && releaseDate != null && lastAirDate != null && status?.lowercase() in listOf("ended", "canceled", "cancelled") -> {
                        val start = releaseDate.take(4)
                        val end = lastAirDate.take(4)
                        if (start == end) start else "$start-$end"
                    }
                    !isMovie && releaseDate != null && status?.lowercase() !in listOf("ended", "canceled", "cancelled") -> {
                        "${releaseDate.take(4)}-"
                    }
                    releaseDate != null -> releaseDate.take(4)
                    else -> null
                }

                val belongsToCollObj = if (isMovie) root["belongs_to_collection"]?.let { if (it is kotlinx.serialization.json.JsonObject) it else null } else null
                val belongsToCollId = belongsToCollObj?.get("id")?.jsonPrimitive?.content?.toLongOrNull()
                val belongsToCollName = belongsToCollObj?.get("name")?.jsonPrimitive?.content
                val backdropPath = root["backdrop_path"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

                ExtraDetails(
                    trailerKey = trailerKey,
                    studio = studio,
                    runtime = runtime,
                    status = status,
                    totalEpisodes = totalEpisodes,
                    originCountry = originCountry,
                    originalLanguage = originalLanguage,
                    releaseDate = releaseDate,
                    lastAirDate = lastAirDate,
                    releaseYear = releaseYear,
                    contentRating = contentRating,
                    videos = videoList,
                    belongsToCollectionId = belongsToCollId,
                    belongsToCollectionName = belongsToCollName,
                    backdropPath = backdropPath
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchCinemetaVideos(imdbId: String): List<com.omnitrack.app.data.model.MediaEpisode> = withContext(Dispatchers.IO) {
        cinemetaVideosCache[imdbId]?.let { return@withContext it }
        NetworkPacer.coalesce("cinemeta_$imdbId") {
            cinemetaVideosCache[imdbId]?.let { return@coalesce it }
            try {
                val url = "https://v3-cinemeta.strem.io/meta/series/$imdbId.json"
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) return@coalesce emptyList()
                    val body = response.body?.string() ?: return@coalesce emptyList()
                    val root = json.parseToJsonElement(body).jsonObject
                    val meta = root["meta"]?.jsonObject ?: return@coalesce emptyList()
                    meta["tvdb_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()?.takeIf { it > 0L }?.let {
                        cinemetaTvdbIdCache[imdbId] = it
                    }
                    val videos = meta["videos"]?.jsonArray ?: return@coalesce emptyList()
                    val result = videos.mapNotNull { node ->
                        val obj = node.jsonObject
                        val sNum = obj["season"]?.jsonPrimitive?.content?.toIntOrNull() ?: return@mapNotNull null
                        val epNum = obj["episode"]?.jsonPrimitive?.content?.toIntOrNull()
                            ?: obj["number"]?.jsonPrimitive?.content?.toIntOrNull()
                            ?: return@mapNotNull null
                        val title = obj["name"]?.jsonPrimitive?.content
                            ?: obj["title"]?.jsonPrimitive?.content
                            ?: "Episode $epNum"
                        val desc = obj["overview"]?.jsonPrimitive?.content
                            ?: obj["description"]?.jsonPrimitive?.content
                        val thumb = obj["thumbnail"]?.jsonPrimitive?.content
                        val rel = obj["released"]?.jsonPrimitive?.content
                            ?: obj["firstAired"]?.jsonPrimitive?.content
                        val dateOnly = rel?.take(10)
                        val rawRating = obj["rating"]?.jsonPrimitive?.content?.toFloatOrNull()
                        val voteAvg = if (rawRating != null && rawRating > 0f) rawRating else null

                        com.omnitrack.app.data.model.MediaEpisode(
                            id = sNum * 1000L + epNum,
                            episodeNumber = epNum,
                            seasonNumber = sNum,
                            title = title,
                            overview = desc,
                            stillUrl = thumb,
                            airDate = dateOnly,
                            runtimeMinutes = null,
                            voteAverage = voteAvg,
                            ratingSource = if (voteAvg != null) "Cinemeta" else null
                        )
                    }
                    if (result.isNotEmpty()) {
                        cinemetaVideosCache[imdbId] = result
                    }
                    result
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                emptyList()
            }
        }
    }

    private suspend fun fetchSkyHookShow(tvdbId: Long): SkyHookShowData? = withContext(Dispatchers.IO) {
        if (tvdbId <= 0L) return@withContext null
        skyHookShowCache[tvdbId]?.let { return@withContext it }
        NetworkPacer.coalesce("skyhook_show_$tvdbId") {
            skyHookShowCache[tvdbId]?.let { return@coalesce it }
            try {
                val url = "https://skyhook.sonarr.tv/v1/tvdb/shows/en/$tvdbId"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "OmniTrack/1.0")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@coalesce null
                    val body = resp.body?.string() ?: return@coalesce null
                    val root = json.parseToJsonElement(body).jsonObject

                    val seasonPosters = mutableMapOf<Int, String>()
                    root["seasons"]?.jsonArray?.forEach { node ->
                        val obj = node.jsonObject
                        val sNum = obj["seasonNumber"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                            ?: return@forEach
                        val posterUrl = obj["images"]?.jsonArray?.firstNotNullOfOrNull { imgNode ->
                            val imgObj = imgNode.jsonObject
                            val coverType = imgObj["coverType"].cleanString()
                            if (coverType.equals("Poster", ignoreCase = true)) {
                                imgObj["url"].cleanString()
                            } else null
                        }
                        if (!posterUrl.isNullOrBlank()) {
                            seasonPosters[sNum] = posterUrl
                        }
                    }

                    val episodesBySeason = mutableMapOf<Int, MutableList<com.omnitrack.app.data.model.MediaEpisode>>()
                    root["episodes"]?.jsonArray?.forEach { node ->
                        val obj = node.jsonObject
                        val sNum = obj["seasonNumber"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                            ?: return@forEach
                        val epNum = obj["episodeNumber"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                            ?: return@forEach
                        val title = obj["title"].cleanString() ?: "Episode $epNum"
                        val overview = obj["overview"].cleanString()
                        val stillUrl = obj["image"].cleanString()
                        val airDate = obj["airDate"].cleanString()?.take(10)
                        val runtime = obj["runtime"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                        val list = episodesBySeason.getOrPut(sNum) { mutableListOf() }
                        list.add(
                            com.omnitrack.app.data.model.MediaEpisode(
                                id = sNum * 1000L + epNum,
                                episodeNumber = epNum,
                                seasonNumber = sNum,
                                title = title,
                                overview = overview,
                                stillUrl = stillUrl,
                                airDate = airDate,
                                runtimeMinutes = runtime
                            )
                        )
                    }
                    val sortedEpisodes = episodesBySeason.mapValues { (_, list) ->
                        list.sortedBy { it.episodeNumber }
                    }
                    val data = SkyHookShowData(
                        tvdbId = tvdbId,
                        seasonPosters = seasonPosters,
                        episodesBySeason = sortedEpisodes
                    )
                    if (seasonPosters.isNotEmpty() || sortedEpisodes.isNotEmpty()) {
                        skyHookShowCache[tvdbId] = data
                    }
                    data
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                null
            }
        }
    }

    private suspend fun fetchTmdbRawSeasonMeta(tmdbId: Long, apiKey: String): List<TmdbRawSeasonMeta> {
        if (apiKey.isBlank()) return emptyList()
        tmdbSeasonMetaCache[tmdbId]?.let { return it }
        return NetworkPacer.coalesce("tmdb_tv_meta_$tmdbId") {
            tmdbSeasonMetaCache[tmdbId]?.let { return@coalesce it }
            NetworkPacer.withTmdbPacing {
                try {
                    val url = "https://api.themoviedb.org/3/tv/$tmdbId?api_key=$apiKey"
                    val req = Request.Builder().url(url).get().build()
                    client.newCall(req).execute().use { response ->
                        if (!response.isSuccessful) return@withTmdbPacing emptyList()
                        val body = response.body?.string() ?: return@withTmdbPacing emptyList()
                        val root = json.parseToJsonElement(body).jsonObject
                        val seasons = root["seasons"]?.jsonArray ?: return@withTmdbPacing emptyList()
                        val parsed = seasons.mapNotNull { node ->
                            val obj = node.jsonObject
                            val seasonNumber = obj["season_number"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                                ?: return@mapNotNull null
                            val rawName = obj["name"].cleanString().orEmpty()
                            val epCount = obj["episode_count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                            val posterPath = obj["poster_path"].cleanString()
                            val airDate = obj["air_date"].cleanString()
                            TmdbRawSeasonMeta(
                                seasonNumber = seasonNumber,
                                rawName = rawName,
                                episodeCount = epCount,
                                posterUrl = posterPath?.let { "https://image.tmdb.org/t/p/w342$it" },
                                airDate = airDate
                            )
                        }
                        if (parsed.isNotEmpty()) {
                            tmdbSeasonMetaCache[tmdbId] = parsed
                        }
                        parsed
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    emptyList()
                }
            }
        }
    }

    private suspend fun fetchTmdbRawSeasonEpisodes(
        tmdbId: Long,
        rawSeasonNumber: Int,
        apiKey: String
    ): List<com.omnitrack.app.data.model.MediaEpisode> {
        if (apiKey.isBlank()) return emptyList()
        val cacheKey = "$tmdbId:$rawSeasonNumber"
        tmdbSeasonRawEpisodesCache[cacheKey]?.let { return it }
        return NetworkPacer.coalesce("tmdb_raw_season_${tmdbId}_$rawSeasonNumber") {
            tmdbSeasonRawEpisodesCache[cacheKey]?.let { return@coalesce it }
            NetworkPacer.withTmdbPacing {
                try {
                    val url = "https://api.themoviedb.org/3/tv/$tmdbId/season/$rawSeasonNumber?api_key=$apiKey"
                    val req = Request.Builder().url(url).get().build()
                    client.newCall(req).execute().use { response ->
                        if (!response.isSuccessful) return@withTmdbPacing emptyList()
                        val body = response.body?.string() ?: return@withTmdbPacing emptyList()
                        val root = json.parseToJsonElement(body).jsonObject
                        val episodes = root["episodes"]?.jsonArray ?: return@withTmdbPacing emptyList()
                        val parsed = episodes.mapNotNull { node ->
                            val obj = node.jsonObject
                            val epNumber = obj["episode_number"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                                ?: return@mapNotNull null
                            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                                ?: (rawSeasonNumber * 1000L + epNumber)
                            val name = obj["name"].cleanString() ?: "Episode $epNumber"
                            val overview = obj["overview"].cleanString()
                            val stillPath = obj["still_path"].cleanString()
                            val airDate = obj["air_date"].cleanString()
                            val runtime = obj["runtime"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                            val rawVoteAvg = obj["vote_average"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()
                            val voteCount = obj["vote_count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                            val trustedVote = rawVoteAvg?.takeIf {
                                it > 0f && (voteCount == null || voteCount >= 5)
                            }
                            com.omnitrack.app.data.model.MediaEpisode(
                                id = id,
                                episodeNumber = epNumber,
                                seasonNumber = rawSeasonNumber,
                                title = name,
                                overview = overview,
                                stillUrl = stillPath?.let { "https://image.tmdb.org/t/p/w780$it" },
                                airDate = airDate,
                                runtimeMinutes = runtime,
                                voteAverage = trustedVote,
                                voteCount = voteCount,
                                ratingSource = if (trustedVote != null) "TMDb" else null
                            )
                        }.sortedBy { it.episodeNumber }
                        if (parsed.isNotEmpty()) {
                            tmdbSeasonRawEpisodesCache[cacheKey] = parsed
                            if (rawSeasonNumber == 1) {
                                tmdbSeason1StillsCache[tmdbId] = parsed
                            }
                        }
                        parsed
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    emptyList()
                }
            }
        }
    }

    private fun findMatchedSubSeason(rawSeasons: List<TmdbRawSeasonMeta>, showTitle: String?): TmdbRawSeasonMeta? {
        if (showTitle.isNullOrBlank()) return null
        return rawSeasons.firstOrNull { s ->
            s.seasonNumber >= 2 &&
                s.rawName.length >= 5 &&
                !s.rawName.startsWith("Season", ignoreCase = true) &&
                showTitle.contains(s.rawName, ignoreCase = true)
        }
    }

    private fun splitEpisodesIntoCours(rawEps: List<com.omnitrack.app.data.model.MediaEpisode>): List<List<com.omnitrack.app.data.model.MediaEpisode>> {
        if (rawEps.isEmpty()) return emptyList()
        val sorted = rawEps.sortedBy { it.episodeNumber }
        val cours = mutableListOf<MutableList<com.omnitrack.app.data.model.MediaEpisode>>()
        var current = mutableListOf<com.omnitrack.app.data.model.MediaEpisode>()
        var prevDate: java.time.LocalDate? = null
        for (ep in sorted) {
            val curDate = ep.airDate?.take(10)?.let {
                runCatching { java.time.LocalDate.parse(it) }.getOrNull()
            }
            if (prevDate != null && curDate != null && java.time.temporal.ChronoUnit.DAYS.between(prevDate, curDate) > 90L && current.isNotEmpty()) {
                cours.add(current)
                current = mutableListOf()
            }
            current.add(ep)
            if (curDate != null) prevDate = curDate
        }
        if (current.isNotEmpty()) cours.add(current)
        return cours
    }

    private suspend fun fetchAniListSubSeriesCours(subSeriesTitle: String): List<Pair<Long, String?>> = withContext(Dispatchers.IO) {
        val normKey = subSeriesTitle.lowercase().trim()
        aniListSubSeriesCoursCache[normKey]?.let { return@withContext it }
        NetworkPacer.coalesce("anilist_subseries_$normKey") {
            aniListSubSeriesCoursCache[normKey]?.let { return@coalesce it }
            NetworkPacer.withAniListPacing {
                try {
                    val query = """
                        query (${'$'}search: String) {
                          Page(page: 1, perPage: 10) {
                            media(search: ${'$'}search, type: ANIME, format: TV) {
                              id
                              title { romaji english }
                              startDate { year month }
                              coverImage { extraLarge large }
                            }
                          }
                        }
                    """.trimIndent()
                    val jsonPayload = buildJsonObject {
                        put("query", query)
                        putJsonObject("variables") { put("search", subSeriesTitle.trim()) }
                    }.toString()
                    val req = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(jsonPayload.toRequestBody("application/json".toMediaType()))
                        .header("User-Agent", "OmniTrack/1.0")
                        .build()
                    val subPart = subSeriesTitle.substringAfter(":", "").substringBefore(" - ").trim().lowercase()
                    data class CourEntry(val id: Long, val year: Int, val month: Int, val posterUrl: String?)
                    val entries = client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@withAniListPacing emptyList<Pair<Long, String?>>()
                        val body = resp.body?.string() ?: return@withAniListPacing emptyList<Pair<Long, String?>>()
                        val root = json.parseToJsonElement(body).jsonObject
                        val mediaList = root["data"]?.jsonObject?.get("Page")?.jsonObject?.get("media")?.jsonArray.orEmpty()
                        mediaList.mapNotNull { elem ->
                            val obj = elem.jsonObject
                            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
                            val tObj = obj["title"]?.jsonObject
                            val eng = tObj?.get("english").cleanString()
                            val rom = tObj?.get("romaji").cleanString()
                            val matchesPrefix = eng?.lowercase()?.startsWith(normKey) == true ||
                                rom?.lowercase()?.startsWith(normKey) == true ||
                                (subPart.length >= 5 && (eng?.lowercase()?.contains(subPart) == true || rom?.lowercase()?.contains(subPart) == true))
                            if (!matchesPrefix) return@mapNotNull null
                            val year = obj["startDate"]?.jsonObject?.get("year")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: Int.MAX_VALUE
                            val month = obj["startDate"]?.jsonObject?.get("month")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: Int.MAX_VALUE
                            val coverObj = obj["coverImage"]?.jsonObject
                            val poster = coverObj?.get("extraLarge").cleanString() ?: coverObj?.get("large").cleanString()
                            CourEntry(id, year, month, poster)
                        }.sortedWith(compareBy<CourEntry> { it.year }.thenBy { it.month }.thenBy { it.id })
                            .map { it.id to it.posterUrl }
                    }
                    if (entries.isNotEmpty()) {
                        aniListSubSeriesCoursCache[normKey] = entries
                    }
                    entries
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    emptyList()
                }
            }
        }
    }

    private fun isAirDateWithinDays(dateA: String?, dateB: String?, maxDays: Long): Boolean {
        if (dateA.isNullOrBlank() || dateB.isNullOrBlank()) return false
        val parsedA = runCatching { java.time.LocalDate.parse(dateA.trim().take(10)) }.getOrNull() ?: return false
        val parsedB = runCatching { java.time.LocalDate.parse(dateB.trim().take(10)) }.getOrNull() ?: return false
        return kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(parsedA, parsedB)) <= maxDays
    }

    private suspend fun resolveTvdbId(
        tmdbId: Long,
        apiKey: String,
        imdbId: String? = null,
        anilistId: Long? = null
    ): Long? {
        tmdbTvdbIdCache[tmdbId]?.takeIf { it > 0L }?.let { return it }
        imdbId?.let { cinemetaTvdbIdCache[it] }?.takeIf { it > 0L }?.let {
            tmdbTvdbIdCache[tmdbId] = it
            return it
        }
        if (anilistId != null && anilistId > 0L) {
            fetchAniZipTvdbId(anilistId)?.takeIf { it > 0L }?.let {
                tmdbTvdbIdCache[tmdbId] = it
                return it
            }
        }
        fetchTmdbImdbId(tmdbId, false, apiKey)
        tmdbTvdbIdCache[tmdbId]?.takeIf { it > 0L }?.let { return it }
        return null
    }

    private suspend fun fetchBestTmdbAnimeEpisodeGroup(
        tmdbId: Long,
        apiKey: String
    ): List<TmdbEpisodeGroupSeason> {
        if (apiKey.isBlank()) return emptyList()
        tmdbAnimeEpisodeGroupCache[tmdbId]?.let { return it }
        return NetworkPacer.coalesce("tmdb_anime_eg_$tmdbId") {
            tmdbAnimeEpisodeGroupCache[tmdbId]?.let { return@coalesce it }
            val result = NetworkPacer.withTmdbPacing {
                try {
                    val listUrl = "https://api.themoviedb.org/3/tv/$tmdbId/episode_groups?api_key=$apiKey"
                    val listReq = Request.Builder().url(listUrl).get().build()
                    val bestGroupId = client.newCall(listReq).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val body = resp.body?.string() ?: return@use null
                        val results = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray
                            ?: return@use null
                        data class CandidateGroup(val id: String, val rank: Int, val groupCount: Int)
                        val rejectKeywords = listOf(
                            "arc", "saga", "filler", "chronolog", "dvd", "blu-ray", "bluray",
                            "absolute", "production", "netflix", "order"
                        )
                        results.mapNotNull { node ->
                            val obj = node.jsonObject
                            val id = obj["id"].cleanString() ?: return@mapNotNull null
                            val name = obj["name"].cleanString().orEmpty()
                            val lower = name.lowercase()
                            val type = obj["type"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                            val gCount = obj["group_count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                            val epCount = obj["episode_count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                            if (gCount !in 2..20 || epCount < 12) return@mapNotNull null
                            if (rejectKeywords.any { lower.contains(it) }) return@mapNotNull null
                            val rank = when {
                                type == 7 || lower.contains("season") -> 0
                                type == 6 || lower.contains("cour") -> 1
                                type == 1 || lower.contains("wikipedia") -> 2
                                else -> return@mapNotNull null
                            }
                            CandidateGroup(id, rank, gCount)
                        }.sortedWith(compareBy<CandidateGroup> { it.rank }.thenByDescending { it.groupCount })
                            .firstOrNull()?.id
                    } ?: return@withTmdbPacing emptyList()

                    val detailUrl = "https://api.themoviedb.org/3/tv/episode_group/$bestGroupId?api_key=$apiKey"
                    val detailReq = Request.Builder().url(detailUrl).get().build()
                    client.newCall(detailReq).execute().use { resp ->
                        if (!resp.isSuccessful) return@use emptyList()
                        val body = resp.body?.string() ?: return@use emptyList()
                        val groupsArr = json.parseToJsonElement(body).jsonObject["groups"]?.jsonArray
                            ?: return@use emptyList()
                        val sortedGroups = groupsArr.mapNotNull { node ->
                            val obj = node as? JsonObject ?: return@mapNotNull null
                            val order = obj["order"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: Int.MAX_VALUE
                            order to obj
                        }.sortedBy { it.first }.map { it.second }

                        val nonAsciiOrGenericSeasonRegex = Regex("(?i)^(?:cour|season|part)\\s*\\d+$")
                        val specialsNameRegex = Regex("(?i)^(?:specials?|ovas?|oads?|extras?|bonus|mini|shorts?|recaps?|movies?|films?)\\b.*")
                        val out = mutableListOf<TmdbEpisodeGroupSeason>()
                        sortedGroups.forEach { grpObj ->
                            val grpOrder = grpObj["order"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                            val rawName = grpObj["name"].cleanString().orEmpty()
                            val rawEps = grpObj["episodes"]?.jsonArray.orEmpty().mapNotNull { it as? JsonObject }
                            if (rawEps.isEmpty()) return@forEach
                            val allSpecials = rawEps.all { ep ->
                                (ep["season_number"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 1) == 0
                            }
                            val isSpecialsName = specialsNameRegex.matches(rawName.trim())
                            if (grpOrder == 0 || allSpecials || isSpecialsName) return@forEach
                            val regularEps = rawEps.filter { ep ->
                                (ep["season_number"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 1) != 0
                            }
                            if (regularEps.isEmpty()) return@forEach

                            val sNum = out.size + 1
                            val hasNonAscii = rawName.any { it.code > 127 }
                            val seasonName = if (rawName.isBlank() || hasNonAscii || nonAsciiOrGenericSeasonRegex.matches(rawName)) {
                                "Season $sNum"
                            } else {
                                rawName
                            }
                            val mappedEps = regularEps.mapIndexedNotNull { epIdx, obj ->
                                val epNum = epIdx + 1
                                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                                    ?: (sNum * 1000L + epNum)
                                val title = obj["name"].cleanString() ?: "Episode $epNum"
                                val overview = obj["overview"].cleanString()
                                val stillPath = obj["still_path"].cleanString()
                                val airDate = obj["air_date"].cleanString()?.take(10)
                                val runtime = obj["runtime"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                                val rawVote = obj["vote_average"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()
                                val voteCount = obj["vote_count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                                val trustedVote = rawVote?.takeIf { it > 0f && (voteCount == null || voteCount >= 5) }
                                com.omnitrack.app.data.model.MediaEpisode(
                                    id = id,
                                    episodeNumber = epNum,
                                    seasonNumber = sNum,
                                    title = title,
                                    overview = overview,
                                    stillUrl = stillPath?.let { "https://image.tmdb.org/t/p/w780$it" },
                                    airDate = airDate,
                                    runtimeMinutes = runtime,
                                    voteAverage = trustedVote,
                                    voteCount = voteCount,
                                    ratingSource = if (trustedVote != null) "TMDb" else null
                                )
                            }
                            if (mappedEps.isNotEmpty()) {
                                out.add(
                                    TmdbEpisodeGroupSeason(
                                        seasonNumber = sNum,
                                        name = seasonName,
                                        airDate = mappedEps.firstOrNull()?.airDate,
                                        episodes = mappedEps
                                    )
                                )
                            }
                        }
                        if (out.size >= 2) out else emptyList()
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    emptyList()
                }
            }
            tmdbAnimeEpisodeGroupCache[tmdbId] = result
            result
        }
    }

    private suspend fun fetchOmdbSeasonRatings(
        imdbId: String,
        seasonNumber: Int,
        apiKey: String
    ): List<ExternalEpisodeRating> {
        val cacheKey = "${imdbId.lowercase()}_s${seasonNumber}_${apiKey.hashCode()}"
        omdbSeasonRatingsCache[cacheKey]?.let { return it }
        return NetworkPacer.coalesce("omdb_ep_$cacheKey") {
            omdbSeasonRatingsCache[cacheKey]?.let { return@coalesce it }
            val result = NetworkPacer.withGeneralPacing {
                try {
                    val url = "https://www.omdbapi.com/?i=${URLEncoder.encode(imdbId, "UTF-8")}&Season=$seasonNumber&apikey=${URLEncoder.encode(apiKey, "UTF-8")}"
                    val req = Request.Builder().url(url).get().build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            com.omnitrack.app.util.AppLogger.d("EnrichmentRepository", "OMDb S$seasonNumber HTTP ${resp.code} for $imdbId")
                            return@withGeneralPacing emptyList()
                        }
                        val body = resp.body?.string() ?: return@withGeneralPacing emptyList()
                        val root = json.parseToJsonElement(body).jsonObject
                        if (!root["Response"].cleanString().equals("True", ignoreCase = true)) {
                            com.omnitrack.app.util.AppLogger.d("EnrichmentRepository", "OMDb S$seasonNumber Response=False for $imdbId: ${root["Error"].cleanString()}")
                            return@withGeneralPacing emptyList()
                        }
                        val parsed = root["Episodes"]?.jsonArray.orEmpty().mapNotNull { node ->
                            val o = node as? JsonObject ?: return@mapNotNull null
                            val epNum = o["Episode"].cleanString()?.toIntOrNull() ?: return@mapNotNull null
                            val epTitle = o["Title"].cleanString().orEmpty()
                            val released = o["Released"].cleanString()
                                ?.takeUnless { it.equals("N/A", ignoreCase = true) }
                                ?.take(10)
                            val rating = o["imdbRating"].cleanString()
                                ?.takeUnless { it.equals("N/A", ignoreCase = true) }
                                ?.toFloatOrNull()
                                ?.takeIf { it > 0f }
                                ?: return@mapNotNull null
                            ExternalEpisodeRating(
                                season = seasonNumber,
                                episode = epNum,
                                title = epTitle,
                                airDate = released,
                                rating = kotlin.math.round(rating * 10f) / 10f,
                                votes = null,
                                source = "IMDb"
                            )
                        }
                        com.omnitrack.app.util.AppLogger.d("EnrichmentRepository", "OMDb S$seasonNumber for $imdbId -> ${parsed.size} rated eps")
                        parsed
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    emptyList()
                }
            }
            if (result.isNotEmpty()) {
                omdbSeasonRatingsCache[cacheKey] = result
            }
            result
        }
    }

    private suspend fun resolveImdbIdByTitleViaOmdb(title: String, apiKey: String): String? = NetworkPacer.withGeneralPacing {
        val clean = title.trim()
        if (clean.length < 2 || apiKey.isBlank()) return@withGeneralPacing null
        try {
            val url = "https://www.omdbapi.com/?t=${URLEncoder.encode(clean, "UTF-8")}&type=series&apikey=${URLEncoder.encode(apiKey, "UTF-8")}"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withGeneralPacing null
                val body = resp.body?.string() ?: return@withGeneralPacing null
                val root = json.parseToJsonElement(body).jsonObject
                if (!root["Response"].cleanString().equals("True", ignoreCase = true)) return@withGeneralPacing null
                root["imdbID"].cleanString()?.takeIf { it.startsWith("tt", ignoreCase = true) }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }

    private suspend fun fetchTraktSeasonRatings(
        imdbId: String,
        seasonNumber: Int
    ): List<ExternalEpisodeRating> {
        val cacheKey = "${imdbId.lowercase()}_s$seasonNumber"
        traktSeasonRatingsCache[cacheKey]?.let { return it }
        return NetworkPacer.coalesce("trakt_ep_$cacheKey") {
            traktSeasonRatingsCache[cacheKey]?.let { return@coalesce it }
            val result = NetworkPacer.withGeneralPacing {
                try {
                    val url = "https://api.trakt.tv/shows/${URLEncoder.encode(imdbId, "UTF-8")}/seasons/$seasonNumber?extended=full"
                    val req = Request.Builder()
                        .url(url)
                        .header("Content-Type", "application/json")
                        .header("trakt-api-version", "2")
                        .header("trakt-api-key", com.omnitrack.app.data.sync.TrackerAccountVerifier.TRAKT_CLIENT_ID)
                        .header("User-Agent", "OmniTrack/1.0")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@withGeneralPacing emptyList()
                        val body = resp.body?.string() ?: return@withGeneralPacing emptyList()
                        val arr = json.parseToJsonElement(body).jsonArray
                        arr.mapNotNull { node ->
                            val o = node as? JsonObject ?: return@mapNotNull null
                            val epNum = o["number"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return@mapNotNull null
                            val sNum = o["season"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: seasonNumber
                            val epTitle = o["title"].cleanString().orEmpty()
                            val airDate = o["first_aired"].cleanString()?.take(10)
                            val rawRating = o["rating"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()
                                ?.takeIf { it > 0f }
                                ?: return@mapNotNull null
                            val votes = o["votes"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                            if (votes < 5) return@mapNotNull null
                            ExternalEpisodeRating(
                                season = sNum,
                                episode = epNum,
                                title = epTitle,
                                airDate = airDate,
                                rating = kotlin.math.round(rawRating * 10f) / 10f,
                                votes = votes,
                                source = "Trakt"
                            )
                        }
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    emptyList()
                }
            }
            traktSeasonRatingsCache[cacheKey] = result
            result
        }
    }

    private suspend fun fetchSeriesGraphSeasonRatings(
        tmdbId: Long
    ): List<ExternalEpisodeRating> {
        if (tmdbId <= 0L) return emptyList()
        seriesGraphSeasonCache[tmdbId]?.let { return it }
        return NetworkPacer.coalesce("sg_ep_$tmdbId") {
            seriesGraphSeasonCache[tmdbId]?.let { return@coalesce it }
            val result = NetworkPacer.withGeneralPacing {
                try {
                    val url = "https://seriesgraph.com/api/shows/$tmdbId/season-ratings"
                    val req = Request.Builder()
                        .url(url)
                        .header("Accept", "application/json")
                        .header("User-Agent", "OmniTrack/1.0")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@withGeneralPacing emptyList()
                        val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@withGeneralPacing emptyList()
                        val seasons = json.parseToJsonElement(body).jsonArray
                        seasons.flatMap { sNode ->
                            val sObj = sNode as? JsonObject ?: return@flatMap emptyList()
                            sObj["episodes"]?.jsonArray.orEmpty().mapNotNull { epEl ->
                                val ep = epEl as? JsonObject ?: return@mapNotNull null
                                val sNum = ep["season_number"].cleanString()?.toIntOrNull() ?: return@mapNotNull null
                                val eNum = ep["episode_number"].cleanString()?.toIntOrNull() ?: return@mapNotNull null
                                val vote = ep["vote_average"].cleanString()?.toFloatOrNull()
                                    ?.takeIf { it > 0f }
                                    ?: return@mapNotNull null
                                ExternalEpisodeRating(
                                    season = sNum,
                                    episode = eNum,
                                    title = ep["name"].cleanString().orEmpty(),
                                    airDate = ep["air_date"].cleanString()?.take(10),
                                    rating = kotlin.math.round(vote * 10f).toFloat() / 10f,
                                    votes = null,
                                    source = "IMDb"
                                )
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    emptyList()
                }
            }
            if (result.isNotEmpty()) {
                seriesGraphSeasonCache[tmdbId] = result
            }
            result
        }
    }

    suspend fun enrichEpisodesWithAccurateRatings(
        episodes: List<com.omnitrack.app.data.model.MediaEpisode>,
        imdbId: String?,
        seasonNumber: Int,
        omdbApiKey: String? = null,
        showTitle: String? = null,
        tmdbId: Long? = null,
        mdblistApiKey: String? = null
    ): List<com.omnitrack.app.data.model.MediaEpisode> = withContext(Dispatchers.IO) {
        if (episodes.isEmpty()) return@withContext episodes
        val omdbKey = omdbApiKey?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedOmdbApiKey.trim().takeIf { it.isNotBlank() }
        val effectiveMdblistKey = mdblistApiKey?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedMdblistApiKey.trim().takeIf { it.isNotBlank() }

        fun clearUnverifiedRating(ep: com.omnitrack.app.data.model.MediaEpisode): com.omnitrack.app.data.model.MediaEpisode =
            ep.copy(voteAverage = null, voteCount = null, ratingSource = null)

        // Per user BYOK ratings policy: hide third-party IMDb episode ratings unless user configured OMDb or MDBList.
        if ((omdbKey == null && effectiveMdblistKey == null) || seasonNumber < 0) {
            return@withContext episodes.map(::clearUnverifiedRating)
        }

        val cleanImdb = imdbId?.trim()?.takeIf { it.isNotBlank() }
            ?: if (omdbKey != null) showTitle?.takeIf { it.isNotBlank() }?.let { resolveImdbIdByTitleViaOmdb(it, omdbKey) } else null
        if (cleanImdb == null && (tmdbId == null || tmdbId <= 0L)) {
            return@withContext episodes.map(::clearUnverifiedRating)
        }

        fun normTitle(raw: String): String = raw.lowercase().replace(Regex("[^a-z0-9]"), "")

        fun findMatch(
            ep: com.omnitrack.app.data.model.MediaEpisode,
            pool: List<ExternalEpisodeRating>,
            allowExactNumberMatch: Boolean
        ): ExternalEpisodeRating? {
            if (pool.isEmpty()) return null
            val epTitleNorm = normTitle(ep.title)
            if (epTitleNorm.length >= 3) {
                pool.firstOrNull { normTitle(it.title) == epTitleNorm }?.let { return it }
            }
            if (allowExactNumberMatch) {
                pool.firstOrNull { it.season == ep.seasonNumber && it.episode == ep.episodeNumber }?.let { return it }
                pool.firstOrNull { it.season == seasonNumber && it.episode == ep.episodeNumber }?.let { return it }
            }
            pool.firstOrNull { isAirDateWithinDays(ep.airDate, it.airDate, 4L) }?.let { return it }
            return null
        }

        val sgAll = if (tmdbId != null && tmdbId > 0L) fetchSeriesGraphSeasonRatings(tmdbId) else emptyList()
        val sgDirect = sgAll.filter { it.season == seasonNumber }
        val sgAllowExact = sgDirect.isNotEmpty()
        val sgPool = if (sgDirect.isNotEmpty()) sgDirect else sgAll

        val needOmdbFallback = omdbKey != null && cleanImdb != null && episodes.any {
            findMatch(it, sgPool, allowExactNumberMatch = sgAllowExact) == null
        }
        val omdbDirect = if (needOmdbFallback) fetchOmdbSeasonRatings(cleanImdb!!, seasonNumber, omdbKey!!) else emptyList()
        val omdbHasContentMatch = omdbDirect.isNotEmpty() && episodes.any { findMatch(it, omdbDirect, allowExactNumberMatch = true) != null }
        val omdbPool: List<ExternalEpisodeRating> = if (!needOmdbFallback) {
            emptyList()
        } else when {
            omdbDirect.isNotEmpty() && (omdbHasContentMatch || omdbDirect.size >= episodes.size - 1) -> omdbDirect
            else -> {
                val collected = mutableListOf<ExternalEpisodeRating>()
                if (omdbDirect.isNotEmpty()) collected.addAll(omdbDirect)
                // Multi-cour anime splits may map OmniTrack S2..S12 across OMDb/IMDb S1..S11
                for (sIdx in 1..12) {
                    if (sIdx == seasonNumber) continue
                    val list = fetchOmdbSeasonRatings(cleanImdb!!, sIdx, omdbKey!!)
                    if (list.isEmpty()) break
                    collected.addAll(list)
                }
                collected
            }
        }
        val omdbAllowExact = omdbDirect.isNotEmpty()

        episodes.map { ep ->
            val bestMatch = findMatch(ep, sgPool, allowExactNumberMatch = sgAllowExact)
                ?: findMatch(ep, omdbPool, allowExactNumberMatch = omdbAllowExact)
            if (bestMatch != null) {
                ep.copy(
                    voteAverage = bestMatch.rating,
                    voteCount = bestMatch.votes ?: ep.voteCount,
                    ratingSource = "IMDb"
                )
            } else {
                clearUnverifiedRating(ep)
            }
        }
    }

    suspend fun fetchTvSeasons(
        tmdbId: Long,
        apiKey: String,
        showTitle: String? = null,
        imdbId: String? = null,
        anilistId: Long? = null
    ): List<com.omnitrack.app.data.model.MediaSeason> {
        if (anilistId != null && anilistId > 0) {
            val azMap = fetchAniZipMapping(anilistId)
            if (azMap?.isMovie == true) return emptyList()
            if (!isTmdbTvCompatibleWithAnime(tmdbId, apiKey, showTitle)) return emptyList()
        }
        val rawSeasons = fetchTmdbRawSeasonMeta(tmdbId, apiKey)
        val tmdbSeasons = rawSeasons.mapNotNull { meta ->
            if (meta.seasonNumber == 0 && meta.episodeCount <= 0) return@mapNotNull null
            com.omnitrack.app.data.model.MediaSeason(
                seasonNumber = meta.seasonNumber,
                name = if (meta.seasonNumber <= 0) "Specials" else "Season ${meta.seasonNumber}",
                episodeCount = meta.episodeCount,
                posterUrl = meta.posterUrl,
                airDate = meta.airDate
            )
        }

        // Sub-Series Detection (e.g. "BLEACH: Thousand-Year Blood War" matching TMDb Season 2 on umbrella tmdbId=30984)
        val matchedSubSeason = findMatchedSubSeason(rawSeasons, showTitle)
        if (matchedSubSeason != null && !showTitle.isNullOrBlank()) {
            val (rawEps, aniListCours) = coroutineScope {
                val epsDeferred = async { fetchTmdbRawSeasonEpisodes(tmdbId, matchedSubSeason.seasonNumber, apiKey) }
                val coursDeferred = async { fetchAniListSubSeriesCours(showTitle) }
                epsDeferred.await() to coursDeferred.await()
            }
            val cours = splitEpisodesIntoCours(rawEps)
            if (cours.isNotEmpty()) {
                return cours.mapIndexed { idx, courEps ->
                    val courNum = idx + 1
                    com.omnitrack.app.data.model.MediaSeason(
                        seasonNumber = courNum,
                        name = "Season $courNum",
                        episodeCount = courEps.size,
                        posterUrl = aniListCours.getOrNull(idx)?.second ?: matchedSubSeason.posterUrl,
                        airDate = courEps.firstOrNull()?.airDate
                    )
                }
            }
        }

        // Fast path: if TMDb returned multiple regular seasons with episodes (e.g. standard multi-season TV shows like Breaking Bad), return immediately.
        // If TMDb only returned <= 1 regular season or Season 1 has > 26 episodes (lumped anime runs like Bungo Stray Dogs / Bleach / The Apothecary Diaries),
        // consult TMDb Episode Groups (Seasons / TV Cours) and Cinemeta + TVDB!
        val hasMultiSeasonTmdb = tmdbSeasons.count { it.seasonNumber > 0 && it.episodeCount > 0 } > 1
        val hasLumpedSeason1 = tmdbSeasons.any { it.seasonNumber == 1 && it.episodeCount > 26 }
        if (hasMultiSeasonTmdb && !hasLumpedSeason1) {
            return tmdbSeasons
                .distinctBy { it.seasonNumber }
                .sortedWith(compareBy({ it.seasonNumber == 0 }, { it.seasonNumber }))
        }

        val effectiveImdbId = imdbId ?: fetchTmdbImdbId(tmdbId, false, apiKey)
        val isAnimeLookup = anilistId != null && anilistId > 0L
        val (epGroupSeasons, tvdbId, cinemetaVideos) = coroutineScope {
            val egDeferred = async {
                if (isAnimeLookup) fetchBestTmdbAnimeEpisodeGroup(tmdbId, apiKey) else emptyList()
            }
            val tvdbDeferred = async { resolveTvdbId(tmdbId, apiKey, effectiveImdbId, anilistId) }
            val cmDeferred = async {
                if (!effectiveImdbId.isNullOrBlank()) fetchCinemetaVideos(effectiveImdbId) else emptyList()
            }
            Triple(egDeferred.await(), tvdbDeferred.await(), cmDeferred.await())
        }
        val skyHook = if (tvdbId != null && tvdbId > 0L) fetchSkyHookShow(tvdbId) else null
        val tmdbSeason1Poster = tmdbSeasons.find { it.seasonNumber == 1 }?.posterUrl
        val tmdbRegularCount = tmdbSeasons.count { it.seasonNumber > 0 && it.episodeCount > 0 }
        val cinemetaRegularCount = cinemetaVideos.map { it.seasonNumber }.filter { it > 0 }.distinct().size

        // Prefer curated TMDb "Seasons"/"TV Cours" episode groups when Cinemeta/TVDB still collapses multi-cour runs (e.g. Bungo Stray Dogs 3 -> 5 seasons)
        if (epGroupSeasons.size >= 2 && epGroupSeasons.size > maxOf(cinemetaRegularCount, tmdbRegularCount)) {
            val postersBySeason: Map<Int, String?> = if (!showTitle.isNullOrBlank()) {
                coroutineScope {
                    epGroupSeasons.map { s ->
                        async {
                            val poster = skyHook?.seasonPosters?.get(s.seasonNumber)?.takeIf { epGroupSeasons.size == cinemetaRegularCount }
                                ?: fetchAniListSeasonPoster(showTitle, s.seasonNumber)
                                ?: fetchKitsuSeasonData(showTitle, s.seasonNumber)?.posterUrl
                                ?: skyHook?.seasonPosters?.get(s.seasonNumber)
                                ?: tmdbSeason1Poster
                            s.seasonNumber to poster
                        }
                    }.awaitAll().toMap()
                }
            } else emptyMap()

            val splitSeasons = epGroupSeasons.map { grp ->
                com.omnitrack.app.data.model.MediaSeason(
                    seasonNumber = grp.seasonNumber,
                    name = grp.name,
                    episodeCount = grp.episodes.size,
                    posterUrl = postersBySeason[grp.seasonNumber] ?: tmdbSeason1Poster,
                    airDate = grp.airDate
                )
            }.toMutableList()
            tmdbSeasons.find { it.seasonNumber == 0 && it.episodeCount > 0 }?.let { specials ->
                splitSeasons.add(specials)
            }
            return splitSeasons
                .distinctBy { it.seasonNumber }
                .sortedWith(compareBy({ it.seasonNumber == 0 }, { it.seasonNumber }))
        }

        // Cinemeta + TVDB (SkyHook) merge for multi-season anime (e.g. Frieren S2, Bleach S1-16, Apothecary Diaries S2/3)
        if (!effectiveImdbId.isNullOrBlank()) {
            if (cinemetaVideos.isNotEmpty()) {
                val cinemetaSeasons = cinemetaVideos.groupBy { it.seasonNumber }
                val mergedList = tmdbSeasons.toMutableList()

                // Parallel AniList/Kitsu poster discovery for any seasons still missing a SkyHook TVDB poster (up to 20 seasons)
                val seasonsNeedingPosters = cinemetaSeasons.keys.filter { sNum ->
                    sNum > 0 &&
                        mergedList.find { it.seasonNumber == sNum }?.posterUrl.isNullOrBlank() &&
                        skyHook?.seasonPosters?.get(sNum).isNullOrBlank()
                }
                val seasonPosters: Map<Int, String?> = if (!showTitle.isNullOrBlank() && seasonsNeedingPosters.isNotEmpty() && seasonsNeedingPosters.size <= 20) {
                    coroutineScope {
                        seasonsNeedingPosters.map { sNum ->
                            async {
                                val poster = fetchAniListSeasonPoster(showTitle, sNum)
                                    ?: fetchKitsuSeasonData(showTitle, sNum)?.posterUrl
                                sNum to poster
                            }
                        }.awaitAll().toMap()
                    }
                } else emptyMap()

                cinemetaSeasons.forEach { (sNum, eps) ->
                    // 1. Sanity check: Discard empty or unreleased dummy phantom seasons
                    val isPhantom = eps.isEmpty() || (
                        eps.size <= 1 &&
                        eps.all { it.airDate.isNullOrBlank() } &&
                        (eps.firstOrNull()?.title.isNullOrBlank() || eps.firstOrNull()?.title.equals("Episode 1", ignoreCase = true))
                    )
                    if (isPhantom) return@forEach

                    // 2. Specials (sNum <= 0) Sanity Check
                    if (sNum <= 0) {
                        val tmdbHasSpecials = tmdbSeasons.any { it.seasonNumber == 0 && it.episodeCount > 0 }
                        val isPromoOnly = eps.all { ep ->
                            val lower = ep.title.lowercase()
                            lower.contains("interview") || lower.contains("breakdown") || lower.contains("screening") || lower.contains("commemorative")
                        }
                        if (!tmdbHasSpecials && (isPromoOnly || eps.all { it.airDate.isNullOrBlank() })) return@forEach
                    }

                    val existing = mergedList.find { it.seasonNumber == sNum }
                    val existingYear = existing?.airDate?.take(4)?.toIntOrNull()
                    val cmYear = eps.firstOrNull()?.airDate?.take(4)?.toIntOrNull()
                    val isYearMismatch = existing != null && sNum >= 2 && existingYear != null && cmYear != null &&
                        kotlin.math.abs(existingYear - cmYear) > 1
                    val skyHookPoster = skyHook?.seasonPosters?.get(sNum)

                    if (existing == null) {
                        val resolvedPoster = skyHookPoster ?: seasonPosters[sNum]
                        val posterUrl = if (sNum <= 0) {
                            mergedList.find { it.seasonNumber == 0 }?.posterUrl ?: resolvedPoster
                        } else if (sNum == 1) {
                            mergedList.find { it.seasonNumber == 1 }?.posterUrl ?: resolvedPoster
                        } else {
                            // Prefer distinct TVDB/AniList season poster; only fall back to Season 1 poster if none exists
                            resolvedPoster ?: if (hasLumpedSeason1) tmdbSeason1Poster else null
                        }
                        mergedList.add(
                            com.omnitrack.app.data.model.MediaSeason(
                                seasonNumber = sNum,
                                name = if (sNum <= 0) "Specials" else "Season $sNum",
                                episodeCount = eps.size,
                                posterUrl = posterUrl,
                                airDate = eps.firstOrNull()?.airDate
                            )
                        )
                    } else if (isYearMismatch) {
                        // Replace colliding TMDb sequel sub-season (e.g. 2022 TYBW stored as Season 2 on 2004 Bleach) with Cinemeta Season 2 (2005)
                        val idx = mergedList.indexOf(existing)
                        val resolvedPoster = skyHookPoster ?: seasonPosters[sNum] ?: if (hasLumpedSeason1) tmdbSeason1Poster else existing.posterUrl
                        mergedList[idx] = existing.copy(
                            name = "Season $sNum",
                            episodeCount = eps.size,
                            posterUrl = resolvedPoster,
                            airDate = eps.firstOrNull()?.airDate
                        )
                    } else if (sNum == 1 && cinemetaSeasons.keys.any { it > 1 } && existing.episodeCount > eps.size && eps.isNotEmpty()) {
                        // TMDb lumped Season 1 and Season 2+ together (e.g. Apothecary Diaries 60 eps vs Cinemeta 24 eps)
                        val idx = mergedList.indexOf(existing)
                        val resolvedPoster = skyHookPoster ?: existing.posterUrl
                        mergedList[idx] = existing.copy(episodeCount = eps.size, posterUrl = resolvedPoster)
                    } else {
                        val idx = mergedList.indexOf(existing)
                        val nextCount = if (existing.episodeCount <= 0 && eps.isNotEmpty()) eps.size else existing.episodeCount
                        val nextPoster = skyHookPoster ?: existing.posterUrl?.takeIf { it.isNotBlank() } ?: seasonPosters[sNum]
                        if (nextCount != existing.episodeCount || nextPoster != existing.posterUrl) {
                            mergedList[idx] = existing.copy(episodeCount = nextCount, posterUrl = nextPoster)
                        }
                    }
                }
                return mergedList
                    .distinctBy { it.seasonNumber }
                    .sortedWith(compareBy({ it.seasonNumber == 0 }, { it.seasonNumber }))
            }
        }

        return tmdbSeasons
            .distinctBy { it.seasonNumber }
            .sortedWith(compareBy({ it.seasonNumber == 0 }, { it.seasonNumber }))
    }

    private val tmdbTvAnimeCompatCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    private suspend fun isTmdbTvCompatibleWithAnime(tmdbId: Long, apiKey: String, animeTitle: String?): Boolean {
        if (apiKey.isBlank()) return true
        val key = "$tmdbId:${animeTitle?.lowercase()?.trim().orEmpty()}"
        tmdbTvAnimeCompatCache[key]?.let { return it }
        val result = NetworkPacer.withTmdbPacing {
            try {
                val url = "https://api.themoviedb.org/3/tv/$tmdbId?api_key=$apiKey"
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withTmdbPacing false
                    val body = resp.body?.string() ?: return@withTmdbPacing false
                    val root = json.parseToJsonElement(body).jsonObject
                    val genreIds = root["genres"]?.jsonArray?.mapNotNull {
                        it.jsonObject["id"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    }.orEmpty()
                    if (16 in genreIds) return@withTmdbPacing true
                    val tvName = root["name"].cleanString().orEmpty().lowercase()
                    val tvOrig = root["original_name"].cleanString().orEmpty().lowercase()
                    val normQuery = animeTitle?.lowercase()?.replace(Regex("[^a-z0-9 ]"), " ")?.trim().orEmpty()
                    val normTokens = normQuery.split(Regex("\\s+")).filter { it.length >= 3 }
                    val titleMatches = normTokens.isNotEmpty() && normTokens.all { tok ->
                        tvName.contains(tok) || tvOrig.contains(tok)
                    }
                    titleMatches && genreIds.isEmpty()
                }
            } catch (_: Exception) {
                true
            }
        }
        tmdbTvAnimeCompatCache[key] = result
        return result
    }

    suspend fun fetchTvSeasonEpisodes(
        tmdbId: Long,
        seasonNumber: Int,
        apiKey: String,
        imdbId: String? = null,
        showTitle: String? = null,
        anilistId: Long? = null
    ): List<com.omnitrack.app.data.model.MediaEpisode> {
        if (anilistId != null && anilistId > 0) {
            val azMap = fetchAniZipMapping(anilistId)
            if (azMap?.isMovie == true) return emptyList()
            if (!isTmdbTvCompatibleWithAnime(tmdbId, apiKey, showTitle)) return emptyList()
        }
        val rawSeasons = fetchTmdbRawSeasonMeta(tmdbId, apiKey)
        val effectiveImdbId = imdbId ?: fetchTmdbImdbId(tmdbId, false, apiKey)

        // Sub-Series Detection (e.g. "BLEACH: Thousand-Year Blood War" cours 1..4 inside TMDb Season 2)
        val matchedSubSeason = findMatchedSubSeason(rawSeasons, showTitle)
        if (matchedSubSeason != null && seasonNumber > 0) {
            val rawEps = fetchTmdbRawSeasonEpisodes(tmdbId, matchedSubSeason.seasonNumber, apiKey)
            val cours = splitEpisodesIntoCours(rawEps)
            val targetCour = cours.getOrNull(seasonNumber - 1) ?: return emptyList()
            val mapped = targetCour.mapIndexed { idx, ep ->
                ep.copy(
                    seasonNumber = seasonNumber,
                    episodeNumber = idx + 1
                )
            }
            return enrichEpisodesWithAccurateRatings(mapped, effectiveImdbId, seasonNumber, showTitle = showTitle, tmdbId = tmdbId)
        }

        val cinemetaVideos = if (!effectiveImdbId.isNullOrBlank()) fetchCinemetaVideos(effectiveImdbId) else emptyList()
        val hasMultiSeasonTmdb = rawSeasons.count { it.seasonNumber > 0 && it.episodeCount > 0 } > 1
        val hasLumpedSeason1 = rawSeasons.any { it.seasonNumber == 1 && it.episodeCount > 26 }
        val isAnimeLookup = anilistId != null && anilistId > 0L

        if (isAnimeLookup && seasonNumber > 0 && (hasLumpedSeason1 || !hasMultiSeasonTmdb)) {
            val epGroupSeasons = fetchBestTmdbAnimeEpisodeGroup(tmdbId, apiKey)
            val tmdbRegularCount = rawSeasons.count { it.seasonNumber > 0 && it.episodeCount > 0 }
            val cinemetaRegularCount = cinemetaVideos.map { it.seasonNumber }.filter { it > 0 }.distinct().size
            if (epGroupSeasons.size >= 2 && epGroupSeasons.size > maxOf(cinemetaRegularCount, tmdbRegularCount)) {
                val matchedGroup = epGroupSeasons.firstOrNull { it.seasonNumber == seasonNumber }
                if (matchedGroup != null && matchedGroup.episodes.isNotEmpty()) {
                    return enrichEpisodesWithAccurateRatings(matchedGroup.episodes, effectiveImdbId, seasonNumber, showTitle = showTitle, tmdbId = tmdbId)
                }
            }
        }

        val tvdbId = resolveTvdbId(tmdbId, apiKey, effectiveImdbId, anilistId)
        val skyHookEps = if (tvdbId != null && tvdbId > 0L) {
            (skyHookShowCache[tvdbId] ?: fetchSkyHookShow(tvdbId))?.episodesBySeason?.get(seasonNumber).orEmpty()
        } else emptyList()
        val cmSeasonEps = cinemetaVideos.filter { it.seasonNumber == seasonNumber }.sortedBy { it.episodeNumber }
        val hasCinemetaS2 = cinemetaVideos.any { it.seasonNumber == 2 }

        val tmdbRawMeta = rawSeasons.firstOrNull { it.seasonNumber == seasonNumber }
        val metaYear = tmdbRawMeta?.airDate?.take(4)?.toIntOrNull()
        val cmSeasonYear = cmSeasonEps.firstOrNull()?.airDate?.take(4)?.toIntOrNull()
        val isMetaYearMismatch = seasonNumber >= 2 && hasCinemetaS2 && cmSeasonEps.isNotEmpty() &&
            metaYear != null && cmSeasonYear != null && kotlin.math.abs(metaYear - cmSeasonYear) > 1
        val hasTmdbSeasonInMeta = (rawSeasons.isEmpty() || (tmdbRawMeta != null && tmdbRawMeta.episodeCount > 0)) && !isMetaYearMismatch

        if (hasTmdbSeasonInMeta) {
            val tmdbEpisodes = fetchTmdbRawSeasonEpisodes(tmdbId, seasonNumber, apiKey)
            if (tmdbEpisodes.isNotEmpty()) {
                val sliced = if (seasonNumber == 1 && cinemetaVideos.isNotEmpty()) {
                    val cinemetaS1Count = cinemetaVideos.count { it.seasonNumber == 1 }
                    if (hasCinemetaS2 && cinemetaS1Count in 1 until tmdbEpisodes.size) {
                        tmdbEpisodes.filter { it.episodeNumber <= cinemetaS1Count }
                    } else tmdbEpisodes
                } else {
                    val epYear = tmdbEpisodes.firstOrNull()?.airDate?.take(4)?.toIntOrNull()
                    val isEpYearMismatch = seasonNumber >= 2 && hasCinemetaS2 && cmSeasonEps.isNotEmpty() &&
                        epYear != null && cmSeasonYear != null && kotlin.math.abs(epYear - cmSeasonYear) > 1
                    if (!isEpYearMismatch) tmdbEpisodes else null
                }
                if (sliced != null) {
                    val base = sliced.map { ep ->
                        val shMatch = skyHookEps.firstOrNull { it.episodeNumber == ep.episodeNumber }
                        ep.copy(
                            stillUrl = ep.stillUrl ?: shMatch?.stillUrl,
                            overview = ep.overview?.takeIf { it.isNotBlank() } ?: shMatch?.overview,
                            runtimeMinutes = ep.runtimeMinutes ?: shMatch?.runtimeMinutes
                        )
                    }
                    return enrichEpisodesWithAccurateRatings(base, effectiveImdbId, seasonNumber, showTitle = showTitle, tmdbId = tmdbId)
                }
            }
        }

        // Cinemeta + TMDb Season 1 + TVDB (SkyHook) cumulative & title/date enrichment (e.g. Bleach S2-16, Apothecary Diaries S2/3)
        if (cmSeasonEps.isNotEmpty()) {
            val tmdbSeason1Eps = tmdbSeason1StillsCache[tmdbId] ?: fetchTmdbRawSeasonEpisodes(tmdbId, 1, apiKey)
            val cinemetaS1Count = cinemetaVideos.count { it.seasonNumber == 1 }
            val isLumpedSeries = tmdbSeason1Eps.size > cinemetaS1Count && cinemetaS1Count > 0
            val priorCinemetaEpsCount = if (seasonNumber > 0) {
                cinemetaVideos.count { it.seasonNumber in 1 until seasonNumber }
            } else 0

            val merged = cmSeasonEps.mapIndexed { idx, ep ->
                val cumulativeEpNum = if (seasonNumber > 0) priorCinemetaEpsCount + idx + 1 else -1
                val byCumulative = if (isLumpedSeries && cumulativeEpNum in 1..tmdbSeason1Eps.size) {
                    tmdbSeason1Eps.firstOrNull { it.episodeNumber == cumulativeEpNum }
                } else null
                val byTitle = if (byCumulative == null) {
                    tmdbSeason1Eps.firstOrNull { t ->
                        t.title.isNotBlank() && t.title.trim().equals(ep.title.trim(), ignoreCase = true)
                    }
                } else null
                val byDate = if (byCumulative == null && byTitle == null) {
                    tmdbSeason1Eps.firstOrNull { t -> isAirDateWithinDays(t.airDate, ep.airDate, 3L) }
                } else null

                val tmdbMatch = byCumulative ?: byTitle ?: byDate
                val shMatch = skyHookEps.firstOrNull { it.episodeNumber == ep.episodeNumber }
                val resolvedStill = tmdbMatch?.stillUrl ?: shMatch?.stillUrl ?: ep.stillUrl
                val resolvedOverview = if (ep.overview.isNullOrBlank()) (tmdbMatch?.overview ?: shMatch?.overview) else ep.overview
                val resolvedRuntime = ep.runtimeMinutes ?: tmdbMatch?.runtimeMinutes ?: shMatch?.runtimeMinutes

                ep.copy(
                    stillUrl = resolvedStill,
                    overview = resolvedOverview,
                    runtimeMinutes = resolvedRuntime,
                    voteAverage = tmdbMatch?.voteAverage ?: ep.voteAverage,
                    voteCount = tmdbMatch?.voteCount ?: ep.voteCount,
                    ratingSource = if (tmdbMatch?.voteAverage != null) tmdbMatch.ratingSource else ep.ratingSource
                )
            }
            return enrichEpisodesWithAccurateRatings(merged, effectiveImdbId, seasonNumber, showTitle = showTitle, tmdbId = tmdbId)
        }

        if (skyHookEps.isNotEmpty()) {
            return enrichEpisodesWithAccurateRatings(skyHookEps, effectiveImdbId, seasonNumber, showTitle = showTitle, tmdbId = tmdbId)
        }

        return emptyList()
    }

    private fun extractSeriesBaseTitle(title: String): String {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return trimmed
        val stripped = trimmed
            .replace(
                Regex("(?i)(?:\\s*[:\\-â€“]\\s*|\\s+)(?:(?:the\\s+)?final\\s+season|season\\s*\\d+|\\d+(?:st|nd|rd|th)\\s+season|part\\s*\\d+|cour\\s*\\d+).*$"),
                ""
            )
            .trim()
            .trimEnd(':', '-', 'â€“')
            .trim()
        return stripped.takeIf { it.length >= 2 } ?: trimmed
    }

    private fun isTitleMatchingBase(baseTitle: String, vararg candidates: String?): Boolean {
        val stopwords = setOf(
            "the", "and", "of", "in", "to", "a", "an", "no", "wa", "ga", "ni", "wo", "de",
            "season", "part", "cour", "final", "tv", "ova", "movie", "special", "specials",
            "2nd", "3rd", "4th", "5th"
        )
        fun tokenize(raw: String): Pair<String, List<String>> {
            val cleaned = raw.lowercase()
                .replace(Regex("(?<=[a-z0-9])[:;](?=[a-z0-9])"), "")
                .replace(Regex("[^a-z0-9]+"), " ")
                .trim()
            val compact = cleaned.replace(" ", "")
            val words = cleaned.split(Regex("\\s+"))
                .filter { it.length >= 2 && it !in stopwords }
                .distinct()
            return compact to words
        }
        val (compactBase, baseWords) = tokenize(baseTitle)
        val dashPrefixRaw = Regex("""^(.+?)\s+[-â€“]\s*.*$""").find(baseTitle.trim())?.groupValues?.getOrNull(1)?.trim()
        val prefixCompact = dashPrefixRaw?.let { tokenize(it).first }?.takeIf { it.length >= 6 }

        for (rawCand in candidates) {
            val cand = rawCand?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val (candCompact, candWordsList) = tokenize(cand)
            val candWords = candWordsList.toSet()
            if (compactBase.length >= 4 && (candCompact.contains(compactBase) || (candCompact.length >= 4 && compactBase.contains(candCompact)))) {
                return true
            }
            if (prefixCompact != null && candCompact.startsWith(prefixCompact)) {
                return true
            }
            if (baseWords.isNotEmpty()) {
                val anchor = baseWords.first()
                val anchorMatch = anchor in candWords || (anchor.length >= 4 && candCompact.contains(anchor))
                if (anchorMatch) {
                    if (baseWords.size == 1) return true
                    val matchedCount = baseWords.count { it in candWords || (it.length >= 4 && candCompact.contains(it)) }
                    if (matchedCount >= minOf(2, baseWords.size)) return true
                }
            } else if (compactBase.length >= 3 && candCompact.contains(compactBase)) {
                return true
            }
        }
        return false
    }

    data class KitsuSeasonData(
        val posterUrl: String? = null,
        val stills: Map<Int, String> = emptyMap()
    )

    suspend fun fetchKitsuSeasonData(title: String, seasonNumber: Int): KitsuSeasonData? = withContext(Dispatchers.IO) {
        val cacheKey = "$title:$seasonNumber"
        kitsuSeasonDataCache[cacheKey]?.let { return@withContext it }
        try {
            val baseTitle = extractSeriesBaseTitle(title)
            val candidateQueries = if (seasonNumber > 1) {
                listOfNotNull(
                    "$baseTitle Season $seasonNumber",
                    "$baseTitle $seasonNumber",
                    baseTitle
                ).distinct()
            } else {
                listOf(baseTitle, title).distinct()
            }

            var matchedAnime: kotlinx.serialization.json.JsonObject? = null

            for (query in candidateQueries) {
                val encoded = java.net.URLEncoder.encode(query, "UTF-8")
                val url = "https://kitsu.io/api/edge/anime?filter[text]=$encoded&page[limit]=10"
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/vnd.api+json")
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                    .build()

                val items = client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val body = resp.body?.string() ?: return@use emptyList()
                    val root = json.parseToJsonElement(body).jsonObject
                    root["data"]?.jsonArray?.mapNotNull { it.jsonObject } ?: emptyList()
                }

                if (items.isEmpty()) continue

                if (seasonNumber <= 1) {
                    matchedAnime = items.firstOrNull { item ->
                        val attrs = item["attributes"]?.jsonObject
                        val canonical = attrs?.get("canonicalTitle")?.jsonPrimitive?.contentOrNull.orEmpty()
                        val titlesObj = attrs?.get("titles")?.jsonObject
                        val allTitles = titlesObj?.values?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty() + canonical
                        isTitleMatchingBase(baseTitle, *allTitles.toTypedArray())
                    }
                    if (matchedAnime != null) break
                } else {
                    for (item in items) {
                        val attrs = item["attributes"]?.jsonObject
                        val canonical = attrs?.get("canonicalTitle")?.jsonPrimitive?.contentOrNull?.lowercase() ?: ""
                        val titlesObj = attrs?.get("titles")?.jsonObject
                        val allTitlesRaw = titlesObj?.values?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty() + canonical
                        if (!isTitleMatchingBase(baseTitle, *allTitlesRaw.toTypedArray())) continue
                        val allTitles = allTitlesRaw.map { it.lowercase() }
                        val posterObj = attrs?.get("posterImage")?.jsonObject
                        val hasPoster = posterObj?.get("large")?.jsonPrimitive?.contentOrNull != null ||
                            posterObj?.get("original")?.jsonPrimitive?.contentOrNull != null
                        val isSeasonMatch = allTitles.any { t ->
                            t.contains("${seasonNumber}nd") ||
                            t.contains("${seasonNumber}rd") ||
                            t.contains("${seasonNumber}th") ||
                            t.contains("season $seasonNumber") ||
                            t.contains(" $seasonNumber") ||
                            t.contains("ç¬¬${seasonNumber}æœŸ") ||
                            t.contains("s$seasonNumber")
                        }
                        if (isSeasonMatch && hasPoster) {
                            matchedAnime = item
                            break
                        } else if (isSeasonMatch && matchedAnime == null) {
                            matchedAnime = item
                        }
                    }
                    if (matchedAnime != null) break
                }
            }

            if (matchedAnime == null) return@withContext null

            val posterObj = matchedAnime["attributes"]?.jsonObject?.get("posterImage")?.jsonObject
            val posterUrl = posterObj?.get("large")?.jsonPrimitive?.contentOrNull
                ?: posterObj?.get("original")?.jsonPrimitive?.contentOrNull
                ?: posterObj?.get("medium")?.jsonPrimitive?.contentOrNull

            val result = KitsuSeasonData(posterUrl = posterUrl, stills = emptyMap())
            kitsuSeasonDataCache[cacheKey] = result
            result
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchAniListSeasonPoster(title: String, seasonNumber: Int): String? = withContext(Dispatchers.IO) {
        val strippedTitle = extractSeriesBaseTitle(title)
        val cacheKey = "$strippedTitle:$seasonNumber"
        aniListSeasonPosterCache[cacheKey]?.let { return@withContext it }

        try {
            val query = """
                query (${'$'}search: String) {
                  Page(page: 1, perPage: 6) {
                    media(search: ${'$'}search, type: ANIME) {
                      title { romaji english }
                      coverImage { extraLarge large }
                    }
                  }
                }
            """.trimIndent()
            val suffix = if (seasonNumber in 11..13) "th" else when (seasonNumber % 10) {
                1 -> "st"
                2 -> "nd"
                3 -> "rd"
                else -> "th"
            }
            val searchQueries = if (seasonNumber <= 1) {
                listOf(strippedTitle)
            } else {
                listOf(
                    "$strippedTitle Season $seasonNumber",
                    "$strippedTitle $seasonNumber$suffix Season"
                ).distinct()
            }
            for (sq in searchQueries) {
                val jsonPayload = buildJsonObject {
                    put("query", query)
                    putJsonObject("variables") {
                        put("search", sq)
                    }
                }.toString()
                val req = Request.Builder()
                    .url("https://graphql.anilist.co")
                    .post(jsonPayload.toRequestBody("application/json".toMediaType()))
                    .header("User-Agent", "OmniTrack/1.0")
                    .build()
                val foundImg = NetworkPacer.withAniListPacing {
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@withAniListPacing null
                        val body = resp.body?.string() ?: return@withAniListPacing null
                        val root = json.parseToJsonElement(body).jsonObject
                        val mediaList = root["data"]?.jsonObject?.get("Page")?.jsonObject?.get("media")?.jsonArray.orEmpty()
                        for (itemElem in mediaList) {
                            val media = itemElem.jsonObject
                            val titleObj = media["title"]?.jsonObject
                            val rTitle = titleObj?.get("romaji")?.jsonPrimitive?.contentOrNull.orEmpty()
                            val eTitle = titleObj?.get("english")?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (!isTitleMatchingBase(strippedTitle, rTitle, eTitle)) continue
                            if (seasonNumber >= 2) {
                                val combined = "$rTitle $eTitle".lowercase()
                                val hasSeason = combined.contains("season $seasonNumber") ||
                                    combined.contains("${seasonNumber}nd") ||
                                    combined.contains("${seasonNumber}rd") ||
                                    combined.contains("${seasonNumber}th") ||
                                    combined.contains("part $seasonNumber") ||
                                    combined.contains(" $seasonNumber")
                                if (!hasSeason) continue
                            }
                            val cover = media["coverImage"]?.jsonObject
                            val url = cover?.get("extraLarge")?.jsonPrimitive?.contentOrNull
                                ?: cover?.get("large")?.jsonPrimitive?.contentOrNull
                            if (!url.isNullOrBlank()) return@withAniListPacing url
                        }
                        null
                    }
                }
                if (!foundImg.isNullOrBlank()) {
                    aniListSeasonPosterCache[cacheKey] = foundImg
                    return@withContext foundImg
                }
            }
            null
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }

    suspend fun fetchAniListNextAiring(title: String, seasonNumber: Int? = null): com.omnitrack.app.data.model.NextAiringEpisode? = withContext(Dispatchers.IO) {
        try {
            val query = """
                query (${'$'}search: String) {
                  Page(page: 1, perPage: 8) {
                    media(search: ${'$'}search, type: ANIME) {
                      id
                      title { romaji english }
                      status
                      episodes
                      nextAiringEpisode {
                        airingAt
                        timeUntilAiring
                        episode
                      }
                    }
                  }
                }
            """.trimIndent()

            val baseTitle = extractSeriesBaseTitle(title)
            val cleanTitle = title.replace(Regex("[:\\-_â€“]"), " ").trim()
            val searchQueries = mutableListOf<String>()
            if (seasonNumber != null && seasonNumber > 1) {
                searchQueries.add("$baseTitle Season $seasonNumber")
                searchQueries.add("$cleanTitle Season $seasonNumber")
            }
            searchQueries.add(title)
            searchQueries.add(cleanTitle)
            searchQueries.add(baseTitle)

            for (sq in searchQueries.distinct()) {
                val jsonPayload = buildJsonObject {
                    put("query", query)
                    putJsonObject("variables") {
                        put("search", sq)
                    }
                }.toString()
                val req = Request.Builder()
                    .url("https://graphql.anilist.co")
                    .post(jsonPayload.toRequestBody("application/json".toMediaType()))
                    .header("User-Agent", "OmniTrack/1.0")
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string() ?: return@use
                        val root = json.parseToJsonElement(body).jsonObject
                        val mediaList = root["data"]?.jsonObject?.get("Page")?.jsonObject?.get("media")?.jsonArray.orEmpty()
                        for (itemElem in mediaList) {
                            val mediaObj = itemElem.jsonObject
                            val tObj = mediaObj["title"]?.jsonObject
                            val eng = tObj?.get("english")?.jsonPrimitive?.contentOrNull
                            val rom = tObj?.get("romaji")?.jsonPrimitive?.contentOrNull
                            if (!isTitleMatchingBase(baseTitle, eng, rom)) continue
                            val nextAiring = mediaObj["nextAiringEpisode"]?.let { if (it is kotlinx.serialization.json.JsonObject) it else null }
                            if (nextAiring != null) {
                                val ep = nextAiring["episode"]?.jsonPrimitive?.content?.toIntOrNull() ?: continue
                                val airingAt = nextAiring["airingAt"]?.jsonPrimitive?.content?.toLongOrNull()
                                val timeUntil = nextAiring["timeUntilAiring"]?.jsonPrimitive?.content?.toLongOrNull()
                                val mediaTitle = eng ?: rom

                                return@withContext com.omnitrack.app.data.model.NextAiringEpisode(
                                    seasonNumber = seasonNumber,
                                    episodeNumber = ep,
                                    title = mediaTitle,
                                    airingAtEpochSec = airingAt,
                                    timeUntilAiringSec = timeUntil
                                )
                            }
                        }
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchAnimeDetails(
        anilistId: Long? = null,
        malId: Long? = null,
        title: String? = null,
        existingSeasonsCount: Int = 1,
        mediaType: MediaType = MediaType.ANIME
    ): AnimeEnrichedDetails? = withContext(Dispatchers.IO) {
        try {
            fun buildMediaQuery(withNovelFormat: Boolean): String {
                val formatClause = if (withNovelFormat) ", format: NOVEL" else ""
                return """
                query (${'$'}id: Int, ${'$'}idMal: Int, ${'$'}search: String, ${'$'}type: MediaType) {
                  Media(id: ${'$'}id, idMal: ${'$'}idMal, search: ${'$'}search, type: ${'$'}type$formatClause) {
                    id
                    idMal
                    title {
                      romaji
                      english
                      native
                    }
                    format
                    status
                    season
                    seasonYear
                    source
                    countryOfOrigin
                    startDate {
                      year
                      month
                      day
                    }
                    endDate {
                      year
                      month
                      day
                    }
                    externalLinks {
                      id
                      url
                      site
                      type
                      icon
                      color
                    }
                    synonyms
                    duration
                    popularity
                    favourites
                    description(asHtml: false)
                    bannerImage
                    coverImage {
                      large
                      extraLarge
                    }
                    averageScore
                    episodes
                    chapters
                    volumes
                    genres
                    tags {
                      id
                      name
                      rank
                      isMediaSpoiler
                      isGeneralSpoiler
                    }
                    nextAiringEpisode {
                      episode
                      airingAt
                      timeUntilAiring
                    }
                    characters(sort: [ROLE, RELEVANCE, ID], perPage: 25) {
                      edges {
                        role
                        node {
                          id
                          name {
                            full
                          }
                          image {
                            large
                          }
                        }
                        voiceActors(language: JAPANESE) {
                          id
                          name {
                            full
                          }
                          image {
                            large
                          }
                          languageV2
                        }
                      }
                    }
                    staff(sort: [RELEVANCE, ID], perPage: 25) {
                      edges {
                        role
                        node {
                          id
                          name {
                            full
                            native
                          }
                          image {
                            large
                          }
                        }
                      }
                    }
                    relations {
                      edges {
                        relationType
                        node {
                          id
                          idMal
                          title {
                            romaji
                            english
                          }
                          format
                          type
                          status
                          startDate {
                            year
                            month
                          }
                          bannerImage
                          coverImage {
                            large
                            extraLarge
                          }
                          relations {
                            edges {
                              relationType
                              node {
                                id
                                idMal
                                title {
                                  romaji
                                  english
                                }
                                format
                                type
                                status
                                startDate {
                                  year
                                  month
                                }
                                bannerImage
                                coverImage {
                                  large
                                  extraLarge
                                }
                              }
                            }
                          }
                        }
                      }
                    }
                    studios {
                      edges {
                        isMain
                        node {
                          id
                          name
                          isAnimationStudio
                        }
                      }
                    }
                  }
                }
            """.trimIndent()
            }

            val anilistMediaType = if (mediaType == MediaType.MANGA || mediaType == MediaType.NOVEL) "MANGA" else "ANIME"

            // Safe lookup: Only send ONE mutually exclusive variable to avoid AND-filtering in AniList
            val candidateVars = mutableListOf<JsonObject>()
            if (anilistId != null && anilistId > 0) {
                candidateVars.add(buildJsonObject {
                    put("id", anilistId)
                    put("type", anilistMediaType)
                })
            }
            if (malId != null && malId > 0) {
                candidateVars.add(buildJsonObject {
                    put("idMal", malId)
                    put("type", anilistMediaType)
                })
            }
            if (!title.isNullOrBlank()) {
                val strippedTitle = title.replace(Regex("""\s*\((Light Novel|Web Novel|Novel|LN|WN)\)\s*$""", RegexOption.IGNORE_CASE), "").trim()
                val cleanTitle = strippedTitle.replace(Regex("[:\\-_â€“]"), " ").trim()
                val baseTitle = extractSeriesBaseTitle(strippedTitle)
                candidateVars.add(buildJsonObject {
                    put("search", strippedTitle)
                    put("type", anilistMediaType)
                })
                if (cleanTitle != strippedTitle) {
                    candidateVars.add(buildJsonObject {
                        put("search", cleanTitle)
                        put("type", anilistMediaType)
                    })
                }
                if (baseTitle != strippedTitle && baseTitle.length >= 3) {
                    candidateVars.add(buildJsonObject {
                        put("search", baseTitle)
                        put("type", anilistMediaType)
                    })
                }
            }

            for (vars in candidateVars) {
                val useNovelFormat = mediaType == MediaType.NOVEL && vars.containsKey("search")
                val jsonPayload = buildJsonObject {
                    put("query", buildMediaQuery(useNovelFormat))
                    put("variables", vars)
                }.toString()

                val req = Request.Builder()
                    .url("https://graphql.anilist.co")
                    .post(jsonPayload.toRequestBody("application/json".toMediaType()))
                    .header("User-Agent", "OmniTrack/1.0")
                    .build()

                val result = client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string() ?: return@use null
                    val root = json.parseToJsonElement(body).jsonObject
                    val media = root["data"]?.jsonObject?.get("Media")?.jsonObject ?: return@use null

                    val resolvedId = media["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                    val resolvedMalId = media["idMal"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()

                    val mediaTitleObj = media["title"]?.jsonObject
                    val mediaSynonyms = media["synonyms"]?.jsonArray.orEmpty().mapNotNull { it.cleanString() }
                    val rawEnglishTitle = mediaTitleObj?.get("english").cleanString()
                    val mediaRomajiTitle = mediaTitleObj?.get("romaji").cleanString()
                    val mediaEnglishTitle = com.omnitrack.app.data.preferences.PreferenceManager.resolvePreferredEnglishTitle(
                        officialEnglish = rawEnglishTitle,
                        romaji = mediaRomajiTitle,
                        synonyms = mediaSynonyms
                    )
                    val mediaNativeTitle = mediaTitleObj?.get("native").cleanString()

                    val mediaSynopsis = media["description"].cleanString()
                    val mediaBanner = media["bannerImage"].cleanString()
                    val mediaCover = media["coverImage"]?.jsonObject?.get("extraLarge").cleanString()
                        ?: media["coverImage"]?.jsonObject?.get("large").cleanString()
                    val mediaScore = media["averageScore"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.let { it / 10f }
                    val mediaEpisodes = media["episodes"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val mediaChapters = media["chapters"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val mediaVolumes = media["volumes"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val mediaGenres = media["genres"]?.jsonArray.orEmpty().mapNotNull { it.cleanString() }
                    if (vars.containsKey("search") && !title.isNullOrBlank()) {
                        val strippedQuery = title.replace(Regex("""\s*\((Light Novel|Web Novel|Novel|LN|WN)\)\s*$""", RegexOption.IGNORE_CASE), "").trim()
                        val candTitles = listOfNotNull(mediaEnglishTitle, mediaRomajiTitle, mediaNativeTitle) + mediaSynonyms
                        if (!isStrictAniListTitleMatch(strippedQuery, candTitles)) {
                            com.omnitrack.app.util.AppLogger.d(
                                "EnrichmentRepository",
                                "Rejected AniList fuzzy mismatch for '$title': got '$mediaEnglishTitle' / '$mediaRomajiTitle' (id=$resolvedId)"
                            )
                            return@use null
                        }
                    }
                    val mediaPopularity = media["popularity"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val mediaFavourites = media["favourites"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val mediaDuration = media["duration"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val mediaFormat = media["format"].cleanString()
                    val mediaStatus = media["status"].cleanString()
                    val mediaSeason = media["season"].cleanString()
                    val mediaSeasonYear = media["seasonYear"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val mediaSource = media["source"].cleanString()
                    val mediaCountryOfOrigin = media["countryOfOrigin"].cleanString()

                    val startObj = media["startDate"]?.jsonObject
                    val sYear = startObj?.get("year")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val sMonth = startObj?.get("month")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val sDay = startObj?.get("day")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val mediaStartDate = formatAniListDate(sYear, sMonth, sDay)

                    val endObj = media["endDate"]?.jsonObject
                    val eYear = endObj?.get("year")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val eMonth = endObj?.get("month")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val eDay = endObj?.get("day")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val mediaEndDate = formatAniListDate(eYear, eMonth, eDay)

                    val externalLinkList = mutableListOf<com.omnitrack.app.data.model.ExternalLinkItem>()
                    val extEdges = media["externalLinks"]?.jsonArray.orEmpty()
                    for (elem in extEdges) {
                        val obj = elem.jsonObject
                        val eId = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                        val eUrl = obj["url"].cleanString() ?: continue
                        val eSite = obj["site"].cleanString() ?: continue
                        val eType = obj["type"].cleanString()
                        val eIcon = obj["icon"].cleanString()
                        val eColor = obj["color"].cleanString()
                        externalLinkList.add(
                            com.omnitrack.app.data.model.ExternalLinkItem(
                                id = eId,
                                url = eUrl,
                                site = eSite,
                                type = eType,
                                icon = eIcon,
                                color = eColor
                            )
                        )
                    }

                    val tagList = mutableListOf<com.omnitrack.app.data.model.AnimeTagItem>()
                    val tagsArray = media["tags"]?.jsonArray.orEmpty()
                    for (tElem in tagsArray) {
                        val tObj = tElem.jsonObject
                        val tId = tObj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                        val tName = tObj["name"].cleanString() ?: continue
                        val tRank = tObj["rank"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                        val isMediaSpoiler = tObj["isMediaSpoiler"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                        val isGeneralSpoiler = tObj["isGeneralSpoiler"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                        tagList.add(
                            com.omnitrack.app.data.model.AnimeTagItem(
                                id = tId,
                                name = tName,
                                rank = tRank,
                                isMediaSpoiler = isMediaSpoiler,
                                isGeneralSpoiler = isGeneralSpoiler
                            )
                        )
                    }

                    // 1. Next Airing
                    val nextAiringObj = media["nextAiringEpisode"]?.let { if (it is JsonObject) it else null }
                    val airingSchedule = if (nextAiringObj != null) {
                        val ep = nextAiringObj["episode"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                        val at = nextAiringObj["airingAt"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                        if (ep != null && at != null) {
                            AnimeAiringSchedule(episodeNumber = ep, airingAtEpochSeconds = at)
                        } else null
                    } else null

                    // 2. Characters & Seiyuu (sort: [ROLE, RELEVANCE, ID])
                    val charList = mutableListOf<AnimeCharacterItem>()
                    val charEdges = media["characters"]?.jsonObject?.get("edges")?.jsonArray.orEmpty()
                    for (edgeElem in charEdges) {
                        val edge = edgeElem.jsonObject
                        val role = edge["role"].cleanString() ?: "SUPPORT"
                        val node = edge["node"]?.jsonObject ?: continue
                        val charId = node["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                        val charName = node["name"]?.jsonObject?.get("full").cleanString() ?: continue
                        val charImg = node["image"]?.jsonObject?.get("large").cleanString()

                        val vaEdges = edge["voiceActors"]?.jsonArray.orEmpty()
                        val primaryVa = vaEdges.firstOrNull()?.jsonObject
                        val vaId = primaryVa?.get("id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                        val vaName = primaryVa?.get("name")?.jsonObject?.get("full").cleanString()
                        val vaImg = primaryVa?.get("image")?.jsonObject?.get("large").cleanString()
                        val vaLang = primaryVa?.get("languageV2").cleanString() ?: "Japanese"

                        charList.add(
                            AnimeCharacterItem(
                                characterId = charId,
                                characterName = charName,
                                characterRole = role,
                                characterImageUrl = charImg,
                                voiceActorId = vaId,
                                voiceActorName = vaName,
                                voiceActorImageUrl = vaImg,
                                voiceActorLanguage = if (vaLang.contains("Japan", ignoreCase = true)) "JP" else vaLang.take(2).uppercase()
                            )
                        )
                    }

                    // 2b. Production Staff (Director, Original Creator, Music, Character Design, etc.)
                    val staffList = mutableListOf<AnimeStaffItem>()
                    val staffEdges = media["staff"]?.jsonObject?.get("edges")?.jsonArray.orEmpty()
                    for (edgeElem in staffEdges) {
                        val edge = edgeElem.jsonObject
                        val sRole = edge["role"].cleanString() ?: continue
                        val node = edge["node"]?.jsonObject ?: continue
                        val sId = node["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                        val sName = node["name"]?.jsonObject?.get("full").cleanString() ?: continue
                        val sNative = node["name"]?.jsonObject?.get("native").cleanString()
                        val sImg = node["image"]?.jsonObject?.get("large").cleanString()

                        staffList.add(
                            AnimeStaffItem(
                                staffId = sId,
                                name = sName,
                                nativeName = sNative,
                                role = sRole,
                                imageUrl = sImg
                            )
                        )
                    }

                    // 3. Franchise & Relations with smart season deduplication and multi-season mapping
                    val relationList = mutableListOf<AnimeRelationItem>()
                    val relEdges = media["relations"]?.jsonObject?.get("edges")?.jsonArray.orEmpty()
                    val baseTitleNorm = (title ?: "").lowercase().replace(Regex("[^a-z0-9]"), "")
                    val seasonAniListMap = mutableMapOf<Int, Long>()
                    val seasonMalMap = mutableMapOf<Int, Long>()

                    fun parseSeasonNumber(text: String?): Int? {
                        if (text.isNullOrBlank()) return null
                        val m1 = Regex("""(?i)\bseason\s*(\d+)\b""").find(text)
                        if (m1 != null) return m1.groupValues[1].toIntOrNull()
                        val m2 = Regex("""(?i)\b(\d+)(?:st|nd|rd|th)\s*season\b""").find(text)
                        if (m2 != null) return m2.groupValues[1].toIntOrNull()
                        return null
                    }

                    val rootTitle = mediaEnglishTitle ?: mediaRomajiTitle ?: title ?: ""
                    val rootSeason = parseSeasonNumber(rootTitle) ?: 1
                    if (resolvedId != null && resolvedId > 0) {
                        seasonAniListMap[rootSeason] = resolvedId
                    }
                    if (resolvedMalId != null && resolvedMalId > 0) {
                        seasonMalMap[rootSeason] = resolvedMalId
                    }

                    for (edgeElem in relEdges) {
                        val edge = edgeElem.jsonObject
                        val relType = edge["relationType"].cleanString() ?: continue
                        val node = edge["node"]?.jsonObject ?: continue
                        val relId = node["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                        val relIdMal = node["idMal"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                        val relFormat = node["format"].cleanString() ?: "TV"
                        val relTypeCategory = node["type"].cleanString() ?: "ANIME"
                        val english = node["title"]?.jsonObject?.get("english").cleanString()
                        val romaji = node["title"]?.jsonObject?.get("romaji").cleanString()
                        val relTitle = english ?: romaji ?: "Unknown Title"
                        val relBanner = node["bannerImage"].cleanString()
                        val cover = node["coverImage"]?.jsonObject?.get("extraLarge").cleanString()
                            ?: node["coverImage"]?.jsonObject?.get("large").cleanString()
                        val year = node["startDate"]?.jsonObject?.get("year")?.jsonPrimitive?.contentOrNull?.toIntOrNull()

                        // Extract per-season AniList ID from Level 1 relation
                        val sNum = parseSeasonNumber(relTitle)
                        var assignedParentSeason: Int? = sNum
                        if (sNum != null && sNum > 0) {
                            if (!seasonAniListMap.containsKey(sNum)) {
                                seasonAniListMap[sNum] = relId
                            }
                            if (relIdMal != null && relIdMal > 0 && !seasonMalMap.containsKey(sNum)) {
                                seasonMalMap[sNum] = relIdMal
                            }
                        } else if (relFormat in listOf("TV", "TV_SHORT", "ONA") && relType == "SEQUEL") {
                            val seqNum = if (!seasonAniListMap.containsKey(2)) 2 else ((seasonAniListMap.keys.maxOrNull() ?: 1) + 1)
                            assignedParentSeason = seqNum
                            seasonAniListMap[seqNum] = relId
                            if (relIdMal != null && relIdMal > 0 && !seasonMalMap.containsKey(seqNum)) {
                                seasonMalMap[seqNum] = relIdMal
                            }
                        } else if (relType in listOf("SIDE_STORY", "SPECIAL", "OVA")) {
                            if (!seasonAniListMap.containsKey(0)) {
                                seasonAniListMap[0] = relId
                            }
                            if (relIdMal != null && relIdMal > 0 && !seasonMalMap.containsKey(0)) {
                                seasonMalMap[0] = relIdMal
                            }
                        }

                        // Inspect Level 2 nested relations for multi-season TV anime:
                        // Traversed on ADAPTATION (e.g. Manga/Novel linking all seasons) or SEQUEL/PREQUEL/PARENT
                        if (relType in listOf("ADAPTATION", "SEQUEL", "PREQUEL", "PARENT")) {
                            val childEdges = node["relations"]?.jsonObject?.get("edges")?.jsonArray.orEmpty()
                            for (childElem in childEdges) {
                                val cEdge = childElem.jsonObject
                                val cRelType = cEdge["relationType"].cleanString() ?: continue
                                val cNode = cEdge["node"]?.jsonObject ?: continue
                                val cId = cNode["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                                val cIdMal = cNode["idMal"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                                val cFormat = cNode["format"].cleanString() ?: "TV"
                                val cType = cNode["type"].cleanString() ?: "ANIME"
                                val cEng = cNode["title"]?.jsonObject?.get("english").cleanString()
                                val cRom = cNode["title"]?.jsonObject?.get("romaji").cleanString()
                                val cTitle = cEng ?: cRom ?: ""

                                if (cType.equals("ANIME", ignoreCase = true) && cFormat in listOf("TV", "TV_SHORT", "ONA")) {
                                    val cNum = parseSeasonNumber(cTitle)
                                    if (cNum != null && cNum > 0) {
                                        if (!seasonAniListMap.containsKey(cNum)) {
                                            seasonAniListMap[cNum] = cId
                                        }
                                        if (cIdMal != null && cIdMal > 0 && !seasonMalMap.containsKey(cNum)) {
                                            seasonMalMap[cNum] = cIdMal
                                        }
                                    } else if (cRelType == "SEQUEL" && relType == "SEQUEL" && assignedParentSeason != null) {
                                        val nextSeqSeason = assignedParentSeason + 1
                                        if (!seasonAniListMap.containsKey(nextSeqSeason)) {
                                            seasonAniListMap[nextSeqSeason] = cId
                                        }
                                        if (cIdMal != null && cIdMal > 0 && !seasonMalMap.containsKey(nextSeqSeason)) {
                                            seasonMalMap[nextSeqSeason] = cIdMal
                                        }
                                    } else if (cRelType in listOf("ADAPTATION", "PREQUEL") && !seasonAniListMap.containsKey(1)) {
                                        val cYear = cNode["startDate"]?.jsonObject?.get("year")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                                        if (cYear == null || (year != null && cYear <= year)) {
                                            seasonAniListMap[1] = cId
                                            if (cIdMal != null && cIdMal > 0 && !seasonMalMap.containsKey(1)) {
                                                seasonMalMap[1] = cIdMal
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Determine Target MediaType
                        val targetMediaType = when (relTypeCategory.uppercase()) {
                            "MANGA" -> if (relFormat.equals("NOVEL", ignoreCase = true)) MediaType.NOVEL else MediaType.MANGA
                            else -> if (relFormat.equals("MOVIE", ignoreCase = true)) MediaType.MOVIE else MediaType.ANIME
                        }

                        // Smart Season Deduplication (Safeguard 3):
                        // If multi-season TMDb data exists (existingSeasonsCount > 1), filter out TV relations where
                        // relType is SEQUEL, PREQUEL, or PARENT UNLESS the base franchise title differs (e.g. Naruto -> Boruto).
                        if (existingSeasonsCount > 1 && relFormat.equals("TV", ignoreCase = true)) {
                            val isStandardSeasonRel = relType in listOf("SEQUEL", "PREQUEL", "PARENT")
                            if (isStandardSeasonRel) {
                                val relTitleNorm = relTitle.lowercase().replace(Regex("[^a-z0-9]"), "")
                                val isSameFranchiseBase = relTitleNorm.startsWith(baseTitleNorm) || baseTitleNorm.startsWith(relTitleNorm)
                                if (isSameFranchiseBase) {
                                    // Skip redundant season already handled by seasons dropdown
                                    continue
                                }
                            }
                        }

                        relationList.add(
                            AnimeRelationItem(
                                id = relId,
                                title = relTitle,
                                relationType = relType,
                                format = relFormat,
                                coverUrl = cover,
                                bannerUrl = relBanner,
                                year = year,
                                mediaType = targetMediaType
                            )
                        )
                    }

                    AppLogger.d("EnrichmentRepository", "Discovered seasonAniListIds for '$title': $seasonAniListMap, seasonMalIds: $seasonMalMap")

                    // 4. Studios & Networks
                    val studioList = mutableListOf<String>()
                    val allStudioList = mutableListOf<com.omnitrack.app.data.model.AnimeStudioItem>()
                    val studioEdges = media["studios"]?.jsonObject?.get("edges")?.jsonArray.orEmpty()
                    for (edgeElem in studioEdges) {
                        val edgeObj = edgeElem.jsonObject
                        val isMain = edgeObj["isMain"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                        val node = edgeObj["node"]?.jsonObject ?: continue
                        val stId = node["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                        val isAnim = node["isAnimationStudio"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                        val studioName = node["name"].cleanString() ?: continue
                        if (isAnim && studioName.isNotBlank()) {
                            studioList.add(studioName)
                        }
                        allStudioList.add(
                            com.omnitrack.app.data.model.AnimeStudioItem(
                                id = stId,
                                name = studioName,
                                isAnimationStudio = isAnim,
                                isMain = isMain
                            )
                        )
                    }

                    AnimeEnrichedDetails(
                        anilistId = resolvedId,
                        malId = resolvedMalId,
                        englishTitle = mediaEnglishTitle,
                        romajiTitle = mediaRomajiTitle,
                        nativeTitle = mediaNativeTitle,
                        synonyms = mediaSynonyms,
                        characters = charList,
                        staff = staffList,
                        relations = relationList,
                        nextAiring = airingSchedule,
                        animationStudios = studioList,
                        allStudios = allStudioList,
                        synopsis = mediaSynopsis,
                        bannerUrl = mediaBanner,
                        coverUrl = mediaCover,
                        averageScore = mediaScore,
                        popularity = mediaPopularity,
                        favourites = mediaFavourites,
                        durationMinutes = mediaDuration,
                        totalEpisodes = mediaEpisodes,
                        totalChapters = mediaChapters,
                        totalVolumes = mediaVolumes,
                        genres = mediaGenres,
                        tags = tagList,
                        seasonAniListIds = seasonAniListMap,
                        seasonMalIds = seasonMalMap,
                        format = mediaFormat,
                        season = mediaSeason,
                        seasonYear = mediaSeasonYear,
                        source = mediaSource,
                        countryOfOrigin = mediaCountryOfOrigin,
                        startDate = mediaStartDate,
                        endDate = mediaEndDate,
                        externalLinks = externalLinkList
                    )
                }

                if (result != null) return@withContext result
            }

            null
        } catch (_: Exception) {
            null
        }
    }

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

    internal fun stripNovelEditionSuffix(title: String): String {
        return title.replace(Regex("""\s*[\(\[](Light Novel|Web Novel|Novel|LN|WN)[\)\]]\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\(Novel\)\s*""", RegexOption.IGNORE_CASE), " ")
            .trim()
    }

    private fun isStrictAniListTitleMatch(query: String, candidates: List<String?>): Boolean {
        val clean = stripNovelEditionSuffix(query).lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (clean.isBlank()) return false
        val stopWords = setOf("the", "a", "an", "of", "and", "or", "in", "to", "for", "on", "with", "by", "from")
        val qAll = clean.split(" ").filter { it.isNotBlank() }
        val qSignificant = qAll.filter { it.length >= 2 && it !in stopWords }.toSet()

        for (raw in candidates) {
            val c = raw.cleanString() ?: continue
            val normCand = stripNovelEditionSuffix(c).lowercase()
                .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (normCand.isBlank()) continue
            if (normCand == clean) return true
            if (clean.length >= 6 && (normCand.contains(clean) || clean.contains(normCand))) {
                val ratio = minOf(normCand.length, clean.length).toFloat() / maxOf(normCand.length, clean.length).toFloat()
                if (ratio >= 0.70f) return true
            }
            if (qSignificant.isNotEmpty()) {
                val cSignificant = normCand.split(" ").filter { it.length >= 2 && it !in stopWords }.toSet()
                if (cSignificant.isNotEmpty()) {
                    val overlap = qSignificant.intersect(cSignificant).size
                    val qCoverage = overlap.toFloat() / qSignificant.size.toFloat()
                    val cCoverage = overlap.toFloat() / cSignificant.size.toFloat()
                    if (qCoverage >= 0.85f && cCoverage >= 0.65f) return true
                }
            }
        }
        return false
    }

    internal fun isNovelTitleMatch(query: String, candidates: List<String?>): Boolean {
        val normQuery = stripNovelEditionSuffix(query).lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (normQuery.isBlank()) return false
        val stopWords = setOf("the", "a", "an", "of", "and", "or", "in", "to", "for", "on", "with", "by", "from")
        val qTokens = normQuery.split(" ").filter { it.length >= 2 && it !in stopWords }.toSet()

        for (raw in candidates) {
            val c = raw.cleanString() ?: continue
            val normCand = stripNovelEditionSuffix(c).lowercase()
                .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (normCand.isBlank()) continue
            if (normCand == normQuery) return true
            if (normQuery.length >= 5 && (normCand.contains(normQuery) || normQuery.contains(normCand))) {
                // Ensure lengths are reasonably aligned to avoid "Lord" matching "Lord of..."
                val ratio = minOf(normCand.length, normQuery.length).toFloat() / maxOf(normCand.length, normQuery.length).toFloat()
                if (ratio >= 0.62f) return true
            }
            if (qTokens.isNotEmpty()) {
                val cTokens = normCand.split(" ").filter { it.length >= 2 && it !in stopWords }.toSet()
                if (cTokens.isNotEmpty()) {
                    val overlap = qTokens.intersect(cTokens).size
                    val qCoverage = overlap.toFloat() / qTokens.size.toFloat()
                    val cCoverage = overlap.toFloat() / cTokens.size.toFloat()
                    if (qCoverage >= 0.78f && cCoverage >= 0.55f) return true
                }
            }
        }
        return false
    }

    internal suspend fun fetchMangaUpdatesInfo(
        title: String,
        preferNovel: Boolean = false,
        directSeriesId: String? = null
    ): MangaUpdatesSeriesInfo? = withContext(Dispatchers.IO) {
        val cleanQuery = stripNovelEditionSuffix(title)
        val directNumericId = directSeriesId?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
            raw.toLongOrNull(10) ?: raw.toLongOrNull(36)
        }?.takeIf { it > 0L }
        if (directNumericId == null && cleanQuery.isBlank()) return@withContext null
        try {
            val seriesId = directNumericId ?: run {
                val payload = buildJsonObject {
                    put("search", cleanQuery)
                    put("perpage", if (preferNovel) 8 else 5)
                }.toString()
                val req = Request.Builder()
                    .url("https://api.mangaupdates.com/v1/series/search")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .header("User-Agent", "OmniTrack/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@run null
                    val body = resp.body?.string() ?: return@run null
                    val results = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray.orEmpty()
                    val filtered = if (preferNovel) {
                        results.filter {
                            it.jsonObject["record"]?.jsonObject?.get("type").cleanString().equals("Novel", ignoreCase = true)
                        }.ifEmpty { results }
                    } else {
                        results
                    }
                    val exact = filtered.firstOrNull { node ->
                        val t = node.jsonObject["record"]?.jsonObject?.get("title").cleanString() ?: return@firstOrNull false
                        stripNovelEditionSuffix(t).equals(cleanQuery, ignoreCase = true)
                    } ?: filtered.firstOrNull { node ->
                        val t = node.jsonObject["record"]?.jsonObject?.get("title").cleanString() ?: return@firstOrNull false
                        isNovelTitleMatch(cleanQuery, listOf(t))
                    } ?: filtered.firstOrNull()
                    exact?.jsonObject?.get("record")?.jsonObject?.get("series_id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                }
            } ?: return@withContext null

            val detReq = Request.Builder()
                .url("https://api.mangaupdates.com/v1/series/$seriesId")
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            client.newCall(detReq).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string() ?: return@withContext null
                val root = json.parseToJsonElement(body).jsonObject
                val latestCh = root["latest_chapter"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val bayesianRating = root["bayesian_rating"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.takeIf { it > 0f }
                val statusText = root["status"].cleanString().orEmpty()
                val totalVols = Regex("""(\d+)\s+Volumes""", RegexOption.IGNORE_CASE)
                    .find(statusText)?.groupValues?.getOrNull(1)?.toIntOrNull()

                val mainPlusSide = Regex("""(\d+)\s+Main Story Chapters\s*\+\s*(\d+)\s+Side Stor""", RegexOption.IGNORE_CASE)
                    .find(statusText)?.let { m ->
                        (m.groupValues[1].toIntOrNull() ?: 0) + (m.groupValues[2].toIntOrNull() ?: 0)
                    }
                val explicitTotalCh = mainPlusSide
                    ?: Regex("""(\d+)\s+Chapters""", RegexOption.IGNORE_CASE).find(statusText)?.groupValues?.getOrNull(1)?.toIntOrNull()

                val seasons = mutableListOf<Triple<Int, String, IntRange>>()
                var runningStart = 1
                val sMatches = Regex("""S(\d+):\s*[^\n]*?(?:(\d+)\s+Chapters)?[^\n]*?(?:\((\d+)\s*-\s*(\d+)\))?""", RegexOption.IGNORE_CASE)
                    .findAll(statusText).toList()
                for (m in sMatches) {
                    val sNum = m.groupValues[1].toIntOrNull() ?: continue
                    val count = m.groupValues[2].toIntOrNull()
                    val rStart = m.groupValues[3].toIntOrNull()
                    val rEnd = m.groupValues[4].toIntOrNull()
                    val range = when {
                        rStart != null && rEnd != null && rEnd >= rStart -> {
                            runningStart = rEnd + 1
                            rStart..rEnd
                        }
                        count != null && count > 0 -> {
                            val end = runningStart + count - 1
                            val r = runningStart..end
                            runningStart = end + 1
                            r
                        }
                        else -> continue
                    }
                    seasons.add(Triple(sNum, "Season $sNum", range))
                }
                Regex("""Epilogue:\s*(\d+)\s+Chapters""", RegexOption.IGNORE_CASE).find(statusText)?.let { epM ->
                    val epCount = epM.groupValues[1].toIntOrNull()
                    if (epCount != null && epCount > 0 && seasons.isNotEmpty()) {
                        val nextNum = (seasons.maxOfOrNull { it.first } ?: 1) + 1
                        seasons.add(Triple(nextNum, "Epilogue", runningStart..(runningStart + epCount - 1)))
                    }
                }

                val publishers = root["publishers"]?.jsonArray?.mapNotNull { node ->
                    node.jsonObject["publisher_name"].cleanString()
                }.orEmpty().distinct()

                MangaUpdatesSeriesInfo(
                    seriesId = seriesId,
                    latestChapter = latestCh,
                    totalVolumes = totalVols,
                    seasons = seasons,
                    publishers = publishers,
                    bayesianRating = bayesianRating,
                    totalStatusChapters = explicitTotalCh
                )
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }

    internal suspend fun resolveMangaDexManga(
        title: String,
        anilistId: Long?,
        malId: Long?,
        existingMdId: String?
    ): Pair<String, kotlinx.serialization.json.JsonObject>? = NetworkPacer.withMangaDexPacing {
        try {
            if (!existingMdId.isNullOrBlank()) {
                val req = Request.Builder()
                    .url("https://api.mangadex.org/manga/$existingMdId?includes[]=cover_art")
                    .header("User-Agent", "OmniTrack/1.0")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string()
                        val dataObj = body?.let { json.parseToJsonElement(it).jsonObject["data"]?.jsonObject }
                        if (dataObj != null) return@withMangaDexPacing existingMdId to dataObj
                    }
                }
            }

            if (title.isBlank()) return@withMangaDexPacing null
            val encoded = URLEncoder.encode(title.trim(), "UTF-8")
            val req = Request.Builder()
                .url("https://api.mangadex.org/manga?title=$encoded&limit=10&includes[]=cover_art")
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withMangaDexPacing null
                val body = resp.body?.string() ?: return@withMangaDexPacing null
                val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonArray.orEmpty()
                if (data.isEmpty()) return@withMangaDexPacing null

                val alStr = anilistId?.toString()
                val malStr = malId?.toString()
                val matched = (if (alStr != null) {
                    data.firstOrNull { node ->
                        node.jsonObject["attributes"]?.jsonObject?.get("links")?.jsonObject?.get("al").cleanString() == alStr
                    }
                } else null) ?: (if (malStr != null) {
                    data.firstOrNull { node ->
                        node.jsonObject["attributes"]?.jsonObject?.get("links")?.jsonObject?.get("mal").cleanString() == malStr
                    }
                } else null) ?: data.firstOrNull { node ->
                    val tObj = node.jsonObject["attributes"]?.jsonObject?.get("title")?.jsonObject
                    val tEn = tObj?.get("en").cleanString()
                    tEn != null && tEn.equals(title.trim(), ignoreCase = true)
                } ?: data.firstOrNull()

                val obj = matched?.jsonObject ?: return@withMangaDexPacing null
                val id = obj["id"].cleanString() ?: return@withMangaDexPacing null
                id to obj
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }

    internal suspend fun fetchKitsuMangaChapters(
        title: String,
        limit: Int = 20
    ): Map<Int, Pair<Int?, String>> = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext emptyMap()
        try {
            val encoded = URLEncoder.encode(title.trim(), "UTF-8")
            val searchReq = Request.Builder()
                .url("https://kitsu.io/api/edge/manga?filter[text]=$encoded&page[limit]=3")
                .header("Accept", "application/vnd.api+json")
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            val kitsuId = client.newCall(searchReq).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyMap()
                val body = resp.body?.string() ?: return@withContext emptyMap()
                json.parseToJsonElement(body).jsonObject["data"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("id").cleanString()
            } ?: return@withContext emptyMap()

            val chapReq = Request.Builder()
                .url("https://kitsu.io/api/edge/manga/$kitsuId/chapters?page[limit]=$limit")
                .header("Accept", "application/vnd.api+json")
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            client.newCall(chapReq).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyMap()
                val body = resp.body?.string() ?: return@withContext emptyMap()
                val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonArray.orEmpty()
                val map = mutableMapOf<Int, Pair<Int?, String>>()
                val extraTitleRegex = Regex("""(?i)\b(extras?|omake|bonus|afterword|side\s*story|interlude|special|echoes)\b""")
                for (node in data) {
                    val attrs = node.jsonObject["attributes"]?.jsonObject ?: continue
                    val chNum = attrs["number"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: continue
                    if (chNum <= 0) continue
                    val volNum = attrs["volumeNumber"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val cTitle = attrs["canonicalTitle"].cleanString() ?: continue
                    if (extraTitleRegex.containsMatchIn(cTitle)) continue
                    map[chNum] = volNum to cTitle
                }
                map
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            emptyMap()
        }
    }

    fun invalidateMangaCache(
        title: String? = null,
        anilistId: Long? = null,
        malId: Long? = null,
        mangadexId: String? = null
    ) {
        val key = "${anilistId ?: malId ?: mangadexId ?: title?.lowercase()?.trim().orEmpty()}"
        if (key.isNotBlank()) mangaSeriesContentCache.remove(key)
        title?.lowercase()?.trim()?.takeIf { it.isNotBlank() }?.let { mangaSeriesContentCache.remove(it) }
    }

    internal suspend fun fetchMangaDexAggregateMaxChapter(mangaDexId: String): Int? = NetworkPacer.withMangaDexPacing {
        try {
            val req = Request.Builder()
                .url("https://api.mangadex.org/manga/$mangaDexId/aggregate")
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withMangaDexPacing null
                val body = resp.body?.string() ?: return@withMangaDexPacing null
                val volumesObj = json.parseToJsonElement(body).jsonObject["volumes"]?.jsonObject ?: return@withMangaDexPacing null
                var maxCh = 0
                volumesObj.values.forEach { volEl ->
                    val chObj = (volEl as? JsonObject)?.get("chapters") as? JsonObject ?: return@forEach
                    chObj.keys.forEach { k ->
                        val n = k.toFloatOrNull()?.toInt() ?: return@forEach
                        if (n in 1..2000 && n > maxCh) maxCh = n
                    }
                }
                maxCh.takeIf { it > 0 }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }

    internal suspend fun fetchComickMaxChapter(searchTitle: String): Int? = NetworkPacer.withGeneralPacing {
        val clean = searchTitle.trim()
        if (clean.isBlank()) return@withGeneralPacing null
        try {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val req = Request.Builder()
                .url("https://api.comick.io/v1.0/search?q=$encoded&limit=5&tachiyomi=true")
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withGeneralPacing null
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonArray
                val targetNorm = clean.lowercase().replace(Regex("[^a-z0-9\\p{L}]"), "")
                val matched = arr.firstOrNull { el ->
                    val obj = el as? JsonObject ?: return@firstOrNull false
                    val t = obj["title"].cleanString()?.lowercase()?.replace(Regex("[^a-z0-9\\p{L}]"), "").orEmpty()
                    t == targetNorm || (targetNorm.length >= 4 && (t.contains(targetNorm) || targetNorm.contains(t)))
                }?.jsonObject ?: arr.firstOrNull()?.jsonObject
                matched?.get("last_chapter")?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.toInt()?.takeIf { it > 0 }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }

    fun clearMangaSeriesCacheFor(item: com.omnitrack.app.data.db.entity.MediaItemEntity) {
        val keys = listOfNotNull(
            item.anilistId?.toString(),
            item.malId?.toString(),
            item.mangadexId?.takeIf { it.isNotBlank() },
            item.mangaUpdatesId?.takeIf { it.isNotBlank() },
            item.title.trim().lowercase().takeIf { it.isNotBlank() }
        )
        for (k in keys) {
            mangaSeriesContentCache.remove(k)
        }
    }


    internal val characterDetailCache = java.util.concurrent.ConcurrentHashMap<Long, AnimeCharacterDetail>()
    internal val voiceActorDetailCache = java.util.concurrent.ConcurrentHashMap<Long, AnimeVoiceActorDetail>()
    internal val aniZipMissTimestamps = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    internal val aniZipEpisodesMemoryCache = java.util.concurrent.ConcurrentHashMap<Long, List<com.omnitrack.app.data.model.MediaEpisode>>()

    suspend fun fetchMangaVolumesAndChapters(
        title: String,
        anilistId: Long? = null,
        malId: Long? = null,
        mangadexId: String? = null,
        knownTotalChapters: Int? = null,
        knownTotalVolumes: Int? = null,
        fallbackCoverUrl: String? = null,
        englishTitle: String? = null,
        romajiTitle: String? = null,
        nativeTitle: String? = null,
        currentProgressFloor: Int = 0,
        mangaUpdatesId: String? = null,
        aliases: List<String> = emptyList()
    ): MangaSeriesContent = fetchMangaVolumesAndChaptersImpl(
        title = title,
        anilistId = anilistId,
        malId = malId,
        mangadexId = mangadexId,
        knownTotalChapters = knownTotalChapters,
        knownTotalVolumes = knownTotalVolumes,
        fallbackCoverUrl = fallbackCoverUrl,
        englishTitle = englishTitle,
        romajiTitle = romajiTitle,
        nativeTitle = nativeTitle,
        currentProgressFloor = currentProgressFloor,
        mangaUpdatesId = mangaUpdatesId,
        aliases = aliases
    )

    suspend fun resolveWikidataNativeTitles(title: String): WikidataNativeTitles? =
        resolveWikidataNativeTitlesImpl(title)

    suspend fun fetchRanobeDbSeriesDetails(
        title: String,
        nativeTitle: String? = null
    ): RanobeDbSeriesDetails? = fetchRanobeDbSeriesDetailsImpl(title, nativeTitle)

    fun getCachedRanobeBookDetail(bookId: Long): RanobeDbBookDetail? = ranobeDbBookCache[bookId]

    suspend fun fetchRanobeDbBookDetails(bookId: Long): RanobeDbBookDetail? =
        fetchRanobeDbBookDetailsImpl(bookId)

    suspend fun fetchKitsuNovelDetails(title: String): KitsuNovelDetails? =
        fetchKitsuNovelDetailsImpl(title)

    suspend fun fetchAniListAdaptationBridge(
        title: String,
        nativeTitle: String? = null
    ): AnimeEnrichedDetails? = fetchAniListAdaptationBridgeImpl(title, nativeTitle)

    fun clearNovelSeriesCacheFor(item: MediaItemEntity) {
        val cleanTitle = stripNovelEditionSuffix(item.title).lowercase()
        val prefix = "novel:${item.anilistId ?: item.malId ?: item.bangumiId ?: "${item.platform ?: "AUTO"}:$cleanTitle"}"
        novelSeriesContentCache.keys.removeAll { it.startsWith(prefix) || (cleanTitle.isNotBlank() && it.contains(cleanTitle)) }
    }

    suspend fun fetchNovelVolumesAndChapters(
        item: MediaItemEntity,
        knownTotalChapters: Int? = null,
        knownTotalVolumes: Int? = null
    ): NovelSeriesContent = fetchNovelVolumesAndChaptersImpl(item, knownTotalChapters, knownTotalVolumes)

    suspend fun fetchKitsuNovelReactions(kitsuId: String): List<NovelReviewItem> =
        fetchKitsuNovelReactionsImpl(kitsuId)

    suspend fun fetchJikanMangaReviews(malId: Long): List<NovelReviewItem> =
        fetchJikanMangaReviewsImpl(malId)

    suspend fun fetchAnimeCharacterDetail(characterId: Long): AnimeCharacterDetail? =
        fetchAnimeCharacterDetailImpl(characterId)

    suspend fun fetchVoiceActorDetails(staffId: Long): AnimeVoiceActorDetail? =
        fetchVoiceActorDetailsImpl(staffId)

    suspend fun fetchAniListUserProfile(
        username: String? = null,
        userId: Int? = null,
        userAuthToken: String? = null
    ): UserProfileData? = fetchAniListUserProfileImpl(username, userId, userAuthToken)

    suspend fun fetchUserMediaList(userId: Int, isAnime: Boolean): List<UserMediaListItem> =
        fetchUserMediaListImpl(userId, isAnime)

    suspend fun toggleFollowUser(userId: Int, userAuthToken: String): Boolean =
        toggleFollowUserImpl(userId, userAuthToken)

    suspend fun sendDirectMessage(recipientId: Int, message: String, userAuthToken: String): Boolean =
        sendDirectMessageImpl(recipientId, message, userAuthToken)

    suspend fun fetchAniListSeasonId(
        baseTitle: String,
        seasonNumber: Int,
        rootAniListId: Long? = null
    ): Long? = fetchAniListSeasonIdImpl(baseTitle, seasonNumber, rootAniListId)

    suspend fun fetchAniZipClearlogo(anilistId: Long, tmdbKey: String? = null): String? =
        fetchAniZipClearlogoImpl(anilistId, tmdbKey)

    suspend fun searchAniListForAnime(title: String, nativeTitle: String? = null): Long? =
        searchAniListForAnimeImpl(title, nativeTitle)

    suspend fun fetchAniZipMapping(anilistId: Long): AniZipMappingInfo? =
        fetchAniZipMappingImpl(anilistId)

    suspend fun fetchAniZipTmdbId(anilistId: Long): Long? =
        fetchAniZipTmdbIdImpl(anilistId)

    suspend fun fetchAniZipTvdbId(anilistId: Long): Long? =
        fetchAniZipTvdbIdImpl(anilistId)

    suspend fun fetchAniZipImdbId(anilistId: Long): String? =
        fetchAniZipImdbIdImpl(anilistId)

    suspend fun fetchAniZipEpisodes(anilistId: Long): List<com.omnitrack.app.data.model.MediaEpisode> =
        fetchAniZipEpisodesImpl(anilistId)

    suspend fun fetchEpisodeFillers(
        malId: Long,
        showTitle: String? = null
    ): Map<Int, com.omnitrack.app.data.model.EpisodeFillerInfo> =
        fetchEpisodeFillersImpl(malId, showTitle)

    suspend fun fetchHeroMultiRatings(
        mediaType: MediaType,
        title: String,
        nativeTitle: String? = null,
        anilistId: Long? = null,
        malId: Long? = null,
        tmdbId: Long? = null,
        imdbId: String? = null,
        bangumiId: Long? = null,
        steamAppId: Long? = null,
        igdbId: Long? = null,
        vndbId: String? = null,
        hardcoverId: String? = null,
        openLibraryId: String? = null,
        bookAuthor: String? = null,
        tmdbApiKey: String = PreferenceManager.cachedTmdbApiKey,
        mdblistApiKey: String = PreferenceManager.cachedMdblistApiKey,
        omdbApiKey: String = PreferenceManager.cachedOmdbApiKey
    ): CachedMultiRatings = fetchHeroMultiRatingsImpl(
        mediaType = mediaType,
        title = title,
        nativeTitle = nativeTitle,
        anilistId = anilistId,
        malId = malId,
        tmdbId = tmdbId,
        imdbId = imdbId,
        bangumiId = bangumiId,
        steamAppId = steamAppId,
        igdbId = igdbId,
        vndbId = vndbId,
        hardcoverId = hardcoverId,
        openLibraryId = openLibraryId,
        bookAuthor = bookAuthor,
        tmdbApiKey = tmdbApiKey,
        mdblistApiKey = mdblistApiKey,
        omdbApiKey = omdbApiKey
    )
}
