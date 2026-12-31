package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Shared state between the stationary outer-box pointer catcher, the purely visual handle overlay,
 * and Compose's native `Modifier.magnifier` loupe.
 */
@Stable
class SelectionHandleDragState {
    var activeHandle by mutableStateOf<Boolean?>(null) // true = start, false = end, null = idle
    var fixedAnchorBlock by mutableStateOf(0)
    var fixedAnchorOffset by mutableStateOf(0)
    var grabDelta by mutableStateOf(Offset.Zero)
    var lastTargetRootPos by mutableStateOf<Offset?>(null)
    var lastFingerRootPos by mutableStateOf<Offset?>(null)
    var initialFingerRootPos by mutableStateOf<Offset?>(null)
    var hasMovedBeyondSlop by mutableStateOf(false)
    var magnifierSourceInParent by mutableStateOf<Offset?>(null)
    var lastHapticKey by mutableStateOf<Pair<Int, Int>?>(null)

    fun reset() {
        activeHandle = null
        grabDelta = Offset.Zero
        lastTargetRootPos = null
        lastFingerRootPos = null
        initialFingerRootPos = null
        hasMovedBeyondSlop = false
        magnifierSourceInParent = null
        lastHapticKey = null
    }
}

/**
 * Pure JVM-testable geometry and UTF-16 character-boundary math for selection handles.
 */
object ReaderSelectionHandleMath {
    /**
     * Tests `touchPos` against asymmetric 72x72 dp handle hit zones in parent coordinates.
     * Start extends left 48dp / right 24dp / up 8dp / down 64dp; End mirrors horizontally.
     * When overlapping (e.g. selecting a single `.` or space), chooses the handle closest
     * to its visual pentagon center with a slight outward tie-breaker.
     */
    fun hitTestHandle(
        touchPos: Offset,
        startTip: Offset?,
        endTip: Offset?,
        density: Float
    ): Boolean? {
        val majorX = 48f * density
        val minorX = 24f * density
        val topPad = 8f * density
        val bottomPad = 64f * density
        val centerYOffset = 14f * density

        val hitStart = startTip != null &&
            touchPos.x in (startTip.x - majorX)..(startTip.x + minorX) &&
            touchPos.y in (startTip.y - topPad)..(startTip.y + bottomPad)
        val hitEnd = endTip != null &&
            touchPos.x in (endTip.x - minorX)..(endTip.x + majorX) &&
            touchPos.y in (endTip.y - topPad)..(endTip.y + bottomPad)

        return when {
            hitStart && !hitEnd -> true
            hitEnd && !hitStart -> false
            hitStart && hitEnd -> {
                val sDist = hypot(touchPos.x - startTip!!.x, touchPos.y - (startTip.y + centerYOffset))
                val eDist = hypot(touchPos.x - endTip!!.x, touchPos.y - (endTip.y + centerYOffset))
                if (kotlin.math.abs(sDist - eDist) < 1f * density) {
                    val midX = (startTip.x + endTip.x) * 0.5f
                    touchPos.x <= midX
                } else {
                    sDist < eDist
                }
            }
            else -> null
        }
    }

    fun computeGrabDelta(handleTip: Offset, downPos: Offset): Offset = handleTip - downPos

    fun computeTargetTip(pointerPos: Offset, grabDelta: Offset): Offset = pointerPos + grabDelta

    private fun isZeroWidthOrSoftHyphen(c: Char): Boolean =
        c == '\u200B' || c == '\u200C' || c == '\u200D' || c == '\uFEFF' || c == '\u00AD'

