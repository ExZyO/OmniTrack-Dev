package com.omnitrack.app.ui.screens.detail

import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.fanfic.FanficFetchResult
import com.omnitrack.app.data.fanfic.FanficSiteEngine
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.model.FanficSite
import com.omnitrack.app.data.model.decodeFanficMeta
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.sync.TrackerTokenManager
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.data.model.ExternalLinkItem

internal suspend fun DetailViewModel.loadVisualNovelAux(
    item: MediaItemEntity,
    auxGen: Long,
    isStillCurrentItem: () -> Boolean,
    persistAuxCache: () -> Unit
) {
        val sgdbKey = preferenceManager?.steamGridDbApiKey?.firstOrNull()?.ifBlank { null }
        val igdbClientId = preferenceManager?.igdbClientId?.firstOrNull()?.ifBlank { null }
        val igdbClientSecret = preferenceManager?.igdbClientSecret?.firstOrNull()?.ifBlank { null }
        val vnData = visualNovelEnrichmentSource.fetchFullVisualNovelData(
            item = item,
            steamGridDbApiKey = sgdbKey,
            igdbClientId = igdbClientId,
            igdbClientSecret = igdbClientSecret
        )
        if (!isStillCurrentItem()) return
        if (vnData != null) {
            _vnDetailMeta.value = vnData.vnDetailMeta
            _animeCharacters.value = vnData.characters
            _animeStaff.value = vnData.staff
            _animeRelations.value = vnData.relations
            _companies.value = vnData.companies
            _tags.value = vnData.tags
            _synonyms.value = vnData.synonyms
            _externalLinks.value = vnData.externalLinks
            _trailers.value = vnData.trailers
            if (vnData.discussionComments.isNotEmpty()) {
                _discussionComments.value = vnData.discussionComments
            }
            vnData.englishTitle?.let { _englishTitle.value = it }
            vnData.romajiTitle?.let { _romajiTitle.value = it }
            vnData.originCountry?.let { _countryOfOrigin.value = it }
            vnData.startDate?.let { _startDate.value = it }
            vnData.runtimeMinutes?.let { _durationMinutes.value = it }
            _format.value = "VISUAL_NOVEL"
            if (vnData.bangumiScore != null) {
                _novelDetailMeta.value = _novelDetailMeta.value.copy(bangumiScore = vnData.bangumiScore)
            }
            persistHeroMultiRatings(
                item,
                CachedMultiRatings(
                    vndbScore = vnData.vnDetailMeta.vndbScore,
                    steamPositivePct = vnData.vnDetailMeta.steamPositivePct,
                    bangumiScore = vnData.bangumiScore,
                    metacriticScore = vnData.metacriticScore
                )
            )
            if (!vnData.clearLogoUrl.isNullOrBlank()) {
                EnrichmentRepository.putCachedClearart(item, vnData.clearLogoUrl)
                _heroClearLogoUrl.value = vnData.clearLogoUrl
            }

            val prefLang = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
            val preferredTitle = when (prefLang) {
                com.omnitrack.app.data.preferences.PreferredTitleLanguage.ENGLISH ->
                    vnData.englishTitle ?: vnData.romajiTitle ?: vnData.nativeTitle
                com.omnitrack.app.data.preferences.PreferredTitleLanguage.ROMAJI ->
                    vnData.romajiTitle ?: vnData.englishTitle ?: vnData.nativeTitle
                com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE ->
                    vnData.nativeTitle ?: vnData.romajiTitle ?: vnData.englishTitle
            }
            val knownTitles = listOfNotNull(vnData.englishTitle, vnData.romajiTitle, vnData.nativeTitle)
            fun resolveUpdatedTitle(currentTitle: String): String {
                val trimmed = currentTitle.trim()
                return if (preferredTitle != null && knownTitles.any { it.equals(trimmed, ignoreCase = true) }) {
                    preferredTitle
                } else currentTitle
            }

            if (item.id > 0L) {
                val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                val excluded = latest.excludedArtSet()
                val bannerDisabled = latest.artworkRole == "DISABLE_BANNER" || latest.customBannerPath == "NONE"
                val allowedVnBanner = vnData.bannerUrl?.takeUnless {
                    isArtSourceExcluded(it, excluded, "VNDB") || ArtworkModelResolver.isAutoScreenshotUrl(it)
                }
                val hasStaleAutoShotBanner = latest.customBannerPath.isNullOrBlank() &&
                    ArtworkModelResolver.isAutoScreenshotUrl(latest.bannerUrl)
                val shouldUpgradeBanner = !bannerDisabled && latest.customBannerPath.isNullOrBlank() && (
                    (allowedVnBanner != null && (latest.bannerUrl.isNullOrBlank() || hasStaleAutoShotBanner)) ||
                        hasStaleAutoShotBanner
                    )
                val allowAutoBindVn = PreferenceManager.cachedTrackerAutoBindEnabled
                val updated = latest.copy(
                    // Manual Protection locks the stored title (see DetailDisplayTitle);
                    // aux reload after an edit save must not rewrite it back.
                    title = if (latest.isCustomEntry) latest.title else resolveUpdatedTitle(latest.title),
                    vndbId = if (allowAutoBindVn) (vnData.resolvedVndbId ?: latest.vndbId) else latest.vndbId,
                    bangumiId = if (allowAutoBindVn) (vnData.resolvedBangumiId ?: latest.bangumiId) else latest.bangumiId,
                    nativeTitle = if (latest.isCustomEntry) latest.nativeTitle else latest.nativeTitle ?: vnData.nativeTitle,
                    originCountry = vnData.originCountry ?: latest.originCountry,
                    runtimeMinutes = vnData.runtimeMinutes ?: latest.runtimeMinutes,
                    contentRating = vnData.contentRating ?: latest.contentRating,
                    releaseYear = if (latest.isCustomEntry) latest.releaseYear else vnData.releaseYear ?: latest.releaseYear,
                    airStatus = vnData.airStatus ?: latest.airStatus,
                    studioOrNetwork = if (latest.isCustomEntry) latest.studioOrNetwork else vnData.studioOrNetwork ?: latest.studioOrNetwork,
                    platforms = vnData.platformsSummary ?: latest.platforms,
                    clearartUrl = if (latest.isCustomEntry) latest.clearartUrl else vnData.clearLogoUrl ?: latest.clearartUrl,
                    communityScore = vnData.communityScore ?: latest.communityScore,
                    metacriticScore = vnData.metacriticScore ?: latest.metacriticScore,
                    synopsis = if (latest.isCustomEntry) latest.synopsis else latest.synopsis?.takeIf { it.isNotBlank() } ?: vnData.synopsis,
                    bannerUrl = if (latest.isCustomEntry) latest.bannerUrl else if (shouldUpgradeBanner) allowedVnBanner else latest.bannerUrl
                )
                if (isStillCurrentItem() && updated != latest) {
                    repository.updateMedia(updated)
                }
                if (isStillCurrentItem()) {
                    autoSeedVnRoutesIfEmpty(latest.id, vnData.characters)
                }
            } else if (isStillCurrentItem()) {
                val currentPreview = _previewItem.value
                if (currentPreview != null) {
                    val cleanPreviewVnBanner = vnData.bannerUrl?.takeUnless {
                        ArtworkModelResolver.isAutoScreenshotUrl(it)
                    }
                    val previewHasStaleAutoShot = currentPreview.customBannerPath.isNullOrBlank() &&
                        ArtworkModelResolver.isAutoScreenshotUrl(currentPreview.bannerUrl)
                    val shouldUpgradePreviewBanner = currentPreview.customBannerPath.isNullOrBlank() && (
                        (cleanPreviewVnBanner != null && (currentPreview.bannerUrl.isNullOrBlank() || previewHasStaleAutoShot)) ||
                            previewHasStaleAutoShot
                        )
                    val allowAutoBindVnPrev = PreferenceManager.cachedTrackerAutoBindEnabled
                    val updatedPreview = currentPreview.copy(
                        title = resolveUpdatedTitle(currentPreview.title),
                        vndbId = if (allowAutoBindVnPrev) (vnData.resolvedVndbId ?: currentPreview.vndbId) else currentPreview.vndbId,
                        bangumiId = if (allowAutoBindVnPrev) (vnData.resolvedBangumiId ?: currentPreview.bangumiId) else currentPreview.bangumiId,
                        nativeTitle = currentPreview.nativeTitle ?: vnData.nativeTitle,
                        originCountry = vnData.originCountry ?: currentPreview.originCountry,
                        runtimeMinutes = vnData.runtimeMinutes ?: currentPreview.runtimeMinutes,
                        contentRating = vnData.contentRating ?: currentPreview.contentRating,
                        releaseYear = vnData.releaseYear ?: currentPreview.releaseYear,
                        airStatus = vnData.airStatus ?: currentPreview.airStatus,
                        studioOrNetwork = vnData.studioOrNetwork ?: currentPreview.studioOrNetwork,
                        platforms = vnData.platformsSummary ?: currentPreview.platforms,
                        clearartUrl = vnData.clearLogoUrl ?: currentPreview.clearartUrl,
                        communityScore = vnData.communityScore ?: currentPreview.communityScore,
                        metacriticScore = vnData.metacriticScore ?: currentPreview.metacriticScore,
                        synopsis = currentPreview.synopsis?.takeIf { it.isNotBlank() } ?: vnData.synopsis,
                        bannerUrl = if (shouldUpgradePreviewBanner) cleanPreviewVnBanner else currentPreview.bannerUrl
                    )
                    _previewItem.value = updatedPreview
                    _previewStack.update { stack ->
                        if (stack.isNotEmpty()) stack.dropLast(1) + updatedPreview else listOf(updatedPreview)
                    }
                }
            }
        }
        markTransitionAuxReady(auxGen)
        persistAuxCache()
        return
}

