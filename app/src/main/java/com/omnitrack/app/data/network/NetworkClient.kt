package com.omnitrack.app.data.network

import android.content.Context
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Shared High-Capacity OkHttpClient inspired by Chimanew / EaZy Nuvio+.
 *
 * 1. ConnectionPool(30, 5, TimeUnit.MINUTES): Retains 30 open HTTP/2 sockets for 5 minutes,
 *    eliminating TLS/TCP handshake latency on repeated TMDb, AniList, and Cinemeta requests.
 * 2. Dispatcher(maxRequests = 64, maxRequestsPerHost = 20): Enables parallel multiplexed
 *    queries without queue bottlenecking.
 * 3. 64 MiB Disk Cache: Instant local cache retrieval for HTTP-cached endpoints.
 */
object NetworkClient {

    @Volatile
    private var instance: OkHttpClient? = null

    private val throttledPosterHosts = setOf(
        "btttr.cc",
        "ratingposterdb.com",
        "aioratings.com",
        "top-posters.com"
    )
    private const val MAX_CONCURRENT_PER_POSTER_HOST = 3
    private const val POSTER_HOST_FAIL_THRESHOLD = 4
    private const val POSTER_HOST_COOLDOWN_MS = 30_000L

    private class PosterHostState {
        val semaphore = Semaphore(MAX_CONCURRENT_PER_POSTER_HOST, true)
        val consecutiveFailures = AtomicInteger(0)
        val cooldownUntilMs = AtomicLong(0L)
        val loggedReasonOnce = AtomicBoolean(false)
    }

    private val posterHostStates = ConcurrentHashMap<String, PosterHostState>()

    private fun isThrottledPosterHost(host: String): Boolean =
        throttledPosterHosts.any { host == it || host.endsWith(".$it") }

    fun isPosterHostPaused(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = runCatching { android.net.Uri.parse(url).host?.lowercase() }.getOrNull() ?: return false
        if (!isThrottledPosterHost(host)) return false
        val state = posterHostStates[host] ?: return false
        return System.currentTimeMillis() < state.cooldownUntilMs.get()
    }

    val sharedClient: OkHttpClient
        get() = getClient()

