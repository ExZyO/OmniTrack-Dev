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

internal suspend fun EnrichmentRepository.fetchAniListSubSeriesCours(subSeriesTitle: String): List<Pair<Long, String?>> = withContext(Dispatchers.IO) {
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

internal fun EnrichmentRepository.isAirDateWithinDays(dateA: String?, dateB: String?, maxDays: Long): Boolean {
    if (dateA.isNullOrBlank() || dateB.isNullOrBlank()) return false
    val parsedA = runCatching { java.time.LocalDate.parse(dateA.trim().take(10)) }.getOrNull() ?: return false
    val parsedB = runCatching { java.time.LocalDate.parse(dateB.trim().take(10)) }.getOrNull() ?: return false
    return kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(parsedA, parsedB)) <= maxDays
}

internal suspend fun EnrichmentRepository.resolveTvdbId(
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

internal suspend fun EnrichmentRepository.fetchBestTmdbAnimeEpisodeGroup(
    tmdbId: Long,
    apiKey: String
): List<EnrichmentRepository.TmdbEpisodeGroupSeason> {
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
                    val out = mutableListOf<EnrichmentRepository.TmdbEpisodeGroupSeason>()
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
                                EnrichmentRepository.TmdbEpisodeGroupSeason(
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

internal suspend fun EnrichmentRepository.fetchOmdbSeasonRatings(
    imdbId: String,
    seasonNumber: Int,
    apiKey: String
): List<EnrichmentRepository.ExternalEpisodeRating> {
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
                        EnrichmentRepository.ExternalEpisodeRating(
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

internal suspend fun EnrichmentRepository.resolveImdbIdByTitleViaOmdb(title: String, apiKey: String): String? = NetworkPacer.withGeneralPacing {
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

internal suspend fun EnrichmentRepository.fetchTraktSeasonRatings(
    imdbId: String,
    seasonNumber: Int
): List<EnrichmentRepository.ExternalEpisodeRating> {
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
                        EnrichmentRepository.ExternalEpisodeRating(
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

internal suspend fun EnrichmentRepository.fetchSeriesGraphSeasonRatings(
    tmdbId: Long
): List<EnrichmentRepository.ExternalEpisodeRating> {
    if (tmdbId <= 0L) return emptyList()
    EnrichmentRepository.seriesGraphSeasonCache[tmdbId]?.let { return it }
    return NetworkPacer.coalesce("sg_ep_$tmdbId") {
        EnrichmentRepository.seriesGraphSeasonCache[tmdbId]?.let { return@coalesce it }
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
                            EnrichmentRepository.ExternalEpisodeRating(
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
            EnrichmentRepository.seriesGraphSeasonCache[tmdbId] = result
        }
        result
    }
}

internal suspend fun EnrichmentRepository.enrichEpisodesWithAccurateRatingsImpl(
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
        pool: List<EnrichmentRepository.ExternalEpisodeRating>,
        allowExactNumberMatch: Boolean
    ): EnrichmentRepository.ExternalEpisodeRating? {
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
    val omdbPool: List<EnrichmentRepository.ExternalEpisodeRating> = if (!needOmdbFallback) {
        emptyList()
    } else when {
        omdbDirect.isNotEmpty() && (omdbHasContentMatch || omdbDirect.size >= episodes.size - 1) -> omdbDirect
        else -> {
            val collected = mutableListOf<EnrichmentRepository.ExternalEpisodeRating>()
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
