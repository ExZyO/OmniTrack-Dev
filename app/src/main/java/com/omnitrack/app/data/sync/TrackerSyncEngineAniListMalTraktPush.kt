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

internal suspend fun TrackerSyncEngine.buildWatchedSeasonsArray(item: MediaItemEntity): JsonArray? {
    val watchedEps = if (item.id > 0L) {
        repository.getAllEpisodeProgressOnce(item.id).filter { it.isWatched && it.episodeNumber > 0 }
    } else {
        emptyList()
    }
    return if (watchedEps.isNotEmpty()) {
        val grouped = watchedEps.groupBy { it.seasonNumber.coerceAtLeast(1) }
        buildJsonArray {
            grouped.toSortedMap().forEach { (seasonNum, eps) ->
                add(buildJsonObject {
                    put("number", seasonNum)
                    put("episodes", buildJsonArray {
                        eps.map { it.episodeNumber }.distinct().sorted().forEach { epNum ->
                            add(buildJsonObject { put("number", epNum) })
                        }
                    })
                })
            }
        }
    } else {
        val count = item.currentProgress.toInt().coerceIn(0, 500)
        if (count <= 0) null else buildJsonArray {
            add(buildJsonObject {
                put("number", 1)
                put("episodes", buildJsonArray {
                    for (ep in 1..count) {
                        add(buildJsonObject { put("number", ep) })
                    }
                })
            })
        }
    }
}

