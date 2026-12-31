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

internal fun EnrichmentRepository.isStrictAniListTitleMatch(query: String, candidates: List<String?>): Boolean {
    val clean = stripNovelEditionSuffix(query).lowercase()
        .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
    if (clean.isBlank()) return false
    val stopWords = setOf("the", "a", "an", "of", "and", "or", "in", "to", "for", "on", "with", "by", "from")
    val qAll = clean.split(" ").filter { it.isNotBlank() }
    val qSignificant = qAll.filter { it.length >= 2 && it !in stopWords }.toSet()

    for (raw in candidates) {
        val c = raw.cleanString() ?: continue
        val normCand = stripNovelEditionSuffix(c).lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (normCand.isBlank()) continue
        if (normCand == clean) return true
        if (clean.length >= 6 && (normCand.contains(clean) || clean.contains(normCand))) {
            val ratio = minOf(normCand.length, clean.length).toFloat() / maxOf(normCand.length, clean.length).toFloat()
            if (ratio >= 0.70f) return true
        }
        if (qSignificant.isNotEmpty()) {
            val cSignificant = normCand.split(" ").filter { it.length >= 2 && it !in stopWords }.toSet()
            if (cSignificant.isNotEmpty()) {
                val overlap = qSignificant.intersect(cSignificant).size
                val qCoverage = overlap.toFloat() / qSignificant.size.toFloat()
                val cCoverage = overlap.toFloat() / cSignificant.size.toFloat()
                if (qCoverage >= 0.85f && cCoverage >= 0.65f) return true
            }
        }
    }
    return false
}

internal fun EnrichmentRepository.isNovelTitleMatch(query: String, candidates: List<String?>): Boolean {
    val normQuery = stripNovelEditionSuffix(query).lowercase()
        .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
    if (normQuery.isBlank()) return false
    val stopWords = setOf("the", "a", "an", "of", "and", "or", "in", "to", "for", "on", "with", "by", "from")
    val qTokens = normQuery.split(" ").filter { it.length >= 2 && it !in stopWords }.toSet()

    for (raw in candidates) {
        val c = raw.cleanString() ?: continue
        val normCand = stripNovelEditionSuffix(c).lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (normCand.isBlank()) continue
        if (normCand == normQuery) return true
        if (normQuery.length >= 5 && (normCand.contains(normQuery) || normQuery.contains(normCand))) {
            // Ensure lengths are reasonably aligned to avoid "Lord" matching "Lord of..."
            val ratio = minOf(normCand.length, normQuery.length).toFloat() / maxOf(normCand.length, normQuery.length).toFloat()
            if (ratio >= 0.62f) return true
        }
        if (qTokens.isNotEmpty()) {
            val cTokens = normCand.split(" ").filter { it.length >= 2 && it !in stopWords }.toSet()
            if (cTokens.isNotEmpty()) {
                val overlap = qTokens.intersect(cTokens).size
                val qCoverage = overlap.toFloat() / qTokens.size.toFloat()
                val cCoverage = overlap.toFloat() / cTokens.size.toFloat()
                if (qCoverage >= 0.78f && cCoverage >= 0.55f) return true
            }
        }
    }
    return false
}

