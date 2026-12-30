package com.omnitrack.app.ui

import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.GroupViewSettings
import com.omnitrack.app.data.preferences.LibrarySortOption
import com.omnitrack.app.data.preferences.TriStateFilter
import com.omnitrack.app.ui.components.buildUpdatedCustomEntry
import com.omnitrack.app.ui.screens.home.buildChildGroupCardModels
import com.omnitrack.app.ui.screens.home.collectAllDescendantGroupEntries
import com.omnitrack.app.ui.screens.home.collectGroupAvailableMediaTypes
import com.omnitrack.app.ui.screens.home.filterAndSortGroupMembers
import com.omnitrack.app.ui.screens.home.hasActiveGroupFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitHelpersParityTest {

    private fun summary(
        id: Long,
        title: String,
        mediaType: MediaType = MediaType.BOOK,
        status: TrackingStatus = TrackingStatus.IN_PROGRESS,
        progress: Double = 0.0,
        total: Double? = null,
        rating: Float? = null,
        lastUpdated: Long = id * 100L
    ) = MediaCardSummary(
        id = id,
        title = title,
        coverUrl = "https://example.com/$id.jpg",
        mediaType = mediaType,
        status = status,
        currentProgress = progress,
        totalProgress = total,
        userRating = rating,
        lastUpdated = lastUpdated
    )

    @Test
    fun hasActiveGroupFilters_detectsDefaultVsActive() {
        assertFalse(hasActiveGroupFilters(GroupViewSettings()))
        assertTrue(hasActiveGroupFilters(GroupViewSettings(selectedStatus = TrackingStatus.COMPLETED.name)))
        assertTrue(hasActiveGroupFilters(GroupViewSettings(filterMediaTypes = setOf(MediaType.BOOK.name))))
        assertTrue(hasActiveGroupFilters(GroupViewSettings(filterFavorite = TriStateFilter.INCLUDE.name)))
    }

    @Test
    fun groupDetailHelpers_collectDescendantsSortPinnedFirstAndAvailableTypes() {
        val child = LibraryGroupEntity(id = 10L, name = "Beta", parentGroupId = 1L, updatedAtMs = 500L)
        val nested = LibraryGroupEntity(id = 11L, name = "Alpha", parentGroupId = 10L, updatedAtMs = 900L)
        val child2 = LibraryGroupEntity(id = 12L, name = "Pinned", parentGroupId = 1L, updatedAtMs = 100L)
        val s1 = summary(1L, "Zeta", MediaType.BOOK, rating = 9f, progress = 5.0, total = 10.0)
        val s2 = summary(2L, "Alpha", MediaType.MANGA, rating = 7f, progress = 8.0, total = 10.0)
        val s3 = summary(3L, "Middle", MediaType.ANIME, rating = null, progress = 0.0, total = 12.0)

        val memberships = listOf(
            LibraryGroupItemEntity(mediaId = 2L, groupId = 11L, sortOrder = 0),
            LibraryGroupItemEntity(mediaId = 3L, groupId = 12L, sortOrder = 0)
        )
        val models = buildChildGroupCardModels(
            childGroups = listOf(child, child2),
            allGroups = listOf(child, nested, child2),
            allMemberships = memberships,
            allSummaries = listOf(s1, s2, s3),
            matchesGroupFilters = { _, _ -> true },
            hasAnyNonSearchFilter = false,
            debouncedSearchQuery = "",
            sortOption = LibrarySortOption.ALPHA.name,
            sortAscending = true,
            pinnedGroupIds = setOf(12L)
        )
        assertEquals(listOf(12L, 10L), models.map { it.groupId })
        assertEquals(1, models[1].itemCount)

        val types = collectGroupAvailableMediaTypes(
            memberItems = listOf(s1),
            childGroups = listOf(child, child2),
            allGroups = listOf(child, nested, child2),
            allMemberships = memberships,
            allSummaries = listOf(s1, s2, s3)
        )
        assertEquals(setOf(MediaType.BOOK, MediaType.MANGA, MediaType.ANIME), types.toSet())

        val descendants = collectAllDescendantGroupEntries(
            memberItems = listOf(s1),
            childGroups = listOf(child, child2),
            allGroups = listOf(child, nested, child2),
            allMemberships = memberships,
            allSummaries = listOf(s1, s2, s3)
        )
        assertEquals(setOf(1L, 2L, 3L), descendants.map { it.id }.toSet())

        val sortedMembers = filterAndSortGroupMembers(
            memberItems = listOf(s1, s2, s3),
            matchesGroupFilters = { _, _ -> true },
            sortOption = LibrarySortOption.MY_RATING.name,
            sortAscending = false,
            randomShuffleNonce = 0,
            pinnedMediaIds = setOf(3L)
        )
        assertEquals(listOf(3L, 1L, 2L), sortedMembers.map { it.id })
    }

    @Test
    fun buildUpdatedCustomEntry_mapsCreatorFieldsUrlsAndLinkedSeasonCleanly() {
        val existing = MediaItemEntity(
            id = 5L,
            title = "Old",
            coverUrl = "https://old/cover.jpg",
            customCoverPath = "/data/custom/5_cover.webp",
            mediaType = MediaType.BOOK
        )
        val updated = buildUpdatedCustomEntry(
            existingItem = existing,
            selectedType = MediaType.COMIC,
            title = "  New Title  ",
            nativeTitle = "  Alt  ",
            originCountryCode = "US",
            primaryCreator = "  Writer ",
            secondaryCreator = " Image Comics ",
            formatSubtype = " TPB ",
            releaseYear = "2025",
            selectedStatus = TrackingStatus.IN_PROGRESS,
            currentProgressStr = "4",
            totalProgressStr = "12",
            userRatingStr = "9.5",
            categoryNames = "Sci-Fi, Indie",
            synopsis = " Great comic ",
            initialCoverUrl = "https://old/cover.jpg",
            coverUrlInput = "https://new/cover.jpg",
            customCoverPath = "/data/custom/5_cover.webp",
            pickedLocalCover = false,
            initialBannerUrl = "",
            bannerUrlInput = "",
            customBannerPath = null,
            pickedLocalBanner = false,
            manualProtected = true,
            linkedParentMediaId = 42L,
            linkedSeasonNumberStr = ""
        )
        assertEquals("New Title", updated.title)
        assertEquals("Alt", updated.nativeTitle)
        assertEquals("US", updated.originCountry)
        assertEquals("Writer", updated.bookAuthor)
        assertEquals("Image Comics", updated.comicPublisher)
        assertEquals("TPB", updated.comicFormat)
        assertNull("Editing remote cover URL must clear previous custom cover path", updated.customCoverPath)
        assertEquals("https://new/cover.jpg", updated.coverUrl)
        assertEquals(4.0, updated.currentProgress, 0.001)
        assertEquals(12.0, updated.totalProgress!!, 0.001)
        assertEquals(9.5f, updated.userRating)
        assertTrue(updated.isCustomEntry)
        assertEquals(42L, updated.linkedParentMediaId)
        assertEquals(2, updated.linkedSeasonNumber)
    }
}
