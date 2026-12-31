package com.omnitrack.app.data.sync

import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.dao.SyncQueueDao
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.SyncQueueEntity
import com.omnitrack.app.data.enrichment.HardcoverApiClient
import com.omnitrack.app.data.enrichment.IgdbApiClient
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.network.NetworkPacer
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

// Split from TrackerSyncEngine.kt (pure move, no behaviour change). See review packet.

internal suspend fun TrackerSyncEngine.importHardcoverLibraryImpl(
    onStatus: (String) -> Unit = {}
): BookImportSummary = withContext(Dispatchers.IO) {
    val token = tokenManager.tokens.firstOrNull()?.hardcoverToken?.trim().orEmpty()
    if (token.isBlank()) {
        return@withContext BookImportSummary(0, 0, "Connect your Hardcover API token first")
    }
    onStatus("Fetching Hardcover library...")
    val hcClient = com.omnitrack.app.data.enrichment.HardcoverApiClient(client)
    val records = hcClient.pullUserBooks(token)
    if (records.isEmpty()) {
        return@withContext BookImportSummary(0, 0, hcClient.lastError ?: "0 books returned from Hardcover")
    }
    var imported = 0
    var updated = 0
    for (rec in records) {
        val existing = repository.findExistingMedia(
            hardcoverId = rec.hardcoverId,
            isbn = rec.isbn13,
            title = rec.title,
            mediaType = com.omnitrack.app.data.model.MediaType.BOOK
        )
        if (existing != null) {
            val mergedStatus = if (existing.status == com.omnitrack.app.data.model.TrackingStatus.PLAN_TO_TRACK &&
                rec.status != com.omnitrack.app.data.model.TrackingStatus.PLAN_TO_TRACK
            ) {
                rec.status
            } else existing.status
            val nextProgress = if (existing.currentProgress <= 0.0 && rec.currentPage > 0.0) {
                rec.currentPage
            } else existing.currentProgress
            val next = existing.copy(
                hardcoverId = existing.hardcoverId ?: rec.hardcoverId,
                isbn = existing.isbn ?: rec.isbn13,
                bookAuthor = existing.bookAuthor ?: rec.author,
                coverUrl = existing.coverUrl.takeIf { it.isNotBlank() } ?: rec.coverUrl.orEmpty(),
                releaseYear = existing.releaseYear ?: rec.releaseYear,
                totalProgress = if (existing.id > 0L && existing.id in PreferenceManager.cachedManualTotalProgressIds) existing.totalProgress else existing.totalProgress ?: rec.pages?.toDouble(),
                currentProgress = nextProgress,
                userRating = existing.userRating ?: rec.userRating10,
                status = mergedStatus
            )
            if (next != existing) {
                repository.updateMedia(next)
                updated++
            }
        } else {
            repository.insertMedia(
                MediaItemEntity(
                    title = rec.title,
                    coverUrl = rec.coverUrl.orEmpty(),
                    releaseYear = rec.releaseYear,
                    mediaType = com.omnitrack.app.data.model.MediaType.BOOK,
                    status = rec.status,
                    currentProgress = rec.currentPage,
                    totalProgress = rec.pages?.toDouble(),
                    userRating = rec.userRating10,
                    hardcoverId = rec.hardcoverId,
                    isbn = rec.isbn13,
                    bookAuthor = rec.author,
                    bookFormat = "HARDCOVER"
                )
            )
            imported++
        }
    }
    onStatus("Hardcover: imported $imported, updated $updated books")
    BookImportSummary(imported = imported, updated = updated)
}

