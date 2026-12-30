package com.omnitrack.app.data.reader

import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Unified, honest reading position snapshot shared by BOTH Native and Readium renderers:
 * - Page numbers use Moon+ Reader style real screen pages (how many screens the chapter and
 *   book take at the current font size, line spacing, margins, and screen dimensions).
 * - Book progress percentage & remaining reading time stay strictly word-weighted so changing
 *   font size never distorts progress % or hours/minutes left.
 */
data class ReaderProgressSnapshot(
    val chapterFraction: Float,
    val bookFraction: Float,
    val curChPage: Int,
    val chPages: Int,
    val currentPage: Int,
    val totalPages: Int,
    val chMinsLeft: Int,
    val bookMinsLeft: Int,
    val measuredWordsPerScreen: Double = 0.0
)

object ReaderProgressCalculator {

    private const val WORDS_PER_MINUTE = 220.0
    private const val MIN_WORDS_PER_SCREEN = 45.0
    private const val MAX_WORDS_PER_SCREEN = 650.0
    private const val DEFAULT_WORDS_PER_SCREEN = 120.0

    /**
     * Typography-based starting estimate of words per screen before a prose chapter has been
     * measured, matching real rendered screen density across phone/tablet widths and font sizes.
     */
    fun estimateWordsPerScreen(
        viewportWidthDp: Float,
        viewportHeightDp: Float,
        fontSizeSp: Float,
        lineHeightMultiplier: Float,
        horizontalMarginDp: Float
    ): Double {
        if (viewportWidthDp <= 0f || viewportHeightDp <= 0f || fontSizeSp <= 0f) {
            return DEFAULT_WORDS_PER_SCREEN
        }
        val contentWidthDp = (viewportWidthDp - horizontalMarginDp * 2f).coerceAtLeast(120f)
        val safeFont = fontSizeSp.coerceIn(10f, 48f)
        val safeLineMul = lineHeightMultiplier.coerceIn(1.0f, 2.6f)
        val charsPerLine = contentWidthDp / (safeFont * 0.48)
        val linesPerScreen = viewportHeightDp / (safeFont * safeLineMul)
        val charsPerScreen = charsPerLine * linesPerScreen * 0.86
        return (charsPerScreen / 5.7).coerceIn(MIN_WORDS_PER_SCREEN, MAX_WORDS_PER_SCREEN)
    }

    /**
     * Moon+ Reader exact screen-page calculation (`A.getPageHeight()` subtracting vertical page
     * padding + `BaseEBook.getTxtViewPageCount` adding `pages * oneLineTagHeight / 3` for
     * unsplit bottom lines + `getEbookCurPageInChapter`).
     */
    fun computeMoonStyleChapterPages(
        chapterHeightPx: Double,
        viewportHeightPx: Double,
        scrollTopPx: Double,
        verticalPaddingPx: Double = 0.0,
        lineHeightPx: Double = 0.0
    ): Pair<Int, Int> {
        if (!chapterHeightPx.isFinite() || !viewportHeightPx.isFinite() ||
            chapterHeightPx <= 1.0 || viewportHeightPx <= 1.0
        ) {
            return 1 to 1
        }
        val safePad = verticalPaddingPx.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        // Single-screen chapters (cover, title page, short epigraph) that fit inside the viewport stay 1/1.
        if (chapterHeightPx <= viewportHeightPx * 1.06) return 1 to 1
        val effectivePageHeightPx = (viewportHeightPx - safePad).coerceAtLeast(viewportHeightPx * 0.55).coerceAtLeast(1.0)
        val rawPages = chapterHeightPx / effectivePageHeightPx
        if (rawPages <= 1.06) return 1 to 1
        // Moon+ BaseEBook.getTxtViewPageCount: adds (pageCount * oneLineTagHeight / 3) for bottom line wraps.
        val safeLineH = lineHeightPx.takeIf { it.isFinite() && it > 0.0 } ?: (effectivePageHeightPx / 24.0)
        val oneLineTagH = safeLineH * 0.88
        val lineAdjustPx = if (rawPages > 3.0) {
            (rawPages * oneLineTagH) / 3.0
        } else if (rawPages > 2.0) {
            oneLineTagH / 2.0
        } else {
            0.0
        }
        val adjustedHeightPx = chapterHeightPx + lineAdjustPx
        val chPages = ceil((adjustedHeightPx / effectivePageHeightPx) - 0.04).toInt().coerceAtLeast(1)
        if (chPages <= 1) return 1 to 1
        val safeScroll = scrollTopPx.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
        if (safeScroll <= 2.0) return 1 to chPages
        if (safeScroll + viewportHeightPx >= chapterHeightPx - 4.0) return chPages to chPages
        val curPage = ((((safeScroll + effectivePageHeightPx * 0.20) * chPages.toDouble()) / chapterHeightPx).toInt() + 1)
            .coerceIn(1, chPages)
        return curPage to chPages
    }

