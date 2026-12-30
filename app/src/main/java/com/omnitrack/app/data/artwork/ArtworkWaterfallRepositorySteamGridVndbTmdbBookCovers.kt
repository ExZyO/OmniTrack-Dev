package com.omnitrack.app.data.artwork

import com.omnitrack.app.data.enrichment.IgdbApiClient
import com.omnitrack.app.data.enrichment.toArtworkCandidates
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PreferenceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

internal suspend fun ArtworkWaterfallRepository.fetchSteamGridDbArtworkImpl(
    title: String,
    steamAppId: Long?,
    apiKey: String): List<ArtworkCandidate> = coroutineScope {
    val cleanKey = apiKey.trim()
    if (cleanKey.isBlank()) return@coroutineScope emptyList()
    try {
        var sgdbGameId: Long? = null
        if (steamAppId != null && steamAppId > 0L) {
            val req = Request.Builder()
                .url("https://www.steamgriddb.com/api/v2/games/steam/$steamAppId")
                .header("Authorization", "Bearer $cleanKey")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val obj = json.parseToJsonElement(resp.body?.string() ?: "{}").artworkAsObj()
                    if (obj?.get("success")?.jsonPrimitive?.booleanOrNull == true) {
                        sgdbGameId = obj["data"].artworkAsObj()?.get("id")?.jsonPrimitive?.longOrNull
                    }
                }
            }
        }
        if (sgdbGameId == null && title.isNotBlank()) {
            val encoded = URLEncoder.encode(title.trim(), "UTF-8")
            val req = Request.Builder()
                .url("https://www.steamgriddb.com/api/v2/search/autocomplete/$encoded")
                .header("Authorization", "Bearer $cleanKey")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val obj = json.parseToJsonElement(resp.body?.string() ?: "{}").artworkAsObj()
                    if (obj?.get("success")?.jsonPrimitive?.booleanOrNull == true) {
                        sgdbGameId = obj["data"].artworkAsArr()?.firstOrNull().artworkAsObj()?.get("id")?.jsonPrimitive?.longOrNull
                    }
                }
            }
        }
        val targetId = sgdbGameId ?: return@coroutineScope emptyList()

        val heroesDeferred = async {
            withTimeoutOrNull(2500L) {
                val req = Request.Builder()
                    .url("https://www.steamgriddb.com/api/v2/heroes/game/$targetId")
                    .header("Authorization", "Bearer $cleanKey")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withTimeoutOrNull emptyList()
                    val obj = json.parseToJsonElement(resp.body?.string() ?: "{}").artworkAsObj() ?: return@withTimeoutOrNull emptyList()
                    if (obj["success"]?.jsonPrimitive?.booleanOrNull != true) return@withTimeoutOrNull emptyList()
                    val items = obj["data"].artworkAsArr() ?: return@withTimeoutOrNull emptyList()
                    val sorted = items.mapNotNull { it.artworkAsObj() }.sortedBy { it["humor"]?.jsonPrimitive?.booleanOrNull == true }
                    sorted.take(10).mapNotNull { o ->
                        val u = o["url"].artworkCleanString() ?: return@mapNotNull null
                        val isNsfw = o["nsfw"]?.jsonPrimitive?.booleanOrNull == true
                        ArtworkCandidate(
                            url = u,
                            sourceName = "SteamGridDB",
                            description = "Textless Hero Artwork",
                            isBanner = true,
                            isNsfw = isNsfw,
                            isScreenshot = false
                        )
                    }
                }
            }.orEmpty()
        }

        val gridsDeferred = async {
            withTimeoutOrNull(2500L) {
                val req = Request.Builder()
                    .url("https://www.steamgriddb.com/api/v2/grids/game/$targetId?dimensions=600x900")
                    .header("Authorization", "Bearer $cleanKey")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withTimeoutOrNull emptyList()
                    val obj = json.parseToJsonElement(resp.body?.string() ?: "{}").artworkAsObj() ?: return@withTimeoutOrNull emptyList()
                    if (obj["success"]?.jsonPrimitive?.booleanOrNull != true) return@withTimeoutOrNull emptyList()
                    val items = obj["data"].artworkAsArr() ?: return@withTimeoutOrNull emptyList()
                    items.take(8).mapNotNull { el ->
                        val o = el.artworkAsObj() ?: return@mapNotNull null
                        val u = o["url"].artworkCleanString() ?: return@mapNotNull null
                        val isNsfw = o["nsfw"]?.jsonPrimitive?.booleanOrNull == true
                        ArtworkCandidate(
                            url = u,
                            sourceName = "SteamGridDB",
                            description = "600x900 Grid Cover",
                            isBanner = false,
                            isNsfw = isNsfw
                        )
                    }
                }
            }.orEmpty()
        }

        heroesDeferred.await() + gridsDeferred.await()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}

