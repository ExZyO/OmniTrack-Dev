package com.omnitrack.app.ui.screens.home

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.omnitrack.app.ui.components.NavDestination
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.data.enrichment.CalendarReleaseItem
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.enrichment.ReleaseCalendarRepository
import com.omnitrack.app.data.model.BookTrackingMode
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.DiscoverShelfCatalog
import com.omnitrack.app.data.preferences.DiscoverShelfDef
import com.omnitrack.app.data.preferences.HomeRowKey
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.data.search.OmniSearchRepository
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.data.search.StreamingProviderChip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// Split from HomeViewModel.kt (pure move, no behaviour change).

internal fun HomeViewModel.loadCatalogAddonRailsImpl(
    settings: com.omnitrack.app.data.preferences.CatalogAddonsSettings,
    force: Boolean = false
) {
    val sig = settings.addons.filter { it.enabled }.joinToString("|") {
        "${it.id}:${it.manifestUrl}:${it.showOnHome}:${it.showInDiscover}:${it.catalogs.size}"
    }
    if (sig.isBlank()) {
        lastAddonSettingsSignature = ""
        _addonRails.value = emptyList()
        return
    }
    if (!force && sig == lastAddonSettingsSignature && _addonRails.value.isNotEmpty()) return
    lastAddonSettingsSignature = sig
    val deferForColdStart = !force && _addonRails.value.isEmpty()
    viewModelScope.launch(Dispatchers.IO) {
        // Let Frame 0..60 settle cleanly before launching multi-addon catalog HTTP requests
        if (deferForColdStart) kotlinx.coroutines.delay(900L)
        val rails = runCatching {
            com.omnitrack.app.data.addons.CatalogAddonRepository.fetchAllAddonRails(settings)
        }.getOrDefault(emptyList())
        _addonRails.value = rails
    }
}

internal fun HomeViewModel.buildHomeUiStateFlow(): StateFlow<HomeUiState> = combine(
    _selectedMediaType,
    _selectedStatus,
    _isLoading,
    repository.getAllMediaSummaries()
) { type, status, loading, allSummaries ->
    com.omnitrack.app.ui.screens.detail.DetailViewModel.cacheLiveSummaries(allSummaries)
    val filtered = allSummaries.filter { item ->
        (type == MediaType.ALL || item.mediaType == type) &&
        (status == TrackingStatus.ALL || item.status == status)
    }
    HomeUiState(
        mediaSummaries = filtered,
        allMediaSummaries = allSummaries,
        selectedMediaType = type,
        selectedStatus = status,
        isLoading = loading && allSummaries.isEmpty(),
        isSeeded = allSummaries.isNotEmpty()
    )
}.distinctUntilChanged().stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = HomeUiState(
        mediaSummaries = com.omnitrack.app.data.preferences.PreferenceManager.cachedStartupSummaries,
        allMediaSummaries = com.omnitrack.app.data.preferences.PreferenceManager.cachedStartupSummaries,
        isLoading = com.omnitrack.app.data.preferences.PreferenceManager.cachedStartupSummaries.isEmpty(),
        isSeeded = com.omnitrack.app.data.preferences.PreferenceManager.cachedStartupSummaries.isNotEmpty()
    )
)

