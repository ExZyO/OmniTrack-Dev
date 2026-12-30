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

internal suspend fun TrackerSyncEngine.enqueueProgressUpdateImpl(
    item: MediaItemEntity,
    newProgress: Double
) = withContext(Dispatchers.IO) {
    if (!PreferenceManager.cachedTrackerAutoPushEnabled) return@withContext
    if (item.isCustomEntry &&
        item.anilistId == null &&
        item.malId == null &&
        item.traktId == null &&
        item.simklId == null &&
        item.bangumiId == null &&
        item.vndbId == null &&
        item.tmdbId == null &&
        item.hardcoverId.isNullOrBlank()
    ) {
        return@withContext
    }

    val tokens = tokenManager.tokens.firstOrNull() ?: return@withContext

    suspend fun enqueueCoalesced(trackerType: String) {
        syncQueueDao.deletePendingFor(item.id, trackerType)
        syncQueueDao.enqueue(
            SyncQueueEntity(
                mediaId = item.id,
                trackerType = trackerType,
                action = "PROGRESS",
                progressValue = newProgress
            )
        )
    }

    if (item.anilistId != null && !tokens.anilistToken.isNullOrBlank() && !PreferenceManager.isTrackerUnbound(item.id, "ANILIST")) enqueueCoalesced("ANILIST")
    if (item.malId != null && !tokens.malToken.isNullOrBlank() && !PreferenceManager.isTrackerUnbound(item.id, "MAL")) enqueueCoalesced("MAL")
    if (!tokens.traktToken.isNullOrBlank() && !PreferenceManager.isTrackerUnbound(item.id, "TRAKT") && (item.traktId != null || (item.tmdbId != null && (item.mediaType == MediaType.MOVIE || item.mediaType == MediaType.SHOW)))) {
        enqueueCoalesced("TRAKT")
    }
    if (!tokens.simklToken.isNullOrBlank() && !PreferenceManager.isTrackerUnbound(item.id, "SIMKL") && (item.simklId != null || item.tmdbId != null || item.malId != null)) {
        enqueueCoalesced("SIMKL")
    }
    if (item.bangumiId != null && !tokens.bangumiToken.isNullOrBlank() && !PreferenceManager.isTrackerUnbound(item.id, "BANGUMI")) enqueueCoalesced("BANGUMI")
    if (!item.vndbId.isNullOrBlank() && !tokens.vndbToken.isNullOrBlank() && !PreferenceManager.isTrackerUnbound(item.id, "VNDB")) enqueueCoalesced("VNDB")
    if (item.tmdbId != null && !tokens.tmdbToken.isNullOrBlank() && !tokens.tmdbSessionId.isNullOrBlank() && !PreferenceManager.isTrackerUnbound(item.id, "TMDB")) enqueueCoalesced("TMDB")
    if (!item.hardcoverId.isNullOrBlank() && !tokens.hardcoverToken.isNullOrBlank() && !PreferenceManager.isTrackerUnbound(item.id, "HARDCOVER")) enqueueCoalesced("HARDCOVER")
}

/**
 * Enqueues a coalesced full sync (status, rating, progress, notes, dates) for specific failed
 * trackers (or all signed-in bound trackers) so offline/transient errors retry automatically
 * once connectivity returns.
 */

