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

internal suspend fun TrackerSyncEngine.syncSingleItemFromNuvioReturnImpl(item: MediaItemEntity): String? = withContext(Dispatchers.IO) {
    if (item.id <= 0L) return@withContext null
    var tokens = tokenManager.tokens.firstOrNull() ?: return@withContext null
    var changedMessage: String? = null
    var traktToken = tokens.traktToken?.trim().orEmpty()
    val clientId = TrackerAccountVerifier.TRAKT_CLIENT_ID
    val isMovieLike = item.mediaType == MediaType.MOVIE ||
        (item.mediaType == MediaType.ANIME && (item.totalProgress ?: 0.0) == 1.0)

    if (traktToken.isNotBlank() && !PreferenceManager.isTrackerUnbound(item.id, "TRAKT") && (item.traktId != null || !item.imdbId.isNullOrBlank() || item.tmdbId != null)) {
        runCatching {
            suspend fun getTraktJson(path: String): String? {
                suspend fun executeOnce(tok: String): Pair<Int, String?> = NetworkPacer.withGeneralPacing {
                    val req = Request.Builder()
                        .url("https://api.trakt.tv/$path")
                        .header("Authorization", "Bearer $tok")
                        .header("trakt-api-version", "2")
                        .header("trakt-api-key", clientId)
                        .header("User-Agent", "OmniTrack/1.0 (Android)")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful || resp.code == 204) resp.code to null
                        else resp.code to resp.body?.string()
                    }
                }
                val (code, body) = executeOnce(traktToken)
                if ((code == 401 || code == 403)) {
                    val refreshed = TrackerAccountVerifier.refreshAccessToken("TRAKT", tokenManager, failedAccessToken = traktToken)
                    if (!refreshed.isNullOrBlank()) {
                        traktToken = refreshed
                        tokens = tokenManager.tokens.firstOrNull() ?: tokens
                        return executeOnce(traktToken).second
                    }
                }
                return body
            }

            // Resolve a Trakt-accepted show/movie path ID (traktId -> imdbId -> lookup via tmdbId)
            var traktPathId: String? = item.traktId?.toString()
                ?: item.imdbId?.trim()?.takeIf { it.startsWith("tt") }
            if (traktPathId == null && item.tmdbId != null) {
                val lookupType = if (isMovieLike) "movie" else "show"
                val searchBody = getTraktJson("search/tmdb/${item.tmdbId}?type=$lookupType")
                val arr = searchBody?.let { json.parseToJsonElement(it).asSafeArr() }
                val firstObj = arr?.firstOrNull()?.asSafeObj()
                val mediaObj = firstObj?.get(lookupType).asSafeObj()
                traktPathId = mediaObj?.get("ids").asSafeObj()?.get("trakt").asSafeLong()?.toString()
            }

            val liveItem = repository.getMediaByIdOnce(item.id) ?: item
            if (isMovieLike) {
                if (traktPathId != null) {
                    val histBody = getTraktJson("sync/history/movies/$traktPathId")
                    val histArr = histBody?.let { json.parseToJsonElement(it).asSafeArr() }
                    if (!histArr.isNullOrEmpty() && liveItem.status != TrackingStatus.COMPLETED) {
                        repository.updateMedia(
                            liveItem.copy(
                                status = TrackingStatus.COMPLETED,
                                currentProgress = 1.0,
                                totalProgress = if (liveItem.id > 0L && liveItem.id in PreferenceManager.cachedManualTotalProgressIds) liveItem.totalProgress else liveItem.totalProgress ?: 1.0,
                                finishedAtMs = liveItem.finishedAtMs ?: System.currentTimeMillis(),
                                lastUpdated = System.currentTimeMillis()
                            )
                        )
                        changedMessage = "Marked watched from Trakt"
                    }
                }
                if (changedMessage == null && liveItem.status != TrackingStatus.COMPLETED) {
                    val pbBody = getTraktJson("sync/playback/movies")
                    val pbArr = pbBody?.let { json.parseToJsonElement(it).asSafeArr() }
                    val matchedPb = pbArr?.firstOrNull { el ->
                        val o = el.asSafeObj() ?: return@firstOrNull false
                        val progress = (o["progress"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull() ?: 0f
                        val ids = o["movie"].asSafeObj()?.get("ids").asSafeObj() ?: return@firstOrNull false
                        val idMatch = (liveItem.traktId != null && ids["trakt"].asSafeLong() == liveItem.traktId) ||
                            (liveItem.tmdbId != null && ids["tmdb"].asSafeLong() == liveItem.tmdbId) ||
                            (!liveItem.imdbId.isNullOrBlank() && ids["imdb"].asSafeStr().equals(liveItem.imdbId, ignoreCase = true))
                        idMatch && progress >= 3f
                    }?.asSafeObj()
                    if (matchedPb != null) {
                        val pct = (matchedPb["progress"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()?.toInt() ?: 0
                        if (liveItem.status != TrackingStatus.IN_PROGRESS) {
                            repository.updateMedia(
                                liveItem.copy(
                                    status = TrackingStatus.IN_PROGRESS,
                                    startedAtMs = liveItem.startedAtMs ?: System.currentTimeMillis(),
                                    lastUpdated = System.currentTimeMillis()
                                )
                            )
                        }
                        changedMessage = "Paused at $pct% on Trakt"
                    }
                }
            } else {
                if (traktPathId != null) {
                    val beforeWatched = repository.getAllEpisodeProgressOnce(liveItem.id)
                        .filter { it.isWatched }
                        .map { it.seasonNumber to it.episodeNumber }
                        .toSet()
                    val progBody = getTraktJson("shows/$traktPathId/progress/watched?hidden=false&specials=false")
                    val progObj = progBody?.let { json.parseToJsonElement(it).asSafeObj() }
                    if (progObj != null) {
                        val watchedPairs = mutableListOf<Pair<Int, Int>>()
                        progObj["seasons"].asSafeArr()?.forEach { sEl ->
                            val sObj = sEl.asSafeObj() ?: return@forEach
                            val sNum = sObj["number"].asSafeInt() ?: return@forEach
                            if (sNum < 0) return@forEach
                            sObj["episodes"].asSafeArr()?.forEach { epEl ->
                                val epObj = epEl.asSafeObj() ?: return@forEach
                                val completed = (epObj["completed"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() == true
                                val epNum = epObj["number"].asSafeInt() ?: return@forEach
                                if (completed && epNum > 0) watchedPairs.add(sNum to epNum)
                            }
                        }
                        if (watchedPairs.isNotEmpty()) {
                            val newlyWatchedCount = watchedPairs.count { it !in beforeWatched }
                            repository.markEpisodesWatchedAdditive(liveItem.id, watchedPairs)
                            val completedCount = maxOf(
                                progObj["completed"].asSafeInt()?.toDouble() ?: 0.0,
                                (beforeWatched + watchedPairs).size.toDouble()
                            )
                            val airedCount = progObj["aired"].asSafeInt()?.takeIf { it > 0 }?.toDouble()
                            if (newlyWatchedCount > 0 || completedCount > liveItem.currentProgress) {
                                val nextStatus = when {
                                    airedCount != null && completedCount >= airedCount -> TrackingStatus.COMPLETED
                                    liveItem.status == TrackingStatus.PLAN_TO_TRACK || liveItem.status == TrackingStatus.ON_HOLD -> TrackingStatus.IN_PROGRESS
                                    else -> liveItem.status
                                }
                                repository.updateMedia(
                                    liveItem.copy(
                                        currentProgress = maxOf(liveItem.currentProgress, completedCount),
                                        totalProgress = if (liveItem.id > 0L && liveItem.id in PreferenceManager.cachedManualTotalProgressIds) liveItem.totalProgress else liveItem.totalProgress ?: airedCount,
                                        status = nextStatus,
                                        startedAtMs = liveItem.startedAtMs ?: System.currentTimeMillis(),
                                        lastUpdated = System.currentTimeMillis()
                                    )
                                )
                                changedMessage = "Synced progress from Trakt"
                            }
                        }
                    }
                }
                if (changedMessage == null && liveItem.status != TrackingStatus.COMPLETED) {
                    val pbBody = getTraktJson("sync/playback/episodes")
                    val pbArr = pbBody?.let { json.parseToJsonElement(it).asSafeArr() }
                    val matchedPb = pbArr?.firstOrNull { el ->
                        val o = el.asSafeObj() ?: return@firstOrNull false
                        val progress = (o["progress"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull() ?: 0f
                        val ids = o["show"].asSafeObj()?.get("ids").asSafeObj() ?: return@firstOrNull false
                        val idMatch = (liveItem.traktId != null && ids["trakt"].asSafeLong() == liveItem.traktId) ||
                            (liveItem.tmdbId != null && ids["tmdb"].asSafeLong() == liveItem.tmdbId) ||
                            (!liveItem.imdbId.isNullOrBlank() && ids["imdb"].asSafeStr().equals(liveItem.imdbId, ignoreCase = true))
                        idMatch && progress >= 3f
                    }?.asSafeObj()
                    if (matchedPb != null) {
                        val pct = (matchedPb["progress"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()?.toInt() ?: 0
                        val epObj = matchedPb["episode"].asSafeObj()
                        val sNum = epObj?.get("season").asSafeInt()
                        val eNum = epObj?.get("number").asSafeInt()
                        if (liveItem.status != TrackingStatus.IN_PROGRESS) {
                            repository.updateMedia(
                                liveItem.copy(
                                    status = TrackingStatus.IN_PROGRESS,
                                    startedAtMs = liveItem.startedAtMs ?: System.currentTimeMillis(),
                                    lastUpdated = System.currentTimeMillis()
                                )
                            )
                        }
                        changedMessage = if (sNum != null && eNum != null) {
                            "Paused at S${sNum}E${eNum} ($pct%) on Trakt"
                        } else {
                            "Paused at $pct% on Trakt"
                        }
                    }
                }
            }
        }
    }

    if (!traktToken.isNullOrBlank()) {
        val traktRatingMsg = pullTraktRatingsForItem(item)
        if (changedMessage == null && traktRatingMsg != null) {
            changedMessage = traktRatingMsg
        }
    }

    // 2. Authenticated SIMKL Return Sync (/sync/all-items/{type}?extended=full)
    val simklToken = tokens.simklToken?.trim().orEmpty()
    if (changedMessage == null && simklToken.isNotBlank() &&
        (item.simklId != null || !item.imdbId.isNullOrBlank() || item.tmdbId != null || item.malId != null)
    ) {
        runCatching {
            val seg = when {
                isMovieLike -> "movies"
                item.mediaType == MediaType.ANIME -> "anime"
                else -> "shows"
            }
            val simklBody = NetworkPacer.withGeneralPacing {
                val req = Request.Builder()
                    .url("https://api.simkl.com/sync/all-items/$seg?extended=full")
                    .header("Authorization", "Bearer $simklToken")
                    .header("simkl-api-key", TrackerAccountVerifier.SIMKL_CLIENT_ID)
                    .header("User-Agent", "OmniTrack/1.0 (Android)")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            }
            val root = simklBody?.let { json.parseToJsonElement(it).asSafeObj() }
            val arr = root?.get(seg).asSafeArr()
            val liveItem = repository.getMediaByIdOnce(item.id) ?: item
            val mediaField = if (isMovieLike) "movie" else "show"
            val matchedEntry = arr?.firstOrNull { el ->
                val o = el.asSafeObj() ?: return@firstOrNull false
                val ids = o[mediaField].asSafeObj()?.get("ids").asSafeObj() ?: return@firstOrNull false
                (liveItem.simklId != null && ids["simkl"].asSafeLong() == liveItem.simklId) ||
                    (liveItem.tmdbId != null && ids["tmdb"].asSafeLong() == liveItem.tmdbId) ||
                    (!liveItem.imdbId.isNullOrBlank() && ids["imdb"].asSafeStr().equals(liveItem.imdbId, ignoreCase = true)) ||
                    (liveItem.malId != null && ids["mal"].asSafeLong() == liveItem.malId)
            }?.asSafeObj()

            if (matchedEntry != null) {
                val remoteStatusStr = matchedEntry["status"].asSafeStr()?.lowercase().orEmpty()
                val mappedStatus = when (remoteStatusStr) {
                    "completed" -> TrackingStatus.COMPLETED
                    "watching" -> TrackingStatus.IN_PROGRESS
                    "hold" -> TrackingStatus.ON_HOLD
                    "dropped" -> TrackingStatus.DROPPED
                    "plantowatch" -> TrackingStatus.PLAN_TO_TRACK
                    else -> liveItem.status
                }
                if (isMovieLike) {
                    if (mappedStatus == TrackingStatus.COMPLETED && liveItem.status != TrackingStatus.COMPLETED) {
                        repository.updateMedia(
                            liveItem.copy(
                                status = TrackingStatus.COMPLETED,
                                currentProgress = 1.0,
                                totalProgress = if (liveItem.id > 0L && liveItem.id in PreferenceManager.cachedManualTotalProgressIds) liveItem.totalProgress else liveItem.totalProgress ?: 1.0,
                                finishedAtMs = liveItem.finishedAtMs ?: System.currentTimeMillis(),
                                lastUpdated = System.currentTimeMillis()
                            )
                        )
                        changedMessage = "Synced progress from SIMKL"
                    }
                } else {
                    val beforeWatched = repository.getAllEpisodeProgressOnce(liveItem.id)
                        .filter { it.isWatched }
                        .map { it.seasonNumber to it.episodeNumber }
                        .toSet()
                    val watchedPairs = mutableListOf<Pair<Int, Int>>()
                    matchedEntry["seasons"].asSafeArr()?.forEach { sEl ->
                        val sObj = sEl.asSafeObj() ?: return@forEach
                        val sNum = sObj["number"].asSafeInt() ?: 1
                        sObj["episodes"].asSafeArr()?.forEach { epEl ->
                            val epNum = epEl.asSafeObj()?.get("number").asSafeInt() ?: return@forEach
                            if (epNum > 0) watchedPairs.add(sNum to epNum)
                        }
                    }
                    val watchedCount = maxOf(
                        matchedEntry["watched_episodes_count"].asSafeInt() ?: 0,
                        watchedPairs.size
                    ).toDouble()
                    val newlyWatched = watchedPairs.count { it !in beforeWatched }
                    if (watchedPairs.isNotEmpty()) {
                        repository.markEpisodesWatchedAdditive(liveItem.id, watchedPairs)
                    }
                    if (newlyWatched > 0 || watchedCount > liveItem.currentProgress || mappedStatus != liveItem.status) {
                        repository.updateMedia(
                            liveItem.copy(
                                status = mappedStatus,
                                currentProgress = maxOf(liveItem.currentProgress, watchedCount),
                                startedAtMs = liveItem.startedAtMs ?: System.currentTimeMillis(),
                                lastUpdated = System.currentTimeMillis()
                            )
                        )
                        changedMessage = "Synced progress from SIMKL"
                    }
                }
            }
        }
    }

    // 3. MDBList Return Sync (watched, half-watched playback, and per-episode user ratings)
    val mdbAuth = resolveMdblistAuth(tokens)
    if (!mdbAuth.isNullOrBlank() &&
        (!item.imdbId.isNullOrBlank() || item.tmdbId != null)
    ) {
        val mdbMsg = syncSingleItemFromMdblist(item, mdbAuth, isMovieLike)
        if (changedMessage == null && !mdbMsg.isNullOrBlank()) {
            changedMessage = mdbMsg
        }
    }

    changedMessage
}

internal fun TrackerSyncEngine.mdblistIdsObject(item: MediaItemEntity): JsonObject? {
    val cleanImdb = item.imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }
    val tmdb = item.tmdbId?.takeIf { it > 0L }
    if (cleanImdb == null && tmdb == null) return null
    return buildJsonObject {
        cleanImdb?.let { put("imdb", it) }
        tmdb?.let { put("tmdb", it) }
    }
}

internal fun TrackerSyncEngine.mdblistMatchesItem(idsOrParent: JsonObject?, item: MediaItemEntity): Boolean {
    if (idsOrParent == null) return false
    val idsObj = idsOrParent["ids"]?.asSafeObj() ?: idsOrParent
    val rImdb = idsObj["imdb"].asSafeStr() ?: idsObj["imdbid"].asSafeStr()
    val rTmdb = idsObj["tmdb"].asSafeLong() ?: idsObj["tmdbid"].asSafeLong()
    return (!item.imdbId.isNullOrBlank() && !rImdb.isNullOrBlank() && rImdb.equals(item.imdbId.trim(), ignoreCase = true)) ||
        (item.tmdbId != null && rTmdb != null && rTmdb == item.tmdbId)
}

internal fun TrackerSyncEngine.snapMdblistRating(rating: Float): Double =
    (kotlin.math.round(rating.toDouble() * 2.0) / 2.0).coerceIn(0.5, 10.0)

internal fun TrackerSyncEngine.mdblistHasWriteFailure(body: String?): Boolean {
    if (body.isNullOrBlank()) return false
    val payload = runCatching { json.parseToJsonElement(body).asSafeObj() }.getOrNull() ?: return false
    val notFoundCount = payload["not_found"]?.asSafeObj()?.values.orEmpty().sumOf { v ->
        when (v) {
            is JsonArray -> v.size
            is JsonPrimitive -> v.contentOrNull?.toIntOrNull() ?: 0
            else -> 0
        }
    }
    val errCount = payload["errors"]?.asSafeArr()?.size ?: 0
    return notFoundCount > 0 || errCount > 0
}

internal fun TrackerSyncEngine.resolveMdblistAuth(tokens: TrackerTokens? = null): String? {
    val oauth = tokens?.mdblistToken?.trim()?.takeIf { it.isNotBlank() }
        ?: com.omnitrack.app.data.preferences.PreferenceManager.cachedMdblistAccessToken.trim().takeIf { it.isNotBlank() }
    if (oauth != null) return "bearer:$oauth"
    if (!com.omnitrack.app.data.preferences.PreferenceManager.cachedMdblistTrackerEnabled) return null
    return com.omnitrack.app.data.preferences.PreferenceManager.cachedMdblistApiKey.trim().takeIf { it.isNotBlank() }
}

internal fun TrackerSyncEngine.isMdblistSyncReady(tokens: TrackerTokens? = null): Boolean =
    !resolveMdblistAuth(tokens).isNullOrBlank()

internal suspend fun TrackerSyncEngine.mdblistGet(path: String, auth: String): String? = NetworkPacer.withGeneralPacing {
    suspend fun executeOnce(activeAuth: String): Pair<Int, String?> {
        val isBearer = activeAuth.startsWith("bearer:")
        val builder = Request.Builder()
            .header("Accept", "application/json")
            .header("User-Agent", "OmniTrack/1.0 (Android)")
        val req = if (isBearer) {
            builder
                .url("https://api.mdblist.com$path")
                .header("Authorization", "Bearer ${activeAuth.removePrefix("bearer:")}")
                .get()
                .build()
        } else {
            val sep = if (path.contains('?')) "&" else "?"
            val encoded = java.net.URLEncoder.encode(activeAuth.trim(), "UTF-8")
            builder
                .url("https://api.mdblist.com$path${sep}apikey=$encoded")
                .get()
                .build()
        }
        return client.newCall(req).execute().use { resp ->
            resp.code to if (resp.isSuccessful) resp.body?.string() else null
        }
    }
    try {
        val (code, body) = executeOnce(auth)
        if (code == 401 && auth.startsWith("bearer:")) {
            val refreshed = TrackerAccountVerifier.refreshAccessToken(
                "MDBLIST",
                tokenManager,
                failedAccessToken = auth.removePrefix("bearer:")
            )
            if (!refreshed.isNullOrBlank()) {
                return@withGeneralPacing executeOnce("bearer:$refreshed").second
            }
        }
        body
    } catch (_: Exception) {
        null
    }
}

internal fun TrackerSyncEngine.invalidateMdblistReadCaches() {
    mdblistReadCache.clear()
}

internal suspend fun TrackerSyncEngine.mdblistGetPaginated(path: String, apiKey: String, maxPages: Int = 25, forceRefresh: Boolean = false): List<JsonObject> {
    val cacheKey = "${path}_${apiKey.trim().hashCode()}"
    val now = System.currentTimeMillis()
    if (!forceRefresh) {
        mdblistReadCache[cacheKey]?.let { (ts, cachedPages) ->
            if (now - ts < 60_000L) return cachedPages
        }
    }
    val pages = mutableListOf<JsonObject>()
    var nextCursor: String? = null
    var nextOffset: Int? = null
    val visited = mutableSetOf<String>()
    repeat(maxPages) { pageIdx ->
        val queryParts = mutableListOf("limit=1000")
        if (nextCursor != null) {
            queryParts += "cursor=${java.net.URLEncoder.encode(nextCursor, "UTF-8")}"
        } else if (nextOffset != null) {
            queryParts += "offset=$nextOffset"
        }
        val fullPath = if (path.contains('?')) "$path&${queryParts.joinToString("&")}" else "$path?${queryParts.joinToString("&")}"
        if (!visited.add(fullPath)) {
            if (pages.isNotEmpty()) mdblistReadCache[cacheKey] = System.currentTimeMillis() to pages
            return pages
        }
        val body = mdblistGet(fullPath, apiKey) ?: run {
            if (pages.isNotEmpty()) mdblistReadCache[cacheKey] = System.currentTimeMillis() to pages
            return pages
        }
        val obj = runCatching { json.parseToJsonElement(body).asSafeObj() }.getOrNull() ?: run {
            if (pages.isNotEmpty()) mdblistReadCache[cacheKey] = System.currentTimeMillis() to pages
            return pages
        }
        pages.add(obj)
        val pagination = obj["pagination"]?.asSafeObj() ?: run {
            mdblistReadCache[cacheKey] = System.currentTimeMillis() to pages
            return pages
        }
        val cursor = pagination["next_cursor"].asSafeStr()?.takeIf { it.isNotBlank() }
        if (cursor != null) {
            nextCursor = cursor
            nextOffset = null
            return@repeat
        }
        val hasMore = pagination["has_more"]?.let { (it as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() }
        val offset = pagination["offset"].asSafeInt()
        val limit = pagination["limit"].asSafeInt() ?: 1000
        val total = pagination["total"].asSafeInt()
        val computedNext = when {
            hasMore == false -> null
            offset != null && total != null && offset + limit < total -> offset + limit
            hasMore == true -> (offset ?: (pageIdx * limit)) + limit
            else -> null
        }
        if (computedNext == null) {
            mdblistReadCache[cacheKey] = System.currentTimeMillis() to pages
            return pages
        }
        nextOffset = computedNext
        nextCursor = null
    }
    if (pages.isNotEmpty()) mdblistReadCache[cacheKey] = System.currentTimeMillis() to pages
    return pages
}

internal suspend fun TrackerSyncEngine.mdblistPost(path: String, payload: String, auth: String): Triple<Boolean, Int?, String?> = NetworkPacer.withGeneralPacing {
    fun executeOnce(activeAuth: String): Triple<Boolean, Int?, String?> {
        val isBearer = activeAuth.startsWith("bearer:")
        val builder = Request.Builder()
            .header("Accept", "application/json")
            .header("User-Agent", "OmniTrack/1.0 (Android)")
            .header("Content-Type", "application/json")
        val req = if (isBearer) {
            builder
                .url("https://api.mdblist.com$path")
                .header("Authorization", "Bearer ${activeAuth.removePrefix("bearer:")}")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
        } else {
            val sep = if (path.contains('?')) "&" else "?"
            val encoded = java.net.URLEncoder.encode(activeAuth.trim(), "UTF-8")
            builder
                .url("https://api.mdblist.com$path${sep}apikey=$encoded")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
        }
        return client.newCall(req).execute().use { resp ->
            Triple(resp.isSuccessful, resp.code, resp.body?.string())
        }
    }
    try {
        val first = executeOnce(auth)
        if (first.second == 401 && auth.startsWith("bearer:")) {
            val refreshed = TrackerAccountVerifier.refreshAccessToken(
                "MDBLIST",
                tokenManager,
                failedAccessToken = auth.removePrefix("bearer:")
            )
            if (!refreshed.isNullOrBlank()) {
                return@withGeneralPacing executeOnce("bearer:$refreshed")
            }
        }
        first
    } catch (_: Exception) {
        Triple(false, null, null)
    }
}

internal suspend fun TrackerSyncEngine.pushEpisodeRatingToMdblistImpl(
    item: MediaItemEntity,
    seasonNumber: Int,
    episodeNumber: Int,
    rating: Float?
): Boolean = withContext(Dispatchers.IO) {
    val apiKey = resolveMdblistAuth() ?: return@withContext false
    val ids = mdblistIdsObject(item) ?: return@withContext false
    val snapped = rating?.takeIf { it > 0f }?.let { snapMdblistRating(it) }
    fun buildPayload(value: Double?): String = buildJsonObject {
        put("shows", buildJsonArray {
            add(buildJsonObject {
                put("ids", ids)
                put("seasons", buildJsonArray {
                    add(buildJsonObject {
                        put("number", seasonNumber)
                        put("episodes", buildJsonArray {
                            add(buildJsonObject {
                                put("number", episodeNumber)
                                if (value != null) putMdblistRating(value)
                            })
                        })
                    })
                })
            })
        })
    }.toString()
    val endpoint = if (snapped == null) "/sync/ratings/remove" else "/sync/ratings"
    val (ok, _, body) = mdblistPost(endpoint, buildPayload(snapped), apiKey)
    if (ok && !mdblistHasWriteFailure(body)) {
        invalidateMdblistReadCaches()
        return@withContext true
    }
    if (snapped != null && snapped % 1.0 != 0.0) {
        val fallbackInt = kotlin.math.round(snapped).coerceIn(1.0, 10.0)
        val (ok2, _, body2) = mdblistPost(endpoint, buildPayload(fallbackInt), apiKey)
        if (ok2 && !mdblistHasWriteFailure(body2)) {
            invalidateMdblistReadCaches()
            return@withContext true
        }
    }
    false
}

internal suspend fun TrackerSyncEngine.pushMdblist(item: MediaItemEntity, apiKey: String): TrackerSyncOutcome {
    val cleanKey = apiKey.trim()
    if (cleanKey.isBlank()) return TrackerSyncOutcome("MDBLIST", false, null, "MDBList API key not configured")
    val ids = mdblistIdsObject(item)
        ?: return TrackerSyncOutcome("MDBLIST", false, null, "IMDb or TMDb ID required for MDBList")
    val isMovieLike = item.mediaType == MediaType.MOVIE ||
        (item.mediaType == MediaType.ANIME && (item.totalProgress ?: 0.0) == 1.0)
    val arrayKey = if (isMovieLike) "movies" else "shows"

    var lastCode: Int? = 200
    if (item.status == TrackingStatus.PLAN_TO_TRACK) {
        val payload = buildJsonObject {
            put(arrayKey, buildJsonArray { add(buildJsonObject { put("ids", ids) }) })
        }.toString()
        val (ok, code, _) = mdblistPost("/watchlist/items/add", payload, cleanKey)
        lastCode = code
        if (!ok) return TrackerSyncOutcome("MDBLIST", false, code, "MDBList watchlist push failed")
    } else if (item.status == TrackingStatus.COMPLETED || item.status == TrackingStatus.IN_PROGRESS) {
        val payload = if (isMovieLike) {
            buildJsonObject {
                put("movies", buildJsonArray { add(buildJsonObject { put("ids", ids) }) })
            }.toString()
        } else {
            val watchedEps = repository.getAllEpisodeProgressOnce(item.id).filter { it.isWatched }
            if (watchedEps.isNotEmpty()) {
                val bySeason = watchedEps.groupBy { it.seasonNumber }
                buildJsonObject {
                    put("shows", buildJsonArray {
                        add(buildJsonObject {
                            put("ids", ids)
                            put("seasons", buildJsonArray {
                                bySeason.forEach { (sNum, eps) ->
                                    add(buildJsonObject {
                                        put("number", sNum)
                                        put("episodes", buildJsonArray {
                                            eps.forEach { ep -> add(buildJsonObject { put("number", ep.episodeNumber) }) }
                                        })
                                    })
                                }
                            })
                        })
                    })
                }.toString()
            } else if (item.status == TrackingStatus.COMPLETED) {
                buildJsonObject {
                    put("shows", buildJsonArray { add(buildJsonObject { put("ids", ids) }) })
                }.toString()
            } else null
        }
        if (payload != null) {
            val (ok, code, _) = mdblistPost("/sync/watched", payload, cleanKey)
            lastCode = code
            if (!ok) return TrackerSyncOutcome("MDBLIST", false, code, "MDBList watched push failed")
        }
    }

    val snappedRating = item.userRating?.takeIf { it > 0f }?.let { snapMdblistRating(it) }
    if (snappedRating != null) {
        fun ratingJson(v: Double): String = buildJsonObject {
            put(arrayKey, buildJsonArray {
                add(buildJsonObject {
                    put("ids", ids)
                    putMdblistRating(v)
                })
            })
        }.toString()
        val (ok, _, body) = mdblistPost("/sync/ratings", ratingJson(snappedRating), cleanKey)
        if ((!ok || mdblistHasWriteFailure(body)) && snappedRating % 1.0 != 0.0) {
            val fallbackInt = kotlin.math.round(snappedRating).coerceIn(1.0, 10.0)
            mdblistPost("/sync/ratings", ratingJson(fallbackInt), cleanKey)
        }
    }
    invalidateMdblistReadCaches()
    return TrackerSyncOutcome("MDBLIST", true, lastCode, "Synced to MDBList")
}

internal fun TrackerSyncEngine.extractMdblistRatingFloat(row: JsonObject, inner: JsonObject? = null): Float? {
    return (row["rating_precise"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()?.takeIf { it in 0.1f..10f }
        ?: (row["rating"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()?.takeIf { it in 0.1f..10f }
        ?: (inner?.get("rating_precise") as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()?.takeIf { it in 0.1f..10f }
        ?: (inner?.get("rating") as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()?.takeIf { it in 0.1f..10f }
}
