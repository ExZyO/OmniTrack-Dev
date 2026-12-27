package com.omnitrack.app.data.artwork

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.network.NetworkClient
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ExternalCoverHealRequest(
    val title: String,
    val mediaType: MediaType,
    val nativeTitle: String? = null,
    val originCountry: String? = null,
    val anilistId: Long? = null,
    val malId: Long? = null,
    val tmdbId: Long? = null,
    val mangadexId: String? = null,
    val vndbId: String? = null,
    val steamAppId: Long? = null,
    val openLibraryId: String? = null,
    val bookAuthor: String? = null,
    val comicVineId: Long? = null,
    val failedUrl: String? = null
)

/**
 * Automatically repairs broken or stale cover URLs in the background when UI image loads fail
 * (for both library entries and non-library Discover/Hero/Preview items), verifying replacement
 * candidates in the user's configured Artwork Priority order before publishing and persisting them.
 */
object CoverAutoHealManager {

    private data class PendingDbHeal(
        val mediaId: Long,
        val healedUrl: String,
        val normalizedFailed: String
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Serialize cover-heal lookups to avoid bursting rate-limited metadata APIs while scrolling.
    private val healSemaphore = Semaphore(1)
    private val attemptedKeys = ConcurrentHashMap<String, Boolean>()
    private val pendingDbHeals = ConcurrentHashMap<Long, PendingDbHeal>()
    @Volatile
    private var dbFlushJob: Job? = null

    private val _healedUrls = MutableStateFlow<Map<String, String>>(emptyMap())
    val healedUrls: StateFlow<Map<String, String>> = _healedUrls.asStateFlow()
    private val healedUrlsState = mutableStateOf<Map<String, String>>(emptyMap())

    fun clearHealedForItem(
        url1: String? = null,
        url2: String? = null,
        itemKey: String? = null
    ) {
        val keysToRemove = buildSet {
            if (!itemKey.isNullOrBlank()) add(itemKey)
            url1?.trim()?.takeIf { it.isNotBlank() }?.let { addAll(buildDeadVariants(it)) }
            url2?.trim()?.takeIf { it.isNotBlank() }?.let { addAll(buildDeadVariants(it)) }
        }
        if (keysToRemove.isEmpty()) return
        var latestMap: Map<String, String> = emptyMap()
        _healedUrls.update { prev ->
            val next = if (prev.isEmpty()) prev else prev.filterKeys { it !in keysToRemove }
            latestMap = next
            next
        }
        healedUrlsState.value = latestMap
        attemptedKeys.keys.removeAll { key -> keysToRemove.any { key.contains(it) } }
    }

    fun clearAllHealed() {
        _healedUrls.value = emptyMap()
        healedUrlsState.value = emptyMap()
        attemptedKeys.clear()
    }

    fun itemKey(
        mediaType: MediaType,
        anilistId: Long? = null,
        malId: Long? = null,
        tmdbId: Long? = null,
        vndbId: String? = null,
        steamAppId: Long? = null,
        openLibraryId: String? = null,
        comicVineId: Long? = null,
        title: String = ""
    ): String {
        val prefix = mediaType.name
        return when {
            anilistId != null && anilistId > 0L -> "$prefix:al:$anilistId"
            malId != null && malId > 0L -> "$prefix:mal:$malId"
            tmdbId != null && tmdbId > 0L -> "$prefix:tmdb:$tmdbId"
            !vndbId.isNullOrBlank() -> "$prefix:vndb:${vndbId.trim().lowercase()}"
            steamAppId != null && steamAppId > 0L -> "$prefix:steam:$steamAppId"
            !openLibraryId.isNullOrBlank() -> "$prefix:ol:${openLibraryId.trim().lowercase()}"
            comicVineId != null && comicVineId > 0L -> "$prefix:cv:$comicVineId"
            else -> "$prefix:t:${title.trim().lowercase()}"
        }
    }

    fun itemKey(request: ExternalCoverHealRequest): String = itemKey(
        mediaType = request.mediaType,
        anilistId = request.anilistId,
        malId = request.malId,
        tmdbId = request.tmdbId,
        vndbId = request.vndbId,
        steamAppId = request.steamAppId,
        openLibraryId = request.openLibraryId,
        comicVineId = request.comicVineId,
        title = request.title
    )

    fun itemKeyForSearchItem(item: SearchResultItem): String = itemKey(
        mediaType = item.mediaType,
        anilistId = item.anilistId,
        malId = item.malId,
        tmdbId = item.tmdbId,
        vndbId = item.vndbId,
        steamAppId = item.steamAppId,
        openLibraryId = item.openLibraryId,
        comicVineId = item.comicVineId,
        title = item.title
    )

    fun itemKeyForSummary(item: MediaCardSummary): String = itemKey(
        mediaType = item.mediaType,
        anilistId = item.anilistId,
        malId = item.malId,
        tmdbId = item.tmdbId,
        vndbId = item.vndbId,
        steamAppId = item.steamAppId,
        openLibraryId = item.openLibraryId,
        comicVineId = item.comicVineId,
        title = item.title
    )

    fun itemKeyForEntity(item: MediaItemEntity): String = itemKey(
        mediaType = item.mediaType,
        anilistId = item.anilistId,
        malId = item.malId,
        tmdbId = item.tmdbId,
        vndbId = item.vndbId,
        steamAppId = item.steamAppId,
        openLibraryId = item.openLibraryId,
        comicVineId = item.comicVineId,
        title = item.title
    )

    private fun publishHealedUrl(
        healedUrl: String,
        deadVariants: Set<String>,
        itemKey: String?
    ) {
        if (healedUrl.isBlank()) return
        var latestMap: Map<String, String> = emptyMap()
        _healedUrls.update { prev ->
            val next = HashMap<String, String>(prev.size + deadVariants.size + 1)
            next.putAll(prev)
            if (!itemKey.isNullOrBlank()) {
                next[itemKey] = healedUrl
            }
            for (dead in deadVariants) {
                if (dead.isNotBlank()) {
                    next[dead] = healedUrl
                }
            }
            latestMap = next
            next
        }
        healedUrlsState.value = latestMap
    }

    fun lookupHealedUrl(
        map: Map<String, String> = _healedUrls.value,
        url1: String? = null,
        url2: String? = null,
        url3: String? = null,
        itemKey: String? = null
    ): String? {
        if (map.isEmpty()) return null
        fun checkUrl(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            map[trimmed]?.let { return it }
            if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                map[LosslessCoverMapper.toLosslessUrl(trimmed)]?.let { return it }
                map[LosslessCoverMapper.toGridThumbnailUrl(trimmed)]?.let { return it }
            }
            return null
        }
        checkUrl(url1)?.let { return it }
        checkUrl(url2)?.let { return it }
        checkUrl(url3)?.let { return it }
        if (!itemKey.isNullOrBlank()) {
            map[itemKey]?.let { return it }
        }
        return null
    }