internal suspend fun TrackerSyncEngine.enqueueFullSyncImpl(
    item: MediaItemEntity,
    specificTrackerKeys: Collection<String>? = null
) = withContext(Dispatchers.IO) {
    if (item.id <= 0L) return@withContext
    val tokens = tokenManager.tokens.firstOrNull() ?: return@withContext
    val filter = specificTrackerKeys?.map { it.trim().uppercase() }?.toSet()

    suspend fun enqueueCoalesced(trackerType: String) {
        if (filter != null && trackerType !in filter) return
        if (PreferenceManager.isTrackerUnbound(item.id, trackerType)) return
        syncQueueDao.deletePendingFor(item.id, trackerType)
        syncQueueDao.enqueue(
            SyncQueueEntity(
                mediaId = item.id,
                trackerType = trackerType,
                action = "FULL_SYNC",
                progressValue = item.currentProgress
            )
        )
    }

    if (item.anilistId != null && !tokens.anilistToken.isNullOrBlank()) enqueueCoalesced("ANILIST")
    if (item.malId != null && !tokens.malToken.isNullOrBlank()) enqueueCoalesced("MAL")
    if (!tokens.traktToken.isNullOrBlank() && (item.traktId != null || (item.tmdbId != null && (item.mediaType == MediaType.MOVIE || item.mediaType == MediaType.SHOW)))) {
        enqueueCoalesced("TRAKT")
    }
    if (!tokens.simklToken.isNullOrBlank() && (item.simklId != null || item.tmdbId != null || item.malId != null)) {
        enqueueCoalesced("SIMKL")
    }
    if (isMdblistSyncReady(tokens) &&
        (item.mediaType == MediaType.MOVIE || item.mediaType == MediaType.SHOW || item.mediaType == MediaType.ANIME) &&
        (!item.imdbId.isNullOrBlank() || item.tmdbId != null)
    ) {
        enqueueCoalesced("MDBLIST")
    }
    if (item.bangumiId != null && !tokens.bangumiToken.isNullOrBlank()) enqueueCoalesced("BANGUMI")
    if (!item.vndbId.isNullOrBlank() && !tokens.vndbToken.isNullOrBlank()) enqueueCoalesced("VNDB")
    if (item.tmdbId != null && !tokens.tmdbToken.isNullOrBlank() && !tokens.tmdbSessionId.isNullOrBlank()) enqueueCoalesced("TMDB")
    if (!item.hardcoverId.isNullOrBlank() && !tokens.hardcoverToken.isNullOrBlank()) enqueueCoalesced("HARDCOVER")
}