internal fun HomeViewModel.launchQuietStartupExternalSyncImpl() {
    if (HomeViewModel.hasRunStartupExternalSync) return
    HomeViewModel.hasRunStartupExternalSync = true
    viewModelScope.launch(Dispatchers.IO) {
        kotlinx.coroutines.delay(1_800L)
        val app = runCatching { com.omnitrack.app.OmniTrackApplication.instance }.getOrNull() ?: return@launch
        val prefManager = app.preferenceManager

        // 1. Quiet Chimanew startup sync (stores any error in settings instead of noisy popups)
        runCatching {
            val chimanewSettings = prefManager.chimanewBridgeSettings.first()
            if (chimanewSettings.autoSyncOnStartup &&
                com.omnitrack.app.data.launcher.ExternalAppLauncher.findInstalledChimanewPackage(app) != null
            ) {
                val res = com.omnitrack.app.data.chimanew.ChimanewBridgeManager.syncFromInstalledChimanew(
                    context = app,
                    repository = repository,
                    preferenceManager = prefManager
                )
                res.fold(
                    onSuccess = {
                        if (!chimanewSettings.lastStartupError.isNullOrBlank()) {
                            prefManager.updateChimanewBridgeSettings { it.copy(lastStartupError = null) }
                        }
                    },
                    onFailure = { err ->
                        val msg = err.message?.takeIf { it.isNotBlank() } ?: "Could not connect to Chimanew"
                        prefManager.updateChimanewBridgeSettings { it.copy(lastStartupError = msg) }
                    }
                )
            }
        }

        // 2. Quiet Moon+ Reader Pro startup sync (progress + shelves as categories)
        runCatching {
            val localSettings = prefManager.localBooksSettings.first()
            val moonUri = localSettings.moonSyncFolderUri?.takeIf { it.isNotBlank() }
            if (localSettings.autoSyncOnReturn && moonUri != null) {
                val res = com.omnitrack.app.data.localbooks.MoonReaderSyncParser.syncFromMoonFolder(
                    context = app,
                    folderUriString = moonUri,
                    repository = repository,
                    preferenceManager = prefManager
                )
                if (res.matchedBooks > 0 || res.shelfBooksFound > 0) {
                    prefManager.updateLocalBooksSettings { it.copy(moonLastSyncedMs = System.currentTimeMillis()) }
                }
            }
            // 3. Quiet incremental EPUB folder check for newly added books (no-op when unchanged)
            if (localSettings.autoSyncOnReturn &&
                localSettings.folders.isNotEmpty() &&
                !com.omnitrack.app.data.reader.LocalBookTreeScanner.isBusy
            ) {
                val addedNewEpubs = com.omnitrack.app.data.localbooks.LocalEpubScanner.autoScanNewEpubsSilently(
                    context = app,
                    folders = localSettings.folders,
                    settings = localSettings,
                    repository = repository,
                    prefManager = prefManager
                )
                if (addedNewEpubs > 0 && moonUri != null) {
                    com.omnitrack.app.data.localbooks.MoonReaderSyncParser.syncFromMoonFolder(
                        context = app,
                        folderUriString = moonUri,
                        repository = repository,
                        preferenceManager = prefManager
                    )
                }
            }
        }
    }
}

