package com.omnitrack.app.data.reader.tts

import android.content.Context
import android.os.Build
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.util.AppLogger
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Orchestrates Fish Audio hosted API playback with strict spend-safety guards:
 * - Confirmation check verifies start chunk + full initial lookahead range (`LOOKAHEAD_CHUNKS`).
 * - Setup-generation guard (`activePlayGen` + `sessionStateLock`): Stop or a newer start during
 *   IO config loading/planning never mutates session state or starts timeline/prefetch/audio.
 * - Failed prefetch errors are remembered per cache key for the session; reaching a failed chunk
 *   surfaces fallback actions immediately without auto-retrying POST until explicit Play.
 * - Play-head-first fetch + bounded rolling lookahead (4 chunks ahead, max 2 concurrent).
 * - API 26–28 automatically resolves Opus to MP3.
 */
internal class FishApiSessionDriver(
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
    private val configStore = FishApiConfigStore(appContext)
    private val cacheManager by lazy { TtsCacheManager.getInstance(appContext) }
    private val diskCache: TtsFishApiDiskCache get() = cacheManager.fishApiCache
    private val activeOwnerId = "fish_${System.identityHashCode(this)}"

    private val memoryBuffer = FishChunkMemoryBuffer(maxChunks = MAX_MEMORY_CHUNKS)
    private val inFlightChunks = SingleFlightMap<String, FishCachedChunk>()
    private val durationsByKey = ConcurrentHashMap<String, Long>()
    // Remembers failed lookahead chunk keys for this session so playback never auto-retries paid POST.
    private val failedChunkErrors = ConcurrentHashMap<String, FishApiException>()
    private val concurrencySemaphore = Semaphore(MAX_CONCURRENT_REQUESTS)
    private val prefetchHaltedOnError = AtomicBoolean(false)

    private val sessionStateLock = Any()
    private val activePlayGen = AtomicInteger(-1)

    @Volatile
    private var activeSessionFingerprint: String = ""
    @Volatile
    private var currentPlanCursor: Int = 0
    @Volatile
    private var currentPlaybackContext: TtsPlaybackContext? = null
    @Volatile
    private var currentVoiceDisplay: String = "Default Voice"

    private val cacheDeletionListener = TtsCacheDeletionListener { provider, deletedKeys ->
        if (provider != TtsCacheProvider.FISH_API) return@TtsCacheDeletionListener
        // Purge regardless of current chapter; active-session keys are blocked
        // from deletion, so cancelling matching in-flight fetches only stops a
        // completing fetch from re-caching a just-deleted key.
        memoryBuffer.clear()
        inFlightChunks.cancelKeys(deletedKeys)
        deletedKeys.forEach { k ->
            durationsByKey.remove(k)
            failedChunkErrors.remove(k)
        }
    }

    init {
        cacheManager.registerDeletionListener(cacheDeletionListener)
    }

    fun release() {
        cancelAll(clearMemory = true)
        cacheManager.unregisterDeletionListener(cacheDeletionListener)
    }

    private var plannedChunks: List<FishPlannedChunk> = emptyList()
    private var chunkCacheKeys: List<String> = emptyList()
    private var playbackJob: Job? = null
    private var timelineJob: Job? = null
    private var prefetchJob: Job? = null
    private var elapsedTickerJob: Job? = null

    fun isPlaybackActive(): Boolean = synchronized(sessionStateLock) {
        playbackJob?.isActive == true
    }

    fun cancelAll(clearMemory: Boolean) {
        synchronized(sessionStateLock) {
            activePlayGen.set(-1)
            TtsActivePlaybackRegistry.clearOwner(activeOwnerId)
            elapsedTickerJob?.cancel()
            elapsedTickerJob = null
            prefetchJob?.cancel()
            prefetchJob = null
            playbackJob?.cancel()
            playbackJob = null
            timelineJob?.cancel()
            timelineJob = null
            if (clearMemory) {
                inFlightChunks.cancelAndClear()
                memoryBuffer.clear()
                durationsByKey.clear()
                failedChunkErrors.clear()
                activeSessionFingerprint = ""
                plannedChunks = emptyList()
                chunkCacheKeys = emptyList()
            }
        }
    }

    fun applyLiveSpeedPitch(settings: ReaderThemeSettings) {
        val speed = (settings.ttsSpeed.coerceIn(5, 35) / 10f).coerceIn(0.5f, 2.5f)
        val pitch = (0.5f + (settings.ttsPitch.coerceIn(0, 20) / 20f)).coerceIn(0.5f, 1.5f)
        pcmPlayer.setPlaybackSpeedPitch(speed, pitch)
    }

    /**
     * True ONLY when the start chunk AND its full initial lookahead range (or until chapter end)
     * are already cached in RAM/disk, so starting playback triggers zero Fish API calls.
     * Call on Dispatchers.IO.
     */
    fun isInitialRangeCached(
        blocks: List<EpubBlock>,
        startBlockIndex: Int,
        settings: ReaderThemeSettings,
        replaceRules: List<CompiledReplaceRule>,
        ttsFilters: List<CompiledReplaceRule>
    ): Boolean {
        val serverConfig = configStore.load()
        val params = buildParamsOrNull(settings) ?: return false
        if (validateRuntimeConfig(serverConfig, params) != null) return false
        val segments = ReaderTtsSegmenter.buildSegments(
            blocks,
            TtsDivideMode.fromKey(settings.ttsDivideBy),
            replaceRules,
            ttsFilters
        )
        if (segments.isEmpty()) return true
        val startSegIdx = ReaderTtsSegmenter.findSegmentForBlock(segments, startBlockIndex)
        return isPlannedRangeCachedLockedFree(segments, startSegIdx, params)
    }

    /**
     * Same start + initial lookahead range check for active-session voice/model/tuning/divide-mode
     * and paid next-chapter transitions. Call on Dispatchers.IO.
     */
    fun isSegmentRangeCachedForCurrentPlan(
        segments: List<TtsSegment>,
        segmentIndex: Int,
        settings: ReaderThemeSettings
    ): Boolean {
        if (segments.isEmpty()) return true
        val serverConfig = configStore.load()
        val params = buildParamsOrNull(settings) ?: return false
        if (validateRuntimeConfig(serverConfig, params) != null) return false
        return isPlannedRangeCachedLockedFree(segments, segmentIndex, params)
    }

    private fun isPlannedRangeCachedLockedFree(
        segments: List<TtsSegment>,
        startSegmentIndex: Int,
        params: FishRequestParams
    ): Boolean {
        val planned = FishApiChunkPlanner.planSegments(segments)
        if (planned.isEmpty()) return true
        val startPlanIdx = FishApiChunkPlanner.findPlanIndexForSegment(planned, startSegmentIndex)
        val range = FishApiChunkPlanner.initialPrefetchRange(startPlanIdx, planned.size, LOOKAHEAD_CHUNKS)
        for (idx in range) {
            val chunk = planned[idx]
            val key = TtsFishApiDiskCache.buildChunkCacheKey(params, listOf(chunk.text))
            val hit = memoryBuffer.get(key) != null || diskCache.peekMeta(key, params.format) != null
            if (!hit) return false
        }
        return true
    }

    fun startPlayback(
        segments: List<TtsSegment>,
        startSegmentIndex: Int,
        settings: ReaderThemeSettings,
        playGen: Int,
        currentPlayGen: () -> Int,
        clearFailedErrors: Boolean = false,
        generationConfirmed: Boolean = false,
        playbackContext: TtsPlaybackContext? = null
    ) {
        currentPlaybackContext = playbackContext
        currentVoiceDisplay = settings.ttsFishApiVoiceDisplay.ifBlank { settings.ttsFishApiVoiceId.ifBlank { "Default Voice" } }
        synchronized(sessionStateLock) {
            if (currentPlayGen() != playGen) return
            elapsedTickerJob?.cancel()
            elapsedTickerJob = null
            prefetchJob?.cancel()
            prefetchJob = null
            playbackJob?.cancel()
            playbackJob = null
            timelineJob?.cancel()
            timelineJob = null
            activePlayGen.set(playGen)
            prefetchHaltedOnError.set(false)
            if (clearFailedErrors) {
                failedChunkErrors.clear()
            }
        }

        applyLiveSpeedPitch(settings)

        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            var lastQueuedEntry: QueuedTtsTimelineEntry? = null
            try {
                // 1. Load encrypted API key & config on IO, then check generation before anything else.
                val serverConfig = configStore.load()
                if (!isGenCurrent(playGen, currentPlayGen)) return@launch

                val params = buildParamsOrNull(settings)
                    ?: throw FishApiException("Unsupported Fish Audio model selected. Choose a model in Fish API settings.")
                validateRuntimeConfig(serverConfig, params)?.let { throw FishApiException(it) }

                // 2. Plan chunks & compute full cache keys on IO, then re-check generation before mutating state.
                val planned = FishApiChunkPlanner.planSegments(segments)
                if (!isGenCurrent(playGen, currentPlayGen)) return@launch

                if (planned.isEmpty()) {
                    if (!isGenCurrent(playGen, currentPlayGen)) return@launch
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

                val computedKeys = planned.map { ch ->
                    TtsFishApiDiskCache.buildChunkCacheKey(params, listOf(ch.text))
                }
                val sessionFingerprint = buildSessionFingerprint(params, computedKeys)
                val startPlanIdx = FishApiChunkPlanner.findPlanIndexForSegment(planned, startSegmentIndex)

                // 3. Atomic generation-guarded session state commit + timeline launch.
                var sessionChanged = false
                val committed = synchronized(sessionStateLock) {
                    if (!isActive || !isGenCurrent(playGen, currentPlayGen)) {
                        false
                    } else {
                        sessionChanged = memoryBuffer.syncSessionFingerprint(sessionFingerprint) ||
                            sessionFingerprint != activeSessionFingerprint
                        if (sessionChanged) {
                            inFlightChunks.cancelAndClear()
                            durationsByKey.clear()
                            failedChunkErrors.clear()
                            activeSessionFingerprint = sessionFingerprint
                            plannedChunks = planned
                            chunkCacheKeys = computedKeys
                        } else if (clearFailedErrors) {
                            failedChunkErrors.clear()
                        }
                        currentPlanCursor = startPlanIdx
                        // Protect whole session (lookahead/prefetch/in-flight too).
                        TtsActivePlaybackRegistry.setActiveKeys(activeOwnerId, TtsCacheProvider.FISH_API, chunkCacheKeys)
                        timelineJob = launchTimelineTracker(segments, playGen, currentPlayGen)
                        true
                    }
                }
                if (!committed) return@launch

                // 4. If user seeked to an uncached chunk not already in flight, cancel unrelated prefetch calls.
                var planCursor = startPlanIdx
                if (!sessionChanged) {
                    val startKey = chunkCacheKeys[planCursor]
                    val startReadyOrInFlight = memoryBuffer.get(startKey) != null ||
                        inFlightChunks.containsKey(startKey) ||
                        diskCache.peekMeta(startKey, params.format) != null
                    if (!startReadyOrInFlight) {
                        synchronized(sessionStateLock) {
                            if (!isGenCurrent(playGen, currentPlayGen)) return@launch
                            prefetchJob?.cancel()
                            prefetchJob = null
                        }
                        inFlightChunks.cancelAndClear()
                    }
                }

                while (isActive && isGenCurrent(playGen, currentPlayGen) && planCursor < plannedChunks.size) {
                    val plannedItem = plannedChunks[planCursor]
                    val cacheKey = chunkCacheKeys[planCursor]
                    currentPlanCursor = planCursor
                    memoryBuffer.trimAround(planCursor)

                    val generationAllowed = generationConfirmed || params.model.isFreeTier
                    if (!generationAllowed &&
                        memoryBuffer.get(cacheKey) == null &&
                        diskCache.peekMeta(cacheKey, params.format) == null
                    ) {
                        // Paid gate: cached range may play, but first uncached chunk needs explicit Play.
                        val tail = lastQueuedEntry
                        if (tail != null) {
                            while (isActive && isGenCurrent(playGen, currentPlayGen)) {
                                if (!isPaused() && pcmPlayer.getAudibleHeadFrame() >= tail.endAudioFrame) break
                                delay(25L)
                            }
                        }
                        if (!isActive || !isGenCurrent(playGen, currentPlayGen)) break
                        onSegmentActive(plannedItem.segmentIndices.first())
                        onStateUpdate {
                            it.copy(
                                isPlaying = false,
                                isBuffering = false,
                                bufferingNote = null,
                                statusNote = "Cached Fish audio ended — tap Play to generate with ${params.model.label} (${params.model.priceHint})",
                                showFishApiFallbackActions = false
                            )
                        }
                        onReleaseWakeLock()
                        return@launch
                    }

                    val cachedChunk = getOrFetchChunkForPlayback(
                        planItem = plannedItem,
                        cacheKey = cacheKey,
                        apiKey = serverConfig.apiKey,
                        params = params,
                        sessionFingerprint = sessionFingerprint,
                        playGen = playGen,
                        currentPlayGen = currentPlayGen,
                        showUiProgress = timelineEntries.isEmpty()
                    )
                    if (!isActive || !isGenCurrent(playGen, currentPlayGen)) break

                    // Start bounded rolling lookahead ONLY after play-head chunk succeeds,
                    // and only when generation is confirmed or the model is free.
                    if (generationConfirmed || params.model.isFreeTier) ensureLookaheadPrefetchRunning(
                        apiKey = serverConfig.apiKey,
                        params = params,
                        sessionFingerprint = sessionFingerprint,
                        playGen = playGen,
                        currentPlayGen = currentPlayGen
                    )

                    val decoded = PcmAudioPipeline.decodeAudioToPcm(cachedChunk.audioBytes, cachedChunk.format)
                        ?: throw FishApiException(
                            if (cachedChunk.format == "opus") {
                                "Could not decode Opus audio on this device. Switch format to MP3 in Fish API settings or switch engine."
                            } else {
                                "Could not decode Fish Audio stream on this device. Switch engine."
                            }
                        )
                    val trimmed = PcmAudioPipeline.trimSilencePcm(decoded.samples, decoded.sampleRate)
                    if (!isActive || !isGenCurrent(playGen, currentPlayGen)) break

                    val segmentStartOffsets = FishApiProtocol.detectSegmentStartOffsets(
                        samples = trimmed.samples,
                        sampleRate = decoded.sampleRate,
                        channelCount = decoded.channelCount,
                        segmentCharWeights = plannedItem.segmentCharWeights
                    )
                    // Seek/skip inside a merged chunk: queue only from the target
                    // sentence onset, not from the chunk start (which replayed
                    // sentences the user had already passed).
                    val targetPos = if (planCursor == startPlanIdx) {
                        plannedItem.segmentIndices.indexOf(startSegmentIndex).coerceAtLeast(0)
                    } else 0
                    val channels = decoded.channelCount.coerceAtLeast(1)
                    val totalFrames = (trimmed.samples.size / channels).toLong()
                    val sliceFrame = FishApiProtocol.resolveSegmentSliceFrame(
                        segmentStartOffsets = segmentStartOffsets,
                        segmentCharWeights = plannedItem.segmentCharWeights,
                        totalFrames = totalFrames,
                        targetPosition = targetPos,
                        sampleRate = decoded.sampleRate
                    )
                    val queuedSamples = if (sliceFrame > 0L) {
                        val sliced = trimmed.samples.copyOfRange(
                            (sliceFrame * channels).toInt().coerceIn(0, trimmed.samples.size),
                            trimmed.samples.size
                        )
                        val fadeFrames = minOf((decoded.sampleRate * 8) / 1000, sliced.size / (channels * 2))
                        for (frame in 0 until fadeFrames) {
                            val gain = frame.toFloat() / fadeFrames.toFloat()
                            for (channel in 0 until channels) {
                                val idx = frame * channels + channel
                                sliced[idx] = (sliced[idx] * gain).toInt().toShort()
                            }
                        }
                        sliced
                    } else trimmed.samples
                    val queuedSegmentIndices = plannedItem.segmentIndices.drop(targetPos)
                    val queuedWeights = plannedItem.segmentCharWeights.drop(targetPos)
                    val queuedOffsets = if (segmentStartOffsets.size == plannedItem.segmentIndices.size) {
                        segmentStartOffsets.drop(targetPos).mapIndexed { i, off ->
                            if (i == 0) 0L else (off - sliceFrame).coerceAtLeast(i.toLong())
                        }
                    } else emptyList()
                    if (sliceFrame > 0L) {
                        AppLogger.d(
                            "FishApiTTS",
                            "Seek slice chunk #${plannedItem.planIndex} seg=$startSegmentIndex pos=$targetPos frame=$sliceFrame/$totalFrames"
                        )
                    }
                    val leadSegIdx = queuedSegmentIndices.first()
                    if (timelineEntries.isEmpty()) {
                        val firstSeg = segments.getOrNull(leadSegIdx)
                        onStateUpdate {
                            it.copy(
                                isBuffering = false,
                                bufferingNote = null,
                                isPlaying = !isPaused(),
                                currentSegment = firstSeg ?: it.currentSegment,
                                statusNote = null,
                                showFishApiFallbackActions = false
                            )
                        }
                    }
                    var lastProvisionalStartFrame = -1L
                    val finalEntry = pcmPlayer.queueChunkContinuous(
                        segIndex = leadSegIdx,
                        pcm = queuedSamples,
                        sampleRate = decoded.sampleRate,
                        channelCount = decoded.channelCount,
                        wordTimings = emptyList(),
                        leadingTrimmedMs = trimmed.leadingTrimmedMs,
                        speakingIntervalMs = settings.ttsSpeakingIntervalMs,
                        onChunkStartAssigned = { provisional ->
                            lastProvisionalStartFrame = provisional.startFrame
                            val split = FishApiProtocol.buildSegmentTimelineEntries(
                                provisional,
                                queuedSegmentIndices,
                                queuedWeights,
                                queuedOffsets
                            )
                            timelineEntries.addAll(split)
                        },
                        isPaused = isPaused,
                        isCancelled = { !isActive || !isGenCurrent(playGen, currentPlayGen) }
                    )
                    if (finalEntry == null || !isActive || !isGenCurrent(playGen, currentPlayGen)) break

                    val finalSplit = FishApiProtocol.buildSegmentTimelineEntries(
                        finalEntry,
                        queuedSegmentIndices,
                        queuedWeights,
                        queuedOffsets
                    )
                    if (lastProvisionalStartFrame >= 0L) {
                        val endBound = finalEntry.endWithSilenceFrame
                        timelineEntries.removeAll {
                            it.startFrame >= lastProvisionalStartFrame && it.startFrame <= endBound
                        }
                    }
                    timelineEntries.addAll(finalSplit)
                    lastQueuedEntry = finalSplit.last()
                    planCursor++
                    currentPlanCursor = planCursor
                    updateBufferedTelemetry(planCursor)
                }

                val tail = lastQueuedEntry
                if (tail != null && isActive && isGenCurrent(playGen, currentPlayGen) && planCursor >= plannedChunks.size) {
                    while (isActive && isGenCurrent(playGen, currentPlayGen)) {
                        if (!isPaused() && pcmPlayer.getAudibleHeadFrame() >= tail.endAudioFrame) break
                        delay(25L)
                    }
                    if (isActive && isGenCurrent(playGen, currentPlayGen)) {
                        scope.launch(Dispatchers.Main.immediate) { onChapterDone() }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                if (!isGenCurrent(playGen, currentPlayGen)) return@launch
                prefetchHaltedOnError.set(true)
                synchronized(sessionStateLock) {
                    prefetchJob?.cancel()
                    prefetchJob = null
                }
                inFlightChunks.cancelAndClear()
                val msg = (err as? FishApiException)?.userMessage
                    ?: "Fish Audio generation failed. Tap Play to try again or switch engine."
                AppLogger.w("FishApiTTS", "Playback error: ${err.javaClass.simpleName}: $msg")
                onStateUpdate {
                    it.copy(
                        isBuffering = false,
                        bufferingNote = null,
                        isPlaying = false,
                        statusNote = msg,
                        showFishApiFallbackActions = true
                    )
                }
                onReleaseWakeLock()
            } finally {
                synchronized(sessionStateLock) {
                    TtsActivePlaybackRegistry.clearOwner(activeOwnerId)
                    if (activePlayGen.get() == playGen) {
                        elapsedTickerJob?.cancel()
                        elapsedTickerJob = null
                    }
                }
            }
        }

        synchronized(sessionStateLock) {
            if (activePlayGen.get() == playGen && currentPlayGen() == playGen) {
                playbackJob = job
                job.start()
            } else {
                job.cancel()
            }
        }
    }

    private fun isGenCurrent(playGen: Int, currentPlayGen: () -> Int): Boolean =
        currentPlayGen() == playGen && activePlayGen.get() == playGen

    private fun launchTimelineTracker(
        segments: List<TtsSegment>,
        playGen: Int,
        currentPlayGen: () -> Int
    ): Job = scope.launch(Dispatchers.IO) {
        var lastAudibleSeg = -1
        while (isActive && isGenCurrent(playGen, currentPlayGen)) {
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
                            showFishApiFallbackActions = false
                        )
                    }
                }
                val pruneBefore = audibleFrame - entry.sampleRate.toLong()
                timelineEntries.removeAll { it.endWithSilenceFrame < pruneBefore }
            }
            delay(16L)
        }
    }

    private suspend fun getOrFetchChunkForPlayback(
        planItem: FishPlannedChunk,
        cacheKey: String,
        apiKey: String,
        params: FishRequestParams,
        sessionFingerprint: String,
        playGen: Int,
        currentPlayGen: () -> Int,
        showUiProgress: Boolean
    ): FishCachedChunk {
        // Spend-safety: if lookahead already failed this exact chunk, surface the remembered error
        // immediately instead of auto-retrying a paid POST. Only explicit Play clears failedChunkErrors.
        failedChunkErrors[cacheKey]?.let { priorErr ->
            throw priorErr
        }
        memoryBuffer.get(cacheKey)?.let { hit ->
            durationsByKey[cacheKey] = hit.durationMs
            return hit
        }
        diskCache.get(cacheKey, params.format)?.let { hit ->
            AppLogger.d("FishApiTTS", "Chunk #${planItem.planIndex} DISK HIT (${hit.audioBytes.size}B, ${hit.durationMs}ms)")
            durationsByKey[cacheKey] = hit.durationMs
            cacheManager.index.recordRead(
                provider = TtsCacheProvider.FISH_API,
                cacheKey = cacheKey,
                playbackContext = currentPlaybackContext,
                voice = currentVoiceDisplay,
                model = params.model.id,
                settingsFingerprint = fishSettingsFingerprint(params),
                settingsSummary = fishSettingsSummary(params),
                bytes = hit.audioBytes.size.toLong(),
                durationMs = hit.durationMs,
                partIndex = planItem.planIndex,
                totalParts = plannedChunks.size
            )
            if (activeSessionFingerprint == sessionFingerprint) {
                memoryBuffer.put(cacheKey, planItem.planIndex, hit, currentPlanCursor)
            }
            return hit
        }
        if (showUiProgress) {
            startElapsedBufferingTicker(params.model, playGen, currentPlayGen)
        }
        return try {
            fetchChunkSingleFlight(planItem, cacheKey, apiKey, params, sessionFingerprint).await()
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            val fishErr = (err as? FishApiException)
                ?: FishApiException("Fish Audio generation failed. Tap Play to try again or switch engine.", cause = err)
            if (activeSessionFingerprint == sessionFingerprint) {
                failedChunkErrors[cacheKey] = fishErr
            }
            throw fishErr
        } finally {
            synchronized(sessionStateLock) {
                if (activePlayGen.get() == playGen) {
                    elapsedTickerJob?.cancel()
                    elapsedTickerJob = null
                }
            }
        }
    }

    /**
     * Bounded rolling lookahead (4 chunks ahead, max 2 concurrent requests).
     * Halts immediately on any error and records the failed chunk key so playback
     * will not blindly re-POST when reaching it.
     */
    private fun ensureLookaheadPrefetchRunning(
        apiKey: String,
        params: FishRequestParams,
        sessionFingerprint: String,
        playGen: Int,
        currentPlayGen: () -> Int
    ) {
        if (prefetchHaltedOnError.get()) return
        synchronized(sessionStateLock) {
            if (!isGenCurrent(playGen, currentPlayGen)) return
            if (prefetchJob?.isActive == true && activeSessionFingerprint == sessionFingerprint) return
            prefetchJob = scope.launch(Dispatchers.IO) {
                while (isActive && isGenCurrent(playGen, currentPlayGen) &&
                    activeSessionFingerprint == sessionFingerprint &&
                    !prefetchHaltedOnError.get()
                ) {
                    val baseIdx = currentPlanCursor
                    val range = FishApiChunkPlanner.initialPrefetchRange(baseIdx, plannedChunks.size, LOOKAHEAD_CHUNKS)
                    var launchedAny = false

                    for (idx in (baseIdx + 1)..range.last) {
                        if (!isActive || !isGenCurrent(playGen, currentPlayGen) || prefetchHaltedOnError.get()) {
                            return@launch
                        }
                        val item = plannedChunks.getOrNull(idx) ?: break
                        val key = chunkCacheKeys.getOrNull(idx) ?: break

                        if (failedChunkErrors.containsKey(key)) {
                            prefetchHaltedOnError.set(true)
                            return@launch
                        }
                        if (memoryBuffer.get(key) != null) continue
                        val diskMeta = diskCache.peekMeta(key, params.format)
                        if (diskMeta != null) {
                            durationsByKey[key] = diskMeta.durationMs
                            updateBufferedTelemetry(currentPlanCursor)
                            continue
                        }
                        if (inFlightChunks.containsKey(key)) continue
                        if (inFlightChunks.size() >= MAX_CONCURRENT_REQUESTS) break

                        launchedAny = true
                        val deferred = fetchChunkSingleFlight(item, key, apiKey, params, sessionFingerprint)
                        launch {
                            try {
                                deferred.await()
                                updateBufferedTelemetry(currentPlanCursor)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (err: Throwable) {
                                val fishErr = (err as? FishApiException)
                                    ?: FishApiException(
                                        "Fish Audio generation failed. Tap Play to try again or switch engine.",
                                        cause = err
                                    )
                                if (activeSessionFingerprint == sessionFingerprint) {
                                    failedChunkErrors[key] = fishErr
                                }
                                prefetchHaltedOnError.set(true)
                                AppLogger.w("FishApiTTS", "Lookahead halted at chunk #$idx: ${fishErr.userMessage}")
                            }
                        }
                    }
                    delay(if (launchedAny) 150L else 350L)
                }
            }
        }
    }

    private fun fetchChunkSingleFlight(
        planItem: FishPlannedChunk,
        cacheKey: String,
        apiKey: String,
        params: FishRequestParams,
        sessionFingerprint: String
    ): Deferred<FishCachedChunk> {
        memoryBuffer.get(cacheKey)?.let { return CompletableDeferred(it) }
        return inFlightChunks.getOrStart(cacheKey, scope) {
            concurrencySemaphore.withPermit {
                diskCache.get(cacheKey, params.format)?.let { hit ->
                    durationsByKey[cacheKey] = hit.durationMs
                    if (activeSessionFingerprint == sessionFingerprint) {
                        memoryBuffer.put(cacheKey, planItem.planIndex, hit, currentPlanCursor)
                    }
                    return@withPermit hit
                }
                val audioBytes = FishApiClient.synthesizeChunk(
                    apiKey = apiKey,
                    text = planItem.text,
                    params = params
                )
                val decoded = PcmAudioPipeline.decodeAudioToPcm(audioBytes, params.format)
                    ?: throw FishApiException(
                        if (params.format == "opus") {
                            "Could not decode Opus audio on this device. Switch format to MP3 in Fish API settings or switch engine."
                        } else {
                            "Could not decode Fish Audio response."
                        }
                    )
                val durationMs = FishApiProtocol.computePcmDurationMs(
                    sampleCount = decoded.samples.size,
                    sampleRate = decoded.sampleRate,
                    channelCount = decoded.channelCount
                )
                if (durationMs <= 0L) {
                    throw FishApiException("Fish Audio returned empty audio duration.")
                }
                val entry = FishCachedChunk(
                    format = params.format,
                    durationMs = durationMs,
                    audioBytes = audioBytes
                )
                val writtenBytes = diskCache.put(cacheKey, entry)
                cacheManager.index.recordWrite(
                    provider = TtsCacheProvider.FISH_API,
                    cacheKey = cacheKey,
                    playbackContext = currentPlaybackContext,
                    voice = currentVoiceDisplay,
                    model = params.model.id,
                    settingsFingerprint = fishSettingsFingerprint(params),
                    settingsSummary = fishSettingsSummary(params),
                    bytes = writtenBytes.takeIf { it > 0L } ?: audioBytes.size.toLong(),
                    durationMs = durationMs,
                    partIndex = planItem.planIndex,
                    totalParts = plannedChunks.size
                )
                durationsByKey[cacheKey] = durationMs
                if (activeSessionFingerprint == sessionFingerprint) {
                    memoryBuffer.put(cacheKey, planItem.planIndex, entry, currentPlanCursor)
                }
                entry
            }
        }
    }

    private fun fishSettingsFingerprint(params: FishRequestParams): String =
        listOf(
            params.format, params.effectiveBitrate.toString(), params.effectiveLatency,
            params.effectiveTemperatureKey, params.effectiveTopPKey, params.effectiveChunkLengthKey,
            params.normalize.toString(), params.language, params.maxNewTokens.toString(),
            params.repetitionPenalty.toString(), params.minChunkLength.toString(),
            params.conditionOnPreviousChunks.toString(), params.earlyStopThreshold.toString()
        ).joinToString("|")

    private fun fishSettingsSummary(params: FishRequestParams): String {
        val br = if (params.format == "mp3") "${params.effectiveBitrate}k"
        else if (params.effectiveBitrate > 0) "${params.effectiveBitrate / 1000}k" else "auto"
        return "${params.format.uppercase()} $br"
    }

    private fun startElapsedBufferingTicker(
        model: FishApiModelOption,
        playGen: Int,
        currentPlayGen: () -> Int
    ) {
        synchronized(sessionStateLock) {
            if (!isGenCurrent(playGen, currentPlayGen)) return
            elapsedTickerJob?.cancel()
            val startedMs = System.currentTimeMillis()
            elapsedTickerJob = scope.launch(Dispatchers.Main.immediate) {
                while (isActive && isGenCurrent(playGen, currentPlayGen)) {
                    val sec = ((System.currentTimeMillis() - startedMs) / 1000L).toInt()
                    val note = when {
                        sec < 4 -> "Generating with Fish API (${model.id})…"
                        model.isFreeTier -> "Generating with Fish API (${model.id}) · ${sec}s (free tier may queue 15–35s)"
                        else -> "Generating with Fish API (${model.id}) · ${sec}s"
                    }
                    onStateUpdate {
                        it.copy(
                            isBuffering = true,
                            bufferingNote = note,
                            statusNote = null,
                            showFishApiFallbackActions = false
                        )
                    }
                    delay(1000L)
                }
            }
        }
    }

    private fun updateBufferedTelemetry(planCursor: Int) {
        var readyCount = 0
        var readyMs = 0L
        val winEnd = (planCursor + LOOKAHEAD_CHUNKS).coerceAtMost(plannedChunks.lastIndex)
        for (idx in (planCursor + 1)..winEnd) {
            val key = chunkCacheKeys.getOrNull(idx) ?: continue
            val dur = durationsByKey[key] ?: continue
            readyCount++
            readyMs += dur
        }
        val target = (winEnd - planCursor).coerceAtLeast(0)
        val sec = (readyMs / 1000L).toInt()
        onStateUpdate {
            it.copy(
                bufferedAhead = readyCount,
                bufferedTarget = target,
                bufferedAheadSeconds = sec,
                bufferedPagesAhead = sec / 60f
            )
        }
    }

    private fun buildParamsOrNull(settings: ReaderThemeSettings): FishRequestParams? {
        val model = FishApiModelOption.fromIdOrNull(settings.ttsFishApiModel) ?: return null
        val effectiveFormat = FishApiProtocol.resolveEffectiveFormat(
            settings.ttsFishApiFormat,
            Build.VERSION.SDK_INT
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

    private fun buildSessionFingerprint(params: FishRequestParams, keys: List<String>): String {
        return buildString {
            append(params.model.id).append('|')
            append(params.referenceId).append('|')
            append(params.format).append('|')
            append(params.effectiveBitrate).append('|')
            append(params.effectiveLatency).append('|')
            append(params.effectiveTemperatureKey).append('|')
            append(params.effectiveTopPKey).append('|')
            append(params.effectiveChunkLengthKey).append('|')
            append(keys.joinToString(","))
        }
    }

    private fun validateRuntimeConfig(
        config: FishApiServerConfig,
        params: FishRequestParams
    ): String? {
        val cleanKey = FishApiProtocol.sanitizeApiKey(config.apiKey)
        FishApiProtocol.validateApiKey(cleanKey)?.let { return it }
        if (params.referenceId.isNotEmpty()) {
            FishApiProtocol.validateReferenceId(params.referenceId)?.let { return it }
        }
        return null
    }

    companion object {
        const val MAX_CONCURRENT_REQUESTS = 2
        const val LOOKAHEAD_CHUNKS = 4
        const val MAX_MEMORY_CHUNKS = 8
    }
}
