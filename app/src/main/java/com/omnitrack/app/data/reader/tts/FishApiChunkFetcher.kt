package com.omnitrack.app.data.reader.tts

import android.content.Context
import android.os.Build
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.util.AppLogger
import java.util.PriorityQueue
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay

enum class FishFetchPriority(val rank: Int) {
    LIVE_PLAYHEAD(0),
    LIVE_LOOKAHEAD(1),
    PREGEN(2)
}

/**
 * Pure JVM-testable priority concurrency gate with Fish Audio header-driven cap and 429 backoff.
 *
 * - Starts at 3 concurrent requests; once `ratelimit-limit-concurrency` is seen, sets
 *   `maxCap = min(4, limit - 1)` (floor 1, leaving 1 slot free).
 * - Waiters are strictly ordered by [FishFetchPriority] (playhead jumps lookahead/pre-gen),
 *   with FIFO order within the same priority.
 * - On HTTP 429: drops active concurrency by 1, sets a shared jittered cooldown
 *   (5s -> 15s -> 30s -> 60s), and steps concurrency back up after 6 consecutive clean completions.
 */
internal class FishAdaptiveConcurrencyGate(
    initialLimit: Int = INITIAL_CONCURRENCY,
    private val hardCap: Int = HARD_CAP_CONCURRENCY,
    private val stepUpCleanTarget: Int = STEP_UP_CLEAN_COMPLETIONS,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val delayFn: suspend (Long) -> Unit = { ms -> delay(ms) },
    private val jitterFraction: () -> Double = { ThreadLocalRandom.current().nextDouble(0.0, 0.25) }
) {
    private class Waiter(
        var priority: FishFetchPriority,
        val key: String?,
        val seq: Long,
        val granted: CompletableDeferred<Unit> = CompletableDeferred()
    )

    private class PriorityDemand(
        var refs: Int,
        var bestPriority: FishFetchPriority
    )

    private val lock = Any()
    private val seqGen = AtomicLong(0L)
    private val waiters = PriorityQueue<Waiter>(
        compareBy<Waiter> { it.priority.rank }.thenBy { it.seq }
    )
    private val priorityDemands = HashMap<String, PriorityDemand>()

    private var maxCap: Int = initialLimit.coerceIn(1, hardCap)
    private var currentLimit: Int = maxCap
    private var inFlight: Int = 0
    private var backoffStep: Int = 0
    private var consecutiveClean: Int = 0
    private var cooldownUntilMs: Long = 0L

    fun currentConcurrencyLimit(): Int = synchronized(lock) { currentLimit }

    fun maxConcurrencyCap(): Int = synchronized(lock) { maxCap }

    fun remainingCooldownMs(): Long = synchronized(lock) {
        (cooldownUntilMs - clockMs()).coerceAtLeast(0L)
    }

    /**
     * Registers a caller's desired priority for [key] and elevates any already-queued waiter.
     * Paired with [exitKeyPriority] in `finally` so even if a higher-priority caller arrives
     * after single-flight ownership begins but BEFORE the owner calls [acquire], the owner
     * still enters the gate at the elevated priority.
     */
    fun enterKeyPriority(key: String, priority: FishFetchPriority) {
        synchronized(lock) {
            val demand = priorityDemands[key]
            if (demand == null) {
                priorityDemands[key] = PriorityDemand(refs = 1, bestPriority = priority)
            } else {
                demand.refs++
                if (priority.rank < demand.bestPriority.rank) {
                    demand.bestPriority = priority
                }
            }
            val effective = priorityDemands[key]!!.bestPriority
            val queued = waiters.firstOrNull { it.key == key }
            if (queued != null && effective.rank < queued.priority.rank) {
                waiters.remove(queued)
                queued.priority = effective
                waiters.add(queued)
            }
        }
    }

    fun exitKeyPriority(key: String) {
        synchronized(lock) {
            val demand = priorityDemands[key] ?: return
            demand.refs--
            if (demand.refs <= 0) {
                priorityDemands.remove(key)
            }
        }
    }

    suspend fun <T> withPermit(
        priority: FishFetchPriority,
        waiterKey: String? = null,
        block: suspend () -> T
    ): T {
        acquire(priority, waiterKey)
        try {
            return block()
        } finally {
            release()
        }
    }

    private suspend fun acquire(priority: FishFetchPriority, waiterKey: String?) {
        while (true) {
            val waitBeforeQueue = remainingCooldownMs()
            if (waitBeforeQueue > 0L) {
                delayFn(waitBeforeQueue)
                continue
            }
            var waiter: Waiter? = null
            synchronized(lock) {
                val nowCooldown = cooldownUntilMs - clockMs()
                if (nowCooldown > 0L) {
                    // Cooldown started while we were acquiring the lock; loop and sleep.
                    return@synchronized
                }
                if (inFlight < currentLimit && waiters.isEmpty()) {
                    inFlight++
                    return
                }
                val demanded = waiterKey?.let { priorityDemands[it]?.bestPriority }
                val effectivePriority = if (demanded != null && demanded.rank < priority.rank) demanded else priority
                val w = Waiter(effectivePriority, waiterKey, seqGen.incrementAndGet())
                waiters.add(w)
                waiter = w
            }
            val queued = waiter ?: continue
            try {
                queued.granted.await()
            } catch (ce: CancellationException) {
                var needsRelease = false
                synchronized(lock) {
                    val removed = waiters.remove(queued)
                    // If already polled by release()/drainWaitersLocked(), inFlight was incremented for us.
                    if (!removed) {
                        needsRelease = true
                    }
                }
                if (needsRelease) release()
                throw ce
            }
            // If a 429 cooldown began while we waited in queue, release slot so we do not hold it
            // across sleep, wait out the shared cooldown, then re-enter by priority.
            val postWakeCooldown = remainingCooldownMs()
            if (postWakeCooldown > 0L) {
                release()
                delayFn(postWakeCooldown)
                continue
            }
            return
        }
    }

    private fun release() {
        var toWake: Waiter? = null
        synchronized(lock) {
            inFlight = (inFlight - 1).coerceAtLeast(0)
            if (inFlight < currentLimit) {
                val next = waiters.poll()
                if (next != null) {
                    inFlight++
                    toWake = next
                }
            }
        }
        toWake?.granted?.complete(Unit)
    }

    fun recordSuccess(rateLimitLimit: Int?, rateLimitCurrent: Int?) {
        val toWake = ArrayList<Waiter>()
        synchronized(lock) {
            if (rateLimitLimit != null && rateLimitLimit > 0) {
                val headerCap = (rateLimitLimit - 1).coerceIn(1, hardCap)
                maxCap = headerCap
                if (backoffStep == 0) {
                    currentLimit = maxCap
                } else {
                    currentLimit = currentLimit.coerceAtMost(maxCap)
                }
            }
            if (backoffStep > 0 || currentLimit < maxCap) {
                consecutiveClean++
                if (consecutiveClean >= stepUpCleanTarget) {
                    consecutiveClean = 0
                    if (currentLimit < maxCap) {
                        currentLimit = (currentLimit + 1).coerceAtMost(maxCap)
                    }
                    if (currentLimit >= maxCap) {
                        backoffStep = 0
                    }
                }
            }
            drainWaitersLocked(toWake)
        }
        toWake.forEach { it.granted.complete(Unit) }
    }

    /**
     * Records an HTTP 429 rate-limit response (e.g. `concurrency_exceeded`).
     * Drops active concurrency by 1 (floor 1) and applies shared jittered cooldown.
     * Returns the cooldown duration in ms.
     */
    fun recordRateLimit429(errorCode: String?, retryAfterMs: Long?): Long = synchronized(lock) {
        consecutiveClean = 0
        backoffStep = (backoffStep + 1).coerceAtMost(BACKOFF_STEPS_MS.size)
        currentLimit = (currentLimit - 1).coerceAtLeast(1)
        val baseMs = BACKOFF_STEPS_MS[(backoffStep - 1).coerceIn(0, BACKOFF_STEPS_MS.lastIndex)]
        val jitter = (baseMs * jitterFraction().coerceIn(0.0, 0.25)).toLong()
        val computed = baseMs + jitter
        val effective = if (retryAfterMs != null && retryAfterMs > 0L) {
            maxOf(computed, retryAfterMs.coerceAtMost(MAX_COOLDOWN_MS))
        } else {
            computed
        }
        cooldownUntilMs = maxOf(cooldownUntilMs, clockMs() + effective)
        AppLogger.w(
            "FishApiTTS",
            "429 throttle code=$errorCode limit->$currentLimit/$maxCap cooldown=${effective}ms"
        )
        effective
    }

    private fun drainWaitersLocked(out: MutableList<Waiter>) {
        while (inFlight < currentLimit) {
            val next = waiters.poll() ?: break
            inFlight++
            out.add(next)
        }
    }

    companion object {
        const val INITIAL_CONCURRENCY = 3
        const val HARD_CAP_CONCURRENCY = 4
        const val STEP_UP_CLEAN_COMPLETIONS = 6
        private const val MAX_COOLDOWN_MS = 60_000L
        private val BACKOFF_STEPS_MS = longArrayOf(5_000L, 15_000L, 30_000L, 60_000L)
    }
}

