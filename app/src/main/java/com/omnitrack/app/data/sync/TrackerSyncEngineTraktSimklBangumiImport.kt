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

internal suspend fun TrackerSyncEngine.importTraktLibraryImpl(
    onStatus: (String) -> Unit = {}
): TrackerImportResult = withContext(Dispatchers.IO) {
    val token = tokenManager.tokens.firstOrNull()?.traktToken?.trim().orEmpty()
    if (token.isBlank()) return@withContext TrackerImportResult(0, 0, 0, "Connect Trakt first")
    onStatus("Fetching Trakt library...")
    var imported = 0
    var updated = 0
    var skipped = 0
    var lastHttpError: Int? = null
    val clientId = TrackerAccountVerifier.TRAKT_CLIENT_ID
    try {
        suspend fun fetchTraktArr(path: String): JsonArray? = NetworkPacer.withGeneralPacing {
            val req = Request.Builder()
                .url("https://api.trakt.tv/$path")
                .header("Authorization", "Bearer $token")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", clientId)
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 204) return@withGeneralPacing JsonArray(emptyList())
                if (!resp.isSuccessful) {
                    lastHttpError = resp.code
                    AppLogger.w("TrackerSync", "service=TRAKT op=import http=${resp.code}")
                    return@withGeneralPacing null
                }
                json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeArr()
            }
        }

        val movieRatings = mutableMapOf<Long, Float>()
        val showRatings = mutableMapOf<Long, Float>()
        fetchTraktArr("sync/ratings/movies")?.forEach { elem ->
            val obj = elem.asSafeObj() ?: return@forEach
            val r = obj["rating"]?.asSafeInt()?.takeIf { it > 0 }?.toFloat() ?: return@forEach
            val mIds = obj["movie"].asSafeObj()?.get("ids").asSafeObj()
            mIds?.get("trakt").asSafeLong()?.let { movieRatings[it] = r }
            mIds?.get("tmdb").asSafeLong()?.let { movieRatings[-it] = r }
        }
        fetchTraktArr("sync/ratings/shows")?.forEach { elem ->
            val obj = elem.asSafeObj() ?: return@forEach
            val r = obj["rating"]?.asSafeInt()?.takeIf { it > 0 }?.toFloat() ?: return@forEach
            val sIds = obj["show"].asSafeObj()?.get("ids").asSafeObj()
            sIds?.get("trakt").asSafeLong()?.let { showRatings[it] = r }
            sIds?.get("tmdb").asSafeLong()?.let { showRatings[-it] = r }
        }

        fetchTraktArr("sync/watched/movies")?.forEach { elem ->
            val movieObj = elem.asSafeObj()?.get("movie").asSafeObj() ?: return@forEach
            val title = movieObj["title"].asSafeStr() ?: return@forEach
            val ids = movieObj["ids"].asSafeObj()
            val year = movieObj["year"].asSafeStr()
            val trId = ids?.get("trakt").asSafeLong()
            val tmId = ids?.get("tmdb").asSafeLong()
            val rating = (trId?.let { movieRatings[it] }) ?: (tmId?.let { movieRatings[-it] })
            when (smartMergeIncomingItem(
                MediaItemEntity(
                    title = title,
                    coverUrl = "",
                    mediaType = com.omnitrack.app.data.model.MediaType.MOVIE,
                    status = com.omnitrack.app.data.model.TrackingStatus.COMPLETED,
                    currentProgress = 1.0,
                    totalProgress = 1.0,
                    userRating = rating,
                    releaseYear = year,
                    tmdbId = tmId,
                    traktId = trId,
                    imdbId = ids?.get("imdb").asSafeStr()
                )
            )) {
                TrackerSyncEngine.MergeOutcome.IMPORTED -> imported++
                TrackerSyncEngine.MergeOutcome.UPDATED -> updated++
                TrackerSyncEngine.MergeOutcome.SKIPPED -> skipped++
            }
        }

        fetchTraktArr("sync/watched/shows")?.forEach { elem ->
            val obj = elem.asSafeObj() ?: return@forEach
            val showObj = obj["show"].asSafeObj() ?: return@forEach
            val title = showObj["title"].asSafeStr() ?: return@forEach
            val ids = showObj["ids"].asSafeObj()
            val year = showObj["year"].asSafeStr()
            val aired = showObj["aired_episodes"].asSafeInt()?.takeIf { it > 0 }?.toDouble()
            val watchedPairs = mutableListOf<Pair<Int, Int>>()
            obj["seasons"].asSafeArr()?.forEach { sEl ->
                val sObj = sEl.asSafeObj() ?: return@forEach
                val sNum = sObj["number"].asSafeInt() ?: return@forEach
                if (sNum < 0) return@forEach
                sObj["episodes"].asSafeArr()?.forEach { epEl ->
                    val epNum = epEl.asSafeObj()?.get("number").asSafeInt() ?: return@forEach
                    if (epNum > 0) watchedPairs.add(sNum to epNum)
                }
            }
            val watchedCount = watchedPairs.size.toDouble()
            val status = if (aired != null && watchedCount >= aired) {
                com.omnitrack.app.data.model.TrackingStatus.COMPLETED
            } else {
                com.omnitrack.app.data.model.TrackingStatus.IN_PROGRESS
            }
            val trId = ids?.get("trakt").asSafeLong()
            val tmId = ids?.get("tmdb").asSafeLong()
            val rating = (trId?.let { showRatings[it] }) ?: (tmId?.let { showRatings[-it] })
            val (outcome, savedId) = smartMergeIncomingItemWithId(
                MediaItemEntity(
                    title = title,
                    coverUrl = "",
                    mediaType = com.omnitrack.app.data.model.MediaType.SHOW,
                    status = status,
                    currentProgress = watchedCount,
                    totalProgress = aired,
                    userRating = rating,
                    releaseYear = year,
                    tmdbId = tmId,
                    traktId = trId,
                    imdbId = ids?.get("imdb").asSafeStr()
                )
            )
            when (outcome) {
                TrackerSyncEngine.MergeOutcome.IMPORTED -> imported++
                TrackerSyncEngine.MergeOutcome.UPDATED -> updated++
                TrackerSyncEngine.MergeOutcome.SKIPPED -> skipped++
            }
            if (savedId > 0L && watchedPairs.isNotEmpty()) {
                repository.markEpisodesWatchedAdditive(savedId, watchedPairs)
            }
        }

        // Snapshot library once for O(1) lookups during Trakt season ratings & playback sync
        val libSnapshot = repository.getAllMediaOnce()
        val showsByTrakt = HashMap<Long, MediaItemEntity>()
        val showsByTmdb = HashMap<Long, MediaItemEntity>()
        val showsByImdb = HashMap<String, MediaItemEntity>()
        val moviesByTrakt = HashMap<Long, MediaItemEntity>()
        val moviesByTmdb = HashMap<Long, MediaItemEntity>()
        val moviesByImdb = HashMap<String, MediaItemEntity>()
        for (lib in libSnapshot) {
            if (lib.mediaType == MediaType.MOVIE) {
                lib.traktId?.let { moviesByTrakt[it] = lib }
                lib.tmdbId?.let { moviesByTmdb[it] = lib }
                lib.imdbId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()?.let { moviesByImdb[it] = lib }
            } else {
                lib.traktId?.let { showsByTrakt[it] = lib }
                lib.tmdbId?.let { showsByTmdb[it] = lib }
                lib.imdbId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()?.let { showsByImdb[it] = lib }
            }
        }
        val seasonNotesCache = HashMap<Long, Map<Int, String?>>()

        // Pull Trakt per-season ratings and merge into local SeasonMeta (preserving local notes)
        fetchTraktArr("sync/ratings/seasons")?.forEach { elem ->
            val obj = elem.asSafeObj() ?: return@forEach
            val r = obj["rating"]?.asSafeInt()?.takeIf { it > 0 }?.toFloat() ?: return@forEach
            val seasonNum = obj["season"].asSafeObj()?.get("number").asSafeInt() ?: return@forEach
            val showIds = obj["show"].asSafeObj()?.get("ids").asSafeObj() ?: return@forEach
            val trId = showIds["trakt"].asSafeLong()
            val tmId = showIds["tmdb"].asSafeLong()
            val imId = showIds["imdb"].asSafeStr()?.trim()?.lowercase()
            val existingShow = (trId?.let { showsByTrakt[it] })
                ?: (tmId?.let { showsByTmdb[it] })
                ?: (imId?.let { showsByImdb[it] })
                ?: return@forEach
            val notesMap = seasonNotesCache.getOrPut(existingShow.id) {
                repository.getSeasonMetaOnce(existingShow.id).associate { it.seasonNumber to it.userNote }
            }
            repository.upsertSeasonMeta(existingShow.id, seasonNum, r, notesMap[seasonNum])
        }

        // Pull Trakt per-episode ratings and merge into EpisodeProgressEntity (preserving local notes)
        val episodeMetaCache = HashMap<Long, Map<Pair<Int, Int>, com.omnitrack.app.data.db.entity.EpisodeProgressEntity>>()
        fetchTraktArr("sync/ratings/episodes")?.forEach { elem ->
            val obj = elem.asSafeObj() ?: return@forEach
            val r = obj["rating"]?.asSafeInt()?.takeIf { it > 0 }?.toFloat() ?: return@forEach
            val epObj = obj["episode"].asSafeObj() ?: return@forEach
            val sNum = epObj["season"].asSafeInt() ?: return@forEach
            val eNum = epObj["number"].asSafeInt() ?: return@forEach
            val showIds = obj["show"].asSafeObj()?.get("ids").asSafeObj() ?: return@forEach
            val trId = showIds["trakt"].asSafeLong()
            val tmId = showIds["tmdb"].asSafeLong()
            val imId = showIds["imdb"].asSafeStr()?.trim()?.lowercase()
            val existingShow = (trId?.let { showsByTrakt[it] })
                ?: (tmId?.let { showsByTmdb[it] })
                ?: (imId?.let { showsByImdb[it] })
                ?: return@forEach
            val existingEps = episodeMetaCache.getOrPut(existingShow.id) {
                repository.getAllEpisodeProgressOnce(existingShow.id)
                    .associateBy { it.seasonNumber to it.episodeNumber }
            }
            val prev = existingEps[sNum to eNum]
            if (prev?.userRating != r) {
                repository.updateEpisodeMetadata(
                    mediaId = existingShow.id,
                    seasonNumber = sNum,
                    episodeNumber = eNum,
                    userRating = r,
                    userNote = prev?.userNote,
                    isBookmarked = prev?.isBookmarked ?: false,
                    customLabel = prev?.customLabel
                )
            }
        }

        // Pull Trakt active playback (Continue Watching from Nuvio / Trakt scrobbling)
        fetchTraktArr("sync/playback")?.forEach { elem ->
            val obj = elem.asSafeObj() ?: return@forEach
            val progress = (obj["progress"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull() ?: 0f
            if (progress < 5f) return@forEach
            val typeStr = obj["type"].asSafeStr()?.lowercase()
            val mediaObj = when (typeStr) {
                "movie" -> obj["movie"].asSafeObj()
                "episode" -> obj["show"].asSafeObj()
                else -> null
            } ?: return@forEach
            val ids = mediaObj["ids"].asSafeObj() ?: return@forEach
            val trId = ids["trakt"].asSafeLong()
            val tmId = ids["tmdb"].asSafeLong()
            val imId = ids["imdb"].asSafeStr()?.trim()?.lowercase()
            val match = if (typeStr == "movie") {
                (trId?.let { moviesByTrakt[it] }) ?: (tmId?.let { moviesByTmdb[it] }) ?: (imId?.let { moviesByImdb[it] })
            } else {
                (trId?.let { showsByTrakt[it] }) ?: (tmId?.let { showsByTmdb[it] }) ?: (imId?.let { showsByImdb[it] })
            } ?: return@forEach
            if (match.status == TrackingStatus.PLAN_TO_TRACK || match.status == TrackingStatus.ON_HOLD) {
                repository.updateMedia(
                    match.copy(
                        status = TrackingStatus.IN_PROGRESS,
                        startedAtMs = match.startedAtMs ?: System.currentTimeMillis(),
                        lastUpdated = System.currentTimeMillis()
                    )
                )
                updated++
            }
        }

        fetchTraktArr("sync/watchlist")?.forEach { elem ->
            val obj = elem.asSafeObj() ?: return@forEach
            val typeStr = obj["type"].asSafeStr()?.lowercase()
            val mediaObj = when (typeStr) {
                "movie" -> obj["movie"].asSafeObj()
                "show" -> obj["show"].asSafeObj()
                else -> null
            } ?: return@forEach
            val title = mediaObj["title"].asSafeStr() ?: return@forEach
            val ids = mediaObj["ids"].asSafeObj()
            val resolvedType = if (typeStr == "movie") com.omnitrack.app.data.model.MediaType.MOVIE else com.omnitrack.app.data.model.MediaType.SHOW
            when (smartMergeIncomingItem(
                MediaItemEntity(
                    title = title,
                    coverUrl = "",
                    mediaType = resolvedType,
                    status = com.omnitrack.app.data.model.TrackingStatus.PLAN_TO_TRACK,
                    releaseYear = mediaObj["year"].asSafeStr(),
                    tmdbId = ids?.get("tmdb").asSafeLong(),
                    traktId = ids?.get("trakt").asSafeLong(),
                    imdbId = ids?.get("imdb").asSafeStr()
                )
            )) {
                TrackerSyncEngine.MergeOutcome.IMPORTED -> imported++
                TrackerSyncEngine.MergeOutcome.UPDATED -> updated++
                TrackerSyncEngine.MergeOutcome.SKIPPED -> skipped++
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("TrackerSync", "service=TRAKT op=import ex=${e.javaClass.simpleName}")
        return@withContext TrackerImportResult(imported, updated, skipped, "Trakt import failed (${e.javaClass.simpleName})")
    }
    if (imported == 0 && updated == 0 && lastHttpError != null) {
        return@withContext TrackerImportResult(0, 0, skipped, "Trakt HTTP $lastHttpError")
    }
    onStatus("Trakt: imported $imported, updated $updated")
    TrackerImportResult(imported, updated, skipped)
}

internal suspend fun TrackerSyncEngine.importSimklLibraryImpl(
    onStatus: (String) -> Unit = {}
): TrackerImportResult = withContext(Dispatchers.IO) {
    val token = tokenManager.tokens.firstOrNull()?.simklToken?.trim().orEmpty()
    if (token.isBlank()) return@withContext TrackerImportResult(0, 0, 0, "Connect SIMKL first")
    onStatus("Fetching SIMKL library...")
    var imported = 0
    var updated = 0
    var skipped = 0
    var httpError: Int? = null
    var isEmpty204 = false
    try {
        val root = NetworkPacer.withGeneralPacing {
            val req = Request.Builder()
                .url("https://api.simkl.com/sync/all-items/")
                .header("Authorization", "Bearer $token")
                .header("simkl-api-key", TrackerAccountVerifier.SIMKL_CLIENT_ID)
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 204) {
                    isEmpty204 = true
                    return@withGeneralPacing null
                }
                if (!resp.isSuccessful) {
                    httpError = resp.code
                    AppLogger.w("TrackerSync", "service=SIMKL op=import http=${resp.code}")
                    return@withGeneralPacing null
                }
                val rawBody = resp.body?.string().orEmpty()
                if (rawBody.isBlank()) null else json.parseToJsonElement(rawBody).asSafeObj()
            }
        }
        if (isEmpty204) {
            onStatus("SIMKL: 0 items in library")
            return@withContext TrackerImportResult(0, 0, 0)
        }
        if (httpError != null) {
            return@withContext TrackerImportResult(0, 0, 0, "SIMKL HTTP $httpError")
        }
        if (root == null) {
            return@withContext TrackerImportResult(0, 0, 0, "Failed to read SIMKL library")
        }

        suspend fun processCategory(key: String, mediaObjField: String, defaultType: com.omnitrack.app.data.model.MediaType) {
            root[key].asSafeArr()?.forEach { el ->
                val entry = el.asSafeObj() ?: return@forEach
                val mObj = entry[mediaObjField].asSafeObj() ?: return@forEach
                val title = mObj["title"].asSafeStr() ?: return@forEach
                val ids = mObj["ids"].asSafeObj()
                val poster = mObj["poster"].asSafeStr()?.let { "https://simkl.in/posters/${it}_m.jpg" }.orEmpty()
                val year = mObj["year"].asSafeStr()
                val simklStatus = entry["status"].asSafeStr()?.lowercase().orEmpty()
                val status = when (simklStatus) {
                    "watching" -> com.omnitrack.app.data.model.TrackingStatus.IN_PROGRESS
                    "completed" -> com.omnitrack.app.data.model.TrackingStatus.COMPLETED
                    "hold" -> com.omnitrack.app.data.model.TrackingStatus.ON_HOLD
                    "dropped" -> com.omnitrack.app.data.model.TrackingStatus.DROPPED
                    else -> com.omnitrack.app.data.model.TrackingStatus.PLAN_TO_TRACK
                }
                val watchedEps = entry["watched_episodes_count"].asSafeInt()?.toDouble()
                    ?: if (defaultType == com.omnitrack.app.data.model.MediaType.MOVIE && status == com.omnitrack.app.data.model.TrackingStatus.COMPLETED) 1.0 else 0.0
                val totalEps = entry["total_episodes_count"].asSafeInt()?.takeIf { it > 0 }?.toDouble()
                val rating = entry["user_rating"].asSafeInt()?.takeIf { it > 0 }?.toFloat()
                val simklWatchedPairs = mutableListOf<Pair<Int, Int>>()
                entry["seasons"].asSafeArr()?.forEach { sEl ->
                    val sObj = sEl.asSafeObj() ?: return@forEach
                    val sNum = sObj["number"].asSafeInt() ?: 1
                    if (sNum < 0) return@forEach
                    sObj["episodes"].asSafeArr()?.forEach { epEl ->
                        val epNum = epEl.asSafeObj()?.get("number").asSafeInt() ?: epEl.asSafeInt() ?: return@forEach
                        if (epNum > 0) simklWatchedPairs.add(sNum to epNum)
                    }
                }
                val (outcome, savedId) = smartMergeIncomingItemWithId(
                    MediaItemEntity(
                        title = title,
                        coverUrl = poster,
                        mediaType = defaultType,
                        status = status,
                        currentProgress = watchedEps,
                        totalProgress = totalEps,
                        userRating = rating,
                        releaseYear = year,
                        simklId = ids?.get("simkl").asSafeLong(),
                        tmdbId = ids?.get("tmdb").asSafeLong(),
                        malId = ids?.get("mal").asSafeLong(),
                        anilistId = ids?.get("anilist").asSafeLong(),
                        imdbId = ids?.get("imdb").asSafeStr()
                    )
                )
                when (outcome) {
                    TrackerSyncEngine.MergeOutcome.IMPORTED -> imported++
                    TrackerSyncEngine.MergeOutcome.UPDATED -> updated++
                    TrackerSyncEngine.MergeOutcome.SKIPPED -> skipped++
                }
                if (savedId > 0L && defaultType != com.omnitrack.app.data.model.MediaType.MOVIE) {
                    val pairsToSeed = if (simklWatchedPairs.isNotEmpty()) {
                        simklWatchedPairs
                    } else if (watchedEps >= 1.0) {
                        (1..watchedEps.toInt().coerceAtMost(2000)).map { 1 to it }
                    } else {
                        emptyList()
                    }
                    if (pairsToSeed.isNotEmpty()) {
                        repository.markEpisodesWatchedAdditive(savedId, pairsToSeed)
                    }
                }
            }
        }

        processCategory("movies", "movie", com.omnitrack.app.data.model.MediaType.MOVIE)
        processCategory("shows", "show", com.omnitrack.app.data.model.MediaType.SHOW)
        processCategory("anime", "show", com.omnitrack.app.data.model.MediaType.ANIME)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("TrackerSync", "service=SIMKL op=import ex=${e.javaClass.simpleName}")
        return@withContext TrackerImportResult(imported, updated, skipped, "SIMKL import failed (${e.javaClass.simpleName})")
    }
    onStatus("SIMKL: imported $imported, updated $updated")
    TrackerImportResult(imported, updated, skipped)
}

