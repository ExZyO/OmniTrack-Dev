package com.omnitrack.app.data.reader.tts

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class FishApiModelOption(
    val id: String,
    val label: String,
    val priceHint: String,
    val isFreeTier: Boolean,
    val isS3Family: Boolean
) {
    S3_PRO_FREE("s3-pro-free", "S3 Pro Free", "Free (fair use)", isFreeTier = true, isS3Family = true),
    S3_PRO("s3-pro", "S3 Pro", "$15 / M UTF-8 bytes", isFreeTier = false, isS3Family = true),
    S2_1_PRO("s2.1-pro", "S2.1 Pro", "$15 / M UTF-8 bytes", isFreeTier = false, isS3Family = false),
    S2_PRO("s2-pro", "S2 Pro", "$15 / M UTF-8 bytes", isFreeTier = false, isS3Family = false),
    DRAMA_3("drama-3", "Drama 3", "$50 / M UTF-8 bytes", isFreeTier = false, isS3Family = false);

    companion object {
        val DEFAULT: FishApiModelOption = S3_PRO_FREE

        fun fromIdOrNull(raw: String?): FishApiModelOption? {
            val norm = raw?.trim().orEmpty()
            return entries.firstOrNull { it.id == norm }
        }

        fun resolveOrDefault(raw: String?): FishApiModelOption =
            fromIdOrNull(raw) ?: DEFAULT
    }
}

@Serializable
data class FishApiTtsRequest(
    val text: String,
    @SerialName("reference_id") val referenceId: String? = null,
    val temperature: Float? = null,
    @SerialName("top_p") val topP: Float? = null,
    @SerialName("chunk_length") val chunkLength: Int? = null,
    val normalize: Boolean = true,
    val language: String? = null,
    val format: String = "opus",
    @SerialName("mp3_bitrate") val mp3Bitrate: Int? = null,
    @SerialName("opus_bitrate") val opusBitrate: Int? = null,
    val latency: String? = null,
    @SerialName("max_new_tokens") val maxNewTokens: Int = 1024,
    @SerialName("repetition_penalty") val repetitionPenalty: Float = 1.2f,
    @SerialName("min_chunk_length") val minChunkLength: Int = 50,
    @SerialName("condition_on_previous_chunks") val conditionOnPreviousChunks: Boolean = true,
    @SerialName("early_stop_threshold") val earlyStopThreshold: Float = 1.0f
)

@Serializable
data class FishApiModelEntityDto(
    @SerialName("_id") val id: String = "",
    val type: String = "tts",
    val title: String = "",
    val state: String = "",
    val visibility: String = "",
    val languages: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val description: String = ""
)

@Serializable
data class FishApiModelUpdateRequest(
    val title: String,
    val description: String,
    val visibility: String,
    val tags: List<String>
)

@Serializable
data class FishApiModelListResponse(
    val total: Int = 0,
    val items: List<FishApiModelEntityDto> = emptyList(),
    @SerialName("has_more") val hasMore: Boolean? = null
)

@Serializable
data class FishApiErrorBody(
    val status: Int? = null,
    val message: String? = null,
    val reason: String? = null
)

data class FishPlannedChunk(
    val planIndex: Int,
    val text: String,
    val segmentIndices: List<Int>,
    val segmentCharWeights: List<Int>
)

data class FishCachedChunk(
    val format: String,
    val durationMs: Long,
    val audioBytes: ByteArray
)