internal suspend fun TrackerSyncEngine.pushAniList(
    item: MediaItemEntity,
    token: String?,
    progressOverride: Double?
): TrackerSyncOutcome = NetworkPacer.withAniListPacing {
    if (token.isNullOrBlank()) return@withAniListPacing TrackerSyncOutcome("ANILIST", false, null, "AniList not signed in")
    val alId = item.anilistId ?: return@withAniListPacing TrackerSyncOutcome("ANILIST", false, null, "AniList ID not bound")
    try {
        val query = """
            mutation (
                ${'$'}mediaId: Int,
                ${'$'}progress: Int,
                ${'$'}progressVolumes: Int,
                ${'$'}status: MediaListStatus,
                ${'$'}scoreRaw: Int,
                ${'$'}repeat: Int,
                ${'$'}notes: String,
                ${'$'}private: Boolean,
                ${'$'}hiddenFromStatusLists: Boolean,
                ${'$'}startedAt: FuzzyDateInput,
                ${'$'}completedAt: FuzzyDateInput,
                ${'$'}customLists: [String]
            ) {
                SaveMediaListEntry(
                    mediaId: ${'$'}mediaId,
                    progress: ${'$'}progress,
                    progressVolumes: ${'$'}progressVolumes,
                    status: ${'$'}status,
                    scoreRaw: ${'$'}scoreRaw,
                    repeat: ${'$'}repeat,
                    notes: ${'$'}notes,
                    private: ${'$'}private,
                    hiddenFromStatusLists: ${'$'}hiddenFromStatusLists,
                    startedAt: ${'$'}startedAt,
                    completedAt: ${'$'}completedAt,
                    customLists: ${'$'}customLists
                ) {
                    id
                    progress
                    progressVolumes
                    status
                    score
                }
            }
        """.trimIndent()

        val effectiveStatus = if (item.isAnilistStatusLocked && item.anilistStatus != null) item.anilistStatus else item.status
        val alStatus = when (effectiveStatus) {
            TrackingStatus.IN_PROGRESS -> "CURRENT"
            TrackingStatus.PLAN_TO_TRACK -> "PLANNING"
            TrackingStatus.COMPLETED -> "COMPLETED"
            TrackingStatus.ON_HOLD -> "PAUSED"
            TrackingStatus.DROPPED -> "DROPPED"
            else -> "CURRENT"
        }
        val effProg = TrackerMetadataCodec.resolveEffectiveProgress(item, "ANILIST", progressOverride)
        val rawScore = item.userRating?.let { (it * 10f).roundToInt().coerceIn(0, 100) } ?: 0
        val effNote = TrackerMetadataCodec.resolveEffectiveNote(item, "ANILIST", 2000)
        val startTriple = epochMsToYmdTriple(item.startedAtMs)
        val endTriple = epochMsToYmdTriple(item.finishedAtMs)
        val customLists = item.anilistCustomLists?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }

        val payload = buildJsonObject {
            put("query", query)
            putJsonObject("variables") {
                put("mediaId", alId.toInt())
                put("progress", effProg)
                if (item.volumesProgress >= 0 && item.mediaType != MediaType.ANIME) {
                    put("progressVolumes", item.volumesProgress)
                }
                put("status", alStatus)
                put("scoreRaw", rawScore)
                put("repeat", item.rewatchCount.coerceAtLeast(0))
                if (effNote != null) put("notes", effNote) else put("notes", "")
                put("private", item.anilistPrivate)
                put("hiddenFromStatusLists", item.anilistHiddenFromStatus)
                putJsonObject("startedAt") {
                    put("year", startTriple?.first?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("month", startTriple?.second?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("day", startTriple?.third?.let { JsonPrimitive(it) } ?: JsonNull)
                }
                putJsonObject("completedAt") {
                    put("year", endTriple?.first?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("month", endTriple?.second?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("day", endTriple?.third?.let { JsonPrimitive(it) } ?: JsonNull)
                }
                if (!customLists.isNullOrEmpty()) {
                    put("customLists", buildJsonArray { customLists.forEach { add(JsonPrimitive(it)) } })
                }
            }
        }

        val request = Request.Builder()
            .url("https://graphql.anilist.co")
            .header("Authorization", "Bearer $token")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val mainOutcome = client.newCall(request).execute().use { response ->
            val code = response.code
            if (!response.isSuccessful) {
                AppLogger.w("TrackerSync", "service=ANILIST op=push http=$code")
                TrackerSyncOutcome("ANILIST", false, code, "AniList HTTP $code")
            } else {
                TrackerSyncOutcome("ANILIST", true, code, "AniList synced")
            }
        }

        // Best-effort favorite sync (handles both favoriting and unfavoriting cleanly)
        val nextSnaps = TrackerMetadataCodec.decodeMatchedSnapshots(item.matchedTrackerMetaJson).toMutableMap()
        val prevSnap = nextSnaps["ANILIST"]
        if (mainOutcome.success && item.anilistFavorite != (prevSnap?.isFavorite == true)) {
            val idField = if (item.mediaType == MediaType.ANIME) "animeId" else "mangaId"
            val favPayload = buildJsonObject {
                put("query", "mutation(${'$'}id: Int) { ToggleFavourite($idField: ${'$'}id) { anime { nodes { id } } manga { nodes { id } } } }")
                putJsonObject("variables") { put("id", alId.toInt()) }
            }
            val favOk = runCatching {
                client.newCall(
                    Request.Builder()
                        .url("https://graphql.anilist.co")
                        .header("Authorization", "Bearer $token")
                        .post(favPayload.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                ).execute().use { it.isSuccessful }
            }.getOrDefault(false)
            if (favOk) {
                val baseSnap = prevSnap ?: RemoteTrackerEntrySnapshot(
                    trackerKey = "ANILIST",
                    remoteId = alId.toString(),
                    title = item.title
                )
                nextSnaps["ANILIST"] = baseSnap.copy(
                    isFavorite = item.anilistFavorite,
                    lastSyncedMs = System.currentTimeMillis()
                )
                if (item.id > 0L) {
                    repository.updateMedia(
                        item.copy(matchedTrackerMetaJson = TrackerMetadataCodec.encodeMatchedSnapshots(nextSnaps))
                    )
                }
            }
        }
        mainOutcome
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("TrackerSync", "service=ANILIST op=push ex=${e.javaClass.simpleName}")
        TrackerSyncOutcome("ANILIST", false, null, "AniList error: ${e.javaClass.simpleName}")
    }
}

internal suspend fun TrackerSyncEngine.pushMal(
    item: MediaItemEntity,
    token: String?,
    progressOverride: Double?
): TrackerSyncOutcome = NetworkPacer.withGeneralPacing {
    if (token.isNullOrBlank()) return@withGeneralPacing TrackerSyncOutcome("MAL", false, null, "MAL not signed in")
    val malId = item.malId ?: return@withGeneralPacing TrackerSyncOutcome("MAL", false, null, "MAL ID not bound")
    try {
        val isAnime = item.mediaType == MediaType.ANIME
        val endpoint = if (isAnime) "anime" else "manga"
        val progressField = if (isAnime) "num_watched_episodes" else "num_chapters_read"
        val rewatchField = if (isAnime) "num_times_rewatched" else "num_times_reread"
        val rewatchingFlagField = if (isAnime) "is_rewatching" else "is_rereading"

        val effectiveStatus = if (item.isMalStatusLocked && item.malStatus != null) item.malStatus else item.status
        val malStatus = when (effectiveStatus) {
            TrackingStatus.IN_PROGRESS -> if (isAnime) "watching" else "reading"
            TrackingStatus.PLAN_TO_TRACK -> if (isAnime) "plan_to_watch" else "plan_to_read"
            TrackingStatus.COMPLETED -> "completed"
            TrackingStatus.ON_HOLD -> "on_hold"
            TrackingStatus.DROPPED -> "dropped"
            else -> if (isAnime) "watching" else "reading"
        }

        val effProg = TrackerMetadataCodec.resolveEffectiveProgress(item, "MAL", progressOverride)
        val effNote = TrackerMetadataCodec.resolveEffectiveNote(item, "MAL", 1000)

        val url = "https://api.myanimelist.net/v2/$endpoint/$malId/my_list_status"
        val bodyBuilder = okhttp3.FormBody.Builder()
            .add(progressField, effProg.toString())
            .add("status", malStatus)
            .add(rewatchingFlagField, item.malRewatching.toString())
            .add("priority", item.malPriority.coerceIn(0, 2).toString())

        if (!isAnime) {
            bodyBuilder.add("num_volumes_read", item.volumesProgress.coerceAtLeast(0).toString())
        }
        val malScoreInt = item.userRating?.roundToInt()?.coerceIn(0, 10) ?: 0
        bodyBuilder.add("score", malScoreInt.toString())
        bodyBuilder.add("comments", effNote.orEmpty())
        val effRewatch = maxOf(item.malRewatches, item.rewatchCount).coerceAtLeast(0)
        bodyBuilder.add(rewatchField, effRewatch.toString())
        item.malTags?.takeIf { it.isNotBlank() }?.let { bodyBuilder.add("tags", it) }
        epochMsToYmd(item.startedAtMs)?.let { bodyBuilder.add("start_date", it) }
        epochMsToYmd(item.finishedAtMs)?.let { bodyBuilder.add("finish_date", it) }

        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", "OmniTrack/1.0 (Android)")
            .put(bodyBuilder.build())
            .build()

        client.newCall(request).execute().use { response ->
            val code = response.code
            if (!response.isSuccessful) {
                AppLogger.w("TrackerSync", "service=MAL op=push http=$code")
                TrackerSyncOutcome("MAL", false, code, "MAL HTTP $code")
            } else {
                TrackerSyncOutcome("MAL", true, code, "MAL synced")
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("TrackerSync", "service=MAL op=push ex=${e.javaClass.simpleName}")
        TrackerSyncOutcome("MAL", false, null, "MAL error: ${e.javaClass.simpleName}")
    }
}

internal suspend fun TrackerSyncEngine.pushTrakt(
    item: MediaItemEntity,
    token: String?
): TrackerSyncOutcome = NetworkPacer.withGeneralPacing {
    if (token.isNullOrBlank()) return@withGeneralPacing TrackerSyncOutcome("TRAKT", false, null, "Trakt not signed in")
    if (item.tmdbId == null && item.traktId == null && item.imdbId.isNullOrBlank()) {
        return@withGeneralPacing TrackerSyncOutcome("TRAKT", false, null, "Trakt/TMDb/IMDb ID not bound")
    }
    try {
        val effectiveStatus = if (item.isTraktStatusLocked && item.traktStatus != null) item.traktStatus else item.status
        val arrayKey = if (item.mediaType == MediaType.MOVIE) "movies" else "shows"
        val idObj = buildJsonObject {
            item.traktId?.let { put("trakt", it.toInt()) }
            item.tmdbId?.let { put("tmdb", it.toInt()) }
            item.imdbId?.takeIf { it.isNotBlank() }?.let { put("imdb", it) }
        }
        val seasonsArr = if (effectiveStatus == TrackingStatus.IN_PROGRESS && item.mediaType != MediaType.MOVIE) {
            buildWatchedSeasonsArray(item)
        } else null

        val useHistory = when {
            effectiveStatus == TrackingStatus.COMPLETED -> true
            effectiveStatus == TrackingStatus.IN_PROGRESS && item.mediaType != MediaType.MOVIE -> seasonsArr != null
            else -> false
        }
        val shouldSendWatchlist = effectiveStatus == TrackingStatus.PLAN_TO_TRACK
        val mainOutcome = if (useHistory || shouldSendWatchlist) {
            val endpointPath = if (useHistory) "sync/history" else "sync/watchlist"
            val payload = buildJsonObject {
                put(arrayKey, buildJsonArray {
                    add(buildJsonObject {
                        put("ids", idObj)
                        if (useHistory && seasonsArr != null) {
                            put("seasons", seasonsArr)
                        }
                    })
                })
            }

            val request = Request.Builder()
                .url("https://api.trakt.tv/$endpointPath")
                .header("Authorization", "Bearer $token")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", TrackerAccountVerifier.TRAKT_CLIENT_ID)
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                val code = response.code
                if (!response.isSuccessful) {
                    AppLogger.w("TrackerSync", "service=TRAKT op=push http=$code")
                    TrackerSyncOutcome("TRAKT", false, code, "Trakt HTTP $code")
                } else {
                    TrackerSyncOutcome("TRAKT", true, code, "Trakt synced")
                }
            }
        } else {
            TrackerSyncOutcome("TRAKT", true, 200, "Trakt synced")
        }

        // Also sync or remove Trakt rating
        if (mainOutcome.success) {
            val ratingEndpoint = if (item.userRating != null && item.userRating > 0f) "sync/ratings" else "sync/ratings/remove"
            val rPayload = buildJsonObject {
                put(arrayKey, buildJsonArray {
                    add(buildJsonObject {
                        put("ids", idObj)
                        if (item.userRating != null && item.userRating > 0f) {
                            put("rating", item.userRating.roundToInt().coerceIn(1, 10))
                        }
                    })
                })
            }
            runCatching {
                client.newCall(
                    Request.Builder()
                        .url("https://api.trakt.tv/$ratingEndpoint")
                        .header("Authorization", "Bearer $token")
                        .header("trakt-api-version", "2")
                        .header("trakt-api-key", TrackerAccountVerifier.TRAKT_CLIENT_ID)
                        .header("User-Agent", "OmniTrack/1.0 (Android)")
                        .post(rPayload.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                ).execute().close()
            }
            // Also sync per-season ratings to Trakt for TV shows / anime
            if (item.mediaType != MediaType.MOVIE && item.id > 0L) {
                val ratedSeasons = runCatching {
                    repository.getSeasonMetaOnce(item.id).filter { it.userRating != null && it.userRating > 0f }
                }.getOrDefault(emptyList())
                if (ratedSeasons.isNotEmpty()) {
                    val seasonPayload = buildJsonObject {
                        put("shows", buildJsonArray {
                            add(buildJsonObject {
                                put("ids", idObj)
                                put("seasons", buildJsonArray {
                                    ratedSeasons.forEach { sm ->
                                        add(buildJsonObject {
                                            put("number", sm.seasonNumber)
                                            put("rating", sm.userRating!!.roundToInt().coerceIn(1, 10))
                                        })
                                    }
                                })
                            })
                        })
                    }
                    runCatching {
                        client.newCall(
                            Request.Builder()
                                .url("https://api.trakt.tv/sync/ratings")
                                .header("Authorization", "Bearer $token")
                                .header("trakt-api-version", "2")
                                .header("trakt-api-key", TrackerAccountVerifier.TRAKT_CLIENT_ID)
                                .header("User-Agent", "OmniTrack/1.0 (Android)")
                                .post(seasonPayload.toString().toRequestBody("application/json".toMediaType()))
                                .build()
                        ).execute().close()
                    }
                }
            }
        }
        mainOutcome
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("TrackerSync", "service=TRAKT op=push ex=${e.javaClass.simpleName}")
        TrackerSyncOutcome("TRAKT", false, null, "Trakt error: ${e.javaClass.simpleName}")
    }
}

/**
 * Pushes or removes a single per-season rating on Trakt (`POST /sync/ratings` or `sync/ratings/remove`).
 */

internal suspend fun TrackerSyncEngine.pushSeasonRatingToTraktImpl(
    item: MediaItemEntity,
    seasonNumber: Int,
    rating: Float?
): TrackerSyncOutcome = withContext(Dispatchers.IO) {
    if (item.mediaType == MediaType.MOVIE || seasonNumber < 0) {
        return@withContext TrackerSyncOutcome("TRAKT", false, null, "Season rating not applicable")
    }
    val token = tokenManager.tokens.firstOrNull()?.traktToken?.trim().orEmpty()
    if (token.isBlank()) return@withContext TrackerSyncOutcome("TRAKT", false, null, "Trakt not signed in")
    if (item.tmdbId == null && item.traktId == null && item.imdbId.isNullOrBlank()) {
        return@withContext TrackerSyncOutcome("TRAKT", false, null, "Trakt/TMDb/IMDb ID not bound")
    }
    NetworkPacer.withGeneralPacing {
        try {
            val idObj = buildJsonObject {
                item.traktId?.let { put("trakt", it.toInt()) }
                item.tmdbId?.let { put("tmdb", it.toInt()) }
                item.imdbId?.takeIf { it.isNotBlank() }?.let { put("imdb", it) }
            }
            val isAdding = rating != null && rating > 0f
            val endpoint = if (isAdding) "sync/ratings" else "sync/ratings/remove"
            val payload = buildJsonObject {
                put("shows", buildJsonArray {
                    add(buildJsonObject {
                        put("ids", idObj)
                        put("seasons", buildJsonArray {
                            add(buildJsonObject {
                                put("number", seasonNumber)
                                if (isAdding) {
                                    put("rating", rating!!.roundToInt().coerceIn(1, 10))
                                }
                            })
                        })
                    })
                })
            }
            val req = Request.Builder()
                .url("https://api.trakt.tv/$endpoint")
                .header("Authorization", "Bearer $token")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", TrackerAccountVerifier.TRAKT_CLIENT_ID)
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    TrackerSyncOutcome("TRAKT", true, resp.code, "Trakt season $seasonNumber rating synced")
                } else {
                    TrackerSyncOutcome("TRAKT", false, resp.code, "Trakt HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            TrackerSyncOutcome("TRAKT", false, null, "Trakt season rating error: ${e.javaClass.simpleName}")
        }
    }
}

/**
 * Pushes or removes a single per-episode rating on Trakt (`POST /sync/ratings` or `sync/ratings/remove`).
 */

internal suspend fun TrackerSyncEngine.pushEpisodeRatingToTraktImpl(
    item: MediaItemEntity,
    seasonNumber: Int,
    episodeNumber: Int,
    rating: Float?
): TrackerSyncOutcome = withContext(Dispatchers.IO) {
    if (item.mediaType == MediaType.MOVIE || seasonNumber < 0 || episodeNumber <= 0) {
        return@withContext TrackerSyncOutcome("TRAKT", false, null, "Episode rating not applicable")
    }
    val tokens = tokenManager.tokens.firstOrNull() ?: TrackerTokens()
    var token = tokens.traktToken?.trim().orEmpty()
    if (token.isBlank()) return@withContext TrackerSyncOutcome("TRAKT", false, null, "Trakt not signed in")
    if (item.tmdbId == null && item.traktId == null && item.imdbId.isNullOrBlank()) {
        return@withContext TrackerSyncOutcome("TRAKT", false, null, "Trakt/TMDb/IMDb ID not bound")
    }
    NetworkPacer.withGeneralPacing {
        try {
            val idObj = buildJsonObject {
                item.traktId?.let { put("trakt", it.toInt()) }
                item.tmdbId?.let { put("tmdb", it.toInt()) }
                item.imdbId?.takeIf { it.isNotBlank() }?.let { put("imdb", it) }
            }
            val isAdding = rating != null && rating > 0f
            val endpoint = if (isAdding) "sync/ratings" else "sync/ratings/remove"
            val payload = buildJsonObject {
                put("shows", buildJsonArray {
                    add(buildJsonObject {
                        put("ids", idObj)
                        put("seasons", buildJsonArray {
                            add(buildJsonObject {
                                put("number", seasonNumber)
                                put("episodes", buildJsonArray {
                                    add(buildJsonObject {
                                        put("number", episodeNumber)
                                        if (isAdding) {
                                            put("rating", rating!!.roundToInt().coerceIn(1, 10))
                                        }
                                    })
                                })
                            })
                        })
                    })
                })
            }
            fun executePost(accessToken: String): Int {
                val req = Request.Builder()
                    .url("https://api.trakt.tv/$endpoint")
                    .header("Authorization", "Bearer $accessToken")
                    .header("trakt-api-version", "2")
                    .header("trakt-api-key", TrackerAccountVerifier.TRAKT_CLIENT_ID)
                    .header("User-Agent", "OmniTrack/1.0 (Android)")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                return client.newCall(req).execute().use { it.code }
            }
            var code = executePost(token)
            if ((code == 401 || code == 403) && !tokens.traktRefreshToken.isNullOrBlank()) {
                val refreshed = TrackerAccountVerifier.refreshAccessToken("TRAKT", tokenManager, failedAccessToken = token)
                if (!refreshed.isNullOrBlank()) {
                    token = refreshed
                    code = executePost(token)
                }
            }
            if (code in 200..299) {
                TrackerSyncOutcome("TRAKT", true, code, "Trakt S${seasonNumber}E${episodeNumber} rating synced")
            } else {
                TrackerSyncOutcome("TRAKT", false, code, "Trakt HTTP $code")
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            TrackerSyncOutcome("TRAKT", false, null, "Trakt episode rating error: ${e.javaClass.simpleName}")
        }
    }
}

/**
 * Targeted fast sync when returning from Nuvio: refreshes Trakt watched episodes / movie history,
 * Trakt active playback (`GET /sync/playback`), and SIMKL status for a single entry.
 * Returns a short status string if local progress changed, or null if nothing changed.
 */
