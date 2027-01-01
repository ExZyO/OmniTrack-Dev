package com.omnitrack.app.ui.screens.detail

import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class DetailDisplayTitleTest {
    private fun item(isCustom: Boolean, title: String = "Edited Title", native: String? = "Native") =
        MediaItemEntity(
            title = title,
            coverUrl = "",
            mediaType = MediaType.MANGA,
            nativeTitle = native,
            isCustomEntry = isCustom,
            anilistId = 1L
        )

    @Test fun protectedEntryShowsStoredTitleInEveryLanguage() {
        for (pref in PreferredTitleLanguage.values()) {
            val (title, native) = resolveDetailDisplayTitles(item(isCustom = true), "English", "Romaji", pref)
            assertEquals("Edited Title", title)
            assertEquals("Native", native)
        }
    }

    @Test fun protectedEntryEditedToKnownOtherLanguageStillShowsStored() {
        val (title, _) = resolveDetailDisplayTitles(
            item(isCustom = true, title = "English"), "English", "Romaji", PreferredTitleLanguage.ROMAJI
        )
        assertEquals("English", title)
    }

    @Test fun unprotectedEntryKeepsPreferredLanguageResolution() {
        val unprotected = item(isCustom = false, title = "Stored")
        assertEquals(
            "English",
            resolveDetailDisplayTitles(unprotected, "English", "Romaji", PreferredTitleLanguage.ENGLISH).first
        )
        assertEquals(
            "Romaji",
            resolveDetailDisplayTitles(unprotected, "English", "Romaji", PreferredTitleLanguage.ROMAJI).first
        )
        assertEquals(
            "Native",
            resolveDetailDisplayTitles(unprotected, "English", "Romaji", PreferredTitleLanguage.NATIVE).first
        )
    }

    @Test fun unprotectedNativeResolutionSwapsSubtitle() {
        val (_, native) = resolveDetailDisplayTitles(
            item(isCustom = false, title = "Stored"), "English", "Romaji", PreferredTitleLanguage.NATIVE
        )
        assertEquals("English", native)
    }

    @Test fun unprotectedFallsBackToStoredTitleWithoutAuxTitles() {
        for (pref in PreferredTitleLanguage.values()) {
            val (title, _) = resolveDetailDisplayTitles(
                item(isCustom = false, title = "Stored", native = null), null, null, pref
            )
            assertEquals("Stored", title)
        }
    }
}
