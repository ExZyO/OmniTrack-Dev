package com.omnitrack.app.data.reader.tts

import java.util.Base64
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ModalVoicesResponse(
    val voices: List<String> = emptyList()
)

@Serializable
data class ModalVoiceUploadRequest(
    val name: String,
    @SerialName("ref_text") val refText: String,
    @SerialName("ref_audio_b64") val refAudioB64: String,
    val overwrite: Boolean = false
)

@Serializable
data class ModalVoiceUploadResponse(
    val ok: Boolean = false,
    val voice: String = "",
    @SerialName("duration_ms") val durationMs: Long = 0L,
    val voices: List<String> = emptyList()
)

@Serializable
data class ModalVoiceDeleteResponse(
    val ok: Boolean = false,
    val deleted: String = "",
    val voices: List<String> = emptyList()
)

@Serializable
data class ModalBatchRequest(
    val voice: String,
    val chunks: List<String>,
    @SerialName("bitrate_kbps") val bitrateKbps: Int = 32,
    val concurrency: Int = 32,
    val temperature: Float = 0.7f,
    @SerialName("top_p") val topP: Float = 0.8f,
    @SerialName("max_new_tokens") val maxNewTokens: Int = 1024
)

@Serializable
data class ModalBatchChunkDto(
    val index: Int = -1,
    @SerialName("duration_ms") val durationMs: Long = 0L,
    @SerialName("audio_b64") val audioB64: String = ""
)

@Serializable
data class ModalBatchResponse(
    val voice: String = "",
    val codec: String = "",
    val mime: String = "",
    @SerialName("bitrate_kbps") val bitrateKbps: Int = 32,
    @SerialName("total_duration_ms") val totalDurationMs: Long = 0L,
    @SerialName("elapsed_ms") val elapsedMs: Long = 0L,
    val chunks: List<ModalBatchChunkDto> = emptyList()
)

@Serializable
data class ModalErrorBody(
    val detail: String? = null
)

data class ModalValidatedChunk(
    val index: Int,
    val durationMs: Long,
    val oggBytes: ByteArray
)

data class ModalPlannedChunk(
    val planIndex: Int,
    val parentSegmentIndex: Int,
    val text: String
)

data class ModalBatchWindow(
    val windowIndex: Int,
    val startPlanIndex: Int,
    val chunks: List<ModalPlannedChunk>
)

class ModalTtsException(
    val userMessage: String,
    val httpCode: Int? = null,
    cause: Throwable? = null
) : Exception(userMessage, cause)

/**
 * Pure JVM-testable protocol validators, error mapper, and chunk/window planner for Modal Fish TTS.
 */
object ModalTtsProtocol {
    const val MAX_BATCH_CHUNKS_SERVER = 300
    const val DEFAULT_WINDOW_CHUNKS = 64
    const val MAX_CHUNK_CHARS_SERVER = 1500
    const val SAFE_CHUNK_CHARS = 1200
    const val MAX_CONCURRENCY = 32
    const val MAX_REF_AUDIO_BYTES = 12 * 1024 * 1024
    const val MAX_API_KEY_LEN = 200

    private val VOICE_NAME_RE = Regex("^[A-Za-z0-9_-]{1,64}$")
    private val INVISIBLE_CHARS = setOf('\ufeff', '\u200b', '\u200c', '\u200d', '\u2060', '\u00ad')

    fun normalizeBaseUrl(raw: String): String {
        return raw.trim().trimEnd('/')
    }

    /**
     * Strictly requires HTTPS so the Bearer API key is never transmitted unencrypted.
     */
    fun validateUrl(raw: String, fieldLabel: String): String? {
        val norm = normalizeBaseUrl(raw)
        if (norm.isEmpty()) return "Enter your $fieldLabel in settings."
        val lower = norm.lowercase()
        if (lower.startsWith("http://")) {
            return "$fieldLabel must use https:// so your API key is never sent unencrypted."
        }
        if (!lower.startsWith("https://")) {
            return "$fieldLabel must start with https://"
        }
        if (norm.any { it.isWhitespace() || it.code < 0x20 || it.code > 0x7E }) {
            return "$fieldLabel contains invalid spaces or characters."
        }
        val afterScheme = norm.substring("https://".length)
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = authority.substringAfterLast('@').substringBefore(':')
        if (host.isEmpty() || host.startsWith('.') || host.endsWith('.')) {
            return "$fieldLabel is missing a valid server hostname."
        }
        return null
    }

