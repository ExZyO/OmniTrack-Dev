package com.omnitrack.app.ui.screens.reader

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderAddendumFixesTest {

    // ---- BUG 5: Metric-identical note underline overlay pair ----

    @Test
    fun buildNoteUnderlineOverlayPair_preservesMetricsAndUnderlinesOnlyNonWavyNotes() {
        val text = "He leaned to whisper in his half-brother's ear."
        val base = AnnotatedString.Builder(text).apply {
            addStyle(SpanStyle(fontStyle = FontStyle.Italic), 13, 20)
        }.toAnnotatedString()
        val noteHl = ReaderHighlightEntity(
            id = 10L,
            epubUri = "test://book",
            chapterIndex = 0,
            blockIndex = 0,
            startOffset = 28,
            endOffset = 40,
            selectedText = "half-brother",
            noteText = "Character note",
            style = "HIGHLIGHT",
            colorArgb = 0xFFA65C9C.toInt()
        )
        val plainHl = ReaderHighlightEntity(
            id = 11L,
            epubUri = "test://book",
            chapterIndex = 0,
            blockIndex = 0,
            startOffset = 0,
            endOffset = 9,
            selectedText = "He leaned",
            noteText = null,
            style = "HIGHLIGHT",
            colorArgb = 0xFF4A90A4.toInt()
        )

        val pair = buildNoteUnderlineOverlayPair(
            baseAnnotated = base,
            resolvedHighlights = listOf(
                ResolvedBlockHighlight(plainHl, 0, 9),
                ResolvedBlockHighlight(noteHl, 28, 40)
            ),
            offsetShift = 0
        )
        assertNotNull(pair)
        val (ul, mask) = pair!!
        assertEquals(text, ul.text)
        assertEquals(text, mask.text)
        // Italic metric span preserved identically
        assertTrue(ul.spanStyles.any { it.start == 13 && it.end == 20 && it.item.fontStyle == FontStyle.Italic })
        // Note range gets underline in ul pass, and None in mask pass
        assertTrue(ul.spanStyles.any { it.start == 28 && it.end == 40 && it.item.textDecoration == TextDecoration.Underline })
        assertTrue(mask.spanStyles.none { it.item.textDecoration == TextDecoration.Underline })
        // Plain highlight produces no underline overlay on its own
        assertNull(
            buildNoteUnderlineOverlayPair(
                baseAnnotated = base,
                resolvedHighlights = listOf(ResolvedBlockHighlight(plainHl, 0, 9)),
                offsetShift = 0
            )
        )
    }

    // ---- BUG 6: Repeated-context & curly-apostrophe Moon+ note anchoring ----

    @Test
    fun locateInBlocks_withMoonPosHintAndCurlyApostrophePicksSecondRepeatedOccurrence() {
        val para0 = EpubBlock.Paragraph(
            0,
            "He glanced at his half-brother’s cloak near the door and said nothing."
        )
        val para1 = EpubBlock.Paragraph(
            1,
            "Minutes later, he leaned to whisper in his half-brother’s ear as he walked by."
        )
        val blocks = listOf(para0, para1)
        // Straight apostrophe in imported Moon+ text vs curly apostrophe in EPUB text,
        // with moonPosHint pointing near the second paragraph (~115 chars into chapter).
        val loc = ReaderAnnotationLocator.locateInBlocks(
            blocks = blocks,
            targetText = "half-brother's",
            moonPosHint = para0.text.length + 1 + 43
        )
        assertNotNull(loc)
        assertEquals(1, loc!!.blockIndex)
        assertEquals("half-brother’s", para1.text.substring(loc.startOffset, loc.endOffset))
    }

    @Test
    fun locateInBlocks_repeatedInSameParagraphWithSmartQuotesUsesMoonPosHint() {
        val para = EpubBlock.Paragraph(
            0,
            "His half-brother’s sword gleamed; later he spoke to his half-brother’s guard."
        )
        val secondIdx = para.text.lastIndexOf("half-brother")
        val loc = ReaderAnnotationLocator.locateInBlocks(
            blocks = listOf(para),
            targetText = "half-brother's",
            moonPosHint = secondIdx
        )
        assertNotNull(loc)
        assertEquals(secondIdx, loc!!.startOffset)
        assertEquals("half-brother’s", para.text.substring(loc.startOffset, loc.endOffset))
    }

    @Test
    fun resolveHighlightSpan_fuzzyLongMatchSnapsCleanlyWithoutSlicingMidWord() {
        val para = EpubBlock.Paragraph(
            0,
            "He stepped forward and leaned to whisper in his half-brother's ear as he walked past the marble pillars."
        )
        val hl = ReaderHighlightEntity(
            id = 99L,
            epubUri = "test://book",
            chapterIndex = 42,
            blockIndex = 0,
            startOffset = 0,
            endOffset = 10,
            // Minor middle typo vs EPUB ("halfbrother's" vs "half-brother's")
            selectedText = "leaned to whisper in his halfbrother's ear as he walked past",
            noteText = "Test note",
            style = "HIGHLIGHT",
            colorArgb = 0xFFA65C9C.toInt()
        )
        val span = ReaderAnnotationLocator.resolveHighlightSpan(listOf(para), hl)
        assertNotNull(span)
        assertEquals(
            "leaned to whisper in his half-brother's ear as he walked past",
            span!!.fullText
        )
    }

    // ---- BUG 7: Readium reflow scroll anchoring math ----

    @Test
    fun computeAnchoredScrollTop_keepsExactMidParagraphLineAfterFontResize() {
        // Before zoom: paragraph was 40% scrolled past viewport top (savedElemFrac = 0.4, savedTopOffset = 0).
        // After font increase: scrollTop stayed 1200, paragraph expanded to height 300 and shifted to rectTop = +180.
        // Expected new scrollTop = 1200 + 180 + (0.4 * 300) = 1500.
        val restored = computeAnchoredScrollTop(
            currentScrollTop = 1200.0,
            rectTop = 180.0,
            rectHeight = 300.0,
            savedElemFrac = 0.4,
            savedTopOffset = 0.0,
            maxScroll = 5000.0
        )
        assertEquals(1500, restored)

        // Clamped cleanly at chapter top/bottom boundaries
        assertEquals(
            0,
            computeAnchoredScrollTop(50.0, -200.0, 100.0, 0.0, 20.0, 3000.0)
        )
        assertEquals(
            3000,
            computeAnchoredScrollTop(2800.0, 400.0, 200.0, 0.5, 0.0, 3000.0)
        )
    }
}
