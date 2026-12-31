package com.omnitrack.app.ui.screens.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.withTimeoutOrNull
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.BookEntryEntity
import com.omnitrack.app.data.db.entity.BookQuoteEntity
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.ComicIssueEntity
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.GameEntryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.SeasonMetaEntity
import com.omnitrack.app.data.db.entity.VnRouteEntity
import com.omnitrack.app.data.fanfic.FanficParsedWork
import com.omnitrack.app.data.fanfic.FanficSiteEngine
import com.omnitrack.app.data.enrichment.AwardHonorItem
import com.omnitrack.app.data.enrichment.AwardWinnerEntry
import com.omnitrack.app.data.enrichment.BookEnrichmentSource
import com.omnitrack.app.data.enrichment.ComicEnrichmentSource
import com.omnitrack.app.data.enrichment.ComicIssueSeed
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.enrichment.GameEnrichmentSource
import com.omnitrack.app.data.enrichment.VisualNovelEnrichmentSource
import com.omnitrack.app.data.enrichment.WatchProviderBundle
import com.omnitrack.app.data.enrichment.WatchProvidersAndAwardsClient
import com.omnitrack.app.data.model.BookAuthorProfile
import com.omnitrack.app.data.model.BookDetailMeta
import com.omnitrack.app.data.model.BookEditionItem
import com.omnitrack.app.data.model.BookEntryType
import com.omnitrack.app.data.model.BookFormat
import com.omnitrack.app.data.model.BookLiteraryForm
import com.omnitrack.app.data.model.BookTrackingMode
import com.omnitrack.app.data.model.ComicDetailMeta
import com.omnitrack.app.data.model.ComicEntryType
import com.omnitrack.app.data.model.ComicFormat
import com.omnitrack.app.data.model.ComicTrackingMode
import com.omnitrack.app.data.model.FanficSourceLink
import com.omnitrack.app.data.model.FanficThreadmarkCategory
import com.omnitrack.app.data.model.FanficWorkStatus
import com.omnitrack.app.data.model.canonicalizeFanficUrl
import com.omnitrack.app.data.model.decodeFanficMeta
import com.omnitrack.app.data.model.encodeFanficMeta
import com.omnitrack.app.data.model.GameCompletionTier
import com.omnitrack.app.data.model.GameDetailMeta
import com.omnitrack.app.data.model.GameEntryType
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
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.heroRatingsCacheKey
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.data.network.NetworkClient
import com.omnitrack.app.data.sync.TrackerMetadataCodec
import com.omnitrack.app.data.sync.TrackerSyncEngine
import com.omnitrack.app.data.sync.TrackerSyncOutcome
import com.omnitrack.app.data.sync.TrackerTokenManager
import kotlinx.coroutines.Job
import com.omnitrack.app.ui.components.Episode
import com.omnitrack.app.ui.components.Season
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Collections
import com.omnitrack.app.data.model.AnimeTagItem
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.data.repository.DantotsuCommentsRepository
import com.omnitrack.app.ui.screens.detail.components.DiscussionComment
import com.omnitrack.app.ui.screens.detail.components.createSampleDiscussionComments
import com.omnitrack.app.ui.screens.detail.components.CastMember
import com.omnitrack.app.ui.screens.detail.components.CommunityReview
import com.omnitrack.app.ui.screens.detail.components.MediaTrailer
import com.omnitrack.app.ui.screens.detail.components.NetworkProductionCompany
import com.omnitrack.app.ui.screens.detail.components.RecommendationItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Request
import com.omnitrack.app.data.model.ExternalLinkItem

// Split from DetailViewModel.kt (pure move, no behaviour change). See review packet.

