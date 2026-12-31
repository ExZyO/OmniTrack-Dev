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

internal fun OmniSearchRepository.prioritizeAndDedupe(
    rawResults: List<SearchResultItem>,
    query: String = ""
): List<SearchResultItem> {
    val q = query.trim().lowercase()
    val prioritized = rawResults.withIndex().sortedWith(compareBy(
        { (_, item) ->
            if (q.isNotEmpty() && (
                    item.title.trim().equals(q, ignoreCase = true) ||
                    item.nativeTitle?.trim()?.equals(q, ignoreCase = true) == true
                )
            ) 0 else 1
        },
        // Keep main series strictly ahead of same-titled one-shots (e.g. Black Clover 392ch vs 1ch one-shot)
        { (_, item) -> if (item.isOneShot) 1 else 0 },
        { (_, item) -> providerPriority[item.sourceProvider] ?: 50 },
        { (_, item) ->
            if (q.isNotEmpty() && (
                    item.title.trim().lowercase().startsWith(q) ||
                    item.nativeTitle?.trim()?.lowercase()?.startsWith(q) == true
                )
            ) 0 else 1
        },
        { (_, item) -> -(item.totalProgress ?: 0.0) },
        { (index, _) -> index }
    )).map { it.value }
    val indexByKey = mutableMapOf<String, Int>()
    val deduped = mutableListOf<SearchResultItem>()
    for (item in prioritized) {
        val subtypeKey = when (item.mediaType) {
            MediaType.NOVEL -> ":${item.platform ?: ""}"
            MediaType.MANGA -> if (item.isOneShot) ":ONESHOT" else ":SERIES"
            MediaType.BOOK -> ":${com.omnitrack.app.data.model.normalizeBookFormatGroup(item.bookFormat)}"
            MediaType.COMIC -> ":${com.omnitrack.app.data.model.normalizeComicFormatGroup(item.comicFormat)}"
            else -> ""
        }
        val baseKey = "${item.mediaType.name}$subtypeKey:${item.title.trim().lowercase()}"
        val existingIdx = indexByKey[baseKey]
        val existingItem = existingIdx?.let { deduped[it] }
        val conflictsByAniListId = existingItem != null &&
            existingItem.anilistId != null && item.anilistId != null &&
            existingItem.anilistId != item.anilistId
        val conflictsByMalId = existingItem != null &&
            existingItem.malId != null && item.malId != null &&
            existingItem.malId != item.malId
        val key = if (conflictsByAniListId || conflictsByMalId) {
            "$baseKey#id_${item.anilistId ?: item.malId}"
        } else {
            baseKey
        }
        val resolvedIdx = indexByKey[key]
        if (resolvedIdx == null) {
            indexByKey[key] = deduped.size
            deduped.add(item)
        } else {
            val existing = deduped[resolvedIdx]
            deduped[resolvedIdx] = existing.copy(
                tmdbId = existing.tmdbId ?: item.tmdbId,
                anilistId = existing.anilistId ?: item.anilistId,
                malId = existing.malId ?: item.malId,
                bangumiId = existing.bangumiId ?: item.bangumiId,
                mangadexId = existing.mangadexId ?: item.mangadexId,
                igdbId = existing.igdbId ?: item.igdbId,
                steamAppId = existing.steamAppId ?: item.steamAppId,
                openLibraryId = existing.openLibraryId ?: item.openLibraryId,
                hardcoverId = existing.hardcoverId ?: item.hardcoverId,
                isbn = existing.isbn ?: item.isbn,
                bookAuthor = existing.bookAuthor ?: item.bookAuthor,
                bookFormat = existing.bookFormat ?: item.bookFormat,
                comicVineId = existing.comicVineId ?: item.comicVineId,
                metronId = existing.metronId ?: item.metronId,
                comicPublisher = existing.comicPublisher ?: item.comicPublisher,
                comicFormat = existing.comicFormat ?: item.comicFormat,
                originCountry = existing.originCountry ?: item.originCountry,
                platform = existing.platform ?: item.platform,
                bannerUrl = existing.bannerUrl ?: item.bannerUrl,
                coverUrl = existing.coverUrl.ifBlank { item.coverUrl },
                synopsis = existing.synopsis ?: item.synopsis,
                totalProgress = existing.totalProgress ?: item.totalProgress,
                releaseYear = existing.releaseYear ?: item.releaseYear,
                communityScore = existing.communityScore ?: item.communityScore,
                searchAliases = mergeSearchAliases(existing.searchAliases, item.searchAliases, existing.nativeTitle, item.nativeTitle),
                mangaUpdatesId = existing.mangaUpdatesId ?: item.mangaUpdatesId
            )
        }
    }
    return deduped
}

