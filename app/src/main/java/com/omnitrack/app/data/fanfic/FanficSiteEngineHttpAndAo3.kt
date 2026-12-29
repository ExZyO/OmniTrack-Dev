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

internal fun FanficSiteEngine.httpClientImpl(): OkHttpClient = NetworkClient.getClient()

internal suspend fun <T> FanficSiteEngine.withWattpadDelayImpl(block: suspend () -> T): T =
    wattpadMutex.withLock {
        val now = System.currentTimeMillis()
        val wait = (lastWattpadReqMs + 350L) - now
        if (wait > 0L) delay(wait)
        val result = block()
        lastWattpadReqMs = System.currentTimeMillis()
        result
    }

internal suspend fun <T> FanficSiteEngine.withAffDelayImpl(block: suspend () -> T): T =
    affMutex.withLock {
        val now = System.currentTimeMillis()
        val wait = (lastAffReqMs + 500L) - now
        if (wait > 0L) delay(wait)
        val result = block()
        lastAffReqMs = System.currentTimeMillis()
        result
    }

internal suspend fun <T> FanficSiteEngine.withPoliteDelayImpl(mutex: Mutex, isAo3: Boolean, block: suspend () -> T): T =
    mutex.withLock {
        val now = System.currentTimeMillis()
        val last = if (isAo3) lastAo3ReqMs else lastForumReqMs
        val minGap = if (isAo3) 900L else 650L
        val wait = (last + minGap) - now
        if (wait > 0L) delay(wait)
        val result = block()
        val done = System.currentTimeMillis()
        if (isAo3) lastAo3ReqMs = done else lastForumReqMs = done
        result
    }

internal fun FanficSiteEngine.isCloudflareChallengeImpl(code: Int, body: String): Boolean {
    if (code == 403 || code == 503 || code == 429) {
        val low = body.lowercase()
        if ("cf-browser-verification" in low ||
            "just a moment" in low ||
            "cf_chl_opt" in low ||
            "challenge-platform" in low ||
            "enable javascript and cookies to continue" in low
        ) return true
    }
    return false
}

