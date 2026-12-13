package com.omnitrack.app.domain.rules

import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedDisplayRulesTest {

    @Test
    fun resolvePosterRating_honorsIndependentUserAndTrackerToggles() {
        val both = OmniTrackDisplayRules.resolvePosterRating(
            userRating = 8.5f,
            trackerRating = 7.2f,
            showUserRatings = true,
            showTrackerRatings = true
        )
        assertNotNull(both)
        assertEquals(8.5f, both!!.value, 0.001f)
        assertTrue(both.isUserRating)

        val trackerOnly = OmniTrackDisplayRules.resolvePosterRating(
            userRating = 8.5f,
            trackerRating = 7.2f,
            showUserRatings = false,
            showTrackerRatings = true
        )
        assertNotNull(trackerOnly)
        assertEquals(7.2f, trackerOnly!!.value, 0.001f)
        assertFalse(trackerOnly.isUserRating)

        val userOnlyUnrated = OmniTrackDisplayRules.resolvePosterRating(
            userRating = null,
            trackerRating = 7.2f,
            showUserRatings = true,
            showTrackerRatings = false
        )
        assertNull(userOnlyUnrated)

        val neither = OmniTrackDisplayRules.resolvePosterRating(
            userRating = 9.0f,
            trackerRating = 8.0f,
            showUserRatings = false,
            showTrackerRatings = false
        )
        assertNull(neither)
    }

    @Test
    fun trackerBinding_respectsWildcardAndPerKeySuppression() {
        assertTrue(OmniTrackDisplayRules.isTrackerKeyBound("TMDB", true, emptySet()))
        assertFalse(OmniTrackDisplayRules.isTrackerKeyBound("TMDB", false, emptySet()))
        assertFalse(OmniTrackDisplayRules.isTrackerKeyBound("TMDB", true, setOf("*")))
        assertFalse(OmniTrackDisplayRules.isTrackerKeyBound("TMDB", true, setOf("TMDB")))
        assertTrue(OmniTrackDisplayRules.isTrackerKeyBound("ANILIST", true, setOf("TMDB")))

        val sample = MediaItemEntity(
            title = "Sample Show",
            coverUrl = "",
            mediaType = MediaType.SHOW,
            tmdbId = 12345L,
            imdbId = "tt1234567",
            traktId = 99L
        )
        assertEquals(3, OmniTrackDisplayRules.countBoundTrackers(sample, emptySet(), mdblistEnabled = true))
        assertEquals(2, OmniTrackDisplayRules.countBoundTrackers(sample, emptySet(), mdblistEnabled = false))
        assertEquals(0, OmniTrackDisplayRules.countBoundTrackers(sample, setOf("*"), mdblistEnabled = true))
    }

    @Test
    fun bookSubcategoryClassification_separatesBooksLightNovelsAndWebNovels() {
        val book = MediaItemEntity(title = "Dune", coverUrl = "", mediaType = MediaType.BOOK)
        val ln = MediaItemEntity(title = "Re:Zero", coverUrl = "", mediaType = MediaType.NOVEL, platform = "Light Novel")
        val wn = MediaItemEntity(title = "ORV", coverUrl = "", mediaType = MediaType.NOVEL, platform = "Web Novel")

        assertEquals(OmniTrackDisplayRules.BookSubcategory.BOOK, OmniTrackDisplayRules.classifyBookSubcategory(book))
        assertEquals(OmniTrackDisplayRules.BookSubcategory.LIGHT_NOVEL, OmniTrackDisplayRules.classifyBookSubcategory(ln))
        assertEquals(OmniTrackDisplayRules.BookSubcategory.WEB_NOVEL, OmniTrackDisplayRules.classifyBookSubcategory(wn))

        assertTrue(OmniTrackDisplayRules.matchesBookSubcategory(wn, OmniTrackDisplayRules.BookSubcategory.ALL))
        assertTrue(OmniTrackDisplayRules.matchesBookSubcategory(wn, OmniTrackDisplayRules.BookSubcategory.WEB_NOVEL))
        assertFalse(OmniTrackDisplayRules.matchesBookSubcategory(wn, OmniTrackDisplayRules.BookSubcategory.LIGHT_NOVEL))
    }
}
