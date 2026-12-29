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

internal fun FanficSiteEngine.parseWattpadHtmlDocumentImpl(doc: Document, canonicalUrl: String, workId: String?): FanficFetchResult {
    val storyId = workId?.takeIf { it.startsWith("wp:") }?.removePrefix("wp:")
        ?: Regex("""/story/(\d+)""").find(canonicalUrl)?.groupValues?.getOrNull(1)
        ?: doc.selectFirst("link[rel=canonical]")?.attr("href")?.let { Regex("""/story/(\d+)""").find(it)?.groupValues?.getOrNull(1) }

    val title = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
        ?.removeSuffix(" - Wattpad")?.trim()
        ?.takeIf { it.isNotBlank() }
        ?: doc.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotBlank() }
        ?: return FanficFetchResult.Error("Navigate to a Wattpad story page before importing")
    val description = doc.selectFirst("meta[property=og:description], meta[name=description]")?.attr("content")?.trim()
    val cover = doc.selectFirst("meta[property=og:image]")?.attr("content")?.trim()?.takeIf { it.startsWith("http") }
    val authorEl = doc.selectFirst("a[href*='/user/']")
    val author = authorEl?.text()?.trim()?.takeIf { it.isNotBlank() } ?: "Wattpad Author"
    val authorUrl = authorEl?.absUrl("href")?.takeIf { it.startsWith("http") }
    val tags = doc.select("a[href*='/stories/']").map { it.text().trim() }.filter { it.isNotBlank() }.distinct().take(15)

    val tocLinks = doc.select("ul.table-of-contents a[href], .story-parts a[href], a[href*='wattpad.com/']").filter { a ->
        val href = a.absUrl("href")
        Regex("""wattpad\.com/\d+-""").containsMatchIn(href)
    }
    val chapters = tocLinks.mapIndexed { idx, a ->
        val chTitle = a.text().trim().ifBlank { "Part ${idx + 1}" }
        FanficParsedChapter(
            chapterNumber = idx + 1,
            title = chTitle,
            category = FanficThreadmarkCategory.MAIN,
            sourceSite = FanficSite.WATTPAD,
            chapterUrl = a.absUrl("href").substringBefore("?")
        )
    }.distinctBy { it.chapterUrl }

    val finalCanonical = storyId?.let { "https://www.wattpad.com/story/$it" } ?: canonicalUrl
    val finalWorkId = storyId?.let { "wp:$it" } ?: workId
    val isFanfic = isLikelyWattpadFanfic(tags, description, title)

    return FanficFetchResult.Success(
        FanficParsedWork(
            site = FanficSite.WATTPAD,
            canonicalUrl = finalCanonical,
            workId = finalWorkId,
            title = title,
            author = author,
            authorUrl = authorUrl,
            summary = description,
            coverUrl = cover,
            rating = if (doc.text().contains("Mature", ignoreCase = true) && doc.selectFirst(".mature-badge, [data-testid*='mature']") != null) {
                FanficRating.MATURE
            } else FanficRating.TEEN,
            workStatus = if (doc.selectFirst(".completed-badge, [data-testid*='completed']") != null) {
                FanficWorkStatus.COMPLETE
            } else FanficWorkStatus.ONGOING,
            totalChapters = chapters.size.takeIf { it > 0 },
            fandoms = if (isFanfic) tags.take(3) else emptyList(),
            freeformTags = tags,
            chapters = chapters
        )
    )
}

internal fun FanficSiteEngine.isAsianfanficsGatedPageImpl(code: Int, finalUrl: String, html: String): String? {
    if (isCloudflareChallenge(code, html)) {
        return "Asianfanfics requested browser verification — complete check then tap Import Page"
    }
    val lower = html.lowercase()
    return when {
        code == 401 || code == 403 || finalUrl.contains("/account/login", ignoreCase = true) ->
            "Sign in to Asianfanfics to view this story, then tap Import Page"
        "must be logged in" in lower || "please log in" in lower || "login to view" in lower ->
            "Login-protected Asianfanfics story — sign in then tap Import Page"
        "subscribers only" in lower || "friends only" in lower || "private story" in lower ->
            "Subscriber-only Asianfanfics story — sign in then tap Import Page"
        "verify your age" in lower || "18 years or older" in lower || "mature content warning" in lower || "age verification" in lower ->
            "Age-gated Asianfanfics story — confirm age in browser then tap Import Page"
        else -> null
    }
}

