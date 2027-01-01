package com.omnitrack.app.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.feedback.RouteBreadcrumbs
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.ui.screens.detail.DetailScreen
import com.omnitrack.app.ui.screens.detail.DetailViewModel
import com.omnitrack.app.ui.screens.home.HomeScreen
import com.omnitrack.app.ui.screens.home.HomeViewModel
import com.omnitrack.app.ui.screens.home.LibraryGroupDetailScreen
import com.omnitrack.app.ui.screens.home.views.DiscoverView
import com.omnitrack.app.ui.screens.home.views.ReleaseCalendarScreen
import com.omnitrack.app.ui.screens.onboarding.OnboardingScreen
import com.omnitrack.app.ui.screens.settings.AboutLicensesScreen
import com.omnitrack.app.ui.screens.settings.ArtworkPriorityScreen
import com.omnitrack.app.ui.screens.settings.CatalogAddonsScreen
import com.omnitrack.app.ui.screens.settings.ExternalAppsSettingsScreen
import com.omnitrack.app.ui.screens.settings.ChimanewBridgeSettingsScreen
import com.omnitrack.app.ui.screens.settings.DetailsPageLayoutScreen
import com.omnitrack.app.ui.screens.reader.LocalBookPickerScreen
import com.omnitrack.app.ui.screens.reader.OmniReaderScreen
import com.omnitrack.app.ui.screens.reader.ReaderBackupImportScreen
import com.omnitrack.app.ui.screens.reader.ReaderNameReplacementScreen
import com.omnitrack.app.ui.screens.settings.LocalBooksSettingsScreen
import com.omnitrack.app.ui.screens.settings.ReaderSettingsScreen
import com.omnitrack.app.ui.screens.settings.ManageCategoriesScreen
import com.omnitrack.app.ui.screens.settings.VisualPresentationScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

object Routes {
    const val HOME = "home"
    const val DETAIL = "detail/{mediaId}"
    const val GROUP_DETAIL = "group_detail/{groupId}"
    const val CALENDAR = "calendar"
    const val DISCOVER_SEARCH = "discover_search?query={query}"
    const val ARTWORK_PRIORITY = "settings/artwork_priority"
    const val VISUAL_PRESENTATION = "settings/visual_presentation"
    const val DETAILS_PAGE_LAYOUT = "settings/details_page_layout"
    const val MANAGE_CATEGORIES = "settings/manage_categories"
    const val EXTERNAL_APPS_SETTINGS = "settings/external_apps"
    const val LOCAL_BOOKS_SETTINGS = "settings/local_books"
    const val AUDIOBOOK_SETTINGS = "settings/audiobooks"
    const val LOCAL_BOOK_PICKER = "local_book_picker?onlyInBackup={onlyInBackup}"
    const val READER_BACKUP_IMPORT = "reader_backup_import"
    const val READER_NAME_REPLACEMENT = "reader_name_replacement"
    const val READER_SETTINGS = "settings/reader"
    const val READER = "reader?uri={uri}&mediaId={mediaId}"
    const val CHIMANEW_BRIDGE = "settings/chimanew_bridge"
    const val CATALOG_ADDONS = "settings/catalog_addons"
    const val ONBOARDING = "onboarding"
    const val ABOUT_LICENSES = "about_licenses"

    fun detail(mediaId: Long) = "detail/$mediaId"
    fun groupDetail(groupId: Long) = "group_detail/$groupId"
    fun discoverSearch(query: String) = "discover_search?query=${Uri.encode(query)}"
    fun localBookPicker(onlyInBackup: Boolean = false) = "local_book_picker?onlyInBackup=$onlyInBackup"
    fun reader(uri: String, mediaId: Long = -1L): String {
        val encoded = android.util.Base64.encodeToString(
            uri.toByteArray(Charsets.UTF_8),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP
        )
        return "reader?uri=$encoded&mediaId=$mediaId"
    }
}

