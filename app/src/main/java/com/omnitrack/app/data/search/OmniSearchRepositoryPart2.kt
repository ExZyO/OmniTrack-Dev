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

internal suspend fun OmniSearchRepository.searchBangumi(
    query: String,
    type: Int,
    defaultType: MediaType
): List<SearchResultItem> = NetworkPacer.withBangumiPacing {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://api.bgm.tv/search/subject/$encoded?type=$type&responseGroup=medium&max_results=8")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withBangumiPacing emptyList()
            val body = response.body?.string() ?: return@withBangumiPacing emptyList()
            val root = json.parseToJsonElement(body).jsonObject
            val list = root["list"]?.jsonArray ?: return@withBangumiPacing emptyList()

            list.mapNotNull { node ->
                val obj = node.jsonObject
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
                val nameCn = obj["name_cn"].cleanString()
                val nameOrig = obj["name"].cleanString() ?: return@mapNotNull null
                val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
                val (title, nativeTitle) = when (pref) {
                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE -> {
                        nameOrig to (if (!nameCn.isNullOrBlank() && nameCn != nameOrig) nameCn else null)
                    }
                    else -> {
                        val enOrOrig = if (!nameOrig.isNullOrBlank()) nameOrig else nameCn ?: "Title"
                        enOrOrig to (if (!nameCn.isNullOrBlank() && nameCn != enOrOrig) nameCn else null)
                    }
                }

                val images = obj["images"]?.jsonObject
                val cover = images?.get("large").cleanString()
                    ?: images?.get("common").cleanString()
                    ?: return@mapNotNull null

                val summary = OmniSearchRepository.cleanSynopsis(obj["summary"].cleanString())
                val score = obj["rating"]?.jsonObject?.get("score")?.jsonPrimitive?.contentOrNull?.toFloatOrNull()
                val airDate = obj["air_date"].cleanString()
                val year = airDate?.split("-")?.firstOrNull()?.cleanString()

                SearchResultItem(
                    title = title,
                    nativeTitle = nativeTitle,
                    synopsis = summary,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(cover),
                    mediaType = defaultType,
                    releaseYear = year,
                    communityScore = score,
                    sourceProvider = "Bangumi",
                    bangumiId = id,
                    searchAliases = mergeSearchAliases(nameOrig, nameCn)
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("OmniSearchRepository", "Search exception for $query: ${e.message}")
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchShowsAndMovies(
    query: String,
    tmdbApiKey: String?,
    preferType: MediaType? = null
): List<SearchResultItem> {
    val results = mutableListOf<SearchResultItem>()
    val effectiveTmdbKey = tmdbApiKey?.trim()?.takeIf { it.isNotBlank() }
        ?: com.omnitrack.app.data.preferences.PreferenceManager.cachedTmdbApiKey.trim()
    if (effectiveTmdbKey.isNotBlank()) {
        results.addAll(searchTmdb(query, effectiveTmdbKey, preferType))
    }
    if (results.isEmpty()) {
        // Keyless Public Fallbacks if TMDb is unreachable:
        // TV Shows -> TVMaze (zero-key open API)
        if (preferType == null || preferType == MediaType.SHOW || preferType == MediaType.ALL) {
            results.addAll(searchTvMaze(query))
        }
        currentCoroutineContext().ensureActive()
        // Movies -> Cinemeta (zero-key public IMDb catalog)
        if (preferType == null || preferType == MediaType.MOVIE || preferType == MediaType.ALL) {
            results.addAll(searchCinemetaMovies(query))
        }
    }
    return results
}

internal suspend fun OmniSearchRepository.searchCinemetaMovies(query: String): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://v3-cinemeta.strem.io/catalog/movie/top/search=$encoded.json"
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withGeneralPacing emptyList()
            val body = response.body?.string() ?: return@withGeneralPacing emptyList()
            val root = json.parseToJsonElement(body).jsonObject
            val metas = root["metas"]?.jsonArray ?: return@withGeneralPacing emptyList()

            metas.mapNotNull { node ->
                val obj = node.jsonObject
                val title = obj["name"].cleanString() ?: return@mapNotNull null
                val rawPoster = obj["poster"].cleanString() ?: return@mapNotNull null
                val rawBanner = obj["background"].cleanString()
                // Upgrade metahub /small/ thumbnails to /medium/ for crystal clear poster resolution
                val poster = rawPoster.replace("/small/", "/medium/")
                val banner = rawBanner?.replace("/small/", "/medium/")
                val year = obj["releaseInfo"].cleanString() ?: obj["year"].cleanString()
                val score = obj["imdbRating"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()
                val desc = OmniSearchRepository.cleanSynopsis(obj["description"].cleanString())

                SearchResultItem(
                    title = title,
                    synopsis = desc,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(poster),
                    bannerUrl = banner?.let { LosslessCoverMapper.toLosslessUrl(it) },
                    mediaType = MediaType.MOVIE,
                    releaseYear = year,
                    communityScore = score,
                    sourceProvider = "Cinemeta"
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("OmniSearchRepository", "Search exception for $query: ${e.message}")
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchTmdb(
    query: String,
    apiKey: String,
    preferType: MediaType? = null
): List<SearchResultItem> = NetworkPacer.withTmdbPacing {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = if (preferType == MediaType.MOVIE) {
            "https://api.themoviedb.org/3/search/movie?api_key=$apiKey&query=$encoded"
        } else if (preferType == MediaType.SHOW) {
            "https://api.themoviedb.org/3/search/tv?api_key=$apiKey&query=$encoded"
        } else {
            "https://api.themoviedb.org/3/search/multi?api_key=$apiKey&query=$encoded"
        }

        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withTmdbPacing emptyList()
            val body = response.body?.string() ?: return@withTmdbPacing emptyList()
            val root = json.parseToJsonElement(body).jsonObject
            val results = root["results"]?.jsonArray ?: return@withTmdbPacing emptyList()

            results.mapNotNull { node ->
                val obj = node.jsonObject
                val mediaTypeStr = obj["media_type"].cleanString()
                val type = when {
                    preferType != null -> preferType
                    mediaTypeStr == "tv" -> MediaType.SHOW
                    mediaTypeStr == "movie" -> MediaType.MOVIE
                    else -> MediaType.SHOW
                }

                val title = obj["name"].cleanString()
                    ?: obj["title"].cleanString()
                    ?: return@mapNotNull null

                val nativeTitle = obj["original_name"].cleanString()
                    ?: obj["original_title"].cleanString()

                val posterPath = obj["poster_path"].cleanString() ?: return@mapNotNull null
                val backdropPath = obj["backdrop_path"].cleanString()
                val cover = "https://image.tmdb.org/t/p/original$posterPath"
                val banner = backdropPath?.let { "https://image.tmdb.org/t/p/original$it" }

                val synopsis = OmniSearchRepository.cleanSynopsis(obj["overview"].cleanString())
                val score = obj["vote_average"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()
                val date = obj["first_air_date"].cleanString()
                    ?: obj["release_date"].cleanString()
                val year = date?.split("-")?.firstOrNull()?.cleanString()
                val tmdbId = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()

                SearchResultItem(
                    title = title,
                    nativeTitle = nativeTitle,
                    synopsis = synopsis,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(cover),
                    bannerUrl = banner?.let { LosslessCoverMapper.toLosslessUrl(it) },
                    mediaType = type,
                    releaseYear = year,
                    communityScore = score,
                    sourceProvider = "TMDb",
                    tmdbId = tmdbId
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("OmniSearchRepository", "Search exception for $query: ${e.message}")
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchTvdbSkyHookAnime(query: String): List<SearchResultItem> {
    val cacheKey = "tvdb_anime:${query.lowercase().trim()}"
    OmniSearchRepository.providerSearchCache[cacheKey]?.let { return it }
    return NetworkPacer.coalesce(cacheKey) {
        OmniSearchRepository.providerSearchCache[cacheKey]?.let { return@coalesce it }
        NetworkPacer.withGeneralPacing {
            try {
                val encoded = URLEncoder.encode(query, "UTF-8")
                val url = "https://skyhook.sonarr.tv/v1/tvdb/search/en/?term=$encoded"
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "OmniTrack/1.0")
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withGeneralPacing emptyList()
                    val body = response.body?.string() ?: return@withGeneralPacing emptyList()
                    val items = json.parseToJsonElement(body).jsonArray
                    val parsed = items.mapNotNull { node ->
                        val obj = node.jsonObject
                        val title = obj["title"].cleanString() ?: return@mapNotNull null
                        val aniListIds = obj["aniListIds"]?.jsonArray?.mapNotNull {
                            it.jsonPrimitive.contentOrNull?.toLongOrNull()
                        }.orEmpty()
                        val malIds = obj["malIds"]?.jsonArray?.mapNotNull {
                            it.jsonPrimitive.contentOrNull?.toLongOrNull()
                        }.orEmpty()
                        val genres = obj["genres"]?.jsonArray?.mapNotNull {
                            it.jsonPrimitive.contentOrNull
                        }.orEmpty()
                        val country = obj["originalCountry"].cleanString().orEmpty()
                        val isAnime = aniListIds.isNotEmpty() ||
                            malIds.isNotEmpty() ||
                            genres.any { it.equals("Anime", ignoreCase = true) } ||
                            (country.equals("jpn", ignoreCase = true) && genres.any { it.equals("Animation", ignoreCase = true) })
                        if (!isAnime) return@mapNotNull null

                        val images = obj["images"]?.jsonArray.orEmpty()
                        var posterUrl: String? = null
                        var bannerUrl: String? = null
                        for (imgNode in images) {
                            val imgObj = imgNode.jsonObject
                            val cType = imgObj["coverType"].cleanString()
                            val u = imgObj["url"].cleanString() ?: continue
                            if (cType.equals("Poster", ignoreCase = true) && posterUrl == null) {
                                posterUrl = u
                            } else if (cType.equals("Fanart", ignoreCase = true) && bannerUrl == null) {
                                bannerUrl = u
                            } else if (cType.equals("Banner", ignoreCase = true) && bannerUrl == null) {
                                bannerUrl = u
                            }
                        }
                        if (posterUrl.isNullOrBlank()) return@mapNotNull null

                        val tmdbId = obj["tmdbId"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                        val synopsis = OmniSearchRepository.cleanSynopsis(obj["overview"].cleanString())
                        val releaseYear = obj["firstAired"].cleanString()?.take(4)
                        val score = obj["rating"]?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull?.toFloatOrNull()

                        SearchResultItem(
                            title = title,
                            synopsis = synopsis,
                            coverUrl = LosslessCoverMapper.toLosslessUrl(posterUrl),
                            bannerUrl = bannerUrl?.let { LosslessCoverMapper.toLosslessUrl(it) },
                            mediaType = MediaType.ANIME,
                            releaseYear = releaseYear,
                            communityScore = score,
                            sourceProvider = "TVDB",
                            anilistId = aniListIds.firstOrNull(),
                            malId = malIds.firstOrNull(),
                            tmdbId = tmdbId
                        )
                    }
                    if (parsed.isNotEmpty()) {
                        OmniSearchRepository.providerSearchCache[cacheKey] = parsed
                    }
                    parsed
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.w("OmniSearchRepository", "TVDB SkyHook anime search failed for $query: ${e.message}")
                emptyList()
            }
        }
    }
}

internal suspend fun OmniSearchRepository.searchTmdbAnime(
    query: String,
    customTmdbKey: String? = null
): List<SearchResultItem> {
    val cacheKey = "tmdb_anime:${query.lowercase().trim()}"
    OmniSearchRepository.providerSearchCache[cacheKey]?.let { return it }
    val apiKey = customTmdbKey?.trim()?.takeIf { it.isNotBlank() }
        ?: com.omnitrack.app.data.preferences.PreferenceManager.cachedTmdbApiKey.trim()
    if (apiKey.isBlank()) return emptyList()
    return NetworkPacer.coalesce(cacheKey) {
        OmniSearchRepository.providerSearchCache[cacheKey]?.let { return@coalesce it }
        coroutineScope {
            val encoded = URLEncoder.encode(query, "UTF-8")
            suspend fun queryEndpoint(endpoint: String): List<SearchResultItem> = NetworkPacer.withTmdbPacing {
                try {
                    val url = "https://api.themoviedb.org/3/search/$endpoint?api_key=$apiKey&query=$encoded"
                    val request = Request.Builder().url(url).get().build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@withTmdbPacing emptyList()
                        val body = response.body?.string() ?: return@withTmdbPacing emptyList()
                        val results = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray
                            ?: return@withTmdbPacing emptyList()
                        results.mapNotNull { node ->
                            val obj = node.jsonObject
                            val genres = obj["genre_ids"]?.jsonArray?.mapNotNull {
                                it.jsonPrimitive.contentOrNull?.toIntOrNull()
                            }.orEmpty()
                            val origLang = obj["original_language"].cleanString()
                            val origCountries = obj["origin_country"]?.jsonArray?.mapNotNull {
                                it.jsonPrimitive.contentOrNull
                            }.orEmpty()
                            val isAnime = 16 in genres && (origLang == "ja" || origCountries.any { it.equals("JP", ignoreCase = true) })
                            if (!isAnime) return@mapNotNull null

                            val title = obj["name"].cleanString() ?: obj["title"].cleanString() ?: return@mapNotNull null
                            val nativeTitle = obj["original_name"].cleanString() ?: obj["original_title"].cleanString()
                            val posterPath = obj["poster_path"].cleanString() ?: return@mapNotNull null
                            val backdropPath = obj["backdrop_path"].cleanString()
                            val date = obj["first_air_date"].cleanString() ?: obj["release_date"].cleanString()
                            val tmdbId = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()

                            SearchResultItem(
                                title = title,
                                nativeTitle = nativeTitle,
                                synopsis = OmniSearchRepository.cleanSynopsis(obj["overview"].cleanString()),
                                coverUrl = LosslessCoverMapper.toLosslessUrl("https://image.tmdb.org/t/p/original$posterPath"),
                                bannerUrl = backdropPath?.let { LosslessCoverMapper.toLosslessUrl("https://image.tmdb.org/t/p/original$it") },
                                mediaType = MediaType.ANIME,
                                releaseYear = date?.split("-")?.firstOrNull()?.cleanString(),
                                communityScore = obj["vote_average"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull(),
                                sourceProvider = "TMDb",
                                tmdbId = tmdbId
                            )
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    emptyList()
                }
            }
            val combined = listOf(async { queryEndpoint("tv") }, async { queryEndpoint("movie") }).awaitAll().flatten()
            if (combined.isNotEmpty()) {
                OmniSearchRepository.providerSearchCache[cacheKey] = combined
            }
            combined
        }
    }
}

internal suspend fun OmniSearchRepository.searchTvMaze(query: String): List<SearchResultItem> = NetworkPacer.withGeneralPacing {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://api.tvmaze.com/search/shows?q=$encoded")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withGeneralPacing emptyList()
            val body = response.body?.string() ?: return@withGeneralPacing emptyList()
            val list = json.parseToJsonElement(body).jsonArray

            list.mapNotNull { node ->
                val show = node.jsonObject["show"]?.jsonObject ?: return@mapNotNull null
                val title = show["name"].cleanString() ?: return@mapNotNull null
                val image = show["image"]?.jsonObject
                val cover = image?.get("original").cleanString()
                    ?: image?.get("medium").cleanString()
                    ?: return@mapNotNull null

                val summary = OmniSearchRepository.cleanSynopsis(show["summary"].cleanString())
                val score = show["rating"]?.jsonObject?.get("average")?.jsonPrimitive?.contentOrNull?.toFloatOrNull()
                val premiered = show["premiered"].cleanString()
                val year = premiered?.split("-")?.firstOrNull()?.cleanString()

                SearchResultItem(
                    title = title,
                    synopsis = summary,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(cover),
                    mediaType = MediaType.SHOW,
                    releaseYear = year,
                    communityScore = score,
                    sourceProvider = "TVMaze"
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("OmniSearchRepository", "Search exception for $query: ${e.message}")
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchSteam(query: String): List<SearchResultItem> = NetworkPacer.withSteamPacing {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://store.steampowered.com/api/storesearch/?term=$encoded&l=english&cc=US")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withSteamPacing emptyList()
            val body = response.body?.string() ?: return@withSteamPacing emptyList()
            val root = json.parseToJsonElement(body) as? JsonObject ?: return@withSteamPacing emptyList()
            val items = root["items"] as? JsonArray ?: return@withSteamPacing emptyList()

            items.mapNotNull { node ->
                val obj = node as? JsonObject ?: return@mapNotNull null
                val appId = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
                val name = obj["name"].cleanString() ?: return@mapNotNull null

                // High-res Steam 600x900 vertical capsule artwork
                val cover = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/library_600x900_2x.jpg"
                val banner = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/library_hero.jpg"

                SearchResultItem(
                    title = name,
                    coverUrl = LosslessCoverMapper.toLosslessUrl(cover),
                    bannerUrl = LosslessCoverMapper.toLosslessUrl(banner),
                    mediaType = MediaType.GAME,
                    sourceProvider = "Steam",
                    steamAppId = appId,
                    platform = "PC"
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("OmniSearchRepository", "Search exception for $query: ${e.message}")
        emptyList()
    }
}

internal suspend fun OmniSearchRepository.searchIgdbGames(query: String): List<SearchResultItem> {
    val id = com.omnitrack.app.data.preferences.PreferenceManager.cachedIgdbClientId
    val secret = com.omnitrack.app.data.preferences.PreferenceManager.cachedIgdbClientSecret
    if (id.isBlank() || secret.isBlank()) return emptyList()
    return com.omnitrack.app.data.enrichment.IgdbApiClient(client).searchGames(id, secret, query, limit = 16)
}

internal suspend fun OmniSearchRepository.fetchDiscoverGamesShelvesImpl(shelf: String, page: Int = 1): List<SearchResultItem> = withContext(Dispatchers.IO) {
    val safePage = page.coerceAtLeast(1)
    val id = com.omnitrack.app.data.preferences.PreferenceManager.cachedIgdbClientId
    val secret = com.omnitrack.app.data.preferences.PreferenceManager.cachedIgdbClientSecret
    if (id.isNotBlank() && secret.isNotBlank()) {
        val igdbItems = com.omnitrack.app.data.enrichment.IgdbApiClient(client)
            .fetchDiscoverGames(id, secret, shelf, limit = 16, offset = (safePage - 1) * 16)
        if (igdbItems.isNotEmpty()) return@withContext igdbItems
    }
    if (safePage > 1) return@withContext emptyList()
    // Keyless Steam Featured Categories fallback
    NetworkPacer.withSteamPacing {
        try {
            val req = Request.Builder()
                .url("https://store.steampowered.com/api/featuredcategories/?l=english&cc=US")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withSteamPacing emptyList()
                val body = resp.body?.string() ?: return@withSteamPacing emptyList()
                val root = json.parseToJsonElement(body) as? JsonObject ?: return@withSteamPacing emptyList()
                val catKey = when (shelf.lowercase()) {
                    "top_rated" -> "top_sellers"
                    "upcoming" -> "coming_soon"
                    else -> "new_releases"
                }
                val arr = (root[catKey] as? JsonObject)?.get("items") as? JsonArray ?: return@withSteamPacing emptyList()
                arr.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val appId = o["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
                    val name = o["name"].cleanString() ?: return@mapNotNull null
                    SearchResultItem(
                        title = name,
                        coverUrl = LosslessCoverMapper.toLosslessUrl("https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/library_600x900_2x.jpg"),
                        bannerUrl = LosslessCoverMapper.toLosslessUrl("https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/library_hero.jpg"),
                        mediaType = MediaType.GAME,
                        sourceProvider = "Steam",
                        steamAppId = appId,
                        platform = "PC"
                    )
                }.distinctBy { it.steamAppId }.take(16)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }
}
