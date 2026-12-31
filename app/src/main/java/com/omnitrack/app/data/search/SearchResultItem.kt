package com.omnitrack.app.data.search

import androidx.compose.runtime.Immutable
import com.omnitrack.app.data.artwork.CoverAutoHealManager
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus

/**
 * Universal search result item returned by OmniSearch across all 7 media verticals.
 */
@Immutable
data class SearchResultItem(
    val title: String,
    val nativeTitle: String? = null,
    val synopsis: String? = null,
    val coverUrl: String,
    val bannerUrl: String? = null,
    val mediaType: MediaType,
    val releaseYear: String? = null,
    val communityScore: Float? = null,
    val sourceProvider: String, // e.g. "AniList", "MangaDex", "Bangumi", "TMDb", "Steam", "VNDB"
    val anilistId: Long? = null,
    val malId: Long? = null,
    val bangumiId: Long? = null,
    val tmdbId: Long? = null,
    val imdbId: String? = null,
    val igdbId: Long? = null,
    val steamAppId: Long? = null,
    val vndbId: String? = null,
    val mangadexId: String? = null,
    val openLibraryId: String? = null,
    val hardcoverId: String? = null,
    val isbn: String? = null,
    val bookAuthor: String? = null,
    val bookFormat: String? = null,
    val comicVineId: Long? = null,
    val metronId: Long? = null,
    val comicPublisher: String? = null,
    val comicFormat: String? = null,
    val originCountry: String? = null,
    val platform: String? = null,
    val totalProgress: Double? = null,
    val runtimeMinutes: Int? = null,
    val fanficSourceSite: String? = null,
    val fanficSourceUrl: String? = null,
    val fanficWorkId: String? = null,
    val fanficPrimaryFandom: String? = null,
    val fanficWordCount: Int? = null,
    val fanficRating: String? = null,
    val fanficWorkStatus: String? = null,
    val fanficIsCrossover: Boolean = false,
    val fanficTagsSearch: String? = null,
    val fanficMetaJson: String? = null,
    val searchAliases: String? = null,
    val mangaUpdatesId: String? = null,
    val isOneShot: Boolean = false
) {
    fun toMediaItemEntity(status: TrackingStatus = TrackingStatus.PLAN_TO_TRACK): MediaItemEntity {
        val effectiveCover = CoverAutoHealManager.lookupHealedUrl(
            url1 = coverUrl,
            itemKey = CoverAutoHealManager.itemKeyForSearchItem(this)
        ) ?: coverUrl
        return MediaItemEntity(
            title = title,
            nativeTitle = nativeTitle,
            synopsis = synopsis,
            coverUrl = LosslessCoverMapper.toLosslessUrl(effectiveCover),
            bannerUrl = bannerUrl?.let { LosslessCoverMapper.toLosslessUrl(it) },
            mediaType = mediaType,
            status = status,
            currentProgress = 0.0,
            totalProgress = totalProgress,
            platform = platform,
            userRating = null,
            anilistId = anilistId,
            malId = malId,
            bangumiId = bangumiId,
            tmdbId = tmdbId,
            imdbId = imdbId,
            igdbId = igdbId,
            steamAppId = steamAppId,
            vndbId = vndbId,
            mangadexId = mangadexId,
            openLibraryId = openLibraryId,
            hardcoverId = hardcoverId,
            isbn = isbn,
            bookAuthor = bookAuthor,
            bookFormat = bookFormat,
            comicVineId = comicVineId,
            metronId = metronId,
            comicPublisher = comicPublisher,
            comicFormat = comicFormat,
            originCountry = originCountry,
            runtimeMinutes = runtimeMinutes,
            releaseYear = releaseYear,
            communityScore = communityScore,
            fanficSourceSite = fanficSourceSite,
            fanficSourceUrl = fanficSourceUrl,
            fanficWorkId = fanficWorkId,
            fanficPrimaryFandom = fanficPrimaryFandom,
            fanficWordCount = fanficWordCount,
            fanficRating = fanficRating,
            fanficWorkStatus = fanficWorkStatus,
            fanficIsCrossover = fanficIsCrossover,
            fanficTagsSearch = fanficTagsSearch,
            fanficMetaJson = fanficMetaJson,
            searchAliases = searchAliases,
            mangaUpdatesId = mangaUpdatesId
        )
    }
}

fun mergeSearchAliases(vararg raw: String?): String? {
    val seen = LinkedHashSet<String>()
    val result = ArrayList<String>()
    for (entry in raw) {
        if (entry.isNullOrBlank()) continue
        for (part in entry.split('|')) {
            val cleaned = part.trim()
            if (cleaned.length < 2) continue
            val key = cleaned.lowercase()
            if (seen.add(key)) {
                result.add(cleaned)
            }
        }
    }
    return result.takeIf { it.isNotEmpty() }?.joinToString(" | ")
}
