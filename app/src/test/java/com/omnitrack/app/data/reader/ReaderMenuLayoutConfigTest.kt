package com.omnitrack.app.data.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderMenuLayoutConfigTest {

    @Test
    fun freeSnapGrid_preservesEmptySpacersAndCollapsesCompletelyEmptyRows() {
        val cfg = ReaderMenuLayoutConfig(
            topBarActions = listOf(ReaderMenuAction.SEARCH.key),
            bottomGridSlots = listOf(
                ReaderMenuAction.FONT.key, "", "", "", ReaderMenuAction.CONTENTS.key,
                "", "", "", "", ""
            )
        )
        val rows = cfg.activeBottomRows(showReadiumSwitch = true)
        assertEquals(1, rows.size)
        assertEquals(ReaderMenuAction.FONT, rows[0][0])
        assertNull(rows[0][1])
        assertNull(rows[0][2])
        assertNull(rows[0][3])
        assertEquals(ReaderMenuAction.CONTENTS, rows[0][4])

        val moved = cfg.swapOrMoveBottomSlot(0, 7)
        val twoRows = moved.activeBottomRows(showReadiumSwitch = true)
        assertEquals(2, twoRows.size)
        assertNull(twoRows[0][0])
        assertEquals(ReaderMenuAction.CONTENTS, twoRows[0][4])
        assertEquals(ReaderMenuAction.FONT, twoRows[1][2])
    }

    @Test
    fun encodeAndDecode_roundTripsCustomLayoutCleanly() {
        val custom = ReaderMenuLayoutConfig.AUDIO_FOCUS.toggleInOverflow(ReaderMenuAction.HISTORY.key)
        val encoded = custom.encode()
        val decoded = ReaderMenuLayoutConfig.decode(encoded)
        assertEquals(custom.normalized(), decoded)
        assertTrue(ReaderMenuAction.HISTORY.key in decoded.overflowActions)
    }

    @Test
    fun reorderOverflow_preservesExactDraggedOrder() {
        val cfg = ReaderMenuLayoutConfig.STANDARD
        val reordered = cfg.reorderOverflow(0, 2)
        assertEquals(
            listOf(
                ReaderMenuAction.KEEP_AWAKE.key,
                ReaderMenuAction.BOOK_INFO.key,
                ReaderMenuAction.TTS_CACHE.key,
                ReaderMenuAction.HISTORY.key,
                ReaderMenuAction.SETTINGS.key
            ),
            reordered.overflowActions
        )
        val decoded = ReaderMenuLayoutConfig.decode(reordered.encode())
        assertEquals(reordered.overflowActions, decoded.overflowActions)
    }

    @Test
    fun ttsCacheAction_isAvailableAndAudioFocusDoesNotDuplicateReadAloud() {
        assertTrue(ReaderMenuAction.TTS_CACHE.key in ReaderMenuLayoutConfig.STANDARD.overflowActions)
        assertTrue(ReaderMenuAction.TTS_CACHE.key in ReaderMenuLayoutConfig.AUDIO_FOCUS.topBarActions)
        assertTrue(ReaderMenuAction.LISTEN.key !in ReaderMenuLayoutConfig.AUDIO_FOCUS.overflowActions)
    }

    @Test
    fun minimalAndAudioFocusPresets_fillEntireFiveColumnRowWithoutGaps() {
        listOf(
            "MINIMAL" to ReaderMenuLayoutConfig.MINIMAL,
            "AUDIO_FOCUS" to ReaderMenuLayoutConfig.AUDIO_FOCUS
        ).forEach { (name, preset) ->
            val rows = preset.activeBottomRows(showReadiumSwitch = true)
            assertEquals("$name should have exactly one full bottom row", 1, rows.size)
            val row = rows.first()
            assertEquals("$name row must span all 5 columns", ReaderMenuLayoutConfig.COLUMNS, row.size)
            assertTrue("$name row must have no empty gap slots", row.all { it != null })
            assertEquals("$name row must have 5 distinct actions", 5, row.distinct().size)
        }
    }
}