internal suspend fun EnrichmentRepository.fetchMangaUpdatesInfo(
    title: String,
    preferNovel: Boolean = false,
    directSeriesId: String? = null
): EnrichmentRepository.MangaUpdatesSeriesInfo? = withContext(Dispatchers.IO) {
    val cleanQuery = stripNovelEditionSuffix(title)
    val directNumericId = directSeriesId?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
        raw.toLongOrNull(10) ?: raw.toLongOrNull(36)
    }?.takeIf { it > 0L }
    if (directNumericId == null && cleanQuery.isBlank()) return@withContext null
    try {
        val seriesId = directNumericId ?: run {
            val payload = buildJsonObject {
                put("search", cleanQuery)
                put("perpage", if (preferNovel) 8 else 5)
            }.toString()
            val req = Request.Builder()
                .url("https://api.mangaupdates.com/v1/series/search")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "OmniTrack/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@run null
                val body = resp.body?.string() ?: return@run null
                val results = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray.orEmpty()
                val filtered = if (preferNovel) {
                    results.filter {
                        it.jsonObject["record"]?.jsonObject?.get("type").cleanString().equals("Novel", ignoreCase = true)
                    }.ifEmpty { results }
                } else {
                    results
                }
                val exact = filtered.firstOrNull { node ->
                    val t = node.jsonObject["record"]?.jsonObject?.get("title").cleanString() ?: return@firstOrNull false
                    stripNovelEditionSuffix(t).equals(cleanQuery, ignoreCase = true)
                } ?: filtered.firstOrNull { node ->
                    val t = node.jsonObject["record"]?.jsonObject?.get("title").cleanString() ?: return@firstOrNull false
                    isNovelTitleMatch(cleanQuery, listOf(t))
                } ?: filtered.firstOrNull()
                exact?.jsonObject?.get("record")?.jsonObject?.get("series_id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
            }
        } ?: return@withContext null

        val detReq = Request.Builder()
            .url("https://api.mangaupdates.com/v1/series/$seriesId")
            .header("User-Agent", "OmniTrack/1.0")
            .get()
            .build()
        client.newCall(detReq).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext null
            val body = resp.body?.string() ?: return@withContext null
            val root = json.parseToJsonElement(body).jsonObject
            val latestCh = root["latest_chapter"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            val bayesianRating = root["bayesian_rating"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.takeIf { it > 0f }
            val statusText = root["status"].cleanString().orEmpty()
            val totalVols = Regex("""(\d+)\s+Volumes""", RegexOption.IGNORE_CASE)
                .find(statusText)?.groupValues?.getOrNull(1)?.toIntOrNull()

            val mainPlusSide = Regex("""(\d+)\s+Main Story Chapters\s*\+\s*(\d+)\s+Side Stor""", RegexOption.IGNORE_CASE)
                .find(statusText)?.let { m ->
                    (m.groupValues[1].toIntOrNull() ?: 0) + (m.groupValues[2].toIntOrNull() ?: 0)
                }
            val explicitTotalCh = mainPlusSide
                ?: Regex("""(\d+)\s+Chapters""", RegexOption.IGNORE_CASE).find(statusText)?.groupValues?.getOrNull(1)?.toIntOrNull()

            val seasons = mutableListOf<Triple<Int, String, IntRange>>()
            var runningStart = 1
            val sMatches = Regex("""S(\d+):\s*[^\n]*?(?:(\d+)\s+Chapters)?[^\n]*?(?:\((\d+)\s*-\s*(\d+)\))?""", RegexOption.IGNORE_CASE)
                .findAll(statusText).toList()
            for (m in sMatches) {
                val sNum = m.groupValues[1].toIntOrNull() ?: continue
                val count = m.groupValues[2].toIntOrNull()
                val rStart = m.groupValues[3].toIntOrNull()
                val rEnd = m.groupValues[4].toIntOrNull()
                val range = when {
                    rStart != null && rEnd != null && rEnd >= rStart -> {
                        runningStart = rEnd + 1
                        rStart..rEnd
                    }
                    count != null && count > 0 -> {
                        val end = runningStart + count - 1
                        val r = runningStart..end
                        runningStart = end + 1
                        r
                    }
                    else -> continue
                }
                seasons.add(Triple(sNum, "Season $sNum", range))
            }
            Regex("""Epilogue:\s*(\d+)\s+Chapters""", RegexOption.IGNORE_CASE).find(statusText)?.let { epM ->
                val epCount = epM.groupValues[1].toIntOrNull()
                if (epCount != null && epCount > 0 && seasons.isNotEmpty()) {
                    val nextNum = (seasons.maxOfOrNull { it.first } ?: 1) + 1
                    seasons.add(Triple(nextNum, "Epilogue", runningStart..(runningStart + epCount - 1)))
                }
            }

            val publishers = root["publishers"]?.jsonArray?.mapNotNull { node ->
                node.jsonObject["publisher_name"].cleanString()
            }.orEmpty().distinct()

            EnrichmentRepository.MangaUpdatesSeriesInfo(
                seriesId = seriesId,
                latestChapter = latestCh,
                totalVolumes = totalVols,
                seasons = seasons,
                publishers = publishers,
                bayesianRating = bayesianRating,
                totalStatusChapters = explicitTotalCh
            )
        }
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }
}

