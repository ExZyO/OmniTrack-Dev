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

import com.omnitrack.app.data.enrichment.EnrichmentRepository.*
internal suspend fun EnrichmentRepository.fetchAniListSeasonIdImpl(
    baseTitle: String,
    seasonNumber: Int,
    rootAniListId: Long? = null
): Long? = withContext(Dispatchers.IO) {
    if (seasonNumber == 1 && rootAniListId != null && rootAniListId > 0) {
        return@withContext rootAniListId
    }
    if (baseTitle.isBlank()) return@withContext null

    try {
        val searchQuery = "$baseTitle Season $seasonNumber"
        val query = """
            query (${'$'}search: String) {
              Page(page: 1, perPage: 6) {
                media(search: ${'$'}search, type: ANIME) {
                  id
                  format
                  title {
                    romaji
                    english
                  }
                }
              }
            }
        """.trimIndent()
        val jsonPayload = buildJsonObject {
            put("query", query)
            put("variables", buildJsonObject {
                put("search", searchQuery)
            })
        }.toString()

        val req = Request.Builder()
            .url("https://graphql.anilist.co")
            .post(jsonPayload.toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "OmniTrack/1.0")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val body = resp.body?.string() ?: return@use null
            val root = json.parseToJsonElement(body).jsonObject
            val mediaArray = root["data"]?.jsonObject?.get("Page")?.jsonObject?.get("media")?.jsonArray.orEmpty()
            for (elem in mediaArray) {
                val obj = elem.jsonObject
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                val eng = obj["title"]?.jsonObject?.get("english").cleanString() ?: ""
                val rom = obj["title"]?.jsonObject?.get("romaji").cleanString() ?: ""
                val combined = "$eng $rom"
                val hasSeasonNum = combined.contains("Season $seasonNumber", ignoreCase = true) ||
                    combined.contains("${seasonNumber}nd Season", ignoreCase = true) ||
                    combined.contains("${seasonNumber}rd Season", ignoreCase = true) ||
                    combined.contains("${seasonNumber}th Season", ignoreCase = true) ||
                    combined.contains("${seasonNumber}st Season", ignoreCase = true)
                if (hasSeasonNum) {
                    return@use id
                }
            }
            // Fallback: first TV result that isn't rootAniListId
            val firstTv = mediaArray.firstOrNull {
                val f = it.jsonObject["format"].cleanString() ?: ""
                f.equals("TV", ignoreCase = true)
            }
            val firstId = firstTv?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
            if (firstId != null && firstId != rootAniListId) {
                return@use firstId
            }
            null
        }
    } catch (_: Exception) {
        null
    }
}


private suspend fun EnrichmentRepository.fetchAniZipRoot(anilistId: Long): JsonObject? = withContext(Dispatchers.IO) {
    EnrichmentRepository.aniZipRootCache[anilistId]?.let { return@withContext it }
    val missAt = EnrichmentRepository.aniZipMissTimestamps[anilistId]
    if (missAt != null && (System.currentTimeMillis() - missAt) < 10 * 60_000L) {
        return@withContext null
    }
    NetworkPacer.coalesce("anizip_root_$anilistId") {
        EnrichmentRepository.aniZipRootCache[anilistId]?.let { return@coalesce it }
        val innerMissAt = EnrichmentRepository.aniZipMissTimestamps[anilistId]
        if (innerMissAt != null && (System.currentTimeMillis() - innerMissAt) < 10 * 60_000L) {
            return@coalesce null
        }
        NetworkPacer.withAniZipPacing {
            try {
                val url = "https://api.ani.zip/mappings?anilist_id=$anilistId"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "OmniTrack/1.0 (Android; Linux; S24 Ultra)")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        EnrichmentRepository.aniZipMissTimestamps[anilistId] = System.currentTimeMillis()
                        return@withAniZipPacing null
                    }
                    val body = resp.body?.string() ?: run {
                        EnrichmentRepository.aniZipMissTimestamps[anilistId] = System.currentTimeMillis()
                        return@withAniZipPacing null
                    }
                    val root = json.parseToJsonElement(body).jsonObject
                    EnrichmentRepository.aniZipRootCache[anilistId] = root
                    EnrichmentRepository.aniZipMissTimestamps.remove(anilistId)
                    root
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                EnrichmentRepository.aniZipMissTimestamps[anilistId] = System.currentTimeMillis()
                null
            }
        }
    }
}

