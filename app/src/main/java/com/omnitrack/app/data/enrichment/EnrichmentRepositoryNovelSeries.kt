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
internal suspend fun EnrichmentRepository.fetchAniListAdaptationBridgeImpl(
    title: String,
    nativeTitle: String? = null
): AnimeEnrichedDetails? = withContext(Dispatchers.IO) {
    val cleanQuery = stripNovelEditionSuffix(title)
    if (cleanQuery.isBlank()) return@withContext null
    try {
        val wd = resolveWikidataNativeTitles(cleanQuery)
        val searchCandidates = listOfNotNull(cleanQuery, wd?.ja, nativeTitle, wd?.zh, wd?.ko).distinct()
        val gql = """
            query (${'$'}search: String) {
              Page(page: 1, perPage: 6) {
                media(search: ${'$'}search, sort: [POPULARITY_DESC]) {
                  id
                  type
                  format
                  title { english romaji native }
                  coverImage { extraLarge large }
                  bannerImage
                  startDate { year }
                }
              }
            }
        """.trimIndent()

        var matchedId: Long? = null
        var matchedType: MediaType = MediaType.ANIME
        var matchedTitle: String = cleanQuery
        var matchedFormat: String = "TV"
        var matchedCover: String? = null
        var matchedBanner: String? = null
        var matchedYear: Int? = null

        for (sq in searchCandidates) {
            val payload = buildJsonObject {
                put("query", gql)
                putJsonObject("variables") { put("search", sq) }
            }.toString()
            val req = Request.Builder()
                .url("https://graphql.anilist.co")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "OmniTrack/1.0")
                .build()
            val hit = NetworkPacer.withAniListPacing {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withAniListPacing null
                    val body = resp.body?.string() ?: return@withAniListPacing null
                    val list = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject
                        ?.get("Page")?.jsonObject?.get("media")?.jsonArray.orEmpty()
                    list.firstOrNull { node ->
                        val o = node.jsonObject
                        val t = o["title"]?.jsonObject
                        isNovelTitleMatch(
                            cleanQuery,
                            listOf(t?.get("english").cleanString(), t?.get("romaji").cleanString(), t?.get("native").cleanString())
                        )
                    }?.jsonObject
                }
            }
            if (hit != null) {
                matchedId = hit["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                val tStr = hit["type"].cleanString() ?: "ANIME"
                matchedFormat = hit["format"].cleanString() ?: "TV"
                matchedType = if (tStr.equals("MANGA", true)) MediaType.MANGA else MediaType.ANIME
                matchedTitle = hit["title"]?.jsonObject?.get("english").cleanString()
                    ?: hit["title"]?.jsonObject?.get("romaji").cleanString()
                    ?: cleanQuery
                matchedCover = hit["coverImage"]?.jsonObject?.get("extraLarge").cleanString()
                    ?: hit["coverImage"]?.jsonObject?.get("large").cleanString()
                matchedBanner = hit["bannerImage"].cleanString()
                matchedYear = hit["startDate"]?.jsonObject?.get("year")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                break
            }
        }

        if (matchedId == null) return@withContext null
        val full = fetchAnimeDetails(anilistId = matchedId, mediaType = matchedType) ?: return@withContext null

        val authorOnlyStaff = full.staff.filter { st ->
            val r = st.role.lowercase()
            "story" in r || "original" in r || "creator" in r || "author" in r
        }
        val combinedRelations = buildList {
            if (matchedCover != null) {
                add(
                    AnimeRelationItem(
                        id = matchedId,
                        title = matchedTitle,
                        relationType = "ADAPTATION",
                        format = matchedFormat,
                        coverUrl = matchedCover,
                        bannerUrl = matchedBanner,
                        year = matchedYear,
                        mediaType = matchedType
                    )
                )
            }
            addAll(full.relations.filter { it.id != matchedId })
        }.distinctBy { it.id }

        full.copy(
            anilistId = null,
            malId = null,
            averageScore = null,
            totalEpisodes = null,
            totalChapters = null,
            totalVolumes = null,
            staff = authorOnlyStaff,
            relations = combinedRelations
        )
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }
}

