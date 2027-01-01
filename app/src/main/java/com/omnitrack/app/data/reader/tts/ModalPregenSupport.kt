package com.omnitrack.app.data.reader.tts

import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.util.AppLogger
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/**
 * Serializable snapshot of Modal Fish S2 Pro generation settings captured at queue time.
 * Never stores private server URLs or the Bearer API key (loaded lazily from [ModalTtsConfigStore]).
 */
@Serializable
data class ModalPregenParamsSnapshot(
    val voiceName: String,
    val bitrateKbps: Int = 32,
    val temperature: Float = 0.7f,
    val topP: Float = 0.8f,
    val maxNewTokens: Int = 1024
) {
    fun settingsFingerprint(): String =
        "$bitrateKbps|$temperature|$topP|$maxNewTokens"

    fun settingsSummary(): String =
        "$bitrateKbps kbps \u00B7 temp ${String.format(Locale.US, "%.2f", temperature)}"

    companion object {
        fun fromSettings(settings: ReaderThemeSettings): ModalPregenParamsSnapshot =
            ModalPregenParamsSnapshot(
                voiceName = settings.ttsModalVoiceName.trim(),
                bitrateKbps = settings.ttsModalBitrateKbps.coerceIn(16, 96),
                temperature = settings.ttsModalTemperature.coerceIn(0.1f, 1.5f),
                topP = settings.ttsModalTopP.coerceIn(0.1f, 1.0f),
                maxNewTokens = settings.ttsModalMaxNewTokens.coerceIn(128, 2048)
            )
    }
}

data class ModalPregenPlannedChapterInput(
    val chapterIndex: Int,
    val chapterId: String,
    val chapterTitle: String,
    val windows: List<ModalBatchWindow>
)

data class ModalPregenEstimate(
    val chapterCount: Int,
    val totalWindows: Int,
    val cachedWindows: Int,
    val uncachedWindows: Int,
    val totalSentences: Int,
    val uncachedSentences: Int,
    val totalChars: Long,
    val uncachedChars: Long,
    val estimatedStorageBytes: Long,
    val estimatedAudioDurationMs: Long,
    val estimatedWarmGpuSeconds: Int,
    val gpuNote: String
) {
    val allAlreadyCached: Boolean
        get() = totalWindows > 0 && uncachedWindows == 0

    fun formattedGpuSummary(): String {
        if (uncachedWindows == 0) return "No GPU wake (already cached)"
        val warmLabel = if (estimatedWarmGpuSeconds < 60) {
            "~${estimatedWarmGpuSeconds.coerceAtLeast(1)}s warm sprint"
        } else {
            val mins = estimatedWarmGpuSeconds / 60
            val secs = estimatedWarmGpuSeconds % 60
            if (secs == 0) "~${mins}m warm sprint" else "~${mins}m ${secs}s warm sprint"
        }
        return "GPU wake (~1.5\u20132 min if cold) + $warmLabel"
    }
}

data class ModalPregenPreparedPlan(
    val bookId: String,
    val bookTitle: String,
    val epubUri: String,
    val mediaId: Long,
    val scopeLabel: String,
    val voiceDisplay: String,
    val params: ModalPregenParamsSnapshot,
    val chapters: List<FishPregenChapterMeta>,
    val payloadChunks: List<FishPregenPayloadChunk>,
    val estimate: ModalPregenEstimate
)

/**
 * Injectable batch synthesis contract so JVM tests can exercise Modal background pre-generation
 * deterministically without touching live GPU endpoints.
 */
internal fun interface ModalPregenBatchSynthesizer {
    suspend fun synthesizeBatch(
        ttsUrl: String,
        apiKey: String,
        params: ModalPregenParamsSnapshot,
        chunkTexts: List<String>
    ): List<ModalValidatedChunk>
}

internal object DefaultModalPregenBatchSynthesizer : ModalPregenBatchSynthesizer {
    override suspend fun synthesizeBatch(
        ttsUrl: String,
        apiKey: String,
        params: ModalPregenParamsSnapshot,
        chunkTexts: List<String>
    ): List<ModalValidatedChunk> {
        return ModalTtsClient.synthesizeBatch(
            ttsUrl = ttsUrl,
            apiKey = apiKey,
            voice = params.voiceName,
            chunks = chunkTexts,
            bitrateKbps = params.bitrateKbps,
            concurrency = ModalTtsProtocol.MAX_CONCURRENCY,
            temperature = params.temperature,
            topP = params.topP,
            maxNewTokens = params.maxNewTokens
        )
    }
}

