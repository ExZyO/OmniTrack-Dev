package com.omnitrack.app

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.request.maxBitmapSize
import coil3.size.Size
import com.omnitrack.app.data.ai.AiQueryEngine
import com.omnitrack.app.data.cache.CoverCache
import com.omnitrack.app.data.coil.CoverCacheMapper
import com.omnitrack.app.data.db.OmniTrackDatabase
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.data.search.OmniSearchRepository
import com.omnitrack.app.data.sync.TrackerAccountVerifier
import com.omnitrack.app.data.sync.TrackerSyncEngine
import com.omnitrack.app.data.sync.TrackerTokenManager
import com.omnitrack.app.ui.theme.OmniThemeState
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class OmniTrackApplication : Application(), SingletonImageLoader.Factory {

    companion object {
        lateinit var instance: OmniTrackApplication
            private set
    }

    val database by lazy { OmniTrackDatabase.getDatabase(this) }
    val repository by lazy { MediaRepository(database.mediaDao(), database.categoryDao(), database.syncQueueDao(), database.episodeProgressDao(), database.vnRouteDao(), database.gameEntryDao(), database.bookEntryDao(), database.bookQuoteDao(), database.comicIssueDao(), database.fanficChapterDao(), database.seasonMetaDao(), database.libraryGroupDao(), database.localEpubDao(), database.readerBookmarkDao(), database.readerHighlightDao(), database.readerSessionDao(), database.readerReplaceRuleDao(), database.readerPendingPositionDao(), database.localAudiobookDao(), database.audiobookBookmarkDao()) }
    val audiobookController by lazy { com.omnitrack.app.data.audiobook.AudiobookPlayerController(this, repository, preferenceManager) }
    val coverCache by lazy { CoverCache(this) }
    val preferenceManager by lazy { PreferenceManager(this) }
    val omniSearchRepository by lazy { OmniSearchRepository() }
    val enrichmentRepository by lazy { EnrichmentRepository() }
    val aiQueryEngine by lazy { AiQueryEngine() }
    val trackerTokenManager by lazy { TrackerTokenManager(this) }
    val trackerSyncEngine by lazy { TrackerSyncEngine(repository, database.syncQueueDao(), trackerTokenManager) }

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Async on IO (~2-4ms): first screen glow is instant from persisted palettes
        com.omnitrack.app.ui.components.CoverGlowCache.warmUp(this)
        com.omnitrack.app.crash.CrashHandler.install(this)
        AppLogger.init(this)
        // Fish pre-generation recovery: pause recovered jobs before any UI/service can
        // resume them (no silent spend after process death). Main process only; the
        // :crash process must not touch the queue.
        val procName = if (android.os.Build.VERSION.SDK_INT >= 28) {
            Application.getProcessName()
        } else {
            (getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)
                ?.runningAppProcesses?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName
        }
        if (procName == packageName) {
            runCatching {
                com.omnitrack.app.data.reader.tts.FishPregenCoordinator.getInstance(this)
            }.onFailure { AppLogger.w("FishPregen", "recovery init failed: ${it.message}") }
        }
        if (BuildConfig.DEBUG) {
            com.omnitrack.app.util.DebugHealthWatchdog.install()
        }

        // Chimanew / Tachiyomi Startup Preloading: Warm up Dispatchers.Main service loader ahead of time
        kotlin.concurrent.thread(name = "MainDispatcherPreload") { Dispatchers.Main }

        com.omnitrack.app.updater.AppUpdateNotifier.createNotificationChannel(this)

        com.omnitrack.app.data.sync.GlobalSyncStatusManager.onImportCompletedCallback = {
            if (com.omnitrack.app.data.preferences.PreferenceManager.cachedPerformanceSettings.autoPreCacheLibraryCovers) {
                com.omnitrack.app.data.cache.LibraryCoverPreCacheManager.startPreCache(
                    app = this@OmniTrackApplication,
                    retryFailedOnly = false,
                    showCompletionToast = false
                )
            }
        }

        val appScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        // Launch CoverCache, Coil DiskCache, and OkHttp DiskLruCache index warmup immediately in
        // parallel so concurrent home loads never block behind first-touch DiskLruCache.initialize().
        appScope.launch {
            coverCache
            runCatching {
                val loader = coil3.SingletonImageLoader.get(this@OmniTrackApplication)
                loader.diskCache?.openSnapshot("__omnitrack_diskcache_warmup__")?.close()
            }
        }
        appScope.launch {
            runCatching {
                com.omnitrack.app.data.network.NetworkClient
                    .getClient(this@OmniTrackApplication)
                    .cache
                    ?.initialize()
            }
        }
        appScope.launch {
            // Asynchronously warm up SQLite database engine off the main thread
            database.openHelper.writableDatabase
            // High-priority UI preference caches needed immediately on Frame 1
            launch { preferenceManager.presentationSettings.collect { } }
            launch { preferenceManager.homeHeroSettings.collect { } }
            launch { preferenceManager.homeRowOrder.collect { } }
            launch { preferenceManager.homeUnifiedShelfOrder.collect { } }
            launch { preferenceManager.performanceSettings.collect { } }
            launch { preferenceManager.showHeroTitleLogos.collect { } }
            launch { preferenceManager.heroClearLogoCache.collect { } }
            launch { preferenceManager.hasCompletedOnboarding.collect { } }
            launch { preferenceManager.chimanewLibrarySettings.collect { } }
            launch { preferenceManager.audiobookSettings.collect { } }
            // Hydrate tracker safety gates immediately so early startup/reconnect code sees real values
            launch { preferenceManager.unboundTrackerKeys.collect { } }
            launch { preferenceManager.trackerAutoBindEnabled.collect { } }
            launch { preferenceManager.trackerAutoPullEnabled.collect { } }
            launch { preferenceManager.trackerAutoPushEnabled.collect { } }

            // Defer secondary settings & API-key DataStore collectors past first drawn frame
            // to eliminate 40+ concurrent startup coroutine fan-outs during initial composition.
            delay(500L)
            runCatching { trackerTokenManager.migrateLegacyTokensToKeystore() }

            launch { preferenceManager.customTraktClientId.collect { TrackerAccountVerifier.customTraktClientId = it } }
            launch { preferenceManager.customTraktClientSecret.collect { TrackerAccountVerifier.customTraktClientSecret = it } }
            launch { preferenceManager.customMalClientId.collect { TrackerAccountVerifier.customMalClientId = it } }
            launch { preferenceManager.customSimklClientId.collect { TrackerAccountVerifier.customSimklClientId = it } }
            launch { preferenceManager.customSimklClientSecret.collect { TrackerAccountVerifier.customSimklClientSecret = it } }
            launch { preferenceManager.customMdblistClientId.collect { TrackerAccountVerifier.customMdblistClientId = it } }
            launch { preferenceManager.preferredTitleLanguage.collect { } }
            launch { preferenceManager.anilistEnglishSynonymFallback.collect { } }
            launch { preferenceManager.categoryAssignments.collect { } }
            launch { preferenceManager.promptCategoriesOnAdd.collect { } }
            launch { preferenceManager.promptGroupOnAdd.collect { } }
            launch { preferenceManager.hasAcceptedDantotsuRules.collect { } }
            launch { preferenceManager.vnSpoilerLevel.collect { PreferenceManager.cachedVnSpoilerLevel = it } }
            launch { preferenceManager.vnNsfwFilterMode.collect { PreferenceManager.cachedVnNsfwFilterMode = it } }
            launch { preferenceManager.fanficNsfwFilterMode.collect { PreferenceManager.cachedFanficNsfwFilterMode = it } }
            launch { preferenceManager.tmdbApiKey.collect { PreferenceManager.cachedTmdbApiKey = it } }
            launch { preferenceManager.mdblistApiKey.collect { PreferenceManager.cachedMdblistApiKey = it } }
            launch { preferenceManager.mdblistTrackerEnabled.collect { PreferenceManager.cachedMdblistTrackerEnabled = it } }
            launch { preferenceManager.omdbApiKey.collect { PreferenceManager.cachedOmdbApiKey = it } }
            launch { preferenceManager.klipyApiKey.collect { PreferenceManager.cachedKlipyApiKey = it } }
            launch { preferenceManager.steamGridDbApiKey.collect { PreferenceManager.cachedSteamGridDbApiKey = it } }
            launch { preferenceManager.igdbClientId.collect { PreferenceManager.cachedIgdbClientId = it } }
            launch { preferenceManager.igdbClientSecret.collect { PreferenceManager.cachedIgdbClientSecret = it } }
            launch { preferenceManager.comicVineApiKey.collect { PreferenceManager.cachedComicVineApiKey = it } }
            launch { preferenceManager.metronUsername.collect { PreferenceManager.cachedMetronUsername = it } }
            launch { preferenceManager.metronPassword.collect { PreferenceManager.cachedMetronPassword = it } }
            launch { preferenceManager.perTabLibraryFilters.collect { } }
            launch { preferenceManager.hideUnratedPosterRatings.collect { } }
            launch { preferenceManager.hideUserPosterRatings.collect { } }
            launch { preferenceManager.readerThemeSettings.collect { } }
            launch { preferenceManager.deletedReaderAnnotationKeys.collect { } }
            launch { preferenceManager.pinnedSubfolderGroups.collect { } }
            launch { preferenceManager.manualTotalProgressIds.collect { } }
            launch { preferenceManager.mediaCategoryPrefs.collect { } }
            launch { preferenceManager.localBooksSettings.collect { } }
            launch {
                preferenceManager.noCoverEpubSentinels.collect { entries ->
                    com.omnitrack.app.data.reader.NativeEpubParser.hydrateNoCoverSentinels(entries)
                }
            }
            launch {
                kotlinx.coroutines.delay(3_000L)
                runCatching {
                    com.omnitrack.app.data.localbooks.LocalEpubScanner.upgradeLegacyEpubCoversIfNeeded(
                        this@OmniTrackApplication,
                        repository
                    )
                }
            }
            launch {
                kotlinx.coroutines.delay(3_500L)
                runCatching {
                    com.omnitrack.app.data.reader.LocalBookTreeScanner.healMissingLocalBookCovers(
                        this@OmniTrackApplication,
                        repository
                    )
                }
            }
            launch { preferenceManager.groupGlobalDefaults.collect { } }
            launch { preferenceManager.perGroupViewSettings.collect { } }
            launch { preferenceManager.watchProviderRegion.collect { } }
            launch {
                preferenceManager.releaseAlertSettings.collect { alertCfg ->
                    com.omnitrack.app.data.alerts.ReleaseAlertScheduler.syncSchedule(
                        this@OmniTrackApplication,
                        alertCfg.enabled
                    )
                }
            }
            launch {
                trackerTokenManager.tokens.collect { tok ->
                    TrackerTokenManager.cachedHardcoverToken = tok.hardcoverToken.orEmpty()
                    PreferenceManager.cachedMdblistAccessToken = tok.mdblistToken.orEmpty()
                }
            }
            launch {
                preferenceManager.themeSettings.collect { themeCfg ->
                    withContext(Dispatchers.Main.immediate) {
                        OmniThemeState.apply(themeCfg)
                    }
                }
            }
        }

        // Automatically drain queued offline tracker updates whenever network connectivity returns
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null) {
                var reconnectDrainJob: Job? = null
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        reconnectDrainJob?.cancel()
                        reconnectDrainJob = appScope.launch {
                            delay(2_500L)
                            runCatching {
                                if (PreferenceManager.cachedTrackerAutoPushEnabled &&
                                    database.syncQueueDao().getPendingTasksSnapshot().isNotEmpty()
                                ) {
                                    trackerSyncEngine.drainQueue()
                                }
                            }
                        }
                    }
                })
            }
        }

        AppLogger.i("Application", "OmniTrack launched successfully.")
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (BuildConfig.DEBUG && level >= TRIM_MEMORY_UI_HIDDEN) {
            com.omnitrack.app.util.DebugHealthWatchdog.onAppBackgrounded()
        }
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            runCatching { com.omnitrack.app.data.reader.NativeEpubParser.clearMemoryCache() }
        }
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            runCatching { SingletonImageLoader.get(this).memoryCache?.clear() }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        // Share OkHttp connection pool & dispatcher with NetworkClient, but disable OkHttp's
        // duplicate HTTP disk cache for images since Coil's own DiskCache + CoverCache handle caching.
        val sharedClient = com.omnitrack.app.data.network.NetworkClient.getClient(this)
            .newBuilder()
            .cache(null)
            .build()

        return ImageLoader.Builder(context)
            .apply {
                if (BuildConfig.DEBUG) {
                    eventListenerFactory(com.omnitrack.app.util.DebugHealthWatchdog.createCoilEventListenerFactory())
                }
            }
            .components {
                add(CoverCacheMapper(coverCache))
                add(OkHttpNetworkFetcherFactory(callFactory = { sharedClient }))
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    add(coil3.gif.AnimatedImageDecoder.Factory())
                } else {
                    add(coil3.gif.GifDecoder.Factory())
                }
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.22)
                    .build()
            }
            .diskCache {
                val limitMb = com.omnitrack.app.data.preferences.PreferenceManager.getImageDiskCacheLimitMbSync(this)
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_cache"))
                    .maxSizeBytes(limitMb.toLong() * 1024L * 1024L)
                    .build()
            }
            .crossfade(false)
            .allowHardware(true)
            .maxBitmapSize(Size(1600, 1600))
            .fetcherCoroutineContext(Dispatchers.IO.limitedParallelism(8))
            .decoderCoroutineContext(Dispatchers.IO.limitedParallelism(3))
            .build()
    }
}
