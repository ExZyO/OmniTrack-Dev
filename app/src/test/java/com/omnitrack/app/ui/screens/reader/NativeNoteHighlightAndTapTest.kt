package com.omnitrack.app.ui.screens.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeNoteHighlightAndTapTest {

    @Test
    fun resolveRenderHighlightColor_normalizesZeroAlphaAndBlackOnDarkCanvas() {
        assertEquals(
            NOTE_UNDERLINE_YELLOW_ARGB,
            resolveRenderHighlightColorArgb(0x00000000, hasNote = true, isDarkCanvas = true)
        )
        assertEquals(
            DEFAULT_HIGHLIGHT_FALLBACK_ARGB,
            resolveRenderHighlightColorArgb(0x00000000, hasNote = false, isDarkCanvas = true)
        )
        assertEquals(
            0xFF33AAFF.toInt(),
            resolveRenderHighlightColorArgb(0x0033AAFF, hasNote = true, isDarkCanvas = true)
        )
        assertEquals(
            NOTE_UNDERLINE_YELLOW_ARGB,
            resolveRenderHighlightColorArgb(0xFF0A0A0A.toInt(), hasNote = true, isDarkCanvas = true)
        )
        assertEquals(
            0xFFA65C9C.toInt(),
            resolveRenderHighlightColorArgb(0xFFA65C9C.toInt(), hasNote = true, isDarkCanvas = true)
        )
    }

    @Test
    fun notePillHitTest_usesForgivingPadAndPicksNearestNoteWhilePlainStaysExact() {
        val rects = listOf(
            PurePillHitRect(id = 1L, spanLength = 10, isNote = true, left = 40f, top = 100f, right = 110f, bottom = 124f),
            PurePillHitRect(id = 2L, spanLength = 10, isNote = true, left = 160f, top = 100f, right = 230f, bottom = 124f),
            PurePillHitRect(id = 3L, spanLength = 20, isNote = false, left = 40f, top = 200f, right = 200f, bottom = 224f)
        )

        val paddedNoteHit = pickBestPurePillHit(
            rects = rects,
            tapX = 75f,
            tapY = 139f,
            tinyMaxWidthPx = 40f,
            tinyCushionPx = 14f,
            noteHitPadPx = 60f
        )
        assertNotNull(paddedNoteHit)
        assertEquals(1L, paddedNoteHit!!.id)
        assertFalse(paddedNoteHit.isExact)
        assertEquals(15f, paddedNoteHit.distancePx, 0.5f)

        val nearerNote = pickBestPurePillHit(
            rects = rects,
            tapX = 145f,
            tapY = 112f,
            tinyMaxWidthPx = 40f,
            tinyCushionPx = 14f,
            noteHitPadPx = 60f
        )
        assertEquals(2L, nearerNote?.id)

        val plainMiss = pickBestPurePillHit(
            rects = rects,
            tapX = 100f,
            tapY = 239f,
            tinyMaxWidthPx = 40f,
            tinyCushionPx = 14f,
            noteHitPadPx = 60f
        )
        assertNull(plainMiss)

        val plainExact = pickBestPurePillHit(
            rects = rects,
            tapX = 100f,
            tapY = 212f,
            tinyMaxWidthPx = 40f,
            tinyCushionPx = 14f,
            noteHitPadPx = 60f
        )
        assertEquals(3L, plainExact?.id)
        assertTrue(plainExact!!.isExact)
    }

    @Test
    fun chooseLinkOrHighlightTap_exactHighlightBeatsLinkAndNearestWinsPadded() {
        assertEquals(
            BlockTapWinner.HIGHLIGHT,
            chooseLinkOrHighlightTapPure(
                hitIsExact = true,
                hitIsNote = true,
                hitDistPx = 0f,
                linkDistPx = 0f,
                exactLinkThresholdPx = 12f
            )
        )
        assertEquals(
            BlockTapWinner.LINK,
            chooseLinkOrHighlightTapPure(
                hitIsExact = false,
                hitIsNote = true,
                hitDistPx = 18f,
                linkDistPx = 0f,
                exactLinkThresholdPx = 12f
            )
        )
        assertEquals(
            BlockTapWinner.HIGHLIGHT,
            chooseLinkOrHighlightTapPure(
                hitIsExact = false,
                hitIsNote = true,
                hitDistPx = 15f,
                linkDistPx = 35f,
                exactLinkThresholdPx = 12f
            )
        )
        assertEquals(
            BlockTapWinner.LINK,
            chooseLinkOrHighlightTapPure(
                hitIsExact = false,
                hitIsNote = true,
                hitDistPx = 30f,
                linkDistPx = 15f,
                exactLinkThresholdPx = 12f
            )
        )
        assertEquals(
            BlockTapWinner.NONE,
            chooseLinkOrHighlightTapPure(
                hitIsExact = false,
                hitIsNote = false,
                hitDistPx = null,
                linkDistPx = null,
                exactLinkThresholdPx = 12f
            )
        )
    }
}

