package com.omnitrack.app.ui.screens.home

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.LibraryGroupMode

/**
 * Visible item bounds inside the horizontal category tab strip, used for
 * reveal-not-pin scrolling calculations without requiring Android/Compose runtime.
 */
internal data class TabVisibleItemBounds(
    val index: Int,
    val offsetPx: Int,
    val sizePx: Int
)

/** Minimal scroll plan to bring a selected category tab into view without pinning it to the left edge. */
internal sealed interface TabRevealPlan {
    data object NoScroll : TabRevealPlan
    data class ScrollBy(val deltaPx: Float) : TabRevealPlan
    data class ScrollToItem(val index: Int, val offsetPx: Int) : TabRevealPlan
}

/** Result of reconciling pager index after a structural [tabKeys] change (group switch, combine books, hide tab). */
internal data class TabListReconcileResult(
    val targetIndex: Int,
    val resolvedKey: String?,
    val shouldScroll: Boolean
)

/**
 * Pure, Android-free single-source-of-truth policy for Library pager & category tab navigation.
 *
 * Design invariants:
 * - While in Library, `PagerState` is the sole live source of truth for the active page.
 * - Tab taps animate `PagerState` directly and never eagerly write `savedLibraryTabKey`.
 * - `savedLibraryTabKey` is updated ONLY on pager settle, on explicit external navigation
 *   (`pendingLibraryTabKey`), or on disposal/rotation (capturing `targetPage`).
 * - Background summary/count updates never alter `tabKeys` and therefore never interrupt
 *   in-flight tab animations or snap the pager back.
 * - The category tab row reveals clipped/off-screen tabs with minimal delta instead of pinning
 *   the selected tab to the left edge.
 */
internal object LibraryTabNavigationPolicy {

    /**
     * Resolves a tab key against [tabKeys], handling Combine Books & Novels fallbacks.
     * Returns `-1` when no matching tab exists in [tabKeys].
     */
    fun resolveTabIndex(
        tabKeys: List<String>,
        targetKey: String?,
        combineBooksAndNovels: Boolean
    ): Int {
        if (targetKey.isNullOrBlank() || tabKeys.isEmpty()) return -1
        val exact = tabKeys.indexOf(targetKey)
        if (exact >= 0) return exact
        if (combineBooksAndNovels &&
            (targetKey == "MT_NOVEL" || targetKey == "MT_NOVEL_LN" || targetKey == "MT_NOVEL_WN")
        ) {
            val bookIdx = tabKeys.indexOf("MT_BOOK")
            if (bookIdx >= 0) return bookIdx
        }
        if (targetKey == "MT_NOVEL") {
            val subIdx = tabKeys.indexOfFirst { it == "MT_NOVEL_LN" || it == "MT_NOVEL_WN" }
            if (subIdx >= 0) return subIdx
        }
        return -1
    }

    /**
     * Returns true when [pendingKey] targets a different [LibraryGroupMode] than [currentGroupMode],
     * meaning we should wait for the async group-mode switch to update `tabKeys` instead of
     * prematurely dropping [pendingKey].
     */
    fun shouldDeferPendingKey(
        pendingKey: String?,
        currentGroupMode: LibraryGroupMode
    ): Boolean {
        if (pendingKey.isNullOrBlank()) return false
        return when {
            pendingKey.startsWith("MT_") -> currentGroupMode != LibraryGroupMode.BY_MEDIA_TYPE
            pendingKey.startsWith("CAT_") -> currentGroupMode != LibraryGroupMode.BY_CATEGORY
            pendingKey.startsWith("ST_") -> currentGroupMode != LibraryGroupMode.BY_STATUS
            pendingKey.startsWith("TR_") -> currentGroupMode != LibraryGroupMode.BY_TRACKER
            else -> false
        }
    }

    /**
     * Computes initial pager page for `rememberPagerState` (cold start, tab return, or rotation).
     */
    fun resolveInitialPage(
        tabKeys: List<String>,
        pendingKey: String?,
        savedKey: String?,
        savedPageIndex: Int,
        combineBooksAndNovels: Boolean
    ): Int {
        if (tabKeys.isEmpty()) return 0
        val byPending = resolveTabIndex(tabKeys, pendingKey, combineBooksAndNovels).takeIf { it >= 0 }
        val bySaved = resolveTabIndex(tabKeys, savedKey, combineBooksAndNovels).takeIf { it >= 0 }
        return (byPending ?: bySaved ?: savedPageIndex).coerceIn(0, tabKeys.lastIndex)
    }