internal suspend fun EnrichmentRepository.resolveMangaDexManga(
    title: String,
    anilistId: Long?,
    malId: Long?,
    existingMdId: String?
): Pair<String, kotlinx.serialization.json.JsonObject>? = NetworkPacer.withMangaDexPacing {
    try {
        if (!existingMdId.isNullOrBlank()) {
            val req = Request.Builder()
                .url("https://api.mangadex.org/manga/$existingMdId?includes[]=cover_art")
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string()
                    val dataObj = body?.let { json.parseToJsonElement(it).jsonObject["data"]?.jsonObject }
                    if (dataObj != null) return@withMangaDexPacing existingMdId to dataObj
                }
            }
        }

        if (title.isBlank()) return@withMangaDexPacing null
        val encoded = URLEncoder.encode(title.trim(), "UTF-8")
        val req = Request.Builder()
            .url("https://api.mangadex.org/manga?title=$encoded&limit=10&includes[]=cover_art")
            .header("User-Agent", "OmniTrack/1.0")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withMangaDexPacing null
            val body = resp.body?.string() ?: return@withMangaDexPacing null
            val data = ((json.parseToJsonElement(body) as? JsonObject)?.get("data") as? JsonArray).orEmpty()
            if (data.isEmpty()) return@withMangaDexPacing null

            val alStr = anilistId?.toString()
            val malStr = malId?.toString()
            val matched = (if (alStr != null) {
                data.firstOrNull { node ->
                    node.jsonObject["attributes"]?.jsonObject?.get("links")?.jsonObject?.get("al").cleanString() == alStr
                }
            } else null) ?: (if (malStr != null) {
                data.firstOrNull { node ->
                    node.jsonObject["attributes"]?.jsonObject?.get("links")?.jsonObject?.get("mal").cleanString() == malStr
                }
            } else null) ?: data.firstOrNull { node ->
                val tObj = node.jsonObject["attributes"]?.jsonObject?.get("title")?.jsonObject
                val tEn = tObj?.get("en").cleanString()
                tEn != null && tEn.equals(title.trim(), ignoreCase = true)
            } ?: data.firstOrNull()

            val obj = matched?.jsonObject ?: return@withMangaDexPacing null
            val id = obj["id"].cleanString() ?: return@withMangaDexPacing null
            id to obj
        }
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }
}

