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

    /** CSS `rgb(r,g,b)` string from an Android ARGB color int (JVM-safe). */
    fun cssColorRgb(colorArgb: Int): String {
        val r = (colorArgb ushr 16) and 0xFF
        val g = (colorArgb ushr 8) and 0xFF
        val b = colorArgb and 0xFF
        return "rgb($r,$g,$b)"
    }

    /** CSS `rgba(r,g,b,a)` string from an Android ARGB color int (JVM-safe). */
    fun cssColorRgba(colorArgb: Int, alpha: Double): String {
        val r = (colorArgb ushr 16) and 0xFF
        val g = (colorArgb ushr 8) and 0xFF
        val b = colorArgb and 0xFF
        val a = "%.3f".format(java.util.Locale.US, alpha.coerceIn(0.0, 1.0))
            .trimEnd('0').trimEnd('.')
        return "rgba($r,$g,$b,$a)"
    }

    /**
     * Inline SVG data-URI wave pattern tinted to [colorArgb] for real wavy
     * underlines inside Readium's HTML decoration boxes.
     */
    fun wavyUnderlineDataUri(colorArgb: Int): String {
        val hex = "%02X%02X%02X".format(
            java.util.Locale.US,
            (colorArgb ushr 16) and 0xFF,
            (colorArgb ushr 8) and 0xFF,
            colorArgb and 0xFF
        )
        // Single-quoted CSS url('...') with %22 inside SVG so inline HTML style="..."
        // attributes are never prematurely terminated by a double quote.
        return "url('data:image/svg+xml," +
            "%3Csvg xmlns=%22http://www.w3.org/2000/svg%22 width=%2212%22 height=%225%22 viewBox=%220 0 12 5%22%3E" +
            "%3Cpath d=%22M0 3 Q3 0.5 6 3 T12 3%22 fill=%22none%22 stroke=%22%23$hex%22 stroke-width=%221.6%22 stroke-linecap=%22round%22/%3E" +
            "%3C/svg%3E')"
    }

    /**
     * Converts a CSS viewport rect (`getBoundingClientRect()` inside `vw x vh`)
     * into a host-relative anchor point `(xPx, yPx)` positioned at the horizontal
     * center and top edge of the selection/highlight. Completely bypasses
     * Readium's `RectF.adjustedToViewport()` bug (#837).
     */
    fun cssRectToHostAnchor(
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        viewportWidth: Double,
        viewportHeight: Double,
        hostWidthPx: Float,
        hostHeightPx: Float
    ): Pair<Float, Float>? {
        if (viewportWidth <= 0.0 || viewportHeight <= 0.0 ||
            hostWidthPx <= 0f || hostHeightPx <= 0f
        ) return null
        if (!left.isFinite() || !top.isFinite() || !right.isFinite() || !bottom.isFinite()) {
            return null
        }
        val cxCss = ((left + right) * 0.5).coerceIn(0.0, viewportWidth)
        val anchorYCss = top.coerceIn(0.0, viewportHeight)
        val xPx = (cxCss / viewportWidth * hostWidthPx).toFloat()
        val yPx = (anchorYCss / viewportHeight * hostHeightPx).toFloat()
        return xPx to yPx
    }

    /**
     * Winner selector for overlapping highlight hit-test candidates:
     * shortest span first (innermost nested wins even if outer has a note),
     * then notes above plain highlights, then newest (highest) id.
     */
    data class HighlightHitCandidate(
        val id: Long,
        val spanLength: Int,
        val hasNote: Boolean
    )

    fun pickSmallestHighlightHit(candidates: List<HighlightHitCandidate>): Long? =
        candidates.minWithOrNull(
            compareBy<HighlightHitCandidate> { it.spanLength }
                .thenByDescending { if (it.hasNote) 1 else 0 }
                .thenByDescending { it.id }
        )?.id

    /**
     * Finds an existing highlight in [chapterIndex] whose exact text and
     * locator context match a fresh WebView selection, so re-selecting the
     * identical span updates in place instead of inserting a duplicate.
     * Subsets or supersets never match and therefore create nested highlights.
     */
    fun <T> findExactHighlightMatch(
        chapterIndex: Int,
        selectedText: String,
        selectionBefore: String?,
        selectionAfter: String?,
        selectionLocatorJson: String?,
        highlights: List<T>,
        hlChapterIndex: (T) -> Int,
        hlSelectedText: (T) -> String,
        hlLocatorJson: (T) -> String?,
        extractBeforeAfter: (String?) -> Pair<String?, String?>
    ): T? {
        val normSel = selectedText.trim()
        if (normSel.isEmpty()) return null
        val sameText = highlights.filter { hl ->
            hlChapterIndex(hl) == chapterIndex && hlSelectedText(hl).trim() == normSel
        }
        if (sameText.isEmpty()) return null
        if (!selectionLocatorJson.isNullOrBlank()) {
            val exactJson = sameText.firstOrNull { hlLocatorJson(it) == selectionLocatorJson }
            if (exactJson != null) return exactJson
        }
        val selBefore = selectionBefore?.takeLast(24)?.trim().orEmpty()
        val selAfter = selectionAfter?.take(24)?.trim().orEmpty()
        if (selBefore.isNotEmpty() || selAfter.isNotEmpty()) {
            val contextMatch = sameText.firstOrNull { hl ->
                val (hb, ha) = extractBeforeAfter(hlLocatorJson(hl))
                val normHb = hb?.takeLast(24)?.trim().orEmpty()
                val normHa = ha?.take(24)?.trim().orEmpty()
                (normHb.isNotEmpty() || normHa.isNotEmpty()) &&
                    (selBefore.isEmpty() || normHb.isEmpty() || normHb.endsWith(selBefore.takeLast(12)) || selBefore.endsWith(normHb.takeLast(12))) &&
                    (selAfter.isEmpty() || normHa.isEmpty() || normHa.startsWith(selAfter.take(12)) || selAfter.startsWith(normHa.take(12)))
            }
            if (contextMatch != null) return contextMatch
        }
        // Only fall back to bare text match when unambiguous (1 match with no conflicting context).
        return sameText.singleOrNull { hl ->
            val (hb, ha) = extractBeforeAfter(hlLocatorJson(hl))
            (selBefore.isEmpty() || hb.isNullOrBlank()) && (selAfter.isEmpty() || ha.isNullOrBlank())
        }
    }

    data class TextContext(val before: String, val highlight: String, val after: String)

    /**
     * Build locator text context (before/highlight/after) for [matchText]
     * inside a chapter's plain [chapterText]. Falls back to the raw match
     * with empty context when it cannot be found verbatim.
     */
    private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

    private fun normalizeSmartPunct(s: String): String =
        s.replace('\u2018', '\'').replace('\u2019', '\'')
            .replace('\u201C', '"').replace('\u201D', '"')

    /**
     * All char start indices of [query] inside [chapterText] honoring
     * [caseSensitive], [wholeWord], and smart-quote parity, capped at [maxCount].
     */
    fun findAllOccurrenceIndices(
        chapterText: String,
        query: String,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false,
        maxCount: Int = 80
    ): List<Int> {
        val q = normalizeSmartPunct(query.trim())
        if (q.isEmpty() || chapterText.isEmpty() || maxCount <= 0) return emptyList()
        val hay = normalizeSmartPunct(chapterText)
        val out = ArrayList<Int>(minOf(maxCount, 16))
        var from = 0
        while (from <= hay.length - q.length && out.size < maxCount) {
            val idx = hay.indexOf(q, from, ignoreCase = !caseSensitive)
            if (idx < 0) break
            val end = idx + q.length
            val okWhole = !wholeWord || (
                (idx == 0 || !isWordChar(hay[idx - 1])) &&
                    (end >= hay.length || !isWordChar(hay[end]))
                )
            if (okWhole) {
                out.add(idx)
                from = end.coerceAtLeast(idx + 1)
            } else {
                from = idx + 1
            }
        }
        return out
    }

    /**
     * Char index of the [occurrence]-th (0-based) match of [query] in
     * [chapterText], honoring [caseSensitive], [wholeWord], and smart quotes.
     */
    fun occurrenceIndex(
        chapterText: String,
        query: String,
        occurrence: Int,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false
    ): Int {
        val q = normalizeSmartPunct(query.trim())
        if (q.isEmpty() || occurrence < 0) return -1
        val hay = normalizeSmartPunct(chapterText)
        var from = 0
        var seen = 0
        while (from <= hay.length - q.length) {
            val idx = hay.indexOf(q, from, ignoreCase = !caseSensitive)
            if (idx < 0) return -1
            val end = idx + q.length
            val okWhole = !wholeWord || (
                (idx == 0 || !isWordChar(hay[idx - 1])) &&
                    (end >= hay.length || !isWordChar(hay[end]))
                )
            if (okWhole) {
                if (seen == occurrence) return idx
                seen++
                from = end.coerceAtLeast(idx + 1)
            } else {
                from = idx + 1
            }
        }
        return -1
    }

    fun textContext(
        chapterText: String,
        matchText: String,
        contextChars: Int = 48,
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
            val cIdx = collapsed.indexOf(head, ignoreCase = true)
            if (cIdx < 0) return TextContext("", match.substringBefore('\n').take(200), "")
            return TextContext(
                before = collapsed.substring(maxOf(0, cIdx - contextChars), cIdx),
                highlight = collapsed.substring(cIdx, minOf(collapsed.length, cIdx + head.length)),
                after = collapsed.substring(
                    minOf(collapsed.length, cIdx + head.length),
                    minOf(collapsed.length, cIdx + head.length + contextChars)
                )
            )
        }
        // Keep before/highlight/after strictly within a single paragraph (never crossing '\n')
        // so Readium's TextQuoteAnchor matches the WebView DOM verbatim even when a highlight
        // sits right after <p> or right before </p>.
        val rawEnd = minOf(chapterText.length, idx + match.length)
        val rawHl = chapterText.substring(idx, rawEnd)
        val paraEnd = rawHl.indexOf('\n').let { nl -> if (nl >= 0) idx + nl else rawEnd }
        val finalHl = chapterText.substring(idx, paraEnd).take(500)
        val finalEnd = idx + finalHl.length
        val rawBefore = chapterText.substring(maxOf(0, idx - contextChars), idx)
        val rawAfter = chapterText.substring(finalEnd, minOf(chapterText.length, finalEnd + contextChars))
        return TextContext(
            before = rawBefore.substringAfterLast('\n'),
            highlight = finalHl,
            after = rawAfter.substringBefore('\n')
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
