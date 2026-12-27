package com.omnitrack.app.ui.screens.reader

import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.ParsedChapterContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinuousScrollJumpGuardTest {

    private fun fakeChapter(idx: Int, blockCount: Int): ParsedChapterContent =
        ParsedChapterContent(
            chapterIndex = idx,
            title = "Chapter $idx",
            blocks = List(blockCount) { b -> EpubBlock.Paragraph(idx, "Ch $idx Block $b") },
            wordCount = blockCount * 20,
            charCount = blockCount * 100,
            footnotesById = emptyMap(),
            anchorToBlockIndex = emptyMap()
        )

    @Test
    fun backwardPrebuffer_blockedWhileProgrammaticJumpIsPendingOrScrolling() {
        assertFalse(
            ReaderContinuousScrollPlanner.shouldAllowBackwardPrebuffer(
                continuousEnabled = true,
                hasPendingJumpScroll = true,
                isScrollInProgress = false
            )
        )
        assertFalse(
            ReaderContinuousScrollPlanner.shouldAllowBackwardPrebuffer(
                continuousEnabled = true,
                hasPendingJumpScroll = false,
                isScrollInProgress = true
            )
        )
        assertFalse(
            ReaderContinuousScrollPlanner.shouldAllowBackwardPrebuffer(
                continuousEnabled = false,
                hasPendingJumpScroll = false,
                isScrollInProgress = false
            )
        )
        assertTrue(
            ReaderContinuousScrollPlanner.shouldAllowBackwardPrebuffer(
                continuousEnabled = true,
                hasPendingJumpScroll = false,
                isScrollInProgress = false
            )
        )
    }

    @Test
    fun silentPromotion_blockedDuringPendingJumpOrPreUserScrollOrPostShiftGrace() {
        assertFalse(
            ReaderContinuousScrollPlanner.shouldAllowSilentPromotion(
                hasUserScrolledSinceReset = true,
                hasPendingJumpScroll = true,
                hasActiveSelection = false,
                pendingFrontShiftDelta = 0,
                firstVisibleItemIndex = 0,
                expectedPostShiftIndex = -1,
                isScrollInProgress = false,
                nowMs = 10_000L,
                suppressPromotionUntilMs = 0L
            )
        )
        assertFalse(
            ReaderContinuousScrollPlanner.shouldAllowSilentPromotion(
                hasUserScrolledSinceReset = false,
                hasPendingJumpScroll = false,
                hasActiveSelection = false,
                pendingFrontShiftDelta = 0,
                firstVisibleItemIndex = 0,
                expectedPostShiftIndex = -1,
                isScrollInProgress = false,
                nowMs = 10_000L,
                suppressPromotionUntilMs = 0L
            )
        )
        assertFalse(
            ReaderContinuousScrollPlanner.shouldAllowSilentPromotion(
                hasUserScrolledSinceReset = true,
                hasPendingJumpScroll = false,
                hasActiveSelection = false,
                pendingFrontShiftDelta = 0,
                firstVisibleItemIndex = 20,
                expectedPostShiftIndex = -1,
                isScrollInProgress = false,
                nowMs = 1_000L,
                suppressPromotionUntilMs = 1_350L
            )
        )
        assertTrue(
            ReaderContinuousScrollPlanner.shouldAllowSilentPromotion(
                hasUserScrolledSinceReset = true,
                hasPendingJumpScroll = false,
                hasActiveSelection = false,
                pendingFrontShiftDelta = 0,
                firstVisibleItemIndex = 25,
                expectedPostShiftIndex = -1,
                isScrollInProgress = true,
                nowMs = 1_100L,
                suppressPromotionUntilMs = 1_350L
            )
        )
    }

    @Test
    fun backwardPrependDelta_keepsJumpedChapterAtExactStartItemIndex() {
        val ch213 = fakeChapter(213, 12)
        val ch214 = fakeChapter(214, 15)
        val ch215 = fakeChapter(215, 10)

        val afterJumpWindow = listOf(ch214, ch215)
        assertEquals(0, ReaderContinuousScrollPlanner.chapterStartItemIndex(afterJumpWindow, 214))

        val delta = ReaderContinuousScrollPlanner.frontChapterItemDelta(ch213)
        assertEquals(13, delta)
        val afterPrependWindow = listOf(ch213, ch214, ch215)
        assertEquals(13, ReaderContinuousScrollPlanner.chapterStartItemIndex(afterPrependWindow, 214))
        val visible = ReaderContinuousScrollPlanner.resolveVisibleWindowChapter(13, afterPrependWindow)
        assertEquals(214, visible?.chapter?.chapterIndex)
    }
}

