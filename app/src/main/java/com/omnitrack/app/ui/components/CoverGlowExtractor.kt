package com.omnitrack.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.toBitmap
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.ui.theme.AccentArctic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private const val MAX_PALETTE_ENTRIES = 512
private const val PALETTE_FILE_NAME = "cover_palettes_v1.tsv"
private const val PALETTE_DECODE_PX = 96
private const val MAX_PRECOMPUTE_QUEUE = 24
private const val PRECOMPUTE_IDLE_MS = 260L
private const val PERSIST_DEBOUNCE_MS = 1_500L

/**
 * Bounded 2-tier (L1 LruCache + L2 disk) store and fling-safe idle precomputer
 * for cover glow colors. Zero main-thread disk I/O; zero Palette work during flings.
 */
object CoverGlowCache {
    private val memoryCache = LruCache<String, Int>(MAX_PALETTE_ENTRIES)
    private val localStampCache = ConcurrentHashMap<String, String>()
    private val paletteMutex = Mutex()

    @Suppress("OPT_IN_USAGE")
    private val ioDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val hydrationStarted = AtomicBoolean(false)
    private val hydrationDone = CompletableDeferred<Unit>()
    internal val hydrationEpoch = MutableStateFlow(0)

    private val isScrollingFlag = AtomicBoolean(false)
    private val lastActivityUptimeMs = AtomicLong(0L)

    private val queueLock = Any()
    private val pendingQueue = ArrayDeque<Pair<String, String>>()
    private val pendingKeys = HashSet<String>(MAX_PRECOMPUTE_QUEUE * 2)
    private var workerJob: Job? = null
    private var persistJob: Job? = null

    internal fun isLocalFilePath(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.startsWith("/") || trimmed.startsWith("file://", ignoreCase = true)
    }

    internal fun localFileOf(raw: String?): File? {
        val trimmed = raw?.trim().orEmpty()
        val path = when {
            trimmed.startsWith("file://", ignoreCase = true) -> trimmed.substring("file://".length)
            trimmed.startsWith("/") -> trimmed
            else -> return null
        }
        return path.takeIf { it.isNotBlank() }?.let(::File)
    }

    internal fun readLocalFileStamp(raw: String?): String? {
        val file = localFileOf(raw) ?: return null
        if (!file.isFile) return null
        val len = file.length()
        if (len <= 0L) return null
        return "${file.lastModified()}:$len"
    }

    internal fun parsePaletteTsvLine(line: String): Triple<String, Int, String?>? {
        val firstTab = line.indexOf('\t')
        if (firstTab <= 0 || firstTab >= line.lastIndex) return null
        val rgb = line.substring(0, firstTab).toLongOrNull(16)?.toInt() ?: return null
        val secondTab = line.indexOf('\t', firstTab + 1)
        val key: String
        val stamp: String?
        if (secondTab > firstTab) {
            key = line.substring(firstTab + 1, secondTab)
            stamp = line.substring(secondTab + 1).takeIf { it.isNotEmpty() }
        } else {
            key = line.substring(firstTab + 1)
            stamp = null
        }
        if (key.isEmpty()) return null
        return Triple(key, rgb, stamp)
    }

    internal fun formatPaletteTsvLine(key: String, rgb: Int, stamp: String?): String? {
        if (key.isEmpty() || key.contains('\n') || key.contains('\r') || key.contains('\t')) return null
        val hex = Integer.toHexString(rgb)
        val safeStamp = stamp?.takeIf { it.isNotEmpty() && !it.contains('\t') && !it.contains('\n') && !it.contains('\r') }
        return if (safeStamp != null) "$hex\t$key\t$safeStamp" else "$hex\t$key"
    }

    fun normalizeKey(imageUrl: String?): String? =
        imageUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { LosslessCoverMapper.toLosslessUrl(it) }

    fun getCachedRgb(cacheKey: String): Int? = memoryCache.get(cacheKey)

    internal fun getCachedLocalStamp(cacheKey: String): String? = localStampCache[cacheKey]

