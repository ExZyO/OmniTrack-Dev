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

internal suspend fun TrackerSyncEngine.pushSimkl(
    item: MediaItemEntity,
    token: String?
): TrackerSyncOutcome = NetworkPacer.withGeneralPacing {
    if (token.isNullOrBlank()) return@withGeneralPacing TrackerSyncOutcome("SIMKL", false, null, "SIMKL not signed in")
    if (item.simklId == null && item.tmdbId == null && item.malId == null) {
        return@withGeneralPacing TrackerSyncOutcome("SIMKL", false, null, "SIMKL/TMDb/MAL ID not bound")
    }
    try {
        val arrayName = when (item.mediaType) {
            MediaType.MOVIE -> "movies"
            MediaType.ANIME -> "shows"
            else -> "shows"
        }
        val effectiveStatus = if (item.isSimklStatusLocked && item.simklStatus != null) item.simklStatus else item.status
        val simklTo = when (effectiveStatus) {
            TrackingStatus.COMPLETED -> "completed"
            TrackingStatus.IN_PROGRESS -> "watching"
            TrackingStatus.ON_HOLD -> "hold"
            TrackingStatus.DROPPED -> "dropped"
            else -> "plantowatch"
        }
        val idObj = buildJsonObject {
            item.simklId?.let { put("simkl", it.toInt()) }
            item.tmdbId?.let { put("tmdb", it.toInt()) }
            item.malId?.let { put("mal", it.toInt()) }
            item.anilistId?.let { put("anilist", it.toInt()) }
            item.imdbId?.takeIf { it.isNotBlank() }?.let { put("imdb", it) }
        }
        val effMemo = TrackerMetadataCodec.resolveEffectiveNote(item, "SIMKL", 140)
        val listPayload = buildJsonObject {
            put(arrayName, buildJsonArray {
                add(buildJsonObject {
                    put("to", simklTo)
                    put("ids", idObj)
                    effMemo?.let { put("memo", it) }
                    put("private", item.simklPrivate)
                })
            })
        }

        suspend fun postSimklWrite(url: String, jsonBody: String): Int {
            for (attempt in 0..1) {
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .header("simkl-api-key", TrackerAccountVerifier.SIMKL_CLIENT_ID)
                    .header("User-Agent", "OmniTrack/1.0 (Android)")
                    .header("Content-Type", "application/json")
                    .post(jsonBody.toRequestBody("application/json".toMediaType()))
                    .build()
                val (code, bodyStr) = client.newCall(req).execute().use { resp ->
                    resp.code to resp.body?.string().orEmpty()
                }
                if ((code == 400 && bodyStr.contains("rate_limit", ignoreCase = true)) || code == 429) {
                    if (attempt == 0) {
                        kotlinx.coroutines.delay(3000L)
                        continue
                    }
                }
                return code
            }
            return 400
        }

        val listCode = postSimklWrite("https://api.simkl.com/sync/add-to-list", listPayload.toString())
        val mainOutcome = if (listCode !in 200..299) {
            AppLogger.w("TrackerSync", "service=SIMKL op=push http=$listCode")
            TrackerSyncOutcome("SIMKL", false, listCode, "SIMKL HTTP $listCode")
        } else {
            TrackerSyncOutcome("SIMKL", true, listCode, "SIMKL synced")
        }

        // Push watched episodes & remove unwatched episodes > currentProgress on SIMKL (respecting split-cour offset)
        if (mainOutcome.success) {
            val curEp = TrackerMetadataCodec.resolveEffectiveProgress(item, "SIMKL").coerceIn(0, 500)
            val totalEp = item.totalProgress?.toInt()?.takeIf { it > 0 }?.coerceAtMost(500)
            val isAnime = item.mediaType == MediaType.ANIME
            val allDbEps = if (item.id > 0L && item.mediaType != MediaType.MOVIE) {
                repository.getAllEpisodeProgressOnce(item.id).filter { it.episodeNumber > 0 }
            } else emptyList()
            val watchedDbEps = allDbEps.filter { it.isWatched }
            val hasMultiSeasonDb = allDbEps.any { it.seasonNumber > 1 }

            // 1) Mark watched episodes (1..curEp or watchedDbEps) via /sync/history
            val historySeasons = if (item.mediaType != MediaType.MOVIE && curEp >= 1) {
                buildWatchedSeasonsArray(item)
            } else null
            val flatWatchedEpisodes = if (isAnime && !hasMultiSeasonDb && curEp >= 1) {
                val epNums = if (watchedDbEps.isNotEmpty()) {
                    watchedDbEps.map { it.episodeNumber }.distinct().sorted()
                } else {
                    (1..curEp).toList()
                }
                buildJsonArray {
                    epNums.forEach { epNum -> add(buildJsonObject { put("number", epNum) }) }
                }
            } else null

            val shouldPushHistory = (item.mediaType == MediaType.MOVIE && effectiveStatus == TrackingStatus.COMPLETED) ||
                (item.mediaType != MediaType.MOVIE && (historySeasons != null || flatWatchedEpisodes != null || effectiveStatus == TrackingStatus.COMPLETED))
            if (shouldPushHistory) {
                val histPayload = buildJsonObject {
                    put(arrayName, buildJsonArray {
                        add(buildJsonObject {
                            put("ids", idObj)
                            if (flatWatchedEpisodes != null) {
                                put("episodes", flatWatchedEpisodes)
                            } else if (historySeasons != null) {
                                put("seasons", historySeasons)
                            }
                        })
                    })
                }
                runCatching {
                    kotlinx.coroutines.delay(1000L)
                    postSimklWrite("https://api.simkl.com/sync/history", histPayload.toString())
                }
            }

            // 2) Remove unwatched episodes (> curEp or explicitly unchecked in DB) via /sync/history/remove
            //    so decreasing episode progress (e.g. Ep 10 -> Ep 5 or 0) updates Simkl immediately!
            if (item.mediaType != MediaType.MOVIE && effectiveStatus != TrackingStatus.COMPLETED) {
                val maxUpper = totalEp ?: (curEp + 36).coerceAtMost(200)
                if (curEp < maxUpper || allDbEps.any { !it.isWatched }) {
                    val removePayload = if (isAnime && !hasMultiSeasonDb) {
                        val watchedEpNums = allDbEps.filter { it.isWatched }.map { it.episodeNumber }.toSet()
                        val unwatchedNums = buildSet {
                            allDbEps.filter { !it.isWatched && it.episodeNumber > curEp }.forEach { add(it.episodeNumber) }
                            for (ep in (curEp + 1)..maxUpper) {
                                if (ep !in watchedEpNums) add(ep)
                            }
                        }.sorted()
                        if (unwatchedNums.isNotEmpty()) {
                            buildJsonObject {
                                put("shows", buildJsonArray {
                                    add(buildJsonObject {
                                        put("ids", idObj)
                                        put("episodes", buildJsonArray {
                                            unwatchedNums.forEach { epNum ->
                                                add(buildJsonObject { put("number", epNum) })
                                            }
                                        })
                                    })
                                })
                            }
                        } else null
                    } else {
                        val seasonsToRemove = if (allDbEps.isNotEmpty()) {
                            val unwatchedBySeason = allDbEps
                                .filter { !it.isWatched }
                                .groupBy { it.seasonNumber.coerceAtLeast(1) }
                                .toMutableMap()
                            if (unwatchedBySeason.isEmpty() && curEp < maxUpper) {
                                unwatchedBySeason[1] = ((curEp + 1)..maxUpper).map { epNum ->
                                    com.omnitrack.app.data.db.entity.EpisodeProgressEntity(
                                        mediaId = item.id,
                                        seasonNumber = 1,
                                        episodeNumber = epNum,
                                        isWatched = false
                                    )
                                }
                            }
                            if (unwatchedBySeason.isNotEmpty()) {
                                buildJsonArray {
                                    unwatchedBySeason.toSortedMap().forEach { (sNum, eps) ->
                                        add(buildJsonObject {
                                            put("number", sNum)
                                            put("episodes", buildJsonArray {
                                                eps.map { it.episodeNumber }.distinct().sorted().forEach { epNum ->
                                                    add(buildJsonObject { put("number", epNum) })
                                                }
                                            })
                                        })
                                    }
                                }
                            } else null
                        } else if (curEp < maxUpper) {
                            buildJsonArray {
                                add(buildJsonObject {
                                    put("number", 1)
                                    put("episodes", buildJsonArray {
                                        for (epNum in (curEp + 1)..maxUpper) {
                                            add(buildJsonObject { put("number", epNum) })
                                        }
                                    })
                                })
                            }
                        } else null

                        if (seasonsToRemove != null) {
                            buildJsonObject {
                                put("shows", buildJsonArray {
                                    add(buildJsonObject {
                                        put("ids", idObj)
                                        put("seasons", seasonsToRemove)
                                    })
                                })
                            }
                        } else null
                    }

                    if (removePayload != null) {
                        runCatching {
                            kotlinx.coroutines.delay(1000L)
                            postSimklWrite("https://api.simkl.com/sync/history/remove", removePayload.toString())
                            if (curEp == 0) {
                                // Re-assert list membership after clearing episode 1..maxUpper
                                kotlinx.coroutines.delay(1000L)
                                postSimklWrite("https://api.simkl.com/sync/add-to-list", listPayload.toString())
                            }
                        }
                    }
                }
            }
        }

        if (mainOutcome.success) {
            val ratingPath = if (item.userRating != null && item.userRating > 0f) {
                "https://api.simkl.com/sync/ratings"
            } else {
                "https://api.simkl.com/sync/ratings/remove"
            }
            val rPayload = buildJsonObject {
                put(arrayName, buildJsonArray {
                    add(buildJsonObject {
                        put("ids", idObj)
                        if (item.userRating != null && item.userRating > 0f) {
                            put("rating", item.userRating.roundToInt().coerceIn(1, 10))
                        }
                    })
                })
            }
            runCatching {
                kotlinx.coroutines.delay(1000L)
                postSimklWrite(ratingPath, rPayload.toString())
            }
        }
        mainOutcome
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("TrackerSync", "service=SIMKL op=push ex=${e.javaClass.simpleName}")
        TrackerSyncOutcome("SIMKL", false, null, "SIMKL error: ${e.javaClass.simpleName}")
    }
}

