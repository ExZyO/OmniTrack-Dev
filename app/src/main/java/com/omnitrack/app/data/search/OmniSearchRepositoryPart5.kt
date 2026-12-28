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

internal suspend fun OmniSearchRepository.fetchDiscoverNovelsShelvesImpl(shelf: String, page: Int = 1): List<SearchResultItem> = withContext(Dispatchers.IO) {
    val safePage = page.coerceAtLeast(1)
    when (shelf.lowercase()) {
        "top_webnovels" -> {
            val live = fetchGoodreadsWebFictionShelf("web-fiction", safePage)
            if (live.isNotEmpty() || safePage > 1) live
            else fetchGoodreadsWebFictionShelf("web-novels", 1)
        }
        "wattpad_webnovels" -> {
            val wpCookie = runCatching {
                com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
                    .getFanficCookie(com.omnitrack.app.data.model.FanficSite.WATTPAD)
            }.getOrNull()
            com.omnitrack.app.data.fanfic.FanficSiteEngine.fetchWattpadDiscoverShelf("wattpad_webnovels", safePage, wpCookie)
        }
        "progression_webnovels" -> fetchGoodreadsWebFictionShelf("progression-fantasy", safePage)
        "top_rated_ln" -> fetchAniListDiscoverShelf(
            cacheKey = "novel:top_rated_ln",
            aniType = "MANGA",
            sort = "SCORE_DESC",
            targetType = MediaType.NOVEL,
            formatFilter = "NOVEL",
            page = safePage
        )
        else -> fetchAniListDiscoverShelf(
            cacheKey = "novel:trending_ln",
            aniType = "MANGA",
            sort = "TRENDING_DESC",
            targetType = MediaType.NOVEL,
            formatFilter = "NOVEL",
            page = safePage
        )
    }
}

