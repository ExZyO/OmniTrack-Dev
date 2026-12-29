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

data class FanficParsedChapter(
    val chapterNumber: Int,
    val title: String,
    val category: FanficThreadmarkCategory = FanficThreadmarkCategory.MAIN,
    val sourceSite: FanficSite = FanficSite.AO3,
    val chapterUrl: String? = null,
    val wordCount: Int? = null,
    val publishedDate: String? = null
)

data class FanficParsedWork(
    val site: FanficSite,
    val canonicalUrl: String,
    val workId: String?,
    val title: String,
    val author: String = "Unknown Author",
    val authorUrl: String? = null,
    val summary: String? = null,
    val coverUrl: String? = null,
    val rating: FanficRating = FanficRating.NOT_RATED,
    val workStatus: FanficWorkStatus = FanficWorkStatus.ONGOING,
    val wordCount: Int? = null,
    val totalChapters: Int? = null,
    val fandoms: List<String> = emptyList(),
    val relationships: List<String> = emptyList(),
    val characters: List<String> = emptyList(),
    val freeformTags: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val language: String? = null,
    val kudosCount: Int? = null,
    val bookmarksCount: Int? = null,
    val hitsCount: Int? = null,
    val commentsCount: Int? = null,
    val publishedDate: String? = null,
    val updatedDate: String? = null,
    val isCrossover: Boolean = fandoms.size > 1,
    val isArchiveLocked: Boolean = false,
    val chapters: List<FanficParsedChapter> = emptyList(),
    val mirrorSources: List<FanficSourceLink> = emptyList()
) {
    fun buildTagsSearchString(): String =
        (fandoms + relationships + characters + freeformTags + warnings + listOf(author, site.displayName))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" | ")

    fun toMetaPayload(extraMirrors: List<FanficSourceLink> = emptyList()): FanficMetaPayload {
        val now = System.currentTimeMillis()
        val mainChapCount = chapters.count { it.category == FanficThreadmarkCategory.MAIN }
            .takeIf { it > 0 } ?: totalChapters
        val primaryLink = FanficSourceLink(
            site = site.code,
            url = canonicalUrl,
            externalId = workId,
            isPrimary = true,
            lastChapterCount = mainChapCount,
            lastWordCount = wordCount,
            lastCheckedMs = now,
            lastUpdatedLabel = updatedDate ?: publishedDate
        )
        val mergedMirrors = (listOf(primaryLink) + mirrorSources + extraMirrors)
            .distinctBy { "${it.site}:${it.url}" }
        return FanficMetaPayload(
            authorUrl = authorUrl,
            fandoms = fandoms,
            relationships = relationships,
            characters = characters,
            freeformTags = freeformTags,
            warnings = warnings,
            language = language,
            kudosCount = kudosCount,
            bookmarksCount = bookmarksCount,
            hitsCount = hitsCount,
            commentsCount = commentsCount,
            publishedDate = publishedDate,
            updatedDate = updatedDate,
            isArchiveLocked = isArchiveLocked,
            mirrorSources = mergedMirrors
        )
    }

    fun toChapterEntities(mediaId: Long): List<FanficChapterEntity> = chapters.mapIndexed { idx, ch ->
        FanficChapterEntity(
            mediaId = mediaId,
            chapterNumber = ch.chapterNumber,
            title = ch.title,
            category = ch.category.name,
            sourceSite = ch.sourceSite.code,
            chapterUrl = ch.chapterUrl,
            wordCount = ch.wordCount,
            publishedDate = ch.publishedDate,
            isRead = false,
            sortOrder = idx
        )
    }

    fun toMediaItemEntity(
        status: TrackingStatus = TrackingStatus.PLAN_TO_TRACK,
        existing: MediaItemEntity? = null,
        targetMediaType: MediaType = MediaType.FANFICTION,
        forceTargetMediaType: Boolean = false
    ): MediaItemEntity {
        val mainChapCount = chapters.count { it.category == FanficThreadmarkCategory.MAIN }
            .takeIf { it > 0 } ?: totalChapters
        val existingMeta = decodeFanficMeta(existing?.fanficMetaJson)
        val newMeta = toMetaPayload(existingMeta.mirrorSources)
        val metaJson = encodeFanficMeta(newMeta)
        val year = (updatedDate ?: publishedDate)?.let {
            Regex("""\b(19|20)\d{2}\b""").find(it)?.value
        } ?: existing?.releaseYear
        val resolvedType = if (forceTargetMediaType) targetMediaType else (existing?.mediaType ?: targetMediaType)
        val resolvedPlatform = if (resolvedType == MediaType.NOVEL) "WEB_NOVEL" else site.displayName

        return if (existing != null) {
            existing.copy(
                mediaType = resolvedType,
                status = status,
                title = title.ifBlank { existing.title },
                synopsis = summary ?: existing.synopsis,
                coverUrl = existing.coverUrl.ifBlank { coverUrl.orEmpty() },
                bookAuthor = author.takeIf { it.isNotBlank() } ?: existing.bookAuthor,
                platform = if (resolvedType == MediaType.NOVEL) {
                    existing.platform?.takeIf { it.isNotBlank() } ?: resolvedPlatform
                } else {
                    site.displayName
                },
                totalProgress = mainChapCount?.toDouble() ?: existing.totalProgress,
                airStatus = workStatus.label,
                releaseYear = year,
                fanficSourceSite = existing.fanficSourceSite ?: site.code,
                fanficSourceUrl = existing.fanficSourceUrl ?: canonicalUrl,
                fanficWorkId = existing.fanficWorkId ?: workId,
                fanficPrimaryFandom = fandoms.firstOrNull() ?: existing.fanficPrimaryFandom,
                fanficWordCount = wordCount ?: existing.fanficWordCount,
                fanficRating = rating.code,
                fanficWorkStatus = workStatus.name,
                fanficIsCrossover = isCrossover,
                fanficTagsSearch = buildTagsSearchString(),
                fanficMetaJson = metaJson,
                lastUpdated = System.currentTimeMillis()
            )
        } else {
            MediaItemEntity(
                title = title,
                synopsis = summary,
                coverUrl = coverUrl.orEmpty(),
                mediaType = resolvedType,
                status = status,
                currentProgress = 0.0,
                totalProgress = mainChapCount?.toDouble(),
                platform = resolvedPlatform,
                bookAuthor = author,
                airStatus = workStatus.label,
                releaseYear = year,
                fanficSourceSite = site.code,
                fanficSourceUrl = canonicalUrl,
                fanficWorkId = workId,
                fanficPrimaryFandom = fandoms.firstOrNull(),
                fanficWordCount = wordCount,
                fanficRating = rating.code,
                fanficWorkStatus = workStatus.name,
                fanficIsCrossover = isCrossover,
                fanficTagsSearch = buildTagsSearchString(),
                fanficMetaJson = metaJson,
                lastUpdated = System.currentTimeMillis()
            )
        }
    }

    fun toSearchResultItem(targetMediaType: MediaType = MediaType.FANFICTION): SearchResultItem {
        val mainChapCount = chapters.count { it.category == FanficThreadmarkCategory.MAIN }
            .takeIf { it > 0 } ?: totalChapters
        val metaJson = encodeFanficMeta(toMetaPayload())
        val year = (updatedDate ?: publishedDate)?.let {
            Regex("""\b(19|20)\d{2}\b""").find(it)?.value
        }
        return SearchResultItem(
            title = title,
            synopsis = summary,
            coverUrl = coverUrl.orEmpty(),
            mediaType = targetMediaType,
            releaseYear = year,
            sourceProvider = site.shortBadge,
            bookAuthor = author,
            platform = if (targetMediaType == MediaType.NOVEL) "WEB_NOVEL" else site.displayName,
            totalProgress = mainChapCount?.toDouble(),
            fanficSourceSite = site.code,
            fanficSourceUrl = canonicalUrl,
            fanficWorkId = workId,
            fanficPrimaryFandom = fandoms.firstOrNull(),
            fanficWordCount = wordCount,
            fanficRating = rating.code,
            fanficWorkStatus = workStatus.name,
            fanficIsCrossover = isCrossover,
            fanficTagsSearch = buildTagsSearchString(),
            fanficMetaJson = metaJson
        )
    }
}

