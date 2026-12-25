package com.omnitrack.app.ui.screens.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PreferenceManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.omnitrack.app.ui.screens.detail.components.DetailComicTrackingSection
import com.omnitrack.app.ui.screens.detail.components.DetailFanficTrackingSection
import com.omnitrack.app.ui.screens.detail.components.DetailPersonalNotesSection
import com.omnitrack.app.ui.screens.detail.components.detailSeriesItems
import android.widget.Toast
import com.omnitrack.app.data.launcher.ExternalAppLauncher
import com.omnitrack.app.data.model.VnSpoilerLevel
import com.omnitrack.app.data.preferences.DetailSectionKey
import com.omnitrack.app.ui.screens.detail.components.DetailBookTrackingSection
import com.omnitrack.app.ui.screens.detail.components.DetailGameTrackingSection
import com.omnitrack.app.ui.screens.detail.components.DetailVnRoutesSection
import com.omnitrack.app.ui.screens.detail.components.DetailAiringStatusLine
import kotlinx.coroutines.launch

internal fun LazyListScope.detailTrackingSectionItem(
    sectionKey: DetailSectionKey,
    item: MediaItemEntity,
    onOpenBuiltInReader: (String, Long) -> Unit = { _, _ -> },
    uiState: DetailUiState,
    fanficAuxState: FanficDetailAuxState,
    vnSpoilerLevel: VnSpoilerLevel,
    episodeLayoutMode: com.omnitrack.app.data.preferences.EpisodeLayoutMode,
    episodeLayoutScale: Float,
    visibleSeasons: List<com.omnitrack.app.data.model.MediaSeason>,
    allCustomizedSeasons: List<com.omnitrack.app.data.model.MediaSeason>,
    hiddenSeasonsCount: Int,
    canCustomizeSeasons: Boolean,
    isReadingType: Boolean,
    isLightNovelVolumeMode: Boolean,
    entryProgressUnit: String? = null,
    effectiveBanner: String?,
    fallbackSeriesCover: String?,
    mergedEpisodeMeta: Map<Pair<Int, Int>, com.omnitrack.app.data.db.entity.EpisodeProgressEntity>,
    seasonMetaMap: Map<Int, com.omnitrack.app.data.db.entity.SeasonMetaEntity>,
    siblingSeasonEntities: Map<Int, MediaItemEntity>,
    localEpubByVolumeNumber: Map<Int, com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
    localBooksSettings: com.omnitrack.app.data.preferences.LocalBooksSettings,
    verticalJumpTopClearancePx: Int,
    lazyListState: androidx.compose.foundation.lazy.LazyListState,
    seriesUiState: com.omnitrack.app.ui.screens.detail.components.DetailSeriesUiState,
    modalState: DetailModalState,
    prefManager: PreferenceManager,
    viewModel: DetailViewModel,
    context: Context,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    onPushSheet: (DetailSheetTarget) -> Unit,
    onPushLibraryEntry: (MediaItemEntity) -> Unit,
    onBack: () -> Unit
) {
    when (sectionKey) {
        DetailSectionKey.PERSONAL_NOTES -> {
            item(key = "section_personal_notes", contentType = "personal_notes") {
                DetailPersonalNotesSection(
                    item = item,
                    onUpdatePersonalLog = { notes, isFav, started, finished, rewatch ->
                        viewModel.updatePersonalLog(notes, isFav, started, finished, rewatch)
                    },
                    onOpenTrackingStudio = { modalState.showMultiTrackerSheet = true },
                    modifier = Modifier.padding(bottom = 18.dp)
                )
            }
        }
        DetailSectionKey.AIRING_STATUS -> {
            val airing = uiState.animeAiring
            if (airing != null) {
                item(key = "section_airing_status", contentType = "airing_status") {
                    DetailAiringStatusLine(
                        schedule = airing,
                        modifier = Modifier.padding(bottom = 16.dp)
                    )
                }
            }
        }
        DetailSectionKey.EPISODES -> {
            if (item.mediaType == MediaType.VISUAL_NOVEL) {
                item(key = "section_vn_routes", contentType = "vn_routes") {
                    Column {
                        DetailVnRoutesSection(
                            item = item,
                            vnMeta = uiState.vnDetailMeta,
                            routes = uiState.vnRoutes,
                            spoilerLevel = vnSpoilerLevel,
                            onStepPlaytime = { viewModel.stepVnPlaytime(it) },
                            onSetExactPlaytime = { viewModel.setVnPlaytimeExact(it) },
                            onToggleRouteCompleted = { viewModel.toggleVnRouteCompleted(it) },
                            onAddCustomRoute = { name, type, hours, spoiler, photo ->
                                viewModel.addCustomVnRoute(name, type, hours, spoiler, photo)
                            },
                            onUpdateRoutePhoto = { route, photo ->
                                viewModel.saveVnRouteDetails(
                                    route.copy(
                                        characterImageUrl = photo.imageUrl,
                                        imageFocalX = photo.focalX,
                                        imageFocalY = photo.focalY,
                                        imageZoom = photo.zoom
                                    )
                                )
                            },
                            onOpenRouteDetail = { route -> onPushSheet(DetailSheetTarget.VnRoute(route.id)) }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (item.mediaType == MediaType.GAME) {
                item(key = "section_game_tracking", contentType = "game_tracking") {
                    Column {
                        DetailGameTrackingSection(
                            item = item,
                            gameMeta = uiState.gameDetailMeta,
                            entries = uiState.gameEntries,
                            onStepPlaytime = { viewModel.stepGamePlaytime(it) },
                            onSetExactPlaytime = { viewModel.setGamePlaytimeExact(it) },
                            onSelectCompletionTier = { viewModel.updateGameCompletionTier(it) },
                            onTogglePlatform = { viewModel.togglePlatform(it) },
                            onToggleEntryCompleted = { viewModel.toggleGameEntryCompleted(it) },
                            onAddCustomEntry = { name, type -> viewModel.addCustomGameEntry(name, type) },
                            onOpenEntryDetail = { entry -> onPushSheet(DetailSheetTarget.GameEntry(entry.id)) },
                            onSyncSteam = {
                                viewModel.syncSteamForCurrentGame { msg ->
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (item.mediaType == MediaType.BOOK) {
                item(key = "section_book_tracking", contentType = "book_tracking") {
                    Column {
                        DetailBookTrackingSection(
                            item = item,
                            bookDetailMeta = uiState.bookDetailMeta,
                            entries = uiState.bookEntries,
                            onStepProgress = { viewModel.stepBookProgress(it) },
                            onSetProgressExact = { valNum, totOpt -> viewModel.setBookProgressExact(valNum, totOpt) },
                            onSwitchMode = { viewModel.switchBookTrackingMode(it) },
                            onUpdateFormat = { viewModel.updateBookFormat(it) },
                            onUpdateAudioMinutes = { curM, totM -> viewModel.updateBookAudioMinutes(curM, totM) },
                            onToggleEntryCompleted = { viewModel.toggleBookEntryCompleted(it) },
                            onAddEntry = { name, type -> viewModel.addCustomBookEntry(name, type) },
                            onOpenEntryDetail = { entry -> onPushSheet(DetailSheetTarget.BookEntry(entry.id)) },
                            progressUnitOverride = entryProgressUnit,
                            onSelectProgressUnit = if (item.id > 0L) {
                                { unit -> coroutineScope.launch { prefManager.setEntryProgressUnit(item.id, unit) } }
                            } else null
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (item.mediaType == MediaType.COMIC) {
                item(key = "section_comic_tracking", contentType = "comic_tracking") {
                    Column {
                        DetailComicTrackingSection(
                            item = item,
                            comicDetailMeta = uiState.comicDetailMeta,
                            issues = uiState.comicIssues,
                            onStepProgress = { viewModel.stepComicProgress(it) },
                            onSetProgressExact = { curVal, totOpt -> viewModel.setComicProgressExact(curVal, totOpt) },
                            onSwitchMode = { viewModel.switchComicTrackingMode(it) },
                            onUpdateFormat = { viewModel.updateComicFormat(it) },
                            onToggleIssueRead = { viewModel.toggleComicIssueRead(it) },
                            onAddCustomIssue = { num, ttl, typ, arc -> viewModel.addCustomComicIssue(num, ttl, typ, arc) },
                            onDeleteIssue = { viewModel.deleteComicIssue(it) },
                            onSeedIssues = { count -> viewModel.seedComicIssuesRange(count) },
                            episodeLayoutMode = episodeLayoutMode,
                            onCycleLayoutMode = {
                                val nextMode = if (episodeLayoutMode == com.omnitrack.app.data.preferences.EpisodeLayoutMode.TEXT_ONLY) {
                                    com.omnitrack.app.data.preferences.EpisodeLayoutMode.LIST
                                } else {
                                    com.omnitrack.app.data.preferences.EpisodeLayoutMode.TEXT_ONLY
                                }
                                coroutineScope.launch {
                                    if (item.id > 0L) {
                                        prefManager.setEntryEpisodeLayoutMode(item.id, nextMode)
                                    } else {
                                        prefManager.setCategoryEpisodeLayoutMode(item.mediaType.name, nextMode)
                                    }
                                }
                            },
                            onResetLayoutMode = if (item.id > 0L) {
                                {
                                    coroutineScope.launch {
                                        prefManager.setEntryEpisodeLayoutMode(item.id, null)
                                        Toast.makeText(context, "Reset to category default layout", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            } else null
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (item.mediaType == MediaType.FANFICTION ||
                (item.mediaType == MediaType.NOVEL && !item.fanficSourceUrl.isNullOrBlank())
            ) {
                item(key = "section_fanfic_tracking", contentType = "fanfic_tracking") {
                    val effectiveChapters = if (item.id > 0L) uiState.fanficChapters else fanficAuxState.previewChapters
                    Column {
                        DetailFanficTrackingSection(
                            item = item,
                            chapters = effectiveChapters,
                            isCheckingUpdates = fanficAuxState.isCheckingUpdates,
                            updateBannerMessage = fanficAuxState.updateMessage,
                            onCheckUpdates = { viewModel.checkFanficUpdates() },
                            onLinkMirrorUrl = { viewModel.linkFanficMirrorUrl(it) },
                            onRemoveMirror = { viewModel.removeFanficMirror(it) },
                            onToggleChapterRead = { viewModel.toggleFanficChapterRead(it) },
                            onToggleSingleChapterRead = { viewModel.toggleSingleFanficChapterRead(it) },
                            onMarkReadUpTo = { viewModel.markFanficChaptersReadUpTo(it) },
                            onMarkAllChaptersRead = { viewModel.markAllFanficChaptersRead(it) },
                            onToggleChapterBookmark = { viewModel.toggleFanficChapterBookmark(it) },
                            onUpdateChapterNote = { ch, note, rating -> viewModel.updateFanficChapterNote(ch, note, rating) },
                            onUpdateQuickMetadata = { cur, tot, wc, auth, fan, rat, st ->
                                viewModel.updateFanficQuickMetadata(cur, tot, wc, auth, fan, rat, st)
                            },
                            onTagClick = { tag ->
                                com.omnitrack.app.data.model.FanficTagFilterBus.emitTag(tag)
                                onBack()
                            },
                            onAddManualChapter = { num, title, cat, url -> viewModel.addManualFanficChapter(num, title, cat, url) },
                            onDeleteChapter = { viewModel.deleteFanficChapter(it) },
                            onStepProgress = { viewModel.stepFanficProgress(it) },
                            onUpdateWorkStatus = { viewModel.updateFanficWorkStatus(it) },
                            onOpenChapterInWebView = { url, site, ch ->
                                modalState.activeFanficWebView = Triple(url, site, ch)
                            },
                            onOpenExternalUrl = { url ->
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            },
                            onSearchFandomArt = { modalState.showArtworkPicker = true }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (
                item.mediaType == MediaType.SHOW ||
                item.mediaType == MediaType.ANIME ||
                item.mediaType == MediaType.MANGA ||
                item.mediaType == MediaType.NOVEL ||
                (item.mediaType == MediaType.MOVIE && allCustomizedSeasons.isNotEmpty())
            ) {
                detailSeriesItems(
                    seriesState = seriesUiState,
                    seasons = visibleSeasons,
                    episodes = uiState.realEpisodes,
                    episodesBySeason = uiState.episodesBySeason,
                    watchedEpisodes = uiState.watchedEpisodes,
                    selectedSeasonNumber = uiState.selectedSeasonNumber,
                    fallbackBackdropUrl = effectiveBanner,
                    fallbackCoverUrl = fallbackSeriesCover,
                    layoutScale = episodeLayoutScale,
                    onSeasonViewModeChanged = { next -> coroutineScope.launch { prefManager.updateSeasonViewMode(next) } },
                    onLayoutModeChanged = { next ->
                        coroutineScope.launch {
                            if (item.id > 0L) {
                                prefManager.setEntryEpisodeLayoutMode(item.id, next)
                            } else {
                                prefManager.setCategoryEpisodeLayoutMode(item.mediaType.name, next)
                            }
                        }
                    },
                    onResetLayoutToCategoryDefault = if (item.id > 0L) {
                        {
                            coroutineScope.launch {
                                prefManager.setEntryEpisodeLayoutMode(item.id, null)
                                Toast.makeText(context, "Reset to category default layout", Toast.LENGTH_SHORT).show()
                            }
                        }
                    } else null,
                    onSelectProgressUnit = if (item.mediaType == MediaType.NOVEL && item.id > 0L) {
                        { unitKey ->
                            coroutineScope.launch { prefManager.setEntryProgressUnit(item.id, unitKey) }
                        }
                    } else null,
                    onSelectSeason = { viewModel.selectSeason(it) },
                    onToggleEpisodeWatched = { viewModel.toggleEpisodeWatched(it) },
                    onToggleSeasonWatched = { viewModel.toggleSeasonWatched(it) },
                    onOpenEpisodeDetail = { ep ->
                        onPushSheet(DetailSheetTarget.VolumeChapterDetail(ep.seasonNumber, ep.episodeNumber))
                    },
                    episodeMetaMap = mergedEpisodeMeta,
                    seasonMetaMap = seasonMetaMap,
                    isFillerSkipEnabled = uiState.isFillerSkipEnabled,
                    onToggleSkipFillers = { viewModel.toggleSkipFillers() },
                    isMangaMode = isReadingType,
                    isMangaSeasonGrouped = uiState.isMangaSeasonGrouped,
                    isLightNovelVolumeMode = isLightNovelVolumeMode,
                    currentTotalProgress = item.currentProgress.toInt(),
                    onStepProgress = if (isReadingType) {
                        { delta -> viewModel.stepChapterProgress(delta) }
                    } else null,
                    onJumpToProgress = if (isReadingType) {
                        { target -> viewModel.jumpToChapterOrVolume(target) }
                    } else null,
                    hiddenSeasonsCount = hiddenSeasonsCount,
                    onOpenManageSeasons = if (canCustomizeSeasons) {
                        { modalState.showManageSeasonsSheet = true }
                    } else null,
                    linkedSeasonEntities = siblingSeasonEntities,
                    currentMediaId = item.id,
                    onJumpToVerticalEpisodeOffset = { epOffset ->
                        val headerIdx = lazyListState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.key == "series_controls_header" }
                            ?.index
                        if (headerIdx != null) {
                            coroutineScope.launch {
                                lazyListState.animateScrollToItem(
                                    index = headerIdx + 1 + epOffset,
                                    scrollOffset = -verticalJumpTopClearancePx
                                )
                            }
                        }
                    },
                    localEpubByVolumeNumber = if (isLightNovelVolumeMode) localEpubByVolumeNumber else emptyMap(),
                    onOpenLocalEpub = { epub ->
                        viewModel.rememberLastOpenedLocalEpub(epub.uri)
                        if (PreferenceManager.cachedReaderThemeSettings.useBuiltInReaderByDefault) {
                            onOpenBuiltInReader(epub.uri, item.id)
                        } else {
                            ExternalAppLauncher.launchEpubUri(
                                context = context,
                                uriString = epub.uri,
                                preferMoonReader = localBooksSettings.preferMoonReader,
                                mediaId = item.id
                            )
                        }
                    },
                    onLinkLocalEpubToVolume = if (isLightNovelVolumeMode && (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.BOOK)) {
                        { volNum -> modalState.linkEpubTargetVolume = volNum }
                    } else null
                )
            }
        }
        else -> Unit
    }
}