internal suspend fun TrackerSyncEngine.importSteamLibraryImpl(
    onStatus: (String) -> Unit = {}
): SteamImportSummary = withContext(Dispatchers.IO) {
    val tokens = tokenManager.tokens.firstOrNull()
    val apiKey = tokens?.steamApiKey?.trim().orEmpty()
    val rawSteamId = tokens?.steamId64?.trim().orEmpty()
    if (apiKey.isBlank() || rawSteamId.isBlank()) {
        return@withContext SteamImportSummary(0, 0, "Connect Steam API Key & SteamID64 first")
    }

    val resolvedSteamId = TrackerAccountVerifier.resolveSteamId(rawSteamId, apiKey) ?: rawSteamId
    if (resolvedSteamId.isBlank()) {
        return@withContext SteamImportSummary(0, 0, "Could not resolve SteamID64")
    }

    data class SteamOwnedGame(
        val appId: Long,
        val name: String,
        val playtimeMinutes: Int
    )

    onStatus("Fetching Steam owned games...")
    val fetchResult: Pair<List<SteamOwnedGame>, String?> = NetworkPacer.withGeneralPacing {
        try {
            val url = "https://api.steampowered.com/IPlayerService/GetOwnedGames/v0001/" +
                "?key=${URLEncoder.encode(apiKey, "UTF-8")}" +
                "&steamid=${URLEncoder.encode(resolvedSteamId, "UTF-8")}" +
                "&include_appinfo=1&include_played_free_games=1&format=json"

            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withGeneralPacing emptyList<SteamOwnedGame>() to "Steam API error HTTP ${response.code}"
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return@withGeneralPacing emptyList<SteamOwnedGame>() to "Empty response from Steam API"
                }
                val root = json.parseToJsonElement(body).asSafeObj()
                val gamesArr = root?.get("response").asSafeObj()?.get("games").asSafeArr()
                    ?: return@withGeneralPacing emptyList<SteamOwnedGame>() to
                        "No Steam games returned — ensure Steam Game Details privacy is Public"

                val parsed = gamesArr.mapNotNull { elem ->
                    val obj = elem.asSafeObj() ?: return@mapNotNull null
                    val appId = obj["appid"].asSafeLong()?.takeIf { it > 0L } ?: return@mapNotNull null
                    val name = obj["name"].asSafeStr() ?: return@mapNotNull null
                    val mins = obj["playtime_forever"].asSafeInt() ?: 0
                    SteamOwnedGame(appId = appId, name = name, playtimeMinutes = mins)
                }.sortedByDescending { it.playtimeMinutes }

                parsed to null
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList<SteamOwnedGame>() to (e.message ?: "Steam import failed")
        }
    }

    val (ownedGames, fetchError) = fetchResult
    if (fetchError != null) {
        return@withContext SteamImportSummary(0, 0, fetchError)
    }
    if (ownedGames.isEmpty()) {
        return@withContext SteamImportSummary(0, 0, "0 owned games found on Steam account")
    }

    var imported = 0
    var updated = 0

    for (g in ownedGames) {
        val steamHours = ((g.playtimeMinutes / 6.0).roundToInt() / 10.0)
        val existing = repository.findExistingMedia(
            steamAppId = g.appId,
            title = g.name,
            mediaType = com.omnitrack.app.data.model.MediaType.GAME
        )
        if (existing != null) {
            val nextSteamId = existing.steamAppId ?: g.appId
            val nextHours = maxOf(existing.playtimeHours, steamHours)
            val nextProgress = maxOf(existing.currentProgress, steamHours)
            val existingPlatforms = existing.platforms?.split(",")
                ?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            val nextPlatforms = if (existingPlatforms.isEmpty()) {
                "PC"
            } else if (existingPlatforms.none { it.equals("PC", ignoreCase = true) }) {
                (existingPlatforms + "PC").joinToString(", ")
            } else {
                existing.platforms
            }
            val nextStatus = if (nextHours > 0.0 &&
                existing.status == com.omnitrack.app.data.model.TrackingStatus.PLAN_TO_TRACK
            ) {
                com.omnitrack.app.data.model.TrackingStatus.IN_PROGRESS
            } else {
                existing.status
            }
            val changed = existing.copy(
                steamAppId = nextSteamId,
                playtimeHours = nextHours,
                currentProgress = nextProgress,
                platforms = nextPlatforms,
                platform = existing.platform ?: "PC",
                status = nextStatus
            )
            if (changed != existing) {
                repository.updateMedia(changed)
                updated++
            }
        } else {
            val cover = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/${g.appId}/library_600x900_2x.jpg"
            val hero = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/${g.appId}/library_hero.jpg"
            val status = if (steamHours > 0.0) {
                com.omnitrack.app.data.model.TrackingStatus.IN_PROGRESS
            } else {
                com.omnitrack.app.data.model.TrackingStatus.PLAN_TO_TRACK
            }
            repository.insertMedia(
                MediaItemEntity(
                    title = g.name,
                    coverUrl = cover,
                    bannerUrl = hero,
                    mediaType = com.omnitrack.app.data.model.MediaType.GAME,
                    status = status,
                    playtimeHours = steamHours,
                    currentProgress = steamHours,
                    platform = "PC",
                    platforms = "PC",
                    steamAppId = g.appId
                )
            )
            imported++
        }
    }

    onStatus("Steam: imported $imported, updated $updated games")
    SteamImportSummary(imported = imported, updated = updated)
}

