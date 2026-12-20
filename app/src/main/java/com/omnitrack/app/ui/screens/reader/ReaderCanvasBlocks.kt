package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.ReaderTextReplacer
import java.io.File
import kotlin.math.hypot
import kotlin.math.roundToInt

private val LINK_NIGHT_BLUE = Color(0xFF8A94D6)
private val NOTE_ACCENT_BAR = Color(0xFFC49A6C)
private val SCENARIO_BORDER_GRAY = Color(0xFF666666)
private val SELECTION_HANDLE_BLUE = Color(0xFF2196F3)
private val SEARCH_MATCH_GOLD = Color(0x99F3C64F)

data class BlockLayoutSnapshot(
    val blockIndex: Int,
    val layout: TextLayoutResult,
    val rawText: String,
    val offsetShift: Int,
    val rootTopLeft: Offset,
    val rootBottom: Float
)

/**
 * Lightweight registry of currently visible text blocks used for seamless
 * multi-paragraph long-press dragging and selection handle dragging.
 */
class ReaderSelectionLayoutRegistry {
    private val entries = HashMap<Int, BlockLayoutSnapshot>()

    fun register(snapshot: BlockLayoutSnapshot) {
        entries[snapshot.blockIndex] = snapshot
    }

    fun snapshot(blockIndex: Int): BlockLayoutSnapshot? = entries[blockIndex]

    fun resolveCharAtRootPos(rootPos: Offset, fallbackBlockIndex: Int): Pair<Int, Int>? {
        if (entries.isEmpty()) return null
        val candidate = entries.values.firstOrNull { rootPos.y in it.rootTopLeft.y..it.rootBottom }
            ?: entries.values.minByOrNull { snap ->
                when {
                    rootPos.y < snap.rootTopLeft.y -> snap.rootTopLeft.y - rootPos.y
                    rootPos.y > snap.rootBottom -> rootPos.y - snap.rootBottom
                    else -> 0f
                }
            }
            ?: entries[fallbackBlockIndex]
            ?: return null
        val localPos = Offset(
            x = (rootPos.x - candidate.rootTopLeft.x).coerceAtLeast(0f),
            y = (rootPos.y - candidate.rootTopLeft.y).coerceIn(0f, (candidate.layout.size.height - 1).coerceAtLeast(0).toFloat())
        )
        val annLen = (candidate.rawText.length + candidate.offsetShift).coerceAtLeast(1)
        val annIdx = resolveCharIndexFromTouch(candidate.layout, localPos, annLen)
        val rawIdx = (annIdx - candidate.offsetShift).coerceIn(0, candidate.rawText.length)
        return candidate.blockIndex to rawIdx
    }

    fun buildSelectionBetween(
        anchorBlock: Int,
        anchorOffset: Int,
        focusBlock: Int,
        focusOffset: Int,
        base: ActiveInPlaceSelection
    ): ActiveInPlaceSelection {
        val (sBlk, sOff, eBlk, eOff) = if (
            anchorBlock < focusBlock || (anchorBlock == focusBlock && anchorOffset <= focusOffset)
        ) {
            listOf(anchorBlock, anchorOffset, focusBlock, focusOffset)
        } else {
            listOf(focusBlock, focusOffset, anchorBlock, anchorOffset)
        }
        val startSnap = entries[sBlk] ?: return base
        val endSnap = entries[eBlk] ?: startSnap
        if (sBlk == eBlk) {
            val safeS = sOff.coerceIn(0, startSnap.rawText.length)
            val safeE = eOff.coerceIn(safeS, startSnap.rawText.length).coerceAtLeast((safeS + 1).coerceAtMost(startSnap.rawText.length))
            val anchorChar = (safeS + startSnap.offsetShift).coerceIn(0, (startSnap.rawText.length + startSnap.offsetShift - 1).coerceAtLeast(0))
            val newBox = runCatching { startSnap.layout.getBoundingBox(anchorChar) }.getOrNull()
            val newAnchor = if (newBox != null) startSnap.rootTopLeft + Offset((newBox.left + newBox.right) / 2f, newBox.top) else base.anchorOffset
            return base.copy(
                blockIndex = sBlk,
                paragraphText = startSnap.rawText,
                startOffset = safeS,
                endOffset = safeE,
                endBlockIndex = sBlk,
                endBlockOffset = safeE,
                multiParagraphText = null,
                anchorOffset = newAnchor
            )
        }
        val firstStart = sOff.coerceIn(0, startSnap.rawText.length)
        val lastEnd = eOff.coerceIn(1.coerceAtMost(endSnap.rawText.length), endSnap.rawText.length)
        val joined = buildString {
            for (bIdx in sBlk..eBlk) {
                val snap = entries[bIdx] ?: continue
                val piece = when (bIdx) {
                    sBlk -> snap.rawText.substring(firstStart.coerceIn(0, snap.rawText.length))
                    eBlk -> snap.rawText.substring(0, lastEnd.coerceIn(0, snap.rawText.length))
                    else -> snap.rawText
                }.trim()
                if (piece.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    append(piece)
                }
            }
        }
        val anchorChar = (firstStart + startSnap.offsetShift).coerceIn(0, (startSnap.rawText.length + startSnap.offsetShift - 1).coerceAtLeast(0))
        val newBox = runCatching { startSnap.layout.getBoundingBox(anchorChar) }.getOrNull()
        val newAnchor = if (newBox != null) startSnap.rootTopLeft + Offset((newBox.left + newBox.right) / 2f, newBox.top) else base.anchorOffset
        return base.copy(
            blockIndex = sBlk,
            paragraphText = startSnap.rawText,
            startOffset = firstStart,
            endOffset = startSnap.rawText.length,
            endBlockIndex = eBlk,
            endBlockOffset = lastEnd,
            multiParagraphText = joined.ifBlank { null },
            anchorOffset = newAnchor
        )
    }
}

