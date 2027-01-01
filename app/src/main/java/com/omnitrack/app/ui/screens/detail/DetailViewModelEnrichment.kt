package com.omnitrack.app.ui.screens.detail

import androidx.lifecycle.viewModelScope
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.isCustomOnlyEntry
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.omnitrack.app.data.preferences.PreferredTitleLanguage

internal fun DetailViewModel.onLibraryItemReady(item: MediaItemEntity) {
    if (item.id <= 0L || _previewItem.value != null || _mediaId.value != item.id) return
    latestRoomItemCache[item.id] = item
    val auxKey = "${item.id}_${item.mediaType}_${item.anilistId}_${item.malId}_${item.tmdbId}_${item.hardcoverId}_${item.openLibraryId}_${item.totalProgress}_${item.title}"
    if (loadedAuxKeys.add(auxKey)) {
        val isSameLibraryItem = item.id == lastLoadedLibraryId || skipTransitionArmForId == item.id
        if (!isSameLibraryItem) {
            hasUserManuallySelectedSeason = false
            autoSeasonAppliedForMediaId = null
        }
        if (_isTransitionLoading.value) {
            initialPreArmGen = 0L
            finishTransitionLoading(triggerReveal = false)
        }
        // Seed hero clearart immediately from Room/memory cache before network enrichment runs
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val immediateLogo = item.clearartUrl?.takeIf {
            it.isNotBlank() && (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
        } ?: com.omnitrack.app.data.enrichment.EnrichmentRepository.getCachedClearart(item)?.takeIf {
            it.isNotBlank() && (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
        }
        if (!immediateLogo.isNullOrBlank() && _heroClearLogoUrl.value.isNullOrBlank()) {
            _heroClearLogoUrl.value = immediateLogo
        }
        lastLoadedLibraryId = item.id
        if (hasCachedSeries(item)) {
            restoreSeriesFromMemoryCache(item, item.id)
        }
        maybeEnrich(item)
        loadRecommendationsAndReviews(item)
    }
}

internal fun DetailViewModel.maybeEnrich(item: MediaItemEntity, force: Boolean = false) {
    val cacheKey = if (item.id > 0) "id_${item.id}" else "preview_${item.mediaType}_${item.anilistId ?: item.tmdbId ?: item.title}"
    if (!force && enrichedKeys.contains(cacheKey)) return
    enrichedKeys.add(cacheKey)

    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val isShowOrMovie = item.mediaType == MediaType.SHOW || item.mediaType == MediaType.MOVIE
    val hasUpgradeableTmdbLogo = isShowOrMovie &&
        pref != com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE &&
        item.clearartUrl?.contains("image.tmdb.org", ignoreCase = true) == true
    val itemHasAllowedClearart = !item.clearartUrl.isNullOrBlank() &&
        !hasUpgradeableTmdbLogo &&
        (!item.clearartUrl.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
    if (itemHasAllowedClearart && item.clearartUrl != null) {
        EnrichmentRepository.putCachedClearart(item, item.clearartUrl)
    }

    val isVideoMedia = item.mediaType == MediaType.SHOW || item.mediaType == MediaType.MOVIE || item.mediaType == MediaType.ANIME
    val hasStaleRatings = isVideoMedia && (item.imdbScore == 6.7f || (item.imdbScore != null && item.traktScore == null))
    val hasStaleTvdbLogo = isVideoMedia &&
        item.clearartUrl?.contains("thetvdb.com") == true &&
        pref != com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
    val needsEnrichment = force || (
        (isVideoMedia && (item.clearartUrl.isNullOrBlank() || hasStaleTvdbLogo || hasUpgradeableTmdbLogo)) ||
        item.releaseYear == null ||
        item.contentRating == null ||
        (isVideoMedia && item.runtimeMinutes == null) ||
        (isVideoMedia && item.traktScore == null) ||
        hasStaleRatings
    )
    val gen = activeTransitionGen
    if (item.isCustomOnlyEntry() && !force) {
        markTransitionEnrichReady(gen)
        return
    }
    if (item.mediaType !in setOf(MediaType.ANIME, MediaType.SHOW, MediaType.MOVIE)) {
        markTransitionEnrichReady(gen)
        return
    }
    if (!needsEnrichment) {
        markTransitionEnrichReady(gen)
        return
    }

    enrichmentFetchJob?.cancel()
    enrichmentFetchJob = viewModelScope.launch(Dispatchers.IO) {
        var workingItem = item
        // Fast background ID bridge for addon-origin items missing AniList/MAL/TMDB IDs (0ms tap navigation!)
        val autoBind = PreferenceManager.cachedTrackerAutoBindEnabled
        val needsIdBridge = autoBind && ((workingItem.mediaType == MediaType.ANIME && workingItem.anilistId == null && workingItem.malId == null) ||
            ((workingItem.mediaType == MediaType.MOVIE || workingItem.mediaType == MediaType.SHOW) && workingItem.tmdbId == null && !workingItem.imdbId.isNullOrBlank()))
        if (needsIdBridge) {
            runCatching {
                val bridged = com.omnitrack.app.data.addons.CatalogAddonRepository.enrichAddonItemForLibraryOrPreview(
                    com.omnitrack.app.data.search.SearchResultItem(
                        title = workingItem.title,
                        nativeTitle = workingItem.nativeTitle,
                        synopsis = workingItem.synopsis,
                        coverUrl = workingItem.coverUrl,
                        bannerUrl = workingItem.bannerUrl,
                        mediaType = workingItem.mediaType,
                        releaseYear = workingItem.releaseYear,
                        communityScore = workingItem.communityScore,
                        sourceProvider = "Addon",
                        anilistId = workingItem.anilistId,
                        malId = workingItem.malId,
                        bangumiId = workingItem.bangumiId,
                        tmdbId = workingItem.tmdbId,
                        imdbId = workingItem.imdbId,
                        totalProgress = workingItem.totalProgress,
                        searchAliases = workingItem.searchAliases
                    )
                )
                val live = if (workingItem.id > 0L) repository.getMediaByIdOnce(workingItem.id) ?: workingItem else workingItem
                val patched = live.copy(
                    nativeTitle = if (live.isCustomEntry) live.nativeTitle else live.nativeTitle ?: bridged.nativeTitle,
                    synopsis = if (live.isCustomEntry) live.synopsis else live.synopsis?.takeIf { it.isNotBlank() } ?: bridged.synopsis,
                    anilistId = live.anilistId ?: bridged.anilistId,
                    malId = live.malId ?: bridged.malId,
                    bangumiId = live.bangumiId ?: bridged.bangumiId,
                    tmdbId = live.tmdbId ?: bridged.tmdbId,
                    imdbId = live.imdbId ?: bridged.imdbId,
                    searchAliases = live.searchAliases ?: bridged.searchAliases
                )
                if (patched != live) {
                    workingItem = patched
                    if (patched.id > 0L) {
                        repository.updateMedia(patched)
                        latestRoomItemCache[patched.id] = patched
                    } else {
                        updatePreviewEntity { patched }
                    }
                }
            }
        }

        // Optional Catalog Addon Metadata Enrichment (non-destructive, fills missing fields only)
        runCatching {
            val prefs = preferenceManager
                ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
            val addonSettings = prefs?.catalogAddonsSettings?.first()
            if (addonSettings != null && addonSettings.useAddonsForDetailsMeta && addonSettings.addons.any { it.enabled && it.supportsMeta }) {
                val addonMeta = com.omnitrack.app.data.addons.CatalogAddonRepository.fetchMetaDetails(addonSettings, workingItem)
                if (addonMeta != null) {
                    val live = if (workingItem.id > 0L) repository.getMediaByIdOnce(workingItem.id) ?: workingItem else workingItem
                    val patched = live.copy(
                        synopsis = if (live.isCustomEntry) live.synopsis else live.synopsis?.takeIf { it.isNotBlank() } ?: addonMeta.synopsis,
                        bannerUrl = if (live.isCustomEntry) live.bannerUrl else live.bannerUrl?.takeIf { it.isNotBlank() } ?: addonMeta.bannerUrl,
                        clearartUrl = if (live.isCustomEntry) live.clearartUrl else live.clearartUrl?.takeIf { it.isNotBlank() } ?: addonMeta.clearartUrl,
                        imdbId = if (autoBind) (live.imdbId?.takeIf { it.isNotBlank() } ?: addonMeta.imdbId) else live.imdbId,
                        releaseYear = if (live.isCustomEntry) live.releaseYear else live.releaseYear?.takeIf { it.isNotBlank() } ?: addonMeta.releaseYear,
                        communityScore = live.communityScore ?: addonMeta.communityScore
                    )
                    if (patched != live) {
                        workingItem = patched
                        if (patched.id > 0L) {
                            repository.updateMedia(patched)
                            latestRoomItemCache[patched.id] = patched
                        } else {
                            updatePreviewEntity { patched }
                        }
                    }
                }
            }
        }
        fun isStillCurrentItem(): Boolean {
            if (!isActive) return false
            return if (item.id > 0L) {
                _previewItem.value == null && _mediaId.value == item.id
            } else {
                val cur = _previewItem.value
                cur != null && cur.id == item.id && cur.title == item.title && cur.mediaType == item.mediaType
            }
        }
        try {
        val fanartKey = preferenceManager?.fanartApiKey?.firstOrNull()?.ifBlank { null }
        val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim()
        val mdbKey = preferenceManager?.mdblistApiKey?.firstOrNull()?.ifBlank { null }
        val omdbKey = preferenceManager?.omdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?.also { PreferenceManager.cachedOmdbApiKey = it }
            ?: PreferenceManager.cachedOmdbApiKey.trim().ifBlank { null }

        val enrichment = enrichmentRepository.enrich(
            item = workingItem,
            fanartApiKey = fanartKey,
            tmdbApiKey = tmdbKey,
            mdblistApiKey = mdbKey,
            omdbApiKey = omdbKey,
            onClearartResolved = { earlyLogo, _ ->
                val currentPref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
                val isAllowedLogo = !earlyLogo.isNullOrBlank() && (!earlyLogo.contains("thetvdb.com") || currentPref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
                if (isAllowedLogo) {
                    EnrichmentRepository.putCachedClearart(item, earlyLogo)
                }
                if (item.id > 0) {
                    if (isStillCurrentItem() && isAllowedLogo) {
                        _heroClearLogoUrl.value = earlyLogo
                    }
                    val curr = repository.getMediaById(item.id).firstOrNull() ?: item
                    if (!curr.isCustomEntry && curr.clearartUrl != earlyLogo && isAllowedLogo) {
                        repository.updateMedia(curr.copy(clearartUrl = earlyLogo))
                    }
                } else if (isStillCurrentItem()) {
                    val currentPreview = _previewItem.value
                    val matchesPreview = currentPreview != null && (currentPreview.id == item.id || currentPreview.title == item.title || (currentPreview.anilistId != null && currentPreview.anilistId == item.anilistId))
                    if (matchesPreview && currentPreview != null) {
                        val updated = if (isAllowedLogo) currentPreview.copy(clearartUrl = earlyLogo) else currentPreview
                        _previewItem.value = updated
                        if (isAllowedLogo) {
                            _heroClearLogoUrl.value = earlyLogo
                        }
                        _previewStack.update { stack ->
                            if (stack.isNotEmpty()) stack.dropLast(1) + updated else listOf(updated)
                        }
                    }
                }
                markTransitionEnrichReady(gen)
            }
        )

        if (item.id > 0) {
            if (!isStillCurrentItem()) return@launch
            // Fetch the latest state from repository so we never overwrite user-changed cover or banner
            val latest = repository.getMediaById(item.id).firstOrNull() ?: item
            // Await persisted lock set: cached set hydrates async at app start,
            // so a cold-start detail open could otherwise refill a cleared total.
            val manualTotalIds = (preferenceManager
                ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull())
                ?.manualTotalProgressIds?.firstOrNull()
                ?: PreferenceManager.cachedManualTotalProgressIds
            val currentPref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
            val latestHasStaleTvdb = latest.clearartUrl?.contains("thetvdb.com") == true &&
                currentPref != com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
            val nextClearartUrl = if (latest.isCustomEntry) latest.clearartUrl else enrichment.clearartUrl ?: if (latestHasStaleTvdb) null else latest.clearartUrl
            val nextBannerUrl = resolveUpgradedTmdbBanner(latest, enrichment.tmdbBackdropUrl)
            val updated = latest.copy(
                tmdbId = if (autoBind) (enrichment.resolvedTmdbId ?: latest.tmdbId) else latest.tmdbId,
                imdbId = if (autoBind) (enrichment.resolvedImdbId ?: latest.imdbId) else latest.imdbId,
                bannerUrl = nextBannerUrl,
                clearartUrl = nextClearartUrl,
                communityScore = enrichment.communityScore ?: latest.communityScore,
                imdbScore = enrichment.imdbScore ?: latest.imdbScore,
                rtScore = enrichment.rtScore ?: latest.rtScore,
                metacriticScore = enrichment.metacriticScore ?: latest.metacriticScore,
                traktScore = enrichment.traktScore ?: latest.traktScore,
                audienceScore = enrichment.audienceScore ?: latest.audienceScore,
                releaseYear = if (latest.isCustomEntry) latest.releaseYear else enrichment.releaseYear ?: latest.releaseYear,
                trailerYoutubeKey = enrichment.trailerYoutubeKey ?: latest.trailerYoutubeKey,
                studioOrNetwork = if (latest.isCustomEntry) latest.studioOrNetwork else enrichment.studioOrNetwork ?: latest.studioOrNetwork,
                runtimeMinutes = enrichment.runtimeMinutes ?: latest.runtimeMinutes,
                contentRating = enrichment.contentRating ?: latest.contentRating,
                airStatus = enrichment.airStatus ?: latest.airStatus,
                totalProgress = if ((latest.totalProgress == null || latest.totalProgress == 0.0) && latest.id !in manualTotalIds) enrichment.totalEpisodes?.toDouble() ?: latest.totalProgress else latest.totalProgress
            )
            if (updated != latest) {
                repository.updateMedia(updated)
            }
            if (isStillCurrentItem() && _recommendations.value.isEmpty() && enrichment.resolvedTmdbId != null && latest.tmdbId == null) {
                loadRecommendationsAndReviews(updated)
            }
        } else {
            if (!isStillCurrentItem()) return@launch
            val currentPreview = _previewItem.value ?: return@launch

            val nextPreviewBanner = resolveUpgradedTmdbBanner(currentPreview, enrichment.tmdbBackdropUrl)
            val updated = currentPreview.copy(
                tmdbId = if (autoBind) (enrichment.resolvedTmdbId ?: currentPreview.tmdbId) else currentPreview.tmdbId,
                imdbId = if (autoBind) (enrichment.resolvedImdbId ?: currentPreview.imdbId) else currentPreview.imdbId,
                bannerUrl = nextPreviewBanner,
                clearartUrl = if (currentPreview.isCustomEntry) currentPreview.clearartUrl else enrichment.clearartUrl ?: currentPreview.clearartUrl,
                communityScore = enrichment.communityScore ?: currentPreview.communityScore,
                imdbScore = enrichment.imdbScore ?: currentPreview.imdbScore,
                rtScore = enrichment.rtScore ?: currentPreview.rtScore,
                metacriticScore = enrichment.metacriticScore ?: currentPreview.metacriticScore,
                traktScore = enrichment.traktScore ?: currentPreview.traktScore,
                audienceScore = enrichment.audienceScore ?: currentPreview.audienceScore,
                releaseYear = if (currentPreview.isCustomEntry) currentPreview.releaseYear else enrichment.releaseYear ?: currentPreview.releaseYear,
                trailerYoutubeKey = enrichment.trailerYoutubeKey ?: currentPreview.trailerYoutubeKey,
                studioOrNetwork = if (currentPreview.isCustomEntry) currentPreview.studioOrNetwork else enrichment.studioOrNetwork ?: currentPreview.studioOrNetwork,
                runtimeMinutes = enrichment.runtimeMinutes ?: currentPreview.runtimeMinutes,
                contentRating = enrichment.contentRating ?: currentPreview.contentRating,
                airStatus = enrichment.airStatus ?: currentPreview.airStatus,
                totalProgress = if (currentPreview.totalProgress == null || currentPreview.totalProgress == 0.0) enrichment.totalEpisodes?.toDouble() ?: currentPreview.totalProgress else currentPreview.totalProgress
            )
            _previewItem.value = updated
            _previewStack.update { stack ->
                if (stack.isNotEmpty()) stack.dropLast(1) + updated else listOf(updated)
            }
            if (_recommendations.value.isEmpty() && enrichment.resolvedTmdbId != null && currentPreview.tmdbId == null) {
                loadRecommendationsAndReviews(updated)
            }
        }
        if (enrichment.videos.isNotEmpty() && isStillCurrentItem()) {
            _trailers.value = enrichment.videos
        }
        val effectiveVideoTmdb = enrichment.resolvedTmdbId ?: item.tmdbId
        val tmdbScoreVal = if (
            item.mediaType == MediaType.SHOW ||
            item.mediaType == MediaType.MOVIE ||
            (item.mediaType == MediaType.ANIME && effectiveVideoTmdb != null)
        ) {
            enrichment.communityScore
        } else null
        persistHeroMultiRatings(
            item,
            CachedMultiRatings(
                imdbScore = enrichment.imdbScore,
                tmdbScore = tmdbScoreVal,
                traktScore = enrichment.traktScore,
                audienceScore = enrichment.audienceScore,
                rtScore = enrichment.rtScore,
                metacriticScore = enrichment.metacriticScore
            )
        )
        if (enrichment.belongsToCollectionId != null && _collectionItems.value.isEmpty() && isStillCurrentItem()) {
            val collData = enrichmentRepository.fetchTmdbCollection(enrichment.belongsToCollectionId, tmdbKey)
            if (collData != null && isStillCurrentItem()) {
                _collectionName.value = collData.name
                _collectionItems.value = collData.parts
            }
        }
        } finally {
            markTransitionEnrichReady(gen)
        }
    }
}

internal suspend fun DetailViewModel.resolveUpgradedTmdbBanner(
    item: MediaItemEntity,
    tmdbBackdropUrl: String?
): String? {
    if (item.mediaType !in setOf(MediaType.ANIME, MediaType.SHOW, MediaType.MOVIE)) return item.bannerUrl
    if (item.isCustomEntry) return item.bannerUrl
    if (!item.customBannerPath.isNullOrBlank() || item.artworkRole != "DEFAULT") return item.bannerUrl
    val candidate = tmdbBackdropUrl?.takeIf { it.isNotBlank() } ?: return item.bannerUrl
    val excluded = item.excludedArtSet()
    if (isArtSourceExcluded(candidate, excluded, "TMDB")) return item.bannerUrl

    val prefs = preferenceManager ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
    val disabledSources = runCatching { prefs?.getBannerDisabledArtSources(item.mediaType)?.firstOrNull() }.getOrNull().orEmpty()
    if ("TMDb" in disabledSources) return item.bannerUrl

    val currentBanner = item.bannerUrl?.takeIf { it.isNotBlank() }
        ?: return candidate

    // Once an entry already has a persisted authentic banner URL (TMDB, AniList, Kitsu, etc.),
    // keep it stable instead of swapping it to a different image ~1 second after opening.
    return currentBanner
}

internal fun DetailViewModel.inferArtSourceFromUrl(url: String?, fallbackSource: String? = null): String? {
    val u = url.orEmpty().lowercase()
    return when {
        "wikimedia.org" in u || "wikipedia.org" in u -> "WIKIMEDIA COMMONS"
        "openlibrary.org" in u -> "OPEN LIBRARY"
        "hardcover" in u -> "HARDCOVER"
        "mzstatic.com" in u || "apple.com" in u -> "APPLE BOOKS"
        "googleapis.com/books" in u || "books.google" in u -> "GOOGLE BOOKS"
        "bookwalker.jp" in u -> "BOOKWALKER"
        "ranobedb.org" in u -> "RANOBEDB"
        "mangadex.org" in u -> "MANGADEX"
        "steamgriddb" in u -> "STEAMGRIDDB"
        "steamstatic.com" in u || "steampowered.com" in u -> "STEAM"
        "igdb.com" in u -> "IGDB"
        "vndb.org" in u -> "VNDB"
        "tmdb.org" in u || "themoviedb.org" in u -> "TMDB"
        "tvmaze.com" in u -> "TVMAZE"
        "comicvine" in u -> "COMIC VINE"
        "fanart.tv" in u -> "FANART.TV"
        "anilist.co" in u -> "ANILIST"
        "myanimelist.net" in u -> "MYANIMELIST"
        "kitsu" in u -> "KITSU"
        "bgmtv" in u || "bgm.tv" in u || "lain.bgm.tv" in u -> "BANGUMI"
        "kuaikan" in u -> "KUAIKAN"
        "webtoons.com" in u || "naver.com" in u || "pstatic.net" in u -> "NAVER"
        else -> fallbackSource?.let { canonicalArtExclusionKey(it) }
    }
}
