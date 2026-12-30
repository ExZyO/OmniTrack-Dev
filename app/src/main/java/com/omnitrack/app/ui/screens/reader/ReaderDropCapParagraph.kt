package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import kotlin.math.hypot

/**
 * True print-grade floated multi-line drop-cap paragraph (`float: left` on `::first-letter`
 * or drop-cap `<span>`). Wraps the first 2-3 lines cleanly alongside the oversized initial
 * letter and flows any remaining lines full-width directly underneath, while keeping 100%
 * exact raw-character offsets for selection handles, highlights, notes, links, search, and TTS.
 */
@Composable
internal fun ReaderDropCapParagraph(
    blockIndex: Int,
    effectiveBlock: EpubBlock.Paragraph,
    annotated: AnnotatedString,
    paragraphStyle: TextStyle,
    effFontSize: Float,
    effLineHeightMul: Float,
    resolvedParaFont: FontFamily,
    canvasTextColor: Color,
    blockModifier: Modifier,
    resolvedHighlights: List<ResolvedBlockHighlight>,
    selectionRegistry: ReaderSelectionLayoutRegistry?,
    selectionProvider: () -> ActiveInPlaceSelection?,
    ttsSentenceRangeProvider: () -> IntRange?,
    ttsWordRangeProvider: () -> IntRange?,
    ttsHighlightColor: Color,
    allBlocks: List<EpubBlock>,
    compiledReplaceRules: List<CompiledReplaceRule>,
    onStartSelection: (ActiveInPlaceSelection) -> Unit,
    onUpdateSelection: (ActiveInPlaceSelection) -> Unit,
    onClearSelection: () -> Unit,
    onTapHighlight: (ReaderHighlightEntity, Int, Int, String, Offset) -> Unit,
    onLinkClick: (String, String, Offset) -> Unit,
    onToggleOverlayOrStopScroll: () -> Unit,
    onLongPressDragStateChange: ((Boolean, Offset?) -> Unit)? = null
) {
    val bodyText = effectiveBlock.text
    val firstLetterIdx = remember(bodyText) { bodyText.indexOfFirst { it.isLetterOrDigit() } }
    val dropCapEndIdx = if (firstLetterIdx in 0..2) (firstLetterIdx + 1).coerceAtMost(annotated.length) else 0
    if (dropCapEndIdx <= 0 || dropCapEndIdx >= annotated.length) return

    DisposableEffect(selectionRegistry, blockIndex) {
        onDispose { selectionRegistry?.unregister(blockIndex) }
    }

    val dropCapScale = (effectiveBlock.dropCapFontSizeEm ?: 3.2f).coerceIn(2.6f, 3.8f)
    val dropCapColor = ReaderPublisherColorAdapter.resolveTextColor(
        effectiveBlock.dropCapColorArgb,
        effectiveBlock.dropCapDarkColorArgb,
        canvasTextColor
    ) ?: canvasTextColor

    val dropCapStyle = remember(effFontSize, dropCapScale, dropCapColor, resolvedParaFont) {
        TextStyle(
            color = dropCapColor,
            fontSize = (effFontSize * dropCapScale).sp,
            lineHeight = (effFontSize * dropCapScale * 0.85f).sp,
            fontWeight = FontWeight.Bold,
            fontFamily = resolvedParaFont,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Top,
                trim = LineHeightStyle.Trim.FirstLineTop
            )
        )
    }

    val dropCapAnnotated = remember(annotated, dropCapEndIdx) {
        annotated.subSequence(0, dropCapEndIdx)
    }
    val restAnnotated = remember(annotated, dropCapEndIdx) {
        annotated.subSequence(dropCapEndIdx, annotated.length)
    }

    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val sideGapDp = (effFontSize * 0.28f).coerceIn(5f, 10f).dp
    val sideGapPx = with(density) { sideGapDp.roundToPx() }
    val lineHeightPx = with(density) { (effFontSize * effLineHeightMul).sp.toPx() }.coerceAtLeast(1f)

    var dropLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var dropRootPos by remember { mutableStateOf<Offset?>(null) }
    var sideLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var sideRootPos by remember { mutableStateOf<Offset?>(null) }
    var belowLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var belowRootPos by remember { mutableStateOf<Offset?>(null) }

    fun publishRegistry(splitRawOffset: Int) {
        val reg = selectionRegistry ?: return
        val segments = ArrayList<BlockLayoutSegment>(3)
        val dl = dropLayout
        val dp = dropRootPos
        if (dl != null && dp != null) {
            segments.add(BlockLayoutSegment(dl, 0, dropCapEndIdx, 0, dp))
        }
        val sl = sideLayout
        val sp = sideRootPos
        if (sl != null && sp != null) {
            segments.add(BlockLayoutSegment(sl, dropCapEndIdx, splitRawOffset, 0, sp))
        }
        if (splitRawOffset < bodyText.length) {
            val bl = belowLayout
            val bp = belowRootPos
            if (bl != null && bp != null) {
                segments.add(BlockLayoutSegment(bl, splitRawOffset, bodyText.length, 0, bp))
            }
        }
        if (segments.isEmpty()) return
        val primary = sideLayout ?: dropLayout ?: return
        val topY = segments.minOf { it.rootTopLeft.y }
        val bottomY = segments.maxOf { it.rootTopLeft.y + it.layout.size.height.toFloat() }
        val leftX = segments.minOf { it.rootTopLeft.x }
        reg.register(
            BlockLayoutSnapshot(
                blockIndex = blockIndex,
                layout = primary,
                rawText = bodyText,
                offsetShift = 0,
                rootTopLeft = Offset(leftX, topY),
                rootBottom = bottomY,
                extraSegments = segments
            )
        )
    }

    Box(modifier = blockModifier) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val maxWidthPx = constraints.maxWidth
            val dropMeasure = remember(dropCapAnnotated, dropCapStyle) {
                textMeasurer.measure(text = dropCapAnnotated, style = dropCapStyle)
            }
            val dropWidthPx = dropMeasure.size.width
            val dropHeightPx = dropMeasure.size.height
            val sideMaxWidthPx = (maxWidthPx - dropWidthPx - sideGapPx).coerceAtLeast(120)
            val besideLines = ((dropHeightPx / lineHeightPx) + 0.15f).toInt().coerceIn(2, 3)

            val splitRelIdx = remember(restAnnotated, paragraphStyle, sideMaxWidthPx, besideLines) {
                val measured = textMeasurer.measure(
                    text = restAnnotated,
                    style = paragraphStyle,
                    constraints = Constraints(maxWidth = sideMaxWidthPx)
                )
                if (measured.lineCount <= besideLines) {
                    restAnnotated.length
                } else {
                    measured.getLineEnd(besideLines - 1, visibleEnd = false)
                        .coerceIn(1, restAnnotated.length)
                }
            }
            val splitRawOffset = (dropCapEndIdx + splitRelIdx).coerceIn(dropCapEndIdx, annotated.length)
            val sideAnnotated = remember(restAnnotated, splitRelIdx) {
                restAnnotated.subSequence(0, splitRelIdx)
            }
            val belowAnnotated = remember(restAnnotated, splitRelIdx) {
                if (splitRelIdx < restAnnotated.length) {
                    restAnnotated.subSequence(splitRelIdx, restAnnotated.length)
                } else null
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    DropCapInteractiveSegment(
                        text = dropCapAnnotated,
                        style = dropCapStyle,
                        // Align oversized serif cap-height flush with line 1's ascenders (matches CSS float:left)
                        modifier = Modifier
                            .padding(end = sideGapDp)
                            .offset(y = (-(effFontSize * 0.24f)).dp),
                        blockIndex = blockIndex,
                        fullRawText = bodyText,
                        rawStartOffset = 0,
                        resolvedHighlights = resolvedHighlights,
                        selectionRegistry = selectionRegistry,
                        selectionProvider = selectionProvider,
                        ttsSentenceRangeProvider = ttsSentenceRangeProvider,
                        ttsWordRangeProvider = ttsWordRangeProvider,
                        ttsHighlightColor = ttsHighlightColor,
                        isDarkCanvas = ReaderPublisherColorAdapter.isDarkCanvas(canvasTextColor),
                        allBlocks = allBlocks,
                        compiledReplaceRules = compiledReplaceRules,
                        onLayoutUpdated = { l, pos ->
                            dropLayout = l
                            dropRootPos = pos
                            publishRegistry(splitRawOffset)
                        },
                        onStartSelection = onStartSelection,
                        onUpdateSelection = onUpdateSelection,
                        onClearSelection = onClearSelection,
                        onTapHighlight = onTapHighlight,
                        onLinkClick = onLinkClick,
                        onToggleOverlayOrStopScroll = onToggleOverlayOrStopScroll,
                        onLongPressDragStateChange = onLongPressDragStateChange
                    )

                    DropCapInteractiveSegment(
                        text = sideAnnotated,
                        style = paragraphStyle,
                        modifier = Modifier.weight(1f),
                        blockIndex = blockIndex,
                        fullRawText = bodyText,
                        rawStartOffset = dropCapEndIdx,
                        resolvedHighlights = resolvedHighlights,
                        selectionRegistry = selectionRegistry,
                        selectionProvider = selectionProvider,
                        ttsSentenceRangeProvider = ttsSentenceRangeProvider,
                        ttsWordRangeProvider = ttsWordRangeProvider,
                        ttsHighlightColor = ttsHighlightColor,
                        isDarkCanvas = ReaderPublisherColorAdapter.isDarkCanvas(canvasTextColor),
                        allBlocks = allBlocks,
                        compiledReplaceRules = compiledReplaceRules,
                        onLayoutUpdated = { l, pos ->
                            sideLayout = l
                            sideRootPos = pos
                            publishRegistry(splitRawOffset)
                        },
                        onStartSelection = onStartSelection,
                        onUpdateSelection = onUpdateSelection,
                        onClearSelection = onClearSelection,
                        onTapHighlight = onTapHighlight,
                        onLinkClick = onLinkClick,
                        onToggleOverlayOrStopScroll = onToggleOverlayOrStopScroll,
                        onLongPressDragStateChange = onLongPressDragStateChange
                    )
                }

                if (belowAnnotated != null && belowAnnotated.isNotEmpty()) {
                    DropCapInteractiveSegment(
                        text = belowAnnotated,
                        style = paragraphStyle,
                        modifier = Modifier.fillMaxWidth(),
                        blockIndex = blockIndex,
                        fullRawText = bodyText,
                        rawStartOffset = splitRawOffset,
                        resolvedHighlights = resolvedHighlights,
                        selectionRegistry = selectionRegistry,
                        selectionProvider = selectionProvider,
                        ttsSentenceRangeProvider = ttsSentenceRangeProvider,
                        ttsWordRangeProvider = ttsWordRangeProvider,
                        ttsHighlightColor = ttsHighlightColor,
                        isDarkCanvas = ReaderPublisherColorAdapter.isDarkCanvas(canvasTextColor),
                        allBlocks = allBlocks,
                        compiledReplaceRules = compiledReplaceRules,
                        onLayoutUpdated = { l, pos ->
                            belowLayout = l
                            belowRootPos = pos
                            publishRegistry(splitRawOffset)
                        },
                        onStartSelection = onStartSelection,
                        onUpdateSelection = onUpdateSelection,
                        onClearSelection = onClearSelection,
                        onTapHighlight = onTapHighlight,
                        onLinkClick = onLinkClick,
                        onToggleOverlayOrStopScroll = onToggleOverlayOrStopScroll,
                        onLongPressDragStateChange = onLongPressDragStateChange
                    )
                }
            }
        }
    }
}

