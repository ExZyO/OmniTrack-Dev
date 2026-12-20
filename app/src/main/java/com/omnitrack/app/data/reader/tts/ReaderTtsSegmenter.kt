package com.omnitrack.app.data.reader.tts

import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.ReaderTextReplacer

enum class TtsDivideMode(val key: String, val label: String) {
    PARAGRAPH("PARAGRAPH", "Paragraph"),
    COMMA("COMMA", "Comma (,)"),
    FULL_STOP("FULL_STOP", "Full stop (.)"),
    PAGE("PAGE", "Page");

    companion object {
        fun fromKey(raw: String): TtsDivideMode =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: FULL_STOP
    }
}

data class TtsSegment(
    val index: Int,
    val blockIndex: Int,
    val startOffsetInBlock: Int,
    val endOffsetInBlock: Int,
    val displayText: String,
    val speakText: String
)

/**
 * Pure JVM-testable text segmenter for Read Aloud. Keeps display offsets aligned 1:1 with
 * rendered blocks while applying TTS pronunciation filters strictly to `speakText`.
 */
object ReaderTtsSegmenter {

    private val ABBREVIATIONS = setOf(
        "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "vs", "etc", "e.g", "i.e", "no", "vol", "ch"
    )
    private val CLOSING_QUOTES = setOf('"', '\'', '\u201D', '\u2019', ')', ']', '」', '』', '”', '’')
    private val SPEAKABLE_CHECK = Regex("""[\p{L}\p{N}]""")

    fun buildSegments(
        blocks: List<EpubBlock>,
        divideMode: TtsDivideMode,
        compiledReplaceRules: List<CompiledReplaceRule> = emptyList(),
        compiledTtsFilters: List<CompiledReplaceRule> = emptyList()
    ): List<TtsSegment> {
        val out = ArrayList<TtsSegment>(blocks.size * 2)
        if (blocks.isEmpty()) return out

        fun emitRange(blockIndex: Int, fullText: String, rawStart: Int, rawEnd: Int) {
            var s = rawStart.coerceIn(0, fullText.length)
            var e = rawEnd.coerceIn(s, fullText.length)
            while (s < e && fullText[s].isWhitespace()) s++
            while (e > s && fullText[e - 1].isWhitespace()) e--
            if (e <= s) return
            val displaySlice = fullText.substring(s, e)
            val filtered = if (compiledTtsFilters.isEmpty()) {
                displaySlice
            } else {
                ReaderTextReplacer.apply(displaySlice, compiledTtsFilters)
            }.trim()
            if (filtered.isEmpty() || !SPEAKABLE_CHECK.containsMatchIn(filtered)) return
            out.add(
                TtsSegment(
                    index = out.size,
                    blockIndex = blockIndex,
                    startOffsetInBlock = s,
                    endOffsetInBlock = e,
                    displayText = displaySlice,
                    speakText = filtered
                )
            )
        }

        blocks.forEachIndexed { blkIdx, blk ->
            val text = when (blk) {
                is EpubBlock.Paragraph -> if (compiledReplaceRules.isEmpty()) blk.text else ReaderTextReplacer.applyToParagraph(blk, compiledReplaceRules).text
                is EpubBlock.Heading -> if (compiledReplaceRules.isEmpty()) blk.text else ReaderTextReplacer.apply(blk.text, compiledReplaceRules)
                is EpubBlock.StyledBox -> blk.combinedPlainText(compiledReplaceRules)
                else -> return@forEachIndexed
            }
            if (text.isBlank()) return@forEachIndexed

            when (divideMode) {
                TtsDivideMode.PARAGRAPH -> emitRange(blkIdx, text, 0, text.length)
                TtsDivideMode.PAGE -> {
                    val ranges = splitByMaxLength(text, maxChars = 420)
                    ranges.forEach { r -> emitRange(blkIdx, text, r.first, r.last + 1) }
                }
                TtsDivideMode.FULL_STOP -> {
                    val ranges = splitBySentences(text, splitOnComma = false)
                    ranges.forEach { r -> emitRange(blkIdx, text, r.first, r.last + 1) }
                }
                TtsDivideMode.COMMA -> {
                    val ranges = splitBySentences(text, splitOnComma = true)
                    ranges.forEach { r -> emitRange(blkIdx, text, r.first, r.last + 1) }
                }
            }
        }
        return out
    }

