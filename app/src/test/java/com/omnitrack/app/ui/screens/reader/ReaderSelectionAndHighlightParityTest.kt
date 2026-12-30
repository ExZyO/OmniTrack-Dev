package com.omnitrack.app.ui.screens.reader

import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

class ReaderSelectionAndHighlightParityTest {

    @Test
    fun singleParagraphWithInternalNewline_neverBleedsIntoNextParagraph() {
        val blocks = listOf(
            EpubBlock.Paragraph(
                chapterIndex = 1,
                text = "First line inside an epigraph\nSecond line inside the exact same block"
            ),
            EpubBlock.Paragraph(
                chapterIndex = 1,
                text = "Unrelated next paragraph that must NEVER be highlighted."
            )
        )
        val hl = ReaderHighlightEntity(
            id = 42L,
            epubUri = "content://book/test.epub",
            chapterIndex = 1,
            blockIndex = 0,
            startOffset = 6,
            endOffset = 50,
            selectedText = "line inside an epigraph\nSecond line inside t",
            colorArgb = PRESET_HIGHLIGHT_COLORS.first(),
            style = "HIGHLIGHT"
        )
        val span = ReaderAnnotationLocator.resolveHighlightSpan(blocks, hl)
        assertNotNull(span)
        assertEquals(1, span!!.perBlockRanges.size)
        assertEquals(0, span.startBlockIndex)
        assertEquals(0, span.endBlockIndex)
        assertEquals(6 until 50, span.perBlockRanges[0])
        assertFalse("Next paragraph must not receive any highlight range", span.perBlockRanges.containsKey(1))
    }

    @Test
    fun unmatchedMultiParagraphTail_neverBlindlyHighlightsStartOfNextParagraph() {
        val blocks = listOf(
            EpubBlock.Paragraph(chapterIndex = 1, text = "Alpha paragraph ending cleanly."),
            EpubBlock.Paragraph(chapterIndex = 1, text = "Completely different paragraph text here.")
        )
        val hl = ReaderHighlightEntity(
            id = 43L,
            epubUri = "content://book/test.epub",
            chapterIndex = 1,
            blockIndex = 0,
            startOffset = 6,
            endOffset = 15,
            selectedText = "paragraph ending cleanly.\nNonexistent tail",
            colorArgb = PRESET_HIGHLIGHT_COLORS.first(),
            style = "HIGHLIGHT"
        )
        val span = ReaderAnnotationLocator.resolveHighlightSpan(blocks, hl)
        assertNotNull(span)
        assertEquals(1, span!!.perBlockRanges.size)
        assertFalse("Unmatched tail must never blindly highlight 0..seg.length of next paragraph", span.perBlockRanges.containsKey(1))
    }

    @Test
    fun multiParagraphHighlightEndingInBlockWithInternalLineBreak_highlightsEveryLineWithoutBleedingNextBlock() {
        val lastLineA = "“It’s a risk you’ll have to live with,” Paran said."
        val lastLineB = "The next thousand paces of silence belonged to Topper."
        val block3Text = "$lastLineA\n$lastLineB"
        val blocks = listOf(
            EpubBlock.Paragraph(chapterIndex = 1, text = "“In case you were wondering,” Topper said, “such beliefs are held by fools.”"),
            EpubBlock.Paragraph(chapterIndex = 1, text = "The mare snorted again."),
            EpubBlock.Paragraph(chapterIndex = 1, text = "“I’ve shamed you into silence, then?”"),
            EpubBlock.Paragraph(chapterIndex = 1, text = block3Text),
            EpubBlock.Paragraph(chapterIndex = 1, text = "Completely unrelated next paragraph that must NEVER be highlighted.")
        )
        val selectedAll = listOf(
            blocks[0].text,
            blocks[1].text,
            blocks[2].text,
            block3Text
        ).joinToString("\n\n")
        val hl = ReaderHighlightEntity(
            id = 44L,
            epubUri = "content://book/test.epub",
            chapterIndex = 1,
            blockIndex = 0,
            startOffset = 0,
            endOffset = block3Text.length,
            selectedText = selectedAll,
            colorArgb = PRESET_HIGHLIGHT_COLORS.first(),
            style = "HIGHLIGHT"
        )
        val span = ReaderAnnotationLocator.resolveHighlightSpan(blocks, hl)
        assertNotNull(span)
        assertEquals(4, span!!.perBlockRanges.size)
        assertEquals(0, span.startBlockIndex)
        assertEquals(3, span.endBlockIndex)
        assertEquals(0 until block3Text.length, span.perBlockRanges[3])
        assertFalse("Next unrelated paragraph must never be highlighted", span.perBlockRanges.containsKey(4))
    }

    @Test
    fun unscaleJustifiedHorizontalX_isExactInverseOfScaleUnjustifiedHorizontalRange() {
        val unjustLeft = 0f
        val unjustRight = 720f
        val actualLeft = 0f
        val actualRight = 960f
        val charUnjustLeft = 360f
        val charUnjustRight = 390f

        val (scaledL, scaledR) = scaleUnjustifiedHorizontalRange(
            segLeft = charUnjustLeft,
            segRight = charUnjustRight,
            unjustLineLeft = unjustLeft,
            unjustLineRight = unjustRight,
            actualLineLeft = actualLeft,
            actualLineRight = actualRight,
            isAtLineStart = false,
            isAtLineEnd = false
        )
        val recoveredL = unscaleJustifiedHorizontalX(
            touchX = scaledL,
            unjustLineLeft = unjustLeft,
            unjustLineRight = unjustRight,
            actualLineLeft = actualLeft,
            actualLineRight = actualRight
        )
        val recoveredR = unscaleJustifiedHorizontalX(
            touchX = scaledR,
            unjustLineLeft = unjustLeft,
            unjustLineRight = unjustRight,
            actualLineLeft = actualLeft,
            actualLineRight = actualRight
        )
        assertEquals(charUnjustLeft, recoveredL, 0.01f)
        assertEquals(charUnjustRight, recoveredR, 0.01f)
    }
}