    @Volatile private var appContext: Context? = null
    fun init(context: Context) { appContext = context.applicationContext; getClient(context) }
    fun getClient(context: Context? = null): OkHttpClient {
        val ctx = context ?: appContext
        return instance ?: synchronized(this) {
            instance ?: run {
                val cacheDir = ctx?.cacheDir?.let { File(it, "network_cache") }
                val cache = cacheDir?.let { Cache(it, 64L * 1024 * 1024) } // 64 MiB
                val builder = OkHttpClient.Builder()
                    .dispatcher(
                        Dispatcher().apply {
                            maxRequests = 64
                            maxRequestsPerHost = 20
                        }
                    )
                    .connectionPool(ConnectionPool(30, 5, TimeUnit.MINUTES))
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(20, TimeUnit.SECONDS)
                    .addInterceptor { chain ->
                        val original = chain.request()
                        val builder = original.newBuilder()
                        val host = original.url.host.lowercase()
                        val browserUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
                        when {
                            host.contains("pstatic.net") || host.contains("naver.net") || host.contains("webtoons.com") -> {
                                if (original.header("Referer") == null) {
                                    builder.header(
                                        "Referer",
                                        if (host.contains("comic.pstatic.net") || host.contains("naver.net")) {
                                            "https://comic.naver.com/"
                                        } else {
                                            "https://www.webtoons.com/"
                                        }
                                    )
                                }
                                if (original.header("User-Agent") == null) {
                                    builder.header("User-Agent", browserUa)
                                }
                            }
                            host.contains("kkmh.com") || host.contains("kuaikanmanhua.com") -> {
                                if (original.header("Referer") == null) {
                                    builder.header("Referer", "https://www.kuaikanmanhua.com/")
                                }
                                if (original.header("User-Agent") == null) {
                                    builder.header("User-Agent", browserUa)
                                }
                            }
                            host.contains("bookwalker.jp") -> {
                                if (original.header("Referer") == null) {
                                    builder.header("Referer", "https://bookwalker.jp/")
                                }
                                if (original.header("User-Agent") == null) {
                                    builder.header("User-Agent", browserUa)
                                }
                            }
                            host.contains("uploads.mangadex.org") -> {
                                if (original.header("Referer") == null) {
                                    builder.header("Referer", "https://mangadex.org/")
                                }
                            }
                            host.contains("comick.pictures") || host.contains("comick.io") -> {
                                if (original.header("Referer") == null) {
                                    builder.header("Referer", "https://comick.io/")
                                }
                            }
                            host.contains("lain.bgm.tv") -> {
                                if (original.header("Referer") == null) {
                                    builder.header("Referer", "https://bgm.tv/")
                                }
                            }
                        }
                        if (original.header("User-Agent") == null &&
                            !host.contains("pstatic.net") &&
                            !host.contains("naver.net") &&
                            !host.contains("webtoons.com") &&
                            !host.contains("kkmh.com") &&
                            !host.contains("kuaikanmanhua.com") &&
                            !host.contains("bookwalker.jp")
                        ) {
                            builder.header("User-Agent", "OmniTrack/1.0 (Android; Linux; S24 Ultra)")
                        }
                        chain.proceed(builder.build())
                    }

                if (cache != null) {
                    builder.cache(cache)
                }

                // Real per-host concurrency limiter + short circuit-breaker for custom poster hosts.
                // Prevents HTTP/2 from multiplexing 16+ simultaneous streams onto one connection and
                // failing in bursts; fails fast during cooldown so fallback TMDB posters load instantly.
                builder.addInterceptor { chain ->
                    val req = chain.request()
                    val host = req.url.host.lowercase()
                    if (!isThrottledPosterHost(host)) {
                        return@addInterceptor chain.proceed(req)
                    }
                    val state = posterHostStates.getOrPut(host) { PosterHostState() }
                    val now = System.currentTimeMillis()
                    if (now < state.cooldownUntilMs.get()) {
                        throw IOException("Poster host $host temporarily paused")
                    }
                    state.semaphore.acquire()
                    try {
                        if (System.currentTimeMillis() < state.cooldownUntilMs.get()) {
                            throw IOException("Poster host $host temporarily paused")
                        }
                        val resp = chain.proceed(req)
                        if (resp.isSuccessful) {
                            state.consecutiveFailures.set(0)
                            state.cooldownUntilMs.set(0L)
                            state.loggedReasonOnce.set(false)
                        }
                        resp
                    } catch (e: IOException) {
                        val fails = state.consecutiveFailures.incrementAndGet()
                        if (fails >= POSTER_HOST_FAIL_THRESHOLD) {
                            state.cooldownUntilMs.set(System.currentTimeMillis() + POSTER_HOST_COOLDOWN_MS)
                            if (state.loggedReasonOnce.compareAndSet(false, true)) {
                                com.omnitrack.app.util.AppLogger.w(
                                    "HTTP",
                                    "Poster host $host failed ${fails}x (${e.javaClass.simpleName}: ${e.message}) — pausing 30s and falling back"
                                )
                            }
                        }
                        throw e
                    } finally {
                        state.semaphore.release()
                    }
                }

                if (com.omnitrack.app.BuildConfig.DEBUG) {
                    val noisyImageHosts = setOf(
                        "image.tmdb.org",
                        "s4.anilist.co",
                        "cdn.myanimelist.net",
                        "uploads.mangadex.org",
                        "shared.fastly.steamstatic.com",
                        "images.igdb.com",
                        "t.vndb.org",
                        "media.kitsu.app",
                        "assets.hardcover.app",
                        "covers.openlibrary.org",
                        "lain.bgm.tv",
                        "comicvine.gamespot.com",
                        "pstatic.net"
                    )
                    val sensitiveParamRegex = Regex(
                        "(key|token|secret|pass|auth|session|sig|code|cookie|jwt|client_id)",
                        RegexOption.IGNORE_CASE
                    )
                    builder.addInterceptor { chain ->
                        val req = chain.request()
                        val host = req.url.host.lowercase()
                        val isNoisyImage = noisyImageHosts.any { host == it || host.endsWith(".$it") }
                        if (isNoisyImage) {
                            return@addInterceptor chain.proceed(req)
                        }
                        val safeUrl = runCatching {
                            val ub = req.url.newBuilder()
                            for (name in req.url.queryParameterNames) {
                                if (sensitiveParamRegex.containsMatchIn(name)) {
                                    ub.setQueryParameter(name, "REDACTED")
                                }
                            }
                            com.omnitrack.app.crash.CrashRedactor.redactWebhookUrls(ub.build().toString())
                        }.getOrElse {
                            com.omnitrack.app.crash.CrashRedactor.redactWebhookUrls("${req.url.scheme}://${req.url.host}${req.url.encodedPath}")
                        }

                        val startNs = System.nanoTime()
                        com.omnitrack.app.util.DebugHealthTelemetry.recordHttpRequest(req.method, safeUrl)
                        com.omnitrack.app.util.AppLogger.d("HTTP", "--> ${req.method} $safeUrl")
                        try {
                            val resp = chain.proceed(req)
                            val ms = (System.nanoTime() - startNs) / 1_000_000L
                            com.omnitrack.app.util.DebugHealthTelemetry.recordHttpOutcome(resp.code, ms)
                            val template = com.omnitrack.app.util.DebugHealthTelemetry.toEndpointTemplate(safeUrl)
                            com.omnitrack.app.util.AppLogger.d("HTTP", "<-- ${resp.code} (${ms}ms) ${req.method} $template")
                            if (resp.code == 429 || resp.code >= 500) {
                                com.omnitrack.app.util.DebugHealthTelemetry.recordSilentError(
                                    "HTTP-${resp.code}",
                                    "${req.method} $template (${ms}ms)"
                                )
                            }
                            resp
                        } catch (e: Exception) {
                            val ms = (System.nanoTime() - startNs) / 1_000_000L
                            com.omnitrack.app.util.DebugHealthTelemetry.recordHttpOutcome(null, ms)
                            val template = com.omnitrack.app.util.DebugHealthTelemetry.toEndpointTemplate(safeUrl)
                            com.omnitrack.app.util.AppLogger.d("HTTP", "<-- ERR ${e.javaClass.simpleName} (${ms}ms) ${req.method} $template")
                            com.omnitrack.app.util.DebugHealthTelemetry.recordSilentError(
                                "HTTP-ERR",
                                "${e.javaClass.simpleName} ${req.method} $template (${ms}ms)"
                            )
                            throw e
                        }
                    }
                }

                builder.build().also { instance = it }
            }
        }
    }
}
