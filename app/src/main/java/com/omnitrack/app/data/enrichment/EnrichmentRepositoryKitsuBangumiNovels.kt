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
internal suspend fun EnrichmentRepository.fetchKitsuNovelDetailsImpl(title: String): KitsuNovelDetails? = withContext(Dispatchers.IO) {
    val cleanQuery = stripNovelEditionSuffix(title)
    if (cleanQuery.isBlank()) return@withContext null
    val cacheKey = cleanQuery.lowercase()
    kitsuNovelDetailsCache[cacheKey]?.let { return@withContext it }

    NetworkPacer.coalesce("kitsu_novel_$cacheKey") {
        kitsuNovelDetailsCache[cacheKey]?.let { return@coalesce it }
        NetworkPacer.withGeneralPacing {
            try {
                val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
                val req = Request.Builder()
                    .url("https://kitsu.io/api/edge/manga?filter[text]=$encoded&filter[subtype]=novel&include=categories&page[limit]=5")
                    .header("Accept", "application/vnd.api+json")
                    .header("User-Agent", "OmniTrack/1.0")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withGeneralPacing null
                    val body = resp.body?.string() ?: return@withGeneralPacing null
                    val root = json.parseToJsonElement(body) as? JsonObject ?: return@withGeneralPacing null
                    val data = (root["data"] as? JsonArray).orEmpty()
                    val matchedNode = data.firstOrNull { elem ->
                        val attrs = (elem as? JsonObject)?.get("attributes") as? JsonObject ?: return@firstOrNull false
                        val titles = attrs["titles"] as? JsonObject
                        isNovelTitleMatch(
                            cleanQuery,
                            listOf(
                                attrs["canonicalTitle"].cleanString(),
                                titles?.get("en").cleanString(),
                                titles?.get("en_us").cleanString(),
                                titles?.get("en_jp").cleanString(),
                                titles?.get("ja_jp").cleanString()
                            )
                        )
                    } as? JsonObject ?: return@withGeneralPacing null

                    val kitsuId = matchedNode["id"].cleanString() ?: return@withGeneralPacing null
                    val attrs = matchedNode["attributes"] as? JsonObject ?: return@withGeneralPacing null
                    val cats = (root["included"] as? JsonArray).orEmpty()
                        .filter { (it as? JsonObject)?.get("type").cleanString() == "categories" }
                        .mapNotNull { ((it as? JsonObject)?.get("attributes") as? JsonObject)?.get("title").cleanString() }
                        .distinct()

                    val res = KitsuNovelDetails(
                        kitsuId = kitsuId,
                        title = attrs["canonicalTitle"].cleanString() ?: cleanQuery,
                        synopsis = attrs["synopsis"].cleanString() ?: attrs["description"].cleanString(),
                        chapterCount = (attrs["chapterCount"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()?.takeIf { it > 0 },
                        volumeCount = (attrs["volumeCount"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()?.takeIf { it > 0 },
                        status = attrs["status"].cleanString(),
                        score = (attrs["averageRating"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()?.let { it / 10f },
                        posterUrl = (attrs["posterImage"] as? JsonObject)?.get("original").cleanString()
                            ?: (attrs["posterImage"] as? JsonObject)?.get("large").cleanString(),
                        bannerUrl = (attrs["coverImage"] as? JsonObject)?.get("original").cleanString()
                            ?: (attrs["coverImage"] as? JsonObject)?.get("large").cleanString(),
                        categories = cats
                    )
                    kitsuNovelDetailsCache[cacheKey] = res
                    res
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                null
            }
        }
    }
}

internal data class BangumiNovelInfo(
    val bgmId: Long,
    val score: Float?,
    val volumes: Int?,
    val chapters: Int?,
    val synopsis: String?,
    val originCountry: String?,
    val publishers: List<String>
)

internal suspend fun EnrichmentRepository.fetchBangumiNovelDetails(
    title: String,
    nativeTitle: String? = null,
    knownBgmId: Long? = null
): BangumiNovelInfo? = withContext(Dispatchers.IO) {
    try {
        var targetId = knownBgmId
        if (targetId == null) {
            val cleanQuery = stripNovelEditionSuffix(title)
            val staticAlias = mapOf(
                "lord of the mysteries" to "诡秘之主",
                "reverend insanity" to "蛊真人",
                "omniscient reader" to "全知读者视角",
                "omniscient reader's viewpoint" to "全知读者视角",
                "coiling dragon" to "盘龙",
                "solo leveling" to "나 혼자만 레벨업"
            )[cleanQuery.lowercase()]
            val queries = buildList {
                nativeTitle.cleanString()?.let { add(it) }
                staticAlias?.let { add(it) }
                resolveWikidataNativeTitles(cleanQuery)?.allDistinct()?.let { addAll(it) }
                add(cleanQuery)
            }.distinct()

            for (sq in queries) {
                val encoded = URLEncoder.encode(sq, "UTF-8")
                val req = Request.Builder()
                    .url("https://api.bgm.tv/search/subject/$encoded?type=1&responseGroup=small&max_results=5")
                    .header("User-Agent", "OmniTrack/1.0")
                    .get()
                    .build()
                val found = NetworkPacer.withBangumiPacing {
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@withBangumiPacing null
                        val body = resp.body?.string() ?: return@withBangumiPacing null
                        val list = json.parseToJsonElement(body).jsonObject["list"]?.jsonArray.orEmpty()
                        val hit = list.firstOrNull { node ->
                            val o = node.jsonObject
                            isNovelTitleMatch(sq, listOf(o["name"].cleanString(), o["name_cn"].cleanString()))
                        }
                        hit?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                    }
                }
                if (found != null) {
                    targetId = found
                    break
                }
            }
        }
        if (targetId == null) return@withContext null

        NetworkPacer.withBangumiPacing {
            val req = Request.Builder()
                .url("https://api.bgm.tv/v0/subjects/$targetId")
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withBangumiPacing null
                val body = resp.body?.string() ?: return@withBangumiPacing null
                val root = json.parseToJsonElement(body).jsonObject
                val score = root["rating"]?.jsonObject?.get("score")?.jsonPrimitive?.contentOrNull?.toFloatOrNull()
                val volumes = root["volumes"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.takeIf { it > 0 }
                val chapters = root["total_episodes"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.takeIf { it > 0 }
                val summary = root["summary"].cleanString()
                val nameOrig = root["name"].cleanString().orEmpty()
                val nameCn = root["name_cn"].cleanString().orEmpty()
                val origin = when {
                    Regex("[\\uAC00-\\uD7AF]").containsMatchIn(nameOrig) -> "KR"
                    Regex("[\\u3040-\\u30FF]").containsMatchIn(nameOrig) -> "JP"
                    nameOrig.isNotBlank() && nameOrig == nameCn -> "CN"
                    else -> null
                }
                val pubs = mutableListOf<String>()
                val infobox = root["infobox"]?.jsonArray.orEmpty()
                for (entry in infobox) {
                    val k = entry.jsonObject["key"].cleanString() ?: continue
                    if (k in listOf("出版社", "连载平台", "连载网站", "连载杂志", "文库")) {
                        val vEl = entry.jsonObject["value"]
                        if (vEl is kotlinx.serialization.json.JsonPrimitive) {
                            vEl.cleanString()?.let { pubs.add(it) }
                        } else if (vEl is kotlinx.serialization.json.JsonArray) {
                            vEl.forEach { it.jsonObject["v"].cleanString()?.let { s -> pubs.add(s) } }
                        }
                    }
                }
                BangumiNovelInfo(
                    bgmId = targetId,
                    score = score,
                    volumes = volumes,
                    chapters = chapters,
                    synopsis = summary,
                    originCountry = origin,
                    publishers = pubs.distinct()
                )
            }
        }
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }
}

internal suspend fun EnrichmentRepository.fetchSyosetuChapterCount(title: String, nativeTitle: String? = null): Int? = withContext(Dispatchers.IO) {
    try {
        val cleanQuery = stripNovelEditionSuffix(title)
        val jpQuery = when {
            !nativeTitle.isNullOrBlank() && Regex("[\\u3040-\\u30FF\\u4E00-\\u9FFF]").containsMatchIn(nativeTitle) -> nativeTitle
            else -> resolveWikidataNativeTitles(cleanQuery)?.ja
        } ?: return@withContext null

        val encoded = URLEncoder.encode(jpQuery, "UTF-8")
        val req = Request.Builder()
            .url("https://api.syosetu.com/novelapi/api/?out=json&lim=3&word=$encoded")
            .header("User-Agent", "OmniTrack/1.0")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext null
            val body = resp.body?.string() ?: return@withContext null
            val arr = json.parseToJsonElement(body).jsonArray
            if (arr.size <= 1) return@withContext null
            val match = arr.drop(1).firstOrNull { node ->
                isNovelTitleMatch(jpQuery, listOf(node.jsonObject["title"].cleanString()))
            } ?: return@withContext null
            match.jsonObject["general_all_no"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.takeIf { it > 0 }
        }
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }
}