    private fun splitBySentences(text: String, splitOnComma: Boolean): List<IntRange> {
        val ranges = ArrayList<IntRange>()
        var segStart = 0
        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]
            val isHardBreak = c == '\n'
            val isSentenceEnd = c == '.' || c == '!' || c == '?' || c == '。' || c == '！' || c == '？'
            val isCommaBreak = splitOnComma && (c == ',' || c == ';' || c == '、' || c == '，' || c == '；')

            if (isHardBreak) {
                if (i > segStart) ranges.add(segStart until i)
                segStart = i + 1
                i++
                continue
            }

            if (isSentenceEnd) {
                // Skip ellipses ("...") and decimal numbers ("3.14")
                if (c == '.') {
                    val prevIsDot = i > 0 && text[i - 1] == '.'
                    val nextIsDot = i + 1 < n && text[i + 1] == '.'
                    val prevIsDigit = i > 0 && text[i - 1].isDigit()
                    val nextIsDigit = i + 1 < n && text[i + 1].isDigit()
                    if (prevIsDot || nextIsDot || (prevIsDigit && nextIsDigit)) {
                        i++
                        continue
                    }
                    if (isAbbreviationEndingAt(text, i)) {
                        i++
                        continue
                    }
                }
                var endIdx = i + 1
                while (endIdx < n && text[endIdx] in CLOSING_QUOTES) endIdx++
                val atBoundary = endIdx >= n || text[endIdx].isWhitespace() || c in setOf('。', '！', '？')
                if (atBoundary) {
                    if (endIdx > segStart) ranges.add(segStart until endIdx)
                    segStart = endIdx
                    i = endIdx
                    continue
                }
            } else if (isCommaBreak && (i - segStart) >= 12) {
                var endIdx = i + 1
                while (endIdx < n && text[endIdx] in CLOSING_QUOTES) endIdx++
                if (endIdx > segStart) ranges.add(segStart until endIdx)
                segStart = endIdx
                i = endIdx
                continue
            }
            i++
        }
        if (segStart < n) {
            ranges.add(segStart until n)
        }
        return ranges
    }

    private fun isAbbreviationEndingAt(text: String, dotIndex: Int): Boolean {
        var wordStart = dotIndex
        while (wordStart > 0 && text[wordStart - 1].isLetter()) {
            wordStart--
        }
        val word = text.substring(wordStart, dotIndex).lowercase()
        if (word.isEmpty()) return false
        if (word in ABBREVIATIONS) return true
        // Single uppercase initial (e.g., "J. K. Rowling")
        if (word.length == 1 && text[wordStart].isUpperCase()) return true
        return false
    }

    private fun splitByMaxLength(text: String, maxChars: Int): List<IntRange> {
        if (text.length <= maxChars) return listOf(0 until text.length)
        val sentenceRanges = splitBySentences(text, splitOnComma = false)
        val merged = ArrayList<IntRange>()
        var curStart = -1
        var curEnd = -1
        for (r in sentenceRanges) {
            if (curStart < 0) {
                curStart = r.first
                curEnd = r.last + 1
            } else if ((r.last + 1 - curStart) <= maxChars) {
                curEnd = r.last + 1
            } else {
                merged.add(curStart until curEnd)
                curStart = r.first
                curEnd = r.last + 1
            }
        }
        if (curStart >= 0) merged.add(curStart until curEnd)
        return merged
    }

    fun findSegmentForBlock(segments: List<TtsSegment>, blockIndex: Int): Int {
        if (segments.isEmpty()) return 0
        val hit = segments.indexOfFirst { it.blockIndex >= blockIndex }
        return if (hit >= 0) hit else segments.lastIndex
    }

    fun findPrevPageSegmentIndex(
        segments: List<TtsSegment>,
        firstVisibleBlock: Int,
        currentSegIdx: Int
    ): Int {
        if (segments.isEmpty()) return 0
        val before = segments.indexOfLast { it.blockIndex < firstVisibleBlock }
        if (before >= 0) return before
        return (currentSegIdx - 5).coerceAtLeast(0)
    }

    fun findNextPageSegmentIndex(
        segments: List<TtsSegment>,
        lastVisibleBlock: Int,
        currentSegIdx: Int
    ): Int {
        if (segments.isEmpty()) return 0
        val after = segments.indexOfFirst { it.blockIndex > lastVisibleBlock }
        if (after >= 0) return after
        return (currentSegIdx + 5).coerceAtMost(segments.lastIndex)
    }

    private fun normalizeChar1to1(c: Char): Char = when (c) {
        '\u2019', '\u2018', '\u02BC' -> '\''
        '\u201C', '\u201D' -> '"'
        '\u00A0' -> ' '
        else -> c.lowercaseChar()
    }

    private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit()

    private fun findWordBoundaryMatch(
        normHaystack: String,
        normNeedle: String,
        startIdx: Int,
        endExclusive: Int
    ): Int {
        val maxStart = (endExclusive - normNeedle.length).coerceAtMost(normHaystack.length - normNeedle.length)
        var i = startIdx.coerceAtLeast(0)
        while (i <= maxStart) {
            val found = normHaystack.indexOf(normNeedle, startIndex = i)
            if (found < 0 || found > maxStart) return -1
            val matchEnd = found + normNeedle.length
            val leftOk = found == 0 || !isWordChar(normHaystack[found - 1])
            val rightOk = matchEnd >= normHaystack.length || !isWordChar(normHaystack[matchEnd])
            if (leftOk && rightOk) return found
            i = found + 1
        }
        return -1
    }

    /**
     * Forward-only, word-boundary-safe word matcher for Read Aloud highlights.
     * - Normalizes curly quotes/apostrophes & NBSP 1:1 (exact UTF-16 offset parity).
     * - Strips leading/trailing punctuation from `wordText`.
     * - Treats any non-alphanumeric char as a boundary (`"well"` matches `"well-known"`, `"in"` never matches `"think"`).
     * - Never rewinds to index `0`: returns `null` when unmatched so `wordCursor` stays put and the next word recovers.
     */
    fun matchWordRangeInSegment(
        segmentDisplayText: String,
        wordText: String,
        searchFrom: Int
    ): IntRange? {
        if (wordText.isBlank() || segmentDisplayText.isEmpty()) return null
        var ns = 0
        var ne = wordText.length
        while (ns < ne && !isWordChar(wordText[ns])) ns++
        while (ne > ns && !isWordChar(wordText[ne - 1])) ne--
        val trimmedRaw = if (ne > ns) wordText.substring(ns, ne) else wordText.trim()
        if (trimmedRaw.isEmpty()) return null

        val normNeedle = buildString(trimmedRaw.length) {
            for (c in trimmedRaw) append(normalizeChar1to1(c))
        }
        if (normNeedle.isEmpty() || normNeedle.length > segmentDisplayText.length) return null

        val normHaystack = buildString(segmentDisplayText.length) {
            for (c in segmentDisplayText) append(normalizeChar1to1(c))
        }
        val safeFrom = searchFrom.coerceIn(0, normHaystack.length)
        val tightEnd = (safeFrom + maxOf(normNeedle.length * 4, 48)).coerceAtMost(normHaystack.length)

        val idx = findWordBoundaryMatch(normHaystack, normNeedle, safeFrom, tightEnd)
            .takeIf { it >= 0 }
            ?: findWordBoundaryMatch(normHaystack, normNeedle, safeFrom, normHaystack.length)
        return if (idx >= 0) {
            idx until (idx + normNeedle.length).coerceAtMost(segmentDisplayText.length)
        } else null
    }
}