internal suspend fun TrackerSyncEngine.smartMergeIncomingItem(incoming: MediaItemEntity): TrackerSyncEngine.MergeOutcome =
    smartMergeIncomingItemWithId(incoming).first

internal suspend fun TrackerSyncEngine.smartMergeIncomingItemWithId(incoming: MediaItemEntity): Pair<TrackerSyncEngine.MergeOutcome, Long> {
    val existing = repository.findExistingMedia(
        anilistId = incoming.anilistId,
        malId = incoming.malId,
        tmdbId = incoming.tmdbId,
        vndbId = incoming.vndbId,
        igdbId = incoming.igdbId,
        steamAppId = incoming.steamAppId,
        openLibraryId = incoming.openLibraryId,
        hardcoverId = incoming.hardcoverId,
        isbn = incoming.isbn,
        title = incoming.title,
        mediaType = incoming.mediaType
    )
    if (existing == null) {
        val insertedId = repository.insertMedia(incoming)
        return TrackerSyncEngine.MergeOutcome.IMPORTED to insertedId
    }

    val bannerDisabled = existing.artworkRole == "DISABLE_BANNER" || existing.customBannerPath == "NONE"
    val nextCover = if ((existing.coverUrl.isBlank() || existing.coverUrl.contains("placeholder")) && incoming.coverUrl.isNotBlank()) {
        incoming.coverUrl
    } else {
        existing.coverUrl
    }
    val nextBanner = if (!bannerDisabled && existing.bannerUrl.isNullOrBlank() && !incoming.bannerUrl.isNullOrBlank()) {
        incoming.bannerUrl
    } else {
        existing.bannerUrl
    }
    val nextProgress = maxOf(existing.currentProgress, incoming.currentProgress)
    val nextPlaytime = maxOf(existing.playtimeHours, incoming.playtimeHours)
    val nextTotal = if (existing.id > 0L && existing.id in PreferenceManager.cachedManualTotalProgressIds) existing.totalProgress else existing.totalProgress?.takeIf { it > 0.0 } ?: incoming.totalProgress
    val nextRating = existing.userRating ?: incoming.userRating
    val nextStatus = when {
        incoming.status == com.omnitrack.app.data.model.TrackingStatus.COMPLETED &&
            (existing.status == com.omnitrack.app.data.model.TrackingStatus.PLAN_TO_TRACK ||
                (existing.status == com.omnitrack.app.data.model.TrackingStatus.IN_PROGRESS &&
                    nextProgress >= (nextTotal ?: 1.0))) -> com.omnitrack.app.data.model.TrackingStatus.COMPLETED
        existing.status == com.omnitrack.app.data.model.TrackingStatus.PLAN_TO_TRACK &&
            incoming.status != com.omnitrack.app.data.model.TrackingStatus.PLAN_TO_TRACK -> incoming.status
        else -> existing.status
    }

    val changed = existing.copy(
        nativeTitle = existing.nativeTitle ?: incoming.nativeTitle,
        synopsis = existing.synopsis?.takeIf { it.isNotBlank() } ?: incoming.synopsis,
        coverUrl = nextCover,
        bannerUrl = nextBanner,
        releaseYear = existing.releaseYear ?: incoming.releaseYear,
        bookAuthor = existing.bookAuthor ?: incoming.bookAuthor,
        platform = existing.platform ?: incoming.platform,
        platforms = existing.platforms ?: incoming.platforms,
        anilistId = existing.anilistId ?: incoming.anilistId,
        malId = existing.malId ?: incoming.malId,
        tmdbId = existing.tmdbId ?: incoming.tmdbId,
        traktId = existing.traktId ?: incoming.traktId,
        simklId = existing.simklId ?: incoming.simklId,
        bangumiId = existing.bangumiId ?: incoming.bangumiId,
        comickId = existing.comickId ?: incoming.comickId,
        vndbId = existing.vndbId ?: incoming.vndbId,
        igdbId = existing.igdbId ?: incoming.igdbId,
        steamAppId = existing.steamAppId ?: incoming.steamAppId,
        openLibraryId = existing.openLibraryId ?: incoming.openLibraryId,
        hardcoverId = existing.hardcoverId ?: incoming.hardcoverId,
        isbn = existing.isbn ?: incoming.isbn,
        currentProgress = nextProgress,
        totalProgress = nextTotal,
        volumesProgress = maxOf(existing.volumesProgress, incoming.volumesProgress),
        rewatchCount = maxOf(existing.rewatchCount, incoming.rewatchCount),
        personalNotes = existing.personalNotes?.takeIf { it.isNotBlank() } ?: incoming.personalNotes,
        startedAtMs = existing.startedAtMs ?: incoming.startedAtMs,
        finishedAtMs = existing.finishedAtMs ?: incoming.finishedAtMs,
        playtimeHours = nextPlaytime,
        userRating = nextRating,
        communityScore = existing.communityScore ?: incoming.communityScore,
        status = nextStatus
    )
    return if (changed != existing) {
        repository.updateMedia(changed)
        TrackerSyncEngine.MergeOutcome.UPDATED to existing.id
    } else {
        TrackerSyncEngine.MergeOutcome.SKIPPED to existing.id
    }
}

