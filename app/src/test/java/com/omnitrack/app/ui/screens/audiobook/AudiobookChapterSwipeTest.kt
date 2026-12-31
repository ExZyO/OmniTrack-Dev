package com.omnitrack.app.ui.screens.audiobook

import org.junit.Assert.assertEquals
import org.junit.Test

class AudiobookChapterSwipeTest {

    private val threshold = 100f
    private val maxDrag = 120f

    @Test
    fun `swipe left past threshold goes to next chapter`() {
        assertEquals(1, audiobookSwipeChapterDelta(-100f, threshold, canPrev = true, canNext = true))
        assertEquals(1, audiobookSwipeChapterDelta(-250f, threshold, canPrev = false, canNext = true))
    }

    @Test
    fun `swipe right past threshold goes to previous chapter`() {
        assertEquals(-1, audiobookSwipeChapterDelta(100f, threshold, canPrev = true, canNext = true))
        assertEquals(-1, audiobookSwipeChapterDelta(250f, threshold, canPrev = true, canNext = false))
    }

    @Test
    fun `short swipe springs back without skipping`() {
        assertEquals(0, audiobookSwipeChapterDelta(-99f, threshold, canPrev = true, canNext = true))
        assertEquals(0, audiobookSwipeChapterDelta(0f, threshold, canPrev = true, canNext = true))
        assertEquals(0, audiobookSwipeChapterDelta(99f, threshold, canPrev = true, canNext = true))
    }

    @Test
    fun `swipe past last or before first chapter does not skip`() {
        assertEquals(0, audiobookSwipeChapterDelta(-250f, threshold, canPrev = true, canNext = false))
        assertEquals(0, audiobookSwipeChapterDelta(250f, threshold, canPrev = false, canNext = true))
        assertEquals(0, audiobookSwipeChapterDelta(-250f, threshold, canPrev = false, canNext = false))
    }

    @Test
    fun `drag offset is damped and clamped`() {
        assertEquals(-65f, audiobookSwipeDragOffset(-100f, true, true, maxDrag), 0.001f)
        assertEquals(65f, audiobookSwipeDragOffset(100f, true, true, maxDrag), 0.001f)
        assertEquals(-maxDrag, audiobookSwipeDragOffset(-1000f, true, true, maxDrag), 0.001f)
        assertEquals(maxDrag, audiobookSwipeDragOffset(1000f, true, true, maxDrag), 0.001f)
    }

    @Test
    fun `drag offset resists harder when chapter skip is blocked`() {
        assertEquals(-25f, audiobookSwipeDragOffset(-100f, canPrev = true, canNext = false, maxDrag), 0.001f)
        assertEquals(25f, audiobookSwipeDragOffset(100f, canPrev = false, canNext = true, maxDrag), 0.001f)
    }
}