internal suspend fun FanficSiteEngine.fetchAsianfanficsStoryImpl(
    canonicalUrl: String,
    workId: String?,
    cookie: String?): FanficFetchResult = withContext(Dispatchers.IO) {
    try {
        val storyId = workId?.removePrefix("aff:")
            ?: AFF_STORY_ID_REGEX.find(canonicalUrl)?.groupValues?.getOrNull(1)
            ?: return@withContext FanficFetchResult.RequiresWebView(
                site = FanficSite.ASIANFANFICS,
                url = canonicalUrl,
                reason = "Open this Asianfanfics story in the browser and tap Import Page"
            )
        val targetUrl = "https://www.asianfanfics.com/story/view/$storyId"
        val (code, finalUrl, html) = withAffDelay {
            executeGet(url = targetUrl, cookie = cookie)
        }
        isAsianfanficsGatedPage(code, finalUrl, html)?.let { gateReason ->
            return@withContext FanficFetchResult.RequiresWebView(
                site = FanficSite.ASIANFANFICS,
                url = targetUrl,
                reason = gateReason
            )
        }
        if (code !in 200..299 || html.isBlank()) {
            return@withContext FanficFetchResult.RequiresWebView(
                site = FanficSite.ASIANFANFICS,
                url = targetUrl,
                reason = "Asianfanfics returned HTTP $code — open in browser to import"
            )
        }
        val doc = Jsoup.parse(html, "https://www.asianfanfics.com")
        parseAsianfanficsDocument(doc, targetUrl, storyId)?.let {
            FanficFetchResult.Success(it)
        } ?: FanficFetchResult.RequiresWebView(
            site = FanficSite.ASIANFANFICS,
            url = targetUrl,
            reason = "This Asianfanfics story requires browser confirmation — open and tap Import Page"
        )
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("FanficSiteEngine", "fetchAsianfanficsStory error: ${e.message}")
        FanficFetchResult.RequiresWebView(
            site = FanficSite.ASIANFANFICS,
            url = canonicalUrl,
            reason = "Open Asianfanfics in browser and tap Import Page"
        )
    }
}

internal fun FanficSiteEngine.parseAsianfanficsHtmlDocumentImpl(
    doc: Document,
    canonicalUrl: String,
    workId: String?): FanficFetchResult {
    val storyId = workId?.removePrefix("aff:")
        ?: AFF_STORY_ID_REGEX.find(canonicalUrl)?.groupValues?.getOrNull(1)
        ?: doc.selectFirst("link[rel=canonical]")?.attr("href")?.let { AFF_STORY_ID_REGEX.find(it)?.groupValues?.getOrNull(1) }
        ?: return FanficFetchResult.Error("Navigate to an Asianfanfics story page before importing")
    val resolvedCanonical = "https://www.asianfanfics.com/story/view/$storyId"
    val parsed = parseAsianfanficsDocument(doc, resolvedCanonical, storyId)
        ?: return FanficFetchResult.Error("Could not read story details — navigate to the story page first")
    return FanficFetchResult.Success(parsed)
}