internal suspend fun EnrichmentRepository.fetchKitsuMangaChapters(
    title: String,
    limit: Int = 20
): Map<Int, Pair<Int?, String>> = withContext(Dispatchers.IO) {
    if (title.isBlank()) return@withContext emptyMap()
    try {
        val encoded = URLEncoder.encode(title.trim(), "UTF-8")
        val searchReq = Request.Builder()
            .url("https://kitsu.io/api/edge/manga?filter[text]=$encoded&page[limit]=3")
            .header("Accept", "application/vnd.api+json")
            .header("User-Agent", "OmniTrack/1.0")
            .get()
            .build()
        val kitsuId = client.newCall(searchReq).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext emptyMap()
            val body = resp.body?.string() ?: return@withContext emptyMap()
            ((json.parseToJsonElement(body) as? JsonObject)?.get("data") as? JsonArray)?.firstOrNull()
                ?.let { (it as? JsonObject)?.get("id").cleanString() }
        } ?: return@withContext emptyMap()

        val chapReq = Request.Builder()
            .url("https://kitsu.io/api/edge/manga/$kitsuId/chapters?page[limit]=$limit")
            .header("Accept", "application/vnd.api+json")
            .header("User-Agent", "OmniTrack/1.0")
            .get()
            .build()
        client.newCall(chapReq).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext emptyMap()
            val body = resp.body?.string() ?: return@withContext emptyMap()
            val data = ((json.parseToJsonElement(body) as? JsonObject)?.get("data") as? JsonArray).orEmpty()
            val map = mutableMapOf<Int, Pair<Int?, String>>()
            val extraTitleRegex = Regex("""(?i)\b(extras?|omake|bonus|afterword|side\s*story|interlude|special|echoes)\b""")
            for (node in data) {
                val attrs = (node as? JsonObject)?.get("attributes") as? JsonObject ?: continue
                val chNum = (attrs["number"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: continue
                if (chNum <= 0) continue
                val volNum = (attrs["volumeNumber"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                val cTitle = attrs["canonicalTitle"].cleanString() ?: continue
                if (extraTitleRegex.containsMatchIn(cTitle)) continue
                map[chNum] = volNum to cTitle
            }
            map
        }
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        emptyMap()
    }
}

internal fun EnrichmentRepository.invalidateMangaCacheImpl(
    title: String? = null,
    anilistId: Long? = null,
    malId: Long? = null,
    mangadexId: String? = null
) {
    val key = "${anilistId ?: malId ?: mangadexId ?: title?.lowercase()?.trim().orEmpty()}"
    if (key.isNotBlank()) mangaSeriesContentCache.remove(key)
    title?.lowercase()?.trim()?.takeIf { it.isNotBlank() }?.let { mangaSeriesContentCache.remove(it) }
}

internal suspend fun EnrichmentRepository.fetchMangaDexAggregateMaxChapter(mangaDexId: String): Int? = NetworkPacer.withMangaDexPacing {
    try {
        val req = Request.Builder()
            .url("https://api.mangadex.org/manga/$mangaDexId/aggregate")
            .header("User-Agent", "OmniTrack/1.0")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withMangaDexPacing null
            val body = resp.body?.string() ?: return@withMangaDexPacing null
            val volumesObj = json.parseToJsonElement(body).jsonObject["volumes"]?.jsonObject ?: return@withMangaDexPacing null
            var maxCh = 0
            volumesObj.values.forEach { volEl ->
                val chObj = (volEl as? JsonObject)?.get("chapters") as? JsonObject ?: return@forEach
                chObj.keys.forEach { k ->
                    val n = k.toFloatOrNull()?.toInt() ?: return@forEach
                    if (n in 1..2000 && n > maxCh) maxCh = n
                }
            }
            maxCh.takeIf { it > 0 }
        }
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }
}

internal suspend fun EnrichmentRepository.fetchComickMaxChapter(searchTitle: String): Int? = NetworkPacer.withGeneralPacing {
    val clean = searchTitle.trim()
    if (clean.isBlank()) return@withGeneralPacing null
    if (com.omnitrack.app.data.network.ApiHostCooldown.isCoolingDown(com.omnitrack.app.data.network.ApiHostCooldown.HOST_COMICK)) {
        return@withGeneralPacing null
    }
    try {
        val fastClient = com.omnitrack.app.data.network.ApiHostCooldown.comickFastClient(client)
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val req = Request.Builder()
            .url("https://api.comick.io/v1.0/search?q=$encoded&limit=5&tachiyomi=true")
            .header("User-Agent", "OmniTrack/1.0")
            .get()
            .build()
        fastClient.newCall(req).execute().use { resp ->
            com.omnitrack.app.data.network.ApiHostCooldown.recordIfTransientFailure(
                com.omnitrack.app.data.network.ApiHostCooldown.HOST_COMICK,
                resp
            )
            if (!resp.isSuccessful) return@withGeneralPacing null
            val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonArray
            val targetNorm = clean.lowercase().replace(Regex("[^a-z0-9\\p{L}]"), "")
            val matched = arr.firstOrNull { el ->
                val obj = el as? JsonObject ?: return@firstOrNull false
                val t = obj["title"].cleanString()?.lowercase()?.replace(Regex("[^a-z0-9\\p{L}]"), "").orEmpty()
                t == targetNorm || (targetNorm.length >= 4 && (t.contains(targetNorm) || targetNorm.contains(t)))
            }?.jsonObject ?: arr.firstOrNull()?.jsonObject
            matched?.get("last_chapter")?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.toInt()?.takeIf { it > 0 }
        }
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        com.omnitrack.app.data.network.ApiHostCooldown.recordIfTimeout(
            com.omnitrack.app.data.network.ApiHostCooldown.HOST_COMICK,
            e
        )
        null
    }
}

internal fun EnrichmentRepository.clearMangaSeriesCacheForImpl(item: com.omnitrack.app.data.db.entity.MediaItemEntity) {
    val keys = listOfNotNull(
        item.anilistId?.toString(),
        item.malId?.toString(),
        item.mangadexId?.takeIf { it.isNotBlank() },
        item.mangaUpdatesId?.takeIf { it.isNotBlank() },
        item.title.trim().lowercase().takeIf { it.isNotBlank() }
    )
    for (k in keys) {
        mangaSeriesContentCache.remove(k)
    }
}