object ModalPregenEstimator {
    private const val AVG_CHARS_PER_SECOND = 15.0
    private const val WARM_GPU_REALTIME_SPEEDUP = 17.5
    private const val CONTAINER_OVERHEAD_MULTIPLIER = 1.06

    fun prepareAndEstimate(
        bookId: String,
        bookTitle: String,
        epubUri: String,
        mediaId: Long,
        scopeLabel: String,
        ttsUrl: String,
        params: ModalPregenParamsSnapshot,
        chapters: List<ModalPregenPlannedChapterInput>,
        isCachedFn: (cacheKey: String, expectedChunkCount: Int) -> Boolean
    ): ModalPregenPreparedPlan {
        val safeVoice = FishPregenEstimator.sanitizeVoiceDisplay(params.voiceName, null)
        val payloadChunks = ArrayList<FishPregenPayloadChunk>()
        val chapterMetas = ArrayList<FishPregenChapterMeta>(chapters.size)
        val seenKeys = HashSet<String>()

        var nonEmptyChapters = 0
        var totalWindows = 0
        var cachedWindows = 0
        var totalSentences = 0
        var cachedSentences = 0
        var totalChars = 0L
        var cachedChars = 0L

        for (ch in chapters) {
            if (ch.windows.isNotEmpty()) nonEmptyChapters++
            val totalParts = ch.windows.size
            var chUniqueWindows = 0
            var chCachedWindows = 0
            for (window in ch.windows) {
                val texts = window.chunks.map { it.text }
                if (texts.isEmpty()) continue
                val key = TtsModalDiskCache.buildWindowCacheKey(
                    ttsUrl = ttsUrl,
                    voice = params.voiceName,
                    bitrateKbps = params.bitrateKbps,
                    temperature = params.temperature,
                    topP = params.topP,
                    maxNewTokens = params.maxNewTokens,
                    chunkTexts = texts
                )
                if (!seenKeys.add(key)) continue
                val windowChars = texts.sumOf { it.length.toLong() }
                val hit = isCachedFn(key, texts.size)
                totalWindows++
                chUniqueWindows++
                totalSentences += texts.size
                totalChars += windowChars
                if (hit) {
                    cachedWindows++
                    chCachedWindows++
                    cachedSentences += texts.size
                    cachedChars += windowChars
                }
                payloadChunks.add(
                    FishPregenPayloadChunk(
                        cacheKey = key,
                        text = "",
                        chapterIndex = ch.chapterIndex,
                        chapterId = ch.chapterId,
                        chapterTitle = ch.chapterTitle,
                        partIndex = window.windowIndex,
                        totalParts = totalParts,
                        batchTexts = texts
                    )
                )
            }
            if (chUniqueWindows > 0) {
                chapterMetas.add(
                    FishPregenChapterMeta(
                        chapterIndex = ch.chapterIndex,
                        chapterId = ch.chapterId,
                        chapterTitle = ch.chapterTitle,
                        totalChunks = chUniqueWindows,
                        completedChunks = chCachedWindows
                    )
                )
            }
        }

        val uncachedWindows = (totalWindows - cachedWindows).coerceAtLeast(0)
        val uncachedSentences = (totalSentences - cachedSentences).coerceAtLeast(0)
        val uncachedChars = (totalChars - cachedChars).coerceAtLeast(0L)
        val estAudioSec = uncachedChars.toDouble() / AVG_CHARS_PER_SECOND
        val estAudioMs = (estAudioSec * 1000.0).toLong().coerceAtLeast(0L)
        val bytesPerSec = (params.bitrateKbps.coerceIn(16, 96) * 1000.0) / 8.0
        val estStorageBytes = (estAudioSec * bytesPerSec * CONTAINER_OVERHEAD_MULTIPLIER).toLong()
            .coerceAtLeast(if (uncachedWindows > 0) uncachedWindows * 8192L else 0L)
        val estWarmGpuSec = if (uncachedWindows == 0) {
            0
        } else {
            (estAudioSec / WARM_GPU_REALTIME_SPEEDUP).toInt().coerceAtLeast(2)
        }
        val gpuNote = if (uncachedWindows == 0) {
            "All batches are already cached \u2014 pins instantly offline without waking the GPU."
        } else {
            "Runs 64-chunk batches back-to-back while the GPU stays warm. Cached batches are skipped automatically."
        }

        val estimate = ModalPregenEstimate(
            chapterCount = nonEmptyChapters,
            totalWindows = totalWindows,
            cachedWindows = cachedWindows,
            uncachedWindows = uncachedWindows,
            totalSentences = totalSentences,
            uncachedSentences = uncachedSentences,
            totalChars = totalChars,
            uncachedChars = uncachedChars,
            estimatedStorageBytes = estStorageBytes,
            estimatedAudioDurationMs = estAudioMs,
            estimatedWarmGpuSeconds = estWarmGpuSec,
            gpuNote = gpuNote
        )

        return ModalPregenPreparedPlan(
            bookId = bookId,
            bookTitle = bookTitle.ifBlank { "Untitled Book" },
            epubUri = epubUri,
            mediaId = mediaId,
            scopeLabel = scopeLabel,
            voiceDisplay = safeVoice,
            params = params,
            chapters = chapterMetas,
            payloadChunks = payloadChunks,
            estimate = estimate
        )
    }
}

