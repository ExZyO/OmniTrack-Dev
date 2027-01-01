package com.omnitrack.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import android.widget.Toast
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.omnitrack.app.data.model.extractFirstFanficUrl
import com.omnitrack.app.data.preferences.PerformanceSettings
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.sync.TrackerAccountVerifier
import com.omnitrack.app.util.AppLogger
import com.omnitrack.app.ui.components.LocalPerformanceSettings
import com.omnitrack.app.ui.navigation.OmniTrackNavigation
import com.omnitrack.app.ui.navigation.Routes
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OmniThemeSettings
import com.omnitrack.app.ui.theme.OmniThemeState
import com.omnitrack.app.ui.theme.OmniTrackTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

object SharedFanficUrlBus {
    private val _pendingUrl = MutableStateFlow<String?>(null)
    val pendingUrl: StateFlow<String?> = _pendingUrl.asStateFlow()

    fun emit(url: String) {
        if (url.isNotBlank()) {
            _pendingUrl.value = url
        }
    }

    fun consume() {
        _pendingUrl.value = null
    }
}

// FragmentActivity (not ComponentActivity) so the Readium beta reader can host
// EpubNavigatorFragment via supportFragmentManager. setContent works unchanged.
class MainActivity : FragmentActivity() {
    private val startDestinationState = mutableStateOf<String?>(null)
    private val showTtsCacheManagerState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Process-death guard for the Readium beta reader: EpubNavigatorFragment
        // has no no-arg constructor, so fragment restoration after process death
        // would crash. Return a plain dummy Fragment for it; the spike screen
        // removes the dummy by tag and adds a real navigator once the
        // Publication is reopened. Must be set before super.onCreate().
        supportFragmentManager.fragmentFactory =
            com.omnitrack.app.data.reader.ReadiumEpubEngine.createDummyNavigatorFactory()
        // OS splash (real logo on black) hands off instantaneously to OmniStartupSplashOverlay on frame 0.
        val splashScreen = installSplashScreen()
        splashScreen.setOnExitAnimationListener { splashProvider ->
            splashProvider.remove()
        }
        super.onCreate(savedInstanceState)
        // Immediately detach any process-death-restored dummy Readium fragments BEFORE
        // Activity.onStart() runs performActivityCreated() on their restored child fragments,
        // preventing IllegalStateException("Fragment omnitrack_readium_canvas_navigator does not have a view").
        if (savedInstanceState != null) {
            listOf(
                "omnitrack_readium_canvas_navigator",
                "omnitrack_readium_spike_navigator"
            ).forEach { tag ->
                supportFragmentManager.findFragmentByTag(tag)?.let { orphan ->
                    runCatching {
                        supportFragmentManager.beginTransaction()
                            .remove(orphan)
                            .commitNowAllowingStateLoss()
                    }
                }
            }
        }
        enableEdgeToEdge()

        val app = application as OmniTrackApplication
        handleAuthDeepLink(intent?.data, app)
        handleShareIntent(intent)
        handlePregenIntent(intent)