data class FishRequestParams(
    val model: FishApiModelOption,
    val referenceId: String,
    val format: String,
    val opusBitrate: Int,
    val mp3Bitrate: Int,
    val temperature: Float,
    val topP: Float,
    val chunkLength: Int,
    val normalize: Boolean,
    val language: String,
    val latency: String,
    val maxNewTokens: Int,
    val repetitionPenalty: Float,
    val minChunkLength: Int,
    val conditionOnPreviousChunks: Boolean,
    val earlyStopThreshold: Float
) {
    /** Effective latency sent over the wire (omitted on s3-pro-free). */
    val effectiveLatency: String
        get() = if (model.isFreeTier) "free_default" else FishApiProtocol.normalizeLatency(latency)

    /** S3 family manages temperature, top_p, and chunk_length server-side. */
    val effectiveTemperatureKey: String
        get() = if (model.isS3Family) "s3_managed" else String.format(java.util.Locale.US, "%.3f", temperature.coerceIn(0f, 1f))

    val effectiveTopPKey: String
        get() = if (model.isS3Family) "s3_managed" else String.format(java.util.Locale.US, "%.3f", topP.coerceIn(0f, 1f))

    val effectiveChunkLengthKey: String
        get() = if (model.isS3Family) "s3_managed" else chunkLength.coerceIn(100, 300).toString()

    val effectiveBitrate: Int
        get() = if (FishApiProtocol.normalizeFormat(format) == "mp3") {
            FishApiProtocol.normalizeMp3Bitrate(mp3Bitrate)
        } else {
            FishApiProtocol.normalizeOpusBitrate(opusBitrate)
        }
}

class FishApiException(
    val userMessage: String,
    val httpCode: Int? = null,
    val reason: String? = null,
    cause: Throwable? = null
) : Exception(userMessage, cause)

/**
 * Pure JVM-testable Fish Audio hosted API validators, request builder, container verification,
 * status/reason error mapping (never matching on human-readable message), and timeline splitter.
 */
object FishApiProtocol {
    const val BASE_URL = "https://api.fish.audio"
    const val MIN_OPUS_EXTRACT_SDK = 29
    const val MAX_API_KEY_LEN = 256
    const val MAX_CHUNK_CHARS = 1200
    const val TARGET_SAME_BLOCK_CHARS = 550
    const val SHORT_MERGE_THRESHOLD_CHARS = 220
    const val TARGET_CROSS_BLOCK_CHARS = 400
    const val MAX_CROSS_BLOCK_SEGMENTS = 4

    val ALLOWED_OPUS_BITRATES = listOf(-1000, 24000, 32000, 48000, 64000)
    val ALLOWED_MP3_BITRATES = listOf(64, 128, 192)
    val ALLOWED_LATENCIES = listOf("low", "balanced", "normal")
    val ALLOWED_FORMATS = listOf("opus", "mp3")
    val ALLOWED_VISIBILITIES = listOf("private", "unlist", "public")
    const val MAX_VOICE_TITLE_LEN = 100
    const val MAX_VOICE_DESCRIPTION_LEN = 500
    const val MAX_VOICE_TAGS = 10
    const val MAX_REFERENCE_AUDIO_BYTES = 20 * 1024 * 1024

    private val REF_ID_RE = Regex("^[A-Za-z0-9_-]{4,128}$")
    private val LANGUAGE_RE = Regex("^[A-Za-z0-9_-]{1,35}$")
    private val INVISIBLE_CHARS = setOf('\ufeff', '\u200b', '\u200c', '\u200d', '\u2060', '\u00ad')

    fun isOpusSupported(sdkInt: Int): Boolean = sdkInt >= MIN_OPUS_EXTRACT_SDK

    fun resolveEffectiveFormat(raw: String?, sdkInt: Int): String {
        val norm = normalizeFormat(raw)
        return if (norm == "opus" && !isOpusSupported(sdkInt)) "mp3" else norm
    }

    fun isVoiceSelectable(voice: FishApiVoiceRecord): Boolean =
        voice.isManual || voice.state.equals("trained", ignoreCase = true)

    fun sanitizeApiKey(raw: String): String {
        val filtered = buildString(raw.length) {
            for (c in raw) {
                if (c !in INVISIBLE_CHARS) append(c)
            }
        }.trim()
        return filtered.removePrefix("Bearer ").removePrefix("bearer ").trim()
    }