internal fun HomeViewModel.initializeLibraryMaintenanceImpl() {
    viewModelScope.launch(Dispatchers.IO) {
        try {
            if (_rawCalendarReleases.value.isEmpty()) {
                val diskCached = releaseCalendarRepository.loadCachedScheduleFromDisk(
                    com.omnitrack.app.OmniTrackApplication.instance
                )
                if (diskCached.isNotEmpty()) {
                    _rawCalendarReleases.value = diskCached
                }
            }
            val items = repository.getAllMediaSummaries().first()
            _isLoading.value = false
            launchQuietStartupExternalSync()
            if (items.isNotEmpty() && !HomeViewModel.hasRunLegacyMaintenance) {
                HomeViewModel.hasRunLegacyMaintenance = true
                val maintPrefs = runCatching {
                    com.omnitrack.app.OmniTrackApplication.instance.getSharedPreferences(
                        "omnitrack_maint_prefs",
                        android.content.Context.MODE_PRIVATE
                    )
                }.getOrNull()
                val nowMs = System.currentTimeMillis()
                val savedVersion = maintPrefs?.getInt("legacy_id_maint_v", 0) ?: 0
                val lastDailyMaintMs = maintPrefs?.getLong("last_daily_maint_ms", 0L) ?: 0L
                val needsOneTimeIdFix = savedVersion < 3
                val needsDailyHousekeeping = (nowMs - lastDailyMaintMs) >= 24L * 60L * 60L * 1000L

                if (needsOneTimeIdFix || needsDailyHousekeeping) {
                    kotlinx.coroutines.delay(4_500L)
                    val allItems = repository.getAllMedia().first()
                    if (needsOneTimeIdFix) {
                        for (existing in allItems) {
                            if (existing.title == "Omniscient Reader's Viewpoint" && existing.totalProgress != 551.0) {
                                repository.updateMedia(existing.copy(mediaType = MediaType.NOVEL, totalProgress = 551.0, bangumiId = 295483))
                            } else if (existing.title == "Lord of the Mysteries" && existing.bangumiId == null) {
                                repository.updateMedia(existing.copy(bangumiId = 243916))
                            } else if (existing.title == "Baldur's Gate 3" && existing.igdbId == 119171L) {
                                repository.updateMedia(existing.copy(igdbId = 26955L))
                            }
                        }
                        maintPrefs?.edit()?.putInt("legacy_id_maint_v", 3)?.apply()
                    }
                    if (needsDailyHousekeeping) {
                        if (coverCache != null) {
                            val activeUrls = items.flatMap { listOfNotNull(it.coverUrl, it.bannerUrl, it.clearartUrl, it.customCoverPath, it.customBannerPath, com.omnitrack.app.data.artwork.LosslessCoverMapper.toLosslessUrl(it.coverUrl)) }.toSet()
                            val activeIds = items.map { it.id }.toSet()
                            coverCache.pruneOrphans(activeUrls, activeIds)
                            if (diskCache != null) {
                                for (url in activeUrls) {
                                    coverCache.promoteFromDiskCache(url, diskCache)
                                }
                            }
                        }

                        // Background backfill of 16:9 TMDb wide banners (capped per day to avoid cold-start storms)
                        val needsWideBanner = allItems.filter {
                            (it.mediaType == MediaType.SHOW || it.mediaType == MediaType.MOVIE) &&
                                (it.bannerUrl.isNullOrBlank() || it.bannerUrl == it.coverUrl)
                        }.take(12)
                        for (showOrMovie in needsWideBanner) {
                            runCatching {
                                val matches = homeSearchRepository.searchAll(
                                    query = showOrMovie.title,
                                    filter = showOrMovie.mediaType,
                                    tmdbApiKey = PreferenceManager.cachedTmdbApiKey
                                )
                                val best = matches.firstOrNull { m ->
                                    !m.bannerUrl.isNullOrBlank() && m.bannerUrl != m.coverUrl &&
                                        ((showOrMovie.tmdbId != null && m.tmdbId == showOrMovie.tmdbId) ||
                                            m.title.equals(showOrMovie.title, ignoreCase = true))
                                } ?: matches.firstOrNull { !it.bannerUrl.isNullOrBlank() && it.bannerUrl != it.coverUrl }
                                if (best != null && !best.bannerUrl.isNullOrBlank()) {
                                    repository.updateMedia(
                                        showOrMovie.copy(
                                            bannerUrl = best.bannerUrl,
                                            tmdbId = showOrMovie.tmdbId ?: best.tmdbId
                                        )
                                    )
                                }
                            }
                        }
                        maintPrefs?.edit()?.putLong("last_daily_maint_ms", nowMs)?.apply()
                    }
                }
            }
        } finally {
            _isLoading.value = false
        }
    }
}

internal fun HomeViewModel.selectMediaTypeImpl(type: MediaType) {
    _selectedMediaType.value = type
}

internal fun HomeViewModel.selectStatusImpl(status: TrackingStatus) {
    _selectedStatus.value = status
}

internal fun HomeViewModel.buildHomeCalendarReleasesFlow(): StateFlow<List<CalendarReleaseItem>> = combine(
    _rawCalendarReleases,
    uiState,
    preferredTitleLanguageFlow
) { raw, state, preferredLang ->
    val library = state.allMediaSummaries
    val byAnilist = library.filter { it.anilistId != null }.associateBy { it.mediaType to it.anilistId!! }
    val byMal = library.filter { it.malId != null }.associateBy { it.mediaType to it.malId!! }
    val byTmdb = library.filter { it.tmdbId != null }.associateBy { it.mediaType to it.tmdbId!! }
    val byImdb = library.filter { !it.imdbId.isNullOrBlank() }.associateBy { it.mediaType to it.imdbId!!.trim().lowercase() }
    val bySteam = library.filter { it.steamAppId != null }.associateBy { it.mediaType to it.steamAppId!! }
    val byMetron = library.filter { it.metronId != null }.associateBy { it.mediaType to it.metronId!! }
    val byTypedTitle = library.associateBy { it.mediaType to it.title.trim().lowercase() }
    val byTypedNativeTitle = library.filter { !it.nativeTitle.isNullOrBlank() }.associateBy { it.mediaType to it.nativeTitle!!.trim().lowercase() }
    raw.map { rel ->
        val candidateTitleKeys = listOfNotNull(
            rel.title,
            rel.titleEnglish,
            rel.titleRomaji,
            rel.titleNative
        ).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        val matched = (rel.anilistId?.let { byAnilist[rel.mediaType to it] })
            ?: (rel.malId?.let { byMal[rel.mediaType to it] })
            ?: (rel.tmdbId?.let { byTmdb[rel.mediaType to it] })
            ?: (rel.imdbId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()?.let { byImdb[rel.mediaType to it] })
            ?: (rel.steamAppId?.let { bySteam[rel.mediaType to it] })
            ?: (rel.metronId?.let { byMetron[rel.mediaType to it] })
            ?: candidateTitleKeys.firstNotNullOfOrNull { byTypedTitle[rel.mediaType to it] }
            ?: candidateTitleKeys.firstNotNullOfOrNull { byTypedNativeTitle[rel.mediaType to it] }
        val hasStoredTitleVariants = rel.titleEnglish != null || rel.titleRomaji != null || rel.titleNative != null
        val displayTitle = when {
            hasStoredTitleVariants -> rel.localizedTitle(preferredLang)
            matched != null && (rel.mediaType == MediaType.ANIME || rel.mediaType == MediaType.MANGA || rel.mediaType == MediaType.NOVEL) -> {
                if (preferredLang == PreferredTitleLanguage.NATIVE && !matched.nativeTitle.isNullOrBlank()) {
                    matched.nativeTitle!!
                } else {
                    matched.title
                }
            }
            else -> rel.title
        }
        if (matched != null) {
            rel.copy(
                title = displayTitle,
                localMediaId = matched.id,
                coverUrl = ArtworkModelResolver.preferredCover(matched).ifBlank { rel.coverUrl }
            )
        } else if (displayTitle != rel.title) {
            rel.copy(title = displayTitle)
        } else {
            rel
        }
    }
}.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