    @Composable
    fun rememberHealedCoverUrl(
        url1: String? = null,
        url2: String? = null,
        url3: String? = null,
        itemKey: String? = null
    ): String? {
        val healed by remember(url1, url2, url3, itemKey) {
            derivedStateOf {
                val map = healedUrlsState.value
                if (map.isEmpty()) null else lookupHealedUrl(map, url1, url2, url3, itemKey)
            }
        }
        return healed
    }

    private fun normalizeExclusionKey(raw: String): String = raw.trim().uppercase()
        .removeSuffix(" GRAPHQL")
        .removeSuffix(" API")
        .removeSuffix(" KANA")
        .trim()

    private fun parseExcludedSources(raw: String?): Set<String> =
        raw?.split(",")
            ?.map(::normalizeExclusionKey)
            ?.filter { it.isNotBlank() }
            ?.toSet()
            ?: emptySet()

    private fun isCandidateExcluded(sourceName: String, excludedSet: Set<String>): Boolean {
        if (excludedSet.isEmpty()) return false
        val src = normalizeExclusionKey(sourceName)
        if (src.isEmpty()) return false
        return excludedSet.any { excl -> src == excl || src.startsWith("$excl ") }
    }

    private fun buildDeadVariants(normalizedFailed: String): Set<String> = buildSet {
        if (normalizedFailed.isNotBlank()) {
            add(normalizedFailed)
            if (normalizedFailed.startsWith("http://", ignoreCase = true) ||
                normalizedFailed.startsWith("https://", ignoreCase = true)
            ) {
                add(LosslessCoverMapper.toLosslessUrl(normalizedFailed))
                add(LosslessCoverMapper.toGridThumbnailUrl(normalizedFailed))
            }
        }
    }