@Composable
private fun DropCapInteractiveSegment(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier,
    blockIndex: Int,
    fullRawText: String,
    rawStartOffset: Int,
    resolvedHighlights: List<ResolvedBlockHighlight>,
    selectionRegistry: ReaderSelectionLayoutRegistry?,
    selectionProvider: () -> ActiveInPlaceSelection?,
    ttsSentenceRangeProvider: () -> IntRange?,
    ttsWordRangeProvider: () -> IntRange?,
    ttsHighlightColor: Color,
    isDarkCanvas: Boolean = true,
    allBlocks: List<EpubBlock>,
    compiledReplaceRules: List<CompiledReplaceRule>,
    onLayoutUpdated: (TextLayoutResult, Offset) -> Unit,
    onStartSelection: (ActiveInPlaceSelection) -> Unit,
    onUpdateSelection: (ActiveInPlaceSelection) -> Unit,
    onClearSelection: () -> Unit,
    onTapHighlight: (ReaderHighlightEntity, Int, Int, String, Offset) -> Unit,
    onLinkClick: (String, String, Offset) -> Unit,
    onToggleOverlayOrStopScroll: () -> Unit,
    onLongPressDragStateChange: ((Boolean, Offset?) -> Unit)?
) {
    var segLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var segRootPos by remember { mutableStateOf<Offset?>(null) }
    val segTextMeasurer = rememberTextMeasurer()
    val segDynamicBgCache = remember { DynamicTextBgLayoutCache() }
    val latestSelectionProvider by rememberUpdatedState(selectionProvider)
    val latestTtsSentenceProvider by rememberUpdatedState(ttsSentenceRangeProvider)
    val latestTtsWordProvider by rememberUpdatedState(ttsWordRangeProvider)
    val latestResolvedHighlights by rememberUpdatedState(resolvedHighlights)
    val latestText by rememberUpdatedState(text)
    val latestAllBlocks by rememberUpdatedState(allBlocks)
    val latestReplaceRules by rememberUpdatedState(compiledReplaceRules)
    val latestOnStartSelection by rememberUpdatedState(onStartSelection)
    val latestOnUpdateSelection by rememberUpdatedState(onUpdateSelection)
    val latestOnClearSelection by rememberUpdatedState(onClearSelection)
    val latestOnTapHighlight by rememberUpdatedState(onTapHighlight)
    val latestOnLinkClick by rememberUpdatedState(onLinkClick)
    val latestOnToggleOverlay by rememberUpdatedState(onToggleOverlayOrStopScroll)
    val latestOnLongPressDragStateChange by rememberUpdatedState(onLongPressDragStateChange)
    val latestOnLayoutUpdated by rememberUpdatedState(onLayoutUpdated)

    val drawOffsetShift = -rawStartOffset

    Text(
        text = text,
        style = style,
        onTextLayout = { layout ->
            segLayout = layout
            segRootPos?.let { pos -> latestOnLayoutUpdated(layout, pos) }
        },
        modifier = modifier
            .onGloballyPositioned { coords ->
                if (!coords.isAttached) return@onGloballyPositioned
                val pos = coords.positionInRoot()
                segRootPos = pos
                segLayout?.let { latestOnLayoutUpdated(it, pos) }
            }
            .drawBehind {
                val layout = segLayout ?: return@drawBehind
                drawHighlightsSelectionAndTts(
                    layout = layout,
                    textLength = text.length,
                    rawTextLength = fullRawText.length,
                    offsetShift = drawOffsetShift,
                    blockIndex = blockIndex,
                    resolvedHighlights = latestResolvedHighlights,
                    activeSelection = latestSelectionProvider(),
                    ttsSentenceRange = latestTtsSentenceProvider(),
                    ttsWordRange = latestTtsWordProvider(),
                    ttsHighlightColor = ttsHighlightColor,
                    isDarkCanvas = isDarkCanvas,
                    textMeasurer = segTextMeasurer,
                    dynamicBgCache = segDynamicBgCache
                )
            }
            .pointerInput(blockIndex, fullRawText, rawStartOffset) {
                val touchSlop = (viewConfiguration.touchSlop * 0.65f).coerceAtLeast(6f)
                val longPressTimeout = (viewConfiguration.longPressTimeoutMillis + 150L).coerceAtLeast(520L)
                val linkHitRadiusPx = 24.dp.toPx()
                val exactLinkThresholdPx = 4.dp.toPx()
                val noteHitPadPx = 24.dp.toPx()
                val pillPadHPx = 1.5.dp.toPx()
                val pillPadVPx = 1.dp.toPx()
                val tinyMaxWidthPx = 20.dp.toPx()
                val tinyCushionPx = 7.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    var cancelledOrDragged = false
                    var upEventPos: Offset? = null
                    var upChange: androidx.compose.ui.input.pointer.PointerInputChange? = null
                    val longPressResult = withTimeoutOrNull(longPressTimeout) {
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (ev.changes.count { it.pressed } > 1) {
                                cancelledOrDragged = true
                                break
                            }
                            val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUpIgnoreConsumed()) {
                                upEventPos = change.position
                                upChange = change
                                break
                            }
                            if (hypot(change.position.x - downPos.x, change.position.y - downPos.y) > touchSlop) {
                                cancelledOrDragged = true
                                break
                            }
                        }
                    }

                    if (longPressResult != null) {
                        val tapPos = upEventPos
                        if (!cancelledOrDragged && tapPos != null) {
                            upChange?.consume()
                            if (latestSelectionProvider() != null) {
                                latestOnClearSelection()
                                return@awaitEachGesture
                            }
                            val layout = segLayout
                            val ann = latestText
                            if (layout != null && ann.isNotEmpty()) {
                                when (val action = resolveBlockTapAction(
                                    annotated = ann,
                                    highlights = latestResolvedHighlights,
                                    layout = layout,
                                    tapPos = tapPos,
                                    offsetShift = drawOffsetShift,
                                    linkHitRadiusPx = linkHitRadiusPx,
                                    exactLinkThresholdPx = exactLinkThresholdPx,
                                    noteHitPadPx = noteHitPadPx,
                                    pillPadHPx = pillPadHPx,
                                    pillPadVPx = pillPadVPx,
                                    tinyMaxWidthPx = tinyMaxWidthPx,
                                    tinyCushionPx = tinyCushionPx,
                                    blockIndexForLog = blockIndex
                                )) {
                                    is ResolvedBlockTapAction.OpenLink -> {
                                        val linkAnn = action.range
                                        val linkRect = action.rect
                                        val label = ann.text.substring(
                                            linkAnn.start.coerceIn(0, ann.length),
                                            linkAnn.end.coerceIn(0, ann.length)
                                        ).trim()
                                        val basePos = segRootPos ?: Offset.Zero
                                        val linkAnchor = basePos + Offset((linkRect.left + linkRect.right) / 2f, linkRect.top)
                                        latestOnLinkClick(linkAnn.item, label, linkAnchor)
                                        return@awaitEachGesture
                                    }
                                    is ResolvedBlockTapAction.OpenHighlight -> {
                                        val hit = action.match.highlight
                                        val midIdx = (((hit.startOffset + hit.endOffset) / 2) + drawOffsetShift)
                                            .coerceIn(0, (ann.length - 1).coerceAtLeast(0))
                                        val hitBox = runCatching { layout.getBoundingBox(midIdx) }.getOrNull()
                                        val basePos = segRootPos ?: Offset.Zero
                                        val hitAnchor = if (hitBox != null) {
                                            basePos + Offset((hitBox.left + hitBox.right) / 2f, hitBox.top)
                                        } else basePos + tapPos
                                        latestOnTapHighlight(hit.entity, hit.startOffset, hit.endOffset, fullRawText, hitAnchor)
                                        return@awaitEachGesture
                                    }
                                    ResolvedBlockTapAction.ToggleOverlay -> Unit
                                }
                            }
                            latestOnToggleOverlay()
                        }
                        return@awaitEachGesture
                    }

                    val layout = segLayout ?: return@awaitEachGesture
                    if (fullRawText.isBlank()) return@awaitEachGesture
                    val basePos = segRootPos ?: Offset.Zero
                    val segLen = latestText.length.coerceAtLeast(1)
                    val localChar = resolveCharIndexFromTouch(layout, downPos, segLen)
                    val rawIdx = (rawStartOffset + localChar).coerceIn(0, (fullRawText.length - 1).coerceAtLeast(0))
                    val (wordStart, wordEnd) = findWordBoundsAt(fullRawText, rawIdx)
                    val startBox = runCatching {
                        layout.getBoundingBox((wordStart - rawStartOffset).coerceIn(0, segLen - 1))
                    }.getOrNull()
                    val endBox = runCatching {
                        layout.getBoundingBox(((wordEnd - 1) - rawStartOffset).coerceIn(0, segLen - 1))
                    }.getOrNull()
                    val anchor = if (startBox != null) {
                        basePos + Offset((startBox.left + startBox.right) / 2f, startBox.top)
                    } else basePos + downPos
                    val anchorBottomY = (endBox ?: startBox)?.let { basePos.y + it.bottom }

                    latestOnLongPressDragStateChange?.invoke(true, basePos + downPos)
                    val initialSel = ActiveInPlaceSelection(
                        blockIndex = blockIndex,
                        paragraphText = fullRawText,
                        startOffset = wordStart,
                        endOffset = wordEnd,
                        style = "HIGHLIGHT",
                        colorArgb = PRESET_HIGHLIGHT_COLORS.first(),
                        existingHighlight = null,
                        anchorOffset = anchor,
                        anchorBottomY = anchorBottomY
                    )
                    latestOnStartSelection(initialSel)
                    val dragAnchorStart = wordStart
                    val dragAnchorEnd = wordEnd
                    try {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            val curSel = latestSelectionProvider() ?: continue
                            val curBasePos = segRootPos ?: basePos
                            val rootTouch = curBasePos + change.position
                            latestOnLongPressDragStateChange?.invoke(true, rootTouch)
                            val hit = selectionRegistry?.resolveCharAtRootPos(rootTouch, blockIndex)
                            if (hit != null && selectionRegistry != null) {
                                val targetSnapText = selectionRegistry.snapshot(hit.first)?.rawText
                                val snappedFocusOff = if (!targetSnapText.isNullOrEmpty()) {
                                    val (ws, we) = findWordBoundsAt(targetSnapText, hit.second)
                                    val isBefore = hit.first < blockIndex || (hit.first == blockIndex && hit.second < dragAnchorStart)
                                    if (isBefore) ws else we
                                } else hit.second
                                val updated = selectionRegistry.buildSelectionFromWordAnchor(
                                    anchorBlock = blockIndex,
                                    anchorWordStart = dragAnchorStart,
                                    anchorWordEnd = dragAnchorEnd,
                                    focusBlock = hit.first,
                                    focusOffset = snappedFocusOff,
                                    base = curSel,
                                    allBlocks = latestAllBlocks,
                                    compiledReplaceRules = latestReplaceRules
                                )
                                latestOnUpdateSelection(updated)
                            } else {
                                val curChar = resolveCharIndexFromTouch(layout, change.position, segLen)
                                val curRaw = (rawStartOffset + curChar).coerceIn(0, (fullRawText.length - 1).coerceAtLeast(0))
                                val (fwStart, fwEnd) = findWordBoundsAt(fullRawText, curRaw)
                                val focusWordOff = if (curRaw < dragAnchorStart) fwStart else fwEnd
                                val merged = mergeWordAnchorSelection(blockIndex, dragAnchorStart, dragAnchorEnd, blockIndex, focusWordOff)
                                val newStart = merged.startOffset.coerceIn(0, fullRawText.length)
                                val newEnd = merged.endOffset.coerceAtLeast((newStart + 1).coerceAtMost(fullRawText.length)).coerceAtMost(fullRawText.length)
                                latestOnUpdateSelection(
                                    curSel.copy(
                                        blockIndex = blockIndex,
                                        paragraphText = fullRawText,
                                        startOffset = newStart,
                                        endOffset = newEnd,
                                        endBlockIndex = blockIndex,
                                        endBlockOffset = newEnd,
                                        multiParagraphText = null
                                    )
                                )
                            }
                        }
                    } finally {
                        latestOnLongPressDragStateChange?.invoke(false, null)
                    }
                }
            }
    )
}
