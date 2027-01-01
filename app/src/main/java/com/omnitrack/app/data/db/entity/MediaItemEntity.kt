package com.omnitrack.app.data.db.entity

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import kotlinx.serialization.Serializable

@Serializable
@Immutable
@Entity(
    tableName = "media_items",
    indices = [
        Index("mediaType"),
        Index("status"),
        Index("lastUpdated"),
        Index("title"),
        Index("crossMediumGroupId")
    ]
)
data class MediaItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val nativeTitle: String? = null,
    val synopsis: String? = null,
    val coverUrl: String,
    val bannerUrl: String? = null,
    val mediaType: MediaType,
    val status: TrackingStatus = TrackingStatus.IN_PROGRESS,
    val currentProgress: Double = 0.0,
    val totalProgress: Double? = null,
    val userRating: Float? = null,
    val platform: String? = null,
    val categoryNames: String = "",
    val anilistId: Long? = null,
    val malId: Long? = null,
    val traktId: Long? = null,
    val simklId: Long? = null,
    val tmdbId: Long? = null,
    val imdbId: String? = null,
    val vndbId: String? = null,
    val comickId: String? = null,
    val hardcoverId: String? = null,
    val mangadexId: String? = null,
    val bangumiId: Long? = null,
    val igdbId: Long? = null,
    val steamAppId: Long? = null,
    val originCountry: String? = null,
    val customCoverPath: String? = null,
    val customBannerPath: String? = null,
    val artworkRole: String = "DEFAULT",
    val clearartUrl: String? = null,
    val communityScore: Float? = null,
    val imdbScore: Float? = null,
    val rtScore: Int? = null,
    val metacriticScore: Int? = null,
    val traktScore: Int? = null,
    val audienceScore: Int? = null,
    val releaseYear: String? = null,
    val simklMemo: String? = null,
    val simklPrivate: Boolean = true,
    val malComments: String? = null,
    val malRewatches: Int = 0,
    val anilistNotes: String? = null,
    val anilistPrivate: Boolean = false,
    val anilistFavorite: Boolean = false,
    val bangumiComment: String? = null,
    val bangumiPrivate: Boolean = false,
    val autoStatusEnabled: Boolean = true,
    val trailerYoutubeKey: String? = null,
    val studioOrNetwork: String? = null,
    val runtimeMinutes: Int? = null,
    val contentRating: String? = null,
    val airStatus: String? = null,
    val isFavorite: Boolean = false,
    val isSimklStatusLocked: Boolean = false,
    val simklStatus: TrackingStatus? = null,
    val isAnilistStatusLocked: Boolean = false,
    val anilistStatus: TrackingStatus? = null,
    val isMalStatusLocked: Boolean = false,
    val malStatus: TrackingStatus? = null,
    val isBangumiStatusLocked: Boolean = false,
    val bangumiStatus: TrackingStatus? = null,
    val isTraktStatusLocked: Boolean = false,
    val traktStatus: TrackingStatus? = null,
    val isComickStatusLocked: Boolean = false,
    val comickStatus: TrackingStatus? = null,
    val playtimeHours: Double = 0.0,
    val steamAchievementsUnlocked: Int? = null,
    val steamAchievementsTotal: Int? = null,
    val platforms: String? = null,
    val gameCompletionTier: String? = null,
    val openLibraryId: String? = null,
    val isbn: String? = null,
    val bookAuthor: String? = null,
    val bookFormat: String? = null,
    val bookTrackingMode: String? = null,
    val bookAudioMinutes: Int? = null,
    val bookTotalAudioMinutes: Int? = null,
    val bookTranslator: String? = null,
    val bookEditionLabel: String? = null,
    val excludedArtSources: String? = null,
    val comicVineId: Long? = null,
    val metronId: Long? = null,
    val comicPublisher: String? = null,
    val comicFormat: String? = null,
    val comicTrackingMode: String? = null,
    val trackerProgressOverrides: String? = null,
    val isCustomEntry: Boolean = false,
    val bannerFocalX: Float = 0f,
    val bannerFocalY: Float = 0f,
    val bannerZoom: Float = 1f,
    val personalNotes: String? = null,
    val startedAtMs: Long? = null,
    val finishedAtMs: Long? = null,
    val volumesProgress: Int = 0,
    val rewatchCount: Int = 0,
    val anilistCustomLists: String? = null,
    val anilistHiddenFromStatus: Boolean = false,
    val malPriority: Int = 0,
    val malTags: String? = null,
    val malRewatching: Boolean = false,
    val bangumiTags: String? = null,
    val matchedTrackerMetaJson: String? = null,
    val trackerOverridesJson: String? = null,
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
    val linkedParentMediaId: Long? = null,
    val linkedSeasonNumber: Int? = null,
    val crossMediumGroupId: String? = null,
    val searchAliases: String? = null,
    val mangaUpdatesId: String? = null,
    val kitsuId: Long? = null,
    val chimanewMangaId: Long? = null,
    val localEpubUri: String? = null,
    val localEpubFolderId: String? = null,
    val lastUpdated: Long = System.currentTimeMillis()
)

/** True when any external metadata source can still enrich this entry. */
fun MediaItemEntity.hasExternalMetadataIds(): Boolean =
    listOf<Number?>(anilistId, malId, traktId, simklId, tmdbId, bangumiId, igdbId, steamAppId, comicVineId, metronId, kitsuId, chimanewMangaId)
        .any { (it?.toLong() ?: 0L) > 0L } ||
        listOf(imdbId, vndbId, comickId, hardcoverId, mangadexId, openLibraryId, fanficWorkId, mangaUpdatesId)
            .any { !it.isNullOrBlank() }

/**
 * Manual Protection reuses [MediaItemEntity.isCustomEntry], so a protected
 * Discover/tracker entry also has the flag set. Only entries with no external
 * metadata source are truly custom-only; protected entries WITH external ids
 * must keep loading detail sections (overview/characters/genres/...), with
 * protection applied field-by-field (title/total locks), not whole-record.
 */
fun MediaItemEntity.isCustomOnlyEntry(): Boolean = isCustomEntry && !hasExternalMetadataIds()