    private fun hasValidImageMagicBytes(bytes: ByteArray, length: Int, contentType: String?): Boolean {
        if (length < 12) return false
        var start = 0
        while (start < length && bytes[start].toInt().toChar().isWhitespace()) {
            start++
        }
        if (start < length) {
            val headText = String(bytes, start, minOf(16, length - start), Charsets.US_ASCII).lowercase()
            if (headText.startsWith("<html") || headText.startsWith("<!doc") || headText.startsWith("{")) {
                return false
            }
            if (headText.startsWith("<svg")) {
                return true
            }
        }
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF

        val isJpeg = b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF
        val isPng = b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47
        val isGif = b0 == 0x47 && b1 == 0x49 && b2 == 0x46 && b3 == 0x38
        val isBmp = b0 == 0x42 && b1 == 0x4D
        val isWebp = b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
            bytes[8].toInt() == 0x57 && bytes[9].toInt() == 0x45 &&
            bytes[10].toInt() == 0x42 && bytes[11].toInt() == 0x50
        val isAvifOrHeif = bytes[4].toInt() == 0x66 && bytes[5].toInt() == 0x74 &&
            bytes[6].toInt() == 0x79 && bytes[7].toInt() == 0x70

        if (isJpeg || isPng || isGif || isBmp || isWebp || isAvifOrHeif) {
            return true
        }
        return contentType?.lowercase()?.startsWith("image/") == true
    }

    private fun isImageUrlReachable(client: OkHttpClient, rawUrl: String): Boolean {
        val url = rawUrl.trim()
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return false
        }
        val probeClient = client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()

