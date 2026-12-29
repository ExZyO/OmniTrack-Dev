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

internal fun JsonElement?.artworkCleanString(): String? {
    if (this == null || this is JsonNull) return null
    val str = (this as? JsonPrimitive)?.contentOrNull?.trim() ?: return null
    return str.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) && it != "N/A" }
}

internal fun JsonElement?.artworkAsObj(): JsonObject? = this as? JsonObject

internal fun JsonElement?.artworkAsArr(): JsonArray? = this as? JsonArray

internal suspend fun ArtworkWaterfallRepository.searchArtworkCandidatesImpl(
    title: String,
    mediaType: MediaType,
    anilistId: Long?,
    malId: Long?,
    mangadexId: String?,
    nativeTitle: String?,
    romajiTitle: String?,
    originCountry: String?,
    defaultCoverUrl: String?,
    forceRefresh: Boolean,
    vndbId: String?,
    englishTitle: String?,
    steamAppId: Long?,
    openLibraryId: String?,
    hardcoverId: String?,
    bookAuthor: String?,
    comicVineId: Long?,
    initialCandidates: List<ArtworkCandidate>,
    onPartialResults: ((List<ArtworkCandidate>) -> Unit)?): List<ArtworkCandidate> = withContext(Dispatchers.IO) {
    if (title.isBlank()) return@withContext emptyList()
    val clean = ArtworkWaterfallRepository.cleanTitle(title)
    val coverPriority = preferenceManager?.getArtSourcePriority(mediaType)?.firstOrNull().orEmpty()
    val coverDisabled = preferenceManager?.getDisabledArtSources(mediaType)?.firstOrNull().orEmpty()
    val bannerPriority = preferenceManager?.getBannerArtSourcePriority(mediaType)?.firstOrNull().orEmpty()
    val bannerDisabled = preferenceManager?.getBannerDisabledArtSources(mediaType)?.firstOrNull().orEmpty()
    val cacheKey = "${mediaType.name}:${clean.lowercase()}:${anilistId ?: 0}:${malId ?: 0}:${mangadexId.orEmpty()}:${vndbId.orEmpty()}:${englishTitle.orEmpty()}:${steamAppId ?: 0}:${openLibraryId.orEmpty()}:${hardcoverId.orEmpty()}:${bookAuthor.orEmpty()}:${coverPriority.joinToString(",").hashCode()}:${coverDisabled.sorted().joinToString(",").hashCode()}:${bannerPriority.joinToString(",").hashCode()}:${bannerDisabled.sorted().joinToString(",").hashCode()}"

    fun normalizeSource(name: String): String = name.trim().lowercase()
        .removeSuffix(" graphql")
        .removeSuffix(" api")
        .removeSuffix(" kana")
        .trim()

    fun matchesArtSourceSetting(candidateSource: String, settingSource: String): Boolean {
        val src = normalizeSource(candidateSource)
        val cfg = normalizeSource(settingSource)
        if (src.isEmpty() || cfg.isEmpty()) return false
        return src == cfg || src.startsWith("$cfg ")
    }

    fun userPriorityIndex(candidateSource: String, isBanner: Boolean): Int {
        val priority = if (isBanner) bannerPriority else coverPriority
        if (priority.isEmpty()) return Int.MAX_VALUE
        val idx = priority.indexOfFirst { matchesArtSourceSetting(candidateSource, it) }
        return if (idx >= 0) idx else priority.size + 10
    }

    fun cleanArtBannerRank(candidate: ArtworkCandidate): Int {
        if (!candidate.isBanner) return 0
        if (candidate.isScreenshot) return 10
        return when (candidate.sourceName.lowercase()) {
            "steamgriddb" -> 0
            "wikimedia commons" -> 0
            "igdb artwork" -> 1
            "hardcover" -> 1
            "steam hero" -> 2
            "apple books" -> 2
            "steam background" -> 3
            "anilist" -> 4
            "open library" -> 4
            "steam" -> 5
            "default" -> 6
            else -> 7
        }
    }

    fun sortForType(list: List<ArtworkCandidate>): List<ArtworkCandidate> {
        return when (mediaType) {
            MediaType.MANGA, MediaType.NOVEL -> list.sortedWith(
                compareBy<ArtworkCandidate> { it.isBanner }
                    .thenBy { userPriorityIndex(it.sourceName, it.isBanner) }
                    .thenBy { candidate ->
                        if (candidate.isBanner) {
                            ArtworkWaterfallRepository.MANGA_BANNER_PRIORITY[candidate.sourceName] ?: 99
                        } else {
                            ArtworkWaterfallRepository.MANGA_COVER_PRIORITY[candidate.sourceName] ?: 99
                        }
                    }
            )
            MediaType.VISUAL_NOVEL, MediaType.GAME, MediaType.BOOK, MediaType.COMIC -> list.sortedWith(
                compareBy<ArtworkCandidate> { it.isBanner }
                    .thenBy { userPriorityIndex(it.sourceName, it.isBanner) }
                    .thenBy { cleanArtBannerRank(it) }
            )
            else -> list.sortedWith(
                compareBy<ArtworkCandidate> { it.isBanner }
                    .thenBy { userPriorityIndex(it.sourceName, it.isBanner) }
            )
        }
    }

    val lock = Any()
    val accumulated = LinkedHashMap<String, ArtworkCandidate>()

    fun mergeAndEmit(batch: List<ArtworkCandidate>): List<ArtworkCandidate> {
        val cleaned = batch
            .map { it.copy(url = LosslessCoverMapper.toLosslessUrl(it.url)) }
            .filter { cand ->
                val disabled = if (cand.isBanner) bannerDisabled else coverDisabled
                cand.url.isNotBlank() && (
                    cand.sourceName.equals("Default", ignoreCase = true) ||
                        disabled.none { matchesArtSourceSetting(cand.sourceName, it) }
                    )
            }
        if (cleaned.isEmpty()) return synchronized(lock) { sortForType(accumulated.values.toList()) }
        val snapshot = synchronized(lock) {
            for (cand in cleaned) {
                val prev = accumulated[cand.url]
                if (prev == null) {
                    accumulated[cand.url] = cand
                }
            }
            sortForType(accumulated.values.toList())
        }
        onPartialResults?.invoke(snapshot)
        return snapshot
    }

    if (initialCandidates.isNotEmpty()) {
        mergeAndEmit(initialCandidates)
    }

    if (!forceRefresh) {
        ArtworkWaterfallRepository.candidateCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { cached ->
            return@withContext mergeAndEmit(cached)
        }
    }

    if (!defaultCoverUrl.isNullOrBlank()) {
        mergeAndEmit(
            listOf(
                ArtworkCandidate(
                    url = defaultCoverUrl,
                    sourceName = "Default",
                    description = "Source Cover",
                    isBanner = false
                )
            )
        )
    }

    val sgdbKey = preferenceManager?.steamGridDbApiKey?.firstOrNull()?.ifBlank { null }
    val igdbId = preferenceManager?.igdbClientId?.firstOrNull()?.ifBlank { null }
    val igdbSecret = preferenceManager?.igdbClientSecret?.firstOrNull()?.ifBlank { null }

    fun CoroutineScope.launchProvider(
        providerName: String,
        timeoutMs: Long = 4500L,
        block: suspend () -> List<ArtworkCandidate>
    ) = launch {
        val startMs = System.currentTimeMillis()
        var errorMsg: String? = null
        val result = withTimeoutOrNull(timeoutMs) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMsg = e.javaClass.simpleName + ": " + (e.message ?: "unknown")
                emptyList()
            }
        }
        val elapsedMs = System.currentTimeMillis() - startMs
        if (result == null) {
            com.omnitrack.app.util.AppLogger.d("ArtworkWaterfall", "$providerName [$mediaType '$clean']: TIMEOUT (${elapsedMs}ms)")
        } else if (errorMsg != null) {
            com.omnitrack.app.util.AppLogger.d("ArtworkWaterfall", "$providerName [$mediaType '$clean']: ERROR $errorMsg (${elapsedMs}ms)")
        } else {
            com.omnitrack.app.util.AppLogger.d("ArtworkWaterfall", "$providerName [$mediaType '$clean']: count=${result.size} (${elapsedMs}ms)")
        }
        val batch = result.orEmpty()
        if (batch.isNotEmpty()) {
            mergeAndEmit(batch)
        }
    }

    coroutineScope {
        when (mediaType) {
            MediaType.MANGA, MediaType.NOVEL -> {
                val bridge = withTimeoutOrNull(3500L) {
                    fetchAniListRosettaBridge(
                        rawTitle = clean,
                        isAnime = false,
                        anilistId = anilistId,
                        malId = malId
                    )
                } ?: ArtworkWaterfallRepository.AniListBridgeData()
                if (bridge.candidates.isNotEmpty()) {
                    mergeAndEmit(bridge.candidates)
                }

                val effAnilistId = anilistId ?: bridge.anilistId
                val effMalId = malId ?: bridge.malId
                val wdNative = if (mediaType == MediaType.NOVEL && bridge.nativeTitle == null && nativeTitle.isNullOrBlank()) {
                    withTimeoutOrNull(2000L) { fetchWikidataNativeTitlesForArt(clean) }
                } else null
                val effOrigin = (originCountry ?: bridge.countryOfOrigin)?.uppercase()
                val effNative = bridge.nativeTitle ?: nativeTitle?.takeIf { it.isNotBlank() } ?: wdNative?.firstOrNull()
                val effRomaji = bridge.romajiTitle ?: romajiTitle?.takeIf { it.isNotBlank() }
                val effSynonyms = (bridge.synonyms + wdNative.orEmpty()).distinct()

                val koreanQuery = listOfNotNull(
                    effNative?.takeIf { ArtworkWaterfallRepository.containsHangul(it) },
                    effSynonyms.firstOrNull { ArtworkWaterfallRepository.containsHangul(it) },
                    clean.takeIf { ArtworkWaterfallRepository.containsHangul(it) }
                ).firstOrNull() ?: if (effOrigin != "JP" && !ArtworkWaterfallRepository.containsJapanese(clean)) clean else null

                val isChinese = effOrigin == "CN" ||
                    effOrigin == "TW" ||
                    ArtworkWaterfallRepository.containsHanzi(clean) ||
                    (effNative != null && ArtworkWaterfallRepository.containsHanzi(effNative)) ||
                    effSynonyms.any { ArtworkWaterfallRepository.containsHanzi(it) }
                val chineseQuery = listOfNotNull(
                    effSynonyms.firstOrNull { ArtworkWaterfallRepository.containsHanzi(it) && !ArtworkWaterfallRepository.containsJapanese(it) },
                    effNative?.takeIf { ArtworkWaterfallRepository.containsHanzi(it) },
                    effSynonyms.firstOrNull { ArtworkWaterfallRepository.containsHanzi(it) },
                    clean.takeIf { ArtworkWaterfallRepository.containsHanzi(it) }
                ).firstOrNull() ?: if (isChinese) clean else null

                val japaneseQuery = listOfNotNull(
                    effNative?.takeIf { ArtworkWaterfallRepository.containsJapanese(it) },
                    effSynonyms.firstOrNull { ArtworkWaterfallRepository.containsJapanese(it) },
                    clean.takeIf { ArtworkWaterfallRepository.containsJapanese(it) },
                    effRomaji?.takeIf { !ArtworkWaterfallRepository.containsHangul(it) },
                    clean.takeIf { !ArtworkWaterfallRepository.containsHangul(it) }
                ).firstOrNull()

                val altMangaDexTitle = listOfNotNull(
                    effRomaji,
                    effNative,
                    romajiTitle,
                    nativeTitle
                ).firstOrNull { it.isNotBlank() && !it.equals(clean, ignoreCase = true) }

                if (mediaType == MediaType.NOVEL) {
                    val hcToken = com.omnitrack.app.data.sync.TrackerTokenManager.cachedHardcoverToken
                    launchProvider("AppleBooks") { fetchAppleBooksCovers(title, bookAuthor) }
                    launchProvider("OpenLibrary") { fetchOpenLibraryEditionCovers(title, openLibraryId) }
                    launchProvider("GoogleBooks") { fetchGoogleBooksCovers(title) }
                    if (hcToken.isNotBlank()) {
                        launchProvider("Hardcover") { fetchHardcoverBookArt(title, bookAuthor, hcToken) }
                    }
                    launchProvider("RanobeDB") { fetchRanobeDbCovers(clean, effNative) }
                    if (bridge.candidates.none { it.isBanner }) {
                        launchProvider("AniListAdaptation") { fetchAniListAdaptationBanners(clean, effNative ?: wdNative?.firstOrNull()) }
                    }
                }
                launchProvider("MangaDex") {
                    fetchMangaDexCovers(
                        rawTitle = clean,
                        altTitle = altMangaDexTitle,
                        anilistId = effAnilistId,
                        malId = effMalId,
                        mangadexId = mangadexId
                    )
                }
                if (japaneseQuery != null && !ArtworkWaterfallRepository.containsHangul(japaneseQuery) && effOrigin != "KR" && effOrigin != "CN") {
                    launchProvider("BookWalker") { fetchBookWalkerCovers(japaneseQuery) }
                }
                launchProvider("Bangumi") { fetchBangumiCovers(japaneseQuery ?: chineseQuery ?: koreanQuery ?: clean, type = 1) }
                if (koreanQuery != null) {
                    val globalQuery = listOfNotNull(
                        bridge.englishTitle,
                        effRomaji,
                        clean
                    ).firstOrNull { !ArtworkWaterfallRepository.containsHangul(it) }
                    launchProvider("NaverWebtoon") { fetchNaverWebtoonCovers(koreanQuery, globalQuery) }
                }
                if (chineseQuery != null) {
                    launchProvider("Kuaikan") { fetchKuaikanCovers(chineseQuery) }
                }
                launchProvider("Kitsu") { fetchKitsuCovers(clean, isAnime = false) }
                launchProvider("Comick") { fetchComickCovers(clean) }
                if (effMalId != null && effMalId > 0) {
                    launchProvider("Jikan") { fetchJikanMangaPictures(effMalId) }
                }
            }

            MediaType.ANIME -> {
                val bridge = withTimeoutOrNull(3500L) {
                    fetchAniListRosettaBridge(
                        rawTitle = clean,
                        isAnime = true,
                        anilistId = anilistId,
                        malId = malId
                    )
                } ?: ArtworkWaterfallRepository.AniListBridgeData()
                if (bridge.candidates.isNotEmpty()) {
                    mergeAndEmit(bridge.candidates)
                }
                launchProvider("Bangumi") { fetchBangumiCovers(bridge.nativeTitle ?: bridge.romajiTitle ?: clean, type = 2) }
                launchProvider("Kitsu") { fetchKitsuCovers(clean, isAnime = true) }
                launchProvider("MangaDex") {
                    fetchMangaDexCovers(
                        rawTitle = clean,
                        altTitle = bridge.romajiTitle ?: romajiTitle,
                        anilistId = anilistId ?: bridge.anilistId,
                        malId = malId ?: bridge.malId,
                        mangadexId = mangadexId
                    )
                }
                launchProvider("TMDB") { fetchTmdbArtwork(clean, isMovie = false) }
            }

            MediaType.BOOK -> {
                launchProvider("AppleBooks") { fetchAppleBooksCovers(clean, bookAuthor) }
                launchProvider("OpenLibrary") { fetchOpenLibraryEditionCovers(clean, openLibraryId) }
                launchProvider("Wikimedia") { fetchWikimediaBookIllustrations(clean, bookAuthor) }
                val hcToken = com.omnitrack.app.data.sync.TrackerTokenManager.cachedHardcoverToken
                if (hcToken.isNotBlank()) {
                    launchProvider("Hardcover") { fetchHardcoverBookArt(clean, bookAuthor, hcToken, hardcoverId) }
                }
                launchProvider("GoogleBooks") { fetchGoogleBooksCovers(clean) }
                // Supplemental Light Novel / Web Novel providers so bound LNs imported as Books still find high-res art
                launchProvider("AniList") { fetchAniListCovers(clean, isAnime = false) }
                launchProvider("Bangumi") { fetchBangumiCovers(clean, type = 1) }
                launchProvider("MangaDex") { fetchMangaDexCovers(clean) }
            }

            MediaType.COMIC -> {
                launchProvider("ComicSources") {
                    com.omnitrack.app.data.enrichment.ComicEnrichmentSource(client)
                        .fetchComicArtworkCandidates(title, comicVineId, openLibraryId)
                }
            }

            MediaType.SHOW, MediaType.MOVIE -> {
                launchProvider("TVMaze") { fetchTvMazeCovers(title) }
                launchProvider("Bangumi") { fetchBangumiCovers(title, type = 2) }
                launchProvider("TMDB") { fetchTmdbArtwork(title, isMovie = (mediaType == MediaType.MOVIE)) }
            }

            MediaType.GAME -> {
                launchProvider("Steam") { fetchSteamCovers(title, steamAppId) }
                launchProvider("Bangumi") { fetchBangumiCovers(nativeTitle ?: romajiTitle ?: title, type = 4) }
                if (!sgdbKey.isNullOrBlank()) {
                    launchProvider("SteamGridDB") { fetchSteamGridDbArtwork(title, steamAppId, sgdbKey) }
                }
                if (!igdbId.isNullOrBlank() && !igdbSecret.isNullOrBlank()) {
                    launchProvider("IGDB") {
                        IgdbApiClient(client).fetchGameArtwork(igdbId, igdbSecret, title, null)
                            ?.toArtworkCandidates().orEmpty()
                    }
                }
            }

            MediaType.VISUAL_NOVEL -> {
                val vndbBundle = withTimeoutOrNull(4500L) {
                    fetchVndbArtwork(clean, vndbId, englishTitle) { partial ->
                        mergeAndEmit(partial)
                    }
                }
                val bestEnTitle = englishTitle?.takeIf { it.isNotBlank() }
                    ?: vndbBundle?.englishTitle?.takeIf { it.isNotBlank() }
                    ?: clean
                val bestNative = nativeTitle?.takeIf { it.isNotBlank() } ?: vndbBundle?.nativeTitle

                launchProvider("Steam") { fetchSteamCovers(bestEnTitle) }
                launchProvider("AniListAdaptation") { fetchAniListAdaptationBanners(bestEnTitle, bestNative) }
                launchProvider("Bangumi") { fetchBangumiCovers(bestNative ?: romajiTitle ?: clean, type = 4) }
                if (!sgdbKey.isNullOrBlank()) {
                    launchProvider("SteamGridDB") { fetchSteamGridDbArtwork(bestEnTitle, vndbBundle?.steamAppId, sgdbKey) }
                }
                if (!igdbId.isNullOrBlank() && !igdbSecret.isNullOrBlank()) {
                    launchProvider("IGDB") {
                        IgdbApiClient(client).fetchGameArtwork(igdbId, igdbSecret, bestEnTitle, vndbBundle?.igdbSlug)
                            ?.toArtworkCandidates().orEmpty()
                    }
                }
            }

            MediaType.FANFICTION -> {
                val fandomQuery = clean.ifBlank { title }
                launchProvider("AniListAnime") { fetchAniListCovers(fandomQuery, isAnime = true) }
                launchProvider("AniListManga") { fetchAniListCovers(fandomQuery, isAnime = false) }
                launchProvider("TMDBShow") { fetchTmdbArtwork(fandomQuery, isMovie = false) }
                launchProvider("TMDBMovie") { fetchTmdbArtwork(fandomQuery, isMovie = true) }
                launchProvider("Bangumi") { fetchBangumiCovers(fandomQuery, type = 1) }
                if (!sgdbKey.isNullOrBlank()) {
                    launchProvider("SteamGridDB") { fetchSteamGridDbArtwork(fandomQuery, null, sgdbKey) }
                }
                launchProvider("OpenLibrary") { fetchOpenLibraryEditionCovers(fandomQuery, null) }
            }

            MediaType.ALL -> {
                launchProvider("AniList") { fetchAniListCovers(title, isAnime = true) }
                launchProvider("TVMaze") { fetchTvMazeCovers(title) }
                launchProvider("Steam") { fetchSteamCovers(title) }
                launchProvider("Bangumi") { fetchBangumiCovers(title, type = 1) }
                launchProvider("TMDB") { fetchTmdbArtwork(title, isMovie = true) }
            }
        }
    }

    val normalized = synchronized(lock) { sortForType(accumulated.values.toList()) }
    if (normalized.any { !it.sourceName.equals("Default", ignoreCase = true) }) {
        ArtworkWaterfallRepository.candidateCache[cacheKey] = normalized
    }
    normalized
}

