package com.omnitrack.app.ui.screens.reader

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.magnifier
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.ChapterHighlightIndex
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.LocatedAnnotation
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.tts.ReaderTtsUiState
import com.omnitrack.app.data.repository.MediaRepository
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Hosts the main EPUB reading canvas (gestures, LazyColumn block list, selection handles,
 * quick-bookmark tap zone, jump navigator bar, and status footer) outside `OmniReaderScreen`
 * so both composables stay comfortably below ART's 16,384 DEX instruction JIT ceiling.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReaderCanvasHost(
    activeSession: EpubBookSession,
    activeChapter: ParsedChapterContent,
    currentChapterIndex: Int,
    currentChapterProvider: () -> ParsedChapterContent?,
    currentChapterIndexProvider: () -> Int,
    bookIndex: EpubBookIndex?,
    overallProgressFraction: Float,
    liveReaderSettings: ReaderThemeSettings,
    onUpdateLiveSettings: (ReaderThemeSettings) -> Unit,
    canvasTextColor: Color,
    effectiveCanvasBg: Color,
    bodyFontFamily: FontFamily,
    fontRegistry: ReaderFontRegistry = ReaderFontRegistry.DEFAULT,
    compiledReplaceRules: List<CompiledReplaceRule>,
    chapterHighlightIndex: ChapterHighlightIndex,
    bookWideHighlights: List<ReaderHighlightEntity>,
    bookmarks: List<ReaderBookmarkEntity>,
    highlights: List<ReaderHighlightEntity>,
    isCurrentPositionBookmarked: Boolean,
    listState: LazyListState,
    selectionRegistry: ReaderSelectionLayoutRegistry,
    activeSelection: ActiveInPlaceSelection?,
    onActiveSelectionChange: (ActiveInPlaceSelection?) -> Unit,
    onLongPressDragStateChange: (isDragging: Boolean, rootTouch: Offset?) -> Unit,
    onDraggingSelectionHandleChange: (Boolean) -> Unit,
    activeJumpSession: ReaderJumpSession?,
    activeJumpSessionProvider: () -> ReaderJumpSession?,
    onActiveJumpSessionChange: (ReaderJumpSession?) -> Unit,
    activeJumpJobProvider: () -> Job?,
    onActiveJumpJobChange: (Job?) -> Unit,
    chapterSearchHitsCache: HashMap<String, List<LocatedAnnotation>>,
    flashJumpBlock: Pair<Int, Int>?,
    onFlashJumpBlock: (Pair<Int, Int>?) -> Unit,
    ttsState: ReaderTtsUiState,
    showTtsControls: Boolean,
    isTtsScreenLocked: Boolean,
    audiobookDockedHeightDp: androidx.compose.ui.unit.Dp = 0.dp,
    onFooterHeightChanged: (androidx.compose.ui.unit.Dp) -> Unit = {},
    onLeadingItemCountChanged: (Int) -> Unit = {},
    continuousResetNonce: Int = 0,
    hasPendingJumpScroll: Boolean = false,
    isAutoScrolling: Boolean,
    rollingBlindFraction: Float,
    pinchHudFontSize: Int?,
    onPinchHudFontSizeChange: (Int?) -> Unit,
    swipeOffsetX: Animatable<Float, AnimationVector1D>,
    swipeAlpha: Animatable<Float, AnimationVector1D>,
    chapterSwitchNestedScroll: NestedScrollConnection,
    onCanvasBoundsChanged: (rootTopY: Float, heightPx: Float) -> Unit,
    onGestureStartedAtEdges: (atTop: Boolean, atBottom: Boolean) -> Unit,
    lastChapterSwitchMsProvider: () -> Long,
    onLastChapterSwitchMsChange: (Long) -> Unit,
    onLoadedChapter: (chIdx: Int, loaded: ParsedChapterContent, destBlk: Int) -> Unit,
    onPromoteContinuousChapter: (loaded: ParsedChapterContent, blockIdx: Int, scrollOffsetPx: Int) -> Unit = { _, _, _ -> },
    onNavigateToChapter: (targetIdx: Int, blockIdx: Int, scrollOffsetPx: Int, scrollToBottom: Boolean) -> Unit,
    onJumpToAnnotationAndRepair: (
        chIdx: Int,
        blkIdx: Int,
        matchText: String,
        offPx: Int,
        locatorJson: String?,
        isBookmarkJump: Boolean,
        onRepair: suspend (Int, Int, Int, Int, String) -> Unit
    ) -> Unit,
    onReturnToList: (ReaderJumpSession) -> Unit,
    onToggleOverlayOrStopScroll: () -> Unit,
    onLinkClick: (href: String, label: String, anchorOffset: Offset) -> Unit,
    onLinkClickInChapter: ((chapterIndex: Int, href: String, label: String, anchorOffset: Offset) -> Unit)? = null,
    onTapHighlight: (highlight: ReaderHighlightEntity, hitBlockIdx: Int, hitStart: Int, hitEnd: Int, blockText: String, anchorOffset: Offset) -> Unit,
    onSelectExistingHighlight: (highlight: ReaderHighlightEntity, hitBlockIdx: Int, hitStart: Int, hitEnd: Int, blockText: String, anchorOffset: Offset) -> Unit,
    onStartSelection: (ActiveInPlaceSelection) -> Unit,
    onBeginTtsFingerScrub: () -> Unit = {},
    onMoveTtsFingerScrub: (blockIndex: Int, charOffset: Int) -> Boolean = { _, _ -> false },
    onCommitTtsFingerScrub: () -> Unit = {},
    onTtsScrubEdgePosChange: (Offset?) -> Unit = {},
    onToggleBookmark: () -> Unit,
    onOpenIllustration: (filePath: String) -> Unit,
    prefManager: PreferenceManager,
    repository: MediaRepository,
    scope: CoroutineScope,
    haptic: HapticFeedback,
    densityLocal: Density,
    modifier: Modifier = Modifier
) {
    val blocks = activeChapter.blocks
    var measuredFooterHeightDp by remember { mutableStateOf(44.dp) }
    val textAlign = when (com.omnitrack.app.data.reader.ReaderTypographyPolicy.alignmentMode(liveReaderSettings)) {
        com.omnitrack.app.data.reader.ReaderAlignmentMode.JUSTIFY -> TextAlign.Justify
        else -> TextAlign.Start
    }
    val baseFontStyle = if (liveReaderSettings.italicBody) FontStyle.Italic else FontStyle.Normal
    // Real print first-line indentation is applied via Compose ParagraphStyle(textIndent)
    // inside ReaderChapterBlockItem (respecting CSS text-indent: 0 without synthetic em-spaces).
    val indentPrefix = ""

    val latestSettings by rememberUpdatedState(liveReaderSettings)
    val latestSession by rememberUpdatedState(activeSession)
    val latestChapterIndex by rememberUpdatedState(currentChapterIndex)
    val latestSelection by rememberUpdatedState(activeSelection)
    val latestTtsState by rememberUpdatedState(ttsState)
    val latestTtsActive by rememberUpdatedState(ttsState.isActive)
    val latestTtsLocked by rememberUpdatedState(isTtsScreenLocked)
    val latestBeginTtsScrub by rememberUpdatedState(onBeginTtsFingerScrub)
    val latestMoveTtsScrub by rememberUpdatedState(onMoveTtsFingerScrub)
    val latestCommitTtsScrub by rememberUpdatedState(onCommitTtsFingerScrub)
    val latestTtsScrubEdgeChange by rememberUpdatedState(onTtsScrubEdgePosChange)
    var canvasRootPos by remember { mutableStateOf(Offset.Zero) }
    var localCanvasWidthPx by remember { mutableFloatStateOf(0f) }
    var localCanvasHeightPx by remember { mutableFloatStateOf(0f) }
    val latestCanvasRootPos by rememberUpdatedState(canvasRootPos)
    val latestLocalCanvasHeight by rememberUpdatedState(localCanvasHeightPx)
    val handleDragState = remember { SelectionHandleDragState() }
    val latestAllBlocks by rememberUpdatedState(blocks)
    val trailingSelectionRegistry = remember { ReaderSelectionLayoutRegistry() }
    val continuousEnabled = liveReaderSettings.continuousChapterScroll && !ttsState.isActive
    var windowChapters by remember(activeSession, continuousEnabled, continuousResetNonce) {
        mutableStateOf(listOf(activeChapter))
    }
    var pendingFrontShiftDelta by remember(activeSession, continuousEnabled, continuousResetNonce) {
        mutableStateOf(0)
    }
    // Guards silent active-chapter promotion while a programmatic jump or front-prepend shift
    // is waiting for LazyColumn's next layout pass (prevents stale firstVisibleItemIndex==0 from
    // flipping currentChapterIndex back to the newly prepended previous chapter!).
    var expectedPostShiftIndex by remember(activeSession, continuousEnabled, continuousResetNonce) {
        mutableIntStateOf(-1)
    }
    var suppressPromotionUntilMs by remember(activeSession, continuousEnabled, continuousResetNonce) {
        mutableLongStateOf(System.currentTimeMillis() + 300L)
    }
    val latestOnPromoteContinuous by rememberUpdatedState(onPromoteContinuousChapter)
    val latestOnDraggingHandleChange by rememberUpdatedState(onDraggingSelectionHandleChange)
    val latestActiveChapter by rememberUpdatedState(activeChapter)
    val latestHasPendingJump by rememberUpdatedState(hasPendingJumpScroll)
    var hasUserScrolledSinceReset by remember(activeSession, continuousResetNonce) { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress, continuousResetNonce) {
        if (listState.isScrollInProgress && !latestHasPendingJump) {
            hasUserScrolledSinceReset = true
        }
    }
    LaunchedEffect(hasPendingJumpScroll, continuousResetNonce) {
        if (!hasPendingJumpScroll) {
            // Post-jump settle grace window: allows backward pre-buffering to shift indices
            // cleanly without triggering a spurious chapter promotion back to a prepended chapter.
            suppressPromotionUntilMs = System.currentTimeMillis() + 350L
            hasUserScrolledSinceReset = false
        }
    }

    // Safety guard: if an external chapter change occurred without bumping continuousResetNonce,
    // snap windowChapters cleanly to activeChapter without any front shift.
    val effectiveWindowChapters = if (!continuousEnabled) {
        listOf(activeChapter)
    } else if (windowChapters.any { it.chapterIndex == activeChapter.chapterIndex }) {
        windowChapters
    } else {
        listOf(activeChapter)
    }

    val windowHighlightIndices = remember(effectiveWindowChapters, highlights, compiledReplaceRules) {
        effectiveWindowChapters.associate { ch ->
            if (ch.chapterIndex == activeChapter.chapterIndex) {
                ch.chapterIndex to chapterHighlightIndex
            } else {
                val chHls = highlights.filter { it.chapterIndex == ch.chapterIndex }
                ch.chapterIndex to com.omnitrack.app.data.reader.ReaderAnnotationLocator.buildChapterHighlightIndex(
                    blocks = ch.blocks,
                    chapterHighlights = chHls,
                    compiledReplaceRules = compiledReplaceRules
                )
            }
        }
    }

    // Report exact active-chapter start offset inside the continuous LazyColumn and apply any
    // stationary front prepend/trim shift in the exact same frame for zero pixel jump.
    androidx.compose.runtime.SideEffect {
        val activeStartOffset = if (continuousEnabled) {
            ReaderContinuousScrollPlanner.chapterStartItemIndex(effectiveWindowChapters, activeChapter.chapterIndex)
        } else 0
        onLeadingItemCountChanged(activeStartOffset)
        val shift = pendingFrontShiftDelta
        if (shift != 0) {
            pendingFrontShiftDelta = 0
            val adjustedIdx = (listState.firstVisibleItemIndex + shift).coerceAtLeast(0)
            expectedPostShiftIndex = adjustedIdx
            suppressPromotionUntilMs = System.currentTimeMillis() + 350L
            listState.requestScrollToItem(adjustedIdx, listState.firstVisibleItemScrollOffset)
        }
    }

    // Forward lookahead: continuously APPEND upcoming chapters at the bottom of the LazyColumn
    // (even mid-fling!). Appending never shifts existing indices and NEVER interrupts a 120Hz fling.
    LaunchedEffect(
        activeSession,
        continuousEnabled,
        continuousResetNonce,
        activeChapter.chapterIndex,
        windowChapters.lastOrNull()?.chapterIndex
    ) {
        if (!continuousEnabled) return@LaunchedEffect
        val totalCh = activeSession.chapters.size
        if (totalCh <= 1) return@LaunchedEffect
        var curWin = if (windowChapters.any { it.chapterIndex == activeChapter.chapterIndex }) {
            windowChapters
        } else {
            listOf(activeChapter).also { windowChapters = it }
        }
        val activeIdx = activeChapter.chapterIndex
        while (true) {
            val lastIdx = curWin.last().chapterIndex
            if (lastIdx >= totalCh - 1) break
            val aheadCount = lastIdx - activeIdx
            val aheadChapters = curWin.filter { it.chapterIndex > activeIdx }
            val aheadWords = aheadChapters.sumOf { it.wordCount.coerceAtLeast(1) }
            val aheadBlocks = aheadChapters.sumOf { it.blocks.size.coerceAtLeast(1) }
            val needMore = aheadCount < ReaderContinuousScrollPlanner.FORWARD_LOOKAHEAD_CHAPTERS ||
                (aheadCount < ReaderContinuousScrollPlanner.MAX_TRAILING_CHAPTERS &&
                    aheadWords < ReaderContinuousScrollPlanner.TRAILING_WORD_BUDGET &&
                    aheadBlocks < ReaderContinuousScrollPlanner.TRAILING_BLOCK_BUDGET)
            if (!needMore) break
            val nextIdx = lastIdx + 1
            val loadedNext = activeSession.getCachedChapter(nextIdx)
                ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { activeSession.loadChapter(nextIdx) }.getOrNull()
                } ?: break
            // Re-read current windowChapters in case a prepend happened concurrently
            val fresh = windowChapters
            if (fresh.none { it.chapterIndex == loadedNext.chapterIndex } &&
                fresh.lastOrNull()?.chapterIndex == nextIdx - 1
            ) {
                curWin = fresh + loadedNext
                windowChapters = curWin
            } else {
                break
            }
        }
    }

    // Backward pre-buffering & idle front trimming: runs ONLY when scroll is completely stationary
    // AND no programmatic jump scroll is pending, so flings NEVER stutter and chapter/TOC/link
    // jumps land cleanly before previous chapters prepend.
    LaunchedEffect(
        activeSession,
        continuousEnabled,
        continuousResetNonce,
        hasPendingJumpScroll,
        activeChapter.chapterIndex,
        windowChapters.firstOrNull()?.chapterIndex
    ) {
        if (!continuousEnabled || hasPendingJumpScroll) return@LaunchedEffect
        while (true) {
            if (!ReaderContinuousScrollPlanner.shouldAllowBackwardPrebuffer(
                    continuousEnabled = continuousEnabled,
                    hasPendingJumpScroll = latestHasPendingJump,
                    isScrollInProgress = listState.isScrollInProgress
                )
            ) {
                snapshotFlow {
                    ReaderContinuousScrollPlanner.shouldAllowBackwardPrebuffer(
                        continuousEnabled = continuousEnabled,
                        hasPendingJumpScroll = latestHasPendingJump,
                        isScrollInProgress = listState.isScrollInProgress
                    )
                }.first { it }
            }
            val curWin = windowChapters
            if (curWin.isEmpty()) break
            val firstChIdx = curWin.first().chapterIndex
            val activeIdx = latestActiveChapter.chapterIndex
            val behindCount = activeIdx - firstChIdx

            if (firstChIdx > 0 && behindCount < ReaderContinuousScrollPlanner.BACKWARD_BUFFER_CHAPTERS) {
                val prevIdx = firstChIdx - 1
                val loadedPrev = activeSession.getCachedChapter(prevIdx)
                    ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { activeSession.loadChapter(prevIdx) }.getOrNull()
                    } ?: break
                if (!ReaderContinuousScrollPlanner.shouldAllowBackwardPrebuffer(
                        continuousEnabled = continuousEnabled,
                        hasPendingJumpScroll = latestHasPendingJump,
                        isScrollInProgress = listState.isScrollInProgress
                    )
                ) {
                    snapshotFlow {
                        ReaderContinuousScrollPlanner.shouldAllowBackwardPrebuffer(
                            continuousEnabled = continuousEnabled,
                            hasPendingJumpScroll = latestHasPendingJump,
                            isScrollInProgress = listState.isScrollInProgress
                        )
                    }.first { it }
                }
                val fresh = windowChapters
                if (fresh.firstOrNull()?.chapterIndex == prevIdx + 1 &&
                    fresh.none { it.chapterIndex == loadedPrev.chapterIndex }
                ) {
                    val delta = ReaderContinuousScrollPlanner.frontChapterItemDelta(loadedPrev)
                    expectedPostShiftIndex = (listState.firstVisibleItemIndex + delta).coerceAtLeast(0)
                    suppressPromotionUntilMs = System.currentTimeMillis() + 350L
                    pendingFrontShiftDelta += delta
                    windowChapters = listOf(loadedPrev) + fresh
                } else {
                    break
                }
            } else if (behindCount > ReaderContinuousScrollPlanner.MAX_BEHIND_CHAPTERS_IDLE && curWin.size > 1) {
                val dropped = curWin.first()
                val delta = -ReaderContinuousScrollPlanner.frontChapterItemDelta(dropped)
                expectedPostShiftIndex = (listState.firstVisibleItemIndex + delta).coerceAtLeast(0)
                suppressPromotionUntilMs = System.currentTimeMillis() + 350L
                pendingFrontShiftDelta += delta
                windowChapters = curWin.drop(1)
            } else {
                break
            }
        }
    }

    // Silent active-chapter observer: updates chapter title/progress/active state as you glide
    // across dividers in either direction WITHOUT calling requestScrollToItem or stopping flings.
    LaunchedEffect(effectiveWindowChapters, continuousEnabled) {
        if (!continuousEnabled || effectiveWindowChapters.size <= 1) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { firstIdx ->
                val nowMs = System.currentTimeMillis()
                val expectedIdx = expectedPostShiftIndex
                val allowed = ReaderContinuousScrollPlanner.shouldAllowSilentPromotion(
                    hasUserScrolledSinceReset = hasUserScrolledSinceReset,
                    hasPendingJumpScroll = latestHasPendingJump,
                    hasActiveSelection = latestSelection != null,
                    pendingFrontShiftDelta = pendingFrontShiftDelta,
                    firstVisibleItemIndex = firstIdx,
                    expectedPostShiftIndex = expectedIdx,
                    isScrollInProgress = listState.isScrollInProgress,
                    nowMs = nowMs,
                    suppressPromotionUntilMs = suppressPromotionUntilMs
                )
                if (!allowed) {
                    if (expectedIdx >= 0 && kotlin.math.abs(firstIdx - expectedIdx) <= 1) {
                        expectedPostShiftIndex = -1
                    }
                    return@collect
                }
                if (expectedIdx >= 0) expectedPostShiftIndex = -1
                val visibleSpan = ReaderContinuousScrollPlanner.resolveVisibleWindowChapter(
                    firstVisibleItemIndex = firstIdx,
                    windowChapters = effectiveWindowChapters
                ) ?: return@collect
                if (visibleSpan.chapter.chapterIndex != latestActiveChapter.chapterIndex) {
                    onLeadingItemCountChanged(visibleSpan.startItemIndex)
                    // rawItemIdx = -1 signals silent in-window chapter update (NO requestScrollToItem!)
                    latestOnPromoteContinuous(visibleSpan.chapter, -1, 0)
                }
            }
    }
    val latestReplaceRules by rememberUpdatedState(compiledReplaceRules)
    val latestOnSelectionChange by rememberUpdatedState(onActiveSelectionChange)
    val magnifierLiftPx = with(densityLocal) { 64.dp.toPx() }
    val magnifierMinYPx = with(densityLocal) { 40.dp.toPx() }
    val magnifierHalfWidthPx = with(densityLocal) { 62.dp.toPx() }
    val magnifierSidePadPx = with(densityLocal) { 8.dp.toPx() }
    val snapMarginPx = with(densityLocal) { 12.dp.toPx() }

    val magnifierModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Modifier.magnifier(
            sourceCenter = { handleDragState.magnifierSourceInParent ?: Offset.Unspecified },
            magnifierCenter = {
                val src = handleDragState.magnifierSourceInParent
                if (src == null) Offset.Unspecified
                else {
                    val minX = magnifierHalfWidthPx + magnifierSidePadPx
                    val maxX = (localCanvasWidthPx - magnifierHalfWidthPx - magnifierSidePadPx).coerceAtLeast(minX)
                    Offset(
                        x = if (localCanvasWidthPx > minX * 2f) src.x.coerceIn(minX, maxX) else src.x,
                        y = (src.y - magnifierLiftPx).coerceAtLeast(magnifierMinYPx)
                    )
                }
            },
            zoom = 2.0f,
            size = DpSize(124.dp, 54.dp),
            cornerRadius = 12.dp,
            elevation = 6.dp
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                val w = coords.size.width.toFloat()
                val h = coords.size.height.toFloat()
                canvasRootPos = pos
                localCanvasWidthPx = w
                localCanvasHeightPx = h
                onCanvasBoundsChanged(pos.y, h)
            }
            .then(magnifierModifier)
            // Single unified parent PointerEventPass.Initial catcher for both selection handles:
            // consumes ONLY touches inside the asymmetric 72x72dp handle hit zones so scrolling
            // passes through untouched, with zero feedback jitter and zero handle stealing.
            .pointerInput(Unit) {
                val d = densityLocal.density
                val dragSlopPx = (viewConfiguration.touchSlop * 0.45f).coerceAtLeast(4f)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val curSel = latestSelection ?: return@awaitEachGesture
                    val (startTipRoot, endTipRoot) = selectionRegistry.resolveHandleTipsInRoot(curSel)
                    val (startCenterRoot, endCenterRoot) = selectionRegistry.resolveHandleGrabCentersInRoot(curSel)
                    val parentRoot = latestCanvasRootPos
                    val startTipLocal = startTipRoot?.minus(parentRoot)
                    val endTipLocal = endTipRoot?.minus(parentRoot)
                    val hitStart = ReaderSelectionHandleMath.hitTestHandle(down.position, startTipLocal, endTipLocal, d)
                        ?: return@awaitEachGesture
                    val grabbedTip = (if (hitStart) startTipLocal else endTipLocal) ?: return@awaitEachGesture
                    // Anchor grabDelta to the character's vertical center (not box.bottom) so 1px of
                    // downward jitter stays centered on the current line instead of jumping lines!
                    val grabbedCenterLocal = (if (hitStart) startCenterRoot else endCenterRoot)
                        ?.minus(parentRoot) ?: grabbedTip
                    down.consume()
                    val grabDelta = ReaderSelectionHandleMath.computeGrabDelta(grabbedCenterLocal, down.position)
                    // Notify synchronously BEFORE any edge auto-scroll frame runs so
                    // ReaderSideEffectsHost never clears the active selection mid-drag.
                    latestOnDraggingHandleChange(true)
                    handleDragState.activeHandle = hitStart
                    handleDragState.fixedAnchorBlock = if (hitStart) curSel.endBlockIndex else curSel.blockIndex
                    handleDragState.fixedAnchorOffset = if (hitStart) curSel.endBlockOffset else curSel.startOffset
                    handleDragState.grabDelta = grabDelta
                    handleDragState.initialFingerRootPos = parentRoot + down.position
                    handleDragState.hasMovedBeyondSlop = false
                    handleDragState.lastFingerRootPos = parentRoot + down.position
                    handleDragState.lastTargetRootPos = parentRoot + ReaderSelectionHandleMath.computeTargetTip(down.position, grabDelta)
                    handleDragState.lastHapticKey = null
                    val startMag = selectionRegistry.resolveMagnifierSourceInRoot(
                        blockIndex = if (hitStart) curSel.blockIndex else curSel.endBlockIndex,
                        charOffset = if (hitStart) curSel.startOffset else curSel.endBlockOffset,
                        isEnd = !hitStart
                    )
                    handleDragState.magnifierSourceInParent = startMag?.minus(parentRoot)
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            val activeCur = latestSelection ?: break
                            val curParentRoot = latestCanvasRootPos
                            if (!handleDragState.hasMovedBeyondSlop &&
                                kotlin.math.hypot(change.position.x - down.position.x, change.position.y - down.position.y) >= dragSlopPx
                            ) {
                                handleDragState.hasMovedBeyondSlop = true
                            }
                            val targetTipLocal = ReaderSelectionHandleMath.computeTargetTip(change.position, grabDelta)
                            val targetRoot = curParentRoot + targetTipLocal
                            handleDragState.lastFingerRootPos = curParentRoot + change.position
                            handleDragState.lastTargetRootPos = targetRoot
                            val hit = selectionRegistry.resolveCharAtRootPos(
                                rootPos = targetRoot,
                                fallbackBlockIndex = if (hitStart) activeCur.blockIndex else activeCur.endBlockIndex,
                                viewportTop = curParentRoot.y,
                                viewportBottom = curParentRoot.y + latestLocalCanvasHeight,
                                isStartHandle = hitStart,
                                snapMarginPx = snapMarginPx
                            ) ?: continue
                            if (hit != handleDragState.lastHapticKey) {
                                handleDragState.lastHapticKey = hit
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            latestOnSelectionChange(
                                selectionRegistry.buildSelectionBetween(
                                    anchorBlock = handleDragState.fixedAnchorBlock,
                                    anchorOffset = handleDragState.fixedAnchorOffset,
                                    focusBlock = hit.first,
                                    focusOffset = hit.second,
                                    base = activeCur,
                                    allBlocks = latestAllBlocks,
                                    compiledReplaceRules = latestReplaceRules
                                )
                            )
                            val effectivelyEnd = hit.first > handleDragState.fixedAnchorBlock ||
                                (hit.first == handleDragState.fixedAnchorBlock && hit.second > handleDragState.fixedAnchorOffset)
                            val magRoot = selectionRegistry.resolveMagnifierSourceInRoot(hit.first, hit.second, isEnd = effectivelyEnd)
                            handleDragState.magnifierSourceInParent = magRoot?.minus(curParentRoot) ?: targetTipLocal
                        }
                    } finally {
                        handleDragState.reset()
                        latestOnDraggingHandleChange(false)
                    }
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    onGestureStartedAtEdges(!listState.canScrollBackward, !listState.canScrollForward)
                }
            }
            .nestedScroll(chapterSwitchNestedScroll)
            .pointerInput(Unit) {
                val touchSlop = viewConfiguration.touchSlop
                val velocityTracker = VelocityTracker()
                val distThresholdPx = with(densityLocal) { 56.dp.toPx() }
                val flickMinDistPx = with(densityLocal) { 24.dp.toPx() }
                val flickVelPx = with(densityLocal) { 320.dp.toPx() }
                val exitSlidePx = with(densityLocal) { 160.dp.toPx() }
                val enterSlidePx = with(densityLocal) { 64.dp.toPx() }
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val gestureBlockedBySelection = latestSelection != null
                    var zoomAccum = 1f
                    var didPinch = false
                    var maxPointers = 1
                    var lockMode = 0 // 0=undecided, 1=horizontal_chapter, 2=vertical_passthrough
                    var dragX = 0f
                    var crossedSwipeThreshold = false
                    var isFingerScrubbingTts = false
                    velocityTracker.resetTracking()
                    velocityTracker.addPosition(firstDown.uptimeMillis, firstDown.position)

                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (latestTtsLocked) {
                                if (event.changes.none { it.pressed }) break
                                continue
                            }
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size > maxPointers) maxPointers = pressed.size

                            if (pressed.size >= 2) {
                                if (isFingerScrubbingTts) {
                                    isFingerScrubbingTts = false
                                    latestTtsScrubEdgeChange(null)
                                    latestCommitTtsScrub()
                                }
                                val z = event.calculateZoom()
                                if (z != 1f && !z.isNaN()) {
                                    didPinch = true
                                    lockMode = 2
                                    zoomAccum *= z
                                    var curSize = latestSettings.fontSizeSp.roundToInt()
                                    var changed = false
                                    while (zoomAccum >= 1.06f) {
                                        zoomAccum /= 1.06f
                                        val next = (curSize + 1).coerceIn(12, 42)
                                        if (next != curSize) { curSize = next; changed = true }
                                    }
                                    while (zoomAccum <= 0.94f) {
                                        zoomAccum /= 0.94f
                                        val next = (curSize - 1).coerceIn(12, 42)
                                        if (next != curSize) { curSize = next; changed = true }
                                    }
                                    onPinchHudFontSizeChange(curSize)
                                    if (changed) {
                                        onUpdateLiveSettings(latestSettings.copy(fontSizeSp = curSize.toFloat()))
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                            } else if (latestTtsActive && maxPointers == 1 && !gestureBlockedBySelection && latestSelection == null) {
                                val change = event.changes.firstOrNull { it.id == firstDown.id } ?: break
                                if (change.changedToUpIgnoreConsumed()) {
                                    if (isFingerScrubbingTts) {
                                        change.consume()
                                        isFingerScrubbingTts = false
                                        latestTtsScrubEdgeChange(null)
                                        latestCommitTtsScrub()
                                    }
                                    break
                                }
                                val dx = change.position.x - firstDown.position.x
                                val dy = change.position.y - firstDown.position.y
                                if (!isFingerScrubbingTts && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                                    isFingerScrubbingTts = true
                                    latestBeginTtsScrub()
                                }
                                if (isFingerScrubbingTts) {
                                    change.consume()
                                    val rootPos = latestCanvasRootPos + change.position
                                    latestTtsScrubEdgeChange(rootPos)
                                    val hit = selectionRegistry.resolveCharAtRootPos(
                                        rootPos = rootPos,
                                        fallbackBlockIndex = listState.firstVisibleItemIndex,
                                        viewportTop = latestCanvasRootPos.y,
                                        viewportBottom = latestCanvasRootPos.y + latestLocalCanvasHeight
                                    )
                                    if (hit != null && latestMoveTtsScrub(hit.first, hit.second)) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            } else if (maxPointers == 1 && !gestureBlockedBySelection && latestSelection == null && !latestTtsActive && latestSettings.chapterSwipeToSwitch) {
                                val change = event.changes.firstOrNull { it.id == firstDown.id } ?: break
                                if (change.changedToUpIgnoreConsumed()) {
                                    if (lockMode == 1) {
                                        change.consume()
                                        val vx = velocityTracker.calculateVelocity().x
                                        val s = latestSession
                                        val now = System.currentTimeMillis()
                                        val canGoNext = latestChapterIndex < s.chapters.lastIndex
                                        val canGoPrev = latestChapterIndex > 0
                                        val triggerNext = canGoNext && (dragX <= -distThresholdPx || (dragX <= -flickMinDistPx && vx <= -flickVelPx))
                                        val triggerPrev = canGoPrev && (dragX >= distThresholdPx || (dragX >= flickMinDistPx && vx >= flickVelPx))
                                        if (now - lastChapterSwitchMsProvider() > 400L && (triggerNext || triggerPrev)) {
                                            onLastChapterSwitchMsChange(now)
                                            if (!crossedSwipeThreshold) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            val targetIdx = if (triggerNext) latestChapterIndex + 1 else latestChapterIndex - 1
                                            val outDir = if (triggerNext) -exitSlidePx else exitSlidePx
                                            val inStart = if (triggerNext) enterSlidePx else -enterSlidePx
                                            scope.launch {
                                                launch {
                                                    swipeOffsetX.animateTo(
                                                        outDir,
                                                        tween(durationMillis = 110, easing = FastOutLinearInEasing)
                                                    )
                                                }
                                                swipeAlpha.animateTo(
                                                    0f,
                                                    tween(durationMillis = 110, easing = FastOutLinearInEasing)
                                                )
                                                onNavigateToChapter(targetIdx, 0, 0, false)
                                                swipeOffsetX.snapTo(inStart)
                                                launch {
                                                    swipeOffsetX.animateTo(
                                                        0f,
                                                        tween(durationMillis = 165, easing = FastOutSlowInEasing)
                                                    )
                                                }
                                                swipeAlpha.animateTo(
                                                    1f,
                                                    tween(durationMillis = 165, easing = FastOutSlowInEasing)
                                                )
                                            }
                                        } else {
                                            scope.launch {
                                                swipeOffsetX.animateTo(
                                                    0f,
                                                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                                                )
                                            }
                                        }
                                    }
                                    break
                                }
                                val dx = change.position.x - firstDown.position.x
                                val dy = change.position.y - firstDown.position.y
                                if (lockMode == 0) {
                                    if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.15f) {
                                        lockMode = 1
                                    } else if (abs(dy) > touchSlop * 1.2f) {
                                        lockMode = 2
                                    }
                                }
                                if (lockMode == 1) {
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    val s = latestSession
                                    val hasTarget = (dx < 0f && latestChapterIndex < s.chapters.lastIndex) ||
                                        (dx > 0f && latestChapterIndex > 0)
                                    dragX = if (hasTarget) dx * 0.48f else dx * 0.14f
                                    val nowCrossed = hasTarget && abs(dragX) >= distThresholdPx
                                    if (nowCrossed && !crossedSwipeThreshold) {
                                        crossedSwipeThreshold = true
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    } else if (!nowCrossed && crossedSwipeThreshold) {
                                        crossedSwipeThreshold = false
                                    }
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        swipeOffsetX.snapTo(dragX)
                                    }
                                }
                            }
                            if (event.changes.none { it.pressed }) break
                        }
                    } finally {
                        if (isFingerScrubbingTts) {
                            latestTtsScrubEdgeChange(null)
                            latestCommitTtsScrub()
                        }
                    }

                    if (didPinch) {
                        val toCommit = latestSettings
                        scope.launch {
                            prefManager.setReaderThemeSettings(toCommit)
                            delay(650L)
                            onPinchHudFontSizeChange(null)
                        }
                    }
                }
            }
    ) {
        val activeSearchSession = activeJumpSession?.takeIf { it.mode == ReaderJumpMode.SEARCH }
        val activeSearchQuery = activeSearchSession?.query
        val activeSearchCaseSens = activeSearchSession?.caseSensitive ?: false
        val activeSearchWholeWord = activeSearchSession?.wholeWord ?: false
        val activeSearchBlockIdx = activeSearchSession?.activeBlockIndex ?: -1
        val activeSearchPrimary = activeSearchSession?.let { s ->
            if (s.activeMatchStart >= 0 && s.activeMatchEnd > s.activeMatchStart) {
                s.activeMatchStart until s.activeMatchEnd
            } else null
        }

        CompositionLocalProvider(LocalOverscrollConfiguration provides null) {
            val latestBlankToggle by rememberUpdatedState(onToggleOverlayOrStopScroll)
            LazyColumn(
                state = listState,
                userScrollEnabled = !ttsState.isActive,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = swipeOffsetX.value
                        alpha = swipeAlpha.value
                    }
                    // Blank-canvas fallback tap (paragraph gaps, side margins, bottom empty space).
                    // Runs on PointerEventPass.Main ONLY for unconsumed taps so links, highlights,
                    // paragraphs, handles, and LazyColumn scrolling keep strict priority with zero
                    // double-toggling.
                    .pointerInput(Unit) {
                        val slop = viewConfiguration.touchSlop
                        val lpMs = viewConfiguration.longPressTimeoutMillis
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Main)
                            val downPos = down.position
                            var dragged = false
                            var upEv: androidx.compose.ui.input.pointer.PointerInputChange? = null
                            val finished = withTimeoutOrNull(lpMs) {
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Main)
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (ch.changedToUpIgnoreConsumed()) {
                                        upEv = ch
                                        break
                                    }
                                    if (kotlin.math.hypot(ch.position.x - downPos.x, ch.position.y - downPos.y) > slop) {
                                        dragged = true
                                        break
                                    }
                                }
                            }
                            if (finished != null && !dragged && upEv != null && !upEv!!.isConsumed) {
                                if (latestSelection != null) {
                                    latestOnSelectionChange(null)
                                } else {
                                    latestBlankToggle()
                                }
                            }
                        }
                    }
                    .displayCutoutPadding()
                    .padding(
                        bottom = computeNativeCanvasBottomPaddingDp(
                            footerHeightDp = measuredFooterHeightDp,
                            footerVisible = !(ttsState.isActive && showTtsControls) && !isTtsScreenLocked,
                            hasActiveJumpBar = activeJumpSession != null,
                            audiobookDockedHeightDp = audiobookDockedHeightDp,
                            ttsControlsVisible = ttsState.isActive && showTtsControls && !isTtsScreenLocked
                        )
                    ),
                contentPadding = PaddingValues(
                    start = liveReaderSettings.horizontalMarginDp.dp,
                    end = liveReaderSettings.horizontalMarginDp.dp,
                    top = 18.dp,
                    bottom = 36.dp
                ),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                effectiveWindowChapters.forEachIndexed { winIdx, ch ->
                    val isActiveWinCh = ch.chapterIndex == activeChapter.chapterIndex
                    val chBlocks = ch.blocks
                    val chHlIndex = windowHighlightIndices[ch.chapterIndex]
                    if (winIdx > 0) {
                        item(key = "continuous_divider_${ch.chapterIndex}") {
                            ReaderContinuousChapterDivider(
                                chapterTitle = ch.title,
                                textColor = canvasTextColor
                            )
                        }
                    }
                    itemsIndexed(
                        chBlocks,
                        key = { idx, _ -> "ch_${ch.chapterIndex}_$idx" }
                    ) { idx, block ->
                        val prevBlock = if (idx > 0) chBlocks[idx - 1] else null
                        val nextBlock = if (idx < chBlocks.lastIndex) chBlocks[idx + 1] else null
                        val isImg = block is EpubBlock.Illustration
                        val prevIsImg = prevBlock is EpubBlock.Illustration
                        val nextIsImg = nextBlock is EpubBlock.Illustration
                        val suppressAutoIndentAfter = prevBlock is EpubBlock.Heading || prevBlock is EpubBlock.Divider ||
                            (prevBlock is EpubBlock.Paragraph && prevBlock.isSceneDivider)
                        val gapAfter = if ((isImg && nextIsImg) || liveReaderSettings.usePublisherParagraphSpacing) 0.dp else liveReaderSettings.paragraphSpacingDp.dp
                        val blockHls = chHlIndex?.blockHighlightsByBlock?.get(idx).orEmpty()
                        val projectedHls = chHlIndex?.projectedByBlock?.get(idx)
                        Box(modifier = Modifier.fillMaxWidth().padding(bottom = gapAfter)) {
                            ReaderChapterBlockItem(
                                block = block,
                                blockIndex = idx,
                                settings = liveReaderSettings,
                                canvasTextColor = canvasTextColor,
                                bodyFontFamily = bodyFontFamily,
                                fontRegistry = fontRegistry,
                                suppressAutoIndentAfter = suppressAutoIndentAfter,
                                baseFontStyle = baseFontStyle,
                                textAlign = textAlign,
                                indentPrefix = indentPrefix,
                                compiledReplaceRules = compiledReplaceRules,
                                blockHighlights = blockHls,
                                projectedBlockHighlights = projectedHls,
                                bookWideHighlights = bookWideHighlights,
                                activeSelection = null,
                                selectionProvider = { if (isActiveWinCh) latestSelection else null },
                                selectionRegistry = if (isActiveWinCh) selectionRegistry else trailingSelectionRegistry,
                                activeSearchHighlightQuery = activeSearchQuery,
                                activeSearchCaseSensitive = activeSearchCaseSens,
                                activeSearchWholeWord = activeSearchWholeWord,
                                activeSearchPrimaryRange = if (isActiveWinCh && activeSearchBlockIdx == idx) activeSearchPrimary else null,
                                ttsSentenceRangeProvider = {
                                    if (!isActiveWinCh) null
                                    else {
                                        val st = latestTtsState
                                        st.currentSegment
                                            ?.takeIf { st.isActive && it.blockIndex == idx }
                                            ?.let { it.startOffsetInBlock until it.endOffsetInBlock }
                                    }
                                },
                                ttsWordRangeProvider = {
                                    if (!isActiveWinCh) null
                                    else {
                                        val st = latestTtsState
                                        st.currentSegment
                                            ?.takeIf {
                                                st.isActive &&
                                                    it.blockIndex == idx &&
                                                    st.activeWordStartInBlock >= 0 &&
                                                    st.activeWordEndInBlock > st.activeWordStartInBlock
                                            }
                                            ?.let { st.activeWordStartInBlock until st.activeWordEndInBlock }
                                    }
                                },
                                ttsHighlightColor = Color(liveReaderSettings.ttsHighlightColorArgb),
                                allBlocks = chBlocks,
                                isJumpFlashTarget = isActiveWinCh &&
                                    activeSearchSession == null &&
                                    flashJumpBlock?.let { (flashCh, flashBlk) ->
                                        if (flashCh != activeChapter.chapterIndex) return@let false
                                        if (idx == flashBlk) return@let true
                                        val jumpSes = activeJumpSession
                                        if (jumpSes != null && (jumpSes.mode == ReaderJumpMode.HIGHLIGHTS || jumpSes.mode == ReaderJumpMode.NOTES)) {
                                            val targetHlId = jumpSes.targetAt(jumpSes.currentIndex)?.highlightId ?: 0L
                                            val span = if (targetHlId > 0L) chapterHighlightIndex.spanById[targetHlId] else null
                                            span != null && idx in span.perBlockRanges.keys
                                        } else false
                                    } == true,
                                onLongPressDragStateChange = if (isActiveWinCh) onLongPressDragStateChange else { _, _ -> },
                                compactPrevImage = isImg && prevIsImg,
                                compactNextImage = isImg && nextIsImg,
                                onToggleOverlayOrStopScroll = onToggleOverlayOrStopScroll,
                                onLinkClick = { href, label, anchor ->
                                    if (onLinkClickInChapter != null) {
                                        onLinkClickInChapter(ch.chapterIndex, href, label, anchor)
                                    } else {
                                        onLinkClick(href, label, anchor)
                                    }
                                },
                                onTapHighlight = { hl, hitStart, hitEnd, blockText, anchor ->
                                    val isNote = !hl.noteText.isNullOrBlank() || !hl.imagePath.isNullOrBlank()
                                    if (isActiveWinCh || isNote) {
                                        onTapHighlight(hl, idx, hitStart, hitEnd, blockText, anchor)
                                    } else {
                                        latestOnPromoteContinuous(ch, -1, 0)
                                        onToggleOverlayOrStopScroll()
                                    }
                                },
                                onSelectExistingHighlight = { hl, hitStart, hitEnd, blockText, anchor ->
                                    if (isActiveWinCh) {
                                        onSelectExistingHighlight(hl, idx, hitStart, hitEnd, blockText, anchor)
                                    } else {
                                        latestOnPromoteContinuous(ch, -1, 0)
                                    }
                                },
                                onStartSelection = { sel ->
                                    if (isActiveWinCh) {
                                        onStartSelection(sel)
                                    } else {
                                        latestOnPromoteContinuous(ch, -1, 0)
                                    }
                                },
                                onUpdateSelection = if (isActiveWinCh) onActiveSelectionChange else { _ -> },
                                onClearSelection = { onActiveSelectionChange(null) },
                                onOpenIllustration = onOpenIllustration
                            )
                        }
                    }
                }
            }
        }

        // Purely visual Blue Pentagon Selection Handles Overlay (pointer capture lives on outer Box)
        ReaderSelectionHandlesOverlay(
            activeSelection = activeSelection,
            dragState = handleDragState,
            selectionRegistry = selectionRegistry,
            listState = listState,
            allBlocks = blocks,
            compiledReplaceRules = compiledReplaceRules,
            onUpdateSelection = onActiveSelectionChange,
            onDraggingChange = onDraggingSelectionHandleChange,
            modifier = Modifier.fillMaxSize()
        )

        if (isAutoScrolling && rollingBlindFraction > 0f) {
            ReaderRollingBlindOverlay(progressFraction = rollingBlindFraction)
        }

        // Pinch-to-zoom live font-size HUD at the bottom (clears docked audiobook & jump bar)
        val pinchBottomDp = computePinchHudBottomPaddingDp(
            footerHeightDp = measuredFooterHeightDp,
            audiobookDockedHeightDp = audiobookDockedHeightDp,
            hasActiveJumpBar = activeJumpSession != null
        )
        AnimatedVisibility(
            visible = pinchHudFontSize != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = pinchBottomDp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xDD1A1A1A))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Font Size ${pinchHudFontSize ?: liveReaderSettings.fontSizeSp.roundToInt()}",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Top-right corner quick-bookmark tap zone
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .size(56.dp)
                .clickable { if (!isTtsScreenLocked) onToggleBookmark() },
            contentAlignment = Alignment.TopEnd
        ) {
            if (isCurrentPositionBookmarked) {
                Icon(
                    imageVector = Icons.Filled.Bookmark,
                    contentDescription = "Bookmarked",
                    tint = Color.White,
                    modifier = Modifier.padding(top = 6.dp, end = 10.dp).size(22.dp)
                )
            }
        }

        // Persistent Bottom Jump Navigator Bar
        if (activeJumpSession != null) {
            ReaderJumpBarHost(
                jumpSes = activeJumpSession,
                activeJumpSession = activeJumpSessionProvider,
                onActiveJumpSessionChange = onActiveJumpSessionChange,
                activeJumpJob = activeJumpJobProvider,
                onActiveJumpJobChange = onActiveJumpJobChange,
                activeSession = activeSession,
                currentChapter = currentChapterProvider,
                currentChapterIndex = currentChapterIndexProvider,
                onLoadedChapter = onLoadedChapter,
                chapterSearchHitsCache = chapterSearchHitsCache,
                listState = listState,
                scope = scope,
                repository = repository,
                bookmarks = bookmarks,
                highlights = highlights,
                onFlashJumpBlock = onFlashJumpBlock,
                onJumpToAnnotationAndRepair = onJumpToAnnotationAndRepair,
                continuousLeadingOffsetProvider = {
                    if (continuousEnabled) {
                        ReaderContinuousScrollPlanner.chapterStartItemIndex(
                            effectiveWindowChapters,
                            activeChapter.chapterIndex
                        )
                    } else 0
                },
                onReturnToList = onReturnToList,
                onReturnToOrigin = { ses ->
                    onNavigateToChapter(ses.originChapterIndex, ses.originBlockIndex, ses.originScrollOffsetPx, false)
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .then(if (audiobookDockedHeightDp > 0.dp) Modifier.navigationBarsPadding() else Modifier)
                    .padding(
                        bottom = computeJumpBarBottomPaddingDp(
                            footerHeightDp = measuredFooterHeightDp,
                            audiobookDockedHeightDp = audiobookDockedHeightDp,
                            defaultUndockedDp = 36.dp
                        )
                    )
            )
        }

        // Compact 2-tier OLED bottom status footer (reflects live chapter even mid-continuous-scroll)
        val liveSpan = if (continuousEnabled) {
            ReaderContinuousScrollPlanner.resolveVisibleWindowChapter(
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                windowChapters = effectiveWindowChapters
            )
        } else null
        val displayChapter = liveSpan?.chapter ?: activeChapter
        val displayLeadingOffset = liveSpan?.startItemIndex ?: 0
        val displayBlockWeights = remember(displayChapter) {
            com.omnitrack.app.data.reader.ReaderProgressCalculator.computeBlockWeights(displayChapter.blocks)
        }
        val effectiveMetricLineHeight = com.omnitrack.app.data.reader.ReaderTypographyPolicy.effectiveLineHeightForMetrics(liveReaderSettings)
        val measuredBlockHeights = remember(
            displayChapter.chapterIndex,
            displayChapter.blocks.size,
            liveReaderSettings.fontSizeSp,
            effectiveMetricLineHeight,
            liveReaderSettings.horizontalMarginDp,
            liveReaderSettings.usePublisherParagraphSpacing,
            liveReaderSettings.paragraphSpacingDp,
            liveReaderSettings.paragraphIndentMode,
            liveReaderSettings.textAlignMode,
            liveReaderSettings.overrideFontName,
            localCanvasWidthPx.roundToInt()
        ) {
            IntArray(displayChapter.blocks.size)
        }
        var calibratedWordsPerScreen by remember(
            liveReaderSettings.fontSizeSp,
            effectiveMetricLineHeight,
            liveReaderSettings.horizontalMarginDp,
            liveReaderSettings.usePublisherParagraphSpacing,
            liveReaderSettings.paragraphSpacingDp,
            liveReaderSettings.overrideFontName,
            localCanvasWidthPx.roundToInt(),
            localCanvasHeightPx.roundToInt()
        ) {
            mutableStateOf(0.0)
        }
        val screenMetrics = computeNativeLazyListScreenMetrics(
            listState = listState,
            leadingOffset = displayLeadingOffset,
            blockWeights = displayBlockWeights,
            measuredItemHeights = measuredBlockHeights
        )
        val viewportWidthDp = with(densityLocal) { localCanvasWidthPx.toDp().value }
        val viewportHeightDp = with(densityLocal) {
            (screenMetrics.viewportHeightPx.takeIf { it > 1.0 }?.toFloat() ?: localCanvasHeightPx).toDp().value
        }
        val fallbackWordsPerScreen = com.omnitrack.app.data.reader.ReaderProgressCalculator.estimateWordsPerScreen(
            viewportWidthDp = viewportWidthDp,
            viewportHeightDp = viewportHeightDp,
            fontSizeSp = liveReaderSettings.fontSizeSp,
            lineHeightMultiplier = effectiveMetricLineHeight,
            horizontalMarginDp = liveReaderSettings.horizontalMarginDp.toFloat()
        )
        val nativeVertPadPx = with(densityLocal) { (18.dp + 36.dp).toPx().toDouble() }
        val nativeLineHeightPx = with(densityLocal) {
            (liveReaderSettings.fontSizeSp * effectiveMetricLineHeight).sp.toPx().toDouble()
        }
        val progressStats = com.omnitrack.app.data.reader.ReaderProgressCalculator.computeFooterStats(
            chapterIndex = displayChapter.chapterIndex,
            chapterFraction = screenMetrics.chapterFraction,
            chapterWordCount = displayChapter.wordCount,
            chapterWordCounts = bookIndex?.chapterWordCounts,
            totalWordsOverride = bookIndex?.totalWords ?: 0,
            totalChapters = activeSession.chapters.size.coerceAtLeast(1),
            fallbackBookFraction = overallProgressFraction,
            chapterHeightPx = screenMetrics.chapterHeightPx,
            viewportHeightPx = screenMetrics.viewportHeightPx,
            scrollTopPx = screenMetrics.scrollTopPx,
            verticalPaddingPx = nativeVertPadPx,
            lineHeightPx = nativeLineHeightPx,
            calibratedWordsPerScreen = calibratedWordsPerScreen,
            fallbackWordsPerScreen = fallbackWordsPerScreen
        )
        LaunchedEffect(progressStats.measuredWordsPerScreen) {
            if (progressStats.measuredWordsPerScreen > 0.0 &&
                kotlin.math.abs(progressStats.measuredWordsPerScreen - calibratedWordsPerScreen) > 0.5
            ) {
                calibratedWordsPerScreen = progressStats.measuredWordsPerScreen
            }
        }

        if (!(ttsState.isActive && showTtsControls) && !isTtsScreenLocked) {
            ReaderBottomStatusFooter(
                chapterTitle = displayChapter.title,
                chMinsLeft = progressStats.chMinsLeft,
                bookMinsLeft = progressStats.bookMinsLeft,
                curChPage = progressStats.curChPage,
                chPages = progressStats.chPages,
                currentPage = progressStats.currentPage,
                totalPages = progressStats.totalPages,
                backgroundColor = effectiveCanvasBg,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onGloballyPositioned { coords ->
                        val hDp = with(densityLocal) { coords.size.height.toDp() }
                        if (hDp > 0.dp) {
                            measuredFooterHeightDp = hDp
                            onFooterHeightChanged(hDp)
                        }
                    }
            )
        }
    }
}
