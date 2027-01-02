package com.omnitrack.app.ui.screens.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderHighlightColorSlotsTest {

    @Test
    fun normalizeHighlightSlotColors_padsMissingOrZeroSlotsWithDefaults() {
        assertEquals(PRESET_HIGHLIGHT_COLORS, normalizeHighlightSlotColors(emptyList()))
        val partial = listOf(0x88FF0000.toInt(), 0, 0x9900FF00.toInt())
        val normalized = normalizeHighlightSlotColors(partial)
        assertEquals(5, normalized.size)
        assertEquals(0x88FF0000.toInt(), normalized[0])
        assertEquals(PRESET_HIGHLIGHT_COLORS[1], normalized[1])
        assertEquals(0x9900FF00.toInt(), normalized[2])
        assertEquals(PRESET_HIGHLIGHT_COLORS[3], normalized[3])
        assertEquals(PRESET_HIGHLIGHT_COLORS[4], normalized[4])
    }

    @Test
    fun withUpdatedHighlightSlotColor_updatesOnlyChosenSlot() {
        val customArgb = composeHighlightArgb(red = 220, green = 110, blue = 40, alpha = 150)
        val updated = withUpdatedHighlightSlotColor(emptyList(), slotIndex = 2, colorArgb = customArgb)
        assertEquals(5, updated.size)
        assertEquals(PRESET_HIGHLIGHT_COLORS[0], updated[0])
        assertEquals(PRESET_HIGHLIGHT_COLORS[1], updated[1])
        assertEquals(customArgb, updated[2])
        assertEquals(PRESET_HIGHLIGHT_COLORS[3], updated[3])
        assertEquals(PRESET_HIGHLIGHT_COLORS[4], updated[4])
    }

    @Test
    fun hexAndTransparencyHelpers_defaultZeroTransparencyAndRoundTripCleanly() {
        // 0% transparency maps to alpha 254 (never 255) so solid colours render solid on the page
        assertEquals(254, transparencyPercentToAlphaByte(0f))
        assertEquals(0f, initialPickerTransparencyPercent(PRESET_HIGHLIGHT_COLORS.first()), 0.01f)
        assertEquals(0f, initialPickerTransparencyPercent(composeHighlightArgb(0xAA, 0xBB, 0xCC, 254)), 0.01f)

        val alpha = transparencyPercentToAlphaByte(40f) // 60% opacity
        val argb = composeHighlightArgb(red = 0x3A, green = 0xB4, blue = 0xF2, alpha = alpha)
        val hex = formatHighlightHexArgb(argb)
        assertEquals(argb, parseHighlightHexArgb(hex, fallbackAlphaByte = 254))
        assertEquals(40f, initialPickerTransparencyPercent(argb), 1.0f)

        // 8-digit solid #FF...... clamps alpha to 254 so pasted solid hex renders solid
        val pastedSolid = parseHighlightHexArgb("#FFE11D48", fallbackAlphaByte = 254)
        assertEquals(composeHighlightArgb(0xE1, 0x1D, 0x48, 254), pastedSolid)

        // 6-digit hex preserves fallback alpha (clamped to 26..254)
        val sixDigit = parseHighlightHexArgb("#123456", fallbackAlphaByte = 140)
        assertEquals(composeHighlightArgb(0x12, 0x34, 0x56, 140), sixDigit)

        // Invalid hex strings return null
        assertNull(parseHighlightHexArgb("#1234", 200))
        assertNull(parseHighlightHexArgb("#ZZZZZZ", 200))
    }

    @Test
    fun resolveHighlightFillAlpha_preservesLegacyOpaqueDefaultAndHonorsSolidAndCustomTransparency() {
        // Legacy untouched 0xFF...... uses default 0.44f
        assertEquals(0.44f, resolveHighlightFillAlpha(0xFFA65C9C.toInt(), 0.44f), 0.001f)
        // Picker 0% transparency (alpha 254 = 0xFE) renders visually solid (~99.6%)
        val solidAlpha = resolveHighlightFillAlpha(0xFEA65C9C.toInt(), 0.44f)
        assertTrue("Expected solid (~0.996) opacity, got $solidAlpha", solidAlpha >= 0.99f)
        // Custom alpha 0x80 (~50% opacity) is honored directly
        val customAlpha = resolveHighlightFillAlpha(0x80A65C9C.toInt(), 0.44f)
        assertTrue("Expected ~0.50 opacity, got $customAlpha", customAlpha in 0.49f..0.51f)
        // Very low alpha clamps to minimum visibility floor (0.10f)
        assertEquals(0.10f, resolveHighlightFillAlpha(0x05A65C9C.toInt(), 0.44f), 0.001f)
    }
}