    fun validateApiKey(cleaned: String): String? {
        if (cleaned.isEmpty()) return "Enter your Fish Audio API key."
        if (cleaned.length > MAX_API_KEY_LEN) return "Fish Audio API key is too long."
        if (cleaned.any { it.isWhitespace() || it.code < 0x21 || it.code > 0x7E }) {
            return "Fish Audio API key contains spaces or unsupported characters."
        }
        return null
    }

    fun normalizeVisibility(raw: String?): String {
        val norm = raw?.trim()?.lowercase().orEmpty()
        return if (norm in ALLOWED_VISIBILITIES) norm else "private"
    }

    fun validateVoiceTitle(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "Enter a voice name."
        if (trimmed.length > MAX_VOICE_TITLE_LEN) return "Voice name is too long (maximum $MAX_VOICE_TITLE_LEN characters)."
        return null
    }

    fun parseVoiceTags(raw: String): List<String> = raw.split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }
        .take(MAX_VOICE_TAGS)

    fun validateReferenceId(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "Enter a Fish Audio voice reference ID."
        if (!REF_ID_RE.matches(trimmed)) {
            return "Voice ID must be 4 to 128 characters using letters, digits, _ or -."
        }
        return null
    }

    fun normalizeFormat(raw: String?): String {
        val norm = raw?.trim()?.lowercase().orEmpty()
        return if (norm in ALLOWED_FORMATS) norm else "opus"
    }

    fun normalizeOpusBitrate(raw: Int): Int =
        if (raw in ALLOWED_OPUS_BITRATES) raw else 32000

    fun normalizeMp3Bitrate(raw: Int): Int =
        if (raw in ALLOWED_MP3_BITRATES) raw else 128

    fun normalizeLatency(raw: String?): String {
        val norm = raw?.trim()?.lowercase().orEmpty()
        return if (norm in ALLOWED_LATENCIES) norm else "balanced"
    }

    fun normalizeLanguage(raw: String?): String {
        val norm = raw?.trim().orEmpty()
        if (norm.isEmpty() || norm.equals("auto", ignoreCase = true)) return ""
        return if (LANGUAGE_RE.matches(norm)) norm else ""
    }

    /**
     * Strictly validates the model header against supported models.
     * Never allows deprecated s1, legacy s2.1-pro-free, or unrecognized values that
     * would silently fall back to paid s3-pro on the server.
     */
    fun requireAllowedModel(rawModel: String): FishApiModelOption {
        return FishApiModelOption.fromIdOrNull(rawModel)
            ?: throw FishApiException("Unsupported Fish Audio model selected. Choose a model in Fish API settings.")
    }

    /**
     * Builds the OpenAPI-compliant TTSRequest body:
     * - On S3 family (`s3-pro`, `s3-pro-free`): omits `temperature`, `top_p`, and `chunk_length`
     *   because the service manages them internally.
     * - On `s3-pro-free`: also omits `latency` (and never sends `prosody`).
     */
    fun buildTtsRequest(text: String, params: FishRequestParams): FishApiTtsRequest {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) throw FishApiException("Nothing to synthesize.")
        val fmt = normalizeFormat(params.format)
        val refId = params.referenceId.trim().takeIf { it.isNotEmpty() }
        val lang = normalizeLanguage(params.language).takeIf { it.isNotEmpty() }
        val isS3 = params.model.isS3Family
        return FishApiTtsRequest(
            text = cleanText,
            referenceId = refId,
            temperature = if (isS3) null else params.temperature.coerceIn(0f, 1f),
            topP = if (isS3) null else params.topP.coerceIn(0f, 1f),
            chunkLength = if (isS3) null else params.chunkLength.coerceIn(100, 300),
            normalize = params.normalize,
            language = lang,
            format = fmt,
            mp3Bitrate = if (fmt == "mp3") normalizeMp3Bitrate(params.mp3Bitrate) else null,
            opusBitrate = if (fmt == "opus") normalizeOpusBitrate(params.opusBitrate) else null,
            latency = if (params.model.isFreeTier) null else normalizeLatency(params.latency),
            maxNewTokens = params.maxNewTokens.coerceIn(128, 2048),
            repetitionPenalty = params.repetitionPenalty.coerceIn(0.5f, 2.0f),
            minChunkLength = params.minChunkLength.coerceIn(0, 100),
            conditionOnPreviousChunks = params.conditionOnPreviousChunks,
            earlyStopThreshold = params.earlyStopThreshold.coerceIn(0f, 1f)
        )
    }

    fun isValidContainer(bytes: ByteArray, format: String): Boolean {
        if (bytes.size < 4) return false
        return when (normalizeFormat(format)) {
            "opus" -> ModalTtsProtocol.isOggHeader(bytes)
            "mp3" -> isMp3Header(bytes)
            else -> false
        }
    }

    fun isMp3Header(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val isId3 = bytes[0] == 0x49.toByte() && bytes[1] == 0x44.toByte() && bytes[2] == 0x33.toByte()
        if (isId3) return true
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        return b0 == 0xFF && (b1 and 0xE0) == 0xE0
    }

    fun computePcmDurationMs(sampleCount: Int, sampleRate: Int, channelCount: Int): Long {
        if (sampleCount <= 0 || sampleRate <= 0) return 0L
        val safeChannels = channelCount.coerceAtLeast(1)
        val frames = sampleCount.toLong() / safeChannels.toLong()
        return (frames * 1000L) / sampleRate.toLong()
    }

    /**
     * Maps Fish Audio HTTP status + optional `reason` field (NEVER matches on `message` text).
     */
    fun mapHttpError(code: Int, reason: String?): String {
        val cleanReason = reason?.trim()?.takeIf { it.isNotEmpty() }?.take(64)
        val reasonSuffix = if (cleanReason != null) " ($cleanReason)" else ""
        return when (code) {
            400 -> "Fish API rejected the request$reasonSuffix. Check voice ID and generation settings."
            401 -> "Wrong Fish API key. Check your key in Fish API settings."
            402 -> "Insufficient Fish Audio credit (402)$reasonSuffix. Switch to S3 Pro Free, top up credits, or use another engine."
            403 -> "Access forbidden by Fish API (403)$reasonSuffix. Check your key permissions or voice visibility."
            404 -> "Selected Fish voice was not found (404)$reasonSuffix. Refresh your voice list or check the voice ID."
            413 -> "Reference audio file is too large (413)$reasonSuffix. Use a shorter clip."
            415 -> "Unsupported request format (415)$reasonSuffix."
            422 -> "Fish Audio could not process that voice request (422)$reasonSuffix. Check the audio file and fields."
            429 -> "Fish API rate limit reached (429)$reasonSuffix. Wait a moment and tap Play, or switch engine."
            in 500..599 -> "Fish Audio server is temporarily unavailable ($code)$reasonSuffix. Tap Play to retry or switch engine."
            else -> "Fish API returned error $code$reasonSuffix."
        }
    }

    /**
     * Splits a queued chunk timeline entry across its constituent segments proportionally by
     * character weights when multiple short segments were merged into one Fish API call.
     */
    /**
     * Actual speech-onset offsets (frames from chunk start) for merged segments.
     * Fish returns no timings, and char-proportional splits drift badly on dramatic
     * pauses (e.g. 279 chars / 23.6s). Near each expected boundary, snap to the end
     * of the best low-energy pause in the decoded PCM; fall back to proportional.
     */
    fun detectSegmentStartOffsets(
        samples: ShortArray,
        sampleRate: Int,
        channelCount: Int,
        segmentCharWeights: List<Int>
    ): List<Long> {
        val channels = channelCount.coerceAtLeast(1)
        val totalFrames = (samples.size / channels).toLong()
        if (segmentCharWeights.size <= 1) {
            return listOf(0L)
        }
        // Too few frames to give every segment at least one frame: signal the
        // caller to fall back to proportional splits instead of crashing.
        if (totalFrames <= segmentCharWeights.size.toLong() || sampleRate <= 0) {
            return emptyList()
        }
        val weights = segmentCharWeights.map { it.coerceAtLeast(1).toLong() }
        // Suffix weight sums for dynamically re-anchoring each expected boundary
        // from the audio remaining after the previous segment's actual onset.
        val suffixWeights = LongArray(weights.size + 1)
        for (i in weights.indices.reversed()) suffixWeights[i] = suffixWeights[i + 1] + weights[i]
        val windowFrames = (sampleRate / 50).coerceAtLeast(1) // 20ms
        val windowCount = ((totalFrames + windowFrames - 1) / windowFrames).toInt()
        val peaks = IntArray(windowCount)
        for (w in 0 until windowCount) {
            val start = w * windowFrames
            val end = minOf(start + windowFrames, totalFrames.toInt())
            var peak = 0
            for (f in start until end) {
                for (c in 0 until channels) {
                    val v = kotlin.math.abs(samples[f * channels + c].toInt())
                    if (v > peak) peak = v
                }
            }
            peaks[w] = peak
        }
        val sortedPeaks = peaks.sortedArray()
        val p95 = sortedPeaks[((sortedPeaks.size - 1) * 95) / 100]
        val silenceThreshold = maxOf(260, p95 / 12)
        val minPauseWindows = 6 // 120ms
        val offsets = LongArray(weights.size)
        offsets[0] = 0L
        for (i in 1 until weights.size) {
            // Re-anchor from remaining frames/weights so an early dramatic pause
            // shifting offsets[i - 1] cannot collapse this segment to one frame.
            val remainingFrames = totalFrames - offsets[i - 1]
            val exp = offsets[i - 1] + remainingFrames * weights[i - 1] / suffixWeights[i - 1]
            val prevSegFrames = (exp - offsets[i - 1]).coerceAtLeast(1L)
            val nextEnd = if (i + 1 < weights.size) {
                exp + (totalFrames - exp) * weights[i] / suffixWeights[i]
            } else totalFrames
            val nextSegFrames = (nextEnd - exp).coerceAtLeast(1L)
            // Reserve at least one frame for every remaining segment.
            val cap = totalFrames - (weights.size - i).toLong()
            val radius = minOf(
                (minOf(prevSegFrames, nextSegFrames) * 45L) / 100L,
                sampleRate.toLong() * 3L
            ).coerceAtLeast(sampleRate.toLong() / 2L)
            val searchStart = maxOf(offsets[i - 1] + sampleRate / 4L, exp - radius).coerceAtMost(cap)
            val searchEnd = minOf(cap, totalFrames - sampleRate / 4L, exp + radius)
            var bestOnset = exp
            var bestScore = Long.MAX_VALUE
            var w = (searchStart / windowFrames).toInt().coerceAtLeast(0)
            val wEnd = (searchEnd / windowFrames).toInt().coerceAtMost(windowCount - 1)
            while (w <= wEnd) {
                if (peaks[w] < silenceThreshold) {
                    var runStart = w
                    while (runStart > 0 && peaks[runStart - 1] < silenceThreshold) runStart--
                    var runEnd = w
                    while (runEnd + 1 < windowCount && peaks[runEnd + 1] < silenceThreshold) runEnd++
                    // Only snap to silence followed by real speech (never mid-pause or trailing end silence).
                    if (runEnd + 1 < windowCount && runEnd - runStart + 1 >= minPauseWindows) {
                        val onset = (runEnd + 1).toLong() * windowFrames
                        if (onset in searchStart..searchEnd) {
                            val pauseFrames = (runEnd - runStart + 1).toLong() * windowFrames
                            val score = kotlin.math.abs(onset - exp) -
                                minOf(pauseFrames, sampleRate.toLong() * 3L / 5L) / 2L
                            if (score < bestScore) {
                                bestScore = score
                                bestOnset = onset
                            }
                        }
                    }
                    w = runEnd + 1
                } else {
                    w++
                }
            }
            offsets[i] = bestOnset.coerceIn(offsets[i - 1] + 1L, cap)
        }
        return offsets.toList()
    }

    /**
     * Frame to start queueing from when playback/seek targets a segment inside a merged
     * chunk. Without this, seeking to sentence N replays the whole chunk from sentence 1.
     * Uses detected speech onsets, else char-proportional; backs off 80ms so the first
     * phoneme is not clipped, never crossing the previous segment onset.
     */
    fun resolveSegmentSliceFrame(
        segmentStartOffsets: List<Long>,
        segmentCharWeights: List<Int>,
        totalFrames: Long,
        targetPosition: Int,
        sampleRate: Int
    ): Long {
        if (targetPosition <= 0 || totalFrames <= 1L) return 0L
        val pos = targetPosition.coerceAtMost((segmentCharWeights.size - 1).coerceAtLeast(0))
        if (pos <= 0) return 0L
        val weights = segmentCharWeights.map { it.coerceAtLeast(1).toLong() }
        val totalWeight = weights.sum().coerceAtLeast(1L)
        fun proportional(i: Int): Long =
            totalFrames * weights.take(i).sum() / totalWeight
        val useOffsets = segmentStartOffsets.size == segmentCharWeights.size &&
            segmentStartOffsets.zipWithNext().all { (a, b) -> b > a } &&
            segmentStartOffsets[pos] in 1 until totalFrames
        val onset = if (useOffsets) segmentStartOffsets[pos] else proportional(pos)
        val prevOnset = if (useOffsets) segmentStartOffsets[pos - 1] else proportional(pos - 1)
        val backoff = (sampleRate.coerceAtLeast(1) * 80L) / 1000L
        // Keep at least 250ms of audio so a bad onset cannot skip the sentence entirely.
        val cap = (totalFrames - (sampleRate.coerceAtLeast(1) / 4L)).coerceAtLeast(0L)
        return (onset - backoff).coerceIn(prevOnset + 1L, maxOf(prevOnset + 1L, cap))
            .coerceAtMost((totalFrames - 1L).coerceAtLeast(0L))
    }

    fun buildSegmentTimelineEntries(
        baseEntry: QueuedTtsTimelineEntry,
        segmentIndices: List<Int>,
        segmentCharWeights: List<Int>,
        segmentStartOffsets: List<Long> = emptyList()
    ): List<QueuedTtsTimelineEntry> {
        if (segmentIndices.size <= 1) return listOf(baseEntry)
        val totalAudioFrames = (baseEntry.endAudioFrame - baseEntry.startFrame).coerceAtLeast(1L)
        val weights = IntArray(segmentIndices.size) { idx ->
            segmentCharWeights.getOrElse(idx) { 1 }.coerceAtLeast(1)
        }
        val totalWeight = weights.sum().coerceAtLeast(1)
        val useOffsets = segmentStartOffsets.size == segmentIndices.size &&
            segmentStartOffsets.first() == 0L &&
            segmentStartOffsets.zipWithNext().all { (a, b) -> b > a } &&
            segmentStartOffsets.last() < totalAudioFrames
        val out = ArrayList<QueuedTtsTimelineEntry>(segmentIndices.size)
        var cursorFrame = baseEntry.startFrame
        for (i in segmentIndices.indices) {
            val isLast = i == segmentIndices.lastIndex
            if (useOffsets) cursorFrame = baseEntry.startFrame + segmentStartOffsets[i]
            val segEndAudio = if (isLast) {
                baseEntry.endAudioFrame
            } else if (useOffsets) {
                baseEntry.startFrame + segmentStartOffsets[i + 1]
            } else {
                val share = (totalAudioFrames * weights[i].toLong()) / totalWeight.toLong()
                (cursorFrame + share.coerceAtLeast(1L)).coerceAtMost(baseEntry.endAudioFrame)
            }
            val segEndSilence = if (isLast) baseEntry.endWithSilenceFrame else segEndAudio
            out.add(
                QueuedTtsTimelineEntry(
                    segIndex = segmentIndices[i],
                    startFrame = cursorFrame,
                    endAudioFrame = segEndAudio,
                    endWithSilenceFrame = segEndSilence,
                    sampleRate = baseEntry.sampleRate,
                    leadingTrimmedMs = if (i == 0) baseEntry.leadingTrimmedMs else 0L,
                    wordTimings = emptyList()
                )
            )
            cursorFrame = segEndAudio
        }
        return out
    }
}

