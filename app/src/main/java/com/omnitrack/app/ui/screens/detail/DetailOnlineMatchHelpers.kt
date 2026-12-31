package com.omnitrack.app.ui.screens.detail

import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.search.SearchResultItem

internal fun hasAnyOnlineMetadataId(item: MediaItemEntity): Boolean =
    item.anilistId != null ||
        item.malId != null ||
        item.tmdbId != null ||
        !item.imdbId.isNullOrBlank() ||
        item.bangumiId != null ||
        !item.vndbId.isNullOrBlank() ||
        item.igdbId != null ||
        item.steamAppId != null ||
        item.comicVineId != null ||
        !item.hardcoverId.isNullOrBlank() ||
        !item.openLibraryId.isNullOrBlank() ||
        !item.mangaUpdatesId.isNullOrBlank()

internal fun defaultOnlineMatchScopeFor(mediaType: MediaType): String = when (mediaType) {
    MediaType.ANIME -> "ANIME"
    MediaType.MANGA -> "MANGA"
    MediaType.NOVEL -> "LN"
    MediaType.BOOK -> "BOOK"
    MediaType.MOVIE -> "MOVIE"
    MediaType.SHOW -> "SHOW"
    MediaType.GAME -> "GAME"
    MediaType.VISUAL_NOVEL -> "VN"
    MediaType.COMIC -> "COMIC"
    MediaType.FANFICTION, MediaType.ALL -> "ALL"
}

internal fun buildOnlineMatchScopeTabsFor(mediaType: MediaType): List<Pair<String, String>> = when (mediaType) {
    MediaType.ANIME -> listOf("ANIME" to "Anime", "MANGA" to "Manga", "ALL" to "All")
    MediaType.MANGA -> listOf("MANGA" to "Manga", "LN" to "Light Novel", "ALL" to "All")
    MediaType.MOVIE, MediaType.SHOW -> listOf("SHOW" to "TV Show", "MOVIE" to "Movie", "ANIME" to "Anime", "ALL" to "All")
    MediaType.GAME -> listOf("GAME" to "Game", "VN" to "Visual Novel", "ALL" to "All")
    MediaType.VISUAL_NOVEL -> listOf("VN" to "Visual Novel", "GAME" to "Game", "ALL" to "All")
    MediaType.COMIC -> listOf("COMIC" to "Comic", "MANGA" to "Manga", "BOOK" to "Book")
    MediaType.NOVEL, MediaType.BOOK, MediaType.FANFICTION, MediaType.ALL -> listOf(
        "ALL" to "All",
        "LN" to "Light Novel",
        "WN" to "Web Novel",
        "BOOK" to "Book"
    )
}

/**
 * Pure merge helper for matching a custom library entry to an online search result.
 * Always clears `isCustomEntry = false` so fetched online extras (characters, reviews,
 * trailers, relations, recommendations) persist across app restarts.
 *
 * - When `keepCustomDetails == true`: keeps every non-blank user-entered detail (title,
 *   nativeTitle, synopsis, cover/banner, totalProgress, releaseYear, author, platform,
 *   originCountry) while binding online IDs and filling only blank fields.
 * - When `keepCustomDetails == false`: updates descriptive metadata and total count from
 *   the selected online match while always preserving the user's reading/watching progress,
 *   status, rating, personal notes, favorite state, and rewatch count.
 */
