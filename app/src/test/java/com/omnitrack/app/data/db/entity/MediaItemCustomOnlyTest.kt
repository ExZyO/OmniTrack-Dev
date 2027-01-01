package com.omnitrack.app.data.db.entity

import com.omnitrack.app.data.model.MediaType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaItemCustomOnlyTest {
    private fun item(isCustom: Boolean, anilistId: Long? = null, mangadexId: String? = null) =
        MediaItemEntity(title = "X", coverUrl = "", mediaType = MediaType.MANGA, isCustomEntry = isCustom, anilistId = anilistId, mangadexId = mangadexId)

    @Test fun protectedDiscoverEntryWithAnilistIdIsNotCustomOnly() {
        assertFalse(item(isCustom = true, anilistId = 1L).isCustomOnlyEntry())
    }
    @Test fun protectedEntryWithStringIdIsNotCustomOnly() {
        assertFalse(item(isCustom = true, mangadexId = "abc").isCustomOnlyEntry())
    }
    @Test fun trueCustomEntryIsCustomOnly() {
        assertTrue(item(isCustom = true).isCustomOnlyEntry())
    }
    @Test fun unprotectedEntryIsNotCustomOnly() {
        assertFalse(item(isCustom = false).isCustomOnlyEntry())
    }
}