internal suspend fun EnrichmentRepository.fetchNovelVolumesAndChaptersImpl(
    item: MediaItemEntity,
    knownTotalChapters: Int? = null,
    knownTotalVolumes: Int? = null
): NovelSeriesContent = withContext(Dispatchers.IO) {
    val cleanTitle = stripNovelEditionSuffix(item.title)
    val totalTag = knownTotalChapters ?: item.totalProgress?.toInt() ?: 0
    val cacheKey = "novel:${item.anilistId ?: item.malId ?: item.bangumiId ?: "${item.platform ?: "AUTO"}:${cleanTitle.lowercase()}"}:t$totalTag:c${if (item.isCustomEntry) 1 else 0}"
    novelSeriesContentCache[cacheKey]?.let { return@withContext it }

    NetworkPacer.coalesce("novel_series_$cacheKey") {
        novelSeriesContentCache[cacheKey]?.let { return@coalesce it }

        val (ranobe, kitsu, mu, bgm, syosetuCh) = coroutineScope {
            val rDef = async { fetchRanobeDbSeriesDetails(item.title, item.nativeTitle) }
            val kDef = async { fetchKitsuNovelDetails(item.title) }
            val mDef = async { fetchMangaUpdatesInfo(item.title, preferNovel = true) }
            val bDef = async { fetchBangumiNovelDetails(item.title, item.nativeTitle, item.bangumiId) }
            val sDef = async { fetchSyosetuChapterCount(item.title, item.nativeTitle) }
            val r = rDef.await()
            val k = kDef.await()
            val m = mDef.await()
            val b = bDef.await()
            val s = sDef.await()
            NovelBundle5(r, k, m, b, s)
        }

        val normPlatform = item.platform?.trim()?.uppercase()
        val lowerTitle = item.title.lowercase()
        val isLightNovel = when {
            normPlatform == "LIGHT_NOVEL" || "(light novel)" in lowerTitle || "(ln)" in lowerTitle -> true
            normPlatform == "WEB_NOVEL" || "(web novel)" in lowerTitle || "(wn)" in lowerTitle -> false
            ranobe != null && ranobe.volumes.isNotEmpty() && ((kitsu?.chapterCount ?: 0) <= 60) -> true
            else -> (item.anilistId != null || item.malId != null) &&
                (item.originCountry == null || item.originCountry.equals("JP", true)) &&
                ((item.totalProgress ?: 0.0) <= 80.0)
        }

        val seasonsList = mutableListOf<com.omnitrack.app.data.model.MediaSeason>()
        val epMap = mutableMapOf<Int, MutableList<com.omnitrack.app.data.model.MediaEpisode>>()
        var hasBookSplits = false
        val totalCount: Int?

        if (isLightNovel) {
            val allRanobeVols = ranobe?.volumes.orEmpty()
            val ranobeVols = if (allRanobeVols.isNotEmpty()) {
                val titleBlob = "${item.title} ${item.nativeTitle.orEmpty()}"
                val requestedYear = (
                    Regex("""(?:Year|Part)\s*(\d+)""", RegexOption.IGNORE_CASE).find(titleBlob)
                        ?: Regex("""(\d+)(?:年生編|-nensei)""", RegexOption.IGNORE_CASE).find(titleBlob)
                    )?.groupValues?.getOrNull(1)?.toIntOrNull()

                fun bookMatchesYear(v: RanobeDbVolume, year: Int): Boolean {
                    val yrRegex = Regex("""(?:Year|Part)\s*$year\b|${year}年生編|${year}-nensei""", RegexOption.IGNORE_CASE)
                    return listOfNotNull(v.title, v.titleOrig, v.romajiOrig).any { yrRegex.containsMatchIn(it) }
                }

                fun bookHasLaterYear(v: RanobeDbVolume): Boolean {
                    val laterRegex = Regex("""(?:Year|Part)\s*[2-9]\b|[2-9]年生編|[2-9]-nensei""", RegexOption.IGNORE_CASE)
                    return listOfNotNull(v.title, v.titleOrig, v.romajiOrig).any { laterRegex.containsMatchIn(it) }
                }

                when {
                    requestedYear != null && requestedYear >= 2 -> {
                        allRanobeVols.filter { bookMatchesYear(it, requestedYear) }.ifEmpty { allRanobeVols }
                    }
                    allRanobeVols.any { bookHasLaterYear(it) } && allRanobeVols.any { !bookHasLaterYear(it) } -> {
                        val expectedTotal = knownTotalVolumes ?: item.totalProgress?.toInt() ?: 0
                        if (item.anilistId != null || item.malId != null || expectedTotal in 1 until allRanobeVols.size) {
                            allRanobeVols.filterNot { bookHasLaterYear(it) }.ifEmpty { allRanobeVols }
                        } else {
                            allRanobeVols
                        }
                    }
                    else -> allRanobeVols
                }
            } else {
                emptyList()
            }
            val targetVolCount = maxOf(
                ranobeVols.size,
                knownTotalVolumes ?: 0,
                if ((item.totalProgress ?: 0.0) in 1.0..80.0) item.totalProgress?.toInt() ?: 0 else 0
            )
            totalCount = targetVolCount.takeIf { it > 0 }
            if (ranobeVols.isNotEmpty()) {
                val volList = ranobeVols.mapIndexed { idx, v ->
                    val volNum = idx + 1
                    com.omnitrack.app.data.model.MediaEpisode(
                        id = volNum.toLong(),
                        episodeNumber = volNum,
                        seasonNumber = 1,
                        title = v.title,
                        overview = v.synopsis,
                        stillUrl = v.coverUrl,
                        airDate = v.releaseDate,
                        ranobeBookId = v.bookId
                    )
                }.toMutableList()
                seasonsList.add(
                    com.omnitrack.app.data.model.MediaSeason(
                        seasonNumber = 1,
                        name = "Volumes",
                        episodeCount = volList.size,
                        posterUrl = volList.firstOrNull { !it.stillUrl.isNullOrBlank() }?.stillUrl
                    )
                )
                epMap[1] = volList
            } else if (targetVolCount > 0) {
                val volList = (1..targetVolCount).map { v ->
                    com.omnitrack.app.data.model.MediaEpisode(
                        id = v.toLong(),
                        episodeNumber = v,
                        seasonNumber = 1,
                        title = "Volume $v",
                        overview = null,
                        stillUrl = null,
                        airDate = null
                    )
                }.toMutableList()
                seasonsList.add(
                    com.omnitrack.app.data.model.MediaSeason(
                        seasonNumber = 1,
                        name = "Volumes",
                        episodeCount = volList.size,
                        posterUrl = null
                    )
                )
                epMap[1] = volList
            }
        } else {
            // WEB NOVEL: Genuine Books/Parts if present, else 1 continuous All Chapters stream (never 100-ch slices)
            val manualTotal = item.totalProgress?.toInt()?.takeIf { it > 0 }
            val totalCh = if (item.isCustomEntry && manualTotal != null) {
                manualTotal.coerceIn(0, 5000)
            } else {
                maxOf(
                    knownTotalChapters ?: 0,
                    kitsu?.chapterCount ?: 0,
                    mu?.totalStatusChapters ?: 0,
                    mu?.latestChapter ?: 0,
                    bgm?.chapters ?: 0,
                    syosetuCh ?: 0,
                    manualTotal ?: 0
                ).coerceIn(0, 5000)
            }
            totalCount = totalCh.takeIf { it > 0 }

            if (totalCh > 0) {
                val bookCount = maxOf(
                    kitsu?.volumeCount ?: 0,
                    mu?.totalVolumes ?: 0,
                    bgm?.volumes ?: 0
                )
                if (mu?.seasons?.isNotEmpty() == true) {
                    hasBookSplits = true
                    for ((sNum, sLabel, range) in mu.seasons.sortedBy { it.first }) {
                        val end = range.last.coerceAtMost(totalCh)
                        if (range.first > totalCh) continue
                        seasonsList.add(
                            com.omnitrack.app.data.model.MediaSeason(
                                seasonNumber = sNum,
                                name = sLabel,
                                episodeCount = (end - range.first + 1).coerceAtLeast(1),
                                posterUrl = null
                            )
                        )
                        epMap[sNum] = (range.first..end).map { ch ->
                            com.omnitrack.app.data.model.MediaEpisode(
                                id = ch.toLong(),
                                episodeNumber = ch,
                                seasonNumber = sNum,
                                title = "Chapter $ch",
                                overview = sLabel,
                                stillUrl = null,
                                airDate = null
                            )
                        }.toMutableList()
                    }
                } else if (bookCount in 2..24 && totalCh >= bookCount * 5) {
                    hasBookSplits = true
                    val perBook = kotlin.math.ceil(totalCh.toDouble() / bookCount.toDouble()).toInt().coerceAtLeast(1)
                    var chCursor = 1
                    for (book in 1..bookCount) {
                        if (chCursor > totalCh) break
                        val end = if (book == bookCount) totalCh else (chCursor + perBook - 1).coerceAtMost(totalCh)
                        seasonsList.add(
                            com.omnitrack.app.data.model.MediaSeason(
                                seasonNumber = book,
                                name = "Book $book ($chCursor–$end)",
                                episodeCount = (end - chCursor + 1).coerceAtLeast(1),
                                posterUrl = null
                            )
                        )
                        epMap[book] = (chCursor..end).map { ch ->
                            com.omnitrack.app.data.model.MediaEpisode(
                                id = ch.toLong(),
                                episodeNumber = ch,
                                seasonNumber = book,
                                title = "Chapter $ch",
                                overview = "Book $book",
                                stillUrl = null,
                                airDate = null
                            )
                        }.toMutableList()
                        chCursor = end + 1
                    }
                } else {
                    seasonsList.add(
                        com.omnitrack.app.data.model.MediaSeason(
                            seasonNumber = 1,
                            name = "All Chapters",
                            episodeCount = totalCh,
                            posterUrl = null
                        )
                    )
                    epMap[1] = (1..totalCh).map { ch ->
                        com.omnitrack.app.data.model.MediaEpisode(
                            id = ch.toLong(),
                            episodeNumber = ch,
                            seasonNumber = 1,
                            title = "Chapter $ch",
                            overview = null,
                            stillUrl = null,
                            airDate = null
                        )
                    }.toMutableList()
                }
            }
        }

        val publishers = buildList {
            if (isLightNovel) {
                addAll(ranobe?.publishers.orEmpty())
                addAll(mu?.publishers.orEmpty())
                addAll(bgm?.publishers.orEmpty())
            } else {
                addAll(mu?.publishers.orEmpty())
                addAll(bgm?.publishers.orEmpty())
                addAll(ranobe?.publishers.orEmpty())
            }
        }.distinct()

        val result = NovelSeriesContent(
            isLightNovel = isLightNovel,
            seasons = seasonsList,
            episodesBySeason = epMap,
            hasBookSplits = hasBookSplits,
            totalCount = totalCount,
            publishers = publishers,
            ranobeDetails = ranobe,
            kitsuDetails = kitsu,
            mangaUpdatesRating = mu?.bayesianRating,
            bangumiScore = bgm?.score,
            originCountry = ranobe?.originCountry ?: bgm?.originCountry ?: item.originCountry
        )
        if (seasonsList.isNotEmpty() || totalCount != null) {
            novelSeriesContentCache[cacheKey] = result
        }
        result
    }
}

