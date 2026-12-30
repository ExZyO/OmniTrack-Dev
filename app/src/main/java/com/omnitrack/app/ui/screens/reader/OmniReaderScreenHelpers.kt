package com.omnitrack.app.ui.screens.reader

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubTocNode
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderProgressCalculator
import com.omnitrack.app.data.reader.tts.ReaderTtsController
import com.omnitrack.app.data.reader.tts.ReaderTtsUiState
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun performLoadNativeChapterAt(
    scope: CoroutineScope,
    session: EpubBookSession?,
    listState: LazyListState,
    targetIdx: Int,
    targetBlockIdx: Int = 0,
    continuousScrollEnabled: Boolean = false,
    onClearSelection: () -> Unit,
    onApplyLoaded: (safeIdx: Int, loaded: ParsedChapterContent, safeBlk: Int) -> Unit
) {
    val s = session ?: return
    if (s.chapters.isEmpty()) return
    val safeIdx = targetIdx.coerceIn(0, s.chapters.lastIndex)
    onClearSelection()
    scope.launch {
        val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
        val safeBlk = targetBlockIdx.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
        if (!continuousScrollEnabled) {
            listState.requestScrollToItem(safeBlk, 0)
        }
        onApplyLoaded(safeIdx, loaded, safeBlk)
        launch(Dispatchers.IO) { s.prefetchAdjacent(safeIdx) }
    }
}

internal fun performNavigateToChapter(
    scope: CoroutineScope,
    session: EpubBookSession?,
    readiumEnabled: Boolean,
    readiumState: OmniReaderReadiumState,
    listState: LazyListState,
    targetIdx: Int,
    blockIdx: Int = 0,
    scrollOffsetPx: Int = 0,
    scrollToBottom: Boolean = false,
    continuousScrollEnabled: Boolean = false,
    currentChapterIndexProvider: () -> Int,
    onClearSelection: () -> Unit,
    onSetChapterIndex: (Int) -> Unit,
    onSetChapter: (ParsedChapterContent) -> Unit,
    onApplyNativeLoaded: (safeIdx: Int, loaded: ParsedChapterContent, destBlk: Int, scrollToBottom: Boolean) -> Unit
) {
    val s = session ?: return
    if (s.chapters.isEmpty()) return
    val safeIdx = targetIdx.coerceIn(0, s.chapters.lastIndex)
    onClearSelection()
    if (readiumEnabled) {
        readiumState.navigateToChapter(
            scope, s, safeIdx, blockIdx, scrollToBottom,
            currentChapterIndexProvider,
            onSetChapterIndex,
            onSetChapter
        )
        return
    }
    scope.launch {
        val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
        val destBlk = if (scrollToBottom) {
            (loaded.blocks.size - 1).coerceAtLeast(0)
        } else {
            blockIdx.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
        }
        val destOff = if (scrollToBottom) 100_000 else scrollOffsetPx.coerceAtLeast(0)
        // In continuous chapter scroll mode, NEVER call requestScrollToItem before the
        // continuous window swaps — item 0 of the old window is the earliest buffered chapter
        // (e.g. Page 1) and triggers silent promotion back to chapter 0! Let the post-reset
        // pending-scroll effect apply destBlk after the new window lays out.
        if (!continuousScrollEnabled) {
            listState.requestScrollToItem(destBlk, destOff)
        }
        onApplyNativeLoaded(safeIdx, loaded, destBlk, scrollToBottom)
        launch(Dispatchers.IO) { s.prefetchAdjacent(safeIdx) }
    }
}

internal fun performNavigateToTocNode(
    scope: CoroutineScope,
    session: EpubBookSession?,
    readiumEnabled: Boolean,
    readiumState: OmniReaderReadiumState,
    listState: LazyListState,
    node: EpubTocNode,
    continuousScrollEnabled: Boolean = false,
    currentChapterIndexProvider: () -> Int,
    onCancelActiveJump: () -> Unit,
    onSetActiveJumpJob: (Job) -> Unit,
    onClearSelection: () -> Unit,
    onSetChapterIndex: (Int) -> Unit,
    onSetChapter: (ParsedChapterContent) -> Unit,
    onApplyNativeTocLoaded: (safeIdx: Int, loaded: ParsedChapterContent, destBlk: Int) -> Unit
) {
    val s = session ?: return
    if (s.chapters.isEmpty()) return
    val resolvedFromHref = if (node.chapterIndex == 0 && node.href.isNotBlank()) {
        s.resolveChapterIndexByHref(node.href)
    } else null
    val safeIdx = (resolvedFromHref ?: node.chapterIndex).coerceIn(0, s.chapters.lastIndex)
    onClearSelection()
    if (readiumEnabled) {
        onCancelActiveJump()
        readiumState.navigateToTocNode(
            scope, s, node, safeIdx,
            currentChapterIndexProvider,
            onSetChapterIndex,
            onSetChapter
        )
        return
    }
    onCancelActiveJump()
    onSetActiveJumpJob(
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
            val destBlock = node.anchorId?.let { rawAnchor ->
                resolveAnchorBlockIndex(loaded.anchorToBlockIndex, rawAnchor)
            } ?: 0
            AppLogger.d("ReaderTOC", "TOC jump '${node.title}' href='${node.href}' anchor='${node.anchorId}' -> ch=$safeIdx blk=$destBlock")
            val safeDest = destBlock.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
            if (!continuousScrollEnabled) {
                listState.requestScrollToItem(safeDest, 0)
            }
            onApplyNativeTocLoaded(safeIdx, loaded, safeDest)
            launch(Dispatchers.IO) { s.prefetchAdjacent(safeIdx) }
        }
    )
}

