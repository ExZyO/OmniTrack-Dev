package com.omnitrack.app.data.reader

import kotlin.math.abs

/**
 * Pure, Android/Readium-free calibration + matching logic for the Readium
 * canvas, unit-tested on the JVM. Keep every "magic number" for parity here.
 */
object ReadiumParityLogic {

    /**
     * Native renders fontSizeSp directly as sp. Readium's fontSize is a
     * factor around a ~16px base, so sp/21 (the old mapping, treating the
     * native default as 1.0) rendered visibly smaller than native at the
     * same setting. sp/16.5 makes the same setting land at ~the same
     * visual size (21sp -> ~1.27x of the 16px base).
     */
    fun fontSizeFactor(fontSizeSp: Float): Double =
        (fontSizeSp / 16.5).coerceIn(0.5, 2.5)

    /**
     * Readium pageMargins is a factor around its default margin (1.0).
     * The exact default px is not documented for 3.1.2, so keep the
     * defensible calibration that the native default 22dp == factor 1.0
     * rather than inventing a px value.
     */
    fun pageMarginsFactor(horizontalMarginDp: Float): Double =
        (horizontalMarginDp / 22.0).coerceIn(0.2, 3.0)

    /** Paragraph spacing dp -> em at the current font size (1em ~= font px). */
    fun paragraphSpacingEm(paragraphSpacingDp: Float, fontSizeSp: Float): Double =
        (paragraphSpacingDp / fontSizeSp.coerceAtLeast(1f)).toDouble().coerceIn(0.0, 3.0)

    /**
     * Stepped pinch like native: every accumulated 6% zoom step moves the
     * font by exactly 1sp (clamped 12..42), carrying the remainder.
     * Returns (newFontSp, remainingAccumulatedFactor).
     */
    fun steppedPinchFont(currentFontSp: Int, accumulatedFactor: Float): Pair<Int, Float> {
        var size = currentFontSp.coerceIn(12, 42)
        var accum = accumulatedFactor
        if (accum.isNaN() || accum <= 0f) return size to 1f
        while (accum >= 1.06f) {
            accum /= 1.06f
            size = (size + 1).coerceIn(12, 42)
        }
        while (accum <= 0.94f) {
            accum /= 0.94f
            size = (size - 1).coerceIn(12, 42)
        }
        return size to accum
    }

    fun normalizeHref(raw: String): String =
        raw.substringBefore('#').substringBefore('?')
            .replace('\\', '/').trimStart('/').lowercase()

    fun hrefsMatch(a: String, b: String): Boolean {
        val na = normalizeHref(a)
        val nb = normalizeHref(b)
        return na.isNotBlank() && nb.isNotBlank() &&
            (na == nb || na.endsWith("/$nb") || nb.endsWith("/$na"))
    }

    /**
     * Tight bookmark match (native: same chapter+block, offset <=60px).
     * Readium: same resource href and chapter progression within 0.0005
     * so scrolling even slightly hides the corner bookmark immediately
     * and re-tapping adds a bookmark at the new exact spot instead of
     * removing a nearby one. Null progression on either side never matches
     * unless the serialized locators are identical.
     */
    const val BOOKMARK_MATCH_TOLERANCE = 0.0005

    fun bookmarkMatches(
        bookmarkHref: String?,
        bookmarkChapterProgression: Double?,
        bookmarkLocatorJson: String?,
        currentHref: String?,
        currentChapterProgression: Double?,
        currentLocatorJson: String?
    ): Boolean {
        if (!bookmarkLocatorJson.isNullOrBlank() &&
            bookmarkLocatorJson == currentLocatorJson
        ) return true
        if (bookmarkHref == null || currentHref == null) return false
        if (!hrefsMatch(bookmarkHref, currentHref)) return false
        val bp = bookmarkChapterProgression ?: return false
        val cp = currentChapterProgression ?: return false
        return abs(bp - cp) <= BOOKMARK_MATCH_TOLERANCE
    }

    /** Formats a reading position as `currentPage/totalPages` matching native history. */
    fun formatPageRatio(progression: Float, totalWords: Int, chapterCount: Int): String {
        val effectiveWords = if (totalWords > 0) totalWords else chapterCount.coerceAtLeast(1) * 250
        val totalPages = kotlin.math.max(1, (effectiveWords / 250.0).let { kotlin.math.round(it).toInt() })
        val currentPage = kotlin.math.round(totalPages * progression.coerceIn(0f, 1f)).toInt()
            .coerceIn(1, totalPages)
        return "$currentPage/$totalPages"
    }