internal suspend fun DetailViewModel.loadAniListAndRemainingAux(
    scope: kotlinx.coroutines.CoroutineScope,
    item: MediaItemEntity,
    auxGen: Long,
    tmdbKey: String,
    recs: MutableList<RecommendationItem>,
    revs: MutableList<CommunityReview>,
    castMembers: MutableList<CastMember>,
    trailerList: MutableList<MediaTrailer>,
    compList: MutableList<NetworkProductionCompany>,
    fetchedCollName: String?,
    fetchedCollParts: List<RecommendationItem>,
    isStillCurrentItem: () -> Boolean,
    persistAuxCache: () -> Unit
) {
    with(scope) {
    // Anime, Manga & Novel Enrichment: Characters, Staff/Mangaka/Authors, Franchise Relations, Studios/Publishers
    var resolvedAniListId = item.anilistId
    if (item.mediaType == MediaType.ANIME || item.mediaType == MediaType.MANGA || item.mediaType == MediaType.NOVEL || item.anilistId != null) {
        try {
            val animeDetails = enrichmentRepository.fetchAnimeDetails(
                anilistId = item.anilistId,
                malId = item.malId,
                title = item.title,
                existingSeasonsCount = _realSeasons.value.size.coerceAtLeast(1),
                mediaType = item.mediaType
            )
            if (animeDetails != null && isStillCurrentItem()) {
                val hasBoundAniList = (item.anilistId != null && item.anilistId > 0L) || (item.malId != null && item.malId > 0L)
                val isUnboundWebNovel = item.mediaType == MediaType.NOVEL && !hasBoundAniList &&
                    (item.platform.equals("WEB_NOVEL", ignoreCase = true) || !item.fanficSourceUrl.isNullOrBlank())
                if (!isUnboundWebNovel) {
                    if (!animeDetails.englishTitle.isNullOrBlank()) _englishTitle.value = animeDetails.englishTitle
                    if (!animeDetails.romajiTitle.isNullOrBlank()) _romajiTitle.value = animeDetails.romajiTitle
                }
                if (animeDetails.characters.isNotEmpty()) _animeCharacters.value = animeDetails.characters
                if (animeDetails.staff.isNotEmpty()) _animeStaff.value = animeDetails.staff
                if (animeDetails.relations.isNotEmpty()) _animeRelations.value = animeDetails.relations
                if (animeDetails.seasonAniListIds.isNotEmpty()) {
                    _seasonAniListIds.update { it + animeDetails.seasonAniListIds }
                }
                if (animeDetails.seasonMalIds.isNotEmpty()) {
                    _seasonMalIds.update { it + animeDetails.seasonMalIds }
                }
                _animeAiring.value = animeDetails.nextAiring
                _synonyms.value = animeDetails.synonyms
                if (animeDetails.tags.isNotEmpty()) _tags.value = animeDetails.tags
                _popularity.value = animeDetails.popularity
                _favourites.value = animeDetails.favourites
                _durationMinutes.value = animeDetails.durationMinutes
                if (!animeDetails.format.isNullOrBlank()) {
                    _format.value = animeDetails.format
                    if (animeDetails.format.equals("MOVIE", ignoreCase = true) && isStillCurrentItem()) {
                        seriesFetchJob?.cancel()
                        _realSeasons.value = emptyList()
                        _realEpisodes.value = emptyList()
                        _episodesBySeason.value = emptyMap()
                        markTransitionSeriesReady(activeTransitionGen)
                    }
                }
                if (!animeDetails.season.isNullOrBlank()) _season.value = animeDetails.season
                if (animeDetails.seasonYear != null) _seasonYear.value = animeDetails.seasonYear
                if (!animeDetails.source.isNullOrBlank()) _source.value = animeDetails.source
                if (!animeDetails.countryOfOrigin.isNullOrBlank()) _countryOfOrigin.value = animeDetails.countryOfOrigin
                if (!animeDetails.startDate.isNullOrBlank()) _startDate.value = animeDetails.startDate
                if (!animeDetails.endDate.isNullOrBlank()) _endDate.value = animeDetails.endDate
                if (animeDetails.externalLinks.isNotEmpty()) _externalLinks.value = animeDetails.externalLinks
                if (animeDetails.averageScore != null) {
                    _novelDetailMeta.update { it.copy(anilistScore = animeDetails.averageScore) }
                    persistHeroMultiRatings(item, CachedMultiRatings(anilistScore = animeDetails.averageScore))
                }

                if (animeDetails.animationStudios.isNotEmpty()) {
                    val studioEntries = animeDetails.animationStudios.map { studioName ->
                        val matchedProd = compList.firstOrNull { it.name.equals(studioName, ignoreCase = true) }
                        NetworkProductionCompany(
                            id = matchedProd?.id,
                            name = studioName,
                            logoUrl = matchedProd?.logoUrl,
                            kind = "anime_studio"
                        )
                    }
                    val remaining = compList.filter { c ->
                        studioEntries.none { s -> s.name.equals(c.name, ignoreCase = true) }
                    }
                    compList.clear()
                    compList.addAll(studioEntries)
                    compList.addAll(remaining)
                    _companies.value = compList.distinctBy { it.name.lowercase().trim() }
                }

                if (animeDetails.anilistId != null && item.mediaType == MediaType.ANIME) {
                    resolvedAniListId = animeDetails.anilistId
                    if (_heroClearLogoUrl.value.isNullOrBlank()) {
                        launch(Dispatchers.IO) {
                            val logo = enrichmentRepository.fetchAniZipClearlogo(animeDetails.anilistId, tmdbKey)
                            if (!logo.isNullOrBlank() && isStillCurrentItem()) {
                                _heroClearLogoUrl.value = logo
                                persistAuxCache()
                            }
                        }
                    }
                }

                val rootMalId = animeDetails.malId ?: item.malId ?: animeDetails.seasonMalIds[1]
                val targetMalId = animeDetails.seasonMalIds[_selectedSeasonNumber.value] ?: rootMalId
                if (rootMalId != null && rootMalId > 0) {
                    loadFillersForMalId(rootMalId, item.title)
                }
                if (targetMalId != null && targetMalId > 0 && targetMalId != rootMalId) {
                    loadFillersForMalId(targetMalId, item.title)
                }
                val alTotalProg = if (item.mediaType == MediaType.NOVEL) {
                    animeDetails.totalVolumes?.toDouble() ?: animeDetails.totalChapters?.toDouble()
                } else {
                    animeDetails.totalEpisodes?.toDouble() ?: animeDetails.totalChapters?.toDouble()
                }
                if (item.id <= 0 && _previewItem.value != null && isStillCurrentItem()) {
                    val currentTop = _previewItem.value!!
                    val currentSyn = currentTop.synopsis?.trim()
                    val needsSynopsisRepair = currentSyn.isNullOrBlank() ||
                        currentSyn.endsWith("(") ||
                        currentSyn.endsWith("[") ||
                        currentSyn.endsWith("...") ||
                        currentSyn.endsWith("\u2026") ||
                        (hasBoundAniList && animeDetails.synopsis != null && animeDetails.synopsis.length > currentSyn.length)
                    val allowAutoBindAlPrev = PreferenceManager.cachedTrackerAutoBindEnabled
                    val enriched = if (isUnboundWebNovel) currentTop else currentTop.copy(
                        anilistId = if (allowAutoBindAlPrev) (animeDetails.anilistId ?: currentTop.anilistId) else currentTop.anilistId,
                        malId = if (allowAutoBindAlPrev) (animeDetails.malId ?: currentTop.malId) else currentTop.malId,
                        originCountry = animeDetails.countryOfOrigin ?: currentTop.originCountry,
                        synopsis = if (needsSynopsisRepair && !animeDetails.synopsis.isNullOrBlank()) animeDetails.synopsis else currentTop.synopsis,
                        bannerUrl = animeDetails.bannerUrl ?: currentTop.bannerUrl,
                        coverUrl = if (currentTop.coverUrl.isBlank()) animeDetails.coverUrl ?: currentTop.coverUrl else currentTop.coverUrl,
                        communityScore = animeDetails.averageScore ?: currentTop.communityScore,
                        totalProgress = if (currentTop.totalProgress == null || currentTop.totalProgress == 0.0) {
                            alTotalProg ?: currentTop.totalProgress
                        } else currentTop.totalProgress
                    )
                    _previewItem.value = enriched
                    _previewStack.update { stack ->
                        if (stack.isNotEmpty()) stack.dropLast(1) + enriched else listOf(enriched)
                    }
                    if (enriched.mediaType == MediaType.MANGA && (item.anilistId == null || _realSeasons.value.isEmpty())) {
                        launchMangaSeriesFetch(enriched)
                    }
                } else if (item.id > 0 && !isUnboundWebNovel) {
                    launch(Dispatchers.IO) {
                        val currentItem = repository.getMediaById(item.id).firstOrNull()
                        if (currentItem != null) {
                            val currentSyn = currentItem.synopsis?.trim()
                            val needsSynopsisRepair = currentSyn.isNullOrBlank() ||
                                currentSyn.endsWith("(") ||
                                currentSyn.endsWith("[") ||
                                currentSyn.endsWith("...") ||
                                currentSyn.endsWith("\u2026") ||
                                (hasBoundAniList && animeDetails.synopsis != null && animeDetails.synopsis.length > currentSyn.length)
                            val disabledCoverSources = preferenceManager
                                ?.getDisabledArtSources(currentItem.mediaType)
                                ?.firstOrNull()
                                .orEmpty()
                            val anilistCoverDisabled = disabledCoverSources.any { it.equals("ANILIST", ignoreCase = true) }
                            val freshAlCover = if (anilistCoverDisabled) null else animeDetails.coverUrl?.takeIf { it.isNotBlank() }
                            val isLocalEntry = !currentItem.localEpubUri.isNullOrBlank() ||
                                !currentItem.localEpubFolderId.isNullOrBlank() ||
                                currentItem.platform.equals("Local EPUB", ignoreCase = true)
                            val allowLocalOnlineArt = preferenceManager?.localBooksSettings?.firstOrNull()?.useArtworkPriorityForLocalBooks
                                ?: PreferenceManager.cachedLocalBooksSettings.useArtworkPriorityForLocalBooks
                            val shouldRefreshCover = freshAlCover != null && (
                                (currentItem.coverUrl.isBlank() && (!isLocalEntry || allowLocalOnlineArt)) ||
                                    (currentItem.coverUrl.contains("anilist.co", ignoreCase = true) &&
                                        currentItem.coverUrl != freshAlCover &&
                                        (currentItem.customCoverPath.isNullOrBlank() ||
                                            currentItem.customCoverPath == currentItem.coverUrl ||
                                            currentItem.customCoverPath.contains("anilist.co", ignoreCase = true)))
                                )
                            val nextCustomCover = if (shouldRefreshCover &&
                                !currentItem.customCoverPath.isNullOrBlank() &&
                                (currentItem.customCoverPath == currentItem.coverUrl ||
                                    currentItem.customCoverPath.contains("anilist.co", ignoreCase = true))
                            ) freshAlCover else currentItem.customCoverPath
                            val allowAutoBindAl = PreferenceManager.cachedTrackerAutoBindEnabled
                            val manualLocked = currentItem.id in PreferenceManager.cachedManualTotalProgressIds
                            val alMangaCh = if (currentItem.mediaType == MediaType.MANGA && hasBoundAniList) {
                                animeDetails.totalChapters?.takeIf { it > 0 && it >= currentItem.currentProgress.toInt() }
                            } else null
                            val nextTotalProg = when {
                                manualLocked -> currentItem.totalProgress
                                alMangaCh != null -> alMangaCh.toDouble()
                                currentItem.totalProgress == null || currentItem.totalProgress == 0.0 -> alTotalProg ?: currentItem.totalProgress
                                else -> currentItem.totalProgress
                            }
                            val totalRepairedByAniList = nextTotalProg != currentItem.totalProgress && alMangaCh != null
                            val updated = currentItem.copy(
                                anilistId = if (allowAutoBindAl) (currentItem.anilistId ?: animeDetails.anilistId) else currentItem.anilistId,
                                malId = if (allowAutoBindAl) (currentItem.malId ?: animeDetails.malId) else currentItem.malId,
                                originCountry = currentItem.originCountry ?: animeDetails.countryOfOrigin,
                                coverUrl = if (shouldRefreshCover) freshAlCover!! else currentItem.coverUrl,
                                customCoverPath = nextCustomCover,
                                totalProgress = nextTotalProg,
                                synopsis = if (needsSynopsisRepair && !animeDetails.synopsis.isNullOrBlank()) animeDetails.synopsis else currentItem.synopsis
                            )
                            if (updated != currentItem) {
                                repository.updateMedia(updated)
                                latestRoomItemCache[updated.id] = updated
                            }
                            if (totalRepairedByAniList) {
                                SeriesContentMemoryCache.clearEpisodeCaches()
                                enrichmentRepository.clearMangaSeriesCacheFor(currentItem)
                                enrichmentRepository.clearMangaSeriesCacheFor(updated)
                                activeSeriesFetchKey = null
                            }
                            if (isStillCurrentItem() && updated.mediaType == MediaType.MANGA && (currentItem.anilistId == null || _realSeasons.value.isEmpty() || totalRepairedByAniList)) {
                                launchMangaSeriesFetch(updated)
                            }
                        }
                    }
                }
                persistAuxCache()
            }

            // Web Novel Adaptation Bridge: When CN/KR/EN Web Novels lack a direct AniList NOVEL entry or banner/characters,
            // harvest 16:9 hero banner, character portraits, original author, and Donghua/Manhwa adaptation relations!
            if (isStillCurrentItem() && item.mediaType == MediaType.NOVEL &&
                (animeDetails == null || animeDetails.bannerUrl.isNullOrBlank() || animeDetails.characters.isEmpty())
            ) {
                val bridge = enrichmentRepository.fetchAniListAdaptationBridge(item.title, item.nativeTitle)
                if (bridge != null && isStillCurrentItem()) {
                    if (_animeCharacters.value.isEmpty() && bridge.characters.isNotEmpty()) {
                        _animeCharacters.value = bridge.characters
                    }
                    if (_animeStaff.value.isEmpty() && bridge.staff.isNotEmpty()) {
                        _animeStaff.value = bridge.staff
                    }
                    if (bridge.relations.isNotEmpty()) {
                        _animeRelations.update { existing -> (existing + bridge.relations).distinctBy { it.id } }
                    }
                    if (_tags.value.isEmpty() && bridge.tags.isNotEmpty()) {
                        _tags.value = bridge.tags
                    }
                    if (!bridge.bannerUrl.isNullOrBlank()) {
                        if (item.id <= 0 && _previewItem.value != null && _previewItem.value?.bannerUrl.isNullOrBlank()) {
                            val updatedPrev = _previewItem.value!!.copy(bannerUrl = bridge.bannerUrl)
                            _previewItem.value = updatedPrev
                            _previewStack.update { s -> if (s.isNotEmpty()) s.dropLast(1) + updatedPrev else listOf(updatedPrev) }
                        } else if (item.id > 0) {
                            launch(Dispatchers.IO) {
                                val latest = repository.getMediaById(item.id).firstOrNull()
                                if (latest != null && latest.bannerUrl.isNullOrBlank() &&
                                    latest.artworkRole != "DISABLE_BANNER" &&
                                    latest.customBannerPath.isNullOrBlank() &&
                                    !isArtSourceExcluded(bridge.bannerUrl, latest.excludedArtSet(), "KITSU")
                                ) {
                                    repository.updateMedia(latest.copy(bannerUrl = bridge.bannerUrl))
                                }
                            }
                        }
                    }
                    persistAuxCache()
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        }
    }

    // Keyless AniList / Jikan Recommendations, Cast & Reviews for Anime / Manga
    if (resolvedAniListId != null || item.malId != null) {
        if (resolvedAniListId != null) {
            try {
                val query = """
                    query (${'$'}id: Int) {
                        Media(id: ${'$'}id) {
                            recommendations(perPage: 10, sort: RATING_DESC) {
                                nodes {
                                    mediaRecommendation {
                                        id
                                        idMal
                                        title {
                                            userPreferred
                                        }
                                        coverImage {
                                            extraLarge
                                            large
                                        }
                                        bannerImage
                                        description
                                        averageScore
                                        startDate {
                                            year
                                        }
                                    }
                                }
                            }
                            characters(sort: ROLE, perPage: 12) {
                                edges {
                                    role
                                    node {
                                        name { userPreferred }
                                        image { medium }
                                    }
                                }
                            }
                            reviews(perPage: 6, sort: RATING_DESC) {
                                nodes {
                                    user {
                                        name
                                    }
                                    summary
                                    body
                                    score
                                }
                            }
                            trailer {
                                id
                                site
                            }
                        }
                    }
                """.trimIndent()

                val escapedQuery = query.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
                val bodyJson = """{"query":"$escapedQuery","variables":{"id":$resolvedAniListId}}"""

                val req = Request.Builder()
                    .url("https://graphql.anilist.co")
                    .post(bodyJson.toRequestBody("application/json".toMediaType()))
                    .build()

                val client = NetworkClient.sharedClient
                client.newCall(req).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string()
                        if (body != null) {
                            val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(body).jsonObject
                            val mediaObj = root["data"]?.jsonObject?.get("Media")?.jsonObject

                            // AniList Characters (Cast)
                            val charEdges = mediaObj?.get("characters")?.jsonObject?.get("edges")?.jsonArray
                            if (charEdges != null && castMembers.isEmpty()) {
                                for (elem in charEdges) {
                                    val edgeObj = elem.jsonObject
                                    val node = edgeObj["node"]?.jsonObject
                                    val charName = node?.get("name")?.jsonObject?.get("userPreferred")?.jsonPrimitive?.content ?: continue
                                    val charImg = node["image"]?.jsonObject?.get("medium")?.jsonPrimitive?.content
                                    val role = edgeObj["role"]?.jsonPrimitive?.content
                                    castMembers.add(
                                        CastMember(
                                            name = charName,
                                            character = role,
                                            avatarUrl = charImg
                                        )
                                    )
                                }
                            }

                            // AniList Recs
                            val recNodes = mediaObj?.get("recommendations")?.jsonObject?.get("nodes")?.jsonArray
                            if (recNodes != null) {
                                for (elem in recNodes) {
                                    val recMedia = elem.jsonObject["mediaRecommendation"]?.jsonObject ?: continue
                                    val title = recMedia["title"]?.jsonObject?.get("userPreferred")?.jsonPrimitive?.content ?: continue
                                    val cover = recMedia["coverImage"]?.jsonObject?.get("extraLarge")?.jsonPrimitive?.content
                                        ?: recMedia["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.content ?: continue
                                    val banner = recMedia["bannerImage"]?.jsonPrimitive?.content
                                    val synopsis = recMedia["description"]?.jsonPrimitive?.content?.replace(Regex("<[^>]*>"), "")
                                    val rating = recMedia["averageScore"]?.jsonPrimitive?.content?.toFloatOrNull()?.div(10f)
                                    val year = recMedia["startDate"]?.jsonObject?.get("year")?.jsonPrimitive?.content
                                    val alId = recMedia["id"]?.jsonPrimitive?.content?.toLongOrNull()
                                    val mId = recMedia["idMal"]?.jsonPrimitive?.content?.toLongOrNull()

                                    recs.add(
                                        RecommendationItem(
                                            title = title,
                                            coverUrl = cover,
                                            bannerUrl = banner,
                                            releaseYear = year,
                                            rating = rating,
                                            mediaType = item.mediaType,
                                            synopsis = synopsis,
                                            anilistId = alId,
                                            malId = mId
                                        )
                                    )
                                }
                            }

                            // AniList Trailer
                            val trailerObj = mediaObj?.get("trailer")?.jsonObject
                            val tId = trailerObj?.get("id")?.jsonPrimitive?.content
                            val tSite = trailerObj?.get("site")?.jsonPrimitive?.content
                            if (tSite.equals("youtube", ignoreCase = true) && !tId.isNullOrBlank()) {
                                trailerList.add(MediaTrailer(title = "Official Anime Trailer", youtubeKey = tId, type = "Trailers"))
                            }

                            // AniList Reviews
                            val reviewNodes = mediaObj?.get("reviews")?.jsonObject?.get("nodes")?.jsonArray
                            if (reviewNodes != null) {
                                for (elem in reviewNodes) {
                                    val revObj = elem.jsonObject
                                    val author = revObj["user"]?.jsonObject?.get("name")?.jsonPrimitive?.content ?: "AniList User"
                                    val summary = revObj["summary"]?.jsonPrimitive?.content ?: ""
                                    val reviewBody = revObj["body"]?.jsonPrimitive?.content ?: ""
                                    val score = revObj["score"]?.jsonPrimitive?.content?.toFloatOrNull()?.div(10f)
                                    val text = if (summary.isNotBlank()) "$summary\n\n$reviewBody" else reviewBody
                                    if (text.isNotBlank()) {
                                        revs.add(
                                            CommunityReview(
                                                author = author,
                                                username = author,
                                                source = "AniList",
                                                rating = score,
                                                comment = sanitizeCommunityComment(text),
                                                isReview = true
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
    }

    if (!isStillCurrentItem()) return

    _recommendations.value = recs.distinctBy { it.title }
    _reviews.value = revs.distinctBy { it.author + it.source }
    _cast.value = castMembers.distinctBy { it.name }
    _trailers.value = trailerList.distinctBy { it.youtubeKey }
    if (compList.isNotEmpty()) {
        _companies.value = compList.distinctBy { it.name }
    }
    _collectionName.value = fetchedCollName
    _collectionItems.value = fetchedCollParts
    markTransitionAuxReady(auxGen)

    if (resolvedAniListId != null) {
        val currentSeason = _selectedSeasonNumber.value
        if (currentSeason > 1) {
            reloadCommentsForSeason(currentSeason)
        } else {
            if (_activeDiscussionAniListId.value != resolvedAniListId ||
                (_discussionComments.value.isEmpty() && !_isCommentsLoading.value)
            ) {
                loadDiscussionComments(resolvedAniListId)
            }
        }
    } else {
        if (_activeDiscussionAniListId.value == null) {
            _discussionComments.value = emptyList()
        }
    }

    persistAuxCache()
}
}
