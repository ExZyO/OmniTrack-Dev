package com.omnitrack.app.data.sync

import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.dao.SyncQueueDao
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.SyncQueueEntity
import com.omnitrack.app.data.enrichment.HardcoverApiClient
import com.omnitrack.app.data.enrichment.IgdbApiClient
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.network.NetworkPacer
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

// Split from TrackerSyncEngine.kt (pure move, no behaviour change). See review packet.

internal suspend fun TrackerSyncEngine.importVndbLibraryImpl(
    onStatus: (String) -> Unit = {}
): TrackerImportResult = withContext(Dispatchers.IO) {
    val token = tokenManager.tokens.firstOrNull()?.vndbToken?.trim().orEmpty()
    if (token.isBlank()) return@withContext TrackerImportResult(0, 0, 0, "Connect VNDB token first")
    onStatus("Fetching VNDB visual novel list...")
    var imported = 0
    var updated = 0
    var skipped = 0
    var httpError: Int? = null
    try {
        val userId = NetworkPacer.withVndbPacing {
            val req = Request.Builder()
                .url("https://api.vndb.org/kana/authinfo")
                .header("Authorization", "Token $token")
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    httpError = resp.code
                    AppLogger.w("TrackerSync", "service=VNDB op=me http=${resp.code}")
                    return@withVndbPacing null
                }
                json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()?.get("id").asSafeStr()
            }
        } ?: return@withContext TrackerImportResult(
            0,
            0,
            0,
            httpError?.let { "VNDB HTTP $it" } ?: "Could not verify VNDB user"
        )

        var page = 1
        while (page <= 20) {
            val (resultsArr, hasMore) = NetworkPacer.withVndbPacing {
                val payload = buildJsonObject {
                    put("user", userId)
                    put("fields", "id,vote,labels.label,vn{id,title,released,rating,image{url}}")
                    put("results", 100)
                    put("page", page)
                }.toString()
                val req = Request.Builder()
                    .url("https://api.vndb.org/kana/ulist")
                    .header("Authorization", "Token $token")
                    .header("User-Agent", "OmniTrack/1.0 (Android)")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        httpError = resp.code
                        AppLogger.w("TrackerSync", "service=VNDB op=import http=${resp.code}")
                        return@withVndbPacing null to false
                    }
                    val root = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                    val arr = root?.get("results").asSafeArr()
                    val more = root?.get("more")?.jsonPrimitive?.booleanOrNull == true
                    arr to more
                }
            }
            if (resultsArr == null) {
                if (page == 1 && imported == 0 && updated == 0) {
                    return@withContext TrackerImportResult(
                        0,
                        0,
                        skipped,
                        httpError?.let { "VNDB HTTP $it" } ?: "Failed to read VNDB list"
                    )
                }
                break
            }

            for (el in resultsArr) {
                val obj = el.asSafeObj() ?: continue
                val vn = obj["vn"].asSafeObj() ?: continue
                val vndbId = vn["id"].asSafeStr() ?: obj["id"].asSafeStr() ?: continue
                val title = vn["title"].asSafeStr() ?: continue
                val cover = vn["image"].asSafeObj()?.get("url").asSafeStr().orEmpty()
                val year = vn["released"].asSafeStr()?.take(4)
                val labels = obj["labels"].asSafeArr()?.mapNotNull { it.asSafeObj()?.get("label").asSafeStr()?.lowercase() }.orEmpty()
                val status = when {
                    labels.any { "finished" in it } -> com.omnitrack.app.data.model.TrackingStatus.COMPLETED
                    labels.any { "playing" in it } -> com.omnitrack.app.data.model.TrackingStatus.IN_PROGRESS
                    labels.any { "stalled" in it || "hold" in it } -> com.omnitrack.app.data.model.TrackingStatus.ON_HOLD
                    labels.any { "dropped" in it } -> com.omnitrack.app.data.model.TrackingStatus.DROPPED
                    else -> com.omnitrack.app.data.model.TrackingStatus.PLAN_TO_TRACK
                }
                val rating = obj["vote"].asSafeInt()?.takeIf { it > 0 }?.let { it / 10f }
                val vnCommunityRating = vn["rating"].asSafeInt()?.takeIf { it > 0 }?.let { it / 10f }
                when (smartMergeIncomingItem(
                    MediaItemEntity(
                        title = title,
                        coverUrl = cover,
                        mediaType = com.omnitrack.app.data.model.MediaType.VISUAL_NOVEL,
                        status = status,
                        userRating = rating,
                        communityScore = vnCommunityRating,
                        releaseYear = year,
                        vndbId = vndbId
                    )
                )) {
                    TrackerSyncEngine.MergeOutcome.IMPORTED -> imported++
                    TrackerSyncEngine.MergeOutcome.UPDATED -> updated++
                    TrackerSyncEngine.MergeOutcome.SKIPPED -> skipped++
                }
            }
            if (!hasMore || resultsArr.isEmpty()) break
            page++
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("TrackerSync", "service=VNDB op=import ex=${e.javaClass.simpleName}")
        return@withContext TrackerImportResult(imported, updated, skipped, "VNDB import failed (${e.javaClass.simpleName})")
    }
    onStatus("VNDB: imported $imported, updated $updated")
    TrackerImportResult(imported, updated, skipped)
}

