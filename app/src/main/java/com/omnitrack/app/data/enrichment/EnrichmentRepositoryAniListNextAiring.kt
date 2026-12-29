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

// Split from EnrichmentRepository.kt (pure move, no behaviour change). See review packet.

internal suspend fun EnrichmentRepository.fetchAniListNextAiringImpl(title: String, seasonNumber: Int? = null): com.omnitrack.app.data.model.NextAiringEpisode? = withContext(Dispatchers.IO) {
    try {
        val query = """
            query (${'$'}search: String) {
              Page(page: 1, perPage: 8) {
                media(search: ${'$'}search, type: ANIME) {
                  id
                  title { romaji english }
                  status
                  episodes
                  nextAiringEpisode {
                    airingAt
                    timeUntilAiring
                    episode
                  }
                }
              }
            }
        """.trimIndent()

        val baseTitle = extractSeriesBaseTitle(title)
        val cleanTitle = title.replace(Regex("[:\\-_–]"), " ").trim()
        val searchQueries = mutableListOf<String>()
        if (seasonNumber != null && seasonNumber > 1) {
            searchQueries.add("$baseTitle Season $seasonNumber")
            searchQueries.add("$cleanTitle Season $seasonNumber")
        }
        searchQueries.add(title)
        searchQueries.add(cleanTitle)
        searchQueries.add(baseTitle)

        for (sq in searchQueries.distinct()) {
            val jsonPayload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("search", sq)
                }
            }.toString()
            val req = Request.Builder()
                .url("https://graphql.anilist.co")
                .post(jsonPayload.toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "OmniTrack/1.0")
                .build()

            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string() ?: return@use
                    val root = json.parseToJsonElement(body).jsonObject
                    val mediaList = root["data"]?.jsonObject?.get("Page")?.jsonObject?.get("media")?.jsonArray.orEmpty()
                    for (itemElem in mediaList) {
                        val mediaObj = itemElem.jsonObject
                        val tObj = mediaObj["title"]?.jsonObject
                        val eng = tObj?.get("english")?.jsonPrimitive?.contentOrNull
                        val rom = tObj?.get("romaji")?.jsonPrimitive?.contentOrNull
                        if (!isTitleMatchingBase(baseTitle, eng, rom)) continue
                        val nextAiring = mediaObj["nextAiringEpisode"]?.let { if (it is kotlinx.serialization.json.JsonObject) it else null }
                        if (nextAiring != null) {
                            val ep = nextAiring["episode"]?.jsonPrimitive?.content?.toIntOrNull() ?: continue
                            val airingAt = nextAiring["airingAt"]?.jsonPrimitive?.content?.toLongOrNull()
                            val timeUntil = nextAiring["timeUntilAiring"]?.jsonPrimitive?.content?.toLongOrNull()
                            val mediaTitle = eng ?: rom

                            return@withContext com.omnitrack.app.data.model.NextAiringEpisode(
                                seasonNumber = seasonNumber,
                                episodeNumber = ep,
                                title = mediaTitle,
                                airingAtEpochSec = airingAt,
                                timeUntilAiringSec = timeUntil
                            )
                        }
                    }
                }
            }
        }
        null
    } catch (_: Exception) {
        null
    }
}
