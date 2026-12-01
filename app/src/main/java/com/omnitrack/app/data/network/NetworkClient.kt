package com.omnitrack.app.data.network

import android.content.Context
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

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

    val sharedClient: OkHttpClient
        get() = getClient()

    fun getClient(context: Context? = null): OkHttpClient {
        return instance ?: synchronized(this) {
            instance ?: run {
                val cacheDir = context?.cacheDir?.let { File(it, "network_cache") }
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

                builder.build().also { instance = it }
            }
        }
    }
}
