package com.omnitrack.app.data.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * Host-level Rate Limiter & Request Coalescer.
 * Enforces strict single-permit semaphores and minimum pacing intervals to avoid HTTP 429 penalties.
 * Coalesces duplicate in-flight requests for identical keys into a shared Deferred.
 */
object NetworkPacer {

    private val aniListSemaphore = Semaphore(4)
    private var lastAniListCallTime = 0L
    private const val ANILIST_MIN_INTERVAL_MS = 50L // Parallel GraphQL queries with fast burst

    private val aniListSearchSemaphore = Semaphore(2)
    @Volatile private var lastAniListSearchCallTime = 0L
    private const val ANILIST_SEARCH_MIN_INTERVAL_MS = 25L

    private val coalesceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val mangaDexSemaphore = Semaphore(2)
    private var lastMangaDexCallTime = 0L
    private const val MANGADEX_MIN_INTERVAL_MS = 100L

    private val tmdbSemaphore = Semaphore(8) // Parallel HTTP/2 multiplexing (Chimanew / Nuvio parity)
    private var lastTmdbCallTime = 0L
    private const val TMDB_MIN_INTERVAL_MS = 0L // TMDb developer API handles parallel requests without artificial delay

    private val steamSemaphore = Semaphore(1)
    private var lastSteamCallTime = 0L
    private const val STEAM_MIN_INTERVAL_MS = 1500L

    private val bangumiSemaphore = Semaphore(1)
    private var lastBangumiCallTime = 0L
    private const val BANGUMI_MIN_INTERVAL_MS = 500L

    private val vndbSemaphore = Semaphore(1)
    private var lastVndbCallTime = 0L
    private const val VNDB_MIN_INTERVAL_MS = 600L

    private val jikanSemaphore = Semaphore(1)
    private var lastJikanCallTime = 0L
    private const val JIKAN_MIN_INTERVAL_MS = 350L

    private val aniZipSemaphore = Semaphore(2)
    private var lastAniZipCallTime = 0L
    private const val ANIZIP_MIN_INTERVAL_MS = 100L

    private val igdbSemaphore = Semaphore(2)
    @Volatile private var lastIgdbCallTime = 0L
    private const val IGDB_MIN_INTERVAL_MS = 270L

    private val openLibrarySemaphore = Semaphore(3)
    @Volatile private var lastOpenLibraryCallTime = 0L
    private const val OPENLIBRARY_MIN_INTERVAL_MS = 220L

    private val hardcoverSemaphore = Semaphore(1)
    @Volatile private var lastHardcoverCallTime = 0L
    @Volatile private var hardcoverCooldownUntilMs = 0L
    private const val HARDCOVER_MIN_INTERVAL_MS = 1150L

    private val generalSemaphore = Semaphore(2)

    private val coalescingMutex = Mutex()
    private val inFlightRequests = ConcurrentHashMap<String, Deferred<Any?>>()

    suspend fun <T> withAniListPacing(block: suspend () -> T): T = aniListSemaphore.withPermit {
        if (ANILIST_MIN_INTERVAL_MS > 0L) {
            val now = System.currentTimeMillis()
            val elapsed = now - lastAniListCallTime
            if (elapsed < ANILIST_MIN_INTERVAL_MS) {
                delay(ANILIST_MIN_INTERVAL_MS - elapsed)
            }
        }
        try {
            block()
        } finally {
            lastAniListCallTime = System.currentTimeMillis()
        }
    }

    suspend fun <T> withAniListSearchPacing(block: suspend () -> T): T = aniListSearchSemaphore.withPermit {
        val now = System.currentTimeMillis()
        val elapsed = now - lastAniListSearchCallTime
        if (elapsed < ANILIST_SEARCH_MIN_INTERVAL_MS) {
            delay(ANILIST_SEARCH_MIN_INTERVAL_MS - elapsed)
        }
        try {
            block()
        } finally {
            lastAniListSearchCallTime = System.currentTimeMillis()
        }
    }

    suspend fun <T> withMangaDexPacing(block: suspend () -> T): T = mangaDexSemaphore.withPermit {
        val now = System.currentTimeMillis()
        val elapsed = now - lastMangaDexCallTime
        if (elapsed < MANGADEX_MIN_INTERVAL_MS) {
            delay(MANGADEX_MIN_INTERVAL_MS - elapsed)
        }
        try {
            block()
        } finally {
            lastMangaDexCallTime = System.currentTimeMillis()
        }
    }

    suspend fun <T> withTmdbPacing(block: suspend () -> T): T = tmdbSemaphore.withPermit {
        if (TMDB_MIN_INTERVAL_MS > 0L) {
            val now = System.currentTimeMillis()
            val elapsed = now - lastTmdbCallTime
            if (elapsed < TMDB_MIN_INTERVAL_MS) {
                delay(TMDB_MIN_INTERVAL_MS - elapsed)
            }
        }
        try {
            block()
        } finally {
            lastTmdbCallTime = System.currentTimeMillis()
        }
    }

    suspend fun <T> withSteamPacing(block: suspend () -> T): T = steamSemaphore.withPermit {
        val now = System.currentTimeMillis()
        val elapsed = now - lastSteamCallTime
        if (elapsed < STEAM_MIN_INTERVAL_MS) {
            delay(STEAM_MIN_INTERVAL_MS - elapsed)
        }
        try {
            block()
        } finally {
            lastSteamCallTime = System.currentTimeMillis()
        }
    }