internal fun FanficSiteEngine.parseAsianfanficsDocumentImpl(
    doc: Document,
    canonicalUrl: String,
    storyId: String): FanficParsedWork? {
    val rawTitle = doc.selectFirst("h1#story-title, h1.title, .story-header h1, h1")?.text()?.trim()
        ?.takeIf { it.isNotBlank() && !it.equals("Asianfanfics", ignoreCase = true) }
        ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
            ?.removeSuffix(" - Asianfanfics")
            ?.removeSuffix(" | Asianfanfics")
            ?.trim()
            ?.takeIf { it.isNotBlank() && !it.equals("Asianfanfics", ignoreCase = true) }
        ?: return null

    val authorEl = doc.selectFirst(".story-header a[href*='/profile/view/'], .author a[href*='/profile/view/'], a[href*='/profile/view/']")
    val author = authorEl?.text()?.trim()?.takeIf { it.isNotBlank() } ?: "Asianfanfics Author"
    val authorUrl = authorEl?.absUrl("href")?.takeIf { it.startsWith("http") }

    val rawCover = doc.selectFirst("img#story-cover, .story-cover img, meta[property=og:image]")?.let { el ->
        if (el.tagName().equals("meta", true)) el.attr("content") else el.absUrl("src").ifBlank { el.attr("src") }
    }?.trim()
    val coverUrl = rawCover?.takeIf {
        it.startsWith("http") &&
            !it.contains("logo", ignoreCase = true) &&
            !it.contains("favicon", ignoreCase = true)
    }

    val summary = doc.selectFirst("#story-description, .story-description, .foreword, .description")
        ?.text()?.trim()?.takeIf { it.isNotBlank() }
        ?: doc.selectFirst("meta[property=og:description], meta[name=description]")?.attr("content")?.trim()
            ?.takeIf { it.isNotBlank() }

    val tags = doc.select("a[href*='/browse/tag/'], .tags a, .story-tags a")
        .map { it.text().trim().removePrefix("#") }
        .filter { it.isNotBlank() }
        .distinct()
        .take(20)
    val characters = doc.select("#story-characters a, .characters a, .cast a")
        .map { it.text().trim() }
        .filter { it.isNotBlank() }
        .distinct()
        .take(15)

    val metaBlockText = doc.select(".story-meta, .story-info, .story-stats, .meta, #story-info, aside").text()
    val fullHeaderText = "${doc.select(".story-header, .story-meta, .story-info").text()} $metaBlockText"

    val words = Regex("""([\d,]+)\s*words?""", RegexOption.IGNORE_CASE).find(fullHeaderText)
        ?.groupValues?.getOrNull(1)?.replace(",", "")?.toIntOrNull()
    val views = Regex("""([\d,]+)\s*views?""", RegexOption.IGNORE_CASE).find(fullHeaderText)
        ?.groupValues?.getOrNull(1)?.replace(",", "")?.toIntOrNull()
    val upvotes = Regex("""([\d,]+)\s*(?:upvotes?|likes?)""", RegexOption.IGNORE_CASE).find(fullHeaderText)
        ?.groupValues?.getOrNull(1)?.replace(",", "")?.toIntOrNull()
    val subscribers = Regex("""([\d,]+)\s*(?:subscribers?|bookmarks?)""", RegexOption.IGNORE_CASE).find(fullHeaderText)
        ?.groupValues?.getOrNull(1)?.replace(",", "")?.toIntOrNull()
    val comments = Regex("""([\d,]+)\s*comments?""", RegexOption.IGNORE_CASE).find(fullHeaderText)
        ?.groupValues?.getOrNull(1)?.replace(",", "")?.toIntOrNull()

    val status = when {
        Regex("""\b(?:completed|complete)\b""", RegexOption.IGNORE_CASE).containsMatchIn(fullHeaderText) -> FanficWorkStatus.COMPLETE
        Regex("""\b(?:on\s*hold|hiatus)\b""", RegexOption.IGNORE_CASE).containsMatchIn(fullHeaderText) -> FanficWorkStatus.HIATUS
        else -> FanficWorkStatus.ONGOING
    }

    val rawRating = doc.selectFirst(".rating, .story-rating, [class*='rating']")?.text()?.trim()
        ?: Regex("""\b(NC-?17|PG-?13|PG|R|M|G)\b""").find(fullHeaderText)?.groupValues?.getOrNull(1)
    val rating = FanficRating.fromRaw(rawRating)

    val chapterOptions = doc.select("select[name=chapter] option, #chapter-select option, select.chapter-select option, select[name=chapter_id] option")
    val chapters = chapterOptions.mapIndexedNotNull { idx, opt ->
        val optText = opt.text().trim()
        val optVal = opt.attr("value").trim()
        if (optText.isBlank() && optVal.isBlank()) return@mapIndexedNotNull null
        val chNum = idx + 1
        val chUrl = when {
            optVal.startsWith("http") -> optVal
            optVal.startsWith("/") -> "https://www.asianfanfics.com$optVal"
            optVal.toIntOrNull() != null -> "https://www.asianfanfics.com/story/view/$storyId/$optVal"
            else -> "https://www.asianfanfics.com/story/view/$storyId/$chNum"
        }
        val cleanChTitle = optText.replace(Regex("""^\d+\.\s*"""), "").ifBlank { "Chapter $chNum" }
        FanficParsedChapter(
            chapterNumber = chNum,
            title = cleanChTitle,
            category = FanficThreadmarkCategory.MAIN,
            sourceSite = FanficSite.ASIANFANFICS,
            chapterUrl = chUrl
        )
    }

    val metaChapCount = Regex("""([\d,]+)\s*chapters?""", RegexOption.IGNORE_CASE).find(fullHeaderText)
        ?.groupValues?.getOrNull(1)?.replace(",", "")?.toIntOrNull()
    val resolvedChapters = chapters.ifEmpty {
        val count = (metaChapCount ?: 1).coerceIn(1, 500)
        (1..count).map { num ->
            FanficParsedChapter(
                chapterNumber = num,
                title = if (count == 1) rawTitle else "Chapter $num",
                category = FanficThreadmarkCategory.MAIN,
                sourceSite = FanficSite.ASIANFANFICS,
                chapterUrl = "https://www.asianfanfics.com/story/view/$storyId/$num"
            )
        }
    }

    val updatedDate = doc.selectFirst("time[datetime], .updated time, .date")?.let {
        it.attr("datetime").ifBlank { it.text() }.trim()
    }?.takeIf { it.isNotBlank() }

    return FanficParsedWork(
        site = FanficSite.ASIANFANFICS,
        canonicalUrl = canonicalUrl,
        workId = "aff:$storyId",
        title = rawTitle,
        author = author,
        authorUrl = authorUrl,
        summary = summary,
        coverUrl = coverUrl,
        rating = rating,
        workStatus = status,
        wordCount = words,
        totalChapters = resolvedChapters.size.takeIf { it > 0 } ?: metaChapCount,
        fandoms = tags.take(3),
        characters = characters,
        freeformTags = tags,
        kudosCount = upvotes,
        bookmarksCount = subscribers,
        hitsCount = views,
        commentsCount = comments,
        updatedDate = updatedDate,
        isCrossover = tags.size > 1,
        chapters = resolvedChapters
    )
}

