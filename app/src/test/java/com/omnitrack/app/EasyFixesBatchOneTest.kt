package com.omnitrack.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.omnitrack.app.ui.components.SPLASH_ACCENT_MATCH_THEME
import com.omnitrack.app.ui.components.resolveStartupSplashAccent
import com.omnitrack.app.ui.screens.reader.buildDictionaryLookupUrl
import com.omnitrack.app.ui.screens.reader.computeJumpBarBottomPaddingDp
import com.omnitrack.app.ui.screens.reader.computeNativeCanvasBottomPaddingDp
import com.omnitrack.app.ui.screens.reader.computePinchHudBottomPaddingDp
import com.omnitrack.app.ui.theme.AccentArctic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EasyFixesBatchOneTest {

    // --- Fix 1: Startup splash default blue ---
    @Test
    fun splashAccentDefaultsToBlueWhenUnset() {
        val themeGold = Color(0xFFE8C26A)
        assertEquals(AccentArctic, resolveStartupSplashAccent("", themeAccent = themeGold))
        assertEquals(AccentArctic, resolveStartupSplashAccent("   ", themeAccent = themeGold))
    }

    @Test
    fun splashAccentPreservesExplicitCustomHexAndMatchSentinel() {
        val themeGold = Color(0xFFE8C26A)
        val crimson = Color(0xFFE5484D)
        assertEquals(crimson, resolveStartupSplashAccent("#E5484D", themeAccent = themeGold))
        assertEquals(themeGold, resolveStartupSplashAccent(SPLASH_ACCENT_MATCH_THEME, themeAccent = themeGold))
        assertEquals(themeGold, resolveStartupSplashAccent("match", themeAccent = themeGold))
    }

    // --- Fix 2: Dict. button lookup URL ---
    @Test
    fun dictionaryLookupUsesWiktionaryWhenGoogleDefineDisabled() {
        assertEquals(
            "https://en.wiktionary.org/wiki/serendipity",
            buildDictionaryLookupUrl("  serendipity happens  ", useGoogleDefine = false)
        )
        assertNull(buildDictionaryLookupUrl("   ", useGoogleDefine = false))
    }

    @Test
    fun dictionaryLookupUsesGoogleDefineWhenEnabled() {
        assertEquals(
            "https://www.google.com/search?q=define+serendipity",
            buildDictionaryLookupUrl("  \"serendipity,\" ", useGoogleDefine = true)
        )
        assertEquals(
            "https://www.google.com/search?q=define+ad+hoc",
            buildDictionaryLookupUrl("ad   hoc", useGoogleDefine = true)
        )
        assertNull(buildDictionaryLookupUrl("", useGoogleDefine = true))
    }

    // --- Fix 3: Jump bar & pinch HUD clear docked audiobook player ---
    @Test
    fun jumpBarAndPinchHudClearDockedAudiobookBar() {
        val dockedCompact = 122.dp
        val footer = 44.dp

        val jumpUndocked = computeJumpBarBottomPaddingDp(footer, 0.dp, 36.dp)
        val jumpDocked = computeJumpBarBottomPaddingDp(footer, dockedCompact, 36.dp)
        assertTrue(jumpUndocked >= footer)
        assertTrue(jumpDocked >= footer + dockedCompact + 10.dp)

        val pinchUndocked = computePinchHudBottomPaddingDp(footer, 0.dp, hasActiveJumpBar = false)
        val pinchDocked = computePinchHudBottomPaddingDp(footer, dockedCompact, hasActiveJumpBar = false)
        val pinchDockedWithJump = computePinchHudBottomPaddingDp(footer, dockedCompact, hasActiveJumpBar = true)
        assertTrue(pinchUndocked >= 48.dp)
        assertTrue(pinchDocked >= footer + dockedCompact + 10.dp)
        assertTrue(pinchDockedWithJump > pinchDocked)
    }

    // --- Fix 4: Native reader canvas reserves full measured footer height ---
    @Test
    fun nativeCanvasReservesMeasuredFooterHeightPlusBreathingRoom() {
        val footer = 46.dp
        val padding = computeNativeCanvasBottomPaddingDp(
            footerHeightDp = footer,
            footerVisible = true,
            hasActiveJumpBar = false,
            audiobookDockedHeightDp = 0.dp,
            ttsControlsVisible = false
        )
        assertTrue(padding >= footer + 12.dp)
        assertEquals(60.dp, padding)

        val paddingWithDock = computeNativeCanvasBottomPaddingDp(
            footerHeightDp = footer,
            footerVisible = true,
            hasActiveJumpBar = true,
            audiobookDockedHeightDp = 122.dp,
            ttsControlsVisible = false
        )
        assertEquals(60.dp + 56.dp + 122.dp + 8.dp, paddingWithDock)
    }
}
