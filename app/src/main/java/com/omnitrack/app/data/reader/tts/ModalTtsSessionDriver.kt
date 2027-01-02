package com.omnitrack.app.data.reader.tts

import android.content.Context
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.util.AppLogger
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Identity-safe single-flight registry for in-flight batch window fetches.
 * Starts each deferred lazily after insertion into the map and removes ONLY its own
 * exact deferred reference on completion, exception, or cancellation.
 */
internal class SingleFlightMap<K : Any, V> {
    private val map = ConcurrentHashMap<K, Deferred<V>>()

    fun getOrStart(
        key: K,
        scope: CoroutineScope,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        block: suspend () -> V
    ): Deferred<V> {
        var created: Deferred<V>? = null
        val deferred = map.computeIfAbsent(key) {
            val fresh = scope.async(dispatcher, start = CoroutineStart.LAZY) {
                block()
            }
            created = fresh
            fresh
        }
        created?.let { fresh ->
            fresh.invokeOnCompletion {
                map.remove(key, fresh)
            }
            fresh.start()
        }
        return deferred
    }

    fun containsKey(key: K): Boolean = map.containsKey(key)

    fun cancelKeys(keys: Collection<K>) {
        keys.forEach { k -> map.remove(k)?.cancel() }
    }

    fun cancelAndClear() {
        val snapshot = map.entries.toList()
        map.clear()
        snapshot.forEach { (_, deferred) -> deferred.cancel() }
    }

    fun size(): Int = map.size
}

/**
 * Tracks the lowest requested sprint start window and covered windows for the active chapter.
 * Prevents seek-back coverage gaps without cancelling a useful in-flight later window.
 */
internal class ModalSprintCoordinator {
    private val lock = Any()
    private var floorWindow: Int = Int.MAX_VALUE
    private val coveredWindows = HashSet<Int>()

    fun reset() = synchronized(lock) {
        floorWindow = Int.MAX_VALUE
        coveredWindows.clear()
    }

    fun requestCoverageFrom(startWindow: Int) = synchronized(lock) {
        if (startWindow >= 0 && startWindow < floorWindow) {
            floorWindow = startWindow
        }
    }

    fun markCovered(windowIndex: Int) = synchronized(lock) {
        if (windowIndex >= 0) {
            coveredWindows.add(windowIndex)
        }
    }

    fun nextUncoveredWindow(totalWindows: Int): Int? = synchronized(lock) {
        if (floorWindow >= totalWindows) return@synchronized null
        for (idx in floorWindow until totalWindows) {
            if (idx !in coveredWindows) return@synchronized idx
        }
        null
    }
}

/**
 * Orchestrates Modal Fish S2 Pro batch synthesis, atomic disk caching, back-to-back current-chapter
 * warm-GPU sprinting (inside Modal's 15s scaledown window), bounded 2-window RAM retention,
 * OGG Opus -> PCM decoding, and continuous AudioTrack queueing.
 */