@Composable
fun OmniTrackNavigation(
    navController: NavHostController,
    repository: MediaRepository,
    startDestination: String = Routes.HOME
) {
    LaunchedEffect(navController) {
        navController.currentBackStackEntryFlow.collect { entry ->
            // Route pattern only (e.g. detail/{mediaId}); never arguments or titles.
            RouteBreadcrumbs.record(entry.destination.route)
        }
    }
    var lastNavTimeMs by remember { mutableLongStateOf(0L) }
    val navigateDebounced: (String) -> Unit = { route ->
        val now = SystemClock.elapsedRealtime()
        if (now - lastNavTimeMs >= 500L) {
            lastNavTimeMs = now
            navController.navigate(route) {
                launchSingleTop = true
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(
            route = Routes.HOME,
            enterTransition = { fadeIn(tween(180, easing = FastOutSlowInEasing)) },
            exitTransition = {
                scaleOut(
                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                    targetScale = 0.96f
                ) + fadeOut(tween(220, easing = FastOutSlowInEasing), targetAlpha = 0.45f)
            },
            popEnterTransition = {
                scaleIn(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    initialScale = 0.96f
                ) + fadeIn(tween(200, easing = FastOutSlowInEasing), initialAlpha = 0.45f)
            }
        ) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val coverCache = androidx.compose.runtime.remember { (context.applicationContext as com.omnitrack.app.OmniTrackApplication).coverCache }
            val diskCache = androidx.compose.runtime.remember { coil3.SingletonImageLoader.get(context).diskCache }
            val homeViewModel: HomeViewModel = viewModel(
                factory = HomeViewModel.factory(repository, coverCache, diskCache)
            )

            HomeScreen(
                viewModel = homeViewModel,
                onItemClick = { mediaId ->
                    navigateDebounced(Routes.detail(mediaId))
                },
                onOpenGroupDetail = { groupId ->
                    navigateDebounced(Routes.groupDetail(groupId))
                },
                onOpenCalendar = {
                    navigateDebounced(Routes.CALENDAR)
                },
                onNavigateToArtworkPriority = {
                    navigateDebounced(Routes.ARTWORK_PRIORITY)
                },
                onNavigateToVisualPresentation = {
                    navigateDebounced(Routes.VISUAL_PRESENTATION)
                },
                onNavigateToDetailsPageLayout = {
                    navigateDebounced(Routes.DETAILS_PAGE_LAYOUT)
                },
                onNavigateToManageCategories = {
                    navigateDebounced(Routes.MANAGE_CATEGORIES)
                },
                onNavigateToExternalApps = {
                    navigateDebounced(Routes.EXTERNAL_APPS_SETTINGS)
                },
                onOpenLocalBookPicker = {
                    navigateDebounced(Routes.LOCAL_BOOK_PICKER)
                },
                onNavigateToLocalBooks = {
                    navigateDebounced(Routes.LOCAL_BOOKS_SETTINGS)
                },
                onNavigateToChimanewBridge = {
                    navigateDebounced(Routes.CHIMANEW_BRIDGE)
                },
                onNavigateToCatalogAddons = {
                    navigateDebounced(Routes.CATALOG_ADDONS)
                },
                onOpenOnboarding = {
                    navigateDebounced(Routes.ONBOARDING)
                },
                onOpenAboutLicenses = {
                    navigateDebounced(Routes.ABOUT_LICENSES)
                },
                onOpenBuiltInReader = { epubUri, targetMediaId ->
                    navigateDebounced(Routes.reader(epubUri, targetMediaId))
                }
            )
        }

        composable(
            route = Routes.DETAIL,
            arguments = listOf(
                navArgument("mediaId") { type = NavType.LongType }
            ),
            enterTransition = {
                fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                scaleIn(
                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                    initialScale = 0.94f
                ) +
                slideInVertically(
                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                    initialOffsetY = { it / 24 }
                )
            },
            popExitTransition = {
                fadeOut(tween(190, easing = FastOutSlowInEasing)) +
                scaleOut(
                    animationSpec = tween(210, easing = FastOutSlowInEasing),
                    targetScale = 0.94f
                ) +
                slideOutVertically(
                    animationSpec = tween(210, easing = FastOutSlowInEasing),
                    targetOffsetY = { it / 24 }
                )
            }
        ) { backStackEntry ->
            val mediaId = backStackEntry.arguments?.getLong("mediaId") ?: return@composable
            val context = LocalContext.current
            val app = context.applicationContext as OmniTrackApplication
            val prefManager = remember(context) { app.preferenceManager }

            val detailViewModel: DetailViewModel = viewModel(
                factory = DetailViewModel.factory(
                    repository = repository,
                    mediaId = mediaId,
                    preferenceManager = prefManager,
                    trackerSyncEngine = app.trackerSyncEngine,
                    trackerTokenManager = app.trackerTokenManager
                )
            )

            DetailScreen(
                viewModel = detailViewModel,
                onBack = { navController.popBackStack() },
                onSearchInDiscover = { titleQuery ->
                    if (titleQuery.isNotBlank()) {
                        navigateDebounced(Routes.discoverSearch(titleQuery))
                    }
                },
                onSearchInLibrary = { titleQuery ->
                    if (titleQuery.isNotBlank()) {
                        com.omnitrack.app.data.model.LibrarySearchBus.requestSearch(titleQuery)
                        navController.popBackStack(Routes.HOME, inclusive = false)
                    }
                },
                onOpenBuiltInReader = { epubUri, targetMediaId ->
                    navigateDebounced(Routes.reader(epubUri, targetMediaId))
                }
            )
        }

        composable(
            route = Routes.GROUP_DETAIL,
            arguments = listOf(
                navArgument("groupId") { type = NavType.LongType }
            ),
            enterTransition = {
                fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                scaleIn(
                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                    initialScale = 0.94f
                ) +
                slideInVertically(
                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                    initialOffsetY = { it / 24 }
                )
            },
            popExitTransition = {
                fadeOut(tween(190, easing = FastOutSlowInEasing)) +
                scaleOut(
                    animationSpec = tween(210, easing = FastOutSlowInEasing),
                    targetScale = 0.94f
                ) +
                slideOutVertically(
                    animationSpec = tween(210, easing = FastOutSlowInEasing),
                    targetOffsetY = { it / 24 }
                )
            }
        ) { backStackEntry ->
            val groupId = backStackEntry.arguments?.getLong("groupId") ?: -1L
            val context = LocalContext.current
            val coverCache = remember {
                (context.applicationContext as com.omnitrack.app.OmniTrackApplication).coverCache
            }
            val diskCache = remember { coil3.SingletonImageLoader.get(context).diskCache }
            val groupHomeViewModel: HomeViewModel = viewModel(
                factory = HomeViewModel.factory(repository, coverCache, diskCache)
            )
            LibraryGroupDetailScreen(
                groupId = groupId,
                viewModel = groupHomeViewModel,
                onBack = { navController.popBackStack() },
                onItemClick = { mediaId ->
                    navigateDebounced(Routes.detail(mediaId))
                },
                onGroupClick = { childGroupId ->
                    val now = SystemClock.elapsedRealtime()
                    if (childGroupId != groupId && now - lastNavTimeMs >= 500L) {
                        lastNavTimeMs = now
                        navController.navigate(Routes.groupDetail(childGroupId))
                    }
                },
                onNavigateToManageCategories = {
                    navigateDebounced(Routes.MANAGE_CATEGORIES)
                }
            )
        }

        composable(
            route = Routes.CALENDAR,
            enterTransition = {
                fadeIn(tween(210, easing = FastOutSlowInEasing)) +
                scaleIn(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    initialScale = 0.96f
                )
            },
            popExitTransition = {
                fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                scaleOut(
                    animationSpec = tween(190, easing = FastOutSlowInEasing),
                    targetScale = 0.96f
                )
            }
        ) {
            val context = LocalContext.current
            val coverCache = remember { (context.applicationContext as OmniTrackApplication).coverCache }
            val diskCache = remember { coil3.SingletonImageLoader.get(context).diskCache }
            val calendarHomeViewModel: HomeViewModel = viewModel(
                factory = HomeViewModel.factory(repository, coverCache, diskCache)
            )
            val uiState by calendarHomeViewModel.uiState.collectAsState()
            val releases by calendarHomeViewModel.calendarReleases.collectAsState()
            val isLoading by calendarHomeViewModel.isLoadingCalendar.collectAsState()
            val excludedIds = remember(uiState.allMediaSummaries) {
                uiState.allMediaSummaries
                    .filter {
                        it.status == com.omnitrack.app.data.model.TrackingStatus.DROPPED ||
                            it.status == com.omnitrack.app.data.model.TrackingStatus.ON_HOLD
                    }
                    .map { it.id }
                    .toSet()
            }

            val prefManager = remember { (context.applicationContext as OmniTrackApplication).preferenceManager }
            val hideDroppedAndOnHold by prefManager.calendarHideDroppedAndOnHold.collectAsState(initial = false)
            val calendarScope = rememberCoroutineScope()

            LaunchedEffect(Unit) {
                calendarHomeViewModel.loadReleaseCalendar()
            }

            ReleaseCalendarScreen(
                releases = releases,
                excludedLibraryIds = excludedIds,
                hideDroppedAndOnHold = hideDroppedAndOnHold,
                onToggleHideDroppedAndOnHold = { hide ->
                    calendarScope.launch { prefManager.setCalendarHideDroppedAndOnHold(hide) }
                },
                isLoading = isLoading,
                onBack = { navController.popBackStack() },
                onRefresh = { calendarHomeViewModel.loadReleaseCalendar(force = true) },
                onLoadMonthWindow = { calendarHomeViewModel.loadReleaseCalendar(force = false, daysAhead = 35) },
                calendarUiState = calendarHomeViewModel.releaseCalendarUiState,
                onOpenLocalMedia = { localId ->
                    navigateDebounced(Routes.detail(localId))
                },
                onPreviewRelease = { rel ->
                    com.omnitrack.app.ui.screens.detail.EphemeralPreviewHolder.previewItem =
                        com.omnitrack.app.data.search.SearchResultItem(
                            title = rel.title,
                            coverUrl = rel.coverUrl,
                            mediaType = rel.mediaType,
                            sourceProvider = when (rel.mediaType) {
                                com.omnitrack.app.data.model.MediaType.COMIC -> "Metron"
                                com.omnitrack.app.data.model.MediaType.SHOW -> "TVMaze"
                                com.omnitrack.app.data.model.MediaType.MOVIE -> "TMDb"
                                com.omnitrack.app.data.model.MediaType.MANGA -> "MangaDex"
                                com.omnitrack.app.data.model.MediaType.NOVEL -> "AniList"
                                com.omnitrack.app.data.model.MediaType.BOOK -> "Goodreads"
                                com.omnitrack.app.data.model.MediaType.GAME -> "Steam"
                                com.omnitrack.app.data.model.MediaType.VISUAL_NOVEL -> "VNDB"
                                com.omnitrack.app.data.model.MediaType.FANFICTION -> "AO3"
                                else -> "AniList"
                            },
                            anilistId = rel.anilistId,
                            malId = rel.malId,
                            tmdbId = rel.tmdbId,
                            imdbId = rel.imdbId,
                            vndbId = rel.vndbId,
                            steamAppId = rel.steamAppId,
                            igdbId = rel.igdbId,
                            hardcoverId = rel.hardcoverId,
                            mangadexId = rel.mangadexId,
                            metronId = rel.metronId,
                            comicPublisher = if (rel.mediaType == com.omnitrack.app.data.model.MediaType.COMIC) rel.formatLabel else null
                        ).toMediaItemEntity()
                    navigateDebounced(Routes.detail(-1L))
                },
                onAddRelease = { rel ->
                    val draft = com.omnitrack.app.data.search.SearchResultItem(
                        title = rel.title,
                        coverUrl = rel.coverUrl,
                        mediaType = rel.mediaType,
                        sourceProvider = when (rel.mediaType) {
                            com.omnitrack.app.data.model.MediaType.COMIC -> "Metron"
                            com.omnitrack.app.data.model.MediaType.SHOW -> "TVMaze"
                            com.omnitrack.app.data.model.MediaType.MOVIE -> "TMDb"
                            com.omnitrack.app.data.model.MediaType.MANGA -> "MangaDex"
                            com.omnitrack.app.data.model.MediaType.NOVEL -> "AniList"
                            com.omnitrack.app.data.model.MediaType.BOOK -> "Goodreads"
                            com.omnitrack.app.data.model.MediaType.GAME -> "Steam"
                            com.omnitrack.app.data.model.MediaType.VISUAL_NOVEL -> "VNDB"
                            com.omnitrack.app.data.model.MediaType.FANFICTION -> "AO3"
                            else -> "AniList"
                        },
                        anilistId = rel.anilistId,
                        malId = rel.malId,
                        tmdbId = rel.tmdbId,
                        imdbId = rel.imdbId,
                        vndbId = rel.vndbId,
                        steamAppId = rel.steamAppId,
                        igdbId = rel.igdbId,
                        hardcoverId = rel.hardcoverId,
                        mangadexId = rel.mangadexId,
                        metronId = rel.metronId,
                        comicPublisher = if (rel.mediaType == com.omnitrack.app.data.model.MediaType.COMIC) rel.formatLabel else null
                    )
                    calendarHomeViewModel.addMediaFromSearch(draft)
                }
            )
        }

        composable(
            route = Routes.DISCOVER_SEARCH,
            arguments = listOf(
                navArgument("query") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            ),
            enterTransition = {
                fadeIn(spring(stiffness = Spring.StiffnessMedium)) +
                slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.Start,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            },
            popExitTransition = {
                fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                slideOutOfContainer(
                    AnimatedContentTransitionScope.SlideDirection.End,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            }
        ) { backStackEntry ->
            val rawQuery = backStackEntry.arguments?.getString("query").orEmpty()
            val decodedQuery = remember(rawQuery) { Uri.decode(rawQuery) }
            val context = LocalContext.current
            val app = context.applicationContext as OmniTrackApplication
            val prefManager = remember(context) { app.preferenceManager }
            val scope = rememberCoroutineScope()
            val allMedia by repository.getAllMediaSummaries().collectAsState(initial = emptyList())
            var showDiscoverCustomizer by remember { mutableStateOf(false) }
            var fanficImportTarget by remember { mutableStateOf<Pair<String, Int>?>(null) }

            DiscoverView(
                allMedia = allMedia,
                initialSearchQuery = decodedQuery,
                onBack = { navController.popBackStack() },
                onItemClick = { id -> navigateDebounced(Routes.detail(id)) },
                onAddMedia = { searchItem ->
                    scope.launch {
                        val entity = searchItem.toMediaItemEntity()
                        val newId = repository.insertMedia(entity)
                        val defCat = prefManager.chimanewLibrarySettings.firstOrNull()?.defaultCategoryId
                        if (newId > 0L && defCat != null && defCat > 0L) {
                            prefManager.setMediaCategories(newId, setOf(defCat))
                        }
                    }
                },
                onOpenCustomizer = { showDiscoverCustomizer = true },
                onOpenFanficImport = { url, tab -> fanficImportTarget = url to tab },
                modifier = Modifier.statusBarsPadding(),
                homeViewModel = null
            )
            if (showDiscoverCustomizer) {
                com.omnitrack.app.ui.screens.home.views.DiscoverCustomizerSheet(
                    preferenceManager = prefManager,
                    onDismiss = { showDiscoverCustomizer = false }
                )
            }
            fanficImportTarget?.let { (initUrl, initTab) ->
                com.omnitrack.app.ui.components.FanficImportSheet(
                    initialUrl = initUrl,
                    initialTab = initTab,
                    onDismiss = { fanficImportTarget = null },
                    onImported = { imported ->
                        fanficImportTarget = null
                        if (imported.id > 0L) navigateDebounced(Routes.detail(imported.id))
                    },
                    onOpenDetail = { targetId ->
                        fanficImportTarget = null
                        if (targetId > 0L) navigateDebounced(Routes.detail(targetId))
                    }
                )
            }
        }

        composable(
            route = Routes.LOCAL_BOOKS_SETTINGS,
            enterTransition = {
                fadeIn(tween(210, easing = FastOutSlowInEasing)) +
                scaleIn(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    initialScale = 0.96f
                )
            },
            popExitTransition = {
                fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                scaleOut(
                    animationSpec = tween(190, easing = FastOutSlowInEasing),
                    targetScale = 0.96f
                )
            }
        ) {
            LocalBooksSettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenLocalBookPicker = { navigateDebounced(Routes.localBookPicker(onlyInBackup = false)) },
                onOpenBackupImport = { navigateDebounced(Routes.READER_BACKUP_IMPORT) },
                onOpenGlobalNameReplacement = { navigateDebounced(Routes.READER_NAME_REPLACEMENT) },
                onOpenReaderSettings = { navigateDebounced(Routes.READER_SETTINGS) },
                onOpenAudiobookSettings = { navigateDebounced(Routes.AUDIOBOOK_SETTINGS) }
            )
        }

        composable(
            route = Routes.AUDIOBOOK_SETTINGS,
            enterTransition = {
                fadeIn(tween(210, easing = FastOutSlowInEasing)) +
                scaleIn(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    initialScale = 0.96f
                )
            },
            popExitTransition = {
                fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                scaleOut(
                    animationSpec = tween(190, easing = FastOutSlowInEasing),
                    targetScale = 0.96f
                )
            }
        ) {
            com.omnitrack.app.ui.screens.audiobook.AudiobookSettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenMediaDetail = { targetMediaId ->
                    navigateDebounced(Routes.detail(targetMediaId))
                }
            )
        }

        composable(
            route = Routes.READER_SETTINGS,
            enterTransition = {
                fadeIn(tween(210, easing = FastOutSlowInEasing)) +
                scaleIn(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    initialScale = 0.96f
                )
            },
            popExitTransition = {
                fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                scaleOut(
                    animationSpec = tween(190, easing = FastOutSlowInEasing),
                    targetScale = 0.96f
                )
            }
        ) {
            ReaderSettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenBackupImport = { navigateDebounced(Routes.READER_BACKUP_IMPORT) },
                onOpenGlobalNameReplacement = { navigateDebounced(Routes.READER_NAME_REPLACEMENT) }
            )
        }

        composable(route = Routes.READER_BACKUP_IMPORT) {
            ReaderBackupImportScreen(
                onBack = { navController.popBackStack() },
                onImportMatchingEpubs = { navigateDebounced(Routes.localBookPicker(onlyInBackup = true)) }
            )
        }

        composable(route = Routes.READER_NAME_REPLACEMENT) {
            ReaderNameReplacementScreen(
                bookTitle = null,
                bookRuleKey = null,
                coverModel = null,
                onDismiss = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.LOCAL_BOOK_PICKER,
            arguments = listOf(
                navArgument("onlyInBackup") { type = NavType.BoolType; defaultValue = false }
            ),
            enterTransition = {
                fadeIn(tween(210, easing = FastOutSlowInEasing)) +
                scaleIn(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    initialScale = 0.96f
                )
            },
            popExitTransition = {
                fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                scaleOut(
                    animationSpec = tween(190, easing = FastOutSlowInEasing),
                    targetScale = 0.96f
                )
            }
        ) { backStackEntry ->
            val onlyInBackup = backStackEntry.arguments?.getBoolean("onlyInBackup") ?: false
            LocalBookPickerScreen(
                onBack = { navController.popBackStack() },
                initialOnlyInBackup = onlyInBackup
            )
        }

        composable(
            route = Routes.READER,
            arguments = listOf(
                navArgument("uri") { type = NavType.StringType; defaultValue = "" },
                navArgument("mediaId") { type = NavType.LongType; defaultValue = -1L }
            ),
            enterTransition = {
                fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.Start,
                    tween(240, easing = FastOutSlowInEasing),
                    initialOffset = { it / 4 }
                )
            },
            popExitTransition = {
                fadeOut(tween(200, easing = FastOutSlowInEasing)) +
                slideOutOfContainer(
                    AnimatedContentTransitionScope.SlideDirection.End,
                    tween(220, easing = FastOutSlowInEasing),
                    targetOffset = { it / 3 }
                )
            }
        ) { backStackEntry ->
            val rawUri = backStackEntry.arguments?.getString("uri").orEmpty()
            val decodedUri = if (rawUri.startsWith("content://") || rawUri.startsWith("file://") || rawUri.startsWith("/")) {
                rawUri
            } else {
                runCatching {
                    String(
                        android.util.Base64.decode(rawUri, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP),
                        Charsets.UTF_8
                    )
                }.getOrDefault(rawUri)
            }
            val mId = backStackEntry.arguments?.getLong("mediaId") ?: -1L
            // Build 1: Readium is a canvas inside OmniReaderScreen (per-book
            // override + global default resolved there), not a whole screen.
            OmniReaderScreen(
                epubUri = decodedUri,
                mediaId = mId,
                onBack = { navController.popBackStack() },
                onOpenDetails = { targetMediaId ->
                    navigateDebounced(Routes.detail(targetMediaId))
                },
                onOpenReaderSettings = {
                    navigateDebounced(Routes.READER_SETTINGS)
                },
                onOpenBackupImport = {
                    navigateDebounced(Routes.READER_BACKUP_IMPORT)
                }
            )
        }

        composable(
            route = Routes.CHIMANEW_BRIDGE,
            enterTransition = {
                fadeIn(tween(210, easing = FastOutSlowInEasing)) +
                scaleIn(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    initialScale = 0.96f
                )
            },
            popExitTransition = {
                fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                scaleOut(
                    animationSpec = tween(190, easing = FastOutSlowInEasing),
                    targetScale = 0.96f
                )
            }
        ) {
            ChimanewBridgeSettingsScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.EXTERNAL_APPS_SETTINGS,
            enterTransition = {
                fadeIn(tween(210, easing = FastOutSlowInEasing)) +
                scaleIn(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    initialScale = 0.96f
                )
            },
            popExitTransition = {
                fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                scaleOut(
                    animationSpec = tween(190, easing = FastOutSlowInEasing),
                    targetScale = 0.96f
                )
            }
        ) {
            ExternalAppsSettingsScreen(
                onBack = { navController.popBackStack() },
                onNavigateToLocalBooks = { navigateDebounced(Routes.LOCAL_BOOKS_SETTINGS) },
                onNavigateToChimanewBridge = { navigateDebounced(Routes.CHIMANEW_BRIDGE) },
                onNavigateToCatalogAddons = { navigateDebounced(Routes.CATALOG_ADDONS) }
            )
        }

        composable(
            route = Routes.CATALOG_ADDONS,
            enterTransition = {
                fadeIn(tween(210, easing = FastOutSlowInEasing)) +
                scaleIn(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    initialScale = 0.96f
                )
            },
            popExitTransition = {
                fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                scaleOut(
                    animationSpec = tween(190, easing = FastOutSlowInEasing),
                    targetScale = 0.96f
                )
            }
        ) {
            CatalogAddonsScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.MANAGE_CATEGORIES,
            enterTransition = {
                fadeIn(spring(stiffness = Spring.StiffnessMedium)) +
                slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.Start,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            },
            popExitTransition = {
                fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                slideOutOfContainer(
                    AnimatedContentTransitionScope.SlideDirection.End,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            }
        ) {
            val context = LocalContext.current
            val app = context.applicationContext as OmniTrackApplication
            ManageCategoriesScreen(
                repository = repository,
                preferenceManager = app.preferenceManager,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.ARTWORK_PRIORITY,
            enterTransition = {
                fadeIn(spring(stiffness = Spring.StiffnessMedium)) +
                slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.Start,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            },
            popExitTransition = {
                fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                slideOutOfContainer(
                    AnimatedContentTransitionScope.SlideDirection.End,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            }
        ) {
            ArtworkPriorityScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.VISUAL_PRESENTATION,
            enterTransition = {
                fadeIn(spring(stiffness = Spring.StiffnessMedium)) +
                slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.Start,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            },
            popExitTransition = {
                fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                slideOutOfContainer(
                    AnimatedContentTransitionScope.SlideDirection.End,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            }
        ) {
            VisualPresentationScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.DETAILS_PAGE_LAYOUT,
            enterTransition = {
                fadeIn(spring(stiffness = Spring.StiffnessMedium)) +
                slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.Start,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            },
            popExitTransition = {
                fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                slideOutOfContainer(
                    AnimatedContentTransitionScope.SlideDirection.End,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            }
        ) {
            DetailsPageLayoutScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.ONBOARDING,
            enterTransition = { fadeIn(tween(220, easing = FastOutSlowInEasing)) },
            popExitTransition = { fadeOut(tween(180, easing = FastOutSlowInEasing)) }
        ) {
            OnboardingScreen(
                onFinish = {
                    val popped = navController.popBackStack(Routes.HOME, inclusive = false)
                    if (!popped) {
                        navController.navigate(Routes.HOME) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                }
            )
        }

        composable(
            route = Routes.ABOUT_LICENSES,
            enterTransition = {
                fadeIn(spring(stiffness = Spring.StiffnessMedium)) +
                slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.Start,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            },
            popExitTransition = {
                fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                slideOutOfContainer(
                    AnimatedContentTransitionScope.SlideDirection.End,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            }
        ) {
            AboutLicensesScreen(
                onBack = { navController.popBackStack() }
            )
        }
    }
}