/**
 * Waiter-safe, reference-counted single-flight registry.
 *
 * - Runs each shared [Deferred] on the fetcher's own [SupervisorJob] scope so cancelling one caller
 *   cancels only its `await()`, never killing the shared fetch while another caller is awaiting it.
 * - When the LAST active waiter cancels before completion, cancels the shared [Deferred] cleanly so
 *   stopping a solo playback session still aborts the in-flight OkHttp request immediately.
 */
internal class SharedSingleFlightMap<K : Any, V>(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private class Entry<V>(
        val deferred: Deferred<V>,
        var waiters: Int = 0
    )

    private val lock = Any()
    private val map = HashMap<K, Entry<V>>()

    suspend fun awaitOrStart(key: K, block: suspend () -> V): V {
        var createdEntry: Entry<V>? = null
        val entry = synchronized(lock) {
            val existing = map[key]
            if (existing != null && !existing.deferred.isCancelled) {
                existing.waiters++
                existing
            } else {
                val fresh = scope.async(dispatcher, start = CoroutineStart.LAZY) {
                    block()
                }
                val newEntry = Entry(deferred = fresh, waiters = 1)
                map[key] = newEntry
                createdEntry = newEntry
                newEntry
            }
        }
        createdEntry?.let { freshEntry ->
            freshEntry.deferred.invokeOnCompletion {
                synchronized(lock) {
                    if (map[key] === freshEntry) {
                        map.remove(key)
                    }
                }
            }
            freshEntry.deferred.start()
        }
        return try {
            entry.deferred.await()
        } finally {
            var toCancel: Deferred<V>? = null
            synchronized(lock) {
                entry.waiters = (entry.waiters - 1).coerceAtLeast(0)
                if (entry.waiters == 0 && !entry.deferred.isCompleted) {
                    if (map[key] === entry) {
                        map.remove(key)
                    }
                    toCancel = entry.deferred
                }
            }
            toCancel?.cancel()
        }
    }

    fun containsKey(key: K): Boolean = synchronized(lock) { map.containsKey(key) }

    fun activeCount(): Int = synchronized(lock) { map.size }

    /** Cancels only entries with zero active waiters so active callers are never interrupted. */
    fun cancelKeysIfUnreferenced(keys: Set<K>) {
        if (keys.isEmpty()) return
        val toCancel = ArrayList<Deferred<V>>()
        synchronized(lock) {
            for (key in keys) {
                val entry = map[key] ?: continue
                if (entry.waiters <= 0) {
                    map.remove(key)
                    toCancel.add(entry.deferred)
                }
            }
        }
        toCancel.forEach { it.cancel() }
    }
}