internal suspend fun EnrichmentRepository.fetchAniZipClearlogoImpl(anilistId: Long, tmdbKey: String? = null): String? = withContext(Dispatchers.IO) {
    val cached = EnrichmentRepository.aniZipLogoMemoryCache[anilistId]
    if (!cached.isNullOrBlank()) return@withContext cached

    try {
        val root = fetchAniZipRoot(anilistId) ?: return@withContext null

        // 1. Language-matched TMDb clearart check first (prevents Chinese TVDB logos)
        val effectiveKey = tmdbKey?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim()
        val tmdbId = root["mappings"]?.jsonObject?.get("themoviedb_id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
        if (tmdbId != null && tmdbId > 0 && effectiveKey.isNotBlank()) {
            val tmdbLogo = fetchTmdbClearart(tmdbId, isMovie = false, apiKey = effectiveKey)
            if (!tmdbLogo.isNullOrBlank()) {
                EnrichmentRepository.aniZipLogoMemoryCache[anilistId] = tmdbLogo
                return@withContext tmdbLogo
            }
        }

        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val images = root["images"]?.jsonArray.orEmpty()
        val clearlogo = images.firstOrNull { elem ->
            val type = elem.jsonObject["coverType"].cleanString() ?: ""
            type.equals("Clearlogo", ignoreCase = true)
        } ?: images.firstOrNull { elem ->
            val type = elem.jsonObject["coverType"].cleanString() ?: ""
            type.equals("Clearart", ignoreCase = true)
        }
        val logoUrl = clearlogo?.jsonObject?.get("url").cleanString()
        if (!logoUrl.isNullOrBlank()) {
            if (pref != com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE && logoUrl.contains("thetvdb.com")) {
                // In AniZip, TVDB logos are untagged and often Chinese (e.g. Apothecary Diaries).
                // When English or Romaji is preferred, skip Chinese TVDB logo so clean typography is displayed.
                return@withContext null
            }
            EnrichmentRepository.aniZipLogoMemoryCache[anilistId] = logoUrl
            logoUrl
        } else null
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        AppLogger.d("EnrichmentRepository", "AniZip clearlogo lookup failed for $anilistId: ${e.message}")
        null
    }
}

internal suspend fun EnrichmentRepository.searchAniListForAnimeImpl(title: String, nativeTitle: String? = null): Long? = withContext(Dispatchers.IO) {
    if (title.isBlank()) return@withContext null
    NetworkPacer.withAniListPacing {
        try {
            val candidates = listOfNotNull(title, nativeTitle).filter { it.isNotBlank() }
            for (queryStr in candidates) {
                val gql = """
                    query (${'$'}search: String) {
                        Page(page: 1, perPage: 5) {
                            media(search: ${'$'}search, type: ANIME) {
                                id
                            }
                        }
                    }
                """.trimIndent()
                val payload = buildJsonObject {
                    put("query", gql)
                    putJsonObject("variables") {
                        put("search", queryStr)
                    }
                }
                val req = Request.Builder()
                    .url("https://graphql.anilist.co")
                    .header("User-Agent", "OmniTrack/1.0 (Android; Linux; S24 Ultra)")
                    .header("Accept", "application/json")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string() ?: return@use
                        val root = json.parseToJsonElement(body).jsonObject
                        val mediaList = root["data"]?.jsonObject?.get("Page")?.jsonObject?.get("media")?.jsonArray
                        val firstId = mediaList?.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                        if (firstId != null && firstId > 0) return@withAniListPacing firstId
                    }
                }
            }
            null
        } catch (e: Exception) {
            AppLogger.d("EnrichmentRepository", "searchAniListForAnime failed for $title: ${e.message}")
            null
        }
    }
}

data class AniZipMappingInfo(
    val tmdbId: Long?,
    val isMovie: Boolean,
    val imdbId: String?,
    val tvdbId: Long?,
    val type: String?,
    val episodeCount: Int
)