    /**
     * Pure ordering key for highlight decorations: plain highlights first
     * (notes paint on top), and within each group longest first (outer -> inner)
     * so smaller nested highlights paint above larger outer highlights.
     */
    fun <T> sortHighlightsOuterToInnerNotesOnTop(
        highlights: List<T>,
        hasNoteOrImage: (T) -> Boolean,
        spanLength: (T) -> Int,
        id: (T) -> Long
    ): List<T> = highlights.sortedWith(
        compareBy<T> { if (hasNoteOrImage(it)) 1 else 0 }
            .thenByDescending { spanLength(it) }
            .thenBy { id(it) }
    )

    data class TextContext(val before: String, val highlight: String, val after: String)

    /**
     * Build locator text context (before/highlight/after) for [matchText]
     * inside a chapter's plain [chapterText]. Falls back to the raw match
     * with empty context when it cannot be found verbatim.
     */
    /**
     * Char index of the [occurrence]-th (0-based) case-insensitive
     * occurrence of [query] in [chapterText], or -1. Search hits carry
     * occurrenceInChapter; without this, same-chapter Next/Prev jumps
     * always land on the first match.
     */
    fun occurrenceIndex(chapterText: String, query: String, occurrence: Int): Int {
        val q = query.trim()
        if (q.isEmpty() || occurrence < 0) return -1
        var from = 0
        var seen = 0
        while (from <= chapterText.length - q.length) {
            val idx = chapterText.indexOf(q, from, ignoreCase = true)
            if (idx < 0) return -1
            if (seen == occurrence) return idx
            seen++
            from = idx + q.length.coerceAtLeast(1)
        }
        return -1
    }

    fun textContext(
        chapterText: String,
        matchText: String,
        contextChars: Int = 80,
        startIndex: Int = -1
    ): TextContext {
        val match = matchText.trim()
        if (match.isEmpty()) return TextContext("", "", "")
        val idx = if (startIndex in chapterText.indices) startIndex
            else chapterText.indexOf(match, ignoreCase = true)
        if (idx < 0) {
            // Try a whitespace-collapsed probe head, common for snippets.
            val head = match.replace(Regex("\\s+"), " ").take(40)
            val collapsed = chapterText.replace(Regex("\\s+"), " ")
            val cIdx = collapsed.indexOf(head)
            if (cIdx < 0) return TextContext("", match.take(200), "")
            return TextContext(
                before = collapsed.substring(maxOf(0, cIdx - contextChars), cIdx),
                highlight = head,
                after = collapsed.substring(
                    minOf(collapsed.length, cIdx + head.length),
                    minOf(collapsed.length, cIdx + head.length + contextChars)
                )
            )
        }
        return TextContext(
            before = chapterText.substring(maxOf(0, idx - contextChars), idx),
            // Slice the exact chapter substring (preserves its casing)
            // rather than echoing the raw query, so the locator text
            // anchor matches the page verbatim.
            highlight = chapterText.substring(
                idx,
                minOf(chapterText.length, idx + match.length)
            ).take(500),
            after = chapterText.substring(
                minOf(chapterText.length, idx + match.length),
                minOf(chapterText.length, idx + match.length + contextChars)
            )
        )
    }

    /** Chapter progression (0..1) for a char offset inside chapter text. */
    fun progressionForChar(charOffset: Int, chapterChars: Int): Double =
        if (chapterChars <= 0) 0.0
        else (charOffset.toDouble() / chapterChars).coerceIn(0.0, 1.0)

    /** Best-effort native block index for a chapter progression. */
    fun blockIndexForProgression(progression: Double, blockCount: Int): Int =
        if (blockCount <= 0) 0
        else (progression.coerceIn(0.0, 1.0) * blockCount).toInt()
            .coerceIn(0, blockCount - 1)

    /**
     * Weighted whole-book fraction -> (chapterIndex, chapterProgression)
     * using real per-chapter word counts; even split when counts unknown.
     */
    fun fractionToChapter(
        fraction: Float,
        chapterWordCounts: List<Int>,
        chapterCount: Int
    ): Pair<Int, Double> {
        val count = chapterCount.coerceAtLeast(1)
        val f = fraction.coerceIn(0f, 1f).toDouble()
        val total = chapterWordCounts.sumOf { it.coerceAtLeast(0) }
        if (total <= 0 || chapterWordCounts.size < count) {
            val scaled = f * count
            val idx = scaled.toInt().coerceIn(0, count - 1)
            return idx to (scaled - idx).coerceIn(0.0, 1.0)
        }
        var target = f * total
        for (i in 0 until count) {
            val words = chapterWordCounts[i].coerceAtLeast(0)
            if (target < words || i == count - 1) {
                val inner = if (words > 0) (target / words).coerceIn(0.0, 1.0) else 0.0
                return i to inner
            }
            target -= words
        }
        return (count - 1) to 1.0
    }
}
