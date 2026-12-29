package com.omnitrack.app.ui.screens.home.views

import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.ui.components.HERO_LOOP_ORIGIN_PAGE
import com.omnitrack.app.ui.components.heroItemIndexForPage
import com.omnitrack.app.ui.components.heroPageForItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeHeroAtomicBindingTest {

    private fun summary(
        id: Long,
        title: String,
        mediaType: MediaType,
        tmdbId: Long? = null,
        anilistId: Long? = null,
        imdbId: String? = null
    ): MediaCardSummary = MediaCardSummary(
        id = id,
        title = title,
        coverUrl = "https://example.com/cover_$id.jpg",
        bannerUrl = "https://example.com/banner_$id.jpg",
        mediaType = mediaType,
        status = TrackingStatus.IN_PROGRESS,
        currentProgress = 1.0,
        totalProgress = 12.0,
        tmdbId = tmdbId,
        anilistId = anilistId,
        imdbId = imdbId,
        communityScore = 8.4f,
        lastUpdated = 1_000L
    )

    @Test
    fun logoCacheKey_rejectsBareRowIdCollisionAcrossDifferentTitlesAndTypes() {
        val showBeforeRestore = HomeHeroSlide.LocalSlide(
            summary(
                id = 12L,
                title = "The Walking Dead: Dead City",
                mediaType = MediaType.SHOW,
                tmdbId = 194583L,
                imdbId = "tt18546730"
            )
        )
        val animeAfterRestore = HomeHeroSlide.LocalSlide(
            summary(
                id = 12L,
                title = "Frieren: Beyond Journey's End",
                mediaType = MediaType.ANIME,
                anilistId = 154587L
            )
        )

        val showKey = showBeforeRestore.logoCacheKey()
        val animeKey = animeAfterRestore.logoCacheKey()

        assertNotEquals(showKey, animeKey)
        // Fresh L2_ namespace guarantees legacy bare-ID "L_12" cache entries can never match.
        assertTrue(showKey.startsWith("L2_"))
        assertTrue(animeKey.startsWith("L2_"))
        assertNotEquals("L_12", animeKey)
    }

    @Test
    fun originAnchoredPagerIndex_staysPinnedToSlideZeroAcrossColdStartPoolGrowth() {
        val growingCounts = listOf(1, 2, 3, 4, 5, 7, 8, 12, 15, 20, 50)
        for (count in growingCounts) {
            val idx = heroItemIndexForPage(
                page = HERO_LOOP_ORIGIN_PAGE,
                itemCount = count,
                originPage = HERO_LOOP_ORIGIN_PAGE
            )
            assertEquals("Page HERO_LOOP_ORIGIN_PAGE must always resolve to slide 0 for count=$count", 0, idx)
        }
    }

    @Test
    fun originAnchoredPager_navigatesForwardAndBackwardCleanlyAcrossAllCounts() {
        for (count in 2..15) {
            val nextIdx = heroItemIndexForPage(HERO_LOOP_ORIGIN_PAGE + 1, count, HERO_LOOP_ORIGIN_PAGE)
            val prevIdx = heroItemIndexForPage(HERO_LOOP_ORIGIN_PAGE - 1, count, HERO_LOOP_ORIGIN_PAGE)
            assertEquals(1, nextIdx)
            assertEquals(count - 1, prevIdx)

            for (target in 0 until count) {
                val targetPage = heroPageForItem(HERO_LOOP_ORIGIN_PAGE, target, count, HERO_LOOP_ORIGIN_PAGE)
                val roundTrip = heroItemIndexForPage(targetPage, count, HERO_LOOP_ORIGIN_PAGE)
                assertEquals(target, roundTrip)
            }
        }
    }
}