sealed interface FanficFetchResult {
    data class Success(val work: FanficParsedWork) : FanficFetchResult
    data class RequiresWebView(val site: FanficSite, val url: String, val reason: String) : FanficFetchResult
    data class Error(val message: String) : FanficFetchResult
}

data class FanficMirrorUpdateOutcome(
    val updatedWork: FanficParsedWork?,
    val updatedMirrors: List<FanficSourceLink>,
    val newChaptersFound: Int,
    val requiresWebViewSite: FanficSite? = null,
    val requiresWebViewUrl: String? = null,
    val error: String? = null
)

object FanficSiteEngine {

    internal const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14; SM-S928B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    internal val json = Json { ignoreUnknownKeys = true; isLenient = true }

    internal val ao3Mutex = Mutex()

    internal val forumMutex = Mutex()

    internal val wattpadMutex = Mutex()

    internal val affMutex = Mutex()

    internal var lastAo3ReqMs = 0L

    internal var lastForumReqMs = 0L

    internal var lastWattpadReqMs = 0L

    internal var lastAffReqMs = 0L

    internal val AFF_STORY_ID_REGEX = Regex("""/story/view/(\d+)""")

    internal val AFF_INT_REGEX = Regex("""([\d,]+)""")

    internal fun httpClient(): OkHttpClient = httpClientImpl()