    /**
     * Prevents selection offsets from splitting a UTF-16 surrogate pair or stalling on
     * invisible zero-width joiners / soft hyphens.
     */
    fun snapCharOffsetSafe(text: String, offset: Int, preferForward: Boolean): Int {
        var idx = offset.coerceIn(0, text.length)
        if (idx in 1 until text.length && text[idx].isLowSurrogate() && text[idx - 1].isHighSurrogate()) {
            idx = if (preferForward) (idx + 1).coerceAtMost(text.length) else (idx - 1).coerceAtLeast(0)
        }
        if (preferForward) {
            while (idx < text.length && isZeroWidthOrSoftHyphen(text[idx])) idx++
        } else {
            // Retreat onto the start of the invisible run (e.g. "foo\u200B\u00ADbar" @ 4 -> 3)
            // without chopping off the preceding visible character ("foo").
            while (idx > 0 && idx < text.length && isZeroWidthOrSoftHyphen(text[idx]) && isZeroWidthOrSoftHyphen(text[idx - 1])) idx--
        }
        if (idx in 1 until text.length && text[idx].isLowSurrogate() && text[idx - 1].isHighSurrogate()) {
            idx = if (preferForward) (idx + 1).coerceAtMost(text.length) else (idx - 1).coerceAtLeast(0)
        }
        return idx.coerceIn(0, text.length)
    }
}

/**
 * Purely visual blue pentagon selection handles mounted inside the stationary parent Box.
 * Pointer capture is owned by the parent Box's single `PointerEventPass.Initial` catcher so
 * handles never fight each other, never jitter from offset feedback loops, and never block scrolling.
 * Also drives smooth 60fps edge auto-scrolling when dragging near the top or bottom edge.
 */