internal suspend fun ArtworkWaterfallRepository.fetchVndbArtworkImpl(
    title: String,
    vndbId: String?,
    englishTitleHint: String?,
    onBatch: ((List<ArtworkCandidate>) -> Unit)?): ArtworkWaterfallRepository.VndbArtworkBundle? = coroutineScope {
    try {
        val payload = buildJsonObject {
            if (!vndbId.isNullOrBlank()) {
                put("filters", json.parseToJsonElement("[\"id\", \"=\", ${JsonPrimitive(vndbId)}]"))
                put("results", 1)
            } else {
                val q = englishTitleHint?.takeIf { it.isNotBlank() } ?: title
                put("filters", json.parseToJsonElement("[\"search\", \"=\", ${JsonPrimitive(q)}]"))
                put("sort", "votecount")
                put("reverse", true)
                put("results", 3)
            }
            put("fields", "id, title, alttitle, titles{lang,title,official,main}, olang, image{url,sexual,violence}, screenshots{url,sexual,violence}, extlinks{name,id}")
        }

        val request = Request.Builder()
            .url("https://api.vndb.org/kana/vn")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val results = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@coroutineScope null
            val responseStr = response.body?.string() ?: return@coroutineScope null
            val parsed = json.parseToJsonElement(responseStr).artworkAsObj() ?: return@coroutineScope null
            parsed["results"].artworkAsArr() ?: return@coroutineScope null
        }

        val immediateCandidates = mutableListOf<ArtworkCandidate>()
        var resolvedVnId: String? = null
        var resolvedEnTitle: String? = null
        var resolvedNativeTitle: String? = null
        var resolvedIgdbSlug: String? = null

        results.forEachIndexed { resIdx, node ->
            val obj = node.artworkAsObj() ?: return@forEachIndexed
            val vnId = obj["id"].artworkCleanString()
            val vnTitle = obj["title"].artworkCleanString() ?: title
            val olang = obj["olang"].artworkCleanString()
            if (resIdx == 0) {
                resolvedVnId = vnId
                val titlesArr = obj["titles"].artworkAsArr()
                resolvedEnTitle = titlesArr?.firstOrNull { el ->
                    val o = el.artworkAsObj() ?: return@firstOrNull false
                    val isOff = o["official"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() == true
                    val isMain = o["main"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() == true
                    o["lang"].artworkCleanString() == "en" && (isOff || isMain)
                }.artworkAsObj()?.get("title").artworkCleanString()
                    ?: titlesArr?.firstOrNull { it.artworkAsObj()?.get("lang").artworkCleanString() == "en" }.artworkAsObj()?.get("title").artworkCleanString()
                resolvedNativeTitle = obj["alttitle"].artworkCleanString()
                    ?: titlesArr?.firstOrNull { it.artworkAsObj()?.get("lang").artworkCleanString() == olang }.artworkAsObj()?.get("title").artworkCleanString()
                resolvedIgdbSlug = obj["extlinks"].artworkAsArr()?.firstOrNull {
                    it.artworkAsObj()?.get("name").artworkCleanString() == "igdb_game"
                }.artworkAsObj()?.get("id").artworkCleanString()
            }

            val imageObj = obj["image"].artworkAsObj()
            val coverUrl = imageObj?.get("url").artworkCleanString()
            val coverSex = imageObj?.get("sexual")?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: 0f
            val coverViol = imageObj?.get("violence")?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: 0f
            if (!coverUrl.isNullOrBlank()) {
                immediateCandidates.add(
                    ArtworkCandidate(
                        url = coverUrl,
                        sourceName = "VNDB",
                        description = vnTitle,
                        isBanner = false,
                        isNsfw = coverSex > 0.45f || coverViol > 0.9f
                    )
                )
            }

            val screenshots = obj["screenshots"].artworkAsArr()
            screenshots?.forEachIndexed { idx, shot ->
                val shotObj = shot.artworkAsObj()
                val shotUrl = shotObj?.get("url").artworkCleanString()
                val sSex = shotObj?.get("sexual")?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: 0f
                val sViol = shotObj?.get("violence")?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: 0f
                if (!shotUrl.isNullOrBlank()) {
                    immediateCandidates.add(
                        ArtworkCandidate(
                            url = shotUrl,
                            sourceName = "VNDB Screenshot",
                            description = "$vnTitle (Screenshot ${idx + 1})",
                            isBanner = true,
                            isNsfw = sSex > 0.45f || sViol > 0.9f,
                            isScreenshot = true
                        )
                    )
                }
            }
        }

        if (immediateCandidates.isNotEmpty()) {
            onBatch?.invoke(immediateCandidates)
        }

        val topId = resolvedVnId ?: return@coroutineScope ArtworkWaterfallRepository.VndbArtworkBundle(
            candidates = immediateCandidates,
            englishTitle = resolvedEnTitle,
            nativeTitle = resolvedNativeTitle,
            igdbSlug = resolvedIgdbSlug
        )

        // Parallel VNDB /release queries: (1) Steam AppID lookup via extlink="steam", (2) Official package edition covers
        val steamDeferred = async {
            withTimeoutOrNull(2500L) {
                val relPayload = buildJsonObject {
                    put("filters", json.parseToJsonElement("[\"and\",[\"vn\",\"=\",[\"id\",\"=\",\"$topId\"]],[\"extlink\",\"=\",\"steam\"]]"))
                    put("fields", "title,released,official,patch,extlinks{name,id}")
                    put("results", 15)
                    put("sort", "released")
                }.toString()
                val relReq = Request.Builder()
                    .url("https://api.vndb.org/kana/release")
                    .post(relPayload.toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(relReq).execute().use { relResp ->
                    val relBody = relResp.body?.string()
                    if (!relResp.isSuccessful || relBody.isNullOrBlank()) return@withTimeoutOrNull null
                    val relArr = json.parseToJsonElement(relBody).artworkAsObj()?.get("results").artworkAsArr()
                    relArr?.firstOrNull { rEl ->
                        val rObj = rEl.artworkAsObj() ?: return@firstOrNull false
                        val rDate = rObj["released"].artworkCleanString()
                        val isOfficial = rObj["official"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: true
                        val isPatch = rObj["patch"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                        val hasSteam = rObj["extlinks"].artworkAsArr()?.any { it.artworkAsObj()?.get("name").artworkCleanString() == "steam" } == true
                        hasSteam && isOfficial && !isPatch && !rDate.isNullOrBlank() && !rDate.equals("TBA", true) && rDate <= "2099-01-01" && !rObj["title"].artworkCleanString().orEmpty().contains("reboot", true)
                    }.artworkAsObj()?.get("extlinks").artworkAsArr()?.firstOrNull { it.artworkAsObj()?.get("name").artworkCleanString() == "steam" }.artworkAsObj()?.get("id").artworkCleanString()?.toLongOrNull()
                        ?: relArr?.firstNotNullOfOrNull { rEl ->
                            val rObj = rEl.artworkAsObj() ?: return@firstNotNullOfOrNull null
                            if (rObj["title"].artworkCleanString().orEmpty().contains("reboot", true)) null
                            else rObj["extlinks"].artworkAsArr()?.firstOrNull { it.artworkAsObj()?.get("name").artworkCleanString() == "steam" }.artworkAsObj()?.get("id").artworkCleanString()?.toLongOrNull()
                        }
                }
            }
        }

        val editionsDeferred = async {
            withTimeoutOrNull(2500L) {
                val imgPayload = buildJsonObject {
                    put("filters", json.parseToJsonElement("[\"vn\",\"=\",[\"id\",\"=\",\"$topId\"]]"))
                    put("fields", "title,images{url,type,sexual,violence}")
                    put("results", 20)
                }.toString()
                val imgReq = Request.Builder()
                    .url("https://api.vndb.org/kana/release")
                    .post(imgPayload.toRequestBody("application/json".toMediaType()))
                    .build()
                val edList = mutableListOf<ArtworkCandidate>()
                client.newCall(imgReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        val arr = json.parseToJsonElement(body).artworkAsObj()?.get("results").artworkAsArr()
                        arr?.forEach { relEl ->
                            val rObj = relEl.artworkAsObj() ?: return@forEach
                            val relTitle = rObj["title"].artworkCleanString() ?: "Release Edition"
                            rObj["images"].artworkAsArr()?.forEach { imgEl ->
                                val io = imgEl.artworkAsObj() ?: return@forEach
                                val iType = io["type"].artworkCleanString()?.lowercase()
                                if (iType == "pkgfront" || iType == "dig") {
                                    val u = io["url"].artworkCleanString() ?: return@forEach
                                    val iSex = io["sexual"]?.jsonPrimitive?.floatOrNull ?: 0f
                                    val iViol = io["violence"]?.jsonPrimitive?.floatOrNull ?: 0f
                                    edList.add(
                                        ArtworkCandidate(
                                            url = u,
                                            sourceName = "VNDB Edition",
                                            description = relTitle,
                                            isBanner = false,
                                            isNsfw = iSex > 0.45f || iViol > 0.9f
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                edList.distinctBy { it.url }.take(10)
            }.orEmpty()
        }

        val steamAppId = steamDeferred.await()
        val editionCovers = editionsDeferred.await()
        val releaseBatch = mutableListOf<ArtworkCandidate>()
        releaseBatch.addAll(editionCovers)

        if (steamAppId != null) {
            val labelTitle = resolvedEnTitle ?: title
            releaseBatch.add(
                ArtworkCandidate(
                    url = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$steamAppId/library_600x900_2x.jpg",
                    sourceName = "Steam",
                    description = "$labelTitle (Steam 600x900 Capsule)",
                    isBanner = false
                )
            )
            releaseBatch.add(
                ArtworkCandidate(
                    url = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$steamAppId/library_hero.jpg",
                    sourceName = "Steam Hero",
                    description = "$labelTitle (Steam Hero Banner)",
                    isBanner = true,
                    isScreenshot = false
                )
            )
            withTimeoutOrNull(2000L) {
                try {
                    val dReq = Request.Builder().url("https://store.steampowered.com/api/appdetails?appids=$steamAppId").get().build()
                    client.newCall(dReq).execute().use { dResp ->
                        if (dResp.isSuccessful) {
                            val dParsed = json.parseToJsonElement(dResp.body?.string().orEmpty()).artworkAsObj()
                            val appData = dParsed?.get(steamAppId.toString()).artworkAsObj()?.get("data").artworkAsObj()
                            val bgRaw = appData?.get("background_raw").artworkCleanString() ?: appData?.get("background").artworkCleanString()
                            if (!bgRaw.isNullOrBlank()) {
                                releaseBatch.add(
                                    ArtworkCandidate(
                                        url = bgRaw,
                                        sourceName = "Steam Background",
                                        description = "$labelTitle (Key Backdrop)",
                                        isBanner = true,
                                        isScreenshot = false
                                    )
                                )
                            }
                            val hdr = appData?.get("header_image").artworkCleanString()
                            if (!hdr.isNullOrBlank()) {
                                releaseBatch.add(
                                    ArtworkCandidate(
                                        url = hdr,
                                        sourceName = "Steam",
                                        description = "$labelTitle (Store Header)",
                                        isBanner = true,
                                        isScreenshot = false
                                    )
                                )
                            }
                        }
                    }
                } catch (_: Exception) {}
            }
        }

        if (releaseBatch.isNotEmpty()) {
            onBatch?.invoke(releaseBatch)
        }

        ArtworkWaterfallRepository.VndbArtworkBundle(
            candidates = immediateCandidates + releaseBatch,
            steamAppId = steamAppId,
            englishTitle = resolvedEnTitle,
            nativeTitle = resolvedNativeTitle,
            igdbSlug = resolvedIgdbSlug
        )
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        null
    }
}

internal suspend fun ArtworkWaterfallRepository.fetchTmdbArtworkImpl(title: String, isMovie: Boolean): List<ArtworkCandidate> {
    return try {
        val apiKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim().takeIf { it.isNotBlank() }
            ?: return emptyList()
        val cleanTitle = title.replace(Regex("[:\\-_–—]"), " ").replace(Regex("\\s+"), " ").trim()
        val encoded = URLEncoder.encode(cleanTitle.ifBlank { title }, "UTF-8")
        val endpoint = if (isMovie) "movie" else "tv"
        val url = "https://api.themoviedb.org/3/search/$endpoint?api_key=$apiKey&query=$encoded"

        val request = Request.Builder().url(url).get().build()
        val candidates = mutableListOf<ArtworkCandidate>()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val responseStr = response.body?.string() ?: return emptyList()
            val parsed = json.parseToJsonElement(responseStr).jsonObject
            val results = parsed["results"]?.jsonArray ?: return emptyList()

            for (elem in results.take(4)) {
                val obj = elem.jsonObject
                val tmdbId = obj["id"].artworkCleanString()
                val itemTitle = obj["title"].artworkCleanString()
                    ?: obj["name"].artworkCleanString()
                    ?: title

                val posterPath = obj["poster_path"].artworkCleanString()
                if (!posterPath.isNullOrBlank()) {
                    candidates.add(
                        ArtworkCandidate(
                            url = "https://image.tmdb.org/t/p/original$posterPath",
                            sourceName = "TMDb",
                            description = itemTitle,
                            isBanner = false
                        )
                    )
                }
                val backdropPath = obj["backdrop_path"].artworkCleanString()
                if (!backdropPath.isNullOrBlank()) {
                    candidates.add(
                        ArtworkCandidate(
                            url = "https://image.tmdb.org/t/p/original$backdropPath",
                            sourceName = "TMDb",
                            description = "$itemTitle (Backdrop)",
                            isBanner = true
                        )
                    )
                }

                if (!tmdbId.isNullOrBlank()) {
                    try {
                        val imagesUrl = "https://api.themoviedb.org/3/$endpoint/$tmdbId/images?api_key=$apiKey&include_image_language=en,ja,null"
                        val imgRequest = Request.Builder().url(imagesUrl).get().build()
                        client.newCall(imgRequest).execute().use { imgResponse ->
                            if (imgResponse.isSuccessful) {
                                val imgBody = imgResponse.body?.string().orEmpty()
                                val imgObj = json.parseToJsonElement(imgBody).jsonObject
                                imgObj["posters"]?.jsonArray?.take(6)?.forEach { p ->
                                    val path = p.jsonObject["file_path"].artworkCleanString()
                                    if (!path.isNullOrBlank()) {
                                        candidates.add(
                                            ArtworkCandidate(
                                                url = "https://image.tmdb.org/t/p/original$path",
                                                sourceName = "TMDb",
                                                description = "$itemTitle (Poster)",
                                                isBanner = false
                                            )
                                        )
                                    }
                                }
                                imgObj["backdrops"]?.jsonArray?.take(6)?.forEach { b ->
                                    val path = b.jsonObject["file_path"].artworkCleanString()
                                    if (!path.isNullOrBlank()) {
                                        candidates.add(
                                            ArtworkCandidate(
                                                url = "https://image.tmdb.org/t/p/original$path",
                                                sourceName = "TMDb",
                                                description = "$itemTitle (Backdrop)",
                                                isBanner = true
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }
            }
        }
        candidates.distinctBy { it.url }
    } catch (_: Exception) {
        emptyList()
    }
}

internal fun ArtworkWaterfallRepository.fetchAppleBooksCoversImpl(title: String, bookAuthor: String?): List<ArtworkCandidate> {
    return try {
        val term = listOfNotNull(title.trim(), bookAuthor?.split(",")?.firstOrNull()?.trim()).joinToString(" ")
        val encoded = URLEncoder.encode(term, "UTF-8")
        val url = "https://itunes.apple.com/search?term=$encoded&media=ebook&limit=8"
        val request = Request.Builder().url(url).header("User-Agent", "OmniTrack/1.0").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val results = (json.parseToJsonElement(response.body?.string().orEmpty()) as? JsonObject)
                ?.get("results") as? JsonArray ?: return emptyList()
            results.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val rawCov = o["artworkUrl100"].artworkCleanString() ?: o["artworkUrl60"].artworkCleanString() ?: return@mapNotNull null
                val hiRes = rawCov.replace("100x100bb", "1200x1200bb")
                    .replace("60x60bb", "1200x1200bb")
                    .replace("http://", "https://")
                val bookTitle = o["trackName"].artworkCleanString() ?: o["collectionName"].artworkCleanString() ?: title
                ArtworkCandidate(
                    url = hiRes,
                    sourceName = "Apple Books",
                    description = bookTitle,
                    isBanner = false
                )
            }.distinctBy { it.url }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

internal fun ArtworkWaterfallRepository.fetchOpenLibraryEditionCoversImpl(title: String, openLibraryId: String?): List<ArtworkCandidate> {
    val out = mutableListOf<ArtworkCandidate>()
    val cleanWork = openLibraryId?.trim()?.substringAfterLast("/")?.takeIf { it.matches(Regex("^OL\\d+W$")) }
    if (cleanWork != null) {
        try {
            val edReq = Request.Builder()
                .url("https://openlibrary.org/works/$cleanWork/editions.json?limit=18")
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            client.newCall(edReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val entries = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                        ?.get("entries") as? JsonArray
                    entries?.forEach { el ->
                        val o = el as? JsonObject ?: return@forEach
                        val covId = (o["covers"] as? JsonArray)?.firstOrNull()?.let { c ->
                            (c as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull
                        }?.takeIf { it > 0 } ?: return@forEach
                        val edTitle = o["title"].artworkCleanString() ?: title
                        val pub = (o["publishers"] as? JsonArray)?.firstOrNull()?.artworkCleanString()
                        out.add(
                            ArtworkCandidate(
                                url = "https://covers.openlibrary.org/b/id/$covId-L.jpg",
                                sourceName = "Open Library",
                                description = listOfNotNull(edTitle, pub).joinToString(" · "),
                                isBanner = false
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
        }
    }
    try {
        val encoded = URLEncoder.encode(title, "UTF-8")
        val url = "https://openlibrary.org/search.json?title=$encoded&limit=8"
        val request = Request.Builder().url(url).header("User-Agent", "OmniTrack/1.0").get().build()
        client.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
                val root = json.parseToJsonElement(response.body?.string().orEmpty()) as? JsonObject
                val docs = root?.get("docs") as? JsonArray
                docs?.forEach { doc ->
                    val docObj = doc as? JsonObject ?: return@forEach
                    val bookTitle = docObj["title"].artworkCleanString() ?: title
                    val coverId = docObj["cover_i"].artworkCleanString()
                    if (!coverId.isNullOrBlank()) {
                        out.add(
                            ArtworkCandidate(
                                url = "https://covers.openlibrary.org/b/id/$coverId-L.jpg",
                                sourceName = "Open Library",
                                description = bookTitle,
                                isBanner = false
                            )
                        )
                    }
                }
            }
        }
    } catch (_: Exception) {
    }
    return out.distinctBy { it.url }
}

internal fun ArtworkWaterfallRepository.fetchWikimediaBookIllustrationsImpl(title: String, bookAuthor: String?): List<ArtworkCandidate> {
    return try {
        fun resolveSlug(): String? {
            val directSlug = URLEncoder.encode(title.trim().replace(" ", "_"), "UTF-8").replace("+", "%20")
            val sumReq = Request.Builder()
                .url("https://en.wikipedia.org/api/rest_v1/page/summary/$directSlug")
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .get()
                .build()
            client.newCall(sumReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val o = json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject
                    val type = o?.get("type").artworkCleanString()
                    if (type != "disambiguation" && o?.get("title").artworkCleanString() != null) {
                        return o?.get("title").artworkCleanString()
                    }
                }
            }
            val searchQ = listOfNotNull(title.trim(), bookAuthor?.split(",")?.firstOrNull()?.trim(), "book")
                .joinToString(" ")
            val enc = URLEncoder.encode(searchQ, "UTF-8")
            val sReq = Request.Builder()
                .url("https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$enc&format=json&srlimit=3")
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .get()
                .build()
            client.newCall(sReq).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val sArr = ((json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                    ?.get("query") as? JsonObject)?.get("search") as? JsonArray
                return (sArr?.firstOrNull() as? JsonObject)?.get("title").artworkCleanString()
            }
        }

        val pageTitle = resolveSlug() ?: return emptyList()
        val safeSlug = URLEncoder.encode(pageTitle.replace(" ", "_"), "UTF-8").replace("+", "%20")
        val mediaReq = Request.Builder()
            .url("https://en.wikipedia.org/api/rest_v1/page/media-list/$safeSlug")
            .header("User-Agent", "OmniTrack/1.0 (Android)")
            .get()
            .build()
        val fileNames = client.newCall(mediaReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val items = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                ?.get("items") as? JsonArray ?: return emptyList()
            items.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                if (o["type"].artworkCleanString() != "image") return@mapNotNull null
                val fName = o["title"].artworkCleanString() ?: return@mapNotNull null
                val lower = fName.lowercase()
                if (lower.endsWith(".svg") || "commons-logo" in lower || "wiki" in lower ||
                    "ambox" in lower || "symbol" in lower || "flag_of" in lower || "edit-clear" in lower
                ) return@mapNotNull null
                fName
            }.take(10)
        }
        if (fileNames.isEmpty()) return emptyList()

        val joined = URLEncoder.encode(fileNames.joinToString("|"), "UTF-8")
        val infoReq = Request.Builder()
            .url("https://en.wikipedia.org/w/api.php?action=query&titles=$joined&prop=imageinfo&iiprop=url|size&iiurlwidth=1200&format=json")
            .header("User-Agent", "OmniTrack/1.0 (Android)")
            .get()
            .build()
        val candidates = mutableListOf<ArtworkCandidate>()
        client.newCall(infoReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val pages = ((json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                ?.get("query") as? JsonObject)?.get("pages") as? JsonObject ?: return emptyList()
            pages.values.forEach { el ->
                val pObj = el as? JsonObject ?: return@forEach
                val ii = (pObj["imageinfo"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return@forEach
                val url = ii["url"].artworkCleanString() ?: return@forEach
                if (url.endsWith(".svg", ignoreCase = true)) return@forEach
                val w = (ii["width"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull ?: 0
                val h = (ii["height"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull ?: 0
                if (w < 420 || h < 260) return@forEach
                val isWide = w > (h * 1.15f)
                val label = pObj["title"].artworkCleanString()?.removePrefix("File:")?.substringBeforeLast(".")?.replace('_', ' ')
                candidates.add(
                    ArtworkCandidate(
                        url = url,
                        sourceName = "Wikimedia Commons",
                        description = label,
                        isBanner = isWide,
                        isScreenshot = !isWide
                    )
                )
            }
        }
        candidates.distinctBy { it.url }
    } catch (_: Exception) {
        emptyList()
    }
}

internal suspend fun ArtworkWaterfallRepository.fetchHardcoverBookArtImpl(
    title: String,
    bookAuthor: String?,
    token: String,
    hardcoverId: String?): List<ArtworkCandidate> {
    return try {
        val details = com.omnitrack.app.data.enrichment.HardcoverApiClient(client)
            .fetchBookDetails(token, hardcoverId, title, bookAuthor) ?: return emptyList()
        val urls = buildList {
            details.editionCoverUrls.forEach { if (it.isNotBlank()) add(it) }
            details.coverUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
        }.distinct()
        urls.mapIndexed { idx, rawUrl ->
            ArtworkCandidate(
                url = LosslessCoverMapper.toLosslessUrl(rawUrl),
                sourceName = "Hardcover",
                description = if (idx == 0) details.title else "${details.title} (Edition ${idx + 1})",
                isBanner = false
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}

@Volatile
private var googleBooksCooldownUntilMs: Long = 0L

internal fun ArtworkWaterfallRepository.fetchGoogleBooksCoversImpl(title: String): List<ArtworkCandidate> {
    if (System.currentTimeMillis() < googleBooksCooldownUntilMs) return emptyList()
    return try {
        val encoded = URLEncoder.encode(title, "UTF-8")
        val url = "https://www.googleapis.com/books/v1/volumes?q=$encoded&maxResults=8"
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            if (response.code == 429) {
                val retryAfterSec = response.header("Retry-After")?.toLongOrNull()?.coerceIn(15L, 300L) ?: 60L
                googleBooksCooldownUntilMs = System.currentTimeMillis() + retryAfterSec * 1000L
                return emptyList()
            }
            if (!response.isSuccessful) return emptyList()
            val bodyStr = response.body?.string() ?: return emptyList()
            val root = json.parseToJsonElement(bodyStr) as? JsonObject ?: return emptyList()
            val items = root["items"] as? JsonArray ?: return emptyList()
            val candidates = mutableListOf<ArtworkCandidate>()
            for (item in items) {
                val volumeInfo = (item as? JsonObject)?.get("volumeInfo") as? JsonObject ?: continue
                val bookTitle = volumeInfo["title"].artworkCleanString() ?: title
                val imageLinks = volumeInfo["imageLinks"] as? JsonObject ?: continue
                val thumbnail = imageLinks["extraLarge"].artworkCleanString()
                    ?: imageLinks["large"].artworkCleanString()
                    ?: imageLinks["medium"].artworkCleanString()
                    ?: imageLinks["thumbnail"].artworkCleanString()
                if (!thumbnail.isNullOrBlank()) {
                    val highRes = thumbnail.replace("http://", "https://")
                        .replace(Regex("&zoom=[1-5]"), "&zoom=0")
                    candidates.add(
                        ArtworkCandidate(
                            url = highRes,
                            sourceName = "Google Books",
                            description = bookTitle,
                            isBanner = false
                        )
                    )
                }
            }
            candidates
        }
    } catch (_: Exception) {
        emptyList()
    }
}