internal suspend fun TrackerSyncEngine.pushBangumi(
    item: MediaItemEntity,
    token: String?,
    progressOverride: Double?
): TrackerSyncOutcome = NetworkPacer.withBangumiPacing {
    if (token.isNullOrBlank()) return@withBangumiPacing TrackerSyncOutcome("BANGUMI", false, null, "Bangumi not signed in")
    val bgmId = item.bangumiId ?: return@withBangumiPacing TrackerSyncOutcome("BANGUMI", false, null, "Bangumi ID not bound")
    try {
        val effectiveStatus = if (item.isBangumiStatusLocked && item.bangumiStatus != null) item.bangumiStatus else item.status
        val bgmType = when (effectiveStatus) {
            TrackingStatus.PLAN_TO_TRACK -> 1
            TrackingStatus.COMPLETED -> 2
            TrackingStatus.IN_PROGRESS -> 3
            TrackingStatus.ON_HOLD -> 4
            TrackingStatus.DROPPED -> 5
            else -> 3
        }
        val effNote = TrackerMetadataCodec.resolveEffectiveNote(item, "BANGUMI", 380)
        val effProg = TrackerMetadataCodec.resolveEffectiveProgress(item, "BANGUMI", progressOverride)
        val tagsList = item.bangumiTags
            ?.split(",")
            ?.map { it.trim().replace(Regex("\\s+"), "_") }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

        // Step 1: Upsert collection status/rating/comment/tags (never include ep_status/vol_status here,
        // because Bangumi v0 rejects ep_status/vol_status with HTTP 400 on non-book subjects or uncollected items)
        val basePayload = buildJsonObject {
            put("type", bgmType)
            put("rate", item.userRating?.takeIf { it > 0f }?.roundToInt()?.coerceIn(1, 10) ?: 0)
            put("comment", effNote.orEmpty())
            put("private", item.bangumiPrivate)
            if (tagsList.isNotEmpty()) {
                put("tags", buildJsonArray { tagsList.forEach { add(JsonPrimitive(it)) } })
            }
        }

        val jsonMediaType = "application/json".toMediaType()
        val request = Request.Builder()
            .url("https://api.bgm.tv/v0/users/-/collections/$bgmId")
            .header("Authorization", "Bearer $token")
            .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
            .header("Accept", "application/json")
            .post(basePayload.toString().toByteArray(Charsets.UTF_8).toRequestBody(jsonMediaType))
            .build()

        val mainOutcome = client.newCall(request).execute().use { response ->
            val code = response.code
            if (!response.isSuccessful) {
                val errDetail = runCatching { response.body?.string().orEmpty().take(180) }.getOrDefault("")
                AppLogger.w("TrackerSync", "service=BANGUMI op=push http=$code detail=$errDetail")
                TrackerSyncOutcome("BANGUMI", false, code, "Bangumi HTTP $code")
            } else {
                TrackerSyncOutcome("BANGUMI", true, code, "Bangumi synced")
            }
        }

        if (!mainOutcome.success) return@withBangumiPacing mainOutcome

        // Step 2: Sync progress according to Bangumi v0 subject rules
        val isBookLike = item.mediaType == com.omnitrack.app.data.model.MediaType.MANGA ||
            item.mediaType == com.omnitrack.app.data.model.MediaType.NOVEL ||
            item.mediaType == com.omnitrack.app.data.model.MediaType.BOOK ||
            item.mediaType == com.omnitrack.app.data.model.MediaType.COMIC

        if (isBookLike && (effProg > 0 || item.volumesProgress > 0)) {
            runCatching {
                val bookProgPayload = buildJsonObject {
                    if (effProg > 0) put("ep_status", effProg)
                    if (item.volumesProgress > 0) put("vol_status", item.volumesProgress)
                }
                val patchReq = Request.Builder()
                    .url("https://api.bgm.tv/v0/users/-/collections/$bgmId")
                    .header("Authorization", "Bearer $token")
                    .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                    .header("Accept", "application/json")
                    .patch(bookProgPayload.toString().toByteArray(Charsets.UTF_8).toRequestBody(jsonMediaType))
                    .build()
                client.newCall(patchReq).execute().close()
            }
        } else if ((item.mediaType == com.omnitrack.app.data.model.MediaType.ANIME ||
                item.mediaType == com.omnitrack.app.data.model.MediaType.SHOW) && effProg >= 0
        ) {
            runCatching {
                val epGetReq = Request.Builder()
                    .url("https://api.bgm.tv/v0/users/-/collections/$bgmId/episodes?episode_type=0&limit=300")
                    .header("Authorization", "Bearer $token")
                    .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                    .header("Accept", "application/json")
                    .get()
                    .build()
                val dbEps = if (item.id > 0L) repository.getAllEpisodeProgressOnce(item.id) else emptyList()
                val dbWatchedNums = dbEps.filter { it.isWatched && it.episodeNumber > 0 }.map { it.episodeNumber }.toSet()
                val (epIdsToMark, epIdsToUnmark) = client.newCall(epGetReq).execute().use { epResp ->
                    if (!epResp.isSuccessful) emptyList<Long>() to emptyList<Long>()
                    else {
                        val rootObj = json.parseToJsonElement(epResp.body?.string().orEmpty()).asSafeObj()
                        val dataArr = rootObj?.get("data").asSafeArr().orEmpty()
                        val toMark = mutableListOf<Long>()
                        val toUnmark = mutableListOf<Long>()
                        for ((idx, el) in dataArr.withIndex()) {
                            val row = el.asSafeObj() ?: continue
                            val epObj = row["episode"].asSafeObj() ?: continue
                            val epId = epObj["id"].asSafeLong() ?: continue
                            val sortNum = epObj["sort"].asSafeStr()?.toDoubleOrNull()
                                ?: epObj["ep"].asSafeStr()?.toDoubleOrNull()
                            val curType = row["type"].asSafeInt() ?: 0
                            val epNumInt = sortNum?.toInt()?.takeIf { it > 0 } ?: (idx + 1)
                            val isWithinProgress = if (dbEps.isNotEmpty()) {
                                epNumInt in dbWatchedNums
                            } else if (sortNum != null && sortNum > 0.0) {
                                sortNum <= effProg.toDouble()
                            } else {
                                (idx + 1) <= effProg
                            }
                            if (isWithinProgress && curType != 2) {
                                toMark.add(epId)
                            } else if (!isWithinProgress && curType == 2) {
                                toUnmark.add(epId)
                            }
                        }
                        toMark.toList() to toUnmark.toList()
                    }
                }
                if (epIdsToMark.isNotEmpty()) {
                    val epPatchPayload = buildJsonObject {
                        put("episode_id", buildJsonArray { epIdsToMark.forEach { add(JsonPrimitive(it)) } })
                        put("type", 2)
                    }
                    val epPatchReq = Request.Builder()
                        .url("https://api.bgm.tv/v0/users/-/collections/$bgmId/episodes")
                        .header("Authorization", "Bearer $token")
                        .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                        .header("Accept", "application/json")
                        .patch(epPatchPayload.toString().toByteArray(Charsets.UTF_8).toRequestBody(jsonMediaType))
                        .build()
                    client.newCall(epPatchReq).execute().close()
                }
                if (epIdsToUnmark.isNotEmpty()) {
                    val unmarkPayload = buildJsonObject {
                        put("episode_id", buildJsonArray { epIdsToUnmark.forEach { add(JsonPrimitive(it)) } })
                        put("type", 0)
                    }
                    val unmarkReq = Request.Builder()
                        .url("https://api.bgm.tv/v0/users/-/collections/$bgmId/episodes")
                        .header("Authorization", "Bearer $token")
                        .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                        .header("Accept", "application/json")
                        .patch(unmarkPayload.toString().toByteArray(Charsets.UTF_8).toRequestBody(jsonMediaType))
                        .build()
                    client.newCall(unmarkReq).execute().close()
                }
            }
        }

        mainOutcome
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("TrackerSync", "service=BANGUMI op=push ex=${e.javaClass.simpleName}")
        TrackerSyncOutcome("BANGUMI", false, null, "Bangumi error: ${e.javaClass.simpleName}")
    }
}

