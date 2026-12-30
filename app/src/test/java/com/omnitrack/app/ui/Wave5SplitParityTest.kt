package com.omnitrack.app.ui

import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.ui.screens.reader.composeFontSizeSp
import com.omnitrack.app.ui.screens.reader.resetTypographySliders
import com.omnitrack.app.ui.screens.reader.stepFontSizeSp
import org.junit.Assert.assertEquals
import org.junit.Test

class Wave5SplitParityTest {

    @Test
    fun resetTypographySliders_restoresSlidersWhilePreservingNonSliderSettings() {
        val def = ReaderThemeSettings()
        val customized = def.copy(
            fontSizeSp = 28.4f,
            lineHeightMultiplier = 1.95f,
            usePublisherLineHeight = false,
            paragraphSpacingDp = 18f,
            usePublisherParagraphSpacing = false,
            horizontalMarginDp = 36f,
            overrideFontName = "Literata",
            keepScreenAwake = false,
            useReadiumBetaEngine = true
        )
        val reset = resetTypographySliders(customized)
        assertEquals(def.fontSizeSp, reset.fontSizeSp, 0.001f)
        assertEquals(def.lineHeightMultiplier, reset.lineHeightMultiplier, 0.001f)
        assertEquals(def.usePublisherLineHeight, reset.usePublisherLineHeight)
        assertEquals(def.paragraphSpacingDp, reset.paragraphSpacingDp, 0.001f)
        assertEquals(def.usePublisherParagraphSpacing, reset.usePublisherParagraphSpacing)
        assertEquals(def.horizontalMarginDp, reset.horizontalMarginDp, 0.001f)
        assertEquals("Literata", reset.overrideFontName)
        assertEquals(false, reset.keepScreenAwake)
        assertEquals(true, reset.useReadiumBetaEngine)
    }

    @Test
    fun stepAndComposeFontSizeSp_clampsAndRoundsToTenths() {
        assertEquals(20.0f, stepFontSizeSp(19.0f, 1f), 0.001f)
        assertEquals(19.1f, stepFontSizeSp(19.0f, 0.1f), 0.001f)
        assertEquals(12.0f, stepFontSizeSp(12.2f, -1f), 0.001f)
        assertEquals(42.9f, stepFontSizeSp(42.5f, 1f), 0.001f)
        assertEquals(18.7f, composeFontSizeSp(18, 7), 0.001f)
        assertEquals(12.0f, composeFontSizeSp(5, -3), 0.001f)
        assertEquals(42.9f, composeFontSizeSp(99, 15), 0.001f)
    }
}
