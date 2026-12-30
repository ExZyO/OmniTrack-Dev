package com.omnitrack.app.data.artwork

import com.omnitrack.app.data.enrichment.IgdbApiClient
import com.omnitrack.app.data.enrichment.toArtworkCandidates
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PreferenceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

internal fun ArtworkWaterfallRepository.fetchComickCoversImpl(title: String): List<ArtworkCandidate> {
    if (com.omnitrack.app.data.network.ApiHostCooldown.isCoolingDown(com.omnitrack.app.data.network.ApiHostCooldown.HOST_COMICK)) {
        return emptyList()
    }
    return try {
        val encoded = URLEncoder.encode(title, "UTF-8")
        val url = "https://api.comick.io/v1.0/search?q=$encoded&limit=6"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
            .header("Referer", "https://comick.io")
            .get()
            .build()
        com.omnitrack.app.data.network.ApiHostCooldown.comickFastClient(client).newCall(request).execute().use { response ->
            com.omnitrack.app.data.network.ApiHostCooldown.recordIfTransientFailure(
                com.omnitrack.app.data.network.ApiHostCooldown.HOST_COMICK,
                response
            )
            if (!response.isSuccessful) return emptyList()
            val responseStr = response.body?.string() ?: return emptyList()
            val list = json.parseToJsonElement(responseStr) as? JsonArray ?: return emptyList()
            val candidates = mutableListOf<ArtworkCandidate>()
            for (elem in list) {
                val obj = elem as? JsonObject ?: continue
                val comicTitle = obj["title"].artworkCleanString() ?: title
                val b2key = obj["b2key"].artworkCleanString()
                if (!b2key.isNullOrBlank()) {
                    candidates.add(
                        ArtworkCandidate(
                            url = "https://meo.comick.picture/$b2key",
                            sourceName = "Comick",
                            description = comicTitle,
                            isBanner = false
                        )
                    )
                }
            }
            candidates
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal fun ArtworkWaterfallRepository.fetchWikidataNativeTitlesForArtImpl(title: String): List<String> {
    return try {
        val encoded = URLEncoder.encode(title.trim(), "UTF-8")
        val req = Request.Builder()
            .url("https://www.wikidata.org/w/api.php?action=wbsearchentities&search=$encoded&language=en&limit=1&format=json")
            .header("User-Agent", "OmniTrack/1.0 (Android)")
            .get()
            .build()
        val qid = jikanClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string() ?: return emptyList()
            (json.parseToJsonElement(body) as? JsonObject)?.get("search")?.let { it as? JsonArray }
                ?.firstOrNull()?.jsonObject?.get("id").artworkCleanString()
        } ?: return emptyList()

        val entReq = Request.Builder()
            .url("https://www.wikidata.org/w/api.php?action=wbgetentities&ids=$qid&props=labels&languages=zh|zh-hans|ko|ja&format=json")
            .header("User-Agent", "OmniTrack/1.0 (Android)")
            .get()
            .build()
        jikanClient.newCall(entReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string() ?: return emptyList()
            val labels = (json.parseToJsonElement(body) as? JsonObject)
                ?.get("entities")?.let { it as? JsonObject }
                ?.get(qid)?.let { it as? JsonObject }
                ?.get("labels")?.let { it as? JsonObject } ?: return emptyList()
            listOfNotNull(
                labels["zh-hans"]?.jsonObject?.get("value").artworkCleanString() ?: labels["zh"]?.jsonObject?.get("value").artworkCleanString(),
                labels["ko"]?.jsonObject?.get("value").artworkCleanString(),
                labels["ja"]?.jsonObject?.get("value").artworkCleanString()
            ).distinct()
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal fun ArtworkWaterfallRepository.fetchRanobeDbCoversImpl(title: String, nativeTitle: String?): List<ArtworkCandidate> {
    return try {
        val cleanQuery = title.trim()
        if (cleanQuery.isBlank()) return emptyList()
        val subSeriesRegex = Regex(
            """\s*[:\-–—]\s*(?:Year|Part|Act)\s*\d+.*$|\s*[:\-–—]\s*\d+-nensei.*$""",
            RegexOption.IGNORE_CASE
        )
        val baseQuery = cleanQuery.replace(subSeriesRegex, "").trim()
            .takeIf { it.isNotBlank() && it != cleanQuery }

        fun querySeriesList(q: String): List<JsonObject> {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val req = Request.Builder()
                .url("https://ranobedb.org/api/v0/series?q=$encoded&limit=8")
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .get()
                .build()
            return client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string() ?: return emptyList()
                val arr = (json.parseToJsonElement(body) as? JsonObject)?.get("series") as? JsonArray
                    ?: return emptyList()
                arr.mapNotNull { it as? JsonObject }
            }
        }

        fun scoreNode(o: JsonObject): Int? {
            val candNames = listOfNotNull(
                o["title"].artworkCleanString(),
                o["romaji"].artworkCleanString(),
                o["romaji_orig"].artworkCleanString(),
                o["title_orig"].artworkCleanString()
            )
            if (candNames.isEmpty()) return null
            val queries = listOfNotNull(cleanQuery, baseQuery, nativeTitle).distinct()
            val matches = queries.any { q ->
                ArtworkWaterfallRepository.isTitleMatch(q, candNames) || candNames.any { it.equals(q, ignoreCase = true) }
            }
            if (!matches) return null

            fun normSimple(s: String): String = s.lowercase().replace(Regex("""[^\p{L}\p{N}]"""), "")
            val qNorms = queries.map(::normSimple).filter { it.isNotBlank() }
            var score = if (candNames.any { normSimple(it) in qNorms }) 1000 else 0
            val qLower = cleanQuery.lowercase()
            val candJoinedLower = candNames.joinToString(" ").lowercase()
            val spinoffTerms = listOf(
                "guidebook", "character book", "special book", "recollection",
                "short story", "artbook", "fanbook", "anthology", "side stor"
            )
            if (spinoffTerms.any { it in candJoinedLower && it !in qLower }) {
                score -= 600
            }
            val cNumBooks = (o["c_num_books"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                ?: (o["volumes"] as? JsonObject)?.get("count")?.let { it as? JsonPrimitive }?.contentOrNull?.toIntOrNull()
                ?: 0
            score += minOf(cNumBooks, 50) * 6
            return score
        }

        var list = querySeriesList(cleanQuery)
        var bestNode = list.mapNotNull { o -> scoreNode(o)?.let { it to o } }.maxByOrNull { it.first }?.second
        if (bestNode == null && baseQuery != null) {
            list = querySeriesList(baseQuery)
            bestNode = list.mapNotNull { o -> scoreNode(o)?.let { it to o } }.maxByOrNull { it.first }?.second
        }
        val seriesId = (bestNode?.get("id") as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
            ?: return emptyList()

        val detailReq = Request.Builder()
            .url("https://ranobedb.org/api/v0/series/$seriesId")
            .header("User-Agent", "OmniTrack/1.0 (Android)")
            .get()
            .build()
        client.newCall(detailReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string() ?: return emptyList()
            val seriesObj = (json.parseToJsonElement(body) as? JsonObject)
                ?.get("series") as? JsonObject ?: return emptyList()
            val books = seriesObj["books"] as? JsonArray ?: return emptyList()
            val candidates = mutableListOf<ArtworkCandidate>()
            val seenUrls = mutableSetOf<String>()
            books.reversed().forEachIndexed { revIdx, elem ->
                val b = elem as? JsonObject ?: return@forEachIndexed
                val filename = (b["image"] as? JsonObject)?.get("filename").artworkCleanString() ?: return@forEachIndexed
                val coverUrl = "https://images.ranobedb.org/$filename"
                if (!seenUrls.add(coverUrl)) return@forEachIndexed
                val bTitle = b["title"].artworkCleanString()
                val romajiOrig = b["romaji_orig"].artworkCleanString()
                val volNum = bTitle?.let {
                    Regex("""(?:Vol\.?|Volume)\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.getOrNull(1)
                } ?: romajiOrig?.let {
                    Regex("""(?:Vol\.?|Volume)\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.getOrNull(1)
                } ?: (books.size - revIdx).toString()
                candidates.add(
                    ArtworkCandidate(
                        url = coverUrl,
                        sourceName = "RanobeDB",
                        description = "Vol. $volNum LN",
                        isBanner = false
                    )
                )
            }
            candidates
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal fun ArtworkWaterfallRepository.fetchAniListAdaptationBannersImpl(title: String, nativeTitle: String?): List<ArtworkCandidate> {
    return try {
        val gql = """
                query (${'$'}search: String) {
                  Page(page: 1, perPage: 5) {
                    media(search: ${'$'}search, sort: [POPULARITY_DESC]) {
                      title { english romaji native }
                      format
                      bannerImage
                      coverImage { extraLarge large }
                    }
                  }
                }
            """.trimIndent()
        val candidates = mutableListOf<ArtworkCandidate>()
        for (sq in listOfNotNull(title, nativeTitle).distinct()) {
            val payload = buildJsonObject {
                put("query", gql)
                putJsonObject("variables") { put("search", sq) }
            }.toString()
            val req = Request.Builder()
                .url("https://graphql.anilist.co")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "OmniTrack/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val body = resp.body?.string() ?: return@use
                val list = (json.parseToJsonElement(body) as? JsonObject)
                    ?.get("data")?.let { it as? JsonObject }
                    ?.get("Page")?.let { it as? JsonObject }
                    ?.get("media")?.let { it as? JsonArray } ?: return@use
                for (node in list) {
                    val o = node.jsonObject
                    val tObj = o["title"] as? JsonObject
                    val names = listOfNotNull(
                        tObj?.get("english").artworkCleanString(),
                        tObj?.get("romaji").artworkCleanString(),
                        tObj?.get("native").artworkCleanString()
                    )
                    if (!ArtworkWaterfallRepository.isTitleMatch(title, names) && (nativeTitle == null || names.none { it.equals(nativeTitle, ignoreCase = true) })) {
                        continue
                    }
                    val fmt = o["format"].artworkCleanString() ?: "Adaptation"
                    o["bannerImage"].artworkCleanString()?.let { banner ->
                        candidates.add(
                            ArtworkCandidate(
                                url = banner,
                                sourceName = "AniList",
                                description = "$fmt Adaptation Banner",
                                isBanner = true
                            )
                        )
                    }
                }
            }
            if (candidates.isNotEmpty()) break
        }
        candidates.distinctBy { it.url }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}
