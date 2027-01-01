package com.omnitrack.app.data.reader.tts

import java.util.Locale
import kotlinx.serialization.Serializable

enum class FishPregenScope(val label: String) {
    CURRENT_CHAPTER("Current chapter"),
    NEXT_N_CHAPTERS("Next chapters"),
    CHAPTER_RANGE("Chapter range"),
    WHOLE_BOOK("Whole book")
}

@Serializable
enum class FishPregenJobStatus {
    QUEUED,
    RUNNING,
    PAUSING,
    PAUSED,
    WAITING_WIFI,
    WAITING_CHARGING,
    WAITING_NETWORK,
    COMPLETED,
    FAILED,
    CANCELLED;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == CANCELLED

    val isActiveExecution: Boolean
        get() = this == RUNNING || this == PAUSING

    val isWaitingConstraint: Boolean
        get() = this == WAITING_WIFI || this == WAITING_CHARGING || this == WAITING_NETWORK

    val isResumable: Boolean
        get() = this == PAUSED || isWaitingConstraint || this == FAILED

    val isPendingOrActive: Boolean
        get() = !isTerminal && this != FAILED
}

@Serializable
data class FishPregenOptions(
    val wifiOnly: Boolean = false,
    val chargingOnly: Boolean = false,
    val pinCompletedAudio: Boolean = true
)

/**
 * Serializable snapshot of [FishRequestParams] captured at queue time.
 * Never contains API keys or server URLs.
 */
@Serializable
data class FishPregenParamsSnapshot(
    val modelId: String,
    val referenceId: String = "",
    val format: String = "opus",
    val opusBitrate: Int = 32_000,
    val mp3Bitrate: Int = 128,
    val temperature: Float = 0.7f,
    val topP: Float = 0.7f,
    val chunkLength: Int = 200,
    val normalize: Boolean = true,
    val language: String = "auto",
    val latency: String = "normal",
    val maxNewTokens: Int = 1024,
    val repetitionPenalty: Float = 1.2f,
    val minChunkLength: Int = 50,
    val conditionOnPreviousChunks: Boolean = true,
    val earlyStopThreshold: Float = 0.5f
) {
    fun toFishRequestParamsOrNull(): FishRequestParams? {
        val model = FishApiModelOption.fromIdOrNull(modelId) ?: return null
        return FishRequestParams(
            model = model,
            referenceId = referenceId.trim(),
            format = FishApiProtocol.normalizeFormat(format),
            opusBitrate = FishApiProtocol.normalizeOpusBitrate(opusBitrate),
            mp3Bitrate = FishApiProtocol.normalizeMp3Bitrate(mp3Bitrate),
            temperature = temperature.coerceIn(0f, 1f),
            topP = topP.coerceIn(0f, 1f),
            chunkLength = chunkLength.coerceIn(100, 300),
            normalize = normalize,
            language = FishApiProtocol.normalizeLanguage(language),
            latency = FishApiProtocol.normalizeLatency(latency),
            maxNewTokens = maxNewTokens.coerceIn(128, 2048),
            repetitionPenalty = repetitionPenalty.coerceIn(0.5f, 2.0f),
            minChunkLength = minChunkLength.coerceIn(0, 100),
            conditionOnPreviousChunks = conditionOnPreviousChunks,
            earlyStopThreshold = earlyStopThreshold.coerceIn(0f, 1f)
        )
    }

    companion object {
        fun fromParams(params: FishRequestParams): FishPregenParamsSnapshot = FishPregenParamsSnapshot(
            modelId = params.model.id,
            referenceId = params.referenceId.trim(),
            format = params.format,
            opusBitrate = params.opusBitrate,
            mp3Bitrate = params.mp3Bitrate,
            temperature = params.temperature,
            topP = params.topP,
            chunkLength = params.chunkLength,
            normalize = params.normalize,
            language = params.language,
            latency = params.latency,
            maxNewTokens = params.maxNewTokens,
            repetitionPenalty = params.repetitionPenalty,
            minChunkLength = params.minChunkLength,
            conditionOnPreviousChunks = params.conditionOnPreviousChunks,
            earlyStopThreshold = params.earlyStopThreshold
        )
    }
}

@Serializable
data class FishPregenChapterMeta(
    val chapterIndex: Int,
    val chapterId: String,
    val chapterTitle: String,
    val totalChunks: Int,
    val completedChunks: Int = 0
)