private data class NovelBundle5(
    val ranobe: RanobeDbSeriesDetails?,
    val kitsu: KitsuNovelDetails?,
    val mu: MangaUpdatesSeriesInfo?,
    val bgm: BangumiNovelInfo?,
    val syosetuCh: Int?
)

data class NovelReviewItem(
    val author: String,
    val source: String,
    val rating: Float?,
    val comment: String,
    val isSpoiler: Boolean = false
)

internal suspend fun EnrichmentRepository.fetchKitsuNovelReactionsImpl(kitsuId: String): List<NovelReviewItem> = withContext(Dispatchers.IO) {
    if (kitsuId.isBlank()) return@withContext emptyList()
    NetworkPacer.withGeneralPacing {
        try {
            val req = Request.Builder()
                .url("https://kitsu.io/api/edge/media-reactions?filter[manga_id]=$kitsuId&include=user&page[limit]=10")
                .header("Accept", "application/vnd.api+json")
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withGeneralPacing emptyList()
                val body = resp.body?.string() ?: return@withGeneralPacing emptyList()
                val root = json.parseToJsonElement(body) as? JsonObject ?: return@withGeneralPacing emptyList()
                val usersById = (root["included"] as? JsonArray).orEmpty()
                    .filter { (it as? JsonObject)?.get("type").cleanString() == "users" }
                    .associate {
                        ((it as? JsonObject)?.get("id").cleanString() ?: "") to
                            (((it as? JsonObject)?.get("attributes") as? JsonObject)?.get("name").cleanString() ?: "Kitsu Reader")
                    }
                (root["data"] as? JsonArray).orEmpty().mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    val attrs = o["attributes"] as? JsonObject ?: return@mapNotNull null
                    val txt = attrs["reaction"].cleanString() ?: return@mapNotNull null
                    val uid = ((o["relationships"] as? JsonObject)?.get("user") as? JsonObject)
                        ?.get("data")?.let { (it as? JsonObject)?.get("id").cleanString() }
                    val author = uid?.let { usersById[it] } ?: "Kitsu Reader"
                    NovelReviewItem(author = author, source = "Kitsu", rating = null, comment = txt)
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            emptyList()
        }
    }
}

internal suspend fun EnrichmentRepository.fetchJikanMangaReviewsImpl(malId: Long): List<NovelReviewItem> = withContext(Dispatchers.IO) {
    if (malId <= 0L) return@withContext emptyList()
    NetworkPacer.withGeneralPacing {
        try {
            val req = Request.Builder()
                .url("https://jikanfortheweebs.midnightignite.me/v4/manga/$malId/reviews?limit=10")
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            jikanClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withGeneralPacing emptyList()
                val body = resp.body?.string() ?: return@withGeneralPacing emptyList()
                val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonArray.orEmpty()
                data.take(10).mapNotNull { elem ->
                    val o = elem.jsonObject
                    val reviewText = o["review"].cleanString() ?: return@mapNotNull null
                    val author = o["user"]?.jsonObject?.get("username").cleanString() ?: "MAL Reader"
                    val score = o["score"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()
                    val spoiler = o["is_spoiler"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                    NovelReviewItem(author = author, source = "MAL", rating = score, comment = reviewText, isSpoiler = spoiler)
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            emptyList()
        }
    }
}