internal suspend fun DetailViewModel.loadGameAux(
    item: MediaItemEntity,
    auxGen: Long,
    isStillCurrentItem: () -> Boolean,
    persistAuxCache: () -> Unit
) {
        val igdbClientId = preferenceManager?.igdbClientId?.firstOrNull()?.ifBlank { null }
            ?: PreferenceManager.cachedIgdbClientId.ifBlank { null }
        val igdbClientSecret = preferenceManager?.igdbClientSecret?.firstOrNull()?.ifBlank { null }
            ?: PreferenceManager.cachedIgdbClientSecret.ifBlank { null }
        val sgdbKey = preferenceManager?.steamGridDbApiKey?.firstOrNull()?.ifBlank { null }
            ?: PreferenceManager.cachedSteamGridDbApiKey.ifBlank { null }
        val tokens = trackerTokenManager?.tokens?.firstOrNull()
        val steamApiKey = tokens?.steamApiKey?.ifBlank { null }
        val rawSteamId64 = tokens?.steamId64?.ifBlank { null }
        val steamId64 = if (steamApiKey != null && rawSteamId64 != null) {
            com.omnitrack.app.data.sync.TrackerAccountVerifier.resolveSteamId(rawSteamId64, steamApiKey) ?: rawSteamId64
        } else null

        val gameData = gameEnrichmentSource.fetchFullGameData(
            item = item,
            igdbClientId = igdbClientId,
            igdbClientSecret = igdbClientSecret,
            steamGridDbApiKey = sgdbKey,
            steamApiKey = steamApiKey,
            steamId64 = steamId64
        )
        if (!isStillCurrentItem()) return

        if (gameData != null) {
            _gameDetailMeta.value = gameData.gameDetailMeta
            persistHeroMultiRatings(
                item,
                CachedMultiRatings(
                    igdbUserScore = gameData.gameDetailMeta.igdbUserRating,
                    igdbCriticScore = gameData.gameDetailMeta.igdbCriticRating,
                    steamPositivePct = gameData.gameDetailMeta.steamPositivePct,
                    metacriticScore = gameData.metacriticScore ?: gameData.gameDetailMeta.metacriticScore,
                    bangumiScore = gameData.gameDetailMeta.bangumiScore
                )
            )
            _companies.value = gameData.companies
            _animeRelations.value = gameData.relations
            _recommendations.value = gameData.similarGames
            _tags.value = gameData.tags
            _synonyms.value = gameData.synonyms
            _externalLinks.value = gameData.externalLinks
            _trailers.value = gameData.trailers
            gameData.title?.let { _englishTitle.value = it }
            gameData.startDate?.let { _startDate.value = it }
            gameData.runtimeMinutes?.let { _durationMinutes.value = it }
            _format.value = "GAME"
            if (gameData.discussionComments.isNotEmpty()) {
                _discussionComments.value = gameData.discussionComments
            }
            if (!gameData.clearLogoUrl.isNullOrBlank()) {
                EnrichmentRepository.putCachedClearart(item, gameData.clearLogoUrl)
                _heroClearLogoUrl.value = gameData.clearLogoUrl
            }

            if (item.id > 0L) {
                val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                val excluded = latest.excludedArtSet()
                val bannerDisabled = latest.artworkRole == "DISABLE_BANNER" || latest.customBannerPath == "NONE"
                val allowedGameBanner = gameData.bannerUrl?.takeUnless { isArtSourceExcluded(it, excluded) }
                val allowedGameCover = gameData.coverUrl?.takeUnless { isArtSourceExcluded(it, excluded) }
                val shouldUpgradeBanner = !bannerDisabled && latest.customBannerPath.isNullOrBlank() &&
                    allowedGameBanner != null && (
                    latest.bannerUrl.isNullOrBlank() ||
                        (latest.bannerUrl.contains("header.jpg") && !allowedGameBanner.contains("header.jpg"))
                    )
                val shouldUpgradeCover = latest.customCoverPath.isNullOrBlank() &&
                    (latest.coverUrl.isBlank() || latest.coverUrl.contains("placeholder")) &&
                    !allowedGameCover.isNullOrBlank()
                val nextPlaytime = if (gameData.steamPlaytimeHours != null && gameData.steamPlaytimeHours > latest.playtimeHours) {
                    gameData.steamPlaytimeHours
                } else latest.playtimeHours
                val nextProgress = maxOf(latest.currentProgress, nextPlaytime)
                val allowAutoBindGame = PreferenceManager.cachedTrackerAutoBindEnabled
                val updated = latest.copy(
                    igdbId = if (allowAutoBindGame) (gameData.resolvedIgdbId ?: latest.igdbId) else latest.igdbId,
                    steamAppId = if (allowAutoBindGame) (gameData.resolvedSteamAppId ?: latest.steamAppId) else latest.steamAppId,
                    synopsis = latest.synopsis?.takeIf { it.isNotBlank() } ?: gameData.synopsis,
                    coverUrl = if (shouldUpgradeCover) allowedGameCover!! else latest.coverUrl,
                    bannerUrl = if (shouldUpgradeBanner) (allowedGameBanner ?: latest.bannerUrl) else latest.bannerUrl,
                    clearartUrl = gameData.clearLogoUrl ?: latest.clearartUrl,
                    communityScore = gameData.communityScore ?: latest.communityScore,
                    metacriticScore = gameData.metacriticScore ?: latest.metacriticScore,
                    releaseYear = gameData.releaseYear ?: latest.releaseYear,
                    contentRating = gameData.contentRating ?: latest.contentRating,
                    runtimeMinutes = gameData.runtimeMinutes ?: latest.runtimeMinutes,
                    studioOrNetwork = gameData.studioOrNetwork ?: latest.studioOrNetwork,
                    platforms = latest.platforms?.takeIf { it.isNotBlank() } ?: gameData.platformsSummary,
                    steamAchievementsUnlocked = gameData.gameDetailMeta.achievementsUnlocked ?: latest.steamAchievementsUnlocked,
                    steamAchievementsTotal = gameData.gameDetailMeta.achievementsTotal ?: latest.steamAchievementsTotal,
                    playtimeHours = nextPlaytime,
                    currentProgress = nextProgress
                )
                if (isStillCurrentItem() && updated != latest) {
                    repository.updateMedia(updated)
                }
                if (isStillCurrentItem()) {
                    autoSeedGameEntriesIfEmpty(latest.id, gameData.gameDetailMeta.expansionSeeds)
                }
            } else if (isStillCurrentItem()) {
                val currentPreview = _previewItem.value
                if (currentPreview != null) {
                    val shouldUpgradePreviewBanner = currentPreview.bannerUrl.isNullOrBlank() ||
                        (currentPreview.bannerUrl.contains("header.jpg") && !gameData.bannerUrl.isNullOrBlank() && !gameData.bannerUrl.contains("header.jpg"))
                    val allowAutoBindGamePrev = PreferenceManager.cachedTrackerAutoBindEnabled
                    val updatedPreview = currentPreview.copy(
                        igdbId = if (allowAutoBindGamePrev) (gameData.resolvedIgdbId ?: currentPreview.igdbId) else currentPreview.igdbId,
                        steamAppId = if (allowAutoBindGamePrev) (gameData.resolvedSteamAppId ?: currentPreview.steamAppId) else currentPreview.steamAppId,
                        synopsis = currentPreview.synopsis?.takeIf { it.isNotBlank() } ?: gameData.synopsis,
                        bannerUrl = if (shouldUpgradePreviewBanner) (gameData.bannerUrl ?: currentPreview.bannerUrl) else currentPreview.bannerUrl,
                        clearartUrl = gameData.clearLogoUrl ?: currentPreview.clearartUrl,
                        communityScore = gameData.communityScore ?: currentPreview.communityScore,
                        metacriticScore = gameData.metacriticScore ?: currentPreview.metacriticScore,
                        releaseYear = gameData.releaseYear ?: currentPreview.releaseYear,
                        contentRating = gameData.contentRating ?: currentPreview.contentRating,
                        runtimeMinutes = gameData.runtimeMinutes ?: currentPreview.runtimeMinutes,
                        studioOrNetwork = gameData.studioOrNetwork ?: currentPreview.studioOrNetwork,
                        platforms = currentPreview.platforms?.takeIf { it.isNotBlank() } ?: gameData.platformsSummary,
                        steamAchievementsUnlocked = gameData.gameDetailMeta.achievementsUnlocked ?: currentPreview.steamAchievementsUnlocked,
                        steamAchievementsTotal = gameData.gameDetailMeta.achievementsTotal ?: currentPreview.steamAchievementsTotal
                    )
                    _previewItem.value = updatedPreview
                    _previewStack.update { stack ->
                        if (stack.isNotEmpty()) stack.dropLast(1) + updatedPreview else listOf(updatedPreview)
                    }
                }
            }
        }
        markTransitionAuxReady(auxGen)
        persistAuxCache()
        return
}

