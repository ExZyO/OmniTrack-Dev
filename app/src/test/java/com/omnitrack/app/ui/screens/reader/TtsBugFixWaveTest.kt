package com.omnitrack.app.ui.screens.reader

import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.tts.TtsCacheProvider
import com.omnitrack.app.data.reader.tts.VmTtsBookJobSummary
import com.omnitrack.app.data.reader.tts.VmTtsEngine
import com.omnitrack.app.data.reader.tts.VmTtsHealthResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsBugFixWaveTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun tocSelectionHelpers_useRealTocTitlesForSingleContiguousAndDisjointRanges() {
        val chapters = listOf(
            FishPregenChapterPickerEntry(0, "p1.xhtml", "Prologue: The Mist"),
            FishPregenChapterPickerEntry(1, "c1.xhtml", "Chapter 1: Crimson"),
            FishPregenChapterPickerEntry(2, "c2.xhtml", "Chapter 2: Situation"),
            FishPregenChapterPickerEntry(3, "c3.xhtml", "Chapter 3: Melissa"),
            FishPregenChapterPickerEntry(4, "c4.xhtml", "Chapter 4: Divination")
        )
        assertEquals(
            "Chapter 1: Crimson",
            TtsTocSelectionHelpers.formatScopeLabel(chapters, listOf(1))
        )
        assertEquals(
            "Chapter 1: Crimson \u2013 Chapter 3: Melissa (3 ch.)",
            TtsTocSelectionHelpers.formatScopeLabel(chapters, listOf(1, 2, 3))
        )
        // Disjoint multi-range (skipping chapter 2)
        val range1 = TtsTocSelectionHelpers.applyRangeSelection(emptySet(), 0, 1)
        val range2 = TtsTocSelectionHelpers.applyRangeSelection(range1, 3, 4)
        assertEquals(setOf(0, 1, 3, 4), range2)
        assertEquals(
            "Prologue: The Mist + 3 more (4 ch.)",
            TtsTocSelectionHelpers.formatScopeLabel(chapters, range2.toList())
        )
        assertEquals(
            "Whole book (5 ch.)",
            TtsTocSelectionHelpers.formatScopeLabel(chapters, listOf(0, 1, 2, 3, 4))
        )
    }

    @Test
    fun tocNext20Helper_extendsProgressivelyOnRepeatedTaps() {
        val tap1 = TtsTocSelectionHelpers.extendNextChapters(emptySet(), currentIndex = 5, maxIndex = 50, step = 20)
        assertEquals((5..24).toSet(), tap1)
        val tap2 = TtsTocSelectionHelpers.extendNextChapters(tap1, currentIndex = 5, maxIndex = 50, step = 20)
        assertEquals((5..44).toSet(), tap2)
        val tap3 = TtsTocSelectionHelpers.extendNextChapters(tap2, currentIndex = 5, maxIndex = 50, step = 20)
        assertEquals((5..50).toSet(), tap3)
    }

    @Test
    fun highlightTransparencyMemory_preservesUserSelectedTransparencyAcrossOpens() {
        // Untouched slot defaults to 0% before any user pick, then preserves user's last pick
        val untouched = PRESET_HIGHLIGHT_COLORS.first()
        assertEquals(0f, initialPickerTransparencyPercent(untouched, lastSelectedTransparencyPct = null), 0.01f)
        assertEquals(35f, initialPickerTransparencyPercent(untouched, lastSelectedTransparencyPct = 35f), 0.01f)

        // Already-customized slot always preserves its own saved transparency
        val customAlpha = transparencyPercentToAlphaByte(55f)
        val customSlot = composeHighlightArgb(0x22, 0x88, 0xEE, customAlpha)
        assertEquals(55f, initialPickerTransparencyPercent(customSlot, lastSelectedTransparencyPct = 10f), 1.0f)
    }

    @Test
    fun engineDisplayNames_useConsistentModalLabelAndNeverLeakRawFishVoiceIds() {
        assertEquals("Modal", TtsEngineDisplayNames.engineLabel("MODAL"))
        assertEquals("Modal", TtsEngineDisplayNames.engineLabel("MODAL_FISH"))
        assertEquals("Modal", TtsCacheProvider.MODAL.label)
        assertEquals("Modal", VmTtsEngine.MODAL_FISH.label)

        val rawHexId = "7f92f8afb8ec43bf81429cc1c9199cb1"
        val settings = ReaderThemeSettings(
            ttsEngine = "FISH_API",
            ttsFishApiVoiceId = rawHexId,
            ttsFishApiVoiceDisplay = rawHexId
        )
        val summary = TtsEngineDisplayNames.activeEngineSummary(settings)
        assertFalse("Raw hex voice ID must never leak into summary: $summary", summary.contains(rawHexId))
        assertTrue(summary.contains("Custom Voice"))
    }

    @Test
    fun vmProtocolModels_decodeRunningChunksAndActiveWorkerTelemetry() {
        val jobJson = """
            {
              "jobId": "job_1",
              "bookTitle": "Lord of the Mysteries",
              "engine": "FISH_API",
              "status": "RUNNING",
              "runningChunks": 2,
              "completedChunks": 5,
              "totalChunks": 47
            }
        """.trimIndent()
        val job = json.decodeFromString<VmTtsBookJobSummary>(jobJson)
        assertEquals(2, job.runningChunks)
        assertEquals(5, job.completedChunks)

        val healthJson = """
            {
              "status": "ok",
              "activeFishWorkers": 2,
              "activeModalWorkers": 1,
              "effectiveFishConcurrency": 2
            }
        """.trimIndent()
        val health = json.decodeFromString<VmTtsHealthResponse>(healthJson)
        assertEquals(2, health.activeFishWorkers)
        assertEquals(1, health.activeModalWorkers)
        assertEquals(2, health.effectiveFishConcurrency)
        assertTrue(com.omnitrack.app.data.preferences.DEFAULT_GEMINI_MODELS.any { it.id == "gemini-helium" })
    }
}