    fun sanitizeApiKey(raw: String): String {
        val filtered = buildString(raw.length) {
            for (c in raw) {
                if (c !in INVISIBLE_CHARS) append(c)
            }
        }.trim()
        return filtered.removePrefix("Bearer ").removePrefix("bearer ").trim()
    }

    fun validateApiKey(cleaned: String): String? {
        if (cleaned.isEmpty()) return "Enter your server API key."
        if (cleaned.length > MAX_API_KEY_LEN) return "API key is too long."
        if (cleaned.any { it.isWhitespace() || it.code < 0x21 || it.code > 0x7E }) {
            return "API key contains spaces or unsupported characters."
        }
        return null
    }

    fun validateVoiceName(raw: String): String? {
        val trimmed = raw.trim()
        if (!VOICE_NAME_RE.matches(trimmed)) {
            return "Voice name must be 1 to 64 characters using only letters, numbers, _ or -."
        }
        return null
    }

    fun isOggHeader(bytes: ByteArray): Boolean {
        return bytes.size >= 4 &&
            bytes[0] == 0x4F.toByte() && // 'O'
            bytes[1] == 0x67.toByte() && // 'g'
            bytes[2] == 0x67.toByte() && // 'g'
            bytes[3] == 0x53.toByte()    // 'S'
    }

    /**
     * Strictly validates a `/v1/tts/batch` response before any audio is cached or played.
     * Refuses missing indexes, duplicate indexes, empty audio, invalid non-OGG payloads, or zero duration.
     */
    fun validateBatchResponse(
        response: ModalBatchResponse,
        expectedTexts: List<String>
    ): List<ModalValidatedChunk> {
        if (expectedTexts.isEmpty()) {
            throw ModalTtsException("Nothing to generate in this batch.")
        }
        if (response.chunks.size != expectedTexts.size) {
            throw ModalTtsException(
                "Server returned ${response.chunks.size} of ${expectedTexts.size} audio chunks — refusing incomplete chapter."
            )
        }
        val byIndex = arrayOfNulls<ModalValidatedChunk>(expectedTexts.size)
        for (dto in response.chunks) {
            if (dto.index !in expectedTexts.indices) {
                throw ModalTtsException("Server returned an out-of-range chunk index (${dto.index}).")
            }
            if (byIndex[dto.index] != null) {
                throw ModalTtsException("Server returned a duplicate audio chunk (${dto.index}).")
            }
            val expectedBlank = expectedTexts[dto.index].isBlank()
            if (expectedBlank) {
                byIndex[dto.index] = ModalValidatedChunk(dto.index, 0L, ByteArray(0))
                continue
            }
            if (dto.durationMs <= 0L) {
                throw ModalTtsException("Server returned invalid audio duration for chunk ${dto.index}.")
            }
            if (dto.audioB64.isBlank()) {
                throw ModalTtsException("Server returned empty audio for chunk ${dto.index}.")
            }
            val decoded = runCatching { Base64.getDecoder().decode(dto.audioB64) }.getOrElse {
                throw ModalTtsException("Server returned unreadable audio data for chunk ${dto.index}.", cause = it)
            }
            if (!isOggHeader(decoded)) {
                throw ModalTtsException("Server returned unexpected audio format for chunk ${dto.index}.")
            }
            byIndex[dto.index] = ModalValidatedChunk(
                index = dto.index,
                durationMs = dto.durationMs,
                oggBytes = decoded
            )
        }
        val validated = ArrayList<ModalValidatedChunk>(expectedTexts.size)
        for (i in expectedTexts.indices) {
            val item = byIndex[i]
                ?: throw ModalTtsException("Missing audio chunk $i — refusing incomplete chapter.")
            validated.add(item)
        }
        return validated
    }

    fun mapHttpError(code: Int, serverDetail: String?): String {
        val detail = serverDetail?.trim()?.take(180).orEmpty()
        return when (code) {
            400 -> if (detail.isNotEmpty()) "Request rejected: $detail" else "Server rejected the request. Check your settings."
            401, 403 -> "Wrong API key. Check your Modal server API key in settings."
            404 -> if (detail.isNotEmpty()) detail else "Selected voice was not found on the server. Refresh your voice list."
            409 -> if (detail.isNotEmpty()) detail else "A voice with that name already exists."
            413 -> "Reference audio file is too large (maximum 12 MB)."
            502, 503, 504 -> "Voice server failed to generate audio. Check your Modal usage or try again."
            else -> if (detail.isNotEmpty()) "Server error ($code): $detail" else "Server returned error $code."
        }
    }
}

