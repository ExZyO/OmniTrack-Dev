package com.omnitrack.app.data.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderProgressCalculatorTest {

    @Test
    fun omnibusWordWeightedBookProgress_matchesAcrossNativeAndReadium() {
        // Simulate an omnibus: short front matter (cover/title/TOC/epigraphs) + huge chapters
        val chapterWords = intArrayOf(
            20, 40, 150, 300, 11_500, 12_000, 14_000, 15_000, 18_000, 20_000
        )
        // Reader is 60% through Chapter One (index 4, 11,500 words)
        val chFrac = 0.60f
        val nativeStats = ReaderProgressCalculator.computeFooterStats(
            chapterIndex = 4,
            chapterFraction = chFrac,
            chapterWordCount = 11_500,
            chapterWordCounts = chapterWords,
            totalWordsOverride = chapterWords.sum(),
            totalChapters = chapterWords.size
        )
        val readiumStats = ReaderProgressCalculator.computeFooterStats(
            chapterIndex = 4,
            chapterFraction = chFrac,
            chapterWordCount = 11_500,
            chapterWordCounts = chapterWords,
            totalWordsOverride = chapterWords.sum(),
            totalChapters = chapterWords.size,
            fallbackBookFraction = 0.99f // must be ignored when chapterWordCounts is present
        )

        assertEquals(nativeStats, readiumStats)
        // Equal chapter weighting would have falsely reported (4.6 / 10) = 46%!
        // Word-weighted truth: (20+40+150+300 + 0.60*11500) / 91010 = 7410 / 91010 = ~8.14%
        assertEquals(7410.0 / 91010.0, nativeStats.bookFraction.toDouble(), 0.002)
        assertEquals(46, nativeStats.chPages)
        assertEquals(28, nativeStats.curChPage)
    }

    @Test
    fun nativeChapterFraction_reachesZeroAtTopAndOneAtBottom() {
        val weights = intArrayOf(100, 500, 50, 400, 200)
        val topFrac = ReaderProgressCalculator.computeNativeChapterFraction(
            blockWeights = weights,
            firstVisibleBlockIndex = 0,
            firstVisibleItemScrollOffsetPx = 0,
            firstVisibleItemSizePx = 200,
            lastVisibleBlockIndex = 1,
            lastVisibleItemVisiblePx = 300,
            lastVisibleItemSizePx = 500,
            canScrollForward = true
        )
        assertEquals(0f, topFrac, 0.0001f)

        val bottomFrac = ReaderProgressCalculator.computeNativeChapterFraction(
            blockWeights = weights,
            firstVisibleBlockIndex = 3,
            firstVisibleItemScrollOffsetPx = 120,
            firstVisibleItemSizePx = 400,
            lastVisibleBlockIndex = 4,
            lastVisibleItemVisiblePx = 200,
            lastVisibleItemSizePx = 200,
            canScrollForward = false
        )
        assertEquals(1f, bottomFrac, 0.0001f)
    }

    @Test
    fun nativeChapterFraction_weightsByBlockLengthNotBlockCount() {
        // 5 short dialogue lines (20 chars each) followed by 1 long narrative block (1000 chars)
        val weights = intArrayOf(20, 20, 20, 20, 20, 1000)
        // Sitting right at the start of block 5 (after the 5 short lines):
        // Old block-count math falsely said 5/6 = 83% through the chapter!
        // True text progress: only 100 / 1100 (~9-15% depending on viewport).
        val frac = ReaderProgressCalculator.computeNativeChapterFraction(
            blockWeights = weights,
            firstVisibleBlockIndex = 5,
            firstVisibleItemScrollOffsetPx = 0,
            firstVisibleItemSizePx = 1000,
            lastVisibleBlockIndex = 5,
            lastVisibleItemVisiblePx = 200,
            lastVisibleItemSizePx = 1000,
            canScrollForward = true
        )
        assertTrue("Expected word-weighted frac < 0.25, got $frac", frac < 0.25f)
        assertTrue("Expected word-weighted frac > 0.08, got $frac", frac > 0.08f)
    }

    @Test
    fun scrubberInverseRoundTripsWordWeightedPosition() {
        val chapterWords = intArrayOf(50, 200, 12_000, 8_000)
        val originalBookFrac = ReaderProgressCalculator.computeBookProgressFraction(
            chapterIndex = 2,
            chapterFraction = 0.5f,
            chapterWordCounts = chapterWords,
            totalChapters = chapterWords.size
        )
        val (resolvedCh, resolvedInner) = ReaderProgressCalculator.resolveChapterAndFractionForBookProgress(
            bookFraction = originalBookFrac,
            chapterWordCounts = chapterWords,
            totalChapters = chapterWords.size
        )
        assertEquals(2, resolvedCh)
        assertEquals(0.5f, resolvedInner, 0.002f)
    }
}