    internal suspend fun <T> withWattpadDelay(block: suspend () -> T): T = withWattpadDelayImpl(block = block)

    internal suspend fun <T> withAffDelay(block: suspend () -> T): T = withAffDelayImpl(block = block)

    internal suspend fun <T> withPoliteDelay(mutex: Mutex, isAo3: Boolean, block: suspend () -> T): T =
        withPoliteDelayImpl(
            mutex = mutex,
            isAo3 = isAo3,
            block = block
        )

    internal fun isCloudflareChallenge(code: Int, body: String): Boolean =
        isCloudflareChallengeImpl(
            code = code,
            body = body
        )

    internal fun executeGet(
        url: String,
        cookie: String? = null,
        extraHeaders: Map<String, String> = emptyMap()
    ): Triple<Int, String, String> = executeGetImpl(url = url, cookie = cookie, extraHeaders = extraHeaders)

    suspend fun fetchFromUrl(
        rawUrl: String,
        cookieProvider: suspend (FanficSite) -> String? = { null }
    ): FanficFetchResult = fetchFromUrlImpl(rawUrl = rawUrl, cookieProvider = cookieProvider)

    suspend fun fetchAo3Work(
        canonicalUrl: String,
        workId: String? = canonicalizeFanficUrl(canonicalUrl).third,
        cookie: String? = null
    ): FanficFetchResult = fetchAo3WorkImpl(canonicalUrl = canonicalUrl, workId = workId, cookie = cookie)

    internal fun parseAo3NavigateDocument(doc: Document): List<FanficParsedChapter> =
        parseAo3NavigateDocumentImpl(
            doc = doc
        )

    internal fun parseAo3WorkDocument(doc: Document, canonicalUrl: String, numericId: String): FanficParsedWork? =
        parseAo3WorkDocumentImpl(
            doc = doc,
            canonicalUrl = canonicalUrl,
            numericId = numericId
        )

    suspend fun searchAo3(
        query: String = "",
        page: Int = 1,
        ratingFilter: String? = null,
        completeOnly: Boolean = false,
        minWords: Int? = null,
        crossoverOnly: Boolean = false,
        sortBy: String = "kudos_count",
        cookie: String? = null
    ): List<SearchResultItem> =
        searchAo3Impl(
            query = query,
            page = page,
            ratingFilter = ratingFilter,
            completeOnly = completeOnly,
            minWords = minWords,
            crossoverOnly = crossoverOnly,
            sortBy = sortBy,
            cookie = cookie
        )

    suspend fun fetchAo3DiscoverShelf(
        shelfKey: String,
        page: Int = 1,
        cookie: String? = null
    ): List<SearchResultItem> = fetchAo3DiscoverShelfImpl(shelfKey = shelfKey, page = page, cookie = cookie)

    suspend fun fetchAo3AccountWorks(
        username: String,
        mode: String, // "bookmarks" or "subscriptions"
        cookie: String,
        maxPages: Int = 3
    ): Result<List<FanficParsedWork>> =
        fetchAo3AccountWorksImpl(
            username = username,
            mode = mode,
            cookie = cookie,
            maxPages = maxPages
        )

    internal fun parseAo3BlurbList(doc: Document): List<SearchResultItem> = parseAo3BlurbListImpl(doc = doc)

    internal fun parseAo3BlurbWorks(doc: Document): List<FanficParsedWork> = parseAo3BlurbWorksImpl(doc = doc)

    internal fun parseSingleAo3Blurb(li: Element): FanficParsedWork? = parseSingleAo3BlurbImpl(li = li)

    internal fun parseAo3SubscriptionsList(doc: Document): List<FanficParsedWork> =
        parseAo3SubscriptionsListImpl(
            doc = doc
        )

