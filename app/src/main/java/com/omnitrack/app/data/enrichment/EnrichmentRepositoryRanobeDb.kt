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

import com.omnitrack.app.data.enrichment.EnrichmentRepository.*
internal suspend fun EnrichmentRepository.resolveWikidataNativeTitlesImpl(title: String): WikidataNativeTitles? = withContext(Dispatchers.IO) {
    val cleanQuery = stripNovelEditionSuffix(title)
    if (cleanQuery.isBlank()) return@withContext null
    val cacheKey = cleanQuery.lowercase()
    wikidataNativeCache[cacheKey]?.let { return@withContext it }

    NetworkPacer.coalesce("wikidata_$cacheKey") {
        wikidataNativeCache[cacheKey]?.let { return@coalesce it }
        try {
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
            val searchReq = Request.Builder()
                .url("https://www.wikidata.org/w/api.php?action=wbsearchentities&search=$encoded&language=en&limit=1&format=json")
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .get()
                .build()
            val qid = jikanClient.newCall(searchReq).execute().use { resp ->
                if (!resp.isSuccessful) return@coalesce null
                val body = resp.body?.string() ?: return@coalesce null
                json.parseToJsonElement(body).jsonObject["search"]?.jsonArray
                    ?.firstOrNull()?.jsonObject?.get("id").cleanString()
            } ?: return@coalesce null

            val entReq = Request.Builder()
                .url("https://www.wikidata.org/w/api.php?action=wbgetentities&ids=$qid&props=labels&languages=zh|zh-hans|ko|ja&format=json")
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .get()
                .build()
            jikanClient.newCall(entReq).execute().use { resp ->
                if (!resp.isSuccessful) return@coalesce null
                val body = resp.body?.string() ?: return@coalesce null
                val labels = json.parseToJsonElement(body).jsonObject["entities"]?.jsonObject
                    ?.get(qid)?.jsonObject?.get("labels")?.jsonObject ?: return@coalesce null
                val res = WikidataNativeTitles(
                    zh = labels["zh-hans"]?.jsonObject?.get("value").cleanString()
                        ?: labels["zh"]?.jsonObject?.get("value").cleanString(),
                    ko = labels["ko"]?.jsonObject?.get("value").cleanString(),
                    ja = labels["ja"]?.jsonObject?.get("value").cleanString()
                )
                wikidataNativeCache[cacheKey] = res
                res
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }
}

private fun EnrichmentRepository.scoreRanobeSearchCandidate(
    query: String,
    baseQuery: String?,
    nativeTitle: String?,
    node: JsonObject
): Int? {
    val candNames = listOfNotNull(
        node["title"].cleanString(),
        node["romaji"].cleanString(),
        node["romaji_orig"].cleanString(),
        node["title_orig"].cleanString()
    )
    if (candNames.isEmpty()) return null

    val queriesToCheck = listOfNotNull(query, baseQuery, nativeTitle).distinct()
    val isMatch = queriesToCheck.any { q -> isNovelTitleMatch(q, candNames) }
    if (!isMatch) return null

    fun normSimple(s: String): String = stripNovelEditionSuffix(s).lowercase()
        .replace(Regex("""[^\p{L}\p{N}]"""), "")

    val qNorms = queriesToCheck.map(::normSimple).filter { it.isNotBlank() }
    var score = 0
    if (candNames.any { c -> normSimple(c) in qNorms }) {
        score += 1000
    }
    val queryLower = query.lowercase()
    val spinoffTerms = listOf(
        "guidebook", "character book", "special book", "recollection",
        "short story", "artbook", "fanbook", "anthology", "side stor"
    )
    val candJoinedLower = candNames.joinToString(" ").lowercase()
    if (spinoffTerms.any { term -> term in candJoinedLower && term !in queryLower }) {
        score -= 600
    }
    val cNumBooks = (node["c_num_books"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
        ?: (node["volumes"] as? JsonObject)?.get("count")?.let { it as? JsonPrimitive }?.contentOrNull?.toIntOrNull()
        ?: 0
    score += minOf(cNumBooks, 50) * 6
    return score
}

internal suspend fun EnrichmentRepository.fetchRanobeDbSeriesDetailsImpl(
    title: String,
    nativeTitle: String? = null
): RanobeDbSeriesDetails? = withContext(Dispatchers.IO) {
    val cleanQuery = stripNovelEditionSuffix(title)
    if (cleanQuery.isBlank()) return@withContext null
    val cacheKey = cleanQuery.lowercase()
    ranobeDbSeriesCache[cacheKey]?.let { return@withContext it }

    NetworkPacer.coalesce("ranobedb_$cacheKey") {
        ranobeDbSeriesCache[cacheKey]?.let { return@coalesce it }
        NetworkPacer.withGeneralPacing {
            try {
                val subSeriesRegex = Regex(
                    """\s*[:\-–—]\s*(?:Year|Part|Act)\s*\d+.*$|\s*[:\-–—]\s*\d+-nensei.*$""",
                    RegexOption.IGNORE_CASE
                )
                val baseQuery = cleanQuery.replace(subSeriesRegex, "").trim()
                    .takeIf { it.isNotBlank() && it != cleanQuery }

                fun searchSeriesCandidates(q: String): List<JsonObject> {
                    val encoded = URLEncoder.encode(q, "UTF-8")
                    val searchReq = Request.Builder()
                        .url("https://ranobedb.org/api/v0/series?q=$encoded&limit=8")
                        .header("User-Agent", "OmniTrack/1.0 (Android)")
                        .get()
                        .build()
                    return client.newCall(searchReq).execute().use { resp ->
                        if (!resp.isSuccessful) return emptyList()
                        val body = resp.body?.string() ?: return emptyList()
                        val root = json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
                        val seriesArr = root["series"] as? JsonArray ?: return emptyList()
                        seriesArr.mapNotNull { it as? JsonObject }
                    }
                }

                var candidates = searchSeriesCandidates(cleanQuery)
                var bestCandidate = candidates
                    .mapNotNull { node ->
                        scoreRanobeSearchCandidate(cleanQuery, baseQuery, nativeTitle, node)?.let { it to node }
                    }
                    .maxByOrNull { it.first }
                    ?.second

                if (bestCandidate == null && baseQuery != null) {
                    candidates = searchSeriesCandidates(baseQuery)
                    bestCandidate = candidates
                        .mapNotNull { node ->
                            scoreRanobeSearchCandidate(cleanQuery, baseQuery, nativeTitle, node)?.let { it to node }
                        }
                        .maxByOrNull { it.first }
                        ?.second
                }

                val matchedSeriesId = (bestCandidate?.get("id") as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                    ?: return@withGeneralPacing null

                val detailReq = Request.Builder()
                    .url("https://ranobedb.org/api/v0/series/$matchedSeriesId")
                    .header("User-Agent", "OmniTrack/1.0 (Android)")
                    .get()
                    .build()
                client.newCall(detailReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@withGeneralPacing null
                    val body = resp.body?.string() ?: return@withGeneralPacing null
                    val root = json.parseToJsonElement(body) as? JsonObject ?: return@withGeneralPacing null
                    val series = root["series"] as? JsonObject ?: return@withGeneralPacing null

                    val sTitle = series["title"].cleanString() ?: cleanQuery
                    val sNative = series["title_orig"].cleanString()
                    val sDesc = series["book_description"].cleanString() ?: series["description"].cleanString()
                    val alId = (series["anilist_id"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                    val malId = (series["mal_id"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                    val rating = (series["rating"] as? JsonObject)
                        ?.get("score")?.let { it as? JsonPrimitive }?.contentOrNull?.toFloatOrNull()
                        ?: (series["rating"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()
                    val olang = series["olang"].cleanString()?.uppercase()

                    data class RawRanobeBook(
                        val bookId: Long?,
                        val uniqueKey: String,
                        val sortOrder: Int,
                        val origIdx: Int,
                        val title: String,
                        val titleOrig: String?,
                        val romajiOrig: String?,
                        val bookType: String?,
                        val coverUrl: String?,
                        val releaseDate: String?,
                        val synopsis: String?,
                        val label: String?
                    )

                    val rawBooks = (series["books"] as? JsonArray).orEmpty().mapIndexedNotNull { idx, elem ->
                        val b = elem as? JsonObject ?: return@mapIndexedNotNull null
                        val bookId = (b["id"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                        val sortOrder = (b["sort_order"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: Int.MAX_VALUE
                        val bookType = b["book_type"].cleanString()
                        val titleOrig = b["title_orig"].cleanString()
                        val romajiOrig = b["romaji_orig"].cleanString()
                        val bTitle = b["title"].cleanString() ?: romajiOrig ?: titleOrig ?: return@mapIndexedNotNull null
                        val rawDate = (b["c_release_date"] as? JsonPrimitive)?.contentOrNull?.trim()
                        val formattedDate = if (rawDate != null && rawDate.length == 8 && rawDate.all { it.isDigit() }) {
                            "${rawDate.substring(0, 4)}-${rawDate.substring(4, 6)}-${rawDate.substring(6, 8)}"
                        } else null
                        val imgFile = (b["image"] as? JsonObject)?.get("filename").cleanString()
                        val covUrl = imgFile?.let { "https://images.ranobedb.org/$it" }
                        val bDesc = b["description"].cleanString()

                        val volMatch = Regex("""(?:Vol\.?|Volume)\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(bTitle)
                            ?: romajiOrig?.let { Regex("""(?:Vol\.?|Volume)\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(it) }
                            ?: Regex("""(?:\d+年生編|第)\s*(\d+(?:\.\d+)?)""").find(bTitle)
                            ?: titleOrig?.let { Regex("""(?:\d+年生編|第)\s*(\d+(?:\.\d+)?)""").find(it) }
                            ?: Regex("""\s(\d+(?:\.\d+)?)\s*$""").find(bTitle)
                        val label = volMatch?.groupValues?.getOrNull(1)?.let { "Vol. $it" }

                        RawRanobeBook(
                            bookId = bookId,
                            uniqueKey = bookId?.toString() ?: "$sortOrder:$bTitle",
                            sortOrder = sortOrder,
                            origIdx = idx,
                            title = bTitle,
                            titleOrig = titleOrig,
                            romajiOrig = romajiOrig,
                            bookType = bookType,
                            coverUrl = covUrl,
                            releaseDate = formattedDate,
                            synopsis = bDesc,
                            label = label
                        )
                    }
                        .sortedWith(compareBy<RawRanobeBook> { it.sortOrder }.thenBy { it.origIdx })
                        .distinctBy { it.uniqueKey }

                    val hasMainBooks = rawBooks.any { it.bookType.equals("main", ignoreCase = true) }
                    val filteredRawBooks = if (hasMainBooks) {
                        rawBooks.filter { it.bookType == null || it.bookType.equals("main", ignoreCase = true) }
                    } else {
                        rawBooks
                    }

                    val books = filteredRawBooks.mapIndexed { idx, rb ->
                        RanobeDbVolume(
                            number = idx + 1,
                            title = rb.title,
                            coverUrl = rb.coverUrl,
                            releaseDate = rb.releaseDate,
                            synopsis = rb.synopsis,
                            label = rb.label ?: "Vol. ${idx + 1}",
                            titleOrig = rb.titleOrig,
                            romajiOrig = rb.romajiOrig,
                            bookType = rb.bookType,
                            bookId = rb.bookId
                        )
                    }

                    val publishers = (series["publishers"] as? JsonArray).orEmpty().mapNotNull { elem ->
                        val p = elem as? JsonObject ?: return@mapNotNull null
                        p["romaji"].cleanString() ?: p["name"].cleanString()
                    }.distinct()

                    val staffSeen = mutableSetOf<String>()
                    val staffList = (series["staff"] as? JsonArray).orEmpty().mapNotNull { elem ->
                        val st = elem as? JsonObject ?: return@mapNotNull null
                        val roleType = st["role_type"].cleanString()?.lowercase() ?: "staff"
                        val roleLabel = when (roleType) {
                            "author" -> "Author"
                            "artist" -> "Illustrator"
                            "translator" -> "Translator"
                            "narrator" -> "Narrator"
                            else -> st["note"].cleanString() ?: "Staff"
                        }
                        val sName = st["romaji"].cleanString() ?: st["name"].cleanString() ?: return@mapNotNull null
                        val dedupeKey = "${sName.lowercase()}:$roleLabel"
                        if (!staffSeen.add(dedupeKey)) return@mapNotNull null
                        val stId = (st["staff_id"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L
                        AnimeStaffItem(
                            staffId = stId,
                            name = sName,
                            nativeName = st["name"].cleanString(),
                            role = roleLabel,
                            imageUrl = null
                        )
                    }

                    val res = RanobeDbSeriesDetails(
                        seriesId = matchedSeriesId,
                        title = sTitle,
                        nativeTitle = sNative,
                        synopsis = sDesc,
                        anilistId = alId,
                        malId = malId,
                        rating = rating,
                        originCountry = olang,
                        volumes = books,
                        publishers = publishers,
                        staff = staffList
                    )
                    ranobeDbSeriesCache[cacheKey] = res
                    res
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                null
            }
        }
    }
}

internal suspend fun EnrichmentRepository.fetchRanobeDbBookDetailsImpl(bookId: Long): RanobeDbBookDetail? = withContext(Dispatchers.IO) {
    if (bookId <= 0L) return@withContext null
    ranobeDbBookCache[bookId]?.let { return@withContext it }

    NetworkPacer.coalesce("ranobedb_book_$bookId") {
        ranobeDbBookCache[bookId]?.let { return@coalesce it }
        NetworkPacer.withGeneralPacing {
            try {
                val req = Request.Builder()
                    .url("https://ranobedb.org/api/v0/book/$bookId")
                    .header("User-Agent", "OmniTrack/1.0 (Android)")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withGeneralPacing null
                    val body = resp.body?.string() ?: return@withGeneralPacing null
                    val root = json.parseToJsonElement(body) as? JsonObject ?: return@withGeneralPacing null
                    val book = root["book"] as? JsonObject ?: return@withGeneralPacing null

                    val title = book["title"].cleanString()
                        ?: book["romaji_orig"].cleanString()
                        ?: book["title_orig"].cleanString()
                        ?: return@withGeneralPacing null
                    val titleOrig = book["title_orig"].cleanString()
                    val synopsis = book["description"].cleanString()
                        ?: book["description_ja"].cleanString()

                    val ratingObj = book["rating"] as? JsonObject
                    val ratingScore = (ratingObj?.get("score") as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()
                        ?: (book["rating"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()
                    val ratingCount = (ratingObj?.get("count") as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

                    fun formatYyyymmdd(raw: String?): String? {
                        val trimmed = raw?.trim() ?: return null
                        if (trimmed.length == 8 && trimmed.all { it.isDigit() }) {
                            return "${trimmed.substring(0, 4)}-${trimmed.substring(4, 6)}-${trimmed.substring(6, 8)}"
                        }
                        return trimmed.takeIf { it.isNotBlank() }
                    }

                    val cReleaseDates = book["c_release_dates"] as? JsonObject
                    val jpDate = formatYyyymmdd((cReleaseDates?.get("ja") as? JsonPrimitive)?.contentOrNull)
                        ?: formatYyyymmdd((book["c_release_date"] as? JsonPrimitive)?.contentOrNull)
                    val enDate = formatYyyymmdd((cReleaseDates?.get("en") as? JsonPrimitive)?.contentOrNull)

                    var printPages: Int? = null
                    var digitalPages: Int? = null
                    var enIsbn: String? = null
                    var jaIsbn: String? = null
                    val links = mutableListOf<RanobeDbBookLink>()
                    val seenLinkUrls = mutableSetOf<String>()

                    fun addLink(label: String, rawUrl: String?) {
                        val u = rawUrl.cleanString() ?: return
                        if (u.startsWith("http") && seenLinkUrls.add(u)) {
                            links.add(RanobeDbBookLink(label = label, url = u))
                        }
                    }

                    (book["releases"] as? JsonArray).orEmpty().forEach { elem ->
                        val rel = elem as? JsonObject ?: return@forEach
                        val fmt = rel["format"].cleanString()?.lowercase()
                        val lang = rel["lang"].cleanString()?.lowercase()
                        val pages = (rel["pages"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()?.takeIf { it > 0 }
                        if (pages != null) {
                            when (fmt) {
                                "print" -> if (printPages == null || lang == "en" || lang == "ja") printPages = pages
                                "digital" -> if (digitalPages == null || lang == "en" || lang == "ja") digitalPages = pages
                            }
                        }
                        val isbn = rel["isbn13"].cleanString()
                        if (isbn != null) {
                            if (lang == "en" && enIsbn == null) enIsbn = isbn
                            else if (lang == "ja" && jaIsbn == null) jaIsbn = isbn
                            else if (jaIsbn == null) jaIsbn = isbn
                        }
                        addLink("BookWalker", rel["bookwalker"].cleanString())
                        addLink("Official", rel["website"].cleanString())
                        addLink("Amazon", rel["amazon"].cleanString())
                    }

                    val publishers = (book["publishers"] as? JsonArray).orEmpty().mapNotNull { elem ->
                        val p = elem as? JsonObject ?: return@mapNotNull null
                        p["romaji"].cleanString() ?: p["name"].cleanString()
                    }.distinct()

                    val staffSeen = mutableSetOf<String>()
                    val staffList = mutableListOf<AnimeStaffItem>()
                    (book["editions"] as? JsonArray).orEmpty().forEach { edElem ->
                        val ed = edElem as? JsonObject ?: return@forEach
                        (ed["staff"] as? JsonArray).orEmpty().forEach { stElem ->
                            val st = stElem as? JsonObject ?: return@forEach
                            val roleType = st["role_type"].cleanString()?.lowercase() ?: "staff"
                            val roleLabel = when (roleType) {
                                "author" -> "Author"
                                "artist" -> "Illustrator"
                                "translator" -> "Translator"
                                "narrator" -> "Narrator"
                                else -> st["note"].cleanString() ?: "Staff"
                            }
                            val sName = st["romaji"].cleanString() ?: st["name"].cleanString() ?: return@forEach
                            if (!staffSeen.add("${sName.lowercase()}:$roleLabel")) return@forEach
                            val stId = (st["staff_id"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L
                            staffList.add(
                                AnimeStaffItem(
                                    staffId = stId,
                                    name = sName,
                                    nativeName = st["name"].cleanString(),
                                    role = roleLabel,
                                    imageUrl = null
                                )
                            )
                        }
                    }

                    val detail = RanobeDbBookDetail(
                        bookId = bookId,
                        title = title,
                        titleOrig = titleOrig,
                        synopsis = synopsis,
                        ratingScore = ratingScore,
                        ratingCount = ratingCount,
                        jpReleaseDate = jpDate,
                        enReleaseDate = enDate,
                        printPages = printPages,
                        digitalPages = digitalPages,
                        isbn13 = enIsbn ?: jaIsbn,
                        publishers = publishers,
                        staff = staffList,
                        links = links.take(5)
                    )
                    ranobeDbBookCache[bookId] = detail
                    detail
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                null
            }
        }
    }
}

