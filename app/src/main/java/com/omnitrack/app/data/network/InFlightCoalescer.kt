package com.omnitrack.app.data.network

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Coalesces concurrent suspend calls sharing the same [key] into a single upstream execution.
 *
 * When multiple cards or screens request the same TMDb/OMDb endpoint simultaneously, the first
 * caller executes [block] and subsequent concurrent callers await its result instead of issuing
 * duplicate HTTP requests. Completed and failed keys are removed immediately in `finally` so
 * future refreshes always stay fresh.
 */
class InFlightCoalescer<T> {
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<T>>()

    suspend fun getOrPut(key: String, block: suspend () -> T): T {
        while (true) {
            currentCoroutineContext().ensureActive()
            val existing = inFlight[key]
            if (existing != null) {
                return existing.await()
            }
            val created = CompletableDeferred<T>()
            val raced = inFlight.putIfAbsent(key, created)
            if (raced != null) {
                return raced.await()
            }
            return try {
                val value = block()
                created.complete(value)
                value
            } catch (t: Throwable) {
                created.completeExceptionally(t)
                throw t
            } finally {
                inFlight.remove(key, created)
            }
        }
    }

    internal fun activeCount(): Int = inFlight.size
}
