package com.omnitrack.app.ui.screens.detail

import com.omnitrack.app.data.db.entity.BookEntryEntity
import com.omnitrack.app.data.db.entity.BookQuoteEntity
import com.omnitrack.app.data.db.entity.ComicIssueEntity
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.GameEntryEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.VnRouteEntity
import com.omnitrack.app.data.enrichment.AwardWinnerEntry
import com.omnitrack.app.data.model.BookDetailMeta
import com.omnitrack.app.data.model.ComicDetailMeta
import com.omnitrack.app.data.model.FanficSite
import com.omnitrack.app.data.model.GameDetailMeta
import com.omnitrack.app.data.model.VnDetailMeta
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.data.model.MediaSeason
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.NextAiringEpisode
import com.omnitrack.app.data.model.AnimeAiringSchedule
import com.omnitrack.app.data.model.AnimeCharacterItem
import com.omnitrack.app.data.model.AnimeRelationItem
import com.omnitrack.app.data.model.AnimeStaffItem
import com.omnitrack.app.data.preferences.DetailSectionItem
import com.omnitrack.app.data.preferences.DetailsPageLayoutDefaults
import com.omnitrack.app.ui.components.Season
import kotlinx.coroutines.flow.map
import com.omnitrack.app.data.model.AnimeTagItem
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.ui.screens.detail.components.DiscussionComment
import com.omnitrack.app.ui.screens.detail.components.CastMember
import com.omnitrack.app.ui.screens.detail.components.CommunityReview
import com.omnitrack.app.ui.screens.detail.components.MediaTrailer
import com.omnitrack.app.ui.screens.detail.components.NetworkProductionCompany
import com.omnitrack.app.ui.screens.detail.components.RecommendationItem
import com.omnitrack.app.data.model.ExternalLinkItem

data class AwardWinnersSheetState(
    val awardTitle: String,
    val awardQid: String?,
    val winners: List<AwardWinnerEntry> = emptyList(),
    val isLoading: Boolean = true
)

data class NovelDetailMeta(
    val resolvedMode: Boolean? = null,
    val anilistScore: Float? = null,
    val malScore: Float? = null,
    val kitsuScore: Float? = null,
    val mangaUpdatesScore: Float? = null,
    val bangumiScore: Float? = null
)

data class DetailUiState(
    val item: MediaItemEntity? = null,
    val previousItem: MediaItemEntity? = null,
    val nextItem: MediaItemEntity? = null,
    val seasons: List<Season> = emptyList(),
    val realSeasons: List<MediaSeason> = emptyList(),
    val realEpisodes: List<MediaEpisode> = emptyList(),
    val selectedSeasonNumber: Int = 1,
    val episodesBySeason: Map<Int, List<MediaEpisode>> = emptyMap(),
    val watchedEpisodes: Set<Pair<Int, Int>> = emptySet(),
    val recommendations: List<RecommendationItem> = emptyList(),
    val reviews: List<CommunityReview> = emptyList(),
    val cast: List<CastMember> = emptyList(),
    val trailers: List<MediaTrailer> = emptyList(),
    val companies: List<NetworkProductionCompany> = emptyList(),
    val collectionName: String? = null,
    val collectionItems: List<RecommendationItem> = emptyList(),
    val isPreviewMode: Boolean = false,
    val isLoading: Boolean = true,
    val hasPreviousEntry: Boolean = false,
    val hasNextEntry: Boolean = false,
    val nextAiringEpisode: NextAiringEpisode? = null,
    val animeCharacters: List<AnimeCharacterItem> = emptyList(),
    val animeStaff: List<AnimeStaffItem> = emptyList(),
    val animeRelations: List<AnimeRelationItem> = emptyList(),
    val animeAiring: AnimeAiringSchedule? = null,
    val sectionOrder: List<DetailSectionItem> = DetailsPageLayoutDefaults.defaultSections,
    val discussionComments: List<DiscussionComment> = emptyList(),
    val englishTitle: String? = null,
    val romajiTitle: String? = null,
    val anilistAuthToken: String? = null,
    val currentUsername: String? = null,
    val synonyms: List<String> = emptyList(),
    val tags: List<AnimeTagItem> = emptyList(),
    val popularity: Int? = null,
    val favourites: Int? = null,
    val durationMinutes: Int? = null,
    val preferredTitleLanguage: PreferredTitleLanguage = PreferredTitleLanguage.ROMAJI,
    val format: String? = null,
    val season: String? = null,
    val seasonYear: Int? = null,
    val source: String? = null,
    val countryOfOrigin: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val externalLinks: List<ExternalLinkItem> = emptyList(),
    val heroClearLogoUrl: String? = null,
    val isFillerSkipEnabled: Boolean = false,
    val hasFillers: Boolean = false,
    val isMangaSeasonGrouped: Boolean = false,
    val isLightNovelMode: Boolean = false,
    val novelDetailMeta: NovelDetailMeta = NovelDetailMeta(),
    val vnDetailMeta: VnDetailMeta = VnDetailMeta(),
    val vnRoutes: List<VnRouteEntity> = emptyList(),
    val gameDetailMeta: GameDetailMeta = GameDetailMeta(),
    val gameEntries: List<GameEntryEntity> = emptyList(),
    val bookDetailMeta: BookDetailMeta = BookDetailMeta(),
    val bookEntries: List<BookEntryEntity> = emptyList(),
    val bookQuotes: List<BookQuoteEntity> = emptyList(),
    val comicDetailMeta: ComicDetailMeta = ComicDetailMeta(),
    val comicIssues: List<ComicIssueEntity> = emptyList(),
    val fanficChapters: List<FanficChapterEntity> = emptyList(),
    val episodeMetaMap: Map<Pair<Int, Int>, EpisodeProgressEntity> = emptyMap()
)