private data class ResolvedBlockHighlight(
    val entity: ReaderHighlightEntity,
    val startOffset: Int,
    val endOffset: Int
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReaderChapterBlockItem(
    block: EpubBlock,
    blockIndex: Int,
    settings: ReaderThemeSettings,
    canvasTextColor: Color,
    bodyFontFamily: FontFamily,
    baseFontStyle: FontStyle,
    textAlign: TextAlign,
    indentPrefix: String,
    compiledReplaceRules: List<CompiledReplaceRule>,
    blockHighlights: List<ReaderHighlightEntity>,
    bookWideHighlights: List<ReaderHighlightEntity> = emptyList(),
    activeSelection: ActiveInPlaceSelection? = null,
    selectionRegistry: ReaderSelectionLayoutRegistry? = null,
    activeSearchHighlightQuery: String? = null,
    projectedBlockHighlights: List<Pair<ReaderHighlightEntity, IntRange>>? = null,
    compactPrevImage: Boolean = false,
    compactNextImage: Boolean = false,
    onToggleOverlayOrStopScroll: () -> Unit,
    onLinkClick: (href: String, label: String, anchorOffset: Offset) -> Unit,
    onTapHighlight: (ReaderHighlightEntity, String, Offset) -> Unit,
    onStartSelection: (ActiveInPlaceSelection) -> Unit,
    onUpdateSelection: (ActiveInPlaceSelection) -> Unit,
    onClearSelection: () -> Unit,
    onOpenIllustration: (filePath: String) -> Unit
) {
    when (block) {
        is EpubBlock.Heading -> {
            val headingText = remember(block.text, compiledReplaceRules) {
                ReaderTextReplacer.apply(block.text, compiledReplaceRules)
            }
            val headingSize = when (block.level) {
                1 -> settings.fontSizeSp + 6f
                2 -> settings.fontSizeSp + 4f
                else -> settings.fontSizeSp + 2f
            }
            val headingSelection = activeSelection?.takeIf { blockIndex in it.blockIndex..it.endBlockIndex }
            val headingAnnotated = remember(headingText, block.spans, blockHighlights, headingSelection, activeSearchHighlightQuery) {
                buildAnnotatedString {
                    append(headingText)
                    block.spans.forEach { sp ->
                        val s = sp.start.coerceIn(0, headingText.length)
                        val e = sp.end.coerceIn(s, headingText.length)
                        if (e > s && !sp.linkHref.isNullOrBlank()) {
                            addStyle(
                                SpanStyle(color = LINK_NIGHT_BLUE, textDecoration = TextDecoration.Underline),
                                start = s,
                                end = e
                            )
                            addStringAnnotation("EPUB_LINK", sp.linkHref!!, s, e)
                        }
                    }
                    blockHighlights.forEach { hl ->
                        val s = hl.startOffset.coerceIn(0, headingText.length)
                        val e = hl.endOffset.coerceIn(s, headingText.length)
                        if (e > s) {
                            val hlColor = Color(hl.colorArgb)
                            val style = if (hl.style == "SOLID") "HIGHLIGHT" else hl.style
                            val spanStyle = when (style) {
                                "UNDERLINE", "WAVY" -> SpanStyle(textDecoration = TextDecoration.Underline, color = hlColor)
                                "STRIKE" -> SpanStyle(textDecoration = TextDecoration.LineThrough, color = hlColor)
                                else -> SpanStyle(background = hlColor.copy(alpha = 0.48f))
                            }
                            addStyle(spanStyle, s, e)
                        }
                    }
                    val sq = activeSearchHighlightQuery?.trim().orEmpty()
                    if (sq.length >= 2) {
                        var from = 0
                        while (from <= headingText.length - sq.length) {
                            val hit = headingText.indexOf(sq, startIndex = from, ignoreCase = true)
                            if (hit < 0) break
                            addStyle(SpanStyle(background = SEARCH_MATCH_GOLD, color = Color.Black), hit, hit + sq.length)
                            from = hit + sq.length
                        }
                    }
                    if (headingSelection != null) {
                        val s = (if (blockIndex == headingSelection.blockIndex) headingSelection.startOffset else 0).coerceIn(0, headingText.length)
                        val e = (if (blockIndex == headingSelection.endBlockIndex) headingSelection.endBlockOffset else headingText.length).coerceIn(s, headingText.length)
                        if (e > s) {
                            val selColor = Color(headingSelection.colorArgb)
                            val selStyle = if (headingSelection.style == "SOLID") "HIGHLIGHT" else headingSelection.style
                            val spanStyle = when (selStyle) {
                                "UNDERLINE" -> SpanStyle(textDecoration = TextDecoration.Underline, color = selColor, background = selColor.copy(alpha = 0.14f))
                                "WAVY" -> SpanStyle(color = selColor, background = selColor.copy(alpha = 0.12f))
                                "STRIKE" -> SpanStyle(textDecoration = TextDecoration.LineThrough, color = selColor, background = selColor.copy(alpha = 0.14f))
                                else -> SpanStyle(background = selColor.copy(alpha = 0.52f), color = Color.White)
                            }
                            addStyle(spanStyle, s, e)
                        }
                    }
                }
            }
            var headingLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
            var headingRootPos by remember { mutableStateOf(Offset.Zero) }
            val latestHeadingSelection by rememberUpdatedState(activeSelection)
            Text(
                text = headingAnnotated,
                color = canvasTextColor,
                fontSize = headingSize.sp,
                lineHeight = (headingSize * 1.24f).sp,
                fontWeight = FontWeight.Bold,
                fontFamily = bodyFontFamily,
                textAlign = if (block.isCentered) TextAlign.Center else TextAlign.Start,
                onTextLayout = { headingLayout = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp, bottom = 10.dp)
                    .onGloballyPositioned { headingRootPos = it.positionInRoot() }
                    .pointerInput(blockIndex, headingAnnotated) {
                        detectTapGestures(
                            onTap = { tapPos ->
                                if (latestHeadingSelection != null) {
                                    onClearSelection()
                                    return@detectTapGestures
                                }
                                val l = headingLayout
                                if (l != null && headingAnnotated.isNotEmpty()) {
                                    val hitLink = findClosestLinkHit(
                                        annotated = headingAnnotated,
                                        layout = l,
                                        tapPos = tapPos,
                                        maxDistancePx = 24.dp.toPx()
                                    )
                                    if (hitLink != null) {
                                        val (ann, rect) = hitLink
                                        val label = headingAnnotated.text.substring(
                                            ann.start.coerceIn(0, headingAnnotated.length),
                                            ann.end.coerceIn(0, headingAnnotated.length)
                                        ).trim()
                                        val anchor = headingRootPos + Offset((rect.left + rect.right) / 2f, rect.top)
                                        onLinkClick(ann.item, label, anchor)
                                        return@detectTapGestures
                                    }
                                }
                                onToggleOverlayOrStopScroll()
                            },
                            onLongPress = { pressPos ->
                                val l = headingLayout ?: return@detectTapGestures
                                if (headingText.isBlank()) return@detectTapGestures
                                val charIdx = l.getOffsetForPosition(pressPos).coerceIn(0, (headingText.length - 1).coerceAtLeast(0))
                                val (selStart, selEnd) = findWordBoundsAt(headingText, charIdx)
                                val startBox = runCatching { l.getBoundingBox(selStart.coerceIn(0, (headingText.length - 1).coerceAtLeast(0))) }.getOrNull()
                                val anchor = if (startBox != null) {
                                    headingRootPos + Offset((startBox.left + startBox.right) / 2f, startBox.top)
                                } else headingRootPos + pressPos
                                onStartSelection(
                                    ActiveInPlaceSelection(
                                        blockIndex = blockIndex,
                                        paragraphText = headingText,
                                        startOffset = selStart,
                                        endOffset = selEnd,
                                        style = "HIGHLIGHT",
                                        colorArgb = PRESET_HIGHLIGHT_COLORS.first(),
                                        existingHighlight = null,
                                        anchorOffset = anchor
                                    )
                                )
                            }
                        )
                    }
            )
        }

        is EpubBlock.Paragraph -> {
            val effectiveBlock = remember(block, compiledReplaceRules) {
                ReaderTextReplacer.applyToParagraph(block, compiledReplaceRules)
            }
            val effectivePrefix = when {
                effectiveBlock.listPrefix != null -> effectiveBlock.listPrefix
                effectiveBlock.isCentered || effectiveBlock.isRightAligned || effectiveBlock.isFootnote || effectiveBlock.isBlockquote -> ""
                else -> indentPrefix
            }
            val offsetShift = effectivePrefix.length

            // Combine exact + multi-paragraph projected block highlights + book-wide word highlights
            val resolvedHighlights = remember(effectiveBlock.text, blockHighlights, projectedBlockHighlights, bookWideHighlights) {
                val list = ArrayList<ResolvedBlockHighlight>(blockHighlights.size + (projectedBlockHighlights?.size ?: 0) + 4)
                if (projectedBlockHighlights != null) {
                    projectedBlockHighlights.forEach { (hl, range) ->
                        val s = range.first.coerceIn(0, effectiveBlock.text.length)
                        val e = (range.last + 1).coerceIn(s, effectiveBlock.text.length)
                        if (e > s) list.add(ResolvedBlockHighlight(hl, s, e))
                    }
                } else {
                    blockHighlights.forEach { hl ->
                        val needle = hl.selectedText.trim()
                        val sRaw = hl.startOffset.coerceIn(0, effectiveBlock.text.length)
                        val eRaw = hl.endOffset.coerceIn(sRaw, effectiveBlock.text.length)
                        val rawMatches = eRaw > sRaw && (needle.isEmpty() || effectiveBlock.text.substring(sRaw, eRaw).equals(needle, ignoreCase = true))
                        if (rawMatches) {
                            list.add(ResolvedBlockHighlight(hl, sRaw, eRaw))
                        } else if (needle.length >= 2) {
                            val foundIdx = effectiveBlock.text.indexOf(needle, ignoreCase = true)
                            if (foundIdx >= 0) {
                                list.add(ResolvedBlockHighlight(hl, foundIdx, (foundIdx + needle.length).coerceAtMost(effectiveBlock.text.length)))
                            } else if (eRaw > sRaw) {
                                list.add(ResolvedBlockHighlight(hl, sRaw, eRaw))
                            }
                        } else if (eRaw > sRaw) {
                            list.add(ResolvedBlockHighlight(hl, sRaw, eRaw))
                        }
                    }
                }
                if (bookWideHighlights.isNotEmpty()) {
                    bookWideHighlights.forEach { bw ->
                        val ranges = ReaderAnnotationLocator.findBookWideHighlightRanges(effectiveBlock.text, bw.selectedText)
                        ranges.forEach { r ->
                            val alreadyCovered = list.any {
                                it.entity.id == bw.id && it.startOffset == r.first && it.endOffset == r.last + 1
                            }
                            if (!alreadyCovered) {
                                list.add(ResolvedBlockHighlight(bw, r.first, r.last + 1))
                            }
                        }
                    }
                }
                list
            }

            val selectionForThisBlock = activeSelection?.takeIf { blockIndex in it.blockIndex..it.endBlockIndex }
            val selectionStartForBlock = selectionForThisBlock?.let { if (blockIndex == it.blockIndex) it.startOffset else 0 } ?: 0
            val selectionEndForBlock = selectionForThisBlock?.let { if (blockIndex == it.endBlockIndex) it.endBlockOffset else effectiveBlock.text.length } ?: 0

            val annotated = remember(effectiveBlock, resolvedHighlights, effectivePrefix, selectionForThisBlock, selectionStartForBlock, selectionEndForBlock, activeSearchHighlightQuery) {
                buildParagraphAnnotatedString(
                    block = effectiveBlock,
                    indentPrefix = effectivePrefix,
                    highlights = resolvedHighlights,
                    activeSelection = selectionForThisBlock,
                    selectionStartOverride = selectionStartForBlock,
                    selectionEndOverride = selectionEndForBlock,
                    searchHighlightQuery = activeSearchHighlightQuery
                )
            }

            val effFontSize = if (effectiveBlock.isFootnote) {
                (settings.fontSizeSp - 2.5f).coerceAtLeast(13f)
            } else {
                settings.fontSizeSp
            }
            val effectiveTextColor = when {
                effectiveBlock.isFootnote -> canvasTextColor.copy(alpha = 0.80f)
                effectiveBlock.defaultTextColorArgb != null -> adaptCssColorForCanvas(effectiveBlock.defaultTextColorArgb!!, canvasTextColor)
                else -> canvasTextColor
            }
            val paragraphStyle = TextStyle(
                color = effectiveTextColor,
                fontSize = effFontSize.sp,
                lineHeight = (effFontSize * settings.lineHeightMultiplier).sp,
                fontFamily = bodyFontFamily,
                fontStyle = if (effectiveBlock.isBlockquote) FontStyle.Italic else baseFontStyle,
                textAlign = when {
                    effectiveBlock.isCentered -> TextAlign.Center
                    effectiveBlock.isRightAligned -> TextAlign.End
                    else -> textAlign
                }
            )

            var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
            var textRootPos by remember { mutableStateOf(Offset.Zero) }
            val latestSelection by rememberUpdatedState(activeSelection)
            val latestResolvedHighlights by rememberUpdatedState(resolvedHighlights)
            val latestAnnotated by rememberUpdatedState(annotated)

            val blockModifier = Modifier
                .fillMaxWidth()
                .then(
                    when {
                        effectiveBlock.isFootnote -> Modifier
                            .padding(top = 4.dp, bottom = 4.dp)
                            .background(Color.White.copy(alpha = 0.04f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                        effectiveBlock.isBlockquote -> Modifier
                            .padding(vertical = 4.dp)
                            .drawBehind {
                                drawRect(
                                    color = Color.White.copy(alpha = 0.35f),
                                    topLeft = Offset.Zero,
                                    size = Size(3.dp.toPx(), size.height)
                                )
                            }
                            .padding(start = 14.dp)
                        effectiveBlock.listPrefix != null -> Modifier.padding(start = 14.dp)
                        else -> Modifier
                    }
                )

            val latestOnStartSelection by rememberUpdatedState(onStartSelection)
            val latestOnUpdateSelection by rememberUpdatedState(onUpdateSelection)
            val latestOnClearSelection by rememberUpdatedState(onClearSelection)
            val latestOnTapHighlight by rememberUpdatedState(onTapHighlight)
            val latestOnLinkClick by rememberUpdatedState(onLinkClick)
            val latestOnToggleOverlay by rememberUpdatedState(onToggleOverlayOrStopScroll)

            Box(modifier = blockModifier) {
                Text(
                    text = annotated,
                    style = paragraphStyle,
                    onTextLayout = { layout ->
                        textLayoutResult = layout
                        selectionRegistry?.register(
                            BlockLayoutSnapshot(
                                blockIndex = blockIndex,
                                layout = layout,
                                rawText = effectiveBlock.text,
                                offsetShift = offsetShift,
                                rootTopLeft = textRootPos,
                                rootBottom = textRootPos.y + layout.size.height.toFloat()
                            )
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            textRootPos = coords.positionInRoot()
                            val layout = textLayoutResult
                            if (layout != null) {
                                selectionRegistry?.register(
                                    BlockLayoutSnapshot(
                                        blockIndex = blockIndex,
                                        layout = layout,
                                        rawText = effectiveBlock.text,
                                        offsetShift = offsetShift,
                                        rootTopLeft = textRootPos,
                                        rootBottom = textRootPos.y + layout.size.height.toFloat()
                                    )
                                )
                            }
                        }
                        .drawBehind {
                            val layout = textLayoutResult ?: return@drawBehind
                            val len = annotated.length
                            if (len <= 0) return@drawBehind
                            resolvedHighlights.forEach { hl ->
                                if (hl.entity.style == "WAVY") {
                                    val s = (hl.startOffset + offsetShift).coerceIn(0, len)
                                    val e = (hl.endOffset + offsetShift).coerceIn(s, len)
                                    if (e > s) drawWavyUnderline(layout, s, e, Color(hl.entity.colorArgb))
                                }
                            }
                            if (selectionForThisBlock != null && selectionForThisBlock.style == "WAVY") {
                                val s = (selectionForThisBlock.startOffset + offsetShift).coerceIn(0, len)
                                val e = (selectionForThisBlock.endOffset + offsetShift).coerceIn(s, len)
                                if (e > s) drawWavyUnderline(layout, s, e, Color(selectionForThisBlock.colorArgb))
                            }
                        }
                        .pointerInput(blockIndex, effectiveBlock.text, offsetShift) {
                            val touchSlop = viewConfiguration.touchSlop
                            val longPressTimeout = viewConfiguration.longPressTimeoutMillis
                            val linkHitRadiusPx = 24.dp.toPx()
                            val strictHighlightPadPx = 8.dp.toPx()
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val downPos = down.position
                                var cancelledOrDragged = false
                                var upEventPos: Offset? = null
                                val longPressResult = withTimeoutOrNull(longPressTimeout) {
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (change.changedToUpIgnoreConsumed()) {
                                            upEventPos = change.position
                                            break
                                        }
                                        val dist = hypot(change.position.x - downPos.x, change.position.y - downPos.y)
                                        if (dist > touchSlop) {
                                            cancelledOrDragged = true
                                            break
                                        }
                                    }
                                }

                                if (longPressResult != null) {
                                    // Finger lifted or moved past slop before long-press timeout -> check tap
                                    val tapPos = upEventPos
                                    if (!cancelledOrDragged && tapPos != null) {
                                        if (latestSelection != null) {
                                            latestOnClearSelection()
                                            return@awaitEachGesture
                                        }
                                        val layout = textLayoutResult
                                        val ann = latestAnnotated
                                        if (layout != null && ann.isNotEmpty()) {
                                            val hitLink = findClosestLinkHit(
                                                annotated = ann,
                                                layout = layout,
                                                tapPos = tapPos,
                                                maxDistancePx = linkHitRadiusPx
                                            )
                                            if (hitLink != null) {
                                                val (linkAnn, linkRect) = hitLink
                                                val label = ann.text.substring(
                                                    linkAnn.start.coerceIn(0, ann.length),
                                                    linkAnn.end.coerceIn(0, ann.length)
                                                ).trim()
                                                val linkAnchor = textRootPos + Offset((linkRect.left + linkRect.right) / 2f, linkRect.top)
                                                latestOnLinkClick(linkAnn.item, label, linkAnchor)
                                                return@awaitEachGesture
                                            }

                                            val charIdx = resolveCharIndexFromTouch(layout, tapPos, ann.length)
                                                .coerceIn(0, (ann.length - 1).coerceAtLeast(0))
                                            val charBox = runCatching { layout.getBoundingBox(charIdx) }.getOrNull()
                                            val isInsideCharBox = charBox != null &&
                                                distanceToRect(tapPos, charBox) <= strictHighlightPadPx
                                            if (isInsideCharBox) {
                                                val rawCharIdx = charIdx - offsetShift
                                                val hit = latestResolvedHighlights.firstOrNull {
                                                    rawCharIdx >= it.startOffset && rawCharIdx < it.endOffset
                                                }
                                                if (hit != null) {
                                                    val midIdx = (((hit.startOffset + hit.endOffset) / 2) + offsetShift)
                                                        .coerceIn(0, (ann.length - 1).coerceAtLeast(0))
                                                    val hitBox = runCatching { layout.getBoundingBox(midIdx) }.getOrNull()
                                                    val hitAnchor = if (hitBox != null) {
                                                        textRootPos + Offset((hitBox.left + hitBox.right) / 2f, hitBox.top)
                                                    } else textRootPos + tapPos
                                                    latestOnTapHighlight(hit.entity, effectiveBlock.text, hitAnchor)
                                                    return@awaitEachGesture
                                                }
                                            }
                                        }
                                        latestOnToggleOverlay()
                                    }
                                    return@awaitEachGesture
                                }

                                // Long-press fired! Select word at finger & continue dragging smoothly in SAME gesture
                                val layout = textLayoutResult ?: return@awaitEachGesture
                                if (effectiveBlock.text.isBlank()) return@awaitEachGesture
                                val annLen = latestAnnotated.length.coerceAtLeast(1)
                                val startChar = resolveCharIndexFromTouch(layout, downPos, annLen)
                                val rawIdx = (startChar - offsetShift).coerceIn(0, (effectiveBlock.text.length - 1).coerceAtLeast(0))
                                val (wordStart, wordEnd) = findWordBoundsAt(effectiveBlock.text, rawIdx)
                                val startBox = runCatching {
                                    layout.getBoundingBox((wordStart + offsetShift).coerceIn(0, annLen - 1))
                                }.getOrNull()
                                val anchor = if (startBox != null) {
                                    textRootPos + Offset((startBox.left + startBox.right) / 2f, startBox.top)
                                } else {
                                    textRootPos + downPos
                                }
                                val initialSel = ActiveInPlaceSelection(
                                    blockIndex = blockIndex,
                                    paragraphText = effectiveBlock.text,
                                    startOffset = wordStart,
                                    endOffset = wordEnd,
                                    style = "HIGHLIGHT",
                                    colorArgb = PRESET_HIGHLIGHT_COLORS.first(),
                                    existingHighlight = null,
                                    anchorOffset = anchor
                                )
                                latestOnStartSelection(initialSel)

                                // Track smooth multi-paragraph expansion while finger stays down
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    change.consume()
                                    val curSel = latestSelection ?: continue
                                    val rootTouch = textRootPos + change.position
                                    val crossHit = selectionRegistry?.resolveCharAtRootPos(rootTouch, blockIndex)
                                    if (crossHit != null && crossHit.first != blockIndex && selectionRegistry != null) {
                                        val updated = selectionRegistry.buildSelectionBetween(
                                            anchorBlock = blockIndex,
                                            anchorOffset = wordStart,
                                            focusBlock = crossHit.first,
                                            focusOffset = crossHit.second,
                                            base = curSel
                                        )
                                        latestOnUpdateSelection(updated)
                                    } else {
                                        val curChar = resolveCharIndexFromTouch(layout, change.position, annLen)
                                        val curRaw = (curChar - offsetShift).coerceIn(0, effectiveBlock.text.length)
                                        val newStart = minOf(wordStart, curRaw)
                                        val newEnd = maxOf(wordEnd, curRaw).coerceAtLeast((newStart + 1).coerceAtMost(effectiveBlock.text.length))
                                        if (curSel.blockIndex != blockIndex || curSel.endBlockIndex != blockIndex ||
                                            newStart != curSel.startOffset || newEnd != curSel.endOffset
                                        ) {
                                            val newBox = runCatching {
                                                layout.getBoundingBox((newStart + offsetShift).coerceIn(0, annLen - 1))
                                            }.getOrNull()
                                            val newAnchor = if (newBox != null) {
                                                textRootPos + Offset((newBox.left + newBox.right) / 2f, newBox.top)
                                            } else curSel.anchorOffset
                                            latestOnUpdateSelection(
                                                curSel.copy(
                                                    blockIndex = blockIndex,
                                                    paragraphText = effectiveBlock.text,
                                                    startOffset = newStart,
                                                    endOffset = newEnd,
                                                    endBlockIndex = blockIndex,
                                                    endBlockOffset = newEnd,
                                                    multiParagraphText = null,
                                                    anchorOffset = newAnchor
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                )

                // Unclipped 48dp draggable blue pentagon handles (start on first block, end on last block)
                val layout = textLayoutResult
                if (selectionForThisBlock != null && layout != null && annotated.isNotEmpty()) {
                    val density = LocalDensity.current
                    val touchBoxPx = with(density) { 48.dp.toPx() }
                    val isStartBlock = blockIndex == selectionForThisBlock.blockIndex
                    val isEndBlock = blockIndex == selectionForThisBlock.endBlockIndex
                    val startCharInAnnotated = (selectionStartForBlock + offsetShift)
                        .coerceIn(0, (annotated.length - 1).coerceAtLeast(0))
                    val endCharInAnnotated = (selectionEndForBlock + offsetShift - 1)
                        .coerceIn(startCharInAnnotated, (annotated.length - 1).coerceAtLeast(0))
                    val startBox = if (isStartBlock) runCatching { layout.getBoundingBox(startCharInAnnotated) }.getOrNull() else null
                    val endBox = if (isEndBlock) runCatching { layout.getBoundingBox(endCharInAnnotated) }.getOrNull() else null

                    if (startBox != null) {
                        DraggableSelectionHandle(
                            blockIndex = blockIndex,
                            isStartHandle = true,
                            anchorOffsetPx = IntOffset(
                                (startBox.left - touchBoxPx / 2f).roundToInt(),
                                (startBox.bottom - 2f).roundToInt()
                            ),
                            paragraphText = effectiveBlock.text,
                            annotatedLength = annotated.length,
                            offsetShift = offsetShift,
                            layout = layout,
                            textRootPos = textRootPos,
                            latestSelection = latestSelection,
                            selectionRegistry = selectionRegistry,
                            onUpdateSelection = latestOnUpdateSelection
                        )
                    }
                    if (endBox != null) {
                        DraggableSelectionHandle(
                            blockIndex = blockIndex,
                            isStartHandle = false,
                            anchorOffsetPx = IntOffset(
                                (endBox.right - touchBoxPx / 2f).roundToInt(),
                                (endBox.bottom - 2f).roundToInt()
                            ),
                            paragraphText = effectiveBlock.text,
                            annotatedLength = annotated.length,
                            offsetShift = offsetShift,
                            layout = layout,
                            textRootPos = textRootPos,
                            latestSelection = latestSelection,
                            selectionRegistry = selectionRegistry,
                            onUpdateSelection = latestOnUpdateSelection
                        )
                    }
                }
            }
        }

        is EpubBlock.StyledBox -> {
            if (settings.enableHtmlBoxStyling) {
                val textIsLight = (0.299f * canvasTextColor.red + 0.587f * canvasTextColor.green + 0.114f * canvasTextColor.blue) > 0.5f
                val boxBgColor = block.backgroundColorArgb?.let { raw ->
                    val c = Color(raw)
                    val lum = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
                    if (textIsLight && lum > 0.65f) Color.White.copy(alpha = 0.06f)
                    else if (!textIsLight && lum < 0.25f) Color.Black.copy(alpha = 0.06f)
                    else c.copy(alpha = c.alpha.coerceAtMost(0.24f))
                } ?: Color.Transparent
                val boxBorderColor = block.borderColorArgb?.let { raw ->
                    adaptCssColorForCanvas(raw, canvasTextColor).copy(alpha = 0.65f)
                } ?: SCENARIO_BORDER_GRAY
                val boxBaseTextColor = block.textColorArgb?.let { raw ->
                    adaptCssColorForCanvas(raw, canvasTextColor)
                } ?: canvasTextColor

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 10.dp)
                        .background(boxBgColor)
                        .border(1.dp, boxBorderColor)
                        .clickable {
                            if (activeSelection != null) onClearSelection() else onToggleOverlayOrStopScroll()
                        }
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!block.title.isNullOrBlank()) {
                        val boxTitleText = remember(block.title, compiledReplaceRules) {
                            ReaderTextReplacer.apply(block.title, compiledReplaceRules)
                        }
                        Text(
                            text = boxTitleText,
                            color = boxBaseTextColor,
                            fontSize = (settings.fontSizeSp + 0.5f).sp,
                            lineHeight = ((settings.fontSizeSp + 0.5f) * 1.35f).sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Serif,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (block.lines.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                    block.lines.forEach { ln ->
                        val effLn = remember(ln, compiledReplaceRules) {
                            ReaderTextReplacer.applyToParagraph(ln, compiledReplaceRules)
                        }
                        val lnResolvedHighlights = remember(effLn.text, blockHighlights) {
                            blockHighlights.mapNotNull { hl ->
                                val needle = hl.selectedText.trim()
                                val found = if (needle.length >= 2) effLn.text.indexOf(needle, ignoreCase = true) else -1
                                if (found >= 0) {
                                    ResolvedBlockHighlight(hl, found, (found + needle.length).coerceAtMost(effLn.text.length))
                                } else null
                            }
                        }
                        val lnAnnotated = remember(effLn, lnResolvedHighlights) {
                            buildParagraphAnnotatedString(effLn, "", lnResolvedHighlights, null)
                        }
                        val lnTextColor = effLn.defaultTextColorArgb?.let {
                            adaptCssColorForCanvas(it, canvasTextColor)
                        } ?: boxBaseTextColor
                        val lnStyle = TextStyle(
                            color = lnTextColor,
                            fontSize = settings.fontSizeSp.sp,
                            lineHeight = (settings.fontSizeSp * settings.lineHeightMultiplier).sp,
                            fontFamily = FontFamily.Serif,
                            textAlign = if (effLn.isCentered || block.isCentered) TextAlign.Center else TextAlign.Start
                        )
                        var lnLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
                        var lnRootPos by remember { mutableStateOf(Offset.Zero) }
                        Text(
                            text = lnAnnotated,
                            style = lnStyle,
                            onTextLayout = { lnLayout = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { lnRootPos = it.positionInRoot() }
                                .pointerInput(lnAnnotated, lnResolvedHighlights) {
                                    detectTapGestures(
                                        onTap = { tapPos ->
                                            if (activeSelection != null) {
                                                onClearSelection()
                                                return@detectTapGestures
                                            }
                                            val l = lnLayout
                                            if (l != null && lnAnnotated.isNotEmpty()) {
                                                val hitLink = findClosestLinkHit(
                                                    annotated = lnAnnotated,
                                                    layout = l,
                                                    tapPos = tapPos,
                                                    maxDistancePx = 24.dp.toPx()
                                                )
                                                if (hitLink != null) {
                                                    val (ann, rect) = hitLink
                                                    val label = lnAnnotated.text.substring(
                                                        ann.start.coerceIn(0, lnAnnotated.length),
                                                        ann.end.coerceIn(0, lnAnnotated.length)
                                                    ).trim()
                                                    val anchor = lnRootPos + Offset((rect.left + rect.right) / 2f, rect.top)
                                                    onLinkClick(ann.item, label, anchor)
                                                    return@detectTapGestures
                                                }
                                                val charIdx = l.getOffsetForPosition(tapPos).coerceIn(0, (lnAnnotated.length - 1).coerceAtLeast(0))
                                                val hitHl = lnResolvedHighlights.firstOrNull { charIdx >= it.startOffset && charIdx < it.endOffset }
                                                if (hitHl != null) {
                                                    onTapHighlight(hitHl.entity, effLn.text, lnRootPos + tapPos)
                                                    return@detectTapGestures
                                                }
                                            }
                                            onToggleOverlayOrStopScroll()
                                        },
                                        onLongPress = { pressPos ->
                                            val l = lnLayout ?: return@detectTapGestures
                                            if (effLn.text.isBlank()) return@detectTapGestures
                                            val charIdx = l.getOffsetForPosition(pressPos).coerceIn(0, (lnAnnotated.length - 1).coerceAtLeast(0))
                                            val (selStart, selEnd) = findWordBoundsAt(effLn.text, charIdx)
                                            onStartSelection(
                                                ActiveInPlaceSelection(
                                                    blockIndex = blockIndex,
                                                    paragraphText = effLn.text,
                                                    startOffset = selStart,
                                                    endOffset = selEnd,
                                                    style = "HIGHLIGHT",
                                                    colorArgb = PRESET_HIGHLIGHT_COLORS.first(),
                                                    existingHighlight = null,
                                                    anchorOffset = lnRootPos + pressPos
                                                )
                                            )
                                        }
                                    )
                                }
                        )
                    }
                }
            } else {
                block.lines.forEach { ln ->
                    Text(
                        text = ln.text,
                        color = canvasTextColor,
                        fontSize = settings.fontSizeSp.sp,
                        lineHeight = (settings.fontSizeSp * settings.lineHeightMultiplier).sp,
                        fontFamily = bodyFontFamily,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        is EpubBlock.Table -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.35f))
            ) {
                block.rows.forEachIndexed { rIdx, rowCells ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (rIdx == 0) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowCells.forEach { cell ->
                            Text(
                                text = cell,
                                color = canvasTextColor,
                                fontSize = (settings.fontSizeSp - 2f).coerceAtLeast(12f).sp,
                                fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (rIdx < block.rows.lastIndex) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.2f))
                    }
                }
            }
        }

        is EpubBlock.Illustration -> {
            if (block.isIcon) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            top = if (compactPrevImage) 0.dp else 8.dp,
                            bottom = if (compactNextImage) 0.dp else 8.dp
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = File(block.filePath),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .heightIn(max = 88.dp)
                            .widthIn(max = 180.dp)
                    )
                }
            } else {
                val aspectModifier = if (block.widthPx > 0 && block.heightPx > 0) {
                    Modifier.aspectRatio((block.widthPx.toFloat() / block.heightPx.toFloat()).coerceIn(0.25f, 4f))
                } else {
                    Modifier
                }
                AsyncImage(
                    model = File(block.filePath),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            top = if (compactPrevImage) 0.dp else 8.dp,
                            bottom = if (compactNextImage) 0.dp else 8.dp
                        )
                        .heightIn(max = 560.dp)
                        .then(aspectModifier)
                        .clip(RoundedCornerShape(if (compactPrevImage || compactNextImage) 0.dp else 4.dp))
                        .combinedClickable(
                            onClick = {
                                if (activeSelection != null) onClearSelection() else onToggleOverlayOrStopScroll()
                            },
                            onLongClick = { onOpenIllustration(block.filePath) }
                        )
                )
            }
        }

        is EpubBlock.Divider -> {
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.22f),
                modifier = Modifier.padding(vertical = 14.dp, horizontal = 36.dp)
            )
        }
    }
}

@Composable
private fun DraggableSelectionHandle(
    blockIndex: Int,
    isStartHandle: Boolean,
    anchorOffsetPx: IntOffset,
    paragraphText: String,
    annotatedLength: Int,
    offsetShift: Int,
    layout: TextLayoutResult,
    textRootPos: Offset,
    latestSelection: ActiveInPlaceSelection?,
    selectionRegistry: ReaderSelectionLayoutRegistry? = null,
    onUpdateSelection: (ActiveInPlaceSelection) -> Unit
) {
    val curSelectionRef by rememberUpdatedState(latestSelection)
    val curTextRootRef by rememberUpdatedState(textRootPos)
    val curLayoutRef by rememberUpdatedState(layout)
    val curOnUpdateRef by rememberUpdatedState(onUpdateSelection)
    var handleRootPos by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .offset { anchorOffsetPx }
            .size(48.dp)
            .onGloballyPositioned { handleRootPos = it.positionInRoot() }
            .pointerInput(blockIndex, isStartHandle, paragraphText, offsetShift) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val initialSel = curSelectionRef ?: return@awaitEachGesture
                    val expectedBlock = if (isStartHandle) initialSel.blockIndex else initialSel.endBlockIndex
                    if (expectedBlock != blockIndex) return@awaitEachGesture
                    down.consume()
                    val fixedAnchorBlock = if (isStartHandle) initialSel.endBlockIndex else initialSel.blockIndex
                    val fixedAnchorOffset = if (isStartHandle) initialSel.endBlockOffset else initialSel.startOffset
                    val startRootFinger = handleRootPos + down.position
                    val grabRefIdx = if (isStartHandle) {
                        (initialSel.startOffset + offsetShift).coerceIn(0, (annotatedLength - 1).coerceAtLeast(0))
                    } else {
                        (initialSel.endBlockOffset + offsetShift - 1).coerceIn(0, (annotatedLength - 1).coerceAtLeast(0))
                    }
                    val grabRefBox = runCatching { curLayoutRef.getBoundingBox(grabRefIdx) }.getOrNull()
                    val grabDeltaY = if (grabRefBox != null) {
                        startRootFinger.y - (curTextRootRef.y + (grabRefBox.top + grabRefBox.bottom) / 2f)
                    } else 24f

                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        val rootFinger = Offset(
                            x = handleRootPos.x + change.position.x,
                            y = handleRootPos.y + change.position.y - grabDeltaY
                        )
                        val cur = curSelectionRef ?: break
                        val crossHit = selectionRegistry?.resolveCharAtRootPos(rootFinger, blockIndex)
                        if (selectionRegistry != null && crossHit != null && (crossHit.first != fixedAnchorBlock || fixedAnchorBlock != blockIndex)) {
                            val updated = selectionRegistry.buildSelectionBetween(
                                anchorBlock = fixedAnchorBlock,
                                anchorOffset = fixedAnchorOffset,
                                focusBlock = crossHit.first,
                                focusOffset = crossHit.second,
                                base = cur
                            )
                            curOnUpdateRef(updated)
                        } else {
                            val localPos = Offset(
                                x = rootFinger.x - curTextRootRef.x,
                                y = rootFinger.y - curTextRootRef.y
                            )
                            val newAnnIdx = resolveCharIndexFromTouch(curLayoutRef, localPos, annotatedLength)
                            val rawIdx = (newAnnIdx - offsetShift).coerceIn(0, paragraphText.length)
                            val rawStart = minOf(fixedAnchorOffset, rawIdx)
                            val rawEnd = maxOf(fixedAnchorOffset, rawIdx)
                                .coerceAtLeast((rawStart + 1).coerceAtMost(paragraphText.length))
                            if (rawStart != cur.startOffset || rawEnd != cur.endOffset || cur.blockIndex != cur.endBlockIndex) {
                                val anchorChar = (rawStart + offsetShift).coerceIn(0, (annotatedLength - 1).coerceAtLeast(0))
                                val newBox = runCatching { curLayoutRef.getBoundingBox(anchorChar) }.getOrNull()
                                val newAnchor = if (newBox != null) {
                                    curTextRootRef + Offset((newBox.left + newBox.right) / 2f, newBox.top)
                                } else cur.anchorOffset
                                curOnUpdateRef(
                                    cur.copy(
                                        blockIndex = blockIndex,
                                        paragraphText = paragraphText,
                                        startOffset = rawStart,
                                        endOffset = rawEnd,
                                        endBlockIndex = blockIndex,
                                        endBlockOffset = rawEnd,
                                        multiParagraphText = null,
                                        anchorOffset = newAnchor
                                    )
                                )
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.TopCenter
    ) {
        SelectionPentagonHandle()
    }
}

@Composable
private fun SelectionPentagonHandle(modifier: Modifier = Modifier) {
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

private fun resolveCharIndexFromTouch(
    layout: TextLayoutResult,
    pos: Offset,
    textLength: Int
): Int {
    if (textLength <= 0 || layout.lineCount <= 0) return 0
    val maxH = (layout.size.height - 1).coerceAtLeast(0).toFloat()
    val clampedY = pos.y.coerceIn(0f, maxH)
    val line = layout.getLineForVerticalPosition(clampedY).coerceIn(0, layout.lineCount - 1)
    if (pos.x >= layout.getLineRight(line) - 2f) {
        return layout.getLineEnd(line, visibleEnd = true).coerceIn(0, textLength)
    }
    if (pos.x <= layout.getLineLeft(line) + 2f) {
        return layout.getLineStart(line).coerceIn(0, textLength)
    }
    val midY = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
    return layout.getOffsetForPosition(Offset(pos.x, midY)).coerceIn(0, textLength)
}

private fun DrawScope.drawWavyUnderline(
    layout: TextLayoutResult,
    startOffset: Int,
    endOffset: Int,
    color: Color
) {
    if (startOffset >= endOffset || layout.lineCount <= 0) return
    val maxOff = (layout.layoutInput.text.length - 1).coerceAtLeast(0)
    val sLine = layout.getLineForOffset(startOffset.coerceIn(0, maxOff))
    val eLine = layout.getLineForOffset((endOffset - 1).coerceIn(0, maxOff))
    val waveWidth = 4.5.dp.toPx()
    val waveAmp = 1.6.dp.toPx()
    val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
    for (line in sLine..eLine) {
        val lineStartOff = maxOf(startOffset, layout.getLineStart(line)).coerceIn(0, maxOff)
        val lineEndOff = minOf(endOffset - 1, layout.getLineEnd(line, visibleEnd = true) - 1).coerceIn(lineStartOff, maxOff)
        val sBox = runCatching { layout.getBoundingBox(lineStartOff) }.getOrNull() ?: continue
        val eBox = runCatching { layout.getBoundingBox(lineEndOff) }.getOrNull() ?: continue
        val startX = sBox.left
        val endX = eBox.right
        if (endX <= startX) continue
        val baseY = layout.getLineBottom(line) - waveAmp - 1f
        val path = Path()
        var x = startX
        var up = true
        path.moveTo(x, baseY)
        while (x < endX) {
            val nextX = (x + waveWidth).coerceAtMost(endX)
            val midX = (x + nextX) / 2f
            val peakY = if (up) baseY - waveAmp else baseY + waveAmp
            path.quadraticTo(midX, peakY, nextX, baseY)
            x = nextX
            up = !up
        }
        drawPath(path = path, color = color, style = stroke)
    }
}

private fun distanceToRect(point: Offset, rect: Rect): Float {
    val dx = when {
        point.x < rect.left -> rect.left - point.x
        point.x > rect.right -> point.x - rect.right
        else -> 0f
    }
    val dy = when {
        point.y < rect.top -> rect.top - point.y
        point.y > rect.bottom -> point.y - rect.bottom
        else -> 0f
    }
    return hypot(dx, dy)
}

private fun findClosestLinkHit(
    annotated: AnnotatedString,
    layout: TextLayoutResult,
    tapPos: Offset,
    maxDistancePx: Float
): Pair<AnnotatedString.Range<String>, Rect>? {
    val links = annotated.getStringAnnotations("EPUB_LINK", 0, annotated.length)
    if (links.isEmpty()) return null
    // 1. Exact tapped character offset check (fixes multi-line TOC hyperlinks!)
    if (annotated.isNotEmpty()) {
        val charIdx = layout.getOffsetForPosition(tapPos).coerceIn(0, (annotated.length - 1).coerceAtLeast(0))
        val exact = links.firstOrNull { charIdx >= it.start && charIdx < it.end }
        if (exact != null) {
            val charBox = runCatching { layout.getBoundingBox(charIdx) }.getOrNull()
            if (charBox != null && distanceToRect(tapPos, charBox) <= maxDistancePx) {
                return exact to charBox
            }
        }
    }
    // 2. Fallback proximity search for tiny footnote markers (*, 1, †)
    var best: Pair<AnnotatedString.Range<String>, Rect>? = null
    var bestDist = maxDistancePx
    for (ann in links) {
        val start = ann.start.coerceIn(0, (annotated.length - 1).coerceAtLeast(0))
        val end = (ann.end - 1).coerceIn(start, (annotated.length - 1).coerceAtLeast(0))
        val startBox = runCatching { layout.getBoundingBox(start) }.getOrNull() ?: continue
        var union = startBox
        if (end > start) {
            val endBox = runCatching { layout.getBoundingBox(end) }.getOrNull()
            if (endBox != null) {
                union = Rect(
                    left = minOf(union.left, endBox.left),
                    top = minOf(union.top, endBox.top),
                    right = maxOf(union.right, endBox.right),
                    bottom = maxOf(union.bottom, endBox.bottom)
                )
            }
        }
        val dist = distanceToRect(tapPos, union)
        if (dist <= bestDist) {
            bestDist = dist
            best = ann to union
        }
    }
    return best
}

private fun adaptCssColorForCanvas(colorArgb: Int, canvasTextColor: Color): Color {
    val c = Color(colorArgb)
    val luminance = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
    val textIsLight = (0.299f * canvasTextColor.red + 0.587f * canvasTextColor.green + 0.114f * canvasTextColor.blue) > 0.5f
    return if (textIsLight && luminance < 0.35f) {
        Color(0xFFB4B8C0)
    } else if (!textIsLight && luminance > 0.78f) {
        Color(0xFF555555)
    } else {
        c
    }
}

private fun isWordPunctuation(c: Char): Boolean =
    c in ".,!?;:\"'()[]{}“”‘’—–…<>«»`~"

private fun findWordBoundsAt(text: String, index: Int): Pair<Int, Int> {
    if (text.isEmpty()) return 0 to 0
    val safe = index.coerceIn(0, text.lastIndex)
    var s = safe
    var e = safe + 1
    while (s > 0 && !text[s - 1].isWhitespace()) s--
    while (e < text.length && !text[e].isWhitespace()) e++
    while (s < e - 1 && isWordPunctuation(text[s])) s++
    while (e > s + 1 && isWordPunctuation(text[e - 1])) e--
    return s to e.coerceAtLeast(s + 1).coerceAtMost(text.length)
}

private fun buildParagraphAnnotatedString(
    block: EpubBlock.Paragraph,
    indentPrefix: String,
    highlights: List<ResolvedBlockHighlight>,
    activeSelection: ActiveInPlaceSelection?,
    selectionStartOverride: Int = activeSelection?.startOffset ?: 0,
    selectionEndOverride: Int = activeSelection?.endOffset ?: 0,
    searchHighlightQuery: String? = null
): AnnotatedString {
    val offsetShift = indentPrefix.length
    val fullText = indentPrefix + block.text
    return buildAnnotatedString {
        append(fullText)
        block.spans.forEach { sp ->
            val s = (sp.start + offsetShift).coerceIn(0, fullText.length)
            val e = (sp.end + offsetShift).coerceIn(s, fullText.length)
            if (e > s) {
                val isLink = !sp.linkHref.isNullOrBlank()
                val textDec = when {
                    (isLink || sp.underline) && sp.strikethrough ->
                        TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                    isLink || sp.underline -> TextDecoration.Underline
                    sp.strikethrough -> TextDecoration.LineThrough
                    else -> null
                }
                val effectiveScale = when {
                    sp.isSuperscript || sp.isSubscript -> sp.fontSizeScale ?: 0.78f
                    else -> sp.fontSizeScale
                }
                addStyle(
                    SpanStyle(
                        fontStyle = if (sp.italic) FontStyle.Italic else null,
                        fontWeight = if (sp.bold) FontWeight.Bold else null,
                        textDecoration = textDec,
                        fontFamily = if (sp.monospace) FontFamily.Monospace else null,
                        fontSize = if (effectiveScale != null) TextUnit(effectiveScale, TextUnitType.Em) else TextUnit.Unspecified,
                        baselineShift = when {
                            sp.isSuperscript -> BaselineShift.Superscript
                            sp.isSubscript -> BaselineShift.Subscript
                            else -> null
                        },
                        fontFeatureSettings = if (sp.isSmallCaps) "smcp" else null,
                        color = when {
                            isLink -> LINK_NIGHT_BLUE
                            sp.textColorArgb != null -> Color(sp.textColorArgb)
                            else -> Color.Unspecified
                        }
                    ),
                    start = s,
                    end = e
                )
                if (isLink) {
                    addStringAnnotation(
                        tag = "EPUB_LINK",
                        annotation = sp.linkHref!!,
                        start = s,
                        end = e
                    )
                }
            }
        }

        highlights.forEach { hl ->
            val s = (hl.startOffset + offsetShift).coerceIn(0, fullText.length)
            val e = (hl.endOffset + offsetShift).coerceIn(s, fullText.length)
            if (e > s) {
                val hlColor = Color(hl.entity.colorArgb)
                val hasNote = !hl.entity.noteText.isNullOrBlank() || !hl.entity.imagePath.isNullOrBlank()
                when {
                    hl.entity.style == "UNDERLINE" || hl.entity.style == "WAVY" -> addStyle(
                        SpanStyle(textDecoration = TextDecoration.Underline, color = hlColor),
                        start = s,
                        end = e
                    )
                    hl.entity.style == "STRIKE" -> addStyle(
                        SpanStyle(textDecoration = TextDecoration.LineThrough),
                        start = s,
                        end = e
                    )
                    hasNote -> addStyle(
                        SpanStyle(
                            background = hlColor.copy(alpha = 0.42f),
                            textDecoration = TextDecoration.Underline
                        ),
                        start = s,
                        end = e
                    )
                    else -> addStyle(
                        SpanStyle(background = hlColor.copy(alpha = 0.48f)),
                        start = s,
                        end = e
                    )
                }
            }
        }

        val sq = searchHighlightQuery?.trim().orEmpty()
        if (sq.length >= 2) {
            var from = 0
            val bodyStart = offsetShift
            while (from <= block.text.length - sq.length) {
                val hit = block.text.indexOf(sq, startIndex = from, ignoreCase = true)
                if (hit < 0) break
                val s = (hit + bodyStart).coerceIn(0, fullText.length)
                val e = (hit + sq.length + bodyStart).coerceIn(s, fullText.length)
                if (e > s) addStyle(SpanStyle(background = SEARCH_MATCH_GOLD, color = Color.Black), start = s, end = e)
                from = hit + sq.length
            }
        }

        if (activeSelection != null) {
            val s = (selectionStartOverride + offsetShift).coerceIn(0, fullText.length)
            val e = (selectionEndOverride + offsetShift).coerceIn(s, fullText.length)
            if (e > s) {
                val selColor = Color(activeSelection.colorArgb)
                val selStyle = if (activeSelection.style == "SOLID") "HIGHLIGHT" else activeSelection.style
                val selSpan = when (selStyle) {
                    "UNDERLINE" -> SpanStyle(
                        textDecoration = TextDecoration.Underline,
                        color = selColor,
                        background = selColor.copy(alpha = 0.14f)
                    )
                    "WAVY" -> SpanStyle(
                        color = selColor,
                        background = selColor.copy(alpha = 0.12f)
                    )
                    "STRIKE" -> SpanStyle(
                        textDecoration = TextDecoration.LineThrough,
                        color = selColor,
                        background = selColor.copy(alpha = 0.14f)
                    )
                    else -> SpanStyle(
                        background = selColor.copy(alpha = 0.52f),
                        color = Color.White
                    )
                }
                addStyle(selSpan, start = s, end = e)
            }
        }
    }
}