@Stable
internal class OmniReaderOverlayUiState {
    var showOverlay by mutableStateOf(false)
    var showTopOverflowMenu by mutableStateOf(false)
    var showBookInfo by mutableStateOf(false)
    var navOverlayInitialTab by mutableStateOf<Int?>(null)
    var showSearch by mutableStateOf(false)
    var searchInitialQuery by mutableStateOf("")
    var showNameReplacement by mutableStateOf(false)
    var showTypographySheet by mutableStateOf(false)
    var showAutoScrollSheet by mutableStateOf(false)
    var showTtsVoicePicker by mutableStateOf(false)
    var showTtsOptions by mutableStateOf(false)
    var showTtsCharFilters by mutableStateOf(false)
    var showTtsConfirmDialog by mutableStateOf(false)
    var showTtsControls by mutableStateOf(false)
    var isTtsScreenLocked by mutableStateOf(false)
    var isTtsFingerScrubbing by mutableStateOf(false)
    var ttsScrubEdgeRootPos by mutableStateOf<Offset?>(null)
    var pendingTtsAutoContinue by mutableStateOf(false)
    var viewerIllustrationPath by mutableStateOf<String?>(null)
    var viewerNoteImagePath by mutableStateOf<String?>(null)
    var activeJumpSession by mutableStateOf<ReaderJumpSession?>(null)
    var pinchHudFontSize by mutableStateOf<Int?>(null)
    var isDraggingSelectionHandle by mutableStateOf(false)
    var isLongPressDraggingSelection by mutableStateOf(false)
    var longPressDragRootPos by mutableStateOf<Offset?>(null)
    var activeJumpJob by mutableStateOf<Job?>(null)
    var flashJumpBlock by mutableStateOf<Pair<Int, Int>?>(null)
    var activeSelection by mutableStateOf<ActiveInPlaceSelection?>(null)
    var activeNotePopup by mutableStateOf<Pair<ReaderHighlightEntity, Offset?>?>(null)
    var editingNoteHighlight by mutableStateOf<ReaderHighlightEntity?>(null)
    var activeFootnotePopup by mutableStateOf<FootnotePopupState?>(null)
    var showPositionHistoryPopup by mutableStateOf(false)
    var isAutoScrolling by mutableStateOf(false)
    var showRsvpOverlay by mutableStateOf(false)
    var rollingBlindFraction by mutableFloatStateOf(0f)
}