internal class ModalTtsSessionDriver(
    appContext: Context,
    private val scope: CoroutineScope,
    private val pcmPlayer: PcmAudioPlayer,
    private val timelineEntries: java.util.concurrent.CopyOnWriteArrayList<QueuedTtsTimelineEntry>,
    private val isPaused: () -> Boolean,
    private val onStateUpdate: ((ReaderTtsUiState) -> ReaderTtsUiState) -> Unit,
    private val onSegmentActive: (Int) -> Unit,
    private val onChapterDone: () -> Unit,
    private val onReleaseWakeLock: () -> Unit
) {
    private val configStore = ModalTtsConfigStore(appContext)
    private val cacheManager by lazy { TtsCacheManager.getInstance(appContext) }
    private val diskCache: TtsModalDiskCache get() = cacheManager.modalCache
    private val activeOwnerId = "modal_${System.identityHashCode(this)}"

    // Bounded to 2 windows in RAM (active + next); all later windows live in the 100 MB LRU disk cache.
    private val memoryBuffer = ModalWindowMemoryBuffer(maxWindows = MAX_MEMORY_WINDOWS)
    // Identity-safe single-flight registry keyed by full window cache key (never bare windowIndex).
    private val inFlightWindows = SingleFlightMap<String, List<ModalValidatedChunk>>()
    // Lightweight per-window metadata for telemetry and sprint disk-budget tracking.
    private val windowDurationsByKey = ConcurrentHashMap<String, LongArray>()
    private val windowBytesByKey = ConcurrentHashMap<String, Long>()
    // Serializes GPU batch HTTP calls so server concurrency=32 is never multiplied across windows.
    private val networkBatchMutex = Mutex()
    private val sprintCoordinator = ModalSprintCoordinator()
    private val sprintLifecycleLock = Any()
    private val sprintGeneration = AtomicInteger(0)
    private val setupGeneration = AtomicInteger(0)

    @Volatile
    private var activeSessionFingerprint: String = ""
    @Volatile
    private var activePlaybackWindowIndex: Int = 0
    @Volatile
    private var currentPlanCursor: Int = 0
    @Volatile
    private var currentPlaybackContext: TtsPlaybackContext? = null

    private val cacheDeletionListener = TtsCacheDeletionListener { provider, deletedKeys ->
        if (provider != TtsCacheProvider.MODAL) return@TtsCacheDeletionListener
        // Purge regardless of current chapter: RAM may hold a previous chapter's windows.
        // Active-session keys are blocked from deletion, so cancelling matching
        // in-flight work cannot kill the playing chapter; it stops a completing
        // fetch from re-caching a just-deleted key.
        memoryBuffer.clear()
        inFlightWindows.cancelKeys(deletedKeys)
        deletedKeys.forEach { k ->
            windowDurationsByKey.remove(k)
            windowBytesByKey.remove(k)
        }
    }

    init {
        cacheManager.registerDeletionListener(cacheDeletionListener)
    }

    private var plannedChunks: List<ModalPlannedChunk> = emptyList()
    private var windows: List<ModalBatchWindow> = emptyList()
    private var windowCacheKeys: List<String> = emptyList()
    private var playbackJob: Job? = null
    private var timelineJob: Job? = null
    private var elapsedTickerJob: Job? = null
    private var chapterSprintJob: Job? = null

    fun release() {
        cancelAll(clearMemory = true)
        cacheManager.unregisterDeletionListener(cacheDeletionListener)
    }

    fun isPlaybackActive(): Boolean = playbackJob?.isActive == true

    fun currentActiveWindowCacheKey(): String? = windowCacheKeys.getOrNull(activePlaybackWindowIndex)

    fun activeChapterWindowCacheKeys(): List<String> = windowCacheKeys.toList()

    /**
     * True only when the exact start window is already in memory/disk, so starting will not
     * wake the GPU for that window. Call on IO: config, planning, hashing and disk peek.
     * Invalid config returns false, so UI confirms first and existing start path surfaces error.
     * Empty chapter returns true because no GPU generation is needed.
     */
    fun isStartWindowCached(
        blocks: List<EpubBlock>,
        startBlockIndex: Int,
        settings: ReaderThemeSettings,
        replaceRules: List<CompiledReplaceRule>,
        ttsFilters: List<CompiledReplaceRule>
    ): Boolean {
        val serverConfig = configStore.load()
        if (validateRuntimeConfig(serverConfig, settings) != null) return false
        val segments = ReaderTtsSegmenter.buildSegments(
            blocks,
            TtsDivideMode.fromKey(settings.ttsDivideBy),
            replaceRules,
            ttsFilters
        )
        if (segments.isEmpty()) return true
        val planned = ModalTtsBatchPlanner.planSegments(segments)
        val builtWindows = ModalTtsBatchPlanner.buildWindows(planned)
        if (planned.isEmpty() || builtWindows.isEmpty()) return true
        val startSegmentIndex = ReaderTtsSegmenter.findSegmentForBlock(segments, startBlockIndex)
        val startPlanIdx = ModalTtsBatchPlanner.findFirstPlanIndexForSegment(planned, startSegmentIndex)
        val startWindow = builtWindows.firstOrNull { w ->
            startPlanIdx >= w.startPlanIndex && startPlanIdx < w.startPlanIndex + w.chunks.size
        } ?: builtWindows.first()
        val cacheKey = TtsModalDiskCache.buildWindowCacheKey(
            ttsUrl = serverConfig.ttsUrl,
            voice = settings.ttsModalVoiceName,
            bitrateKbps = settings.ttsModalBitrateKbps,
            temperature = settings.ttsModalTemperature,
            topP = settings.ttsModalTopP,
            maxNewTokens = settings.ttsModalMaxNewTokens,
            chunkTexts = startWindow.chunks.map { it.text }
        )
        return memoryBuffer.get(cacheKey) != null ||
            diskCache.peekMeta(cacheKey, startWindow.chunks.size) != null
    }

    fun cancelAll(clearMemory: Boolean) {
        setupGeneration.incrementAndGet()
        TtsActivePlaybackRegistry.clearOwner(activeOwnerId)
        elapsedTickerJob?.cancel()
        elapsedTickerJob = null
        playbackJob?.cancel()
        playbackJob = null
        timelineJob?.cancel()
        timelineJob = null
        if (clearMemory) {
            cancelSprintAndInFlight()
            memoryBuffer.clear()
            windowDurationsByKey.clear()
            windowBytesByKey.clear()
            activeSessionFingerprint = ""
            plannedChunks = emptyList()
            windows = emptyList()
            windowCacheKeys = emptyList()
        }
    }

    private fun cancelSprintAndInFlight() {
        sprintGeneration.incrementAndGet()
        synchronized(sprintLifecycleLock) {
            chapterSprintJob?.cancel()
            chapterSprintJob = null
            sprintCoordinator.reset()
        }
        inFlightWindows.cancelAndClear()
    }

    fun applyLiveSpeedPitch(settings: ReaderThemeSettings) {
        val speed = (settings.ttsSpeed.coerceIn(5, 35) / 10f).coerceIn(0.5f, 2.5f)
        val pitch = (0.5f + (settings.ttsPitch.coerceIn(0, 20) / 20f)).coerceIn(0.5f, 1.5f)
        pcmPlayer.setPlaybackSpeedPitch(speed, pitch)
    }

    fun startPlayback(
        segments: List<TtsSegment>,
        startSegmentIndex: Int,
        settings: ReaderThemeSettings,
        playGen: Int,
        currentPlayGen: () -> Int,
        playbackContext: TtsPlaybackContext? = null
    ) {
        cancelAll(clearMemory = false)
        currentPlaybackContext = playbackContext
        val setupGen = setupGeneration.get()
        // Config load (SharedPrefs + Keystore decrypt), planning and cache-key hashing
        // run on IO, never the caller/main thread. playbackJob covers setup too, so
        // cancelAll/stop during setup cancels this job; setupGen + playGen checks after
        // each non-cancellable step stop a cancelled setup from starting playback.
        playbackJob = scope.launch(Dispatchers.IO) {
        fun setupStillValid() = isActive && setupGeneration.get() == setupGen && currentPlayGen() == playGen
        try {
        val serverConfig = configStore.load()
        if (!setupStillValid()) return@launch
        val configError = validateRuntimeConfig(serverConfig, settings)
        if (configError != null) {
            cancelSprintAndInFlight()
            onStateUpdate {
                it.copy(
                    isActive = true,
                    isPlaying = false,
                    isBuffering = false,
                    bufferingNote = null,
                    statusNote = configError,
                    showModalFallbackActions = true
                )
            }
            onReleaseWakeLock()
            return@launch
        }

        val planned = ModalTtsBatchPlanner.planSegments(segments)
        val builtWindows = ModalTtsBatchPlanner.buildWindows(planned)
        if (planned.isEmpty() || builtWindows.isEmpty()) {
            cancelSprintAndInFlight()
            onStateUpdate {
                it.copy(
                    isActive = false,
                    isPlaying = false,
                    isBuffering = false,
                    bufferingNote = null,
                    statusNote = "Nothing to read in this chapter"
                )
            }
            return@launch
        }

        val computedKeys = builtWindows.map { w ->
            TtsModalDiskCache.buildWindowCacheKey(
                ttsUrl = serverConfig.ttsUrl,
                voice = settings.ttsModalVoiceName,
                bitrateKbps = settings.ttsModalBitrateKbps,
                temperature = settings.ttsModalTemperature,
                topP = settings.ttsModalTopP,
                maxNewTokens = settings.ttsModalMaxNewTokens,
                chunkTexts = w.chunks.map { it.text }
            )
        }
        val sessionFingerprint = buildSessionFingerprint(serverConfig, settings, computedKeys)

        if (!setupStillValid()) return@launch
        val sessionChanged = memoryBuffer.syncSessionFingerprint(sessionFingerprint) ||
            sessionFingerprint != activeSessionFingerprint
        if (sessionChanged) {
            cancelSprintAndInFlight()
            windowDurationsByKey.clear()
            windowBytesByKey.clear()
            activeSessionFingerprint = sessionFingerprint
            plannedChunks = planned
            windows = builtWindows
            windowCacheKeys = computedKeys
        }
        // Protect the whole session (all windows incl. sprint/in-flight), not
        // just the audible window, from deletion and LRU eviction.
        TtsActivePlaybackRegistry.setActiveKeys(activeOwnerId, TtsCacheProvider.MODAL, computedKeys)

        applyLiveSpeedPitch(settings)
        val startPlanIdx = ModalTtsBatchPlanner.findFirstPlanIndexForSegment(plannedChunks, startSegmentIndex)
        val startWindow = windows.firstOrNull { w ->
            startPlanIdx >= w.startPlanIndex && startPlanIdx < w.startPlanIndex + w.chunks.size
        } ?: windows.first()
        activePlaybackWindowIndex = startWindow.windowIndex
        currentPlanCursor = startPlanIdx

        if (!setupStillValid()) return@launch
        // 16ms acoustic timeline tracker — drives exact segment highlighting (no faked word sync)
        timelineJob = scope.launch(Dispatchers.IO) {
            var lastAudibleSeg = -1
            while (isActive && currentPlayGen() == playGen) {
                if (isPaused()) {
                    delay(25L)
                    continue
                }
                val audibleFrame = pcmPlayer.getAudibleHeadFrame()
                val snap = TtsTimelineMath.resolveSnapshot(timelineEntries, audibleFrame)
                if (snap != null) {
                    val entry = snap.entry
                    val seg = segments.getOrNull(entry.segIndex)
                    if (seg != null && entry.segIndex != lastAudibleSeg) {
                        lastAudibleSeg = entry.segIndex
                        onSegmentActive(entry.segIndex)
                        onStateUpdate {
                            it.copy(
                                isBuffering = false,
                                bufferingNote = null,
                                isPlaying = !isPaused(),
                                currentSegment = seg,
                                activeWordStartInBlock = -1,
                                activeWordEndInBlock = -1,
                                statusNote = null,
                                showModalFallbackActions = false
                            )
                        }
                    }
                    val pruneBefore = audibleFrame - entry.sampleRate.toLong()
                    timelineEntries.removeAll { it.endWithSilenceFrame < pruneBefore }
                }
                delay(16L)
            }
        }

            var planCursor = startPlanIdx
            var lastQueuedEntry: QueuedTtsTimelineEntry? = null
            try {
                // Preempt an active sprint ONLY when seeking to an uncached window not already in flight.
                // Performed on Dispatchers.IO so diskCache.peekMeta never runs on the main thread.
                if (!sessionChanged) {
                    val startKey = windowCacheKeys[startWindow.windowIndex]
                    val startAlreadyReadyOrInFlight = memoryBuffer.get(startKey) != null ||
                        inFlightWindows.containsKey(startKey) ||
                        diskCache.peekMeta(startKey, startWindow.chunks.size) != null
                    if (!startAlreadyReadyOrInFlight) {
                        cancelSprintAndInFlight()
                    }
                }

                while (isActive && currentPlayGen() == playGen && planCursor < plannedChunks.size) {
                    val window = windows.firstOrNull { w ->
                        planCursor >= w.startPlanIndex && planCursor < w.startPlanIndex + w.chunks.size
                    } ?: break
                    val windowKey = windowCacheKeys[window.windowIndex]
                    activePlaybackWindowIndex = window.windowIndex
                    currentPlanCursor = planCursor
                    TtsActivePlaybackRegistry.setActiveKeys(activeOwnerId, TtsCacheProvider.MODAL, windowCacheKeys)
                    memoryBuffer.trimAround(window.windowIndex)

                    val batchChunks = getOrLoadWindowForPlayback(
                        window = window,
                        cacheKey = windowKey,
                        totalWindows = windows.size,
                        serverConfig = serverConfig,
                        settings = settings,
                        sessionFingerprint = sessionFingerprint,
                        playGen = playGen,
                        currentPlayGen = currentPlayGen,
                        showUiProgress = timelineEntries.isEmpty()
                    )
                    if (!isActive || currentPlayGen() != playGen) break

                    sprintCoordinator.markCovered(window.windowIndex)

                    // Ensure sequential warm-GPU sprint covers all remaining windows from windowIndex + 1 onward.
                    // If a later-window sprint is already running (after a seek-back), lowers the coverage floor
                    // so missing earlier windows run immediately after the active GPU batch finishes.
                    ensureChapterSprintRunning(
                        startFromWindow = window.windowIndex + 1,
                        serverConfig = serverConfig,
                        settings = settings,
                        sessionFingerprint = sessionFingerprint
                    )

                    updateBufferedTelemetry(planCursor)

                    val localStart = (planCursor - window.startPlanIndex).coerceAtLeast(0)
                    for (localIdx in localStart until window.chunks.size) {
                        if (!isActive || currentPlayGen() != playGen) break
                        val plannedItem = window.chunks[localIdx]
                        val audioChunk = batchChunks[localIdx]
                        if (audioChunk.oggBytes.isEmpty()) {
                            planCursor++
                            currentPlanCursor = planCursor
                            continue
                        }

                        val decoded = PcmAudioPipeline.decodeAudioToPcm(audioChunk.oggBytes, "ogg-opus")
                            ?: throw ModalTtsException(
                                "Could not decode OGG Opus audio on this device. Switch to Edge-TTS or System TTS."
                            )
                        val trimmed = PcmAudioPipeline.trimSilencePcm(decoded.samples, decoded.sampleRate)
                        if (!isActive || currentPlayGen() != playGen) break

                        if (timelineEntries.isEmpty()) {
                            val seg = segments.getOrNull(plannedItem.parentSegmentIndex)
                            onStateUpdate {
                                it.copy(
                                    isBuffering = false,
                                    bufferingNote = null,
                                    isPlaying = !isPaused(),
                                    currentSegment = seg ?: it.currentSegment,
                                    statusNote = null,
                                    showModalFallbackActions = false
                                )
                            }
                        }

                        val gapMs = if (localIdx < window.chunks.lastIndex &&
                            window.chunks[localIdx + 1].parentSegmentIndex == plannedItem.parentSegmentIndex
                        ) {
                            0
                        } else {
                            settings.ttsSpeakingIntervalMs
                        }

                        val entry = pcmPlayer.queueChunkContinuous(
                            segIndex = plannedItem.parentSegmentIndex,
                            pcm = trimmed.samples,
                            sampleRate = decoded.sampleRate,
                            channelCount = decoded.channelCount,
                            wordTimings = emptyList(),
                            leadingTrimmedMs = trimmed.leadingTrimmedMs,
                            speakingIntervalMs = gapMs,
                            onChunkStartAssigned = { provisional ->
                                timelineEntries.add(provisional)
                            },
                            isPaused = isPaused,
                            isCancelled = { !isActive || currentPlayGen() != playGen }
                        )
                        if (entry == null || !isActive || currentPlayGen() != playGen) break
                        timelineEntries.removeAll {
                            it.segIndex == entry.segIndex && it.startFrame == entry.startFrame
                        }
                        timelineEntries.add(entry)
                        lastQueuedEntry = entry
                        planCursor++
                        currentPlanCursor = planCursor
                        updateBufferedTelemetry(planCursor)
                    }
                }

                val tail = lastQueuedEntry
                if (tail != null && isActive && currentPlayGen() == playGen && planCursor >= plannedChunks.size) {
                    while (isActive && currentPlayGen() == playGen) {
                        if (!isPaused() && pcmPlayer.getAudibleHeadFrame() >= tail.endAudioFrame) break
                        delay(25L)
                    }
                    if (isActive && currentPlayGen() == playGen) {
                        scope.launch(Dispatchers.Main.immediate) { onChapterDone() }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                if (currentPlayGen() != playGen) return@launch
                val msg = (err as? ModalTtsException)?.userMessage
                    ?: "Modal voice generation failed. Try again or switch engine."
                AppLogger.w("ModalTTS", "Playback error: ${err.javaClass.simpleName}: $msg")
                onStateUpdate {
                    it.copy(
                        isBuffering = false,
                        bufferingNote = null,
                        isPlaying = false,
                        statusNote = msg,
                        showModalFallbackActions = true
                    )
                }
                onReleaseWakeLock()
            } finally {
                elapsedTickerJob?.cancel()
                elapsedTickerJob = null
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            if (!setupStillValid()) return@launch
            val msg = (err as? ModalTtsException)?.userMessage
                ?: "Modal voice generation failed. Try again or switch engine."
            AppLogger.w("ModalTTS", "Setup error: ${err.javaClass.simpleName}: $msg")
            onStateUpdate {
                it.copy(
                    isBuffering = false,
                    bufferingNote = null,
                    isPlaying = false,
                    statusNote = msg,
                    showModalFallbackActions = true
                )
            }
            onReleaseWakeLock()
        }
        }
    }

    private suspend fun getOrLoadWindowForPlayback(
        window: ModalBatchWindow,
        cacheKey: String,
        totalWindows: Int,
        serverConfig: ModalTtsServerConfig,
        settings: ReaderThemeSettings,
        sessionFingerprint: String,
        playGen: Int,
        currentPlayGen: () -> Int,
        showUiProgress: Boolean
    ): List<ModalValidatedChunk> {
        memoryBuffer.get(cacheKey)?.let { hit ->
            AppLogger.i("ModalTTS", "[OBS] cache_hit=ram window=#${window.windowIndex}")
            recordWindowMetadata(cacheKey, hit, null)
            onStateUpdate { it.copy(isBuffering = false, bufferingNote = null) }
            return hit
        }

        val expectedCount = window.chunks.size
        diskCache.get(cacheKey, expectedCount)?.let { hit ->
            AppLogger.i("ModalTTS", "[OBS] cache_hit=disk window=#${window.windowIndex} chunks=${hit.size}")
            recordWindowMetadata(cacheKey, hit, null)
            onStateUpdate { it.copy(isBuffering = false, bufferingNote = null) }
            cacheManager.index.recordRead(
                provider = TtsCacheProvider.MODAL,
                cacheKey = cacheKey,
                playbackContext = currentPlaybackContext,
                voice = settings.ttsModalVoiceName,
                model = "s2-pro",
                settingsFingerprint = modalSettingsFingerprint(settings),
                settingsSummary = modalSettingsSummary(settings),
                bytes = windowBytesByKey[cacheKey] ?: 0L,
                durationMs = hit.sumOf { it.durationMs },
                partIndex = window.windowIndex,
                totalParts = totalWindows
            )
            if (activeSessionFingerprint == sessionFingerprint) {
                memoryBuffer.put(cacheKey, window.windowIndex, hit, activePlaybackWindowIndex)
            }
            return hit
        }

        AppLogger.i("ModalTTS", "[OBS] cache_miss window=#${window.windowIndex}")
        if (showUiProgress) {
            onStateUpdate { it.copy(isBuffering = true) }
            startElapsedBufferingTicker(window.windowIndex + 1, totalWindows, playGen, currentPlayGen)
        }
        return try {
            fetchWindowSingleFlight(
                window = window,
                cacheKey = cacheKey,
                serverConfig = serverConfig,
                settings = settings,
                sessionFingerprint = sessionFingerprint,
                retainInMemory = true
            ).await()
        } finally {
            elapsedTickerJob?.cancel()
            elapsedTickerJob = null
        }
    }

    /**
     * Sequentially generates uncovered windows from the lowest requested start window onward while
     * the Modal GPU is warm. Synchronized via `sprintLifecycleLock` so lowering the coverage floor
     * after a seek-back never races with sprint exit and never launches duplicate concurrent sprints.
     */
    private fun ensureChapterSprintRunning(
        startFromWindow: Int,
        serverConfig: ModalTtsServerConfig,
        settings: ReaderThemeSettings,
        sessionFingerprint: String
    ) {
        if (startFromWindow >= windows.size) return

        val mySprintGen: Int
        synchronized(sprintLifecycleLock) {
            if (activeSessionFingerprint != sessionFingerprint) return
            sprintCoordinator.requestCoverageFrom(startFromWindow)
            if (sprintCoordinator.nextUncoveredWindow(windows.size) == null) return
            if (chapterSprintJob?.isActive == true) return
            mySprintGen = sprintGeneration.incrementAndGet()
            val maxSprintDiskBytes = (diskCache.maxBudgetBytes() * SPRINT_DISK_BUDGET_PERCENT) / 100L

            chapterSprintJob = scope.launch(Dispatchers.IO) {
                try {
                    while (true) {
                        val nextIdx = synchronized(sprintLifecycleLock) {
                            if (!isActive ||
                                sprintGeneration.get() != mySprintGen ||
                                activeSessionFingerprint != sessionFingerprint
                            ) {
                                null
                            } else {
                                val candidate = sprintCoordinator.nextUncoveredWindow(windows.size)
                                if (candidate == null && chapterSprintJob === coroutineContext[Job]) {
                                    chapterSprintJob = null
                                }
                                candidate
                            }
                        } ?: break

                        val window = windows.getOrNull(nextIdx) ?: break
                        val key = windowCacheKeys.getOrNull(nextIdx) ?: break

                        // Fast path: already cached on disk -> record metadata without waking GPU or loading RAM.
                        val diskMeta = diskCache.peekMeta(key, window.chunks.size)
                        if (diskMeta != null) {
                            windowDurationsByKey[key] = diskMeta.chunkDurationsMs
                            windowBytesByKey[key] = diskMeta.fileBytes
                            sprintCoordinator.markCovered(nextIdx)
                            updateBufferedTelemetry(currentPlanCursor)
                            continue
                        }

                        // Guard against a huge chapter evicting its own earlier windows from 100 MB LRU,
                        // while always allowing the immediate next window ahead of playback.
                        val isImmediateNext = nextIdx == activePlaybackWindowIndex + 1
                        val chapterBytes = windowBytesByKey.values.sum()
                        if (!isImmediateNext && chapterBytes >= maxSprintDiskBytes) {
                            AppLogger.d(
                                "ModalTTS",
                                "Chapter sprint paused at window #$nextIdx (cached ${chapterBytes / (1024 * 1024)} MB >= budget)"
                            )
                            break
                        }

                        try {
                            fetchWindowSingleFlight(
                                window = window,
                                cacheKey = key,
                                serverConfig = serverConfig,
                                settings = settings,
                                sessionFingerprint = sessionFingerprint,
                                retainInMemory = isImmediateNext
                            ).await()
                            sprintCoordinator.markCovered(nextIdx)
                            updateBufferedTelemetry(currentPlanCursor)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (err: Throwable) {
                            // Leave nextIdx uncovered so playback can retry if/when it reaches this window.
                            AppLogger.w("ModalTTS", "Background chapter sprint stopped at window #$nextIdx: ${err.message}")
                            break
                        }
                    }
                } finally {
                    synchronized(sprintLifecycleLock) {
                        if (chapterSprintJob === coroutineContext[Job]) {
                            chapterSprintJob = null
                        }
                    }
                }
            }
        }
    }

    private fun fetchWindowSingleFlight(
        window: ModalBatchWindow,
        cacheKey: String,
        serverConfig: ModalTtsServerConfig,
        settings: ReaderThemeSettings,
        sessionFingerprint: String,
        retainInMemory: Boolean
    ): Deferred<List<ModalValidatedChunk>> {
        memoryBuffer.get(cacheKey)?.let { return CompletableDeferred(it) }
        return inFlightWindows.getOrStart(cacheKey, scope) {
            networkBatchMutex.withLock {
                val texts = window.chunks.map { it.text }
                diskCache.get(cacheKey, texts.size)?.let { hit ->
                    recordWindowMetadata(cacheKey, hit, null)
                    if (retainInMemory && activeSessionFingerprint == sessionFingerprint) {
                        memoryBuffer.put(cacheKey, window.windowIndex, hit, activePlaybackWindowIndex)
                    }
                    return@withLock hit
                }
                val validated = ModalTtsClient.synthesizeBatch(
                    ttsUrl = serverConfig.ttsUrl,
                    apiKey = serverConfig.apiKey,
                    voice = settings.ttsModalVoiceName,
                    chunks = texts,
                    bitrateKbps = settings.ttsModalBitrateKbps,
                    concurrency = ModalTtsProtocol.MAX_CONCURRENCY,
                    temperature = settings.ttsModalTemperature,
                    topP = settings.ttsModalTopP,
                    maxNewTokens = settings.ttsModalMaxNewTokens
                )
                // Commit atomically ONLY after complete response validation passes
                val writtenBytes = diskCache.put(cacheKey, validated)
                recordWindowMetadata(cacheKey, validated, writtenBytes.takeIf { it > 0L })
                cacheManager.index.recordWrite(
                    provider = TtsCacheProvider.MODAL,
                    cacheKey = cacheKey,
                    playbackContext = currentPlaybackContext,
                    voice = settings.ttsModalVoiceName,
                    model = "s2-pro",
                    settingsFingerprint = modalSettingsFingerprint(settings),
                    settingsSummary = modalSettingsSummary(settings),
                    bytes = writtenBytes.takeIf { it > 0L } ?: (windowBytesByKey[cacheKey] ?: 0L),
                    durationMs = validated.sumOf { it.durationMs },
                    partIndex = window.windowIndex,
                    totalParts = windows.size
                )
                if (retainInMemory && activeSessionFingerprint == sessionFingerprint) {
                    memoryBuffer.put(cacheKey, window.windowIndex, validated, activePlaybackWindowIndex)
                }
                validated
            }
        }
    }

    private fun modalSettingsFingerprint(settings: ReaderThemeSettings): String =
        "${settings.ttsModalBitrateKbps}|${settings.ttsModalTemperature}|${settings.ttsModalTopP}|${settings.ttsModalMaxNewTokens}"

    private fun modalSettingsSummary(settings: ReaderThemeSettings): String =
        "${settings.ttsModalBitrateKbps} kbps · temp ${String.format(java.util.Locale.US, "%.2f", settings.ttsModalTemperature)}"

    private fun recordWindowMetadata(
        cacheKey: String,
        chunks: List<ModalValidatedChunk>,
        knownFileBytes: Long?
    ) {
        windowDurationsByKey[cacheKey] = LongArray(chunks.size) { chunks[it].durationMs }
        val bytes = knownFileBytes ?: chunks.sumOf { it.oggBytes.size.toLong() + 12L }
        windowBytesByKey[cacheKey] = bytes
    }

    private fun startElapsedBufferingTicker(
        partNumber: Int,
        totalParts: Int,
        playGen: Int,
        currentPlayGen: () -> Int
    ) {
        elapsedTickerJob?.cancel()
        val startedMs = System.currentTimeMillis()
        val partLabel = if (totalParts > 1) " (part $partNumber/$totalParts)" else ""
        elapsedTickerJob = scope.launch(Dispatchers.Main.immediate) {
            while (isActive && currentPlayGen() == playGen) {
                val elapsedSec = ((System.currentTimeMillis() - startedMs) / 1000L).toInt()
                val note = when {
                    elapsedSec < 5 -> "Waking voice server$partLabel…"
                    elapsedSec < 95 -> "Waking voice server$partLabel · ${elapsedSec}s (first chapter can take 1–2 min)"
                    else -> "Generating chapter audio$partLabel · ${elapsedSec}s"
                }
                onStateUpdate {
                    it.copy(
                        isBuffering = true,
                        bufferingNote = note,
                        statusNote = null,
                        showModalFallbackActions = false
                    )
                }
                delay(1000L)
            }
        }
    }

    private fun updateBufferedTelemetry(currentPlanIdx: Int) {
        var readyCount = 0
        var readyMs = 0L
        for (i in windows.indices) {
            val w = windows[i]
            val key = windowCacheKeys.getOrNull(i) ?: continue
            val durations = windowDurationsByKey[key] ?: continue
            for (localIdx in durations.indices) {
                val globalIdx = w.startPlanIndex + localIdx
                if (globalIdx > currentPlanIdx) {
                    readyCount++
                    readyMs += durations[localIdx]
                }
            }
        }
        val remaining = (plannedChunks.size - 1 - currentPlanIdx).coerceAtLeast(0)
        val sec = (readyMs / 1000L).toInt()
        onStateUpdate {
            it.copy(
                bufferedAhead = readyCount,
                bufferedTarget = remaining,
                bufferedAheadSeconds = sec,
                bufferedPagesAhead = sec / 60f
            )
        }
    }

    private fun buildSessionFingerprint(
        config: ModalTtsServerConfig,
        settings: ReaderThemeSettings,
        keys: List<String>
    ): String = buildString {
        append(ModalTtsProtocol.normalizeBaseUrl(config.ttsUrl).lowercase()).append('|')
        append(settings.ttsModalVoiceName.trim()).append('|').append(settings.ttsModalBitrateKbps).append('|')
        append(settings.ttsModalTemperature).append('|').append(settings.ttsModalTopP).append('|')
        append(settings.ttsModalMaxNewTokens).append('|').append(keys.joinToString(","))
    }

    private fun validateRuntimeConfig(config: ModalTtsServerConfig, settings: ReaderThemeSettings): String? {
        ModalTtsProtocol.validateUrl(config.ttsUrl, "TTS Server URL")?.let { return it }
        ModalTtsProtocol.validateApiKey(ModalTtsProtocol.sanitizeApiKey(config.apiKey))?.let { return it }
        return if (settings.ttsModalVoiceName.isBlank()) "Choose a Modal voice in Voices & Engine settings first." else null
    }

    companion object {
        const val MAX_MEMORY_WINDOWS = 2
        const val SPRINT_DISK_BUDGET_PERCENT = 70L
    }
}
