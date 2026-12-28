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

internal suspend fun TrackerSyncEngine.deleteRemoteEntryImpl(
    trackerKey: String,
    item: MediaItemEntity
): TrackerSyncOutcome = withContext(Dispatchers.IO) {
    val tokens = tokenManager.tokens.firstOrNull() ?: TrackerTokens()
    when (val key = trackerKey.uppercase()) {
        "ANILIST" -> {
            val tok = tokens.anilistToken?.trim().orEmpty()
            val alId = item.anilistId
            if (tok.isBlank()) return@withContext TrackerSyncOutcome(key, false, null, "AniList not signed in")
            if (alId == null) return@withContext TrackerSyncOutcome(key, false, null, "AniList ID not bound")
            NetworkPacer.withAniListPacing {
                runCatching {
                    val findPayload = buildJsonObject {
                        put("query", "query(${'$'}mId: Int) { Media(id: ${'$'}mId) { mediaListEntry { id } } }")
                        putJsonObject("variables") { put("mId", alId.toInt()) }
                    }.toString()
                    val entryId = client.newCall(
                        Request.Builder()
                            .url("https://graphql.anilist.co")
                            .header("Authorization", "Bearer $tok")
                            .post(findPayload.toRequestBody("application/json".toMediaType()))
                            .build()
                    ).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            return@withAniListPacing TrackerSyncOutcome(key, false, resp.code, "AniList HTTP ${resp.code}")
                        }
                        json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                            ?.get("data").asSafeObj()?.get("Media").asSafeObj()
                            ?.get("mediaListEntry").asSafeObj()?.get("id").asSafeInt()
                    } ?: return@withAniListPacing TrackerSyncOutcome(key, true, 200, "Already removed from AniList")

                    val delPayload = buildJsonObject {
                        put("query", "mutation(${'$'}id: Int) { DeleteMediaListEntry(id: ${'$'}id) { deleted } }")
                        putJsonObject("variables") { put("id", entryId) }
                    }.toString()
                    client.newCall(
                        Request.Builder()
                            .url("https://graphql.anilist.co")
                            .header("Authorization", "Bearer $tok")
                            .post(delPayload.toRequestBody("application/json".toMediaType()))
                            .build()
                    ).execute().use { resp ->
                        val code = resp.code
                        if (!resp.isSuccessful) {
                            AppLogger.w("TrackerSync", "service=ANILIST op=delete http=$code")
                            TrackerSyncOutcome(key, false, code, "AniList delete HTTP $code")
                        } else {
                            TrackerSyncOutcome(key, true, code, "Deleted from AniList")
                        }
                    }
                }.getOrElse {
                    if (it is CancellationException) throw it
                    TrackerSyncOutcome(key, false, null, "AniList delete failed (${it.javaClass.simpleName})")
                }
            }
        }
        "MAL" -> {
            val tok = tokens.malToken?.trim().orEmpty()
            val malId = item.malId
            if (tok.isBlank()) return@withContext TrackerSyncOutcome(key, false, null, "MAL not signed in")
            if (malId == null) return@withContext TrackerSyncOutcome(key, false, null, "MAL ID not bound")
            val seg = if (item.mediaType == MediaType.ANIME) "anime" else "manga"
            NetworkPacer.withGeneralPacing {
                runCatching {
                    client.newCall(
                        Request.Builder()
                            .url("https://api.myanimelist.net/v2/$seg/$malId/my_list_status")
                            .header("Authorization", "Bearer $tok")
                            .header("User-Agent", "OmniTrack/1.0")
                            .delete()
                            .build()
                    ).execute().use { resp ->
                        val code = resp.code
                        if (resp.isSuccessful || code == 404) {
                            TrackerSyncOutcome(key, true, code, "Deleted from MyAnimeList")
                        } else {
                            AppLogger.w("TrackerSync", "service=MAL op=delete http=$code")
                            TrackerSyncOutcome(key, false, code, "MAL delete HTTP $code")
                        }
                    }
                }.getOrElse {
                    if (it is CancellationException) throw it
                    TrackerSyncOutcome(key, false, null, "MAL delete failed (${it.javaClass.simpleName})")
                }
            }
        }
        "TRAKT" -> {
            val tok = tokens.traktToken?.trim().orEmpty()
            if (tok.isBlank()) return@withContext TrackerSyncOutcome(key, false, null, "Trakt not signed in")
            if (item.traktId == null && item.tmdbId == null && item.imdbId.isNullOrBlank()) {
                return@withContext TrackerSyncOutcome(key, false, null, "No Trakt/TMDb ID bound")
            }
            val arrayKey = if (item.mediaType == MediaType.MOVIE) "movies" else "shows"
            val payload = buildJsonObject {
                put(arrayKey, buildJsonArray {
                    add(buildJsonObject {
                        putJsonObject("ids") {
                            item.traktId?.let { put("trakt", it.toInt()) }
                            item.tmdbId?.let { put("tmdb", it.toInt()) }
                            item.imdbId?.takeIf { it.isNotBlank() }?.let { put("imdb", it) }
                        }
                    })
                })
            }.toString()
            NetworkPacer.withGeneralPacing {
                runCatching {
                    val r1 = client.newCall(
                        Request.Builder()
                            .url("https://api.trakt.tv/sync/watchlist/remove")
                            .header("Authorization", "Bearer $tok")
                            .header("trakt-api-version", "2")
                            .header("trakt-api-key", TrackerAccountVerifier.TRAKT_CLIENT_ID)
                            .post(payload.toRequestBody("application/json".toMediaType()))
                            .build()
                    ).execute().use { it.code }
                    val r2 = client.newCall(
                        Request.Builder()
                            .url("https://api.trakt.tv/sync/history/remove")
                            .header("Authorization", "Bearer $tok")
                            .header("trakt-api-version", "2")
                            .header("trakt-api-key", TrackerAccountVerifier.TRAKT_CLIENT_ID)
                            .post(payload.toRequestBody("application/json".toMediaType()))
                            .build()
                    ).execute().use { it.code }
                    val ok = r1 in 200..299 || r2 in 200..299
                    if (ok) TrackerSyncOutcome(key, true, r2, "Removed from Trakt")
                    else TrackerSyncOutcome(key, false, r2, "Trakt remove HTTP $r2")
                }.getOrElse {
                    if (it is CancellationException) throw it
                    TrackerSyncOutcome(key, false, null, "Trakt remove failed")
                }
            }
        }
        "SIMKL" -> {
            val tok = tokens.simklToken?.trim().orEmpty()
            if (tok.isBlank()) return@withContext TrackerSyncOutcome(key, false, null, "SIMKL not signed in")
            val arrayName = if (item.mediaType == MediaType.MOVIE) "movies" else "shows"
            val payload = buildJsonObject {
                put(arrayName, buildJsonArray {
                    add(buildJsonObject {
                        putJsonObject("ids") {
                            item.simklId?.let { put("simkl", it.toInt()) }
                            item.tmdbId?.let { put("tmdb", it.toInt()) }
                            item.malId?.let { put("mal", it.toInt()) }
                        }
                    })
                })
            }.toString()
            NetworkPacer.withGeneralPacing {
                runCatching {
                    client.newCall(
                        Request.Builder()
                            .url("https://api.simkl.com/sync/history/remove")
                            .header("Authorization", "Bearer $tok")
                            .header("simkl-api-key", TrackerAccountVerifier.SIMKL_CLIENT_ID)
                            .header("Content-Type", "application/json")
                            .post(payload.toRequestBody("application/json".toMediaType()))
                            .build()
                    ).execute().use { resp ->
                        if (resp.isSuccessful) TrackerSyncOutcome(key, true, resp.code, "Removed from SIMKL")
                        else TrackerSyncOutcome(key, false, resp.code, "SIMKL remove HTTP ${resp.code}")
                    }
                }.getOrElse {
                    if (it is CancellationException) throw it
                    TrackerSyncOutcome(key, false, null, "SIMKL remove failed")
                }
            }
        }
        "VNDB" -> {
            val tok = tokens.vndbToken?.trim().orEmpty()
            val vId = item.vndbId?.takeIf { it.isNotBlank() }
            if (tok.isBlank()) return@withContext TrackerSyncOutcome(key, false, null, "VNDB not signed in")
            if (vId == null) return@withContext TrackerSyncOutcome(key, false, null, "VNDB ID not bound")
            NetworkPacer.withVndbPacing {
                runCatching {
                    client.newCall(
                        Request.Builder()
                            .url("https://api.vndb.org/kana/ulist/$vId")
                            .header("Authorization", "token $tok")
                            .header("User-Agent", "OmniTrack/1.0")
                            .delete()
                            .build()
                    ).execute().use { resp ->
                        if (resp.isSuccessful || resp.code == 404) TrackerSyncOutcome(key, true, resp.code, "Removed from VNDB")
                        else TrackerSyncOutcome(key, false, resp.code, "VNDB delete HTTP ${resp.code}")
                    }
                }.getOrElse {
                    if (it is CancellationException) throw it
                    TrackerSyncOutcome(key, false, null, "VNDB remove failed")
                }
            }
        }
        "TMDB" -> {
            val tok = tokens.tmdbToken?.trim().orEmpty()
            val sid = tokens.tmdbSessionId?.trim().orEmpty()
            val tId = item.tmdbId
            if (tok.isBlank()) return@withContext TrackerSyncOutcome(key, false, null, "TMDb not signed in")
            if (sid.isBlank()) return@withContext TrackerSyncOutcome(key, false, null, "Sign in to TMDb in Tracker Accounts to remove remote rating")
            if (tId == null) return@withContext TrackerSyncOutcome(key, false, null, "TMDb ID not bound")
            val seg = if (item.mediaType == MediaType.MOVIE) "movie" else "tv"
            val isJwt = TrackerAccountVerifier.isTmdbV4Jwt(tok)
            val encSid = URLEncoder.encode(sid, "UTF-8")
            val url = if (isJwt) {
                "https://api.themoviedb.org/3/$seg/$tId/rating?session_id=$encSid"
            } else {
                "https://api.themoviedb.org/3/$seg/$tId/rating?api_key=${URLEncoder.encode(tok, "UTF-8")}&session_id=$encSid"
            }
            NetworkPacer.withTmdbPacing {
                runCatching {
                    val reqBuilder = Request.Builder()
                        .url(url)
                        .delete()
                    if (isJwt) reqBuilder.header("Authorization", "Bearer $tok")
                    client.newCall(reqBuilder.build()).execute().use { resp ->
                        if (resp.isSuccessful || resp.code == 404) TrackerSyncOutcome(key, true, resp.code, "TMDb rating removed")
                        else TrackerSyncOutcome(key, false, resp.code, "TMDb delete HTTP ${resp.code}")
                    }
                }.getOrElse {
                    if (it is CancellationException) throw it
                    TrackerSyncOutcome(key, false, null, "TMDb remove failed")
                }
            }
        }
        "HARDCOVER" -> {
            val tok = tokens.hardcoverToken?.trim().orEmpty()
            val hcId = item.hardcoverId?.takeIf { it.isNotBlank() }
            if (tok.isBlank()) return@withContext TrackerSyncOutcome(key, false, null, "Hardcover not signed in")
            if (hcId == null) return@withContext TrackerSyncOutcome(key, false, null, "Hardcover ID not bound")
            val hcClient = HardcoverApiClient(client)
            val (ok, code) = hcClient.deleteUserBook(tok, hcId)
            if (ok) TrackerSyncOutcome(key, true, code ?: 200, "Removed from Hardcover")
            else TrackerSyncOutcome(key, false, code, hcClient.lastError ?: "Hardcover remove failed")
        }
        else -> TrackerSyncOutcome(key, true, null, "$key unlinked locally (no remote delete endpoint)")
    }
}
