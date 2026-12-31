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

internal suspend fun TrackerSyncEngine.fetchMatchedTrackerSnapshotImpl(
    trackerKey: String,
    item: MediaItemEntity
): RemoteTrackerEntrySnapshot? = withContext(Dispatchers.IO) {
    val tokens = tokenManager.tokens.firstOrNull() ?: TrackerTokens()
    when (trackerKey.uppercase()) {
        "ANILIST" -> {
            val alId = item.anilistId ?: return@withContext null
            val gql = """
                query (${'$'}id: Int) {
                  Media(id: ${'$'}id) {
                    id
                    format
                    episodes
                    chapters
                    isFavourite
                    startDate { year }
                    title { english romaji native }
                    coverImage { extraLarge large }
                    mediaListEntry {
                      status
                      progress
                      progressVolumes
                      score(format: POINT_10_DECIMAL)
                      repeat
                      notes
                    }
                  }
                }
            """.trimIndent()
            val payload = buildJsonObject {
                put("query", gql)
                putJsonObject("variables") { put("id", alId.toInt()) }
            }.toString()
            NetworkPacer.withAniListPacing {
                runCatching {
                    val b = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(payload.toRequestBody("application/json".toMediaType()))
                    if (!tokens.anilistToken.isNullOrBlank()) {
                        b.header("Authorization", "Bearer ${tokens.anilistToken}")
                    }
                    client.newCall(b.build()).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val m = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                            ?.get("data").asSafeObj()?.get("Media").asSafeObj() ?: return@use null
                        val tObj = m["title"].asSafeObj()
                        val title = tObj?.get("english").asSafeStr() ?: tObj?.get("romaji").asSafeStr()
                            ?: tObj?.get("native").asSafeStr() ?: item.title
                        val cov = (m["coverImage"].asSafeObj()?.get("extraLarge").asSafeStr()
                            ?: m["coverImage"].asSafeObj()?.get("large").asSafeStr())
                            ?.let { LosslessCoverMapper.toLosslessUrl(it) }
                        val entry = m["mediaListEntry"].asSafeObj()
                        val st = when (entry?.get("status").asSafeStr()) {
                            "CURRENT" -> TrackingStatus.IN_PROGRESS
                            "PLANNING" -> TrackingStatus.PLAN_TO_TRACK
                            "COMPLETED" -> TrackingStatus.COMPLETED
                            "PAUSED" -> TrackingStatus.ON_HOLD
                            "DROPPED" -> TrackingStatus.DROPPED
                            else -> null
                        }
                        RemoteTrackerEntrySnapshot(
                            trackerKey = "ANILIST",
                            remoteId = alId.toString(),
                            title = title,
                            coverUrl = cov,
                            format = m["format"].asSafeStr(),
                            year = m["startDate"].asSafeObj()?.get("year").asSafeStr(),
                            remoteStatus = st,
                            remoteProgress = entry?.get("progress").asSafeInt()?.toDouble(),
                            remoteTotal = (m["episodes"].asSafeInt() ?: m["chapters"].asSafeInt())?.toDouble(),
                            remoteVolumes = entry?.get("progressVolumes").asSafeInt(),
                            remoteScore10 = (entry?.get("score") as? JsonPrimitive)?.takeIf { it !is JsonNull }?.floatOrNull,
                            remoteNote = entry?.get("notes").asSafeStr(),
                            isFavorite = m["isFavourite"]?.jsonPrimitive?.booleanOrNull,
                            rewatches = entry?.get("repeat").asSafeInt()
                        )
                    }
                }.getOrNull()
            }
        }
        "MAL" -> {
            val malId = item.malId ?: return@withContext null
            val seg = if (item.mediaType == MediaType.ANIME) "anime" else "manga"
            if (!tokens.malToken.isNullOrBlank()) {
                NetworkPacer.withGeneralPacing {
                    runCatching {
                        client.newCall(
                            Request.Builder()
                                .url("https://api.myanimelist.net/v2/$seg/$malId?fields=id,title,main_picture,media_type,start_date,num_episodes,num_chapters,my_list_status{status,score,num_episodes_watched,num_chapters_read,num_volumes_read,num_times_rewatched,num_times_reread,comments}")
                                .header("Authorization", "Bearer ${tokens.malToken}")
                                .header("User-Agent", "OmniTrack/1.0")
                                .get()
                                .build()
                        ).execute().use { resp ->
                            if (!resp.isSuccessful) return@use null
                            val o = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj() ?: return@use null
                            val ls = o["my_list_status"].asSafeObj()
                            val pic = o["main_picture"].asSafeObj()
                            val cov = (pic?.get("large").asSafeStr() ?: pic?.get("medium").asSafeStr())
                                ?.let { LosslessCoverMapper.toLosslessUrl(it) }
                            val st = when (ls?.get("status").asSafeStr()) {
                                "watching", "reading" -> TrackingStatus.IN_PROGRESS
                                "completed" -> TrackingStatus.COMPLETED
                                "on_hold" -> TrackingStatus.ON_HOLD
                                "dropped" -> TrackingStatus.DROPPED
                                "plan_to_watch", "plan_to_read" -> TrackingStatus.PLAN_TO_TRACK
                                else -> null
                            }
                            val prog = (ls?.get("num_episodes_watched") ?: ls?.get("num_chapters_read"))?.asSafeInt()?.toDouble()
                            val tot = (o["num_episodes"] ?: o["num_chapters"])?.asSafeInt()?.takeIf { it > 0 }?.toDouble()
                            RemoteTrackerEntrySnapshot(
                                trackerKey = "MAL",
                                remoteId = malId.toString(),
                                title = o["title"].asSafeStr() ?: item.title,
                                coverUrl = cov,
                                format = o["media_type"].asSafeStr()?.uppercase(),
                                year = o["start_date"].asSafeStr()?.take(4),
                                remoteStatus = st,
                                remoteProgress = prog,
                                remoteTotal = tot,
                                remoteVolumes = ls?.get("num_volumes_read").asSafeInt(),
                                remoteScore10 = ls?.get("score").asSafeInt()?.takeIf { it > 0 }?.toFloat(),
                                remoteNote = ls?.get("comments").asSafeStr(),
                                rewatches = (ls?.get("num_times_rewatched") ?: ls?.get("num_times_reread"))?.asSafeInt()
                            )
                        }
                    }.getOrNull()
                }
            } else {
                NetworkPacer.withJikanPacing {
                    runCatching {
                        client.newCall(
                            Request.Builder()
                                .url("https://api.jikan.moe/v4/$seg/$malId")
                                .header("User-Agent", "OmniTrack/1.0")
                                .get()
                                .build()
                        ).execute().use { resp ->
                            if (!resp.isSuccessful) return@use null
                            val o = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                                ?.get("data").asSafeObj() ?: return@use null
                            val jpg = o["images"].asSafeObj()?.get("jpg").asSafeObj()
                            RemoteTrackerEntrySnapshot(
                                trackerKey = "MAL",
                                remoteId = malId.toString(),
                                title = o["title_english"].asSafeStr() ?: o["title"].asSafeStr() ?: item.title,
                                coverUrl = (jpg?.get("large_image_url").asSafeStr() ?: jpg?.get("image_url").asSafeStr())
                                    ?.let { LosslessCoverMapper.toLosslessUrl(it) },
                                format = o["type"].asSafeStr(),
                                year = o["year"].asSafeStr(),
                                remoteTotal = (o["episodes"] ?: o["chapters"])?.asSafeInt()?.toDouble()
                            )
                        }
                    }.getOrNull()
                }
            }
        }
        "BANGUMI" -> {
            val bgmId = item.bangumiId ?: return@withContext null
            NetworkPacer.withBangumiPacing {
                runCatching {
                    val b = Request.Builder()
                        .url("https://api.bgm.tv/v0/subjects/$bgmId")
                        .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                    if (!tokens.bangumiToken.isNullOrBlank()) {
                        b.header("Authorization", "Bearer ${tokens.bangumiToken}")
                    }
                    client.newCall(b.build()).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val o = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj() ?: return@use null
                        val imgs = o["images"].asSafeObj()
                        RemoteTrackerEntrySnapshot(
                            trackerKey = "BANGUMI",
                            remoteId = bgmId.toString(),
                            title = o["name_cn"].asSafeStr() ?: o["name"].asSafeStr() ?: item.title,
                            coverUrl = (imgs?.get("large").asSafeStr() ?: imgs?.get("common").asSafeStr())
                                ?.let { LosslessCoverMapper.toLosslessUrl(it) },
                            format = "Bangumi",
                            year = o["date"].asSafeStr()?.take(4),
                            remoteTotal = o["eps"].asSafeInt()?.takeIf { it > 0 }?.toDouble()
                        )
                    }
                }.getOrNull()
            }
        }
        "TMDB" -> {
            val tId = item.tmdbId ?: return@withContext null
            val seg = if (item.mediaType == MediaType.MOVIE) "movie" else "tv"
            val key = PreferenceManager.cachedTmdbApiKey
            if (key.isBlank()) return@withContext null
            NetworkPacer.withTmdbPacing {
                runCatching {
                    client.newCall(
                        Request.Builder()
                            .url("https://api.themoviedb.org/3/$seg/$tId?api_key=$key")
                            .get()
                            .build()
                    ).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val o = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj() ?: return@use null
                        val p = o["poster_path"].asSafeStr()?.let {
                            LosslessCoverMapper.toLosslessUrl("https://image.tmdb.org/t/p/w500$it")
                        }
                        RemoteTrackerEntrySnapshot(
                            trackerKey = "TMDB",
                            remoteId = tId.toString(),
                            title = o["title"].asSafeStr() ?: o["name"].asSafeStr() ?: item.title,
                            coverUrl = p,
                            format = if (seg == "movie") "Movie" else "TV Series",
                            year = (o["release_date"].asSafeStr() ?: o["first_air_date"].asSafeStr())?.take(4),
                            remoteTotal = o["number_of_episodes"].asSafeInt()?.toDouble()
                        )
                    }
                }.getOrNull()
            }
        }
        "TRAKT" -> {
            val trId = item.traktId ?: return@withContext null
            val seg = if (item.mediaType == MediaType.MOVIE) "movies" else "shows"
            NetworkPacer.withGeneralPacing {
                runCatching {
                    client.newCall(
                        Request.Builder()
                            .url("https://api.trakt.tv/$seg/$trId?extended=full")
                            .header("trakt-api-version", "2")
                            .header("trakt-api-key", TrackerAccountVerifier.TRAKT_CLIENT_ID)
                            .header("User-Agent", "OmniTrack/1.0 (Android)")
                            .get()
                            .build()
                    ).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val o = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj() ?: return@use null
                        val tmdbId = o["ids"].asSafeObj()?.get("tmdb").asSafeLong() ?: item.tmdbId
                        RemoteTrackerEntrySnapshot(
                            trackerKey = "TRAKT",
                            remoteId = trId.toString(),
                            title = o["title"].asSafeStr() ?: item.title,
                            coverUrl = fetchTmdbPosterCached(if (item.mediaType == MediaType.MOVIE) "movie" else "tv", tmdbId),
                            format = if (seg == "movies") "Movie" else "TV Series",
                            year = o["year"].asSafeStr(),
                            remoteTotal = o["aired_episodes"].asSafeInt()?.toDouble()
                        )
                    }
                }.getOrNull()
            }
        }
        "SIMKL" -> {
            val sId = item.simklId ?: return@withContext null
            val seg = when (item.mediaType) {
                MediaType.MOVIE -> "movies"
                MediaType.ANIME -> "anime"
                else -> "tv"
            }
            NetworkPacer.withGeneralPacing {
                runCatching {
                    client.newCall(
                        Request.Builder()
                            .url("https://api.simkl.com/$seg/$sId?client_id=${TrackerAccountVerifier.SIMKL_CLIENT_ID}&extended=full")
                            .header("User-Agent", "OmniTrack/1.0 (Android)")
                            .get()
                            .build()
                    ).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val o = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj() ?: return@use null
                        val poster = o["poster"].asSafeStr()?.let { "https://simkl.in/posters/${it}_m.jpg" }
                        RemoteTrackerEntrySnapshot(
                            trackerKey = "SIMKL",
                            remoteId = sId.toString(),
                            title = o["title"].asSafeStr() ?: item.title,
                            coverUrl = poster,
                            format = seg.uppercase(),
                            year = o["year"].asSafeStr(),
                            remoteTotal = o["total_episodes"].asSafeInt()?.toDouble()
                        )
                    }
                }.getOrNull()
            }
        }
        "HARDCOVER" -> {
            val hcId = item.hardcoverId?.takeIf { it.isNotBlank() } ?: return@withContext null
            val hcToken = tokens.hardcoverToken?.trim().orEmpty()
            if (hcToken.isBlank()) return@withContext null
            val hc = HardcoverApiClient(client)
            val userRec = hc.fetchUserBookEntry(hcToken, hcId)
            if (userRec != null) {
                RemoteTrackerEntrySnapshot(
                    trackerKey = "HARDCOVER",
                    remoteId = hcId,
                    title = userRec.title,
                    coverUrl = userRec.coverUrl?.let { LosslessCoverMapper.toLosslessUrl(it) },
                    format = userRec.author ?: "Hardcover Book",
                    year = userRec.releaseYear,
                    remoteStatus = userRec.status,
                    remoteProgress = userRec.currentPage,
                    remoteTotal = userRec.pages?.toDouble(),
                    remoteScore10 = userRec.userRating10
                )
            } else {
                val details = hc.fetchBookDetails(hcToken, hcId, item.title, item.bookAuthor) ?: return@withContext null
                RemoteTrackerEntrySnapshot(
                    trackerKey = "HARDCOVER",
                    remoteId = details.hardcoverId,
                    title = details.title,
                    coverUrl = details.coverUrl?.let { LosslessCoverMapper.toLosslessUrl(it) },
                    format = details.authorName ?: "Book",
                    year = details.releaseYear,
                    remoteTotal = details.pages?.toDouble()
                )
            }
        }
        "VNDB" -> {
            val vId = item.vndbId?.takeIf { it.isNotBlank() } ?: return@withContext null
            NetworkPacer.withVndbPacing {
                runCatching {
                    val payload = buildJsonObject {
                        put("filters", buildJsonArray { add(JsonPrimitive("id")); add(JsonPrimitive("=")); add(JsonPrimitive(vId)) })
                        put("fields", "id,title,released,rating,image{url}")
                        put("results", 1)
                    }.toString()
                    val baseSnap = client.newCall(
                        Request.Builder()
                            .url("https://api.vndb.org/kana/vn")
                            .header("User-Agent", "OmniTrack/1.0")
                            .post(payload.toRequestBody("application/json".toMediaType()))
                            .build()
                    ).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val o = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                            ?.get("results").asSafeArr()?.firstOrNull()?.asSafeObj() ?: return@use null
                        RemoteTrackerEntrySnapshot(
                            trackerKey = "VNDB",
                            remoteId = vId,
                            title = o["title"].asSafeStr() ?: item.title,
                            coverUrl = o["image"].asSafeObj()?.get("url").asSafeStr(),
                            format = "Visual Novel",
                            year = o["released"].asSafeStr()?.take(4),
                            remoteScore10 = o["rating"].asSafeInt()?.let { it / 10f }
                        )
                    } ?: return@runCatching null

                    val vndbTok = tokens.vndbToken?.trim().orEmpty()
                    if (vndbTok.isBlank()) return@runCatching baseSnap

                    val userId = runCatching {
                        client.newCall(
                            Request.Builder()
                                .url("https://api.vndb.org/kana/authinfo")
                                .header("Authorization", "Token $vndbTok")
                                .header("User-Agent", "OmniTrack/1.0")
                                .get()
                                .build()
                        ).execute().use { r ->
                            if (r.isSuccessful) json.parseToJsonElement(r.body?.string().orEmpty()).asSafeObj()?.get("id").asSafeStr() else null
                        }
                    }.getOrNull() ?: return@runCatching baseSnap

                    val ulistPayload = buildJsonObject {
                        put("user", userId)
                        put("filters", buildJsonArray { add(JsonPrimitive("id")); add(JsonPrimitive("=")); add(JsonPrimitive(vId)) })
                        put("fields", "id,vote,notes,started,finished,labels.label")
                        put("results", 1)
                    }.toString()

                    val uEntry = runCatching {
                        client.newCall(
                            Request.Builder()
                                .url("https://api.vndb.org/kana/ulist")
                                .header("Authorization", "Token $vndbTok")
                                .header("User-Agent", "OmniTrack/1.0")
                                .post(ulistPayload.toRequestBody("application/json".toMediaType()))
                                .build()
                        ).execute().use { r ->
                            if (!r.isSuccessful) return@use null
                            json.parseToJsonElement(r.body?.string().orEmpty()).asSafeObj()
                                ?.get("results").asSafeArr()?.firstOrNull()?.asSafeObj()
                        }
                    }.getOrNull() ?: return@runCatching baseSnap

                    val labels = uEntry["labels"].asSafeArr()?.mapNotNull { it.asSafeObj()?.get("label").asSafeStr()?.lowercase() }.orEmpty()
                    val st = when {
                        labels.any { "finished" in it } -> TrackingStatus.COMPLETED
                        labels.any { "playing" in it } -> TrackingStatus.IN_PROGRESS
                        labels.any { "stalled" in it || "hold" in it } -> TrackingStatus.ON_HOLD
                        labels.any { "dropped" in it } -> TrackingStatus.DROPPED
                        labels.any { "wishlist" in it } -> TrackingStatus.PLAN_TO_TRACK
                        else -> null
                    }
                    val userScore = uEntry["vote"].asSafeInt()?.takeIf { it > 0 }?.let { it / 10f }
                    baseSnap.copy(
                        remoteStatus = st ?: baseSnap.remoteStatus,
                        remoteScore10 = userScore ?: baseSnap.remoteScore10,
                        remoteNote = uEntry["notes"].asSafeStr() ?: baseSnap.remoteNote,
                        startedAtMs = parseYmdToEpochMs(uEntry["started"].asSafeStr()) ?: baseSnap.startedAtMs,
                        finishedAtMs = parseYmdToEpochMs(uEntry["finished"].asSafeStr()) ?: baseSnap.finishedAtMs
                    )
                }.getOrNull()
            }
        }
        "COMICK" -> {
            val cid = item.comickId?.takeIf { it.isNotBlank() } ?: return@withContext null
            if (com.omnitrack.app.data.network.ApiHostCooldown.isCoolingDown(com.omnitrack.app.data.network.ApiHostCooldown.HOST_COMICK)) {
                return@withContext null
            }
            NetworkPacer.withGeneralPacing {
                runCatching {
                    val enc = URLEncoder.encode(cid, "UTF-8")
                    com.omnitrack.app.data.network.ApiHostCooldown.comickFastClient(client).newCall(
                        Request.Builder()
                            .url("https://api.comick.io/comic/$enc")
                            .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                            .header("Referer", "https://comick.io")
                            .get()
                            .build()
                    ).execute().use { resp ->
                        com.omnitrack.app.data.network.ApiHostCooldown.recordIfTransientFailure(
                            com.omnitrack.app.data.network.ApiHostCooldown.HOST_COMICK,
                            resp
                        )
                        if (!resp.isSuccessful) return@use null
                        val comic = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                            ?.get("comic").asSafeObj() ?: return@use null
                        val b2 = comic["md_covers"].asSafeArr()?.firstOrNull()?.asSafeObj()?.get("b2key").asSafeStr()
                        RemoteTrackerEntrySnapshot(
                            trackerKey = "COMICK",
                            remoteId = cid,
                            title = comic["title"].asSafeStr() ?: item.title,
                            coverUrl = b2?.let { "https://meo.comick.picture/$it" },
                            format = comic["country"].asSafeStr()?.uppercase() ?: "Manga",
                            year = comic["year"].asSafeStr(),
                            remoteTotal = comic["last_chapter"].asSafeStr()?.toDoubleOrNull()
                        )
                    }
                }.getOrNull()
            }
        }
        "STEAM" -> {
            val sId = item.steamAppId ?: return@withContext null
            RemoteTrackerEntrySnapshot(
                trackerKey = "STEAM",
                remoteId = sId.toString(),
                title = item.title,
                coverUrl = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$sId/library_600x900_2x.jpg",
                format = "Steam Game",
                remoteProgress = item.playtimeHours
            )
        }
        "IGDB" -> {
            val igId = item.igdbId ?: return@withContext null
            val cid = PreferenceManager.cachedIgdbClientId
            val sec = PreferenceManager.cachedIgdbClientSecret
            val g = if (cid.isNotBlank() && sec.isNotBlank()) {
                IgdbApiClient(client).searchGamesList(cid, sec, item.title, 5)
                    .firstOrNull { it.igdbId == igId }
            } else null
            RemoteTrackerEntrySnapshot(
                trackerKey = "IGDB",
                remoteId = igId.toString(),
                title = g?.title ?: item.title,
                coverUrl = g?.coverUrl?.takeIf { it.isNotBlank() } ?: item.coverUrl.takeIf { it.isNotBlank() },
                format = "IGDB Game",
                year = g?.releaseYear ?: item.releaseYear
            )
        }
        else -> null
    }
}