@Composable
internal fun OmniReaderScreenBackBridge(
    context: Context,
    ui: OmniReaderOverlayUiState,
    readiumState: OmniReaderReadiumState,
    hasPositionHistory: Boolean,
    ttsState: ReaderTtsUiState,
    ttsController: ReaderTtsController
) {
    OmniReaderBackHandler(
        context = context,
        viewerNoteImagePath = ui.viewerNoteImagePath,
        onClearViewerNoteImagePath = { ui.viewerNoteImagePath = null },
        viewerIllustrationPath = ui.viewerIllustrationPath,
        onClearViewerIllustrationPath = { ui.viewerIllustrationPath = null },
        showRsvpOverlay = ui.showRsvpOverlay,
        onCloseRsvpOverlay = { ui.showRsvpOverlay = false },
        showTtsCharFilters = ui.showTtsCharFilters,
        onCloseTtsCharFilters = { ui.showTtsCharFilters = false },
        showTtsConfirmDialog = ui.showTtsConfirmDialog,
        onCloseTtsConfirmDialog = { ui.showTtsConfirmDialog = false },
        showTtsVoicePicker = ui.showTtsVoicePicker,
        onCloseTtsVoicePicker = { ui.showTtsVoicePicker = false },
        showTtsOptions = ui.showTtsOptions,
        onCloseTtsOptions = { ui.showTtsOptions = false },
        editingNoteHighlight = ui.editingNoteHighlight,
        onClearEditingNoteHighlight = { ui.editingNoteHighlight = null },
        activeSelection = ui.activeSelection,
        onClearActiveSelection = {
            ui.activeSelection = null
            readiumState.controller.clearSelection()
        },
        activeNotePopup = ui.activeNotePopup,
        onClearActiveNotePopup = { ui.activeNotePopup = null },
        activeFootnotePopup = ui.activeFootnotePopup,
        onClearActiveFootnotePopup = { ui.activeFootnotePopup = null },
        showTopOverflowMenu = ui.showTopOverflowMenu,
        onCloseTopOverflowMenu = { ui.showTopOverflowMenu = false },
        showNameReplacement = ui.showNameReplacement,
        onCloseNameReplacement = { ui.showNameReplacement = false },
        showSearch = ui.showSearch,
        onCloseSearch = { ui.showSearch = false },
        showTypographySheet = ui.showTypographySheet,
        onCloseTypographySheet = { ui.showTypographySheet = false },
        showAutoScrollSheet = ui.showAutoScrollSheet,
        onCloseAutoScrollSheet = { ui.showAutoScrollSheet = false },
        navOverlayInitialTab = ui.navOverlayInitialTab,
        onCloseNavOverlay = { ui.navOverlayInitialTab = null },
        showBookInfo = ui.showBookInfo,
        onCloseBookInfo = { ui.showBookInfo = false },
        showOverlay = ui.showOverlay,
        onCloseOverlay = { ui.showOverlay = false },
        activeJumpSession = ui.activeJumpSession,
        onClearActiveJumpSession = { ui.activeJumpSession = null },
        showPositionHistoryPopup = ui.showPositionHistoryPopup,
        onShowPositionHistoryPopupChange = { ui.showPositionHistoryPopup = it },
        hasPositionHistory = hasPositionHistory,
        ttsState = ttsState,
        ttsController = ttsController,
        isTtsScreenLocked = ui.isTtsScreenLocked,
        isAutoScrolling = ui.isAutoScrolling,
        onStopAutoScroll = { ui.isAutoScrolling = false },
        onShowTtsControlsChange = { ui.showTtsControls = it },
        onIsTtsScreenLockedChange = { ui.isTtsScreenLocked = it }
    )
}

@Composable
internal fun BoxScope.OmniReaderLoadingState() {
    Column(modifier = Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
        Spacer(Modifier.height(14.dp))
        Text("Opening book…", color = Color.White, fontSize = 14.sp)
    }
}

