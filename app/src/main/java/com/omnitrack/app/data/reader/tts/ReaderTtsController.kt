package com.omnitrack.app.data.reader.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.util.AppLogger
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class ReaderTtsUiState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val bufferedAhead: Int = 0,
    val currentSegment: TtsSegment? = null,
    val activeWordStartInBlock: Int = -1,
    val activeWordEndInBlock: Int = -1,
    val sleepTimerRemainingSec: Int = 0,
    val statusNote: String? = null,
    val previewVoiceShortName: String? = null,
    val isPreviewLoading: Boolean = false
)

private data class DecodedEdgeChunk(
    val pcm: ShortArray,
    val sampleRate: Int,
    val channelCount: Int,
    val wordTimings: List<TtsWordTiming>,
    val leadingTrimmedMs: Long
)

/**
 * Unified Read Aloud controller orchestrating both Built-in Zero-Delay Edge-TTS
 * (rolling 4-chunk RAM lookahead buffer + dead-air silence trimming + continuous `AudioTrack`)
 * and Android System TTS, with shared Character Filters, live word/sentence highlight,
 * Sleep Timer, AudioFocus toggle, WakeLock, and swipe-to-pause/resume.
 */
class ReaderTtsController(
    context: Context,
    private val onChapterFinished: () -> Unit
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(ReaderTtsUiState())
    val uiState: StateFlow<ReaderTtsUiState> = _uiState.asStateFlow()

    private var segments: List<TtsSegment> = emptyList()
    private var currentBlocks: List<EpubBlock> = emptyList()
    private var currentReplaceRules: List<CompiledReplaceRule> = emptyList()
    private var currentTtsFilters: List<CompiledReplaceRule> = emptyList()
    private var settings: ReaderThemeSettings = ReaderThemeSettings()

    private var currentSegIndex = 0
    private val generation = AtomicInteger(0)
    private val pausedFlag = AtomicBoolean(false)
    private var pausedBySwipe = false
    private var wasPlayingBeforeSwipe = false
    private var isScrollScrubbing = false
    private var wasPlayingBeforeScrub = false
    private var scrubStartSegIndex = 0

    // Edge-TTS zero-gap pipeline (4-way parallel deduplicated 6-chunk lookahead)
    private val pcmPlayer = PcmAudioPlayer()
    private val edgeChunkCache = ConcurrentHashMap<Int, DecodedEdgeChunk>()
    private val inFlightChunks = ConcurrentHashMap<Int, Deferred<DecodedEdgeChunk?>>()
    private val prefetchSemaphore = Semaphore(6)
    private var edgePlaybackJob: Job? = null
    private var edgePrefetchJob: Job? = null
    private var previewJob: Job? = null
    private val previewGeneration = AtomicInteger(0)

    // Android System TTS pipeline
    private var systemTts: TextToSpeech? = null
    @Volatile
    private var systemTtsReady = false
    private var systemTtsInitRequested = false
    private var pendingSystemSpeakAfterInit = false
    private var systemNextJob: Job? = null
    private var systemWordSearchCursor = 0

    // AudioFocus, WakeLock & Sleep Timer
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var sleepTimerJob: Job? = null

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (_uiState.value.isPlaying && !settings.ttsDisableAudioFocus) {
                    pauseInternal(releaseFocus = false)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                pcmPlayer.setVolume((settings.ttsVolume / 15f) * 0.3f)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                pcmPlayer.setVolume(settings.ttsVolume / 15f)
            }
        }
    }

    fun startFromBlock(
        blocks: List<EpubBlock>,
        startBlockIndex: Int,
        initialSettings: ReaderThemeSettings,
        replaceRules: List<CompiledReplaceRule>,
        ttsFilters: List<CompiledReplaceRule>
    ) {
        currentBlocks = blocks
        currentReplaceRules = replaceRules
        currentTtsFilters = ttsFilters
        settings = initialSettings
        val mode = TtsDivideMode.fromKey(settings.ttsDivideBy)
        segments = ReaderTtsSegmenter.buildSegments(blocks, mode, replaceRules, ttsFilters)
        if (segments.isEmpty()) {
            _uiState.value = ReaderTtsUiState(isActive = false, statusNote = "Nothing to read in this chapter")
            return
        }
        currentSegIndex = ReaderTtsSegmenter.findSegmentForBlock(segments, startBlockIndex)
        pcmPlayer.setVolume(settings.ttsVolume / 15f)
        pausedFlag.set(false)
        pausedBySwipe = false
        AppLogger.d("ReaderTTS", "startFromBlock engine=${settings.ttsEngine} voice=${settings.ttsEdgeVoiceName} block=$startBlockIndex seg=$currentSegIndex/${segments.size}")
        startSleepTimerIfConfigured()
        beginPlaybackAtCurrentSegment()
    }

    fun updateChapterBlocks(
        blocks: List<EpubBlock>,
        startBlockIndex: Int,
        replaceRules: List<CompiledReplaceRule>,
        ttsFilters: List<CompiledReplaceRule>,
        autoContinueIfActive: Boolean
    ) {
        currentBlocks = blocks
        currentReplaceRules = replaceRules
        currentTtsFilters = ttsFilters
        val mode = TtsDivideMode.fromKey(settings.ttsDivideBy)
        val built = ReaderTtsSegmenter.buildSegments(blocks, mode, replaceRules, ttsFilters)
        segments = built
        clearEdgeBuffers()
        if (autoContinueIfActive && _uiState.value.isActive && built.isNotEmpty()) {
            currentSegIndex = ReaderTtsSegmenter.findSegmentForBlock(built, startBlockIndex)
            pausedFlag.set(false)
            beginPlaybackAtCurrentSegment()
        }
    }

    fun updateSettings(nextSettings: ReaderThemeSettings) {
        val prev = settings
        settings = nextSettings
        pcmPlayer.setVolume(nextSettings.ttsVolume / 15f)

        if (!_uiState.value.isActive) return

        val engineChanged = prev.ttsEngine != nextSettings.ttsEngine
        val voiceChanged = prev.ttsEdgeVoiceName != nextSettings.ttsEdgeVoiceName
        val prosodyChanged = prev.ttsSpeed != nextSettings.ttsSpeed || prev.ttsPitch != nextSettings.ttsPitch
        val divideChanged = prev.ttsDivideBy != nextSettings.ttsDivideBy
        val timerChanged = prev.ttsSleepTimerMinutes != nextSettings.ttsSleepTimerMinutes

        if (timerChanged) startSleepTimerIfConfigured()

        if (divideChanged) {
            val anchorBlock = _uiState.value.currentSegment?.blockIndex ?: 0
            segments = ReaderTtsSegmenter.buildSegments(
                currentBlocks,
                TtsDivideMode.fromKey(nextSettings.ttsDivideBy),
                currentReplaceRules,
                currentTtsFilters
            )
            currentSegIndex = ReaderTtsSegmenter.findSegmentForBlock(segments, anchorBlock)
            clearEdgeBuffers()
            if (_uiState.value.isPlaying) beginPlaybackAtCurrentSegment()
            return
        }

        if (engineChanged) {
            stopActiveEngineOnly()
            clearEdgeBuffers()
            if (_uiState.value.isPlaying) beginPlaybackAtCurrentSegment()
            return
        }

        if (nextSettings.ttsEngine == "EDGE" && (voiceChanged || prosodyChanged)) {
            clearEdgeBuffers()
            if (_uiState.value.isPlaying) {
                beginPlaybackAtCurrentSegment()
            }
        } else if (nextSettings.ttsEngine == "SYSTEM" && prosodyChanged) {
            applySystemTtsProsody()
        }
    }

    fun playOrPause() {
        if (!_uiState.value.isActive) return
        if (_uiState.value.isPlaying) {
            pause()
        } else {
            AppLogger.d("ReaderTTS", "resume at seg=$currentSegIndex")
            resumeInternal()
        }
    }

    fun pause() {
        if (!_uiState.value.isActive || !_uiState.value.isPlaying) return
        AppLogger.d("ReaderTTS", "pause at seg=$currentSegIndex")
        pauseInternal(releaseFocus = true)
    }

    fun pauseForSwipe() {
        if (!_uiState.value.isActive || !settings.ttsSwipePauseResume || pausedBySwipe) return
        wasPlayingBeforeSwipe = _uiState.value.isPlaying
        if (wasPlayingBeforeSwipe) {
            pausedBySwipe = true
            pauseInternal(releaseFocus = false)
        }
    }

    fun resumeAfterSwipe(firstVisibleBlockIndex: Int) {
        if (!pausedBySwipe) return
        pausedBySwipe = false
        if (!wasPlayingBeforeSwipe || !_uiState.value.isActive) return
        val targetSeg = ReaderTtsSegmenter.findSegmentForBlock(segments, firstVisibleBlockIndex)
        if (targetSeg != currentSegIndex) {
            currentSegIndex = targetSeg
            pausedFlag.set(false)
            beginPlaybackAtCurrentSegment()
        } else {
            resumeInternal()
        }
    }

    fun nextSentence() {
        if (!_uiState.value.isActive || segments.isEmpty()) return
        AppLogger.d("ReaderTTS", "nextSentence from seg=$currentSegIndex")
        if (currentSegIndex < segments.lastIndex) {
            currentSegIndex++
            pausedFlag.set(false)
            beginPlaybackAtCurrentSegment()
        } else {
            onChapterFinished()
        }
    }

    fun prevSentence() {
        if (!_uiState.value.isActive || segments.isEmpty()) return
        currentSegIndex = (currentSegIndex - 1).coerceAtLeast(0)
        AppLogger.d("ReaderTTS", "prevSentence to seg=$currentSegIndex")
        pausedFlag.set(false)
        beginPlaybackAtCurrentSegment()
    }

    fun nextPage(lastVisibleBlockIndex: Int) {
        if (!_uiState.value.isActive || segments.isEmpty()) return
        val target = ReaderTtsSegmenter.findNextPageSegmentIndex(segments, lastVisibleBlockIndex, currentSegIndex)
        AppLogger.d("ReaderTTS", "nextPage to seg=$target (lastVisBlk=$lastVisibleBlockIndex)")
        currentSegIndex = target
        pausedFlag.set(false)
        beginPlaybackAtCurrentSegment()
    }

    fun prevPage(firstVisibleBlockIndex: Int) {
        if (!_uiState.value.isActive || segments.isEmpty()) return
        val target = ReaderTtsSegmenter.findPrevPageSegmentIndex(segments, firstVisibleBlockIndex, currentSegIndex)
        AppLogger.d("ReaderTTS", "prevPage to seg=$target (firstVisBlk=$firstVisibleBlockIndex)")
        currentSegIndex = target
        pausedFlag.set(false)
        beginPlaybackAtCurrentSegment()
    }

    fun seekToBlock(blockIndex: Int) {
        if (!_uiState.value.isActive || segments.isEmpty()) return
        currentSegIndex = ReaderTtsSegmenter.findSegmentForBlock(segments, blockIndex)
        pausedFlag.set(false)
        beginPlaybackAtCurrentSegment()
    }

    fun beginScrollScrub() {
        if (!_uiState.value.isActive || isScrollScrubbing) return
        isScrollScrubbing = true
        wasPlayingBeforeScrub = _uiState.value.isPlaying
        scrubStartSegIndex = currentSegIndex
        if (wasPlayingBeforeScrub) {
            pauseInternal(releaseFocus = false)
        }
    }

    fun updateScrollScrubTarget(targetBlockIndex: Int, blockFraction: Float) {
        if (!_uiState.value.isActive || segments.isEmpty()) return
        val matchingIndices = ArrayList<Int>()
        for (i in segments.indices) {
            if (segments[i].blockIndex == targetBlockIndex) matchingIndices.add(i)
        }
        val resolvedSeg = if (matchingIndices.isNotEmpty()) {
            val maxEnd = matchingIndices.maxOf { segments[it].endOffsetInBlock }.coerceAtLeast(1)
            val targetChar = blockFraction.coerceIn(0f, 0.999f) * maxEnd
            matchingIndices.firstOrNull { idx ->
                val seg = segments[idx]
                targetChar >= seg.startOffsetInBlock && targetChar < seg.endOffsetInBlock
            } ?: matchingIndices.minByOrNull { idx ->
                val seg = segments[idx]
                val mid = (seg.startOffsetInBlock + seg.endOffsetInBlock) * 0.5f
                kotlin.math.abs(mid - targetChar)
            } ?: matchingIndices.first()
        } else {
            ReaderTtsSegmenter.findSegmentForBlock(segments, targetBlockIndex)
        }
        if (resolvedSeg != currentSegIndex) {
            currentSegIndex = resolvedSeg
            _uiState.value = _uiState.value.copy(
                currentSegment = segments[currentSegIndex],
                activeWordStartInBlock = -1,
                activeWordEndInBlock = -1,
                isBuffering = false
            )
        }
    }

    fun updateScrubTargetAtChar(blockIndex: Int, charOffset: Int): Boolean {
        if (!_uiState.value.isActive || segments.isEmpty()) return false
        val matchingIndices = ArrayList<Int>()
        for (i in segments.indices) {
            if (segments[i].blockIndex == blockIndex) matchingIndices.add(i)
        }
        val resolvedSeg = if (matchingIndices.isNotEmpty()) {
            matchingIndices.firstOrNull { idx ->
                val seg = segments[idx]
                charOffset >= seg.startOffsetInBlock && charOffset < seg.endOffsetInBlock
            } ?: matchingIndices.minByOrNull { idx ->
                val seg = segments[idx]
                when {
                    charOffset < seg.startOffsetInBlock -> seg.startOffsetInBlock - charOffset
                    charOffset >= seg.endOffsetInBlock -> charOffset - (seg.endOffsetInBlock - 1)
                    else -> 0
                }
            } ?: matchingIndices.first()
        } else {
            ReaderTtsSegmenter.findSegmentForBlock(segments, blockIndex)
        }
        if (resolvedSeg != currentSegIndex) {
            currentSegIndex = resolvedSeg
            _uiState.value = _uiState.value.copy(
                currentSegment = segments[currentSegIndex],
                activeWordStartInBlock = -1,
                activeWordEndInBlock = -1,
                isBuffering = false
            )
            return true
        }
        return false
    }

    fun commitScrollScrub() {
        if (!isScrollScrubbing) return
        isScrollScrubbing = false
        if (!_uiState.value.isActive) return
        if (currentSegIndex != scrubStartSegIndex) {
            AppLogger.d("ReaderTTS", "scrollScrub commit seg=$scrubStartSegIndex -> $currentSegIndex")
            pausedFlag.set(false)
            beginPlaybackAtCurrentSegment()
        } else if (wasPlayingBeforeScrub) {
            resumeInternal()
        }
    }

    fun stop() {
        AppLogger.d("ReaderTTS", "stop at seg=$currentSegIndex")
        generation.incrementAndGet()
        stopPreview()
        stopActiveEngineOnly()
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        releaseAudioFocus()
        releaseWakeLock()
        clearEdgeBuffers()
        pausedFlag.set(false)
        pausedBySwipe = false
        isScrollScrubbing = false
        wasPlayingBeforeScrub = false
        _uiState.value = ReaderTtsUiState(isActive = false)
    }

    private fun clearEdgeBuffers() {
        inFlightChunks.values.forEach { it.cancel() }
        inFlightChunks.clear()
        edgeChunkCache.clear()
    }

    fun stopPreview() {
        previewGeneration.incrementAndGet()
        previewJob?.cancel()
        previewJob = null
        if (_uiState.value.previewVoiceShortName != null || _uiState.value.isPreviewLoading) {
            _uiState.value = _uiState.value.copy(
                previewVoiceShortName = null,
                isPreviewLoading = false
            )
        }
    }

    fun previewEdgeVoice(voiceShortName: String) {
        if (_uiState.value.previewVoiceShortName == voiceShortName) {
            stopPreview()
            return
        }
        previewJob?.cancel()
        val myPreviewGen = previewGeneration.incrementAndGet()
        if (_uiState.value.isPlaying) {
            pauseInternal(releaseFocus = false)
        }
        requestAudioFocusIfNeeded()
        _uiState.value = _uiState.value.copy(
            previewVoiceShortName = voiceShortName,
            isPreviewLoading = true
        )
        AppLogger.d("ReaderTTS", "preview start voice=$voiceShortName")
        previewJob = scope.launch(Dispatchers.IO) {
            var previewPlayer: PcmAudioPlayer? = null
            try {
                val res = EdgeTtsClient.synthesize(
                    text = "Hello! This is a voice preview for OmniTrack Read Aloud.",
                    voiceShortName = voiceShortName,
                    speedInt = settings.ttsSpeed,
                    pitchInt = settings.ttsPitch
                )
                val decoded = PcmAudioPipeline.decodeMp3ToPcm(res.mp3Bytes)
                    ?: throw IllegalStateException("Could not decode preview audio")
                val trimmed = PcmAudioPipeline.trimSilencePcm(decoded.samples, decoded.sampleRate)
                if (!isActive || previewGeneration.get() != myPreviewGen) return@launch
                withContext(Dispatchers.Main.immediate) {
                    if (previewGeneration.get() == myPreviewGen) {
                        _uiState.value = _uiState.value.copy(isPreviewLoading = false)
                    }
                }
                previewPlayer = PcmAudioPlayer()
                val volume = if (settings.ttsVolume > 0) settings.ttsVolume / 15f else 0.5f
                previewPlayer.setVolume(volume)
                previewPlayer.writeChunkAndTrackWords(
                    pcm = trimmed.samples,
                    sampleRate = decoded.sampleRate,
                    channelCount = decoded.channelCount,
                    wordTimings = emptyList(),
                    leadingTrimmedMs = 0L,
                    speakingIntervalMs = 0,
                    onWordActive = {},
                    isPaused = { false },
                    isCancelled = { !isActive || previewGeneration.get() != myPreviewGen },
                    waitForDrain = true
                )
                AppLogger.d("ReaderTTS", "preview finished voice=$voiceShortName")
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                AppLogger.w("ReaderTTS", "preview failed voice=$voiceShortName: ${err.message}")
                withContext(Dispatchers.Main.immediate) {
                    if (previewGeneration.get() == myPreviewGen) {
                        Toast.makeText(appContext, "Voice preview failed — try again", Toast.LENGTH_SHORT).show()
                    }
                }
            } finally {
                runCatching { previewPlayer?.release() }
                if (previewGeneration.get() == myPreviewGen) {
                    _uiState.value = _uiState.value.copy(
                        previewVoiceShortName = null,
                        isPreviewLoading = false
                    )
                }
            }
        }
    }

    fun release() {
        stop()
        runCatching { pcmPlayer.release() }
        runCatching {
            systemTts?.stop()
            systemTts?.shutdown()
        }
        systemTts = null
        scope.cancel()
    }

    private fun pauseInternal(releaseFocus: Boolean) {
        pausedFlag.set(true)
        if (settings.ttsEngine == "SYSTEM") {
            systemNextJob?.cancel()
            runCatching { systemTts?.stop() }
        } else {
            pcmPlayer.pause()
        }
        if (releaseFocus) releaseAudioFocus()
        releaseWakeLock()
        _uiState.value = _uiState.value.copy(isPlaying = false, isBuffering = false)
    }

    private fun resumeInternal() {
        stopPreview()
        pausedFlag.set(false)
        requestAudioFocusIfNeeded()
        acquireWakeLock()
        if (settings.ttsEngine == "SYSTEM") {
            beginSystemPlaybackAtCurrentSegment()
        } else if (edgePlaybackJob?.isActive == true) {
            pcmPlayer.resume()
            _uiState.value = _uiState.value.copy(isPlaying = true)
        } else {
            beginPlaybackAtCurrentSegment()
        }
    }

    private fun stopActiveEngineOnly() {
        edgePlaybackJob?.cancel()
        edgePlaybackJob = null
        edgePrefetchJob?.cancel()
        edgePrefetchJob = null
        inFlightChunks.values.forEach { it.cancel() }
        inFlightChunks.clear()
        systemNextJob?.cancel()
        systemNextJob = null
        pcmPlayer.flush()
        runCatching { systemTts?.stop() }
    }

    private fun beginPlaybackAtCurrentSegment() {
        val gen = generation.incrementAndGet()
        stopActiveEngineOnly()
        if (segments.isEmpty()) return
        currentSegIndex = currentSegIndex.coerceIn(0, segments.lastIndex)
        requestAudioFocusIfNeeded()
        acquireWakeLock()

        val seg = segments[currentSegIndex]
        _uiState.value = _uiState.value.copy(
            isActive = true,
            isPlaying = true,
            isBuffering = settings.ttsEngine == "EDGE",
            currentSegment = seg,
            activeWordStartInBlock = -1,
            activeWordEndInBlock = -1,
            statusNote = null
        )

        if (settings.ttsEngine == "SYSTEM") {
            beginSystemPlaybackAtCurrentSegment()
        } else {
            beginEdgePlayback(gen)
        }
    }

    private fun computePrefetchWindowEnd(playIdx: Int): Int {
        if (segments.isEmpty()) return 0
        val minEnd = (playIdx + 6).coerceAtMost(segments.lastIndex)
        val maxEnd = (playIdx + 18).coerceAtMost(segments.lastIndex)
        var end = minEnd
        var chars = 0
        for (i in (playIdx + 1)..maxEnd) {
            chars += segments[i].speakText.length
            if (i >= minEnd && chars >= 1800) {
                end = i
                break
            }
            end = i
        }
        return end
    }

    private fun getOrStartChunkFetch(
        idx: Int,
        gen: Int,
        targetVoice: String,
        targetSpeed: Int,
        targetPitch: Int
    ): Deferred<DecodedEdgeChunk?> {
        edgeChunkCache[idx]?.let { return CompletableDeferred(it) }
        return inFlightChunks.computeIfAbsent(idx) {
            scope.async(Dispatchers.IO) {
                try {
                    prefetchSemaphore.withPermit {
                        if (generation.get() != gen) return@withPermit null
                        edgeChunkCache[idx]?.let { return@withPermit it }
                        val seg = segments.getOrNull(idx) ?: return@withPermit null
                        val t0 = System.currentTimeMillis()
                        val synth = runCatching {
                            EdgeTtsClient.synthesize(
                                text = seg.speakText,
                                voiceShortName = targetVoice,
                                speedInt = targetSpeed,
                                pitchInt = targetPitch
                            )
                        }.onFailure { err ->
                            AppLogger.w("ReaderTTS", "TTS chunk #$idx synth failed: ${err.message}")
                        }.getOrNull() ?: return@withPermit null
                        val synthMs = System.currentTimeMillis() - t0
                        val tDec = System.currentTimeMillis()
                        val decoded = PcmAudioPipeline.decodeMp3ToPcm(synth.mp3Bytes) ?: return@withPermit null
                        val trimmed = PcmAudioPipeline.trimSilencePcm(decoded.samples, decoded.sampleRate)
                        val decodeMs = System.currentTimeMillis() - tDec
                        if (generation.get() != gen) return@withPermit null
                        val chunk = DecodedEdgeChunk(
                            pcm = trimmed.samples,
                            sampleRate = decoded.sampleRate,
                            channelCount = decoded.channelCount,
                            wordTimings = synth.wordTimings,
                            leadingTrimmedMs = trimmed.leadingTrimmedMs
                        )
                        edgeChunkCache[idx] = chunk
                        val playIdx = currentSegIndex
                        val winEnd = computePrefetchWindowEnd(playIdx)
                        val aheadCount = ((playIdx + 1)..winEnd).count { edgeChunkCache.containsKey(it) }
                        _uiState.value = _uiState.value.copy(bufferedAhead = aheadCount)
                        AppLogger.d("ReaderTTS", "TTS chunk #$idx ready (synth=${synthMs}ms, decode=${decodeMs}ms, pcm=${trimmed.samples.size}, words=${synth.wordTimings.size}, ahead=$aheadCount/${(winEnd - playIdx).coerceAtLeast(1)})")
                        chunk
                    }
                } finally {
                    if (generation.get() == gen) inFlightChunks.remove(idx)
                }
            }
        }
    }

    private fun beginEdgePlayback(gen: Int) {
        val targetVoice = settings.ttsEdgeVoiceName
        val targetSpeed = settings.ttsSpeed
        val targetPitch = settings.ttsPitch

        // Producer: launch up to 6 parallel deduplicated fetches keeping at least 6 chunks / 1,800 chars buffered ahead
        edgePrefetchJob = scope.launch(Dispatchers.IO) {
            while (isActive && generation.get() == gen) {
                val playIdx = currentSegIndex
                edgeChunkCache.keys.forEach { k ->
                    if (k < playIdx - 4) edgeChunkCache.remove(k)
                }
                val windowEnd = computePrefetchWindowEnd(playIdx)
                for (i in playIdx..windowEnd) {
                    if (generation.get() != gen || !isActive) break
                    if (!edgeChunkCache.containsKey(i) && !inFlightChunks.containsKey(i)) {
                        getOrStartChunkFetch(i, gen, targetVoice, targetSpeed, targetPitch)
                    }
                }
                delay(80L)
            }
        }

        // Consumer: stream decoded PCM chunks continuously into ONE persistent AudioTrack
        edgePlaybackJob = scope.launch(Dispatchers.IO) {
            while (isActive && generation.get() == gen) {
                val idx = currentSegIndex
                val seg = segments.getOrNull(idx) ?: break
                var chunk = edgeChunkCache[idx]
                if (chunk != null) {
                    AppLogger.d("ReaderTTS", "TTS chunk #$idx cache HIT")
                } else {
                    AppLogger.d("ReaderTTS", "TTS chunk #$idx cache WAIT")
                    _uiState.value = _uiState.value.copy(
                        isBuffering = true,
                        currentSegment = seg,
                        activeWordStartInBlock = -1,
                        activeWordEndInBlock = -1
                    )
                    chunk = getOrStartChunkFetch(idx, gen, targetVoice, targetSpeed, targetPitch).await()
                    if (generation.get() != gen || !isActive) break
                    if (chunk == null) {
                        AppLogger.w("ReaderTTS", "TTS chunk #$idx unavailable — pausing")
                        _uiState.value = _uiState.value.copy(
                            isBuffering = false,
                            isPlaying = false,
                            statusNote = "Connection dropped — tap Play to retry or switch to Android System TTS"
                        )
                        releaseWakeLock()
                        break
                    }
                }

                if (generation.get() != gen || !isActive) break
                var wordCursor = 0
                val winEnd = computePrefetchWindowEnd(idx)
                val aheadCount = ((idx + 1)..winEnd).count { edgeChunkCache.containsKey(it) }
                _uiState.value = _uiState.value.copy(
                    isBuffering = false,
                    isPlaying = !pausedFlag.get(),
                    bufferedAhead = aheadCount,
                    currentSegment = seg,
                    activeWordStartInBlock = -1,
                    activeWordEndInBlock = -1,
                    statusNote = null
                )

                val ok = pcmPlayer.writeChunkAndTrackWords(
                    pcm = chunk.pcm,
                    sampleRate = chunk.sampleRate,
                    channelCount = chunk.channelCount,
                    wordTimings = chunk.wordTimings,
                    leadingTrimmedMs = chunk.leadingTrimmedMs,
                    speakingIntervalMs = settings.ttsSpeakingIntervalMs,
                    onWordActive = { timing ->
                        val range = ReaderTtsSegmenter.matchWordRangeInSegment(seg.displayText, timing.text, wordCursor)
                        if (range != null) {
                            wordCursor = (range.last + 1).coerceAtMost(seg.displayText.length)
                            _uiState.value = _uiState.value.copy(
                                activeWordStartInBlock = seg.startOffsetInBlock + range.first,
                                activeWordEndInBlock = seg.startOffsetInBlock + range.last + 1
                            )
                        }
                    },
                    isPaused = { pausedFlag.get() },
                    isCancelled = { !isActive || generation.get() != gen }
                )

                if (!ok || generation.get() != gen || !isActive) break
                edgeChunkCache.remove(idx)
                if (idx < segments.lastIndex) {
                    currentSegIndex = idx + 1
                } else {
                    scope.launch(Dispatchers.Main.immediate) { onChapterFinished() }
                    break
                }
            }
        }
    }

    private fun ensureSystemTtsInitialized() {
        if (systemTtsInitRequested) return
        systemTtsInitRequested = true
        systemTts = TextToSpeech(appContext) { status ->
            systemTtsReady = status == TextToSpeech.SUCCESS
            if (systemTtsReady) {
                systemTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        systemWordSearchCursor = 0
                    }

                    override fun onDone(utteranceId: String?) {
                        val parts = utteranceId?.split(':') ?: return
                        val gen = parts.getOrNull(1)?.toIntOrNull() ?: return
                        if (gen != generation.get() || pausedFlag.get()) return
                        systemNextJob?.cancel()
                        systemNextJob = scope.launch {
                            val gap = settings.ttsSpeakingIntervalMs.coerceIn(0, 2000).toLong()
                            if (gap > 0L) delay(gap)
                            if (gen != generation.get() || pausedFlag.get() || !_uiState.value.isActive) return@launch
                            if (currentSegIndex < segments.lastIndex) {
                                currentSegIndex++
                                beginSystemPlaybackAtCurrentSegment()
                            } else {
                                onChapterFinished()
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _uiState.value = _uiState.value.copy(isPlaying = false, statusNote = "System TTS error")
                    }

                    override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                        val seg = _uiState.value.currentSegment ?: return
                        val speak = seg.speakText
                        if (start in speak.indices && end in (start + 1)..speak.length) {
                            val word = speak.substring(start, end)
                            val matched = ReaderTtsSegmenter.matchWordRangeInSegment(seg.displayText, word, systemWordSearchCursor)
                            if (matched != null) {
                                systemWordSearchCursor = (matched.last + 1).coerceAtMost(seg.displayText.length)
                                _uiState.value = _uiState.value.copy(
                                    activeWordStartInBlock = seg.startOffsetInBlock + matched.first,
                                    activeWordEndInBlock = seg.startOffsetInBlock + matched.last + 1
                                )
                            }
                        }
                    }
                })
                applySystemTtsProsody()
                if (pendingSystemSpeakAfterInit && _uiState.value.isActive && !pausedFlag.get()) {
                    pendingSystemSpeakAfterInit = false
                    scope.launch { beginSystemPlaybackAtCurrentSegment() }
                }
            } else {
                _uiState.value = _uiState.value.copy(
                    isPlaying = false,
                    statusNote = "Android System TTS unavailable — check device TTS settings"
                )
            }
        }
    }

    private fun applySystemTtsProsody() {
        val tts = systemTts ?: return
        if (!systemTtsReady) return
        val rate = (settings.ttsSpeed.coerceIn(5, 35) / 10f).coerceIn(0.4f, 3.5f)
        val pitch = (0.5f + (settings.ttsPitch.coerceIn(0, 20) / 20f)).coerceIn(0.5f, 1.5f)
        tts.setSpeechRate(rate)
        tts.setPitch(pitch)
    }

    private fun beginSystemPlaybackAtCurrentSegment() {
        if (!systemTtsReady) {
            pendingSystemSpeakAfterInit = true
            ensureSystemTtsInitialized()
            _uiState.value = _uiState.value.copy(isBuffering = true, statusNote = "Starting System TTS…")
            return
        }
        val tts = systemTts ?: return
        val seg = segments.getOrNull(currentSegIndex) ?: return
        applySystemTtsProsody()
        val gen = generation.get()
        systemWordSearchCursor = 0
        _uiState.value = _uiState.value.copy(
            isActive = true,
            isPlaying = true,
            isBuffering = false,
            bufferedAhead = 0,
            currentSegment = seg,
            activeWordStartInBlock = -1,
            activeWordEndInBlock = -1,
            statusNote = null
        )
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, (settings.ttsVolume / 15f).coerceIn(0f, 1f))
        }
        AppLogger.d("ReaderTTS", "System TTS speak seg=${seg.index} (${seg.speakText.length} chars)")
        tts.speak(seg.speakText, TextToSpeech.QUEUE_FLUSH, params, "seg:$gen:${seg.index}")
    }

    private fun startSleepTimerIfConfigured() {
        sleepTimerJob?.cancel()
        val mins = settings.ttsSleepTimerMinutes
        if (mins <= 0) {
            _uiState.value = _uiState.value.copy(sleepTimerRemainingSec = 0)
            return
        }
        var remaining = mins * 60
        _uiState.value = _uiState.value.copy(sleepTimerRemainingSec = remaining)
        sleepTimerJob = scope.launch {
            while (remaining > 0 && isActive) {
                delay(1000L)
                if (_uiState.value.isPlaying) {
                    remaining--
                    _uiState.value = _uiState.value.copy(sleepTimerRemainingSec = remaining)
                }
            }
            if (remaining <= 0 && _uiState.value.isActive) {
                stop()
            }
        }
    }

    private fun requestAudioFocusIfNeeded() {
        if (settings.ttsDisableAudioFocus) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener(audioFocusListener)
                .build()
            focusRequest = req
            runCatching { audioManager.requestAudioFocus(req) }
        }
    }

    private fun releaseAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        }
        focusRequest = null
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock == null) {
                wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OmniTrack:ReadAloud")
                    .apply { setReferenceCounted(false) }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(4L * 60L * 60L * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }
}
