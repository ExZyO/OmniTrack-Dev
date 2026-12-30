package com.omnitrack.app.util

import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure-JVM, thread-safe debug telemetry tracker for invisible background health issues:
 *  - Image pipeline RAM/Disk/Network cache-hit ratio & slow/failed artwork loads
 *  - Duplicate HTTP requests firing for the exact same URL within a short window
 *  - Silent background errors captured in catch blocks
 *
 * Wired only in `BuildConfig.DEBUG` builds so Release APKs pay zero runtime overhead.
 */
object DebugHealthTelemetry {

    enum class ArtworkSource {
        MEMORY_CACHE,
        MEMORY,
        DISK,
        NETWORK,
        ERROR
    }

    data class Snapshot(
        val memoryHits: Long,
        val diskHits: Long,
        val networkHits: Long,
        val artworkErrors: Long,
        val slowArtworkLoads: Long,
        val totalArtworkDurationMs: Long,
        val totalHttpRequests: Long,
        val duplicateHttpRequests: Long,
        val silentErrors: Long,
        val http429Count: Long = 0L,
        val http5xxCount: Long = 0L,
        val http404Count: Long = 0L,
        val httpErrCount: Long = 0L,
        val maxHttpDurationMs: Long = 0L,
        val topDuplicateUrls: List<Pair<String, Int>>,
        val recentSilentErrors: List<String>,
        val budgetBreaches: List<String> = emptyList()
    ) {
        val totalArtworkSuccess: Long
            get() = memoryHits + diskHits + networkHits

        val totalArtworkLoads: Long
            get() = totalArtworkSuccess + artworkErrors

        val ramHitPercent: Double
            get() = if (totalArtworkSuccess == 0L) 0.0 else (memoryHits * 100.0) / totalArtworkSuccess

        val localHitPercent: Double
            get() = if (totalArtworkSuccess == 0L) 0.0 else ((memoryHits + diskHits) * 100.0) / totalArtworkSuccess

        val avgArtworkDurationMs: Double
            get() = if (totalArtworkLoads == 0L) 0.0 else totalArtworkDurationMs.toDouble() / totalArtworkLoads
    }

    const val DUPLICATE_HTTP_WINDOW_MS: Long = 2_000L
    const val SLOW_ARTWORK_THRESHOLD_MS: Long = 350L
    const val AUTO_CHECKPOINT_ARTWORK_INTERVAL: Long = 25L
    const val BUDGET_MAX_DUP_HTTP: Long = 10L
    const val BUDGET_MAX_SLOW_ARTWORK: Long = 25L
    const val BUDGET_MAX_ARTWORK_ERRORS: Long = 5L
    const val BUDGET_MAX_AVG_ARTWORK_MS: Double = 200.0
    const val BUDGET_MAX_HTTP_DURATION_MS: Long = 8_000L
    private const val MAX_TRACKED_URLS: Int = 128
    private const val MAX_RECENT_SILENT_ERRORS: Int = 12
    private val numericSegmentRegex = Regex("/\\d+(?=/|$)")
    private val uuidSegmentRegex = Regex("/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}(?=/|$)")
    private val hexTokenSegmentRegex = Regex("/[0-9a-fA-F]{16,}(?=/|$)")

    @Volatile
    var logCallback: ((level: String, tag: String, message: String) -> Unit)? = null

    private val memoryHits = AtomicLong(0L)
    private val diskHits = AtomicLong(0L)
    private val networkHits = AtomicLong(0L)
    private val artworkErrors = AtomicLong(0L)
    private val slowArtworkLoads = AtomicLong(0L)
    private val totalArtworkDurationMs = AtomicLong(0L)

    private val totalHttpRequests = AtomicLong(0L)
    private val duplicateHttpRequests = AtomicLong(0L)
    private val silentErrors = AtomicLong(0L)
    private val http429Count = AtomicLong(0L)
    private val http5xxCount = AtomicLong(0L)
    private val http404Count = AtomicLong(0L)
    private val httpErrCount = AtomicLong(0L)
    private val maxHttpDurationMs = AtomicLong(0L)
    private val lastCheckpointMs = AtomicLong(0L)

