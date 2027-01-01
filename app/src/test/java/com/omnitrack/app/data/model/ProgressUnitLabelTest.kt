package com.omnitrack.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressUnitLabelTest {
    @Test fun volumesOverrideWins() {
        assertEquals("VOLUMES", normalizeProgressUnit("VOLUMES"))
        assertEquals("Volumes", progressUnitLabel(normalizeProgressUnit(" volumes ")))
    }
    @Test fun chaptersOverrideWins() {
        assertEquals("CHAPTERS", normalizeProgressUnit("chapters", defaultUnit = "VOLUMES"))
    }
    @Test fun unsetOrGarbageFallsBackToDefault() {
        assertEquals("PAGES", normalizeProgressUnit(null))
        assertEquals("VOLUMES", normalizeProgressUnit("", defaultUnit = "VOLUMES"))
        assertEquals("CHAPTERS", normalizeProgressUnit("EPISODES", defaultUnit = "CHAPTERS"))
        assertEquals("Pages", progressUnitLabel("PAGES"))
    }
}
