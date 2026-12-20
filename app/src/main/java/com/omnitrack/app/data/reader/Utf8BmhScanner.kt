package com.omnitrack.app.data.reader

/**
 * Pure JVM-testable zero-decode UTF-8 Boyer-Moore-Horspool (BMH) scanner.
 *
 * Scans raw UTF-8 chapter bytes inside a reusable `ByteArray` without allocating any `String`
 * or `CharArray`, tracking exact UTF-16 `Char` offsets incrementally across matches (including
 * 2/3-byte curly quotes, em-dashes, CJK chars, and 4-byte emoji surrogate pairs).
 *
 * Safe for any pure-ASCII query without `'`/`"` and with no active replace rules because
 * UTF-8 is self-synchronizing (bytes `0x00..0x7F` never appear inside multi-byte sequences).
 */
object Utf8BmhScanner {

    private val LOWER_TABLE = ByteArray(256) { idx ->
        if (idx in 65..90) (idx + 32).toByte() else idx.toByte()
    }

    private fun isWordCharCodePoint(cp: Int): Boolean {
        return cp == '_'.code || Character.isLetterOrDigit(cp)
    }

    private fun decodePrevCodePoint(buf: ByteArray, beforeIdx: Int): Int {
        if (beforeIdx <= 0) return -1
        val prev = buf[beforeIdx - 1].toInt() and 0xFF
        if ((prev and 0x80) == 0) return prev
        var start = beforeIdx - 1
        while (start > 0 && (buf[start].toInt() and 0xC0) == 0x80) start--
        return decodeCodePointAt(buf, start, beforeIdx)
    }

    private fun decodeCodePointAt(buf: ByteArray, idx: Int, limit: Int): Int {
        if (idx < 0 || idx >= limit) return -1
        val b0 = buf[idx].toInt() and 0xFF
        return when {
            (b0 and 0x80) == 0 -> b0
            (b0 and 0xE0) == 0xC0 && idx + 1 < limit -> {
                ((b0 and 0x1F) shl 6) or (buf[idx + 1].toInt() and 0x3F)
            }
            (b0 and 0xF0) == 0xE0 && idx + 2 < limit -> {
                ((b0 and 0x0F) shl 12) or
                    ((buf[idx + 1].toInt() and 0x3F) shl 6) or
                    (buf[idx + 2].toInt() and 0x3F)
            }
            (b0 and 0xF8) == 0xF0 && idx + 3 < limit -> {
                ((b0 and 0x07) shl 18) or
                    ((buf[idx + 1].toInt() and 0x3F) shl 12) or
                    ((buf[idx + 2].toInt() and 0x3F) shl 6) or
                    (buf[idx + 3].toInt() and 0x3F)
            }
            else -> b0
        }
    }

    /**
     * Counts exact UTF-16 `Char` units in `buf[from until to)`.
     * - Every non-continuation byte (`(b & 0xC0) != 0x80`) starts 1 code point (+1 UTF-16 char).
     * - Every 4-byte UTF-8 lead byte (`(b & 0xF8) == 0xF0`) adds +1 extra char (surrogate pair).
     */
    fun countUtf16Chars(buf: ByteArray, from: Int, to: Int): Int {
        var chars = 0
        var i = from
        while (i < to) {
            val b = buf[i].toInt() and 0xFF
            if ((b and 0xC0) != 0x80) {
                chars++
                if ((b and 0xF8) == 0xF0) chars++
            }
            i++
        }
        return chars
    }

    /**
     * Scans `bytes[0 until length)` using Boyer-Moore-Horspool and appends hits directly into [out].
     */
    fun scanChapterBytes(
        bytes: ByteArray,
        length: Int,
        chapterIndex: Int,
        asciiNeedle: ByteArray,
        caseSensitive: Boolean,
        wholeWord: Boolean,
        isAhead: Boolean,
        reverseEmit: Boolean,
        out: SearchHitTable,
        isCancelled: () -> Boolean = { false }
    ) {
        val m = asciiNeedle.size
        if (m <= 0 || length < m) return

        val skip = IntArray(256) { m }
        for (k in 0 until m - 1) {
            val nb = asciiNeedle[k].toInt() and 0xFF
            skip[nb] = m - 1 - k
            if (!caseSensitive && nb in 97..122) {
                skip[nb - 32] = m - 1 - k
            }
        }
        val lastIdx = m - 1
        val lastNeedle = asciiNeedle[lastIdx]
        val limit = length - m
        val target = if (reverseEmit) SearchHitTable(32, out.maxStoredHits) else out

        var occ = 0
        var i = 0
        var trackedBytePos = 0
        var trackedCharPos = 0
        var iterGuard = 0

        while (i <= limit) {
            if ((++iterGuard and 0x3FFF) == 0 && isCancelled()) break
            val tailRaw = bytes[i + lastIdx]
            val tailFold = if (caseSensitive) tailRaw else LOWER_TABLE[tailRaw.toInt() and 0xFF]
            if (tailFold == lastNeedle) {
                var j = lastIdx - 1
                while (j >= 0) {
                    val cb = bytes[i + j]
                    val fcb = if (caseSensitive) cb else LOWER_TABLE[cb.toInt() and 0xFF]
                    if (fcb != asciiNeedle[j]) break
                    j--
                }
                if (j < 0) {
                    val boundaryOk = if (!wholeWord) {
                        true
                    } else {
                        val leftOk = i == 0 || !isWordCharCodePoint(decodePrevCodePoint(bytes, i))
                        val rightOk = (i + m >= length) || !isWordCharCodePoint(decodeCodePointAt(bytes, i + m, length))
                        leftOk && rightOk
                    }
                    if (boundaryOk) {
                        trackedCharPos += countUtf16Chars(bytes, trackedBytePos, i)
                        trackedBytePos = i
                        target.addHit(chapterIndex, trackedCharPos, trackedCharPos + m, occ, isAhead)
                        occ++
                        i += m
                        continue
                    }
                }
            }
            val shiftByte = bytes[i + lastIdx].toInt() and 0xFF
            i += skip[shiftByte]
        }

        if (reverseEmit && !isCancelled()) {
            for (k in target.size - 1 downTo 0) {
                out.addHit(
                    chapterIndex = target.chapterIndices[k],
                    charStart = target.charStarts[k],
                    charEnd = target.charEnds[k],
                    occurrenceInChapter = target.occurrencesInChapter[k],
                    isAhead = false
                )
            }
            val overflow = target.totalMatchCount - target.size
            if (overflow > 0) out.addOverflowCount(overflow)
        }
    }
}