@Composable
fun ReaderSelectionHandlesOverlay(
    activeSelection: ActiveInPlaceSelection?,
    dragState: SelectionHandleDragState,
    selectionRegistry: ReaderSelectionLayoutRegistry,
    listState: LazyListState,
    allBlocks: List<EpubBlock>,
    compiledReplaceRules: List<CompiledReplaceRule>,
    onUpdateSelection: (ActiveInPlaceSelection) -> Unit,
    onDraggingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val edgeZonePx = with(density) { 56.dp.toPx() }
    val edgeTriggerTravelPx = with(density) { 8.dp.toPx() }
    val snapMarginPx = with(density) { 12.dp.toPx() }
    val minScrollStepPx = with(density) { 2.dp.toPx() }
    val maxScrollStepPx = with(density) { 9.dp.toPx() }
    val handleHalfWPx = with(density) { 12.dp.toPx() }

    var overlayRootPos by remember { mutableStateOf(Offset.Zero) }
    var overlayHeightPx by remember { mutableStateOf(0f) }

    val latestSelection by rememberUpdatedState(activeSelection)
    val latestAllBlocks by rememberUpdatedState(allBlocks)
    val latestReplaceRules by rememberUpdatedState(compiledReplaceRules)
    val latestOnUpdate by rememberUpdatedState(onUpdateSelection)
    val latestOnDraggingChange by rememberUpdatedState(onDraggingChange)

    LaunchedEffect(dragState.activeHandle) {
        val dragging = dragState.activeHandle != null
        latestOnDraggingChange(dragging)
        if (!dragging) return@LaunchedEffect
        var edgeScrollActiveDir = 0
        while (dragState.activeHandle != null) {
            val finger = dragState.lastFingerRootPos ?: dragState.lastTargetRootPos
            val initialFinger = dragState.initialFingerRootPos
            val targetPos = dragState.lastTargetRootPos ?: finger
            val topY = overlayRootPos.y
            val botY = overlayRootPos.y + overlayHeightPx
            val isStart = dragState.activeHandle == true
            if (dragState.hasMovedBeyondSlop && finger != null && targetPos != null && overlayHeightPx > 200f) {
                val distFromTop = finger.y - topY
                val distFromBot = botY - finger.y
                val movedDownTowardEdge = initialFinger == null || finger.y >= initialFinger.y + edgeTriggerTravelPx
                val movedUpTowardEdge = initialFinger == null || finger.y <= initialFinger.y - edgeTriggerTravelPx
                val delta = when {
                    distFromBot < edgeZonePx && listState.canScrollForward &&
                        (edgeScrollActiveDir > 0 || movedDownTowardEdge) -> {
                        edgeScrollActiveDir = 1
                        val frac = ((edgeZonePx - distFromBot) / edgeZonePx).coerceIn(0f, 1f)
                        minScrollStepPx + (maxScrollStepPx - minScrollStepPx) * (frac * frac)
                    }
                    distFromTop < edgeZonePx && listState.canScrollBackward &&
                        (edgeScrollActiveDir < 0 || movedUpTowardEdge) -> {
                        edgeScrollActiveDir = -1
                        val frac = ((edgeZonePx - distFromTop) / edgeZonePx).coerceIn(0f, 1f)
                        -(minScrollStepPx + (maxScrollStepPx - minScrollStepPx) * (frac * frac))
                    }
                    else -> {
                        edgeScrollActiveDir = 0
                        0f
                    }
                }
                if (delta != 0f) {
                    listState.scrollBy(delta)
                    // Wait one frame so onGloballyPositioned updates block root coordinates
                    // before resolving the character under the dragged handle!
                    withFrameNanos {}
                    val curSel = latestSelection
                    if (curSel != null && dragState.activeHandle != null) {
                        val freshTarget = dragState.lastTargetRootPos ?: targetPos
                        val hit = selectionRegistry.resolveCharAtRootPos(
                            rootPos = freshTarget,
                            fallbackBlockIndex = if (isStart) curSel.blockIndex else curSel.endBlockIndex,
                            viewportTop = topY,
                            viewportBottom = botY,
                            isStartHandle = isStart,
                            snapMarginPx = snapMarginPx
                        )
                        if (hit != null) {
                            latestOnUpdate(
                                selectionRegistry.buildSelectionBetween(
                                    anchorBlock = dragState.fixedAnchorBlock,
                                    anchorOffset = dragState.fixedAnchorOffset,
                                    focusBlock = hit.first,
                                    focusOffset = hit.second,
                                    base = curSel,
                                    allBlocks = latestAllBlocks,
                                    compiledReplaceRules = latestReplaceRules
                                )
                            )
                            val effectivelyEnd = hit.first > dragState.fixedAnchorBlock ||
                                (hit.first == dragState.fixedAnchorBlock && hit.second > dragState.fixedAnchorOffset)
                            val magRoot = selectionRegistry.resolveMagnifierSourceInRoot(hit.first, hit.second, isEnd = effectivelyEnd)
                            if (magRoot != null) {
                                dragState.magnifierSourceInParent = magRoot - overlayRootPos
                            }
                        }
                    }
                }
            } else {
                edgeScrollActiveDir = 0
            }
            delay(16L)
        }
    }

    Box(
        modifier = modifier
            .onGloballyPositioned { coords ->
                overlayRootPos = coords.positionInRoot()
                overlayHeightPx = coords.size.height.toFloat()
            }
    ) {
        val sel = activeSelection ?: return@Box
        val (startTipRoot, endTipRoot) = selectionRegistry.resolveHandleTipsInRoot(sel)

        if (startTipRoot != null) {
            val offsetPx = IntOffset(
                ((startTipRoot.x - overlayRootPos.x) - handleHalfWPx).roundToInt(),
                ((startTipRoot.y - overlayRootPos.y) - 2f).roundToInt()
            )
            SelectionPentagonHandle(modifier = Modifier.offset { offsetPx })
        }

        if (endTipRoot != null) {
            val offsetPx = IntOffset(
                ((endTipRoot.x - overlayRootPos.x) - handleHalfWPx).roundToInt(),
                ((endTipRoot.y - overlayRootPos.y) - 2f).roundToInt()
            )
            SelectionPentagonHandle(modifier = Modifier.offset { offsetPx })
        }
    }
}

@Composable
internal fun SelectionPentagonHandle(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(width = 24.dp, height = 28.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w / 2f, 0f)
            lineTo(w, h * 0.38f)
            lineTo(w, h)
            lineTo(0f, h)
            lineTo(0f, h * 0.38f)
            close()
        }
        drawPath(path, color = SELECTION_HANDLE_BLUE)
    }
}

