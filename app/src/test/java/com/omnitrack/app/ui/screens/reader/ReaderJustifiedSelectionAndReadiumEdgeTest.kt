package com.omnitrack.app.ui.screens.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderJustifiedSelectionAndReadiumEdgeTest {

    // ---- BUG 1 + TTS Addendum: Justified horizontal coordinate scaling + TextLine overlays ----

    @Test
    fun scaleUnjustifiedHorizontalRange_expandsJustifiedLineEndToExactRightMargin() {
        // Justified line: actual drawn width is 0..980, while Android StaticLayout
        // getBoundingBox/getPathForRange reports unjustified width 0..880 (stopping before line-final words).
        val (fullL, fullR) = scaleUnjustifiedHorizontalRange(
            segLeft = 0f,
            segRight = 880f,
            unjustLineLeft = 0f,
            unjustLineRight = 880f,
            actualLineLeft = 0f,
            actualLineRight = 980f,
            isAtLineStart = true,
            isAtLineEnd = true
        )
        assertEquals(0f, fullL, 0.01f)
        assertEquals(980f, fullR, 0.01f)

        // Tail of first line ("Louis ... his"): left scales proportionally, right snaps to 980
        val (tailL, tailR) = scaleUnjustifiedHorizontalRange(
            segLeft = 440f,
            segRight = 880f,
            unjustLineLeft = 0f,
            unjustLineRight = 880f,
            actualLineLeft = 0f,
            actualLineRight = 980f,
            isAtLineStart = false,
            isAtLineEnd = true
        )
        assertEquals(490f, tailL, 0.01f)
        assertEquals(980f, tailR, 0.01f)

        // Non-justified line (actual == unjust within 2.5px): untouched
        val (nonL, nonR) = scaleUnjustifiedHorizontalRange(
            segLeft = 120f,
            segRight = 410f,
            unjustLineLeft = 0f,
            unjustLineRight = 520f,
            actualLineLeft = 0f,
            actualLineRight = 521f,
            isAtLineStart = false,
            isAtLineEnd = false
        )
        assertEquals(120f, nonL, 0.01f)
        assertEquals(410f, nonR, 0.01f)
    }

    @Test
    fun buildTextBgOverlayAnnotated_keepsMetricsAndAppliesContinuousBgForSelectionAndTts() {
        val text = "Simon spoke to Louis about his half-brother's ear as he walked by. Forget whom?"
        val savedColor = Color(0x70FF0000)
        val selColor = Color(0xC7A65C9C)
        val ttsSentColor = Color(0xFF0E5E5D)
        val ttsWordColor = Color(0xFF1B8F8C)
        val base = AnnotatedString.Builder(text).apply {
            addStyle(SpanStyle(fontStyle = FontStyle.Italic), 15, 20)
            addStyle(SpanStyle(background = savedColor), 0, 10)
        }.toAnnotatedString()

        // Active selection overlay
        val selOverlay = buildTextBgOverlayAnnotated(base, 15, text.length, selColor)
        assertEquals(text, selOverlay.text)
        assertTrue(selOverlay.spanStyles.any { it.start == 15 && it.end == 20 && it.item.fontStyle == FontStyle.Italic })
        assertTrue(selOverlay.spanStyles.none { it.item.background == savedColor })
        assertTrue(selOverlay.spanStyles.any { it.start == 15 && it.end == text.length && it.item.background == selColor })
        assertTrue(selOverlay.spanStyles.any { it.start == 0 && it.end == text.length && it.item.color == Color.Transparent })

        // TTS sentence + TTS spoken word overlays
        val ttsSentOverlay = buildTextBgOverlayAnnotated(base, 0, 66, ttsSentColor)
        assertTrue(ttsSentOverlay.spanStyles.any { it.start == 0 && it.end == 66 && it.item.background == ttsSentColor })
        assertTrue(ttsSentOverlay.spanStyles.none { it.item.background == savedColor })

        val ttsWordOverlay = buildTextBgOverlayAnnotated(base, 27, 30, ttsWordColor)
        assertTrue(ttsWordOverlay.spanStyles.any { it.start == 27 && it.end == 30 && it.item.background == ttsWordColor })
        assertTrue(ttsWordOverlay.spanStyles.any { it.start == 0 && it.end == text.length && it.item.color == Color.Transparent })
    }

    // ---- BUG 2: Readium edge-zone detection + scroll speed ramp ----

    @Test
    fun evaluateReadiumEdgeZone_detectsTopBottomAndCenterInCssPixels() {
        val vh = 800f // 10% = 80 CSS px edge zone (clamped 48..84)

        // Middle of screen -> no auto-scroll
        val mid = evaluateReadiumEdgeZone(rectTopCss = 360f, rectBottomCss = 390f, viewportHeightCss = vh)
        assertEquals(0, mid.dir)
        assertEquals(0f, mid.proximity, 0.001f)

        // Normal paragraph 130px from top/bottom -> must NOT trigger edge scroll mid-paragraph
        val upperPara = evaluateReadiumEdgeZone(rectTopCss = 130f, rectBottomCss = 160f, viewportHeightCss = vh)
        assertEquals(0, upperPara.dir)
        val lowerPara = evaluateReadiumEdgeZone(rectTopCss = 640f, rectBottomCss = 670f, viewportHeightCss = vh)
        assertEquals(0, lowerPara.dir)

        // Bottom edge (rectBottom = 780 -> 20px from bottom inside 80px zone -> prox = 0.75)
        val bot = evaluateReadiumEdgeZone(rectTopCss = 750f, rectBottomCss = 780f, viewportHeightCss = vh)
        assertEquals(1, bot.dir)
        assertEquals(0.75f, bot.proximity, 0.01f)
        val botStep = computeReadiumEdgeScrollStep(bot.dir, bot.proximity, minStepPx = 4f, maxStepPx = 18f)
        assertEquals(14.5, botStep, 0.05)

        // Top edge (rectTop = 20 -> 20px from top inside 80px zone -> prox = 0.75, negative step)
        val top = evaluateReadiumEdgeZone(rectTopCss = 20f, rectBottomCss = 50f, viewportHeightCss = vh)
        assertEquals(-1, top.dir)
        assertEquals(0.75f, top.proximity, 0.01f)
        val topStep = computeReadiumEdgeScrollStep(top.dir, top.proximity, minStepPx = 4f, maxStepPx = 18f)
        assertEquals(-14.5, topStep, 0.05)
    }
}