    suspend fun <T> withBangumiPacing(block: suspend () -> T): T = bangumiSemaphore.withPermit {
        val now = System.currentTimeMillis()
        val elapsed = now - lastBangumiCallTime
        if (elapsed < BANGUMI_MIN_INTERVAL_MS) {
            delay(BANGUMI_MIN_INTERVAL_MS - elapsed)
        }
        try {
            block()
        } finally {
            lastBangumiCallTime = System.currentTimeMillis()
        }
    }

    suspend fun <T> withVndbPacing(block: suspend () -> T): T = vndbSemaphore.withPermit {
        val now = System.currentTimeMillis()
        val elapsed = now - lastVndbCallTime
        if (elapsed < VNDB_MIN_INTERVAL_MS) {
            delay(VNDB_MIN_INTERVAL_MS - elapsed)
        }
        try {
            block()
        } finally {
            lastVndbCallTime = System.currentTimeMillis()
        }
    }

    suspend fun <T> withJikanPacing(block: suspend () -> T): T = jikanSemaphore.withPermit {
        val now = System.currentTimeMillis()
        val elapsed = now - lastJikanCallTime
        if (elapsed < JIKAN_MIN_INTERVAL_MS) {
            delay(JIKAN_MIN_INTERVAL_MS - elapsed)
        }
        try {
            block()
        } finally {
            lastJikanCallTime = System.currentTimeMillis()
        }
    }

    suspend fun <T> withAniZipPacing(block: suspend () -> T): T = aniZipSemaphore.withPermit {
        val now = System.currentTimeMillis()
        val elapsed = now - lastAniZipCallTime
        if (elapsed < ANIZIP_MIN_INTERVAL_MS) {
            delay(ANIZIP_MIN_INTERVAL_MS - elapsed)
        }
        try {
            block()
        } finally {
            lastAniZipCallTime = System.currentTimeMillis()
        }
    }

    suspend fun <T> withIgdbPacing(block: suspend () -> T): T = igdbSemaphore.withPermit {
        val now = System.currentTimeMillis()
        val elapsed = now - lastIgdbCallTime
        if (elapsed < IGDB_MIN_INTERVAL_MS) {
            delay(IGDB_MIN_INTERVAL_MS - elapsed)
        }
        try {
            block()
        } finally {
            lastIgdbCallTime = System.currentTimeMillis()
        }
    }

    suspend fun <T> withOpenLibraryPacing(block: suspend () -> T): T = openLibrarySemaphore.withPermit {
        val now = System.currentTimeMillis()
        val elapsed = now - lastOpenLibraryCallTime
        if (elapsed < OPENLIBRARY_MIN_INTERVAL_MS) {
            delay(OPENLIBRARY_MIN_INTERVAL_MS - elapsed)
        }
        try {
            block()
        } finally {
            lastOpenLibraryCallTime = System.currentTimeMillis()
        }
    }

    fun notifyHardcoverRateLimited(waitMs: Long = 1800L) {
        val clampedWait = waitMs.coerceIn(1000L, 10_000L)
        val target = System.currentTimeMillis() + clampedWait
        if (target > hardcoverCooldownUntilMs) {
            hardcoverCooldownUntilMs = target
        }
    }

    suspend fun <T> withHardcoverPacing(block: suspend () -> T): T = hardcoverSemaphore.withPermit {
        val now = System.currentTimeMillis()
        val intervalDue = lastHardcoverCallTime + HARDCOVER_MIN_INTERVAL_MS
        val dueAt = maxOf(intervalDue, hardcoverCooldownUntilMs)
        if (dueAt > now) {
            delay(dueAt - now)
        }
        try {
            block()
        } finally {
            lastHardcoverCallTime = System.currentTimeMillis()
        }
    }

    suspend fun <T> withGeneralPacing(block: suspend () -> T): T = generalSemaphore.withPermit {
        block()
    }

    suspend fun <T> withHostPacing(url: String, block: suspend () -> T): T {
        val lower = url.lowercase()
        return when {
            "anilist" in lower -> withAniListPacing(block)
            "mangadex" in lower -> withMangaDexPacing(block)
            "themoviedb" in lower || "tmdb" in lower -> withTmdbPacing(block)
            "steam" in lower -> withSteamPacing(block)
            "igdb" in lower -> withIgdbPacing(block)
            "openlibrary" in lower -> withOpenLibraryPacing(block)
            "hardcover" in lower -> withHardcoverPacing(block)
            "bgm.tv" in lower || "bangumi" in lower -> withBangumiPacing(block)
            "vndb" in lower -> withVndbPacing(block)
            "jikan" in lower -> withJikanPacing(block)
            "ani.zip" in lower || "anizip" in lower -> withAniZipPacing(block)
            else -> withGeneralPacing(block)
        }
    }

    /**
     * Executes the block or joins an existing in-flight execution for the same cacheKey.
     * Uses a SupervisorJob scope so caller cancellation does not abort shared in-flight work.
     */
    @Suppress("UNCHECKED_CAST")
    suspend fun <T> coalesce(cacheKey: String, block: suspend () -> T): T {
        val deferred = coalescingMutex.withLock {
            val existing = inFlightRequests[cacheKey]
            if (existing != null && existing.isActive) {
                existing
            } else {
                coalesceScope.async {
                    try {
                        block()
                    } finally {
                        inFlightRequests.remove(cacheKey)
                    }
                }.also { inFlightRequests[cacheKey] = it }
            }
        }
        return deferred.await() as T
    }
}
