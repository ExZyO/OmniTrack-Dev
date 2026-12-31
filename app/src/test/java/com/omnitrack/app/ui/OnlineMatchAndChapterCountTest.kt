package com.omnitrack.app.ui

import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.enrichment.resolveMangaTotalChapters
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.data.search.prioritizeAndDedupe
import com.omnitrack.app.ui.screens.detail.applyCustomEntryOnlineMatch
import com.omnitrack.app.ui.screens.detail.buildOnlineMatchScopeTabsFor
import com.omnitrack.app.ui.screens.detail.defaultOnlineMatchScopeFor
import com.omnitrack.app.ui.screens.detail.hasAnyOnlineMetadataId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineMatchAndChapterCountTest {

    @Test
    fun aniListAuthority_beatsInflatedMangaDexDuplicateCount() {
        val total = resolveMangaTotalChapters(
            knownTotalChapters = 222,
            preferKnownTotalOnly = false,
            hasAniListAuthority = true,
            mdLastCh = 476,
            mdAggMaxCh = 476,
            muLatestChapter = 310,
            muTotalStatusChapters = 310,
            comickLastCh = 240,
            feedMaxCh = 476,
            currentProgressFloor = 100
        )
        assertEquals(222, total)
    }

    @Test
    fun manualTotalLock_beatsAllSourcesIncludingProgressAndAniList() {
        val total = resolveMangaTotalChapters(
            knownTotalChapters = 222,
            preferKnownTotalOnly = true,
            hasAniListAuthority = true,
            mdLastCh = 476,
            mdAggMaxCh = 476,
            muLatestChapter = 350,
            muTotalStatusChapters = 350,
            comickLastCh = 300,
            feedMaxCh = 476,
            currentProgressFloor = 250
        )
        assertEquals(222, total)
    }

    @Test
    fun unlinkedMangaWithoutAuthority_usesHighestAvailableSource() {
        val total = resolveMangaTotalChapters(
            knownTotalChapters = null,
            preferKnownTotalOnly = false,
            hasAniListAuthority = false,
            mdLastCh = 120,
            mdAggMaxCh = 0,
            muLatestChapter = 145,
            muTotalStatusChapters = 140,
            comickLastCh = 132,
            feedMaxCh = 128,
            currentProgressFloor = 10
        )
        assertEquals(145, total)
    }

    @Test
    fun customEntryMatch_keepCustomDetails_preservesUserFieldsAndPersistsOnlineIds() {
        val custom = MediaItemEntity(
            id = 42L,
            title = "My Custom Manhwa",
            synopsis = "My own summary",
            coverUrl = "https://example.com/custom-cover.jpg",
            mediaType = MediaType.MANGA,
            status = TrackingStatus.IN_PROGRESS,
            currentProgress = 55.0,
            totalProgress = 222.0,
            userRating = 9.0f,
            personalNotes = "Great series",
            releaseYear = "2020",
            isCustomEntry = true
        )
        val online = SearchResultItem(
            title = "Official Online Title",
            nativeTitle = "원작",
            synopsis = "Online synopsis",
            coverUrl = "https://anilist.co/official.jpg",
            bannerUrl = "https://anilist.co/banner.jpg",
            mediaType = MediaType.MANGA,
            releaseYear = "2021",
            communityScore = 8.4f,
            sourceProvider = "AniList",
            anilistId = 123456L,
            malId = 654321L,
            totalProgress = 476.0
        )
        val merged = applyCustomEntryOnlineMatch(
            live = custom,
            result = online,
            keepCustomDetails = true,
            useArtPriority = true
        )
        assertFalse(merged.isCustomEntry) // ensures online extras reload after app restart
        assertEquals("My Custom Manhwa", merged.title)
        assertEquals("My own summary", merged.synopsis)
        assertEquals("https://example.com/custom-cover.jpg", merged.coverUrl)
        assertEquals(222.0, merged.totalProgress ?: 0.0, 0.001)
        assertEquals(55.0, merged.currentProgress, 0.001)
        assertEquals(9.0f, merged.userRating ?: 0f, 0.001f)
        assertEquals("Great series", merged.personalNotes)
        assertEquals("2020", merged.releaseYear)
        assertEquals(123456L, merged.anilistId)
        assertEquals(654321L, merged.malId)
        assertEquals("https://anilist.co/banner.jpg", merged.bannerUrl) // blank field filled cleanly
        assertTrue(hasAnyOnlineMetadataId(merged))
    }

    @Test
    fun customEntryMatch_useOnlineDetails_updatesMetaWhileKeepingProgressAndNotes() {
        val custom = MediaItemEntity(
            id = 42L,
            title = "Rough Draft Title",
            synopsis = "Old stub",
            coverUrl = "https://example.com/old.jpg",
            customCoverPath = "/local/old.jpg",
            mediaType = MediaType.MANGA,
            status = TrackingStatus.IN_PROGRESS,
            currentProgress = 55.0,
            totalProgress = 100.0,
            userRating = 8.5f,
            personalNotes = "Keep my note",
            isCustomEntry = true
        )
        val online = SearchResultItem(
            title = "Official Title",
            synopsis = "Full official synopsis",
            coverUrl = "https://anilist.co/cover.jpg",
            bannerUrl = "https://anilist.co/banner.jpg",
            mediaType = MediaType.MANGA,
            releaseYear = "2020",
            communityScore = 8.8f,
            sourceProvider = "AniList",
            anilistId = 123456L,
            totalProgress = 222.0
        )
        val merged = applyCustomEntryOnlineMatch(
            live = custom,
            result = online,
            keepCustomDetails = false,
            useArtPriority = true
        )
        assertFalse(merged.isCustomEntry)
        assertEquals("Official Title", merged.title)
        assertEquals("Full official synopsis", merged.synopsis)
        assertEquals("https://anilist.co/cover.jpg", merged.coverUrl)
        assertEquals(null, merged.customCoverPath)
        assertEquals(222.0, merged.totalProgress ?: 0.0, 0.001)
        assertEquals(55.0, merged.currentProgress, 0.001)
        assertEquals(8.5f, merged.userRating ?: 0f, 0.001f)
        assertEquals("Keep my note", merged.personalNotes)
        assertEquals(TrackingStatus.IN_PROGRESS, merged.status)
    }

    @Test
    fun onlineMatchScopeHelpers_startOnEntriesOwnMediaType() {
        assertEquals("MANGA", defaultOnlineMatchScopeFor(MediaType.MANGA))
        assertEquals("ANIME", defaultOnlineMatchScopeFor(MediaType.ANIME))
        assertEquals("SHOW", defaultOnlineMatchScopeFor(MediaType.SHOW))
        assertTrue(buildOnlineMatchScopeTabsFor(MediaType.MANGA).any { it.first == "MANGA" })
        assertTrue(buildOnlineMatchScopeTabsFor(MediaType.GAME).any { it.first == "GAME" })
    }

    @Test
    fun blackCloverOneShotDoesNotSwallowMainMangaSeriesInSearch() {
        val repo = com.omnitrack.app.data.search.OmniSearchRepository()
        val oneShot = SearchResultItem(
            title = "Black Clover",
            nativeTitle = "ブラッククローバー",
            coverUrl = "https://anilist.co/oneshot.jpg",
            mediaType = MediaType.MANGA,
            sourceProvider = "AniList",
            anilistId = 114652L,
            totalProgress = 1.0,
            isOneShot = true
        )
        val mainSeries = SearchResultItem(
            title = "Black Clover",
            nativeTitle = "ブラッククローバー",
            coverUrl = "https://anilist.co/main.jpg",
            mediaType = MediaType.MANGA,
            sourceProvider = "AniList",
            anilistId = 86123L,
            totalProgress = 392.0,
            isOneShot = false
        )
        val results = repo.let {
            with(it) { prioritizeAndDedupe(listOf(oneShot, mainSeries), "Black Clover") }
        }
        assertEquals(2, results.size)
        assertEquals(86123L, results[0].anilistId)
        assertEquals(392.0, results[0].totalProgress ?: 0.0, 0.001)
        assertEquals(114652L, results[1].anilistId)
        assertTrue(results[1].isOneShot)
    }
}
