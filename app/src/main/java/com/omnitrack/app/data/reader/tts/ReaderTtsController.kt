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
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class ReaderTtsUiState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val bufferedAhead: Int = 0,
    val bufferedTarget: Int = 0,
    val bufferedAheadSeconds: Int = 0,
    val bufferedPagesAhead: Float = 0f,
    val currentSegment: TtsSegment? = null,
    val activeWordStartInBlock: Int = -1,
    val activeWordEndInBlock: Int = -1,
    val sleepTimerRemainingSec: Int = 0,
    val statusNote: String? = null,
    val bufferingNote: String? = null,
    val showModalFallbackActions: Boolean = false,
    val showFishApiFallbackActions: Boolean = false,
    val previewVoiceShortName: String? = null,
    val isPreviewLoading: Boolean = false
)

internal data class RawEdgeChunk(
    val mp3Bytes: ByteArray,
    val wordTimings: List<TtsWordTiming>,
    val estDurationSec: Float
)

private data class DecodedEdgeChunk(
    val pcm: ShortArray,
    val sampleRate: Int,
    val channelCount: Int,
    val wordTimings: List<TtsWordTiming>,
    val leadingTrimmedMs: Long
) {
    val byteSize: Long
        get() = pcm.size.toLong() * 2L
}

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
    @Volatile
    private var currentPlaybackContext: TtsPlaybackContext? = null

    @Volatile
    private var currentSegIndex = 0 // audibleSegIndex — updated ONLY by the 16ms timeline tracker (or explicit seek/start)
    @Volatile
    private var writerSegIndex = 0 // internal ring-buffer writer cursor (may lead audibleSegIndex by 0..1 chunk)
    private val timelineEntries = java.util.concurrent.CopyOnWriteArrayList<QueuedTtsTimelineEntry>()
    private val playbackGeneration = AtomicInteger(0)
    private val fetchGeneration = AtomicInteger(0)
    private val pausedFlag = AtomicBoolean(false)
    private var pausedBySwipe = false
    private var wasPlayingBeforeSwipe = false
    private var isScrollScrubbing = false
    private var wasPlayingBeforeScrub = false
    private var scrubStartSegIndex = 0

    // 3-Tier Edge-TTS cache: 6 MB RAM MP3 (~16 min) + 3 MB active PCM window + 50 MB Disk LRU (~2+ hrs)
    private val pcmPlayer = PcmAudioPlayer()
    private val modalDriverLazy = lazy {
        ModalTtsSessionDriver(
            appContext = appContext,
            scope = scope,
            pcmPlayer = pcmPlayer,
            timelineEntries = timelineEntries,
            isPaused = { pausedFlag.get() },
            onStateUpdate = { transform -> _uiState.value = transform(_uiState.value) },
            onSegmentActive = { segIdx -> currentSegIndex = segIdx },
            onChapterDone = { onChapterFinished() },
            onReleaseWakeLock = { releaseWakeLock() }
        )
    }
    private val fishApiDriverLazy = lazy {
        FishApiSessionDriver(
            appContext = appContext,
            scope = scope,
            pcmPlayer = pcmPlayer,
            timelineEntries = timelineEntries,
            isPaused = { pausedFlag.get() },
            onStateUpdate = { transform -> _uiState.value = transform(_uiState.value) },
            onSegmentActive = { segIdx -> currentSegIndex = segIdx },
            onChapterDone = { onChapterFinished() },
            onReleaseWakeLock = { releaseWakeLock() }
        )
    }
    private val modalDriver: ModalTtsSessionDriver by modalDriverLazy
    private val fishApiDriver: FishApiSessionDriver by fishApiDriverLazy
    private val cacheManager by lazy { TtsCacheManager.getInstance(appContext) }
    private val diskCache: TtsEdgeDiskCache get() = cacheManager.edgeCache
    private val edgeActiveOwnerId = "edge_${System.identityHashCode(this)}"
    private val edgeDeletionListener = TtsCacheDeletionListener { provider, deletedKeys ->
        if (provider != TtsCacheProvider.EDGE) return@TtsCacheDeletionListener
        // Purge matching RAM/in-flight entries even while Edge is playing;
        // active-session keys are blocked from deletion, so matches are
        // prefetched/previous-chapter chunks that must not replay from RAM.
        val deleted = deletedKeys.toSet()
        val matchingIdx = segments.indices.filter { idx ->
            TtsEdgeDiskCache.buildCacheKey(
                settings.ttsEdgeVoiceName, settings.ttsSpeed, settings.ttsPitch,
                segments[idx].speakText
            ) in deleted
        }
        matchingIdx.forEach { idx ->
            edgeMp3Cache.remove(idx)
            edgePcmCache.remove(idx)
            inFlightMp3.remove(idx)?.cancel()
            inFlightDecode.remove(idx)?.cancel()
        }
        if (matchingIdx.isEmpty() && (settings.ttsEngine != "EDGE" || !_uiState.value.isPlaying)) {
            // Deleted audio belongs to another chapter/settings variant whose
            // RAM indices cannot be mapped; safe to clear when not playing Edge.
            edgeMp3Cache.clear()
            edgePcmCache.clear()
        }
    }

    init {
        cacheManager.registerDeletionListener(edgeDeletionListener)
        ReaderTtsPlaybackService.bindController(this)
        ReaderTtsPlaybackService.observeControllerState(scope, appContext, _uiState, { currentPlaybackContext }, { settings })
    }

    private val edgeMp3Cache = ConcurrentHashMap<Int, RawEdgeChunk>()
    private val edgePcmCache = ConcurrentHashMap<Int, DecodedEdgeChunk>()
    private val inFlightMp3 = ConcurrentHashMap<Int, Deferred<RawEdgeChunk?>>()
    private val inFlightDecode = ConcurrentHashMap<Int, Deferred<DecodedEdgeChunk?>>()
    private val decodeSemaphore = Semaphore(1)
    private val circuitBreaker = EdgeTtsCircuitBreaker(normalWorkers = 2, failThreshold = 3, cooldownMs = 1_500L)
    private val lastWsLaunchMs = AtomicLong(0L)
    private val staggerMutex = Mutex()
    private val failedPlayHeadRetries = ConcurrentHashMap<Int, Int>()
    private var prosodyDebounceJob: Job? = null
    private var modalParamDebounceJob: Job? = null
    private var edgePlaybackJob: Job? = null
    private var edgePrefetchJob: Job? = null
    private var edgeTimelineJob: Job? = null
    private var previewJob: Job? = null
    private var idleCloseJob: Job? = null
    private val previewGeneration = AtomicInteger(0)

    // Android System TTS pipeline
    private var systemTts: TextToSpeech? = null
    @Volatile
    private var systemTtsReady = false
    private var systemTtsInitRequested = false
    private var pendingSystemSpeakAfterInit = false
    private var systemNextJob: Job? = null
    private var systemWordSearchCursor = 0
    private var lastAppliedSystemVoiceName: String? = null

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

    suspend fun isModalStartCached(
        blocks: List<EpubBlock>,
        startBlockIndex: Int,
        initialSettings: ReaderThemeSettings,
        replaceRules: List<CompiledReplaceRule>,
        ttsFilters: List<CompiledReplaceRule>
    ): Boolean = withContext(Dispatchers.IO) {
        modalDriver.isStartWindowCached(blocks, startBlockIndex, initialSettings, replaceRules, ttsFilters)
    }

    suspend fun isFishApiStartCached(
        blocks: List<EpubBlock>,
        startBlockIndex: Int,
        initialSettings: ReaderThemeSettings,
        replaceRules: List<CompiledReplaceRule>,
        ttsFilters: List<CompiledReplaceRule>
    ): Boolean = withContext(Dispatchers.IO) {
        fishApiDriver.isInitialRangeCached(blocks, startBlockIndex, initialSettings, replaceRules, ttsFilters)
    }

    suspend fun isExternalTtsStartCached(
        blocks: List<EpubBlock>,
        startBlockIndex: Int,
        initialSettings: ReaderThemeSettings,
        replaceRules: List<CompiledReplaceRule>,
        ttsFilters: List<CompiledReplaceRule>
    ): Boolean = when (initialSettings.ttsEngine) {
        "MODAL" -> isModalStartCached(blocks, startBlockIndex, initialSettings, replaceRules, ttsFilters)
        "FISH_API" -> isFishApiStartCached(blocks, startBlockIndex, initialSettings, replaceRules, ttsFilters)
        else -> true
    }

    fun setPlaybackContext(context: TtsPlaybackContext?) {
        currentPlaybackContext = context
    }

    fun startFromBlock(
        blocks: List<EpubBlock>,
        startBlockIndex: Int,
        initialSettings: ReaderThemeSettings,
        replaceRules: List<CompiledReplaceRule>,
        ttsFilters: List<CompiledReplaceRule>,
        fishGenerationConfirmed: Boolean = false,
        playbackContext: TtsPlaybackContext? = null
    ) {
        if (playbackContext != null) currentPlaybackContext = playbackContext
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
        val activeVoice = when (settings.ttsEngine) {
            "MODAL" -> settings.ttsModalVoiceName
            "FISH_API" -> "${settings.ttsFishApiModel}:${settings.ttsFishApiVoiceId.ifBlank { "default" }}"
            "SYSTEM" -> settings.ttsSystemVoiceName.ifBlank { "system-default" }
            else -> settings.ttsEdgeVoiceName
        }
        AppLogger.d("ReaderTTS", "startFromBlock engine=${settings.ttsEngine} voice=$activeVoice block=$startBlockIndex seg=$currentSegIndex/${segments.size}")
        startSleepTimerIfConfigured()
        beginPlaybackAtCurrentSegment(resetFetches = false, clearFishFailedErrors = true, fishGenerationConfirmed = fishGenerationConfirmed)
    }

    fun updateChapterBlocks(
        blocks: List<EpubBlock>,
        startBlockIndex: Int,
        replaceRules: List<CompiledReplaceRule>,
        ttsFilters: List<CompiledReplaceRule>,
        autoContinueIfActive: Boolean,
        playbackContext: TtsPlaybackContext? = null
    ) {
        // Only adopt the new chapter identity when TTS is actually advancing/
        // restarting into it; browsing another chapter while paused must not
        // relabel cache rows for the chapter TTS is still on.
        if (playbackContext != null && (autoContinueIfActive || _uiState.value.isPlaying)) {
            currentPlaybackContext = playbackContext
        }
        val unchangedWhileActive = !autoContinueIfActive &&
            _uiState.value.isActive &&
            blocks === currentBlocks &&
            replaceRules == currentReplaceRules &&
            ttsFilters == currentTtsFilters &&
            segments.isNotEmpty()
        if (unchangedWhileActive) return
        currentBlocks = blocks
        currentReplaceRules = replaceRules
        currentTtsFilters = ttsFilters
        val mode = TtsDivideMode.fromKey(settings.ttsDivideBy)
        val built = ReaderTtsSegmenter.buildSegments(blocks, mode, replaceRules, ttsFilters)
        segments = built
        clearEdgeBuffers()
        if (_uiState.value.isActive && built.isNotEmpty() && (autoContinueIfActive || _uiState.value.isPlaying || (_uiState.value.isBuffering && !pausedFlag.get()))) {
            currentSegIndex = if (autoContinueIfActive) {
                ReaderTtsSegmenter.findSegmentForBlock(built, startBlockIndex)
            } else {
                currentSegIndex.coerceIn(0, built.lastIndex)
            }
            if (settings.ttsEngine == "FISH_API") {
                val isFreeModel = FishApiModelOption.resolveOrDefault(settings.ttsFishApiModel).isFreeTier
                if (autoContinueIfActive && isFreeModel) {
                    pausedFlag.set(false)
                    beginPlaybackAtCurrentSegment(resetFetches = true, clearFishFailedErrors = false)
                } else {
                    val msg = if (autoContinueIfActive) {
                        "Next chapter ready — tap Play to generate with Fish API (${settings.ttsFishApiModel})"
                    } else {
                        "Chapter text updated — tap Play to regenerate"
                    }
                    pauseOrResumeFishIfCached(settings, msg)
                }
                return
            }
            pausedFlag.set(false)
            beginPlaybackAtCurrentSegment(resetFetches = true)
        } else {
            refreshBufferTelemetry(currentSegIndex)
        }
    }

    fun updateSettings(nextSettings: ReaderThemeSettings) {
        val prev = settings
        if (prev == nextSettings) return
        settings = nextSettings
        pcmPlayer.setVolume(nextSettings.ttsVolume / 15f)

        if (!_uiState.value.isActive) return

        val engineChanged = prev.ttsEngine != nextSettings.ttsEngine
        val voiceChanged = prev.ttsEdgeVoiceName != nextSettings.ttsEdgeVoiceName
        val modalVoiceChanged = prev.ttsModalVoiceName != nextSettings.ttsModalVoiceName
        val modalTuningChanged = prev.ttsModalBitrateKbps != nextSettings.ttsModalBitrateKbps ||
            prev.ttsModalTemperature != nextSettings.ttsModalTemperature ||
            prev.ttsModalTopP != nextSettings.ttsModalTopP ||
            prev.ttsModalMaxNewTokens != nextSettings.ttsModalMaxNewTokens
        val nextFishModel = FishApiModelOption.resolveOrDefault(nextSettings.ttsFishApiModel)
        val fishParamsChanged = prev.ttsFishApiModel != nextSettings.ttsFishApiModel ||
            prev.ttsFishApiVoiceId != nextSettings.ttsFishApiVoiceId ||
            prev.ttsFishApiFormat != nextSettings.ttsFishApiFormat ||
            prev.ttsFishApiOpusBitrate != nextSettings.ttsFishApiOpusBitrate ||
            prev.ttsFishApiMp3Bitrate != nextSettings.ttsFishApiMp3Bitrate ||
            prev.ttsFishApiNormalize != nextSettings.ttsFishApiNormalize ||
            prev.ttsFishApiLanguage != nextSettings.ttsFishApiLanguage ||
            prev.ttsFishApiMaxNewTokens != nextSettings.ttsFishApiMaxNewTokens ||
            prev.ttsFishApiRepetitionPenalty != nextSettings.ttsFishApiRepetitionPenalty ||
            prev.ttsFishApiMinChunkLength != nextSettings.ttsFishApiMinChunkLength ||
            prev.ttsFishApiConditionOnPreviousChunks != nextSettings.ttsFishApiConditionOnPreviousChunks ||
            prev.ttsFishApiEarlyStopThreshold != nextSettings.ttsFishApiEarlyStopThreshold ||
            (!nextFishModel.isFreeTier && prev.ttsFishApiLatency != nextSettings.ttsFishApiLatency) ||
            (!nextFishModel.isS3Family && (
                prev.ttsFishApiTemperature != nextSettings.ttsFishApiTemperature ||
                    prev.ttsFishApiTopP != nextSettings.ttsFishApiTopP ||
                    prev.ttsFishApiChunkLength != nextSettings.ttsFishApiChunkLength
                ))
        val prosodyChanged = prev.ttsSpeed != nextSettings.ttsSpeed || prev.ttsPitch != nextSettings.ttsPitch
        val systemVoiceChanged = prev.ttsSystemVoiceName != nextSettings.ttsSystemVoiceName
        val divideChanged = prev.ttsDivideBy != nextSettings.ttsDivideBy
        val timerChanged = prev.ttsSleepTimerMinutes != nextSettings.ttsSleepTimerMinutes

        if (timerChanged) startSleepTimerIfConfigured()

        if (divideChanged) {
            val wasActivePlayback = (_uiState.value.isPlaying || _uiState.value.isBuffering) && !pausedFlag.get()
            val anchorBlock = _uiState.value.currentSegment?.blockIndex ?: 0
            segments = ReaderTtsSegmenter.buildSegments(
                currentBlocks,
                TtsDivideMode.fromKey(nextSettings.ttsDivideBy),
                currentReplaceRules,
                currentTtsFilters
            )
            currentSegIndex = ReaderTtsSegmenter.findSegmentForBlock(segments, anchorBlock)
            if (nextSettings.ttsEngine == "FISH_API") {
                stopActiveEngineOnly(cancelAllFetches = true)
            }
            clearEdgeBuffers()
            if (wasActivePlayback) {
                if (nextSettings.ttsEngine == "FISH_API") {
                    pauseOrResumeFishIfCached(
                        nextSettings = nextSettings,
                        pauseMessage = "Chunk splitting changed — tap Play to regenerate"
                    )
                } else {
                    beginPlaybackAtCurrentSegment(resetFetches = true)
                }
            }
            return
        }

        if (engineChanged) {
            modalParamDebounceJob?.cancel()
            modalParamDebounceJob = null
            val wasActivePlayback = _uiState.value.isPlaying || _uiState.value.isBuffering
            stopActiveEngineOnly(cancelAllFetches = true)
            clearEdgeBuffers()
            if (nextSettings.ttsEngine != "MODAL" && nextSettings.ttsEngine != "FISH_API") {
                pcmPlayer.setPlaybackSpeedPitch(1f, 1f)
            }
            if (wasActivePlayback) {
                if (nextSettings.ttsEngine == "FISH_API") {
                    pauseOrResumeFishIfCached(
                        nextSettings = nextSettings,
                        pauseMessage = "Switched to Fish API — tap Play to start"
                    )
                } else {
                    beginPlaybackAtCurrentSegment(resetFetches = true)
                }
            }
            return
        }

        if (nextSettings.ttsEngine == "EDGE" && voiceChanged) {
            prosodyDebounceJob?.cancel()
            clearEdgeBuffers()
            if (_uiState.value.isPlaying) {
                beginPlaybackAtCurrentSegment(resetFetches = true)
            } else {
                refreshBufferTelemetry(currentSegIndex)
            }
        } else if (nextSettings.ttsEngine == "EDGE" && prosodyChanged) {
            // Debounce speed/pitch slider drags (300ms) so dragging never thrashes RAM cache or sockets.
            // Disk cache stays completely intact because its SHA-256 key includes speed & pitch.
            prosodyDebounceJob?.cancel()
            prosodyDebounceJob = scope.launch {
                delay(300L)
                clearEdgeBuffers()
                if (_uiState.value.isPlaying) {
                    beginPlaybackAtCurrentSegment(resetFetches = true)
                } else {
                    refreshBufferTelemetry(currentSegIndex)
                }
            }
        } else if (nextSettings.ttsEngine == "MODAL" && modalVoiceChanged) {
            modalParamDebounceJob?.cancel()
            modalParamDebounceJob = null
            clearEdgeBuffers()
            if (_uiState.value.isPlaying || _uiState.value.isBuffering) {
                beginPlaybackAtCurrentSegment(resetFetches = true)
            }
        } else if (nextSettings.ttsEngine == "MODAL" && modalTuningChanged) {
            // Debounce tuning slider changes (800ms) so dragging never thrashes GPU generation.
            modalParamDebounceJob?.cancel()
            modalParamDebounceJob = scope.launch {
                delay(800L)
                clearEdgeBuffers()
                if (settings.ttsEngine == "MODAL" && (_uiState.value.isPlaying || _uiState.value.isBuffering)) {
                    beginPlaybackAtCurrentSegment(resetFetches = true)
                }
            }
        } else if (nextSettings.ttsEngine == "MODAL" && prosodyChanged) {
            modalDriver.applyLiveSpeedPitch(nextSettings)
        } else if (nextSettings.ttsEngine == "FISH_API" && fishParamsChanged) {
            // Spend-safety: changing effective Fish settings while active never silently fires
            // API calls — resumes only if the start + initial lookahead range is already cached.
            val wasActivePlayback = _uiState.value.isPlaying || _uiState.value.isBuffering
            stopActiveEngineOnly(cancelAllFetches = true)
            clearEdgeBuffers()
            if (wasActivePlayback) {
                pauseOrResumeFishIfCached(
                    nextSettings = nextSettings,
                    pauseMessage = "Fish API settings changed — tap Play to regenerate"
                )
            }
        } else if (nextSettings.ttsEngine == "FISH_API" && prosodyChanged) {
            fishApiDriver.applyLiveSpeedPitch(nextSettings)
        } else if (nextSettings.ttsEngine == "SYSTEM" && systemVoiceChanged) {
            applySystemTtsProsody()
            if (_uiState.value.isPlaying) beginSystemPlaybackAtCurrentSegment()
        } else if (nextSettings.ttsEngine == "SYSTEM" && prosodyChanged) {
            applySystemTtsProsody()
        }
    }

    private fun pauseOrResumeFishIfCached(nextSettings: ReaderThemeSettings, pauseMessage: String) {
        val checkGen = playbackGeneration.incrementAndGet()
        val segSnapshot = segments
        val segIdxSnapshot = currentSegIndex
        pausedFlag.set(true)
        releaseWakeLock()
        _uiState.value = _uiState.value.copy(
            isPlaying = false,
            isBuffering = false,
            bufferingNote = null,
            statusNote = pauseMessage,
            showModalFallbackActions = false,
            showFishApiFallbackActions = false
        )
        scope.launch {
            val cached = withContext(Dispatchers.IO) {
                fishApiDriver.isSegmentRangeCachedForCurrentPlan(segSnapshot, segIdxSnapshot, nextSettings)
            }
            if (cached && playbackGeneration.get() == checkGen && _uiState.value.isActive && settings == nextSettings && pausedFlag.get()) {
                pausedFlag.set(false)
                beginPlaybackAtCurrentSegment(resetFetches = true, clearFishFailedErrors = false)
            }
        }
    }

    /**
     * Explicit user-triggered engine switch (e.g. fallback button after a Modal error).
     * Idempotent: if already running the target engine cleanly without error, updates settings
     * without triggering a second restart (guards against LaunchedEffect races and double-taps).
     */
    fun switchEngineAndResume(nextSettings: ReaderThemeSettings) {
        modalParamDebounceJob?.cancel()
        modalParamDebounceJob = null
        val alreadyRunningTarget = settings.ttsEngine == nextSettings.ttsEngine &&
            (_uiState.value.isPlaying || _uiState.value.isBuffering) &&
            !pausedFlag.get() &&
            _uiState.value.statusNote.isNullOrBlank()
        if (alreadyRunningTarget) {
            updateSettings(nextSettings)
            return
        }
        settings = nextSettings
        pcmPlayer.setVolume(nextSettings.ttsVolume / 15f)
        if (nextSettings.ttsEngine != "MODAL" && nextSettings.ttsEngine != "FISH_API") {
            pcmPlayer.setPlaybackSpeedPitch(1f, 1f)
        }
        stopActiveEngineOnly(cancelAllFetches = true)
        clearEdgeBuffers()
        if (!_uiState.value.isActive || segments.isEmpty()) return
        pausedFlag.set(false)
        beginPlaybackAtCurrentSegment(resetFetches = true, clearFishFailedErrors = true, fishGenerationConfirmed = true)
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
        playbackGeneration.incrementAndGet()
        fetchGeneration.incrementAndGet()
        stopPreview()
        stopActiveEngineOnly(cancelAllFetches = true)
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
        ReaderTtsPlaybackService.stopService(appContext)
    }

    fun regenerateCurrentLine() = regenerateScope(chapterWide = false)
    fun regenerateCurrentChapter() = regenerateScope(chapterWide = true)

    private fun regenerateScope(chapterWide: Boolean) {
        if (!_uiState.value.isActive || segments.isEmpty()) return
        val engine = settings.ttsEngine
        val targetKeys: List<String> = when (engine) {
            "FISH_API" -> if (chapterWide) fishApiDriver.activeChapterChunkCacheKeys() else listOfNotNull(fishApiDriver.currentActiveChunkCacheKey())
            "MODAL" -> if (chapterWide) modalDriver.activeChapterWindowCacheKeys() else listOfNotNull(modalDriver.currentActiveWindowCacheKey())
            "EDGE" -> {
                val segs = if (chapterWide) segments else listOfNotNull(segments.getOrNull(currentSegIndex))
                segs.map { TtsEdgeDiskCache.buildCacheKey(settings.ttsEdgeVoiceName, settings.ttsSpeed, settings.ttsPitch, it.speakText) }
            }
            else -> emptyList()
        }
        playbackGeneration.incrementAndGet()
        stopActiveEngineOnly(cancelAllFetches = true)
        clearEdgeBuffers()
        ReaderTtsPlaybackService.evictCachedKeysAndRestart(
            scope, cacheManager, engine, targetKeys, if (chapterWide) "chapter" else "line"
        ) {
            if (segments.isNotEmpty()) {
                pausedFlag.set(false)
                beginPlaybackAtCurrentSegment(resetFetches = true, clearFishFailedErrors = true, fishGenerationConfirmed = true)
            }
        }
    }

    private fun clearEdgeBuffers() {
        fetchGeneration.incrementAndGet()
        modalDriver.cancelAll(clearMemory = true)
        fishApiDriver.cancelAll(clearMemory = true)
        inFlightMp3.values.forEach { it.cancel() }
        inFlightMp3.clear()
        inFlightDecode.values.forEach { it.cancel() }
        inFlightDecode.clear()
        edgeMp3Cache.clear()
        edgePcmCache.clear()
        failedPlayHeadRetries.clear()
        circuitBreaker.reset()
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
        ReaderTtsPlaybackService.unbindController(this)
        ReaderTtsPlaybackService.stopService(appContext)
        TtsActivePlaybackRegistry.clearOwner(edgeActiveOwnerId)
        cacheManager.unregisterDeletionListener(edgeDeletionListener)
        if (modalDriverLazy.isInitialized()) runCatching { modalDriver.release() }
        if (fishApiDriverLazy.isInitialized()) runCatching { fishApiDriver.release() }
        runCatching { pcmPlayer.release() }
        runCatching { EdgeTtsClient.closePersistentSession() }
        runCatching {
            systemTts?.stop()
            systemTts?.shutdown()
        }
        systemTts = null
        lastAppliedSystemVoiceName = null
        scope.cancel()
    }

    private fun pauseInternal(releaseFocus: Boolean) {
        pausedFlag.set(true)
        when (settings.ttsEngine) {
            "SYSTEM" -> {
                systemNextJob?.cancel()
                runCatching { systemTts?.stop() }
            }
            "MODAL" -> {
                pcmPlayer.pause()
            }
            "FISH_API" -> {
                idleCloseJob?.cancel()
                idleCloseJob = null
                pcmPlayer.pause()
            }
            else -> {
                pcmPlayer.pause()
                idleCloseJob?.cancel()
                idleCloseJob = scope.launch {
                    delay(25_000L)
                    if (pausedFlag.get()) {
                        EdgeTtsClient.closePersistentSession()
                    }
                }
            }
        }
        if (releaseFocus) releaseAudioFocus()
        releaseWakeLock()
        _uiState.value = _uiState.value.copy(
            isPlaying = false,
            isBuffering = false,
            bufferingNote = null
        )
    }

    private fun resumeInternal() {
        idleCloseJob?.cancel()
        idleCloseJob = null
        stopPreview()
        pausedFlag.set(false)
        requestAudioFocusIfNeeded()
        acquireWakeLock()
        if (settings.ttsEngine == "SYSTEM") {
            beginSystemPlaybackAtCurrentSegment()
        } else if (settings.ttsEngine == "MODAL" && modalDriver.isPlaybackActive()) {
            pcmPlayer.resume()
            _uiState.value = _uiState.value.copy(isPlaying = true)
        } else if (settings.ttsEngine == "FISH_API" && fishApiDriver.isPlaybackActive()) {
            pcmPlayer.resume()
            _uiState.value = _uiState.value.copy(isPlaying = true)
        } else if (edgePlaybackJob?.isActive == true) {
            pcmPlayer.resume()
            _uiState.value = _uiState.value.copy(isPlaying = true)
        } else {
            beginPlaybackAtCurrentSegment(clearFishFailedErrors = true, fishGenerationConfirmed = true)
        }
    }

    private fun stopActiveEngineOnly(cancelAllFetches: Boolean = false) {
        prosodyDebounceJob?.cancel()
        prosodyDebounceJob = null
        modalParamDebounceJob?.cancel()
        modalParamDebounceJob = null
        idleCloseJob?.cancel()
        idleCloseJob = null
        edgePlaybackJob?.cancel()
        edgePlaybackJob = null
        edgePrefetchJob?.cancel()
        edgePrefetchJob = null
        edgeTimelineJob?.cancel()
        edgeTimelineJob = null
        timelineEntries.clear()
        TtsActivePlaybackRegistry.clearOwner(edgeActiveOwnerId)
        modalDriver.cancelAll(clearMemory = cancelAllFetches)
        fishApiDriver.cancelAll(clearMemory = cancelAllFetches)
        if (cancelAllFetches) {
            EdgeTtsClient.closePersistentSession()
            fetchGeneration.incrementAndGet()
            inFlightMp3.values.forEach { it.cancel() }
            inFlightMp3.clear()
            inFlightDecode.values.forEach { it.cancel() }
            inFlightDecode.clear()
        } else if (segments.isNotEmpty()) {
            val lens = segmentLengthsArray()
            val playIdx = currentSegIndex.coerceIn(0, segments.lastIndex)
            val prevStart = ReaderTtsBufferPolicy.computePrevWindowStart(playIdx, lens)
            val winEnd = ReaderTtsBufferPolicy.computeAheadWindowEnd(playIdx, lens)
            cancelStaleInFlight(prevStart, winEnd)
        }
        systemNextJob?.cancel()
        systemNextJob = null
        pcmPlayer.flush()
        runCatching { systemTts?.stop() }
    }

    private fun beginPlaybackAtCurrentSegment(
        resetFetches: Boolean = false,
        clearFishFailedErrors: Boolean = false,
        fishGenerationConfirmed: Boolean = false
    ) {
        val playGen = playbackGeneration.incrementAndGet()
        if (resetFetches) fetchGeneration.incrementAndGet()
        stopActiveEngineOnly(cancelAllFetches = resetFetches)
        val fGen = fetchGeneration.get()
        if (segments.isEmpty()) return
        currentSegIndex = currentSegIndex.coerceIn(0, segments.lastIndex)
        writerSegIndex = currentSegIndex
        requestAudioFocusIfNeeded()
        acquireWakeLock()

        val seg = segments[currentSegIndex]
        // Do NOT set isBuffering=true eagerly for MODAL or FISH_API before cache lookup:
        // drivers check RAM/disk cache first and only flip isBuffering=true on an actual cache miss (BUG-12).
        _uiState.value = _uiState.value.copy(
            isActive = true,
            isPlaying = true,
            isBuffering = (settings.ttsEngine == "EDGE" && !edgeMp3Cache.containsKey(currentSegIndex)),
            bufferingNote = null,
            currentSegment = seg,
            activeWordStartInBlock = -1,
            activeWordEndInBlock = -1,
            statusNote = null,
            showModalFallbackActions = false,
            showFishApiFallbackActions = false
        )

        if (settings.ttsEngine == "SYSTEM") {
            beginSystemPlaybackAtCurrentSegment()
        } else if (settings.ttsEngine == "MODAL") {
            modalDriver.startPlayback(
                segments = segments,
                startSegmentIndex = currentSegIndex,
                settings = settings,
                playGen = playGen,
                currentPlayGen = { playbackGeneration.get() },
                playbackContext = currentPlaybackContext
            )
        } else if (settings.ttsEngine == "FISH_API") {
            fishApiDriver.startPlayback(
                segments = segments,
                startSegmentIndex = currentSegIndex,
                settings = settings,
                playGen = playGen,
                currentPlayGen = { playbackGeneration.get() },
                clearFailedErrors = clearFishFailedErrors,
                generationConfirmed = fishGenerationConfirmed,
                playbackContext = currentPlaybackContext
            )
        } else {
            pcmPlayer.setPlaybackSpeedPitch(1f, 1f)
            beginEdgePlayback(playGen, fGen)
        }
    }

    private fun segmentLengthsArray(): IntArray =
        IntArray(segments.size) { segments[it].speakText.length }

    private fun computePrefetchWindowEnd(playIdx: Int): Int =
        ReaderTtsBufferPolicy.computeAheadWindowEnd(playIdx, segmentLengthsArray())

    private fun computePrevWindowStart(playIdx: Int): Int =
        ReaderTtsBufferPolicy.computePrevWindowStart(playIdx, segmentLengthsArray())

    private fun refreshBufferTelemetry(playIdx: Int) {
        if (segments.isEmpty()) {
            _uiState.value = _uiState.value.copy(
                bufferedAhead = 0,
                bufferedTarget = 0,
                bufferedAheadSeconds = 0,
                bufferedPagesAhead = 0f
            )
            return
        }
        val lens = segmentLengthsArray()
        val safePlay = playIdx.coerceIn(0, segments.lastIndex)
        val winEnd = ReaderTtsBufferPolicy.computeAheadWindowEnd(safePlay, lens)
        val target = (winEnd - safePlay).coerceAtLeast(0)
        var aheadCount = 0
        var aheadSec = 0f
        for (i in (safePlay + 1)..winEnd) {
            val raw = edgeMp3Cache[i]
            if (raw != null) {
                aheadCount++
                aheadSec += raw.estDurationSec
            }
        }
        _uiState.value = _uiState.value.copy(
            bufferedAhead = aheadCount,
            bufferedTarget = target,
            bufferedAheadSeconds = aheadSec.toInt(),
            bufferedPagesAhead = aheadSec / 60f
        )
    }

    private fun trimMp3CacheToBudget(playIdx: Int, prevStart: Int, winEnd: Int) {
        var total = edgeMp3Cache.values.sumOf { it.mp3Bytes.size.toLong() }
        while (total > ReaderTtsBufferPolicy.MAX_RAM_MP3_BYTES && edgeMp3Cache.size > 2) {
            val victim = ReaderTtsBufferPolicy.pickEvictionKey(edgeMp3Cache.keys, playIdx, prevStart, winEnd) ?: break
            val removed = edgeMp3Cache.remove(victim) ?: break
            total -= removed.mp3Bytes.size.toLong()
        }
    }

    private fun trimPcmCacheToBudget(playIdx: Int) {
        val protectStart = (playIdx - 1).coerceAtLeast(0)
        val protectEnd = (playIdx + 2).coerceAtMost((segments.size - 1).coerceAtLeast(0))
        var total = edgePcmCache.values.sumOf { it.byteSize }
        while (total > ReaderTtsBufferPolicy.MAX_RAM_PCM_BYTES && edgePcmCache.size > 1) {
            val victim = ReaderTtsBufferPolicy.pickEvictionKey(edgePcmCache.keys, playIdx, protectStart, protectEnd) ?: break
            val removed = edgePcmCache.remove(victim) ?: break
            total -= removed.byteSize
        }
    }

    private fun cancelStaleInFlight(prevStart: Int, winEnd: Int) {
        inFlightMp3.entries.removeIf { (k, job) ->
            if (k < prevStart || k > winEnd) {
                job.cancel()
                true
            } else false
        }
        inFlightDecode.entries.removeIf { (k, job) ->
            if (k < prevStart || k > winEnd) {
                job.cancel()
                true
            } else false
        }
    }

    private suspend fun awaitHandshakeStagger(minGapMs: Long = 250L) {
        staggerMutex.withLock {
            val now = System.currentTimeMillis()
            val prev = lastWsLaunchMs.get()
            val wait = (prev + minGapMs) - now
            if (wait > 0L) delay(wait)
            lastWsLaunchMs.set(System.currentTimeMillis())
        }
    }

    private fun getOrStartMp3Fetch(
        idx: Int,
        fGen: Int,
        targetVoice: String,
        targetSpeed: Int,
        targetPitch: Int,
        isPriority: Boolean = false
    ): Deferred<RawEdgeChunk?> {
        edgeMp3Cache[idx]?.let { return CompletableDeferred(it) }
        return inFlightMp3.computeIfAbsent(idx) {
            scope.async(Dispatchers.IO) {
                try {
                    val seg = segments.getOrNull(idx) ?: return@async null
                    val cacheKey = TtsEdgeDiskCache.buildCacheKey(targetVoice, targetSpeed, targetPitch, seg.speakText)
                    // Tier 3: Check 50 MB LRU disk cache BEFORE touching the network!
                    val diskHit = diskCache.get(cacheKey)
                    if (diskHit != null) {
                        if (fetchGeneration.get() != fGen) return@async null
                        val raw = RawEdgeChunk(
                            mp3Bytes = diskHit.mp3Bytes,
                            wordTimings = diskHit.wordTimings,
                            estDurationSec = ReaderTtsBufferPolicy.estimateDurationSec(diskHit.mp3Bytes.size, seg.speakText.length)
                        )
                        edgeMp3Cache[idx] = raw
                        circuitBreaker.recordSuccess()
                        refreshBufferTelemetry(currentSegIndex)
                        cacheManager.index.recordRead(
                            provider = TtsCacheProvider.EDGE,
                            cacheKey = cacheKey,
                            playbackContext = currentPlaybackContext,
                            voice = settings.ttsEdgeVoiceDisplay.ifBlank { targetVoice },
                            model = "edge-neural",
                            settingsFingerprint = "$targetSpeed|$targetPitch|${settings.ttsDivideBy}",
                            settingsSummary = "${targetSpeed / 10f}x · pitch $targetPitch",
                            bytes = diskHit.mp3Bytes.size.toLong(),
                            durationMs = (raw.estDurationSec * 1000f).toLong(),
                            partIndex = idx,
                            totalParts = segments.size
                        )
                        AppLogger.d("ReaderTTS", "TTS chunk #$idx DISK HIT (${diskHit.mp3Bytes.size}B)")
                        return@async raw
                    }

                    if (fetchGeneration.get() != fGen) return@async null
                    edgeMp3Cache[idx]?.let { return@async it }
                    val coolMs = circuitBreaker.remainingCooldownMs()
                    if (coolMs > 0L && !isPriority) delay(coolMs)
                    if (!isPriority) awaitHandshakeStagger(minGapMs = 60L)
                    if (fetchGeneration.get() != fGen) return@async null

                    val t0 = System.currentTimeMillis()
                    val synth = try {
                        EdgeTtsClient.synthesize(
                            text = seg.speakText,
                            voiceShortName = targetVoice,
                            speedInt = targetSpeed,
                            pitchInt = targetPitch,
                            isPriority = isPriority
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (err: Throwable) {
                        circuitBreaker.recordFailure()
                        AppLogger.w("ReaderTTS", "TTS chunk #$idx synth failed: ${err.javaClass.simpleName}: ${err.message}")
                        return@async null
                    }
                    val synthMs = System.currentTimeMillis() - t0
                    if (fetchGeneration.get() != fGen) return@async null
                    circuitBreaker.recordSuccess()
                    val raw = RawEdgeChunk(
                        mp3Bytes = synth.mp3Bytes,
                        wordTimings = synth.wordTimings,
                        estDurationSec = ReaderTtsBufferPolicy.estimateDurationSec(synth.mp3Bytes.size, seg.speakText.length)
                    )
                    edgeMp3Cache[idx] = raw
                    diskCache.put(cacheKey, synth.mp3Bytes, synth.wordTimings)
                    cacheManager.index.recordWrite(
                        provider = TtsCacheProvider.EDGE,
                        cacheKey = cacheKey,
                        playbackContext = currentPlaybackContext,
                        voice = settings.ttsEdgeVoiceDisplay.ifBlank { targetVoice },
                        model = "edge-neural",
                        settingsFingerprint = "$targetSpeed|$targetPitch|${settings.ttsDivideBy}",
                        settingsSummary = "${targetSpeed / 10f}x · pitch $targetPitch",
                        bytes = synth.mp3Bytes.size.toLong(),
                        durationMs = (raw.estDurationSec * 1000f).toLong(),
                        partIndex = idx,
                        totalParts = segments.size
                    )
                    refreshBufferTelemetry(currentSegIndex)
                    AppLogger.d("ReaderTTS", "TTS chunk #$idx synth ready (${synthMs}ms, mp3=${synth.mp3Bytes.size}B, words=${synth.wordTimings.size})")
                    raw
                } finally {
                    if (fetchGeneration.get() == fGen) inFlightMp3.remove(idx)
                }
            }
        }
    }

    /**
     * Tier 2: Lazily decodes MP3 -> trimmed PCM serialized behind `decodeSemaphore = Semaphore(1)`
     * using the proven `MediaExtractor`/`MediaCodec` pipeline with full silence-trimming &
     * word-timing parity.
     */
    private fun getOrStartDecode(
        idx: Int,
        fGen: Int,
        targetVoice: String,
        targetSpeed: Int,
        targetPitch: Int,
        isPriority: Boolean = false
    ): Deferred<DecodedEdgeChunk?> {
        edgePcmCache[idx]?.let { return CompletableDeferred(it) }
        return inFlightDecode.computeIfAbsent(idx) {
            scope.async(Dispatchers.IO) {
                try {
                    val raw = getOrStartMp3Fetch(idx, fGen, targetVoice, targetSpeed, targetPitch, isPriority = isPriority).await()
                        ?: return@async null
                    if (fetchGeneration.get() != fGen) return@async null
                    decodeSemaphore.withPermit {
                        if (fetchGeneration.get() != fGen) return@withPermit null
                        edgePcmCache[idx]?.let { return@withPermit it }
                        val tDec = System.currentTimeMillis()
                        val decoded = PcmAudioPipeline.decodeMp3ToPcm(raw.mp3Bytes) ?: return@withPermit null
                        val trimmed = PcmAudioPipeline.trimSilencePcm(decoded.samples, decoded.sampleRate)
                        val decodeMs = System.currentTimeMillis() - tDec
                        if (fetchGeneration.get() != fGen) return@withPermit null
                        val chunk = DecodedEdgeChunk(
                            pcm = trimmed.samples,
                            sampleRate = decoded.sampleRate,
                            channelCount = decoded.channelCount,
                            wordTimings = raw.wordTimings,
                            leadingTrimmedMs = trimmed.leadingTrimmedMs
                        )
                        edgePcmCache[idx] = chunk
                        trimPcmCacheToBudget(currentSegIndex)
                        AppLogger.d("ReaderTTS", "TTS chunk #$idx PCM ready (${decodeMs}ms, pcm=${trimmed.samples.size})")
                        chunk
                    }
                } finally {
                    if (fetchGeneration.get() == fGen) inFlightDecode.remove(idx)
                }
            }
        }
    }

    private fun beginEdgePlayback(playGen: Int, fGen: Int) {
        val targetVoice = settings.ttsEdgeVoiceName
        val targetSpeed = settings.ttsSpeed
        val targetPitch = settings.ttsPitch
        // Protect whole session (prefetch/queued too), not just audible segment.
        TtsActivePlaybackRegistry.setActiveKeys(
            edgeActiveOwnerId,
            TtsCacheProvider.EDGE,
            segments.map { TtsEdgeDiskCache.buildCacheKey(targetVoice, targetSpeed, targetPitch, it.speakText) }
        )

        // Dual-worker adaptive keep-alive prefetch pool:
        // Worker 0 drives prioritySlot (playIdx / playIdx+1 immediately);
        // Worker 1 drives prefetchSlot in parallel (2x throughput on short dialogue, drops to 1 under circuit-breaker cooldown).
        edgePrefetchJob = scope.launch(Dispatchers.IO) {
            suspend fun runWorker(workerId: Int) {
                while (isActive && playbackGeneration.get() == playGen && fetchGeneration.get() == fGen) {
                    val playIdx = writerSegIndex.coerceIn(0, (segments.size - 1).coerceAtLeast(0))
                    val lens = segmentLengthsArray()
                    val winEnd = ReaderTtsBufferPolicy.computeAheadWindowEnd(playIdx, lens)
                    val prevStart = ReaderTtsBufferPolicy.computePrevWindowStart(playIdx, lens)
                    if (workerId == 0) {
                        cancelStaleInFlight(prevStart, winEnd)
                        trimMp3CacheToBudget(playIdx, prevStart, winEnd)
                        trimPcmCacheToBudget(playIdx)
                        // Keep Tier 2 active PCM window decoded ahead for [playIdx .. playIdx + 4]
                        val pcmEnd = (playIdx + 4).coerceAtMost(winEnd)
                        for (i in playIdx..pcmEnd) {
                            if (playbackGeneration.get() != playGen || !isActive) break
                            if (edgeMp3Cache.containsKey(i) && !edgePcmCache.containsKey(i) && !inFlightDecode.containsKey(i)) {
                                getOrStartDecode(i, fGen, targetVoice, targetSpeed, targetPitch, isPriority = i <= playIdx + 1)
                            }
                        }
                    } else if (circuitBreaker.maxAllowedWorkers() < 2) {
                        delay(200L)
                        continue
                    }

                    val isPlayHeadReady = edgeMp3Cache.containsKey(playIdx)
                    if (workerId > 0 && !isPlayHeadReady) {
                        delay(80L)
                        continue
                    }
                    val nextIdx = ReaderTtsBufferPolicy.selectNextPriorityMissingChunk(
                        playIdx = playIdx,
                        winEnd = winEnd,
                        prevStart = prevStart,
                        cachedKeys = edgeMp3Cache.keys,
                        inFlightKeys = inFlightMp3.keys,
                        isPlayHeadReady = isPlayHeadReady
                    )
                    if (nextIdx == null) {
                        delay(100L)
                        continue
                    }
                    if (nextIdx == playIdx && (failedPlayHeadRetries[nextIdx] ?: 0) >= 2) {
                        delay(250L)
                        continue
                    }
                    val isHighPriority = workerId == 0 && nextIdx <= playIdx + 1
                    val fetched = getOrStartMp3Fetch(
                        idx = nextIdx,
                        fGen = fGen,
                        targetVoice = targetVoice,
                        targetSpeed = targetSpeed,
                        targetPitch = targetPitch,
                        isPriority = isHighPriority
                    ).await()
                    if (fetched == null && nextIdx == playIdx) {
                        failedPlayHeadRetries[nextIdx] = (failedPlayHeadRetries[nextIdx] ?: 0) + 1
                        delay(300L)
                    } else if (fetched != null) {
                        failedPlayHeadRetries.remove(nextIdx)
                    }
                }
            }
            kotlinx.coroutines.coroutineScope {
                launch { runWorker(0) }
                launch { runWorker(1) }
            }
        }

        // 16ms acoustic timeline tracker: owns audible `currentSegIndex` (`uiState.currentSegment`)
        // AND word-level highlights so buffered-ahead writes never jump sentence/word highlights early.
        edgeTimelineJob = scope.launch(Dispatchers.IO) {
            var lastAudibleSeg = -1
            var lastWordIdx = -1
            var wordCursor = 0
            while (isActive && playbackGeneration.get() == playGen) {
                if (pausedFlag.get()) {
                    delay(25L)
                    continue
                }
                val audibleFrame = pcmPlayer.getAudibleHeadFrame()
                val snap = TtsTimelineMath.resolveSnapshot(timelineEntries, audibleFrame)
                if (snap != null) {
                    val entry = snap.entry
                    val seg = segments.getOrNull(entry.segIndex)
                    if (seg != null) {
                        if (entry.segIndex != lastAudibleSeg) {
                            lastAudibleSeg = entry.segIndex
                            lastWordIdx = -1
                            wordCursor = 0
                            currentSegIndex = entry.segIndex
                            val activeEdgeKey = TtsEdgeDiskCache.buildCacheKey(
                                targetVoice,
                                targetSpeed,
                                targetPitch,
                                seg.speakText
                            )
                            // Whole-session keys already registered in beginEdgePlayback;
                            // audible key kept for telemetry parity, do not shrink set.
                            @Suppress("UNUSED_VARIABLE") val audibleEdgeKey = activeEdgeKey
                            refreshBufferTelemetry(currentSegIndex)
                            _uiState.value = _uiState.value.copy(
                                isBuffering = false,
                                isPlaying = !pausedFlag.get(),
                                currentSegment = seg,
                                activeWordStartInBlock = -1,
                                activeWordEndInBlock = -1,
                                statusNote = null
                            )
                        }
                        if (snap.activeWordIndex > lastWordIdx && snap.activeWordIndex in entry.wordTimings.indices) {
                            var resolvedRange: IntRange? = null
                            // Advance cursor sequentially through any intermediate due words
                            for (w in (lastWordIdx + 1)..snap.activeWordIndex) {
                                val timing = entry.wordTimings[w]
                                val r = ReaderTtsSegmenter.matchWordRangeInSegment(seg.displayText, timing.text, wordCursor)
                                if (r != null) {
                                    wordCursor = (r.last + 1).coerceAtMost(seg.displayText.length)
                                    resolvedRange = r
                                }
                            }
                            lastWordIdx = snap.activeWordIndex
                            if (resolvedRange != null && playbackGeneration.get() == playGen) {
                                _uiState.value = _uiState.value.copy(
                                    activeWordStartInBlock = seg.startOffsetInBlock + resolvedRange.first,
                                    activeWordEndInBlock = seg.startOffsetInBlock + resolvedRange.last + 1
                                )
                            }
                        }
                    }
                    // Prune entries that ended well behind the audible head
                    val pruneBefore = audibleFrame - entry.sampleRate.toLong()
                    timelineEntries.removeAll { it.endWithSilenceFrame < pruneBefore }
                }
                delay(16L)
            }
        }

        // Consumer/writer: stream decoded PCM chunks continuously into ONE persistent AudioTrack
        // (0ms gap) while `edgeTimelineJob` drives visible sentence & word transitions.
        edgePlaybackJob = scope.launch(Dispatchers.IO) {
            while (isActive && playbackGeneration.get() == playGen) {
                val idx = writerSegIndex
                val seg = segments.getOrNull(idx) ?: break
                var chunk = edgePcmCache[idx]
                if (chunk != null) {
                    AppLogger.d("ReaderTTS", "TTS chunk #$idx PCM cache HIT")
                } else {
                    AppLogger.d("ReaderTTS", "TTS chunk #$idx PCM cache WAIT")
                    if (timelineEntries.none { it.segIndex >= currentSegIndex && it.endWithSilenceFrame > pcmPlayer.getAudibleHeadFrame() }) {
                        _uiState.value = _uiState.value.copy(
                            isBuffering = !edgeMp3Cache.containsKey(idx),
                            currentSegment = seg,
                            activeWordStartInBlock = -1,
                            activeWordEndInBlock = -1
                        )
                    }
                    chunk = getOrStartDecode(idx, fGen, targetVoice, targetSpeed, targetPitch, isPriority = true).await()
                    if (playbackGeneration.get() != playGen || !isActive) break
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

                if (playbackGeneration.get() != playGen || !isActive) break
                refreshBufferTelemetry(currentSegIndex)
                if (timelineEntries.isEmpty()) {
                    _uiState.value = _uiState.value.copy(
                        isBuffering = false,
                        isPlaying = !pausedFlag.get(),
                        statusNote = null
                    )
                }

                val finalEntry = pcmPlayer.queueChunkContinuous(
                    segIndex = idx,
                    pcm = chunk.pcm,
                    sampleRate = chunk.sampleRate,
                    channelCount = chunk.channelCount,
                    wordTimings = chunk.wordTimings,
                    leadingTrimmedMs = chunk.leadingTrimmedMs,
                    speakingIntervalMs = settings.ttsSpeakingIntervalMs,
                    onChunkStartAssigned = { provisional ->
                        timelineEntries.removeAll { it.segIndex == provisional.segIndex }
                        timelineEntries.add(provisional)
                    },
                    isPaused = { pausedFlag.get() },
                    isCancelled = { !isActive || playbackGeneration.get() != playGen }
                )

                if (finalEntry == null || playbackGeneration.get() != playGen || !isActive) break
                // Replace provisional entry with exact actually-written frame bounds
                timelineEntries.removeAll { it.segIndex == finalEntry.segIndex }
                timelineEntries.add(finalEntry)

                if (idx < segments.lastIndex) {
                    writerSegIndex = idx + 1
                    refreshBufferTelemetry(currentSegIndex)
                } else {
                    // Final chunk of the chapter: wait for the acoustic timeline to finish draining
                    // before advancing to the next chapter so the last sentence never gets cut off!
                    while (isActive && playbackGeneration.get() == playGen) {
                        if (!pausedFlag.get() && pcmPlayer.getAudibleHeadFrame() >= finalEntry.endAudioFrame) {
                            break
                        }
                        delay(25L)
                    }
                    if (playbackGeneration.get() == playGen && isActive) {
                        refreshBufferTelemetry(idx)
                        scope.launch(Dispatchers.Main.immediate) { onChapterFinished() }
                    }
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
                        if (gen != playbackGeneration.get() || pausedFlag.get()) return
                        systemNextJob?.cancel()
                        systemNextJob = scope.launch {
                            val gap = settings.ttsSpeakingIntervalMs.coerceIn(0, 2000).toLong()
                            if (gap > 0L) delay(gap)
                            if (gen != playbackGeneration.get() || pausedFlag.get() || !_uiState.value.isActive) return@launch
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
        tts.setSpeechRate((settings.ttsSpeed.coerceIn(5, 35) / 10f).coerceIn(0.4f, 3.5f))
        tts.setPitch((0.5f + (settings.ttsPitch.coerceIn(0, 20) / 20f)).coerceIn(0.5f, 1.5f))
        applySystemTtsVoice(tts, settings.ttsSystemVoiceName)
    }

    private fun applySystemTtsVoice(tts: TextToSpeech, targetVoiceName: String) {
        val clean = targetVoiceName.trim()
        if (clean == lastAppliedSystemVoiceName) return
        if (lastAppliedSystemVoiceName == null && clean.isEmpty()) { lastAppliedSystemVoiceName = ""; return }
        lastAppliedSystemVoiceName = clean
        if (clean.isEmpty()) { runCatching { tts.defaultVoice?.let { tts.voice = it } }; return }
        runCatching {
            tts.voices?.firstOrNull { it.name == clean }?.let { tts.voice = it }
                ?: AppLogger.w("ReaderTTS", "System TTS voice not found: $clean")
        }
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
        val gen = playbackGeneration.get()
        systemWordSearchCursor = 0
        _uiState.value = _uiState.value.copy(
            isActive = true, isPlaying = true, isBuffering = false, bufferedAhead = 0,
            currentSegment = seg, activeWordStartInBlock = -1, activeWordEndInBlock = -1, statusNote = null
        )
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, (settings.ttsVolume / 15f).coerceIn(0f, 1f)) }
        AppLogger.d("ReaderTTS", "System TTS speak seg=${seg.index} (${seg.speakText.length} chars)")
        tts.speak(seg.speakText, TextToSpeech.QUEUE_FLUSH, params, "seg:$gen:${seg.index}")
    }

    private fun startSleepTimerIfConfigured() {
        sleepTimerJob?.cancel()
        val mins = settings.ttsSleepTimerMinutes
        if (mins <= 0) { _uiState.value = _uiState.value.copy(sleepTimerRemainingSec = 0); return }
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
            if (remaining <= 0 && _uiState.value.isActive) stop()
        }
    }

    private fun requestAudioFocusIfNeeded() {
        if (settings.ttsDisableAudioFocus || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs).setOnAudioFocusChangeListener(audioFocusListener).build()
        focusRequest = req
        runCatching { audioManager.requestAudioFocus(req) }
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
            if (wakeLock?.isHeld == false) wakeLock?.acquire(4L * 60L * 60L * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
    }
}