    suspend fun fetchXenForoThread(
        canonicalUrl: String,
        site: FanficSite,
        workId: String? = canonicalizeFanficUrl(canonicalUrl).third,
        cookie: String? = null
    ): FanficFetchResult =
        fetchXenForoThreadImpl(
            canonicalUrl = canonicalUrl,
            site = site,
            workId = workId,
            cookie = cookie
        )

    internal fun isXenForoLoginWall(doc: Document, html: String): Boolean =
        isXenForoLoginWallImpl(
            doc = doc,
            html = html
        )

    internal fun parseXenForoThreadDocument(
        doc: Document,
        site: FanficSite,
        canonicalUrl: String,
        workId: String?
    ): FanficParsedWork? =
        parseXenForoThreadDocumentImpl(
            doc = doc,
            site = site,
            canonicalUrl = canonicalUrl,
            workId = workId
        )

    internal fun parseXenForoThreadmarksPage(
        doc: Document,
        site: FanficSite,
        category: FanficThreadmarkCategory
    ): Pair<List<FanficParsedChapter>, Int?> =
        parseXenForoThreadmarksPageImpl(
            doc = doc,
            site = site,
            category = category
        )

    internal fun parseXenForoWordCount(raw: String): Int? = parseXenForoWordCountImpl(raw = raw)

    suspend fun fetchXenForoWatchedThreads(
        site: FanficSite,
        cookie: String
    ): Result<List<Pair<String, String>>> = fetchXenForoWatchedThreadsImpl(site = site, cookie = cookie)

    suspend fun fetchViaFicHub(
        canonicalUrl: String,
        workId: String? = canonicalizeFanficUrl(canonicalUrl).third
    ): FanficFetchResult = fetchViaFicHubImpl(canonicalUrl = canonicalUrl, workId = workId)

    fun parseHtmlSnapshot(url: String, html: String): FanficFetchResult =
        parseHtmlSnapshotImpl(
            url = url,
            html = html
        )

    internal fun parseFfnHtmlDocument(doc: Document, canonicalUrl: String, workId: String?): FanficFetchResult =
        parseFfnHtmlDocumentImpl(
            doc = doc,
            canonicalUrl = canonicalUrl,
            workId = workId
        )

    // -------------------------------------------------------------------------
    // WATTPAD FULL ENGINE (API v3 JSON + WebView Snapshot Fallback + Bulk Import)
    // -------------------------------------------------------------------------

    internal const val WATTPAD_STORY_FIELDS =
        "id,title,description,cover,url,user(name,username),numParts,completed,mature,language(name),tags,readCount,voteCount,commentCount,modifyDate,createDate,isPaywalled,parts(id,title,url,wordCount,modifyDate,isPaywalled)"

    internal const val WATTPAD_LIST_STORY_FIELDS =
        "total,nextUrl,stories(id,title,description,cover,url,user(name,username),numParts,completed,mature,language(name),tags,readCount,voteCount,commentCount,modifyDate,createDate,isPaywalled)"

    internal fun wattpadJsonHeaders(): Map<String, String> = wattpadJsonHeadersImpl()

    internal fun parseWattpadStoryJson(obj: JsonObject): FanficParsedWork? = parseWattpadStoryJsonImpl(obj = obj)

    suspend fun fetchWattpadStory(
        canonicalUrl: String,
        workId: String? = canonicalizeFanficUrl(canonicalUrl).third,
        cookie: String? = null
    ): FanficFetchResult = fetchWattpadStoryImpl(canonicalUrl = canonicalUrl, workId = workId, cookie = cookie)

    suspend fun searchWattpad(
        query: String,
        page: Int = 1,
        cookie: String? = null,
        targetMediaType: MediaType? = null
    ): List<SearchResultItem> =
        searchWattpadImpl(
            query = query,
            page = page,
            cookie = cookie,
            targetMediaType = targetMediaType
        )

    suspend fun fetchWattpadDiscoverShelf(
        shelfKey: String,
        page: Int = 1,
        cookie: String? = null
    ): List<SearchResultItem> = fetchWattpadDiscoverShelfImpl(shelfKey = shelfKey, page = page, cookie = cookie)

    internal data class WattpadPagedFetchResult(
        val works: List<FanficParsedWork>,
        val hadSuccessResponse: Boolean
    )

    internal fun appendWattpadQueryParam(url: String, key: String, encodedValue: String): String =
        appendWattpadQueryParamImpl(
            url = url,
            key = key,
            encodedValue = encodedValue
        )

    internal fun normalizeWattpadNextUrl(rawNext: String, encodedFields: String): String =
        normalizeWattpadNextUrlImpl(
            rawNext = rawNext,
            encodedFields = encodedFields
        )