@Serializable
data class FishPregenJobRecord(
    val jobId: String,
    val bookId: String,
    val bookTitle: String,
    val epubUri: String,
    val mediaId: Long = 0L,
    val scopeLabel: String,
    val voiceDisplay: String,
    val modelId: String,
    val modelLabel: String,
    val isFreeTier: Boolean,
    val settingsSummary: String,
    val paramsSnapshot: FishPregenParamsSnapshot,
    val options: FishPregenOptions = FishPregenOptions(),
    val status: FishPregenJobStatus = FishPregenJobStatus.QUEUED,
    val totalChunks: Int = 0,
    val completedChunks: Int = 0,
    val skippedCachedChunks: Int = 0,
    val confirmedUncachedChunks: Int = 0,
    val confirmedUncachedChars: Long = 0L,
    val confirmedUncachedUtf8Bytes: Long = 0L,
    val confirmedEstimatedCostUsd: Double = 0.0,
    val currentChapterTitle: String = "",
    val statusDetail: String? = null,
    val failedChunkKey: String? = null,
    val failedChunkIndex: Int = -1,
    val errorMessage: String? = null,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val chapters: List<FishPregenChapterMeta> = emptyList(),
    val providerKey: String = TtsCacheProvider.FISH_API.key,
    val modalParams: ModalPregenParamsSnapshot? = null
) {
    val provider: TtsCacheProvider
        get() = TtsCacheProvider.fromKey(providerKey) ?: TtsCacheProvider.FISH_API

    val engineLabel: String
        get() = if (provider == TtsCacheProvider.MODAL) "Modal Fish" else "Fish Audio"

    val unitLabel: String
        get() = if (provider == TtsCacheProvider.MODAL) "batches" else "chunks"

    val progressFraction: Float
        get() = if (totalChunks <= 0) 0f else (completedChunks.toFloat() / totalChunks.toFloat()).coerceIn(0f, 1f)

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)
}

@Serializable
data class FishPregenPayloadChunk(
    val cacheKey: String,
    val text: String,
    val chapterIndex: Int,
    val chapterId: String,
    val chapterTitle: String,
    val partIndex: Int,
    val totalParts: Int,
    val batchTexts: List<String> = emptyList()
)

@Serializable
data class FishPregenJobPayload(
    val jobId: String,
    val chunks: List<FishPregenPayloadChunk>
)

@Serializable
internal data class FishPregenQueueEnvelope(
    val version: Int = 1,
    val defaultOptions: FishPregenOptions = FishPregenOptions(),
    val batteryTipDismissed: Boolean = false,
    val jobs: List<FishPregenJobRecord> = emptyList()
)

data class FishPregenPlannedChapterInput(
    val chapterIndex: Int,
    val chapterId: String,
    val chapterTitle: String,
    val chunks: List<FishPlannedChunk>
)

data class FishPregenPreparedPlan(
    val bookId: String,
    val bookTitle: String,
    val epubUri: String,
    val mediaId: Long,
    val scopeLabel: String,
    val voiceDisplay: String,
    val params: FishRequestParams,
    val chapters: List<FishPregenChapterMeta>,
    val payloadChunks: List<FishPregenPayloadChunk>,
    val estimate: FishPregenEstimate
)

data class FishPregenEstimate(
    val chapterCount: Int,
    val totalChunks: Int,
    val cachedChunks: Int,
    val uncachedChunks: Int,
    val totalChars: Long,
    val cachedChars: Long,
    val uncachedChars: Long,
    val uncachedUtf8Bytes: Long,
    val estimatedStorageBytes: Long,
    val estimatedDurationMs: Long,
    val estimatedCostUsd: Double,
    val isFreeTier: Boolean,
    val modelLabel: String,
    val pricingNote: String
) {
    val allAlreadyCached: Boolean
        get() = totalChunks > 0 && uncachedChunks == 0

    fun formattedCostSummary(): String {
        if (uncachedChunks == 0) return "$0.00 (already cached)"
        if (isFreeTier) return "Free tier (fair-use queue)"
        return when {
            estimatedCostUsd < 0.01 -> "<$0.01 est."
            else -> String.format(Locale.US, "~$%.2f est.", estimatedCostUsd)
        }
    }
}