internal suspend fun DetailViewModel.loadBookAux(
    item: MediaItemEntity,
    auxGen: Long,
    isStillCurrentItem: () -> Boolean,
    persistAuxCache: () -> Unit
) {
        val effectiveTmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim()
        val bookData = bookEnrichmentSource.fetchFullBookData(
            item = item,
            hardcoverToken = com.omnitrack.app.data.sync.TrackerTokenManager.cachedHardcoverToken,
            tmdbApiKey = effectiveTmdbKey
        )
        if (!isStillCurrentItem()) return
        if (bookData != null) {
            _bookDetailMeta.value = bookData.bookDetailMeta
            persistHeroMultiRatings(
                item,
                CachedMultiRatings(
                    hardcoverRating = bookData.bookDetailMeta.hardcoverRating,
                    openLibraryRating = bookData.bookDetailMeta.openLibraryRating,
                    appleBooksRating = bookData.bookDetailMeta.appleBooksRating
                )
            )
            if (bookData.tags.isNotEmpty()) _tags.value = bookData.tags
            if (bookData.relations.isNotEmpty()) _animeRelations.value = bookData.relations
            if (bookData.similarBooks.isNotEmpty()) _recommendations.value = bookData.similarBooks
            if (bookData.externalLinks.isNotEmpty()) _externalLinks.value = bookData.externalLinks
            _format.value = bookData.literaryFormLabel
            _countryOfOrigin.value = bookData.bookDetailMeta.originalLanguage
            if (bookData.discussionComments.isNotEmpty() && isStillCurrentItem()) {
                _discussionComments.value = bookData.discussionComments
            }
            if (item.id > 0L) {
                val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                val excluded = latest.excludedArtSet()
                val bannerDisabled = latest.artworkRole == "DISABLE_BANNER" || latest.customBannerPath == "NONE"
                val allowedBookBanner = bookData.bannerUrl?.takeUnless { isArtSourceExcluded(it, excluded, "WIKIMEDIA COMMONS") }
                val allowedBookCover = bookData.coverUrl?.takeUnless { isArtSourceExcluded(it, excluded) }
                val isLocalBook = !latest.localEpubUri.isNullOrBlank() ||
                    !latest.localEpubFolderId.isNullOrBlank() ||
                    latest.platform.equals("Local EPUB", ignoreCase = true)
                val allowLocalOnlineArt = preferenceManager?.localBooksSettings?.firstOrNull()?.useArtworkPriorityForLocalBooks
                    ?: PreferenceManager.cachedLocalBooksSettings.useArtworkPriorityForLocalBooks
                val nextBanner = latest.bannerUrl
                val nextCover = latest.coverUrl.takeIf { it.isNotBlank() }
                    ?: if (!isLocalBook || allowLocalOnlineArt) allowedBookCover.orEmpty() else ""
                if (promptCoverOnNextBookEnrich && !allowedBookCover.isNullOrBlank() && allowedBookCover != latest.coverUrl) {
                    promptCoverOnNextBookEnrich = false
                    _pendingTrackerCoverUrl.value = allowedBookCover
                }
                val allowAutoBindBook = PreferenceManager.cachedTrackerAutoBindEnabled
                val updated = latest.copy(
                    openLibraryId = if (allowAutoBindBook) (latest.openLibraryId?.takeIf { it.isNotBlank() } ?: bookData.resolvedOpenLibraryId) else latest.openLibraryId,
                    hardcoverId = if (allowAutoBindBook) (latest.hardcoverId?.takeIf { it.isNotBlank() } ?: bookData.resolvedHardcoverId) else latest.hardcoverId,
                    isbn = latest.isbn?.takeIf { it.isNotBlank() } ?: bookData.resolvedIsbn,
                    bookAuthor = latest.bookAuthor?.takeIf { it.isNotBlank() } ?: bookData.authorName,
                    bookTranslator = latest.bookTranslator?.takeIf { it.isNotBlank() } ?: bookData.translator,
                    bookEditionLabel = latest.bookEditionLabel?.takeIf { it.isNotBlank() } ?: bookData.editionName,
                    studioOrNetwork = latest.studioOrNetwork?.takeIf { it.isNotBlank() } ?: bookData.publisher ?: bookData.authorName,
                    synopsis = run {
                        val cur = latest.synopsis?.trim().orEmpty()
                        val incoming = bookData.synopsis?.trim().orEmpty()
                        val curTruncated = cur.endsWith("...") || cur.endsWith("\u2026")
                        val incomingTruncated = incoming.endsWith("...") || incoming.endsWith("\u2026")
                        when {
                            incoming.isBlank() -> latest.synopsis
                            cur.isBlank() -> incoming
                            curTruncated && !incomingTruncated -> incoming
                            incoming.length > cur.length -> incoming
                            else -> latest.synopsis
                        }
                    },
                    coverUrl = nextCover,
                    bannerUrl = nextBanner,
                    releaseYear = latest.releaseYear?.takeIf { it.isNotBlank() } ?: bookData.releaseYear,
                    totalProgress = latest.totalProgress ?: bookData.totalPages?.toDouble(),
                    bookTotalAudioMinutes = latest.bookTotalAudioMinutes ?: bookData.totalAudioMinutes,
                    communityScore = bookData.communityScore ?: latest.communityScore
                )
                if (isStillCurrentItem() && updated != latest) {
                    repository.updateMedia(updated)
                }
                if (isStillCurrentItem()) {
                    autoSeedBookEntriesIfEmpty(
                        mediaId = latest.id,
                        sectionSeedTitles = bookData.sectionSeedTitles,
                        form = bookData.bookDetailMeta.literaryForm
                    )
                }
            } else if (isStillCurrentItem()) {
                val currentPreview = _previewItem.value
                if (currentPreview != null) {
                    val allowAutoBindBookPrev = PreferenceManager.cachedTrackerAutoBindEnabled
                    val updatedPreview = currentPreview.copy(
                        openLibraryId = if (allowAutoBindBookPrev) (currentPreview.openLibraryId ?: bookData.resolvedOpenLibraryId) else currentPreview.openLibraryId,
                        hardcoverId = if (allowAutoBindBookPrev) (currentPreview.hardcoverId ?: bookData.resolvedHardcoverId) else currentPreview.hardcoverId,
                        isbn = currentPreview.isbn ?: bookData.resolvedIsbn,
                        bookAuthor = currentPreview.bookAuthor ?: bookData.authorName,
                        bookTranslator = currentPreview.bookTranslator ?: bookData.translator,
                        bookEditionLabel = currentPreview.bookEditionLabel ?: bookData.editionName,
                        studioOrNetwork = currentPreview.studioOrNetwork ?: bookData.publisher ?: bookData.authorName,
                        synopsis = currentPreview.synopsis?.takeIf { it.isNotBlank() } ?: bookData.synopsis,
                        coverUrl = currentPreview.coverUrl.takeIf { it.isNotBlank() } ?: bookData.coverUrl.orEmpty(),
                        bannerUrl = currentPreview.bannerUrl,
                        releaseYear = currentPreview.releaseYear ?: bookData.releaseYear,
                        totalProgress = currentPreview.totalProgress ?: bookData.totalPages?.toDouble(),
                        bookTotalAudioMinutes = currentPreview.bookTotalAudioMinutes ?: bookData.totalAudioMinutes,
                        communityScore = bookData.communityScore ?: currentPreview.communityScore
                    )
                    _previewItem.value = updatedPreview
                    _previewStack.update { stack ->
                        if (stack.isNotEmpty()) stack.dropLast(1) + updatedPreview else listOf(updatedPreview)
                    }
                }
            }
        }
        markTransitionAuxReady(auxGen)
        persistAuxCache()
        return
}

