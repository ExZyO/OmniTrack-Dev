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

internal suspend fun EnrichmentRepository.fetchMdbListRatings(
    imdbId: String?,
    tmdbId: Long?,
    isMovie: Boolean,
    title: String,
    apiKey: String,
    nativeTitle: String? = null
): EnrichmentRepository.MdbRatings? = NetworkPacer.withGeneralPacing {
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

internal fun EnrichmentRepository.parseMdbListUrl(url: String, bearerToken: String? = null): EnrichmentRepository.MdbRatings? {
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
        EnrichmentRepository.MdbRatings(
            imdbScore = imdb,
            rtScore = rt,
            metacriticScore = meta,
            traktScore = trakt,
            audienceScore = audience,
            tmdbScore = tmdb
        )
    }
}

internal suspend fun EnrichmentRepository.fetchSteamAppDetails(appId: Long): EnrichmentRepository.SteamDetails? = NetworkPacer.withSteamPacing {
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

            EnrichmentRepository.SteamDetails(metacriticScore = metaScore)
        }
    } catch (_: Exception) {
        null
    }
}

internal suspend fun EnrichmentRepository.fetchBangumiScore(bangumiId: Long): Float? = NetworkPacer.withBangumiPacing {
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

internal suspend fun EnrichmentRepository.fetchCinemetaImdbById(imdbId: String, isMovie: Boolean): Float? {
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

internal suspend fun EnrichmentRepository.fetchJikanScore(malId: Long, isManga: Boolean = false): Float? {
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

internal suspend fun EnrichmentRepository.fetchTmdbVote(tmdbId: Long, isMovie: Boolean, tmdbKey: String): Float? {
    if (tmdbKey.isBlank()) return null
    val type = if (isMovie) "movie" else "tv"
    return EnrichmentRepository.tmdbFloatCoalescer.getOrPut("tmdb_vote_${type}_$tmdbId") {
        try {
            val apiKey = tmdbKey
            val url = "https://api.themoviedb.org/3/$type/$tmdbId?api_key=$apiKey"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@getOrPut null
                val body = response.body?.string() ?: return@getOrPut null
                val root = json.parseToJsonElement(body).jsonObject
                root["vote_average"]?.jsonPrimitive?.content?.toFloatOrNull()
            }
        } catch (_: Exception) {
            null
        }
    }
}

internal suspend fun EnrichmentRepository.fetchTmdbCollectionImpl(collectionId: Long, tmdbKey: String): EnrichmentRepository.TmdbCollectionData? = withContext(Dispatchers.IO) {
    if (tmdbKey.isBlank()) return@withContext null
    EnrichmentRepository.tmdbCollectionCoalescer.getOrPut("tmdb_collection_$collectionId") {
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
                EnrichmentRepository.TmdbCollectionData(name = name, parts = parts)
            }
        } catch (_: Exception) {
            null
        }
    }
    }
}

internal suspend fun EnrichmentRepository.fetchTmdbDetails(tmdbId: Long, isMovie: Boolean, tmdbKey: String): EnrichmentRepository.ExtraDetails? {
    if (tmdbKey.isBlank()) return null
    val type = if (isMovie) "movie" else "tv"
    return EnrichmentRepository.tmdbDetailsCoalescer.getOrPut("tmdb_details_${type}_$tmdbId") {
    try {
        val apiKey = tmdbKey
        val append = if (isMovie) "videos,release_dates" else "videos,content_ratings"
        val url = "https://api.themoviedb.org/3/$type/$tmdbId?api_key=$apiKey&append_to_response=$append&include_video_language=en,ja,null"
        val req = Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body?.string() ?: return@use null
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

            EnrichmentRepository.ExtraDetails(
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
}

internal suspend fun EnrichmentRepository.fetchCinemetaVideosImpl(imdbId: String): List<com.omnitrack.app.data.model.MediaEpisode> = withContext(Dispatchers.IO) {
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

internal suspend fun EnrichmentRepository.fetchSkyHookShow(tvdbId: Long): EnrichmentRepository.SkyHookShowData? = withContext(Dispatchers.IO) {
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
                val data = EnrichmentRepository.SkyHookShowData(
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

internal suspend fun EnrichmentRepository.fetchTmdbRawSeasonMeta(tmdbId: Long, apiKey: String): List<EnrichmentRepository.TmdbRawSeasonMeta> {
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
                        EnrichmentRepository.TmdbRawSeasonMeta(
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

internal suspend fun EnrichmentRepository.fetchTmdbRawSeasonEpisodes(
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

internal fun EnrichmentRepository.findMatchedSubSeason(rawSeasons: List<EnrichmentRepository.TmdbRawSeasonMeta>, showTitle: String?): EnrichmentRepository.TmdbRawSeasonMeta? {
    if (showTitle.isNullOrBlank()) return null
    return rawSeasons.firstOrNull { s ->
        s.seasonNumber >= 2 &&
            s.rawName.length >= 5 &&
            !s.rawName.startsWith("Season", ignoreCase = true) &&
            showTitle.contains(s.rawName, ignoreCase = true)
    }
}

internal fun EnrichmentRepository.splitEpisodesIntoCours(rawEps: List<com.omnitrack.app.data.model.MediaEpisode>): List<List<com.omnitrack.app.data.model.MediaEpisode>> {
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