internal fun FanficSiteEngine.parseAsianfanficsStoryCardsImpl(doc: Document): List<FanficParsedWork> {
    val seenIds = LinkedHashSet<String>()
    val results = mutableListOf<FanficParsedWork>()

    val cardNodes = doc.select("article.story, div.story-card, li.excerpt, div.excerpt, li.story-item, div[data-story-id]")
    fun parseCardElement(card: Element) {
        val link = card.selectFirst("a[href*='/story/view/']") ?: return
        val href = link.absUrl("href").ifBlank { "https://www.asianfanfics.com${link.attr("href")}" }
        val storyId = AFF_STORY_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return
        val workId = "aff:$storyId"
        if (!seenIds.add(workId)) return

        val title = card.selectFirst("h1, h2, h3, h4, .title a, .story-title")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: link.text().trim().takeIf { it.isNotBlank() }
            ?: return
        val authorEl = card.selectFirst("a[href*='/profile/view/']")
        val author = authorEl?.text()?.trim()?.takeIf { it.isNotBlank() } ?: "Asianfanfics Author"
        val authorUrl = authorEl?.absUrl("href")?.takeIf { it.startsWith("http") }
        val summary = card.selectFirst(".description, .excerpt__body, .story-summary, p")?.text()?.trim()?.take(400)
        val cover = card.selectFirst("img")?.let { img ->
            (img.attr("data-src").ifBlank { img.absUrl("src").ifBlank { img.attr("src") } }).trim()
        }?.takeIf { it.startsWith("http") && !it.contains("logo", ignoreCase = true) }
        val tags = card.select("a[href*='/browse/tag/'], .tags a").map { it.text().trim().removePrefix("#") }
            .filter { it.isNotBlank() }.distinct().take(12)
        val cardText = card.text()
        val words = Regex("""([\d,]+)\s*words?""", RegexOption.IGNORE_CASE).find(cardText)
            ?.groupValues?.getOrNull(1)?.replace(",", "")?.toIntOrNull()
        val chaps = Regex("""([\d,]+)\s*chapters?""", RegexOption.IGNORE_CASE).find(cardText)
            ?.groupValues?.getOrNull(1)?.replace(",", "")?.toIntOrNull()
        val upvotes = Regex("""([\d,]+)\s*(?:upvotes?|likes?)""", RegexOption.IGNORE_CASE).find(cardText)
            ?.groupValues?.getOrNull(1)?.replace(",", "")?.toIntOrNull()
        val status = when {
            Regex("""\bcompleted?\b""", RegexOption.IGNORE_CASE).containsMatchIn(cardText) -> FanficWorkStatus.COMPLETE
            Regex("""\b(?:on\s*hold|hiatus)\b""", RegexOption.IGNORE_CASE).containsMatchIn(cardText) -> FanficWorkStatus.HIATUS
            else -> FanficWorkStatus.ONGOING
        }
        val rawRating = card.selectFirst(".rating, [class*='rating']")?.text()?.trim()
            ?: Regex("""\b(NC-?17|PG-?13|PG|R|M)\b""").find(cardText)?.groupValues?.getOrNull(1)

        results.add(
            FanficParsedWork(
                site = FanficSite.ASIANFANFICS,
                canonicalUrl = "https://www.asianfanfics.com/story/view/$storyId",
                workId = workId,
                title = title,
                author = author,
                authorUrl = authorUrl,
                summary = summary,
                coverUrl = cover,
                rating = FanficRating.fromRaw(rawRating),
                workStatus = status,
                wordCount = words,
                totalChapters = chaps,
                fandoms = tags.take(3),
                freeformTags = tags,
                kudosCount = upvotes
            )
        )
    }

    cardNodes.forEach { parseCardElement(it) }

    // Fallback if Asianfanfics markup uses plain link rows
    if (results.isEmpty()) {
        doc.select("a[href*='/story/view/']").forEach { a ->
            val href = a.absUrl("href").ifBlank { "https://www.asianfanfics.com${a.attr("href")}" }
            val storyId = AFF_STORY_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return@forEach
            val title = a.text().trim()
            if (title.length < 2 || title.equals("Read", true) || title.equals("View", true)) return@forEach
            val workId = "aff:$storyId"
            if (!seenIds.add(workId)) return@forEach
            val parent = a.parent()
            val author = parent?.selectFirst("a[href*='/profile/view/']")?.text()?.trim() ?: "Asianfanfics Author"
            results.add(
                FanficParsedWork(
                    site = FanficSite.ASIANFANFICS,
                    canonicalUrl = "https://www.asianfanfics.com/story/view/$storyId",
                    workId = workId,
                    title = title,
                    author = author
                )
            )
        }
    }
    return results
}

