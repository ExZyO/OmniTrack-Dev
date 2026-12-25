package com.omnitrack.app.ui.screens.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.dp
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.screens.detail.components.DetailCollectionSection
import com.omnitrack.app.ui.screens.detail.components.DetailGeneralInfoSection
import com.omnitrack.app.ui.screens.detail.components.DetailExternalLinksSection
import com.omnitrack.app.ui.screens.detail.components.DetailGenresTagsSection
import com.omnitrack.app.ui.screens.detail.components.DetailNamesSynonymsSection
import com.omnitrack.app.ui.screens.detail.components.DetailNetworksSection
import com.omnitrack.app.ui.screens.detail.components.DetailTrailersSection
import com.omnitrack.app.ui.screens.detail.components.NetworkProductionCompany
import com.omnitrack.app.ui.screens.detail.components.RecommendationItem
import com.omnitrack.app.ui.screens.detail.components.RecommendationsSection
import com.omnitrack.app.ui.screens.detail.components.UnifiedDiscussionSection
import com.omnitrack.app.data.model.VnNsfwFilterMode
import com.omnitrack.app.data.model.VnSpoilerLevel
import com.omnitrack.app.data.preferences.DetailSectionKey
import com.omnitrack.app.data.preferences.EditionsSwitcherStyle
import com.omnitrack.app.ui.screens.detail.components.DetailAwardsSection
import com.omnitrack.app.ui.screens.detail.components.DetailWhereToWatchSection
import com.omnitrack.app.ui.screens.detail.components.CrossMediumEditionsSection
import kotlinx.coroutines.launch