    /**
     * Evicts cached cover palette colors from both L1 memory and L2 disk immediately so
     * cover/banner replacements take effect right away and survive force-stop.
     */
    fun invalidate(context: Context? = null, vararg imageUrls: String?) {
        val keys = HashSet<String>()
        imageUrls.forEach { raw ->
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isNotEmpty()) {
                keys.add(trimmed)
                normalizeKey(trimmed)?.let { keys.add(it) }
            }
        }
        if (keys.isEmpty()) return
        keys.forEach { k ->
            memoryCache.remove(k)
            localStampCache.remove(k)
        }
        synchronized(queueLock) {
            keys.forEach { pendingKeys.remove(it) }
            if (pendingQueue.isNotEmpty()) {
                val iter = pendingQueue.iterator()
                while (iter.hasNext()) {
                    if (iter.next().first in keys) iter.remove()
                }
            }
        }
        hydrationEpoch.value = hydrationEpoch.value + 1
        val appContext = context?.applicationContext ?: return
        synchronized(queueLock) {
            persistJob?.cancel()
            persistJob = scope.launch {
                if (hydrationStarted.get()) hydrationDone.await()
                keys.forEach { k ->
                    memoryCache.remove(k)
                    localStampCache.remove(k)
                }
                persistSnapshot(appContext)
            }
        }
    }

    /** Call once early (e.g. Application.onCreate or first screen) to hydrate L1 from disk on IO. */
    fun warmUp(context: Context) {
        if (!hydrationStarted.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        scope.launch {
            try {
                val file = paletteFile(appContext)
                if (file.isFile) {
                    val lines = file.readLines(Charsets.UTF_8)
                    val startIdx = (lines.size - MAX_PALETTE_ENTRIES).coerceAtLeast(0)
                    var prunedStale = false
                    for (i in startIdx until lines.size) {
                        val parsed = parsePaletteTsvLine(lines[i]) ?: continue
                        val (key, rgb, savedStamp) = parsed
                        if (isLocalFilePath(key)) {
                            val liveStamp = readLocalFileStamp(key)
                            if (liveStamp == null || (savedStamp != null && savedStamp != liveStamp)) {
                                prunedStale = true
                                continue
                            }
                            localStampCache[key] = liveStamp
                        }
                        memoryCache.put(key, rgb)
                    }
                    if (prunedStale) {
                        persistSnapshot(appContext)
                    }
                }
            } catch (_: Exception) {
                // Corrupt or unreadable cache file is safely ignored and overwritten on next flush
            } finally {
                hydrationEpoch.value = 1
                hydrationDone.complete(Unit)
            }
        }
    }

    internal suspend fun awaitHydrated(context: Context) {
        warmUp(context)
        hydrationDone.await()
    }

    /** Optional hook from LazyVerticalGrid / LazyRow / Pager scroll state. */
    fun setScrolling(scrolling: Boolean) {
        isScrollingFlag.set(scrolling)
        if (scrolling) lastActivityUptimeMs.set(SystemClock.uptimeMillis())
    }

    /** Lightweight O(1) stamp called when grid cards bind so precompute stays paused during fling. */
    fun notifyUiActivity() {
        lastActivityUptimeMs.set(SystemClock.uptimeMillis())
    }

    /**
     * Enqueues a cover for low-priority idle palette precomputation if not already cached.
     * Drops oldest entries beyond [MAX_PRECOMPUTE_QUEUE] so only viewport items compute after fling stops.
     */
    fun enqueuePrecomputeIfMissing(context: Context, imageUrl: String?) {
        val raw = imageUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val key = normalizeKey(raw) ?: return
        if (memoryCache.get(key) != null) return

        val appContext = context.applicationContext
        warmUp(appContext)
        lastActivityUptimeMs.set(SystemClock.uptimeMillis())

        synchronized(queueLock) {
            if (!pendingKeys.add(key)) return
            if (pendingQueue.size >= MAX_PRECOMPUTE_QUEUE) {
                val evicted = pendingQueue.removeFirstOrNull()
                if (evicted != null) pendingKeys.remove(evicted.first)
            }
            pendingQueue.addLast(key to raw)
            if (workerJob?.isActive != true) {
                workerJob = scope.launch { runPrecomputeWorker(appContext) }
            }
        }
    }

    internal suspend fun extractAndStore(
        context: Context,
        cacheKey: String,
        sourceUrl: String,
        allowNetwork: Boolean
    ): Int? {
        val isLocal = isLocalFilePath(sourceUrl)
        if (!isLocal) {
            memoryCache.get(cacheKey)?.let { return it }
        }
        return paletteMutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    val liveStamp = if (isLocal) readLocalFileStamp(sourceUrl) else null
                    val existingRgb = memoryCache.get(cacheKey)
                    if (existingRgb != null && (!isLocal || (liveStamp != null && localStampCache[cacheKey] == liveStamp))) {
                        return@withContext existingRgb
                    }
                    if (isLocal && existingRgb != null) {
                        memoryCache.remove(cacheKey)
                        localStampCache.remove(cacheKey)
                    }
                    val model: Any = ArtworkModelResolver.toCoilModel(sourceUrl, preferGridThumbnail = true)
                        ?: LosslessCoverMapper.toGridThumbnailUrl(sourceUrl)
                    val request = ImageRequest.Builder(context)
                        .data(model)
                        .size(PALETTE_DECODE_PX)
                        .precision(Precision.INEXACT)
                        .allowHardware(false)
                        // Never pollute Coil's RAM cache with 96px software bitmaps used only for Palette
                        .memoryCachePolicy(CachePolicy.DISABLED)
                        .diskCachePolicy(if (isLocal) CachePolicy.DISABLED else CachePolicy.READ_ONLY)
                        .networkCachePolicy(if (allowNetwork) CachePolicy.ENABLED else CachePolicy.DISABLED)
                        .build()

                    val result = SingletonImageLoader.get(context).execute(request)
                    if (result !is SuccessResult) return@withContext null

                    val rawBitmap = result.image.toBitmap()
                    val softwareBitmap = if (rawBitmap.config == Bitmap.Config.HARDWARE) {
                        rawBitmap.copy(Bitmap.Config.ARGB_8888, false)
                    } else {
                        rawBitmap
                    }
                    try {
                        val palette = Palette.from(softwareBitmap)
                            .maximumColorCount(16)
                            .generate()
                        val targetRgb = palette.vibrantSwatch?.rgb
                            ?: palette.dominantSwatch?.rgb
                            ?: palette.mutedSwatch?.rgb
                        if (targetRgb != null) {
                            memoryCache.put(cacheKey, targetRgb)
                            if (liveStamp != null) {
                                localStampCache[cacheKey] = liveStamp
                            }
                            schedulePersist(context.applicationContext)
                        }
                        targetRgb
                    } finally {
                        if (softwareBitmap !== rawBitmap) softwareBitmap.recycle()
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    private suspend fun runPrecomputeWorker(appContext: Context) {
        hydrationDone.await()
        while (scope.isActive) {
            // Wait until scrolling and card-bind bursts fully settle
            while (isScrollingFlag.get() || SystemClock.uptimeMillis() - lastActivityUptimeMs.get() < PRECOMPUTE_IDLE_MS) {
                delay(80L)
            }

            val next = synchronized(queueLock) {
                val item = pendingQueue.removeFirstOrNull()
                if (item != null) pendingKeys.remove(item.first)
                item
            } ?: break

            val (key, rawUrl) = next
            if (memoryCache.get(key) != null) continue

            // Disk/local-file only in background: never fires network calls
            extractAndStore(appContext, key, rawUrl, allowNetwork = false)
            delay(16L) // Yield breather so RenderThread / UI always stay ahead
        }
    }

    private fun schedulePersist(appContext: Context) {
        synchronized(queueLock) {
            persistJob?.cancel()
            persistJob = scope.launch {
                delay(PERSIST_DEBOUNCE_MS)
                persistSnapshot(appContext)
            }
        }
    }

    private fun persistSnapshot(appContext: Context) {
        runCatching {
            val snapshot = memoryCache.snapshot()
            val target = paletteFile(appContext)
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "$PALETTE_FILE_NAME.tmp")
            tmp.bufferedWriter(Charsets.UTF_8).use { writer ->
                for ((k, rgb) in snapshot) {
                    val formatted = formatPaletteTsvLine(k, rgb, localStampCache[k]) ?: continue
                    writer.write(formatted)
                    writer.write('\n'.code)
                }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun paletteFile(appContext: Context): File {
        val dir = runCatching { appContext.noBackupFilesDir }.getOrNull() ?: appContext.cacheDir
        return File(dir, PALETTE_FILE_NAME)
    }
}

/**
 * Returns the dominant/vibrant glow tint for [imageUrl].
 * - Instant on Frame 0 for any precomputed or persisted cover (no 180ms delay, no flash).
 * - On an uncached miss, retains the previous glow color during a 180ms settle window
 *   so fast swipes never flash or stack parallel Palette jobs.
 */
@Composable
fun rememberCoverDominantColor(
    imageUrl: String?,
    fallbackColor: Color = AccentArctic
): Color {
    val context = LocalContext.current
    val cacheKey = remember(imageUrl) { CoverGlowCache.normalizeKey(imageUrl) }
    val hydrationEpoch by CoverGlowCache.hydrationEpoch.collectAsState()

    // Synchronous L1 hit (including entries loaded from disk): 0ms delay on Frame 0
    val instantCachedRgb = remember(cacheKey, hydrationEpoch) {
        cacheKey?.let { CoverGlowCache.getCachedRgb(it) }
    }

    // Unkeyed state preserves previous glow across target switches (no fallback flash)
    val lastColorState = remember {
        mutableStateOf(instantCachedRgb?.let(::Color) ?: fallbackColor)
    }

    LaunchedEffect(cacheKey, instantCachedRgb, hydrationEpoch) {
        if (cacheKey == null || imageUrl.isNullOrBlank()) {
            lastColorState.value = fallbackColor
            return@LaunchedEffect
        }

        if (instantCachedRgb != null) {
            lastColorState.value = Color(instantCachedRgb)
            if (CoverGlowCache.isLocalFilePath(imageUrl)) {
                val stale = withContext(Dispatchers.IO) {
                    val liveStamp = CoverGlowCache.readLocalFileStamp(imageUrl)
                    val cachedStamp = CoverGlowCache.getCachedLocalStamp(cacheKey)
                    liveStamp != null && cachedStamp != liveStamp
                }
                if (stale) {
                    val refreshed = CoverGlowCache.extractAndStore(
                        context = context,
                        cacheKey = cacheKey,
                        sourceUrl = imageUrl,
                        allowNetwork = false
                    )
                    if (refreshed != null) {
                        lastColorState.value = Color(refreshed)
                    }
                }
            }
            return@LaunchedEffect
        }

        // Wait for initial async disk hydration (~2-4ms on cold start) before deciding it's a miss
        CoverGlowCache.awaitHydrated(context)
        CoverGlowCache.getCachedRgb(cacheKey)?.let { hydrated ->
            lastColorState.value = Color(hydrated)
            return@LaunchedEffect
        }

        // True miss: settle gate prevents compute during rapid hero/detail swipes
        delay(180L)
        CoverGlowCache.getCachedRgb(cacheKey)?.let { cached ->
            lastColorState.value = Color(cached)
            return@LaunchedEffect
        }

        val extracted = CoverGlowCache.extractAndStore(
            context = context,
            cacheKey = cacheKey,
            sourceUrl = imageUrl,
            allowNetwork = true
        )
        if (extracted != null) {
            lastColorState.value = Color(extracted)
        }
    }

    return when {
        cacheKey == null -> fallbackColor
        instantCachedRgb != null -> Color(instantCachedRgb)
        else -> lastColorState.value
    }
}