/**
 * Pure JVM-testable Fish API chunk planner.
 */
object FishApiChunkPlanner {

    fun planSegments(
        segments: List<TtsSegment>,
        targetSameBlockChars: Int = FishApiProtocol.TARGET_SAME_BLOCK_CHARS,
        targetCrossBlockChars: Int = FishApiProtocol.TARGET_CROSS_BLOCK_CHARS,
        maxChunkChars: Int = FishApiProtocol.MAX_CHUNK_CHARS
    ): List<FishPlannedChunk> {
        val safeMax = maxChunkChars.coerceIn(200, 4000)
        val out = ArrayList<FishPlannedChunk>(segments.size / 2 + 1)

        var curText = StringBuilder()
        var curSegIndices = ArrayList<Int>()
        var curSegWeights = ArrayList<Int>()
        var curLastBlock = -1

        fun flush() {
            if (curText.isEmpty() || curSegIndices.isEmpty()) return
            out.add(
                FishPlannedChunk(
                    planIndex = out.size,
                    text = curText.toString().trim(),
                    segmentIndices = curSegIndices.toList(),
                    segmentCharWeights = curSegWeights.toList()
                )
            )
            curText = StringBuilder()
            curSegIndices = ArrayList()
            curSegWeights = ArrayList()
            curLastBlock = -1
        }

        for (seg in segments) {
            val clean = seg.speakText.trim()
            if (clean.isEmpty()) continue

            if (clean.length > safeMax) {
                flush()
                val pieces = splitLongText(clean, safeMax)
                for (piece in pieces) {
                    if (piece.isNotBlank()) {
                        out.add(
                            FishPlannedChunk(
                                planIndex = out.size,
                                text = piece,
                                segmentIndices = listOf(seg.index),
                                segmentCharWeights = listOf(piece.length)
                            )
                        )
                    }
                }
                continue
            }

            if (curText.isEmpty()) {
                curText.append(clean)
                curSegIndices.add(seg.index)
                curSegWeights.add(clean.length)
                curLastBlock = seg.blockIndex
                continue
            }

            val projectedLen = curText.length + 1 + clean.length
            val sameBlock = seg.blockIndex == curLastBlock
            val canMergeSameBlock = sameBlock && projectedLen <= targetSameBlockChars
            val canMergeShortCrossBlock = !sameBlock &&
                curText.length < FishApiProtocol.SHORT_MERGE_THRESHOLD_CHARS &&
                projectedLen <= targetCrossBlockChars &&
                curSegIndices.size < FishApiProtocol.MAX_CROSS_BLOCK_SEGMENTS

            if (canMergeSameBlock || canMergeShortCrossBlock) {
                curText.append(' ').append(clean)
                curSegIndices.add(seg.index)
                curSegWeights.add(clean.length)
                curLastBlock = seg.blockIndex
            } else {
                flush()
                curText.append(clean)
                curSegIndices.add(seg.index)
                curSegWeights.add(clean.length)
                curLastBlock = seg.blockIndex
            }
        }
        flush()
        return out
    }