internal suspend fun TrackerSyncEngine.importBangumiLibraryImpl(
    onStatus: (String) -> Unit = {}
): TrackerImportResult = withContext(Dispatchers.IO) {
    val token = tokenManager.tokens.firstOrNull()?.bangumiToken?.trim().orEmpty()
    if (token.isBlank()) return@withContext TrackerImportResult(0, 0, 0, "Connect Bangumi first")
    onStatus("Fetching Bangumi library...")
    var imported = 0
    var updated = 0
    var skipped = 0
    var httpError: Int? = null
    val bangumiImportClient = client.newBuilder()
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
    suspend fun <T> withBangumiImportRetry(operation: String, block: suspend () -> T): T {
        var attempt = 1
        while (true) {
            val startedAt = System.nanoTime()
            AppLogger.i("TrackerSync", "service=BANGUMI op=import request=$operation attempt=$attempt start")
            try {
                val result = block()
                val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
                AppLogger.i("TrackerSync", "service=BANGUMI op=import request=$operation attempt=$attempt finish elapsedMs=$elapsedMs")
                return result
            } catch (e: java.io.IOException) {
                val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
                AppLogger.w(
                    "TrackerSync",
                    "service=BANGUMI op=import request=$operation attempt=$attempt failed elapsedMs=$elapsedMs ex=${e.javaClass.simpleName}",
                    e
                )
                if (attempt >= 2) throw e
                attempt++
                onStatus("Bangumi: request failed; retrying $operation...")
                kotlinx.coroutines.delay(750L)
            }
        }
    }
    try {
        val username = withBangumiImportRetry("profile") {
            NetworkPacer.withBangumiPacing {
                val meReq = Request.Builder()
                    .url("https://api.bgm.tv/v0/me")
                    .header("Authorization", "Bearer $token")
                    .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                    .get()
                    .build()
                bangumiImportClient.newCall(meReq).execute().use { resp ->
                    AppLogger.i("TrackerSync", "service=BANGUMI op=import request=profile responseHttp=${resp.code}")
                    if (!resp.isSuccessful) {
                        httpError = resp.code
                        AppLogger.w("TrackerSync", "service=BANGUMI op=me http=${resp.code}")
                        return@withBangumiPacing null
                    }
                    val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                    obj?.get("username").asSafeStr() ?: obj?.get("id").asSafeStr()
                }
            }
        } ?: return@withContext TrackerImportResult(
            0,
            0,
            0,
            httpError?.let { "Bangumi HTTP $it" } ?: "Could not fetch Bangumi profile"
        )

        var offset = 0
        while (offset < 1000) {
            val dataArr = withBangumiImportRetry("collections offset=$offset") {
                NetworkPacer.withBangumiPacing {
                    val colReq = Request.Builder()
                        .url("https://api.bgm.tv/v0/users/$username/collections?limit=50&offset=$offset")
                        .header("Authorization", "Bearer $token")
                        .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                        .get()
                        .build()
                    bangumiImportClient.newCall(colReq).execute().use { resp ->
                        AppLogger.i("TrackerSync", "service=BANGUMI op=import request=collections offset=$offset responseHttp=${resp.code}")
                        if (!resp.isSuccessful) {
                            httpError = resp.code
                            AppLogger.w("TrackerSync", "service=BANGUMI op=import offset=$offset http=${resp.code}")
                            return@withBangumiPacing null
                        }
                        json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()?.get("data").asSafeArr()
                    }
                }
            } ?: break
            if (dataArr.isEmpty()) break

            onStatus("Bangumi: processing page ${offset / 50 + 1} (${dataArr.size} items)...")
            var processedOnPage = 0
            for (el in dataArr) {
                processedOnPage++
                if (processedOnPage == 1 || processedOnPage % 10 == 0) {
                    onStatus("Bangumi: page ${offset / 50 + 1}, item $processedOnPage of ${dataArr.size}...")
                }
                val obj = el.asSafeObj() ?: continue
                val subj = obj["subject"].asSafeObj() ?: continue
                val bgmId = (obj["subject_id"].asSafeLong() ?: subj["id"].asSafeLong()) ?: continue
                val title = subj["name_cn"].asSafeStr() ?: subj["name"].asSafeStr() ?: continue
                val native = subj["name"].asSafeStr()
                val cover = subj["images"].asSafeObj()?.get("large").asSafeStr()
                    ?: subj["images"].asSafeObj()?.get("common").asSafeStr().orEmpty()
                val resolvedType = when (obj["subject_type"].asSafeInt() ?: subj["type"].asSafeInt()) {
                    1 -> com.omnitrack.app.data.model.MediaType.MANGA
                    4 -> com.omnitrack.app.data.model.MediaType.GAME
                    else -> com.omnitrack.app.data.model.MediaType.ANIME
                }
                val status = when (obj["type"].asSafeInt()) {
                    2 -> com.omnitrack.app.data.model.TrackingStatus.COMPLETED
                    3 -> com.omnitrack.app.data.model.TrackingStatus.IN_PROGRESS
                    4 -> com.omnitrack.app.data.model.TrackingStatus.ON_HOLD
                    5 -> com.omnitrack.app.data.model.TrackingStatus.DROPPED
                    else -> com.omnitrack.app.data.model.TrackingStatus.PLAN_TO_TRACK
                }
                val progress = obj["ep_status"].asSafeInt()?.toDouble() ?: 0.0
                val total = subj["eps"].asSafeInt()?.takeIf { it > 0 }?.toDouble()
                val rating = obj["rate"].asSafeInt()?.takeIf { it > 0 }?.toFloat()
                val (outcome, savedId) = smartMergeIncomingItemWithId(
                    MediaItemEntity(
                        title = title,
                        nativeTitle = native.takeIf { it != title },
                        coverUrl = cover,
                        mediaType = resolvedType,
                        status = status,
                        currentProgress = progress,
                        totalProgress = total,
                        userRating = rating,
                        releaseYear = subj["date"].asSafeStr()?.take(4),
                        bangumiId = bgmId
                    )
                )
                when (outcome) {
                    TrackerSyncEngine.MergeOutcome.IMPORTED -> imported++
                    TrackerSyncEngine.MergeOutcome.UPDATED -> updated++
                    TrackerSyncEngine.MergeOutcome.SKIPPED -> skipped++
                }
                if (savedId > 0L && resolvedType == com.omnitrack.app.data.model.MediaType.ANIME && progress >= 1.0) {
                    val cap = progress.toInt().coerceAtMost(2000)
                    repository.markEpisodesWatchedAdditive(savedId, (1..cap).map { 1 to it })
                }
            }
            if (dataArr.size < 50) break
            offset += 50
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("TrackerSync", "service=BANGUMI op=import ex=${e.javaClass.simpleName}")
        return@withContext TrackerImportResult(imported, updated, skipped, "Bangumi import failed (${e.javaClass.simpleName})")
    }
    if (imported == 0 && updated == 0 && httpError != null) {
        return@withContext TrackerImportResult(0, 0, skipped, "Bangumi HTTP $httpError")
    }
    onStatus("Bangumi: imported $imported, updated $updated")
    TrackerImportResult(imported, updated, skipped)
}
