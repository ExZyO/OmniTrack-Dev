package com.omnitrack.app

import androidx.compose.ui.graphics.Color
import com.omnitrack.app.ui.components.SPLASH_ACCENT_MATCH_THEME
import com.omnitrack.app.ui.components.resolveStartupSplashAccent
import com.omnitrack.app.ui.screens.settings.STARTUP_SPLASH_PRESETS
import com.omnitrack.app.ui.screens.settings.hueSaturationToWheelOffset
import com.omnitrack.app.ui.screens.settings.isCustomSplashAccentHex
import com.omnitrack.app.ui.screens.settings.normalizeSplashAccentHex
import com.omnitrack.app.ui.screens.settings.sanitizeHexInput
import com.omnitrack.app.ui.screens.settings.wheelPointToHueSaturation
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.toThemeColorOrNull
import com.omnitrack.app.ui.theme.toThemeHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashColorPickerTest {

    @Test
    fun splashPresetsDoNotContainCyanAndKeepDefaultAndMatch() {
        assertTrue(
            STARTUP_SPLASH_PRESETS.none { (hex, label) ->
                hex.equals("#00E5FF", ignoreCase = true) || label.equals("Cyan", ignoreCase = true)
            }
        )
        assertEquals("" to "Default", STARTUP_SPLASH_PRESETS.first())
        assertTrue(STARTUP_SPLASH_PRESETS.any { it.first == SPLASH_ACCENT_MATCH_THEME && it.second == "Match" })
        assertTrue(STARTUP_SPLASH_PRESETS.any { it.first == "#E8C26A" && it.second == "Gold" })
    }

    @Test
    fun customHexRoundTripsAndSelectionStateDistinguishesPresetsFromCustom() {
        val rawCustom = "  #12ab34 "
        val normalized = normalizeSplashAccentHex(rawCustom)
        assertEquals("#12AB34", normalized)
        assertTrue(isCustomSplashAccentHex(normalized))
        assertTrue(isCustomSplashAccentHex("12ab34"))

        val resolved = resolveStartupSplashAccent(normalized, themeAccent = Color(0xFFE8C26A))
        assertEquals("#12AB34", resolved.toThemeHex())

        // Default, Match, and built-in presets must not report as Custom
        assertFalse(isCustomSplashAccentHex(""))
        assertFalse(isCustomSplashAccentHex(SPLASH_ACCENT_MATCH_THEME))
        assertFalse(isCustomSplashAccentHex("#E8C26A"))
        assertFalse(isCustomSplashAccentHex("#ffffff"))
    }

    @Test
    fun legacyCyanHexStillResolvesAndDisplaysAsCustom() {
        val legacy = "#00E5FF"
        assertTrue(isCustomSplashAccentHex(legacy))
        assertTrue(isCustomSplashAccentHex("00e5ff"))

        val resolved = resolveStartupSplashAccent(legacy, themeAccent = Color(0xFFE8C26A))
        assertEquals(Color(0xFF00E5FF), resolved)
        assertEquals("#00E5FF", resolved.toThemeHex())
    }

    @Test
    fun invalidOrPartialHexDoesNotParseOrCrash() {
        assertEquals("", sanitizeHexInput("   "))
        assertEquals("#", sanitizeHexInput("#"))
        assertEquals("#12A", sanitizeHexInput("#12a"))
        assertEquals("#123456", sanitizeHexInput("#123456789"))
        assertEquals("#12AB", sanitizeHexInput("#12gzaB!"))

        assertNull("#".toThemeColorOrNull())
        assertNull("#12A".toThemeColorOrNull())
        assertNull("GGGGGG".toThemeColorOrNull())
        assertFalse(isCustomSplashAccentHex("#12A"))
        assertFalse(isCustomSplashAccentHex("not-hex"))

        // Corrupted stored value falls back cleanly to default blue
        assertEquals(AccentArctic, resolveStartupSplashAccent("#12A", themeAccent = Color(0xFFE8C26A)))
    }

    @Test
    fun circularColorWheelMathRoundTripsAndClampsOuterDrags() {
        val radius = 100f

        val (h0, s0) = wheelPointToHueSaturation(100f, 0f, radius)
        assertEquals(0f, h0, 0.5f)
        assertEquals(1f, s0, 0.01f)

        val (h90, s90) = wheelPointToHueSaturation(0f, 50f, radius)
        assertEquals(90f, h90, 0.5f)
        assertEquals(0.5f, s90, 0.01f)

        val (h180, s180) = wheelPointToHueSaturation(-200f, 0f, radius)
        assertEquals(180f, h180, 0.5f)
        assertEquals(1f, s180, 0.01f)

        val (h270, s270) = wheelPointToHueSaturation(0f, -100f, radius)
        assertEquals(270f, h270, 0.5f)
        assertEquals(1f, s270, 0.01f)

        val (dx, dy) = hueSaturationToWheelOffset(210f, 0.75f, radius)
        val (roundHue, roundSat) = wheelPointToHueSaturation(dx, dy, radius)
        assertNotNull(roundHue)
        assertEquals(210f, roundHue, 0.5f)
        assertEquals(0.75f, roundSat, 0.01f)
    }
}