internal suspend fun DetailViewModel.loadComicAux(
    item: MediaItemEntity,
    auxGen: Long,
    isStillCurrentItem: () -> Boolean,
    persistAuxCache: () -> Unit
) {
        val comicData = comicEnrichmentSource.fetchFullComicData(item)
        if (!isStillCurrentItem()) return
        _comicDetailMeta.value = comicData.comicDetailMeta
        persistHeroMultiRatings(
            item,
            CachedMultiRatings(
                appleBooksRating = comicData.comicDetailMeta.appleBooksRating,
                openLibraryRating = comicData.comicDetailMeta.openLibraryRating
            )
        )
        if (comicData.tags.isNotEmpty()) _tags.value = comicData.tags
        if (comicData.similarComics.isNotEmpty()) _recommendations.value = comicData.similarComics
        if (comicData.externalLinks.isNotEmpty()) _externalLinks.value = comicData.externalLinks
        if (item.id > 0L) {
            val latest = repository.getMediaById(item.id).firstOrNull() ?: item
            val excluded = latest.excludedArtSet()
            val bannerDisabled = latest.artworkRole == "DISABLE_BANNER" || latest.customBannerPath == "NONE"
            val allowedComicCover = comicData.coverUrl?.takeUnless { isArtSourceExcluded(it, excluded) }
            val allowedComicBanner = comicData.bannerUrl?.takeUnless { isArtSourceExcluded(it, excluded) }
            val nextBanner = if (!bannerDisabled && latest.customBannerPath.isNullOrBlank() && latest.bannerUrl.isNullOrBlank()) {
                allowedComicBanner
            } else {
                latest.bannerUrl
            }
            val nextCover = latest.coverUrl.takeIf { it.isNotBlank() } ?: allowedComicCover.orEmpty()
            val updated = latest.copy(
                comicVineId = latest.comicVineId ?: comicData.resolvedComicVineId,
                metronId = latest.metronId ?: comicData.resolvedMetronId,
                openLibraryId = latest.openLibraryId?.takeIf { it.isNotBlank() } ?: comicData.resolvedOpenLibraryId,
                comicPublisher = latest.comicPublisher?.takeIf { it.isNotBlank() } ?: comicData.publisher,
                studioOrNetwork = latest.studioOrNetwork?.takeIf { it.isNotBlank() } ?: comicData.publisher,
                synopsis = latest.synopsis?.takeIf { it.isNotBlank() && it.length >= (comicData.synopsis?.length ?: 0) }
                    ?: comicData.synopsis
                    ?: latest.synopsis,
                coverUrl = nextCover,
                bannerUrl = nextBanner,
                releaseYear = latest.releaseYear?.takeIf { it.isNotBlank() } ?: comicData.releaseYear,
                totalProgress = latest.totalProgress ?: comicData.totalIssues?.toDouble(),
                communityScore = comicData.communityScore ?: latest.communityScore
            )
            if (isStillCurrentItem() && updated != latest) {
                repository.updateMedia(updated)
            }
            if (isStillCurrentItem()) {
                autoSeedComicIssuesIfEmpty(
                    mediaId = latest.id,
                    seedIssues = comicData.seedIssues
                )
            }
        } else if (isStillCurrentItem()) {
            val currentPreview = _previewItem.value
            if (currentPreview != null) {
                val updatedPreview = currentPreview.copy(
                    comicVineId = currentPreview.comicVineId ?: comicData.resolvedComicVineId,
                    metronId = currentPreview.metronId ?: comicData.resolvedMetronId,
                    openLibraryId = currentPreview.openLibraryId ?: comicData.resolvedOpenLibraryId,
                    comicPublisher = currentPreview.comicPublisher ?: comicData.publisher,
                    studioOrNetwork = currentPreview.studioOrNetwork ?: comicData.publisher,
                    synopsis = currentPreview.synopsis?.takeIf { it.isNotBlank() } ?: comicData.synopsis,
                    coverUrl = currentPreview.coverUrl.takeIf { it.isNotBlank() } ?: comicData.coverUrl.orEmpty(),
                    bannerUrl = currentPreview.bannerUrl?.takeIf { it.isNotBlank() } ?: comicData.bannerUrl,
                    releaseYear = currentPreview.releaseYear ?: comicData.releaseYear,
                    totalProgress = currentPreview.totalProgress ?: comicData.totalIssues?.toDouble(),
                    communityScore = comicData.communityScore ?: currentPreview.communityScore
                )
                _previewItem.value = updatedPreview
                _previewStack.update { stack ->
                    if (stack.isNotEmpty()) stack.dropLast(1) + updatedPreview else listOf(updatedPreview)
                }
            }
        }
        markTransitionAuxReady(auxGen)
        persistAuxCache()
        return
}