internal suspend fun OmniSearchRepository.searchAllImpl(
    query: String,
    filter: MediaType = MediaType.ALL,
    tmdbApiKey: String? = null,
    onPartialResults: ((List<SearchResultItem>) -> Unit)? = null
): List<SearchResultItem> = withContext(Dispatchers.IO) {
    val trimmed = query.trim()
    if (trimmed.length < 2) return@withContext emptyList()

    coroutineScope {
        val deferreds = mutableListOf<kotlinx.coroutines.Deferred<List<SearchResultItem>>>()
        val accumulated = java.util.Collections.synchronizedList(mutableListOf<SearchResultItem>())
        val emitMutex = Mutex()

        fun launchProvider(block: suspend () -> List<SearchResultItem>) = async {
            currentCoroutineContext().ensureActive()
            val res = block()
            currentCoroutineContext().ensureActive()
            val filteredRes = if (filter == MediaType.ALL) res else res.filter { it.mediaType == filter }
            if (filteredRes.isNotEmpty() && onPartialResults != null) {
                val snapshot = emitMutex.withLock {
                    currentCoroutineContext().ensureActive()
                    accumulated.addAll(filteredRes)
                    prioritizeAndDedupe(accumulated.toList(), trimmed)
                }
                currentCoroutineContext().ensureActive()
                onPartialResults(snapshot)
            }
            filteredRes
        }

        when (filter) {
            MediaType.ALL -> {
                deferreds.add(launchProvider { searchAniList(trimmed, isAnime = true) })
                deferreds.add(launchProvider { searchAniList(trimmed, isAnime = false) })
                deferreds.add(launchProvider { searchBangumiWithAliases(trimmed, type = 1, defaultType = MediaType.NOVEL) })
                deferreds.add(launchProvider { searchRanobeDb(trimmed) })
                deferreds.add(launchProvider { searchGoodreads(trimmed, MediaType.NOVEL) })
                deferreds.add(launchProvider { searchKitsuNovels(trimmed) })
                deferreds.add(launchProvider { searchMangaUpdatesNovels(trimmed) })
                deferreds.add(launchProvider { searchMangaUpdatesManga(trimmed) })
                deferreds.add(launchProvider { searchOpenLibraryNovels(trimmed) })
                deferreds.add(launchProvider { searchShowsAndMovies(trimmed, tmdbApiKey) })
                deferreds.add(launchProvider { searchIgdbGames(trimmed) })
                deferreds.add(launchProvider { searchSteam(trimmed) })
                deferreds.add(launchProvider { searchVndb(trimmed) })
                deferreds.add(launchProvider { searchBooks(trimmed) })
                deferreds.add(launchProvider { searchComics(trimmed) })
            }
            MediaType.BOOK -> {
                deferreds.add(launchProvider { searchBooks(trimmed) })
            }
            MediaType.COMIC -> {
                deferreds.add(launchProvider { searchComics(trimmed) })
            }
            MediaType.ANIME -> {
                deferreds.add(launchProvider { searchAniList(trimmed, isAnime = true) })
                deferreds.add(launchProvider { searchTvdbSkyHookAnime(trimmed) })
                deferreds.add(launchProvider { searchTmdbAnime(trimmed, tmdbApiKey) })
                deferreds.add(launchProvider { searchBangumi(trimmed, type = 2, defaultType = MediaType.ANIME) })
            }
            MediaType.MANGA -> {
                deferreds.add(launchProvider { searchAniList(trimmed, isAnime = false, formatNovel = false) })
                deferreds.add(launchProvider { searchJikanMangaMirror(trimmed) })
                deferreds.add(launchProvider { searchKitsuManga(trimmed) })
                deferreds.add(launchProvider { searchMangaDex(trimmed) })
                deferreds.add(launchProvider { searchMangaUpdatesManga(trimmed) })
                deferreds.add(launchProvider { searchBangumiWithAliases(trimmed, type = 1, defaultType = MediaType.MANGA) })
            }
            MediaType.NOVEL -> {
                // Dual-Engine Novel Discovery:
                // Light Novels: RanobeDB, AniList NOVEL, Jikan LN
                // Web Novels: Kitsu subtype=novel, MangaUpdates type=Novel, Wikidata->Bangumi, Syosetu, OpenLibrary
                deferreds.add(launchProvider { searchRanobeDb(trimmed) })
                deferreds.add(launchProvider { searchAniList(trimmed, isAnime = false, formatNovel = true) })
                deferreds.add(launchProvider { searchJikanLightNovels(trimmed) })
                deferreds.add(launchProvider { searchKitsuNovels(trimmed) })
                deferreds.add(launchProvider { searchMangaUpdatesNovels(trimmed) })
                deferreds.add(launchProvider { searchBangumiWithAliases(trimmed, type = 1, defaultType = MediaType.NOVEL) })
                deferreds.add(launchProvider { searchGoodreads(trimmed, MediaType.NOVEL) })
                deferreds.add(launchProvider { searchSyosetu(trimmed) })
                deferreds.add(launchProvider { searchOpenLibraryNovels(trimmed) })
                deferreds.add(launchProvider {
                    val wpCookie = runCatching {
                        com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
                            .getFanficCookie(com.omnitrack.app.data.model.FanficSite.WATTPAD)
                    }.getOrNull()
                    com.omnitrack.app.data.fanfic.FanficSiteEngine.searchWattpad(
                        query = trimmed,
                        cookie = wpCookie,
                        targetMediaType = MediaType.FANFICTION
                    )
                })
            }
            MediaType.SHOW -> {
                deferreds.add(launchProvider { searchShowsAndMovies(trimmed, tmdbApiKey, preferType = MediaType.SHOW) })
            }
            MediaType.MOVIE -> {
                deferreds.add(launchProvider { searchShowsAndMovies(trimmed, tmdbApiKey, preferType = MediaType.MOVIE) })
            }
            MediaType.GAME -> {
                deferreds.add(launchProvider { searchIgdbGames(trimmed) })
                deferreds.add(launchProvider { searchSteam(trimmed) })
                deferreds.add(launchProvider { searchBangumi(trimmed, type = 4, defaultType = MediaType.GAME) })
            }
            MediaType.VISUAL_NOVEL -> {
                deferreds.add(launchProvider { searchVndb(trimmed) })
                deferreds.add(launchProvider { searchBangumi(trimmed, type = 4, defaultType = MediaType.VISUAL_NOVEL) })
            }
            MediaType.FANFICTION -> {
                deferreds.add(launchProvider {
                    val ao3Cookie = runCatching {
                        com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
                            .getFanficCookie(com.omnitrack.app.data.model.FanficSite.AO3)
                    }.getOrNull()
                    com.omnitrack.app.data.fanfic.FanficSiteEngine.searchAo3(
                        query = trimmed,
                        cookie = ao3Cookie
                    )
                })
                deferreds.add(launchProvider {
                    val wpCookie = runCatching {
                        com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
                            .getFanficCookie(com.omnitrack.app.data.model.FanficSite.WATTPAD)
                    }.getOrNull()
                    com.omnitrack.app.data.fanfic.FanficSiteEngine.searchWattpad(
                        query = trimmed,
                        cookie = wpCookie,
                        targetMediaType = MediaType.FANFICTION
                    )
                })
                deferreds.add(launchProvider {
                    val affCookie = runCatching {
                        com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
                            .getFanficCookie(com.omnitrack.app.data.model.FanficSite.ASIANFANFICS)
                    }.getOrNull()
                    com.omnitrack.app.data.fanfic.FanficSiteEngine.searchAsianfanfics(
                        query = trimmed,
                        cookie = affCookie
                    )
                })
            }
        }

        currentCoroutineContext().ensureActive()
        prioritizeAndDedupe(deferreds.awaitAll().flatten(), trimmed)
    }
}