internal sealed class ModalPregenRunOutcome {
    data object CompletedAll : ModalPregenRunOutcome()
    data object Cancelled : ModalPregenRunOutcome()
    data object Paused : ModalPregenRunOutcome()
    data class ConstraintPause(val status: FishPregenJobStatus, val reason: String) : ModalPregenRunOutcome()
    data class Failed(val chunkIndex: Int, val cacheKey: String?, val message: String) : ModalPregenRunOutcome()
}

/**
 * Executes a queued Modal Fish S2 Pro pre-generation job strictly one 64-chunk batch window at a time
 * (maximising warm GPU throughput without multiplying concurrency=32 across overlapping requests).
 */
internal object ModalPregenRunner {

    suspend fun runRemainingWindows(
        job: FishPregenJobRecord,
        params: ModalPregenParamsSnapshot,
        remaining: List<IndexedValue<FishPregenPayloadChunk>>,
        serverConfig: ModalTtsServerConfig,
        cacheManager: TtsCacheManager,
        synthesizer: ModalPregenBatchSynthesizer,
        checkConstraints: (FishPregenOptions) -> Pair<FishPregenJobStatus, String>?,
        isPauseOrTimeoutRequested: () -> Boolean,
        isCancelRequested: () -> Boolean,
        onWindowInFlightChange: (cacheKey: String, active: Boolean) -> Unit,
        onWindowCompleted: (cacheKey: String, chapterTitle: String) -> Boolean
    ): ModalPregenRunOutcome {
        val cleanUrl = ModalTtsProtocol.normalizeBaseUrl(serverConfig.ttsUrl)
        val cleanKey = ModalTtsProtocol.sanitizeApiKey(serverConfig.apiKey)
        ModalTtsProtocol.validateUrl(cleanUrl, "TTS Server URL")?.let { err ->
            return ModalPregenRunOutcome.Failed(-1, null, err)
        }
        ModalTtsProtocol.validateApiKey(cleanKey)?.let { err ->
            return ModalPregenRunOutcome.Failed(-1, null, err)
        }
        ModalTtsProtocol.validateVoiceName(params.voiceName)?.let { err ->
            return ModalPregenRunOutcome.Failed(-1, null, err)
        }

        val modalCache = cacheManager.modalCache
        val pinOnWrite = job.options.pinCompletedAudio

        for (item in remaining) {
            if (isCancelRequested()) return ModalPregenRunOutcome.Cancelled
            if (isPauseOrTimeoutRequested()) return ModalPregenRunOutcome.Paused

            val windowChunk = item.value
            val texts = windowChunk.batchTexts.ifEmpty {
                if (windowChunk.text.isNotBlank()) listOf(windowChunk.text) else emptyList()
            }
            if (texts.isEmpty()) {
                if (!onWindowCompleted(windowChunk.cacheKey, windowChunk.chapterTitle)) {
                    return ModalPregenRunOutcome.Paused
                }
                continue
            }

            // Re-check disk before every GPU call so live playback or concurrent caching never double-generates.
            if (modalCache.peekMeta(windowChunk.cacheKey, texts.size) != null) {
                if (pinOnWrite && !cacheManager.index.isPinned(TtsCacheProvider.MODAL, windowChunk.cacheKey)) {
                    cacheManager.setPinned(
                        listOf(TtsCacheMetadataIndex.entryId(TtsCacheProvider.MODAL.key, windowChunk.cacheKey)),
                        true
                    )
                }
                if (!onWindowCompleted(windowChunk.cacheKey, windowChunk.chapterTitle)) {
                    return ModalPregenRunOutcome.Paused
                }
                continue
            }

            val violation = checkConstraints(job.options)
            if (violation != null) {
                return ModalPregenRunOutcome.ConstraintPause(violation.first, violation.second)
            }

            onWindowInFlightChange(windowChunk.cacheKey, true)
            try {
                val validated = synthesizer.synthesizeBatch(
                    ttsUrl = cleanUrl,
                    apiKey = cleanKey,
                    params = params,
                    chunkTexts = texts
                )
                val writtenBytes = modalCache.put(
                    key = windowChunk.cacheKey,
                    validatedChunks = validated,
                    pinned = pinOnWrite
                )
                val storedInPinned = modalCache.isStoredInPinnedDir(windowChunk.cacheKey)
                val pbCtx = TtsPlaybackContext(
                    bookId = job.bookId,
                    bookTitle = job.bookTitle,
                    chapterId = windowChunk.chapterId,
                    chapterIndex = windowChunk.chapterIndex,
                    chapterTitle = windowChunk.chapterTitle
                )
                cacheManager.index.recordWrite(
                    provider = TtsCacheProvider.MODAL,
                    cacheKey = windowChunk.cacheKey,
                    playbackContext = pbCtx,
                    voice = params.voiceName,
                    model = "s2-pro",
                    settingsFingerprint = params.settingsFingerprint(),
                    settingsSummary = params.settingsSummary(),
                    bytes = writtenBytes.takeIf { it > 0L } ?: validated.sumOf { it.oggBytes.size.toLong() + 12L },
                    durationMs = validated.sumOf { it.durationMs },
                    partIndex = windowChunk.partIndex,
                    totalParts = windowChunk.totalParts,
                    pinned = if (pinOnWrite) true else null,
                    storageTier = if (storedInPinned) {
                        TtsCacheMetadataIndex.STORAGE_TIER_PINNED
                    } else {
                        TtsCacheMetadataIndex.STORAGE_TIER_EPHEMERAL
                    }
                )
                if (!onWindowCompleted(windowChunk.cacheKey, windowChunk.chapterTitle)) {
                    return ModalPregenRunOutcome.Paused
                }
            } catch (ce: CancellationException) {
                if (isCancelRequested()) return ModalPregenRunOutcome.Cancelled
                throw ce
            } catch (err: Throwable) {
                val preConnect = isPreConnectLoss(err)
                AppLogger.w(
                    "ModalPregen",
                    "Window #${item.index} error preConnect=$preConnect err=${err.javaClass.simpleName}"
                )
                if (preConnect) {
                    return ModalPregenRunOutcome.ConstraintPause(
                        FishPregenJobStatus.WAITING_NETWORK,
                        "Connection lost \u2014 waiting for network to resume"
                    )
                }
                val userMsg = (err as? ModalTtsException)?.userMessage
                    ?: "Modal Fish generation failed. Tap Retry to continue from cached progress."
                return ModalPregenRunOutcome.Failed(item.index, windowChunk.cacheKey, userMsg)
            } finally {
                onWindowInFlightChange(windowChunk.cacheKey, false)
            }
        }

        return ModalPregenRunOutcome.CompletedAll
    }

    private fun isPreConnectLoss(err: Throwable): Boolean {
        var cur: Throwable? = err
        while (cur != null) {
            if (cur is UnknownHostException || cur is ConnectException) return true
            cur = cur.cause
        }
        return false
    }
}