    fun findPlanIndexForSegment(planned: List<FishPlannedChunk>, segmentIndex: Int): Int {
        if (planned.isEmpty()) return 0
        val exact = planned.indexOfFirst { segmentIndex in it.segmentIndices }
        if (exact >= 0) return exact
        val next = planned.indexOfFirst { chunk -> chunk.segmentIndices.any { it >= segmentIndex } }
        return if (next >= 0) next else planned.lastIndex
    }

    /** Inclusive range `[startPlanIdx .. min(startPlanIdx + lookaheadChunks, lastIndex)]`. */
    fun initialPrefetchRange(startPlanIdx: Int, totalChunks: Int, lookaheadChunks: Int): IntRange {
        if (totalChunks <= 0) return IntRange.EMPTY
        val safeStart = startPlanIdx.coerceIn(0, totalChunks - 1)
        val safeEnd = (safeStart + lookaheadChunks.coerceAtLeast(0)).coerceAtMost(totalChunks - 1)
        return safeStart..safeEnd
    }

    private fun splitLongText(text: String, maxChars: Int): List<String> {
        val result = ArrayList<String>()
        var cursor = 0
        val n = text.length
        while (cursor < n) {
            while (cursor < n && text[cursor].isWhitespace()) cursor++
            if (cursor >= n) break
            if (n - cursor <= maxChars) {
                result.add(text.substring(cursor).trim())
                break
            }
            val windowEnd = cursor + maxChars
            var splitAt = -1
            for (i in windowEnd downTo (cursor + maxChars / 2)) {
                val c = text[i - 1]
                if (c == '.' || c == '!' || c == '?' || c == '。' || c == '！' || c == '？' || c == '\n') {
                    splitAt = i
                    break
                }
            }
            if (splitAt < 0) {
                for (i in windowEnd downTo (cursor + maxChars / 2)) {
                    val c = text[i - 1]
                    if (c == ',' || c == ';' || c == '、' || c == '，' || c == '；') {
                        splitAt = i
                        break
                    }
                }
            }
            if (splitAt < 0) {
                for (i in windowEnd downTo (cursor + maxChars / 3)) {
                    if (text[i - 1].isWhitespace()) {
                        splitAt = i
                        break
                    }
                }
            }
            if (splitAt <= cursor) splitAt = windowEnd
            result.add(text.substring(cursor, splitAt).trim())
            cursor = splitAt
        }
        return result
    }
}