@Composable
internal fun BoxScope.OmniReaderLoadErrorState(
    loadError: String,
    onLocateEpub: (() -> Unit)? = null,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier.align(Alignment.Center).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Could not open EPUB", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(loadError, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onLocateEpub != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White)
                        .clickable { onLocateEpub() }
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Text("Locate EPUB", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (onLocateEpub != null) Color.White.copy(alpha = 0.1f) else Color.White)
                    .then(
                        if (onLocateEpub != null) Modifier.border(0.75.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                        else Modifier
                    )
                    .clickable { onBack() }
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Go Back",
                    color = if (onLocateEpub != null) Color.White else Color.Black,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

internal data class NativeScreenMetrics(
    val chapterFraction: Float,
    val scrollTopPx: Double,
    val chapterHeightPx: Double,
    val viewportHeightPx: Double
)

internal fun computeNativeLazyListScreenMetrics(
    listState: LazyListState,
    leadingOffset: Int,
    blockWeights: IntArray,
    measuredItemHeights: IntArray
): NativeScreenMetrics {
    if (blockWeights.isEmpty()) {
        return NativeScreenMetrics(0f, 0.0, 0.0, 0.0)
    }
    val layoutInfo = listState.layoutInfo
    val visibleItems = layoutInfo.visibleItemsInfo
    val endExclusive = leadingOffset + blockWeights.size
    var firstItem: androidx.compose.foundation.lazy.LazyListItemInfo? = null
    var lastItem: androidx.compose.foundation.lazy.LazyListItemInfo? = null
    for (i in visibleItems.indices) {
        val item = visibleItems[i]
        if (item.index in leadingOffset until endExclusive) {
            val blk = item.index - leadingOffset
            if (blk in measuredItemHeights.indices && item.size > 0) {
                measuredItemHeights[blk] = item.size
            }
            if (firstItem == null) firstItem = item
            lastItem = item
        }
    }
    val viewportHeightPx = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(0).toDouble()
    val chFrac = computeNativeLazyListChapterFraction(listState, leadingOffset, blockWeights)
    if (viewportHeightPx <= 1.0 || firstItem == null || lastItem == null) {
        return NativeScreenMetrics(chFrac, 0.0, 0.0, viewportHeightPx)
    }
    // Compute average pixels-per-weight across all measured blocks in this chapter so unmeasured
    // off-screen paragraphs project onto the exact same rendered screen density as visible ones.
    var measuredPxSum = 0L
    var measuredWeightSum = 0L
    for (i in blockWeights.indices) {
        val h = if (i in measuredItemHeights.indices) measuredItemHeights[i] else 0
        if (h > 0) {
            measuredPxSum += h.toLong()
            measuredWeightSum += blockWeights[i].coerceAtLeast(1).toLong()
        }
    }
    if (measuredPxSum <= 0L || measuredWeightSum <= 0L) {
        return NativeScreenMetrics(chFrac, 0.0, 0.0, viewportHeightPx)
    }
    val avgPxPerWeight = measuredPxSum.toDouble() / measuredWeightSum.toDouble()
    val firstBlk = (firstItem.index - leadingOffset).coerceIn(0, blockWeights.lastIndex)
    val firstScrolledPx = (layoutInfo.viewportStartOffset - firstItem.offset).coerceIn(0, firstItem.size.coerceAtLeast(0))
    var totalHeightPx = 0.0
    var heightBeforeFirst = 0.0
    for (i in blockWeights.indices) {
        val h = if (i in measuredItemHeights.indices && measuredItemHeights[i] > 0) {
            measuredItemHeights[i].toDouble()
        } else {
            (blockWeights[i].coerceAtLeast(1).toDouble() * avgPxPerWeight).coerceAtLeast(12.0)
        }
        if (i < firstBlk) heightBeforeFirst += h
        totalHeightPx += h
    }
    val scrollTopPx = (heightBeforeFirst + firstScrolledPx.toDouble()).coerceIn(0.0, (totalHeightPx - viewportHeightPx).coerceAtLeast(0.0))
    return NativeScreenMetrics(
        chapterFraction = chFrac,
        scrollTopPx = scrollTopPx,
        chapterHeightPx = totalHeightPx,
        viewportHeightPx = viewportHeightPx
    )
}

internal fun computeNativeLazyListChapterFraction(
    listState: LazyListState,
    leadingOffset: Int,
    blockWeights: IntArray
): Float {
    if (blockWeights.isEmpty()) return 0f
    val layoutInfo = listState.layoutInfo
    val visibleItems = layoutInfo.visibleItemsInfo
    val endExclusive = leadingOffset + blockWeights.size
    var firstItem: androidx.compose.foundation.lazy.LazyListItemInfo? = null
    var lastItem: androidx.compose.foundation.lazy.LazyListItemInfo? = null
    for (i in visibleItems.indices) {
        val item = visibleItems[i]
        if (item.index in leadingOffset until endExclusive) {
            if (firstItem == null) firstItem = item
            lastItem = item
        }
    }
    if (firstItem == null || lastItem == null) {
        val fallbackBlk = (listState.firstVisibleItemIndex - leadingOffset).coerceIn(0, blockWeights.lastIndex)
        return ReaderProgressCalculator.computeNativeChapterFraction(
            blockWeights = blockWeights,
            firstVisibleBlockIndex = fallbackBlk,
            firstVisibleItemScrollOffsetPx = listState.firstVisibleItemScrollOffset.coerceAtLeast(0),
            firstVisibleItemSizePx = 0,
            lastVisibleBlockIndex = fallbackBlk,
            lastVisibleItemVisiblePx = 0,
            lastVisibleItemSizePx = 0,
            canScrollForward = listState.canScrollForward
        )
    }
    val viewportStart = layoutInfo.viewportStartOffset
    val viewportEnd = layoutInfo.viewportEndOffset
    val firstBlk = (firstItem.index - leadingOffset).coerceIn(0, blockWeights.lastIndex)
    val lastBlk = (lastItem.index - leadingOffset).coerceIn(firstBlk, blockWeights.lastIndex)
    val firstScrolledPx = (viewportStart - firstItem.offset).coerceIn(0, firstItem.size.coerceAtLeast(0))
    val lastVisiblePx = (viewportEnd - lastItem.offset).coerceIn(0, lastItem.size.coerceAtLeast(0))
    val atChapterBottom = (lastBlk >= blockWeights.lastIndex && (lastItem.offset + lastItem.size) <= viewportEnd + 4) ||
        (!listState.canScrollForward && endExclusive >= layoutInfo.totalItemsCount)
    return ReaderProgressCalculator.computeNativeChapterFraction(
        blockWeights = blockWeights,
        firstVisibleBlockIndex = firstBlk,
        firstVisibleItemScrollOffsetPx = firstScrolledPx,
        firstVisibleItemSizePx = firstItem.size,
        lastVisibleBlockIndex = lastBlk,
        lastVisibleItemVisiblePx = lastVisiblePx,
        lastVisibleItemSizePx = lastItem.size,
        canScrollForward = !atChapterBottom
    )
}
