package com.omnitrack.app.data.search

import androidx.compose.runtime.Immutable
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.network.NetworkPacer
import com.omnitrack.app.data.sync.TrackerAccountVerifier
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

// Split from OmniSearchRepository.kt (pure move, no behaviour change). See review packet.

internal suspend fun OmniSearchRepository.resolveMangaUpdatesNativeAliases(query: String): List<String> = withContext(Dispatchers.IO) {
    val key = query.trim().lowercase()
    OmniSearchRepository.mangaUpdatesAliasCache[key]?.let { return@withContext it }
    val cjkRegex = Regex("[\\u3040-\\u30FF\\u4E00-\\u9FFF\\uAC00-\\uD7AF]")
    val found = mutableListOf<String>()
    try {
        val payload = buildJsonObject {
            put("search", query)
            put("perpage", 3)
        }
        val searchReq = Request.Builder()
            .url("https://api.mangaupdates.com/v1/series/search")
            .header("User-Agent", "OmniTrack/1.0")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val seriesIds = NetworkPacer.withGeneralPacing {
            client.newCall(searchReq).execute().use { resp ->
                if (!resp.isSuccessful) return@withGeneralPacing emptyList()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty())
                    .jsonObject["results"]?.jsonArray ?: return@withGeneralPacing emptyList()
                arr.take(2).mapNotNull { el ->
                    el.jsonObject["record"]?.jsonObject?.get("series_id")?.jsonPrimitive?.contentOrNull
                }
            }
        }
        for (sid in seriesIds) {
            val detailReq = Request.Builder()
                .url("https://api.mangaupdates.com/v1/series/$sid")
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            NetworkPacer.withGeneralPacing {
                client.newCall(detailReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@withGeneralPacing
                    val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val assoc = obj["associated"]?.jsonArray.orEmpty()
                    for (entry in assoc) {
                        val t = entry.jsonObject["title"].cleanString() ?: continue
                        if (cjkRegex.containsMatchIn(t)) {
                            found.add(t)
                        }
                    }
                }
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
    }
    val distinct = found.distinct().take(3)
    OmniSearchRepository.mangaUpdatesAliasCache[key] = distinct
    distinct
}

internal suspend fun OmniSearchRepository.searchSyosetu(query: String): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    try {
        val jpQuery = if (Regex("[\\u3040-\\u30FF\\u4E00-\\u9FFF]").containsMatchIn(query)) {
            query
        } else {
            resolveWikidataAliases(query).firstOrNull { it.second == "JP" }?.first ?: return@withGeneralPacing emptyList()
        }
        val encoded = URLEncoder.encode(jpQuery, "UTF-8")
        val request = Request.Builder()
            .url("https://api.syosetu.com/novelapi/api/?out=json&lim=4&word=$encoded")
            .header("User-Agent", "OmniTrack/1.0")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withGeneralPacing emptyList()
            val body = response.body?.string() ?: return@withGeneralPacing emptyList()
            val arr = json.parseToJsonElement(body).jsonArray
            if (arr.size <= 1) return@withGeneralPacing emptyList()
            arr.drop(1).mapNotNull { node ->
                val obj = node.jsonObject
                val title = obj["title"].cleanString() ?: return@mapNotNull null
                val chapters = obj["general_all_no"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                val writer = obj["writer"].cleanString()
                val story = OmniSearchRepository.cleanSynopsis(obj["story"].cleanString())
                val year = obj["general_firstup"].cleanString()?.take(4)
                SearchResultItem(
                    title = if (jpQuery != query) "$query (Web Novel)" else title,
                    nativeTitle = title,
                    synopsis = if (!writer.isNullOrBlank()) "By $writer\n\n${story.orEmpty()}" else story,
                    coverUrl = "",
                    mediaType = MediaType.NOVEL,
                    releaseYear = year,
                    totalProgress = chapters,
                    originCountry = "JP",
                    platform = "WEB_NOVEL",
                    sourceProvider = "Syosetu"
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchRanobeDb(query: String): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://ranobedb.org/api/v0/series?q=$encoded&limit=8"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "OmniTrack/1.0 (Android)")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withGeneralPacing emptyList()
            val body = response.body?.string() ?: return@withGeneralPacing emptyList()
            val root = json.parseToJsonElement(body).jsonObject
            val series = root["series"]?.jsonArray ?: return@withGeneralPacing emptyList()

            series.mapNotNull { node ->
                val obj = node as? JsonObject ?: return@mapNotNull null
                val title = obj["title"]?.cleanString()
                    ?: obj["title_orig"]?.cleanString()
                    ?: return@mapNotNull null
                val nativeTitle = obj["title_orig"]?.cleanString()
                val book = obj["book"] as? JsonObject
                val filename = (book?.get("image") as? JsonObject)?.get("filename")?.cleanString()
                val cover = if (filename != null) "https://images.ranobedb.org/$filename" else return@mapNotNull null
                val volCount = (obj["volumes"] as? JsonObject)?.get("count")?.let { it as? JsonPrimitive }?.contentOrNull?.toDoubleOrNull()
                    ?: (obj["c_num_books"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
                val origin = obj["olang"]?.cleanString()?.uppercase() ?: "JP"
                val startDateInt = (obj["c_start_date"] as? JsonPrimitive)?.contentOrNull
                val year = startDateInt?.take(4)?.takeIf { it.length == 4 }

                SearchResultItem(
                    title = title,
                    nativeTitle = if (nativeTitle != title) nativeTitle else null,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(cover),
                    mediaType = MediaType.NOVEL,
                    releaseYear = year,
                    totalProgress = volCount,
                    originCountry = origin,
                    platform = "LIGHT_NOVEL",
                    sourceProvider = "RanobeDB"
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("OmniSearchRepository", "Search exception for $query: ${e.message}")
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchBooks(query: String): List<SearchResultItem> = coroutineScope {
    val hcToken = com.omnitrack.app.data.sync.TrackerTokenManager.cachedHardcoverToken
    val deferreds = listOf(
        async {
            if (hcToken.isNotBlank()) {
                com.omnitrack.app.data.enrichment.HardcoverApiClient(client)
                    .searchBooks(hcToken, query, limit = 8)
            } else emptyList()
        },
        async { searchOpenLibraryBooks(query) },
        async { searchGoodreads(query, MediaType.BOOK) },
        async { searchAppleBooks(query) },
        async { searchAppleAudiobooks(query) },
        async { searchPoetryDbBooks(query) },
        async { searchGoogleBooks(query) }
    )
    deferreds.awaitAll().flatten()
}

internal suspend fun OmniSearchRepository.searchAppleBooks(query: String): List<SearchResultItem> = searchAppleStoreBooks(
    query = query,
    mediaParam = "ebook",
    bookFormat = "EBOOK",
    sourceProvider = "Apple Books",
    limit = 8
)

internal suspend fun OmniSearchRepository.searchAppleAudiobooks(query: String): List<SearchResultItem> = searchAppleStoreBooks(
    query = query,
    mediaParam = "audiobook",
    bookFormat = "AUDIOBOOK",
    sourceProvider = "Apple Audiobooks",
    limit = 15
)

internal suspend fun OmniSearchRepository.searchAppleStoreBooks(
    query: String,
    mediaParam: String,
    bookFormat: String,
    sourceProvider: String,
    limit: Int
): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    try {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "https://itunes.apple.com/search?term=$encoded&media=$mediaParam&limit=$limit"
        val request = Request.Builder().url(url).header("User-Agent", "OmniTrack/1.0").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withGeneralPacing emptyList()
            val body = response.body?.string() ?: return@withGeneralPacing emptyList()
            val results = (json.parseToJsonElement(body) as? JsonObject)
                ?.get("results") as? JsonArray ?: return@withGeneralPacing emptyList()
            results.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val rawTitle = if (mediaParam == "audiobook") {
                    o["collectionName"].cleanString() ?: o["trackName"].cleanString()
                } else {
                    o["trackName"].cleanString() ?: o["collectionName"].cleanString()
                } ?: return@mapNotNull null
                val title = rawTitle.replace(Regex("""\s*\(Unabridged\)\s*$""", RegexOption.IGNORE_CASE), "").trim()
                val rawCov = o["artworkUrl100"].cleanString() ?: o["artworkUrl60"].cleanString() ?: return@mapNotNull null
                val hiResCov = rawCov.replace("100x100bb", "1200x1200bb")
                    .replace("60x60bb", "1200x1200bb")
                    .replace("http://", "https://")
                val author = o["artistName"].cleanString()
                val desc = OmniSearchRepository.cleanSynopsis(o["description"].cleanString())
                val durMins = ((o["collectionTimeMillis"] ?: o["trackTimeMillis"]) as? JsonPrimitive)
                    ?.takeIf { it !is JsonNull }?.contentOrNull?.toLongOrNull()
                    ?.takeIf { it > 60_000L }?.let { (it / 60_000L).toInt() }
                val durLabel = durMins?.let { com.omnitrack.app.data.model.formatBookDuration(it) }
                val synopsisHeader = listOfNotNull(
                    author?.let { if (mediaParam == "audiobook") "Narrated / By $it" else "By $it" },
                    durLabel?.let { "Duration: $it" }
                ).joinToString(" · ").takeIf { it.isNotBlank() }
                val fullSynopsis = listOfNotNull(synopsisHeader, desc).joinToString("\n\n").ifBlank { null }
                val score = (o["averageUserRating"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.floatOrNull?.let { it * 2f }
                SearchResultItem(
                    title = title,
                    synopsis = fullSynopsis,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(hiResCov),
                    mediaType = MediaType.BOOK,
                    releaseYear = o["releaseDate"].cleanString()?.take(4),
                    communityScore = score,
                    bookAuthor = author,
                    bookFormat = bookFormat,
                    sourceProvider = sourceProvider
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchPoetryDbBooks(query: String): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    try {
        val cleanQ = query.trim()
        if (cleanQ.length < 3 || cleanQ.length > 64) return@withGeneralPacing emptyList()
        val encoded = URLEncoder.encode(cleanQ, "UTF-8").replace("+", "%20")
        val request = Request.Builder()
            .url("https://poetrydb.org/title/$encoded/title,author,linecount")
            .header("User-Agent", "OmniTrack/1.0")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withGeneralPacing emptyList()
            val arr = json.parseToJsonElement(response.body?.string().orEmpty()) as? JsonArray
                ?: return@withGeneralPacing emptyList()
            arr.take(4).mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val title = o["title"].cleanString() ?: return@mapNotNull null
                val author = o["author"].cleanString()
                val lineCount = o["linecount"].cleanString()
                SearchResultItem(
                    title = title,
                    synopsis = listOfNotNull(
                        author?.let { "Poem by $it" },
                        lineCount?.let { "$it lines (PoetryDB)" }
                    ).joinToString(" · ").ifBlank { null },
                    coverUrl = "",
                    mediaType = MediaType.BOOK,
                    bookAuthor = author,
                    bookFormat = "PAPERBACK",
                    sourceProvider = "PoetryDB"
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchGoogleBooks(query: String): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    if (com.omnitrack.app.data.network.ApiHostCooldown.isCoolingDown(com.omnitrack.app.data.network.ApiHostCooldown.HOST_GOOGLE_BOOKS)) {
        return@withGeneralPacing emptyList()
    }
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://www.googleapis.com/books/v1/volumes?q=$encoded&maxResults=10"
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            com.omnitrack.app.data.network.ApiHostCooldown.recordIfTransientFailure(
                com.omnitrack.app.data.network.ApiHostCooldown.HOST_GOOGLE_BOOKS,
                response
            )
            if (!response.isSuccessful) return@withGeneralPacing emptyList()
            val body = response.body?.string() ?: return@withGeneralPacing emptyList()
            val root = json.parseToJsonElement(body) as? JsonObject ?: return@withGeneralPacing emptyList()
            val items = root["items"] as? JsonArray ?: return@withGeneralPacing emptyList()

            items.mapNotNull { item ->
                val volumeInfo = (item as? JsonObject)?.get("volumeInfo") as? JsonObject ?: return@mapNotNull null
                val title = volumeInfo["title"].cleanString() ?: return@mapNotNull null
                val authors = (volumeInfo["authors"] as? JsonArray)?.mapNotNull { it.cleanString() }?.joinToString(", ")
                val desc = OmniSearchRepository.cleanSynopsis(volumeInfo["description"].cleanString())
                val date = volumeInfo["publishedDate"].cleanString()
                val year = date?.split("-")?.firstOrNull()?.cleanString()
                val pages = (volumeInfo["pageCount"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.toDoubleOrNull()
                val score = (volumeInfo["averageRating"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.toFloatOrNull()?.let { it * 2f }
                val isbn = (volumeInfo["industryIdentifiers"] as? JsonArray)?.firstNotNullOfOrNull { idEl ->
                    (idEl as? JsonObject)?.get("identifier").cleanString()
                }

                val imageLinks = volumeInfo["imageLinks"] as? JsonObject
                val thumb = imageLinks?.get("extraLarge").cleanString()
                    ?: imageLinks?.get("large").cleanString()
                    ?: imageLinks?.get("medium").cleanString()
                    ?: imageLinks?.get("thumbnail").cleanString()
                    ?: return@mapNotNull null

                val highRes = thumb.replace("http://", "https://").replace(Regex("&zoom=[1-5]"), "&zoom=0")

                SearchResultItem(
                    title = title,
                    synopsis = if (!authors.isNullOrBlank()) "By $authors\n\n${desc.orEmpty()}" else desc,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(highRes),
                    mediaType = MediaType.BOOK,
                    releaseYear = year,
                    communityScore = score,
                    totalProgress = pages,
                    isbn = isbn,
                    bookAuthor = authors,
                    bookFormat = "HARDCOVER",
                    sourceProvider = "Google Books"
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("OmniSearchRepository", "Search exception for $query: ${e.message}")
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchOpenLibraryBooks(query: String): List<SearchResultItem> = NetworkPacer.withOpenLibraryPacing {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val fields = "key,title,author_name,first_publish_year,number_of_pages_median,ratings_average,cover_i,isbn"
        val url = "https://openlibrary.org/search.json?q=$encoded&limit=12&fields=$fields"
        val request = Request.Builder().url(url).header("User-Agent", "OmniTrack/1.0").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withOpenLibraryPacing emptyList()
            val body = response.body?.string() ?: return@withOpenLibraryPacing emptyList()
            val root = json.parseToJsonElement(body) as? JsonObject ?: return@withOpenLibraryPacing emptyList()
            val docs = root["docs"] as? JsonArray ?: return@withOpenLibraryPacing emptyList()

            docs.mapNotNull { node ->
                val obj = node as? JsonObject ?: return@mapNotNull null
                val title = obj["title"].cleanString() ?: return@mapNotNull null
                val coverId = obj["cover_i"].cleanString() ?: return@mapNotNull null
                val coverUrl = "https://covers.openlibrary.org/b/id/$coverId-L.jpg"
                val workId = obj["key"].cleanString()?.substringAfterLast("/")
                val year = obj["first_publish_year"].cleanString()
                val author = (obj["author_name"] as? JsonArray)?.firstOrNull()?.cleanString()
                val pages = (obj["number_of_pages_median"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.toDoubleOrNull()
                val score = (obj["ratings_average"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.floatOrNull?.let { it * 2f }
                val isbn = (obj["isbn"] as? JsonArray)?.firstOrNull()?.cleanString()

                SearchResultItem(
                    title = title,
                    synopsis = author?.let { "By $it" },
                    coverUrl = LosslessCoverMapper.toLosslessUrl(coverUrl),
                    mediaType = MediaType.BOOK,
                    releaseYear = year,
                    communityScore = score,
                    totalProgress = pages,
                    openLibraryId = workId,
                    isbn = isbn,
                    bookAuthor = author,
                    bookFormat = "HARDCOVER",
                    sourceProvider = "OpenLibrary"
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("OmniSearchRepository", "Search exception for $query: ${e.message}")
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchGoodreads(query: String, targetType: MediaType): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    val cleanQ = query.trim()
    if (cleanQ.length < 2) return@withGeneralPacing emptyList()
    val cacheKey = "gr:${targetType.name}:${cleanQ.lowercase()}"
    OmniSearchRepository.providerSearchCache[cacheKey]?.let { return@withGeneralPacing it }
    try {
        val encoded = URLEncoder.encode(cleanQ, "UTF-8")
        val req = Request.Builder()
            .url("https://www.goodreads.com/book/auto_complete?format=json&q=$encoded")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/130.0.0.0 Mobile Safari/537.36")
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withGeneralPacing emptyList()
            val arr = json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonArray
                ?: return@withGeneralPacing emptyList()
            val results = arr.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val rawTitle = o["bookTitleBare"].cleanString() ?: o["title"].cleanString() ?: return@mapNotNull null
                val rawCover = o["imageUrl"].cleanString() ?: return@mapNotNull null
                if (rawCover.contains("nophoto", ignoreCase = true)) return@mapNotNull null
                val hiResCover = rawCover.replace(Regex("""\._(?:S[XY]|U[XY]|CR[\d,]+)\d*_"""), "")
                val author = (o["author"] as? JsonObject)?.get("name").cleanString()
                val rating5 = (o["avgRating"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.toFloatOrNull()
                val score10 = rating5?.takeIf { it > 0f }?.let { (it * 2f).coerceIn(0f, 10f) }
                val pages = (o["numPages"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.toDoubleOrNull()?.takeIf { it > 0.0 }
                val rawDesc = (o["description"] as? JsonObject)?.get("html").cleanString()
                val cleanedDesc = OmniSearchRepository.cleanSynopsis(rawDesc)
                val synopsisHeader = author?.let { "By $it" }
                val fullSynopsis = listOfNotNull(synopsisHeader, cleanedDesc).distinct().joinToString("\n\n").ifBlank { null }
                SearchResultItem(
                    title = rawTitle,
                    synopsis = fullSynopsis,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(hiResCover),
                    mediaType = targetType,
                    communityScore = score10,
                    totalProgress = if (targetType == MediaType.BOOK) pages else null,
                    bookAuthor = author,
                    bookFormat = if (targetType == MediaType.BOOK) "Book" else null,
                    platform = if (targetType == MediaType.NOVEL) "WEB_NOVEL" else null,
                    sourceProvider = "Goodreads"
                )
            }
            if (results.isNotEmpty()) {
                OmniSearchRepository.providerSearchCache[cacheKey] = results
            }
            results
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("OmniSearchRepository", "Goodreads search exception for $cleanQ: ${e.message}")
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.fetchAniListDiscoverShelf(
    cacheKey: String,
    aniType: String,
    sort: String,
    targetType: MediaType,
    formatFilter: String? = null,
    formatNotFilter: String? = null,
    countryOfOrigin: String? = null,
    page: Int = 1
): List<SearchResultItem> {
    val safePage = page.coerceAtLeast(1)
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val pagedCacheKey = "${cacheKey}_${pref.name}_p$safePage"
    OmniSearchRepository.discoverShelfCache[pagedCacheKey]?.takeIf { it.isNotEmpty() }?.let { return it }
    val args = buildList {
        add("type: $aniType")
        add("sort: [$sort]")
        add("isAdult: false")
        formatFilter?.let { add("format: $it") }
        formatNotFilter?.let { add("format_not: $it") }
        countryOfOrigin?.let { add("countryOfOrigin: \"$it\"") }
    }.joinToString(", ")
    val gql = """
        query {
            Page(page: $safePage, perPage: 16) {
                media($args) {
                    id
                    idMal
                    title { romaji english native }
                    coverImage { extraLarge large }
                    bannerImage
                    description(asHtml: false)
                    averageScore
                    startDate { year }
                    episodes
                    chapters
                    volumes
                    countryOfOrigin
                }
            }
        }
    """.trimIndent()
    return NetworkPacer.withAniListSearchPacing {
        try {
            val payload = buildJsonObject { put("query", gql) }
            val req = Request.Builder()
                .url("https://graphql.anilist.co")
                .header("User-Agent", "OmniTrack/1.0 (Android; Linux)")
                .header("Accept", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withAniListSearchPacing emptyList()
                val mediaList = json.parseToJsonElement(resp.body?.string().orEmpty())
                    .jsonObject["data"]?.jsonObject?.get("Page")?.jsonObject?.get("media")?.jsonArray
                    ?: return@withAniListSearchPacing emptyList()
                val parsed = mediaList.mapNotNull { node ->
                    val obj = node.jsonObject
                    val titleObj = obj["title"]?.jsonObject
                    val eng = titleObj?.get("english").cleanString()
                    val rom = titleObj?.get("romaji").cleanString()
                    val nat = titleObj?.get("native").cleanString()
                    val title = when (pref) {
                        com.omnitrack.app.data.preferences.PreferredTitleLanguage.ENGLISH -> eng ?: rom ?: nat
                        com.omnitrack.app.data.preferences.PreferredTitleLanguage.ROMAJI -> rom ?: eng ?: nat
                        com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE -> nat ?: rom ?: eng
                    } ?: return@mapNotNull null
                    val cover = obj["coverImage"]?.jsonObject?.get("extraLarge").cleanString()
                        ?: obj["coverImage"]?.jsonObject?.get("large").cleanString()
                        ?: return@mapNotNull null
                    val banner = obj["bannerImage"].cleanString()
                    val origin = obj["countryOfOrigin"].cleanString()
                    val score = obj["averageScore"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.let { it / 10f }
                    val year = obj["startDate"]?.jsonObject?.get("year").cleanString()
                    val anilistId = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                    val malId = obj["idMal"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                    val totalProgress = when (targetType) {
                        MediaType.ANIME -> obj["episodes"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                        MediaType.NOVEL -> obj["volumes"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                            ?: obj["chapters"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                        else -> obj["chapters"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                    }
                    val novelPlatform = if (targetType == MediaType.NOVEL) {
                        if (origin == null || origin.equals("JP", ignoreCase = true)) "LIGHT_NOVEL" else "WEB_NOVEL"
                    } else null
                    SearchResultItem(
                        title = title,
                        nativeTitle = nat,
                        synopsis = OmniSearchRepository.cleanSynopsis(obj["description"].cleanString()),
                        coverUrl = LosslessCoverMapper.toLosslessUrl(cover),
                        bannerUrl = banner?.let { LosslessCoverMapper.toLosslessUrl(it) },
                        mediaType = targetType,
                        releaseYear = year,
                        communityScore = score,
                        sourceProvider = "AniList",
                        anilistId = anilistId,
                        malId = malId,
                        totalProgress = totalProgress,
                        originCountry = origin,
                        platform = novelPlatform
                    )
                }
                if (parsed.isNotEmpty()) OmniSearchRepository.discoverShelfCache[pagedCacheKey] = parsed
                parsed
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }
}

internal suspend fun OmniSearchRepository.fetchDiscoverAnimeShelvesImpl(shelf: String, page: Int = 1): List<SearchResultItem> = withContext(Dispatchers.IO) {
    val sort = when (shelf.lowercase()) {
        "top_rated" -> "SCORE_DESC"
        "popular" -> "POPULARITY_DESC"
        else -> "TRENDING_DESC"
    }
    fetchAniListDiscoverShelf("anime:$sort", "ANIME", sort, MediaType.ANIME, page = page)
}

internal suspend fun OmniSearchRepository.fetchDiscoverMangaShelvesImpl(shelf: String, page: Int = 1): List<SearchResultItem> = withContext(Dispatchers.IO) {
    when (shelf.lowercase()) {
        "manhwa" -> fetchAniListDiscoverShelf(
            cacheKey = "manga:manhwa",
            aniType = "MANGA",
            sort = "POPULARITY_DESC",
            targetType = MediaType.MANGA,
            formatNotFilter = "NOVEL",
            countryOfOrigin = "KR",
            page = page
        )
        "top_rated" -> fetchAniListDiscoverShelf(
            cacheKey = "manga:top_rated",
            aniType = "MANGA",
            sort = "SCORE_DESC",
            targetType = MediaType.MANGA,
            formatNotFilter = "NOVEL",
            page = page
        )
        else -> fetchAniListDiscoverShelf(
            cacheKey = "manga:trending",
            aniType = "MANGA",
            sort = "TRENDING_DESC",
            targetType = MediaType.MANGA,
            formatNotFilter = "NOVEL",
            page = page
        )
    }
}

internal suspend fun OmniSearchRepository.fetchGoodreadsWebFictionShelf(shelfSlug: String, page: Int): List<SearchResultItem> =
    NetworkPacer.withGeneralPacing {
        val safePage = page.coerceAtLeast(1)
        val cacheKey = "novel:gr_${shelfSlug}_p$safePage"
        OmniSearchRepository.discoverShelfCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@withGeneralPacing it }
        try {
            val req = Request.Builder()
                .url("https://www.goodreads.com/shelf/show/$shelfSlug?page=$safePage")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
                .header("Accept", "text/html")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withGeneralPacing emptyList()
                val html = resp.body?.string().orEmpty()
                val blocks = html.split("class=\"elementList\"").drop(1)
                if (blocks.isEmpty()) return@withGeneralPacing emptyList()
                val imgRegex = Regex("""<img[^>]+src="([^"]+)"""")
                val titleRegex = Regex("""<a class="bookTitle"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
                val authorRegex = Regex("""class="authorName"[^>]*><span[^>]*>(.*?)</span>""", RegexOption.DOT_MATCHES_ALL)
                val ratingRegex = Regex("""avg rating\s+([0-9.]+)""")
                val yearRegex = Regex("""published\s+(\d{4})""")
                val coverSizeRegex = Regex("""\._(?:S[XY]|U[XY]|CR[\d,]+)\d*_""")
                fun unescapeHtml(raw: String): String =
                    android.text.Html.fromHtml(raw, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()

                val parsed = blocks.take(50).mapNotNull { rawBlock ->
                    val block = rawBlock.substringBefore("<div class=\"right\"")
                    val rawTitle = titleRegex.find(block)?.groupValues?.getOrNull(1)?.let(::unescapeHtml)
                        ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val rawImg = imgRegex.find(block)?.groupValues?.getOrNull(1).orEmpty()
                    if (rawImg.isBlank() || "nophoto" in rawImg) return@mapNotNull null
                    val hdCover = coverSizeRegex.replace(rawImg, "")
                    val author = authorRegex.find(block)?.groupValues?.getOrNull(1)?.let(::unescapeHtml)
                    val r5 = ratingRegex.find(block)?.groupValues?.getOrNull(1)?.toFloatOrNull()
                    val year = yearRegex.find(block)?.groupValues?.getOrNull(1)
                    SearchResultItem(
                        title = rawTitle,
                        coverUrl = LosslessCoverMapper.toLosslessUrl(hdCover),
                        mediaType = MediaType.NOVEL,
                        releaseYear = year,
                        communityScore = r5?.let { it * 2f },
                        sourceProvider = "Goodreads",
                        bookAuthor = author,
                        platform = "WEB_NOVEL"
                    )
                }.distinctBy { it.title.trim().lowercase() }
                if (parsed.isNotEmpty()) OmniSearchRepository.discoverShelfCache[cacheKey] = parsed
                parsed
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AppLogger.w("OmniSearchRepository", "Goodreads shelf ($shelfSlug p$safePage) error: ${e.message}")
            emptyList()
        }
    }
