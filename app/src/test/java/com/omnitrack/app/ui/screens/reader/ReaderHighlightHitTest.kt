package com.omnitrack.app.ui.screens.reader

import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderHighlightHitTest {

    private fun hl(id: Long, start: Int, end: Int, text: String, note: String? = null) = ReaderHighlightEntity(
        id = id,
        epubUri = "content://book.epub",
        chapterIndex = 0,
        blockIndex = 0,
        startOffset = start,
        endOffset = end,
        selectedText = text,
        noteText = note
    )

    @Test
    fun shortestHighlightWinsEvenWhenOuterHasNoteAndTieBreaksByNoteThenNewestId() {
        val outerWithNote = ResolvedBlockHighlight(hl(1L, 0, 50, "Outer", note = "Outer note"), 0, 50)
        val innerPlain = ResolvedBlockHighlight(hl(2L, 10, 15, "Inner"), 10, 15)
        val innerNewerSameLen = ResolvedBlockHighlight(hl(3L, 10, 15, "Inner"), 10, 15)
        val innerWithNote = ResolvedBlockHighlight(hl(4L, 10, 15, "Inner", note = "Inner note"), 10, 15)

        // Inner plain beats outer with note
        assertEquals(2L, selectBestHighlightCandidate(listOf(outerWithNote, innerPlain))?.entity?.id)
        // Same length: newer id beats older id when neither has a note
        assertEquals(3L, selectBestHighlightCandidate(listOf(innerPlain, innerNewerSameLen))?.entity?.id)
        // Same length: note beats plain
        assertEquals(4L, selectBestHighlightCandidate(listOf(innerPlain, innerNewerSameLen, innerWithNote))?.entity?.id)
        // Outside inner span: outer wins
        assertEquals(1L, findExactHighlightAt(listOf(outerWithNote, innerPlain), 25)?.entity?.id)
    }

    @Test
    fun resolveBlockHighlightsMergesUnprojectedInnerHighlightById() {
        val text = "The quick brown fox jumps over the lazy dog."
        val outer = hl(10L, 0, text.length, text)
        val innerUnprojected = hl(11L, 10, 15, "brown")

        val resolved = resolveBlockHighlightsForText(
            blockText = text,
            blockHighlights = listOf(outer, innerUnprojected),
            projectedBlockHighlights = listOf(outer to (0 until text.length)),
            bookWideHighlights = emptyList()
        )
        assertEquals(2, resolved.size)
        // Longest-first draw order: outer first, inner on top
        assertEquals(10L, resolved[0].entity.id)
        assertEquals(11L, resolved[1].entity.id)
        val hit = findExactHighlightAt(resolved, 12)
        assertNotNull(hit)
        assertEquals(11L, hit?.entity?.id)
    }

    @Test
    fun resolveBlockHighlightsHandlesNullProjectedListAndSkipsInvalidMultiLineRange() {
        val text = "Short line."
        val valid = hl(1L, 0, 5, "Short")
        val badMulti = hl(2L, 0, 999, "Line one\nLine two")

        val resolved = resolveBlockHighlightsForText(
            blockText = text,
            blockHighlights = listOf(valid, badMulti),
            projectedBlockHighlights = null,
            bookWideHighlights = emptyList()
        )
        assertEquals(1, resolved.size)
        assertTrue(resolved.all { it.entity.id == 1L })
    }

    @Test
    fun pillHitTestMissesGapBetweenSameLineHighlightsAndStackedLines() {
        val leftHl = ResolvedBlockHighlight(hl(1L, 0, 10, "First span"), 0, 10)
        val rightHl = ResolvedBlockHighlight(hl(2L, 15, 25, "Other span"), 15, 25)
        val line1 = HighlightPillRect(leftHl, left = 0f, top = 2f, right = 120f, bottom = 38f)
        val line1Right = HighlightPillRect(rightHl, left = 148f, top = 2f, right = 280f, bottom = 38f)
        val line2 = HighlightPillRect(leftHl, left = 0f, top = 42f, right = 180f, bottom = 78f)

        // Gap between two highlights on the same line (x=134) -> null (opens reader menu!)
        assertNull(pickHighlightFromPillRects(listOf(line1, line1Right), tapX = 134f, tapY = 20f, tinyMaxWidthPx = 60f, tinyCushionPx = 21f))
        // Gap between two stacked highlighted lines (y=40) -> null (opens reader menu!)
        assertNull(pickHighlightFromPillRects(listOf(line1, line2), tapX = 50f, tapY = 40f, tinyMaxWidthPx = 60f, tinyCushionPx = 21f))
        // Inside pill -> exact highlight
        assertEquals(2L, pickHighlightFromPillRects(listOf(line1, line1Right), tapX = 160f, tapY = 20f, tinyMaxWidthPx = 60f, tinyCushionPx = 21f)?.entity?.id)
    }

    @Test
    fun tinyHighlightGetsSmallCushionAndNestedInnerBeatsOuter() {
        val tiny = ResolvedBlockHighlight(hl(5L, 4, 5, "I"), 4, 5)
        val tinyRect = HighlightPillRect(tiny, left = 100f, top = 10f, right = 114f, bottom = 40f) // width=14 < 60
        // 6px outside tiny pill (<= 21px cushion) -> hits tiny
        assertEquals(5L, pickHighlightFromPillRects(listOf(tinyRect), tapX = 94f, tapY = 25f, tinyMaxWidthPx = 60f, tinyCushionPx = 21f)?.entity?.id)
        // Far outside tiny pill -> null
        assertNull(pickHighlightFromPillRects(listOf(tinyRect), tapX = 50f, tapY = 25f, tinyMaxWidthPx = 60f, tinyCushionPx = 21f))

        // Nested: inner plain inside outer with note -> inner wins when tapped inside inner; outer wins outside
        val outer = ResolvedBlockHighlight(hl(1L, 0, 50, "Outer", note = "Outer note"), 0, 50)
        val inner = ResolvedBlockHighlight(hl(2L, 10, 20, "Inner span"), 10, 20)
        val rects = listOf(
            HighlightPillRect(outer, left = 0f, top = 2f, right = 300f, bottom = 38f),
            HighlightPillRect(inner, left = 80f, top = 2f, right = 160f, bottom = 38f)
        )
        assertEquals(2L, pickHighlightFromPillRects(rects, tapX = 120f, tapY = 20f, tinyMaxWidthPx = 60f, tinyCushionPx = 21f)?.entity?.id)
        assertEquals(1L, pickHighlightFromPillRects(rects, tapX = 40f, tapY = 20f, tinyMaxWidthPx = 60f, tinyCushionPx = 21f)?.entity?.id)
    }
}