internal suspend fun DetailViewModel.loadFanficAux(
    item: MediaItemEntity,
    auxGen: Long,
    isStillCurrentItem: () -> Boolean,
    persistAuxCache: () -> Unit
) {
        val meta = decodeFanficMeta(item.fanficMetaJson)
        var linkId = 1L
        val links = buildList {
            item.fanficSourceUrl?.takeIf { it.isNotBlank() }?.let { url ->
                val site = FanficSite.fromCode(item.fanficSourceSite)
                add(ExternalLinkItem(id = linkId++, url = url, site = site.displayName, type = "FANFICTION"))
            }
            meta.mirrorSources.forEach { m ->
                if (!m.url.equals(item.fanficSourceUrl, ignoreCase = true)) {
                    add(ExternalLinkItem(id = linkId++, url = m.url, site = FanficSite.fromCode(m.site).displayName, type = "FANFICTION"))
                }
            }
        }
        if (links.isNotEmpty()) {
            _externalLinks.value = links
        }

        val existingChaps = if (item.id > 0L) {
            repository.getFanficChaptersOnce(item.id)
        } else {
            _fanficAuxState.value.previewChapters
        }
        if (existingChaps.isEmpty() && !item.fanficSourceUrl.isNullOrBlank()) {
            val tm = trackerTokenManager ?: com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
            when (val fetched = FanficSiteEngine.fetchFromUrl(item.fanficSourceUrl) { tm.getFanficCookie(it) }) {
                is FanficFetchResult.Success -> {
                    if (isStillCurrentItem()) {
                        val parsed = fetched.work
                        if (item.id > 0L) {
                            val latest = repository.getMediaByIdOnce(item.id) ?: item
                            val updated = parsed.toMediaItemEntity(status = latest.status, existing = latest)
                                .copy(lastUpdated = latest.lastUpdated)
                            repository.updateMedia(updated)
                            val mapped = parsed.toChapterEntities(item.id)
                            if (mapped.isNotEmpty()) {
                                repository.upsertFanficChaptersPreservingReadState(item.id, mapped)
                            }
                        } else {
                            val updatedPreview = parsed.toMediaItemEntity(status = item.status, existing = item)
                            _previewItem.value = updatedPreview
                            _fanficAuxState.update { it.copy(previewChapters = parsed.toChapterEntities(0L)) }
                        }
                    }
                }
                is FanficFetchResult.RequiresWebView -> {
                    // Keep UI responsive; user can tap Check or source row to verify in WebView
                }
                is FanficFetchResult.Error -> Unit
            }
        }
        markTransitionAuxReady(auxGen)
        markTransitionSeriesReady(auxGen)
        persistAuxCache()
        return
}