internal suspend fun FanficSiteEngine.searchAsianfanficsImpl(
    query: String,
    page: Int,
    cookie: String?): List<SearchResultItem> = withContext(Dispatchers.IO) {
    try {
        val cleanQ = query.trim()
        if (cleanQ.isBlank()) return@withContext emptyList()
        val enc = URLEncoder.encode(cleanQ, "UTF-8")
        val safePage = page.coerceAtLeast(1)
        val candidateUrls = listOf(
            "https://www.asianfanfics.com/browse/search?q=$enc&page=$safePage" to emptyMap(),
            "https://www.asianfanfics.com/htmx/browse/search?q=$enc&page=$safePage" to mapOf("HX-Request" to "true")
        )
        for ((url, headers) in candidateUrls) {
            val (code, _, html) = withAffDelay { executeGet(url, cookie = cookie, extraHeaders = headers) }
            if (code !in 200..299 || html.isBlank() || isCloudflareChallenge(code, html)) continue
            val works = parseAsianfanficsStoryCards(Jsoup.parse(html, "https://www.asianfanfics.com"))
            if (works.isNotEmpty()) {
                return@withContext works.take(20).map { it.toSearchResultItem(MediaType.FANFICTION) }
            }
        }
        emptyList()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("FanficSiteEngine", "searchAsianfanfics error: ${e.message}")
        emptyList()
    }
}