    internal suspend fun fetchWattpadPagedStories(
        baseUrlWithoutOffset: String,
        cookie: String?,
        label: String,
        pageSize: Int = 100,
        maxPages: Int = 40,
        failOnAuthError: Boolean = false,
        onProgress: (suspend (fetched: Int, total: Int?) -> Unit)? = null
    ): WattpadPagedFetchResult =
        fetchWattpadPagedStoriesImpl(
            baseUrlWithoutOffset = baseUrlWithoutOffset,
            cookie = cookie,
            label = label,
            pageSize = pageSize,
            maxPages = maxPages,
            failOnAuthError = failOnAuthError,
            onProgress = onProgress
        )

    suspend fun fetchWattpadUserReadingLists(
        username: String,
        cookie: String? = null,
        onProgress: (suspend (String) -> Unit)? = null
    ): Result<List<FanficParsedWork>> =
        fetchWattpadUserReadingListsImpl(
            username = username,
            cookie = cookie,
            onProgress = onProgress
        )

    suspend fun fetchWattpadPrivateLibrary(
        username: String?,
        cookie: String,
        onProgress: (suspend (String) -> Unit)? = null
    ): Result<List<FanficParsedWork>> =
        fetchWattpadPrivateLibraryImpl(
            username = username,
            cookie = cookie,
            onProgress = onProgress
        )

    internal fun parseWattpadHtmlDocument(doc: Document, canonicalUrl: String, workId: String?): FanficFetchResult =
        parseWattpadHtmlDocumentImpl(
            doc = doc,
            canonicalUrl = canonicalUrl,
            workId = workId
        )

    // ═══════════════════════════════════════════════════════════════════════════
    // ASIANFANFICS — Story Fetch, HTML Snapshot, Discover Shelves, Search & Bulk Import
    // ═══════════════════════════════════════════════════════════════════════════

    internal fun isAsianfanficsGatedPage(code: Int, finalUrl: String, html: String): String? =
        isAsianfanficsGatedPageImpl(
            code = code,
            finalUrl = finalUrl,
            html = html
        )

    suspend fun fetchAsianfanficsStory(
        canonicalUrl: String,
        workId: String? = canonicalizeFanficUrl(canonicalUrl).third,
        cookie: String? = null
    ): FanficFetchResult = fetchAsianfanficsStoryImpl(canonicalUrl = canonicalUrl, workId = workId, cookie = cookie)

    internal fun parseAsianfanficsHtmlDocument(
        doc: Document,
        canonicalUrl: String,
        workId: String?
    ): FanficFetchResult = parseAsianfanficsHtmlDocumentImpl(doc = doc, canonicalUrl = canonicalUrl, workId = workId)

    internal fun parseAsianfanficsDocument(
        doc: Document,
        canonicalUrl: String,
        storyId: String
    ): FanficParsedWork? = parseAsianfanficsDocumentImpl(doc = doc, canonicalUrl = canonicalUrl, storyId = storyId)

    internal fun parseAsianfanficsStoryCards(doc: Document): List<FanficParsedWork> =
        parseAsianfanficsStoryCardsImpl(
            doc = doc
        )

    suspend fun searchAsianfanfics(
        query: String,
        page: Int = 1,
        cookie: String? = null
    ): List<SearchResultItem> = searchAsianfanficsImpl(query = query, page = page, cookie = cookie)

    suspend fun fetchAsianfanficsDiscoverShelf(
        shelfKey: String,
        page: Int = 1,
        cookie: String? = null
    ): List<SearchResultItem> = fetchAsianfanficsDiscoverShelfImpl(shelfKey = shelfKey, page = page, cookie = cookie)

    suspend fun fetchAsianfanficsAccountWorks(
        username: String,
        mode: String,
        cookie: String?,
        maxPages: Int = 3,
        onProgress: (suspend (String) -> Unit)? = null
    ): Result<List<FanficParsedWork>> =
        fetchAsianfanficsAccountWorksImpl(
            username = username,
            mode = mode,
            cookie = cookie,
            maxPages = maxPages,
            onProgress = onProgress
        )

    suspend fun checkUpdatesAcrossSources(
        item: MediaItemEntity,
        existingChaptersCount: Int,
        cookieProvider: suspend (FanficSite) -> String?
    ): FanficMirrorUpdateOutcome =
        checkUpdatesAcrossSourcesImpl(
            item = item,
            existingChaptersCount = existingChaptersCount,
            cookieProvider = cookieProvider
        )
}