internal fun resolveCharIndexFromTouch(
    layout: TextLayoutResult,
    pos: Offset,
    textLength: Int,
    isStartHandle: Boolean? = null,
    snapMarginPx: Float = 0f
): Int {
    if (textLength <= 0 || layout.lineCount <= 0) return 0
    val maxH = (layout.size.height - 1).coerceAtLeast(0).toFloat()
    val clampedY = pos.y.coerceIn(0f, maxH)
    val line = layout.getLineForVerticalPosition(clampedY).coerceIn(0, layout.lineCount - 1)
    val lineLeft = layout.getLineLeft(line)
    val lineRight = layout.getLineRight(line)
    val lineEnd = layout.getLineEnd(line, visibleEnd = false).coerceIn(0, textLength)
    val lineStart = layout.getLineStart(line).coerceIn(0, lineEnd)
    val visibleLineEnd = layout.getLineEnd(line, visibleEnd = true).coerceIn(lineStart, lineEnd)
    val effectiveLineEnd = if (visibleLineEnd > lineStart) visibleLineEnd else lineEnd
    if (snapMarginPx > 0f) {
        if (pos.x >= lineRight + snapMarginPx) {
            return (if (isStartHandle == true) lineEnd else effectiveLineEnd).coerceIn(0, textLength)
        }
        if (pos.x <= lineLeft - snapMarginPx) {
            return lineStart.coerceIn(0, textLength)
        }
    }
    val midY = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
    // Invert Android StaticLayout justified-line horizontal expansion so touch X matches
    // the exact visual glyph drawn on justified lines (mathematical inverse of justifiedCharBox).
    val textStr = layout.layoutInput.text.text
    val endsWithNewline = lineEnd in 1..textStr.length && textStr[lineEnd - 1] == '\n'
    val isJustifiedLine = isLineJustificationCandidate(
        textAlign = layout.layoutInput.style.textAlign,
        line = line,
        lineCount = layout.lineCount,
        lineEndsWithNewline = endsWithNewline
    )
    val lastVis = (effectiveLineEnd - 1).coerceIn(lineStart, (textLength - 1).coerceAtLeast(0))
    val mappedX = if (isJustifiedLine) {
        val lsBox = runCatching { layout.getBoundingBox(lineStart) }.getOrNull()
        val leBox = runCatching { layout.getBoundingBox(lastVis) }.getOrNull()
        if (lsBox != null && leBox != null) {
            unscaleJustifiedHorizontalX(
                touchX = pos.x,
                unjustLineLeft = minOf(lsBox.left, leBox.left),
                unjustLineRight = maxOf(lsBox.right, leBox.right),
                actualLineLeft = lineLeft,
                actualLineRight = lineRight
            )
        } else {
            pos.x
        }
    } else {
        pos.x
    }
    val rawOffset = layout.getOffsetForPosition(Offset(mappedX, midY)).coerceIn(0, textLength)
    if (isStartHandle == null) {
        // Keep long-press/drag hits inside this line's visible bounds AND check the actual glyph
        // box containing mappedX (getOffsetForPosition returns the nearest cursor boundary, so
        // touching the right half of 'n' in "In" would otherwise jump right onto ' ' or 'a').
        val clamped = rawOffset.coerceIn(lineStart, effectiveLineEnd)
        if (clamped > lineStart) {
            val prevIdx = (clamped - 1).coerceIn(lineStart, (textLength - 1).coerceAtLeast(lineStart))
            val prevBox = runCatching { layout.getBoundingBox(prevIdx) }.getOrNull()
            if (prevBox != null && mappedX >= prevBox.left && mappedX <= prevBox.right) {
                return prevIdx
            }
        }
        return clamped
    }
    val probeIdx = rawOffset.coerceIn(lineStart, (lineEnd - 1).coerceAtLeast(lineStart))
    val box = runCatching { layout.getBoundingBox(probeIdx) }.getOrNull() ?: return rawOffset
    val midX = (box.left + box.right) * 0.5f
    return if (isStartHandle) {
        // Start handle maps strictly to left boundary of the targeted glyph (selects `.` / `' '` accurately)
        if (mappedX > midX && probeIdx + 1 <= lineEnd) probeIdx + 1 else probeIdx
    } else {
        // End handle maps using right boundary (`endOffset - 1` box.right) so narrow punctuation is included cleanly
        when {
            mappedX >= box.left + (box.right - box.left) * 0.35f -> (probeIdx + 1).coerceAtMost(lineEnd)
            else -> probeIdx
        }
    }.coerceIn(0, textLength)
}