    /**
     * Reconciles active page ONLY when the ordered list of [newTabKeys] structurally changes
     * (e.g. group mode switch, hiding/reordering media types, toggling Combine Books & Novels).
     * Never called on normal tab taps or count-only updates.
     */
    fun reconcileOnTabKeysChanged(
        previousTabKeys: List<String>,
        newTabKeys: List<String>,
        currentPage: Int,
        targetPage: Int,
        savedKey: String?,
        combineBooksAndNovels: Boolean
    ): TabListReconcileResult {
        if (newTabKeys.isEmpty()) {
            return TabListReconcileResult(targetIndex = 0, resolvedKey = null, shouldScroll = false)
        }
        val activeKeyBefore = previousTabKeys.getOrNull(targetPage)
            ?: previousTabKeys.getOrNull(currentPage)
            ?: savedKey
        val mappedIdx = resolveTabIndex(newTabKeys, activeKeyBefore, combineBooksAndNovels)
        val desiredIdx = if (mappedIdx >= 0) mappedIdx else 0
        val needsScroll = currentPage != desiredIdx || targetPage != desiredIdx
        return TabListReconcileResult(
            targetIndex = desiredIdx,
            resolvedKey = newTabKeys[desiredIdx],
            shouldScroll = needsScroll
        )
    }

    /**
     * Computes minimal scroll to reveal [selectedIndex] inside the horizontal tab row:
     * - Already comfortably visible -> [TabRevealPlan.NoScroll] (never pins to left edge).
     * - Partially clipped at left or right edge -> [TabRevealPlan.ScrollBy] exact minimal delta.
     * - Completely off-screen -> [TabRevealPlan.ScrollToItem] near the edge it entered from
     *   (left edge when moving backward, right side when moving forward).
     */
    fun computeTabRevealPlan(
        selectedIndex: Int,
        tabCount: Int,
        viewportStartPx: Int,
        viewportEndPx: Int,
        visibleItems: List<TabVisibleItemBounds>,
        edgePaddingPx: Int
    ): TabRevealPlan {
        if (tabCount <= 0 || selectedIndex !in 0 until tabCount) return TabRevealPlan.NoScroll
        val viewportWidth = (viewportEndPx - viewportStartPx).coerceAtLeast(0)
        if (viewportWidth <= 0 || visibleItems.isEmpty()) return TabRevealPlan.NoScroll

        val safePad = edgePaddingPx.coerceIn(0, viewportWidth / 4)
        val visible = visibleItems.firstOrNull { it.index == selectedIndex }
        if (visible != null) {
            val itemStart = visible.offsetPx
            val itemEnd = visible.offsetPx + visible.sizePx
            val minStart = viewportStartPx + safePad
            val maxEnd = viewportEndPx - safePad
            // If an unusually wide tab is wider than the inner band, align its start cleanly.
            if (visible.sizePx >= (maxEnd - minStart).coerceAtLeast(1)) {
                val delta = (itemStart - minStart).toFloat()
                return if (kotlin.math.abs(delta) < 1f) TabRevealPlan.NoScroll else TabRevealPlan.ScrollBy(delta)
            }
            return when {
                itemStart < minStart -> TabRevealPlan.ScrollBy((itemStart - minStart).toFloat())
                itemEnd > maxEnd -> TabRevealPlan.ScrollBy((itemEnd - maxEnd).toFloat())
                else -> TabRevealPlan.NoScroll
            }
        }

        val firstVisible = visibleItems.minByOrNull { it.index } ?: return TabRevealPlan.NoScroll
        val lastVisible = visibleItems.maxByOrNull { it.index } ?: return TabRevealPlan.NoScroll
        val avgWidth = (visibleItems.sumOf { it.sizePx } / visibleItems.size).coerceAtLeast(48)

        return if (selectedIndex < firstVisible.index) {
            TabRevealPlan.ScrollToItem(index = selectedIndex, offsetPx = -safePad)
        } else {
            val revealRightOffset = -((viewportWidth - avgWidth - safePad).coerceAtLeast(0))
            TabRevealPlan.ScrollToItem(index = selectedIndex, offsetPx = revealRightOffset)
        }
    }
}