data class FanficDetailAuxState(
    val isCheckingUpdates: Boolean = false,
    val updateMessage: String? = null,
    val webViewPrompt: Pair<FanficSite, String>? = null,
    val previewChapters: List<FanficChapterEntity> = emptyList()
)

internal data class PreviewAndAux(
    val previewItem: MediaItemEntity?,
    val recommendations: List<RecommendationItem>,
    val reviews: List<CommunityReview>,
    val cast: List<CastMember>,
    val trailers: List<MediaTrailer>,
    val realSeasons: List<MediaSeason>,
    val realEpisodes: List<MediaEpisode>,
    val selectedSeasonNumber: Int,
    val episodesBySeason: Map<Int, List<MediaEpisode>>,
    val companies: List<NetworkProductionCompany>,
    val collectionName: String? = null,
    val collectionItems: List<RecommendationItem> = emptyList(),
    val previousItem: MediaItemEntity? = null,
    val nextItem: MediaItemEntity? = null,
    val nextAiringEpisode: NextAiringEpisode? = null,
    val animeCharacters: List<AnimeCharacterItem> = emptyList(),
    val animeStaff: List<AnimeStaffItem> = emptyList(),
    val animeRelations: List<AnimeRelationItem> = emptyList(),
    val animeAiring: AnimeAiringSchedule? = null,
    val sectionOrderByMedia: Map<MediaType, List<DetailSectionItem>> = emptyMap(),
    val discussionComments: List<DiscussionComment> = emptyList(),
    val englishTitle: String? = null,
    val romajiTitle: String? = null,
    val anilistAuthToken: String? = null,
    val currentUsername: String? = null,
    val synonyms: List<String> = emptyList(),
    val tags: List<AnimeTagItem> = emptyList(),
    val popularity: Int? = null,
    val favourites: Int? = null,
    val durationMinutes: Int? = null,
    val format: String? = null,
    val season: String? = null,
    val seasonYear: Int? = null,
    val source: String? = null,
    val countryOfOrigin: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val externalLinks: List<ExternalLinkItem> = emptyList(),
    val heroClearLogoUrl: String? = null,
    val isFillerSkipEnabled: Boolean = false,
    val isMangaSeasonGrouped: Boolean = false,
    val novelDetailMeta: NovelDetailMeta = NovelDetailMeta(),
    val vnDetailMeta: VnDetailMeta = VnDetailMeta(),
    val gameDetailMeta: GameDetailMeta = GameDetailMeta(),
    val bookDetailMeta: BookDetailMeta = BookDetailMeta(),
    val comicDetailMeta: ComicDetailMeta = ComicDetailMeta(),
    val siblingSeasonWatched: Set<Pair<Int, Int>> = emptySet()
)

fun sanitizeCommunityComment(raw: String): String {
    return raw
        .replace("\r\n", "\n")
        .replace("\r", "\n")
        .replace(Regex("""(?i)\[/?spoiler\]"""), "")
        .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""<[^>]*>"""), "")
        .replace(Regex("""(?m)^#{1,6}\s*"""), "")
        .replace(Regex("""\[(.*?)\]\(.*?\)"""), "$1")
        .replace(Regex("""(?s)\*{3}(.*?)\*{3}"""), "$1")
        .replace(Regex("""(?s)_{3}(.*?)_{3}"""), "$1")
        .replace(Regex("""(?s)\*{2}(.*?)\*{2}"""), "$1")
        .replace(Regex("""(?s)_{2}(.*?)_{2}"""), "$1")
        .replace(Regex("""(?s)\*(.*?)\*"""), "$1")
        .replace(Regex("""(?s)_(.*?)_"""), "$1")
        .replace(Regex("""(?s)~~(.*?)~~"""), "$1")
        .replace(Regex("""(?m)^[-*_]{3,}\s*$"""), "")
        .replace(Regex("""_{2,}"""), "")
        .replace(Regex("""\*{2,}"""), "")
        .replace(Regex("""(?<=\s|^)_|_(?=\s|$)"""), "")
        .replace(Regex("""\n{3,}"""), "\n\n")
        .trim()
}