internal suspend fun OmniSearchRepository.fetchTmdbOrCinemetaShelf(
    cacheKey: String,
    targetType: MediaType,
    shelf: String,
    tmdbApiKey: String?,
    page: Int = 1
): List<SearchResultItem> = withContext(Dispatchers.IO) {
    val safePage = page.coerceAtLeast(1)
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val pagedCacheKey = "${cacheKey}_${pref.name}_p$safePage"
    OmniSearchRepository.discoverShelfCache[pagedCacheKey]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
    val isMovie = targetType == MediaType.MOVIE
    val key = tmdbApiKey?.trim()?.takeIf { it.isNotBlank() }
        ?: com.omnitrack.app.data.preferences.PreferenceManager.cachedTmdbApiKey.trim()
    if (key.isNotBlank()) {
        val tmdbItems = NetworkPacer.withTmdbPacing {
            try {
                val seg = if (isMovie) "movie" else "tv"
                val url = when (shelf.lowercase()) {
                    "top_rated" -> "https://api.themoviedb.org/3/$seg/top_rated?api_key=$key&page=$safePage"
                    "popular" -> "https://api.themoviedb.org/3/$seg/popular?api_key=$key&page=$safePage"
                    else -> "https://api.themoviedb.org/3/trending/$seg/week?api_key=$key&page=$safePage"
                }
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withTmdbPacing emptyList()
                    val results = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                        ?.get("results") as? JsonArray ?: return@withTmdbPacing emptyList()
                    results.take(20).mapNotNull { el ->
                        val o = el as? JsonObject ?: return@mapNotNull null
                        val localizedTitle = o["name"].cleanString() ?: o["title"].cleanString() ?: return@mapNotNull null
                        val origTitle = o["original_name"].cleanString() ?: o["original_title"].cleanString()
                        val title = if (pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE && !origTitle.isNullOrBlank()) origTitle else localizedTitle
                        val posterPath = o["poster_path"].cleanString() ?: return@mapNotNull null
                        val backdropPath = o["backdrop_path"].cleanString()
                        val date = o["first_air_date"].cleanString() ?: o["release_date"].cleanString()
                        SearchResultItem(
                            title = title,
                            nativeTitle = o["original_name"].cleanString() ?: o["original_title"].cleanString(),
                            synopsis = OmniSearchRepository.cleanSynopsis(o["overview"].cleanString()),
                            coverUrl = LosslessCoverMapper.toLosslessUrl("https://image.tmdb.org/t/p/original$posterPath"),
                            bannerUrl = backdropPath?.let { LosslessCoverMapper.toLosslessUrl("https://image.tmdb.org/t/p/original$it") },
                            mediaType = targetType,
                            releaseYear = date?.split("-")?.firstOrNull()?.cleanString(),
                            communityScore = (o["vote_average"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.floatOrNull,
                            sourceProvider = "TMDb",
                            tmdbId = (o["id"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.toLongOrNull()
                        )
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                emptyList()
            }
        }
        if (tmdbItems.isNotEmpty()) {
            OmniSearchRepository.discoverShelfCache[pagedCacheKey] = tmdbItems
            return@withContext tmdbItems
        }
    }
    // Keyless Cinemeta fallback (supports skip= pagination)
    NetworkPacer.withGeneralPacing {
        try {
            val cType = if (isMovie) "movie" else "series"
            val catalog = if (shelf.equals("top_rated", ignoreCase = true)) "imdbRating" else "top"
            val skip = (safePage - 1) * 20
            val cinUrl = if (skip > 0) {
                "https://v3-cinemeta.strem.io/catalog/$cType/$catalog/skip=$skip.json"
            } else {
                "https://v3-cinemeta.strem.io/catalog/$cType/$catalog.json"
            }
            val req = Request.Builder()
                .url(cinUrl)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withGeneralPacing emptyList()
                val metas = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                    ?.get("metas") as? JsonArray ?: return@withGeneralPacing emptyList()
                val parsed = metas.take(20).mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val title = o["name"].cleanString() ?: return@mapNotNull null
                    val rawPoster = o["poster"].cleanString() ?: return@mapNotNull null
                    val rawBanner = o["background"].cleanString()
                    SearchResultItem(
                        title = title,
                        synopsis = OmniSearchRepository.cleanSynopsis(o["description"].cleanString()),
                        coverUrl = LosslessCoverMapper.toLosslessUrl(rawPoster.replace("/small/", "/medium/")),
                        bannerUrl = rawBanner?.replace("/small/", "/medium/")?.let { LosslessCoverMapper.toLosslessUrl(it) },
                        mediaType = targetType,
                        releaseYear = o["releaseInfo"].cleanString() ?: o["year"].cleanString(),
                        communityScore = (o["imdbRating"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.toFloatOrNull(),
                        sourceProvider = "Cinemeta",
                        imdbId = o["imdb_id"].cleanString() ?: o["id"].cleanString()?.takeIf { it.startsWith("tt") }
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

internal suspend fun OmniSearchRepository.fetchDiscoverShowsShelvesImpl(shelf: String, tmdbApiKey: String? = null, page: Int = 1): List<SearchResultItem> =
    fetchTmdbOrCinemetaShelf("show:$shelf:${!tmdbApiKey.isNullOrBlank()}", MediaType.SHOW, shelf, tmdbApiKey, page)

internal suspend fun OmniSearchRepository.fetchDiscoverMoviesShelvesImpl(shelf: String, tmdbApiKey: String? = null, page: Int = 1): List<SearchResultItem> =
    fetchTmdbOrCinemetaShelf("movie:$shelf:${!tmdbApiKey.isNullOrBlank()}", MediaType.MOVIE, shelf, tmdbApiKey, page)

internal suspend fun OmniSearchRepository.fetchDiscoverVisualNovelsShelvesImpl(shelf: String, page: Int = 1): List<SearchResultItem> = withContext(Dispatchers.IO) {
    val safePage = page.coerceAtLeast(1)
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val cacheKey = "vn:${shelf.lowercase()}_${pref.name}_p$safePage"
    OmniSearchRepository.discoverShelfCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
    val hideNsfw = com.omnitrack.app.data.preferences.PreferenceManager.cachedVnNsfwFilterMode ==
        com.omnitrack.app.data.model.VnNsfwFilterMode.SAFE_HIDE
    NetworkPacer.withVndbPacing {
        try {
            val payload = buildJsonObject {
                put("filters", json.parseToJsonElement("[\"votecount\", \">=\", 250]"))
                put("fields", "id, title, alttitle, titles{lang,title,latin,official,main}, olang, length_minutes, released, rating, votecount, description, image{url,sexual,violence}, screenshots{url,sexual,violence}")
                put("sort", if (shelf.equals("top_rated", ignoreCase = true)) "rating" else "votecount")
                put("reverse", true)
                put("results", 16)
                put("page", safePage)
            }
            val req = Request.Builder()
                .url("https://api.vndb.org/kana/vn")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withVndbPacing emptyList()
                val results = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                    ?.get("results") as? JsonArray ?: return@withVndbPacing emptyList()
                val parsed = results.mapNotNull { node ->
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
                        ?: (titlesArray?.firstOrNull { (it as? JsonObject)?.get("lang").cleanString() == "en" } as? JsonObject)?.get("title").cleanString()
                    val resolvedTitle = when (pref) {
                        com.omnitrack.app.data.preferences.PreferredTitleLanguage.ENGLISH -> englishTitle ?: romajiTitle
                        com.omnitrack.app.data.preferences.PreferredTitleLanguage.ROMAJI -> romajiTitle
                        com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE -> altTitle ?: romajiTitle
                    }
                    val imageObj = obj["image"] as? JsonObject ?: return@mapNotNull null
                    val imgSexual = imageObj["sexual"]?.jsonPrimitive?.floatOrNull ?: 0f
                    val imgViol = imageObj["violence"]?.jsonPrimitive?.floatOrNull ?: 0f
                    if (hideNsfw && (imgSexual >= 1.0f || imgViol >= 1.5f)) return@mapNotNull null
                    val cover = imageObj["url"].cleanString() ?: return@mapNotNull null
                    val origin = when (olang?.lowercase()) {
                        "ja" -> "JP"
                        "en" -> "EN"
                        "zh", "zh-hans", "zh-hant" -> "CN"
                        "ko" -> "KR"
                        else -> olang?.uppercase()?.take(2)
                    }
                    SearchResultItem(
                        title = resolvedTitle,
                        nativeTitle = altTitle,
                        synopsis = OmniSearchRepository.cleanSynopsis(obj["description"].cleanString()?.replace(Regex("\\[[^\\]]*]"), "")),
                        coverUrl = LosslessCoverMapper.toLosslessUrl(cover),
                        // Clean art only for Discover VN hero/spotlight (no gameplay screenshots)
                        bannerUrl = null,
                        mediaType = MediaType.VISUAL_NOVEL,
                        releaseYear = obj["released"].cleanString()?.take(4)?.takeIf { y -> y.length == 4 && y.all { it.isDigit() } },
                        communityScore = obj["rating"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.let { it / 10f },
                        sourceProvider = "VNDB",
                        vndbId = id,
                        originCountry = origin,
                        runtimeMinutes = obj["length_minutes"]?.jsonPrimitive?.intOrNull
                    )
                }
                if (parsed.isNotEmpty()) OmniSearchRepository.discoverShelfCache[cacheKey] = parsed
                parsed
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }
}

internal suspend fun OmniSearchRepository.fetchDiscoverComicsShelvesImpl(shelf: String, page: Int = 1): List<SearchResultItem> =
    com.omnitrack.app.data.enrichment.ComicEnrichmentSource(client).fetchDiscoverComicsShelves(shelf, page)

internal suspend fun OmniSearchRepository.searchComics(query: String): List<SearchResultItem> =
    com.omnitrack.app.data.enrichment.ComicEnrichmentSource(client).searchComics(query)

internal fun OmniSearchRepository.buildTmdbRequest(pathAndQuery: String, tmdbApiKey: String?): Request? {
    val effectiveKey = tmdbApiKey?.trim()?.takeIf { it.isNotBlank() }
        ?: com.omnitrack.app.data.preferences.PreferenceManager.cachedTmdbApiKey.trim()
    if (effectiveKey.isBlank()) return null
    return if (TrackerAccountVerifier.isTmdbV4Jwt(effectiveKey)) {
        Request.Builder()
            .url("https://api.themoviedb.org/3/$pathAndQuery")
            .header("Authorization", "Bearer $effectiveKey")
            .header("Accept", "application/json")
            .get()
            .build()
    } else {
        val sep = if ('?' in pathAndQuery) '&' else '?'
        Request.Builder()
            .url("https://api.themoviedb.org/3/$pathAndQuery${sep}api_key=$effectiveKey")
            .header("Accept", "application/json")
            .get()
            .build()
    }
}

internal fun OmniSearchRepository.parseTmdbDiscoverItems(
    results: JsonArray,
    forcedMediaType: MediaType? = null
): List<SearchResultItem> {
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    return results.take(20).mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val mediaStr = o["media_type"].cleanString()?.lowercase()
        val localizedTitle = o["name"].cleanString() ?: o["title"].cleanString() ?: return@mapNotNull null
        val origTitle = o["original_name"].cleanString() ?: o["original_title"].cleanString()
        val title = if (pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE && !origTitle.isNullOrBlank()) origTitle else localizedTitle
        val posterPath = o["poster_path"].cleanString() ?: return@mapNotNull null
        val backdropPath = o["backdrop_path"].cleanString()
        val date = o["first_air_date"].cleanString() ?: o["release_date"].cleanString()
        val genreIds = o["genre_ids"] as? JsonArray
        val isAnimeGenre = genreIds?.any { (it as? JsonPrimitive)?.intOrNull == 16 } == true &&
            o["original_language"].cleanString().equals("ja", ignoreCase = true)
        val inferredType = when {
            forcedMediaType != null -> forcedMediaType
            mediaStr == "movie" -> MediaType.MOVIE
            isAnimeGenre -> MediaType.ANIME
            mediaStr == "tv" || o["first_air_date"].cleanString() != null -> MediaType.SHOW
            else -> MediaType.MOVIE
        }
        SearchResultItem(
            title = title,
            nativeTitle = o["original_name"].cleanString() ?: o["original_title"].cleanString(),
            synopsis = OmniSearchRepository.cleanSynopsis(o["overview"].cleanString()),
            coverUrl = LosslessCoverMapper.toLosslessUrl("https://image.tmdb.org/t/p/original$posterPath"),
            bannerUrl = backdropPath?.let { LosslessCoverMapper.toLosslessUrl("https://image.tmdb.org/t/p/original$it") },
            mediaType = inferredType,
            releaseYear = date?.split("-")?.firstOrNull()?.cleanString(),
            communityScore = (o["vote_average"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.floatOrNull,
            sourceProvider = "TMDb",
            tmdbId = (o["id"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.toLongOrNull()
        )
    }
}

internal suspend fun OmniSearchRepository.fetchPopularStreamingProvidersImpl(
    regionCode: String,
    tmdbApiKey: String? = null
): List<StreamingProviderChip> = withContext(Dispatchers.IO) {
    val normRegion = regionCode.trim().uppercase().ifBlank { "US" }
    OmniSearchRepository.streamingProvidersCache[normRegion]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
    NetworkPacer.withTmdbPacing {
        try {
            val req = buildTmdbRequest("watch/providers/tv?language=en-US&watch_region=$normRegion", tmdbApiKey)
                ?: return@withTmdbPacing emptyList()
            val parsed = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val results = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                    ?.get("results") as? JsonArray ?: return@use emptyList()
                val preferredIds = setOf(8, 283, 337, 9, 119, 350, 1899, 384, 15, 531, 386, 2, 3, 29, 387)
                results.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val id = (o["provider_id"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                    val name = o["provider_name"].cleanString() ?: return@mapNotNull null
                    val logo = o["logo_path"].cleanString() ?: return@mapNotNull null
                    val priority = (o["display_priority"] as? JsonPrimitive)?.intOrNull ?: 999
                    Triple(
                        StreamingProviderChip(id, name, "https://image.tmdb.org/t/p/w154$logo"),
                        if (id in preferredIds) 0 else 1,
                        priority
                    )
                }.sortedWith(compareBy({ it.second }, { it.third }))
                    .map { it.first }
                    .distinctBy { it.providerId }
                    .take(14)
            }
            if (parsed.isNotEmpty()) OmniSearchRepository.streamingProvidersCache[normRegion] = parsed
            parsed
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }
}

internal suspend fun OmniSearchRepository.fetchStreamingServiceTitlesImpl(
    providerId: Int,
    regionCode: String,
    mediaFilter: MediaType,
    tmdbApiKey: String? = null
): List<SearchResultItem> = withContext(Dispatchers.IO) {
    val normRegion = regionCode.trim().uppercase().ifBlank { "US" }
    val cacheKey = "stream_${providerId}_${normRegion}_${mediaFilter.name}"
    OmniSearchRepository.discoverShelfCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
    val wantMovie = mediaFilter == MediaType.ALL || mediaFilter == MediaType.MOVIE
    val wantTv = mediaFilter == MediaType.ALL || mediaFilter == MediaType.SHOW || mediaFilter == MediaType.ANIME
    val out = coroutineScope {
        val movieDef: kotlinx.coroutines.Deferred<List<SearchResultItem>>? = if (wantMovie) {
            async<List<SearchResultItem>> {
                NetworkPacer.withTmdbPacing {
                    runCatching {
                        val req = buildTmdbRequest(
                            "discover/movie?with_watch_providers=$providerId&watch_region=$normRegion&sort_by=popularity.desc&page=1",
                            tmdbApiKey
                        ) ?: return@runCatching emptyList()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) emptyList()
                            else {
                                val arr = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                                    ?.get("results") as? JsonArray ?: return@use emptyList()
                                parseTmdbDiscoverItems(arr, MediaType.MOVIE)
                            }
                        }
                    }.getOrDefault(emptyList())
                }
            }
        } else null
        val tvDef: kotlinx.coroutines.Deferred<List<SearchResultItem>>? = if (wantTv) {
            async<List<SearchResultItem>> {
                NetworkPacer.withTmdbPacing {
                    runCatching {
                        val genreClause = if (mediaFilter == MediaType.ANIME) "&with_genres=16&with_original_language=ja" else ""
                        val req = buildTmdbRequest(
                            "discover/tv?with_watch_providers=$providerId&watch_region=$normRegion&sort_by=popularity.desc&page=1$genreClause",
                            tmdbApiKey
                        ) ?: return@runCatching emptyList()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) emptyList()
                            else {
                                val arr = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                                    ?.get("results") as? JsonArray ?: return@use emptyList()
                                parseTmdbDiscoverItems(arr, if (mediaFilter == MediaType.ANIME) MediaType.ANIME else MediaType.SHOW)
                            }
                        }
                    }.getOrDefault(emptyList())
                }
            }
        } else null
        val movies = movieDef?.await().orEmpty()
        val shows = tvDef?.await().orEmpty()
        val interleaved = mutableListOf<SearchResultItem>()
        val maxLen = maxOf(movies.size, shows.size)
        for (i in 0 until maxLen) {
            if (i < shows.size) interleaved.add(shows[i])
            if (i < movies.size) interleaved.add(movies[i])
        }
        interleaved.distinctBy { "${it.mediaType}_${it.title.lowercase()}" }.take(20)
    }
    if (out.isNotEmpty()) OmniSearchRepository.discoverShelfCache[cacheKey] = out
    out
}

internal suspend fun OmniSearchRepository.fetchTop10TodayImpl(
    mediaFilter: MediaType,
    tmdbApiKey: String? = null
): List<SearchResultItem> = withContext(Dispatchers.IO) {
    val cacheKey = "top10_today_${mediaFilter.name}"
    OmniSearchRepository.discoverShelfCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
    val items = when (mediaFilter) {
        MediaType.ANIME -> fetchDiscoverAnimeShelves("trending", 1).take(10)
        MediaType.MANGA -> fetchDiscoverMangaShelves("trending", 1).take(10)
        MediaType.NOVEL -> fetchDiscoverNovelsShelves("trending_ln", 1).take(10)
        MediaType.BOOK -> fetchDiscoverBooksShelves("trending", 1).take(10)
        MediaType.GAME -> fetchDiscoverGamesShelves("top_rated", 1).take(10)
        MediaType.VISUAL_NOVEL -> fetchDiscoverVisualNovelsShelves("popular", 1).take(10)
        MediaType.COMIC -> fetchDiscoverComicsShelves("trending", 1).take(10)
        else -> NetworkPacer.withTmdbPacing {
            try {
                val seg = when (mediaFilter) {
                    MediaType.MOVIE -> "movie"
                    MediaType.SHOW -> "tv"
                    else -> "all"
                }
                val req = buildTmdbRequest("trending/$seg/day?language=en-US", tmdbApiKey)
                    ?: return@withTmdbPacing emptyList()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) emptyList()
                    else {
                        val arr = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                            ?.get("results") as? JsonArray ?: return@use emptyList()
                        parseTmdbDiscoverItems(arr, mediaFilter.takeIf { it != MediaType.ALL }).take(10)
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                emptyList()
            }
        }
    }
    if (items.isNotEmpty()) OmniSearchRepository.discoverShelfCache[cacheKey] = items
    items
}

internal suspend fun OmniSearchRepository.fetchCuratedDiscoverRowImpl(
    rowKey: String,
    tmdbApiKey: String? = null
): List<SearchResultItem> = withContext(Dispatchers.IO) {
    val cacheKey = "curated_$rowKey"
    OmniSearchRepository.discoverShelfCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
    val (endpoint, forcedType) = when (rowKey) {
        "under_90" -> "discover/movie?with_runtime.lte=90&with_runtime.gte=55&vote_average.gte=7.0&vote_count.gte=250&sort_by=popularity.desc&page=1" to MediaType.MOVIE
        "hidden_gems" -> "discover/movie?vote_average.gte=7.8&vote_count.gte=120&vote_count.lte=1200&sort_by=vote_average.desc&page=1" to MediaType.MOVIE
        "limited_series" -> "discover/tv?with_type=2&vote_average.gte=7.5&vote_count.gte=150&sort_by=popularity.desc&page=1" to MediaType.SHOW
        "decade_2020s" -> "discover/movie?primary_release_date.gte=2020-01-01&primary_release_date.lte=2029-12-31&vote_count.gte=500&sort_by=vote_average.desc&page=1" to MediaType.MOVIE
        "decade_2010s" -> "discover/movie?primary_release_date.gte=2010-01-01&primary_release_date.lte=2019-12-31&vote_count.gte=800&sort_by=vote_average.desc&page=1" to MediaType.MOVIE
        "decade_2000s" -> "discover/movie?primary_release_date.gte=2000-01-01&primary_release_date.lte=2009-12-31&vote_count.gte=800&sort_by=vote_average.desc&page=1" to MediaType.MOVIE
        else -> "discover/movie?primary_release_date.gte=1990-01-01&primary_release_date.lte=1999-12-31&vote_count.gte=600&sort_by=vote_average.desc&page=1" to MediaType.MOVIE
    }
    NetworkPacer.withTmdbPacing {
        try {
            val req = buildTmdbRequest(endpoint, tmdbApiKey) ?: return@withTmdbPacing emptyList()
            val items = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) emptyList()
                else {
                    val arr = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                        ?.get("results") as? JsonArray ?: return@use emptyList()
                    parseTmdbDiscoverItems(arr, forcedType)
                }
            }
            if (items.isNotEmpty()) OmniSearchRepository.discoverShelfCache[cacheKey] = items
            items
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }
}

internal suspend fun OmniSearchRepository.fetchTasteMatchedPicksImpl(
    seed: MediaCardSummary,
    tmdbApiKey: String? = null
): List<SearchResultItem> = withContext(Dispatchers.IO) {
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val cacheKey = "taste_${pref.name}_${seed.id}_${seed.mediaType.name}_${seed.tmdbId}_${seed.anilistId}"
    OmniSearchRepository.discoverShelfCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
    val items = when {
        seed.tmdbId != null && seed.tmdbId > 0L && (seed.mediaType == MediaType.MOVIE || seed.mediaType == MediaType.SHOW) -> {
            NetworkPacer.withTmdbPacing {
                runCatching {
                    val seg = if (seed.mediaType == MediaType.MOVIE) "movie" else "tv"
                    val req = buildTmdbRequest("$seg/${seed.tmdbId}/recommendations?language=en-US&page=1", tmdbApiKey)
                        ?: return@runCatching emptyList()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) emptyList()
                        else {
                            val arr = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                                ?.get("results") as? JsonArray ?: return@use emptyList()
                            parseTmdbDiscoverItems(arr, seed.mediaType)
                        }
                    }
                }.getOrDefault(emptyList())
            }
        }
        seed.anilistId != null && seed.anilistId > 0L -> {
            NetworkPacer.withAniListSearchPacing {
                runCatching {
                    val gql = """
                        query {
                            Media(id: ${seed.anilistId}) {
                                recommendations(sort: [RATING_DESC], perPage: 12) {
                                    nodes {
                                        mediaRecommendation {
                                            id idMal type format
                                            title { romaji english native }
                                            coverImage { extraLarge large }
                                            bannerImage averageScore
                                            startDate { year }
                                            episodes chapters
                                        }
                                    }
                                }
                            }
                        }
                    """.trimIndent()
                    val payload = buildJsonObject { put("query", gql) }
                    val req = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .header("User-Agent", "OmniTrack/1.0")
                        .post(payload.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) emptyList()
                        else {
                            val nodes = json.parseToJsonElement(resp.body?.string().orEmpty())
                                .jsonObject["data"]?.jsonObject?.get("Media")?.jsonObject
                                ?.get("recommendations")?.jsonObject?.get("nodes")?.jsonArray
                                ?: return@use emptyList()
                            nodes.mapNotNull { n ->
                                val rec = (n as? JsonObject)?.get("mediaRecommendation") as? JsonObject ?: return@mapNotNull null
                                val titleObj = rec["title"]?.jsonObject
                                val eng = titleObj?.get("english").cleanString()
                                val rom = titleObj?.get("romaji").cleanString()
                                val nat = titleObj?.get("native").cleanString()
                                val t = when (pref) {
                                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.ENGLISH -> eng ?: rom ?: nat
                                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.ROMAJI -> rom ?: eng ?: nat
                                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE -> nat ?: rom ?: eng
                                } ?: return@mapNotNull null
                                val cov = rec["coverImage"]?.jsonObject?.get("extraLarge").cleanString()
                                    ?: rec["coverImage"]?.jsonObject?.get("large").cleanString()
                                    ?: return@mapNotNull null
                                val fmt = rec["format"].cleanString()
                                val tp = rec["type"].cleanString()
                                val mType = when {
                                    tp == "MANGA" && fmt == "NOVEL" -> MediaType.NOVEL
                                    tp == "MANGA" -> MediaType.MANGA
                                    else -> MediaType.ANIME
                                }
                                SearchResultItem(
                                    title = t,
                                    nativeTitle = titleObj?.get("native").cleanString(),
                                    coverUrl = LosslessCoverMapper.toLosslessUrl(cov),
                                    bannerUrl = rec["bannerImage"].cleanString()?.let { LosslessCoverMapper.toLosslessUrl(it) },
                                    mediaType = mType,
                                    releaseYear = rec["startDate"]?.jsonObject?.get("year").cleanString(),
                                    communityScore = rec["averageScore"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.let { it / 10f },
                                    sourceProvider = "AniList",
                                    anilistId = rec["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
                                    malId = rec["idMal"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                                )
                            }
                        }
                    }
                }.getOrDefault(emptyList())
            }
        }
        else -> emptyList()
    }
    if (items.isNotEmpty()) OmniSearchRepository.discoverShelfCache[cacheKey] = items
    items
}