internal fun FanficSiteEngine.executeGetImpl(
    url: String,
    cookie: String?,
    extraHeaders: Map<String, String>): Triple<Int, String, String> {
    val builder = Request.Builder()
        .url(url)
        .header("User-Agent", BROWSER_UA)
        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,application/json;q=0.8,*/*;q=0.7")
        .header("Accept-Language", "en-US,en;q=0.9")
    if (!cookie.isNullOrBlank()) {
        builder.header("Cookie", cookie)
    }
    extraHeaders.forEach { (k, v) -> builder.header(k, v) }
    httpClient().newCall(builder.build()).execute().use { resp ->
        val finalUrl = resp.request.url.toString()
        val body = resp.body?.string().orEmpty()
        return Triple(resp.code, finalUrl, body)
    }
}

internal suspend fun FanficSiteEngine.fetchFromUrlImpl(
    rawUrl: String,
    cookieProvider: suspend (FanficSite) -> String?): FanficFetchResult = withContext(Dispatchers.IO) {
    try {
        val (site, canonical, workId) = canonicalizeFanficUrl(rawUrl)
        val cookie = cookieProvider(site)
        when (site) {
            FanficSite.AO3 -> fetchAo3Work(canonical, workId, cookie)
            FanficSite.SB, FanficSite.SV, FanficSite.QQ -> fetchXenForoThread(canonical, site, workId, cookie)
            FanficSite.FFN -> fetchViaFicHub(canonical, workId)
            FanficSite.WATTPAD -> fetchWattpadStory(canonical, workId, cookie)
            FanficSite.ASIANFANFICS -> fetchAsianfanficsStory(canonical, workId, cookie)
            FanficSite.OTHER -> FanficFetchResult.RequiresWebView(
                site = FanficSite.OTHER,
                url = canonical,
                reason = "Open page in WebView to capture metadata"
            )
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("FanficSiteEngine", "fetchFromUrl error: ${e.message}")
        FanficFetchResult.Error(e.message ?: "Failed to fetch fanfiction metadata")
    }
}

internal suspend fun FanficSiteEngine.fetchAo3WorkImpl(
    canonicalUrl: String,
    workId: String?,
    cookie: String?): FanficFetchResult = withContext(Dispatchers.IO) {
    val numericId = workId?.removePrefix("ao3:") ?: Regex("""/works/(\d+)""").find(canonicalUrl)?.groupValues?.getOrNull(1)
        ?: return@withContext FanficFetchResult.Error("Invalid AO3 work URL")
    val workUrl = "https://archiveofourown.org/works/$numericId?view_adult=true"
    val (code, finalUrl, html) = withPoliteDelay(ao3Mutex, isAo3 = true) {
        executeGet(workUrl, cookie = cookie)
    }
    if (isCloudflareChallenge(code, html)) {
        return@withContext FanficFetchResult.RequiresWebView(
            site = FanficSite.AO3,
            url = workUrl,
            reason = "AO3 requested browser verification — complete check in WebView then tap Import Page"
        )
    }
    if (finalUrl.contains("/users/login") || html.contains("This work is only available to registered users")) {
        return@withContext FanficFetchResult.RequiresWebView(
            site = FanficSite.AO3,
            url = workUrl,
            reason = "Archive-locked work — sign in to AO3 in WebView or tap Save Session"
        )
    }
    if (code !in 200..299 || html.isBlank()) {
        return@withContext FanficFetchResult.Error("AO3 returned HTTP $code")
    }
    val doc = Jsoup.parse(html, "https://archiveofourown.org")
    val baseWork = parseAo3WorkDocument(doc, "https://archiveofourown.org/works/$numericId", numericId)
        ?: return@withContext FanficFetchResult.RequiresWebView(
            site = FanficSite.AO3,
            url = workUrl,
            reason = "Could not parse AO3 work — open in WebView to import"
        )

    val expectedChapCount = baseWork.totalChapters ?: baseWork.chapters.size
    val chapters = if (expectedChapCount > 1 || baseWork.workStatus == FanficWorkStatus.ONGOING) {
        runCatching {
            val navUrl = "https://archiveofourown.org/works/$numericId/navigate?view_adult=true"
            val (navCode, _, navHtml) = withPoliteDelay(ao3Mutex, isAo3 = true) {
                executeGet(navUrl, cookie = cookie)
            }
            if (navCode in 200..299 && navHtml.isNotBlank()) {
                parseAo3NavigateDocument(Jsoup.parse(navHtml, "https://archiveofourown.org"))
            } else emptyList()
        }.getOrDefault(emptyList())
    } else emptyList()

    val resolvedChapters = chapters.ifEmpty {
        baseWork.chapters.ifEmpty {
            listOf(
                FanficParsedChapter(
                    chapterNumber = 1,
                    title = baseWork.title,
                    category = FanficThreadmarkCategory.MAIN,
                    sourceSite = FanficSite.AO3,
                    chapterUrl = "https://archiveofourown.org/works/$numericId/chapters/1",
                    wordCount = baseWork.wordCount,
                    publishedDate = baseWork.publishedDate
                )
            )
        }
    }

    FanficFetchResult.Success(
        baseWork.copy(
            chapters = resolvedChapters,
            totalChapters = baseWork.totalChapters ?: resolvedChapters.size
        )
    )
}

internal fun FanficSiteEngine.parseAo3NavigateDocumentImpl(doc: Document): List<FanficParsedChapter> {
    val items = doc.select("ol.chapter.index li")
    return items.mapIndexedNotNull { idx, li ->
        val link = li.selectFirst("a") ?: return@mapIndexedNotNull null
        val rawTitle = link.text().trim()
        val href = link.absUrl("href").ifBlank { link.attr("href") }
        val dateText = li.selectFirst("span.datetime")?.text()?.trim()?.trim('(', ')')
        val cleanTitle = rawTitle.replace(Regex("""^\d+\.\s*"""), "").ifBlank { "Chapter ${idx + 1}" }
        FanficParsedChapter(
            chapterNumber = idx + 1,
            title = cleanTitle,
            category = FanficThreadmarkCategory.MAIN,
            sourceSite = FanficSite.AO3,
            chapterUrl = href.takeIf { it.isNotBlank() },
            publishedDate = dateText
        )
    }
}

internal fun FanficSiteEngine.parseAo3WorkDocumentImpl(doc: Document, canonicalUrl: String, numericId: String): FanficParsedWork? {
    val titleEl = doc.selectFirst("h2.title.heading") ?: doc.selectFirst("#workskin h2.title")
        ?: doc.selectFirst(".title.heading") ?: return null
    val title = titleEl.text().trim().ifBlank { "AO3 Work $numericId" }
    val authorLinks = doc.select("h3.byline.heading a[rel=author]")
    val author = authorLinks.joinToString(", ") { it.text().trim() }.ifBlank { "Anonymous" }
    val authorUrl = authorLinks.firstOrNull()?.absUrl("href")?.takeIf { it.isNotBlank() }
    val summary = doc.selectFirst("div.summary blockquote.userstuff")?.text()?.trim()

    val fandoms = doc.select("dd.fandom.tags a.tag").map { it.text().trim() }.filter { it.isNotBlank() }
    val ratingText = doc.selectFirst("dd.rating.tags a.tag")?.text()?.trim()
    val warnings = doc.select("dd.warning.tags a.tag").map { it.text().trim() }.filter { it.isNotBlank() }
    val relationships = doc.select("dd.relationship.tags a.tag").map { it.text().trim() }.filter { it.isNotBlank() }
    val characters = doc.select("dd.character.tags a.tag").map { it.text().trim() }.filter { it.isNotBlank() }
    val freeformTags = doc.select("dd.freeform.tags a.tag").map { it.text().trim() }.filter { it.isNotBlank() }
    val language = doc.selectFirst("dd.language")?.text()?.trim()?.takeIf { it.isNotBlank() }

    val words = doc.selectFirst("dd.words")?.text()?.replace(",", "")?.trim()?.toIntOrNull()
    val chaptersRaw = doc.selectFirst("dd.chapters")?.text()?.trim().orEmpty()
    val chapParts = chaptersRaw.split("/")
    val currentChap = chapParts.getOrNull(0)?.replace(",", "")?.trim()?.toIntOrNull()
    val totalExpectedRaw = chapParts.getOrNull(1)?.replace(",", "")?.trim()
    val isComplete = totalExpectedRaw != null && totalExpectedRaw != "?" &&
        currentChap != null && totalExpectedRaw.toIntOrNull() == currentChap
    val workStatus = if (isComplete) FanficWorkStatus.COMPLETE else FanficWorkStatus.ONGOING

    val kudos = doc.selectFirst("dd.kudos")?.text()?.replace(",", "")?.trim()?.toIntOrNull()
    val bookmarks = doc.selectFirst("dd.bookmarks")?.text()?.replace(",", "")?.trim()?.toIntOrNull()
    val hits = doc.selectFirst("dd.hits")?.text()?.replace(",", "")?.trim()?.toIntOrNull()
    val comments = doc.selectFirst("dd.comments")?.text()?.replace(",", "")?.trim()?.toIntOrNull()
    val publishedDate = doc.selectFirst("dd.published")?.text()?.trim()
    val updatedDate = doc.selectFirst("dd.status")?.text()?.trim() ?: publishedDate
    val coverUrl = doc.selectFirst("#chapters img[src], div.work img[src]")?.absUrl("src")?.takeIf {
        it.startsWith("http") && !it.contains("ao3.org/images/")
    }

    return FanficParsedWork(
        site = FanficSite.AO3,
        canonicalUrl = canonicalUrl,
        workId = "ao3:$numericId",
        title = title,
        author = author,
        authorUrl = authorUrl,
        summary = summary,
        coverUrl = coverUrl,
        rating = FanficRating.fromRaw(ratingText),
        workStatus = workStatus,
        wordCount = words,
        totalChapters = currentChap,
        fandoms = fandoms,
        relationships = relationships,
        characters = characters,
        freeformTags = freeformTags,
        warnings = warnings,
        language = language,
        kudosCount = kudos,
        bookmarksCount = bookmarks,
        hitsCount = hits,
        commentsCount = comments,
        publishedDate = publishedDate,
        updatedDate = updatedDate,
        isCrossover = fandoms.size > 1,
        isArchiveLocked = doc.selectFirst("img[title*='Restricted']") != null
    )
}

internal suspend fun FanficSiteEngine.searchAo3Impl(
    query: String,
    page: Int,
    ratingFilter: String?,
    completeOnly: Boolean,
    minWords: Int?,
    crossoverOnly: Boolean,
    sortBy: String,
    cookie: String?): List<SearchResultItem> = withContext(Dispatchers.IO) {
    try {
        val encQ = URLEncoder.encode(query.trim(), "UTF-8")
        val ratingId = when (ratingFilter?.uppercase()) {
            "G" -> "10"
            "T" -> "11"
            "M" -> "12"
            "E" -> "13"
            else -> ""
        }
        val completeParam = if (completeOnly) "T" else ""
        val crossParam = if (crossoverOnly) "T" else ""
        val wordsParam = if (minWords != null && minWords > 0) URLEncoder.encode(">$minWords", "UTF-8") else ""
        val url = buildString {
            append("https://archiveofourown.org/works/search?commit=Search&page=$page")
            append("&work_search[query]=$encQ")
            if (ratingId.isNotBlank()) append("&work_search[rating_ids]=$ratingId")
            if (completeParam.isNotBlank()) append("&work_search[complete]=$completeParam")
            if (crossParam.isNotBlank()) append("&work_search[crossover]=$crossParam")
            if (wordsParam.isNotBlank()) append("&work_search[word_count]=$wordsParam")
            append("&work_search[sort_column]=${URLEncoder.encode(sortBy, "UTF-8")}")
            append("&work_search[sort_direction]=desc")
        }
        val (code, _, html) = withPoliteDelay(ao3Mutex, isAo3 = true) {
            executeGet(url, cookie = cookie)
        }
        if (code !in 200..299 || html.isBlank() || isCloudflareChallenge(code, html)) {
            return@withContext emptyList()
        }
        parseAo3BlurbList(Jsoup.parse(html, "https://archiveofourown.org"))
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("FanficSiteEngine", "searchAo3 error: ${e.message}")
        emptyList()
    }
}

internal suspend fun FanficSiteEngine.fetchAo3DiscoverShelfImpl(
    shelfKey: String,
    page: Int,
    cookie: String?): List<SearchResultItem> = when (shelfKey) {
    "ao3_updated" -> searchAo3(query = "", page = page, minWords = 15000, sortBy = "revised_at", cookie = cookie)
    "ao3_complete" -> searchAo3(query = "", page = page, completeOnly = true, minWords = 20000, sortBy = "kudos_count", cookie = cookie)
    "ao3_crossovers" -> searchAo3(query = "", page = page, crossoverOnly = true, minWords = 15000, sortBy = "kudos_count", cookie = cookie)
    else -> searchAo3(query = "", page = page, minWords = 20000, sortBy = "kudos_count", cookie = cookie)
}

internal suspend fun FanficSiteEngine.fetchAo3AccountWorksImpl(
    username: String,
    mode: String, // "bookmarks" or "subscriptions"
    cookie: String,
    maxPages: Int): Result<List<FanficParsedWork>> = withContext(Dispatchers.IO) {
    runCatching {
        val cleanUser = username.trim()
        require(cleanUser.isNotBlank()) { "Enter your AO3 username" }
        val collected = mutableListOf<FanficParsedWork>()
        val encUser = URLEncoder.encode(cleanUser, "UTF-8")
        val endpoint = if (mode == "subscriptions") "subscriptions" else "bookmarks"
        for (p in 1..maxPages) {
            val url = "https://archiveofourown.org/users/$encUser/$endpoint?page=$p"
            val (code, finalUrl, html) = withPoliteDelay(ao3Mutex, isAo3 = true) {
                executeGet(url, cookie = cookie)
            }
            if (finalUrl.contains("/users/login")) {
                throw IllegalStateException("AO3 session expired — sign in to AO3 again")
            }
            if (code !in 200..299 || html.isBlank()) break
            val doc = Jsoup.parse(html, "https://archiveofourown.org")
            val batch = if (endpoint == "subscriptions") {
                parseAo3SubscriptionsList(doc)
            } else {
                parseAo3BlurbWorks(doc)
            }
            if (batch.isEmpty()) break
            collected.addAll(batch)
            val nextBtn = doc.selectFirst("ol.pagination li.next a")
            if (nextBtn == null) break
        }
        collected.distinctBy { it.workId ?: it.canonicalUrl }
    }
}

internal fun FanficSiteEngine.parseAo3BlurbListImpl(doc: Document): List<SearchResultItem> =
    parseAo3BlurbWorks(doc).map { it.toSearchResultItem() }

internal fun FanficSiteEngine.parseAo3BlurbWorksImpl(doc: Document): List<FanficParsedWork> {
    val blurbs = doc.select("ol.index.group > li.blurb.group, li.work.blurb.group, li.bookmark.blurb.group")
    return blurbs.mapNotNull { li -> parseSingleAo3Blurb(li) }
}

internal fun FanficSiteEngine.parseSingleAo3BlurbImpl(li: Element): FanficParsedWork? {
    val workLink = li.selectFirst("h4.heading a[href*='/works/']") ?: return null
    val href = workLink.absUrl("href").ifBlank { "https://archiveofourown.org${workLink.attr("href")}" }
    val (_, canonical, workId) = canonicalizeFanficUrl(href)
    val title = workLink.text().trim()
    if (title.isBlank()) return null

    val authors = li.select("h4.heading a[rel=author]").joinToString(", ") { it.text().trim() }.ifBlank { "Anonymous" }
    val authorUrl = li.selectFirst("h4.heading a[rel=author]")?.absUrl("href")
    val fandoms = li.select("h5.fandoms.heading a.tag").map { it.text().trim() }.filter { it.isNotBlank() }
    val ratingTitle = li.selectFirst("ul.required-tags span.rating")?.attr("title")
        ?: li.selectFirst("ul.required-tags span.rating span.text")?.text()
    val isCompleteText = li.selectFirst("ul.required-tags span.iswip")?.attr("title").orEmpty()
    val summary = li.selectFirst("blockquote.summary")?.text()?.trim()

    val warnings = li.select("ul.tags li.warnings a.tag").map { it.text().trim() }
    val relationships = li.select("ul.tags li.relationships a.tag").map { it.text().trim() }
    val characters = li.select("ul.tags li.characters a.tag").map { it.text().trim() }
    val freeform = li.select("ul.tags li.freeforms a.tag").map { it.text().trim() }

    val words = li.selectFirst("dd.words")?.text()?.replace(",", "")?.trim()?.toIntOrNull()
    val chRaw = li.selectFirst("dd.chapters")?.text()?.trim().orEmpty()
    val chapParts = chRaw.split("/")
    val curCh = chapParts.getOrNull(0)?.replace(",", "")?.trim()?.toIntOrNull()
    val expCh = chapParts.getOrNull(1)?.replace(",", "")?.trim()
    val status = when {
        isCompleteText.contains("Complete", ignoreCase = true) -> FanficWorkStatus.COMPLETE
        expCh != null && expCh != "?" && curCh != null && expCh.toIntOrNull() == curCh -> FanficWorkStatus.COMPLETE
        else -> FanficWorkStatus.ONGOING
    }
    val kudos = li.selectFirst("dd.kudos")?.text()?.replace(",", "")?.trim()?.toIntOrNull()
    val bookmarks = li.selectFirst("dd.bookmarks")?.text()?.replace(",", "")?.trim()?.toIntOrNull()
    val hits = li.selectFirst("dd.hits")?.text()?.replace(",", "")?.trim()?.toIntOrNull()
    val updatedDate = li.selectFirst("p.datetime")?.text()?.trim()
    val lang = li.selectFirst("dd.language")?.text()?.trim()

    return FanficParsedWork(
        site = FanficSite.AO3,
        canonicalUrl = canonical,
        workId = workId,
        title = title,
        author = authors,
        authorUrl = authorUrl,
        summary = summary,
        rating = FanficRating.fromRaw(ratingTitle),
        workStatus = status,
        wordCount = words,
        totalChapters = curCh,
        fandoms = fandoms,
        relationships = relationships,
        characters = characters,
        freeformTags = freeform,
        warnings = warnings,
        language = lang,
        kudosCount = kudos,
        bookmarksCount = bookmarks,
        hitsCount = hits,
        updatedDate = updatedDate,
        isCrossover = fandoms.size > 1
    )
}

internal fun FanficSiteEngine.parseAo3SubscriptionsListImpl(doc: Document): List<FanficParsedWork> {
    return doc.select("ul.subscription.index.group li, dl.subscription.index dt").mapNotNull { el ->
        val link = el.selectFirst("a[href*='/works/']") ?: return@mapNotNull null
        val href = link.absUrl("href").ifBlank { "https://archiveofourown.org${link.attr("href")}" }
        val (_, canonical, workId) = canonicalizeFanficUrl(href)
        val author = el.selectFirst("a[rel=author]")?.text()?.trim().orEmpty().ifBlank { "AO3 Author" }
        FanficParsedWork(
            site = FanficSite.AO3,
            canonicalUrl = canonical,
            workId = workId,
            title = link.text().trim(),
            author = author
        )
    }
}

internal suspend fun FanficSiteEngine.fetchXenForoThreadImpl(
    canonicalUrl: String,
    site: FanficSite,
    workId: String?,
    cookie: String?): FanficFetchResult = withContext(Dispatchers.IO) {
    val threadBase = canonicalUrl.trimEnd('/')
    val (code, finalUrl, html) = withPoliteDelay(forumMutex, isAo3 = false) {
        executeGet(threadBase, cookie = cookie)
    }
    if (isCloudflareChallenge(code, html)) {
        return@withContext FanficFetchResult.RequiresWebView(
            site = site,
            url = threadBase,
            reason = "${site.displayName} requires browser verification — complete in WebView and tap Import Page"
        )
    }
    val doc = Jsoup.parse(html, site.baseUrl)
    if (finalUrl.contains("/login") || isXenForoLoginWall(doc, html)) {
        return@withContext FanficFetchResult.RequiresWebView(
            site = site,
            url = threadBase,
            reason = "${site.displayName} requires login to view this thread"
        )
    }
    if (code !in 200..299 || html.isBlank()) {
        return@withContext FanficFetchResult.Error("${site.displayName} returned HTTP $code")
    }

    val parsedBase = parseXenForoThreadDocument(doc, site, threadBase, workId)
        ?: return@withContext FanficFetchResult.RequiresWebView(
            site = site,
            url = threadBase,
            reason = "Unable to read thread header — open in WebView to import"
        )

    // Fetch dedicated /threadmarks listing for complete chapter + category list
    val tmUrl = "$threadBase/threadmarks"
    val tmResult = runCatching {
        withPoliteDelay(forumMutex, isAo3 = false) {
            executeGet(tmUrl, cookie = cookie)
        }
    }.getOrNull()

    val allChapters = mutableListOf<FanficParsedChapter>()
    var totalWords = parsedBase.wordCount
    if (tmResult != null && tmResult.first in 200..299 && tmResult.third.isNotBlank()) {
        val tmDoc = Jsoup.parse(tmResult.third, site.baseUrl)
        val parsedMainTm = parseXenForoThreadmarksPage(tmDoc, site, FanficThreadmarkCategory.MAIN)
        allChapters.addAll(parsedMainTm.first)
        if (parsedMainTm.second != null && (totalWords == null || parsedMainTm.second!! > totalWords)) {
            totalWords = parsedMainTm.second
        }

        // Secondary threadmark categories (Sidestories / Omakes / Informational / Media)
        val categoryLinks = tmDoc.select("a.tabs-tab[href*='threadmarks'], .block-tabHeader a[href*='threadmarks'], .threadmarkCategory a[href*='category_id']")
            .mapNotNull { el ->
                val cat = FanficThreadmarkCategory.fromRaw(el.text())
                val abs = el.absUrl("href").trim()
                if (cat == FanficThreadmarkCategory.MAIN || abs.isBlank()) null else cat to abs
            }
            .distinctBy { it.first }
            .take(4)

        for ((cat, catUrl) in categoryLinks) {
            runCatching {
                val (cCode, _, cHtml) = withPoliteDelay(forumMutex, isAo3 = false) {
                    executeGet(catUrl, cookie = cookie)
                }
                if (cCode in 200..299 && cHtml.isNotBlank()) {
                    val subList = parseXenForoThreadmarksPage(Jsoup.parse(cHtml, site.baseUrl), site, cat).first
                    allChapters.addAll(subList)
                }
            }
        }
    }

    val finalChapters = if (allChapters.isNotEmpty()) allChapters else parsedBase.chapters
    val mainCount = finalChapters.count { it.category == FanficThreadmarkCategory.MAIN }
        .takeIf { it > 0 } ?: parsedBase.totalChapters

    FanficFetchResult.Success(
        parsedBase.copy(
            wordCount = totalWords,
            totalChapters = mainCount,
            chapters = finalChapters
        )
    )
}

internal fun FanficSiteEngine.isXenForoLoginWallImpl(doc: Document, html: String): Boolean {
    if (doc.selectFirst("form[action*='login/login']") != null && doc.selectFirst("h1.p-title-value") == null) {
        return true
    }
    val errMsg = doc.selectFirst(".blockMessage--error, .block-rowMessage--error")?.text().orEmpty().lowercase()
    return "must be logged-in" in errMsg || "you do not have permission" in errMsg ||
        html.contains("Please log in to view this page", ignoreCase = true)
}

internal fun FanficSiteEngine.parseXenForoThreadDocumentImpl(
    doc: Document,
    site: FanficSite,
    canonicalUrl: String,
    workId: String?): FanficParsedWork? {
    val h1 = doc.selectFirst("h1.p-title-value") ?: return null
    val prefixes = h1.select(".label, .labelLink").map { it.text().trim() }.filter { it.isNotBlank() }
    val cleanTitle = h1.clone().apply { select(".label, .labelLink, .threadmark-header").remove() }.text().trim()
    if (cleanTitle.isBlank()) return null

    val authorEl = doc.selectFirst("div.p-description a.username, article.message--post:first-of-type a.username")
    val author = authorEl?.text()?.trim().orEmpty().ifBlank { "Forum Author" }
    val authorUrl = authorEl?.absUrl("href")?.takeIf { it.isNotBlank() }
    val tags = doc.select("a.tagItem").map { it.text().trim() }.filter { it.isNotBlank() }
    val opBody = doc.selectFirst("article.message--post:first-of-type div.bbWrapper")?.text()?.trim()
        ?.take(800)
    val wordText = doc.selectFirst("span.threadmarks-wordCount, dl.pairs--threadmarkWordCount dd, a.threadmarks-trigger")
        ?.text().orEmpty()
    val parsedWords = parseXenForoWordCount(wordText)
    val isComplete = prefixes.any { it.contains("Complete", ignoreCase = true) } ||
        tags.any { it.equals("Complete", ignoreCase = true) }
    val isHiatus = prefixes.any { it.contains("Hiatus", ignoreCase = true) || it.contains("Dormant", ignoreCase = true) }
    val workStatus = when {
        isComplete -> FanficWorkStatus.COMPLETE
        isHiatus -> FanficWorkStatus.HIATUS
        else -> FanficWorkStatus.ONGOING
    }
    val rating = if (site == FanficSite.QQ && (canonicalUrl.contains("nsfw", true) || tags.any { it.contains("nsfw", true) || it.contains("lemon", true) })) {
        FanficRating.MATURE
    } else FanficRating.TEEN

    val fandoms = (prefixes + tags).filterNot {
        it.equals("Complete", true) || it.equals("Ongoing", true) || it.equals("Snippet", true)
    }.take(5)
    val isCross = prefixes.any { it.contains("Cross", ignoreCase = true) || it.contains("Xover", ignoreCase = true) } ||
        tags.any { it.contains("Crossover", ignoreCase = true) }

    val updatedDate = doc.selectFirst("div.p-description time, article.message--post:last-of-type time")
        ?.let { it.attr("title").ifBlank { it.text() } }?.trim()

    return FanficParsedWork(
        site = site,
        canonicalUrl = canonicalUrl,
        workId = workId,
        title = cleanTitle,
        author = author,
        authorUrl = authorUrl,
        summary = opBody,
        rating = rating,
        workStatus = workStatus,
        wordCount = parsedWords,
        fandoms = fandoms,
        freeformTags = tags,
        updatedDate = updatedDate,
        isCrossover = isCross
    )
}

internal fun FanficSiteEngine.parseXenForoThreadmarksPageImpl(
    doc: Document,
    site: FanficSite,
    category: FanficThreadmarkCategory): Pair<List<FanficParsedChapter>, Int?> {
    val totalWords = parseXenForoWordCount(
        doc.selectFirst("dl.pairs:contains(Words) dd, .threadmarkListingHeader-stats, .p-description")?.text().orEmpty()
    )
    val items = doc.select("div.structItem--threadmark, li.threadmarkItem, div.threadmarkListing-item")
    val parsed = items.mapIndexedNotNull { idx, row ->
        val link = row.selectFirst("a.threadmarkListingItem-link, div.structItem-title a, a[href*='/posts/'], a[href*='post-']")
            ?: return@mapIndexedNotNull null
        val chTitle = link.text().trim().ifBlank { "Threadmark ${idx + 1}" }
        val chUrl = link.absUrl("href").ifBlank {
            val raw = link.attr("href")
            if (raw.startsWith("/")) "${site.baseUrl}$raw" else raw
        }
        val wCount = parseXenForoWordCount(row.selectFirst(".threadmarkListingItem-wordCount, .structItem-minor, .structItem-cell--meta")?.text().orEmpty())
        val dateText = row.selectFirst("time")?.let { it.attr("title").ifBlank { it.text() } }?.trim()
        FanficParsedChapter(
            chapterNumber = idx + 1,
            title = chTitle,
            category = category,
            sourceSite = site,
            chapterUrl = chUrl.takeIf { it.isNotBlank() },
            wordCount = wCount,
            publishedDate = dateText
        )
    }
    return parsed to totalWords
}

internal fun FanficSiteEngine.parseXenForoWordCountImpl(raw: String): Int? {
    if (raw.isBlank()) return null
    val mMatch = Regex("""(\d+(?:\.\d+)?)\s*m\b""", RegexOption.IGNORE_CASE).find(raw)
    if (mMatch != null) return ((mMatch.groupValues[1].toDoubleOrNull() ?: 0.0) * 1_000_000).toInt().takeIf { it > 0 }
    val kMatch = Regex("""(\d+(?:\.\d+)?)\s*k\b""", RegexOption.IGNORE_CASE).find(raw)
    if (kMatch != null) return ((kMatch.groupValues[1].toDoubleOrNull() ?: 0.0) * 1_000).toInt().takeIf { it > 0 }
    val intMatch = Regex("""([\d,]+)\s*(?:words?|w\b)""", RegexOption.IGNORE_CASE).find(raw)
    return intMatch?.groupValues?.getOrNull(1)?.replace(",", "")?.toIntOrNull()
}

internal suspend fun FanficSiteEngine.fetchXenForoWatchedThreadsImpl(
    site: FanficSite,
    cookie: String): Result<List<Pair<String, String>>> = withContext(Dispatchers.IO) {
    runCatching {
        val watchedUrl = "${site.baseUrl}/watched/threads"
        val (code, finalUrl, html) = withPoliteDelay(forumMutex, isAo3 = false) {
            executeGet(watchedUrl, cookie = cookie)
        }
        if (finalUrl.contains("/login")) {
            throw IllegalStateException("${site.displayName} session expired — sign in again")
        }
        if (isCloudflareChallenge(code, html)) {
            throw IllegalStateException("${site.displayName} requested browser verification")
        }
        if (code !in 200..299 || html.isBlank()) {
            throw IllegalStateException("${site.displayName} returned HTTP $code")
        }
        val doc = Jsoup.parse(html, site.baseUrl)
        doc.select("div.structItem--thread div.structItem-title a[href*='/threads/']")
            .mapNotNull { a ->
                val title = a.text().trim()
                val href = a.absUrl("href").ifBlank { "${site.baseUrl}${a.attr("href")}" }
                if (title.isBlank() || href.isBlank()) null else canonicalizeFanficUrl(href).second to title
            }
            .distinctBy { it.first }
    }
}
