package com.omnitrack.app.data.cache

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.widget.Toast
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.artwork.CoverAutoHealManager
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.network.NetworkClient
import com.omnitrack.app.data.sync.GlobalSyncStatusManager
import com.omnitrack.app.util.AppLogger
import com.omnitrack.app.util.BackgroundWorkGate
import java.io.ByteArrayInputStream
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request

data class CoverPreCacheTarget(
    val mediaId: Long,
    val title: String,
    val primaryUrl: String,
    val fallbackUrl: String? = null
)

data class FailedCoverEntry(
    val mediaId: Long,
    val title: String,
    val url: String,
    val reason: String
)

data class CoverPreCacheState(
    val isRunning: Boolean = false,
    val totalLibraryCovers: Int = 0,
    val alreadyCached: Int = 0,
    val newlyCached: Int = 0,
    val failedEntries: List<FailedCoverEntry> = emptyList(),
    val pausedReason: String? = null,
    val lastFinishedAtMs: Long? = null
) {
    val cachedTotal: Int get() = alreadyCached + newlyCached
    val failedCount: Int get() = failedEntries.size
    val processedCount: Int get() = (cachedTotal + failedCount).coerceAtMost(totalLibraryCovers)
    val progressFraction: Float
        get() = if (totalLibraryCovers <= 0) 0f else (processedCount.toFloat() / totalLibraryCovers.toFloat()).coerceIn(0f, 1f)
}

/** Pure, JVM-testable selection and validation logic for library cover pre-caching. */
object CoverPreCacheLogic {
    const val MIN_VALID_IMAGE_BYTES: Long = 128L
    const val MIN_FREE_STORAGE_BYTES: Long = 250L * 1024L * 1024L // 250 MB safety floor

    fun collectMissingCoverTargets(
        items: List<MediaItemEntity>,
        hasCached: (String) -> Boolean
    ): Pair<Int, List<CoverPreCacheTarget>> {
        val seenUrls = HashSet<String>(items.size)
        var alreadyCachedCount = 0
        val missing = ArrayList<CoverPreCacheTarget>()

        for (item in items) {
            val custom = item.customCoverPath?.trim().orEmpty()
            // Local file custom covers are already on device — count as cached, never download.
            if (custom.isNotBlank() && !custom.startsWith("http", ignoreCase = true)) {
                alreadyCachedCount++
                continue
            }
            val rawUrl = custom.ifBlank { item.coverUrl.trim() }
            if (!rawUrl.startsWith("http", ignoreCase = true)) continue

            val gridUrl = LosslessCoverMapper.toGridThumbnailUrl(rawUrl)
            if (!seenUrls.add(gridUrl)) continue

            if (hasCached(gridUrl) || (gridUrl != rawUrl && hasCached(rawUrl))) {
                alreadyCachedCount++
            } else {
                missing.add(
                    CoverPreCacheTarget(
                        mediaId = item.id,
                        title = item.title,
                        primaryUrl = gridUrl,
                        fallbackUrl = rawUrl.takeIf { it != gridUrl }
                    )
                )
            }
        }
        return alreadyCachedCount to missing
    }

    fun isValidImagePayload(contentType: String?, byteCount: Long): Boolean {
        if (byteCount < MIN_VALID_IMAGE_BYTES) return false
        val ct = contentType?.lowercase()?.trim().orEmpty()
        if (ct.startsWith("text/") || ct.startsWith("application/json") || ct.startsWith("application/xml")) {
            return false
        }
        return true
    }

    fun classifyHttpError(code: Int): String = when {
        code == 403 -> "Blocked by host (403)"
        code == 404 || code == 410 -> "Image missing ($code)"
        code == 429 -> "Rate limited (429)"
        code in 500..599 -> "Host error ($code)"
        else -> "HTTP $code"
    }
}

/**
 * Background Library Cover Pre-Cacher:
 * - Writes missing library covers straight into permanent [CoverCache] (zero bitmap decode / RAM spike).
 * - Deduplicated single active worker (bounded 4 parallel downloads).
 * - Full what-if safeguards: pauses while reading, pauses when offline, stops on low storage (<250 MB),
 *   respects HTTP 429 host cooldowns, retries HTTP 403 once with same-origin Referer + browser UA,
 *   rejects HTML/tiny responses, and supports instant Cancel + Retry Failed Only.
 */
object LibraryCoverPreCacheManager {
    const val SYNC_TASK_ID = "library_cover_precache"
    private const val MAX_PARALLEL_DOWNLOADS = 4
    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var activeJob: Job? = null
    @Volatile
    private var pendingRescanRequested: Boolean = false
    private val sessionFailedUrls = ConcurrentHashMap.newKeySet<String>()