internal suspend fun TrackerSyncEngine.pushSingleEpisodeWatchedImpl(
    item: MediaItemEntity,
    seasonNumber: Int,
    episodeNumber: Int,
    isWatched: Boolean,
    isContiguous: Boolean,
    newSequentialProgress: Double
) = withContext(Dispatchers.IO) {
    if (!PreferenceManager.cachedTrackerAutoPushEnabled) return@withContext
    val tokens = tokenManager.tokens.firstOrNull() ?: return@withContext
    val jsonMediaType = "application/json".toMediaType()
    val sNum = seasonNumber.coerceAtLeast(1)

    // 1. Trakt (per-episode history add/remove)
    val traktToken = tokens.traktToken
    if (!traktToken.isNullOrBlank() && !PreferenceManager.isTrackerUnbound(item.id, "TRAKT") && item.mediaType != MediaType.MOVIE &&
        (item.traktId != null || item.tmdbId != null || !item.imdbId.isNullOrBlank())
    ) {
        runCatching {
            val idObj = buildJsonObject {
                item.traktId?.let { put("trakt", it.toInt()) }
                item.tmdbId?.let { put("tmdb", it.toInt()) }
                item.imdbId?.takeIf { it.isNotBlank() }?.let { put("imdb", it) }
            }
            val payload = buildJsonObject {
                put("shows", buildJsonArray {
                    add(buildJsonObject {
                        put("ids", idObj)
                        put("seasons", buildJsonArray {
                            add(buildJsonObject {
                                put("number", sNum)
                                put("episodes", buildJsonArray {
                                    add(buildJsonObject { put("number", episodeNumber) })
                                })
                            })
                        })
                    })
                })
            }
            val epPath = if (isWatched) "sync/history" else "sync/history/remove"
            val req = Request.Builder()
                .url("https://api.trakt.tv/$epPath")
                .header("Authorization", "Bearer $traktToken")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", TrackerAccountVerifier.TRAKT_CLIENT_ID)
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { resp ->
                AppLogger.i("TrackerSync", "Single-ep TRAKT S${sNum}E${episodeNumber} watched=$isWatched http=${resp.code}")
            }
        }
    }

    // 2. SIMKL (per-episode history add/remove)
    val simklToken = tokens.simklToken
    if (!simklToken.isNullOrBlank() && !PreferenceManager.isTrackerUnbound(item.id, "SIMKL") && item.mediaType != MediaType.MOVIE &&
        (item.simklId != null || item.tmdbId != null || item.malId != null || !item.imdbId.isNullOrBlank())
    ) {
        runCatching {
            val idObj = buildJsonObject {
                item.simklId?.let { put("simkl", it.toInt()) }
                item.tmdbId?.let { put("tmdb", it.toInt()) }
                item.malId?.let { put("mal", it.toInt()) }
                item.anilistId?.let { put("anilist", it.toInt()) }
                item.imdbId?.takeIf { it.isNotBlank() }?.let { put("imdb", it) }
            }
            val payload = buildJsonObject {
                put("shows", buildJsonArray {
                    add(buildJsonObject {
                        put("ids", idObj)
                        if (item.mediaType == MediaType.ANIME && sNum == 1) {
                            put("episodes", buildJsonArray {
                                add(buildJsonObject { put("number", episodeNumber) })
                            })
                        } else {
                            put("seasons", buildJsonArray {
                                add(buildJsonObject {
                                    put("number", sNum)
                                    put("episodes", buildJsonArray {
                                        add(buildJsonObject { put("number", episodeNumber) })
                                    })
                                })
                            })
                        }
                    })
                })
            }
            val url = if (isWatched) "https://api.simkl.com/sync/history" else "https://api.simkl.com/sync/history/remove"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $simklToken")
                .header("simkl-api-key", TrackerAccountVerifier.SIMKL_CLIENT_ID)
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { resp ->
                AppLogger.i("TrackerSync", "Single-ep SIMKL S${sNum}E${episodeNumber} watched=$isWatched http=${resp.code}")
            }
        }
    }

    // 3. MDBList (per-episode watched when marked watched)
    val mdbKey = PreferenceManager.cachedMdblistApiKey.trim()
    if (isWatched && mdbKey.isNotBlank() && !PreferenceManager.isTrackerUnbound(item.id, "MDBLIST") && item.mediaType != MediaType.MOVIE) {
        val ids = mdblistIdsObject(item)
        if (ids != null) {
            runCatching {
                val payload = buildJsonObject {
                    put("shows", buildJsonArray {
                        add(buildJsonObject {
                            put("ids", ids)
                            put("seasons", buildJsonArray {
                                add(buildJsonObject {
                                    put("number", sNum)
                                    put("episodes", buildJsonArray {
                                        add(buildJsonObject { put("number", episodeNumber) })
                                    })
                                })
                            })
                        })
                    })
                }.toString()
                mdblistPost("/sync/watched", payload, mdbKey)
            }
        }
    }

    // 4. Bangumi (per-episode PATCH for Anime/Show)
    val bgmToken = tokens.bangumiToken
    val bgmId = item.bangumiId
    if (!bgmToken.isNullOrBlank() && bgmId != null && !PreferenceManager.isTrackerUnbound(item.id, "BANGUMI") &&
        (item.mediaType == MediaType.ANIME || item.mediaType == MediaType.SHOW)
    ) {
        runCatching {
            val epGetReq = Request.Builder()
                .url("https://api.bgm.tv/v0/users/-/collections/$bgmId/episodes?limit=100")
                .header("Authorization", "Bearer $bgmToken")
                .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                .header("Accept", "application/json")
                .get()
                .build()
            val targetEpId = client.newCall(epGetReq).execute().use { epResp ->
                if (!epResp.isSuccessful) null
                else {
                    val rootObj = json.parseToJsonElement(epResp.body?.string().orEmpty()).asSafeObj()
                    val dataArr = rootObj?.get("data").asSafeArr().orEmpty()
                    dataArr.firstNotNullOfOrNull { el ->
                        val epObj = el.asSafeObj()?.get("episode").asSafeObj() ?: return@firstNotNullOfOrNull null
                        val sortNum = epObj["sort"].asSafeStr()?.toDoubleOrNull()
                            ?: epObj["ep"].asSafeStr()?.toDoubleOrNull()
                        if (sortNum?.toInt() == episodeNumber) epObj["id"].asSafeLong() else null
                    }
                }
            }
            if (targetEpId != null) {
                val epPatchPayload = buildJsonObject {
                    put("episode_id", buildJsonArray { add(JsonPrimitive(targetEpId)) })
                    put("type", if (isWatched) 2 else 0)
                }
                val epPatchReq = Request.Builder()
                    .url("https://api.bgm.tv/v0/users/-/collections/$bgmId/episodes")
                    .header("Authorization", "Bearer $bgmToken")
                    .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                    .header("Accept", "application/json")
                    .patch(epPatchPayload.toString().toByteArray(Charsets.UTF_8).toRequestBody(jsonMediaType))
                    .build()
                client.newCall(epPatchReq).execute().close()
            }
        }
    }

    // 5. Scalar-only trackers (AniList, MAL, etc.): ONLY push when watched set is contiguous
    //    so earlier unwatched episodes are never falsely marked watched!
    if (isContiguous) {
        enqueueProgressUpdate(item, newSequentialProgress)
        drainQueue()
    } else {
        AppLogger.i("TrackerSync", "Single-ep non-contiguous S${sNum}E${episodeNumber}: skipped scalar trackers to avoid marking earlier eps watched")
    }
}