        val headResult = runCatching {
            val req = Request.Builder().url(url).head().build()
            probeClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val contentType = resp.header("Content-Type")?.lowercase().orEmpty()
                    val contentLength = resp.header("Content-Length")?.toLongOrNull()
                    if (contentType.startsWith("image/") && (contentLength == null || contentLength >= 64L)) {
                        true
                    } else {
                        null // Fall through to ranged GET to inspect bytes
                    }
                } else if (resp.code == 405 || resp.code == 403) {
                    null // Retry with ranged GET
                } else {
                    false
                }
            }
        }.getOrNull()
        if (headResult != null) return headResult

        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Range", "bytes=0-63")
                .get()
                .build()
            probeClient.newCall(req).execute().use { resp ->
                if (!(resp.isSuccessful || resp.code == 206)) return@use false
                val stream = resp.body?.byteStream() ?: return@use false
                val buffer = ByteArray(64)
                var totalRead = 0
                while (totalRead < buffer.size) {
                    val n = stream.read(buffer, totalRead, buffer.size - totalRead)
                    if (n <= 0) break
                    totalRead += n
                }
                hasValidImageMagicBytes(buffer, totalRead, resp.header("Content-Type"))
            }
        }.getOrDefault(false)
    }

    private fun scheduleDebouncedDbPersist(app: OmniTrackApplication, entry: PendingDbHeal) {
        pendingDbHeals[entry.mediaId] = entry
        dbFlushJob?.cancel()
        dbFlushJob = scope.launch {
            delay(2_000L)
            withContext(NonCancellable) {
                flushPendingDbHeals(app)
            }
        }
    }

    private suspend fun flushPendingDbHeals(app: OmniTrackApplication) {
        if (pendingDbHeals.isEmpty()) return
        val snapshot = pendingDbHeals.entries.toList()
        if (snapshot.isEmpty()) return
        val updatedItems = mutableListOf<MediaItemEntity>()
        for ((mediaId, pending) in snapshot) {
            pendingDbHeals.remove(mediaId, pending)
            val latest = runCatching { app.repository.getMediaByIdOnce(mediaId) }.getOrNull() ?: continue
            val shouldUpdateCustom = !latest.customCoverPath.isNullOrBlank() && (
                latest.customCoverPath == pending.normalizedFailed ||
                    LosslessCoverMapper.toLosslessUrl(latest.customCoverPath) == pending.normalizedFailed ||
                    LosslessCoverMapper.toGridThumbnailUrl(latest.customCoverPath) == pending.normalizedFailed ||
                    !ArtworkModelResolver.isUsableArtworkPath(latest.customCoverPath)
                )
            updatedItems.add(
                latest.copy(
                    coverUrl = pending.healedUrl,
                    customCoverPath = if (shouldUpdateCustom) pending.healedUrl else latest.customCoverPath
                )
            )
        }
        if (updatedItems.isNotEmpty()) {
            runCatching { app.repository.updateMediaList(updatedItems) }
        }
    }

    fun requestHealLibraryCover(
        context: Context,
        mediaId: Long,
        failedUrl: String?
    ) {
        if (mediaId <= 0L) return
        val appContext = context.applicationContext
        scope.launch {
            healLibraryCoverNow(appContext, mediaId, failedUrl, forceRetry = false)
        }
    }

    /**
     * Synchronously searches for a working replacement cover for [mediaId] when [failedUrl] is dead,
     * publishes & persists the healed URL to the library entry, and returns the working replacement URL
     * (or `null` if none was needed or found).
     */
    suspend fun healLibraryCoverNow(
        context: Context,
        mediaId: Long,
        failedUrl: String?,
        forceRetry: Boolean = false
    ): String? {
        if (mediaId <= 0L) return null
        val normalizedFailed = failedUrl?.trim().orEmpty()
        val dedupKey = "lib:$mediaId:$normalizedFailed"
        if (!forceRetry && attemptedKeys.putIfAbsent(dedupKey, true) != null) return null
        if (forceRetry) attemptedKeys[dedupKey] = true

        val appContext = context.applicationContext
        return healSemaphore.withPermit {
            try {
                val app = appContext as? OmniTrackApplication ?: return@withPermit null
                if (normalizedFailed.startsWith("http://", ignoreCase = true) ||
                    normalizedFailed.startsWith("https://", ignoreCase = true)
                ) {
                    app.coverCache.deleteCover(normalizedFailed)
                    app.coverCache.deleteCover(LosslessCoverMapper.toLosslessUrl(normalizedFailed))
                    app.coverCache.deleteCover(LosslessCoverMapper.toGridThumbnailUrl(normalizedFailed))
                }

                val entity = app.repository.getMediaByIdOnce(mediaId) ?: return@withPermit null
                if (entity.mediaType == MediaType.FANFICTION) return@withPermit null
                val localBooksSettings = runCatching { app.preferenceManager.localBooksSettings.first() }
                    .getOrDefault(PreferenceManager.cachedLocalBooksSettings)
                val isLocalEpub = !entity.localEpubUri.isNullOrBlank() ||
                    !entity.localEpubFolderId.isNullOrBlank() ||
                    entity.platform.equals("Local EPUB", ignoreCase = true)
                if (isLocalEpub && !localBooksSettings.useArtworkPriorityForLocalBooks) {
                    return@withPermit null
                }
                val hasAnyExternalId = entity.anilistId != null ||
                    entity.malId != null ||
                    entity.tmdbId != null ||
                    !entity.vndbId.isNullOrBlank() ||
                    entity.steamAppId != null ||
                    !entity.openLibraryId.isNullOrBlank() ||
                    entity.comicVineId != null ||
                    !entity.hardcoverId.isNullOrBlank()
                if (entity.isCustomEntry && !hasAnyExternalId) {
                    return@withPermit null
                }
                val excludedSet = parseExcludedSources(entity.excludedArtSources)
                if ("ALL" in excludedSet) return@withPermit null

                val httpClient = NetworkClient.getClient(appContext)
                val isFailedDead = when {
                    normalizedFailed.isBlank() -> true
                    normalizedFailed.startsWith("http://", ignoreCase = true) ||
                        normalizedFailed.startsWith("https://", ignoreCase = true) ->
                        !isImageUrlReachable(httpClient, normalizedFailed)
                    else -> !ArtworkModelResolver.isUsableArtworkPath(normalizedFailed)
                }
                if (!isFailedDead) return@withPermit null

                val deadVariants = buildDeadVariants(normalizedFailed)

                val artRepo = ArtworkWaterfallRepository(preferenceManager = app.preferenceManager)
                val candidates = artRepo.searchArtworkCandidates(
                    title = entity.title,
                    mediaType = entity.mediaType,
                    anilistId = entity.anilistId,
                    malId = entity.malId,
                    mangadexId = entity.mangadexId,
                    nativeTitle = entity.nativeTitle,
                    originCountry = entity.originCountry,
                    defaultCoverUrl = null,
                    forceRefresh = true,
                    vndbId = entity.vndbId,
                    steamAppId = entity.steamAppId,
                    openLibraryId = entity.openLibraryId,
                    bookAuthor = entity.bookAuthor,
                    comicVineId = entity.comicVineId
                )

                val replacement = candidates
                    .asSequence()
                    .filter { !it.isBanner && it.url.isNotBlank() }
                    .filter { !isCandidateExcluded(it.sourceName, excludedSet) }
                    .filter { cand ->
                        cand.url !in deadVariants &&
                            LosslessCoverMapper.toLosslessUrl(cand.url) !in deadVariants
                    }
                    .take(12)
                    .firstOrNull { cand -> isImageUrlReachable(httpClient, cand.url) }
                    ?: return@withPermit null

                val latest = app.repository.getMediaByIdOnce(mediaId) ?: return@withPermit null
                val healedUrl = replacement.url
                publishHealedUrl(
                    healedUrl = healedUrl,
                    deadVariants = deadVariants,
                    itemKey = itemKeyForEntity(latest)
                )
                scheduleDebouncedDbPersist(
                    app = app,
                    entry = PendingDbHeal(
                        mediaId = mediaId,
                        healedUrl = healedUrl,
                        normalizedFailed = normalizedFailed
                    )
                )
                AppLogger.i("CoverAutoHeal", "Healed cover for '${latest.title}' (id=$mediaId) -> ${replacement.sourceName}")
                healedUrl
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.w("CoverAutoHeal", "Failed auto-healing cover for mediaId=$mediaId: ${e.message}")
                null
            } finally {
                delay(250L)
            }
        }
    }

    fun requestHealExternalCover(
        context: Context,
        request: ExternalCoverHealRequest
    ) {
        if (request.title.isBlank() || request.mediaType == MediaType.FANFICTION) return
        val key = itemKey(request)
        val normalizedFailed = request.failedUrl?.trim().orEmpty()
        val dedupKey = "ext:$key:$normalizedFailed"
        if (attemptedKeys.putIfAbsent(dedupKey, true) != null) return

        val appContext = context.applicationContext
        scope.launch {
            healSemaphore.withPermit {
                try {
                    val app = appContext as? OmniTrackApplication ?: return@withPermit
                    if (normalizedFailed.startsWith("http://", ignoreCase = true) ||
                        normalizedFailed.startsWith("https://", ignoreCase = true)
                    ) {
                        app.coverCache.deleteCover(normalizedFailed)
                        app.coverCache.deleteCover(LosslessCoverMapper.toLosslessUrl(normalizedFailed))
                        app.coverCache.deleteCover(LosslessCoverMapper.toGridThumbnailUrl(normalizedFailed))
                    }

                    val httpClient = NetworkClient.getClient(appContext)
                    val isFailedDead = when {
                        normalizedFailed.isBlank() -> true
                        normalizedFailed.startsWith("http://", ignoreCase = true) ||
                            normalizedFailed.startsWith("https://", ignoreCase = true) ->
                            !isImageUrlReachable(httpClient, normalizedFailed)
                        else -> false
                    }
                    if (!isFailedDead) return@withPermit

                    val deadVariants = buildDeadVariants(normalizedFailed)

                    val artRepo = ArtworkWaterfallRepository(preferenceManager = app.preferenceManager)
                    val candidates = artRepo.searchArtworkCandidates(
                        title = request.title,
                        mediaType = request.mediaType,
                        anilistId = request.anilistId,
                        malId = request.malId,
                        mangadexId = request.mangadexId,
                        nativeTitle = request.nativeTitle,
                        originCountry = request.originCountry,
                        defaultCoverUrl = null,
                        forceRefresh = true,
                        vndbId = request.vndbId,
                        steamAppId = request.steamAppId,
                        openLibraryId = request.openLibraryId,
                        bookAuthor = request.bookAuthor,
                        comicVineId = request.comicVineId
                    )

                    val replacement = candidates
                        .asSequence()
                        .filter { !it.isBanner && it.url.isNotBlank() }
                        .filter { cand ->
                            cand.url !in deadVariants &&
                                LosslessCoverMapper.toLosslessUrl(cand.url) !in deadVariants
                        }
                        .take(12)
                        .firstOrNull { cand -> isImageUrlReachable(httpClient, cand.url) }
                        ?: return@withPermit

                    publishHealedUrl(
                        healedUrl = replacement.url,
                        deadVariants = deadVariants,
                        itemKey = key
                    )
                    AppLogger.i("CoverAutoHeal", "Healed external cover for '${request.title}' ($key) -> ${replacement.sourceName}")
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    AppLogger.w("CoverAutoHeal", "Failed auto-healing external cover for '${request.title}': ${e.message}")
                } finally {
                    delay(250L)
                }
            }
        }
    }
}

