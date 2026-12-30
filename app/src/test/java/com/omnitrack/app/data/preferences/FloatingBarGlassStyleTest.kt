package com.omnitrack.app.data.preferences

import org.junit.Assert.assertEquals
import org.junit.Test

class FloatingBarGlassStyleTest {

    @Test
    fun fromKey_preservesExplicitChoiceAndMigratesLegacyLiveBlurToggle() {
        assertEquals(FloatingBarGlassStyle.OFF, FloatingBarGlassStyle.fromKey("OFF", fallbackLiveBlur = true))
        assertEquals(FloatingBarGlassStyle.FROSTED_BLUR, FloatingBarGlassStyle.fromKey("FROSTED_BLUR", fallbackLiveBlur = false))
        assertEquals(FloatingBarGlassStyle.LIQUID_GLASS, FloatingBarGlassStyle.fromKey("liquid_glass", fallbackLiveBlur = false))
        assertEquals(FloatingBarGlassStyle.FROSTED_BLUR, FloatingBarGlassStyle.fromKey(null, fallbackLiveBlur = true))
        assertEquals(FloatingBarGlassStyle.OFF, FloatingBarGlassStyle.fromKey(null, fallbackLiveBlur = false))
        assertEquals(FloatingBarGlassStyle.FROSTED_BLUR, FloatingBarGlassStyle.fromKey("unknown", fallbackLiveBlur = true))
    }
}
