package com.omnitrack.app.ui.screens.home

import com.omnitrack.app.data.preferences.LibraryGroupMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTabNavigationPolicyTest {

    private val mediaTabKeys = listOf(
        "MT_ALL", "MT_ANIME", "MT_MANGA", "MT_MOVIE", "MT_TV", "MT_GAME", "MT_VN", "MT_BOOK", "MT_NOVEL_LN"
    )

    @Test
    fun resolveTabIndex_exactAndCombineBooksAndNovelsFallbacks() {
        assertEquals(7, LibraryTabNavigationPolicy.resolveTabIndex(mediaTabKeys, "MT_BOOK", combineBooksAndNovels = false))

        val combinedKeys = listOf("MT_ALL", "MT_ANIME", "MT_MANGA", "MT_BOOK")
        assertEquals(3, LibraryTabNavigationPolicy.resolveTabIndex(combinedKeys, "MT_NOVEL", combineBooksAndNovels = true))
        assertEquals(3, LibraryTabNavigationPolicy.resolveTabIndex(combinedKeys, "MT_NOVEL_LN", combineBooksAndNovels = true))
        assertEquals(3, LibraryTabNavigationPolicy.resolveTabIndex(combinedKeys, "MT_NOVEL_WN", combineBooksAndNovels = true))

        assertEquals(8, LibraryTabNavigationPolicy.resolveTabIndex(mediaTabKeys, "MT_NOVEL", combineBooksAndNovels = false))
        assertEquals(-1, LibraryTabNavigationPolicy.resolveTabIndex(mediaTabKeys, "CAT_42", combineBooksAndNovels = false))
    }

    @Test
    fun shouldDeferPendingKey_waitsUntilGroupModeMatchesPrefix() {
        assertTrue(LibraryTabNavigationPolicy.shouldDeferPendingKey("MT_FANFICTION", LibraryGroupMode.BY_CATEGORY))
        assertFalse(LibraryTabNavigationPolicy.shouldDeferPendingKey("MT_FANFICTION", LibraryGroupMode.BY_MEDIA_TYPE))

        assertTrue(LibraryTabNavigationPolicy.shouldDeferPendingKey("CAT_7", LibraryGroupMode.BY_MEDIA_TYPE))
        assertFalse(LibraryTabNavigationPolicy.shouldDeferPendingKey("CAT_7", LibraryGroupMode.BY_CATEGORY))

        assertFalse(LibraryTabNavigationPolicy.shouldDeferPendingKey(null, LibraryGroupMode.BY_MEDIA_TYPE))
    }

    @Test
    fun resolveInitialPage_prefersPendingOverSavedAndClampsSafely() {
        assertEquals(
            7,
            LibraryTabNavigationPolicy.resolveInitialPage(
                tabKeys = mediaTabKeys,
                pendingKey = "MT_BOOK",
                savedKey = "MT_ANIME",
                savedPageIndex = 1,
                combineBooksAndNovels = false
            )
        )
        assertEquals(
            7,
            LibraryTabNavigationPolicy.resolveInitialPage(
                tabKeys = mediaTabKeys,
                pendingKey = null,
                savedKey = "MT_BOOK",
                savedPageIndex = 1,
                combineBooksAndNovels = false
            )
        )
        assertEquals(
            8,
            LibraryTabNavigationPolicy.resolveInitialPage(
                tabKeys = mediaTabKeys,
                pendingKey = null,
                savedKey = null,
                savedPageIndex = 99,
                combineBooksAndNovels = false
            )
        )
    }

    @Test
    fun reconcileOnTabKeysChanged_preservesActiveTabAcrossReorderAndResetsOnGroupSwitch() {
        // Reordering/hiding a tab before Books shifts Books from 7 -> 6; active tab follows MT_BOOK.
        val reordered = listOf("MT_ALL", "MT_ANIME", "MT_MANGA", "MT_TV", "MT_GAME", "MT_VN", "MT_BOOK")
        val shifted = LibraryTabNavigationPolicy.reconcileOnTabKeysChanged(
            previousTabKeys = mediaTabKeys,
            newTabKeys = reordered,
            currentPage = 7,
            targetPage = 7,
            savedKey = "MT_ANIME",
            combineBooksAndNovels = false
        )
        assertEquals(6, shifted.targetIndex)
        assertEquals("MT_BOOK", shifted.resolvedKey)
        assertTrue(shifted.shouldScroll)

        // Mid-animation rotation/reorder uses targetPage (Books=7), not stale currentPage/savedKey (Anime=1).
        val midAnim = LibraryTabNavigationPolicy.reconcileOnTabKeysChanged(
            previousTabKeys = mediaTabKeys,
            newTabKeys = reordered,
            currentPage = 1,
            targetPage = 7,
            savedKey = "MT_ANIME",
            combineBooksAndNovels = false
        )
        assertEquals(6, midAnim.targetIndex)
        assertEquals("MT_BOOK", midAnim.resolvedKey)

        // Switching group mode to BY_CATEGORY resets cleanly to CAT_ALL (index 0).
        val categoryKeys = listOf("CAT_ALL", "CAT_1", "CAT_2")
        val groupSwitched = LibraryTabNavigationPolicy.reconcileOnTabKeysChanged(
            previousTabKeys = mediaTabKeys,
            newTabKeys = categoryKeys,
            currentPage = 7,
            targetPage = 7,
            savedKey = "MT_BOOK",
            combineBooksAndNovels = false
        )
        assertEquals(0, groupSwitched.targetIndex)
        assertEquals("CAT_ALL", groupSwitched.resolvedKey)
        assertTrue(groupSwitched.shouldScroll)

        // Enabling Combine Books & Novels while on Light Novels redirects cleanly to MT_BOOK.
        val combinedKeys = listOf("MT_ALL", "MT_ANIME", "MT_BOOK")
        val combined = LibraryTabNavigationPolicy.reconcileOnTabKeysChanged(
            previousTabKeys = mediaTabKeys,
            newTabKeys = combinedKeys,
            currentPage = 8,
            targetPage = 8,
            savedKey = "MT_NOVEL_LN",
            combineBooksAndNovels = true
        )
        assertEquals(2, combined.targetIndex)
        assertEquals("MT_BOOK", combined.resolvedKey)
    }

    @Test
    fun computeTabRevealPlan_neverPinsAlreadyVisibleTabToLeftEdge() {
        val visible = listOf(
            TabVisibleItemBounds(index = 4, offsetPx = -20, sizePx = 140),
            TabVisibleItemBounds(index = 5, offsetPx = 140, sizePx = 130),
            TabVisibleItemBounds(index = 6, offsetPx = 290, sizePx = 130),
            TabVisibleItemBounds(index = 7, offsetPx = 440, sizePx = 180)
        )
        // Books (index 7: 440..620) is comfortably inside viewport 0..720 with 40px padding -> NoScroll!
        val plan = LibraryTabNavigationPolicy.computeTabRevealPlan(
            selectedIndex = 7,
            tabCount = 9,
            viewportStartPx = 0,
            viewportEndPx = 720,
            visibleItems = visible,
            edgePaddingPx = 40
        )
        assertEquals(TabRevealPlan.NoScroll, plan)
    }

    @Test
    fun computeTabRevealPlan_partiallyClippedRightOrLeftScrollsMinimalDelta() {
        val visible = listOf(
            TabVisibleItemBounds(index = 4, offsetPx = -50, sizePx = 140),
            TabVisibleItemBounds(index = 5, offsetPx = 110, sizePx = 130),
            TabVisibleItemBounds(index = 6, offsetPx = 260, sizePx = 130),
            TabVisibleItemBounds(index = 7, offsetPx = 580, sizePx = 180) // ends at 760 > 720 - 40 = 680
        )
        val rightReveal = LibraryTabNavigationPolicy.computeTabRevealPlan(
            selectedIndex = 7,
            tabCount = 9,
            viewportStartPx = 0,
            viewportEndPx = 720,
            visibleItems = visible,
            edgePaddingPx = 40
        )
        assertTrue(rightReveal is TabRevealPlan.ScrollBy)
        assertEquals(80f, (rightReveal as TabRevealPlan.ScrollBy).deltaPx, 0.5f)

        // Left-clipped index 4 starts at -50 < 40 -> scroll left by -90px just enough to reveal
        val leftReveal = LibraryTabNavigationPolicy.computeTabRevealPlan(
            selectedIndex = 4,
            tabCount = 9,
            viewportStartPx = 0,
            viewportEndPx = 720,
            visibleItems = visible,
            edgePaddingPx = 40
        )
        assertTrue(leftReveal is TabRevealPlan.ScrollBy)
        assertEquals(-90f, (leftReveal as TabRevealPlan.ScrollBy).deltaPx, 0.5f)
    }

    @Test
    fun computeTabRevealPlan_offscreenForwardRevealsNearRightNotLeftPin() {
        val visible = listOf(
            TabVisibleItemBounds(index = 0, offsetPx = 0, sizePx = 120),
            TabVisibleItemBounds(index = 1, offsetPx = 140, sizePx = 140),
            TabVisibleItemBounds(index = 2, offsetPx = 300, sizePx = 140)
        )
        val forward = LibraryTabNavigationPolicy.computeTabRevealPlan(
            selectedIndex = 7,
            tabCount = 9,
            viewportStartPx = 0,
            viewportEndPx = 720,
            visibleItems = visible,
            edgePaddingPx = 40
        )
        assertTrue(forward is TabRevealPlan.ScrollToItem)
        val toItem = forward as TabRevealPlan.ScrollToItem
        assertEquals(7, toItem.index)
        assertTrue("Forward off-screen reveal should land near right edge, not pinned at offset 0", toItem.offsetPx < -200)
    }
}
