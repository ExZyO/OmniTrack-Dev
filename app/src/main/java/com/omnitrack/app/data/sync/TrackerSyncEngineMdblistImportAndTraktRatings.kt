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

internal suspend fun TrackerSyncEngine.syncSingleItemFromMdblist(
    item: MediaItemEntity,
    apiKey: String,
    isMovieLike: Boolean
): String? {
    var msg: String? = null
    var liveItem = repository.getMediaByIdOnce(item.id) ?: item

    // 1. Watched history (paginated)
    val watchedPages = mdblistGetPaginated("/sync/watched", apiKey)
    if (watchedPages.isNotEmpty()) {
        if (isMovieLike) {
            val found = watchedPages.any { page ->
                page["movies"].asSafeArr().orEmpty().any { el ->
                    val o = el.asSafeObj()
                    val target = o?.get("movie")?.asSafeObj() ?: o
                    mdblistMatchesItem(target, liveItem)
                }
            }
            if (found && liveItem.status != TrackingStatus.COMPLETED) {
                val updated = liveItem.copy(
                    status = TrackingStatus.COMPLETED,
                    currentProgress = 1.0,
                    totalProgress = if (liveItem.id > 0L && liveItem.id in PreferenceManager.cachedManualTotalProgressIds) liveItem.totalProgress else liveItem.totalProgress ?: 1.0,
                    finishedAtMs = liveItem.finishedAtMs ?: System.currentTimeMillis(),
                    lastUpdated = System.currentTimeMillis()
                )
                repository.updateMedia(updated)
                liveItem = updated
                msg = "Marked watched from MDBList"
            }
        } else {
            val beforeWatched = repository.getAllEpisodeProgressOnce(liveItem.id)
                .filter { it.isWatched }
                .map { it.seasonNumber to it.episodeNumber }
                .toSet()
            val watchedPairs = mutableListOf<Pair<Int, Int>>()
            watchedPages.forEach { page ->
                page["shows"].asSafeArr().orEmpty().forEach { el ->
                    val o = el.asSafeObj() ?: return@forEach
                    val target = o["show"]?.asSafeObj() ?: o
                    if (!mdblistMatchesItem(target, liveItem)) return@forEach
                    o["seasons"].asSafeArr()?.forEach { sEl ->
                        val sObj = sEl.asSafeObj() ?: return@forEach
                        val sNum = sObj["number"].asSafeInt() ?: return@forEach
                        sObj["episodes"].asSafeArr()?.forEach { eEl ->
                            val eObj = eEl.asSafeObj()
                            val eNum = eObj?.get("number").asSafeInt() ?: eObj?.get("episode").asSafeInt() ?: return@forEach
                            if (eNum > 0) watchedPairs.add(sNum to eNum)
                        }
                    }
                }
                page["episodes"].asSafeArr().orEmpty().forEach { el ->
                    val o = el.asSafeObj() ?: return@forEach
                    val ep = o["episode"]?.asSafeObj() ?: o
                    val showObj = o["show"]?.asSafeObj() ?: ep["show"]?.asSafeObj()
                    if (!mdblistMatchesItem(showObj, liveItem)) return@forEach
                    val sNum = ep["season"].asSafeInt() ?: return@forEach
                    val eNum = ep["number"].asSafeInt() ?: ep["episode"].asSafeInt() ?: return@forEach
                    if (eNum > 0) watchedPairs.add(sNum to eNum)
                }
            }
            if (watchedPairs.isNotEmpty()) {
                val newlyWatched = watchedPairs.count { it !in beforeWatched }
                repository.markEpisodesWatchedAdditive(liveItem.id, watchedPairs)
                val newCount = (beforeWatched + watchedPairs).size.toDouble()
                if (newlyWatched > 0 || newCount > liveItem.currentProgress) {
                    val nextStatus = if (liveItem.status == TrackingStatus.PLAN_TO_TRACK || liveItem.status == TrackingStatus.ON_HOLD) {
                        TrackingStatus.IN_PROGRESS
                    } else liveItem.status
                    val updated = liveItem.copy(
                        currentProgress = maxOf(liveItem.currentProgress, newCount),
                        status = nextStatus,
                        startedAtMs = liveItem.startedAtMs ?: System.currentTimeMillis(),
                        lastUpdated = System.currentTimeMillis()
                    )
                    repository.updateMedia(updated)
                    liveItem = updated
                    msg = "Synced progress from MDBList"
                }
            }
        }
    }

    // 2. Half-watched playback
    if (msg == null && liveItem.status != TrackingStatus.COMPLETED) {
        val pbBody = mdblistGet("/sync/playback", apiKey)
        val pbArr = pbBody?.let { runCatching { json.parseToJsonElement(it).asSafeArr() }.getOrNull() }.orEmpty()
        val matchedPb = pbArr.firstOrNull { el ->
            val o = el.asSafeObj() ?: return@firstOrNull false
            val prog = (o["progress"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull() ?: 0f
            val target = o["movie"]?.asSafeObj() ?: o["show"]?.asSafeObj()
            mdblistMatchesItem(target, liveItem) && prog >= 3f
        }?.asSafeObj()
        if (matchedPb != null) {
            val pct = (matchedPb["progress"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()?.toInt() ?: 0
            val epObj = matchedPb["episode"].asSafeObj()
            val sNum = epObj?.get("season").asSafeInt()
            val eNum = epObj?.get("number").asSafeInt() ?: epObj?.get("episode").asSafeInt()
            if (liveItem.status != TrackingStatus.IN_PROGRESS) {
                val updated = liveItem.copy(
                    status = TrackingStatus.IN_PROGRESS,
                    startedAtMs = liveItem.startedAtMs ?: System.currentTimeMillis(),
                    lastUpdated = System.currentTimeMillis()
                )
                repository.updateMedia(updated)
                liveItem = updated
            }
            msg = if (sNum != null && eNum != null) "Paused at S${sNum}E${eNum} ($pct%) on MDBList" else "Paused at $pct% on MDBList"
        }
    }

    // 3. Title & per-episode user ratings (paginated; movies, shows, episodes)
    val ratingPages = mdblistGetPaginated("/sync/ratings", apiKey)
    if (ratingPages.isNotEmpty()) {
        var titleRatingSynced = false
        val bucketKey = if (isMovieLike) "movies" else "shows"
        val itemKey = if (isMovieLike) "movie" else "show"
        for (page in ratingPages) {
            val matchedRow = page[bucketKey].asSafeArr().orEmpty().firstOrNull { el ->
                val o = el.asSafeObj() ?: return@firstOrNull false
                val target = o[itemKey]?.asSafeObj() ?: o
                mdblistMatchesItem(target, liveItem)
            }?.asSafeObj()
            if (matchedRow != null) {
                val r = extractMdblistRatingFloat(matchedRow, matchedRow[itemKey]?.asSafeObj())
                if (r != null && liveItem.userRating != r) {
                    val updated = liveItem.copy(userRating = r, lastUpdated = System.currentTimeMillis())
                    repository.updateMedia(updated)
                    liveItem = updated
                    titleRatingSynced = true
                }
                break
            }
        }

        var epRatingsSynced = 0
        if (!isMovieLike) {
            val existingEpMap = repository.getAllEpisodeProgressOnce(liveItem.id)
                .associateBy { it.seasonNumber to it.episodeNumber }
            ratingPages.forEach { page ->
                page["episodes"].asSafeArr().orEmpty().forEach { el ->
                    val o = el.asSafeObj() ?: return@forEach
                    val ep = o["episode"]?.asSafeObj() ?: o
                    val showObj = o["show"]?.asSafeObj() ?: ep["show"]?.asSafeObj()
                    if (!mdblistMatchesItem(showObj, liveItem)) return@forEach
                    val sNum = ep["season"].asSafeInt() ?: return@forEach
                    val eNum = ep["number"].asSafeInt() ?: ep["episode"].asSafeInt() ?: return@forEach
                    val r = extractMdblistRatingFloat(o, ep) ?: return@forEach
                    val prev = existingEpMap[sNum to eNum]
                    if (prev?.userRating != r) {
                        repository.updateEpisodeMetadata(
                            mediaId = liveItem.id,
                            seasonNumber = sNum,
                            episodeNumber = eNum,
                            userRating = r,
                            userNote = prev?.userNote,
                            isBookmarked = prev?.isBookmarked ?: false,
                            customLabel = prev?.customLabel,
                            isNoteSpoiler = prev?.isNoteSpoiler
                        )
                        epRatingsSynced++
                    }
                }
            }
        }
        if (msg == null) {
            msg = when {
                titleRatingSynced && epRatingsSynced > 0 -> "Synced title & $epRatingsSynced episode rating(s) from MDBList"
                epRatingsSynced > 0 -> "Synced $epRatingsSynced episode rating(s) from MDBList"
                titleRatingSynced -> "Synced rating from MDBList"
                else -> null
            }
        }
    }

    return msg
}

internal suspend fun TrackerSyncEngine.importMdblistLibraryImpl(onStatus: (String) -> Unit): TrackerImportResult = withContext(Dispatchers.IO) {
    val apiKey = resolveMdblistAuth()
        ?: return@withContext TrackerImportResult(0, 0, 0, "MDBList account or API key not connected")
    onStatus("Pulling MDBList watched history & ratings...")
    var updated = 0
    val allLocal = repository.getAllMedia().firstOrNull().orEmpty()
    val eligible = allLocal.filter {
        (it.mediaType == MediaType.MOVIE || it.mediaType == MediaType.SHOW || it.mediaType == MediaType.ANIME) &&
            (!it.imdbId.isNullOrBlank() || it.tmdbId != null)
    }
    if (eligible.isEmpty()) return@withContext TrackerImportResult(0, 0, 0, null)

    val watchedPages = mdblistGetPaginated("/sync/watched", apiKey)
    val ratingPages = mdblistGetPaginated("/sync/ratings", apiKey)

    for (local in eligible) {
        var currentLocal = local
        val isMovieLike = currentLocal.mediaType == MediaType.MOVIE ||
            (currentLocal.mediaType == MediaType.ANIME && (currentLocal.totalProgress ?: 0.0) == 1.0)
        var changed = false
        if (watchedPages.isNotEmpty()) {
            if (isMovieLike) {
                val found = watchedPages.any { page ->
                    page["movies"].asSafeArr().orEmpty().any { el ->
                        val o = el.asSafeObj()
                        val target = o?.get("movie")?.asSafeObj() ?: o
                        mdblistMatchesItem(target, currentLocal)
                    }
                }
                if (found && currentLocal.status != TrackingStatus.COMPLETED) {
                    currentLocal = currentLocal.copy(
                        status = TrackingStatus.COMPLETED,
                        currentProgress = 1.0,
                        totalProgress = if (currentLocal.id > 0L && currentLocal.id in PreferenceManager.cachedManualTotalProgressIds) currentLocal.totalProgress else currentLocal.totalProgress ?: 1.0,
                        finishedAtMs = currentLocal.finishedAtMs ?: System.currentTimeMillis(),
                        lastUpdated = System.currentTimeMillis()
                    )
                    repository.updateMedia(currentLocal)
                    changed = true
                }
            } else {
                val pairs = mutableListOf<Pair<Int, Int>>()
                watchedPages.forEach { page ->
                    page["shows"].asSafeArr().orEmpty().forEach { el ->
                        val o = el.asSafeObj() ?: return@forEach
                        val target = o["show"]?.asSafeObj() ?: o
                        if (!mdblistMatchesItem(target, currentLocal)) return@forEach
                        o["seasons"].asSafeArr()?.forEach { sEl ->
                            val sObj = sEl.asSafeObj() ?: return@forEach
                            val sNum = sObj["number"].asSafeInt() ?: return@forEach
                            sObj["episodes"].asSafeArr()?.forEach { eEl ->
                                val eObj = eEl.asSafeObj()
                                val eNum = eObj?.get("number").asSafeInt() ?: eObj?.get("episode").asSafeInt() ?: return@forEach
                                if (eNum > 0) pairs.add(sNum to eNum)
                            }
                        }
                    }
                    page["episodes"].asSafeArr().orEmpty().forEach { el ->
                        val o = el.asSafeObj() ?: return@forEach
                        val ep = o["episode"]?.asSafeObj() ?: o
                        val showObj = o["show"]?.asSafeObj() ?: ep["show"]?.asSafeObj()
                        if (!mdblistMatchesItem(showObj, currentLocal)) return@forEach
                        val sNum = ep["season"].asSafeInt() ?: return@forEach
                        val eNum = ep["number"].asSafeInt() ?: ep["episode"].asSafeInt() ?: return@forEach
                        if (eNum > 0) pairs.add(sNum to eNum)
                    }
                }
                if (pairs.isNotEmpty()) {
                    val distinctPairs = pairs.distinct()
                    repository.markEpisodesWatchedAdditive(currentLocal.id, distinctPairs)
                    if (distinctPairs.size.toDouble() > currentLocal.currentProgress) {
                        currentLocal = currentLocal.copy(
                            currentProgress = distinctPairs.size.toDouble(),
                            status = if (currentLocal.status == TrackingStatus.PLAN_TO_TRACK) TrackingStatus.IN_PROGRESS else currentLocal.status,
                            lastUpdated = System.currentTimeMillis()
                        )
                        repository.updateMedia(currentLocal)
                        changed = true
                    }
                }
            }
        }
        if (ratingPages.isNotEmpty()) {
            val bucketKey = if (isMovieLike) "movies" else "shows"
            val itemKey = if (isMovieLike) "movie" else "show"
            for (page in ratingPages) {
                val matchedRow = page[bucketKey].asSafeArr().orEmpty().firstOrNull { el ->
                    val o = el.asSafeObj() ?: return@firstOrNull false
                    val target = o[itemKey]?.asSafeObj() ?: o
                    mdblistMatchesItem(target, currentLocal)
                }?.asSafeObj()
                if (matchedRow != null) {
                    val r = extractMdblistRatingFloat(matchedRow, matchedRow[itemKey]?.asSafeObj())
                    if (r != null && currentLocal.userRating != r) {
                        currentLocal = currentLocal.copy(userRating = r, lastUpdated = System.currentTimeMillis())
                        repository.updateMedia(currentLocal)
                        changed = true
                    }
                    break
                }
            }
            if (!isMovieLike) {
                val existingEps = repository.getAllEpisodeProgressOnce(currentLocal.id)
                    .associateBy { it.seasonNumber to it.episodeNumber }
                ratingPages.forEach { page ->
                    page["episodes"].asSafeArr().orEmpty().forEach { el ->
                        val o = el.asSafeObj() ?: return@forEach
                        val ep = o["episode"]?.asSafeObj() ?: o
                        val showObj = o["show"]?.asSafeObj() ?: ep["show"]?.asSafeObj()
                        if (!mdblistMatchesItem(showObj, currentLocal)) return@forEach
                        val sNum = ep["season"].asSafeInt() ?: return@forEach
                        val eNum = ep["number"].asSafeInt() ?: ep["episode"].asSafeInt() ?: return@forEach
                        val r = extractMdblistRatingFloat(o, ep) ?: return@forEach
                        val prev = existingEps[sNum to eNum]
                        if (prev?.userRating != r) {
                            repository.updateEpisodeMetadata(
                                mediaId = currentLocal.id,
                                seasonNumber = sNum,
                                episodeNumber = eNum,
                                userRating = r,
                                userNote = prev?.userNote,
                                isBookmarked = prev?.isBookmarked ?: false,
                                customLabel = prev?.customLabel,
                                isNoteSpoiler = prev?.isNoteSpoiler
                            )
                            changed = true
                        }
                    }
                }
            }
        }
        if (changed) updated++
    }
    TrackerImportResult(0, updated, 0, null)
}

internal suspend fun TrackerSyncEngine.pullTraktRatingsForItemImpl(item: MediaItemEntity): String? = withContext(Dispatchers.IO) {
    if (item.id <= 0L) return@withContext null
    val tokens = tokenManager.tokens.firstOrNull() ?: TrackerTokens()
    var token = tokens.traktToken?.trim().orEmpty()
    if (token.isBlank()) return@withContext null
    val isMovieLike = item.mediaType == MediaType.MOVIE ||
        (item.mediaType == MediaType.ANIME && (item.totalProgress ?: 0.0) == 1.0)
    suspend fun fetchTrakt(path: String): String? = NetworkPacer.withGeneralPacing {
        fun exec(tok: String): Pair<Int, String?> {
            val req = Request.Builder()
                .url("https://api.trakt.tv/$path")
                .header("Authorization", "Bearer $tok")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", TrackerAccountVerifier.TRAKT_CLIENT_ID)
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .get()
                .build()
            return client.newCall(req).execute().use { it.code to if (it.isSuccessful) it.body?.string() else null }
        }
        var (code, body) = exec(token)
        if ((code == 401 || code == 403) && !tokens.traktRefreshToken.isNullOrBlank()) {
            val refreshed = TrackerAccountVerifier.refreshAccessToken("TRAKT", tokenManager, failedAccessToken = token)
            if (!refreshed.isNullOrBlank()) {
                token = refreshed
                val retry = exec(token)
                body = retry.second
            }
        }
        body
    }
    fun matchesTraktIds(ids: JsonObject?): Boolean {
        if (ids == null) return false
        return (item.traktId != null && ids["trakt"].asSafeLong() == item.traktId) ||
            (item.tmdbId != null && ids["tmdb"].asSafeLong() == item.tmdbId) ||
            (!item.imdbId.isNullOrBlank() && ids["imdb"].asSafeStr().equals(item.imdbId, ignoreCase = true))
    }
    var titleUpdated = false
    var epUpdated = 0
    var live = repository.getMediaByIdOnce(item.id) ?: item
    val titleSeg = if (isMovieLike) "movies" else "shows"
    val titleItemKey = if (isMovieLike) "movie" else "show"
    val titleBody = runCatching { fetchTrakt("sync/ratings/$titleSeg") }.getOrNull()
    val titleArr = titleBody?.let { runCatching { json.parseToJsonElement(it).asSafeArr() }.getOrNull() }.orEmpty()
    val matchedTitle = titleArr.firstOrNull { el ->
        val o = el.asSafeObj() ?: return@firstOrNull false
        matchesTraktIds(o[titleItemKey]?.asSafeObj()?.get("ids")?.asSafeObj())
    }?.asSafeObj()
    val remoteTitleRating = (matchedTitle?.get("rating") as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()
    if (remoteTitleRating != null && remoteTitleRating > 0f && live.userRating != remoteTitleRating) {
        live = live.copy(userRating = remoteTitleRating, lastUpdated = System.currentTimeMillis())
        repository.updateMedia(live)
        titleUpdated = true
    }
    if (!isMovieLike) {
        val epBody = runCatching { fetchTrakt("sync/ratings/episodes") }.getOrNull()
        val epArr = epBody?.let { runCatching { json.parseToJsonElement(it).asSafeArr() }.getOrNull() }.orEmpty()
        val existingEps = repository.getAllEpisodeProgressOnce(live.id)
            .associateBy { it.seasonNumber to it.episodeNumber }
        epArr.forEach { el ->
            val o = el.asSafeObj() ?: return@forEach
            if (!matchesTraktIds(o["show"]?.asSafeObj()?.get("ids")?.asSafeObj())) return@forEach
            val epObj = o["episode"]?.asSafeObj() ?: return@forEach
            val sNum = epObj["season"].asSafeInt() ?: return@forEach
            val eNum = epObj["number"].asSafeInt() ?: return@forEach
            val r = (o["rating"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull() ?: return@forEach
            val prev = existingEps[sNum to eNum]
            if (prev?.userRating != r) {
                repository.updateEpisodeMetadata(
                    mediaId = live.id,
                    seasonNumber = sNum,
                    episodeNumber = eNum,
                    userRating = r,
                    userNote = prev?.userNote,
                    isBookmarked = prev?.isBookmarked ?: false,
                    customLabel = prev?.customLabel,
                    isNoteSpoiler = prev?.isNoteSpoiler
                )
                epUpdated++
            }
        }
    }
    when {
        titleUpdated && epUpdated > 0 -> "Synced title & $epUpdated episode rating(s) from Trakt"
        epUpdated > 0 -> "Synced $epUpdated episode rating(s) from Trakt"
        titleUpdated -> "Synced rating from Trakt"
        else -> null
    }
}

internal suspend fun TrackerSyncEngine.pushEpisodeCommentToTraktImpl(
    item: MediaItemEntity,
    seasonNumber: Int,
    episodeNumber: Int,
    comment: String,
    spoiler: Boolean
): TrackerSyncOutcome = withContext(Dispatchers.IO) {
    val cleanComment = comment.trim()
    if (cleanComment.length < 5) {
        return@withContext TrackerSyncOutcome("TRAKT", false, null, "Write at least 5 characters to share to Trakt")
    }
    val tokens = tokenManager.tokens.firstOrNull() ?: TrackerTokens()
    var token = tokens.traktToken?.trim().orEmpty()
    if (token.isBlank()) return@withContext TrackerSyncOutcome("TRAKT", false, null, "Trakt not signed in")
    val showLookupId = item.traktId?.toString()
        ?: item.imdbId?.trim()?.takeIf { it.startsWith("tt", true) }
        ?: return@withContext TrackerSyncOutcome("TRAKT", false, null, "Trakt or IMDb ID required")
    NetworkPacer.withGeneralPacing {
        try {
            val epLookupReq = Request.Builder()
                .url("https://api.trakt.tv/shows/$showLookupId/seasons/$seasonNumber/episodes/$episodeNumber")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", TrackerAccountVerifier.TRAKT_CLIENT_ID)
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .get()
                .build()
            val epTraktId = client.newCall(epLookupReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = resp.body?.string()?.let { json.parseToJsonElement(it).asSafeObj() }
                obj?.get("ids")?.asSafeObj()?.get("trakt").asSafeLong()
            } ?: return@withGeneralPacing TrackerSyncOutcome("TRAKT", false, null, "Episode not found on Trakt")

            val payload = buildJsonObject {
                put("episode", buildJsonObject {
                    put("ids", buildJsonObject { put("trakt", epTraktId) })
                })
                put("comment", cleanComment)
                put("spoiler", spoiler)
            }.toString()

            fun postComment(tok: String): Int {
                val req = Request.Builder()
                    .url("https://api.trakt.tv/comments")
                    .header("Authorization", "Bearer $tok")
                    .header("trakt-api-version", "2")
                    .header("trakt-api-key", TrackerAccountVerifier.TRAKT_CLIENT_ID)
                    .header("User-Agent", "OmniTrack/1.0 (Android)")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                return client.newCall(req).execute().use { it.code }
            }
            var code = postComment(token)
            if ((code == 401 || code == 403) && !tokens.traktRefreshToken.isNullOrBlank()) {
                val refreshed = TrackerAccountVerifier.refreshAccessToken("TRAKT", tokenManager, failedAccessToken = token)
                if (!refreshed.isNullOrBlank()) {
                    token = refreshed
                    code = postComment(token)
                }
            }
            if (code in 200..299) {
                TrackerSyncOutcome("TRAKT", true, code, "Shared S${seasonNumber}E${episodeNumber} thoughts to Trakt")
            } else {
                TrackerSyncOutcome("TRAKT", false, code, "Trakt comment failed (HTTP $code)")
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            TrackerSyncOutcome("TRAKT", false, null, "Trakt comment error: ${e.javaClass.simpleName}")
        }
    }
}
