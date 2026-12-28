package com.omnitrack.app.ui.screens.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderPickerSelectionAndCompositingTest {

    // ---- BUG 0: Backup picker once-only auto-open guard ----

    @Test
    fun backupPickerAutoOpen_runsOnceOnFreshEntryAndNeverAfterImportOrRecreation() {
        assertTrue(
            shouldAutoOpenBackupPicker(
                autoOpenedPicker = false,
                hasSelectedUri = false,
                isImporting = false,
                hasImportCompleted = false
            )
        )
        assertFalse(
            shouldAutoOpenBackupPicker(
                autoOpenedPicker = true,
                hasSelectedUri = false,
                isImporting = false,
                hasImportCompleted = false
            )
        )
        assertFalse(
            shouldAutoOpenBackupPicker(
                autoOpenedPicker = false,
                hasSelectedUri = false,
                isImporting = false,
                hasImportCompleted = true
            )
        )
        assertFalse(
            shouldAutoOpenBackupPicker(
                autoOpenedPicker = false,
                hasSelectedUri = true,
                isImporting = false,
                hasImportCompleted = false
            )
        )
        assertFalse(
            shouldAutoOpenBackupPicker(
                autoOpenedPicker = false,
                hasSelectedUri = false,
                isImporting = true,
                hasImportCompleted = false
            )
        )
    }

    // ---- BUG 1: Word bounds & bidirectional selection range merge ----

    @Test
    fun findWordBoundsAt_whitespaceSnapsToSingleWordInsteadOfStraddlingTwoWords() {
        val text = "The quick brown fox jumps over"
        // Index 19 is the space between "fox" (16..19) and "jumps" (20..25)
        assertEquals(16 to 19, findWordBoundsAt(text, 19))
        assertEquals(16 to 19, findWordBoundsAt(text, 17))
        assertEquals(2 to 7, findWordBoundsAt("  hello world", 0))
    }

    @Test
    fun mergeWordAnchorSelection_keepsExactAnchorWordForwardAndBackward() {
        val forwardSame = mergeWordAnchorSelection(
            anchorBlock = 2,
            anchorWordStart = 40,
            anchorWordEnd = 45,
            focusBlock = 2,
            focusOffset = 90
        )
        assertEquals(MergedSelectionSpan(2, 40, 2, 90), forwardSame)

        val backwardSame = mergeWordAnchorSelection(
            anchorBlock = 2,
            anchorWordStart = 40,
            anchorWordEnd = 45,
            focusBlock = 2,
            focusOffset = 12
        )
        assertEquals(MergedSelectionSpan(2, 12, 2, 45), backwardSame)

        val forwardCross = mergeWordAnchorSelection(
            anchorBlock = 2,
            anchorWordStart = 40,
            anchorWordEnd = 45,
            focusBlock = 4,
            focusOffset = 18
        )
        assertEquals(MergedSelectionSpan(2, 40, 4, 18), forwardCross)

        val backwardCross = mergeWordAnchorSelection(
            anchorBlock = 2,
            anchorWordStart = 40,
            anchorWordEnd = 45,
            focusBlock = 1,
            focusOffset = 10
        )
        assertEquals(MergedSelectionSpan(1, 10, 2, 45), backwardCross)
    }

    // ---- BUG 2: Readium edge auto-scroll speed ramp ----

    @Test
    fun readiumEdgeScrollStep_rampsSmoothlyAndRespectsDirection() {
        assertEquals(0.0, computeReadiumEdgeScrollStep(0, 0.8f), 0.001)
        assertEquals(0.0, computeReadiumEdgeScrollStep(1, 0f), 0.001)

        val nearBottomEdge = computeReadiumEdgeScrollStep(1, 0.25f, minStepPx = 4f, maxStepPx = 16f)
        val deepBottomEdge = computeReadiumEdgeScrollStep(1, 1.0f, minStepPx = 4f, maxStepPx = 16f)
        assertEquals(7.0, nearBottomEdge, 0.01)
        assertEquals(16.0, deepBottomEdge, 0.01)
        assertTrue(deepBottomEdge > nearBottomEdge)

        val deepTopEdge = computeReadiumEdgeScrollStep(-1, 1.0f, minStepPx = 4f, maxStepPx = 16f)
        assertEquals(-16.0, deepTopEdge, 0.01)
    }

    // ---- BUG 4: Overlapping highlight alpha compositing ----

    @Test
    fun buildCompositedHighlightSegments_singleUnchangedAndOverlapBrighter() {
        val plum = 0xFFA65C9C.toInt()
        val layers = listOf(
            HighlightFillLayer(start = 0, end = 20, colorArgb = plum, alpha = 0.44f),
            HighlightFillLayer(start = 8, end = 14, colorArgb = plum, alpha = 0.44f)
        )
        val segs = buildCompositedHighlightSegments(layers, textLength = 30)
        assertEquals(3, segs.size)

        assertEquals(0, segs[0].start)
        assertEquals(8, segs[0].end)
        val singleAlpha = (segs[0].colorArgb ushr 24) and 0xFF

        assertEquals(8, segs[1].start)
        assertEquals(14, segs[1].end)
        val stackedAlpha = (segs[1].colorArgb ushr 24) and 0xFF
        assertTrue("Overlap alpha ($stackedAlpha) must be brighter than single ($singleAlpha)", stackedAlpha > singleAlpha + 40)
        assertEquals(175, stackedAlpha)

        assertEquals(segs[0].colorArgb, segs[2].colorArgb)
    }

    @Test
    fun compositeSrcOverArgb_blendsDifferentColorsSmoothly() {
        val plum = 0xFFA65C9C.toInt()
        val cyan = 0xFF4A90A4.toInt()
        val base = compositeSrcOverArgb(0, plum, 0.44f)
        val blended = compositeSrcOverArgb(base, cyan, 0.44f)
        val baseAlpha = (base ushr 24) and 0xFF
        val blendedAlpha = (blended ushr 24) and 0xFF
        assertTrue(blendedAlpha > baseAlpha)
        val outG = (blended ushr 8) and 0xFF
        assertTrue("Blended green $outG should be between 92 and 144", outG in 93..143)
    }
}