/**
 * Queries a single tracker directly via its native API so Search & Rebind
 * shows real covers, formats, years, and genuine provider IDs (never cross-provider guesses).
 */

internal suspend fun TrackerSyncEngine.searchTrackerDirectlyImpl(
    trackerKey: String,
    query: String,
    mediaType: MediaType
): List<RemoteTrackerEntrySnapshot> = withContext(Dispatchers.IO) {
    val cleanQ = query.trim()
    if (cleanQ.length < 2) return@withContext emptyList()
    val tokens = tokenManager.tokens.firstOrNull() ?: TrackerTokens()
    when (trackerKey.uppercase()) {
        "ANILIST" -> searchAniListDirect(cleanQ, mediaType)
        "MAL" -> searchMalDirect(cleanQ, mediaType)
        "BANGUMI" -> searchBangumiDirect(cleanQ, mediaType)
        "TRAKT" -> searchTraktDirect(cleanQ, mediaType)
        "SIMKL" -> searchSimklDirect(cleanQ, mediaType)
        "TMDB" -> searchTmdbDirect(cleanQ, mediaType)
        "HARDCOVER" -> {
            val hcToken = tokens.hardcoverToken?.trim().orEmpty()
            if (hcToken.isBlank()) emptyList()
            else HardcoverApiClient(client).searchBooks(hcToken, cleanQ, limit = 12).mapNotNull { r ->
                val id = r.hardcoverId ?: return@mapNotNull null
                RemoteTrackerEntrySnapshot(
                    trackerKey = "HARDCOVER",
                    remoteId = id,
                    title = r.title,
                    coverUrl = r.coverUrl.takeIf { it.isNotBlank() },
                    format = r.bookAuthor ?: "Book",
                    year = r.releaseYear,
                    remoteTotal = r.totalProgress,
                    remoteScore10 = r.communityScore
                )
            }
        }
        "VNDB" -> searchVndbDirect(cleanQ)
        "COMICK" -> searchComickDirect(cleanQ)
        "STEAM" -> searchSteamDirect(cleanQ)
        "IGDB" -> {
            val id = PreferenceManager.cachedIgdbClientId
            val sec = PreferenceManager.cachedIgdbClientSecret
            if (id.isBlank() || sec.isBlank()) emptyList()
            else IgdbApiClient(client).searchGamesList(id, sec, cleanQ, limit = 12).mapNotNull { r ->
                val gId = r.igdbId?.toString() ?: return@mapNotNull null
                RemoteTrackerEntrySnapshot(
                    trackerKey = "IGDB",
                    remoteId = gId,
                    title = r.title,
                    coverUrl = r.coverUrl.takeIf { it.isNotBlank() },
                    format = "Game",
                    year = r.releaseYear,
                    remoteScore10 = r.communityScore
                )
            }
        }
        else -> emptyList()
    }
}