    private val urlLock = Any()
    private val recentHttpTimestamps = object : LinkedHashMap<String, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
            return size > MAX_TRACKED_URLS
        }
    }
    private val duplicateUrlCounts = LinkedHashMap<String, Int>()
    private val recentSilentErrorList = ArrayDeque<String>(MAX_RECENT_SILENT_ERRORS)

    fun recordArtworkLoad(
        source: ArtworkSource,
        url: String?,
        durationMs: Long,
        errorDetail: String? = null
    ) {
        val clampedDuration = durationMs.coerceAtLeast(0L)
        totalArtworkDurationMs.addAndGet(clampedDuration)

        when (source) {
            ArtworkSource.MEMORY_CACHE, ArtworkSource.MEMORY -> memoryHits.incrementAndGet()
            ArtworkSource.DISK -> diskHits.incrementAndGet()
            ArtworkSource.NETWORK -> networkHits.incrementAndGet()
            ArtworkSource.ERROR -> artworkErrors.incrementAndGet()
        }

        val isSlow = clampedDuration >= SLOW_ARTWORK_THRESHOLD_MS
        if (isSlow) {
            slowArtworkLoads.incrementAndGet()
        }

        val shortUrl = url?.take(140).orEmpty().ifBlank { "<unknown>" }
        when {
            source == ArtworkSource.ERROR -> {
                logCallback?.invoke(
                    "W",
                    "Health",
                    "[ART-ERR] (${clampedDuration}ms) $shortUrl :: ${errorDetail ?: "unknown error"}"
                )
            }
            isSlow -> {
                logCallback?.invoke(
                    "D",
                    "Health",
                    "[ART-SLOW] src=${source.name} (${clampedDuration}ms) $shortUrl"
                )
            }
        }

        val totalLoads = memoryHits.get() + diskHits.get() + networkHits.get() + artworkErrors.get()
        if (totalLoads > 0L && totalLoads % AUTO_CHECKPOINT_ARTWORK_INTERVAL == 0L) {
            emitSummaryCheckpoint(reason = "auto-$totalLoads")
        }
    }

    /**
     * Emits the current health summary into the attached debug log sink (Logcat + AppLogger)
     * so external PC log captures automatically include cache hit-rate and HTTP totals.
     */
    fun emitSummaryCheckpoint(
        reason: String,
        nowMs: Long = System.currentTimeMillis(),
        minIntervalMs: Long = 5_000L
    ): Boolean {
        val cb = logCallback ?: return false
        if (!hasActivity()) return false
        if (minIntervalMs > 0L) {
            val prev = lastCheckpointMs.get()
            if (prev > 0L && nowMs >= prev && (nowMs - prev) < minIntervalMs) {
                return false
            }
            if (!lastCheckpointMs.compareAndSet(prev, nowMs)) {
                return false
            }
        } else {
            lastCheckpointMs.set(nowMs)
        }
        val lines = formatSummary().lines()
        cb.invoke("I", "Health", "[HEALTH-SNAPSHOT:$reason] ${lines.drop(1).joinToString(" || ")}")
        lines.drop(1).forEach { line ->
            if (line.isNotBlank()) {
                cb.invoke("I", "Health", line)
            }
        }
        return true
    }

    /**
     * Converts a raw URL into a privacy-safe endpoint template (scheme://host/path with IDs/UUIDs/
     * query values stripped) so duplicate groups never leak tokens, search terms, or usernames.
     */
    fun toEndpointTemplate(rawUrl: String): String {
        val noQuery = rawUrl.substringBefore('?').substringBefore('#')
        val normalized = noQuery
            .replace(uuidSegmentRegex, "/{uuid}")
            .replace(hexTokenSegmentRegex, "/{hex}")
            .replace(numericSegmentRegex, "/{id}")
        val querySuffix = if (rawUrl.contains('?')) {
            val keys = rawUrl.substringAfter('?').substringBefore('#')
                .split('&')
                .mapNotNull { part -> part.substringBefore('=').trim().takeIf { it.isNotEmpty() } }
                .distinct()
                .sorted()
            if (keys.isEmpty()) "" else "?${keys.joinToString("&") { "$it=*" }}"
        } else {
            ""
        }
        return (normalized + querySuffix).take(160)
    }

    fun recordHttpOutcome(statusCode: Int?, durationMs: Long) {
        val clamped = durationMs.coerceAtLeast(0L)
        while (true) {
            val prev = maxHttpDurationMs.get()
            if (clamped <= prev || maxHttpDurationMs.compareAndSet(prev, clamped)) break
        }
        when {
            statusCode == null -> httpErrCount.incrementAndGet()
            statusCode == 429 -> http429Count.incrementAndGet()
            statusCode == 404 -> http404Count.incrementAndGet()
            statusCode >= 500 -> http5xxCount.incrementAndGet()
        }
    }

    /**
     * Records an outgoing HTTP request and returns `true` if the exact same method + sanitized URL
     * fired again within [DUPLICATE_HTTP_WINDOW_MS]. Duplicate summary buckets are grouped using
     * privacy-safe [toEndpointTemplate] keys so tokens/queries/IDs are never printed.
     */
    fun recordHttpRequest(
        method: String,
        sanitizedUrl: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        totalHttpRequests.incrementAndGet()
        val upperMethod = method.uppercase(Locale.US)
        val template = toEndpointTemplate(sanitizedUrl)
        // GraphQL POST endpoints multiplex distinct queries/mutations onto one URL; skip URL-only dup warnings.
        if (upperMethod == "POST" && template.lowercase(Locale.US).contains("graphql")) {
            return false
        }
        val exactKey = "$upperMethod $sanitizedUrl"
        val displayKey = "$upperMethod $template"
        var deltaMs = -1L
        val isDuplicate: Boolean
        synchronized(urlLock) {
            val prev = recentHttpTimestamps[exactKey]
            recentHttpTimestamps[exactKey] = nowMs
            if (prev != null && nowMs >= prev && (nowMs - prev) <= DUPLICATE_HTTP_WINDOW_MS) {
                isDuplicate = true
                deltaMs = nowMs - prev
                duplicateUrlCounts[displayKey] = (duplicateUrlCounts[displayKey] ?: 0) + 1
                if (duplicateUrlCounts.size > MAX_TRACKED_URLS) {
                    val firstKey = duplicateUrlCounts.keys.firstOrNull()
                    if (firstKey != null) duplicateUrlCounts.remove(firstKey)
                }
            } else {
                isDuplicate = false
            }
        }
        if (isDuplicate) {
            duplicateHttpRequests.incrementAndGet()
            logCallback?.invoke(
                "W",
                "Health",
                "[DUP-HTTP] Duplicate request after ${deltaMs}ms: $displayKey"
            )
        }
        return isDuplicate
    }

    fun recordSilentError(tag: String, message: String) {
        silentErrors.incrementAndGet()
        val entry = "[$tag] ${message.take(180)}"
        synchronized(urlLock) {
            if (recentSilentErrorList.size >= MAX_RECENT_SILENT_ERRORS) {
                recentSilentErrorList.removeFirst()
            }
            recentSilentErrorList.addLast(entry)
        }
        logCallback?.invoke("W", "Health", "[SILENT-ERR] $entry")
    }

    fun snapshot(): Snapshot {
        val topDups: List<Pair<String, Int>>
        val recentErrs: List<String>
        synchronized(urlLock) {
            topDups = duplicateUrlCounts.entries
                .sortedByDescending { it.value }
                .take(5)
                .map { it.key to it.value }
            recentErrs = recentSilentErrorList.toList()
        }
        val dupTotal = duplicateHttpRequests.get()
        val err429 = http429Count.get()
        val err5xx = http5xxCount.get()
        val artErr = artworkErrors.get()
        val artSlow = slowArtworkLoads.get()
        val maxMs = maxHttpDurationMs.get()
        val totalArt = memoryHits.get() + diskHits.get() + networkHits.get() + artErr
        val avgArt = if (totalArt == 0L) 0.0 else totalArtworkDurationMs.get().toDouble() / totalArt
        val breaches = buildList {
            if (dupTotal > BUDGET_MAX_DUP_HTTP) add("dupHttp=$dupTotal>$BUDGET_MAX_DUP_HTTP")
            if (err429 > 0L) add("http429=$err429>0")
            if (err5xx > 0L) add("http5xx=$err5xx>0")
            if (artErr > BUDGET_MAX_ARTWORK_ERRORS) add("artErr=$artErr>$BUDGET_MAX_ARTWORK_ERRORS")
            if (artSlow > BUDGET_MAX_SLOW_ARTWORK) add("artSlow=$artSlow>$BUDGET_MAX_SLOW_ARTWORK")
            if (avgArt > BUDGET_MAX_AVG_ARTWORK_MS) add(String.format(Locale.US, "avgArtMs=%.1f>%.0f", avgArt, BUDGET_MAX_AVG_ARTWORK_MS))
            if (maxMs > BUDGET_MAX_HTTP_DURATION_MS) add("maxHttpMs=$maxMs>$BUDGET_MAX_HTTP_DURATION_MS")
        }
        return Snapshot(
            memoryHits = memoryHits.get(),
            diskHits = diskHits.get(),
            networkHits = networkHits.get(),
            artworkErrors = artErr,
            slowArtworkLoads = artSlow,
            totalArtworkDurationMs = totalArtworkDurationMs.get(),
            totalHttpRequests = totalHttpRequests.get(),
            duplicateHttpRequests = dupTotal,
            silentErrors = silentErrors.get(),
            http429Count = err429,
            http5xxCount = err5xx,
            http404Count = http404Count.get(),
            httpErrCount = httpErrCount.get(),
            maxHttpDurationMs = maxMs,
            topDuplicateUrls = topDups,
            recentSilentErrors = recentErrs,
            budgetBreaches = breaches
        )
    }

    fun hasActivity(): Boolean {
        return memoryHits.get() > 0L ||
            diskHits.get() > 0L ||
            networkHits.get() > 0L ||
            artworkErrors.get() > 0L ||
            totalHttpRequests.get() > 0L ||
            silentErrors.get() > 0L
    }

    fun formatSummary(): String {
        val s = snapshot()
        val sb = StringBuilder()
        sb.appendLine("=== BACKGROUND HEALTH SUMMARY (DEBUG) ===")
        sb.appendLine(
            String.format(
                Locale.US,
                "Artwork Cache: total=%d | RAM=%d (%.1f%%) | Disk=%d | Local=%.1f%% | Network=%d | Errors=%d | Slow(>=%dms)=%d | Avg=%.1fms",
                s.totalArtworkLoads,
                s.memoryHits,
                s.ramHitPercent,
                s.diskHits,
                s.localHitPercent,
                s.networkHits,
                s.artworkErrors,
                SLOW_ARTWORK_THRESHOLD_MS,
                s.slowArtworkLoads,
                s.avgArtworkDurationMs
            )
        )
        sb.appendLine(
            "HTTP Activity: total=${s.totalHttpRequests} | Duplicates(<=${DUPLICATE_HTTP_WINDOW_MS}ms)=${s.duplicateHttpRequests} | 429=${s.http429Count} | 5xx=${s.http5xxCount} | 404=${s.http404Count} | NetErr=${s.httpErrCount} | MaxMs=${s.maxHttpDurationMs} | SilentErrors=${s.silentErrors}"
        )
        sb.appendLine(
            if (s.budgetBreaches.isEmpty()) "BUDGETS: PASS"
            else "BUDGETS: BREACH (${s.budgetBreaches.joinToString(", ")})"
        )
        if (s.topDuplicateUrls.isNotEmpty()) {
            sb.appendLine("Top Duplicate HTTP URLs:")
            s.topDuplicateUrls.forEach { (url, count) ->
                sb.appendLine("  - ${count}x $url")
            }
        }
        if (s.recentSilentErrors.isNotEmpty()) {
            sb.appendLine("Recent Silent Errors:")
            s.recentSilentErrors.forEach { err ->
                sb.appendLine("  - $err")
            }
        }
        return sb.toString().trimEnd()
    }

    fun reset() {
        memoryHits.set(0L)
        diskHits.set(0L)
        networkHits.set(0L)
        artworkErrors.set(0L)
        slowArtworkLoads.set(0L)
        totalArtworkDurationMs.set(0L)
        totalHttpRequests.set(0L)
        duplicateHttpRequests.set(0L)
        silentErrors.set(0L)
        http429Count.set(0L)
        http5xxCount.set(0L)
        http404Count.set(0L)
        httpErrCount.set(0L)
        maxHttpDurationMs.set(0L)
        lastCheckpointMs.set(0L)
        synchronized(urlLock) {
            recentHttpTimestamps.clear()
            duplicateUrlCounts.clear()
            recentSilentErrorList.clear()
        }
    }
}
