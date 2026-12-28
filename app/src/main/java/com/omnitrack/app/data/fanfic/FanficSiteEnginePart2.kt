package com.omnitrack.app.data.fanfic

import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.FanficMetaPayload
import com.omnitrack.app.data.model.FanficRating
import com.omnitrack.app.data.model.FanficSite
import com.omnitrack.app.data.model.FanficSourceLink
import com.omnitrack.app.data.model.FanficThreadmarkCategory
import com.omnitrack.app.data.model.FanficWorkStatus
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.model.canonicalizeFanficUrl
import com.omnitrack.app.data.model.decodeFanficMeta
import com.omnitrack.app.data.model.encodeFanficMeta
import com.omnitrack.app.data.model.isLikelyWattpadFanfic
import com.omnitrack.app.data.network.NetworkClient
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder

internal suspend fun FanficSiteEngine.fetchViaFicHubImpl(
    canonicalUrl: String,
    workId: String?): FanficFetchResult = withContext(Dispatchers.IO) {
    try {
        val apiUrl = "https://fichub.net/api/v0/meta?q=${URLEncoder.encode(canonicalUrl, "UTF-8")}"
        val (code, _, body) = executeGet(apiUrl)
        if (code !in 200..299 || body.isBlank()) {
            return@withContext FanficFetchResult.RequiresWebView(
                site = FanficSite.FFN,
                url = canonicalUrl,
                reason = "FF.net Cloudflare is active and FicHub had no cached record — open FF.net in WebView and tap Import Page"
            )
        }
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        val err = obj?.get("err")?.jsonPrimitive?.intOrNull ?: 0
        val meta = obj?.get("meta") as? JsonObject
            ?: return@withContext FanficFetchResult.RequiresWebView(
                site = FanficSite.FFN,
                url = canonicalUrl,
                reason = "Open FF.net page in WebView and tap Import Page (${obj?.get("msg")?.jsonPrimitive?.contentOrNull ?: "not cached"})"
            )
        if (err != 0) {
            return@withContext FanficFetchResult.RequiresWebView(
                site = FanficSite.FFN,
                url = canonicalUrl,
                reason = "Open FF.net page in WebView and tap Import Page"
            )
        }
        val title = meta["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "FF.net Story" }
        val author = meta["author"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "FF.net Author" }
        val authorUrl = meta["authorUrl"]?.jsonPrimitive?.contentOrNull
        val rawDesc = meta["description"]?.jsonPrimitive?.contentOrNull
        val summary = rawDesc?.let { Jsoup.parse(it).text().trim() }
        val words = meta["words"]?.jsonPrimitive?.intOrNull
        val chapCount = meta["chapters"]?.jsonPrimitive?.intOrNull
        val statusStr = meta["status"]?.jsonPrimitive?.contentOrNull
        val updated = meta["updated"]?.jsonPrimitive?.contentOrNull
        val created = meta["created"]?.jsonPrimitive?.contentOrNull
        val extra = meta["rawExtendedMeta"] as? JsonObject ?: meta["extraMeta"] as? JsonObject

        val ratedRaw = extra?.get("rated")?.jsonPrimitive?.contentOrNull
            ?: extra?.get("rating")?.jsonPrimitive?.contentOrNull
        val rawFandom = extra?.get("fandom")?.jsonPrimitive?.contentOrNull
        val fandoms = rawFandom?.split("+", ",", "&")?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        val genres = (extra?.get("genres") as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val chars = (extra?.get("characters") as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val coverUrl = extra?.get("cover")?.jsonPrimitive?.contentOrNull
            ?: meta["cover"]?.jsonPrimitive?.contentOrNull
        val storyId = workId?.removePrefix("ffn:")
            ?: Regex("""/s/(\d+)""").find(canonicalUrl)?.groupValues?.getOrNull(1)
        val generatedChapters = if (chapCount != null && chapCount > 0 && storyId != null) {
            (1..chapCount).map { num ->
                FanficParsedChapter(
                    chapterNumber = num,
                    title = "Chapter $num",
                    category = FanficThreadmarkCategory.MAIN,
                    sourceSite = FanficSite.FFN,
                    chapterUrl = "https://www.fanfiction.net/s/$storyId/$num/"
                )
            }
        } else emptyList()

        FanficFetchResult.Success(
            FanficParsedWork(
                site = FanficSite.FFN,
                canonicalUrl = canonicalUrl,
                workId = workId,
                title = title,
                author = author,
                authorUrl = authorUrl,
                summary = summary,
                coverUrl = coverUrl,
                rating = FanficRating.fromRaw(ratedRaw),
                workStatus = FanficWorkStatus.fromRaw(statusStr),
                wordCount = words,
                totalChapters = chapCount,
                fandoms = fandoms,
                characters = chars,
                freeformTags = genres,
                publishedDate = created,
                updatedDate = updated,
                isCrossover = fandoms.size > 1,
                chapters = generatedChapters
            )
        )
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        FanficFetchResult.RequiresWebView(
            site = FanficSite.FFN,
            url = canonicalUrl,
            reason = "Open FF.net in WebView and tap Import Page (${e.message ?: "network error"})"
        )
    }
}

internal fun FanficSiteEngine.parseHtmlSnapshotImpl(url: String, html: String): FanficFetchResult {
    if (html.isBlank()) return FanficFetchResult.Error("Page HTML is empty")
    val (site, canonical, workId) = canonicalizeFanficUrl(url)
    val doc = Jsoup.parse(html, site.baseUrl.ifBlank { canonical })
    return when (site) {
        FanficSite.AO3 -> {
            val numericId = workId?.removePrefix("ao3:") ?: "0"
            val work = parseAo3WorkDocument(doc, canonical, numericId)
                ?: return FanficFetchResult.Error("Navigate to an AO3 work page before importing")
            FanficFetchResult.Success(work)
        }
        FanficSite.FFN -> parseFfnHtmlDocument(doc, canonical, workId)
        FanficSite.WATTPAD -> parseWattpadHtmlDocument(doc, canonical, workId)
        FanficSite.ASIANFANFICS -> parseAsianfanficsHtmlDocument(doc, canonical, workId)
        FanficSite.SB, FanficSite.SV, FanficSite.QQ -> {
            val base = parseXenForoThreadDocument(doc, site, canonical, workId)
            val tmPair = parseXenForoThreadmarksPage(doc, site, FanficThreadmarkCategory.MAIN)
            val resolved = base ?: if (tmPair.first.isNotEmpty()) {
                FanficParsedWork(
                    site = site,
                    canonicalUrl = canonical,
                    workId = workId,
                    title = doc.title().substringBefore(" | ").trim().ifBlank { "${site.shortBadge} Thread" },
                    wordCount = tmPair.second,
                    totalChapters = tmPair.first.size,
                    chapters = tmPair.first
                )
            } else null
            if (resolved != null) {
                val chaps = resolved.chapters.ifEmpty { tmPair.first }
                FanficFetchResult.Success(
                    resolved.copy(
                        chapters = chaps,
                        totalChapters = resolved.totalChapters ?: chaps.size.takeIf { it > 0 },
                        wordCount = resolved.wordCount ?: tmPair.second
                    )
                )
            } else {
                FanficFetchResult.Error("Open the story thread or its Threadmarks page first")
            }
        }
        FanficSite.OTHER -> {
            val pageTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
                ?: doc.title().trim().ifBlank { "Web Fanfiction" }
            val desc = doc.selectFirst("meta[property=og:description], meta[name=description]")?.attr("content")?.trim()
            val img = doc.selectFirst("meta[property=og:image]")?.attr("content")?.trim()
            FanficFetchResult.Success(
                FanficParsedWork(
                    site = FanficSite.OTHER,
                    canonicalUrl = canonical,
                    workId = workId,
                    title = pageTitle,
                    summary = desc,
                    coverUrl = img
                )
            )
        }
    }
}

internal fun FanficSiteEngine.parseFfnHtmlDocumentImpl(doc: Document, canonicalUrl: String, workId: String?): FanficFetchResult {
    val profile = doc.selectFirst("#profile_top")
        ?: return FanficFetchResult.Error("Navigate to a FanFiction.net story page before importing")
    val title = profile.selectFirst("b.xcontrast_txt")?.text()?.trim()
        ?.takeIf { it.isNotBlank() } ?: "FF.net Story"
    val authorEl = profile.selectFirst("a.xcontrast_txt[href*='/u/']")
    val author = authorEl?.text()?.trim().orEmpty().ifBlank { "FF.net Author" }
    val authorUrl = authorEl?.absUrl("href")?.takeIf { it.isNotBlank() }
    val summary = profile.selectFirst("div.xcontrast_txt")?.text()?.trim()
    val coverUrl = profile.selectFirst("img.cimage")?.absUrl("src")?.takeIf { it.startsWith("http") }

    val grayMeta = profile.selectFirst("span.xgray")?.text().orEmpty()
    val ratedRaw = Regex("""Rated:\s*(?:Fiction\s+)?([A-Za-z+]+)""").find(grayMeta)?.groupValues?.getOrNull(1)
    val words = Regex("""Words:\s*([\d,]+)""").find(grayMeta)?.groupValues?.getOrNull(1)?.replace(",", "")?.toIntOrNull()
    val chCount = Regex("""Chapters:\s*([\d,]+)""").find(grayMeta)?.groupValues?.getOrNull(1)?.replace(",", "")?.toIntOrNull()
    val isComplete = grayMeta.contains("Status: Complete", ignoreCase = true)
    val fandomLine = doc.select("#pre_story_links a.xcontrast_txt").lastOrNull()?.text()?.trim().orEmpty()
    val fandoms = if (fandomLine.contains("+") || fandomLine.contains("Crossover")) {
        fandomLine.removeSuffix("Crossover").split("+").map { it.trim() }.filter { it.isNotBlank() }
    } else listOfNotNull(fandomLine.takeIf { it.isNotBlank() })

    val storyId = workId?.removePrefix("ffn:") ?: Regex("""/s/(\d+)""").find(canonicalUrl)?.groupValues?.getOrNull(1)
    val chapOpts = doc.select("#chap_select").firstOrNull()?.select("option").orEmpty()
    val chapters = if (chapOpts.isNotEmpty() && storyId != null) {
        chapOpts.mapIndexed { idx, opt ->
            val num = opt.attr("value").toIntOrNull() ?: (idx + 1)
            val cleanName = opt.text().trim().replace(Regex("""^\d+\.\s*"""), "").ifBlank { "Chapter $num" }
            FanficParsedChapter(
                chapterNumber = num,
                title = cleanName,
                category = FanficThreadmarkCategory.MAIN,
                sourceSite = FanficSite.FFN,
                chapterUrl = "https://www.fanfiction.net/s/$storyId/$num/"
            )
        }
    } else if (storyId != null) {
        listOf(
            FanficParsedChapter(
                chapterNumber = 1,
                title = title,
                category = FanficThreadmarkCategory.MAIN,
                sourceSite = FanficSite.FFN,
                chapterUrl = "https://www.fanfiction.net/s/$storyId/1/"
            )
        )
    } else emptyList()

    return FanficFetchResult.Success(
        FanficParsedWork(
            site = FanficSite.FFN,
            canonicalUrl = canonicalUrl,
            workId = workId,
            title = title,
            author = author,
            authorUrl = authorUrl,
            summary = summary,
            coverUrl = coverUrl,
            rating = FanficRating.fromRaw(ratedRaw),
            workStatus = if (isComplete) FanficWorkStatus.COMPLETE else FanficWorkStatus.ONGOING,
            wordCount = words,
            totalChapters = chCount ?: chapters.size.takeIf { it > 0 },
            fandoms = fandoms,
            isCrossover = fandoms.size > 1,
            chapters = chapters
        )
    )
}

internal fun FanficSiteEngine.wattpadJsonHeadersImpl(): Map<String, String> = mapOf(
    "Accept" to "application/json",
    "X-Requested-With" to "XMLHttpRequest",
    "Referer" to "https://www.wattpad.com/"
)

internal fun FanficSiteEngine.parseWattpadStoryJsonImpl(obj: JsonObject): FanficParsedWork? {
    val storyId = obj["id"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val description = obj["description"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
    val cover = obj["cover"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.startsWith("http") }
    val canonical = "https://www.wattpad.com/story/$storyId"

    val userObj = obj["user"] as? JsonObject
    val username = userObj?.get("username")?.jsonPrimitive?.contentOrNull?.trim()
    val displayName = userObj?.get("name")?.jsonPrimitive?.contentOrNull?.trim()
    val author = displayName?.takeIf { it.isNotBlank() }
        ?: username?.takeIf { it.isNotBlank() }
        ?: "Wattpad Author"
    val authorUrl = username?.takeIf { it.isNotBlank() }?.let { "https://www.wattpad.com/user/$it" }

    val mature = obj["mature"]?.jsonPrimitive?.booleanOrNull == true
    val completed = obj["completed"]?.jsonPrimitive?.booleanOrNull == true
    val isStoryPaywalled = obj["isPaywalled"]?.jsonPrimitive?.booleanOrNull == true
    val numParts = obj["numParts"]?.jsonPrimitive?.intOrNull
    val readCount = obj["readCount"]?.jsonPrimitive?.intOrNull
    val voteCount = obj["voteCount"]?.jsonPrimitive?.intOrNull
    val commentCount = obj["commentCount"]?.jsonPrimitive?.intOrNull
    val createDate = obj["createDate"]?.jsonPrimitive?.contentOrNull?.take(10)
    val modifyDate = obj["modifyDate"]?.jsonPrimitive?.contentOrNull?.take(10) ?: createDate
    val language = (obj["language"] as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim()

    val rawTags = (obj["tags"] as? JsonArray)?.mapNotNull { el ->
        el.jsonPrimitive.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
    }.orEmpty()
    val tagsWithBadges = if (isStoryPaywalled) (rawTags + "Paid Story").distinct() else rawTags
    val isFanfic = isLikelyWattpadFanfic(tagsWithBadges, description, title)
    val fandoms = if (isFanfic) {
        rawTags.filterNot { it.equals("fanfiction", true) || it.equals("fanfic", true) }.take(3)
    } else {
        emptyList()
    }

    val partsArr = obj["parts"] as? JsonArray
    val parsedChapters = partsArr?.mapIndexedNotNull { idx, el ->
        val pObj = el as? JsonObject ?: return@mapIndexedNotNull null
        val partId = pObj["id"]?.jsonPrimitive?.contentOrNull?.trim()
        val rawPartTitle = pObj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Part ${idx + 1}" }
        val partPaid = pObj["isPaywalled"]?.jsonPrimitive?.booleanOrNull == true
        val partTitle = if (partPaid && !rawPartTitle.contains("[Paid]", ignoreCase = true)) {
            "$rawPartTitle [Paid]"
        } else rawPartTitle
        val partUrl = pObj["url"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.startsWith("http") }
            ?: partId?.let { "https://www.wattpad.com/$it" }
        val partWords = pObj["wordCount"]?.jsonPrimitive?.intOrNull
        val partDate = pObj["modifyDate"]?.jsonPrimitive?.contentOrNull?.take(10)
        FanficParsedChapter(
            chapterNumber = idx + 1,
            title = partTitle,
            category = FanficThreadmarkCategory.MAIN,
            sourceSite = FanficSite.WATTPAD,
            chapterUrl = partUrl,
            wordCount = partWords,
            publishedDate = partDate
        )
    }.orEmpty()

    val totalWords = parsedChapters.mapNotNull { it.wordCount }.takeIf { it.isNotEmpty() }?.sum()

    return FanficParsedWork(
        site = FanficSite.WATTPAD,
        canonicalUrl = canonical,
        workId = "wp:$storyId",
        title = title,
        author = author,
        authorUrl = authorUrl,
        summary = description,
        coverUrl = cover,
        rating = if (mature) FanficRating.MATURE else FanficRating.TEEN,
        workStatus = if (completed) FanficWorkStatus.COMPLETE else FanficWorkStatus.ONGOING,
        wordCount = totalWords,
        totalChapters = numParts ?: parsedChapters.size.takeIf { it > 0 },
        fandoms = fandoms,
        freeformTags = tagsWithBadges,
        language = language,
        kudosCount = voteCount,
        hitsCount = readCount,
        commentsCount = commentCount,
        publishedDate = createDate,
        updatedDate = modifyDate,
        isCrossover = fandoms.size > 1,
        isArchiveLocked = isStoryPaywalled,
        chapters = parsedChapters
    )
}

internal suspend fun FanficSiteEngine.fetchWattpadStoryImpl(
    canonicalUrl: String,
    workId: String?,
    cookie: String?): FanficFetchResult = withContext(Dispatchers.IO) {
    try {
        var resolvedStoryId = workId?.takeIf { it.startsWith("wp:") }?.removePrefix("wp:")
            ?: Regex("""/story/(\d+)""").find(canonicalUrl)?.groupValues?.getOrNull(1)

        // Resolve chapter/part URLs (e.g. wattpad.com/12345678-chapter-1) -> parent story ID
        if (resolvedStoryId.isNullOrBlank()) {
            val partId = workId?.takeIf { it.startsWith("wp_part:") }?.removePrefix("wp_part:")
                ?: Regex("""wattpad\.com/(\d+)""").find(canonicalUrl)?.groupValues?.getOrNull(1)
            if (!partId.isNullOrBlank()) {
                val (pCode, _, pBody) = withWattpadDelay {
                    executeGet(
                        url = "https://www.wattpad.com/api/v3/story_parts/$partId?fields=groupId",
                        cookie = cookie,
                        extraHeaders = wattpadJsonHeaders()
                    )
                }
                if (pCode in 200..299 && pBody.trimStart().startsWith("{")) {
                    val pObj = runCatching { json.parseToJsonElement(pBody).jsonObject }.getOrNull()
                    resolvedStoryId = pObj?.get("groupId")?.jsonPrimitive?.contentOrNull?.trim()
                }
            }
        }

        if (resolvedStoryId.isNullOrBlank()) {
            return@withContext FanficFetchResult.RequiresWebView(
                site = FanficSite.WATTPAD,
                url = canonicalUrl,
                reason = "Open this Wattpad story in WebView and tap Import Page"
            )
        }

        val apiUrl = "https://www.wattpad.com/api/v3/stories/$resolvedStoryId?fields=${URLEncoder.encode(WATTPAD_STORY_FIELDS, "UTF-8")}"
        val (code, _, body) = withWattpadDelay {
            executeGet(url = apiUrl, cookie = cookie, extraHeaders = wattpadJsonHeaders())
        }
        if (isCloudflareChallenge(code, body) || code == 401 || code == 403) {
            return@withContext FanficFetchResult.RequiresWebView(
                site = FanficSite.WATTPAD,
                url = "https://www.wattpad.com/story/$resolvedStoryId",
                reason = "Wattpad requested sign-in or browser verification — open in WebView then tap Import Page"
            )
        }
        if (code !in 200..299 || !body.trimStart().startsWith("{")) {
            return@withContext FanficFetchResult.RequiresWebView(
                site = FanficSite.WATTPAD,
                url = "https://www.wattpad.com/story/$resolvedStoryId",
                reason = "Wattpad returned HTTP $code — open in WebView to import"
            )
        }

        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        val parsed = obj?.let { parseWattpadStoryJson(it) }
            ?: return@withContext FanficFetchResult.RequiresWebView(
                site = FanficSite.WATTPAD,
                url = "https://www.wattpad.com/story/$resolvedStoryId",
                reason = "Could not parse Wattpad story — open in WebView to import"
            )
        FanficFetchResult.Success(parsed)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("FanficSiteEngine", "fetchWattpadStory error: ${e.message}")
        FanficFetchResult.RequiresWebView(
            site = FanficSite.WATTPAD,
            url = canonicalUrl,
            reason = "Open Wattpad page in WebView and tap Import Page (${e.message ?: "network error"})"
        )
    }
}

internal suspend fun FanficSiteEngine.searchWattpadImpl(
    query: String,
    page: Int,
    cookie: String?,
    targetMediaType: MediaType?): List<SearchResultItem> = withContext(Dispatchers.IO) {
    try {
        val cleanQ = query.trim()
        if (cleanQ.isBlank()) return@withContext emptyList()
        val limit = 20
        val offset = ((page.coerceAtLeast(1) - 1) * limit)
        val url = "https://www.wattpad.com/api/v3/stories?query=${URLEncoder.encode(cleanQ, "UTF-8")}&limit=$limit&offset=$offset&fields=${URLEncoder.encode(WATTPAD_LIST_STORY_FIELDS, "UTF-8")}"
        val (code, _, body) = withWattpadDelay {
            executeGet(url = url, cookie = cookie, extraHeaders = wattpadJsonHeaders())
        }
        if (code !in 200..299 || !body.trimStart().startsWith("{")) return@withContext emptyList()
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return@withContext emptyList()
        val stories = root["stories"] as? JsonArray ?: return@withContext emptyList()
        val parsedWorks = stories.mapNotNull { el ->
            (el as? JsonObject)?.let { parseWattpadStoryJson(it) }
        }
        parsedWorks.map { work ->
            val resolvedType = targetMediaType ?: MediaType.FANFICTION
            work.toSearchResultItem(targetMediaType = resolvedType)
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("FanficSiteEngine", "searchWattpad error: ${e.message}")
        emptyList()
    }
}

internal suspend fun FanficSiteEngine.fetchWattpadDiscoverShelfImpl(
    shelfKey: String,
    page: Int,
    cookie: String?): List<SearchResultItem> = when (shelfKey) {
    "wattpad_fanfic" -> searchWattpad(
        query = "fanfiction",
        page = page,
        cookie = cookie,
        targetMediaType = MediaType.FANFICTION
    )
    "wattpad_webnovels" -> searchWattpad(
        query = "fantasy romance",
        page = page,
        cookie = cookie,
        targetMediaType = MediaType.NOVEL
    )
    "wattpad_scifi_novels" -> searchWattpad(
        query = "sci-fi adventure",
        page = page,
        cookie = cookie,
        targetMediaType = MediaType.NOVEL
    )
    else -> searchWattpad(
        query = "popular",
        page = page,
        cookie = cookie,
        targetMediaType = MediaType.FANFICTION
    )
}

internal fun FanficSiteEngine.appendWattpadQueryParamImpl(url: String, key: String, encodedValue: String): String {
    val sep = if ('?' in url) '&' else '?'
    return "$url$sep$key=$encodedValue"
}

internal fun FanficSiteEngine.normalizeWattpadNextUrlImpl(rawNext: String, encodedFields: String): String {
    val abs = if (rawNext.startsWith("/")) "https://www.wattpad.com$rawNext" else rawNext
    return if ("fields=" in abs) abs else appendWattpadQueryParam(abs, "fields", encodedFields)
}

internal suspend fun FanficSiteEngine.fetchWattpadPagedStoriesImpl(
    baseUrlWithoutOffset: String,
    cookie: String?,
    label: String,
    pageSize: Int,
    maxPages: Int,
    failOnAuthError: Boolean,
    onProgress: (suspend (fetched: Int, total: Int?) -> Unit)?): FanficSiteEngine.WattpadPagedFetchResult {
    val encodedFields = URLEncoder.encode(WATTPAD_LIST_STORY_FIELDS, "UTF-8")
    val collected = mutableListOf<FanficParsedWork>()
    val seenIds = HashSet<String>()
    val seenUrls = HashSet<String>()
    var offset = 0
    var nextUrl: String? = null
    var reportedTotal: Int? = null
    var hadSuccessResponse = false

    for (page in 1..maxPages) {
        val requestUrl = nextUrl ?: run {
            var u = appendWattpadQueryParam(baseUrlWithoutOffset, "limit", pageSize.toString())
            u = appendWattpadQueryParam(u, "offset", offset.toString())
            if ("fields=" !in u) {
                u = appendWattpadQueryParam(u, "fields", encodedFields)
            }
            u
        }
        if (!seenUrls.add(requestUrl)) break

        var attempt = 0
        var code: Int
        var body: String
        while (true) {
            val res = withWattpadDelay {
                executeGet(url = requestUrl, cookie = cookie, extraHeaders = wattpadJsonHeaders())
            }
            code = res.first
            body = res.third
            if (code == 429 && attempt < 2) {
                attempt++
                AppLogger.w("FanficSiteEngine", "$label page $page HTTP 429, backing off (attempt $attempt)")
                delay(1500L * attempt)
                continue
            }
            break
        }

        if (failOnAuthError && (code == 401 || code == 403)) {
            throw IllegalStateException("Wattpad session expired — sign in again in WebView")
        }
        if (code !in 200..299 || !body.trimStart().startsWith("{")) {
            AppLogger.w("FanficSiteEngine", "$label page $page stopped (HTTP $code)")
            break
        }

        hadSuccessResponse = true
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: break
        val pageTotal = root["total"]?.jsonPrimitive?.intOrNull
        if (pageTotal != null && pageTotal > 0) {
            reportedTotal = pageTotal
        }
        val rawNext = root["nextUrl"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        val arr = root["stories"] as? JsonArray ?: break

        var addedThisPage = 0
        for (el in arr) {
            val obj = el as? JsonObject ?: continue
            val parsed = parseWattpadStoryJson(obj) ?: continue
            val dedupKey = parsed.workId ?: parsed.canonicalUrl
            if (seenIds.add(dedupKey)) {
                collected.add(parsed)
                addedThisPage++
            }
        }

        AppLogger.i(
            "FanficSiteEngine",
            "$label page $page: batch=${arr.size}, new=$addedThisPage, unique=${collected.size}, total=$reportedTotal, hasNext=${rawNext != null}"
        )
        onProgress?.invoke(collected.size, reportedTotal)

        if (arr.isEmpty() || addedThisPage == 0) break
        if (reportedTotal != null && collected.size >= reportedTotal) break

        offset += arr.size
        if (rawNext != null) {
            nextUrl = normalizeWattpadNextUrl(rawNext, encodedFields)
        } else if ((reportedTotal != null && offset < reportedTotal) || arr.size >= pageSize) {
            nextUrl = null
        } else {
            break
        }
    }

    return FanficSiteEngine.WattpadPagedFetchResult(works = collected, hadSuccessResponse = hadSuccessResponse)
}

internal suspend fun FanficSiteEngine.fetchWattpadUserReadingListsImpl(
    username: String,
    cookie: String?,
    onProgress: (suspend (String) -> Unit)?): Result<List<FanficParsedWork>> = withContext(Dispatchers.IO) {
    runCatching {
        val cleanUser = username.trim().removePrefix("@")
        require(cleanUser.isNotBlank()) { "Enter a Wattpad username" }
        val encUser = URLEncoder.encode(cleanUser, "UTF-8")
        val encodedListFields = URLEncoder.encode("total,nextUrl,lists(id,name,numStories)", "UTF-8")

        val allLists = mutableListOf<Triple<String, String, Int?>>()
        val seenListIds = HashSet<String>()
        val seenListUrls = HashSet<String>()
        var listOffset = 0
        var listNextUrl: String? = null
        var listTotal: Int? = null
        var fetchedFirstPage = false

        for (listPage in 1..20) {
            val listsUrl = listNextUrl
                ?: "https://www.wattpad.com/api/v3/users/$encUser/lists?limit=100&offset=$listOffset&fields=$encodedListFields"
            if (!seenListUrls.add(listsUrl)) break

            val (code, _, body) = withWattpadDelay {
                executeGet(url = listsUrl, cookie = cookie, extraHeaders = wattpadJsonHeaders())
            }
            if (code !in 200..299 || !body.trimStart().startsWith("{")) {
                if (!fetchedFirstPage) {
                    throw IllegalStateException("Could not load Wattpad reading lists for @$cleanUser (HTTP $code)")
                }
                break
            }
            fetchedFirstPage = true
            val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: break
            val pageTotal = root["total"]?.jsonPrimitive?.intOrNull
            if (pageTotal != null && pageTotal > 0) listTotal = pageTotal
            val rawNext = root["nextUrl"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            val arr = (root["lists"] as? JsonArray).orEmpty()

            var addedLists = 0
            for (el in arr) {
                val obj = el as? JsonObject ?: continue
                val listId = obj["id"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: continue
                if (!seenListIds.add(listId)) continue
                val listName = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Reading List" }
                val numStories = obj["numStories"]?.jsonPrimitive?.intOrNull
                allLists.add(Triple(listId, listName, numStories))
                addedLists++
            }
            AppLogger.i("FanficSiteEngine", "WattpadReadingLists(@$cleanUser) lists page $listPage: batch=${arr.size}, totalLists=$listTotal, collected=${allLists.size}")
            if (arr.isEmpty() || addedLists == 0) break
            if (listTotal != null && allLists.size >= listTotal) break
            listOffset += arr.size
            listNextUrl = when {
                rawNext != null -> normalizeWattpadNextUrl(rawNext, encodedListFields)
                (listTotal != null && listOffset < listTotal) || arr.size >= 100 -> null
                else -> break
            }
            if (listNextUrl == null && listTotal == null && arr.size < 100) break
        }

        val collected = LinkedHashMap<String, FanficParsedWork>()
        allLists.forEachIndexed { idx, (listId, listName, numStories) ->
            if (numStories == 0) return@forEachIndexed
            onProgress?.invoke("Fetching Reading List ${idx + 1}/${allLists.size}: $listName...")
            val res = fetchWattpadPagedStories(
                baseUrlWithoutOffset = "https://www.wattpad.com/api/v3/lists/$listId/stories",
                cookie = cookie,
                label = "WattpadList[$listId]",
                onProgress = { fetched, total ->
                    val suffix = if (total != null && total > 0) "/$total" else ""
                    onProgress?.invoke("Reading List ${idx + 1}/${allLists.size} ($listName): $fetched$suffix stories...")
                }
            )
            res.works.forEach { w ->
                collected.putIfAbsent(w.workId ?: w.canonicalUrl, w)
            }
        }
        val result = collected.values.toList()
        AppLogger.i("FanficSiteEngine", "Wattpad reading lists complete for @$cleanUser: ${allLists.size} lists, ${result.size} unique stories")
        result
    }
}

internal suspend fun FanficSiteEngine.fetchWattpadPrivateLibraryImpl(
    username: String?,
    cookie: String,
    onProgress: (suspend (String) -> Unit)?): Result<List<FanficParsedWork>> = withContext(Dispatchers.IO) {
    runCatching {
        require(cookie.isNotBlank()) { "Sign in to Wattpad in WebView first" }
        val cleanUser = username?.trim()?.removePrefix("@").orEmpty()
        val candidateBaseUrls = buildList {
            if (cleanUser.isNotBlank()) {
                val enc = URLEncoder.encode(cleanUser, "UTF-8")
                add("https://www.wattpad.com/api/v3/users/$enc/library")
            }
            add("https://www.wattpad.com/api/v3/library")
        }

        var anySuccessResponse = false
        for (baseUrl in candidateBaseUrls) {
            val primaryRes = fetchWattpadPagedStories(
                baseUrlWithoutOffset = baseUrl,
                cookie = cookie,
                label = "WattpadLibrary",
                failOnAuthError = true,
                onProgress = { fetched, total ->
                    val totalSuffix = if (total != null && total > 0) "/$total" else ""
                    onProgress?.invoke("Fetching Wattpad Private Library ($fetched$totalSuffix stories)...")
                }
            )
            if (primaryRes.hadSuccessResponse) {
                anySuccessResponse = true
            }
            if (primaryRes.works.isNotEmpty() || (primaryRes.hadSuccessResponse && baseUrl == candidateBaseUrls.last())) {
                val merged = LinkedHashMap<String, FanficParsedWork>()
                primaryRes.works.forEach { w -> merged[w.workId ?: w.canonicalUrl] = w }

                val archiveUrl = "$baseUrl?filter=archive"
                val archiveRes = runCatching {
                    fetchWattpadPagedStories(
                        baseUrlWithoutOffset = archiveUrl,
                        cookie = cookie,
                        label = "WattpadLibraryArchive",
                        failOnAuthError = false,
                        onProgress = { fetched, total ->
                            val totalSuffix = if (total != null && total > 0) "/$total" else ""
                            onProgress?.invoke("Checking Wattpad Archive (${merged.size} + $fetched$totalSuffix stories)...")
                        }
                    )
                }.getOrNull()
                archiveRes?.works?.forEach { w ->
                    merged.putIfAbsent(w.workId ?: w.canonicalUrl, w)
                }

                val finalWorks = merged.values.toList()
                AppLogger.i(
                    "FanficSiteEngine",
                    "Wattpad private library complete: ${finalWorks.size} unique stories (active=${primaryRes.works.size}, archivePass=${archiveRes?.works?.size ?: 0})"
                )
                return@runCatching finalWorks
            }
        }
        if (anySuccessResponse) {
            emptyList()
        } else {
            throw IllegalStateException("Enter your Wattpad username and refresh your WebView session to import Private Library")
        }
    }
}