internal object SeriesContentMemoryCache {
    val seasonsCache = java.util.concurrent.ConcurrentHashMap<String, List<com.omnitrack.app.data.model.MediaSeason>>()
    val episodesCache = java.util.concurrent.ConcurrentHashMap<String, List<com.omnitrack.app.data.model.MediaEpisode>>()
    val episodesBySeasonCache = java.util.concurrent.ConcurrentHashMap<String, Map<Int, List<com.omnitrack.app.data.model.MediaEpisode>>>()
    val resolvedTmdbIdCache = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    val resolvedImdbIdCache = java.util.concurrent.ConcurrentHashMap<Long, String>()

    fun clearEpisodeCaches() {
        episodesCache.clear()
        episodesBySeasonCache.clear()
    }

    fun keysFor(
        item: MediaItemEntity?,
        tmdbId: Long? = item?.tmdbId,
        fallbackMediaId: Long = item?.id ?: 0L,
        effectiveAnilistId: Long? = item?.anilistId
    ): List<String> = buildList {
        val idToUse = item?.id?.takeIf { it > 0L } ?: fallbackMediaId.takeIf { it > 0L }
        if (idToUse != null) add("id_$idToUse")
        val alId = effectiveAnilistId?.takeIf { it > 0L }
        if (alId != null) add("al_$alId")
        val tid = tmdbId?.takeIf { it > 0L }
        if (tid != null && (item?.mediaType != MediaType.ANIME || alId == null)) {
            add("tmdb_$tid")
        }
        val titleNorm = item?.title?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        if (tid != null && titleNorm != null && item?.mediaType == MediaType.ANIME) {
            add("tmdb_${tid}_$titleNorm")
        }
    }