internal fun ArtworkWaterfallRepository.fetchAniListRosettaBridgeImpl(
    rawTitle: String,
    isAnime: Boolean,
    anilistId: Long?,
    malId: Long?): ArtworkWaterfallRepository.AniListBridgeData {
    val typeStr = if (isAnime) "ANIME" else "MANGA"
    var resolvedAnilistId: Long? = anilistId?.takeIf { it > 0 }
    var resolvedMalId: Long? = malId?.takeIf { it > 0 }
    var countryOfOrigin: String? = null
    var nativeTitle: String? = null
    var romajiTitle: String? = null
    var englishTitle: String? = null
    var synonyms: List<String> = emptyList()
    val candidates = mutableListOf<ArtworkCandidate>()

    fun extractMetadata(obj: JsonObject, primary: Boolean) {
        val idVal = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
        val idMalVal = obj["idMal"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
        val country = obj["countryOfOrigin"].artworkCleanString()
        val titleObj = obj["title"] as? JsonObject
        val eng = titleObj?.get("english").artworkCleanString()
        val rom = titleObj?.get("romaji").artworkCleanString()
        val nat = titleObj?.get("native").artworkCleanString()
        val synList = (obj["synonyms"] as? JsonArray)?.mapNotNull { it.artworkCleanString() } ?: emptyList()

        if (primary) {
            resolvedAnilistId = resolvedAnilistId ?: idVal
            resolvedMalId = resolvedMalId ?: idMalVal
            countryOfOrigin = countryOfOrigin ?: country
            nativeTitle = nativeTitle ?: nat
            romajiTitle = romajiTitle ?: rom
            englishTitle = englishTitle ?: eng
            if (synonyms.isEmpty()) synonyms = synList
        }

        val displayTitle = eng ?: rom ?: nat ?: rawTitle
        val coverObj = obj["coverImage"] as? JsonObject
        val coverUrl = coverObj?.get("extraLarge").artworkCleanString() ?: coverObj?.get("large").artworkCleanString()
        if (!coverUrl.isNullOrBlank()) {
            candidates.add(
                ArtworkCandidate(
                    url = coverUrl,
                    sourceName = "AniList",
                    description = if (primary) "HD Poster" else displayTitle,
                    isBanner = false
                )
            )
        }
        val bannerUrl = obj["bannerImage"].artworkCleanString()
        if (!bannerUrl.isNullOrBlank()) {
            candidates.add(
                ArtworkCandidate(
                    url = bannerUrl,
                    sourceName = "AniList",
                    description = "$displayTitle (Banner)",
                    isBanner = true
                )
            )
        }
    }

    // 1. Direct lookup by AniList ID or MAL ID
    try {
        if (resolvedAnilistId != null || resolvedMalId != null) {
            val directGql = if (resolvedAnilistId != null) {
                """
                    query (${'$'}id: Int) {
                        Media(id: ${'$'}id, type: $typeStr) {
                            id
                            idMal
                            countryOfOrigin
                            title { romaji english native }
                            synonyms
                            coverImage { extraLarge large }
                            bannerImage
                        }
                    }
                    """.trimIndent()
            } else {
                """
                    query (${'$'}idMal: Int) {
                        Media(idMal: ${'$'}idMal, type: $typeStr) {
                            id
                            idMal
                            countryOfOrigin
                            title { romaji english native }
                            synonyms
                            coverImage { extraLarge large }
                            bannerImage
                        }
                    }
                    """.trimIndent()
            }
            val directPayload = buildJsonObject {
                put("query", directGql)
                putJsonObject("variables") {
                    if (resolvedAnilistId != null) put("id", resolvedAnilistId!!)
                    else put("idMal", resolvedMalId!!)
                }
            }
            val directReq = Request.Builder()
                .url("https://graphql.anilist.co")
                .post(directPayload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(directReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val mediaObj = ((json.parseToJsonElement(body) as? JsonObject)
                        ?.get("data") as? JsonObject)
                        ?.get("Media") as? JsonObject
                    if (mediaObj != null) {
                        extractMetadata(mediaObj, primary = true)
                    }
                }
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
    }

    // 2. GraphQL search to gather all candidate variants and fill Rosetta bridge if direct ID was absent
    try {
        val searchGql = """
                query (${'$'}search: String, ${'$'}type: MediaType) {
                    Page(page: 1, perPage: 8) {
                        media(search: ${'$'}search, type: ${'$'}type) {
                            id
                            idMal
                            countryOfOrigin
                            title { romaji english native }
                            synonyms
                            coverImage { extraLarge large }
                            bannerImage
                        }
                    }
                }
            """.trimIndent()
        val searchPayload = buildJsonObject {
            put("query", searchGql)
            putJsonObject("variables") {
                put("search", rawTitle)
                put("type", typeStr)
            }
        }
        val searchReq = Request.Builder()
            .url("https://graphql.anilist.co")
            .post(searchPayload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(searchReq).execute().use { resp ->
            if (resp.isSuccessful) {
                val body = resp.body?.string().orEmpty()
                val mediaList = (((json.parseToJsonElement(body) as? JsonObject)
                    ?.get("data") as? JsonObject)
                    ?.get("Page") as? JsonObject)
                    ?.get("media") as? JsonArray

                if (!mediaList.isNullOrEmpty()) {
                    val needPrimaryMeta = nativeTitle == null && romajiTitle == null && countryOfOrigin == null
                    val bestMatchIdx = if (needPrimaryMeta) {
                        val idx = mediaList.indexOfFirst { elem ->
                            val obj = elem as? JsonObject ?: return@indexOfFirst false
                            val tObj = obj["title"] as? JsonObject
                            val syns = (obj["synonyms"] as? JsonArray)?.mapNotNull { it.artworkCleanString() } ?: emptyList()
                            val titles = listOfNotNull(
                                tObj?.get("english").artworkCleanString(),
                                tObj?.get("romaji").artworkCleanString(),
                                tObj?.get("native").artworkCleanString()
                            ) + syns
                            ArtworkWaterfallRepository.isTitleMatch(rawTitle, titles)
                        }
                        if (idx >= 0) idx else 0
                    } else -1

                    mediaList.forEachIndexed { idx, elem ->
                        val obj = elem as? JsonObject ?: return@forEachIndexed
                        extractMetadata(obj, primary = (idx == bestMatchIdx))
                    }
                }
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
    }

    return ArtworkWaterfallRepository.AniListBridgeData(
        anilistId = resolvedAnilistId,
        malId = resolvedMalId,
        countryOfOrigin = countryOfOrigin,
        nativeTitle = nativeTitle,
        romajiTitle = romajiTitle,
        englishTitle = englishTitle,
        synonyms = synonyms,
        candidates = candidates
    )
}

internal fun ArtworkWaterfallRepository.fetchAniListCoversImpl(title: String, isAnime: Boolean): List<ArtworkCandidate> {
    return fetchAniListRosettaBridge(rawTitle = ArtworkWaterfallRepository.cleanTitle(title), isAnime = isAnime).candidates
}

internal fun ArtworkWaterfallRepository.fetchMangaDexCoversByMangaIdImpl(mangaId: String): List<ArtworkCandidate> {
    return try {
        val request = Request.Builder()
            .url("https://api.mangadex.org/cover?manga[]=$mangaId&limit=100&order[volume]=desc")
            .header("User-Agent", "OmniTrack/1.0 (Android; https://github.com/ExZyO/OmniTrack)")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val body = response.body?.string() ?: return emptyList()
            val root = json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
            val data = root["data"] as? JsonArray ?: return emptyList()

            data.mapNotNull { elem ->
                val attrs = (elem as? JsonObject)?.get("attributes") as? JsonObject ?: return@mapNotNull null
                val fileName = attrs["fileName"].artworkCleanString() ?: return@mapNotNull null
                val volume = attrs["volume"].artworkCleanString()
                val locale = attrs["locale"].artworkCleanString()
                val volPart = volume?.takeIf { !it.equals("none", ignoreCase = true) }?.let { "Vol. $it" }
                val locPart = locale?.uppercase()
                val subtitle = listOfNotNull(volPart, locPart).joinToString(" ").ifBlank { "Official Cover" }
                ArtworkCandidate(
                    url = "https://uploads.mangadex.org/covers/$mangaId/$fileName",
                    sourceName = "MangaDex",
                    description = subtitle,
                    isBanner = false
                )
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        emptyList()
    }
}