internal suspend fun OmniSearchRepository.searchAniList(
    query: String,
    isAnime: Boolean,
    formatNovel: Boolean = false
): List<SearchResultItem> {
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val cacheKey = "anilist_${query.lowercase()}_${isAnime}_${formatNovel}_$pref"
    OmniSearchRepository.providerSearchCache[cacheKey]?.let { return it }

    return NetworkPacer.coalesce(cacheKey) {
        OmniSearchRepository.providerSearchCache[cacheKey]?.let { return@coalesce it }
        NetworkPacer.withAniListSearchPacing {
            try {
                val typeStr = if (isAnime) "ANIME" else "MANGA"
                val formatParam = if (formatNovel) ", format: NOVEL" else if (!isAnime) ", format_not: NOVEL" else ""
                val gql = """
                    query (${'$'}search: String) {
                        Page(page: 1, perPage: 25) {
                            media(search: ${'$'}search, type: $typeStr$formatParam) {
                                id
                                idMal
                                format
                                title { romaji english native }
                                synonyms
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

                val payload = buildJsonObject {
                    put("query", gql)
                    putJsonObject("variables") {
                        put("search", query)
                    }
                }

                val request = Request.Builder()
                    .url("https://graphql.anilist.co")
                    .header("User-Agent", "OmniTrack/1.0 (Android; Linux; S24 Ultra)")
                    .header("Accept", "application/json")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                var response = client.newCall(request).execute()
                if (response.code == 429) {
                    response.close()
                    delay(600)
                    response = client.newCall(request).execute()
                }
                if (response.code == 429) {
                    response.close()
                    delay(1000)
                    response = client.newCall(request).execute()
                }

                response.use { resp ->
                    if (!resp.isSuccessful) {
                        AppLogger.w("OmniSearchRepository", "AniList search returned HTTP ${resp.code} for query: $query")
                        return@withAniListSearchPacing emptyList()
                    }
                    val body = resp.body?.string() ?: return@withAniListSearchPacing emptyList()
                    val root = json.parseToJsonElement(body).jsonObject
                    val mediaList = root["data"]?.jsonObject?.get("Page")?.jsonObject?.get("media")?.jsonArray
                        ?: return@withAniListSearchPacing emptyList()

                    val parsed = mediaList.mapNotNull { node ->
                        val obj = node.jsonObject
                        val titleObj = obj["title"]?.jsonObject
                        val eng = titleObj?.get("english").cleanString()
                        val rom = titleObj?.get("romaji").cleanString()
                        val nat = titleObj?.get("native").cleanString()
                        val synonymsList = obj["synonyms"]?.jsonArray
                            ?.mapNotNull { it.cleanString() }
                            .orEmpty()
                        val effectiveEng = com.omnitrack.app.data.preferences.PreferenceManager.resolvePreferredEnglishTitle(
                            officialEnglish = eng,
                            romaji = rom,
                            synonyms = synonymsList
                        )
                        val aliases = mergeSearchAliases(eng, effectiveEng, rom, nat, *synonymsList.toTypedArray())
                        val title = when (pref) {
                            com.omnitrack.app.data.preferences.PreferredTitleLanguage.ENGLISH -> effectiveEng ?: rom ?: nat
                            com.omnitrack.app.data.preferences.PreferredTitleLanguage.ROMAJI -> rom ?: effectiveEng ?: nat
                            com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE -> nat ?: rom ?: effectiveEng
                        } ?: return@mapNotNull null

                        val nativeTitle = nat
                        val cover = obj["coverImage"]?.jsonObject?.get("extraLarge").cleanString()
                            ?: obj["coverImage"]?.jsonObject?.get("large").cleanString()
                            ?: return@mapNotNull null
                        val banner = obj["bannerImage"].cleanString()
                        val synopsis = OmniSearchRepository.cleanSynopsis(obj["description"].cleanString())
                        val score = obj["averageScore"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.let { it / 10f }
                        val year = obj["startDate"]?.jsonObject?.get("year").cleanString()
                        val anilistId = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                        val malId = obj["idMal"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                        val anilistFormat = obj["format"].cleanString()
                        val isOneShot = anilistFormat.equals("ONE_SHOT", ignoreCase = true)

                        val targetType = when {
                            formatNovel -> MediaType.NOVEL
                            isAnime -> MediaType.ANIME
                            else -> MediaType.MANGA
                        }

                        val totalProgress = when {
                            isAnime -> obj["episodes"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                            formatNovel -> obj["volumes"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                                ?: obj["chapters"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                            else -> obj["chapters"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                        }
                        val originCountry = obj["countryOfOrigin"].cleanString()
                        val novelPlatform = if (formatNovel) {
                            if (originCountry == null || originCountry.equals("JP", ignoreCase = true)) {
                                "LIGHT_NOVEL"
                            } else {
                                "WEB_NOVEL"
                            }
                        } else null

                        SearchResultItem(
                            title = title,
                            nativeTitle = nativeTitle,
                            synopsis = synopsis,
                            coverUrl = LosslessCoverMapper.toLosslessUrl(cover),
                            bannerUrl = banner?.let { LosslessCoverMapper.toLosslessUrl(it) },
                            mediaType = targetType,
                            releaseYear = year,
                            communityScore = score,
                            sourceProvider = "AniList",
                            anilistId = anilistId,
                            malId = malId,
                            totalProgress = totalProgress,
                            originCountry = originCountry,
                            platform = novelPlatform,
                            searchAliases = aliases,
                            isOneShot = isOneShot
                        )
                    }
                    if (parsed.isNotEmpty()) {
                        OmniSearchRepository.providerSearchCache[cacheKey] = parsed
                    }
                    parsed
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                AppLogger.w("OmniSearchRepository", "Search exception for $query: ${e.message}")
                emptyList()
            }
        }
    }
}

internal suspend fun OmniSearchRepository.searchMangaDex(query: String): List<SearchResultItem> = NetworkPacer.withMangaDexPacing {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://api.mangadex.org/manga?title=$encoded&limit=8&includes[]=cover_art")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withMangaDexPacing emptyList()
            val body = response.body?.string() ?: return@withMangaDexPacing emptyList()
            val root = json.parseToJsonElement(body).jsonObject
            val data = root["data"]?.jsonArray ?: return@withMangaDexPacing emptyList()

            data.mapNotNull { item ->
                val obj = item.jsonObject
                val mangaId = obj["id"].cleanString() ?: return@mapNotNull null
                val attrs = obj["attributes"]?.jsonObject ?: return@mapNotNull null

                val titleMap = attrs["title"]?.jsonObject
                val title = titleMap?.get("en").cleanString()
                    ?: titleMap?.values?.firstNotNullOfOrNull { it.cleanString() }
                    ?: return@mapNotNull null

                val altTitles = attrs["altTitles"]?.jsonArray
                val allAltTitleStrings = buildList {
                    titleMap?.values?.forEach { it.cleanString()?.let(::add) }
                    altTitles?.forEach { entry ->
                        entry.jsonObject.values.forEach { it.cleanString()?.let(::add) }
                    }
                }
                val nativeTitle = altTitles?.firstNotNullOfOrNull { it.jsonObject.values.firstNotNullOfOrNull { v -> v.cleanString() } }
                val mdAliases = mergeSearchAliases(*allAltTitleStrings.toTypedArray())

                val synopsis = OmniSearchRepository.cleanSynopsis(attrs["description"]?.jsonObject?.get("en").cleanString())
                val year = attrs["year"].cleanString()
                val originalLanguage = attrs["originalLanguage"].cleanString()?.lowercase()
                val originCountry = when (originalLanguage) {
                    "ko" -> "KR"
                    "zh", "zh-hk", "zh-ro" -> "CN"
                    "ja" -> "JP"
                    else -> null
                }
                val linksObj = attrs["links"]?.jsonObject
                val alId = linksObj?.get("al").cleanString()?.toLongOrNull()
                val malId = linksObj?.get("mal").cleanString()?.toLongOrNull()
                val lastChapter = attrs["lastChapter"].cleanString()?.toDoubleOrNull()

                var coverFile: String? = null
                val relationships = obj["relationships"]?.jsonArray ?: emptyList()
                for (rel in relationships) {
                    if (rel.jsonObject["type"].cleanString() == "cover_art") {
                        coverFile = rel.jsonObject["attributes"]?.jsonObject?.get("fileName").cleanString()
                        if (coverFile != null) break
                    }
                }

                val coverUrl = if (coverFile != null) {
                    "https://uploads.mangadex.org/covers/$mangaId/$coverFile"
                } else return@mapNotNull null

                SearchResultItem(
                    title = title,
                    nativeTitle = nativeTitle,
                    synopsis = synopsis,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(coverUrl),
                    mediaType = MediaType.MANGA,
                    releaseYear = year,
                    sourceProvider = "MangaDex",
                    anilistId = alId,
                    malId = malId,
                    mangadexId = mangaId,
                    originCountry = originCountry,
                    totalProgress = lastChapter,
                    searchAliases = mdAliases
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("OmniSearchRepository", "Search exception for $query: ${e.message}")
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchJikanMangaMirror(query: String): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://jikanfortheweebs.midnightignite.me/v4/manga?q=$encoded&limit=8")
            .header("Accept", "application/json")
            .header("User-Agent", "OmniTrack/1.0 (Android; Linux)")
            .get()
            .build()

        jikanClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withGeneralPacing emptyList()
            val body = response.body?.string() ?: return@withGeneralPacing emptyList()
            val root = json.parseToJsonElement(body).jsonObject
            val data = root["data"]?.jsonArray ?: return@withGeneralPacing emptyList()

            data.mapNotNull { entry ->
                val obj = entry.jsonObject
                val typeStr = obj["type"].cleanString()?.lowercase()
                if (typeStr == "light novel" || typeStr == "novel") return@mapNotNull null

                val malId = obj["mal_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
                val title = obj["title_english"].cleanString()
                    ?: obj["title"].cleanString()
                    ?: return@mapNotNull null
                val nativeTitle = obj["title_japanese"].cleanString()

                val images = obj["images"]?.jsonObject
                val coverUrl = images?.get("webp")?.jsonObject?.get("large_image_url").cleanString()
                    ?: images?.get("jpg")?.jsonObject?.get("large_image_url").cleanString()
                    ?: images?.get("jpg")?.jsonObject?.get("image_url").cleanString()
                    ?: return@mapNotNull null

                val synopsis = OmniSearchRepository.cleanSynopsis(obj["synopsis"].cleanString())
                val score = obj["score"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()
                val chapters = obj["chapters"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                val year = obj["published"]?.jsonObject?.get("prop")?.jsonObject?.get("from")?.jsonObject?.get("year").cleanString()
                val originCountry = when (typeStr) {
                    "manhwa" -> "KR"
                    "manhua" -> "CN"
                    "manga", "one-shot", "doujinshi" -> "JP"
                    "oel" -> "US"
                    else -> null
                }

                SearchResultItem(
                    title = title,
                    nativeTitle = nativeTitle,
                    synopsis = synopsis,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(coverUrl),
                    mediaType = MediaType.MANGA,
                    releaseYear = year,
                    communityScore = score,
                    sourceProvider = "MAL",
                    malId = malId,
                    totalProgress = chapters,
                    originCountry = originCountry,
                    isOneShot = typeStr == "one-shot"
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("OmniSearchRepository", "Jikan manga mirror search failed for $query: ${e.message}")
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchKitsuManga(query: String): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://kitsu.io/api/edge/manga?filter[text]=$encoded&page[limit]=8")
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
                val subtype = attrs["subtype"].cleanString()?.lowercase()
                if (subtype == "novel") return@mapNotNull null

                val titlesObj = attrs["titles"] as? JsonObject
                val eng = titlesObj?.get("en").cleanString() ?: titlesObj?.get("en_us").cleanString()
                val rom = titlesObj?.get("en_jp").cleanString() ?: attrs["canonicalTitle"].cleanString()
                val nat = titlesObj?.get("ja_jp").cleanString() ?: titlesObj?.get("ko_kr").cleanString()
                val title = when (pref) {
                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.ENGLISH -> eng ?: rom ?: nat
                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.ROMAJI -> rom ?: eng ?: nat
                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE -> nat ?: rom ?: eng
                } ?: return@mapNotNull null

                val posterObj = attrs["posterImage"] as? JsonObject
                val coverUrl = posterObj?.get("large").cleanString()
                    ?: posterObj?.get("original").cleanString()
                    ?: posterObj?.get("medium").cleanString()
                    ?: return@mapNotNull null
                val bannerObj = attrs["coverImage"] as? JsonObject
                val bannerUrl = bannerObj?.get("large").cleanString()
                    ?: bannerObj?.get("original").cleanString()

                val synopsis = OmniSearchRepository.cleanSynopsis(attrs["synopsis"].cleanString() ?: attrs["description"].cleanString())
                val score = (attrs["averageRating"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()?.let { it / 10f }
                val chapters = (attrs["chapterCount"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
                val year = attrs["startDate"].cleanString()?.take(4)
                val originCountry = when (subtype) {
                    "manhwa" -> "KR"
                    "manhua" -> "CN"
                    "manga", "oneshot", "doujin" -> "JP"
                    "oel" -> "US"
                    else -> null
                }

                SearchResultItem(
                    title = title,
                    nativeTitle = nat,
                    synopsis = synopsis,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(coverUrl),
                    bannerUrl = bannerUrl?.let { LosslessCoverMapper.toLosslessUrl(it) },
                    mediaType = MediaType.MANGA,
                    releaseYear = year,
                    communityScore = score,
                    sourceProvider = "Kitsu",
                    totalProgress = chapters,
                    originCountry = originCountry,
                    isOneShot = subtype == "oneshot"
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("OmniSearchRepository", "Kitsu manga search failed for $query: ${e.message}")
        emptyList()
    }
}
