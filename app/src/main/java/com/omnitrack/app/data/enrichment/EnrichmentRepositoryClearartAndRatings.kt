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

// Split from EnrichmentRepository.kt (pure move, no behaviour change). See review packet.

internal suspend fun EnrichmentRepository.resolveClearartFastImpl(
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
        EnrichmentRepository.putCachedClearart(item, existingClearart)
        return@withContext existingClearart
    }
    val cached = EnrichmentRepository.getCachedClearart(item)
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
        EnrichmentRepository.putCachedClearart(item, clearart)
    }
    clearart
}

internal suspend fun EnrichmentRepository.enrichImpl(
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
            EnrichmentRepository.putCachedClearart(item, clearart)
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

internal suspend fun EnrichmentRepository.fetchFanartClearart(tmdbId: Long, isMovie: Boolean, apiKey: String): String? =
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

internal suspend fun EnrichmentRepository.fetchMetahubClearart(imdbId: String): String? =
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

internal suspend fun EnrichmentRepository.fetchTmdbImages(tmdbId: Long, isMovie: Boolean, apiKey: String): Pair<String?, String?> {
    if (apiKey.isBlank()) return null to null
    val typeStr = if (isMovie) "movie" else "tv"
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val coalesceKey = "tmdb_images_${typeStr}_${tmdbId}_${pref.name}"
    return EnrichmentRepository.tmdbImagesCoalescer.getOrPut(coalesceKey) {
    NetworkPacer.withTmdbPacing {
        try {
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
}

internal suspend fun EnrichmentRepository.fetchTmdbClearart(tmdbId: Long, isMovie: Boolean, apiKey: String): String? =
    fetchTmdbImages(tmdbId, isMovie, apiKey).first

internal suspend fun EnrichmentRepository.fetchTmdbImdbIdImpl(tmdbId: Long, isMovie: Boolean, apiKey: String): String? {
    if (apiKey.isBlank()) return null
    val typeStr = if (isMovie) "movie" else "tv"
    return EnrichmentRepository.tmdbStringCoalescer.getOrPut("tmdb_ext_${typeStr}_$tmdbId") {
    NetworkPacer.withTmdbPacing {
        try {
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
}

internal suspend fun EnrichmentRepository.searchTmdbForAnimeImpl(title: String, apiKey: String, nativeTitle: String? = null): Pair<Long, Boolean>? {
    if (apiKey.isBlank()) return null
    val coalesceKey = "tmdb_anime_search_${title.trim().lowercase()}_${nativeTitle?.trim()?.lowercase().orEmpty()}"
    return EnrichmentRepository.tmdbAnimeSearchCoalescer.getOrPut(coalesceKey) {
    NetworkPacer.withTmdbPacing {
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
                // 1. Search TV & Movie — prefer animated (genre 16) matches so anime movies never bind to unrelated live-action TV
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

                // 2. Search Movie (for anime movies) — prefer animated movie matches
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
}

internal suspend fun EnrichmentRepository.fetchOmdbRatings(
    imdbId: String,
    apiKey: String
): EnrichmentRepository.MdbRatings? = EnrichmentRepository.omdbRatingsCoalescer.getOrPut(
    "omdb_ratings_${imdbId.trim().lowercase()}"
) {
    NetworkPacer.withGeneralPacing {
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
            else EnrichmentRepository.MdbRatings(imdbScore = imdb, rtScore = rt, metacriticScore = meta)
        }
    } catch (_: Exception) {
        null
    }
}
}