internal suspend fun TrackerSyncEngine.importSteamLibraryDetailedImpl(
    onStatus: (String) -> Unit = {}
): TrackerImportResult {
    val summary = importSteamLibrary(onStatus)
    return TrackerImportResult(
        imported = summary.imported,
        updated = summary.updated,
        skipped = 0,
        error = summary.error
    )
}

internal suspend fun TrackerSyncEngine.importHardcoverLibraryDetailedImpl(
    onStatus: (String) -> Unit = {}
): TrackerImportResult {
    val summary = importHardcoverLibrary(onStatus)
    return TrackerImportResult(
        imported = summary.imported,
        updated = summary.updated,
        skipped = 0,
        error = summary.error
    )
}

internal suspend fun TrackerSyncEngine.importAniListLibraryImpl(
    onStatus: (String) -> Unit = {}
): TrackerImportResult = withContext(Dispatchers.IO) {
    val token = tokenManager.tokens.firstOrNull()?.anilistToken?.trim().orEmpty()
    if (token.isBlank()) return@withContext TrackerImportResult(0, 0, 0, "Connect AniList first")
    onStatus("Fetching AniList library...")
    var imported = 0
    var updated = 0
    var skipped = 0
    try {
        val viewerId = NetworkPacer.withAniListPacing {
            val viewerReq = Request.Builder()
                .url("https://graphql.anilist.co")
                .header("Authorization", "Bearer $token")
                .post(buildJsonObject { put("query", "query { Viewer { id name } }") }.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(viewerReq).execute().use { response ->
                if (!response.isSuccessful) return@withAniListPacing null
                val body = response.body?.string() ?: return@withAniListPacing null
                json.parseToJsonElement(body).asSafeObj()?.get("data").asSafeObj()?.get("Viewer").asSafeObj()?.get("id").asSafeInt()
            }
        } ?: return@withContext TrackerImportResult(0, 0, 0, "Could not fetch AniList viewer profile")

        for (mediaType in listOf("ANIME", "MANGA")) {
            val listQuery = """
                query (${'$'}userId: Int, ${'$'}type: MediaType) {
                    MediaListCollection(userId: ${'$'}userId, type: ${'$'}type) {
                        lists {
                            entries {
                                progress
                                progressVolumes
                                repeat
                                notes
                                startedAt { year month day }
                                completedAt { year month day }
                                score(format: POINT_10_DECIMAL)
                                status
                                media {
                                    id
                                    idMal
                                    title { romaji english native }
                                    synonyms
                                    coverImage { extraLarge }
                                    bannerImage
                                    episodes
                                    chapters
                                    averageScore
                                    description
                                    format
                                }
                            }
                        }
                    }
                }
            """.trimIndent()
            val listPayload = buildJsonObject {
                put("query", listQuery)
                putJsonObject("variables") {
                    put("userId", viewerId)
                    put("type", mediaType)
                }
            }
            val lists = NetworkPacer.withAniListPacing {
                val listReq = Request.Builder()
                    .url("https://graphql.anilist.co")
                    .header("Authorization", "Bearer $token")
                    .post(listPayload.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(listReq).execute().use { response ->
                    if (!response.isSuccessful) return@withAniListPacing null
                    val root = json.parseToJsonElement(response.body?.string().orEmpty()).asSafeObj()
                    root?.get("data").asSafeObj()?.get("MediaListCollection").asSafeObj()?.get("lists").asSafeArr()
                }
            } ?: continue

            for (listElem in lists) {
                val entries = listElem.asSafeObj()?.get("entries").asSafeArr() ?: continue
                for (entryElem in entries) {
                    val entryObj = entryElem.asSafeObj() ?: continue
                    val mediaObj = entryObj["media"].asSafeObj() ?: continue
                    val alId = mediaObj["id"].asSafeLong() ?: continue
                    val titleObj = mediaObj["title"].asSafeObj()
                    val rawEng = titleObj?.get("english").asSafeStr()
                    val rawRom = titleObj?.get("romaji").asSafeStr()
                    val rawNat = titleObj?.get("native").asSafeStr()
                    val mediaSynonyms = mediaObj["synonyms"].asSafeArr().orEmpty().mapNotNull { it.asSafeStr() }
                    val resolvedEng = com.omnitrack.app.data.preferences.PreferenceManager.resolvePreferredEnglishTitle(
                        officialEnglish = rawEng,
                        romaji = rawRom,
                        synonyms = mediaSynonyms
                    )
                    val prefLang = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
                    val title = when (prefLang) {
                        com.omnitrack.app.data.preferences.PreferredTitleLanguage.ENGLISH -> resolvedEng ?: rawRom ?: rawNat
                        com.omnitrack.app.data.preferences.PreferredTitleLanguage.ROMAJI -> rawRom ?: resolvedEng ?: rawNat
                        com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE -> rawNat ?: rawRom ?: resolvedEng
                    } ?: continue
                    val nativeTitle = titleObj?.get("native").asSafeStr()
                    val cover = mediaObj["coverImage"].asSafeObj()?.get("extraLarge").asSafeStr().orEmpty()
                    val banner = mediaObj["bannerImage"].asSafeStr()
                    val desc = mediaObj["description"].asSafeStr()?.replace(Regex("<[^>]*>"), "")?.take(400)
                    val format = mediaObj["format"].asSafeStr()
                    val resolvedType = when {
                        format == "NOVEL" -> com.omnitrack.app.data.model.MediaType.NOVEL
                        mediaType == "ANIME" -> com.omnitrack.app.data.model.MediaType.ANIME
                        else -> com.omnitrack.app.data.model.MediaType.MANGA
                    }
                    val progress = entryObj["progress"].asSafeStr()?.toDoubleOrNull() ?: 0.0
                    val totalProg = if (mediaType == "ANIME") {
                        mediaObj["episodes"].asSafeStr()?.toDoubleOrNull()
                    } else {
                        mediaObj["chapters"].asSafeStr()?.toDoubleOrNull()
                    }
                    val score = entryObj["score"].asSafeStr()?.toFloatOrNull()?.let { if (it > 0f) it else null }
                    val communityAvg = mediaObj["averageScore"].asSafeInt()?.takeIf { it > 0 }?.let { it / 10f }
                    val trackingStatus = when (entryObj["status"].asSafeStr()) {
                        "CURRENT" -> com.omnitrack.app.data.model.TrackingStatus.IN_PROGRESS
                        "PLANNING" -> com.omnitrack.app.data.model.TrackingStatus.PLAN_TO_TRACK
                        "COMPLETED" -> com.omnitrack.app.data.model.TrackingStatus.COMPLETED
                        "PAUSED" -> com.omnitrack.app.data.model.TrackingStatus.ON_HOLD
                        "DROPPED" -> com.omnitrack.app.data.model.TrackingStatus.DROPPED
                        else -> com.omnitrack.app.data.model.TrackingStatus.IN_PROGRESS
                    }
                    val incoming = MediaItemEntity(
                        title = title,
                        nativeTitle = nativeTitle,
                        synopsis = desc,
                        coverUrl = cover,
                        bannerUrl = banner,
                        mediaType = resolvedType,
                        status = trackingStatus,
                        currentProgress = progress,
                        totalProgress = totalProg,
                        volumesProgress = entryObj["progressVolumes"]?.asSafeInt() ?: 0,
                        rewatchCount = entryObj["repeat"]?.asSafeInt() ?: 0,
                        personalNotes = entryObj["notes"]?.asSafeStr(),
                        startedAtMs = parseFuzzyDateToEpochMs(entryObj["startedAt"].asSafeObj()),
                        finishedAtMs = parseFuzzyDateToEpochMs(entryObj["completedAt"].asSafeObj()),
                        userRating = score,
                        communityScore = communityAvg,
                        anilistId = alId,
                        malId = mediaObj["idMal"].asSafeLong()
                    )
                    val (outcome, savedId) = smartMergeIncomingItemWithId(incoming)
                    when (outcome) {
                        TrackerSyncEngine.MergeOutcome.IMPORTED -> imported++
                        TrackerSyncEngine.MergeOutcome.UPDATED -> updated++
                        TrackerSyncEngine.MergeOutcome.SKIPPED -> skipped++
                    }
                    if (savedId > 0L && resolvedType == com.omnitrack.app.data.model.MediaType.ANIME && progress >= 1.0) {
                        val cap = progress.toInt().coerceAtMost(2000)
                        repository.markEpisodesWatchedAdditive(savedId, (1..cap).map { 1 to it })
                    }
                }
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        return@withContext TrackerImportResult(imported, updated, skipped, e.message ?: "AniList import failed")
    }
    onStatus("AniList: imported $imported, updated $updated")
    TrackerImportResult(imported, updated, skipped)
}

internal suspend fun TrackerSyncEngine.importMalLibraryImpl(
    onStatus: (String) -> Unit = {}
): TrackerImportResult = withContext(Dispatchers.IO) {
    val token = tokenManager.tokens.firstOrNull()?.malToken?.trim().orEmpty()
    if (token.isBlank()) return@withContext TrackerImportResult(0, 0, 0, "Connect MyAnimeList first")
    onStatus("Fetching MyAnimeList library...")
    var imported = 0
    var updated = 0
    var skipped = 0
    var lastHttpError: Int? = null
    try {
        for (isAnime in listOf(true, false)) {
            val endpoint = if (isAnime) {
                "https://api.myanimelist.net/v2/users/@me/animelist?fields=list_status{status,score,num_episodes_watched,num_times_rewatched,comments,start_date,finish_date},num_episodes,mean,main_picture,start_date,media_type&limit=200"
            } else {
                "https://api.myanimelist.net/v2/users/@me/mangalist?fields=list_status{status,score,num_chapters_read,num_volumes_read,num_times_reread,comments,start_date,finish_date},num_chapters,mean,main_picture,start_date,media_type&limit=200"
            }
            var nextUrl: String? = endpoint
            var page = 0
            while (nextUrl != null && page < 20) {
                page++
                val (nodes, pagingNext) = NetworkPacer.withGeneralPacing {
                    val req = Request.Builder()
                        .url(nextUrl!!)
                        .header("Authorization", "Bearer $token")
                        .header("User-Agent", "OmniTrack/1.0 (Android)")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            lastHttpError = resp.code
                            AppLogger.w("TrackerSync", "service=MAL op=import http=${resp.code}")
                            return@withGeneralPacing null to null
                        }
                        val root = json.parseToJsonElement(resp.body?.string().orEmpty()).asSafeObj()
                        root?.get("data").asSafeArr() to root?.get("paging").asSafeObj()?.get("next").asSafeStr()
                    }
                }
                if (nodes == null) break
                for (el in nodes) {
                    val wrapper = el.asSafeObj() ?: continue
                    val node = wrapper["node"].asSafeObj() ?: continue
                    val listStatus = wrapper["list_status"].asSafeObj()
                    val malId = node["id"].asSafeLong() ?: continue
                    val title = node["title"].asSafeStr() ?: continue
                    val pic = node["main_picture"].asSafeObj()
                    val cover = (pic?.get("large").asSafeStr() ?: pic?.get("medium").asSafeStr()).orEmpty()
                    val year = node["start_date"].asSafeStr()?.take(4)
                    val fmt = node["media_type"].asSafeStr()?.lowercase().orEmpty()
                    val resolvedType = when {
                        isAnime -> com.omnitrack.app.data.model.MediaType.ANIME
                        "novel" in fmt -> com.omnitrack.app.data.model.MediaType.NOVEL
                        else -> com.omnitrack.app.data.model.MediaType.MANGA
                    }
                    val statusRaw = listStatus?.get("status").asSafeStr()?.lowercase().orEmpty()
                    val status = when (statusRaw) {
                        "watching", "reading" -> com.omnitrack.app.data.model.TrackingStatus.IN_PROGRESS
                        "completed" -> com.omnitrack.app.data.model.TrackingStatus.COMPLETED
                        "on_hold" -> com.omnitrack.app.data.model.TrackingStatus.ON_HOLD
                        "dropped" -> com.omnitrack.app.data.model.TrackingStatus.DROPPED
                        else -> com.omnitrack.app.data.model.TrackingStatus.PLAN_TO_TRACK
                    }
                    val prog = (if (isAnime) listStatus?.get("num_episodes_watched") else listStatus?.get("num_chapters_read"))
                        ?.asSafeInt()?.toDouble() ?: 0.0
                    val total = (if (isAnime) node["num_episodes"] else node["num_chapters"])
                        ?.asSafeInt()?.takeIf { it > 0 }?.toDouble()
                    val score = listStatus?.get("score")?.asSafeInt()?.takeIf { it > 0 }?.toFloat()
                    val vols = if (!isAnime) listStatus?.get("num_volumes_read")?.asSafeInt() ?: 0 else 0
                    val rewatches = (if (isAnime) listStatus?.get("num_times_rewatched") else listStatus?.get("num_times_reread"))?.asSafeInt() ?: 0
                    val note = listStatus?.get("comments")?.asSafeStr()
                    val startMs = parseYmdToEpochMs(listStatus?.get("start_date")?.asSafeStr())
                    val finishMs = parseYmdToEpochMs(listStatus?.get("finish_date")?.asSafeStr())
                    val malMean = node["mean"]?.asSafeStr()?.toFloatOrNull()?.takeIf { it > 0f }
                    val (outcome, savedId) = smartMergeIncomingItemWithId(
                        MediaItemEntity(
                            title = title,
                            coverUrl = cover,
                            mediaType = resolvedType,
                            status = status,
                            currentProgress = prog,
                            totalProgress = total,
                            volumesProgress = vols,
                            rewatchCount = rewatches,
                            personalNotes = note,
                            startedAtMs = startMs,
                            finishedAtMs = finishMs,
                            userRating = score,
                            communityScore = malMean,
                            releaseYear = year,
                            malId = malId
                        )
                    )
                    when (outcome) {
                        TrackerSyncEngine.MergeOutcome.IMPORTED -> imported++
                        TrackerSyncEngine.MergeOutcome.UPDATED -> updated++
                        TrackerSyncEngine.MergeOutcome.SKIPPED -> skipped++
                    }
                    if (savedId > 0L && resolvedType == com.omnitrack.app.data.model.MediaType.ANIME && prog >= 1.0) {
                        val cap = prog.toInt().coerceAtMost(2000)
                        repository.markEpisodesWatchedAdditive(savedId, (1..cap).map { 1 to it })
                    }
                }
                nextUrl = pagingNext
            }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        AppLogger.w("TrackerSync", "service=MAL op=import ex=${e.javaClass.simpleName}")
        return@withContext TrackerImportResult(imported, updated, skipped, "MAL import failed (${e.javaClass.simpleName})")
    }
    if (imported == 0 && updated == 0 && lastHttpError != null) {
        return@withContext TrackerImportResult(0, 0, skipped, "MyAnimeList HTTP $lastHttpError")
    }
    onStatus("MyAnimeList: imported $imported, updated $updated")
    TrackerImportResult(imported, updated, skipped)
}
