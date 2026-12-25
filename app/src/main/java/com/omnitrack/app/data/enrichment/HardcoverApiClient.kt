package com.omnitrack.app.data.enrichment

import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.network.NetworkClient
import com.omnitrack.app.data.network.NetworkPacer
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.math.abs
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class HardcoverBookDetails(
    val hardcoverId: String,
    val title: String,
    val slug: String? = null,
    val description: String? = null,
    val coverUrl: String? = null,
    val releaseYear: String? = null,
    val pages: Int? = null,
    val audioSeconds: Int? = null,
    val rating5: Float? = null,
    val ratingsCount: Int? = null,
    val authorName: String? = null,
    val seriesName: String? = null,
    val seriesPosition: String? = null,
    val seriesBooksCount: Int? = null,
    val moods: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val contentWarnings: List<String> = emptyList(),
    val isbn13: String? = null,
    val editionCoverUrls: List<String> = emptyList()
)

data class HardcoverUserBookRecord(
    val hardcoverId: String,
    val title: String,
    val author: String? = null,
    val coverUrl: String? = null,
    val releaseYear: String? = null,
    val pages: Int? = null,
    val isbn13: String? = null,
    val status: TrackingStatus = TrackingStatus.PLAN_TO_TRACK,
    val userRating10: Float? = null,
    val currentPage: Double = 0.0
)