internal fun LazyListScope.detailInfoAndCommunitySectionItem(
    sectionKey: DetailSectionKey,
    sectionsReady: Boolean,
    item: MediaItemEntity,
    uiState: DetailUiState,
    vnSpoilerLevel: VnSpoilerLevel,
    vnNsfwFilterMode: VnNsfwFilterMode,
    editionsSwitcherStyle: EditionsSwitcherStyle,
    customEditionLabels: Map<Long, String>,
    crossMediumEditions: List<MediaItemEntity>,
    watchProviders: com.omnitrack.app.data.enrichment.WatchProviderBundle?,
    watchRegionPref: String,
    isLoadingWatchProviders: Boolean,
    awards: List<com.omnitrack.app.data.enrichment.AwardHonorItem>,
    isCommentsLoading: Boolean,
    modalState: DetailModalState,
    prefManager: PreferenceManager,
    viewModel: DetailViewModel,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    onOpenAuthorOnTap: (String, String?) -> Unit,
    onPushSheet: (DetailSheetTarget) -> Unit,
    onPushPreview: (RecommendationItem) -> Unit,
    onPushLibraryEntry: (MediaItemEntity) -> Unit
) {
    when (sectionKey) {
        DetailSectionKey.NETWORKS -> {
            if (sectionsReady) {
                item(key = "section_networks", contentType = "networks") {
                    Column {
                        DetailNetworksSection(
                            item = item,
                            companies = uiState.companies,
                            onCompanyClick = { company -> onPushSheet(DetailSheetTarget.Company(company)) }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.GENRES_TAGS -> {
            if (sectionsReady && item.mediaType != MediaType.FANFICTION) {
                item(key = "section_genres_tags", contentType = "genres_tags") {
                    Column {
                        DetailGenresTagsSection(
                            item = item,
                            tags = uiState.tags,
                            vnSpoilerLevel = vnSpoilerLevel,
                            vnNsfwFilterMode = vnNsfwFilterMode,
                            gameDetailMeta = if (item.mediaType == MediaType.GAME) uiState.gameDetailMeta else null,
                            bookDetailMeta = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta else null,
                            onGenreOrTagClick = { name, isTag ->
                                onPushSheet(
                                    DetailSheetTarget.Company(
                                        NetworkProductionCompany(
                                            id = null,
                                            name = name,
                                            logoUrl = null,
                                            kind = if (isTag) "anime_tag" else "anime_genre"
                                        )
                                    )
                                )
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.NAMES_SYNONYMS -> {
            if (sectionsReady) {
                item(key = "section_names_synonyms", contentType = "names_synonyms") {
                    Column {
                        DetailNamesSynonymsSection(
                            item = item,
                            englishTitle = uiState.englishTitle,
                            romajiTitle = uiState.romajiTitle,
                            nativeTitle = item.nativeTitle,
                            synonyms = uiState.synonyms
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.DETAILS_INFO -> {
            if (sectionsReady) {
                item(key = "section_details_info", contentType = "details_info") {
                    Column {
                        DetailGeneralInfoSection(
                            item = item,
                            popularity = uiState.popularity,
                            favourites = uiState.favourites,
                            durationMinutes = uiState.durationMinutes,
                            format = uiState.format,
                            season = uiState.season,
                            seasonYear = uiState.seasonYear,
                            source = uiState.source,
                            countryOfOrigin = uiState.countryOfOrigin,
                            startDate = uiState.startDate,
                            endDate = uiState.endDate,
                            nextAiringEpochSeconds = uiState.animeAiring?.airingAtEpochSeconds,
                            vnDetailMeta = if (item.mediaType == MediaType.VISUAL_NOVEL) uiState.vnDetailMeta else null,
                            gameDetailMeta = if (item.mediaType == MediaType.GAME) uiState.gameDetailMeta else null,
                            bookDetailMeta = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta else null,
                            comicDetailMeta = if (item.mediaType == MediaType.COMIC) uiState.comicDetailMeta else null,
                            onCreatorClick = onOpenAuthorOnTap,
                            onCreatorLongClick = { creatorName, roleLabel ->
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                val bookProfile = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta.authorProfile else null
                                val opener: (() -> Unit)? = when {
                                    bookProfile != null && (creatorName.equals(bookProfile.name, ignoreCase = true) || roleLabel == "Author") -> {
                                        { onPushSheet(DetailSheetTarget.BookAuthor(bookProfile)) }
                                    }
                                    item.mediaType != MediaType.VISUAL_NOVEL -> {
                                        uiState.animeStaff.firstOrNull { it.name.equals(creatorName, ignoreCase = true) }?.let { staff ->
                                            { onPushSheet(DetailSheetTarget.AnimeStaff(staff)) }
                                        }
                                    }
                                    else -> null
                                }
                                modalState.authorActionTarget = Triple(creatorName, roleLabel, opener)
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.EXTERNAL_LINKS -> {
            if (sectionsReady && uiState.externalLinks.isNotEmpty() && item.mediaType != MediaType.FANFICTION) {
                item(key = "section_external_links", contentType = "external_links") {
                    Column {
                        DetailExternalLinksSection(links = uiState.externalLinks)
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.TRAILERS -> {
            if (sectionsReady && uiState.trailers.isNotEmpty()) {
                item(key = "section_trailers", contentType = "trailers") {
                    Column {
                        DetailTrailersSection(trailers = uiState.trailers, contentTitle = item.title)
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.REVIEWS -> {
            if (sectionsReady) {
                item(key = "section_reviews", contentType = "reviews") {
                    Column {
                        UnifiedDiscussionSection(
                            mediaType = item.mediaType,
                            mediaTitle = item.title,
                            reviews = uiState.reviews,
                            episodeOrChapterCount = item.totalProgress?.toInt() ?: uiState.realEpisodes.size.takeIf { it > 0 },
                            comments = uiState.discussionComments,
                            isLoading = isCommentsLoading,
                            seasons = uiState.realSeasons,
                            selectedSeasonNumber = uiState.selectedSeasonNumber,
                            currentUsername = uiState.currentUsername,
                            hasAniList = ((item.anilistId != null && item.anilistId > 0) || (uiState.item?.anilistId != null && (uiState.item?.anilistId ?: 0) > 0)),
                            onSeasonSelect = { viewModel.selectSeason(it) },
                            onTagSelect = { tag -> viewModel.selectDiscussionTag(tag) },
                            onPostComment = { content, tag, parentId -> viewModel.postDiscussionComment(content, tag, parentId) },
                            onEditComment = { commentId, newContent -> viewModel.editDiscussionComment(commentId, newContent) },
                            onDeleteComment = { commentId -> viewModel.deleteDiscussionComment(commentId) },
                            onVote = { commentId, voteType -> viewModel.voteDiscussionComment(commentId, voteType) },
                            onUserClick = { username, anilistUserId -> onPushSheet(DetailSheetTarget.UserProfile(username, anilistUserId)) },
                            onSortChange = { sort -> viewModel.changeDiscussionSort(sort) },
                            onLoadReplies = { commentId -> viewModel.loadCommentReplies(commentId) }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.COLLECTION -> {
            if (sectionsReady && item.mediaType == MediaType.MOVIE && uiState.collectionItems.isNotEmpty()) {
                item(key = "section_collection", contentType = "collection") {
                    Column {
                        DetailCollectionSection(
                            collectionName = uiState.collectionName ?: "Collection",
                            items = uiState.collectionItems,
                            onSelectItem = onPushPreview
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.RECOMMENDATIONS -> {
            if (sectionsReady && uiState.recommendations.isNotEmpty()) {
                item(key = "section_recommendations", contentType = "recommendations") {
                    Column {
                        RecommendationsSection(
                            recommendations = uiState.recommendations,
                            onSelectRecommendation = onPushPreview
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.CROSS_MEDIUM_EDITIONS -> {
            if (!uiState.isPreviewMode && item.id > 0L) {
                item(key = "section_cross_medium_editions", contentType = "cross_medium_editions") {
                    Column {
                        CrossMediumEditionsSection(
                            currentItem = item,
                            editions = crossMediumEditions,
                            isPreviewMode = uiState.isPreviewMode,
                            onOpenEdition = onPushLibraryEntry,
                            onOpenLinkPicker = { modalState.showLinkEditionSheet = true },
                            onUnlinkEdition = { edition -> viewModel.unlinkCrossMediumEdition(edition) },
                            switcherStyle = editionsSwitcherStyle,
                            customLabels = customEditionLabels,
                            onSaveCustomLabel = { edition, label ->
                                coroutineScope.launch { prefManager.setCustomEditionLabel(edition.id, label) }
                            },
                            onChangeSwitcherStyle = { nextStyle ->
                                coroutineScope.launch { prefManager.setEditionsSwitcherStyle(nextStyle) }
                            }
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
        DetailSectionKey.WHERE_TO_WATCH -> {
            val showWhereToWatch = sectionsReady &&
                (item.mediaType == MediaType.MOVIE || item.mediaType == MediaType.SHOW || item.mediaType == MediaType.ANIME) &&
                item.tmdbId != null && item.tmdbId > 0L
            if (showWhereToWatch) {
                item(key = "section_where_to_watch", contentType = "where_to_watch") {
                    Column {
                        DetailWhereToWatchSection(
                            bundle = watchProviders,
                            configuredRegionPref = watchRegionPref,
                            isLoading = isLoadingWatchProviders,
                            onSelectRegionPref = { chosen ->
                                coroutineScope.launch { prefManager.setWatchProviderRegion(chosen) }
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.AWARDS -> {
            if (sectionsReady && awards.isNotEmpty()) {
                item(key = "section_awards", contentType = "awards") {
                    Column {
                        DetailAwardsSection(
                            awards = awards,
                            onAwardClick = { honor -> viewModel.openAwardWinners(honor, item.mediaType) }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        else -> Unit
    }
}