fun SearchResultItem.toExternalCoverHealRequest(failedUrl: String? = coverUrl): ExternalCoverHealRequest =
    ExternalCoverHealRequest(
        title = title,
        mediaType = mediaType,
        nativeTitle = nativeTitle,
        originCountry = originCountry,
        anilistId = anilistId,
        malId = malId,
        tmdbId = tmdbId,
        mangadexId = mangadexId,
        vndbId = vndbId,
        steamAppId = steamAppId,
        openLibraryId = openLibraryId,
        bookAuthor = bookAuthor,
        comicVineId = comicVineId,
        failedUrl = failedUrl
    )

fun MediaCardSummary.toExternalCoverHealRequest(failedUrl: String? = customCoverPath ?: coverUrl): ExternalCoverHealRequest =
    ExternalCoverHealRequest(
        title = title,
        mediaType = mediaType,
        nativeTitle = nativeTitle,
        originCountry = originCountry,
        anilistId = anilistId,
        malId = malId,
        tmdbId = tmdbId,
        vndbId = vndbId,
        steamAppId = steamAppId,
        openLibraryId = openLibraryId,
        bookAuthor = bookAuthor,
        comicVineId = comicVineId,
        failedUrl = failedUrl
    )

fun MediaItemEntity.toExternalCoverHealRequest(failedUrl: String? = customCoverPath ?: coverUrl): ExternalCoverHealRequest =
    ExternalCoverHealRequest(
        title = title,
        mediaType = mediaType,
        nativeTitle = nativeTitle,
        originCountry = originCountry,
        anilistId = anilistId,
        malId = malId,
        tmdbId = tmdbId,
        mangadexId = mangadexId,
        vndbId = vndbId,
        steamAppId = steamAppId,
        openLibraryId = openLibraryId,
        bookAuthor = bookAuthor,
        comicVineId = comicVineId,
        failedUrl = failedUrl
    )