internal suspend fun EnrichmentRepository.fetchAniZipMappingImpl(anilistId: Long): AniZipMappingInfo? = withContext(Dispatchers.IO) {
    try {
        val root = fetchAniZipRoot(anilistId) ?: return@withContext null
        val mappings = root["mappings"]?.jsonObject ?: return@withContext null
        val type = mappings["type"].cleanString()
        val episodeCount = mappings["episodeCount"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            ?: (root["episodeCount"]?.jsonPrimitive?.contentOrNull?.toIntOrNull())
            ?: (root["episodes"]?.jsonObject?.size ?: 0)
        AniZipMappingInfo(
            tmdbId = mappings["themoviedb_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
            isMovie = type.equals("MOVIE", ignoreCase = true),
            imdbId = mappings["imdb_id"].cleanString(),
            tvdbId = mappings["thetvdb_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                ?: mappings["tvdb_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
            type = type,
            episodeCount = episodeCount
        )
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }
}

internal suspend fun EnrichmentRepository.fetchAniZipTmdbIdImpl(anilistId: Long): Long? = withContext(Dispatchers.IO) {
    try {
        val root = fetchAniZipRoot(anilistId) ?: return@withContext null
        root["mappings"]?.jsonObject?.get("themoviedb_id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }
}

internal suspend fun EnrichmentRepository.fetchAniZipTvdbIdImpl(anilistId: Long): Long? = withContext(Dispatchers.IO) {
    try {
        val root = fetchAniZipRoot(anilistId) ?: return@withContext null
        val mappings = root["mappings"]?.jsonObject ?: return@withContext null
        mappings["thetvdb_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
            ?: mappings["tvdb_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }
}

internal suspend fun EnrichmentRepository.fetchAniZipImdbIdImpl(anilistId: Long): String? = withContext(Dispatchers.IO) {
    try {
        val root = fetchAniZipRoot(anilistId) ?: return@withContext null
        root["mappings"]?.jsonObject?.get("imdb_id").cleanString()
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }
}


internal suspend fun EnrichmentRepository.fetchAniZipEpisodesImpl(anilistId: Long): List<com.omnitrack.app.data.model.MediaEpisode> = withContext(Dispatchers.IO) {
    val cached = aniZipEpisodesMemoryCache[anilistId]
    if (!cached.isNullOrEmpty()) return@withContext cached

    try {
        val root = fetchAniZipRoot(anilistId) ?: return@withContext emptyList()
        val episodesObj = root["episodes"]?.jsonObject ?: return@withContext emptyList()

        val epsList = mutableListOf<com.omnitrack.app.data.model.MediaEpisode>()
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage

        episodesObj.entries.forEach { (key, elem) ->
            val o = elem.jsonObject
            val epNum = o["episodeNumber"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                ?: key.replace(Regex("[^0-9]"), "").toIntOrNull()
                ?: return@forEach
            val sNum = o["seasonNumber"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                ?: if (key.startsWith("S", ignoreCase = true)) 0 else 1
            val titlesObj = o["title"]?.jsonObject
            val titleEn = titlesObj?.get("en").cleanString()
            val titleJa = titlesObj?.get("ja").cleanString()
            val titleRom = titlesObj?.get("x-jat").cleanString()
            val resolvedTitle = when (pref) {
                com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE -> titleJa ?: titleRom ?: titleEn
                com.omnitrack.app.data.preferences.PreferredTitleLanguage.ROMAJI -> titleRom ?: titleEn ?: titleJa
                else -> titleEn ?: titleRom ?: titleJa
            } ?: "Episode $epNum"

            val overview = o["overview"].cleanString() ?: o["summary"].cleanString()
            val image = o["image"].cleanString()
            val airDate = (o["airDate"].cleanString() ?: o["airdate"].cleanString())?.take(10)
            val runtime = o["runtime"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                ?: o["length"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            val rating = o["rating"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.takeIf { it > 0f }

            epsList.add(
                com.omnitrack.app.data.model.MediaEpisode(
                    id = sNum * 1000L + epNum,
                    episodeNumber = epNum,
                    seasonNumber = sNum,
                    title = resolvedTitle,
                    overview = overview,
                    stillUrl = image,
                    airDate = airDate,
                    runtimeMinutes = runtime,
                    voteAverage = rating,
                    ratingSource = if (rating != null) "AniDB" else null
                )
            )
        }

        val sorted = epsList.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
        if (sorted.isNotEmpty()) {
            aniZipEpisodesMemoryCache[anilistId] = sorted
        }
        sorted
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        AppLogger.d("EnrichmentRepository", "AniZip episodes lookup failed for $anilistId: ${e.message}")
        emptyList()
    }
}

internal suspend fun EnrichmentRepository.fetchEpisodeFillersImpl(
    malId: Long,
    showTitle: String? = null
): Map<Int, com.omnitrack.app.data.model.EpisodeFillerInfo> = withContext(Dispatchers.IO) {
    val cached = EnrichmentRepository.episodeFillerMemoryCache[malId]
    if (!cached.isNullOrEmpty()) return@withContext cached

    NetworkPacer.coalesce("fillers_$malId") {
        EnrichmentRepository.episodeFillerMemoryCache[malId]?.takeIf { it.isNotEmpty() }?.let { return@coalesce it }

        val fillerMap = mutableMapOf<Int, com.omnitrack.app.data.model.EpisodeFillerInfo>()
        val mirrorHost = "https://jikanfortheweebs.midnightignite.me/v4"
        val officialHost = "https://api.jikan.moe/v4"
        var activeHost = mirrorHost

        var page1 = queryJikanEpisodesPage(activeHost, malId, 1)
        if (page1 == null && System.currentTimeMillis() >= EnrichmentRepository.jikanCircuitBreakerUntil) {
            activeHost = officialHost
            page1 = queryJikanEpisodesPage(activeHost, malId, 1)
        }

        if (page1 != null) {
            fillerMap.putAll(page1.episodes)
            if (page1.hasNext) {
                val remainingPages = coroutineScope {
                    (2..6).map { p ->
                        async { queryJikanEpisodesPage(activeHost, malId, p) }
                    }.awaitAll()
                }
                for (res in remainingPages) {
                    if (res != null) {
                        fillerMap.putAll(res.episodes)
                    }
                }
            }
        }

        if (fillerMap.isEmpty() && !showTitle.isNullOrBlank()) {
            val aflMap = fetchAnimeFillerListFillers(showTitle)
            if (aflMap.isNotEmpty()) {
                fillerMap.putAll(aflMap)
            }
        }

        if (fillerMap.isNotEmpty()) {
            EnrichmentRepository.episodeFillerMemoryCache[malId] = fillerMap
        }
        fillerMap
    }
}

private suspend fun EnrichmentRepository.fetchAnimeFillerListFillers(showTitle: String): Map<Int, com.omnitrack.app.data.model.EpisodeFillerInfo> =
    withContext(Dispatchers.IO) {
        try {
            val baseTitle = showTitle
                .replace(Regex("(?i)\\s*[:\\-]\\s*(season|part|cour).*"), "")
                .trim()
            val rawSlug = baseTitle.lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
            if (rawSlug.isBlank()) return@withContext emptyMap()

            val candidates = listOfNotNull(
                rawSlug,
                rawSlug.removePrefix("the-").takeIf { it != rawSlug }
            ).distinct()

            for (slug in candidates) {
                val url = "https://www.animefillerlist.com/shows/$slug"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
                    .build()
                val html = jikanClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.string()
                } ?: continue

                val fillerSectionMatch = Regex(
                    """class="filler"[^>]*>.*?<span class="Episodes">(.*?)</span>""",
                    setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
                ).find(html) ?: continue

                val episodesText = fillerSectionMatch.groupValues[1]
                    .replace(Regex("<[^>]+>"), "")
                    .trim()
                if (episodesText.isBlank()) continue

                val map = mutableMapOf<Int, com.omnitrack.app.data.model.EpisodeFillerInfo>()
                episodesText.split(",").forEach { token ->
                    val cleaned = token.trim()
                    if (cleaned.contains("-")) {
                        val bounds = cleaned.split("-")
                        val start = bounds.getOrNull(0)?.trim()?.toIntOrNull()
                        val end = bounds.getOrNull(1)?.trim()?.toIntOrNull()
                        if (start != null && end != null && start <= end && end - start <= 500) {
                            for (ep in start..end) {
                                map[ep] = com.omnitrack.app.data.model.EpisodeFillerInfo(
                                    episodeNumber = ep,
                                    isFiller = true,
                                    isRecap = false
                                )
                            }
                        }
                    } else {
                        cleaned.toIntOrNull()?.let { ep ->
                            map[ep] = com.omnitrack.app.data.model.EpisodeFillerInfo(
                                episodeNumber = ep,
                                isFiller = true,
                                isRecap = false
                            )
                        }
                    }
                }
                if (map.isNotEmpty()) return@withContext map
            }
            emptyMap()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            emptyMap()
        }
    }

private data class JikanPageResult(
    val episodes: Map<Int, com.omnitrack.app.data.model.EpisodeFillerInfo>,
    val hasNext: Boolean
)

private suspend fun EnrichmentRepository.queryJikanEpisodesPage(host: String, malId: Long, page: Int): JikanPageResult? =
    NetworkPacer.withJikanPacing {
        try {
            val url = "$host/anime/$malId/episodes?page=$page"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "OmniTrack/1.0 (Android; Linux; S24 Ultra)")
                .build()
            jikanClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    if (host.contains("api.jikan.moe")) {
                        EnrichmentRepository.jikanCircuitBreakerUntil = System.currentTimeMillis() + 30 * 60 * 1000L
                    }
                    return@withJikanPacing null
                }
                val body = resp.body?.string() ?: return@withJikanPacing null
                val root = json.parseToJsonElement(body).jsonObject
                val pagination = root["pagination"]?.jsonObject
                val hasNext = pagination?.get("has_next_page")?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                val data = root["data"]?.jsonArray.orEmpty()
                val map = mutableMapOf<Int, com.omnitrack.app.data.model.EpisodeFillerInfo>()
                for (elem in data) {
                    val obj = elem.jsonObject
                    val epNum = obj["mal_id"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: continue
                    val isFiller = obj["filler"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                    val isRecap = obj["recap"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                    map[epNum] = com.omnitrack.app.data.model.EpisodeFillerInfo(
                        episodeNumber = epNum,
                        isFiller = isFiller,
                        isRecap = isRecap
                    )
                }
                JikanPageResult(map, hasNext)
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (host.contains("api.jikan.moe")) {
                EnrichmentRepository.jikanCircuitBreakerUntil = System.currentTimeMillis() + 30 * 60 * 1000L
            }
            AppLogger.d("EnrichmentRepository", "Jikan query failed on $host for malId=$malId page=$page: ${e.message}")
            null
        }
    }

