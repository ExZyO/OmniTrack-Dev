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
        onRepair: suspend (Int, Int, Int, Int, String) -> Unit
    ) -> Unit,
    onReturnToList: (ReaderJumpSession) -> Unit,
    onToggleOverlayOrStopScroll: () -> Unit,
    onLinkClick: (href: String, label: String, anchorOffset: Offset) -> Unit,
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
    val textAlign = if (liveReaderSettings.textJustified) TextAlign.Justify else TextAlign.Start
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
    var localCanvasHeightPx by remember { mutableFloatStateOf(0f) }
    val latestCanvasRootPos by rememberUpdatedState(canvasRootPos)
    val latestLocalCanvasHeight by rememberUpdatedState(localCanvasHeightPx)
    val handleDragState = remember { SelectionHandleDragState() }
    val latestAllBlocks by rememberUpdatedState(blocks)
    val trailingSelectionRegistry = remember { ReaderSelectionLayoutRegistry() }
    val continuousEnabled = liveReaderSettings.continuousChapterScroll && !ttsState.isActive
    var leadingChapter by remember(activeSession, continuousEnabled) {
        mutableStateOf(
            if (continuousEnabled && activeChapter.chapterIndex > 0) {
                activeSession.getCachedChapter(activeChapter.chapterIndex - 1)
            } else null
        )
    }
    var trailingChapters by remember { mutableStateOf<List<ParsedChapterContent>>(emptyList()) }
    var lastAppliedLeadingCount by remember { mutableStateOf(0) }
    var lastAppliedChapterIndex by remember { mutableStateOf(-1) }
    val latestOnPromoteContinuous by rememberUpdatedState(onPromoteContinuousChapter)
    val latestOnDraggingHandleChange by rememberUpdatedState(onDraggingSelectionHandleChange)
    val latestActiveChapter by rememberUpdatedState(activeChapter)
    var suppressContinuousPromoUntilMs by remember { mutableStateOf(0L) }

    val effectiveLeading = if (continuousEnabled && leadingChapter?.chapterIndex == activeChapter.chapterIndex - 1) leadingChapter else null
    val leadingItemCount = ReaderContinuousScrollPlanner.leadingItemCount(effectiveLeading)
    val leadingHighlightIndex = remember(effectiveLeading?.chapterIndex, highlights, compiledReplaceRules) {
        val lead = effectiveLeading
        if (lead == null) null
        else {
            val chHls = highlights.filter { it.chapterIndex == lead.chapterIndex }
            com.omnitrack.app.data.reader.ReaderAnnotationLocator.buildChapterHighlightIndex(
                blocks = lead.blocks,
                chapterHighlights = chHls,
                compiledReplaceRules = compiledReplaceRules
            )
        }
    }
    val trailingHighlightIndices = remember(trailingChapters, highlights, compiledReplaceRules) {
        if (trailingChapters.isEmpty()) emptyMap()
        else trailingChapters.associate { trailCh ->
            val chHls = highlights.filter { it.chapterIndex == trailCh.chapterIndex }
            trailCh.chapterIndex to com.omnitrack.app.data.reader.ReaderAnnotationLocator.buildChapterHighlightIndex(
                blocks = trailCh.blocks,
                chapterHighlights = chHls,
                compiledReplaceRules = compiledReplaceRules
            )
        }
    }

    // Keep exact visual pixel position locked whenever the leading chapter attaches or detaches
    // so the screen NEVER shifts or jumps by even 1 pixel, and report offset to parent state.
    androidx.compose.runtime.SideEffect {
        onLeadingItemCountChanged(leadingItemCount)
        if (activeChapter.chapterIndex != lastAppliedChapterIndex) {
            // External chapter jump (TOC / Search / Bookmark / cold open): listState is already
            // positioned relative to activeChapter block 0, so only shift forward if a leading
            // chapter is already attached — NEVER subtract the previous chapter's leading count.
            lastAppliedChapterIndex = activeChapter.chapterIndex
            lastAppliedLeadingCount = leadingItemCount
            if (leadingItemCount > 0) {
                val adjustedIdx = (listState.firstVisibleItemIndex + leadingItemCount).coerceAtLeast(0)
                listState.requestScrollToItem(adjustedIdx, listState.firstVisibleItemScrollOffset)
            }
        } else if (leadingItemCount != lastAppliedLeadingCount) {
            val delta = leadingItemCount - lastAppliedLeadingCount
            lastAppliedLeadingCount = leadingItemCount
            val adjustedIdx = (listState.firstVisibleItemIndex + delta).coerceAtLeast(0)
            listState.requestScrollToItem(adjustedIdx, listState.firstVisibleItemScrollOffset)
        }
    }

    LaunchedEffect(activeSession, activeChapter.chapterIndex, continuousEnabled) {
        if (!continuousEnabled) {
            leadingChapter = null
            trailingChapters = emptyList()
            return@LaunchedEffect
        }
        val prevIdx = activeChapter.chapterIndex - 1
        if (prevIdx >= 0) {
            if (leadingChapter?.chapterIndex != prevIdx) {
                val cached = activeSession.getCachedChapter(prevIdx)
                val loadedPrev = cached ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { activeSession.loadChapter(prevIdx) }.getOrNull()
                }
                // Never interrupt an active finger fling when attaching an async-loaded leading chapter!
                if (loadedPrev != null && listState.isScrollInProgress) {
                    snapshotFlow { listState.isScrollInProgress }.first { !it }
                }
                leadingChapter = loadedPrev
            }
        } else {
            leadingChapter = null
        }

        trailingChapters = ReaderContinuousScrollPlanner.loadTrailingChapters(
            activeChapterIndex = activeChapter.chapterIndex,
            totalChapters = activeSession.chapters.size,
            loadChapter = { idx -> activeSession.loadChapter(idx) }
        )
    }

    LaunchedEffect(activeChapter.chapterIndex, blocks.size, effectiveLeading, trailingChapters, continuousEnabled) {
        if (!continuousEnabled) return@LaunchedEffect
        snapshotFlow {
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                listState.isScrollInProgress
            )
        }
            .distinctUntilChanged()
            .collect { (firstIdx, firstOff, scrolling) ->
                if (latestSelection != null) return@collect
                if (System.currentTimeMillis() < suppressContinuousPromoUntilMs) return@collect
                val promo = ReaderContinuousScrollPlanner.resolveWindowTarget(
                    firstVisibleItemIndex = firstIdx,
                    firstVisibleItemScrollOffset = firstOff,
                    leadingChapter = effectiveLeading,
                    activeBlocksCount = blocks.size,
                    trailingChapters = trailingChapters
                ) ?: return@collect
                if (ReaderContinuousScrollPlanner.shouldPromoteNow(
                        target = promo,
                        isScrollInProgress = scrolling,
                        trailingCount = trailingChapters.size,
                        totalChapters = activeSession.chapters.size
                    )
                ) {
                    suppressContinuousPromoUntilMs = System.currentTimeMillis() + 350L
                    val curCh = latestActiveChapter
                    if (promo.isLeading) {
                        // Moving backward into leadingChapter: keep curCh synchronously below it
                        // as first trailing chapter, and reset leadingChapter to null while N-2 loads.
                        trailingChapters = listOf(curCh) + trailingChapters.filter { it.chapterIndex > curCh.chapterIndex }.take(1)
                        leadingChapter = null
                        lastAppliedChapterIndex = promo.chapter.chapterIndex
                        lastAppliedLeadingCount = 0
                        latestOnPromoteContinuous(promo.chapter, promo.blockIndex, promo.scrollOffsetPx)
                    } else {
                        // Moving forward into trailingChapter: keep curCh synchronously above it
                        // as the new leadingChapter so upward scroll back into curCh stays instant!
                        val newLead = if (promo.trailingPosition == 0) curCh else trailingChapters.getOrNull(promo.trailingPosition - 1)
                        val newLeadCount = ReaderContinuousScrollPlanner.leadingItemCount(newLead)
                        leadingChapter = newLead
                        lastAppliedChapterIndex = promo.chapter.chapterIndex
                        lastAppliedLeadingCount = newLeadCount
                        trailingChapters = trailingChapters.drop(promo.trailingPosition + 1)
                        latestOnPromoteContinuous(promo.chapter, newLeadCount + promo.blockIndex, promo.scrollOffsetPx)
                    }
                }
            }
    }
    val latestReplaceRules by rememberUpdatedState(compiledReplaceRules)
    val latestOnSelectionChange by rememberUpdatedState(onActiveSelectionChange)
    val magnifierLiftPx = with(densityLocal) { 64.dp.toPx() }
    val magnifierMinYPx = with(densityLocal) { 40.dp.toPx() }
    val snapMarginPx = with(densityLocal) { 12.dp.toPx() }

    val magnifierModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Modifier.magnifier(
            sourceCenter = { handleDragState.magnifierSourceInParent ?: Offset.Unspecified },
            magnifierCenter = {
                val src = handleDragState.magnifierSourceInParent
                if (src == null) Offset.Unspecified
                else Offset(src.x, (src.y - magnifierLiftPx).coerceAtLeast(magnifierMinYPx))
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
                val h = coords.size.height.toFloat()
                canvasRootPos = pos
                localCanvasHeightPx = h
                onCanvasBoundsChanged(pos.y, h)
            }
            .then(magnifierModifier)
            // Single unified parent PointerEventPass.Initial catcher for both selection handles:
            // consumes ONLY touches inside the asymmetric 72x72dp handle hit zones so scrolling
            // passes through untouched, with zero feedback jitter and zero handle stealing.
            .pointerInput(Unit) {
                val d = densityLocal.density
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val curSel = latestSelection ?: return@awaitEachGesture
                    val (startTipRoot, endTipRoot) = selectionRegistry.resolveHandleTipsInRoot(curSel)
                    val parentRoot = latestCanvasRootPos
                    val startTipLocal = startTipRoot?.minus(parentRoot)
                    val endTipLocal = endTipRoot?.minus(parentRoot)
                    val hitStart = ReaderSelectionHandleMath.hitTestHandle(down.position, startTipLocal, endTipLocal, d)
                        ?: return@awaitEachGesture
                    val grabbedTip = (if (hitStart) startTipLocal else endTipLocal) ?: return@awaitEachGesture
                    down.consume()
                    val grabDelta = ReaderSelectionHandleMath.computeGrabDelta(grabbedTip, down.position)
                    // Notify synchronously BEFORE any edge auto-scroll frame runs so
                    // ReaderSideEffectsHost never clears the active selection mid-drag.
                    latestOnDraggingHandleChange(true)
                    handleDragState.activeHandle = hitStart
                    handleDragState.fixedAnchorBlock = if (hitStart) curSel.endBlockIndex else curSel.blockIndex
                    handleDragState.fixedAnchorOffset = if (hitStart) curSel.endBlockOffset else curSel.startOffset
                    handleDragState.grabDelta = grabDelta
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
                            val magRoot = selectionRegistry.resolveMagnifierSourceInRoot(hit.first, hit.second, isEnd = !hitStart)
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
                        bottom = when {
                            ttsState.isActive && showTtsControls && !isTtsScreenLocked -> 216.dp
                            activeJumpSession != null -> 86.dp + audiobookDockedHeightDp
                            else -> 34.dp + audiobookDockedHeightDp
                        }
                    ),
                contentPadding = PaddingValues(
                    start = liveReaderSettings.horizontalMarginDp.dp,
                    end = liveReaderSettings.horizontalMarginDp.dp,
                    top = 18.dp,
                    bottom = 36.dp
                ),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                if (effectiveLeading != null) {
                    val leadBlocks = effectiveLeading.blocks
                    val leadHlIndex = leadingHighlightIndex
                    itemsIndexed(
                        leadBlocks,
                        key = { lIdx, _ -> "ch_${effectiveLeading.chapterIndex}_$lIdx" }
                    ) { lIdx, lBlock ->
                        val prevL = if (lIdx > 0) leadBlocks[lIdx - 1] else null
                        val nextL = if (lIdx < leadBlocks.lastIndex) leadBlocks[lIdx + 1] else null
                        val isImgL = lBlock is EpubBlock.Illustration
                        val prevIsImgL = prevL is EpubBlock.Illustration
                        val nextIsImgL = nextL is EpubBlock.Illustration
                        val suppressIndentL = prevL is EpubBlock.Heading || prevL is EpubBlock.Divider ||
                            (prevL is EpubBlock.Paragraph && prevL.isSceneDivider)
                        val gapAfterL = if (isImgL && nextIsImgL) 0.dp else liveReaderSettings.paragraphSpacingDp.dp
                        Box(modifier = Modifier.fillMaxWidth().padding(bottom = gapAfterL)) {
                            ReaderChapterBlockItem(
                                block = lBlock,
                                blockIndex = lIdx,
                                settings = liveReaderSettings,
                                canvasTextColor = canvasTextColor,
                                bodyFontFamily = bodyFontFamily,
                                fontRegistry = fontRegistry,
                                suppressAutoIndentAfter = suppressIndentL,
                                baseFontStyle = baseFontStyle,
                                textAlign = textAlign,
                                indentPrefix = indentPrefix,
                                compiledReplaceRules = compiledReplaceRules,
                                blockHighlights = leadHlIndex?.blockHighlightsByBlock?.get(lIdx).orEmpty(),
                                projectedBlockHighlights = leadHlIndex?.projectedByBlock?.get(lIdx),
                                bookWideHighlights = bookWideHighlights,
                                activeSelection = null,
                                selectionProvider = { null },
                                selectionRegistry = trailingSelectionRegistry,
                                activeSearchHighlightQuery = activeSearchQuery,
                                activeSearchCaseSensitive = activeSearchCaseSens,
                                activeSearchWholeWord = activeSearchWholeWord,
                                activeSearchPrimaryRange = null,
                                ttsSentenceRangeProvider = { null },
                                ttsWordRangeProvider = { null },
                                ttsHighlightColor = Color(liveReaderSettings.ttsHighlightColorArgb),
                                allBlocks = leadBlocks,
                                isJumpFlashTarget = false,
                                onLongPressDragStateChange = { _, _ -> },
                                compactPrevImage = isImgL && prevIsImgL,
                                compactNextImage = isImgL && nextIsImgL,
                                onToggleOverlayOrStopScroll = onToggleOverlayOrStopScroll,
                                onLinkClick = onLinkClick,
                                onTapHighlight = { _, _, _, _, _ -> onToggleOverlayOrStopScroll() },
                                onSelectExistingHighlight = { _, _, _, _, _ -> },
                                onStartSelection = {
                                    trailingChapters = listOf(activeChapter) + trailingChapters.take(1)
                                    leadingChapter = null
                                    lastAppliedLeadingCount = 0
                                    latestOnPromoteContinuous(effectiveLeading, lIdx, 0)
                                },
                                onUpdateSelection = {},
                                onClearSelection = { onActiveSelectionChange(null) },
                                onOpenIllustration = onOpenIllustration
                            )
                        }
                    }
                    item(key = "continuous_divider_${activeChapter.chapterIndex}") {
                        ReaderContinuousChapterDivider(
                            chapterTitle = activeChapter.title,
                            textColor = canvasTextColor
                        )
                    }
                }
                itemsIndexed(blocks, key = { idx, _ -> "ch_${activeChapter.chapterIndex}_$idx" }) { idx, block ->
                    val prevBlock = if (idx > 0) blocks[idx - 1] else null
                    val nextBlock = if (idx < blocks.lastIndex) blocks[idx + 1] else null
                    val isImg = block is EpubBlock.Illustration
                    val prevIsImg = prevBlock is EpubBlock.Illustration
                    val nextIsImg = nextBlock is EpubBlock.Illustration
                    val suppressAutoIndentAfter = prevBlock is EpubBlock.Heading || prevBlock is EpubBlock.Divider ||
                        (prevBlock is EpubBlock.Paragraph && prevBlock.isSceneDivider)
                    val gapAfter = if (isImg && nextIsImg) 0.dp else liveReaderSettings.paragraphSpacingDp.dp
                    val blockHls = chapterHighlightIndex.blockHighlightsByBlock[idx].orEmpty()
                    val projectedHls = chapterHighlightIndex.projectedByBlock[idx]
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
                            selectionProvider = { latestSelection },
                            selectionRegistry = selectionRegistry,
                            activeSearchHighlightQuery = activeSearchQuery,
                            activeSearchCaseSensitive = activeSearchCaseSens,
                            activeSearchWholeWord = activeSearchWholeWord,
                            activeSearchPrimaryRange = if (activeSearchBlockIdx == idx) activeSearchPrimary else null,
                            ttsSentenceRangeProvider = {
                                val st = latestTtsState
                                st.currentSegment
                                    ?.takeIf { st.isActive && it.blockIndex == idx }
                                    ?.let { it.startOffsetInBlock until it.endOffsetInBlock }
                            },
                            ttsWordRangeProvider = {
                                val st = latestTtsState
                                st.currentSegment
                                    ?.takeIf {
                                        st.isActive &&
                                            it.blockIndex == idx &&
                                            st.activeWordStartInBlock >= 0 &&
                                            st.activeWordEndInBlock > st.activeWordStartInBlock
                                    }
                                    ?.let { st.activeWordStartInBlock until st.activeWordEndInBlock }
                            },
                            ttsHighlightColor = Color(liveReaderSettings.ttsHighlightColorArgb),
                            allBlocks = blocks,
                            isJumpFlashTarget = activeSearchSession == null &&
                                flashJumpBlock?.let { (flashCh, flashBlk) ->
                                    if (flashCh != activeChapter.chapterIndex) return@let false
                                    if (idx == flashBlk) return@let true
                                    // Multi-paragraph highlight jump: flash ALL blocks spanned by the active highlight/note!
                                    val jumpSes = activeJumpSession
                                    if (jumpSes != null && (jumpSes.mode == ReaderJumpMode.HIGHLIGHTS || jumpSes.mode == ReaderJumpMode.NOTES)) {
                                        val targetHlId = jumpSes.targetAt(jumpSes.currentIndex)?.highlightId ?: 0L
                                        val span = if (targetHlId > 0L) chapterHighlightIndex.spanById[targetHlId] else null
                                        span != null && idx in span.perBlockRanges.keys
                                    } else false
                                } == true,
                            onLongPressDragStateChange = onLongPressDragStateChange,
                            compactPrevImage = isImg && prevIsImg,
                            compactNextImage = isImg && nextIsImg,
                            onToggleOverlayOrStopScroll = onToggleOverlayOrStopScroll,
                            onLinkClick = onLinkClick,
                            onTapHighlight = { hl, hitStart, hitEnd, blockText, anchor ->
                                onTapHighlight(hl, idx, hitStart, hitEnd, blockText, anchor)
                            },
                            onSelectExistingHighlight = { hl, hitStart, hitEnd, blockText, anchor ->
                                onSelectExistingHighlight(hl, idx, hitStart, hitEnd, blockText, anchor)
                            },
                            onStartSelection = onStartSelection,
                            onUpdateSelection = onActiveSelectionChange,
                            onClearSelection = { onActiveSelectionChange(null) },
                            onOpenIllustration = onOpenIllustration
                        )
                    }
                }
                if (continuousEnabled && trailingChapters.isNotEmpty()) {
                    trailingChapters.forEach { trailCh ->
                        val trailBlocks = trailCh.blocks
                        val trailHlIndex = trailingHighlightIndices[trailCh.chapterIndex]
                        item(key = "continuous_divider_${trailCh.chapterIndex}") {
                            ReaderContinuousChapterDivider(
                                chapterTitle = trailCh.title,
                                textColor = canvasTextColor
                            )
                        }
                        itemsIndexed(
                            trailBlocks,
                            key = { tIdx, _ -> "ch_${trailCh.chapterIndex}_$tIdx" }
                        ) { tIdx, tBlock ->
                            val prevT = if (tIdx > 0) trailBlocks[tIdx - 1] else null
                            val nextT = if (tIdx < trailBlocks.lastIndex) trailBlocks[tIdx + 1] else null
                            val isImgT = tBlock is EpubBlock.Illustration
                            val prevIsImgT = prevT is EpubBlock.Illustration
                            val nextIsImgT = nextT is EpubBlock.Illustration
                            val suppressIndentT = prevT is EpubBlock.Heading || prevT is EpubBlock.Divider ||
                                (prevT is EpubBlock.Paragraph && prevT.isSceneDivider)
                            val gapAfterT = if (isImgT && nextIsImgT) 0.dp else liveReaderSettings.paragraphSpacingDp.dp
                            Box(modifier = Modifier.fillMaxWidth().padding(bottom = gapAfterT)) {
                                ReaderChapterBlockItem(
                                    block = tBlock,
                                    blockIndex = tIdx,
                                    settings = liveReaderSettings,
                                    canvasTextColor = canvasTextColor,
                                    bodyFontFamily = bodyFontFamily,
                                    fontRegistry = fontRegistry,
                                    suppressAutoIndentAfter = suppressIndentT,
                                    baseFontStyle = baseFontStyle,
                                    textAlign = textAlign,
                                    indentPrefix = indentPrefix,
                                    compiledReplaceRules = compiledReplaceRules,
                                    blockHighlights = trailHlIndex?.blockHighlightsByBlock?.get(tIdx).orEmpty(),
                                    projectedBlockHighlights = trailHlIndex?.projectedByBlock?.get(tIdx),
                                    bookWideHighlights = bookWideHighlights,
                                    activeSelection = null,
                                    selectionProvider = { null },
                                    selectionRegistry = trailingSelectionRegistry,
                                    activeSearchHighlightQuery = activeSearchQuery,
                                    activeSearchCaseSensitive = activeSearchCaseSens,
                                    activeSearchWholeWord = activeSearchWholeWord,
                                    activeSearchPrimaryRange = null,
                                    ttsSentenceRangeProvider = { null },
                                    ttsWordRangeProvider = { null },
                                    ttsHighlightColor = Color(liveReaderSettings.ttsHighlightColorArgb),
                                    allBlocks = trailBlocks,
                                    isJumpFlashTarget = false,
                                    onLongPressDragStateChange = { _, _ -> },
                                    compactPrevImage = isImgT && prevIsImgT,
                                    compactNextImage = isImgT && nextIsImgT,
                                    onToggleOverlayOrStopScroll = onToggleOverlayOrStopScroll,
                                    onLinkClick = onLinkClick,
                                    onTapHighlight = { _, _, _, _, _ -> onToggleOverlayOrStopScroll() },
                                    onSelectExistingHighlight = { _, _, _, _, _ -> },
                                    onStartSelection = {
                                        latestOnPromoteContinuous(trailCh, tIdx, 0)
                                    },
                                    onUpdateSelection = {},
                                    onClearSelection = { onActiveSelectionChange(null) },
                                    onOpenIllustration = onOpenIllustration
                                )
                            }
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

        // Pinch-to-zoom live font-size HUD at the bottom
        AnimatedVisibility(
            visible = pinchHudFontSize != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 48.dp)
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
                onReturnToList = onReturnToList,
                onReturnToOrigin = { ses ->
                    onNavigateToChapter(ses.originChapterIndex, ses.originBlockIndex, ses.originScrollOffsetPx, false)
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 36.dp)
            )
        }

        // Compact 2-tier OLED bottom status footer (reflects live chapter even mid-continuous-scroll)
        val liveWindowTarget = if (continuousEnabled) {
            ReaderContinuousScrollPlanner.resolveWindowTarget(
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset,
                leadingChapter = effectiveLeading,
                activeBlocksCount = blocks.size,
                trailingChapters = trailingChapters
            )
        } else null
        val displayChapter = liveWindowTarget?.chapter ?: activeChapter
        val displayBlkIdx = liveWindowTarget?.blockIndex
            ?: (listState.firstVisibleItemIndex - leadingItemCount).coerceIn(0, (blocks.size - 1).coerceAtLeast(0))
        val totalWords = bookIndex?.totalWords ?: max(1, displayChapter.wordCount * activeSession.chapters.size)
        val totalPages = max(1, (totalWords / 250.0).roundToInt())
        val currentPage = (totalPages * overallProgressFraction).roundToInt().coerceIn(1, totalPages)
        val chPages = max(1, (displayChapter.wordCount / 250.0).roundToInt())
        val chFrac = if (displayChapter.blocks.isNotEmpty()) displayBlkIdx.toFloat() / displayChapter.blocks.size.toFloat() else 0f
        val curChPage = (chPages * chFrac).roundToInt().coerceIn(1, chPages)
        val chMinsLeft = max(1, ((displayChapter.wordCount * (1f - chFrac)) / 260.0).roundToInt())
        val bookMinsLeft = max(1, ((totalWords * (1f - overallProgressFraction)) / 260.0).roundToInt())

        if (!(ttsState.isActive && showTtsControls) && !isTtsScreenLocked) {
            ReaderBottomStatusFooter(
                chapterTitle = displayChapter.title,
                chMinsLeft = chMinsLeft,
                bookMinsLeft = bookMinsLeft,
                curChPage = curChPage,
                chPages = chPages,
                currentPage = currentPage,
                totalPages = totalPages,
                backgroundColor = effectiveCanvasBg,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onGloballyPositioned { coords ->
                        val hDp = with(densityLocal) { coords.size.height.toDp() }
                        if (hDp > 0.dp) onFooterHeightChanged(hDp)
                    }
            )
        }
    }
}
