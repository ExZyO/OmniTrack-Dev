package com.omnitrack.app.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.LibraryGroupMode
import com.omnitrack.app.ui.UiTestHarness.PHONE_TALL
import com.omnitrack.app.ui.screens.home.ChimanewLibraryGroupTabRow
import com.omnitrack.app.ui.screens.home.LibraryGroupTab
import com.omnitrack.app.ui.screens.home.LibraryPagerNavigationCoordinator
import com.omnitrack.app.ui.screens.home.LibraryTabNavigationPolicy
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OmniTrackTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = PHONE_TALL)
class Wave1LibraryTabVisualTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun defaultMediaTabs() = listOf(
        LibraryGroupTab("MT_ALL", "All", mediaTypeFilter = MediaType.ALL),
        LibraryGroupTab("MT_ANIME", "Anime", mediaTypeFilter = MediaType.ANIME),
        LibraryGroupTab("MT_MANGA", "Manga", mediaTypeFilter = MediaType.MANGA),
        LibraryGroupTab("MT_MOVIE", "Movies", mediaTypeFilter = MediaType.MOVIE),
        LibraryGroupTab("MT_SHOW", "Shows", mediaTypeFilter = MediaType.SHOW),
        LibraryGroupTab("MT_GAME", "Games", mediaTypeFilter = MediaType.GAME),
        LibraryGroupTab("MT_VN", "Visual Novels", mediaTypeFilter = MediaType.VISUAL_NOVEL),
        LibraryGroupTab("MT_BOOK", "Books", mediaTypeFilter = MediaType.BOOK),
        LibraryGroupTab("MT_NOVEL_LN", "Light Novels", mediaTypeFilter = MediaType.NOVEL)
    )

    @Composable
    private fun LibraryTabHarness(
        tabs: List<LibraryGroupTab>,
        groupMode: LibraryGroupMode,
        combineBooksAndNovels: Boolean,
        countsByKey: Map<String, Int>,
        pendingKey: String?,
        savedKey: String?,
        savedPageIdx: Int,
        showHost: Boolean,
        onClearPending: () -> Unit,
        onPersistSettled: (Int, String, MediaType) -> Unit,
        onPersistDisposed: (Int, String) -> Unit,
        onExposePagerPage: (Int) -> Unit,
        onExposeFirstVisibleTabIndex: (Int) -> Unit
    ) {
        if (!showHost) return
        val tabKeys = remember(tabs) { tabs.map { it.key } }
        val initialPage = remember(tabKeys) {
            LibraryTabNavigationPolicy.resolveInitialPage(
                tabKeys = tabKeys,
                pendingKey = pendingKey,
                savedKey = savedKey,
                savedPageIndex = savedPageIdx,
                combineBooksAndNovels = combineBooksAndNovels
            )
        }
        val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { tabs.size.coerceAtLeast(1) })
        val tabListState = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val tabScrollJobRef = remember { arrayOf<Job?>(null) }

        onExposePagerPage(pagerState.currentPage)
        onExposeFirstVisibleTabIndex(tabListState.firstVisibleItemIndex)

        LibraryPagerNavigationCoordinator(
            pagerState = pagerState,
            dynamicTabs = tabs,
            dynamicTabKeys = tabKeys,
            groupMode = groupMode,
            combineBooksAndNovels = combineBooksAndNovels,
            pendingTabKey = pendingKey,
            savedTabKey = savedKey,
            onClearPendingTabKey = onClearPending,
            onPersistSettledTab = onPersistSettled,
            onPersistDisposedTab = onPersistDisposed
        )

        Column(Modifier.fillMaxSize().background(AmoledBlack)) {
            ChimanewLibraryGroupTabRow(
                tabs = tabs,
                selectedPage = pagerState.targetPage.coerceIn(0, tabs.lastIndex),
                showCounts = true,
                countsByKey = countsByKey,
                tabListState = tabListState,
                onTabSelected = { idx ->
                    val target = idx.coerceIn(0, tabs.lastIndex)
                    if (target != pagerState.targetPage || pagerState.currentPage != target) {
                        tabScrollJobRef[0]?.cancel()
                        tabScrollJobRef[0] = scope.launch {
                            runCatching {
                                pagerState.animateScrollToPage(
                                    page = target,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            }
                        }
                    }
                }
            )
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                Box(Modifier.fillMaxSize()) {
                    Text("Page:${tabs[page].key}")
                }
            }
        }
    }

    @Test
    fun tapBooksAfterClosingSettingsAndSyncCounts_landsOnBooksWithoutSnappingBackToAnime() {
        val tabs = defaultMediaTabs()
        var savedKey by mutableStateOf<String?>("MT_ANIME")
        var savedIdx by mutableIntStateOf(1)
        var pendingKey by mutableStateOf<String?>(null)
        var settingsOpen by mutableStateOf(true)
        var counts by mutableStateOf(mapOf("MT_ANIME" to 42, "MT_BOOK" to 1364))
        var currentPagerPage = 1
        var firstVisibleTab = 0

        rule.setContent {
            OmniTrackTheme {
                Box(Modifier.fillMaxSize()) {
                    LibraryTabHarness(
                        tabs = tabs,
                        groupMode = LibraryGroupMode.BY_MEDIA_TYPE,
                        combineBooksAndNovels = false,
                        countsByKey = counts,
                        pendingKey = pendingKey,
                        savedKey = savedKey,
                        savedPageIdx = savedIdx,
                        showHost = true,
                        onClearPending = { pendingKey = null },
                        onPersistSettled = { idx, key, _ -> savedIdx = idx; savedKey = key },
                        onPersistDisposed = { idx, key -> savedIdx = idx; savedKey = key },
                        onExposePagerPage = { currentPagerPage = it },
                        onExposeFirstVisibleTabIndex = { firstVisibleTab = it }
                    )
                    if (settingsOpen) {
                        Box(Modifier.fillMaxSize().background(AmoledBlack)) {
                            Text("SettingsSheetOpen")
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        assertEquals(1, currentPagerPage)

        // Close settings sheet, then drag tab row repeatedly to reveal Books 1364 and tap Books
        settingsOpen = false
        rule.waitForIdle()
        repeat(3) {
            if (rule.onAllNodesWithText("Books").fetchSemanticsNodes().isEmpty()) {
                rule.onNodeWithText("All").performTouchInput { swipeLeft() }
                rule.waitForIdle()
            }
        }
        rule.onNodeWithText("Books").performClick()

        // Simulate background sync updating counts while pager is animating
        counts = mapOf("MT_ANIME" to 42, "MT_BOOK" to 1365)
        rule.waitForIdle()

        assertEquals("Books tap must land on MT_BOOK (index 7), never snap back to Anime", 7, currentPagerPage)
        assertEquals("MT_BOOK", savedKey)
        assertTrue("Tab row must not pin Anime (index 1) at left edge after Books tap", firstVisibleTab != 1)
    }

    @Test
    fun spamTapsAndSwipePager_finalDestinationWinsAndPersistsOnSettle() {
        val tabs = defaultMediaTabs()
        var savedKey by mutableStateOf<String?>("MT_ANIME")
        var savedIdx by mutableIntStateOf(1)
        var pendingKey by mutableStateOf<String?>(null)
        var currentPagerPage = 1

        rule.setContent {
            OmniTrackTheme {
                LibraryTabHarness(
                    tabs = tabs,
                    groupMode = LibraryGroupMode.BY_MEDIA_TYPE,
                    combineBooksAndNovels = false,
                    countsByKey = emptyMap(),
                    pendingKey = pendingKey,
                    savedKey = savedKey,
                    savedPageIdx = savedIdx,
                    showHost = true,
                    onClearPending = { pendingKey = null },
                    onPersistSettled = { idx, key, _ -> savedIdx = idx; savedKey = key },
                    onPersistDisposed = { idx, key -> savedIdx = idx; savedKey = key },
                    onExposePagerPage = { currentPagerPage = it },
                    onExposeFirstVisibleTabIndex = {}
                )
            }
        }
        rule.waitForIdle()

        // Rapid spam taps across tabs
        rule.onNodeWithText("Manga").performClick()
        rule.onNodeWithText("All").performClick()
        rule.onNodeWithText("Manga").performClick()
        rule.waitForIdle()
        assertEquals(2, currentPagerPage)
        assertEquals("MT_MANGA", savedKey)

        // Swipe pager horizontally to Movies (index 3)
        rule.onNodeWithText("Page:MT_MANGA").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(3, currentPagerPage)
        assertEquals("MT_MOVIE", savedKey)
    }

    @Test
    fun pendingNavigationGroupSwitchAndRotationDispose_allStayConsistent() {
        var tabs by mutableStateOf(defaultMediaTabs())
        var groupMode by mutableStateOf(LibraryGroupMode.BY_MEDIA_TYPE)
        var savedKey by mutableStateOf<String?>("MT_ANIME")
        var savedIdx by mutableIntStateOf(1)
        var pendingKey by mutableStateOf<String?>(null)
        var showHost by mutableStateOf(true)
        var currentPagerPage = 1

        rule.setContent {
            OmniTrackTheme {
                LibraryTabHarness(
                    tabs = tabs,
                    groupMode = groupMode,
                    combineBooksAndNovels = false,
                    countsByKey = emptyMap(),
                    pendingKey = pendingKey,
                    savedKey = savedKey,
                    savedPageIdx = savedIdx,
                    showHost = showHost,
                    onClearPending = { pendingKey = null },
                    onPersistSettled = { idx, key, _ -> savedIdx = idx; savedKey = key },
                    onPersistDisposed = { idx, key -> savedIdx = idx; savedKey = key },
                    onExposePagerPage = { currentPagerPage = it },
                    onExposeFirstVisibleTabIndex = {}
                )
            }
        }
        rule.waitForIdle()

        // External pending jump to Books
        pendingKey = "MT_BOOK"
        rule.waitForIdle()
        assertEquals(7, currentPagerPage)
        assertEquals("MT_BOOK", savedKey)
        assertEquals(null, pendingKey)

        // Simulate rotation (dispose + recreate)
        showHost = false
        rule.waitForIdle()
        showHost = true
        rule.waitForIdle()
        assertEquals("Rotation must preserve Books", 7, currentPagerPage)

        // Switch group mode to BY_CATEGORY -> resets cleanly to CAT_ALL (index 0)
        groupMode = LibraryGroupMode.BY_CATEGORY
        tabs = listOf(
            LibraryGroupTab("CAT_ALL", "All"),
            LibraryGroupTab("CAT_1", "Reading")
        )
        rule.waitForIdle()
        assertEquals(0, currentPagerPage)
        assertEquals("CAT_ALL", savedKey)
    }
}