/**
 * Pulls remote progress/status/score/note/cover snapshot from [trackerKey], persists updated
 * snapshot metadata in [MediaItemEntity.matchedTrackerMetaJson], and merges remote progress/rating/notes.
 */

internal suspend fun TrackerSyncEngine.pullFromTrackerImpl(
    trackerKey: String,
    item: MediaItemEntity
): Pair<MediaItemEntity?, TrackerSyncOutcome> = withContext(Dispatchers.IO) {
    val key = trackerKey.uppercase()
    if (key == "MDBLIST") {
        val tokens = tokenManager.tokens.firstOrNull()
        val auth = resolveMdblistAuth(tokens)
        if (auth.isNullOrBlank()) {
            return@withContext null to TrackerSyncOutcome("MDBLIST", false, null, "MDBList tracker not signed in")
        }
        val isMovieLike = item.mediaType == MediaType.MOVIE ||
            (item.mediaType == MediaType.ANIME && (item.totalProgress ?: 0.0) == 1.0)
        val msg = syncSingleItemFromMdblist(item, auth, isMovieLike)
        val refreshed = if (item.id > 0L) repository.getMediaByIdOnce(item.id) ?: item else item
        return@withContext refreshed to TrackerSyncOutcome("MDBLIST", true, 200, msg ?: "Synced latest state from MDBList")
    }
    val snap = fetchMatchedTrackerSnapshot(key, item)
        ?: return@withContext null to TrackerSyncOutcome(key, false, null, "Could not fetch $key entry")
    val nextSnaps = TrackerMetadataCodec.decodeMatchedSnapshots(item.matchedTrackerMetaJson).toMutableMap()
    nextSnaps[key] = snap

    var updated = item.copy(
        matchedTrackerMetaJson = TrackerMetadataCodec.encodeMatchedSnapshots(nextSnaps),
        totalProgress = if (item.id > 0L && item.id in PreferenceManager.cachedManualTotalProgressIds) item.totalProgress else item.totalProgress?.takeIf { it > 0.0 } ?: snap.remoteTotal,
        currentProgress = snap.remoteProgress ?: item.currentProgress,
        volumesProgress = snap.remoteVolumes ?: item.volumesProgress,
        userRating = snap.remoteScore10?.takeIf { it > 0f } ?: item.userRating,
        personalNotes = item.personalNotes?.takeIf { it.isNotBlank() } ?: snap.remoteNote,
        rewatchCount = maxOf(item.rewatchCount, snap.rewatches ?: 0),
        status = snap.remoteStatus ?: item.status
    )
    if (key == "ANILIST" && snap.isFavorite != null) {
        updated = updated.copy(anilistFavorite = snap.isFavorite, isFavorite = item.isFavorite || snap.isFavorite)
    }
    if (item.id > 0L) {
        repository.updateMedia(updated)
    }
    if (key == "TRAKT" && item.id > 0L) {
        val traktRatingMsg = pullTraktRatingsForItem(updated)
        val refreshed = repository.getMediaByIdOnce(item.id) ?: updated
        return@withContext refreshed to TrackerSyncOutcome(key, true, 200, traktRatingMsg ?: "Pulled latest state from $key")
    }
    updated to TrackerSyncOutcome(key, true, 200, "Pulled latest state from $key")
}

/**
 * Removes an entry from a remote tracker's cloud list.
 * Supports AniList, MyAnimeList, Trakt, SIMKL, VNDB, TMDb rating, and Hardcover.
 */
