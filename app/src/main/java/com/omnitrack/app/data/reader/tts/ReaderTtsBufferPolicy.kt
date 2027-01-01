package com.omnitrack.app.data.reader.tts

/**
 * Pure JVM-testable window & byte-budget helper for the 3-tier Edge-TTS buffer.
 * Extracted from ReaderTtsController.kt to keep file sizes below the 800-line cap.
 */
object ReaderTtsBufferPolicy {
    const val MAX_RAM_MP3_BYTES = 6L * 1024L * 1024L // 6 MB (~16 min @ 48 kbps)
    const val MAX_RAM_PCM_BYTES = 3L * 1024L * 1024L // 3 MB active PCM window
    const val MIN_AHEAD_CHUNKS = 18
    const val MAX_AHEAD_CHUNKS = 56
    const val MIN_AHEAD_CHARS = 5_500
    const val PREV_PAGE_CHARS = 2_000
    const val BYTES_PER_SEC_48KBPS = 6_000f

    fun computeAheadWindowEnd(playIdx: Int, segmentCharLengths: IntArray): Int {
        if (segmentCharLengths.isEmpty()) return 0
        val last = segmentCharLengths.lastIndex
        val safePlay = playIdx.coerceIn(0, last)
        if (safePlay >= last) return last
        val minEnd = (safePlay + MIN_AHEAD_CHUNKS).coerceAtMost(last)
        val maxEnd = (safePlay + MAX_AHEAD_CHUNKS).coerceAtMost(last)
        var chars = 0
        var end = minEnd
        for (i in (safePlay + 1)..maxEnd) {
            chars += segmentCharLengths[i]
            end = i
            if (i >= minEnd && chars >= MIN_AHEAD_CHARS) break
        }
        return end
    }

    fun computePrevWindowStart(playIdx: Int, segmentCharLengths: IntArray): Int {
        if (segmentCharLengths.isEmpty()) return 0
        val safePlay = playIdx.coerceIn(0, segmentCharLengths.lastIndex)
        var chars = 0
        var start = safePlay
        for (i in (safePlay - 1) downTo 0) {
            chars += segmentCharLengths[i]
            start = i
            if (chars >= PREV_PAGE_CHARS) break
        }
        return start
    }

    fun pickEvictionKey(
        keys: Collection<Int>,
        playIdx: Int,
        protectedStart: Int,
        protectedEnd: Int
    ): Int? {
        if (keys.isEmpty()) return null
        val outside = keys.filter { it < protectedStart || it > protectedEnd }
        val pool = outside.ifEmpty { keys }
        return pool.maxByOrNull { kotlin.math.abs(it - playIdx) }
    }

    fun estimateDurationSec(mp3ByteLength: Int, fallbackTextLength: Int = 0): Float {
        return if (mp3ByteLength > 0) {
            mp3ByteLength / BYTES_PER_SEC_48KBPS
        } else {
            (fallbackTextLength / 15f).coerceAtLeast(0.4f)
        }
    }

    /**
     * Dynamic priority selector for the 2-worker Edge-TTS pool.
     * - Strictly fetches `playIdx` alone FIRST (no prefetch steals bandwidth on cold start/seek).
     * - Then fetches `playIdx + 1..winEnd` in strict ascending order.
     * - Only backfills `prevStart..playIdx - 1` once >= 6 ahead chunks (or end of chapter) are cached.
     */
    fun selectNextPriorityMissingChunk(
        playIdx: Int,
        winEnd: Int,
        prevStart: Int,
        cachedKeys: Set<Int>,
        inFlightKeys: Set<Int>,
        isPlayHeadReady: Boolean
    ): Int? {
        if (playIdx !in cachedKeys && playIdx !in inFlightKeys) return playIdx
        if (!isPlayHeadReady) return null
        for (i in (playIdx + 1)..winEnd) {
            if (i !in cachedKeys && i !in inFlightKeys) return i
        }
        val aheadTarget = minOf(6, (winEnd - playIdx).coerceAtLeast(0))
        val aheadReady = ((playIdx + 1)..winEnd).count { it in cachedKeys }
        if (aheadReady >= aheadTarget) {
            for (i in (playIdx - 1) downTo prevStart) {
                if (i !in cachedKeys && i !in inFlightKeys) return i
            }
        }
        return null
    }
}
