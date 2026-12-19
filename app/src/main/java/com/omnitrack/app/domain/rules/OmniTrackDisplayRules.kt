package com.omnitrack.app.domain.rules

import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType

/**
 * Single source of truth for shared UI display, tracker binding, and category filtering rules.
 * Keeping these rules pure and centralized ensures Home, Discover, Library, and Details never drift.
 */
object OmniTrackDisplayRules {

    data class PosterRatingDisplay(
        val value: Float,
        val isUserRating: Boolean
    )

    enum class BookSubcategory(val label: String) {
        ALL("All"),
        BOOK("Books"),
        LIGHT_NOVEL("Light Novels"),
        WEB_NOVEL("Web Novels")
    }

    /**
     * Resolves which rating (if any) should appear on a poster card given the user's independent
     * visibility preferences for personal ratings vs tracker/community ratings.
     */
    fun resolvePosterRating(
        userRating: Float?,
        trackerRating: Float?,
        showUserRatings: Boolean,
        showTrackerRatings: Boolean
    ): PosterRatingDisplay? {
        val validUser = userRating?.takeIf { it > 0f }
        if (validUser != null && showUserRatings) {
            return PosterRatingDisplay(value = validUser, isUserRating = true)
        }
        val validTracker = trackerRating?.takeIf { it > 0f }
        if (validTracker != null && showTrackerRatings) {
            return PosterRatingDisplay(value = validTracker, isUserRating = false)
        }
        return null
    }

    /**
     * Returns whether a tracker key is actively bound given its ID presence and suppression set.
     * Supports wildcard "*" suppression (used when Auto-Bind is OFF).
     */
    fun isTrackerKeyBound(
        trackerKey: String,
        hasRemoteId: Boolean,
        unboundKeys: Set<String>
    ): Boolean {
        if (!hasRemoteId) return false
        if ("*" in unboundKeys) return false
        return trackerKey.trim().uppercase() !in unboundKeys
    }

    /**
     * Counts how many external trackers are actively bound to [item], excluding suppressed keys.
     */
    fun countBoundTrackers(
        item: MediaItemEntity,
        unboundKeys: Set<String>,
        mdblistEnabled: Boolean = false
    ): Int {
        if ("*" in unboundKeys) return 0
        val isVideoForMdblist = item.mediaType == MediaType.MOVIE ||
            item.mediaType == MediaType.SHOW ||
            item.mediaType == MediaType.ANIME
        val checks = listOf(
            "ANILIST" to (item.anilistId != null),
            "MAL" to (item.malId != null),
            "BANGUMI" to (item.bangumiId != null),
            "SIMKL" to (item.simklId != null),
            "TRAKT" to (item.traktId != null),
            "TMDB" to (item.tmdbId != null),
            "OPENLIBRARY" to (!item.openLibraryId.isNullOrBlank()),
            "HARDCOVER" to (!item.hardcoverId.isNullOrBlank()),
            "VNDB" to (!item.vndbId.isNullOrBlank()),
            "COMICK" to (!item.comickId.isNullOrBlank()),
            "STEAM" to (item.steamAppId != null),
            "IGDB" to (item.igdbId != null),
            "MDBLIST" to (mdblistEnabled && isVideoForMdblist && (!item.imdbId.isNullOrBlank() || item.tmdbId != null))
        )
        return checks.count { (key, hasId) -> isTrackerKeyBound(key, hasId, unboundKeys) }
    }

    /**
     * Classifies an item inside the combined Books/Light Novels/Web Novels view.
     */
    fun classifyBookSubcategory(item: MediaItemEntity): BookSubcategory {
        return classifyBookSubcategoryFromSummary(
            mediaType = item.mediaType,
            platform = item.platform,
            originCountry = item.originCountry,
            fanficSourceSite = item.fanficSourceUrl,
            categoryNames = item.categoryNames,
            title = item.title
        )
    }

    fun classifyBookSubcategoryFromSummary(
        mediaType: MediaType,
        platform: String? = null,
        originCountry: String? = null,
        fanficSourceSite: String? = null,
        categoryNames: String? = null,
        title: String? = null
    ): BookSubcategory {
        if (mediaType == MediaType.BOOK) return BookSubcategory.BOOK
        val hint = listOfNotNull(platform, categoryNames, originCountry)
            .joinToString(" ")
            .lowercase()
        val titleLower = title.orEmpty().lowercase()
        val wnPlatforms = listOf("royalroad", "royal road", "novelupdates", "novel updates", "syosetu", "kakuyomu", "scribblehub", "scribble hub", "webnovel", "wuxiaworld", "qidian")
        val isWebNovel = "web novel" in hint ||
            "webnovel" in hint ||
            "wn" in hint.split(' ', ',', '/', '|') ||
            wnPlatforms.any { it in hint } ||
            "(web novel)" in titleLower ||
            "(wn)" in titleLower ||
            "[wn]" in titleLower ||
            !fanficSourceSite.isNullOrBlank()
        if (mediaType == MediaType.NOVEL) {
            return if (isWebNovel) BookSubcategory.WEB_NOVEL else BookSubcategory.LIGHT_NOVEL
        }
        return BookSubcategory.BOOK
    }

    fun matchesBookSubcategory(item: MediaItemEntity, filter: BookSubcategory): Boolean {
        if (item.mediaType != MediaType.BOOK && item.mediaType != MediaType.NOVEL) return false
        if (filter == BookSubcategory.ALL) return true
        return classifyBookSubcategory(item) == filter
    }
}