internal fun HomeViewModel.loadReleaseCalendarImpl(force: Boolean = false, daysAhead: Int = 14) {
    if (_isLoadingCalendar.value) return
    val needsLocalizedBackfill = _rawCalendarReleases.value.any {
        it.mediaType == MediaType.ANIME &&
            it.titleEnglish == null &&
            it.titleRomaji == null &&
            it.titleNative == null
    }
    if (!force && !needsLocalizedBackfill && _rawCalendarReleases.value.isNotEmpty() && loadedCalendarWindowDays >= daysAhead) return
    viewModelScope.launch {
        _isLoadingCalendar.value = true
        try {
            val baseFetched = releaseCalendarRepository.fetchWeeklyAiringSchedule(
                force = force || needsLocalizedBackfill,
                daysAhead = daysAhead
            )
            val libraryItems = runCatching { repository.getAllMedia().first() }.getOrDefault(emptyList())
            val novelVolumes = runCatching {
                releaseCalendarRepository.fetchLibraryNovelVolumeReleases(libraryItems, daysAhead = daysAhead)
            }.getOrDefault(emptyList())
            val fetched = (baseFetched + novelVolumes)
                .distinctBy { "${it.id}_${it.airingAtEpochSec}" }
            _rawCalendarReleases.value = fetched
            loadedCalendarWindowDays = maxOf(loadedCalendarWindowDays, daysAhead)
            releaseCalendarRepository.saveCachedScheduleToDisk(
                com.omnitrack.app.OmniTrackApplication.instance,
                fetched
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        } finally {
            _isLoadingCalendar.value = false
        }
    }
}

internal fun HomeViewModel.loadHomeTrendingImpl(force: Boolean = false) {
    if (_isLoadingTrending.value) return
    if (!force && _trendingItems.value.isNotEmpty()) return
    viewModelScope.launch {
        _isLoadingTrending.value = true
        try {
            coroutineScope {
                val aniDeferred = async { runCatching { releaseCalendarRepository.fetchTrendingAniList(force) }.getOrDefault(emptyList()) }
                val showsDeferred = async { runCatching { homeSearchRepository.fetchDiscoverShowsShelves("trending", PreferenceManager.cachedTmdbApiKey).take(6) }.getOrDefault(emptyList()) }
                val moviesDeferred = async { runCatching { homeSearchRepository.fetchDiscoverMoviesShelves("trending", PreferenceManager.cachedTmdbApiKey).take(4) }.getOrDefault(emptyList()) }
                val booksDeferred = async { runCatching { homeSearchRepository.fetchDiscoverBooksShelves("trending").take(6) }.getOrDefault(emptyList()) }
                val gamesDeferred = async { runCatching { homeSearchRepository.fetchDiscoverGamesShelves("top_rated").take(6) }.getOrDefault(emptyList()) }
                val vnsDeferred = async { runCatching { homeSearchRepository.fetchDiscoverVisualNovelsShelves("popular").take(4) }.getOrDefault(emptyList()) }
                val comicsDeferred = async {
                    runCatching {
                        com.omnitrack.app.data.enrichment.ComicEnrichmentSource()
                            .fetchDiscoverComicsShelves("trending")
                            .take(6)
                    }.getOrDefault(emptyList())
                }
                val ani = aniDeferred.await()
                val shows = showsDeferred.await()
                val movies = moviesDeferred.await()
                val books = booksDeferred.await()
                val games = gamesDeferred.await()
                val vns = vnsDeferred.await()
                val comics = comicsDeferred.await()
                val merged = mutableListOf<SearchResultItem>()
                val maxLen = listOf(ani.size, shows.size, movies.size, books.size, games.size, vns.size, comics.size).maxOrNull() ?: 0
                for (i in 0 until maxLen) {
                    if (i < ani.size) merged.add(ani[i])
                    if (i < shows.size) merged.add(shows[i])
                    if (i < movies.size) merged.add(movies[i])
                    if (i < books.size) merged.add(books[i])
                    if (i < games.size) merged.add(games[i])
                    if (i < vns.size) merged.add(vns[i])
                    if (i < comics.size) merged.add(comics[i])
                }
                _trendingItems.value = merged
                    .distinctBy { "${it.mediaType}_${it.title.trim().lowercase()}" }
                    .take(32)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        } finally {
            _isLoadingTrending.value = false
        }
    }
}

internal fun HomeViewModel.incrementProgressImpl(id: Long, mediaType: MediaType, currentProgress: Double, totalProgress: Double?) {
    viewModelScope.launch {
        val entity = repository.getMediaById(id).firstOrNull()
        if (entity != null) {
            val now = System.currentTimeMillis()
            when {
                mediaType == MediaType.BOOK && BookTrackingMode.fromName(entity.bookTrackingMode) == BookTrackingMode.AUDIO_MINUTES -> {
                    val prevMins = entity.bookAudioMinutes ?: 0
                    val totalMins = entity.bookTotalAudioMinutes
                    val nextMins = if (totalMins != null && totalMins > 0) (prevMins + 15).coerceAtMost(totalMins) else (prevMins + 15)
                    val newStatus = when {
                        totalMins != null && totalMins > 0 && nextMins >= totalMins -> TrackingStatus.COMPLETED
                        entity.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                        else -> entity.status
                    }
                    repository.updateMedia(
                        entity.copy(
                            bookAudioMinutes = nextMins,
                            status = newStatus,
                            lastUpdated = now
                        )
                    )
                    _undoEvent.value = ProgressUndoEvent(
                        mediaId = id,
                        title = entity.title,
                        deltaLabel = "+15m",
                        previousProgress = entity.currentProgress,
                        previousStatus = entity.status,
                        previousAudioMinutes = entity.bookAudioMinutes,
                        previousPlaytimeHours = entity.playtimeHours,
                        createdAtMs = now
                    )
                }
                else -> {
                    val isHoursMedia = mediaType == MediaType.GAME || mediaType == MediaType.VISUAL_NOVEL
                    val baseValue = if (isHoursMedia && entity.playtimeHours > 0.0) {
                        entity.playtimeHours
                    } else {
                        entity.currentProgress
                    }
                    val increment = when (mediaType) {
                        MediaType.GAME, MediaType.VISUAL_NOVEL -> 0.5
                        MediaType.BOOK -> {
                            if (BookTrackingMode.fromName(entity.bookTrackingMode) == BookTrackingMode.PERCENT) 5.0 else 10.0
                        }
                        else -> 1.0
                    }
                    val cap = if (mediaType == MediaType.BOOK && BookTrackingMode.fromName(entity.bookTrackingMode) == BookTrackingMode.PERCENT) {
                        100.0
                    } else {
                        entity.totalProgress
                    }
                    val nextRaw = baseValue + increment
                    val clamped = if (cap != null && cap > 0.0) nextRaw.coerceAtMost(cap) else nextRaw
                    val newStatus = when {
                        mediaType == MediaType.MOVIE -> TrackingStatus.COMPLETED
                        cap != null && cap > 0.0 && clamped >= cap -> TrackingStatus.COMPLETED
                        entity.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                        else -> entity.status
                    }
                    repository.updateMedia(
                        entity.copy(
                            currentProgress = clamped,
                            playtimeHours = if (isHoursMedia) clamped else entity.playtimeHours,
                            status = newStatus,
                            lastUpdated = now
                        )
                    )
                    val deltaLabel = when (mediaType) {
                        MediaType.GAME, MediaType.VISUAL_NOVEL -> "+0.5h"
                        MediaType.BOOK -> if (BookTrackingMode.fromName(entity.bookTrackingMode) == BookTrackingMode.PERCENT) "+5%" else "+10p"
                        MediaType.COMIC -> "+1 Issue"
                        MediaType.MOVIE -> "Watched"
                        else -> "+1 ${mediaType.unitLabel}"
                    }
                    _undoEvent.value = ProgressUndoEvent(
                        mediaId = id,
                        title = entity.title,
                        deltaLabel = deltaLabel,
                        previousProgress = entity.currentProgress,
                        previousStatus = entity.status,
                        previousAudioMinutes = entity.bookAudioMinutes,
                        previousPlaytimeHours = entity.playtimeHours,
                        createdAtMs = now
                    )
                }
            }
        } else {
            val increment = when (mediaType) {
                MediaType.GAME, MediaType.VISUAL_NOVEL -> 0.5
                MediaType.BOOK -> 10.0
                else -> 1.0
            }
            val newProgress = currentProgress + increment
            val clamped = if (totalProgress != null) newProgress.coerceAtMost(totalProgress) else newProgress
            repository.updateProgress(id, clamped)
        }
    }
}

internal fun HomeViewModel.undoLastProgressImpl() {
    val event = _undoEvent.value ?: return
    _undoEvent.value = null
    viewModelScope.launch {
        val entity = repository.getMediaById(event.mediaId).firstOrNull() ?: return@launch
        repository.updateMedia(
            entity.copy(
                currentProgress = event.previousProgress,
                status = event.previousStatus,
                bookAudioMinutes = event.previousAudioMinutes,
                playtimeHours = event.previousPlaytimeHours,
                lastUpdated = System.currentTimeMillis()
            )
        )
    }
}

internal fun HomeViewModel.dismissUndoEventImpl() {
    _undoEvent.value = null
}

internal fun HomeViewModel.incrementProgressImpl(summary: MediaCardSummary) {
    incrementProgress(summary.id, summary.mediaType, summary.currentProgress, summary.totalProgress)
}

internal fun HomeViewModel.incrementProgressImpl(item: MediaItemEntity) {
    incrementProgress(item.id, item.mediaType, item.currentProgress, item.totalProgress)
}

internal fun HomeViewModel.setMediaStatusImpl(summary: MediaCardSummary, status: TrackingStatus) {
    viewModelScope.launch {
        val entity = repository.getMediaById(summary.id).firstOrNull() ?: return@launch
        val now = System.currentTimeMillis()
        val nextProgress = if (status == TrackingStatus.COMPLETED && entity.totalProgress != null && entity.totalProgress > 0.0) {
            entity.totalProgress
        } else {
            entity.currentProgress
        }
        repository.updateMedia(
            entity.copy(
                status = status,
                currentProgress = nextProgress,
                lastUpdated = now
            )
        )
        _undoEvent.value = ProgressUndoEvent(
            mediaId = entity.id,
            title = entity.title,
            deltaLabel = status.labelFor(entity.mediaType),
            previousProgress = entity.currentProgress,
            previousStatus = entity.status,
            previousAudioMinutes = entity.bookAudioMinutes,
            previousPlaytimeHours = entity.playtimeHours,
            createdAtMs = now
        )
    }
}

internal fun HomeViewModel.markCompletedImpl(summary: MediaCardSummary) {
    setMediaStatus(summary, TrackingStatus.COMPLETED)
}

internal fun HomeViewModel.addMediaFromSearchImpl(
    searchResult: SearchResultItem,
    status: TrackingStatus = TrackingStatus.PLAN_TO_TRACK,
    onAdded: (Long) -> Unit = {}
) {
    viewModelScope.launch {
        val enrichedSearch = runCatching {
            com.omnitrack.app.data.addons.CatalogAddonRepository.enrichAddonItemForLibraryOrPreview(searchResult)
        }.getOrDefault(searchResult)
        val entity = enrichedSearch.toMediaItemEntity(status)
        val newId = repository.insertMedia(entity)
        if (newId > 0L) {
            runCatching {
                val pref = com.omnitrack.app.OmniTrackApplication.instance.preferenceManager
                if (!com.omnitrack.app.data.preferences.PreferenceManager.cachedTrackerAutoBindEnabled) {
                    pref.markAllTrackersUnbound(newId)
                }
                val defCat = pref.chimanewLibrarySettings.firstOrNull()?.defaultCategoryId
                if (defCat != null && defCat > 0L) {
                    pref.setMediaCategories(newId, setOf(defCat))
                }
            }
        }
        if (coverCache != null && diskCache != null) {
            coverCache.promoteFromDiskCache(entity.coverUrl, diskCache)
        }
        if (newId > 0L) {
            onAdded(newId)
        }
    }
}

internal fun HomeViewModel.resolveHeroClearLogosImpl(entries: List<Pair<String, MediaItemEntity>>) {
    val tmdbKey = PreferenceManager.cachedTmdbApiKey
    val fanartKey = ""
    val cachedDiskLogos = PreferenceManager.cachedHeroClearLogos
    if (cachedDiskLogos.isNotEmpty()) {
        val missingFromMem = cachedDiskLogos.filterKeys { !_heroClearLogos.value.containsKey(it) }
        if (missingFromMem.isNotEmpty()) {
            _heroClearLogos.update { missingFromMem + it }
        }
    }
    val pref = PreferenceManager.cachedPreferredTitleLanguage
    val missing = entries.filter { (key, entity) ->
        val currentUrl = _heroClearLogos.value[key]
        val isUpgradableTmdb = (entity.mediaType == MediaType.MOVIE || entity.mediaType == MediaType.SHOW) &&
            pref != com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE &&
            currentUrl?.contains("image.tmdb.org", ignoreCase = true) == true
        key.isNotBlank() &&
            (!_heroClearLogos.value.containsKey(key) || isUpgradableTmdb) &&
            key !in _resolvedEmptyHeroLogoKeys.value &&
            (entity.mediaType == MediaType.MOVIE || entity.mediaType == MediaType.SHOW || entity.mediaType == MediaType.ANIME) &&
            ((entity.tmdbId ?: 0L) > 0L || (entity.anilistId ?: 0L) > 0L || !entity.imdbId.isNullOrBlank()) &&
            inFlightHeroLogos.add(key)
    }
    if (missing.isEmpty()) return
    _inFlightHeroLogoKeys.update { it + missing.map { (k, _) -> k } }
    viewModelScope.launch(Dispatchers.IO) {
        missing.forEach { (key, entity) ->
            launch {
                try {
                    val url = heroLogoSemaphore.withPermit {
                        heroEnrichmentRepository.resolveClearartFast(
                            item = entity,
                            fanartApiKey = fanartKey.takeIf { it.isNotBlank() },
                            tmdbApiKey = tmdbKey.takeIf { it.isNotBlank() }
                        )
                    }
                    if (!url.isNullOrBlank()) {
                        _heroClearLogos.update { it + (key to url) }
                        runCatching {
                            com.omnitrack.app.OmniTrackApplication.instance.preferenceManager.putHeroClearLogo(key, url)
                        }
                        if (entity.id > 0L && url != entity.clearartUrl) {
                            runCatching {
                                repository.getMediaByIdOnce(entity.id)?.let { live ->
                                    if (live.mediaType == entity.mediaType &&
                                        live.title == entity.title &&
                                        live.clearartUrl != url
                                    ) {
                                        repository.updateMedia(live.copy(clearartUrl = url))
                                    }
                                }
                            }
                        }
                    } else {
                        _resolvedEmptyHeroLogoKeys.update { it + key }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                } finally {
                    inFlightHeroLogos.remove(key)
                    _inFlightHeroLogoKeys.update { it - key }
                }
            }
        }
    }
}

/**
 * Library "Scan for New Entries" button: incremental local-book folder scan.
 * Only files not already known are parsed/linked/created; nothing is deleted or updated.
 */
internal fun HomeViewModel.scanLibraryForNewEntriesImpl() {
    viewModelScope.launch(Dispatchers.IO) {
        val app = runCatching { com.omnitrack.app.OmniTrackApplication.instance }.getOrNull() ?: return@launch
        val prefManager = app.preferenceManager
        val localSettings = runCatching { prefManager.localBooksSettings.first() }.getOrNull() ?: return@launch
        com.omnitrack.app.data.localbooks.LocalEpubScanner.startScanNewEntriesInBackground(
            context = app,
            folders = localSettings.folders,
            settings = localSettings,
            repository = repository,
            prefManager = prefManager
        )
    }
}