internal fun applyCustomEntryOnlineMatch(
    live: MediaItemEntity,
    result: SearchResultItem,
    keepCustomDetails: Boolean,
    useArtPriority: Boolean
): MediaItemEntity {
    val boundAnilist = result.anilistId ?: live.anilistId
    val boundMal = result.malId ?: live.malId
    val boundBangumi = result.bangumiId ?: live.bangumiId
    val boundHardcover = result.hardcoverId ?: live.hardcoverId
    val boundOpenLibrary = result.openLibraryId ?: live.openLibraryId
    val boundMangaUpdates = result.mangaUpdatesId ?: live.mangaUpdatesId
    val boundTmdb = result.tmdbId ?: live.tmdbId
    val boundImdb = result.imdbId ?: live.imdbId
    val boundVndb = result.vndbId ?: live.vndbId
    val boundIgdb = result.igdbId ?: live.igdbId
    val boundSteam = result.steamAppId ?: live.steamAppId
    val boundComicVine = result.comicVineId ?: live.comicVineId
    val boundAliases = result.searchAliases ?: live.searchAliases
    val now = System.currentTimeMillis()

    if (keepCustomDetails) {
        val nextCover = live.coverUrl.ifBlank { result.coverUrl }
        val nextBanner = live.bannerUrl?.takeIf { it.isNotBlank() } ?: result.bannerUrl
        val nextTotal = live.totalProgress?.takeIf { it > 0.0 } ?: result.totalProgress
        return live.copy(
            nativeTitle = live.nativeTitle?.takeIf { it.isNotBlank() } ?: result.nativeTitle,
            synopsis = live.synopsis?.takeIf { it.isNotBlank() } ?: result.synopsis?.takeIf { it.isNotBlank() },
            coverUrl = nextCover,
            bannerUrl = nextBanner,
            releaseYear = live.releaseYear?.takeIf { it.isNotBlank() } ?: result.releaseYear,
            communityScore = live.communityScore ?: result.communityScore,
            totalProgress = nextTotal,
            bookAuthor = live.bookAuthor?.takeIf { it.isNotBlank() } ?: result.bookAuthor,
            isbn = live.isbn?.takeIf { it.isNotBlank() } ?: result.isbn,
            platform = live.platform?.takeIf { it.isNotBlank() } ?: result.platform,
            originCountry = live.originCountry?.takeIf { it.isNotBlank() } ?: result.originCountry,
            anilistId = boundAnilist,
            malId = boundMal,
            bangumiId = boundBangumi,
            hardcoverId = boundHardcover,
            openLibraryId = boundOpenLibrary,
            mangaUpdatesId = boundMangaUpdates,
            tmdbId = boundTmdb,
            imdbId = boundImdb,
            vndbId = boundVndb,
            igdbId = boundIgdb,
            steamAppId = boundSteam,
            comicVineId = boundComicVine,
            searchAliases = boundAliases,
            isCustomEntry = false,
            lastUpdated = now
        )
    }

    val resolvedCover = if (useArtPriority && result.coverUrl.isNotBlank()) {
        result.coverUrl
    } else {
        live.coverUrl.ifBlank { result.coverUrl }
    }
    val nextMediaType = if (
        (live.mediaType == MediaType.BOOK || live.mediaType == MediaType.NOVEL) &&
        (result.mediaType == MediaType.BOOK || result.mediaType == MediaType.NOVEL)
    ) {
        result.mediaType
    } else {
        live.mediaType
    }
    return live.copy(
        title = result.title.ifBlank { live.title },
        nativeTitle = result.nativeTitle ?: live.nativeTitle,
        mediaType = nextMediaType,
        synopsis = result.synopsis?.takeIf { it.isNotBlank() } ?: live.synopsis,
        coverUrl = resolvedCover,
        bannerUrl = result.bannerUrl ?: live.bannerUrl,
        customCoverPath = if (useArtPriority && result.coverUrl.isNotBlank()) null else live.customCoverPath,
        customBannerPath = if (useArtPriority && !result.bannerUrl.isNullOrBlank()) null else live.customBannerPath,
        clearartUrl = null,
        releaseYear = result.releaseYear ?: live.releaseYear,
        communityScore = result.communityScore ?: live.communityScore,
        totalProgress = result.totalProgress?.takeIf { it > 0.0 } ?: live.totalProgress,
        bookAuthor = result.bookAuthor ?: live.bookAuthor,
        isbn = result.isbn ?: live.isbn,
        platform = result.platform ?: live.platform,
        originCountry = result.originCountry ?: live.originCountry,
        anilistId = boundAnilist,
        malId = boundMal,
        bangumiId = boundBangumi,
        hardcoverId = boundHardcover,
        openLibraryId = boundOpenLibrary,
        mangaUpdatesId = boundMangaUpdates,
        tmdbId = boundTmdb,
        imdbId = boundImdb,
        vndbId = boundVndb,
        igdbId = boundIgdb,
        steamAppId = boundSteam,
        comicVineId = boundComicVine,
        searchAliases = boundAliases,
        isCustomEntry = false,
        lastUpdated = now
    )
}
