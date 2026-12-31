package com.omnitrack.app.ui

import androidx.compose.ui.text.style.TextAlign
import com.omnitrack.app.ui.screens.reader.computeHighlightVisualBottom
import com.omnitrack.app.ui.screens.reader.findWordBoundsAt
import com.omnitrack.app.ui.screens.reader.isLineJustificationCandidate
import com.omnitrack.app.ui.screens.reader.scaleUnjustifiedHorizontalRange
import com.omnitrack.app.ui.screens.reader.unscaleJustifiedHorizontalX
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeSelectionGeometryTest {

    @Test
    fun isLineJustificationCandidate_matchesOnlyNonFinalJustifiedLinesWithoutNewline() {
        assertTrue(isLineJustificationCandidate(TextAlign.Justify, line = 0, lineCount = 3, lineEndsWithNewline = false))
        assertFalse(isLineJustificationCandidate(TextAlign.Justify, line = 2, lineCount = 3, lineEndsWithNewline = false))
        assertFalse(isLineJustificationCandidate(TextAlign.Justify, line = 0, lineCount = 3, lineEndsWithNewline = true))
        assertFalse(isLineJustificationCandidate(TextAlign.Start, line = 0, lineCount = 3, lineEndsWithNewline = false))
        assertFalse(isLineJustificationCandidate(TextAlign.Center, line = 0, lineCount = 3, lineEndsWithNewline = false))
        assertFalse(isLineJustificationCandidate(TextAlign.End, line = 0, lineCount = 3, lineEndsWithNewline = false))
    }

    @Test
    fun indentedFirstLine_doesNotShiftHandleBoxesLeftOrJumpTouchToNextWord() {
        // Simulates first-line TextIndent = 60px where Android StaticLayout reports actualLineLeft = 0f
        // and glyphs already span [60..940] with actualLineRight = 940f (no right-side expansion).
        val (inLeft, inRight) = scaleUnjustifiedHorizontalRange(
            segLeft = 60f,
            segRight = 84f,
            unjustLineLeft = 60f,
            unjustLineRight = 940f,
            actualLineLeft = 0f,
            actualLineRight = 940f,
            isAtLineStart = true,
            isAtLineEnd = false
        )
        assertEquals(60f, inLeft, 0.01f)
        assertEquals(84f, inRight, 0.01f)

        val mappedTouchOnIn = unscaleJustifiedHorizontalX(
            touchX = 72f,
            unjustLineLeft = 60f,
            unjustLineRight = 940f,
            actualLineLeft = 0f,
            actualLineRight = 940f
        )
        assertEquals(72f, mappedTouchOnIn, 0.01f)
    }

    @Test
    fun indentedJustifiedLineWithRightExpansion_scalesAndUnscalesInversely() {
        val (scaledL, scaledR) = scaleUnjustifiedHorizontalRange(
            segLeft = 100f,
            segRight = 130f,
            unjustLineLeft = 60f,
            unjustLineRight = 900f,
            actualLineLeft = 0f,
            actualLineRight = 960f,
            isAtLineStart = false,
            isAtLineEnd = false
        )
        assertTrue(scaledL > 100f)
        val invertedL = unscaleJustifiedHorizontalX(
            touchX = scaledL,
            unjustLineLeft = 60f,
            unjustLineRight = 900f,
            actualLineLeft = 0f,
            actualLineRight = 960f
        )
        assertEquals(100f, invertedL, 0.05f)
        assertTrue(scaledR > scaledL)
    }

    @Test
    fun findWordBoundsAt_selectsInAtBothCharacters() {
        val text = "In a whirl of cloak Topper stepped through the arch and vanished"
        assertEquals(0 to 2, findWordBoundsAt(text, 0))
        assertEquals(0 to 2, findWordBoundsAt(text, 1))
        assertEquals(0 to 2, findWordBoundsAt(text, 2)) // space right after "In" snaps left to "In"
        assertEquals(3 to 4, findWordBoundsAt(text, 3))
    }

    @Test
    fun computeHighlightVisualBottom_ignoresExtraLineHeightLeading() {
        // 21sp font at 3x density = 63px font height, 1.6x lineHeight = 100.8px lineBottom.
        val visualBottom = computeHighlightVisualBottom(
            lineTop = 0f,
            lineBottom = 100.8f,
            baseline = 54f,
            fontSizePx = 63f
        )
        assertEquals(54f + 63f * 0.24f, visualBottom, 0.01f)
        assertTrue(visualBottom < 100.8f - 25f)
    }

    @Test
    fun computeHighlightVisualBottom_fallsBackSafelyWhenMetricsMissing() {
        assertEquals(80f, computeHighlightVisualBottom(0f, 80f, baseline = 0f, fontSizePx = 42f), 0.01f)
        assertEquals(80f, computeHighlightVisualBottom(0f, 80f, baseline = 50f, fontSizePx = 0f), 0.01f)
    }

    @Test
    fun computeHighlightVisualBottom_clampsWithinLineBox() {
        val clampedHigh = computeHighlightVisualBottom(0f, 60f, baseline = 55f, fontSizePx = 42f)
        assertEquals(60f, clampedHigh, 0.01f)
    }
}