    private val _state = MutableStateFlow(CoverPreCacheState())
    val state: StateFlow<CoverPreCacheState> = _state.asStateFlow()

    fun stop() {
        synchronized(lock) {
            pendingRescanRequested = false
            activeJob?.cancel()
            activeJob = null
        }
        GlobalSyncStatusManager.finish(SYNC_TASK_ID)
        _state.update { it.copy(isRunning = false, pausedReason = null) }
    }

    /**
     * Scans the current library and pre-caches any missing HTTP covers in the background.
     * Safe to call repeatedly (deduplicates into a trailing rescan if already active).
     */
    fun startPreCache(
        app: OmniTrackApplication,
        retryFailedOnly: Boolean = false,
        showCompletionToast: Boolean = false
    ) {
        synchronized(lock) {
            if (activeJob?.isActive == true) {
                if (!retryFailedOnly) pendingRescanRequested = true
                return
            }
            activeJob = scope.launch {
                try {
                    runPass(app, retryFailedOnly = retryFailedOnly, showCompletionToast = showCompletionToast)
                    while (pendingRescanRequested && isActive) {
                        pendingRescanRequested = false
                        if (!app.preferenceManager.cachedPerformanceSettingsOrDefault().autoPreCacheLibraryCovers) break
                        runPass(app, retryFailedOnly = false, showCompletionToast = false)
                    }
                } finally {
                    synchronized(lock) { activeJob = null }
                    GlobalSyncStatusManager.finish(SYNC_TASK_ID)
                    _state.update { it.copy(isRunning = false) }
                }
            }
        }
    }