/**
 * Bounded in-memory chunk cache keyed by full Fish chunk cache key + session fingerprint.
 */
class FishChunkMemoryBuffer(
    private val maxChunks: Int = 8
) {
    private data class Entry(
        val planIndex: Int,
        val chunk: FishCachedChunk
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)
    private var fingerprint: String = ""

    fun syncSessionFingerprint(nextFingerprint: String): Boolean = synchronized(lock) {
        if (fingerprint == nextFingerprint) return@synchronized false
        fingerprint = nextFingerprint
        entries.clear()
        true
    }

    fun get(cacheKey: String): FishCachedChunk? = synchronized(lock) {
        entries[cacheKey]?.chunk
    }

    fun put(cacheKey: String, planIndex: Int, chunk: FishCachedChunk, activePlanIndex: Int) = synchronized(lock) {
        entries[cacheKey] = Entry(planIndex = planIndex, chunk = chunk)
        trimLocked(activePlanIndex)
    }

    fun trimAround(activePlanIndex: Int) = synchronized(lock) {
        trimLocked(activePlanIndex)
    }

    fun size(): Int = synchronized(lock) { entries.size }

    fun clear() = synchronized(lock) {
        entries.clear()
        fingerprint = ""
    }

    private fun trimLocked(activePlanIndex: Int) {
        while (entries.size > maxChunks) {
            val victimKey = entries.entries
                .maxByOrNull { (_, e) -> kotlin.math.abs(e.planIndex - activePlanIndex) }
                ?.key ?: break
            entries.remove(victimKey)
        }
    }
}
