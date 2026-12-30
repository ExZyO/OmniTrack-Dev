package com.omnitrack.app.data.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderProgressCalculatorTest {

    @Test
    fun moonStyleScreenPages_matchesRealScreenCountAndCurrentPage() {
        // Simulate Malazan Chapter One at font size 21 with Moon+ padding & line-wrap calibration:
        // Raw ratio = 89.0 screens on 760px viewport; subtracting 54px vertical padding + Moon+
        // oneLineTagHeight/3 yields ~98 real pages, and 77.5% scroll lands right on 76/98!
        val viewportH = 760.0
        val vertPad = 54.0
        val lineH = 21.0 * 1.52
        val chapterH = viewportH * 89.0
        val (topCur, totalP) = ReaderProgressCalculator.computeMoonStyleChapterPages(
            chapterHeightPx = chapterH,
            viewportHeightPx = viewportH,
            scrollTopPx = 0.0,
            verticalPaddingPx = vertPad,
            lineHeightPx = lineH
        )
        assertEquals(1, topCur)
        assertTrue("Expected ~98 pages like Moon+ (got $totalP)", totalP in 96..100)

        val scrollAt775 = chapterH * 0.775 - (viewportH - vertPad) * 0.20
        val (midCur, _) = ReaderProgressCalculator.computeMoonStyleChapterPages(
            chapterHeightPx = chapterH,
            viewportHeightPx = viewportH,
            scrollTopPx = scrollAt775,
            verticalPaddingPx = vertPad,
            lineHeightPx = lineH
        )
        assertTrue("Expected ~76/$totalP like Moon+ (got $midCur/$totalP)", midCur in 75..78)

        val (botCur, _) = ReaderProgressCalculator.computeMoonStyleChapterPages(
            chapterHeightPx = chapterH,
            viewportHeightPx = viewportH,
            scrollTopPx = chapterH - viewportH,
            verticalPaddingPx = vertPad,
            lineHeightPx = lineH
        )
        assertEquals(totalP, botCur)
    }

    @Test
    fun omnibusScreenPageStats_matchAcrossNativeAndReadiumAndIgnoreCoverSpike() {
        val chapterWords = intArrayOf(
            20, 40, 150, 300, 11_500, 12_000, 14_000, 15_000, 18_000, 20_000
        )
        val viewportH = 760.0
        val vertPad = 54.0
        val lineH = 21.0 * 1.52
        val chapterH = viewportH * 89.0
        val scrollTop = chapterH * 0.775 - (viewportH - vertPad) * 0.20
        val chFrac = (scrollTop / (chapterH - viewportH)).toFloat()

        val nativeStats = ReaderProgressCalculator.computeFooterStats(
            chapterIndex = 4,
            chapterFraction = chFrac,
            chapterWordCount = 11_500,
            chapterWordCounts = chapterWords,
            totalWordsOverride = chapterWords.sum(),
            totalChapters = chapterWords.size,
            chapterHeightPx = chapterH,
            viewportHeightPx = viewportH,
            scrollTopPx = scrollTop,
            verticalPaddingPx = vertPad,
            lineHeightPx = lineH
        )
        val readiumStats = ReaderProgressCalculator.computeFooterStats(
            chapterIndex = 4,
            chapterFraction = chFrac,
            chapterWordCount = 11_500,
            chapterWordCounts = chapterWords,
            totalWordsOverride = chapterWords.sum(),
            totalChapters = chapterWords.size,
            fallbackBookFraction = 0.99f,
            chapterHeightPx = chapterH,
            viewportHeightPx = viewportH,
            scrollTopPx = scrollTop,
            verticalPaddingPx = vertPad,
            lineHeightPx = lineH
        )

        assertEquals(nativeStats, readiumStats)
        assertTrue("Expected ~98 pages (got ${nativeStats.chPages})", nativeStats.chPages in 96..100)
        assertTrue("Expected ~76 current page (got ${nativeStats.curChPage})", nativeStats.curChPage in 75..78)
        assertTrue("Expected ~11-12 mins left at 220 wpm (got ${nativeStats.chMinsLeft})", nativeStats.chMinsLeft in 11..13)
        assertTrue("Expected measuredWordsPerScreen ~117, got ${nativeStats.measuredWordsPerScreen}", nativeStats.measuredWordsPerScreen in 110.0..125.0)

        // Cover page (20 words, 1 screen) must use calibrated/fallback words-per-screen so
        // total book pages never spike wildly when viewing a short cover or title page.
        val coverStats = ReaderProgressCalculator.computeFooterStats(
            chapterIndex = 0,
            chapterFraction = 0f,
            chapterWordCount = 20,
            chapterWordCounts = chapterWords,
            totalWordsOverride = chapterWords.sum(),
            totalChapters = chapterWords.size,
            chapterHeightPx = viewportH,
            viewportHeightPx = viewportH,
            scrollTopPx = 0.0,
            verticalPaddingPx = vertPad,
            lineHeightPx = lineH,
            calibratedWordsPerScreen = nativeStats.measuredWordsPerScreen
        )
        assertEquals(1, coverStats.chPages)
        assertEquals(1, coverStats.curChPage)
        assertEquals(nativeStats.totalPages, coverStats.totalPages)
    }

    @Test
    fun largerFontUpdatesScreenPagesWithoutDistortingReadingTime() {
        val chapterWords = intArrayOf(11_500, 12_000)
        val smallFont = ReaderProgressCalculator.computeFooterStats(
            chapterIndex = 0,
            chapterFraction = 0.5f,
            chapterWordCount = 11_500,
            chapterWordCounts = chapterWords,
            totalWordsOverride = chapterWords.sum(),
            totalChapters = chapterWords.size,
            chapterHeightPx = 700.0 * 75.0,
            viewportHeightPx = 700.0,
            scrollTopPx = 700.0 * 37.0
        )
        val largeFont = ReaderProgressCalculator.computeFooterStats(
            chapterIndex = 0,
            chapterFraction = 0.5f,
            chapterWordCount = 11_500,
            chapterWordCounts = chapterWords,
            totalWordsOverride = chapterWords.sum(),
            totalChapters = chapterWords.size,
            chapterHeightPx = 700.0 * 120.0,
            viewportHeightPx = 700.0,
            scrollTopPx = 700.0 * 59.5
        )
        assertTrue("Larger font should produce more screen pages", largeFont.chPages > smallFont.chPages)
        assertTrue("Larger font should produce more total book pages", largeFont.totalPages > smallFont.totalPages)
        assertEquals("Reading time left must stay honest regardless of font size", smallFont.chMinsLeft, largeFont.chMinsLeft)
        assertEquals("Book time left must stay honest regardless of font size", smallFont.bookMinsLeft, largeFont.bookMinsLeft)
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
        val weights = intArrayOf(20, 20, 20, 20, 20, 1000)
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