internal suspend fun FanficSiteEngine.fetchAsianfanficsDiscoverShelfImpl(
    shelfKey: String,
    page: Int,
    cookie: String?): List<SearchResultItem> = withContext(Dispatchers.IO) {
    try {
        val safePage = page.coerceAtLeast(1)
        val candidateUrls = when (shelfKey) {
            "aff_updated" -> listOf(
                "https://www.asianfanfics.com/browse/latest?page=$safePage" to emptyMap(),
                "https://www.asianfanfics.com/htmx/browse/latest?page=$safePage" to mapOf("HX-Request" to "true"),
                "https://www.asianfanfics.com/story/latest?page=$safePage" to emptyMap()
            )
            else -> listOf(
                "https://www.asianfanfics.com/browse/popular?page=$safePage" to emptyMap(),
                "https://www.asianfanfics.com/htmx/browse/popular?page=$safePage" to mapOf("HX-Request" to "true"),
                "https://www.asianfanfics.com/story/top?page=$safePage" to emptyMap()
            )
        }
        for ((url, headers) in candidateUrls) {
            val (code, _, html) = withAffDelay { executeGet(url, cookie = cookie, extraHeaders = headers) }
            if (code !in 200..299 || html.isBlank() || isCloudflareChallenge(code, html)) continue
            val works = parseAsianfanficsStoryCards(Jsoup.parse(html, "https://www.asianfanfics.com"))
            if (works.isNotEmpty()) {
                return@withContext works.take(24).map { it.toSearchResultItem(MediaType.FANFICTION) }
            }
        }
        emptyList()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("FanficSiteEngine", "fetchAsianfanficsDiscoverShelf error: ${e.message}")
        emptyList()
    }
}

internal suspend fun FanficSiteEngine.fetchAsianfanficsAccountWorksImpl(
    username: String,
    mode: String,
    cookie: String?,
    maxPages: Int,
    onProgress: (suspend (String) -> Unit)?): Result<List<FanficParsedWork>> = withContext(Dispatchers.IO) {
    runCatching {
        val cleanUser = username.trim().removePrefix("@")
        val encUser = URLEncoder.encode(cleanUser, "UTF-8")
        val collected = LinkedHashMap<String, FanficParsedWork>()

        val basePaths = when (mode.lowercase()) {
            "subscriptions" -> listOfNotNull(
                "https://www.asianfanfics.com/account/subscriptions",
                if (cleanUser.isNotBlank()) "https://www.asianfanfics.com/profile/view_subscriptions/$encUser" else null
            )
            "favorites" -> listOfNotNull(
                if (cleanUser.isNotBlank()) "https://www.asianfanfics.com/profile/view_favorites/$encUser" else null,
                if (cleanUser.isNotBlank()) "https://www.asianfanfics.com/profile/view/$encUser" else null,
                "https://www.asianfanfics.com/account/favorites"
            )
            else -> listOfNotNull(
                "https://www.asianfanfics.com/account/bookmarks",
                if (cleanUser.isNotBlank()) "https://www.asianfanfics.com/profile/view_bookmarks/$encUser" else null
            )
        }

        var hitAuthWall = false
        for (baseUrl in basePaths) {
            var foundOnThisBase = false
            for (page in 1..maxPages) {
                val pageUrl = if (page == 1) baseUrl else "$baseUrl?page=$page"
                onProgress?.invoke("Fetching Asianfanfics $mode (page $page)...")
                val (code, finalUrl, html) = withAffDelay { executeGet(pageUrl, cookie = cookie) }
                if (finalUrl.contains("/account/login", ignoreCase = true) || code == 401 || code == 403) {
                    hitAuthWall = true
                    break
                }
                if (isCloudflareChallenge(code, html)) {
                    throw IllegalStateException("Asianfanfics requested browser verification — refresh your session")
                }
                if (code !in 200..299 || html.isBlank()) break
                val works = parseAsianfanficsStoryCards(Jsoup.parse(html, "https://www.asianfanfics.com"))
                if (works.isEmpty()) break
                foundOnThisBase = true
                var newCount = 0
                works.forEach { w ->
                    val k = w.workId ?: w.canonicalUrl
                    if (collected.putIfAbsent(k, w) == null) newCount++
                }
                if (newCount == 0) break
            }
            if (foundOnThisBase) break
        }

        if (collected.isEmpty() && hitAuthWall) {
            throw IllegalStateException("Sign in to Asianfanfics first to import your $mode")
        }
        collected.values.toList()
    }
}