        setContent {
            val themeSettings by app.preferenceManager.themeSettings.collectAsState(initial = PreferenceManager.cachedThemeSettings)
            val perfSettings by app.preferenceManager.performanceSettings.collectAsState(initial = PreferenceManager.cachedPerformanceSettings)
            val localBooksSettings by app.preferenceManager.localBooksSettings.collectAsState(
                initial = com.omnitrack.app.data.preferences.LocalBooksSettings()
            )
            val activeSyncTasks by com.omnitrack.app.data.sync.GlobalSyncStatusManager.activeTasks.collectAsState()
            val visibleSyncTasks = if (localBooksSettings.hideSyncLoadingBanner) {
                activeSyncTasks.filter { it.isError }
            } else {
                activeSyncTasks
            }
            val latestSyncTask = visibleSyncTasks.lastOrNull()
            var allowSyncBannerVisible by remember { mutableStateOf(false) }
            LaunchedEffect(latestSyncTask != null, latestSyncTask?.isError) {
                when {
                    latestSyncTask == null -> allowSyncBannerVisible = false
                    latestSyncTask.isError -> allowSyncBannerVisible = true
                    !allowSyncBannerVisible -> {
                        kotlinx.coroutines.delay(750L)
                        allowSyncBannerVisible = true
                    }
                }
            }
            val showSyncBanner = latestSyncTask != null && (latestSyncTask.isError || allowSyncBannerVisible)
            val hasLightSyncBanner = showSyncBanner && latestSyncTask?.isError == false
            val resolvedStart by startDestinationState
            LaunchedEffect(themeSettings) {
                OmniThemeState.apply(themeSettings)
            }
            LaunchedEffect(hasLightSyncBanner) {
                val darkNav = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                val statusStyle = if (hasLightSyncBanner) {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK)
                } else {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = statusStyle, navigationBarStyle = darkNav)
            }
            val hideUnratedPosterRatings by app.preferenceManager.hideUnratedPosterRatings.collectAsState(
                initial = PreferenceManager.cachedHideUnratedPosterRatings
            )
            val hideUserPosterRatings by app.preferenceManager.hideUserPosterRatings.collectAsState(
                initial = PreferenceManager.cachedHideUserPosterRatings
            )
            val audiobookSettings by app.preferenceManager.audiobookSettings.collectAsState(
                initial = PreferenceManager.cachedAudiobookSettings
            )
            val homeHeroSettings by app.preferenceManager.homeHeroSettings.collectAsState(
                initial = PreferenceManager.cachedHomeHeroSettings
            )
            val audiobookLinkedMediaIds by remember {
                app.repository.observeAudiobookLinkedMediaIds()
            }.collectAsState(initial = emptySet())
            val showGlobalAudiobookPlayer by app.audiobookController.showGlobalFullPlayer.collectAsState()
            OmniTrackTheme {
                CompositionLocalProvider(
                    LocalPerformanceSettings provides perfSettings,
                    com.omnitrack.app.ui.components.LocalHideUnratedPosterRatings provides hideUnratedPosterRatings,
                    com.omnitrack.app.ui.components.LocalHideUserPosterRatings provides hideUserPosterRatings,
                    com.omnitrack.app.ui.components.LocalAudiobookLinkedMediaIds provides audiobookLinkedMediaIds,
                    com.omnitrack.app.ui.components.LocalShowAudiobookCoverBadge provides audiobookSettings.showCoverAudioBadge,
                    com.omnitrack.app.ui.components.LocalHomeShelfPosterWidthDp provides homeHeroSettings.shelfPosterWidthDp.dp
                ) {
                    val startDest = resolvedStart
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (startDest == null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(AmoledBlack)
                            )
                        } else {
                            val navController = rememberNavController()
                            val navBackStackEntry by navController.currentBackStackEntryAsState()
                            val currentNavRoute = navBackStackEntry?.destination?.route.orEmpty()
                            val globalAudioState by app.audiobookController.uiState.collectAsState()
                            val showSecondaryRouteAudioBar = globalAudioState.hasActiveBook &&
                                currentNavRoute.isNotBlank() &&
                                currentNavRoute != Routes.HOME &&
                                currentNavRoute != Routes.ONBOARDING &&
                                !currentNavRoute.startsWith("reader")
                            var prevLoggedRoute by remember { mutableStateOf("") }
                            LaunchedEffect(currentNavRoute, showSecondaryRouteAudioBar) {
                                if (currentNavRoute.isNotBlank() && currentNavRoute != prevLoggedRoute) {
                                    com.omnitrack.app.util.DebugBreadcrumbLog.record(
                                        category = "NAV",
                                        screen = currentNavRoute.substringBefore('?').substringBefore('/'),
                                        action = "route_change",
                                        before = prevLoggedRoute.substringBefore('?').substringBefore('/'),
                                        after = currentNavRoute.substringBefore('?').substringBefore('/'),
                                        detail = "audioDock=$showSecondaryRouteAudioBar"
                                    )
                                    prevLoggedRoute = currentNavRoute
                                }
                            }
                            Box(modifier = Modifier.fillMaxSize().background(AmoledBlack)) {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    com.omnitrack.app.ui.components.GlobalSyncBanner(
                                        activeTasks = visibleSyncTasks,
                                        visibleOverride = showSyncBanner,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .then(
                                                if (showSyncBanner) Modifier.consumeWindowInsets(WindowInsets.statusBars)
                                                else Modifier
                                            )
                                            .then(
                                                if (showSecondaryRouteAudioBar) Modifier.consumeWindowInsets(WindowInsets.navigationBars)
                                                else Modifier
                                            )
                                    ) {
                                        OmniTrackNavigation(
                                            navController = navController,
                                            repository = app.repository,
                                            startDestination = startDest
                                        )
                                    }
                                    if (showSecondaryRouteAudioBar) {
                                        val hasLinkedBookTarget = !globalAudioState.epubUri.isNullOrBlank() ||
                                            (globalAudioState.mediaId ?: 0L) > 0L
                                        com.omnitrack.app.ui.screens.audiobook.AudiobookGlobalMiniBar(
                                            state = globalAudioState,
                                            settings = audiobookSettings,
                                            onTogglePlayPause = { app.audiobookController.togglePlayPause() },
                                            onSkipBack = { app.audiobookController.skipBack() },
                                            onPrevChapter = { app.audiobookController.previousChapter() },
                                            onNextChapter = { app.audiobookController.nextChapter() },
                                            onOpenFullPlayer = { app.audiobookController.openGlobalFullPlayer() },
                                            onOpenEbook = if (hasLinkedBookTarget) {
                                                {
                                                    val directUri = globalAudioState.epubUri?.takeIf { it.isNotBlank() }
                                                    val mId = globalAudioState.mediaId ?: -1L
                                                    if (directUri != null) {
                                                        navController.navigate(Routes.reader(directUri, mId)) { launchSingleTop = true }
                                                    } else if (mId > 0L) {
                                                        navController.navigate(Routes.detail(mId)) { launchSingleTop = true }
                                                    }
                                                }
                                            } else null,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .navigationBarsPadding()
                                        )
                                    }
                                }
                                com.omnitrack.app.ui.screens.audiobook.AudiobookGlobalFullPlayerOverlay(
                                    visible = showGlobalAudiobookPlayer,
                                    onDismiss = { app.audiobookController.dismissGlobalFullPlayer() },
                                    onOpenEbook = { epubUri, targetMediaId ->
                                        val curRoute = navController.currentDestination?.route.orEmpty()
                                        if (!curRoute.startsWith("reader")) {
                                            navController.navigate(
                                                com.omnitrack.app.ui.navigation.Routes.reader(epubUri, targetMediaId)
                                            ) { launchSingleTop = true }
                                        }
                                    },
                                    onOpenMediaDetails = { targetMediaId ->
                                        navController.navigate(
                                            com.omnitrack.app.ui.navigation.Routes.detail(targetMediaId)
                                        ) { launchSingleTop = true }
                                    }
                                )
                            }
                        }
                        if (showTtsCacheManagerState.value) {
                            com.omnitrack.app.ui.screens.reader.ReaderTtsCacheManagerDialog(
                                onDismiss = { showTtsCacheManagerState.value = false }
                            )
                        }
                        com.omnitrack.app.ui.components.OmniStartupSplashOverlay(
                            homeReady = startDest != null,
                            splashAccentHex = themeSettings.splashAccentHex
                        )
                    }
                }
            }
        }

        // Fast non-blocking startup: resolve start route without waiting on image decodes,
        // 7 DataStore flows, or a 550ms OnPreDrawListener black-screen gate.
        lifecycleScope.launch(Dispatchers.IO) {
            val fastPrefs = applicationContext.getSharedPreferences("omnitrack_boot_fast", MODE_PRIVATE)
            val fastOnboarded = fastPrefs.getBoolean("onboarded", false)
            if (fastOnboarded && startDestinationState.value == null) {
                withContext(Dispatchers.Main.immediate) {
                    if (startDestinationState.value == null) {
                        startDestinationState.value = Routes.HOME
                    }
                }
            }

            // Warm cover glow palettes, custom reader fonts, and last hero snapshot in parallel
            launch { runCatching { com.omnitrack.app.ui.components.CoverGlowCache.awaitHydrated(applicationContext) } }
            launch {
                runCatching {
                    val readerTheme = app.preferenceManager.readerThemeSettings.firstOrNull()
                    com.omnitrack.app.data.reader.CustomFontFolderLoader.loadCustomFontsFromFolder(
                        applicationContext,
                        readerTheme?.customFontFolderUri,
                        readerTheme?.hiddenCustomFontFamilies.orEmpty()
                    )
                }
            }
            launch {
                runCatching {
                    val (heroBanner, heroLogo) = app.preferenceManager.loadLastHeroSnapshot()
                    val useHardware = PreferenceManager.cachedPerformanceSettings.hardwareBitmaps
                    val loader = coil3.SingletonImageLoader.get(applicationContext)
                    val (targetW, targetH) = com.omnitrack.app.ui.components.computeHeroBannerBoundsPx(applicationContext)
                    if (heroBanner.isNotBlank()) {
                        val model = com.omnitrack.app.data.artwork.ArtworkModelResolver.toHeroBackdropModel(heroBanner) ?: heroBanner
                        loader.enqueue(
                            com.omnitrack.app.ui.components.buildBoundedArtworkRequest(
                                context = applicationContext,
                                model = model,
                                widthPx = targetW,
                                heightPx = targetH,
                                scale = coil3.size.Scale.FILL,
                                allowHardware = useHardware,
                                crossfade = false,
                                memoryCacheKey = "hero_slide_0:$heroBanner"
                            )
                        )
                        com.omnitrack.app.ui.components.prefetchBackdropFocus(applicationContext, model, heroBanner)
                    }
                    if (heroLogo.isNotBlank()) {
                        val logoW = 720
                        val logoH = (58f * resources.displayMetrics.density + 0.5f).toInt().coerceIn(120, 360)
                        loader.enqueue(
                            com.omnitrack.app.ui.components.buildBoundedArtworkRequest(
                                context = applicationContext,
                                model = heroLogo,
                                widthPx = logoW,
                                heightPx = logoH,
                                scale = coil3.size.Scale.FIT,
                                allowHardware = useHardware,
                                crossfade = false,
                                memoryCacheKey = "hero_logo_0:$heroLogo"
                            )
                        )
                    }
                }
            }

            // Confirm onboarding status & hydrate startup summaries quietly off the main thread
            var computedStart = Routes.HOME
            runCatching {
                val completed = app.preferenceManager.hasCompletedOnboarding.firstOrNull() ?: fastOnboarded
                val summaries = app.repository.getAllMediaSummaries().firstOrNull().orEmpty()
                val isExisting = completed || summaries.isNotEmpty()
                app.preferenceManager.ensureDefaultThemeInitialized(isExistingInstall = isExisting)
                if (summaries.isNotEmpty()) {
                    PreferenceManager.cachedStartupSummaries = summaries
                }
                if (isExisting) {
                    if (!fastOnboarded) fastPrefs.edit().putBoolean("onboarded", true).apply()
                    if (!completed) app.preferenceManager.setHasCompletedOnboarding(true)
                    computedStart = Routes.HOME
                } else {
                    computedStart = Routes.ONBOARDING
                }
            }
            if (startDestinationState.value == null) {
                withContext(Dispatchers.Main.immediate) {
                    if (startDestinationState.value == null) {
                        startDestinationState.value = computedStart
                    }
                }
            }

            // Quietly pre-cache any missing library covers 6 seconds after cold start (instant <3ms
            // no-op when already cached; respects user's Auto-Cache Library Covers toggle).
            kotlinx.coroutines.delay(6_000L)
            val perfPrefs = runCatching { app.preferenceManager.performanceSettings.firstOrNull() }.getOrNull()
                ?: PreferenceManager.cachedPerformanceSettings
            if (perfPrefs.autoPreCacheLibraryCovers) {
                com.omnitrack.app.data.cache.LibraryCoverPreCacheManager.startPreCache(
                    app = app,
                    retryFailedOnly = false,
                    showCompletionToast = false
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val app = application as OmniTrackApplication
        handleAuthDeepLink(intent.data, app)
        handleShareIntent(intent)
        handlePregenIntent(intent)
    }

    private fun handlePregenIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(
                com.omnitrack.app.data.reader.tts.FishPregenNotifications.EXTRA_OPEN_TTS_CACHE_MANAGER,
                false
            ) == true
        ) {
            intent.removeExtra(
                com.omnitrack.app.data.reader.tts.FishPregenNotifications.EXTRA_OPEN_TTS_CACHE_MANAGER
            )
            showTtsCacheManagerState.value = true
        }
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val mime = intent.type?.lowercase() ?: return
        if (!mime.startsWith("text/")) return
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val url = extractFirstFanficUrl(sharedText) ?: return
        SharedFanficUrlBus.emit(url)
    }

    private fun handleAuthDeepLink(data: Uri?, app: OmniTrackApplication) {
        if (data == null) return
        val scheme = data.scheme?.lowercase() ?: return
        val normalizedService = com.omnitrack.app.data.sync.OAuthCallbackPolicy.resolveService(
            scheme = scheme,
            host = data.host,
            firstPathSegment = data.pathSegments.firstOrNull()
        ) ?: return
        val service = normalizedService
        val tokenManager = app.trackerTokenManager
        val effectiveRedirectUri = "omnitrack://auth/$normalizedService"

        var token: String? = null
        var fragmentRefresh: String? = null
        var fragmentState: String? = null
        val fragment = data.fragment
        if (!fragment.isNullOrBlank()) {
            val params = fragment.split("&").associate {
                val parts = it.split("=", limit = 2)
                if (parts.size == 2) parts[0] to Uri.decode(parts[1]) else parts[0] to ""
            }
            token = params["access_token"]
            fragmentRefresh = params["refresh_token"]
            fragmentState = params["state"]
        }

        val code = data.getQueryParameter("code")
        val oauthState = fragmentState?.takeIf { it.isNotBlank() } ?: data.getQueryParameter("state")
        val tmdbRequestToken = data.getQueryParameter("request_token")
        val tmdbApproved = data.getQueryParameter("approved")
        val queryRefresh = data.getQueryParameter("refresh_token")
        if (token == null && code == null) {
            token = data.getQueryParameter("access_token")
        }

        lifecycleScope.launch(Dispatchers.IO) {
            // TMDb v3 User Session callback (omnitrack://auth/tmdb?request_token=...&approved=true)
            if (service == "tmdb" && !tmdbRequestToken.isNullOrBlank()) {
                if (tmdbApproved == "false") {
                    tokenManager.savePendingTmdbRequestToken(null)
                    launch(Dispatchers.Main) {
                        Toast.makeText(this@MainActivity, "TMDb authorization declined", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }
                val currentTokens = tokenManager.tokens.firstOrNull()
                val apiKeyOrBearer = currentTokens?.tmdbToken?.takeIf { it.isNotBlank() }
                    ?: PreferenceManager.cachedTmdbApiKey.takeIf { it.isNotBlank() }
                val effectiveReqTok = tmdbRequestToken.ifBlank { tokenManager.getPendingTmdbRequestToken().orEmpty() }
                if (!apiKeyOrBearer.isNullOrBlank() && effectiveReqTok.isNotBlank()) {
                    val sessionPair = TrackerAccountVerifier.exchangeTmdbSession(apiKeyOrBearer, effectiveReqTok)
                    tokenManager.savePendingTmdbRequestToken(null)
                    if (sessionPair != null) {
                        tokenManager.saveTmdbSession(sessionPair.first, sessionPair.second?.toString())
                        launch(Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "TMDb write sync activated!", Toast.LENGTH_SHORT).show()
                        }
                        return@launch
                    }
                }
                launch(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Failed to activate TMDb session", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }

            // Service-bound fail-closed OAuth2 CSRF verification for ALL credential callbacks
            // (both authorization-code exchanges and token-only implicit redirects like AniList).
            val hasCredentialPayload = !code.isNullOrBlank() || !token.isNullOrBlank()
            if (hasCredentialPayload && service in com.omnitrack.app.data.sync.OAuthCallbackPolicy.STATE_REQUIRED_SERVICES) {
                val expectedState = TrackerAccountVerifier.pendingOAuthState?.takeIf { it.isNotBlank() }
                    ?: tokenManager.getOAuthState()
                TrackerAccountVerifier.pendingOAuthState = null
                tokenManager.saveOAuthState(null)
                if (!com.omnitrack.app.data.sync.OAuthCallbackPolicy.isValidBoundOAuthState(expectedState, service, oauthState)) {
                    AppLogger.w("OAuth", "Rejected callback for $service: missing, mismatched, or cross-service state")
                    launch(Dispatchers.Main) {
                        Toast.makeText(this@MainActivity, "OAuth verification failed — please sign in again", Toast.LENGTH_LONG).show()
                    }
                    return@launch
                }
            }

            val client = OkHttpClient.Builder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .writeTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            var finalAccessToken: String? = token
            var finalRefreshToken: String? = fragmentRefresh ?: queryRefresh

            if (finalAccessToken.isNullOrBlank() && !code.isNullOrBlank()) {
                when (service) {
                    "simkl" -> {
                        try {
                            val simklSecret = TrackerAccountVerifier.SIMKL_CLIENT_SECRET
                            val payload = buildJsonObject {
                                put("code", code)
                                put("client_id", TrackerAccountVerifier.SIMKL_CLIENT_ID)
                                if (simklSecret.isNotBlank()) {
                                    put("client_secret", simklSecret)
                                }
                                put("redirect_uri", effectiveRedirectUri)
                                put("grant_type", "authorization_code")
                            }.toString()
                            val req = Request.Builder()
                                .url("https://api.simkl.com/oauth/token")
                                .post(payload.toRequestBody("application/json".toMediaType()))
                                .build()
                            client.newCall(req).execute().use { resp ->
                                if (resp.isSuccessful) {
                                    val body = resp.body?.string().orEmpty()
                                    val parsed = Json { ignoreUnknownKeys = true }.parseToJsonElement(body).jsonObject
                                    finalAccessToken = parsed["access_token"]?.jsonPrimitive?.contentOrNull
                                    finalRefreshToken = parsed["refresh_token"]?.jsonPrimitive?.contentOrNull ?: finalRefreshToken
                                }
                            }
                        } catch (_: Exception) {}
                    }
                    "bangumi", "bgm" -> {
                        try {
                            val form = FormBody.Builder()
                                .add("grant_type", "authorization_code")
                                .add("client_id", TrackerAccountVerifier.BANGUMI_CLIENT_ID)
                                .add("client_secret", TrackerAccountVerifier.BANGUMI_CLIENT_SECRET)
                                .add("code", code)
                                .add("redirect_uri", "omnitrack://auth/bangumi")
                                .build()
                            val req = Request.Builder()
                                .url("https://bgm.tv/oauth/access_token")
                                .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                                .post(form)
                                .build()
                            client.newCall(req).execute().use { resp ->
                                if (resp.isSuccessful) {
                                    val body = resp.body?.string().orEmpty()
                                    val parsed = Json { ignoreUnknownKeys = true }.parseToJsonElement(body).jsonObject
                                    finalAccessToken = parsed["access_token"]?.jsonPrimitive?.contentOrNull
                                    finalRefreshToken = parsed["refresh_token"]?.jsonPrimitive?.contentOrNull ?: finalRefreshToken
                                }
                            }
                        } catch (_: Exception) {}
                    }
                    "comick" -> {
                        try {
                            val verifier = TrackerAccountVerifier.pendingComickVerifier?.takeIf { it.isNotBlank() }
                                ?: tokenManager.getComickVerifier().orEmpty()
                            val form = FormBody.Builder()
                                .add("grant_type", "authorization_code")
                                .add("client_id", TrackerAccountVerifier.COMICK_CLIENT_ID)
                                .add("code", code)
                                .add("redirect_uri", if (scheme == "app.mihon") "app.mihon://comick-auth" else TrackerAccountVerifier.COMICK_REDIRECT_URI)
                                .add("code_verifier", verifier)
                                .add("resource", "https://api.comick.dev/integrations/v1")
                                .build()
                            val req = Request.Builder()
                                .url("https://comick.dev/api/auth/oauth2/token")
                                .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                                .post(form)
                                .build()
                            client.newCall(req).execute().use { resp ->
                                if (resp.isSuccessful) {
                                    val body = resp.body?.string().orEmpty()
                                    val parsed = Json { ignoreUnknownKeys = true }.parseToJsonElement(body).jsonObject
                                    finalAccessToken = parsed["access_token"]?.jsonPrimitive?.contentOrNull
                                    finalRefreshToken = parsed["refresh_token"]?.jsonPrimitive?.contentOrNull ?: finalRefreshToken
                                }
                            }
                        } catch (_: Exception) {}
                    }
                    "mal", "myanimelist" -> {
                        try {
                            val pref = (application as OmniTrackApplication).preferenceManager
                            val customMal = pref.customMalClientId.firstOrNull()?.takeIf { it.isNotBlank() }
                            val effectiveClientId = customMal ?: TrackerAccountVerifier.MAL_CLIENT_ID
                            val verifier = TrackerAccountVerifier.pendingMalVerifier?.takeIf { it.isNotBlank() }
                                ?: tokenManager.getMalVerifier().orEmpty()
                            val malRedirectUri = "omnitrack://auth/mal"

                            AppLogger.i("OAuth", "Exchanging MAL auth code (redirect=$malRedirectUri)")

                            val form = FormBody.Builder()
                                .add("grant_type", "authorization_code")
                                .add("client_id", effectiveClientId)
                                .add("code", code)
                                .add("code_verifier", verifier)
                                .add("redirect_uri", malRedirectUri)
                                .build()

                            val req = Request.Builder()
                                .url("https://myanimelist.net/v1/oauth2/token")
                                .header("User-Agent", "ExZyO/OmniTrack/1.0 (Android)")
                                .post(form)
                                .build()

                            client.newCall(req).execute().use { resp ->
                                val body = resp.body?.string().orEmpty()
                                AppLogger.i("OAuth", "MAL token exchange HTTP ${resp.code}")
                                if (resp.isSuccessful) {
                                    val parsed = Json { ignoreUnknownKeys = true }.parseToJsonElement(body).jsonObject
                                    finalAccessToken = parsed["access_token"]?.jsonPrimitive?.contentOrNull
                                    finalRefreshToken = parsed["refresh_token"]?.jsonPrimitive?.contentOrNull ?: finalRefreshToken
                                } else {
                                    AppLogger.w("OAuth", "MAL token exchange failed with HTTP ${resp.code}")
                                }
                            }
                        } catch (e: Exception) {
                            AppLogger.e("OAuth", "Exception during MAL token exchange", e)
                        }
                    }
                    "trakt" -> {
                        try {
                            val pref = (application as OmniTrackApplication).preferenceManager
                            val customTrakt = pref.customTraktClientId.firstOrNull()?.takeIf { it.isNotBlank() }
                            val customSecret = pref.customTraktClientSecret.firstOrNull()?.takeIf { it.isNotBlank() }
                            val effectiveClientId = customTrakt ?: TrackerAccountVerifier.TRAKT_CLIENT_ID
                            val effectiveSecret = customSecret ?: TrackerAccountVerifier.TRAKT_CLIENT_SECRET
                            val verifier = TrackerAccountVerifier.pendingTraktVerifier?.takeIf { it.isNotBlank() }
                                ?: tokenManager.getTraktVerifier().orEmpty()
                            val payload = buildJsonObject {
                                put("code", code)
                                put("client_id", effectiveClientId)
                                if (effectiveSecret.isNotBlank()) {
                                    put("client_secret", effectiveSecret)
                                }
                                if (verifier.isNotBlank()) {
                                    put("code_verifier", verifier)
                                }
                                put("redirect_uri", effectiveRedirectUri)
                                put("grant_type", "authorization_code")
                            }.toString()
                            val req = Request.Builder()
                                .url("https://api.trakt.tv/oauth/token")
                                .post(payload.toRequestBody("application/json".toMediaType()))
                                .build()
                            client.newCall(req).execute().use { resp ->
                                val body = resp.body?.string().orEmpty()
                                if (resp.isSuccessful) {
                                    val parsed = Json { ignoreUnknownKeys = true }.parseToJsonElement(body) as? JsonObject
                                    finalAccessToken = (parsed?.get("access_token") as? JsonPrimitive)
                                        ?.takeIf { it !is JsonNull }
                                        ?.contentOrNull
                                    finalRefreshToken = (parsed?.get("refresh_token") as? JsonPrimitive)
                                        ?.takeIf { it !is JsonNull }
                                        ?.contentOrNull
                                        ?: finalRefreshToken
                                } else {
                                    AppLogger.w("OAuth", "Trakt token exchange failed: HTTP ${resp.code}")
                                }
                            }
                            TrackerAccountVerifier.pendingTraktVerifier = null
                            tokenManager.saveTraktVerifier(null)
                        } catch (_: Exception) {}
                    }
                    "mdblist" -> {
                        try {
                            val effectiveClientId = TrackerAccountVerifier.MDBLIST_CLIENT_ID.trim()
                            val verifier = TrackerAccountVerifier.pendingMdblistVerifier?.takeIf { it.isNotBlank() }
                                ?: tokenManager.getMdblistVerifier().orEmpty()
                            val form = FormBody.Builder()
                                .add("grant_type", "authorization_code")
                                .add("client_id", effectiveClientId)
                                .add("code", code)
                                .add("redirect_uri", "omnitrack://auth/mdblist")
                                .add("code_verifier", verifier)
                                .build()
                            val req = Request.Builder()
                                .url("https://api.mdblist.com/oauth/token/")
                                .header("Accept", "application/json")
                                .header("User-Agent", "OmniTrack/1.0 (Android)")
                                .post(form)
                                .build()
                            client.newCall(req).execute().use { resp ->
                                val body = resp.body?.string().orEmpty()
                                if (resp.isSuccessful) {
                                    val parsed = Json { ignoreUnknownKeys = true }.parseToJsonElement(body) as? JsonObject
                                    finalAccessToken = (parsed?.get("access_token") as? JsonPrimitive)
                                        ?.takeIf { it !is JsonNull }
                                        ?.contentOrNull
                                    finalRefreshToken = (parsed?.get("refresh_token") as? JsonPrimitive)
                                        ?.takeIf { it !is JsonNull }
                                        ?.contentOrNull
                                        ?: finalRefreshToken
                                } else {
                                    AppLogger.w("OAuth", "MDBList token exchange failed: HTTP ${resp.code} body=${body.take(200)}")
                                }
                            }
                        } catch (e: Exception) {
                            AppLogger.e("OAuth", "Exception during MDBList token exchange", e)
                        } finally {
                            TrackerAccountVerifier.pendingMdblistVerifier = null
                            tokenManager.saveMdblistVerifier(null)
                        }
                    }
                }
            }

            if (!finalAccessToken.isNullOrBlank()) {
                val tokenToSave = finalAccessToken!!
                when (service) {
                    "anilist" -> tokenManager.saveAnilistToken(tokenToSave)
                    "mal", "myanimelist" -> tokenManager.saveMalTokens(tokenToSave, finalRefreshToken)
                    "trakt" -> tokenManager.saveTraktTokens(tokenToSave, finalRefreshToken)
                    "simkl" -> tokenManager.saveSimklTokens(tokenToSave, finalRefreshToken)
                    "comick" -> tokenManager.saveComickTokens(tokenToSave, finalRefreshToken)
                    "vndb" -> tokenManager.saveVndbToken(tokenToSave)
                    "bangumi", "bgm" -> tokenManager.saveBangumiTokens(tokenToSave, finalRefreshToken)
                    "tmdb" -> tokenManager.saveTmdbToken(tokenToSave)
                    "igdb" -> tokenManager.saveIgdbToken(tokenToSave)
                    "mdblist" -> {
                        tokenManager.saveMdblistTokens(tokenToSave, finalRefreshToken)
                        (application as OmniTrackApplication).preferenceManager.setMdblistTrackerEnabled(true)
                    }
                }

                launch(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "${service.uppercase()} connected successfully!", Toast.LENGTH_SHORT).show()
                }
            } else {
                launch(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Failed to complete ${service.uppercase()} login", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
