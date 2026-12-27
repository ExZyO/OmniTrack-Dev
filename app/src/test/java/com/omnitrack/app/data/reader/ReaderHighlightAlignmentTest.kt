package com.omnitrack.app.data.reader

import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderHighlightAlignmentTest {

    @Test
    fun extractMoonPosHint_readsImportedOffsetAndIgnoresReadiumLocators() {
        assertEquals(3272, ReaderAnnotationLocator.extractMoonPosHint("""{"moonPos":3272}"""))
        assertNull(ReaderAnnotationLocator.extractMoonPosHint(null))
        assertNull(ReaderAnnotationLocator.extractMoonPosHint("""{"href":"OEBPS/ch1.xhtml","type":"application/xhtml+xml"}"""))
    }

    @Test
    fun resolveHighlightSpan_prefersWholeWordAndClosestOccurrenceToMoonPos() {
        val b0 = EpubBlock.Paragraph(
            chapterIndex = 7,
            text = "First mention of Demonbarrows happened early in the chapter among Jesters.",
            spans = emptyList()
        )
        val b1 = EpubBlock.Paragraph(
            chapterIndex = 7,
            text = "Filler paragraph with enough text to push the second occurrence much further down the chapter.",
            spans = emptyList()
        )
        val b2 = EpubBlock.Paragraph(
            chapterIndex = 7,
            text = "Later, Simon recalled what passed for humor in Demonbarrows as Jester laughed.",
            spans = emptyList()
        )
        val blocks = listOf(b0, b1, b2)
        val expectedMoonPos = b0.text.length + 1 + b1.text.length + 1 + b2.text.indexOf("Demonbarrows")

        // Imported Moon+ note at the second occurrence -> must anchor to Block 2, NOT Block 0!
        val imported = ReaderHighlightEntity(
            id = 1L,
            epubUri = "content://book",
            chapterIndex = 7,
            blockIndex = 0,
            startOffset = 0,
            endOffset = 12,
            selectedText = "Demonbarrows",
            noteText = "Second mention note",
            locatorJson = """{"moonPos":$expectedMoonPos}"""
        )
        val span = ReaderAnnotationLocator.resolveHighlightSpan(blocks, imported)
        assertNotNull(span)
        assertEquals(2, span!!.startBlockIndex)
        assertEquals("Demonbarrows", span.fullText)

        // Whole-word preference: "Jester" must skip "Jesters" in Block 0 and match exact "Jester" in Block 2!
        val jesterNote = ReaderHighlightEntity(
            id = 2L,
            epubUri = "content://book",
            chapterIndex = 7,
            blockIndex = 0,
            startOffset = 0,
            endOffset = 6,
            selectedText = "Jester",
            noteText = "Exact word test"
        )
        val jesterSpan = ReaderAnnotationLocator.resolveHighlightSpan(blocks, jesterNote)
        assertNotNull(jesterSpan)
        assertEquals(2, jesterSpan!!.startBlockIndex)
        assertEquals("Jester", jesterSpan.fullText)
    }
}