/**
 * Pure JVM-testable bounded in-memory window cache keyed by full window cache key.
 * Prevents stale audio after voice/server/settings changes AND prevents unbounded RAM
 * growth on long multi-window chapters (later windows stay on disk until needed).
 */
class ModalWindowMemoryBuffer(
    private val maxWindows: Int = 2
) {
    private data class Entry(
        val windowIndex: Int,
        val chunks: List<ModalValidatedChunk>
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>(4, 0.75f, true)
    private var fingerprint: String = ""

    fun syncSessionFingerprint(nextFingerprint: String): Boolean = synchronized(lock) {
        if (fingerprint == nextFingerprint) return@synchronized false
        fingerprint = nextFingerprint
        entries.clear()
        true
    }

    fun get(cacheKey: String): List<ModalValidatedChunk>? = synchronized(lock) {
        entries[cacheKey]?.chunks
    }

    fun put(cacheKey: String, windowIndex: Int, chunks: List<ModalValidatedChunk>, activeWindowIndex: Int) =
        synchronized(lock) {
            entries[cacheKey] = Entry(windowIndex = windowIndex, chunks = chunks)
            trimLocked(activeWindowIndex)
        }

    fun trimAround(activeWindowIndex: Int) = synchronized(lock) {
        trimLocked(activeWindowIndex)
    }

    fun size(): Int = synchronized(lock) { entries.size }

    fun clear() = synchronized(lock) {
        entries.clear()
        fingerprint = ""
    }

    private fun trimLocked(activeWindowIndex: Int) {
        while (entries.size > maxWindows) {
            val victimKey = entries.entries
                .maxByOrNull { (_, e) -> kotlin.math.abs(e.windowIndex - activeWindowIndex) }
                ?.key ?: break
            entries.remove(victimKey)
        }
    }
}

/**
 * Pure JVM-testable chunk planner: splits any segment exceeding `maxChunkChars` on sentence/word
 * boundaries without losing its `parentSegmentIndex`, then groups into atomic windows (default 64).
 */
object ModalTtsBatchPlanner {

    fun planSegments(
        segments: List<TtsSegment>,
        maxChunkChars: Int = ModalTtsProtocol.SAFE_CHUNK_CHARS
    ): List<ModalPlannedChunk> {
        val limit = maxChunkChars.coerceIn(200, ModalTtsProtocol.MAX_CHUNK_CHARS_SERVER)
        val out = ArrayList<ModalPlannedChunk>(segments.size)
        for (seg in segments) {
            val clean = seg.speakText.trim()
            if (clean.isEmpty()) continue
            if (clean.length <= limit) {
                out.add(ModalPlannedChunk(out.size, seg.index, clean))
            } else {
                val pieces = splitLongText(clean, limit)
                for (piece in pieces) {
                    if (piece.isNotBlank()) {
                        out.add(ModalPlannedChunk(out.size, seg.index, piece))
                    }
                }
            }
        }
        return out
    }

    fun buildWindows(
        planned: List<ModalPlannedChunk>,
        windowSize: Int = ModalTtsProtocol.DEFAULT_WINDOW_CHUNKS
    ): List<ModalBatchWindow> {
        if (planned.isEmpty()) return emptyList()
        val safeWin = windowSize.coerceIn(1, ModalTtsProtocol.MAX_BATCH_CHUNKS_SERVER)
        val windows = ArrayList<ModalBatchWindow>((planned.size + safeWin - 1) / safeWin)
        var start = 0
        var idx = 0
        while (start < planned.size) {
            val end = (start + safeWin).coerceAtMost(planned.size)
            windows.add(
                ModalBatchWindow(
                    windowIndex = idx++,
                    startPlanIndex = start,
                    chunks = planned.subList(start, end)
                )
            )
            start = end
        }
        return windows
    }

    fun findFirstPlanIndexForSegment(planned: List<ModalPlannedChunk>, segmentIndex: Int): Int {
        if (planned.isEmpty()) return 0
        val hit = planned.indexOfFirst { it.parentSegmentIndex >= segmentIndex }
        return if (hit >= 0) hit else planned.lastIndex
    }

    private fun splitLongText(text: String, maxChars: Int): List<String> {
        val result = ArrayList<String>()
        var cursor = 0
        val n = text.length
        while (cursor < n) {
            while (cursor < n && text[cursor].isWhitespace()) cursor++
            if (cursor >= n) break
            val remaining = n - cursor
            if (remaining <= maxChars) {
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