    /**
     * Computes visual/text progression weights for each block in a chapter so Native scroll
     * fraction reflects real reading volume (not raw block count where a 1-word dialogue line
     * counted the same as a 250-word paragraph).
     */
    fun computeBlockWeights(blocks: List<EpubBlock>): IntArray {
        if (blocks.isEmpty()) return IntArray(0)
        return IntArray(blocks.size) { i ->
            when (val b = blocks[i]) {
                is EpubBlock.Paragraph -> b.text.length.coerceAtLeast(16)
                is EpubBlock.Heading -> b.text.length.coerceAtLeast(24)
                is EpubBlock.StyledBox -> b.combinedPlainText().length.coerceAtLeast(24)
                is EpubBlock.Illustration -> if (b.isIcon) 40 else 420
                is EpubBlock.Table -> b.rows.sumOf { row ->
                    row.sumOf { cell -> cell.length.coerceAtLeast(8) }
                }.coerceAtLeast(60)
                is EpubBlock.Divider -> 32
            }
        }
    }

    /**
     * Computes a smooth 0..1 intra-chapter scroll fraction for Native LazyColumn that matches
     * Readium's `scrollTop / (scrollHeight - clientHeight)` scale:
     * - 0.0 when scrolled to the very top of the chapter
     * - 1.0 when the bottom of the chapter reaches the bottom of the viewport
     * - Word/character-weighted interpolation with partial first/last item visibility in between.
     */
    fun computeNativeChapterFraction(
        blockWeights: IntArray,
        firstVisibleBlockIndex: Int,
        firstVisibleItemScrollOffsetPx: Int,
        firstVisibleItemSizePx: Int,
        lastVisibleBlockIndex: Int,
        lastVisibleItemVisiblePx: Int,
        lastVisibleItemSizePx: Int,
        canScrollForward: Boolean
    ): Float {
        if (blockWeights.isEmpty()) return 0f
        val safeFirst = firstVisibleBlockIndex.coerceIn(0, blockWeights.lastIndex)
        if (safeFirst == 0 && firstVisibleItemScrollOffsetPx <= 0) return 0f
        if (!canScrollForward) return 1f

        var totalWeight = 0L
        var weightBeforeFirst = 0L
        val safeLast = lastVisibleBlockIndex.coerceIn(safeFirst, blockWeights.lastIndex)
        var weightBeforeLast = 0L
        for (i in blockWeights.indices) {
            val w = blockWeights[i].coerceAtLeast(1).toLong()
            if (i < safeFirst) weightBeforeFirst += w
            if (i < safeLast) weightBeforeLast += w
            totalWeight += w
        }
        if (totalWeight <= 0L) return 0f

        val firstFrac = if (firstVisibleItemSizePx > 0) {
            (firstVisibleItemScrollOffsetPx.toDouble() / firstVisibleItemSizePx.toDouble()).coerceIn(0.0, 1.0)
        } else 0.0
        val topWeight = weightBeforeFirst.toDouble() + blockWeights[safeFirst].coerceAtLeast(1) * firstFrac

        val lastFrac = if (lastVisibleItemSizePx > 0) {
            (lastVisibleItemVisiblePx.toDouble() / lastVisibleItemSizePx.toDouble()).coerceIn(0.0, 1.0)
        } else 1.0
        val bottomWeight = (weightBeforeLast.toDouble() + blockWeights[safeLast].coerceAtLeast(1) * lastFrac)
            .coerceIn(topWeight, totalWeight.toDouble())

        val visibleWeight = (bottomWeight - topWeight).coerceAtLeast(1.0)
        val scrollableWeight = (totalWeight.toDouble() - visibleWeight)
        if (scrollableWeight <= 1.0) {
            return (topWeight / totalWeight.toDouble()).toFloat().coerceIn(0f, 1f)
        }
        return (topWeight / scrollableWeight).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Computes word-weighted whole-book progress (0..1) from chapter word counts, used identically
     * by Native and Readium once the book index is ready.
     */
    fun computeBookProgressFraction(
        chapterIndex: Int,
        chapterFraction: Float,
        chapterWordCounts: IntArray?,
        totalChapters: Int,
        fallbackBookFraction: Float? = null
    ): Float {
        val clampedChFrac = chapterFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        if (chapterWordCounts != null && chapterWordCounts.isNotEmpty()) {
            val clampedCh = chapterIndex.coerceIn(0, chapterWordCounts.lastIndex)
            var totalWords = 0L
            var wordsBefore = 0L
            for (i in chapterWordCounts.indices) {
                val w = chapterWordCounts[i].coerceAtLeast(1).toLong()
                if (i < clampedCh) wordsBefore += w
                totalWords += w
            }
            if (totalWords > 0L) {
                val curChWords = chapterWordCounts[clampedCh].coerceAtLeast(1).toDouble()
                val wordsRead = wordsBefore.toDouble() + curChWords * clampedChFrac.toDouble()
                return (wordsRead / totalWords.toDouble()).toFloat().coerceIn(0f, 1f)
            }
        }
        if (fallbackBookFraction != null && fallbackBookFraction.isFinite()) {
            return fallbackBookFraction.coerceIn(0f, 1f)
        }
        val safeChapters = totalChapters.coerceAtLeast(1)
        val clampedCh = chapterIndex.coerceIn(0, safeChapters - 1)
        return ((clampedCh + clampedChFrac) / safeChapters.toFloat()).coerceIn(0f, 1f)
    }

    fun computeBookProgressFraction(
        chapterIndex: Int,
        chapterFraction: Float,
        chapterWordCounts: List<Int>?,
        totalChapters: Int,
        fallbackBookFraction: Float? = null
    ): Float {
        val clampedChFrac = chapterFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        if (chapterWordCounts != null && chapterWordCounts.isNotEmpty()) {
            val clampedCh = chapterIndex.coerceIn(0, chapterWordCounts.lastIndex)
            var totalWords = 0L
            var wordsBefore = 0L
            for (i in chapterWordCounts.indices) {
                val w = chapterWordCounts[i].coerceAtLeast(1).toLong()
                if (i < clampedCh) wordsBefore += w
                totalWords += w
            }
            if (totalWords > 0L) {
                val curChWords = chapterWordCounts[clampedCh].coerceAtLeast(1).toDouble()
                val wordsRead = wordsBefore.toDouble() + curChWords * clampedChFrac.toDouble()
                return (wordsRead / totalWords.toDouble()).toFloat().coerceIn(0f, 1f)
            }
        }
        if (fallbackBookFraction != null && fallbackBookFraction.isFinite()) {
            return fallbackBookFraction.coerceIn(0f, 1f)
        }
        val safeChapters = totalChapters.coerceAtLeast(1)
        val clampedCh = chapterIndex.coerceIn(0, safeChapters - 1)
        return ((clampedCh + clampedChFrac) / safeChapters.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Computes identical Moon+ Reader style real screen-page counts and word-weighted reading
     * time left for BOTH Native and Readium.
     */
    fun computeFooterStats(
        chapterIndex: Int,
        chapterFraction: Float,
        chapterWordCount: Int,
        chapterWordCounts: IntArray?,
        totalWordsOverride: Int,
        totalChapters: Int,
        fallbackBookFraction: Float? = null,
        chapterHeightPx: Double = 0.0,
        viewportHeightPx: Double = 0.0,
        scrollTopPx: Double = 0.0,
        verticalPaddingPx: Double = 0.0,
        lineHeightPx: Double = 0.0,
        calibratedWordsPerScreen: Double = 0.0,
        fallbackWordsPerScreen: Double = DEFAULT_WORDS_PER_SCREEN
    ): ReaderProgressSnapshot {
        val chFrac = chapterFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val bookFrac = computeBookProgressFraction(
            chapterIndex = chapterIndex,
            chapterFraction = chFrac,
            chapterWordCounts = chapterWordCounts,
            totalChapters = totalChapters,
            fallbackBookFraction = fallbackBookFraction
        )
        val indexedTotalWords = chapterWordCounts
            ?.takeIf { it.isNotEmpty() }
            ?.sumOf { it.coerceAtLeast(1) }
            ?: 0
        val effectiveTotalWords = when {
            indexedTotalWords > 0 -> indexedTotalWords
            totalWordsOverride > 0 -> totalWordsOverride
            else -> (chapterWordCount.coerceAtLeast(1) * totalChapters.coerceAtLeast(1)).coerceAtLeast(1)
        }
        val effectiveChWords = chapterWordCounts
            ?.getOrNull(chapterIndex)
            ?.takeIf { it > 0 }
            ?: chapterWordCount.coerceAtLeast(1)

        val safeFallbackWps = fallbackWordsPerScreen.takeIf { it.isFinite() && it > 0.0 }
            ?.coerceIn(MIN_WORDS_PER_SCREEN, MAX_WORDS_PER_SCREEN)
            ?: DEFAULT_WORDS_PER_SCREEN
        val safeCalibratedWps = calibratedWordsPerScreen.takeIf { it.isFinite() && it > 0.0 }
            ?.coerceIn(MIN_WORDS_PER_SCREEN, MAX_WORDS_PER_SCREEN)
            ?: 0.0

        val curChPage: Int
        val chPages: Int
        var newlyMeasuredWps = 0.0
        val effectiveWps: Double

        if (chapterHeightPx > 1.0 && viewportHeightPx > 1.0) {
            val (curP, totalChP) = computeMoonStyleChapterPages(
                chapterHeightPx = chapterHeightPx,
                viewportHeightPx = viewportHeightPx,
                scrollTopPx = scrollTopPx,
                verticalPaddingPx = verticalPaddingPx,
                lineHeightPx = lineHeightPx
            )
            curChPage = curP
            chPages = totalChP
            if (effectiveChWords >= 250 && chPages >= 2) {
                newlyMeasuredWps = (effectiveChWords.toDouble() / chPages.toDouble())
                    .coerceIn(MIN_WORDS_PER_SCREEN, MAX_WORDS_PER_SCREEN)
                effectiveWps = newlyMeasuredWps
            } else {
                effectiveWps = if (safeCalibratedWps > 0.0) safeCalibratedWps else safeFallbackWps
            }
        } else {
            effectiveWps = if (safeCalibratedWps > 0.0) safeCalibratedWps else safeFallbackWps
            chPages = ceil(effectiveChWords.toDouble() / effectiveWps).toInt().coerceAtLeast(1)
            curChPage = (1.0 + (chPages - 1) * chFrac.toDouble()).roundToInt().coerceIn(1, chPages)
        }

        val currentPage: Int
        val totalPages: Int
        if (chapterWordCounts != null && chapterWordCounts.isNotEmpty()) {
            val clampedCh = chapterIndex.coerceIn(0, chapterWordCounts.lastIndex)
            var pagesBefore = 0
            var totalBookPages = 0
            for (i in chapterWordCounts.indices) {
                val p = if (i == clampedCh) {
                    chPages
                } else {
                    val w = chapterWordCounts[i].coerceAtLeast(1).toDouble()
                    if (w <= 40.0) 1 else ceil(w / effectiveWps).toInt().coerceAtLeast(1)
                }
                if (i < clampedCh) pagesBefore += p
                totalBookPages += p
            }
            totalPages = totalBookPages.coerceAtLeast(chPages)
            currentPage = (pagesBefore + curChPage).coerceIn(1, totalPages)
        } else {
            totalPages = ceil(effectiveTotalWords.toDouble() / effectiveWps).toInt().coerceAtLeast(chPages)
            currentPage = (1.0 + (totalPages - 1) * bookFrac.toDouble()).roundToInt().coerceIn(1, totalPages)
        }

        val chMinsLeft = ((effectiveChWords * (1.0 - chFrac.toDouble())) / WORDS_PER_MINUTE).roundToInt().coerceAtLeast(1)
        val bookMinsLeft = ((effectiveTotalWords * (1.0 - bookFrac.toDouble())) / WORDS_PER_MINUTE).roundToInt().coerceAtLeast(1)

        return ReaderProgressSnapshot(
            chapterFraction = chFrac,
            bookFraction = bookFrac,
            curChPage = curChPage,
            chPages = chPages,
            currentPage = currentPage,
            totalPages = totalPages,
            chMinsLeft = chMinsLeft,
            bookMinsLeft = bookMinsLeft,
            measuredWordsPerScreen = newlyMeasuredWps
        )
    }

    /**
     * Inverse of [computeBookProgressFraction] for the bottom scrubber slider so dragging to X%
     * lands on the exact same word-weighted chapter and inner chapter fraction in both engines.
     */
    fun resolveChapterAndFractionForBookProgress(
        bookFraction: Float,
        chapterWordCounts: IntArray?,
        totalChapters: Int
    ): Pair<Int, Float> {
        val clamped = bookFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        if (chapterWordCounts != null && chapterWordCounts.isNotEmpty()) {
            val totalWords = chapterWordCounts.sumOf { it.coerceAtLeast(1).toLong() }
            if (totalWords > 0L) {
                val targetWord = clamped.toDouble() * totalWords.toDouble()
                var acc = 0.0
                for (i in chapterWordCounts.indices) {
                    val w = chapterWordCounts[i].coerceAtLeast(1).toDouble()
                    if (targetWord <= acc + w || i == chapterWordCounts.lastIndex) {
                        val inner = ((targetWord - acc) / w).toFloat().coerceIn(0f, 1f)
                        return i to inner
                    }
                    acc += w
                }
            }
        }
        val safeChapters = totalChapters.coerceAtLeast(1)
        val exactPos = clamped.coerceIn(0f, 0.9999f) * safeChapters
        val targetCh = exactPos.toInt().coerceIn(0, safeChapters - 1)
        val inner = (exactPos - targetCh).coerceIn(0f, 1f)
        return targetCh to inner
    }

    /**
     * Maps a 0..1 chapter fraction back to the corresponding word-weighted block index in Native.
     */
    fun resolveBlockIndexForChapterFraction(
        blockWeights: IntArray,
        chapterFraction: Float
    ): Int {
        if (blockWeights.isEmpty()) return 0
        val clamped = chapterFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        if (clamped <= 0f) return 0
        if (clamped >= 1f) return blockWeights.lastIndex
        val total = blockWeights.sumOf { it.coerceAtLeast(1).toLong() }
        if (total <= 0L) return 0
        val target = clamped.toDouble() * total.toDouble()
        var acc = 0.0
        for (i in blockWeights.indices) {
            acc += blockWeights[i].coerceAtLeast(1).toDouble()
            if (acc >= target) return i
        }
        return blockWeights.lastIndex
    }
}