/**
 * Process-wide Fish Audio chunk fetcher shared between live playback (`FishApiSessionDriver`)
 * and future background pre-generation (PR2).
 *
 * Guarantees single-flight deduplication per `cacheKey`, priority-ordered adaptive concurrency,
 * zero blind retry of potentially billed requests, container + PCM duration validation, and
 * atomic disk caching + metadata indexing.
 */
internal class FishApiChunkFetcher internal constructor(
    private val cacheManager: TtsCacheManager,
    internal val gate: FishAdaptiveConcurrencyGate = FishAdaptiveConcurrencyGate(),
    private val synthesizeFn: suspend (apiKey: String, text: String, params: FishRequestParams) -> FishSynthesisResponse =
        { apiKey, text, params -> FishApiClient.synthesizeChunk(apiKey, text, params) },
    private val decodeDurationMsFn: (ByteArray, String) -> Long? = { audioBytes, format ->
        val decoded = PcmAudioPipeline.decodeAudioToPcm(audioBytes, format)
        if (decoded == null) null
        else FishApiProtocol.computePcmDurationMs(decoded.samples.size, decoded.sampleRate, decoded.channelCount)
    },
    private val beforeGateAcquireHook: suspend (cacheKey: String) -> Unit = {}
) {
    private val fetcherScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val singleFlight = SharedSingleFlightMap<String, FishCachedChunk>(fetcherScope, Dispatchers.IO)

    private val diskCache: TtsFishApiDiskCache get() = cacheManager.fishApiCache

    init {
        cacheManager.registerDeletionListener { provider, deletedKeys ->
            if (provider == TtsCacheProvider.FISH_API) {
                singleFlight.cancelKeysIfUnreferenced(deletedKeys)
            }
        }
    }

    fun isInFlight(cacheKey: String): Boolean = singleFlight.containsKey(cacheKey)

    fun inFlightCount(): Int = singleFlight.activeCount()

    fun currentConcurrencyLimit(): Int = gate.currentConcurrencyLimit()

    fun peekDiskMeta(cacheKey: String, format: String): FishCachedChunkMeta? =
        diskCache.peekMeta(cacheKey, format)

    fun readDiskChunk(
        cacheKey: String,
        params: FishRequestParams,
        playbackContext: TtsPlaybackContext?,
        voiceDisplay: String,
        partIndex: Int,
        totalParts: Int
    ): FishCachedChunk? {
        val hit = diskCache.get(cacheKey, params.format) ?: return null
        cacheManager.index.recordRead(
            provider = TtsCacheProvider.FISH_API,
            cacheKey = cacheKey,
            playbackContext = playbackContext,
            voice = voiceDisplay,
            model = params.model.id,
            settingsFingerprint = fishSettingsFingerprint(params),
            settingsSummary = fishSettingsSummary(params),
            bytes = hit.audioBytes.size.toLong(),
            durationMs = hit.durationMs,
            partIndex = partIndex,
            totalParts = totalParts
        )
        return hit
    }

    suspend fun fetchOrLoadChunk(
        cacheKey: String,
        text: String,
        apiKey: String,
        params: FishRequestParams,
        playbackContext: TtsPlaybackContext?,
        voiceDisplay: String,
        partIndex: Int,
        totalParts: Int,
        priority: FishFetchPriority,
        pinOnWrite: Boolean = false
    ): FishCachedChunk {
        readDiskChunk(cacheKey, params, playbackContext, voiceDisplay, partIndex, totalParts)?.let { hit ->
            if (pinOnWrite && !cacheManager.index.isPinned(TtsCacheProvider.FISH_API, cacheKey)) {
                cacheManager.setPinned(listOf(TtsCacheMetadataIndex.entryId(TtsCacheProvider.FISH_API.key, cacheKey)), true)
            }
            return hit
        }

        gate.enterKeyPriority(cacheKey, priority)
        val result = try {
            singleFlight.awaitOrStart(cacheKey) {
                // Re-check disk inside single-flight in case another caller just finished caching this key.
                readDiskChunk(cacheKey, params, playbackContext, voiceDisplay, partIndex, totalParts)?.let { hit ->
                    if (pinOnWrite && !cacheManager.index.isPinned(TtsCacheProvider.FISH_API, cacheKey)) {
                        cacheManager.setPinned(listOf(TtsCacheMetadataIndex.entryId(TtsCacheProvider.FISH_API.key, cacheKey)), true)
                    }
                    return@awaitOrStart hit
                }

                val synthesis = synthesizeWith429Backoff(cacheKey, apiKey, text, params, priority)
                val audioBytes = synthesis.audioBytes
                val durationMs = decodeDurationMsFn(audioBytes, params.format)
                    ?: throw FishApiException(
                        if (params.format == "opus") {
                            "Could not decode Opus audio on this device. Switch format to MP3 in Fish API settings or switch engine."
                        } else {
                            "Could not decode Fish Audio response."
                        }
                    )
                if (durationMs <= 0L) {
                    throw FishApiException("Fish Audio returned empty audio duration.")
                }

                val entry = FishCachedChunk(
                    format = params.format,
                    durationMs = durationMs,
                    audioBytes = audioBytes
                )
                val writtenBytes = diskCache.put(cacheKey, entry, pinned = pinOnWrite)
                val effectiveTier = if (diskCache.isStoredInPinnedDir(cacheKey)) {
                    TtsCacheMetadataIndex.STORAGE_TIER_PINNED
                } else {
                    TtsCacheMetadataIndex.STORAGE_TIER_EPHEMERAL
                }
                cacheManager.index.recordWrite(
                    provider = TtsCacheProvider.FISH_API,
                    cacheKey = cacheKey,
                    playbackContext = playbackContext,
                    voice = voiceDisplay,
                    model = params.model.id,
                    settingsFingerprint = fishSettingsFingerprint(params),
                    settingsSummary = fishSettingsSummary(params),
                    bytes = writtenBytes.takeIf { it > 0L } ?: audioBytes.size.toLong(),
                    durationMs = durationMs,
                    partIndex = partIndex,
                    totalParts = totalParts,
                    pinned = if (pinOnWrite) true else null,
                    storageTier = effectiveTier
                )
                entry
            }
        } finally {
            gate.exitKeyPriority(cacheKey)
        }
        if (pinOnWrite && !cacheManager.index.isPinned(TtsCacheProvider.FISH_API, cacheKey)) {
            cacheManager.setPinned(listOf(TtsCacheMetadataIndex.entryId(TtsCacheProvider.FISH_API.key, cacheKey)), true)
        }
        return result
    }

    /**
     * Safe retry policy:
     * - HTTP 429 is rejected before synthesis (unbilled), so we release the permit, record shared
     *   backoff/concurrency drop, and re-queue up to [MAX_429_RETRIES] times.
     * - 5xx / timeout / socket drop / 401 / 402 / 403 / 404 NEVER auto-retry because paid POSTs
     *   may have already been billed server-side.
     */
    private suspend fun synthesizeWith429Backoff(
        cacheKey: String,
        apiKey: String,
        text: String,
        params: FishRequestParams,
        priority: FishFetchPriority
    ): FishSynthesisResponse {
        var attempt = 0
        while (true) {
            try {
                beforeGateAcquireHook(cacheKey)
                val resp = gate.withPermit(priority, waiterKey = cacheKey) {
                    try {
                        synthesizeFn(apiKey, text, params)
                    } catch (err: FishApiException) {
                        if (err.httpCode == 429) {
                            gate.recordRateLimit429(err.errorCode, err.retryAfterMs)
                        }
                        throw err
                    }
                }
                gate.recordSuccess(resp.rateLimitLimit, resp.rateLimitCurrent)
                return resp
            } catch (err: FishApiException) {
                if (err.httpCode == 429 && attempt < MAX_429_RETRIES) {
                    attempt++
                    continue
                }
                throw err
            }
        }
    }

    companion object {
        const val MAX_429_RETRIES = 2

        @Volatile
        private var instance: FishApiChunkFetcher? = null

        fun getInstance(context: Context): FishApiChunkFetcher {
            return instance ?: synchronized(this) {
                instance ?: FishApiChunkFetcher(
                    cacheManager = TtsCacheManager.getInstance(context.applicationContext)
                ).also { instance = it }
            }
        }

        fun buildParamsOrNull(
            settings: ReaderThemeSettings,
            sdkInt: Int = Build.VERSION.SDK_INT
        ): FishRequestParams? {
            val model = FishApiModelOption.fromIdOrNull(settings.ttsFishApiModel) ?: return null
            val effectiveFormat = FishApiProtocol.resolveEffectiveFormat(
                settings.ttsFishApiFormat,
                sdkInt
            )
            return FishRequestParams(
                model = model,
                referenceId = settings.ttsFishApiVoiceId.trim(),
                format = effectiveFormat,
                opusBitrate = FishApiProtocol.normalizeOpusBitrate(settings.ttsFishApiOpusBitrate),
                mp3Bitrate = FishApiProtocol.normalizeMp3Bitrate(settings.ttsFishApiMp3Bitrate),
                temperature = settings.ttsFishApiTemperature.coerceIn(0f, 1f),
                topP = settings.ttsFishApiTopP.coerceIn(0f, 1f),
                chunkLength = settings.ttsFishApiChunkLength.coerceIn(100, 300),
                normalize = settings.ttsFishApiNormalize,
                language = FishApiProtocol.normalizeLanguage(settings.ttsFishApiLanguage),
                latency = FishApiProtocol.normalizeLatency(settings.ttsFishApiLatency),
                maxNewTokens = settings.ttsFishApiMaxNewTokens.coerceIn(128, 2048),
                repetitionPenalty = settings.ttsFishApiRepetitionPenalty.coerceIn(0.5f, 2.0f),
                minChunkLength = settings.ttsFishApiMinChunkLength.coerceIn(0, 100),
                conditionOnPreviousChunks = settings.ttsFishApiConditionOnPreviousChunks,
                earlyStopThreshold = settings.ttsFishApiEarlyStopThreshold.coerceIn(0f, 1f)
            )
        }

        fun fishSettingsFingerprint(params: FishRequestParams): String =
            listOf(
                params.format, params.effectiveBitrate.toString(), params.effectiveLatency,
                params.effectiveTemperatureKey, params.effectiveTopPKey, params.effectiveChunkLengthKey,
                params.normalize.toString(), params.language, params.maxNewTokens.toString(),
                params.repetitionPenalty.toString(), params.minChunkLength.toString(),
                params.conditionOnPreviousChunks.toString(), params.earlyStopThreshold.toString()
            ).joinToString("|")

        fun fishSettingsSummary(params: FishRequestParams): String {
            val br = if (params.format == "mp3") "${params.effectiveBitrate}k"
            else if (params.effectiveBitrate > 0) "${params.effectiveBitrate / 1000}k" else "auto"
            return "${params.format.uppercase()} $br"
        }
    }
}
