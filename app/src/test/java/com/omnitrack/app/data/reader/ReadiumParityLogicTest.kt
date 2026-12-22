package com.omnitrack.app.data.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadiumParityLogicTest {

    @Test fun fontFactorCalibrated() {
        assertEquals(21.0 / 16.5, ReadiumParityLogic.fontSizeFactor(21f), 0.001)
        assertTrue(ReadiumParityLogic.fontSizeFactor(21f) > 1.0)
    }

    @Test fun steppedPinch() {
        val (size, rem) = ReadiumParityLogic.steppedPinchFont(21, 1.13f)
        assertEquals(23, size)
        assertTrue(rem in 0.99f..1.01f)
        assertEquals(12, ReadiumParityLogic.steppedPinchFont(12, 0.5f).first)
        assertEquals(42, ReadiumParityLogic.steppedPinchFont(42, 3f).first)
    }

    @Test fun bookmarkTightMatch() {
        assertTrue(ReadiumParityLogic.bookmarkMatches(
            "OEBPS/ch1.xhtml", 0.5000, null, "ch1.xhtml", 0.5004, null))
        assertFalse(ReadiumParityLogic.bookmarkMatches(
            "OEBPS/ch1.xhtml", 0.5000, null, "ch1.xhtml", 0.5020, null))
        assertFalse(ReadiumParityLogic.bookmarkMatches(
            "OEBPS/ch1.xhtml", 0.500, null, "ch1.xhtml", 0.520, null))
        assertFalse(ReadiumParityLogic.bookmarkMatches(
            "OEBPS/ch1.xhtml", 0.500, null, "ch2.xhtml", 0.500, null))
        assertFalse(ReadiumParityLogic.bookmarkMatches(
            null, null, null, "ch1.xhtml", 0.5, null))
        assertTrue(ReadiumParityLogic.bookmarkMatches(
            null, null, "{\"a\":1}", null, null, "{\"a\":1}"))
    }

    @Test fun pageRatioFormatting() {
        assertEquals("1/10", ReadiumParityLogic.formatPageRatio(0f, 2500, 5))
        assertEquals("5/10", ReadiumParityLogic.formatPageRatio(0.5f, 2500, 5))
        assertEquals("10/10", ReadiumParityLogic.formatPageRatio(1f, 2500, 5))
        assertEquals("1/1", ReadiumParityLogic.formatPageRatio(0f, 0, 1))
    }

    @Test fun decorationSortOuterToInnerNotesOnTop() {
        data class Item(val id: Long, val len: Int, val note: Boolean)
        val sorted = ReadiumParityLogic.sortHighlightsOuterToInnerNotesOnTop(
            highlights = listOf(
                Item(1, 10, false),
                Item(2, 50, false),
                Item(3, 8, true),
                Item(4, 30, true)
            ),
            hasNoteOrImage = { it.note },
            spanLength = { it.len },
            id = { it.id }
        )
        assertEquals(listOf(2L, 1L, 4L, 3L), sorted.map { it.id })
    }

    @Test fun textContextAndProgression() {
        val text = "alpha beta gamma delta epsilon"
        val ctx = ReadiumParityLogic.textContext(text, "gamma")
        assertEquals("gamma", ctx.highlight)
        assertTrue(ctx.before.endsWith("beta "))
        assertTrue(ctx.after.startsWith(" delta"))
        assertEquals(0.5, ReadiumParityLogic.progressionForChar(50, 100), 0.001)
        assertEquals(5, ReadiumParityLogic.blockIndexForProgression(0.55, 10))
    }

    @Test fun occurrenceIndexNthMatch() {
        val text = "cat dog Cat bird cat"
        assertEquals(0, ReadiumParityLogic.occurrenceIndex(text, "cat", 0))
        assertEquals(8, ReadiumParityLogic.occurrenceIndex(text, "cat", 1))
        assertEquals(17, ReadiumParityLogic.occurrenceIndex(text, "cat", 2))
        assertEquals(-1, ReadiumParityLogic.occurrenceIndex(text, "cat", 3))
        assertEquals(-1, ReadiumParityLogic.occurrenceIndex(text, "cat", -1))
        assertEquals(-1, ReadiumParityLogic.occurrenceIndex(text, " ", 0))
        val ctx = ReadiumParityLogic.textContext(text, "cat", startIndex = 17)
        assertTrue(ctx.before.endsWith("bird "))
        assertEquals("", ctx.after)
        // Highlight slices the chapter's exact casing, not the raw query.
        val cased = ReadiumParityLogic.textContext(text, "cat", startIndex = 8)
        assertEquals("Cat", cased.highlight)
        assertEquals("Cat",
            ReadiumParityLogic.textContext("a Cat b", "cat").highlight)
    }

    @Test fun weightedFraction() {
        val (idx, inner) = ReadiumParityLogic.fractionToChapter(
            0.75f, listOf(100, 300), 2)
        assertEquals(1, idx)
        assertEquals(200.0 / 300.0, inner, 0.001)
    }
}