class HardcoverApiClient(
    private val client: OkHttpClient = NetworkClient.getClient()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val endpoint = "https://api.hardcover.app/v1/graphql"

    @Volatile
    var lastError: String? = null

    @Volatile
    var lastHttpCode: Int? = null

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.arr(): JsonArray? = this as? JsonArray
    private fun JsonElement?.str(): String? =
        (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
    private fun JsonElement?.intVal(): Int? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull
    private fun JsonElement?.floatVal(): Float? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.floatOrNull

    private fun cleanAuth(rawToken: String): String {
        val trimmed = rawToken.trim().trim('"', '\'')
        val stripped = trimmed.replace(Regex("^bearer\\s+", RegexOption.IGNORE_CASE), "")
            .trim()
            .trim('"', '\'')
        return "Bearer $stripped"
    }

    private suspend fun executeGraphQl(token: String, query: String, variables: JsonObject? = null): JsonObject? {
        if (token.isBlank()) return null
        lastError = null
        lastHttpCode = null
        val payload = buildJsonObject {
            put("query", query)
            if (variables != null) put("variables", variables)
        }
        val requestBody = payload.toString().toRequestBody("application/json".toMediaType())

        for (attempt in 0..1) {
            var shouldRetry429 = false
            val result = NetworkPacer.withHardcoverPacing {
                try {
                    val req = Request.Builder()
                        .url(endpoint)
                        .header("Authorization", cleanAuth(token))
                        .header("Content-Type", "application/json")
                        .header("User-Agent", "OmniTrack/1.0 (Android)")
                        .post(requestBody)
                        .build()
                    client.newCall(req).execute().use { resp ->
                        lastHttpCode = resp.code
                        val body = resp.body?.string().orEmpty()
                        if (resp.code == 429) {
                            val retryAfterSec = resp.header("Retry-After")?.trim()?.toLongOrNull() ?: 1L
                            NetworkPacer.notifyHardcoverRateLimited((retryAfterSec * 1000L) + 400L)
                            if (attempt == 0) {
                                shouldRetry429 = true
                                return@withHardcoverPacing null
                            }
                        }
                        if (!resp.isSuccessful) {
                            val snippet = body.replace(Regex("\\s+"), " ").trim().take(160)
                            lastError = "Hardcover HTTP ${resp.code}"
                            AppLogger.w("TrackerSync", "service=HARDCOVER op=graphql http=${resp.code} body=$snippet")
                            return@withHardcoverPacing null
                        }
                        if (body.isBlank()) return@withHardcoverPacing null
                        val root = json.parseToJsonElement(body).obj() ?: return@withHardcoverPacing null
                        val errMsg = root["errors"].arr()?.firstOrNull().obj()?.get("message").str()
                        if (!errMsg.isNullOrBlank()) {
                            val errSnippet = errMsg.replace(Regex("\\s+"), " ").trim().take(160)
                            lastError = "Hardcover GraphQL: $errSnippet"
                            AppLogger.w("TrackerSync", "service=HARDCOVER op=graphql graphqlError=true msg=$errSnippet")
                        }
                        root["data"].obj()
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    lastError = "Hardcover network error (${e.javaClass.simpleName})"
                    AppLogger.w("TrackerSync", "service=HARDCOVER op=graphql ex=${e.javaClass.simpleName}")
                    null
                }
            }
            if (!shouldRetry429) return result
        }
        return null
    }

    suspend fun verifyToken(token: String): String? = withContext(Dispatchers.IO) {
        val data = executeGraphQl(token, "query { me { id username name } }") ?: return@withContext null
        val meObj = data["me"].arr()?.firstOrNull().obj() ?: data["me"].obj() ?: return@withContext null
        meObj["username"].str() ?: meObj["name"].str() ?: meObj["id"].str()
    }

    suspend fun fetchBookSlug(token: String, hardcoverId: String): String? = withContext(Dispatchers.IO) {
        val trimmed = hardcoverId.trim()
        if (trimmed.isBlank()) return@withContext null
        if (trimmed.toIntOrNull() == null) return@withContext trimmed
        val idNum = trimmed.toIntOrNull() ?: return@withContext null
        if (token.isBlank()) return@withContext null
        val gql = """
            query BookSlug(${'$'}id: Int!) {
              books(where: {id: {_eq: ${'$'}id}}, limit: 1) {
                slug
              }
            }
        """.trimIndent()
        val data = executeGraphQl(token, gql, buildJsonObject { put("id", idNum) }) ?: return@withContext null
        data["books"].arr()?.firstOrNull().obj()?.get("slug").str()
    }

    private suspend fun searchBookIdsAndDocs(
        token: String,
        query: String,
        limit: Int = 10
    ): Pair<List<Int>, List<SearchResultItem>> {
        val cleanQ = query.trim()
        if (token.isBlank() || cleanQ.isBlank()) return emptyList<Int>() to emptyList()
        val perPage = limit.coerceIn(1, 25)
        val vars = buildJsonObject {
            put("q", cleanQ)
            put("perPage", perPage)
        }
        val gql = """
            query SearchBooks(${'$'}q: String!, ${'$'}perPage: Int!) {
              search(query: ${'$'}q, query_type: "Book", per_page: ${'$'}perPage, page: 1) {
                ids
                results
              }
            }
        """.trimIndent()
        var data = executeGraphQl(token, gql, vars)
        if (data?.get("search").obj() == null || !lastError.isNullOrBlank()) {
            val fallbackGql = """
                query SearchBooksResults(${'$'}q: String!, ${'$'}perPage: Int!) {
                  search(query: ${'$'}q, query_type: "Book", per_page: ${'$'}perPage, page: 1) {
                    results
                  }
                }
            """.trimIndent()
            data = executeGraphQl(token, fallbackGql, vars)
        }
        val searchObj = data?.get("search").obj() ?: return emptyList<Int>() to emptyList()
        val ids = searchObj["ids"].arr()
            ?.mapNotNull { it.intVal() ?: it.str()?.toIntOrNull() }
            .orEmpty()
        val resultsRaw = searchObj["results"]
        val resultsObj = resultsRaw.obj()
            ?: resultsRaw.str()?.let { rawStr ->
                runCatching { json.parseToJsonElement(rawStr).obj() }.getOrNull()
            }
        val hits = resultsObj?.get("hits").arr().orEmpty()
        val parsedItems = hits.mapNotNull { hit ->
            val doc = hit.obj()?.get("document").obj() ?: hit.obj() ?: return@mapNotNull null
            val id = doc["id"].str() ?: doc["id"].intVal()?.toString() ?: return@mapNotNull null
            val title = doc["title"].str() ?: return@mapNotNull null
            val cover = doc["image"].obj()?.get("url").str()
                ?: doc["image"].str()
                ?: doc["cached_image"].obj()?.get("url").str()
                ?: ""
            val author = doc["author_names"].arr()
                ?.mapNotNull { it.str() }
                ?.distinct()
                ?.joinToString(", ")
                ?.takeIf { it.isNotBlank() }
                ?: doc["contributions"].arr()?.mapNotNull {
                    it.obj()?.get("author").obj()?.get("name").str()
                }?.distinct()?.joinToString(", ")?.takeIf { it.isNotBlank() }
            val rating5 = doc["rating"].floatVal()
            val pages = doc["pages"].intVal()
            val releaseYear = doc["release_year"].str() ?: doc["release_year"].intVal()?.toString()
            SearchResultItem(
                title = title,
                synopsis = doc["description"].str(),
                coverUrl = LosslessCoverMapper.toLosslessUrl(cover),
                mediaType = MediaType.BOOK,
                releaseYear = releaseYear,
                communityScore = rating5?.let { (it * 2f).coerceIn(0f, 10f) },
                sourceProvider = "Hardcover",
                hardcoverId = id,
                bookAuthor = author,
                totalProgress = pages?.toDouble()
            )
        }
        return ids to parsedItems
    }

    suspend fun searchBooks(token: String, query: String, limit: Int = 10): List<SearchResultItem> = withContext(Dispatchers.IO) {
        if (token.isBlank() || query.isBlank()) return@withContext emptyList()
        val (ids, docItems) = searchBookIdsAndDocs(token, query, limit)
        if (docItems.isNotEmpty()) return@withContext docItems.take(limit)
        if (ids.isEmpty()) return@withContext emptyList()
        val hydrateGql = """
            query HydrateSearchBooks(${'$'}ids: [Int!]!) {
              books(where: {id: {_in: ${'$'}ids}}) {
                id
                title
                slug
                pages
                release_year
                rating
                description
                image { url }
                contributions(limit: 2) { author { name } }
              }
            }
        """.trimIndent()
        val vars = buildJsonObject {
            put("ids", buildJsonArray { ids.forEach { add(it) } })
        }
        val data = executeGraphQl(token, hydrateGql, vars) ?: return@withContext emptyList()
        val arr = data["books"].arr() ?: return@withContext emptyList()
        val orderMap = ids.withIndex().associate { (idx, id) -> id to idx }
        arr.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val id = o["id"].str() ?: o["id"].intVal()?.toString() ?: return@mapNotNull null
            val title = o["title"].str() ?: return@mapNotNull null
            val cover = o["image"].obj()?.get("url").str().orEmpty()
            val author = o["contributions"].arr()?.mapNotNull {
                it.obj()?.get("author").obj()?.get("name").str()
            }?.distinct()?.joinToString(", ")
            val rating5 = o["rating"].floatVal()
            SearchResultItem(
                title = title,
                synopsis = o["description"].str(),
                coverUrl = LosslessCoverMapper.toLosslessUrl(cover),
                mediaType = MediaType.BOOK,
                releaseYear = o["release_year"].str(),
                communityScore = rating5?.let { (it * 2f).coerceIn(0f, 10f) },
                sourceProvider = "Hardcover",
                hardcoverId = id,
                bookAuthor = author,
                totalProgress = o["pages"].intVal()?.toDouble()
            )
        }.sortedBy { item -> item.hardcoverId?.toIntOrNull()?.let { orderMap[it] } ?: Int.MAX_VALUE }
            .take(limit)
    }

    suspend fun fetchBookDetails(
        token: String,
        hardcoverId: String?,
        title: String,
        author: String? = null
    ): HardcoverBookDetails? = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext null
        val idNum = hardcoverId?.trim()?.toIntOrNull()
        val arr = if (idNum != null) {
            val gql = """
                query BookById(${'$'}id: Int!) {
                  books(where: {id: {_eq: ${'$'}id}}, limit: 1) {
                    id title slug pages audio_seconds release_year rating ratings_count description
                    image { url }
                    editions(limit: 12) { image { url } }
                    contributions(limit: 3) { author { name } }
                    book_series(limit: 1) { position series { name books_count } }
                    cached_tags
                  }
                }
            """.trimIndent()
            val vars = buildJsonObject { put("id", idNum) }
            val data = executeGraphQl(token, gql, vars) ?: return@withContext null
            data["books"].arr().orEmpty()
        } else {
            val cleanTitle = title.trim()
            if (cleanTitle.isBlank()) return@withContext null
            val primaryAuthor = author?.split(",")?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            val firstQuery = if (primaryAuthor != null) "$cleanTitle $primaryAuthor" else cleanTitle
            val (firstIds, firstDocs) = searchBookIdsAndDocs(token, firstQuery, limit = 5)
            var candidateIds = firstIds.ifEmpty {
                firstDocs.mapNotNull { it.hardcoverId?.toIntOrNull() }
            }.distinct().take(5)
            if (candidateIds.isEmpty() && primaryAuthor != null) {
                val (fallbackIds, fallbackDocs) = searchBookIdsAndDocs(token, cleanTitle, limit = 5)
                candidateIds = fallbackIds.ifEmpty {
                    fallbackDocs.mapNotNull { it.hardcoverId?.toIntOrNull() }
                }.distinct().take(5)
            }
            if (candidateIds.isEmpty()) return@withContext null
            val gql = """
                query BooksByIds(${'$'}ids: [Int!]!) {
                  books(where: {id: {_in: ${'$'}ids}}) {
                    id title slug pages audio_seconds release_year rating ratings_count description
                    image { url }
                    editions(limit: 12) { image { url } }
                    contributions(limit: 3) { author { name } }
                    book_series(limit: 1) { position series { name books_count } }
                    cached_tags
                  }
                }
            """.trimIndent()
            val vars = buildJsonObject {
                put("ids", buildJsonArray { candidateIds.forEach { add(it) } })
            }
            val data = executeGraphQl(token, gql, vars) ?: return@withContext null
            val orderMap = candidateIds.withIndex().associate { (idx, id) -> id to idx }
            data["books"].arr().orEmpty()
                .sortedBy { el ->
                    el.obj()?.get("id")?.let { it.intVal() ?: it.str()?.toIntOrNull() }?.let { orderMap[it] }
                        ?: Int.MAX_VALUE
                }
        }
        if (arr.isEmpty()) return@withContext null
        val match = if (idNum != null || author.isNullOrBlank()) {
            arr.firstOrNull().obj()
        } else {
            arr.firstOrNull { el ->
                val contribs = el.obj()?.get("contributions").arr().orEmpty()
                contribs.any { c ->
                    val name = c.obj()?.get("author").obj()?.get("name").str().orEmpty()
                    name.contains(author.split(",").first().trim(), ignoreCase = true)
                }
            }.obj() ?: arr.firstOrNull().obj()
        } ?: return@withContext null

        val resolvedId = match["id"].str() ?: return@withContext null
        val resolvedTitle = match["title"].str() ?: title
        val authors = match["contributions"].arr()?.mapNotNull {
            it.obj()?.get("author").obj()?.get("name").str()
        }?.distinct()?.joinToString(", ")?.takeIf { it.isNotBlank() }

        val seriesEntry = match["book_series"].arr()?.firstOrNull().obj()
        val seriesObj = seriesEntry?.get("series").obj()

        val moods = mutableListOf<String>()
        val genres = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val cachedTags = match["cached_tags"].obj()
        cachedTags?.get("Mood")?.arr()?.forEach { t ->
            t.obj()?.get("tag").str()?.let { moods.add(it) }
        }
        cachedTags?.get("Genre")?.arr()?.forEach { t ->
            t.obj()?.get("tag").str()?.let { genres.add(it) }
        }
        cachedTags?.get("Content Warning")?.arr()?.forEach { t ->
            t.obj()?.get("tag").str()?.let { warnings.add(it) }
        }

        val editionCovers = match["editions"].arr()?.mapNotNull { ed ->
            ed.obj()?.get("image")?.obj()?.get("url").str()?.takeIf { it.isNotBlank() }
        }?.distinct().orEmpty()

        HardcoverBookDetails(
            hardcoverId = resolvedId,
            title = resolvedTitle,
            slug = match["slug"].str(),
            description = match["description"].str(),
            coverUrl = match["image"].obj()?.get("url").str(),
            releaseYear = match["release_year"].str(),
            pages = match["pages"].intVal(),
            audioSeconds = match["audio_seconds"].intVal(),
            rating5 = match["rating"].floatVal(),
            ratingsCount = match["ratings_count"].intVal(),
            authorName = authors,
            seriesName = seriesObj?.get("name").str(),
            seriesPosition = seriesEntry?.get("position").str(),
            seriesBooksCount = seriesObj?.get("books_count").intVal(),
            moods = moods.distinct().take(10),
            genres = genres.distinct().take(10),
            contentWarnings = warnings.distinct().take(6),
            editionCoverUrls = editionCovers
        )
    }

    suspend fun pullUserBooks(token: String): List<HardcoverUserBookRecord> = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext emptyList()
        val gqlWithEdition = """
            query UserLibrary {
              me {
                user_books(limit: 200) {
                  status_id
                  rating
                  edition {
                    id
                    pages
                    isbn_13
                  }
                  book {
                    id
                    title
                    pages
                    release_year
                    image { url }
                    contributions(limit: 2) { author { name } }
                  }
                  user_book_reads(limit: 1, order_by: {started_at: desc}) {
                    progress_pages
                  }
                }
              }
            }
        """.trimIndent()
        val gqlFallback = """
            query UserLibraryBasic {
              me {
                user_books(limit: 200) {
                  status_id
                  rating
                  book {
                    id
                    title
                    pages
                    release_year
                    image { url }
                    contributions(limit: 2) { author { name } }
                  }
                  user_book_reads(limit: 1, order_by: {started_at: desc}) {
                    progress_pages
                  }
                }
              }
            }
        """.trimIndent()
        var data = executeGraphQl(token, gqlWithEdition)
        if (data == null || !lastError.isNullOrBlank()) {
            data = executeGraphQl(token, gqlFallback)
        }
        val meObj = data?.get("me")?.arr()?.firstOrNull().obj() ?: data?.get("me")?.obj() ?: return@withContext emptyList()
        val uBooks = meObj["user_books"].arr() ?: return@withContext emptyList()
        uBooks.mapNotNull { el ->
            val ub = el.obj() ?: return@mapNotNull null
            val b = ub["book"].obj() ?: return@mapNotNull null
            val hcId = b["id"].str() ?: return@mapNotNull null
            val title = b["title"].str() ?: return@mapNotNull null
            val author = b["contributions"].arr()?.mapNotNull {
                it.obj()?.get("author").obj()?.get("name").str()
            }?.distinct()?.joinToString(", ")
            val statusId = ub["status_id"].intVal() ?: 1
            val status = when (statusId) {
                2 -> TrackingStatus.IN_PROGRESS
                3 -> TrackingStatus.COMPLETED
                4 -> TrackingStatus.ON_HOLD
                5 -> TrackingStatus.DROPPED
                else -> TrackingStatus.PLAN_TO_TRACK
            }
            val edObj = ub["edition"].obj()
            val edPages = edObj?.get("pages").intVal()?.takeIf { it > 0 } ?: b["pages"].intVal()
            val edIsbn13 = edObj?.get("isbn_13").str()
            val curPage = ub["user_book_reads"].arr()?.firstOrNull().obj()?.get("progress_pages")?.intVal()?.toDouble() ?: 0.0
            val rating5 = ub["rating"].floatVal()
            HardcoverUserBookRecord(
                hardcoverId = hcId,
                title = title,
                author = author,
                coverUrl = b["image"].obj()?.get("url").str(),
                releaseYear = b["release_year"].str(),
                pages = edPages,
                isbn13 = edIsbn13,
                status = status,
                userRating10 = rating5?.let { (it * 2f).coerceIn(1f, 10f) },
                currentPage = curPage
            )
        }
    }

    private suspend fun resolveBestEditionId(
        token: String,
        bookIdInt: Int,
        totalPages: Int?,
        isbn13: String?
    ): Int? {
        val cleanIsbn = isbn13?.uppercase()?.filter { it.isDigit() || it == 'X' }?.takeIf { it.isNotBlank() }
        val targetPages = totalPages?.takeIf { it > 0 }
        if (cleanIsbn == null && targetPages == null) return null
        val gql = """
            query BookEditions(${'$'}bookId: Int!) {
              editions(where: {book_id: {_eq: ${'$'}bookId}}, limit: 50) {
                id
                pages
                isbn_13
                isbn_10
              }
            }
        """.trimIndent()
        val data = executeGraphQl(token, gql, buildJsonObject { put("bookId", bookIdInt) }) ?: return null
        val editions = data["editions"].arr() ?: return null
        if (editions.isEmpty()) return null

        if (cleanIsbn != null) {
            editions.firstNotNullOfOrNull { el ->
                val ed = el.obj() ?: return@firstNotNullOfOrNull null
                val edId = ed["id"].intVal() ?: return@firstNotNullOfOrNull null
                val i13 = ed["isbn_13"].str()?.uppercase()?.filter { it.isDigit() || it == 'X' }
                val i10 = ed["isbn_10"].str()?.uppercase()?.filter { it.isDigit() || it == 'X' }
                if (i13 == cleanIsbn || i10 == cleanIsbn) edId else null
            }?.let { return it }
        }

        if (targetPages != null) {
            editions.firstNotNullOfOrNull { el ->
                val ed = el.obj() ?: return@firstNotNullOfOrNull null
                val edId = ed["id"].intVal() ?: return@firstNotNullOfOrNull null
                val pages = ed["pages"].intVal() ?: return@firstNotNullOfOrNull null
                if (pages == targetPages) edId else null
            }?.let { return it }

            var closestId: Int? = null
            var closestDiff = Int.MAX_VALUE
            for (el in editions) {
                val ed = el.obj() ?: continue
                val edId = ed["id"].intVal() ?: continue
                val pages = ed["pages"].intVal()?.takeIf { it > 0 } ?: continue
                val diff = abs(pages - targetPages)
                if (diff <= 10 && diff < closestDiff) {
                    closestDiff = diff
                    closestId = edId
                }
            }
            if (closestId != null) return closestId
        }
        return null
    }

    suspend fun syncBookStatus(
        token: String,
        hardcoverId: String,
        status: TrackingStatus,
        rating10: Float?,
        currentPage: Int? = null,
        reviewNote: String? = null,
        isPrivate: Boolean = false,
        totalPages: Int? = null,
        isbn13: String? = null
    ): Boolean = syncBookStatusDetailed(
        token = token,
        hardcoverId = hardcoverId,
        status = status,
        rating10 = rating10,
        currentPage = currentPage,
        reviewNote = reviewNote,
        isPrivate = isPrivate,
        totalPages = totalPages,
        isbn13 = isbn13
    ).first

    suspend fun syncBookStatusDetailed(
        token: String,
        hardcoverId: String,
        status: TrackingStatus,
        rating10: Float?,
        currentPage: Int? = null,
        reviewNote: String? = null,
        isPrivate: Boolean = false,
        totalPages: Int? = null,
        isbn13: String? = null
    ): Pair<Boolean, Int?> = withContext(Dispatchers.IO) {
        val bookIdInt = hardcoverId.trim().toIntOrNull() ?: return@withContext false to null
        val statusId = when (status) {
            TrackingStatus.PLAN_TO_TRACK -> 1
            TrackingStatus.IN_PROGRESS -> 2
            TrackingStatus.COMPLETED -> 3
            TrackingStatus.ON_HOLD -> 4
            TrackingStatus.DROPPED -> 5
            else -> 2
        }
        val cleanNote = reviewNote?.trim()?.takeIf { it.isNotBlank() }
        val matchedEditionId = resolveBestEditionId(token, bookIdInt, totalPages, isbn13)
        // Hardcover strictly uses 0.5-star increments (0.5..5.0); e.g. 9.1/10 -> 4.5★
        val rating5: Float? = rating10?.takeIf { it > 0f }?.let { raw ->
            (kotlin.math.round((raw / 2f) * 2f) / 2f).coerceIn(0.5f, 5.0f)
        }

        val declParts = mutableListOf("${'$'}bookId: Int!", "${'$'}statusId: Int!")
        val objParts = mutableListOf("book_id: ${'$'}bookId", "status_id: ${'$'}statusId")
        if (rating5 != null) {
            declParts.add("${'$'}rating: numeric")
            objParts.add("rating: ${'$'}rating")
        }
        if (cleanNote != null) {
            declParts.add("${'$'}review: String")
            objParts.add("review_raw: ${'$'}review")
        }
        if (matchedEditionId != null) {
            declParts.add("${'$'}editionId: Int")
            objParts.add("edition_id: ${'$'}editionId")
        }
        objParts.add("privacy_setting_id: ${if (isPrivate) 3 else 1}")
        val gql = """
            mutation UpdateBook(${declParts.joinToString(", ")}) {
              insert_user_book(object: {${objParts.joinToString(", ")}}) {
                id
                user_book {
                  id
                }
              }
            }
        """.trimIndent()
        val vars = buildJsonObject {
            put("bookId", bookIdInt)
            put("statusId", statusId)
            if (rating5 != null) {
                put("rating", rating5)
            }
            if (cleanNote != null) {
                put("review", cleanNote)
            }
            if (matchedEditionId != null) {
                put("editionId", matchedEditionId)
            }
        }
        suspend fun applyExplicitRatingUpdate(userBookId: Int?) {
            if (userBookId == null || rating5 == null) return
            val updateGql = """
                mutation UpdateUserBookRating(${'$'}id: Int!, ${'$'}statusId: Int!, ${'$'}rating: numeric) {
                  update_user_book(id: ${'$'}id, object: {status_id: ${'$'}statusId, rating: ${'$'}rating}) {
                    id
                  }
                }
            """.trimIndent()
            val updateVars = buildJsonObject {
                put("id", userBookId)
                put("statusId", statusId)
                put("rating", rating5)
            }
            runCatching { executeGraphQl(token, updateGql, updateVars) }
        }

        val data = executeGraphQl(token, gql, vars)
        if (data == null || !lastError.isNullOrBlank()) {
            // Retry simpler insert_user_book signature if review_raw/privacy fields differ in schema
            suspend fun runBasic(includeEdition: Boolean): JsonObject? {
                val bDecl = mutableListOf("${'$'}bookId: Int!", "${'$'}statusId: Int!")
                val bObj = mutableListOf("book_id: ${'$'}bookId", "status_id: ${'$'}statusId")
                if (rating5 != null) {
                    bDecl.add("${'$'}rating: numeric")
                    bObj.add("rating: ${'$'}rating")
                }
                if (includeEdition && matchedEditionId != null) {
                    bDecl.add("${'$'}editionId: Int")
                    bObj.add("edition_id: ${'$'}editionId")
                }
                val fallbackGql = """
                    mutation UpdateBookBasic(${bDecl.joinToString(", ")}) {
                      insert_user_book(object: {${bObj.joinToString(", ")}}) {
                        id
                        user_book {
                          id
                        }
                      }
                    }
                """.trimIndent()
                val fallbackVars = buildJsonObject {
                    put("bookId", bookIdInt)
                    put("statusId", statusId)
                    if (rating5 != null) {
                        put("rating", rating5)
                    }
                    if (includeEdition && matchedEditionId != null) {
                        put("editionId", matchedEditionId)
                    }
                }
                return executeGraphQl(token, fallbackGql, fallbackVars)
            }
            var retryData = runBasic(includeEdition = matchedEditionId != null)
            if ((retryData == null || !lastError.isNullOrBlank()) && matchedEditionId != null) {
                retryData = runBasic(includeEdition = false)
            }
            val insertedRetry = retryData?.get("insert_user_book").obj()
            val userBookId = insertedRetry?.get("user_book").obj()?.get("id").intVal()
                ?: insertedRetry?.get("id").intVal()
            applyExplicitRatingUpdate(userBookId)
            if (userBookId != null && currentPage != null && currentPage > 0) {
                syncReadProgress(token, userBookId, currentPage, matchedEditionId)
            }
            return@withContext (retryData != null && lastError.isNullOrBlank()) to lastHttpCode
        }
        val inserted = data["insert_user_book"].obj()
        val userBookId = inserted?.get("user_book").obj()?.get("id").intVal()
            ?: inserted?.get("id").intVal()
        applyExplicitRatingUpdate(userBookId)
        if (userBookId != null && currentPage != null && currentPage > 0) {
            syncReadProgress(token, userBookId, currentPage, matchedEditionId)
        }
        true to lastHttpCode
    }

    private suspend fun syncReadProgress(
        token: String,
        userBookId: Int,
        pagesRead: Int,
        editionId: Int? = null
    ) {
        val safePages = pagesRead.coerceAtLeast(0)
        val latestGql = """
            query LatestRead(${'$'}ubId: Int!) {
              user_book_reads(where: {user_book_id: {_eq: ${'$'}ubId}}, order_by: {id: desc}, limit: 1) {
                id
                edition_id
                started_at
              }
            }
        """.trimIndent()
        val latestData = executeGraphQl(token, latestGql, buildJsonObject { put("ubId", userBookId) })
        val latestRead = latestData?.get("user_book_reads")?.arr()?.firstOrNull().obj()
        val readId = latestRead?.get("id").intVal()
        val existingEditionId = latestRead?.get("edition_id").intVal()
        val existingStartedAt = latestRead?.get("started_at").str()

        if (readId != null) {
            val effEditionId = editionId ?: existingEditionId
            suspend fun runUpdateRead(includeEdition: Boolean): JsonObject? {
                val uDecl = mutableListOf("${'$'}id: Int!", "${'$'}pages: Int!")
                val uObj = mutableListOf("progress_pages: ${'$'}pages")
                if (includeEdition && effEditionId != null) {
                    uDecl.add("${'$'}editionId: Int")
                    uObj.add("edition_id: ${'$'}editionId")
                }
                if (existingStartedAt != null) {
                    uDecl.add("${'$'}startedAt: date")
                    uObj.add("started_at: ${'$'}startedAt")
                }
                val uGql = """
                    mutation UpdateRead(${uDecl.joinToString(", ")}) {
                      update_user_book_read(id: ${'$'}id, object: {${uObj.joinToString(", ")}}) {
                        id
                      }
                    }
                """.trimIndent()
                val uVars = buildJsonObject {
                    put("id", readId)
                    put("pages", safePages)
                    if (includeEdition && effEditionId != null) {
                        put("editionId", effEditionId)
                    }
                    if (existingStartedAt != null) {
                        put("startedAt", existingStartedAt)
                    }
                }
                return executeGraphQl(token, uGql, uVars)
            }
            var updateRes = runUpdateRead(includeEdition = effEditionId != null)
            if ((updateRes == null || !lastError.isNullOrBlank()) && effEditionId != null) {
                updateRes = runUpdateRead(includeEdition = false)
            }
            if (updateRes != null && lastError.isNullOrBlank()) return
        }

        suspend fun runInsertRead(includeEdition: Boolean): JsonObject? {
            val iDecl = mutableListOf("${'$'}ubId: Int!", "${'$'}pages: Int!")
            val iObj = mutableListOf("progress_pages: ${'$'}pages")
            if (includeEdition && editionId != null) {
                iDecl.add("${'$'}editionId: Int")
                iObj.add("edition_id: ${'$'}editionId")
            }
            val iGql = """
                mutation UpsertRead(${iDecl.joinToString(", ")}) {
                  insert_user_book_read(user_book_id: ${'$'}ubId, user_book_read: {${iObj.joinToString(", ")}}) {
                    id
                  }
                }
            """.trimIndent()
            val iVars = buildJsonObject {
                put("ubId", userBookId)
                put("pages", safePages)
                if (includeEdition && editionId != null) {
                    put("editionId", editionId)
                }
            }
            return executeGraphQl(token, iGql, iVars)
        }
        val insRes = runInsertRead(includeEdition = editionId != null)
        if ((insRes == null || !lastError.isNullOrBlank()) && editionId != null) {
            runInsertRead(includeEdition = false)
        }
    }

    suspend fun fetchUserBookEntry(token: String, hardcoverId: String): HardcoverUserBookRecord? = withContext(Dispatchers.IO) {
        val bookIdInt = hardcoverId.trim().toIntOrNull() ?: return@withContext null
        val gqlWithEdition = """
            query SingleUserBook(${'$'}bookId: Int!) {
              me {
                user_books(where: {book_id: {_eq: ${'$'}bookId}}, limit: 1) {
                  status_id
                  rating
                  review_raw
                  edition {
                    id
                    pages
                    isbn_13
                  }
                  book {
                    id
                    title
                    pages
                    release_year
                    image { url }
                    contributions(limit: 2) { author { name } }
                  }
                  user_book_reads(limit: 1, order_by: {started_at: desc}) {
                    progress_pages
                  }
                }
              }
            }
        """.trimIndent()
        val gqlFallback = """
            query SingleUserBookBasic(${'$'}bookId: Int!) {
              me {
                user_books(where: {book_id: {_eq: ${'$'}bookId}}, limit: 1) {
                  status_id
                  rating
                  review_raw
                  book {
                    id
                    title
                    pages
                    release_year
                    image { url }
                    contributions(limit: 2) { author { name } }
                  }
                  user_book_reads(limit: 1, order_by: {started_at: desc}) {
                    progress_pages
                  }
                }
              }
            }
        """.trimIndent()
        val vars = buildJsonObject { put("bookId", bookIdInt) }
        var data = executeGraphQl(token, gqlWithEdition, vars)
        if (data == null || !lastError.isNullOrBlank()) {
            data = executeGraphQl(token, gqlFallback, vars)
        }
        val meObj = data?.get("me")?.arr()?.firstOrNull().obj() ?: data?.get("me")?.obj() ?: return@withContext null
        val ub = meObj["user_books"].arr()?.firstOrNull().obj() ?: return@withContext null
        val b = ub["book"].obj() ?: return@withContext null
        val hcId = b["id"].str() ?: hardcoverId
        val title = b["title"].str() ?: return@withContext null
        val author = b["contributions"].arr()?.mapNotNull {
            it.obj()?.get("author").obj()?.get("name").str()
        }?.distinct()?.joinToString(", ")
        val statusId = ub["status_id"].intVal() ?: 1
        val status = when (statusId) {
            2 -> TrackingStatus.IN_PROGRESS
            3 -> TrackingStatus.COMPLETED
            4 -> TrackingStatus.ON_HOLD
            5 -> TrackingStatus.DROPPED
            else -> TrackingStatus.PLAN_TO_TRACK
        }
        val edObj = ub["edition"].obj()
        val edPages = edObj?.get("pages").intVal()?.takeIf { it > 0 } ?: b["pages"].intVal()
        val edIsbn13 = edObj?.get("isbn_13").str()
        val curPage = ub["user_book_reads"].arr()?.firstOrNull().obj()?.get("progress_pages")?.intVal()?.toDouble() ?: 0.0
        val rating5 = ub["rating"].floatVal()
        HardcoverUserBookRecord(
            hardcoverId = hcId,
            title = title,
            author = author,
            coverUrl = b["image"].obj()?.get("url").str(),
            releaseYear = b["release_year"].str(),
            pages = edPages,
            isbn13 = edIsbn13,
            status = status,
            userRating10 = rating5?.let { (it * 2f).coerceIn(1f, 10f) },
            currentPage = curPage
        )
    }

    suspend fun deleteUserBook(token: String, hardcoverId: String): Pair<Boolean, Int?> = withContext(Dispatchers.IO) {
        val bookIdInt = hardcoverId.trim().toIntOrNull() ?: return@withContext false to null
        val findGql = """
            query FindUb(${'$'}bookId: Int!) {
              me {
                user_books(where: {book_id: {_eq: ${'$'}bookId}}, limit: 1) { id }
              }
            }
        """.trimIndent()
        val findData = executeGraphQl(token, findGql, buildJsonObject { put("bookId", bookIdInt) })
            ?: return@withContext false to lastHttpCode
        val meObj = findData["me"].arr()?.firstOrNull().obj() ?: findData["me"].obj()
        val ubId = meObj?.get("user_books").arr()?.firstOrNull().obj()?.get("id").intVal()
            ?: return@withContext true to lastHttpCode
        val delGql = """
            mutation DeleteUserBook(${'$'}id: Int!) {
              delete_user_book(id: ${'$'}id) { id }
            }
        """.trimIndent()
        val delRes = executeGraphQl(token, delGql, buildJsonObject { put("id", ubId) })
        (delRes != null && lastError.isNullOrBlank()) to lastHttpCode
    }

    suspend fun fetchUpcomingBooks(token: String, startDateIso: String, endDateIso: String): List<SearchResultItem> = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext emptyList()
        val gql = """
            query UpcomingBooks(${'$'}start: date!, ${'$'}end: date!) {
              books(where: {release_date: {_gte: ${'$'}start, _lte: ${'$'}end}}, limit: 20, order_by: {users_count: desc}) {
                id
                title
                pages
                release_date
                rating
                image { url }
                contributions(limit: 2) { author { name } }
              }
            }
        """.trimIndent()
        val vars = buildJsonObject {
            put("start", startDateIso)
            put("end", endDateIso)
        }
        val data = executeGraphQl(token, gql, vars) ?: return@withContext emptyList()
        val arr = data["books"].arr() ?: return@withContext emptyList()
        arr.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val id = o["id"].str() ?: return@mapNotNull null
            val title = o["title"].str() ?: return@mapNotNull null
            val cover = o["image"].obj()?.get("url").str().orEmpty()
            val author = o["contributions"].arr()?.mapNotNull {
                it.obj()?.get("author").obj()?.get("name").str()
            }?.distinct()?.joinToString(", ")
            SearchResultItem(
                title = title,
                coverUrl = LosslessCoverMapper.toLosslessUrl(cover),
                mediaType = MediaType.BOOK,
                releaseYear = o["release_date"].str(),
                communityScore = o["rating"].floatVal()?.let { (it * 2f).coerceIn(0f, 10f) },
                sourceProvider = "Hardcover",
                hardcoverId = id,
                bookAuthor = author,
                totalProgress = o["pages"].intVal()?.toDouble()
            )
        }
    }
}
