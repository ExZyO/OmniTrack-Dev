package com.omnitrack.app.data.network

import okhttp3.OkHttpClient
import okhttp3.Response
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Shared short-lived per-host cooldown circuit breaker for flaky or rate-limited external APIs
 * (e.g., Comick HTTP 522/timeout stalls and Google Books HTTP 429 bursts).
 */
object ApiHostCooldown {
    const val HOST_COMICK = "api.comick.io"
    const val HOST_GOOGLE_BOOKS = "www.googleapis.com/books"
    const val HOST_WIKIDATA = "query.wikidata.org"

    private const val DEFAULT_COOLDOWN_MS = 60_000L
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()

    fun isCoolingDown(hostKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val until = cooldownUntilMs[hostKey] ?: return false
        if (nowMs >= until) {
            cooldownUntilMs.remove(hostKey, until)
            return false
        }
        return true
    }

    fun recordCooldown(hostKey: String, durationMs: Long = DEFAULT_COOLDOWN_MS, nowMs: Long = System.currentTimeMillis()) {
        cooldownUntilMs[hostKey] = nowMs + durationMs.coerceAtLeast(1_000L)
    }

    fun recordIfTransientFailure(hostKey: String, response: Response) {
        when (response.code) {
            429 -> {
                val retryAfterSec = response.header("Retry-After")?.toLongOrNull()?.coerceIn(15L, 300L) ?: 60L
                recordCooldown(hostKey, retryAfterSec * 1_000L)
            }
            502, 503, 504, 522 -> recordCooldown(hostKey, DEFAULT_COOLDOWN_MS)
        }
    }

    fun recordIfTimeout(hostKey: String, error: Throwable) {
        if (error is SocketTimeoutException) {
            recordCooldown(hostKey, DEFAULT_COOLDOWN_MS)
        }
    }

    fun comickFastClient(baseClient: OkHttpClient): OkHttpClient =
        baseClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()

    fun fastClient(baseClient: OkHttpClient, connectSec: Long = 5, readSec: Long = 6): OkHttpClient =
        baseClient.newBuilder()
            .connectTimeout(connectSec, TimeUnit.SECONDS)
            .readTimeout(readSec, TimeUnit.SECONDS)
            .build()
}
