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
internal suspend fun EnrichmentRepository.fetchUserMediaListImpl(userId: Int, isAnime: Boolean): List<UserMediaListItem> = withContext(Dispatchers.IO) {
    if (userId <= 0) return@withContext emptyList()
    val mediaTypeStr = if (isAnime) "ANIME" else "MANGA"
    val cacheKey = "${userId}_$mediaTypeStr"
    val cached = userMediaListCache[cacheKey]
    if (cached != null && cached.isNotEmpty()) {
        return@withContext cached
    }
    val query = """
        query (${'$'}userId: Int, ${'$'}type: MediaType) {
          MediaListCollection(userId: ${'$'}userId, type: ${'$'}type) {
            lists {
              status
              entries {
                id
                status
                score(format: POINT_10_DECIMAL)
                progress
                mediaId
                media {
                  id
                  title { userPreferred english romaji }
                  coverImage { extraLarge large }
                  format
                  type
                  episodes
                  chapters
                }
              }
            }
          }
        }
    """.trimIndent()

    val jsonPayload = buildJsonObject {
        put("query", query)
        put("variables", buildJsonObject {
            put("userId", userId)
            put("type", mediaTypeStr)
        })
    }.toString()

    try {
        val req = Request.Builder()
            .url("https://graphql.anilist.co")
            .post(jsonPayload.toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "OmniTrack/1.0")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use emptyList()
            val body = resp.body?.string() ?: return@use emptyList()
            val root = json.parseToJsonElement(body).jsonObject
            val lists = root["data"]?.jsonObject?.get("MediaListCollection")?.jsonObject?.get("lists")?.jsonArray.orEmpty()
            val result = mutableListOf<UserMediaListItem>()
            for (lElem in lists) {
                val entries = lElem.jsonObject["entries"]?.jsonArray.orEmpty()
                for (eElem in entries) {
                    val e = eElem.jsonObject
                    val id = e["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                    val mediaId = e["mediaId"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                    val status = e["status"].cleanString() ?: "PLANNING"
                    val score = e["score"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: 0f
                    val progress = e["progress"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                    val media = e["media"]?.jsonObject ?: continue
                    val title = media["title"]?.jsonObject?.get("userPreferred").cleanString()
                        ?: media["title"]?.jsonObject?.get("english").cleanString()
                        ?: media["title"]?.jsonObject?.get("romaji").cleanString()
                        ?: "Title"
                    val cover = media["coverImage"]?.jsonObject?.get("extraLarge").cleanString()
                        ?: media["coverImage"]?.jsonObject?.get("large").cleanString()
                        ?: ""
                    val format = media["format"].cleanString()
                    val eps = media["episodes"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val chaps = media["chapters"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    result.add(
                        UserMediaListItem(
                            id = id,
                            mediaId = mediaId,
                            title = title,
                            coverUrl = cover,
                            status = status,
                            score = score,
                            progress = progress,
                            totalProgress = if (isAnime) eps else chaps,
                            format = format,
                            mediaType = if (isAnime) MediaType.ANIME else MediaType.MANGA
                        )
                    )
                }
            }
            val distinct = result.distinctBy { it.mediaId }
            if (distinct.isNotEmpty()) {
                userMediaListCache[cacheKey] = distinct
            }
            distinct
        }
    } catch (_: Exception) {
        emptyList()
    }
}

internal suspend fun EnrichmentRepository.toggleFollowUserImpl(userId: Int, userAuthToken: String): Boolean = withContext(Dispatchers.IO) {
    if (userAuthToken.isBlank() || userId <= 0) return@withContext false
    val mutation = """
        mutation (${'$'}userId: Int) {
          ToggleFollow(userId: ${'$'}userId) {
            id
            isFollowing
          }
        }
    """.trimIndent()
    try {
        val jsonPayload = buildJsonObject {
            put("query", mutation)
            put("variables", buildJsonObject { put("userId", userId) })
        }.toString()

        val req = Request.Builder()
            .url("https://graphql.anilist.co")
            .post(jsonPayload.toRequestBody("application/json".toMediaType()))
            .header("Authorization", "Bearer $userAuthToken")
            .header("User-Agent", "OmniTrack/1.0")
            .build()

        client.newCall(req).execute().use { resp ->
            resp.isSuccessful
        }
    } catch (_: Exception) {
        false
    }
}

internal suspend fun EnrichmentRepository.sendDirectMessageImpl(recipientId: Int, message: String, userAuthToken: String): Boolean = withContext(Dispatchers.IO) {
    if (userAuthToken.isBlank() || recipientId <= 0 || message.isBlank()) return@withContext false
    val mutation = """
        mutation (${'$'}recipientId: Int, ${'$'}message: String) {
          SaveMessageActivity(recipientId: ${'$'}recipientId, message: ${'$'}message, private: true) {
            id
          }
        }
    """.trimIndent()
    try {
        val jsonPayload = buildJsonObject {
            put("query", mutation)
            put("variables", buildJsonObject {
                put("recipientId", recipientId)
                put("message", message)
            })
        }.toString()

        val req = Request.Builder()
            .url("https://graphql.anilist.co")
            .post(jsonPayload.toRequestBody("application/json".toMediaType()))
            .header("Authorization", "Bearer $userAuthToken")
            .header("User-Agent", "OmniTrack/1.0")
            .build()

        client.newCall(req).execute().use { resp ->
            resp.isSuccessful
        }
    } catch (_: Exception) {
        false
    }
}

