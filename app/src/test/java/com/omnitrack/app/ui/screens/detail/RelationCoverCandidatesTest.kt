package com.omnitrack.app.ui.screens.detail

import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.ui.screens.detail.components.relationCoverCandidates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RelationCoverCandidatesTest {

    @Test
    fun tmdbCover_gridFirstThenOriginalThenBanner() {
        val candidates = relationCoverCandidates(
            coverUrl = "https://image.tmdb.org/t/p/w500/poster.jpg",
            bannerUrl = "https://image.tmdb.org/t/p/w780/backdrop.jpg"
        ).map { it.toString() }
        assertEquals(
            listOf(
                "https://image.tmdb.org/t/p/w500/poster.jpg",
                "https://image.tmdb.org/t/p/original/poster.jpg",
                "https://image.tmdb.org/t/p/w500/backdrop.jpg",
                "https://image.tmdb.org/t/p/original/backdrop.jpg"
            ),
            candidates
        )
    }

    @Test
    fun missingCover_fallsBackToBanner() {
        val candidates = relationCoverCandidates(
            coverUrl = null,
            bannerUrl = "https://s4.anilist.co/file/anilistcdn/media/anime/banner/1.jpg"
        )
        assertTrue(candidates.isNotEmpty())
    }

    @Test
    fun deadLocalAndNoneValues_areDropped() {
        assertTrue(relationCoverCandidates("/no/such/cover.jpg", "NONE").isEmpty())
        assertTrue(relationCoverCandidates("", "  ").isEmpty())
    }

    @Test
    fun preferredCover_deadLibraryPath_returnsBlankSoRemoteCoverSurvives() {
        val summary = MediaCardSummary(
            id = 1L,
            title = "Example",
            coverUrl = "/no/such/cover.jpg",
            mediaType = MediaType.ANIME
        )
        assertEquals("", ArtworkModelResolver.preferredCover(summary))
        assertEquals(
            "https://example.com/cover.jpg",
            ArtworkModelResolver.preferredCover(summary.copy(coverUrl = "https://example.com/cover.jpg"))
        )
    }
}
