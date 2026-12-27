package com.omnitrack.app.ui.screens.reader

import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.ParsedChapterContent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderContinuousScrollPlannerTest {

    private fun fakeChapter(index: Int, wordCount: Int, blockCount: Int = 2): ParsedChapterContent {
        val blocks = (0 until blockCount).map { b ->
            EpubBlock.Paragraph(chapterIndex = index, text = "Chapter $index block $b")
        }
        return ParsedChapterContent(
            chapterIndex = index,
            title = "Section ${index + 1}",
            blocks = blocks,
            wordCount = wordCount,
            charCount = wordCount * 5,
            footnotesById = emptyMap(),
            anchorToBlockIndex = emptyMap()
        )
    }

    @Test
    fun loadTrailingChapters_mergesMultipleShortFrontMatterPages() = runBlocking {
        // Simulates front-matter split into tiny spine files (Copyright, Title, Epigraph, Prologue)
        val chapters = listOf(
            fakeChapter(0, wordCount = 40, blockCount = 2),
            fakeChapter(1, wordCount = 30, blockCount = 1),
            fakeChapter(2, wordCount = 15, blockCount = 1),
            fakeChapter(3, wordCount = 120, blockCount = 3),
            fakeChapter(4, wordCount = 2500, blockCount = 20),
            fakeChapter(5, wordCount = 2800, blockCount = 22)
        )
        val trailing = ReaderContinuousScrollPlanner.loadTrailingChapters(
            activeChapterIndex = 0,
            totalChapters = chapters.size,
            loadChapter = { chapters[it] }
        )
        // Loads 1, 2, 3, and stops right after 4 crosses the 1,200-word budget (does not load 5)
        assertEquals(listOf(1, 2, 3, 4), trailing.map { it.chapterIndex })
    }

    @Test
    fun loadTrailingChapters_buffersAtLeastTwoFullChapters() = runBlocking {
        val chapters = listOf(
            fakeChapter(0, wordCount = 2200, blockCount = 25),
            fakeChapter(1, wordCount = 2400, blockCount = 25),
            fakeChapter(2, wordCount = 2100, blockCount = 25),
            fakeChapter(3, wordCount = 2300, blockCount = 25)
        )
        val trailing = ReaderContinuousScrollPlanner.loadTrailingChapters(
            activeChapterIndex = 0,
            totalChapters = chapters.size,
            loadChapter = { chapters[it] }
        )
        assertEquals(listOf(1, 2), trailing.map { it.chapterIndex })
    }

    @Test
    fun resolvePromotion_mapsExactBlockAndPixelOffsetAcrossMultipleTrailingChapters() {
        val trailing = listOf(
            fakeChapter(1, wordCount = 30, blockCount = 2), // divider @ 5, blocks @ 6..7
            fakeChapter(2, wordCount = 40, blockCount = 3)  // divider @ 8, blocks @ 9..11
        )
        // Still inside active chapter (blocks 0..4) or on first divider (5)
        assertNull(ReaderContinuousScrollPlanner.resolvePromotion(4, 120, 5, trailing))
        assertNull(ReaderContinuousScrollPlanner.resolvePromotion(5, 10, 5, trailing))

        // Inside first trailing chapter block 1
        val hit1 = ReaderContinuousScrollPlanner.resolvePromotion(7, 84, 5, trailing)
        assertNotNull(hit1)
        assertEquals(1, hit1!!.chapter.chapterIndex)
        assertEquals(1, hit1.blockIndex)
        assertEquals(84, hit1.scrollOffsetPx)
        assertEquals(0, hit1.trailingPosition)

        // Fast fling straight into second trailing chapter block 2
        val hit2 = ReaderContinuousScrollPlanner.resolvePromotion(11, 33, 5, trailing)
        assertNotNull(hit2)
        assertEquals(2, hit2!!.chapter.chapterIndex)
        assertEquals(2, hit2.blockIndex)
        assertEquals(33, hit2.scrollOffsetPx)
        assertEquals(1, hit2.trailingPosition)
    }

    @Test
    fun shouldPromoteNow_waitsForFlingSettleUnlessNearingBufferEnd() {
        val first = ReaderContinuousScrollPlanner.PromotedChapterTarget(
            chapter = fakeChapter(1, 50, 2),
            blockIndex = 0,
            scrollOffsetPx = 0,
            trailingPosition = 0
        )
        // Never interrupt active drag/fling when entering trailing[0]
        assertFalse(ReaderContinuousScrollPlanner.shouldPromoteNow(first, isScrollInProgress = true, trailingCount = 2, totalChapters = 10))
        // Immediately promote once scroll settles
        assertTrue(ReaderContinuousScrollPlanner.shouldPromoteNow(first, isScrollInProgress = false, trailingCount = 2, totalChapters = 10))
        // Proactively promote mid-scroll only once the user reaches trailing[1]
        val second = first.copy(chapter = fakeChapter(2, 50, 2), trailingPosition = 1)
        assertTrue(ReaderContinuousScrollPlanner.shouldPromoteNow(second, isScrollInProgress = true, trailingCount = 2, totalChapters = 10))
    }

    @Test
    fun resolveWindowTarget_supportsContinuousUpwardScrollIntoLeadingChapter() {
        val leading = fakeChapter(1, wordCount = 400, blockCount = 4) // indices 0..3, divider @ 4
        val trailing = listOf(fakeChapter(3, wordCount = 500, blockCount = 3)) // active @ 5..9, divider @ 10, trail @ 11..13
        assertEquals(5, ReaderContinuousScrollPlanner.leadingItemCount(leading))
        // Inside active chapter (indices 5..9) or active divider (4)
        assertNull(ReaderContinuousScrollPlanner.resolveWindowTarget(4, 0, leading, 5, trailing))
        assertNull(ReaderContinuousScrollPlanner.resolveWindowTarget(6, 12, leading, 5, trailing))
        // Scrolled up into bottom block of leading chapter (index 3)
        val upHit = ReaderContinuousScrollPlanner.resolveWindowTarget(3, 48, leading, 5, trailing)
        assertNotNull(upHit)
        assertTrue(upHit!!.isLeading)
        assertEquals(1, upHit.chapter.chapterIndex)
        assertEquals(3, upHit.blockIndex)
        assertEquals(48, upHit.scrollOffsetPx)
        // Does not interrupt fling while still at bottom of leading chapter (block 3)
        assertFalse(ReaderContinuousScrollPlanner.shouldPromoteNow(upHit, isScrollInProgress = true, trailingCount = 1, totalChapters = 10))
        // Promotes cleanly once scroll settles
        assertTrue(ReaderContinuousScrollPlanner.shouldPromoteNow(upHit, isScrollInProgress = false, trailingCount = 1, totalChapters = 10))
    }

    @Test
    fun growingWindow_mapsSpansAndVisibleChapterWithoutShiftingItems() {
        val window = listOf(
            fakeChapter(2, wordCount = 300, blockCount = 3), // items 0..2
            fakeChapter(3, wordCount = 400, blockCount = 4), // divider @ 3, items 4..7
            fakeChapter(4, wordCount = 500, blockCount = 2)  // divider @ 8, items 9..10
        )
        assertEquals(0, ReaderContinuousScrollPlanner.chapterStartItemIndex(window, 2))
        assertEquals(4, ReaderContinuousScrollPlanner.chapterStartItemIndex(window, 3))
        assertEquals(9, ReaderContinuousScrollPlanner.chapterStartItemIndex(window, 4))
        assertEquals(4, ReaderContinuousScrollPlanner.frontChapterItemDelta(window[0]))

        assertEquals(2, ReaderContinuousScrollPlanner.resolveVisibleWindowChapter(2, window)?.chapter?.chapterIndex)
        assertEquals(3, ReaderContinuousScrollPlanner.resolveVisibleWindowChapter(3, window)?.chapter?.chapterIndex)
        assertEquals(3, ReaderContinuousScrollPlanner.resolveVisibleWindowChapter(7, window)?.chapter?.chapterIndex)
        assertEquals(4, ReaderContinuousScrollPlanner.resolveVisibleWindowChapter(8, window)?.chapter?.chapterIndex)
        assertEquals(4, ReaderContinuousScrollPlanner.resolveVisibleWindowChapter(10, window)?.chapter?.chapterIndex)
    }
}