internal suspend fun FanficSiteEngine.checkUpdatesAcrossSourcesImpl(
    item: MediaItemEntity,
    existingChaptersCount: Int,
    cookieProvider: suspend (FanficSite) -> String?): FanficMirrorUpdateOutcome = withContext(Dispatchers.IO) {
    val meta = decodeFanficMeta(item.fanficMetaJson)
    val primaryUrl = item.fanficSourceUrl?.takeIf { it.isNotBlank() }
    val sources = buildList {
        if (primaryUrl != null) {
            add(
                FanficSourceLink(
                    site = item.fanficSourceSite ?: FanficSite.fromUrl(primaryUrl).code,
                    url = primaryUrl,
                    externalId = item.fanficWorkId,
                    isPrimary = true
                )
            )
        }
        addAll(meta.mirrorSources)
    }.distinctBy { "${it.site}:${it.url}" }

    if (sources.isEmpty()) {
        return@withContext FanficMirrorUpdateOutcome(
            updatedWork = null,
            updatedMirrors = emptyList(),
            newChaptersFound = 0,
            error = "No linked fanfiction source URL"
        )
    }

    var freshestWork: FanficParsedWork? = null
    var freshestChCount = existingChaptersCount
    var webViewHintSite: FanficSite? = null
    var webViewHintUrl: String? = null
    var lastErr: String? = null
    val updatedMirrors = mutableListOf<FanficSourceLink>()
    val now = System.currentTimeMillis()

    for (src in sources) {
        when (val res = fetchFromUrl(src.url, cookieProvider)) {
            is FanficFetchResult.Success -> {
                val w = res.work
                val mainCnt = w.chapters.count { it.category == FanficThreadmarkCategory.MAIN }
                    .takeIf { it > 0 } ?: w.totalChapters ?: 0
                updatedMirrors.add(
                    src.copy(
                        lastChapterCount = mainCnt,
                        lastWordCount = w.wordCount,
                        lastCheckedMs = now,
                        lastUpdatedLabel = w.updatedDate ?: w.publishedDate
                    )
                )
                if (freshestWork == null || mainCnt >= freshestChCount) {
                    freshestWork = w
                    freshestChCount = maxOf(freshestChCount, mainCnt)
                }
            }
            is FanficFetchResult.RequiresWebView -> {
                updatedMirrors.add(src.copy(lastCheckedMs = now))
                if (webViewHintSite == null) {
                    webViewHintSite = res.site
                    webViewHintUrl = res.url
                }
                lastErr = res.reason
            }
            is FanficFetchResult.Error -> {
                updatedMirrors.add(src.copy(lastCheckedMs = now))
                lastErr = res.message
            }
        }
    }

    val newCount = ((freshestWork?.let {
        it.chapters.count { c -> c.category == FanficThreadmarkCategory.MAIN }.takeIf { cnt -> cnt > 0 }
            ?: it.totalChapters
    } ?: existingChaptersCount) - existingChaptersCount).coerceAtLeast(0)

    FanficMirrorUpdateOutcome(
        updatedWork = freshestWork,
        updatedMirrors = updatedMirrors,
        newChaptersFound = newCount,
        requiresWebViewSite = if (freshestWork == null) webViewHintSite else null,
        requiresWebViewUrl = if (freshestWork == null) webViewHintUrl else null,
        error = if (freshestWork == null) lastErr else null
    )
}