/**
 * Single-source-of-truth Library pager coordinator:
 * 1. Reconciles active page ONLY on structural [dynamicTabKeys] changes (group switch, combine books, hide tab).
 * 2. Consumes explicit external jumps via [pendingTabKey] (Home category, Fanfic tag, Library search).
 * 3. Persists settled tab key ONLY once [pagerState] actually settles (never mid-animation).
 * 4. Saves `pagerState.targetPage` on dispose/rotation so mid-animation rotation lands on the tapped tab.
 */
@Composable
internal fun LibraryPagerNavigationCoordinator(
    pagerState: PagerState,
    dynamicTabs: List<LibraryGroupTab>,
    dynamicTabKeys: List<String>,
    groupMode: LibraryGroupMode,
    combineBooksAndNovels: Boolean,
    pendingTabKey: String?,
    savedTabKey: String?,
    onClearPendingTabKey: () -> Unit,
    onPersistSettledTab: (index: Int, key: String, mediaType: MediaType) -> Unit,
    onPersistDisposedTab: (index: Int, key: String) -> Unit
) {
    val latestTabs by rememberUpdatedState(dynamicTabs)
    val latestPendingKey by rememberUpdatedState(pendingTabKey)
    val latestSavedKey by rememberUpdatedState(savedTabKey)
    val prevTabKeysRef = remember { arrayOf(dynamicTabKeys) }

    LaunchedEffect(dynamicTabKeys, combineBooksAndNovels) {
        val prevKeys = prevTabKeysRef[0]
        if (prevKeys == dynamicTabKeys) return@LaunchedEffect
        prevTabKeysRef[0] = dynamicTabKeys
        if (latestPendingKey != null) return@LaunchedEffect
        val reconciled = LibraryTabNavigationPolicy.reconcileOnTabKeysChanged(
            previousTabKeys = prevKeys,
            newTabKeys = dynamicTabKeys,
            currentPage = pagerState.currentPage,
            targetPage = pagerState.targetPage,
            savedKey = latestSavedKey,
            combineBooksAndNovels = combineBooksAndNovels
        )
        if (reconciled.shouldScroll) {
            runCatching { pagerState.scrollToPage(reconciled.targetIndex) }
        }
        val resolvedTab = latestTabs.getOrNull(reconciled.targetIndex)
        if (resolvedTab != null) {
            onPersistSettledTab(
                reconciled.targetIndex,
                resolvedTab.key,
                resolvedTab.mediaTypeFilter ?: MediaType.ALL
            )
        }
    }

    LaunchedEffect(pendingTabKey, dynamicTabKeys, groupMode, combineBooksAndNovels) {
        val targetKey = pendingTabKey ?: return@LaunchedEffect
        if (LibraryTabNavigationPolicy.shouldDeferPendingKey(targetKey, groupMode)) {
            return@LaunchedEffect
        }
        val targetIdx = LibraryTabNavigationPolicy.resolveTabIndex(
            tabKeys = dynamicTabKeys,
            targetKey = targetKey,
            combineBooksAndNovels = combineBooksAndNovels
        )
        if (targetIdx >= 0) {
            if (pagerState.currentPage != targetIdx || pagerState.targetPage != targetIdx) {
                runCatching { pagerState.scrollToPage(targetIdx) }
            }
            val resolvedTab = latestTabs[targetIdx]
            onPersistSettledTab(targetIdx, resolvedTab.key, resolvedTab.mediaTypeFilter ?: MediaType.ALL)
        }
        onClearPendingTabKey()
    }

    LaunchedEffect(pagerState) {
        snapshotFlow {
            Triple(pagerState.isScrollInProgress, pagerState.settledPage, pagerState.currentPage)
        }.collect { (scrolling, settled, current) ->
            if (!scrolling && settled == current && latestPendingKey == null) {
                val activeTab = latestTabs.getOrNull(settled) ?: return@collect
                onPersistSettledTab(settled, activeTab.key, activeTab.mediaTypeFilter ?: MediaType.ALL)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (latestPendingKey == null) {
                val destIdx = pagerState.targetPage.coerceIn(0, (latestTabs.size - 1).coerceAtLeast(0))
                latestTabs.getOrNull(destIdx)?.key?.let { key ->
                    onPersistDisposedTab(destIdx, key)
                }
            }
        }
    }
}