internal suspend fun TrackerSyncEngine.pushVndb(
    item: MediaItemEntity,
    token: String?
): TrackerSyncOutcome = NetworkPacer.withVndbPacing {
    if (token.isNullOrBlank()) return@withVndbPacing TrackerSyncOutcome("VNDB", false, null, "VNDB not signed in")
    val vId = item.vndbId?.takeIf { it.isNotBlank() } ?: return@withVndbPacing TrackerSyncOutcome("VNDB", false, null, "VNDB ID not bound")
    try {
        val activeLabelId = when (item.status) {
            TrackingStatus.IN_PROGRESS -> 1
            TrackingStatus.COMPLETED -> 2
            TrackingStatus.ON_HOLD -> 3
            TrackingStatus.DROPPED -> 4
            TrackingStatus.PLAN_TO_TRACK -> 5
            else -> null
        }
        val effNote = TrackerMetadataCodec.resolveEffectiveNote(item, "VNDB", 2000)
        val payload = buildJsonObject {
            if (activeLabelId != null) {
                put("labels_set", buildJsonArray { add(JsonPrimitive(activeLabelId)) })
                put("labels_unset", buildJsonArray {
                    listOf(1, 2, 3, 4, 5).filter { it != activeLabelId }.forEach { add(JsonPrimitive(it)) }
                })
            }
            val vote = item.userRating?.let { (it * 10f).roundToInt().coerceIn(10, 100) }
            if (vote != null) put("vote", vote) else put("vote", JsonNull)
            if (effNote != null) put("notes", effNote) else put("notes", "")
            epochMsToYmd(item.startedAtMs)?.let { put("started", it) }
            val finDate = epochMsToYmd(item.finishedAtMs)
                ?: if (item.status == TrackingStatus.COMPLETED) epochMsToYmd(System.currentTimeMillis()) else null
            if (finDate != null) put("finished", finDate)
        }
        val request = Request.Builder()
            .url("https://api.vndb.org/kana/ulist/$vId")
            .header("Authorization", "token $token")
            .header("User-Agent", "OmniTrack/1.0 (Android)")
            .patch(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            val code = response.code
            if (!response.isSuccessful) {
                AppLogger.w("TrackerSync", "service=VNDB op=push http=$code")
                TrackerSyncOutcome("VNDB", false, code, "VNDB HTTP $code")
            } else {
                TrackerSyncOutcome("VNDB", true, code, "VNDB synced")
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("TrackerSync", "service=VNDB op=push ex=${e.javaClass.simpleName}")
        TrackerSyncOutcome("VNDB", false, null, "VNDB error: ${e.javaClass.simpleName}")
    }
}

internal suspend fun TrackerSyncEngine.pushTmdb(
    item: MediaItemEntity,
    token: String?,
    sessionId: String?
): TrackerSyncOutcome = NetworkPacer.withTmdbPacing {
    val clean = token?.trim().orEmpty()
    if (clean.isBlank()) return@withTmdbPacing TrackerSyncOutcome("TMDB", false, null, "TMDb account token not connected")
    val sid = sessionId?.trim().orEmpty()
    if (sid.isBlank()) {
        return@withTmdbPacing TrackerSyncOutcome("TMDB", false, null, "Sign in to TMDb in Tracker Accounts to enable rating sync")
    }
    val tId = item.tmdbId ?: return@withTmdbPacing TrackerSyncOutcome("TMDB", false, null, "TMDb ID not bound")
    val rating = item.userRating
    try {
        val type = if (item.mediaType == MediaType.MOVIE) "movie" else "tv"
        val isJwt = TrackerAccountVerifier.isTmdbV4Jwt(clean)
        val encSid = URLEncoder.encode(sid, "UTF-8")
        val url = if (isJwt) {
            "https://api.themoviedb.org/3/$type/$tId/rating?session_id=$encSid"
        } else {
            "https://api.themoviedb.org/3/$type/$tId/rating?api_key=${URLEncoder.encode(clean, "UTF-8")}&session_id=$encSid"
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "OmniTrack/1.0 (Android)")
        if (rating != null && rating > 0f) {
            val halfStarRating = ((rating * 2f).roundToInt() / 2.0).coerceIn(0.5, 10.0)
            val payload = buildJsonObject { put("value", halfStarRating) }
            reqBuilder.post(payload.toString().toRequestBody("application/json".toMediaType()))
        } else {
            reqBuilder.delete()
        }
        if (isJwt) {
            reqBuilder.header("Authorization", "Bearer $clean")
        }

        client.newCall(reqBuilder.build()).execute().use { response ->
            val code = response.code
            if (!response.isSuccessful && !(rating == null && code == 404)) {
                AppLogger.w("TrackerSync", "service=TMDB op=push http=$code")
                TrackerSyncOutcome("TMDB", false, code, "TMDb HTTP $code")
            } else {
                TrackerSyncOutcome("TMDB", true, code, if (rating == null) "TMDb rating cleared" else "TMDb rating synced")
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("TrackerSync", "service=TMDB op=push ex=${e.javaClass.simpleName}")
        TrackerSyncOutcome("TMDB", false, null, "TMDb error: ${e.javaClass.simpleName}")
    }
}

internal suspend fun TrackerSyncEngine.pullRemoteLibrariesImpl(onStatus: (String) -> Unit): Int = withContext(Dispatchers.IO) {
    var totalImported = 0
    val tokens = tokenManager.tokens.firstOrNull() ?: return@withContext 0

    // 1. Drain offline queue first
    onStatus("Syncing local changes upstream...")
    drainQueue()

    // 2. AniList Library Pull
    if (!tokens.anilistToken.isNullOrBlank()) {
        onStatus("Pulling AniList anime & manga library...")
        val res = importAniListLibrary(onStatus)
        totalImported += res.imported + res.updated
    }

    // 3. MyAnimeList Library Pull
    if (!tokens.malToken.isNullOrBlank()) {
        onStatus("Pulling MyAnimeList library...")
        val res = importMalLibrary(onStatus)
        totalImported += res.imported + res.updated
    }

    // 4. Trakt History & Watchlist Pull
    if (!tokens.traktToken.isNullOrBlank()) {
        onStatus("Pulling Trakt library...")
        val res = importTraktLibrary(onStatus)
        totalImported += res.imported + res.updated
    }

    // 5. SIMKL Library Pull
    if (!tokens.simklToken.isNullOrBlank()) {
        onStatus("Pulling SIMKL library...")
        val res = importSimklLibrary(onStatus)
        totalImported += res.imported + res.updated
    }

    // 5b. MDBList Library & Episode Ratings Pull
    if (com.omnitrack.app.data.preferences.PreferenceManager.cachedMdblistTrackerEnabled &&
        com.omnitrack.app.data.preferences.PreferenceManager.cachedMdblistApiKey.isNotBlank()
    ) {
        onStatus("Pulling MDBList history & episode ratings...")
        val res = importMdblistLibrary(onStatus)
        totalImported += res.imported + res.updated
    }

    // 6. Bangumi Library Pull
    if (!tokens.bangumiToken.isNullOrBlank()) {
        onStatus("Pulling Bangumi collections...")
        val res = importBangumiLibrary(onStatus)
        totalImported += res.imported + res.updated
    }

    // 7. VNDB List Pull
    if (!tokens.vndbToken.isNullOrBlank()) {
        onStatus("Pulling VNDB visual novel list...")
        val res = importVndbLibrary(onStatus)
        totalImported += res.imported + res.updated
    }

    // 8. Steam Owned Games Library Pull
    if (!tokens.steamApiKey.isNullOrBlank() && !tokens.steamId64.isNullOrBlank()) {
        onStatus("Syncing Steam library & playtime...")
        val steamSummary = importSteamLibrary(onStatus)
        totalImported += steamSummary.imported + steamSummary.updated
    }

    // 9. Hardcover Books Library Pull
    if (!tokens.hardcoverToken.isNullOrBlank()) {
        onStatus("Pulling Hardcover reading library...")
        val hcSummary = importHardcoverLibrary(onStatus)
        totalImported += hcSummary.imported + hcSummary.updated
    }

    onStatus("Sync complete! $totalImported items imported/updated.")
    totalImported
}

internal suspend fun TrackerSyncEngine.pushHardcover(
    item: MediaItemEntity,
    token: String?
): TrackerSyncOutcome {
    val cleanToken = token?.trim().orEmpty()
    if (cleanToken.isBlank()) return TrackerSyncOutcome("HARDCOVER", false, null, "Hardcover not signed in")
    val hcId = item.hardcoverId?.trim().orEmpty()
    if (hcId.isBlank()) return TrackerSyncOutcome("HARDCOVER", false, null, "Hardcover ID not bound")
    val hcClient = HardcoverApiClient(client)
    val effNote = TrackerMetadataCodec.resolveEffectiveNote(item, "HARDCOVER", 0)
    val (ok, code) = hcClient.syncBookStatusDetailed(
        token = cleanToken,
        hardcoverId = hcId,
        status = item.status,
        rating10 = item.userRating,
        currentPage = item.currentProgress.toInt().takeIf { it > 0 },
        reviewNote = effNote,
        isPrivate = item.anilistPrivate,
        totalPages = item.totalProgress?.toInt()?.takeIf { it > 0 },
        isbn13 = item.isbn?.trim()?.takeIf { it.isNotBlank() }
    )
    return if (ok) {
        TrackerSyncOutcome("HARDCOVER", true, code ?: 200, "Hardcover synced")
    } else {
        TrackerSyncOutcome("HARDCOVER", false, code, hcClient.lastError ?: "Hardcover sync failed")
    }
}