data class FishPregenUiSnapshot(
    val jobs: List<FishPregenJobRecord> = emptyList(),
    val activeJobId: String? = null,
    val inFlightChunkCount: Int = 0,
    val queueHalted: Boolean = false,
    val defaultOptions: FishPregenOptions = FishPregenOptions(),
    val batteryTipDismissed: Boolean = false,
    val notificationsEnabled: Boolean = true
) {
    val activeJob: FishPregenJobRecord?
        get() = jobs.firstOrNull { it.jobId == activeJobId }
            ?: jobs.firstOrNull { it.status.isActiveExecution }

    /**
     * True ONLY when the `dataSync` FGS must stay alive: either a job is actively executing/pausing,
     * or the queue is unhalted with a `QUEUED` job ready to run.
     *
     * A halted RUNNING/PAUSING record with no live execution (no active job, nothing in
     * flight — e.g. its final persist failed after execution ended) does not keep the FGS
     * alive forever; while chunks are still draining ([activeJobId]/[inFlightChunkCount]
     * set) it does.
     */
    val needsForegroundService: Boolean
        get() {
            val hasLiveExecution = jobs.any { it.status.isActiveExecution } &&
                (!queueHalted || activeJobId != null || inFlightChunkCount > 0)
            return hasLiveExecution ||
                (!queueHalted && jobs.any { it.status == FishPregenJobStatus.QUEUED })
        }

    val hasWaitingConstraintJobs: Boolean
        get() = !queueHalted && jobs.any { it.status.isWaitingConstraint }

    val hasActiveOrQueuedWork: Boolean
        get() = jobs.any { it.status.isPendingOrActive }
}

interface TtsBackgroundPregenAdapter {
    val provider: TtsCacheProvider
    fun isChunkCached(cacheKey: String, format: String): Boolean
}

object FishPregenEstimator {
    private val RAW_HEX_VOICE_ID_REGEX = Regex("^[0-9a-fA-F]{16,}$")

    const val S3_PRO_USD_PER_MILLION_UTF8_BYTES = 15.0
    const val S2_1_PRO_USD_PER_MILLION_UTF8_BYTES = 15.0
    const val S2_PRO_USD_PER_MILLION_UTF8_BYTES = 15.0
    const val DRAMA_3_USD_PER_MILLION_UTF8_BYTES = 50.0
    private const val AVG_CHARS_PER_SECOND = 15.0
    private const val CONTAINER_OVERHEAD_MULTIPLIER = 1.06

    /**
     * Exhaustive per-model USD rate per 1M UTF-8 bytes.
     * Adding a new [FishApiModelOption] triggers a compile error until priced here.
     */
    fun usdPerMillionUtf8Bytes(model: FishApiModelOption): Double = when (model) {
        FishApiModelOption.S3_PRO_FREE -> 0.0
        FishApiModelOption.S3_PRO -> S3_PRO_USD_PER_MILLION_UTF8_BYTES
        FishApiModelOption.S2_1_PRO -> S2_1_PRO_USD_PER_MILLION_UTF8_BYTES
        FishApiModelOption.S2_PRO -> S2_PRO_USD_PER_MILLION_UTF8_BYTES
        FishApiModelOption.DRAMA_3 -> DRAMA_3_USD_PER_MILLION_UTF8_BYTES
    }

    /**
     * Never allows a raw Fish reference ID (e.g. 32-char hex string) to leak into UI or notifications.
     */
    fun sanitizeVoiceDisplay(rawDisplay: String?, rawReferenceId: String?): String {
        val clean = rawDisplay?.trim().orEmpty()
        if (clean.isNotEmpty() && !looksLikeRawVoiceId(clean)) {
            return clean
        }
        return if (rawReferenceId.isNullOrBlank()) "Default Voice" else "Custom Voice"
    }

    fun looksLikeRawVoiceId(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return false
        return RAW_HEX_VOICE_ID_REGEX.matches(trimmed)
    }