    fun findSeasons(
        item: MediaItemEntity?,
        tmdbId: Long? = item?.tmdbId,
        fallbackMediaId: Long = item?.id ?: 0L,
        effectiveAnilistId: Long? = item?.anilistId
    ): List<com.omnitrack.app.data.model.MediaSeason>? {
        for (k in keysFor(item, tmdbId, fallbackMediaId, effectiveAnilistId)) {
            seasonsCache[k]?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }

    fun findEpisodesBySeason(
        item: MediaItemEntity?,
        tmdbId: Long? = item?.tmdbId,
        fallbackMediaId: Long = item?.id ?: 0L,
        effectiveAnilistId: Long? = item?.anilistId
    ): Map<Int, List<com.omnitrack.app.data.model.MediaEpisode>>? {
        for (k in keysFor(item, tmdbId, fallbackMediaId, effectiveAnilistId)) {
            episodesBySeasonCache[k]?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }

    fun findSeasonEpisodes(
        item: MediaItemEntity?,
        tmdbId: Long?,
        seasonNumber: Int,
        fallbackMediaId: Long = item?.id ?: 0L,
        effectiveAnilistId: Long? = item?.anilistId
    ): List<com.omnitrack.app.data.model.MediaEpisode>? {
        for (k in keysFor(item, tmdbId, fallbackMediaId, effectiveAnilistId)) {
            episodesCache["$k:$seasonNumber"]?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }

    fun putSeasons(
        item: MediaItemEntity?,
        tmdbId: Long?,
        seasons: List<com.omnitrack.app.data.model.MediaSeason>,
        effectiveAnilistId: Long? = item?.anilistId
    ) {
        for (k in keysFor(item, tmdbId, effectiveAnilistId = effectiveAnilistId)) {
            seasonsCache[k] = seasons
        }
    }

    fun putEpisodesBySeason(
        item: MediaItemEntity?,
        tmdbId: Long?,
        map: Map<Int, List<com.omnitrack.app.data.model.MediaEpisode>>,
        effectiveAnilistId: Long? = item?.anilistId
    ) {
        for (k in keysFor(item, tmdbId, effectiveAnilistId = effectiveAnilistId)) {
            episodesBySeasonCache[k] = map
        }
    }

    fun putSeasonEpisodes(
        item: MediaItemEntity?,
        tmdbId: Long?,
        seasonNumber: Int,
        eps: List<com.omnitrack.app.data.model.MediaEpisode>,
        effectiveAnilistId: Long? = item?.anilistId
    ) {
        for (k in keysFor(item, tmdbId, effectiveAnilistId = effectiveAnilistId)) {
            episodesCache["$k:$seasonNumber"] = eps
        }
    }
}

data class CachedDetailAux(
    val recommendations: List<RecommendationItem> = emptyList(),
    val reviews: List<CommunityReview> = emptyList(),
    val cast: List<CastMember> = emptyList(),
    val trailers: List<MediaTrailer> = emptyList(),
    val companies: List<NetworkProductionCompany> = emptyList(),
    val collectionName: String? = null,
    val collectionItems: List<RecommendationItem> = emptyList(),
    val nextAiringEpisode: NextAiringEpisode? = null,
    val animeCharacters: List<AnimeCharacterItem> = emptyList(),
    val animeStaff: List<AnimeStaffItem> = emptyList(),
    val animeRelations: List<AnimeRelationItem> = emptyList(),
    val animeAiring: AnimeAiringSchedule? = null,
    val englishTitle: String? = null,
    val romajiTitle: String? = null,
    val seasonAniListIds: Map<Int, Long> = emptyMap(),
    val synonyms: List<String> = emptyList(),
    val tags: List<AnimeTagItem> = emptyList(),
    val popularity: Int? = null,
    val favourites: Int? = null,
    val durationMinutes: Int? = null,
    val format: String? = null,
    val season: String? = null,
    val seasonYear: Int? = null,
    val source: String? = null,
    val countryOfOrigin: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val externalLinks: List<ExternalLinkItem> = emptyList(),
    val seasonMalIds: Map<Int, Long> = emptyMap(),
    val heroClearLogoUrl: String? = null,
    val isMangaSeasonGrouped: Boolean = false,
    val novelDetailMeta: NovelDetailMeta = NovelDetailMeta(),
    val vnDetailMeta: VnDetailMeta = VnDetailMeta(),
    val vnDiscussionComments: List<DiscussionComment> = emptyList(),
    val gameDetailMeta: GameDetailMeta = GameDetailMeta(),
    val bookDetailMeta: BookDetailMeta = BookDetailMeta(),
    val comicDetailMeta: ComicDetailMeta = ComicDetailMeta(),
    val siblingSeasonWatched: Set<Pair<Int, Int>> = emptySet()
)

internal object DetailAuxMemoryCache {
    val cache = java.util.concurrent.ConcurrentHashMap<String, CachedDetailAux>()

    fun getCacheKey(item: MediaItemEntity): String? {
        if (item.id > 0L) return "id_${item.id}"
        if (item.mediaType == MediaType.COMIC && item.comicVineId != null && item.comicVineId > 0L) return "cv_${item.comicVineId}"
        if (item.mediaType == MediaType.COMIC && item.metronId != null && item.metronId > 0L) return "metron_${item.metronId}"
        if (item.mediaType == MediaType.BOOK && !item.openLibraryId.isNullOrBlank()) return "ol_${item.openLibraryId}"
        if (item.mediaType == MediaType.BOOK && !item.hardcoverId.isNullOrBlank()) return "hc_${item.hardcoverId}"
        if (item.mediaType == MediaType.GAME && item.igdbId != null && item.igdbId > 0L) return "igdb_${item.igdbId}"
        if (item.mediaType == MediaType.GAME && item.steamAppId != null && item.steamAppId > 0L) return "steam_${item.steamAppId}"
        if (!item.vndbId.isNullOrBlank()) return "vndb_${item.vndbId}"
        if (item.mediaType == MediaType.ANIME && item.anilistId != null && item.anilistId > 0L) {
            return "anilist_${item.mediaType}_${item.anilistId}"
        }
        val allowTmdbKey = item.mediaType == MediaType.SHOW || item.mediaType == MediaType.MOVIE ||
            (item.mediaType == MediaType.ANIME && (item.anilistId == null || item.anilistId <= 0L))
        if (allowTmdbKey && item.tmdbId != null && item.tmdbId > 0L) {
            return "tmdb_${if (item.mediaType == MediaType.MOVIE) "movie" else "tv"}_${item.tmdbId}"
        }
        if (item.anilistId != null && item.anilistId > 0L) return "anilist_${item.mediaType}_${item.anilistId}"
        if (item.malId != null && item.malId > 0L) return "mal_${item.mediaType}_${item.malId}"
        return null
    }

    fun getCacheKey(mediaId: Long): String? {
        return if (mediaId > 0L) "id_$mediaId" else null
    }

    fun getTmdbCacheKey(type: String, tmdbId: Long): String {
        return "tmdb_${type}_$tmdbId"
    }
}