    private suspend fun runPass(
        app: OmniTrackApplication,
        retryFailedOnly: Boolean,
        showCompletionToast: Boolean
    ) {
        val coverCache = app.coverCache
        val items = runCatching { app.repository.getAllMediaOnce() }.getOrDefault(emptyList())
        if (items.isEmpty()) {
            _state.value = CoverPreCacheState(lastFinishedAtMs = System.currentTimeMillis())
            return
        }

        val (alreadyCachedCount, allMissing) = CoverPreCacheLogic.collectMissingCoverTargets(items) { url ->
            coverCache.hasCachedCoverFast(url)
        }

        val targets: List<CoverPreCacheTarget> = if (retryFailedOnly) {
            sessionFailedUrls.clear()
            val prevFailedUrls = _state.value.failedEntries.map { it.url }.toSet()
            allMissing.filter { it.primaryUrl in prevFailedUrls || it.fallbackUrl in prevFailedUrls }
        } else if (!showCompletionToast) {
            // Automatic silent passes skip URLs that already failed this session so dead hosts
            // do not re-trigger background passes on every startup/import.
            allMissing.filterNot { it.primaryUrl in sessionFailedUrls }
        } else {
            sessionFailedUrls.clear()
            allMissing
        }

        val totalCovers = alreadyCachedCount + allMissing.size
        if (targets.isEmpty()) {
            _state.value = CoverPreCacheState(
                isRunning = false,
                totalLibraryCovers = totalCovers,
                alreadyCached = alreadyCachedCount,
                newlyCached = 0,
                failedEntries = if (retryFailedOnly) emptyList() else _state.value.failedEntries,
                pausedReason = null,
                lastFinishedAtMs = System.currentTimeMillis()
            )
            if (showCompletionToast) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(app, "All $totalCovers library covers are already cached", Toast.LENGTH_SHORT).show()
                }
            }
            return
        }

        val baseAlreadyCached = if (retryFailedOnly) {
            (totalCovers - targets.size).coerceAtLeast(alreadyCachedCount)
        } else {
            alreadyCachedCount
        }
        val newlyCachedAtomic = AtomicInteger(0)
        val processedAtomic = AtomicInteger(0)
        val failedList = java.util.Collections.synchronizedList(ArrayList<FailedCoverEntry>())
        val rateLimitedHosts = ConcurrentHashMap.newKeySet<String>()
        val client = NetworkClient.sharedClient.newBuilder().cache(null).build()
        val sem = Semaphore(MAX_PARALLEL_DOWNLOADS)
        val storageAborted = java.util.concurrent.atomic.AtomicBoolean(false)

        _state.value = CoverPreCacheState(
            isRunning = true,
            totalLibraryCovers = totalCovers,
            alreadyCached = baseAlreadyCached,
            newlyCached = 0,
            failedEntries = emptyList(),
            pausedReason = null
        )
        val showGlobalBanner = showCompletionToast || retryFailedOnly || targets.size > 10
        if (showGlobalBanner) {
            GlobalSyncStatusManager.start(
                id = SYNC_TASK_ID,
                label = if (retryFailedOnly) "Retrying Failed Covers" else "Caching Library Covers",
                detail = "$baseAlreadyCached / $totalCovers",
                progress = baseAlreadyCached.toFloat() / totalCovers.coerceAtLeast(1)
            )
        }

        var stoppedEarlyReason: String? = null

        val jobs = targets.map { target ->
            scope.async {
                if (storageAborted.get()) return@async
                sem.withPermit {
                    if (storageAborted.get()) return@withPermit

                    // What-if #1: Pause quietly while reading an EPUB and hide the top white progress bar
                    var hidBannerForReader = false
                    while (BackgroundWorkGate.isReaderActive && isActive) {
                        if (!hidBannerForReader) {
                            hidBannerForReader = true
                            _state.update { it.copy(pausedReason = "Paused while reading") }
                            GlobalSyncStatusManager.finish(SYNC_TASK_ID)
                        }
                        delay(2_000L)
                    }
                    if (hidBannerForReader && isActive && showGlobalBanner) {
                        val curState = _state.value
                        GlobalSyncStatusManager.start(
                            id = SYNC_TASK_ID,
                            label = if (retryFailedOnly) "Retrying Failed Covers" else "Caching Library Covers",
                            detail = "${curState.cachedTotal} / ${curState.totalLibraryCovers}",
                            progress = curState.progressFraction
                        )
                    }

                    // What-if #2: Pause quietly if offline instead of marking remaining covers as failed
                    while (!hasValidatedInternet(app) && isActive) {
                        _state.update { it.copy(pausedReason = "Paused — waiting for internet") }
                        if (showGlobalBanner) {
                            GlobalSyncStatusManager.update(
                                id = SYNC_TASK_ID,
                                detail = "Paused — offline",
                                progress = _state.value.progressFraction
                            )
                        }
                        delay(3_000L)
                    }

                    // What-if #3: Protect device storage every 25 covers (< 250 MB free -> stop cleanly)
                    val doneSoFar = processedAtomic.get()
                    if (doneSoFar % 25 == 0 && coverCache.cacheDir.usableSpace in 1L until CoverPreCacheLogic.MIN_FREE_STORAGE_BYTES) {
                        storageAborted.set(true)
                        stoppedEarlyReason = "Paused — low storage (< 250 MB free)"
                        return@withPermit
                    }

                    if (_state.value.pausedReason != null) {
                        _state.update { it.copy(pausedReason = null) }
                    }

                    var outcome = downloadIntoCoverCache(
                        client = client,
                        coverCache = coverCache,
                        target = target,
                        rateLimitedHosts = rateLimitedHosts
                    )
                    if (outcome != null &&
                        retryFailedOnly &&
                        target.mediaId > 0L &&
                        !outcome.startsWith("Rate limited") &&
                        !outcome.startsWith("Timed out")
                    ) {
                        val healedUrl = CoverAutoHealManager.healLibraryCoverNow(
                            context = app,
                            mediaId = target.mediaId,
                            failedUrl = target.primaryUrl,
                            forceRetry = true
                        )
                        if (!healedUrl.isNullOrBlank()) {
                            val healedGrid = LosslessCoverMapper.toGridThumbnailUrl(healedUrl)
                            val healedTarget = CoverPreCacheTarget(
                                mediaId = target.mediaId,
                                title = target.title,
                                primaryUrl = healedGrid,
                                fallbackUrl = healedUrl.takeIf { it != healedGrid }
                            )
                            outcome = downloadIntoCoverCache(
                                client = client,
                                coverCache = coverCache,
                                target = healedTarget,
                                rateLimitedHosts = rateLimitedHosts
                            )
                        }
                    }
                    if (outcome == null) {
                        newlyCachedAtomic.incrementAndGet()
                    } else {
                        failedList.add(
                            FailedCoverEntry(
                                mediaId = target.mediaId,
                                title = target.title,
                                url = target.primaryUrl,
                                reason = outcome
                            )
                        )
                    }

                    val nowDone = processedAtomic.incrementAndGet()
                    if (nowDone % 6 == 0 || nowDone == targets.size) {
                        val cachedNow = newlyCachedAtomic.get()
                        val failedSnap = synchronized(failedList) { failedList.toList() }
                        val progress = (baseAlreadyCached + cachedNow + failedSnap.size).toFloat() / totalCovers.coerceAtLeast(1)
                        val detail = buildString {
                            append("${baseAlreadyCached + cachedNow} / $totalCovers")
                            if (failedSnap.isNotEmpty()) append(" · ${failedSnap.size} failed")
                        }
                        _state.update {
                            it.copy(
                                newlyCached = cachedNow,
                                failedEntries = failedSnap
                            )
                        }
                        if (showGlobalBanner) {
                            GlobalSyncStatusManager.update(
                                id = SYNC_TASK_ID,
                                detail = detail,
                                progress = progress
                            )
                        }
                    }
                }
            }
        }
        try {
            jobs.awaitAll()
        } catch (e: CancellationException) {
            jobs.forEach { it.cancel() }
            throw e
        }

        val finalCached = newlyCachedAtomic.get()
        val finalFailed = synchronized(failedList) { failedList.toList() }
        finalFailed.forEach { sessionFailedUrls.add(it.url) }
        _state.value = CoverPreCacheState(
            isRunning = false,
            totalLibraryCovers = totalCovers,
            alreadyCached = baseAlreadyCached,
            newlyCached = finalCached,
            failedEntries = finalFailed,
            pausedReason = stoppedEarlyReason,
            lastFinishedAtMs = System.currentTimeMillis()
        )
        AppLogger.i(
            "CoverPreCache",
            "Finished pass (retryOnly=$retryFailedOnly): cached=$finalCached, already=$baseAlreadyCached, failed=${finalFailed.size}, total=$totalCovers"
        )
        if (showCompletionToast) {
            val summary = buildString {
                append("Covers cached: $finalCached new")
                if (finalFailed.isNotEmpty()) append(" · ${finalFailed.size} failed")
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(app, summary, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Returns `null` on success, or a short human-readable failure reason on error. */
    private fun downloadIntoCoverCache(
        client: okhttp3.OkHttpClient,
        coverCache: CoverCache,
        target: CoverPreCacheTarget,
        rateLimitedHosts: MutableSet<String>
    ): String? {
        val urlsToTry = listOfNotNull(target.primaryUrl, target.fallbackUrl).distinct()
        var lastError = "Download failed"

        for (url in urlsToTry) {
            if (coverCache.hasCachedCoverFast(url)) return null
            if (NetworkClient.isPosterHostPaused(url)) {
                lastError = "Poster host paused"
                continue
            }
            val host = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
            if (host.isNotBlank() && host in rateLimitedHosts) {
                lastError = "Rate limited (429)"
                continue
            }

            val firstAttempt = executeSingleFetch(client, coverCache, url, target.primaryUrl, withReferer = false)
            if (firstAttempt == null) return null
            if (firstAttempt.startsWith("Rate limited")) {
                if (host.isNotBlank()) rateLimitedHosts.add(host)
                return firstAttempt
            }
            if (firstAttempt.contains("403") && host.isNotBlank()) {
                val retryWithRef = executeSingleFetch(client, coverCache, url, target.primaryUrl, withReferer = true)
                if (retryWithRef == null) return null
                lastError = retryWithRef
            } else {
                lastError = firstAttempt
            }
        }
        return lastError
    }

    private fun executeSingleFetch(
        client: okhttp3.OkHttpClient,
        coverCache: CoverCache,
        fetchUrl: String,
        cacheKeyUrl: String,
        withReferer: Boolean
    ): String? {
        val reqBuilder = Request.Builder().url(fetchUrl).get()
        if (withReferer) {
            val origin = runCatching {
                val u = URI(fetchUrl)
                "${u.scheme ?: "https"}://${u.host}/"
            }.getOrNull()
            if (!origin.isNullOrBlank()) reqBuilder.header("Referer", origin)
            reqBuilder.header("User-Agent", BROWSER_UA)
        }
        return try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return CoverPreCacheLogic.classifyHttpError(resp.code)
                }
                val body = resp.body ?: return "Empty response"
                val contentType = resp.header("Content-Type")
                val bytes = body.bytes()
                if (!CoverPreCacheLogic.isValidImagePayload(contentType, bytes.size.toLong())) {
                    return "Invalid image response"
                }
                val saved = coverCache.saveCover(cacheKeyUrl, ByteArrayInputStream(bytes))
                if (saved != null) null else "Disk write failed"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            when {
                e is java.net.SocketTimeoutException -> "Timed out"
                e is java.net.UnknownHostException -> "Host unreachable"
                e is javax.net.ssl.SSLException -> "Host SSL error"
                e.javaClass.simpleName.contains("StreamReset", ignoreCase = true) -> "Host reset connection"
                else -> e.message?.take(42)?.ifBlank { "Network error" } ?: "Network error"
            }
        }
    }

    private fun hasValidatedInternet(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }
}

private fun com.omnitrack.app.data.preferences.PreferenceManager.cachedPerformanceSettingsOrDefault() =
    com.omnitrack.app.data.preferences.PreferenceManager.cachedPerformanceSettings