internal suspend fun TrackerSyncEngine.searchAniListDirect(query: String, mediaType: MediaType): List<RemoteTrackerEntrySnapshot> =
    NetworkPacer.withAniListSearchPacing {
        try {
            val alType = when (mediaType) {
                MediaType.MANGA, MediaType.NOVEL, MediaType.COMIC, MediaType.BOOK -> "MANGA"
                else -> "ANIME"
            }
            val gql = """
                query (${'$'}q: String, ${'$'}type: MediaType) {
                  Page(page: 1, perPage: 12) {
                    media(search: ${'$'}q, type: ${'$'}type, sort: [SEARCH_MATCH]) {
                      id
                      format
                      episodes
                      chapters
                      averageScore
                      startDate { year }
                      title { english romaji native }
                      coverImage { extraLarge large }
                    }
                  }
                }
            """.trimIndent()
            val payload = buildJsonObject {
                put("query", gql)
                putJsonObject("variables") {
                    put("q", query)
                    put("type", alType)
                }
            }.toString()
            client.newCall(
                Request.Builder()
                    .url("https://graphql.anilist.co")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@withAniListSearchPacing emptyList()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                    ?.get("data").asSafeObj()?.get("Page").asSafeObj()?.get("media").asSafeArr()
                    ?: return@withAniListSearchPacing emptyList()
                arr.mapNotNull { el ->
                    val o = el.asSafeObj() ?: return@mapNotNull null
                    val id = o["id"].asSafeStr() ?: return@mapNotNull null
                    val tObj = o["title"].asSafeObj()
                    val title = tObj?.get("english").asSafeStr() ?: tObj?.get("romaji").asSafeStr()
                        ?: tObj?.get("native").asSafeStr() ?: return@mapNotNull null
                    val covObj = o["coverImage"].asSafeObj()
                    val cov = (covObj?.get("extraLarge").asSafeStr() ?: covObj?.get("large").asSafeStr())
                        ?.let { LosslessCoverMapper.toLosslessUrl(it) }
                    val tot = (o["episodes"].asSafeInt() ?: o["chapters"].asSafeInt())?.toDouble()
                    RemoteTrackerEntrySnapshot(
                        trackerKey = "ANILIST",
                        remoteId = id,
                        title = title,
                        coverUrl = cov,
                        format = o["format"].asSafeStr(),
                        year = o["startDate"].asSafeObj()?.get("year").asSafeStr(),
                        remoteTotal = tot,
                        remoteScore10 = o["averageScore"].asSafeInt()?.let { it / 10f }
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }

internal suspend fun TrackerSyncEngine.searchMalDirect(query: String, mediaType: MediaType): List<RemoteTrackerEntrySnapshot> =
    NetworkPacer.withJikanPacing {
        try {
            val seg = if (mediaType == MediaType.MANGA || mediaType == MediaType.NOVEL) "manga" else "anime"
            val enc = URLEncoder.encode(query, "UTF-8")
            client.newCall(
                Request.Builder()
                    .url("https://api.jikan.moe/v4/$seg?q=$enc&limit=12")
                    .header("User-Agent", "OmniTrack/1.0")
                    .get()
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@withJikanPacing emptyList()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                    ?.get("data").asSafeArr() ?: return@withJikanPacing emptyList()
                arr.mapNotNull { el ->
                    val o = el.asSafeObj() ?: return@mapNotNull null
                    val id = o["mal_id"].asSafeStr() ?: return@mapNotNull null
                    val title = o["title_english"].asSafeStr() ?: o["title"].asSafeStr() ?: return@mapNotNull null
                    val imgObj = o["images"].asSafeObj()?.get("jpg").asSafeObj()
                    val cov = (imgObj?.get("large_image_url").asSafeStr() ?: imgObj?.get("image_url").asSafeStr())
                        ?.let { LosslessCoverMapper.toLosslessUrl(it) }
                    val year = o["year"].asSafeStr()
                        ?: o["aired"].asSafeObj()?.get("prop").asSafeObj()?.get("from").asSafeObj()?.get("year").asSafeStr()
                    val tot = (o["episodes"].asSafeInt() ?: o["chapters"].asSafeInt())?.toDouble()
                    RemoteTrackerEntrySnapshot(
                        trackerKey = "MAL",
                        remoteId = id,
                        title = title,
                        coverUrl = cov,
                        format = o["type"].asSafeStr(),
                        year = year,
                        remoteTotal = tot,
                        remoteScore10 = (o["score"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.floatOrNull
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }

internal suspend fun TrackerSyncEngine.searchBangumiDirect(query: String, mediaType: MediaType): List<RemoteTrackerEntrySnapshot> =
    NetworkPacer.withBangumiPacing {
        try {
            val bgmType = when (mediaType) {
                MediaType.MANGA, MediaType.NOVEL, MediaType.BOOK -> 1
                MediaType.GAME, MediaType.VISUAL_NOVEL -> 4
                else -> 2
            }
            val enc = URLEncoder.encode(query, "UTF-8")
            client.newCall(
                Request.Builder()
                    .url("https://api.bgm.tv/search/subject/$enc?type=$bgmType&responseGroup=medium&max_results=10")
                    .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                    .get()
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@withBangumiPacing emptyList()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                    ?.get("list").asSafeArr() ?: return@withBangumiPacing emptyList()
                arr.mapNotNull { el ->
                    val o = el.asSafeObj() ?: return@mapNotNull null
                    val id = o["id"].asSafeStr() ?: return@mapNotNull null
                    val title = o["name_cn"].asSafeStr() ?: o["name"].asSafeStr() ?: return@mapNotNull null
                    val imgObj = o["images"].asSafeObj()
                    val cov = (imgObj?.get("large").asSafeStr() ?: imgObj?.get("common").asSafeStr())
                        ?.let { LosslessCoverMapper.toLosslessUrl(it) }
                    RemoteTrackerEntrySnapshot(
                        trackerKey = "BANGUMI",
                        remoteId = id,
                        title = title,
                        coverUrl = cov,
                        format = when (o["type"].asSafeInt()) {
                            1 -> "Book/Manga"
                            4 -> "Game"
                            2 -> "Anime"
                            else -> "Subject"
                        },
                        year = o["air_date"].asSafeStr()?.take(4),
                        remoteTotal = o["eps_count"].asSafeInt()?.toDouble(),
                        remoteScore10 = o["rating"].asSafeObj()?.get("score")?.let {
                            (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.floatOrNull
                        }
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }

internal suspend fun TrackerSyncEngine.searchTraktDirect(query: String, mediaType: MediaType): List<RemoteTrackerEntrySnapshot> =
    NetworkPacer.withGeneralPacing {
        try {
            val traktType = if (mediaType == MediaType.MOVIE) "movie" else "show"
            val enc = URLEncoder.encode(query, "UTF-8")
            client.newCall(
                Request.Builder()
                    .url("https://api.trakt.tv/search/$traktType?query=$enc&limit=10")
                    .header("trakt-api-version", "2")
                    .header("trakt-api-key", TrackerAccountVerifier.TRAKT_CLIENT_ID)
                    .header("User-Agent", "OmniTrack/1.0 (Android)")
                    .get()
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@withGeneralPacing emptyList()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeArr()
                    ?: return@withGeneralPacing emptyList()
                arr.mapNotNull { el ->
                    val wrapper = el.asSafeObj() ?: return@mapNotNull null
                    val m = wrapper[traktType].asSafeObj() ?: return@mapNotNull null
                    val ids = m["ids"].asSafeObj()
                    val traktId = ids?.get("trakt").asSafeStr() ?: return@mapNotNull null
                    val title = m["title"].asSafeStr() ?: return@mapNotNull null
                    val tmdbId = ids?.get("tmdb").asSafeLong()
                    val cov = fetchTmdbPosterCached(if (mediaType == MediaType.MOVIE) "movie" else "tv", tmdbId)
                    RemoteTrackerEntrySnapshot(
                        trackerKey = "TRAKT",
                        remoteId = traktId,
                        title = title,
                        coverUrl = cov,
                        format = if (traktType == "movie") "Movie" else "Series",
                        year = m["year"].asSafeStr()
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }

internal suspend fun TrackerSyncEngine.searchSimklDirect(query: String, mediaType: MediaType): List<RemoteTrackerEntrySnapshot> =
    NetworkPacer.withGeneralPacing {
        try {
            val simklType = when (mediaType) {
                MediaType.MOVIE -> "movie"
                MediaType.ANIME -> "anime"
                else -> "tv"
            }
            val enc = URLEncoder.encode(query, "UTF-8")
            client.newCall(
                Request.Builder()
                    .url("https://api.simkl.com/search/$simklType?q=$enc&limit=10")
                    .header("simkl-api-key", TrackerAccountVerifier.SIMKL_CLIENT_ID)
                    .header("User-Agent", "OmniTrack/1.0 (Android)")
                    .get()
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@withGeneralPacing emptyList()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeArr()
                    ?: return@withGeneralPacing emptyList()
                arr.mapNotNull { el ->
                    val o = el.asSafeObj() ?: return@mapNotNull null
                    val id = o["ids"].asSafeObj()?.get("simkl_id").asSafeStr()
                        ?: o["ids"].asSafeObj()?.get("simkl").asSafeStr()
                        ?: return@mapNotNull null
                    val title = o["title"].asSafeStr() ?: return@mapNotNull null
                    val poster = o["poster"].asSafeStr()?.let { "https://simkl.in/posters/${it}_m.jpg" }
                    RemoteTrackerEntrySnapshot(
                        trackerKey = "SIMKL",
                        remoteId = id,
                        title = title,
                        coverUrl = poster,
                        format = simklType.uppercase(),
                        year = o["year"].asSafeStr(),
                        remoteTotal = o["ep_count"].asSafeInt()?.toDouble()
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }

internal suspend fun TrackerSyncEngine.searchTmdbDirect(query: String, mediaType: MediaType): List<RemoteTrackerEntrySnapshot> =
    NetworkPacer.withTmdbPacing {
        val key = PreferenceManager.cachedTmdbApiKey
        if (key.isBlank()) return@withTmdbPacing emptyList()
        try {
            val seg = if (mediaType == MediaType.MOVIE) "movie" else "tv"
            val enc = URLEncoder.encode(query, "UTF-8")
            client.newCall(
                Request.Builder()
                    .url("https://api.themoviedb.org/3/search/$seg?api_key=$key&query=$enc")
                    .get()
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@withTmdbPacing emptyList()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                    ?.get("results").asSafeArr() ?: return@withTmdbPacing emptyList()
                arr.take(12).mapNotNull { el ->
                    val o = el.asSafeObj() ?: return@mapNotNull null
                    val id = o["id"].asSafeStr() ?: return@mapNotNull null
                    val title = o["title"].asSafeStr() ?: o["name"].asSafeStr() ?: return@mapNotNull null
                    val poster = o["poster_path"].asSafeStr()?.let {
                        LosslessCoverMapper.toLosslessUrl("https://image.tmdb.org/t/p/w500$it")
                    }
                    val year = (o["release_date"].asSafeStr() ?: o["first_air_date"].asSafeStr())?.take(4)
                    val score = (o["vote_average"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.floatOrNull
                    RemoteTrackerEntrySnapshot(
                        trackerKey = "TMDB",
                        remoteId = id,
                        title = title,
                        coverUrl = poster,
                        format = if (seg == "movie") "Movie" else "TV Series",
                        year = year,
                        remoteScore10 = score
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }

internal suspend fun TrackerSyncEngine.searchVndbDirect(query: String): List<RemoteTrackerEntrySnapshot> =
    NetworkPacer.withVndbPacing {
        try {
            val payload = buildJsonObject {
                put("filters", buildJsonArray { add(JsonPrimitive("search")); add(JsonPrimitive("=")); add(JsonPrimitive(query)) })
                put("fields", "id,title,released,rating,image{url}")
                put("results", 12)
            }.toString()
            client.newCall(
                Request.Builder()
                    .url("https://api.vndb.org/kana/vn")
                    .header("User-Agent", "OmniTrack/1.0 (Android)")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@withVndbPacing emptyList()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                    ?.get("results").asSafeArr() ?: return@withVndbPacing emptyList()
                arr.mapNotNull { el ->
                    val o = el.asSafeObj() ?: return@mapNotNull null
                    val id = o["id"].asSafeStr() ?: return@mapNotNull null
                    val title = o["title"].asSafeStr() ?: return@mapNotNull null
                    val cov = o["image"].asSafeObj()?.get("url").asSafeStr()
                    RemoteTrackerEntrySnapshot(
                        trackerKey = "VNDB",
                        remoteId = id,
                        title = title,
                        coverUrl = cov,
                        format = "Visual Novel",
                        year = o["released"].asSafeStr()?.take(4),
                        remoteScore10 = o["rating"].asSafeInt()?.let { it / 10f }
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }

internal suspend fun TrackerSyncEngine.searchComickDirect(query: String): List<RemoteTrackerEntrySnapshot> =
    NetworkPacer.withGeneralPacing {
        if (com.omnitrack.app.data.network.ApiHostCooldown.isCoolingDown(com.omnitrack.app.data.network.ApiHostCooldown.HOST_COMICK)) {
            return@withGeneralPacing emptyList()
        }
        try {
            val enc = URLEncoder.encode(query, "UTF-8")
            com.omnitrack.app.data.network.ApiHostCooldown.comickFastClient(client).newCall(
                Request.Builder()
                    .url("https://api.comick.io/v1.0/search?q=$enc&limit=10")
                    .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                    .header("Referer", "https://comick.io")
                    .get()
                    .build()
            ).execute().use { resp ->
                com.omnitrack.app.data.network.ApiHostCooldown.recordIfTransientFailure(
                    com.omnitrack.app.data.network.ApiHostCooldown.HOST_COMICK,
                    resp
                )
                if (!resp.isSuccessful) return@withGeneralPacing emptyList()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeArr()
                    ?: return@withGeneralPacing emptyList()
                arr.mapNotNull { el ->
                    val o = el.asSafeObj() ?: return@mapNotNull null
                    val slug = o["slug"].asSafeStr() ?: o["hid"].asSafeStr() ?: return@mapNotNull null
                    val title = o["title"].asSafeStr() ?: return@mapNotNull null
                    val b2key = o["md_covers"].asSafeArr()?.firstOrNull()?.asSafeObj()?.get("b2key").asSafeStr()
                    RemoteTrackerEntrySnapshot(
                        trackerKey = "COMICK",
                        remoteId = slug,
                        title = title,
                        coverUrl = b2key?.let { "https://meo.comick.picture/$it" },
                        format = o["country"].asSafeStr()?.uppercase() ?: "Manga",
                        year = o["year"].asSafeStr(),
                        remoteTotal = o["last_chapter"].asSafeStr()?.toDoubleOrNull()
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }

internal suspend fun TrackerSyncEngine.searchSteamDirect(query: String): List<RemoteTrackerEntrySnapshot> =
    NetworkPacer.withSteamPacing {
        try {
            val enc = URLEncoder.encode(query, "UTF-8")
            client.newCall(
                Request.Builder()
                    .url("https://store.steampowered.com/api/storesearch/?term=$enc&l=english&cc=US")
                    .header("User-Agent", "OmniTrack/1.0 (Android)")
                    .get()
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@withSteamPacing emptyList()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                    ?.get("items").asSafeArr() ?: return@withSteamPacing emptyList()
                arr.take(12).mapNotNull { el ->
                    val o = el.asSafeObj() ?: return@mapNotNull null
                    val id = o["id"].asSafeStr() ?: return@mapNotNull null
                    val name = o["name"].asSafeStr() ?: return@mapNotNull null
                    RemoteTrackerEntrySnapshot(
                        trackerKey = "STEAM",
                        remoteId = id,
                        title = name,
                        coverUrl = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$id/library_600x900_2x.jpg",
                        format = "Steam Game"
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }

internal fun TrackerSyncEngine.fetchTmdbPosterCached(seg: String, tmdbId: Long?): String? {
    val key = PreferenceManager.cachedTmdbApiKey
    if (key.isBlank() || tmdbId == null) return null
    return runCatching {
        client.newCall(
            Request.Builder()
                .url("https://api.themoviedb.org/3/$seg/$tmdbId?api_key=$key")
                .get()
                .build()
        ).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val p = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                ?.get("poster_path").asSafeStr() ?: return@use null
            LosslessCoverMapper.toLosslessUrl("https://image.tmdb.org/t/p/w500$p")
        }
    }.getOrNull()
}

/**
 * Fetches the live remote entry metadata (matched poster art, title, format, year, remote progress/status/score/note)
 * for displaying authentic per-tracker matched cards & detecting sync diffs.
 */