    /**
     * Deduplicates identical chunks by `cacheKey` so duplicate text across paragraphs/chapters
     * is synthesized once, never double-counted in cost/storage estimates, and never stalls progress.
     */
    fun prepareAndEstimate(
        bookId: String,
        bookTitle: String,
        epubUri: String,
        mediaId: Long,
        scopeLabel: String,
        rawVoiceDisplay: String?,
        params: FishRequestParams,
        chapters: List<FishPregenPlannedChapterInput>,
        isCachedFn: (cacheKey: String, format: String) -> Boolean
    ): FishPregenPreparedPlan {
        val safeVoice = sanitizeVoiceDisplay(rawVoiceDisplay, params.referenceId)
        val payloadChunks = ArrayList<FishPregenPayloadChunk>()
        val chapterMetas = ArrayList<FishPregenChapterMeta>(chapters.size)
        val seenKeys = HashSet<String>()

        var nonEmptyChapterCount = 0
        var totalChunks = 0
        var cachedChunks = 0
        var totalChars = 0L
        var cachedChars = 0L
        var uncachedUtf8Bytes = 0L

        for (ch in chapters) {
            if (ch.chunks.isNotEmpty()) nonEmptyChapterCount++
            val totalParts = ch.chunks.size
            var chUniqueCount = 0
            var chCached = 0
            for (planned in ch.chunks) {
                val key = TtsFishApiDiskCache.buildChunkCacheKey(params, listOf(planned.text))
                if (!seenKeys.add(key)) continue
                val chars = planned.text.length.toLong()
                val utf8 = planned.text.toByteArray(Charsets.UTF_8).size.toLong()
                val hit = isCachedFn(key, params.format)
                totalChunks++
                chUniqueCount++
                totalChars += chars
                if (hit) {
                    cachedChunks++
                    chCached++
                    cachedChars += chars
                } else {
                    uncachedUtf8Bytes += utf8
                }
                payloadChunks.add(
                    FishPregenPayloadChunk(
                        cacheKey = key,
                        text = planned.text,
                        chapterIndex = ch.chapterIndex,
                        chapterId = ch.chapterId,
                        chapterTitle = ch.chapterTitle,
                        partIndex = planned.planIndex,
                        totalParts = totalParts
                    )
                )
            }
            if (chUniqueCount > 0) {
                chapterMetas.add(
                    FishPregenChapterMeta(
                        chapterIndex = ch.chapterIndex,
                        chapterId = ch.chapterId,
                        chapterTitle = ch.chapterTitle,
                        totalChunks = chUniqueCount,
                        completedChunks = chCached
                    )
                )
            }
        }

        val uncachedChunks = (totalChunks - cachedChunks).coerceAtLeast(0)
        val uncachedChars = (totalChars - cachedChars).coerceAtLeast(0L)
        val estDurationSec = uncachedChars.toDouble() / AVG_CHARS_PER_SECOND
        val estDurationMs = (estDurationSec * 1000.0).toLong().coerceAtLeast(0L)
        val bytesPerSec = estimateAudioBytesPerSecond(params)
        val estStorageBytes = (estDurationSec * bytesPerSec * CONTAINER_OVERHEAD_MULTIPLIER).toLong()
            .coerceAtLeast(if (uncachedChunks > 0) uncachedChunks * 2048L else 0L)

        val isFree = params.model.isFreeTier
        val ratePerMillion = usdPerMillionUtf8Bytes(params.model)
        val estCostUsd = if (isFree || uncachedUtf8Bytes <= 0L || ratePerMillion <= 0.0) {
            0.0
        } else {
            (uncachedUtf8Bytes.toDouble() / 1_000_000.0) * ratePerMillion
        }
        val pricingNote = when {
            uncachedChunks == 0 -> "All chunks are already cached — zero API requests needed."
            isFree -> "Free tier (${params.model.label}) — no credit charge; subject to fair-use queue limits."
            else -> "${params.model.label} (${params.model.priceHint}) — cached and duplicate chunks are never re-billed."
        }

        val estimate = FishPregenEstimate(
            chapterCount = nonEmptyChapterCount,
            totalChunks = totalChunks,
            cachedChunks = cachedChunks,
            uncachedChunks = uncachedChunks,
            totalChars = totalChars,
            cachedChars = cachedChars,
            uncachedChars = uncachedChars,
            uncachedUtf8Bytes = uncachedUtf8Bytes,
            estimatedStorageBytes = estStorageBytes,
            estimatedDurationMs = estDurationMs,
            estimatedCostUsd = estCostUsd,
            isFreeTier = isFree,
            modelLabel = params.model.label,
            pricingNote = pricingNote
        )

        return FishPregenPreparedPlan(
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

    internal fun estimateAudioBytesPerSecond(params: FishRequestParams): Double {
        return if (params.format == "mp3") {
            val kbps = params.effectiveBitrate.takeIf { it > 0 } ?: 128
            (kbps * 1000.0) / 8.0
        } else {
            val bps = params.effectiveBitrate.takeIf { it > 0 } ?: 32_000
            bps.toDouble() / 8.0
        }
    }
}
