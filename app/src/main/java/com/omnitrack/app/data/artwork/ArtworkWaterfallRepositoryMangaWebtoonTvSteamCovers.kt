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

internal fun ArtworkWaterfallRepository.fetchMangaDexCoversImpl(
    rawTitle: String,
    altTitle: String?,
    anilistId: Long?,
    malId: Long?,
    mangadexId: String?): List<ArtworkCandidate> {
    // 1. Direct UUID lookup if known
    if (!mangadexId.isNullOrBlank()) {
        val direct = fetchMangaDexCoversByMangaId(mangadexId)
        if (direct.isNotEmpty()) return direct
    }

    fun searchAndFetchVolumes(query: String): List<ArtworkCandidate> {
        val clean = ArtworkWaterfallRepository.cleanTitle(query)
        if (clean.isBlank()) return emptyList()

        fun executeSearch(q: String): JsonArray? {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val url = "https://api.mangadex.org/manga?title=$encoded&limit=15&includes[]=cover_art" +
                "&contentRating[]=safe&contentRating[]=suggestive&contentRating[]=erotica&contentRating[]=pornographic&order[relevance]=desc"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "OmniTrack/1.0 (Android; https://github.com/ExZyO/OmniTrack)")
                .get()
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val root = json.parseToJsonElement(body) as? JsonObject ?: return null
                return root["data"] as? JsonArray
            }
        }

        var dataArr = executeSearch(clean)
        if (dataArr.isNullOrEmpty()) {
            val simplified = clean.replace(Regex("[^a-zA-Z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
            if (simplified != clean && simplified.length >= 2) {
                dataArr = executeSearch(simplified)
            }
        }
        if (dataArr.isNullOrEmpty()) return emptyList()

        data class ScoredCandidate(
            val id: String,
            val score: Int,
            val embeddedCoverUrl: String?
        )

        val qNorm = ArtworkWaterfallRepository.normalizeForComparison(clean)
        val qTokens = qNorm.split(" ").filter { it.isNotBlank() }.toSet()
        val queryHasDoujin = clean.contains("doujin", ignoreCase = true)
        val scoredCandidates = mutableListOf<ScoredCandidate>()

        for (item in dataArr) {
            val obj = item as? JsonObject ?: continue
            val id = obj["id"].artworkCleanString() ?: continue
            val attrs = obj["attributes"] as? JsonObject ?: continue
            val links = attrs["links"] as? JsonObject

            var score = 0
            val alLink = links?.get("al").artworkCleanString()
            val malLink = links?.get("mal").artworkCleanString()
            if (anilistId != null && alLink == anilistId.toString()) score += 1000
            if (malId != null && malLink == malId.toString()) score += 1000

            val titleMap = attrs["title"] as? JsonObject
            val mainTitles = titleMap?.values?.mapNotNull { it.artworkCleanString() } ?: emptyList()
            val altTitlesList = (attrs["altTitles"] as? JsonArray)?.flatMap { altObj ->
                (altObj as? JsonObject)?.values?.mapNotNull { it.artworkCleanString() } ?: emptyList()
            } ?: emptyList()
            val allCandidateTitles = mainTitles + altTitlesList

            var bestTitleScore = 0
            for (cTitle in allCandidateTitles) {
                val cNorm = ArtworkWaterfallRepository.normalizeForComparison(cTitle)
                if (cNorm.isBlank()) continue
                if (cNorm == qNorm) {
                    bestTitleScore = maxOf(bestTitleScore, 500)
                } else if (cNorm.startsWith(qNorm) || qNorm.startsWith(cNorm)) {
                    bestTitleScore = maxOf(bestTitleScore, 300)
                } else if (cNorm.contains(qNorm) || qNorm.contains(cNorm)) {
                    bestTitleScore = maxOf(bestTitleScore, 250)
                } else if (qTokens.isNotEmpty()) {
                    val cTokens = cNorm.split(" ").filter { it.isNotBlank() }.toSet()
                    if (cTokens.isNotEmpty()) {
                        val intersection = qTokens.intersect(cTokens).size
                        val ratio = intersection.toFloat() / qTokens.size
                        if (ratio >= 0.7f) {
                            bestTitleScore = maxOf(bestTitleScore, (ratio * 200).toInt())
                        }
                    }
                }
            }
            score += bestTitleScore

            val tags = (attrs["tags"] as? JsonArray)?.mapNotNull { tagElem ->
                ((tagElem as? JsonObject)?.get("attributes") as? JsonObject)
                    ?.get("name")?.jsonObject?.get("en").artworkCleanString()?.lowercase()
            } ?: emptyList()
            val isDoujinshi = "doujinshi" in tags || allCandidateTitles.any { it.contains("doujinshi", ignoreCase = true) }
            if (isDoujinshi && !queryHasDoujin) {
                score = maxOf(1, score - 100)
            }

            val isFanOrColored = allCandidateTitles.any {
                it.contains("fan colored", ignoreCase = true) ||
                    it.contains("official colored", ignoreCase = true) ||
                    it.contains("side story", ignoreCase = true)
            }
            if (isFanOrColored) {
                score = maxOf(1, score - 50)
            }

            val relationships = obj["relationships"] as? JsonArray
            val coverArtRel = relationships?.firstOrNull {
                (it as? JsonObject)?.get("type").artworkCleanString() == "cover_art"
            } as? JsonObject
            val fileName = (coverArtRel?.get("attributes") as? JsonObject)?.get("fileName").artworkCleanString()
            val embeddedCoverUrl = fileName?.let { "https://uploads.mangadex.org/covers/$id/$it" }

            if (score >= 1000 || (score > 0 && bestTitleScore > 0)) {
                scoredCandidates.add(ScoredCandidate(id, score, embeddedCoverUrl))
            }
        }

        if (scoredCandidates.isEmpty()) return emptyList()
        scoredCandidates.sortByDescending { it.score }

        var fallbackCover: List<ArtworkCandidate> = emptyList()
        for (cand in scoredCandidates.take(3)) {
            val volumeCovers = fetchMangaDexCoversByMangaId(cand.id)
            if (volumeCovers.isNotEmpty()) return volumeCovers
            if (cand.embeddedCoverUrl != null && fallbackCover.isEmpty()) {
                fallbackCover = listOf(
                    ArtworkCandidate(
                        url = cand.embeddedCoverUrl,
                        sourceName = "MangaDex",
                        description = "Official Cover",
                        isBanner = false
                    )
                )
            }
        }
        return fallbackCover
    }

    return try {
        val primary = searchAndFetchVolumes(rawTitle)
        if (primary.isNotEmpty()) return primary
        if (!altTitle.isNullOrBlank() && !altTitle.equals(rawTitle, ignoreCase = true)) {
            return searchAndFetchVolumes(altTitle)
        }
        emptyList()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal fun ArtworkWaterfallRepository.fetchNaverWebtoonCoversImpl(query: String, globalQuery: String?): List<ArtworkCandidate> {
    val results = mutableListOf<ArtworkCandidate>()
    val uaDesktop = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    val uaMobile = "Mozilla/5.0 (Linux; Android 14; Galaxy S24 Ultra) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    fun queryNaverComic(q: String): List<ArtworkCandidate> {
        return try {
            val encoded = URLEncoder.encode(q.trim(), "UTF-8")
            val request = Request.Builder()
                .url("https://comic.naver.com/api/search/all?keyword=$encoded")
                .header("Referer", "https://comic.naver.com/webtoon")
                .header("User-Agent", uaDesktop)
                .get()
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string() ?: return emptyList()
                val root = json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
                val webtoonList = (root["searchWebtoonResult"] as? JsonObject)?.get("searchViewList") as? JsonArray
                    ?: return emptyList()

                val qClean = q.replace(" ", "").lowercase()
                val matchedObj = webtoonList.firstNotNullOfOrNull { elem ->
                    val obj = elem as? JsonObject ?: return@firstNotNullOfOrNull null
                    val name = obj["titleName"].artworkCleanString().orEmpty().replace(" ", "").lowercase()
                    if (name == qClean || (qClean.length >= 4 && (name.startsWith(qClean) || qClean.startsWith(name)))) obj else null
                } ?: if (ArtworkWaterfallRepository.containsHangul(q)) {
                    webtoonList.firstNotNullOfOrNull { elem ->
                        val obj = elem as? JsonObject ?: return@firstNotNullOfOrNull null
                        val name = obj["titleName"].artworkCleanString().orEmpty()
                        if (name.contains(q.trim())) obj else null
                    }
                } else null

                if (matchedObj == null) return emptyList()

                val titleId = matchedObj["titleId"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                val thumbnailUrl = matchedObj["thumbnailUrl"].artworkCleanString()?.replace("http://", "https://")
                val matchedTitle = matchedObj["titleName"].artworkCleanString() ?: q
                val out = mutableListOf<ArtworkCandidate>()
                if (!thumbnailUrl.isNullOrBlank()) {
                    out.add(
                        ArtworkCandidate(
                            url = thumbnailUrl,
                            sourceName = "Naver",
                            description = "Official Korean Art",
                            isBanner = false
                        )
                    )
                }
                if (titleId != null) {
                    val headerReq = Request.Builder()
                        .url("https://m.comic.naver.com/webtoon/list?titleId=$titleId")
                        .header("User-Agent", uaMobile)
                        .header("Referer", "https://m.comic.naver.com/")
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .get()
                        .build()
                    client.newCall(headerReq).execute().use { hResp ->
                        if (hResp.isSuccessful) {
                            val html = hResp.body?.string().orEmpty()
                            val banner = (ArtworkWaterfallRepository.NAVER_BACK_IMAGE_REGEX.find(html)?.groupValues?.get(1)
                                ?: ArtworkWaterfallRepository.OG_IMAGE_REGEX.find(html)?.groupValues?.get(1))
                                ?.replace("http://", "https://")
                            if (!banner.isNullOrBlank()) {
                                out.add(
                                    ArtworkCandidate(
                                        url = banner,
                                        sourceName = "Naver",
                                        description = "$matchedTitle (Banner)",
                                        isBanner = true
                                    )
                                )
                            }
                        }
                    }
                }
                out
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }

    fun queryWebtoonsGlobal(q: String): List<ArtworkCandidate> {
        return try {
            val encoded = URLEncoder.encode(q.trim(), "UTF-8")
            val searchReq = Request.Builder()
                .url("https://www.webtoons.com/en/search?keyword=$encoded")
                .header("User-Agent", uaDesktop)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .get()
                .build()
            val html = client.newCall(searchReq).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                resp.body?.string().orEmpty()
            }
            val cardMatches = ArtworkWaterfallRepository.WEBTOONS_CARD_LINK_REGEX.findAll(html).toList()
            if (cardMatches.isEmpty()) return emptyList()

            val qClean = q.replace(" ", "").lowercase()
            val queryWords = q.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }
            val seriesUrl = cardMatches.map { it.groupValues[1] }.firstOrNull { u ->
                val slug = u.substringAfter("/en/").substringAfter("/").substringBefore("/list")
                val cleanSlug = slug.replace("-", "").lowercase()
                cleanSlug == qClean ||
                    (queryWords.size >= 2 && queryWords.count { slug.contains(it) } >= (queryWords.size * 0.7).toInt().coerceAtLeast(2)) ||
                    (queryWords.size == 1 && cleanSlug == queryWords[0])
            } ?: return emptyList()

            val seriesReq = Request.Builder()
                .url(seriesUrl)
                .header("User-Agent", uaDesktop)
                .header("Referer", "https://www.webtoons.com/")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .get()
                .build()
            val seriesHtml = client.newCall(seriesReq).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                resp.body?.string().orEmpty()
            }
            val out = mutableListOf<ArtworkCandidate>()
            val bannerUrl = ArtworkWaterfallRepository.WEBTOONS_BG_REGEX.find(seriesHtml)?.groupValues?.get(1)?.replace("http://", "https://")
            val coverUrl = ArtworkWaterfallRepository.OG_IMAGE_REGEX.find(seriesHtml)?.groupValues?.get(1)
                ?.replace(Regex("\\?type=crop\\d+_\\d+"), "?type=q90")
                ?.replace("http://", "https://")
            if (!coverUrl.isNullOrBlank()) {
                out.add(ArtworkCandidate(url = coverUrl, sourceName = "Naver", description = "Webtoons Global Art", isBanner = false))
            }
            if (!bannerUrl.isNullOrBlank()) {
                out.add(ArtworkCandidate(url = bannerUrl, sourceName = "Naver", description = "$q (Webtoons Banner)", isBanner = true))
            }
            out
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }

    if (ArtworkWaterfallRepository.containsHangul(query)) {
        results.addAll(queryNaverComic(query))
        val fallbackQ = globalQuery?.takeIf { it.isNotBlank() && !ArtworkWaterfallRepository.containsHangul(it) }
        if (fallbackQ != null) {
            results.addAll(queryWebtoonsGlobal(fallbackQ))
        } else if (results.isEmpty()) {
            results.addAll(queryWebtoonsGlobal(query))
        }
    } else {
        results.addAll(queryWebtoonsGlobal(query))
        if (results.isEmpty()) {
            results.addAll(queryNaverComic(query))
        }
    }
    return results
}

internal fun ArtworkWaterfallRepository.fetchKuaikanCoversImpl(query: String): List<ArtworkCandidate> {
    return try {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val request = Request.Builder()
            .url("https://api.kuaikanmanhua.com/v1/search/topic?q=$encoded&size=5")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val body = response.body?.string() ?: return emptyList()
            val root = json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
            val hits = (root["data"] as? JsonObject)?.get("hit") as? JsonArray ?: return emptyList()

            val qClean = query.replace(" ", "").lowercase()
            val matchedObj = hits.firstNotNullOfOrNull { elem ->
                val obj = elem as? JsonObject ?: return@firstNotNullOfOrNull null
                val rawTitle = obj["title"].artworkCleanString().orEmpty()
                val name = rawTitle.replace(" ", "").lowercase()
                if (name == qClean || name.contains(qClean) || qClean.contains(name) || ArtworkWaterfallRepository.isTitleMatch(query, listOf(rawTitle))) {
                    obj
                } else null
            } ?: return emptyList()

            val matchedTitle = matchedObj["title"].artworkCleanString() ?: query
            val verticalCover = matchedObj["vertical_image_url"].artworkCleanString()
                ?.replace(Regex("-w\\d+(\\.w)?$"), "")
            val wideBanner = matchedObj["cover_image_url"].artworkCleanString()
                ?.replace(Regex("-w\\d+(\\.w)?$"), "")

            val out = mutableListOf<ArtworkCandidate>()
            if (!verticalCover.isNullOrBlank()) {
                out.add(ArtworkCandidate(url = verticalCover, sourceName = "Kuaikan", description = "Official Chinese Art", isBanner = false))
            }
            if (!wideBanner.isNullOrBlank()) {
                out.add(ArtworkCandidate(url = wideBanner, sourceName = "Kuaikan", description = "$matchedTitle (Banner)", isBanner = true))
            }
            out
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal fun ArtworkWaterfallRepository.fetchBookWalkerCoversImpl(query: String): List<ArtworkCandidate> {
    if (query.isBlank() || ArtworkWaterfallRepository.containsHangul(query)) return emptyList()
    return try {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val request = Request.Builder()
            .url("https://bookwalker.jp/search/?word=$encoded")
            .header(
                "User-Agent",
                "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
            )
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "ja,en-US;q=0.7,en;q=0.3")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val html = response.body?.string().orEmpty()
            if (html.isBlank()) return emptyList()

            val thumbUrls = ArtworkWaterfallRepository.BOOKWALKER_THUMB_ID_REGEX.findAll(html)
                .map { "https://c.bookwalker.jp/thumbnailImage_${it.groupValues[1]}.jpg" }
                .distinct()
                .take(6)
                .toList()

            val finalUrls = if (thumbUrls.isNotEmpty()) {
                thumbUrls
            } else {
                ArtworkWaterfallRepository.BOOKWALKER_DATA_ORIGINAL_REGEX.findAll(html)
                    .map { it.groupValues[1] }
                    .distinct()
                    .take(6)
                    .toList()
            }

            finalUrls.mapIndexed { idx, coverUrl ->
                ArtworkCandidate(
                    url = coverUrl,
                    sourceName = "BookWalker",
                    description = if (idx == 0) "Official Tankōbon Art" else "Tankōbon Edition ${idx + 1}",
                    isBanner = false
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal fun ArtworkWaterfallRepository.fetchBangumiCoversImpl(title: String, type: Int): List<ArtworkCandidate> {
    return try {
        val payload = buildJsonObject {
            put("keyword", title.trim())
            putJsonObject("filter") {
                putJsonArray("type") {
                    add(type)
                }
            }
        }

        val request = Request.Builder()
            .url("https://api.bgm.tv/v0/search/subjects")
            .header("User-Agent", "OmniTrack/1.0.0 (Android; https://github.com/ExZyO/OmniTrack)")
            .header("Accept", "application/json")
            .post(payload.toString().toByteArray(Charsets.UTF_8).toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val responseStr = response.body?.string() ?: return emptyList()
            val parsed = json.parseToJsonElement(responseStr) as? JsonObject ?: return emptyList()
            val data = parsed["data"] as? JsonArray ?: return emptyList()

            val matchedSubjects = data.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val name = obj["name"].artworkCleanString()
                val nameCn = obj["name_cn"].artworkCleanString()
                val candidateTitles = listOfNotNull(name, nameCn)
                if (ArtworkWaterfallRepository.isTitleMatch(title, candidateTitles)) obj else null
            }
            val subjectsToUse = matchedSubjects.ifEmpty { data.take(2).mapNotNull { it as? JsonObject } }

            val candidates = mutableListOf<ArtworkCandidate>()
            subjectsToUse.take(4).forEach { item ->
                val images = item["images"] as? JsonObject
                val rawUrl = images?.get("large").artworkCleanString()
                    ?: images?.get("common").artworkCleanString()
                    ?: item["image"].artworkCleanString()
                val url = rawUrl?.let { if (it.startsWith("http://")) it.replaceFirst("http://", "https://") else it }
                val name = item["name_cn"].artworkCleanString() ?: item["name"].artworkCleanString() ?: title

                if (!url.isNullOrBlank()) {
                    candidates.add(
                        ArtworkCandidate(
                            url = url,
                            sourceName = "Bangumi",
                            description = if (matchedSubjects.isNotEmpty()) "Official Series Art" else name,
                            isBanner = false
                        )
                    )
                }
            }

            // Fetch related anime adaptation key visual as wide banner candidate for manga
            if (type == 1) {
                val primarySubjectId = (matchedSubjects.firstOrNull() ?: subjectsToUse.firstOrNull())
                    ?.get("id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                if (primarySubjectId != null) {
                    try {
                        val relReq = Request.Builder()
                            .url("https://api.bgm.tv/v0/subjects/$primarySubjectId/subjects")
                            .header("User-Agent", "OmniTrack/1.0.0 (Android; https://github.com/ExZyO/OmniTrack)")
                            .get()
                            .build()
                        client.newCall(relReq).execute().use { relResp ->
                            if (relResp.isSuccessful) {
                                val relBody = relResp.body?.string().orEmpty()
                                val relArr = json.parseToJsonElement(relBody) as? JsonArray
                                val animeSubject = relArr?.firstNotNullOfOrNull { elem ->
                                    val obj = elem as? JsonObject
                                    if (obj?.get("type").artworkCleanString() == "2") obj else null
                                }
                                val animeImages = animeSubject?.get("images") as? JsonObject
                                val rawAnimeImg = animeImages?.get("large").artworkCleanString()
                                    ?: animeImages?.get("common").artworkCleanString()
                                val animeImg = rawAnimeImg?.let { if (it.startsWith("http://")) it.replaceFirst("http://", "https://") else it }
                                val animeName = animeSubject?.get("name_cn").artworkCleanString()
                                    ?: animeSubject?.get("name").artworkCleanString()
                                    ?: title
                                if (!animeImg.isNullOrBlank()) {
                                    candidates.add(
                                        ArtworkCandidate(
                                            url = animeImg,
                                            sourceName = "Bangumi",
                                            description = "$animeName (Anime Visual Banner)",
                                            isBanner = true
                                        )
                                    )
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }
            }

            candidates
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal fun ArtworkWaterfallRepository.fetchKitsuCoversImpl(title: String, isAnime: Boolean): List<ArtworkCandidate> {
    return try {
        val endpoint = if (isAnime) "anime" else "manga"
        val encoded = URLEncoder.encode(title, "UTF-8")
        val request = Request.Builder()
            .url("https://kitsu.io/api/edge/$endpoint?filter[text]=$encoded&page[limit]=5")
            .header("Accept", "application/vnd.api+json")
            .header("User-Agent", "OmniTrack/1.0")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val responseStr = response.body?.string() ?: return emptyList()
            val parsed = json.parseToJsonElement(responseStr) as? JsonObject ?: return emptyList()
            val data = parsed["data"] as? JsonArray ?: return emptyList()

            val candidates = mutableListOf<ArtworkCandidate>()
            data.forEach { elem ->
                val attrs = (elem as? JsonObject)?.get("attributes") as? JsonObject ?: return@forEach
                val posterImage = attrs["posterImage"] as? JsonObject
                val url = posterImage?.get("original").artworkCleanString()
                    ?: posterImage?.get("large").artworkCleanString()
                val canonicalTitle = attrs["canonicalTitle"].artworkCleanString() ?: title
                if (!url.isNullOrBlank()) {
                    candidates.add(
                        ArtworkCandidate(
                            url = url,
                            sourceName = "Kitsu",
                            description = canonicalTitle,
                            isBanner = false
                        )
                    )
                }
                val coverImageObj = attrs["coverImage"] as? JsonObject
                val coverImage = coverImageObj?.get("original").artworkCleanString()
                    ?: coverImageObj?.get("large").artworkCleanString()
                if (!coverImage.isNullOrBlank()) {
                    candidates.add(
                        ArtworkCandidate(
                            url = coverImage,
                            sourceName = "Kitsu",
                            description = "$canonicalTitle (Banner)",
                            isBanner = true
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

internal fun ArtworkWaterfallRepository.fetchJikanMangaPicturesImpl(malId: Long): List<ArtworkCandidate> {
    if (malId <= 0) return emptyList()
    return try {
        val request = Request.Builder()
            .url("https://jikanfortheweebs.midnightignite.me/v4/manga/$malId/pictures")
            .header("Accept", "application/json")
            .header("User-Agent", "OmniTrack/1.0 (Android)")
            .get()
            .build()

        jikanClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val body = response.body?.string() ?: return emptyList()
            val root = json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
            val data = root["data"] as? JsonArray ?: return emptyList()

            data.mapIndexedNotNull { idx, elem ->
                val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
                val url = (obj["jpg"] as? JsonObject)?.get("large_image_url").artworkCleanString()
                    ?: (obj["webp"] as? JsonObject)?.get("large_image_url").artworkCleanString()
                    ?: (obj["jpg"] as? JsonObject)?.get("image_url").artworkCleanString()
                    ?: return@mapIndexedNotNull null
                ArtworkCandidate(
                    url = url,
                    sourceName = "MyAnimeList",
                    description = "MAL Picture #${idx + 1}",
                    isBanner = false
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal fun ArtworkWaterfallRepository.fetchTvMazeCoversImpl(title: String): List<ArtworkCandidate> {
    return try {
        val encoded = URLEncoder.encode(title, "UTF-8")
        val request = Request.Builder()
            .url("https://api.tvmaze.com/search/shows?q=$encoded")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val responseStr = response.body?.string() ?: return emptyList()
            val list = json.parseToJsonElement(responseStr).jsonArray

            list.mapNotNull { item ->
                val show = item.jsonObject["show"]?.jsonObject
                val image = show?.get("image")?.jsonObject
                val url = image?.get("original").artworkCleanString()
                    ?: image?.get("medium").artworkCleanString()
                val showName = show?.get("name").artworkCleanString() ?: title

                if (url != null) {
                    ArtworkCandidate(
                        url = url,
                        sourceName = "TVMaze",
                        description = showName
                    )
                } else null
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

internal suspend fun ArtworkWaterfallRepository.fetchSteamCoversImpl(title: String, knownSteamAppId: Long?): List<ArtworkCandidate> = coroutineScope {
    try {
        val matchedApps: List<Pair<String, String>> = buildList {
            if (knownSteamAppId != null && knownSteamAppId > 0L) {
                add(knownSteamAppId.toString() to title)
            }
            val encoded = URLEncoder.encode(title, "UTF-8")
            val request = Request.Builder()
                .url("https://store.steampowered.com/api/storesearch/?term=$encoded&l=english&cc=US")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val responseStr = response.body?.string()
                    if (!responseStr.isNullOrBlank()) {
                        val parsed = json.parseToJsonElement(responseStr).artworkAsObj()
                        val items = parsed?.get("items").artworkAsArr()
                        items?.take(3)?.forEach { elem ->
                            val o = elem.artworkAsObj() ?: return@forEach
                            val id = o["id"].artworkCleanString() ?: return@forEach
                            val name = o["name"].artworkCleanString() ?: title
                            if (none { it.first == id }) {
                                add(id to name)
                            }
                        }
                    }
                }
            }
        }
        if (matchedApps.isEmpty()) return@coroutineScope emptyList()

        val candidates = mutableListOf<ArtworkCandidate>()
        for ((id, name) in matchedApps.take(3)) {
            candidates.add(ArtworkCandidate(url = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/$id/library_600x900_2x.jpg", sourceName = "Steam", description = "$name (Library 2x)", isBanner = false))
            candidates.add(ArtworkCandidate(url = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/$id/library_600x900.jpg", sourceName = "Steam", description = name, isBanner = false))
            candidates.add(ArtworkCandidate(url = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/$id/library_hero.jpg", sourceName = "Steam Hero", description = "$name (Hero Banner)", isBanner = true, isScreenshot = false))
            candidates.add(ArtworkCandidate(url = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/$id/header.jpg", sourceName = "Steam", description = "$name (Header)", isBanner = true, isScreenshot = false))
            candidates.add(ArtworkCandidate(url = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/$id/capsule_616x353.jpg", sourceName = "Steam", description = "$name (Capsule)", isBanner = false))
        }

        val detailBatches = matchedApps.take(2).map { (id, name) ->
            async {
                withTimeoutOrNull(2500L) {
                    val batch = mutableListOf<ArtworkCandidate>()
                    try {
                        val dReq = Request.Builder().url("https://store.steampowered.com/api/appdetails?appids=$id").get().build()
                        client.newCall(dReq).execute().use { dResp ->
                            if (dResp.isSuccessful) {
                                val dBody = dResp.body?.string().orEmpty()
                                val dParsed = json.parseToJsonElement(dBody).artworkAsObj()
                                val appData = dParsed?.get(id).artworkAsObj()?.get("data").artworkAsObj()
                                if (appData != null) {
                                    val bgRaw = appData["background_raw"].artworkCleanString() ?: appData["background"].artworkCleanString()
                                    if (!bgRaw.isNullOrBlank()) {
                                        batch.add(ArtworkCandidate(url = bgRaw, sourceName = "Steam Background", description = "$name (Key Backdrop)", isBanner = true, isScreenshot = false))
                                    }
                                    val headerImg = appData["header_image"].artworkCleanString()
                                    if (!headerImg.isNullOrBlank()) {
                                        batch.add(ArtworkCandidate(url = headerImg, sourceName = "Steam", description = "$name (Store Header)", isBanner = true, isScreenshot = false))
                                    }
                                    val screenshots = appData["screenshots"].artworkAsArr()
                                    screenshots?.take(10)?.forEachIndexed { idx, s ->
                                        val sUrl = s.artworkAsObj()?.get("path_full").artworkCleanString()
                                        if (!sUrl.isNullOrBlank()) {
                                            batch.add(ArtworkCandidate(url = sUrl, sourceName = "Steam", description = "$name (Screenshot ${idx + 1})", isBanner = true, isScreenshot = true))
                                        }
                                    }
                                }
                            }
                        }
                    } catch (_: Exception) {}
                    batch
                }.orEmpty()
            }
        }.awaitAll().flatten()

        candidates.addAll(detailBatches)
        candidates
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}
