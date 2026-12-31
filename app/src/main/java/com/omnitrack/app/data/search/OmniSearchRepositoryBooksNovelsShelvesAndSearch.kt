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

internal suspend fun OmniSearchRepository.fetchDiscoverBooksShelvesImpl(shelf: String, page: Int = 1): List<SearchResultItem> = withContext(Dispatchers.IO) {
    val safePage = page.coerceAtLeast(1)
    val cacheKey = "books:${shelf.lowercase()}_p$safePage"
    OmniSearchRepository.discoverShelfCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }

    suspend fun queryAppleBooks(term: String, media: String = "ebook", formatLabel: String = "HARDCOVER"): List<SearchResultItem> =
        NetworkPacer.withGeneralPacing {
            try {
                val reqLimit = (safePage * 16).coerceAtMost(128)
                val encodedTerm = URLEncoder.encode(term, "UTF-8")
                val req = Request.Builder()
                    .url("https://itunes.apple.com/search?term=$encodedTerm&media=$media&limit=$reqLimit")
                    .header("User-Agent", "OmniTrack/1.0")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withGeneralPacing emptyList()
                    val results = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                        ?.get("results") as? JsonArray ?: return@withGeneralPacing emptyList()
                    results.mapNotNull { el ->
                        val o = el as? JsonObject ?: return@mapNotNull null
                        val rawTitle = (if (media == "audiobook") {
                            o["collectionName"].cleanString() ?: o["trackName"].cleanString()
                        } else {
                            o["trackName"].cleanString() ?: o["collectionName"].cleanString()
                        }) ?: return@mapNotNull null
                        val t = rawTitle.replace(Regex("""\s*\(Unabridged\)\s*$""", RegexOption.IGNORE_CASE), "").trim()
                        val cov = (o["artworkUrl100"].cleanString() ?: o["artworkUrl60"].cleanString())
                            ?.replace("100x100bb", "1200x1200bb")
                            ?.replace("60x60bb", "1200x1200bb")
                            ?.replace("http://", "https://")
                            ?: return@mapNotNull null
                        SearchResultItem(
                            title = t,
                            coverUrl = LosslessCoverMapper.toLosslessUrl(cov),
                            releaseYear = o["releaseDate"].cleanString()?.take(4),
                            synopsis = o["description"].cleanString()?.let { OmniSearchRepository.cleanSynopsis(it) },
                            mediaType = MediaType.BOOK,
                            sourceProvider = "Apple Books",
                            communityScore = (o["averageUserRating"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.floatOrNull?.let { it * 2f },
                            bookAuthor = o["artistName"].cleanString(),
                            bookFormat = formatLabel
                        )
                    }.distinctBy { it.title.lowercase() }.drop((safePage - 1) * 16).take(16)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                emptyList()
            }
        }

    suspend fun queryGoogleBooksShelf(q: String): List<SearchResultItem> =
        NetworkPacer.withGeneralPacing {
            if (com.omnitrack.app.data.network.ApiHostCooldown.isCoolingDown(com.omnitrack.app.data.network.ApiHostCooldown.HOST_GOOGLE_BOOKS)) {
                return@withGeneralPacing emptyList()
            }
            try {
                val startIndex = ((safePage - 1) * 16).coerceAtLeast(0)
                val encoded = URLEncoder.encode(q, "UTF-8")
                val req = Request.Builder()
                    .url("https://www.googleapis.com/books/v1/volumes?q=$encoded&printType=books&maxResults=16&startIndex=$startIndex")
                    .header("User-Agent", "OmniTrack/1.0")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    com.omnitrack.app.data.network.ApiHostCooldown.recordIfTransientFailure(
                        com.omnitrack.app.data.network.ApiHostCooldown.HOST_GOOGLE_BOOKS,
                        resp
                    )
                    if (!resp.isSuccessful) return@withGeneralPacing emptyList()
                    val items = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                        ?.get("items") as? JsonArray ?: return@withGeneralPacing emptyList()
                    items.mapNotNull { el ->
                        val o = (el as? JsonObject)?.get("volumeInfo") as? JsonObject ?: return@mapNotNull null
                        val t = o["title"].cleanString() ?: return@mapNotNull null
                        val imgLinks = o["imageLinks"] as? JsonObject
                        val rawCov = (imgLinks?.get("extraLarge").cleanString()
                            ?: imgLinks?.get("large").cleanString()
                            ?: imgLinks?.get("medium").cleanString()
                            ?: imgLinks?.get("thumbnail").cleanString())
                            ?.replace("http://", "https://")
                            ?.replace("&edge=curl", "")
                            ?.replace("zoom=1", "zoom=2")
                            ?: return@mapNotNull null
                        val author = (o["authors"] as? JsonArray)?.firstOrNull()?.cleanString()
                        val pages = (o["pageCount"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull
                        val rating5 = (o["averageRating"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.floatOrNull
                        SearchResultItem(
                            title = t,
                            coverUrl = LosslessCoverMapper.toLosslessUrl(rawCov),
                            releaseYear = o["publishedDate"].cleanString()?.take(4),
                            synopsis = o["description"].cleanString()?.let { OmniSearchRepository.cleanSynopsis(it) },
                            mediaType = MediaType.BOOK,
                            sourceProvider = "Google Books",
                            totalProgress = pages?.toDouble(),
                            communityScore = rating5?.let { it * 2f },
                            bookAuthor = author,
                            bookFormat = "HARDCOVER"
                        )
                    }.distinctBy { it.title.lowercase() }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                emptyList()
            }
        }

    suspend fun queryOpenLibrarySearch(q: String, subject: String? = null): List<SearchResultItem> =
        NetworkPacer.withOpenLibraryPacing {
            try {
                val subjectPart = subject?.let { "&subject=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
                val qPart = if (q.isNotBlank()) "q=${URLEncoder.encode(q, "UTF-8")}" else "q=*"
                val fields = "key,title,author_name,first_publish_year,number_of_pages_median,ratings_average,cover_i,isbn"
                val url = "https://openlibrary.org/search.json?$qPart$subjectPart&sort=rating&limit=16&page=$safePage&fields=$fields"
                val req = Request.Builder().url(url).header("User-Agent", "OmniTrack/1.0").get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withOpenLibraryPacing emptyList()
                    val docs = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                        ?.get("docs") as? JsonArray ?: return@withOpenLibraryPacing emptyList()
                    docs.mapNotNull { el ->
                        val o = el as? JsonObject ?: return@mapNotNull null
                        val t = o["title"].cleanString() ?: return@mapNotNull null
                        val covId = (o["cover_i"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull
                            ?.takeIf { it > 0 } ?: return@mapNotNull null
                        val workId = o["key"].cleanString()?.substringAfterLast("/")
                        val author = (o["author_name"] as? JsonArray)?.firstOrNull()?.cleanString()
                        val year = (o["first_publish_year"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull?.toString()
                        val pages = (o["number_of_pages_median"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull
                        val r5 = (o["ratings_average"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.floatOrNull
                        val isbn = (o["isbn"] as? JsonArray)?.firstOrNull()?.cleanString()
                        SearchResultItem(
                            title = t,
                            coverUrl = LosslessCoverMapper.toLosslessUrl("https://covers.openlibrary.org/b/id/$covId-L.jpg"),
                            releaseYear = year,
                            mediaType = MediaType.BOOK,
                            sourceProvider = "OpenLibrary",
                            totalProgress = pages?.toDouble(),
                            communityScore = r5?.let { it * 2f },
                            openLibraryId = workId,
                            isbn = isbn,
                            bookAuthor = author,
                            bookFormat = "HARDCOVER"
                        )
                    }.distinctBy { it.openLibraryId ?: it.title.lowercase() }.take(16)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                emptyList()
            }
        }

    val resolved = when (shelf.lowercase()) {
        "audiobooks" -> queryAppleBooks(term = "bestseller fiction fantasy", media = "audiobook", formatLabel = "AUDIOBOOK")
        "classics_poetry" -> {
            val apple = queryAppleBooks(term = "classic literature homer dante shakespeare dostoevsky")
            val google = if (apple.size < 8) queryGoogleBooksShelf("subject:classics") else emptyList()
            val ol = if (apple.isEmpty() && google.isEmpty()) queryOpenLibrarySearch(q = "classic", subject = "classic literature") else emptyList()
            (apple + google + ol).distinctBy { it.title.lowercase() }.take(16)
        }
        "scifi_fantasy" -> {
            val apple = queryAppleBooks(term = "science fiction fantasy dune brandon sanderson tolkien")
            val google = if (apple.size < 8) queryGoogleBooksShelf("subject:fantasy+science+fiction") else emptyList()
            val ol = if (apple.isEmpty() && google.isEmpty()) queryOpenLibrarySearch(q = "fantasy", subject = "science fiction") else emptyList()
            (apple + google + ol).distinctBy { it.title.lowercase() }.take(16)
        }
        "philosophy_nonfiction" -> {
            val apple = queryAppleBooks(term = "philosophy stoicism history nonfiction meditations")
            val google = if (apple.size < 8) queryGoogleBooksShelf("subject:philosophy") else emptyList()
            val ol = if (apple.isEmpty() && google.isEmpty()) queryOpenLibrarySearch(q = "philosophy", subject = "philosophy") else emptyList()
            (apple + google + ol).distinctBy { it.title.lowercase() }.take(16)
        }
        else -> {
            val apple = queryAppleBooks(term = "nytimes bestseller fiction")
            val google = if (apple.size < 8) queryGoogleBooksShelf("subject:fiction") else emptyList()
            val ol = if (apple.isEmpty() && google.isEmpty()) {
                NetworkPacer.withOpenLibraryPacing {
                    try {
                        val req = Request.Builder()
                            .url("https://openlibrary.org/trending/weekly.json?limit=16&page=$safePage")
                            .header("User-Agent", "OmniTrack/1.0")
                            .get()
                            .build()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@withOpenLibraryPacing emptyList()
                            val works = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                                ?.get("works") as? JsonArray ?: return@withOpenLibraryPacing emptyList()
                            works.mapNotNull { el ->
                                val o = el as? JsonObject ?: return@mapNotNull null
                                val t = o["title"].cleanString() ?: return@mapNotNull null
                                val covId = (o["cover_i"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull
                                    ?.takeIf { it > 0 } ?: return@mapNotNull null
                                val workId = o["key"].cleanString()?.substringAfterLast("/")
                                val author = (o["author_name"] as? JsonArray)?.firstOrNull()?.cleanString()
                                val year = (o["first_publish_year"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull?.toString()
                                SearchResultItem(
                                    title = t,
                                    coverUrl = LosslessCoverMapper.toLosslessUrl("https://covers.openlibrary.org/b/id/$covId-L.jpg"),
                                    releaseYear = year,
                                    mediaType = MediaType.BOOK,
                                    sourceProvider = "OpenLibrary",
                                    openLibraryId = workId,
                                    bookAuthor = author,
                                    bookFormat = "HARDCOVER"
                                )
                            }.distinctBy { it.openLibraryId ?: it.title.lowercase() }.take(16)
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        emptyList()
                    }
                }
            } else emptyList()
            (apple + google + ol).distinctBy { it.title.lowercase() }.take(16)
        }
    }
    if (resolved.isNotEmpty()) OmniSearchRepository.discoverShelfCache[cacheKey] = resolved
    resolved
}

internal suspend fun OmniSearchRepository.searchVndb(query: String): List<SearchResultItem> = NetworkPacer.withVndbPacing {
    try {
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val payload = buildJsonObject {
            put("filters", json.parseToJsonElement("[\"search\", \"=\", ${JsonPrimitive(query)}]"))
            put("fields", "id, title, alttitle, titles{lang,title,latin,official,main}, olang, length, length_minutes, released, rating, votecount, description, image{url,sexual,violence}, screenshots{url,sexual,violence}")
            put("sort", "votecount")
            put("reverse", true)
            put("results", 20)
        }

        val request = Request.Builder()
            .url("https://api.vndb.org/kana/vn")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withVndbPacing emptyList()
            val body = response.body?.string() ?: return@withVndbPacing emptyList()
            val root = json.parseToJsonElement(body) as? JsonObject ?: return@withVndbPacing emptyList()
            val results = root["results"] as? JsonArray ?: return@withVndbPacing emptyList()

            results.mapNotNull { node ->
                val obj = node as? JsonObject ?: return@mapNotNull null
                val id = obj["id"].cleanString() ?: return@mapNotNull null
                val romajiTitle = obj["title"].cleanString() ?: return@mapNotNull null
                val altTitle = obj["alttitle"].cleanString()
                val olang = obj["olang"].cleanString()
                val titlesArray = obj["titles"] as? JsonArray
                val englishTitle = (titlesArray?.firstOrNull {
                    val o = it as? JsonObject ?: return@firstOrNull false
                    val isOfficial = o["official"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() == true
                    val isMain = o["main"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() == true
                    o["lang"].cleanString() == "en" && (isOfficial || isMain)
                } as? JsonObject)?.get("title").cleanString()
                    ?: (titlesArray?.firstOrNull {
                        (it as? JsonObject)?.get("lang").cleanString() == "en"
                    } as? JsonObject)?.get("title").cleanString()
                val nativeFromTitles = (titlesArray?.firstOrNull {
                    val o = it as? JsonObject ?: return@firstOrNull false
                    val isMain = o["main"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() == true
                    isMain || o["lang"].cleanString() == olang
                } as? JsonObject)?.get("title").cleanString()
                val nativeTitle = altTitle ?: nativeFromTitles
                val resolvedTitle = when (pref) {
                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.ENGLISH -> englishTitle ?: romajiTitle
                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.ROMAJI -> romajiTitle
                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE -> nativeTitle ?: romajiTitle
                }
                val origin = when (olang?.lowercase()) {
                    "ja" -> "JP"
                    "en" -> "EN"
                    "zh", "zh-hans", "zh-hant" -> "CN"
                    "ko" -> "KR"
                    else -> olang?.uppercase()?.take(2)
                }
                val lengthMinutes = obj["length_minutes"]?.jsonPrimitive?.intOrNull
                val releaseYear = obj["released"].cleanString()?.take(4)?.takeIf { y -> y.length == 4 && y.all { it.isDigit() } }
                val imageObj = obj["image"] as? JsonObject
                val cover = imageObj?.get("url").cleanString() ?: return@mapNotNull null
                val rating = obj["rating"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.let { it / 10f }
                val desc = OmniSearchRepository.cleanSynopsis(
                    obj["description"].cleanString()
                        ?.replace(Regex("\\[spoiler].*?\\[/spoiler]", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
                        ?.replace(Regex("\\[[^\\]]*]"), "")
                )

                SearchResultItem(
                    title = resolvedTitle,
                    nativeTitle = nativeTitle,
                    synopsis = desc,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(cover),
                    // Clean art only for auto banners (never auto-pick VN gameplay screenshots)
                    bannerUrl = null,
                    mediaType = MediaType.VISUAL_NOVEL,
                    releaseYear = releaseYear,
                    communityScore = rating,
                    sourceProvider = "VNDB",
                    vndbId = id,
                    originCountry = origin,
                    runtimeMinutes = lengthMinutes
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("OmniSearchRepository", "Search exception for $query: ${e.message}")
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.resolveWikidataAliases(query: String): List<Pair<String, String>> = withContext(Dispatchers.IO) {
    val key = query.trim().lowercase()
    OmniSearchRepository.wikidataAliasCache[key]?.let { return@withContext it }
    try {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val searchReq = Request.Builder()
            .url("https://www.wikidata.org/w/api.php?action=wbsearchentities&search=$encoded&language=en&limit=1&format=json")
            .header("User-Agent", "OmniTrack/1.0 (Android)")
            .get()
            .build()
        val qid = jikanClient.newCall(searchReq).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext emptyList()
            val body = resp.body?.string() ?: return@withContext emptyList()
            json.parseToJsonElement(body).jsonObject["search"]?.jsonArray
                ?.firstOrNull()?.jsonObject?.get("id").cleanString()
        } ?: return@withContext emptyList()

        val entReq = Request.Builder()
            .url("https://www.wikidata.org/w/api.php?action=wbgetentities&ids=$qid&props=labels&languages=zh|zh-hans|ko|ja&format=json")
            .header("User-Agent", "OmniTrack/1.0 (Android)")
            .get()
            .build()
        val pairs = jikanClient.newCall(entReq).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext emptyList()
            val body = resp.body?.string() ?: return@withContext emptyList()
            val labels = json.parseToJsonElement(body).jsonObject["entities"]?.jsonObject
                ?.get(qid)?.jsonObject?.get("labels")?.jsonObject ?: return@withContext emptyList()
            val list = mutableListOf<Pair<String, String>>()
            val zh = labels["zh-hans"]?.jsonObject?.get("value").cleanString()
                ?: labels["zh"]?.jsonObject?.get("value").cleanString()
            val ko = labels["ko"]?.jsonObject?.get("value").cleanString()
            val ja = labels["ja"]?.jsonObject?.get("value").cleanString()
            if (!zh.isNullOrBlank()) list.add(zh to "CN")
            if (!ko.isNullOrBlank()) list.add(ko to "KR")
            if (!ja.isNullOrBlank()) list.add(ja to "JP")
            list
        }
        OmniSearchRepository.wikidataAliasCache[key] = pairs
        pairs
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchBangumiWithAliases(
    query: String,
    type: Int,
    defaultType: MediaType
): List<SearchResultItem> = coroutineScope {
    val deferreds = mutableListOf(async { searchBangumi(query, type, defaultType) })
    val staticAlias = novelAliasMap[query.trim().lowercase()]
    if (staticAlias != null && !staticAlias.equals(query, ignoreCase = true)) {
        deferreds.add(async { searchBangumi(staticAlias, type, defaultType) })
    } else if ((defaultType == MediaType.NOVEL || defaultType == MediaType.MANGA) &&
        query.any { it in 'A'..'Z' || it in 'a'..'z' }
    ) {
        val wdDef = async { resolveWikidataAliases(query).map { it.first } }
        val muDef = async { resolveMangaUpdatesNativeAliases(query) }
        val aliasQueries = (muDef.await() + wdDef.await())
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals(query, ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .take(3)
        aliasQueries.forEach { nativeTitle ->
            deferreds.add(async {
                searchBangumi(nativeTitle, type, defaultType).map { hit ->
                    hit.copy(searchAliases = mergeSearchAliases(hit.searchAliases, query, nativeTitle))
                }
            })
        }
    }
    deferreds.awaitAll().flatten().map { item ->
        if (item.mediaType == MediaType.NOVEL) {
            val nat = item.nativeTitle ?: item.title
            val hasHangul = Regex("[\\uAC00-\\uD7AF]").containsMatchIn(nat)
            val hasKana = Regex("[\\u3040-\\u30FF]").containsMatchIn(nat)
            val origin = when {
                hasHangul -> "KR"
                hasKana -> "JP"
                else -> "CN"
            }
            val inferredPlatform = if (origin == "CN" || origin == "KR") "WEB_NOVEL" else item.platform
            item.copy(
                originCountry = item.originCountry ?: origin,
                platform = inferredPlatform
            )
        } else {
            item
        }
    }
}

internal suspend fun OmniSearchRepository.searchOpenLibraryNovels(query: String): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://openlibrary.org/search.json?q=$encoded&limit=6"
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withGeneralPacing emptyList()
            val body = response.body?.string() ?: return@withGeneralPacing emptyList()
            val root = json.parseToJsonElement(body).jsonObject
            val docs = root["docs"]?.jsonArray ?: return@withGeneralPacing emptyList()

            docs.mapNotNull { node ->
                val obj = node.jsonObject
                val title = obj["title"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val coverId = obj["cover_i"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val coverUrl = "https://covers.openlibrary.org/b/id/$coverId-L.jpg"
                val year = obj["first_publish_year"]?.jsonPrimitive?.content
                val author = obj["author_name"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.content

                SearchResultItem(
                    title = title,
                    synopsis = author?.let { "By $it" },
                    coverUrl = LosslessCoverMapper.toLosslessUrl(coverUrl),
                    mediaType = MediaType.NOVEL,
                    releaseYear = year,
                    platform = "WEB_NOVEL",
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

internal suspend fun OmniSearchRepository.searchJikanLightNovels(query: String): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://jikanfortheweebs.midnightignite.me/v4/manga?q=$encoded&type=lightnovel&limit=6")
            .header("Accept", "application/json")
            .header("User-Agent", "OmniTrack/1.0 (Android; Linux)")
            .get()
            .build()
        jikanClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withGeneralPacing emptyList()
            val body = response.body?.string() ?: return@withGeneralPacing emptyList()
            val root = json.parseToJsonElement(body) as? JsonObject ?: return@withGeneralPacing emptyList()
            val data = root["data"] as? JsonArray ?: return@withGeneralPacing emptyList()
            data.mapNotNull { entry ->
                val obj = entry as? JsonObject ?: return@mapNotNull null
                val malId = (obj["mal_id"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
                val title = obj["title_english"].cleanString() ?: obj["title"].cleanString() ?: return@mapNotNull null
                val nativeTitle = obj["title_japanese"].cleanString()
                val images = obj["images"] as? JsonObject
                val webp = images?.get("webp") as? JsonObject
                val jpg = images?.get("jpg") as? JsonObject
                val coverUrl = webp?.get("large_image_url").cleanString()
                    ?: jpg?.get("large_image_url").cleanString()
                    ?: jpg?.get("image_url").cleanString()
                    ?: return@mapNotNull null
                val synopsis = OmniSearchRepository.cleanSynopsis(obj["synopsis"].cleanString())
                val score = (obj["score"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()
                val volumes = (obj["volumes"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
                val chapters = (obj["chapters"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
                val published = obj["published"] as? JsonObject
                val prop = published?.get("prop") as? JsonObject
                val from = prop?.get("from") as? JsonObject
                val year = from?.get("year").cleanString()
                SearchResultItem(
                    title = title,
                    nativeTitle = nativeTitle,
                    synopsis = synopsis,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(coverUrl),
                    mediaType = MediaType.NOVEL,
                    releaseYear = year,
                    communityScore = score,
                    sourceProvider = "MAL",
                    malId = malId,
                    totalProgress = volumes ?: chapters,
                    originCountry = "JP",
                    platform = "LIGHT_NOVEL"
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchKitsuNovels(query: String): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://kitsu.io/api/edge/manga?filter[text]=$encoded&filter[subtype]=novel&page[limit]=8")
            .header("Accept", "application/vnd.api+json")
            .header("User-Agent", "OmniTrack/1.0 (Android; Linux)")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withGeneralPacing emptyList()
            val body = response.body?.string() ?: return@withGeneralPacing emptyList()
            val root = json.parseToJsonElement(body) as? JsonObject ?: return@withGeneralPacing emptyList()
            val data = root["data"] as? JsonArray ?: return@withGeneralPacing emptyList()
            data.mapNotNull { entry ->
                val obj = entry as? JsonObject ?: return@mapNotNull null
                val attrs = obj["attributes"] as? JsonObject ?: return@mapNotNull null
                val titlesObj = attrs["titles"] as? JsonObject
                val eng = titlesObj?.get("en").cleanString() ?: titlesObj?.get("en_us").cleanString()
                val rom = titlesObj?.get("en_jp").cleanString() ?: attrs["canonicalTitle"].cleanString()
                val nat = titlesObj?.get("ja_jp").cleanString() ?: titlesObj?.get("ko_kr").cleanString()
                val title = when (pref) {
                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.ENGLISH -> eng ?: rom ?: nat ?: attrs["canonicalTitle"].cleanString()
                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.ROMAJI -> rom ?: eng ?: nat
                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE -> nat ?: rom ?: eng
                } ?: return@mapNotNull null

                val posterObj = attrs["posterImage"] as? JsonObject
                val coverUrl = posterObj?.get("original").cleanString()
                    ?: posterObj?.get("large").cleanString()
                    ?: posterObj?.get("medium").cleanString()
                    ?: return@mapNotNull null
                val bannerObj = attrs["coverImage"] as? JsonObject
                val bannerUrl = bannerObj?.get("original").cleanString()
                    ?: bannerObj?.get("large").cleanString()

                val synopsis = OmniSearchRepository.cleanSynopsis(attrs["synopsis"].cleanString() ?: attrs["description"].cleanString())
                val score = (attrs["averageRating"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()?.let { it / 10f }
                val chapters = (attrs["chapterCount"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
                val volumes = (attrs["volumeCount"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
                val year = attrs["startDate"].cleanString()?.take(4)
                val isWebNovel = (chapters ?: 0.0) > 60.0 || (volumes == null || volumes <= 1.0)
                val novelPlatform = if (isWebNovel) "WEB_NOVEL" else "LIGHT_NOVEL"
                SearchResultItem(
                    title = title,
                    nativeTitle = nat,
                    synopsis = synopsis,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(coverUrl),
                    bannerUrl = bannerUrl?.let { LosslessCoverMapper.toLosslessUrl(it) },
                    mediaType = MediaType.NOVEL,
                    releaseYear = year,
                    communityScore = score,
                    sourceProvider = "Kitsu",
                    platform = novelPlatform,
                    totalProgress = if (novelPlatform == "LIGHT_NOVEL") volumes ?: chapters else chapters ?: volumes
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchMangaUpdatesNovels(query: String): List<SearchResultItem> =
    searchMangaUpdates(query, novelsOnly = true)

internal suspend fun OmniSearchRepository.searchMangaUpdatesManga(query: String): List<SearchResultItem> =
    searchMangaUpdates(query, novelsOnly = false)

internal suspend fun OmniSearchRepository.searchMangaUpdates(
    query: String,
    novelsOnly: Boolean
): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    try {
        val payload = buildJsonObject {
            put("search", query)
            put("perpage", 8)
        }
        val request = Request.Builder()
            .url("https://api.mangaupdates.com/v1/series/search")
            .header("User-Agent", "OmniTrack/1.0")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withGeneralPacing emptyList()
            val body = response.body?.string() ?: return@withGeneralPacing emptyList()
            val results = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray ?: return@withGeneralPacing emptyList()
            results.mapNotNull { node ->
                val nodeObj = node.jsonObject
                val hitTitle = nodeObj["hit_title"].cleanString()
                val rec = nodeObj["record"]?.jsonObject ?: return@mapNotNull null
                val recType = rec["type"].cleanString() ?: return@mapNotNull null
                val isNovel = recType.equals("Novel", ignoreCase = true)
                if (novelsOnly && !isNovel) return@mapNotNull null
                if (!novelsOnly && isNovel) return@mapNotNull null
                val rawTitle = rec["title"].cleanString() ?: return@mapNotNull null
                val cleanMuTitle = rawTitle.replace(Regex("""\s*\(Novel\)\s*$""", RegexOption.IGNORE_CASE), "").trim()
                val coverUrl = rec["image"]?.jsonObject?.get("url")?.jsonObject?.get("original").cleanString()
                    ?: rec["image"]?.jsonObject?.get("url")?.jsonObject?.get("thumb").cleanString()
                    ?: return@mapNotNull null
                val rating = rec["bayesian_rating"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.takeIf { it > 0f }
                val year = rec["year"].cleanString()
                val desc = OmniSearchRepository.cleanSynopsis(rec["description"].cleanString())
                val seriesId = rec["series_id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                val origin = when (recType.lowercase()) {
                    "manhwa" -> "KR"
                    "manhua" -> "CN"
                    "manga", "doujinshi" -> "JP"
                    else -> null
                }
                val aliases = mergeSearchAliases(cleanMuTitle, hitTitle, query.takeIf { !hitTitle.isNullOrBlank() })
                SearchResultItem(
                    title = cleanMuTitle,
                    nativeTitle = hitTitle?.takeIf { !it.equals(cleanMuTitle, ignoreCase = true) },
                    synopsis = desc,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(coverUrl),
                    mediaType = if (novelsOnly) MediaType.NOVEL else MediaType.MANGA,
                    releaseYear = year,
                    communityScore = rating,
                    originCountry = origin,
                    platform = if (novelsOnly) "WEB_NOVEL" else null,
                    sourceProvider = "MangaUpdates",
                    searchAliases = aliases,
                    mangaUpdatesId = seriesId
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}