internal suspend fun TrackerSyncEngine.drainQueueImpl() {
    drainQueueDetailed(targetTrackerKey = null)
}

internal suspend fun TrackerSyncEngine.drainQueueDetailedImpl(targetTrackerKey: String? = null): TrackerDrainSummary = withContext(Dispatchers.IO) {
    pushMutex.withLock {
        val normalizedTarget = targetTrackerKey?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
        val allTasks = syncQueueDao.getPendingTasksSnapshot()
        val tasks = if (normalizedTarget != null) {
            allTasks.filter { it.trackerType.equals(normalizedTarget, ignoreCase = true) }
        } else {
            allTasks
        }
        if (tasks.isEmpty()) {
            AppLogger.i("TrackerSync", "drainQueue(${normalizedTarget ?: "ALL"}): 0 pending tasks")
            return@withLock TrackerDrainSummary(
                trackerKey = normalizedTarget,
                totalPending = 0,
                pushed = 0,
                failed = 0,
                expiredAuth = false
            )
        }

        AppLogger.i("TrackerSync", "drainQueue(${normalizedTarget ?: "ALL"}): pushing ${tasks.size} pending task(s)")
        // If the device is currently offline, keep queued tasks untouched instead of burning
        // retryCount and dropping offline edits before connectivity returns.
        val isNetworkAvailable = runCatching {
            val cm = com.omnitrack.app.OmniTrackApplication.instance
                .getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
        if (!isNetworkAvailable) {
            AppLogger.d("TrackerSync", "drainQueue deferred: device offline (${tasks.size} task(s) preserved)")
            return@withLock TrackerDrainSummary(
                trackerKey = normalizedTarget,
                totalPending = tasks.size,
                pushed = 0,
                failed = 0,
                expiredAuth = false,
                lastError = "Offline — queued edits saved for reconnect"
            )
        }
        var activeTokens = tokenManager.tokens.firstOrNull() ?: return@withLock TrackerDrainSummary(
            trackerKey = normalizedTarget,
            totalPending = tasks.size,
            pushed = 0,
            failed = tasks.size,
            expiredAuth = true,
            lastError = "Not signed in"
        )
        val refreshableServices = setOf("MAL", "TRAKT", "SIMKL", "BANGUMI", "COMICK", "MDBLIST")
        val expiredTrackers = mutableSetOf<String>()
        var pushedCount = 0
        var failedCount = 0
        var lastError: String? = null

        for (task in tasks) {
            val key = task.trackerType.uppercase()
            if (key in expiredTrackers) {
                failedCount++
                continue
            }

            if (key == "TMDB" && activeTokens.tmdbSessionId.isNullOrBlank()) {
                expiredTrackers.add(key)
                failedCount++
                lastError = "TMDb write session inactive — queued edits preserved"
                AppLogger.w("TrackerSync", "TMDb write session inactive — preserving queued TMDB tasks until reconnected")
                continue
            }

            val mediaItem = repository.getMediaById(task.mediaId).firstOrNull()
            if (mediaItem == null || PreferenceManager.isTrackerUnbound(task.mediaId, key)) {
                syncQueueDao.deleteTask(task.id)
                continue
            }
            val hasTokenForKey = when (key) {
                "ANILIST" -> !activeTokens.anilistToken.isNullOrBlank()
                "MAL" -> !activeTokens.malToken.isNullOrBlank()
                "TRAKT" -> !activeTokens.traktToken.isNullOrBlank()
                "SIMKL" -> !activeTokens.simklToken.isNullOrBlank()
                "MDBLIST" -> isMdblistSyncReady(activeTokens)
                "BANGUMI" -> !activeTokens.bangumiToken.isNullOrBlank()
                "VNDB" -> !activeTokens.vndbToken.isNullOrBlank()
                "TMDB" -> !activeTokens.tmdbToken.isNullOrBlank() && !activeTokens.tmdbSessionId.isNullOrBlank()
                "HARDCOVER" -> !activeTokens.hardcoverToken.isNullOrBlank()
                else -> true
            }
            if (!hasTokenForKey) {
                // Never drop queued tasks when a token looks blank (can happen before DataStore
                // finishes hydrating or while a session is temporarily disconnected).
                expiredTrackers.add(key)
                failedCount++
                lastError = "$key not signed in — queued edits preserved"
                AppLogger.w("TrackerSync", "No active token for $key — preserving queued tasks until signed in")
                continue
            }

            var outcome = pushSingleTrackerInternal(
                trackerKey = key,
                item = mediaItem,
                tokens = activeTokens,
                progressOverride = task.progressValue
            )

            if (!outcome.success && (outcome.httpCode == 401 || outcome.httpCode == 403) && key in refreshableServices) {
                AppLogger.i("TrackerSync", "$key returned HTTP ${outcome.httpCode}; attempting token refresh")
                val failedAccess = TrackerAccountVerifier.currentAccessTokenFor(key, activeTokens)
                val refreshed = TrackerAccountVerifier.refreshAccessToken(key, tokenManager, failedAccessToken = failedAccess)
                if (!refreshed.isNullOrBlank()) {
                    activeTokens = tokenManager.tokens.firstOrNull() ?: activeTokens
                    outcome = pushSingleTrackerInternal(
                        trackerKey = key,
                        item = mediaItem,
                        tokens = activeTokens,
                        progressOverride = task.progressValue
                    )
                }
            }

            when {
                outcome.success -> {
                    syncQueueDao.deleteTask(task.id)
                    pushedCount++
                    AppLogger.i("TrackerSync", "Pushed ${mediaItem.title} -> $key (HTTP ${outcome.httpCode ?: 200})")
                }
                outcome.httpCode == 401 || outcome.httpCode == 403 -> {
                    expiredTrackers.add(key)
                    failedCount++
                    lastError = "$key session expired (HTTP ${outcome.httpCode}) — queued edits preserved"
                    AppLogger.w("TrackerSync", "Auth expired for $key — preserving queued edits until reconnected in Tracker Accounts")
                }
                task.retryCount >= 4 -> {
                    // Keep queued edits on transient server/network failures unless explicitly unrecoverable.
                    val isClientPermanent = outcome.httpCode in listOf(400, 404, 410, 422)
                    if (isClientPermanent) {
                        syncQueueDao.deleteTask(task.id)
                        AppLogger.w("TrackerSync", "Dropped unrecoverable $key task (code=${outcome.httpCode})")
                    } else {
                        syncQueueDao.incrementRetryCount(task.id)
                        AppLogger.w("TrackerSync", "Preserved queued $key task after ${task.retryCount + 1} retries (code=${outcome.httpCode})")
                    }
                    failedCount++
                    lastError = outcome.message.ifBlank { "HTTP ${outcome.httpCode}" }
                }
                else -> {
                    syncQueueDao.incrementRetryCount(task.id)
                    failedCount++
                    lastError = outcome.message.ifBlank { "HTTP ${outcome.httpCode}" }
                    AppLogger.w("TrackerSync", "Failed pushing ${mediaItem.title} -> $key (code=${outcome.httpCode}, msg=${outcome.message})")
                }
            }
        }

        TrackerDrainSummary(
            trackerKey = normalizedTarget,
            totalPending = tasks.size,
            pushed = pushedCount,
            failed = failedCount,
            expiredAuth = expiredTrackers.isNotEmpty(),
            lastError = lastError
        )
    }
}

internal suspend fun TrackerSyncEngine.pushItemToTrackersImpl(
    item: MediaItemEntity,
    targetTrackerKey: String? = null,
    selectedTrackerKeys: Set<String>? = null
): List<TrackerSyncOutcome> = withContext(Dispatchers.IO) {
    pushMutex.withLock {
        var tokens = tokenManager.tokens.firstOrNull() ?: TrackerTokens()
        val targets: List<String> = if (!targetTrackerKey.isNullOrBlank()) {
            listOf(targetTrackerKey.uppercase())
        } else {
            val signedInBound = buildList {
                if (item.anilistId != null && !tokens.anilistToken.isNullOrBlank()) add("ANILIST")
                if (item.malId != null && !tokens.malToken.isNullOrBlank()) add("MAL")
                if (!tokens.traktToken.isNullOrBlank() && (item.traktId != null || (item.tmdbId != null && (item.mediaType == MediaType.MOVIE || item.mediaType == MediaType.SHOW)))) add("TRAKT")
                if (!tokens.simklToken.isNullOrBlank() && (item.simklId != null || item.tmdbId != null || item.malId != null)) add("SIMKL")
                if (isMdblistSyncReady(tokens) &&
                    (item.mediaType == MediaType.MOVIE || item.mediaType == MediaType.SHOW || item.mediaType == MediaType.ANIME) &&
                    (!item.imdbId.isNullOrBlank() || item.tmdbId != null)
                ) add("MDBLIST")
                if (item.bangumiId != null && !tokens.bangumiToken.isNullOrBlank()) add("BANGUMI")
                if (!item.vndbId.isNullOrBlank() && !tokens.vndbToken.isNullOrBlank()) add("VNDB")
                if (item.tmdbId != null && !tokens.tmdbToken.isNullOrBlank() && !tokens.tmdbSessionId.isNullOrBlank()) add("TMDB")
                if (!item.hardcoverId.isNullOrBlank() && !tokens.hardcoverToken.isNullOrBlank()) add("HARDCOVER")
            }
            if (selectedTrackerKeys != null) {
                val normalizedFilter = selectedTrackerKeys.map { it.trim().uppercase() }.toSet()
                signedInBound.filter { it in normalizedFilter }
            } else {
                signedInBound
            }
        }
        if (targets.isEmpty()) {
            AppLogger.d("TrackerSync", "pushItemToTrackers '${item.title}': skipped (no signed-in & bound trackers)")
            return@withLock listOf(TrackerSyncOutcome("NONE", false, null, "No signed-in & bound trackers selected"))
        }

        val initialTokens = tokens
        val refreshableServices = setOf("MAL", "TRAKT", "SIMKL", "BANGUMI", "COMICK", "MDBLIST")
        val outcomes = coroutineScope {
            targets.map { key ->
                async {
                    var outcome = pushSingleTrackerInternal(key, item, initialTokens, null)
                    if (!outcome.success && (outcome.httpCode == 401 || outcome.httpCode == 403) && key in refreshableServices) {
                        val failedAccess = TrackerAccountVerifier.currentAccessTokenFor(key, initialTokens)
                        val refreshed = TrackerAccountVerifier.refreshAccessToken(key, tokenManager, failedAccessToken = failedAccess)
                        if (!refreshed.isNullOrBlank()) {
                            val retryTokens = tokenManager.tokens.firstOrNull() ?: initialTokens
                            outcome = pushSingleTrackerInternal(key, item, retryTokens, null)
                        }
                    }
                    AppLogger.i(
                        "TrackerSync",
                        "service=$key op=push title='${item.title}' ok=${outcome.success} http=${outcome.httpCode ?: "-"} msg=${outcome.message}"
                    )
                    outcome
                }
            }.awaitAll()
        }

        // Persist updated local snapshot mirrors for succeeded trackers so Diff indicators clear immediately
        val succeededKeys = outcomes.filter { it.success }.map { it.trackerKey.uppercase() }.toSet()
        if (succeededKeys.isNotEmpty() && item.id > 0L) {
            runCatching {
                val latestItem = repository.getMediaByIdOnce(item.id) ?: item
                val snaps = TrackerMetadataCodec.decodeMatchedSnapshots(latestItem.matchedTrackerMetaJson).toMutableMap()
                val now = System.currentTimeMillis()
                succeededKeys.forEach { k ->
                    val remoteId = when (k) {
                        "ANILIST" -> latestItem.anilistId?.toString()
                        "MAL" -> latestItem.malId?.toString()
                        "TRAKT" -> latestItem.traktId?.toString() ?: latestItem.tmdbId?.toString()
                        "SIMKL" -> latestItem.simklId?.toString() ?: latestItem.tmdbId?.toString()
                        "MDBLIST" -> latestItem.imdbId ?: latestItem.tmdbId?.toString()
                        "BANGUMI" -> latestItem.bangumiId?.toString()
                        "VNDB" -> latestItem.vndbId
                        "TMDB" -> latestItem.tmdbId?.toString()
                        "HARDCOVER" -> latestItem.hardcoverId
                        "COMICK" -> latestItem.comickId
                        else -> null
                    } ?: return@forEach
                    val prev = snaps[k]
                    val effProg = TrackerMetadataCodec.resolveEffectiveProgress(latestItem, k).toDouble()
                    snaps[k] = (prev ?: RemoteTrackerEntrySnapshot(
                        trackerKey = k,
                        remoteId = remoteId,
                        title = latestItem.title
                    )).copy(
                        remoteStatus = latestItem.status,
                        remoteProgress = effProg,
                        remoteVolumes = latestItem.volumesProgress,
                        remoteScore10 = latestItem.userRating,
                        remoteNote = TrackerMetadataCodec.resolveEffectiveNote(latestItem, k, 2000),
                        startedAtMs = latestItem.startedAtMs,
                        finishedAtMs = latestItem.finishedAtMs,
                        lastSyncedMs = now
                    )
                }
                repository.updateMedia(
                    latestItem.copy(matchedTrackerMetaJson = TrackerMetadataCodec.encodeMatchedSnapshots(snaps))
                )
            }
        }
        outcomes
    }
}

internal suspend fun TrackerSyncEngine.pushSingleTrackerInternal(
    trackerKey: String,
    item: MediaItemEntity,
    tokens: TrackerTokens,
    progressOverride: Double?
): TrackerSyncOutcome {
    val normKey = trackerKey.uppercase()
    if (PreferenceManager.isTrackerUnbound(item.id, normKey)) {
        return TrackerSyncOutcome(normKey, false, null, "$normKey is unbound")
    }
    return when (normKey) {
        "ANILIST" -> pushAniList(item, tokens.anilistToken, progressOverride)
        "MAL" -> pushMal(item, tokens.malToken, progressOverride)
        "TRAKT" -> pushTrakt(item, tokens.traktToken)
        "SIMKL" -> pushSimkl(item, tokens.simklToken)
        "MDBLIST" -> pushMdblist(item, resolveMdblistAuth(tokens).orEmpty())
        "BANGUMI" -> pushBangumi(item, tokens.bangumiToken, progressOverride)
        "VNDB" -> pushVndb(item, tokens.vndbToken)
        "TMDB" -> pushTmdb(item, tokens.tmdbToken, tokens.tmdbSessionId)
        "HARDCOVER" -> pushHardcover(item, tokens.hardcoverToken)
        "COMICK" -> if (tokens.comickToken.isNullOrBlank()) {
            TrackerSyncOutcome("COMICK", false, null, "Comick not signed in")
        } else {
            TrackerSyncOutcome("COMICK", true, 200, "Comick linked (pull/read-only API)")
        }
        "STEAM" -> if (tokens.steamApiKey.isNullOrBlank() || tokens.steamId64.isNullOrBlank()) {
            TrackerSyncOutcome("STEAM", false, null, "Steam not connected")
        } else {
            TrackerSyncOutcome("STEAM", true, 200, "Steam linked (pull/read-only API)")
        }
        "IGDB" -> TrackerSyncOutcome("IGDB", true, 200, "IGDB linked (metadata/read-only API)")
        else -> TrackerSyncOutcome(normKey, false, null, "Unsupported tracker: $trackerKey")
    }
}

internal fun TrackerSyncEngine.epochMsToYmd(ms: Long?): String? {
    if (ms == null || ms <= 0L) return null
    return runCatching {
        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
            .format(DateTimeFormatter.ISO_LOCAL_DATE)
    }.getOrNull()
}

internal fun TrackerSyncEngine.epochMsToYmdTriple(ms: Long?): Triple<Int, Int, Int>? {
    if (ms == null || ms <= 0L) return null
    return runCatching {
        val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
        Triple(d.year, d.monthValue, d.dayOfMonth)
    }.getOrNull()
}

internal fun TrackerSyncEngine.parseYmdToEpochMs(ymd: String?): Long? {
    val clean = ymd?.trim()?.takeIf { it.length >= 10 }?.take(10) ?: return null
    return runCatching {
        LocalDate.parse(clean, DateTimeFormatter.ISO_LOCAL_DATE)
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }.getOrNull()
}

internal fun TrackerSyncEngine.parseFuzzyDateToEpochMs(obj: JsonObject?): Long? {
    val safeObj = obj ?: return null
    val y = safeObj["year"].asSafeInt() ?: return null
    val m = (safeObj["month"].asSafeInt() ?: 1).coerceIn(1, 12)
    val d = (safeObj["day"].asSafeInt() ?: 1).coerceIn(1, 28)
    return runCatching {
        LocalDate.of(y, m, d).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrNull()
}
