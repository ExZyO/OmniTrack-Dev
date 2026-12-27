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

        // locateInBlocks with moonPosHint must also anchor to Block 2, NOT Block 0!
        val located = ReaderAnnotationLocator.locateInBlocks(blocks, "Demonbarrows", moonPosHint = expectedMoonPos)
        assertNotNull(located)
        assertEquals(2, located!!.blockIndex)

        // Leading newline single-paragraph Moon+ highlight must still resolve cleanly!
        val leadingNewlineHl = ReaderHighlightEntity(
            id = 3L,
            epubUri = "content://book",
            chapterIndex = 7,
            blockIndex = 0,
            startOffset = 0,
            endOffset = 12,
            selectedText = "\nLater, Simon recalled"
        )
        val nlSpan = ReaderAnnotationLocator.resolveHighlightSpan(blocks, leadingNewlineHl)
        assertNotNull(nlSpan)
        assertEquals(2, nlSpan!!.startBlockIndex)
    }

    @Test
    fun parseMoonBookWideHighlightXml_extractsTermsStylesAndColors() {
        val xml = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <string name="Demonbarrows">0|1627455487</string>
                <string name="Malphas">1|1627455487</string>
                <string name="Overlord">2|-1946222511</string>
                <string name="a">0|1627455487</string>
            </map>
        """.trimIndent()
        val parsed = ReaderBackupImporter.parseMoonBookWideHighlightXml(xml)
        assertEquals(3, parsed.size)
        assertEquals("Demonbarrows", parsed[0].term)
        assertEquals("HIGHLIGHT", parsed[0].style)
        assertEquals("Malphas", parsed[1].term)
        assertEquals("UNDERLINE", parsed[1].style)
        assertEquals("Overlord", parsed[2].term)
        assertEquals("WAVY", parsed[2].style)
    }

    @Test
    fun readiumTextContext_neverCrossesParagraphNewlinesForEdgeHighlights() {
        val chapterText =
            "“Your father and I have slept apart for years now, boy,” Empress Euphemia replied with an acerbic tone.\n" +
                "“It is no wonder why,” the crown-prince replied.\n" +
                "What are their Classes? Their political leanings?”\n" +
                "“Leonard is a Dreadnought who voiced his support for the War Party."
        val euphIdx = chapterText.indexOf("Euphemia")
        val euphCtx = ReadiumParityLogic.textContext(chapterText, "Euphemia", startIndex = euphIdx)
        assertEquals("Euphemia", euphCtx.highlight)
        assertEquals(false, euphCtx.before.contains('\n'))
        assertEquals(false, euphCtx.after.contains('\n'))

        val leoIdx = chapterText.indexOf("Leonard")
        val leoCtx = ReadiumParityLogic.textContext(chapterText, "Leonard", startIndex = leoIdx)
        assertEquals("Leonard", leoCtx.highlight)
        assertEquals("“", leoCtx.before)
        assertEquals(false, leoCtx.before.contains('\n'))
        assertEquals(false, leoCtx.after.contains('\n'))
    }

    @Test
    fun resolveHighlightSpan_matchesLongHighlightAcrossMinorEpubSpacingEdits() {
        val blocks = listOf(
            EpubBlock.Paragraph(
                chapterIndex = 10,
                text = "“For what, saying the truth?” Thalas’ smile had all the sweetness of rancid butter. “Besides, it must have been the only noteworthy day in her life. The bastard should thankme for keeping the memory of her alive.”",
                spans = emptyList()
            )
        )
        val hl = ReaderHighlightEntity(
            id = 99L,
            epubUri = "content://book",
            chapterIndex = 10,
            blockIndex = 0,
            startOffset = 0,
            endOffset = 214,
            selectedText = "“For what, saying the truth?” Thalas’ smile had all the sweetness of rancid butter. “Besides, it must have been the only noteworthy day in her life. The bastard should thank me for keeping the memory of her alive.”"
        )
        val span = ReaderAnnotationLocator.resolveHighlightSpan(blocks, hl)
        assertNotNull(span)
        assertEquals(0, span!!.startBlockIndex)
        assertEquals(0, span.startOffset)
        assertEquals(blocks[0].text.length, span.endOffset)
    }
}
