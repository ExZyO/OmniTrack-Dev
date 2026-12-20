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
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.delay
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
import androidx.compose.ui.text.ParagraphStyle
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
import androidx.compose.ui.text.style.TextIndent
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
private val SEARCH_MATCH_ACTIVE_GOLD = Color(0xFFF3C64F)
private val SEARCH_MATCH_SECONDARY_GOLD = Color(0x45F3C64F)
private val SEARCH_MATCH_GOLD = Color(0x99F3C64F)
private val TTS_WORD_ACTIVE_TEAL = Color(0xFF1B8F8C)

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

    fun unregister(blockIndex: Int) {
        entries.remove(blockIndex)
    }

    fun clear() {
        entries.clear()
    }

    fun snapshot(blockIndex: Int): BlockLayoutSnapshot? = entries[blockIndex]

    fun resolveCharAtRootPos(
        rootPos: Offset,
        fallbackBlockIndex: Int,
        viewportTop: Float = Float.NEGATIVE_INFINITY,
        viewportBottom: Float = Float.POSITIVE_INFINITY
    ): Pair<Int, Int>? {
        if (entries.isEmpty()) return null
        val pool = if (viewportTop.isFinite() && viewportBottom.isFinite()) {
            entries.values.filter { snap ->
                snap.rootBottom >= viewportTop - 40f && snap.rootTopLeft.y <= viewportBottom + 40f
            }.ifEmpty { entries.values }
        } else {
            entries.values
        }
        val candidate = pool.firstOrNull { rootPos.y in it.rootTopLeft.y..it.rootBottom }
            ?: pool.minByOrNull { snap ->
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
        base: ActiveInPlaceSelection,
        allBlocks: List<EpubBlock> = emptyList(),
        compiledReplaceRules: List<CompiledReplaceRule> = emptyList()
    ): ActiveInPlaceSelection {
        val (sBlk, sOff, eBlk, eOff) = if (
            anchorBlock < focusBlock || (anchorBlock == focusBlock && anchorOffset <= focusOffset)
        ) {
            listOf(anchorBlock, anchorOffset, focusBlock, focusOffset)
        } else {
            listOf(focusBlock, focusOffset, anchorBlock, anchorOffset)
        }
        fun rawTextForBlock(bIdx: Int): String? {
            entries[bIdx]?.rawText?.let { return it }
            return when (val b = allBlocks.getOrNull(bIdx)) {
                is EpubBlock.Paragraph -> ReaderTextReplacer.applyToParagraph(b, compiledReplaceRules).text
                is EpubBlock.Heading -> ReaderTextReplacer.apply(b.text, compiledReplaceRules)
                is EpubBlock.StyledBox -> b.combinedPlainText(compiledReplaceRules)
                else -> null
            }
        }
        val startText = rawTextForBlock(sBlk) ?: return base
        val endText = rawTextForBlock(eBlk) ?: startText
        val startSnap = entries[sBlk]
        if (sBlk == eBlk) {
            val safeS = sOff.coerceIn(0, startText.length)
            val safeE = eOff.coerceIn(safeS, startText.length).coerceAtLeast((safeS + 1).coerceAtMost(startText.length))
            val newAnchor = if (startSnap != null) {
                val anchorChar = (safeS + startSnap.offsetShift).coerceIn(0, (startSnap.rawText.length + startSnap.offsetShift - 1).coerceAtLeast(0))
                val newBox = runCatching { startSnap.layout.getBoundingBox(anchorChar) }.getOrNull()
                if (newBox != null) startSnap.rootTopLeft + Offset((newBox.left + newBox.right) / 2f, newBox.top) else base.anchorOffset
            } else base.anchorOffset
            return base.copy(
                blockIndex = sBlk,
                paragraphText = startText,
                startOffset = safeS,
                endOffset = safeE,
                endBlockIndex = sBlk,
                endBlockOffset = safeE,
                multiParagraphText = null,
                anchorOffset = newAnchor
            )
        }
        val firstStart = sOff.coerceIn(0, startText.length)
        val lastEnd = eOff.coerceIn(1.coerceAtMost(endText.length), endText.length)
        val joined = buildString {
            for (bIdx in sBlk..eBlk) {
                val text = rawTextForBlock(bIdx) ?: continue
                val piece = when (bIdx) {
                    sBlk -> text.substring(firstStart.coerceIn(0, text.length))
                    eBlk -> text.substring(0, lastEnd.coerceIn(0, text.length))
                    else -> text
                }.trim()
                if (piece.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    append(piece)
                }
            }
        }
        val newAnchor = if (startSnap != null) {
            val anchorChar = (firstStart + startSnap.offsetShift).coerceIn(0, (startSnap.rawText.length + startSnap.offsetShift - 1).coerceAtLeast(0))
            val newBox = runCatching { startSnap.layout.getBoundingBox(anchorChar) }.getOrNull()
            if (newBox != null) startSnap.rootTopLeft + Offset((newBox.left + newBox.right) / 2f, newBox.top) else base.anchorOffset
        } else base.anchorOffset
        return base.copy(
            blockIndex = sBlk,
            paragraphText = startText,
            startOffset = firstStart,
            endOffset = startText.length,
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

private fun resolveBlockHighlightsForText(
    blockText: String,
    blockHighlights: List<ReaderHighlightEntity>,
    projectedBlockHighlights: List<Pair<ReaderHighlightEntity, IntRange>>?,
    bookWideHighlights: List<ReaderHighlightEntity>
): List<ResolvedBlockHighlight> {
    if (blockText.isEmpty() ||
        (blockHighlights.isEmpty() && projectedBlockHighlights.isNullOrEmpty() && bookWideHighlights.isEmpty())
    ) return emptyList()
    val list = ArrayList<ResolvedBlockHighlight>(blockHighlights.size + (projectedBlockHighlights?.size ?: 0) + 4)
    if (projectedBlockHighlights != null) {
        projectedBlockHighlights.forEach { (hl, range) ->
            val s = range.first.coerceIn(0, blockText.length)
            val e = (range.last + 1).coerceIn(s, blockText.length)
            if (e > s) list.add(ResolvedBlockHighlight(hl, s, e))
        }
    } else {
        blockHighlights.forEach { hl ->
            val needle = hl.selectedText.trim()
            val sRaw = hl.startOffset.coerceIn(0, blockText.length)
            val eRaw = hl.endOffset.coerceIn(sRaw, blockText.length)
            val rawMatches = eRaw > sRaw && (needle.isEmpty() || blockText.substring(sRaw, eRaw).equals(needle, ignoreCase = true))
            if (rawMatches) {
                list.add(ResolvedBlockHighlight(hl, sRaw, eRaw))
            } else if (needle.length >= 2) {
                val foundIdx = blockText.indexOf(needle, ignoreCase = true)
                if (foundIdx >= 0) {
                    list.add(ResolvedBlockHighlight(hl, foundIdx, (foundIdx + needle.length).coerceAtMost(blockText.length)))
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
            ReaderAnnotationLocator.findBookWideHighlightRanges(blockText, bw.selectedText).forEach { r ->
                val alreadyCovered = list.any {
                    it.entity.id == bw.id && it.startOffset == r.first && it.endOffset == r.last + 1
                }
                if (!alreadyCovered) {
                    list.add(ResolvedBlockHighlight(bw, r.first, r.last + 1))
                }
            }
        }
    }
    return list
}

private fun findExactHighlightAt(
    highlights: List<ResolvedBlockHighlight>,
    rawCharIdx: Int
): ResolvedBlockHighlight? {
    if (highlights.isEmpty()) return null
    return highlights
        .filter { rawCharIdx >= it.startOffset && rawCharIdx < it.endOffset }
        .minWithOrNull(
            compareByDescending<ResolvedBlockHighlight> {
                !it.entity.noteText.isNullOrBlank() || !it.entity.imagePath.isNullOrBlank()
            }.thenBy { it.endOffset - it.startOffset }
        )
}

private fun findHighlightHitAt(
    highlights: List<ResolvedBlockHighlight>,
    layout: TextLayoutResult,
    tapPos: Offset,
    annotatedLength: Int,
    offsetShift: Int,
    highlightHitPadPx: Float
): ResolvedBlockHighlight? {
    if (highlights.isEmpty() || annotatedLength <= 0) return null
    val charIdx = resolveCharIndexFromTouch(layout, tapPos, annotatedLength)
        .coerceIn(0, (annotatedLength - 1).coerceAtLeast(0))
    val rawCharIdx = charIdx - offsetShift
    findExactHighlightAt(highlights, rawCharIdx)?.let { return it }
    return highlights.filter { hl ->
        val sIdx = (hl.startOffset + offsetShift).coerceIn(0, (annotatedLength - 1).coerceAtLeast(0))
        val eIdx = (hl.endOffset + offsetShift - 1).coerceIn(sIdx, (annotatedLength - 1).coerceAtLeast(0))
        val sBox = runCatching { layout.getBoundingBox(sIdx) }.getOrNull()
        val eBox = runCatching { layout.getBoundingBox(eIdx) }.getOrNull()
        val charBox = runCatching { layout.getBoundingBox(charIdx) }.getOrNull()
        val nearStart = sBox != null && distanceToRect(tapPos, sBox) <= highlightHitPadPx
        val nearEnd = eBox != null && distanceToRect(tapPos, eBox) <= highlightHitPadPx
        val nearChar = charBox != null && distanceToRect(tapPos, charBox) <= highlightHitPadPx &&
            rawCharIdx in (hl.startOffset - 2)..(hl.endOffset + 2)
        nearStart || nearEnd || nearChar
    }.minWithOrNull(
        compareByDescending<ResolvedBlockHighlight> {
            !it.entity.noteText.isNullOrBlank() || !it.entity.imagePath.isNullOrBlank()
        }.thenBy { it.endOffset - it.startOffset }
    )
}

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
    activeSearchCaseSensitive: Boolean = false,
    activeSearchWholeWord: Boolean = false,
    activeSearchPrimaryRange: IntRange? = null,
    activeTtsSentenceRange: IntRange? = null,
    activeTtsWordRange: IntRange? = null,
    ttsHighlightColor: Color = Color(0xFF0E5E5D),
    projectedBlockHighlights: List<Pair<ReaderHighlightEntity, IntRange>>? = null,
    allBlocks: List<EpubBlock> = emptyList(),
    isJumpFlashTarget: Boolean = false,
    onLongPressDragStateChange: ((isDragging: Boolean, rootTouch: Offset?) -> Unit)? = null,
    compactPrevImage: Boolean = false,
    compactNextImage: Boolean = false,
    onToggleOverlayOrStopScroll: () -> Unit,
    onLinkClick: (href: String, label: String, anchorOffset: Offset) -> Unit,
    onTapHighlight: (highlight: ReaderHighlightEntity, hitStart: Int, hitEnd: Int, blockText: String, anchorOffset: Offset) -> Unit,
    onSelectExistingHighlight: (highlight: ReaderHighlightEntity, hitStart: Int, hitEnd: Int, blockText: String, anchorOffset: Offset) -> Unit,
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
            val resolvedHeadingHighlights = remember(headingText, blockHighlights, projectedBlockHighlights, bookWideHighlights) {
                resolveBlockHighlightsForText(headingText, blockHighlights, projectedBlockHighlights, bookWideHighlights)
            }
            val headingSelection = activeSelection?.takeIf { blockIndex in it.blockIndex..it.endBlockIndex }
            val headingSelStart = headingSelection?.let { if (blockIndex == it.blockIndex) it.startOffset else 0 } ?: 0
            val headingSelEnd = headingSelection?.let { if (blockIndex == it.endBlockIndex) it.endBlockOffset else headingText.length } ?: 0
            val headingAnnotated = remember(
                headingText,
                block.spans,
                resolvedHeadingHighlights,
                headingSelection,
                headingSelStart,
                headingSelEnd,
                activeSearchHighlightQuery,
                activeSearchCaseSensitive,
                activeSearchWholeWord,
                activeSearchPrimaryRange,
                activeTtsSentenceRange,
                activeTtsWordRange,
                ttsHighlightColor
            ) {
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
                    resolvedHeadingHighlights.forEach { hl ->
                        val s = hl.startOffset.coerceIn(0, headingText.length)
                        val e = hl.endOffset.coerceIn(s, headingText.length)
                        if (e > s) {
                            val hlColor = Color(hl.entity.colorArgb)
                            val style = if (hl.entity.style == "SOLID") "HIGHLIGHT" else hl.entity.style
                            val hasNote = !hl.entity.noteText.isNullOrBlank() || !hl.entity.imagePath.isNullOrBlank()
                            val spanStyle = when {
                                style == "UNDERLINE" || style == "WAVY" ->
                                    SpanStyle(textDecoration = TextDecoration.Underline, color = hlColor)
                                style == "STRIKE" ->
                                    SpanStyle(textDecoration = TextDecoration.LineThrough, color = hlColor)
                                hasNote ->
                                    SpanStyle(background = hlColor.copy(alpha = 0.42f), textDecoration = TextDecoration.Underline)
                                else ->
                                    SpanStyle(background = hlColor.copy(alpha = 0.48f))
                            }
                            addStyle(spanStyle, s, e)
                        }
                    }
                    val sq = activeSearchHighlightQuery?.trim().orEmpty()
                    if (sq.isNotEmpty()) {
                        ReaderAnnotationLocator.findSearchMatchesInText(
                            text = headingText,
                            query = sq,
                            caseSensitive = activeSearchCaseSensitive,
                            wholeWord = activeSearchWholeWord
                        ).forEach { r ->
                            val s = r.first.coerceIn(0, headingText.length)
                            val e = (r.last + 1).coerceIn(s, headingText.length)
                            if (e > s) {
                                val isActive = activeSearchPrimaryRange != null &&
                                    r.first <= activeSearchPrimaryRange.last &&
                                    r.last >= activeSearchPrimaryRange.first
                                addStyle(
                                    if (isActive) SpanStyle(
                                        background = SEARCH_MATCH_ACTIVE_GOLD,
                                        color = Color.Black,
                                        fontWeight = FontWeight.SemiBold
                                    ) else SpanStyle(
                                        background = SEARCH_MATCH_SECONDARY_GOLD
                                    ),
                                    s,
                                    e
                                )
                            }
                        }
                    }
                    if (activeTtsSentenceRange != null && !activeTtsSentenceRange.isEmpty()) {
                        val ts = activeTtsSentenceRange.first.coerceIn(0, headingText.length)
                        val te = (activeTtsSentenceRange.last + 1).coerceIn(ts, headingText.length)
                        if (te > ts) {
                            addStyle(SpanStyle(background = ttsHighlightColor), ts, te)
                        }
                    }
                    if (activeTtsWordRange != null && !activeTtsWordRange.isEmpty()) {
                        val ws = activeTtsWordRange.first.coerceIn(0, headingText.length)
                        val we = (activeTtsWordRange.last + 1).coerceIn(ws, headingText.length)
                        if (we > ws) {
                            addStyle(SpanStyle(background = TTS_WORD_ACTIVE_TEAL, color = Color.White), ws, we)
                        }
                    }
                    if (headingSelection != null) {
                        val s = headingSelStart.coerceIn(0, headingText.length)
                        val e = headingSelEnd.coerceIn(s, headingText.length)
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
            val latestHeadingHighlights by rememberUpdatedState(resolvedHeadingHighlights)
            val latestHeadingOnTapHl by rememberUpdatedState(onTapHighlight)
            val latestHeadingOnSelectHl by rememberUpdatedState(onSelectExistingHighlight)
            DisposableEffect(selectionRegistry, blockIndex) {
                onDispose { selectionRegistry?.unregister(blockIndex) }
            }
            Text(
                text = headingAnnotated,
                color = canvasTextColor,
                fontSize = headingSize.sp,
                lineHeight = (headingSize * 1.24f).sp,
                fontWeight = FontWeight.Bold,
                fontFamily = bodyFontFamily,
                textAlign = if (block.isCentered) TextAlign.Center else TextAlign.Start,
                onTextLayout = { layout ->
                    headingLayout = layout
                    selectionRegistry?.register(
                        BlockLayoutSnapshot(
                            blockIndex = blockIndex,
                            layout = layout,
                            rawText = headingText,
                            offsetShift = 0,
                            rootTopLeft = headingRootPos,
                            rootBottom = headingRootPos.y + layout.size.height.toFloat()
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isJumpFlashTarget) Modifier
                            .background(SEARCH_MATCH_GOLD.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
                            .drawBehind {
                                drawRect(color = Color(0xFFF3C64F), topLeft = Offset.Zero, size = Size(3.dp.toPx(), size.height))
                            }
                            .padding(start = 8.dp)
                        else Modifier
                    )
                    .padding(top = 18.dp, bottom = 10.dp)
                    .onGloballyPositioned { coords ->
                        headingRootPos = coords.positionInRoot()
                        headingLayout?.let { layout ->
                            selectionRegistry?.register(
                                BlockLayoutSnapshot(
                                    blockIndex = blockIndex,
                                    layout = layout,
                                    rawText = headingText,
                                    offsetShift = 0,
                                    rootTopLeft = headingRootPos,
                                    rootBottom = headingRootPos.y + layout.size.height.toFloat()
                                )
                            )
                        }
                    }
                    .drawBehind {
                        val layout = headingLayout ?: return@drawBehind
                        val len = headingAnnotated.length
                        if (len <= 0) return@drawBehind
                        resolvedHeadingHighlights.forEach { hl ->
                            if (hl.entity.style == "WAVY") {
                                val s = hl.startOffset.coerceIn(0, len)
                                val e = hl.endOffset.coerceIn(s, len)
                                if (e > s) drawWavyUnderline(layout, s, e, Color(hl.entity.colorArgb))
                            }
                        }
                        if (headingSelection != null && headingSelection.style == "WAVY") {
                            val s = headingSelStart.coerceIn(0, len)
                            val e = headingSelEnd.coerceIn(s, len)
                            if (e > s) drawWavyUnderline(layout, s, e, Color(headingSelection.colorArgb))
                        }
                    }
                    .pointerInput(blockIndex, headingAnnotated) {
                        val highlightHitPadPx = 18.dp.toPx()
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
                                    val hitHl = findHighlightHitAt(
                                        highlights = latestHeadingHighlights,
                                        layout = l,
                                        tapPos = tapPos,
                                        annotatedLength = headingAnnotated.length,
                                        offsetShift = 0,
                                        highlightHitPadPx = highlightHitPadPx
                                    )
                                    if (hitHl != null) {
                                        val midIdx = ((hitHl.startOffset + hitHl.endOffset) / 2)
                                            .coerceIn(0, (headingAnnotated.length - 1).coerceAtLeast(0))
                                        val hitBox = runCatching { l.getBoundingBox(midIdx) }.getOrNull()
                                        val hitAnchor = if (hitBox != null) {
                                            headingRootPos + Offset((hitBox.left + hitBox.right) / 2f, hitBox.top)
                                        } else headingRootPos + tapPos
                                        latestHeadingOnTapHl(hitHl.entity, hitHl.startOffset, hitHl.endOffset, headingText, hitAnchor)
                                        return@detectTapGestures
                                    }
                                }
                                onToggleOverlayOrStopScroll()
                            },
                            onLongPress = { pressPos ->
                                val l = headingLayout ?: return@detectTapGestures
                                if (headingText.isBlank()) return@detectTapGestures
                                val charIdx = resolveCharIndexFromTouch(l, pressPos, headingText.length)
                                    .coerceIn(0, (headingText.length - 1).coerceAtLeast(0))
                                val existingHit = findExactHighlightAt(latestHeadingHighlights, charIdx)
                                if (existingHit != null) {
                                    val startBox = runCatching {
                                        l.getBoundingBox(existingHit.startOffset.coerceIn(0, (headingText.length - 1).coerceAtLeast(0)))
                                    }.getOrNull()
                                    val anchor = if (startBox != null) {
                                        headingRootPos + Offset((startBox.left + startBox.right) / 2f, startBox.top)
                                    } else headingRootPos + pressPos
                                    latestHeadingOnSelectHl(existingHit.entity, existingHit.startOffset, existingHit.endOffset, headingText, anchor)
                                    return@detectTapGestures
                                }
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
                resolveBlockHighlightsForText(effectiveBlock.text, blockHighlights, projectedBlockHighlights, bookWideHighlights)
            }

            val selectionForThisBlock = activeSelection?.takeIf { blockIndex in it.blockIndex..it.endBlockIndex }
            val selectionStartForBlock = selectionForThisBlock?.let { if (blockIndex == it.blockIndex) it.startOffset else 0 } ?: 0
            val selectionEndForBlock = selectionForThisBlock?.let { if (blockIndex == it.endBlockIndex) it.endBlockOffset else effectiveBlock.text.length } ?: 0

            val annotated = remember(
                effectiveBlock,
                resolvedHighlights,
                effectivePrefix,
                selectionForThisBlock,
                selectionStartForBlock,
                selectionEndForBlock,
                activeSearchHighlightQuery,
                activeSearchCaseSensitive,
                activeSearchWholeWord,
                activeSearchPrimaryRange,
                activeTtsSentenceRange,
                activeTtsWordRange,
                ttsHighlightColor
            ) {
                buildParagraphAnnotatedString(
                    block = effectiveBlock,
                    indentPrefix = effectivePrefix,
                    highlights = resolvedHighlights,
                    activeSelection = selectionForThisBlock,
                    selectionStartOverride = selectionStartForBlock,
                    selectionEndOverride = selectionEndForBlock,
                    searchHighlightQuery = activeSearchHighlightQuery,
                    searchCaseSensitive = activeSearchCaseSensitive,
                    searchWholeWord = activeSearchWholeWord,
                    searchPrimaryRange = activeSearchPrimaryRange,
                    activeTtsSentenceRange = activeTtsSentenceRange,
                    activeTtsWordRange = activeTtsWordRange,
                    ttsHighlightColor = ttsHighlightColor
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
            val latestAllBlocks by rememberUpdatedState(allBlocks)
            val latestReplaceRules by rememberUpdatedState(compiledReplaceRules)
            val latestOnLongPressDragStateChange by rememberUpdatedState(onLongPressDragStateChange)
            DisposableEffect(selectionRegistry, blockIndex) {
                onDispose { selectionRegistry?.unregister(blockIndex) }
            }

            val blockModifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isJumpFlashTarget) Modifier
                        .background(SEARCH_MATCH_GOLD.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
                        .drawBehind {
                            drawRect(color = Color(0xFFF3C64F), topLeft = Offset.Zero, size = Size(3.dp.toPx(), size.height))
                        }
                        .padding(start = 8.dp)
                    else Modifier
                )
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
            val latestOnSelectExistingHighlight by rememberUpdatedState(onSelectExistingHighlight)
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
                                val s = (selectionStartForBlock + offsetShift).coerceIn(0, len)
                                val e = (selectionEndForBlock + offsetShift).coerceIn(s, len)
                                if (e > s) drawWavyUnderline(layout, s, e, Color(selectionForThisBlock.colorArgb))
                            }
                        }
                        .pointerInput(blockIndex, effectiveBlock.text, offsetShift) {
                            val touchSlop = viewConfiguration.touchSlop
                            val longPressTimeout = viewConfiguration.longPressTimeoutMillis
                            val linkHitRadiusPx = 24.dp.toPx()
                            val highlightHitPadPx = 18.dp.toPx()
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

                                            val hit = findHighlightHitAt(
                                                highlights = latestResolvedHighlights,
                                                layout = layout,
                                                tapPos = tapPos,
                                                annotatedLength = ann.length,
                                                offsetShift = offsetShift,
                                                highlightHitPadPx = highlightHitPadPx
                                            )
                                            if (hit != null) {
                                                val midIdx = (((hit.startOffset + hit.endOffset) / 2) + offsetShift)
                                                    .coerceIn(0, (ann.length - 1).coerceAtLeast(0))
                                                val hitBox = runCatching { layout.getBoundingBox(midIdx) }.getOrNull()
                                                val hitAnchor = if (hitBox != null) {
                                                    textRootPos + Offset((hitBox.left + hitBox.right) / 2f, hitBox.top)
                                                } else textRootPos + tapPos
                                                latestOnTapHighlight(hit.entity, hit.startOffset, hit.endOffset, effectiveBlock.text, hitAnchor)
                                                return@awaitEachGesture
                                            }
                                        }
                                        latestOnToggleOverlay()
                                    }
                                    return@awaitEachGesture
                                }

                                // Long-press fired! If pressing inside an existing highlight/note, select its ENTIRE span cleanly
                                val layout = textLayoutResult ?: return@awaitEachGesture
                                if (effectiveBlock.text.isBlank()) return@awaitEachGesture
                                val annLen = latestAnnotated.length.coerceAtLeast(1)
                                val startChar = resolveCharIndexFromTouch(layout, downPos, annLen)
                                val rawIdx = (startChar - offsetShift).coerceIn(0, (effectiveBlock.text.length - 1).coerceAtLeast(0))
                                val existingHit = findExactHighlightAt(latestResolvedHighlights, rawIdx)
                                val dragAnchorStart: Int
                                val dragAnchorEnd: Int
                                var awaitingExpandAfterHighlight = false
                                if (existingHit != null) {
                                    val startBox = runCatching {
                                        layout.getBoundingBox((existingHit.startOffset + offsetShift).coerceIn(0, annLen - 1))
                                    }.getOrNull()
                                    val anchor = if (startBox != null) {
                                        textRootPos + Offset((startBox.left + startBox.right) / 2f, startBox.top)
                                    } else textRootPos + downPos
                                    latestOnSelectExistingHighlight(
                                        existingHit.entity,
                                        existingHit.startOffset,
                                        existingHit.endOffset,
                                        effectiveBlock.text,
                                        anchor
                                    )
                                    dragAnchorStart = existingHit.startOffset
                                    dragAnchorEnd = existingHit.endOffset
                                    awaitingExpandAfterHighlight = true
                                } else {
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
                                    dragAnchorStart = wordStart
                                    dragAnchorEnd = wordEnd
                                }

                                // Track smooth multi-paragraph expansion while finger stays down (only after slop if starting on existing highlight)
                                if (!awaitingExpandAfterHighlight) {
                                    latestOnLongPressDragStateChange?.invoke(true, textRootPos + downPos)
                                }
                                try {
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        change.consume()
                                        if (awaitingExpandAfterHighlight) {
                                            if (hypot(change.position.x - downPos.x, change.position.y - downPos.y) <= touchSlop) {
                                                continue
                                            }
                                            awaitingExpandAfterHighlight = false
                                        }
                                        val curSel = latestSelection ?: continue
                                        val rootTouch = textRootPos + change.position
                                        latestOnLongPressDragStateChange?.invoke(true, rootTouch)
                                        val crossHit = selectionRegistry?.resolveCharAtRootPos(rootTouch, blockIndex)
                                        if (crossHit != null && crossHit.first != blockIndex && selectionRegistry != null) {
                                            val updated = selectionRegistry.buildSelectionBetween(
                                                anchorBlock = blockIndex,
                                                anchorOffset = dragAnchorStart,
                                                focusBlock = crossHit.first,
                                                focusOffset = crossHit.second,
                                                base = curSel,
                                                allBlocks = latestAllBlocks,
                                                compiledReplaceRules = latestReplaceRules
                                            )
                                            latestOnUpdateSelection(updated)
                                        } else {
                                            val curChar = resolveCharIndexFromTouch(layout, change.position, annLen)
                                            val curRaw = (curChar - offsetShift).coerceIn(0, effectiveBlock.text.length)
                                            val newStart = minOf(dragAnchorStart, curRaw)
                                            val newEnd = maxOf(dragAnchorEnd, curRaw).coerceAtLeast((newStart + 1).coerceAtMost(effectiveBlock.text.length))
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
                                } finally {
                                    latestOnLongPressDragStateChange?.invoke(false, null)
                                }
                            }
                        }
                )
            }
        }

        is EpubBlock.StyledBox -> {
            ReaderStyledBoxBlock(
                block = block,
                blockIndex = blockIndex,
                settings = settings,
                canvasTextColor = canvasTextColor,
                bodyFontFamily = bodyFontFamily,
                compiledReplaceRules = compiledReplaceRules,
                blockHighlights = blockHighlights,
                bookWideHighlights = bookWideHighlights,
                projectedBlockHighlights = projectedBlockHighlights,
                activeSelection = activeSelection,
                selectionRegistry = selectionRegistry,
                activeSearchHighlightQuery = activeSearchHighlightQuery,
                activeSearchCaseSensitive = activeSearchCaseSensitive,
                activeSearchWholeWord = activeSearchWholeWord,
                activeSearchPrimaryRange = activeSearchPrimaryRange,
                activeTtsSentenceRange = activeTtsSentenceRange,
                activeTtsWordRange = activeTtsWordRange,
                ttsHighlightColor = ttsHighlightColor,
                allBlocks = allBlocks,
                isJumpFlashTarget = isJumpFlashTarget,
                onLongPressDragStateChange = onLongPressDragStateChange,
                onToggleOverlayOrStopScroll = onToggleOverlayOrStopScroll,
                onLinkClick = onLinkClick,
                onTapHighlight = onTapHighlight,
                onSelectExistingHighlight = onSelectExistingHighlight,
                onStartSelection = onStartSelection,
                onUpdateSelection = onUpdateSelection,
                onClearSelection = onClearSelection
            )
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

/**
 * Overlay sibling mounted ABOVE LazyColumn so both blue pentagon handles survive scrolling
 * across arbitrary numbers of paragraphs without ever being disposed mid-drag, AND smoothly
 * auto-scrolls the list at 60fps when dragging near the top or bottom edge.
 */
@Composable
fun ReaderSelectionHandlesOverlay(
    activeSelection: ActiveInPlaceSelection?,
    selectionRegistry: ReaderSelectionLayoutRegistry,
    listState: LazyListState,
    allBlocks: List<EpubBlock>,
    compiledReplaceRules: List<CompiledReplaceRule>,
    onUpdateSelection: (ActiveInPlaceSelection) -> Unit,
    onDraggingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val touchBoxPx = with(density) { 48.dp.toPx() }
    val edgeZonePx = with(density) { 110.dp.toPx() }
    val minScrollStepPx = with(density) { 2.5.dp.toPx() }
    val maxScrollStepPx = with(density) { 14.dp.toPx() }

    var overlayRootPos by remember { mutableStateOf(Offset.Zero) }
    var overlayHeightPx by remember { mutableStateOf(0f) }
    var activeDragHandle by remember { mutableStateOf<Boolean?>(null) } // true=start, false=end
    var activeDragRootPos by remember { mutableStateOf<Offset?>(null) }
    var fixedAnchorBlock by remember { mutableStateOf(0) }
    var fixedAnchorOffset by remember { mutableStateOf(0) }

    val latestSelection by rememberUpdatedState(activeSelection)
    val latestDragRootPos by rememberUpdatedState(activeDragRootPos)
    val latestAllBlocks by rememberUpdatedState(allBlocks)
    val latestReplaceRules by rememberUpdatedState(compiledReplaceRules)
    val latestOnUpdate by rememberUpdatedState(onUpdateSelection)
    val latestOnDraggingChange by rememberUpdatedState(onDraggingChange)

    LaunchedEffect(activeDragHandle) {
        val dragging = activeDragHandle != null
        latestOnDraggingChange(dragging)
        if (!dragging) return@LaunchedEffect
        while (activeDragHandle != null) {
            val finger = latestDragRootPos
            val topY = overlayRootPos.y
            val botY = overlayRootPos.y + overlayHeightPx
            if (finger != null && overlayHeightPx > 200f) {
                val distFromTop = finger.y - topY
                val distFromBot = botY - finger.y
                val delta = when {
                    distFromBot < edgeZonePx && listState.canScrollForward -> {
                        val frac = ((edgeZonePx - distFromBot) / edgeZonePx).coerceIn(0f, 1f)
                        minScrollStepPx + (maxScrollStepPx - minScrollStepPx) * frac
                    }
                    distFromTop < edgeZonePx && listState.canScrollBackward -> {
                        val frac = ((edgeZonePx - distFromTop) / edgeZonePx).coerceIn(0f, 1f)
                        -(minScrollStepPx + (maxScrollStepPx - minScrollStepPx) * frac)
                    }
                    else -> 0f
                }
                if (delta != 0f) {
                    listState.scrollBy(delta)
                    val curSel = latestSelection
                    if (curSel != null) {
                        val hit = selectionRegistry.resolveCharAtRootPos(finger, curSel.endBlockIndex, topY, botY)
                        if (hit != null) {
                            latestOnUpdate(
                                selectionRegistry.buildSelectionBetween(
                                    anchorBlock = fixedAnchorBlock,
                                    anchorOffset = fixedAnchorOffset,
                                    focusBlock = hit.first,
                                    focusOffset = hit.second,
                                    base = curSel,
                                    allBlocks = latestAllBlocks,
                                    compiledReplaceRules = latestReplaceRules
                                )
                            )
                        }
                    }
                }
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
        val startSnap = selectionRegistry.snapshot(sel.blockIndex)
        val endSnap = selectionRegistry.snapshot(sel.endBlockIndex)

        val startHandleOffset = startSnap?.let { snap ->
            val maxIdx = (snap.rawText.length + snap.offsetShift - 1).coerceAtLeast(0)
            val charIdx = (sel.startOffset + snap.offsetShift).coerceIn(0, maxIdx)
            val box = runCatching { snap.layout.getBoundingBox(charIdx) }.getOrNull() ?: return@let null
            IntOffset(
                ((snap.rootTopLeft.x + box.left - overlayRootPos.x) - touchBoxPx / 2f).roundToInt(),
                ((snap.rootTopLeft.y + box.bottom - overlayRootPos.y) - 2f).roundToInt()
            )
        }
        val endHandleOffset = endSnap?.let { snap ->
            val maxIdx = (snap.rawText.length + snap.offsetShift - 1).coerceAtLeast(0)
            val charIdx = (sel.endBlockOffset + snap.offsetShift - 1).coerceIn(0, maxIdx)
            val box = runCatching { snap.layout.getBoundingBox(charIdx) }.getOrNull() ?: return@let null
            IntOffset(
                ((snap.rootTopLeft.x + box.right - overlayRootPos.x) - touchBoxPx / 2f).roundToInt(),
                ((snap.rootTopLeft.y + box.bottom - overlayRootPos.y) - 2f).roundToInt()
            )
        }

        if (startHandleOffset != null || activeDragHandle == true) {
            key("start_handle") {
                val safeOffset = startHandleOffset ?: IntOffset(-200, -200)
                OverlaySelectionHandle(
                    isStartHandle = true,
                    offsetPx = safeOffset,
                    overlayRootPos = overlayRootPos,
                    onDragStart = { rootPos ->
                        val cur = latestSelection ?: return@OverlaySelectionHandle
                        fixedAnchorBlock = cur.endBlockIndex
                        fixedAnchorOffset = cur.endBlockOffset
                        activeDragRootPos = rootPos
                        activeDragHandle = true
                    },
                    onDragMove = { rootPos ->
                        activeDragRootPos = rootPos
                        val cur = latestSelection ?: return@OverlaySelectionHandle
                        val hit = selectionRegistry.resolveCharAtRootPos(
                            rootPos,
                            cur.blockIndex,
                            overlayRootPos.y,
                            overlayRootPos.y + overlayHeightPx
                        ) ?: return@OverlaySelectionHandle
                        latestOnUpdate(
                            selectionRegistry.buildSelectionBetween(
                                anchorBlock = fixedAnchorBlock,
                                anchorOffset = fixedAnchorOffset,
                                focusBlock = hit.first,
                                focusOffset = hit.second,
                                base = cur,
                                allBlocks = latestAllBlocks,
                                compiledReplaceRules = latestReplaceRules
                            )
                        )
                    },
                    onDragEnd = {
                        activeDragHandle = null
                        activeDragRootPos = null
                    }
                )
            }
        }

        if (endHandleOffset != null || activeDragHandle == false) {
            key("end_handle") {
                val safeOffset = endHandleOffset ?: IntOffset(-200, -200)
                OverlaySelectionHandle(
                    isStartHandle = false,
                    offsetPx = safeOffset,
                    overlayRootPos = overlayRootPos,
                    onDragStart = { rootPos ->
                        val cur = latestSelection ?: return@OverlaySelectionHandle
                        fixedAnchorBlock = cur.blockIndex
                        fixedAnchorOffset = cur.startOffset
                        activeDragRootPos = rootPos
                        activeDragHandle = false
                    },
                    onDragMove = { rootPos ->
                        activeDragRootPos = rootPos
                        val cur = latestSelection ?: return@OverlaySelectionHandle
                        val hit = selectionRegistry.resolveCharAtRootPos(
                            rootPos,
                            cur.endBlockIndex,
                            overlayRootPos.y,
                            overlayRootPos.y + overlayHeightPx
                        ) ?: return@OverlaySelectionHandle
                        latestOnUpdate(
                            selectionRegistry.buildSelectionBetween(
                                anchorBlock = fixedAnchorBlock,
                                anchorOffset = fixedAnchorOffset,
                                focusBlock = hit.first,
                                focusOffset = hit.second,
                                base = cur,
                                allBlocks = latestAllBlocks,
                                compiledReplaceRules = latestReplaceRules
                            )
                        )
                    },
                    onDragEnd = {
                        activeDragHandle = null
                        activeDragRootPos = null
                    }
                )
            }
        }
    }
}

@Composable
private fun OverlaySelectionHandle(
    isStartHandle: Boolean,
    offsetPx: IntOffset,
    overlayRootPos: Offset,
    onDragStart: (Offset) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: () -> Unit
) {
    val latestOverlayRoot by rememberUpdatedState(overlayRootPos)
    val latestOffsetPx by rememberUpdatedState(offsetPx)
    val latestOnStart by rememberUpdatedState(onDragStart)
    val latestOnMove by rememberUpdatedState(onDragMove)
    val latestOnEnd by rememberUpdatedState(onDragEnd)

    Box(
        modifier = Modifier
            .offset { offsetPx }
            .size(48.dp)
            .pointerInput(isStartHandle) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    down.consume()
                    val grabOffset = Offset(0f, 24f)
                    val startRoot = latestOverlayRoot + Offset(latestOffsetPx.x.toFloat(), latestOffsetPx.y.toFloat()) + down.position - grabOffset
                    latestOnStart(startRoot)
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            val curRoot = latestOverlayRoot + Offset(latestOffsetPx.x.toFloat(), latestOffsetPx.y.toFloat()) + change.position - grabOffset
                            latestOnMove(curRoot)
                        }
                    } finally {
                        latestOnEnd()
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
    searchHighlightQuery: String? = null,
    searchCaseSensitive: Boolean = false,
    searchWholeWord: Boolean = false,
    searchPrimaryRange: IntRange? = null,
    activeTtsSentenceRange: IntRange? = null,
    activeTtsWordRange: IntRange? = null,
    ttsHighlightColor: Color = Color(0xFF0E5E5D)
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
        if (sq.isNotEmpty()) {
            val bodyStart = offsetShift
            ReaderAnnotationLocator.findSearchMatchesInText(
                text = block.text,
                query = sq,
                caseSensitive = searchCaseSensitive,
                wholeWord = searchWholeWord
            ).forEach { r ->
                val s = (r.first + bodyStart).coerceIn(0, fullText.length)
                val e = (r.last + 1 + bodyStart).coerceIn(s, fullText.length)
                if (e > s) {
                    val isActive = searchPrimaryRange != null &&
                        r.first <= searchPrimaryRange.last &&
                        r.last >= searchPrimaryRange.first
                    addStyle(
                        if (isActive) SpanStyle(
                            background = SEARCH_MATCH_ACTIVE_GOLD,
                            color = Color.Black,
                            fontWeight = FontWeight.SemiBold
                        ) else SpanStyle(
                            background = SEARCH_MATCH_SECONDARY_GOLD
                        ),
                        start = s,
                        end = e
                    )
                }
            }
        }

        if (activeTtsSentenceRange != null && !activeTtsSentenceRange.isEmpty()) {
            val ts = (activeTtsSentenceRange.first + offsetShift).coerceIn(0, fullText.length)
            val te = (activeTtsSentenceRange.last + 1 + offsetShift).coerceIn(ts, fullText.length)
            if (te > ts) {
                addStyle(SpanStyle(background = ttsHighlightColor), start = ts, end = te)
            }
        }
        if (activeTtsWordRange != null && !activeTtsWordRange.isEmpty()) {
            val ws = (activeTtsWordRange.first + offsetShift).coerceIn(0, fullText.length)
            val we = (activeTtsWordRange.last + 1 + offsetShift).coerceIn(ws, fullText.length)
            if (we > ws) {
                addStyle(SpanStyle(background = TTS_WORD_ACTIVE_TEAL, color = Color.White), start = ws, end = we)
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

@Composable
private fun ReaderStyledBoxBlock(
    block: EpubBlock.StyledBox,
    blockIndex: Int,
    settings: ReaderThemeSettings,
    canvasTextColor: Color,
    bodyFontFamily: FontFamily,
    compiledReplaceRules: List<CompiledReplaceRule>,
    blockHighlights: List<ReaderHighlightEntity>,
    bookWideHighlights: List<ReaderHighlightEntity>,
    projectedBlockHighlights: List<Pair<ReaderHighlightEntity, IntRange>>?,
    activeSelection: ActiveInPlaceSelection?,
    selectionRegistry: ReaderSelectionLayoutRegistry?,
    activeSearchHighlightQuery: String?,
    activeSearchCaseSensitive: Boolean,
    activeSearchWholeWord: Boolean,
    activeSearchPrimaryRange: IntRange?,
    activeTtsSentenceRange: IntRange? = null,
    activeTtsWordRange: IntRange? = null,
    ttsHighlightColor: Color = Color(0xFF0E5E5D),
    allBlocks: List<EpubBlock>,
    isJumpFlashTarget: Boolean,
    onLongPressDragStateChange: ((Boolean, Offset?) -> Unit)?,
    onToggleOverlayOrStopScroll: () -> Unit,
    onLinkClick: (String, String, Offset) -> Unit,
    onTapHighlight: (ReaderHighlightEntity, Int, Int, String, Offset) -> Unit,
    onSelectExistingHighlight: (ReaderHighlightEntity, Int, Int, String, Offset) -> Unit,
    onStartSelection: (ActiveInPlaceSelection) -> Unit,
    onUpdateSelection: (ActiveInPlaceSelection) -> Unit,
    onClearSelection: () -> Unit
) {
    val effTitle = remember(block.title, compiledReplaceRules) {
        block.title?.takeIf { it.isNotBlank() }?.let { ReaderTextReplacer.apply(it, compiledReplaceRules) }
    }
    val effLines = remember(block.lines, compiledReplaceRules) {
        block.lines.map { ReaderTextReplacer.applyToParagraph(it, compiledReplaceRules) }
    }
    val combinedText = remember(effTitle, effLines) {
        buildString {
            if (!effTitle.isNullOrBlank()) append(effTitle)
            effLines.forEach { ln ->
                if (isNotEmpty()) append('\n')
                append(ln.text)
            }
        }
    }
    if (combinedText.isEmpty()) return

    val resolvedHighlights = remember(combinedText, blockHighlights, projectedBlockHighlights, bookWideHighlights) {
        resolveBlockHighlightsForText(combinedText, blockHighlights, projectedBlockHighlights, bookWideHighlights)
    }

    val selectionForThisBlock = activeSelection?.takeIf { blockIndex in it.blockIndex..it.endBlockIndex }
    val selStart = selectionForThisBlock?.let { if (blockIndex == it.blockIndex) it.startOffset else 0 } ?: 0
    val selEnd = selectionForThisBlock?.let { if (blockIndex == it.endBlockIndex) it.endBlockOffset else combinedText.length } ?: 0

    val annotated = remember(
        effTitle,
        effLines,
        combinedText,
        block.isCentered,
        canvasTextColor,
        resolvedHighlights,
        selectionForThisBlock,
        selStart,
        selEnd,
        activeSearchHighlightQuery,
        activeSearchCaseSensitive,
        activeSearchWholeWord,
        activeSearchPrimaryRange,
        activeTtsSentenceRange,
        activeTtsWordRange,
        ttsHighlightColor
    ) {
        buildAnnotatedString {
            var cursor = 0
            if (!effTitle.isNullOrBlank()) {
                val tStart = cursor
                append(effTitle)
                val tEnd = length
                addStyle(
                    SpanStyle(
                        fontWeight = FontWeight.Bold,
                        fontSize = TextUnit(1.06f, TextUnitType.Em)
                    ),
                    tStart,
                    tEnd
                )
                addStyle(
                    ParagraphStyle(
                        textAlign = TextAlign.Center,
                        lineHeight = (settings.fontSizeSp * 1.35f).sp
                    ),
                    tStart,
                    tEnd
                )
                cursor = tEnd
            }
            effLines.forEachIndexed { idx, ln ->
                if (cursor > 0) {
                    append('\n')
                    cursor++
                }
                val lStart = cursor
                append(ln.text)
                val lEnd = length
                if (lEnd > lStart) {
                    val lnAlign = when {
                        ln.isCentered || block.isCentered -> TextAlign.Center
                        ln.isRightAligned -> TextAlign.End
                        else -> TextAlign.Start
                    }
                    val indentSp = (ln.indentLevel.coerceIn(0, 3) * 14).sp
                    addStyle(
                        ParagraphStyle(
                            textAlign = lnAlign,
                            textIndent = if (ln.indentLevel > 0) TextIndent(firstLine = indentSp, restLine = indentSp) else null
                        ),
                        lStart,
                        lEnd
                    )
                    if (ln.defaultTextColorArgb != null) {
                        addStyle(
                            SpanStyle(color = adaptCssColorForCanvas(ln.defaultTextColorArgb!!, canvasTextColor)),
                            lStart,
                            lEnd
                        )
                    }
                    ln.spans.forEach { sp ->
                        val s = (lStart + sp.start).coerceIn(lStart, lEnd)
                        val e = (lStart + sp.end).coerceIn(s, lEnd)
                        if (e > s) {
                            val isLink = !sp.linkHref.isNullOrBlank()
                            val textDec = when {
                                (isLink || sp.underline) && sp.strikethrough ->
                                    TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                                isLink || sp.underline -> TextDecoration.Underline
                                sp.strikethrough -> TextDecoration.LineThrough
                                else -> null
                            }
                            addStyle(
                                SpanStyle(
                                    fontStyle = if (sp.italic) FontStyle.Italic else null,
                                    fontWeight = if (sp.bold) FontWeight.Bold else null,
                                    textDecoration = textDec,
                                    fontFamily = if (sp.monospace) FontFamily.Monospace else null,
                                    fontSize = when {
                                        sp.isSuperscript || sp.isSubscript -> (sp.fontSizeScale ?: 0.78f).let { TextUnit(it, TextUnitType.Em) }
                                        sp.fontSizeScale != null -> TextUnit(sp.fontSizeScale, TextUnitType.Em)
                                        else -> TextUnit.Unspecified
                                    },
                                    baselineShift = when {
                                        sp.isSuperscript -> BaselineShift.Superscript
                                        sp.isSubscript -> BaselineShift.Subscript
                                        else -> null
                                    },
                                    fontFeatureSettings = if (sp.isSmallCaps) "smcp" else null,
                                    color = when {
                                        isLink -> LINK_NIGHT_BLUE
                                        sp.textColorArgb != null -> adaptCssColorForCanvas(sp.textColorArgb, canvasTextColor)
                                        else -> Color.Unspecified
                                    }
                                ),
                                s,
                                e
                            )
                            if (isLink) {
                                addStringAnnotation("EPUB_LINK", sp.linkHref!!, s, e)
                            }
                        }
                    }
                }
                cursor = lEnd
            }

            resolvedHighlights.forEach { hl ->
                val s = hl.startOffset.coerceIn(0, combinedText.length)
                val e = hl.endOffset.coerceIn(s, combinedText.length)
                if (e > s) {
                    val hlColor = Color(hl.entity.colorArgb)
                    val hasNote = !hl.entity.noteText.isNullOrBlank() || !hl.entity.imagePath.isNullOrBlank()
                    when {
                        hl.entity.style == "UNDERLINE" || hl.entity.style == "WAVY" ->
                            addStyle(SpanStyle(textDecoration = TextDecoration.Underline, color = hlColor), s, e)
                        hl.entity.style == "STRIKE" ->
                            addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), s, e)
                        hasNote ->
                            addStyle(SpanStyle(background = hlColor.copy(alpha = 0.42f), textDecoration = TextDecoration.Underline), s, e)
                        else ->
                            addStyle(SpanStyle(background = hlColor.copy(alpha = 0.48f)), s, e)
                    }
                }
            }

            val sq = activeSearchHighlightQuery?.trim().orEmpty()
            if (sq.isNotEmpty()) {
                ReaderAnnotationLocator.findSearchMatchesInText(
                    text = combinedText,
                    query = sq,
                    caseSensitive = activeSearchCaseSensitive,
                    wholeWord = activeSearchWholeWord
                ).forEach { r ->
                    val s = r.first.coerceIn(0, combinedText.length)
                    val e = (r.last + 1).coerceIn(s, combinedText.length)
                    if (e > s) {
                        val isActive = activeSearchPrimaryRange != null &&
                            r.first <= activeSearchPrimaryRange.last &&
                            r.last >= activeSearchPrimaryRange.first
                        addStyle(
                            if (isActive) SpanStyle(
                                background = SEARCH_MATCH_ACTIVE_GOLD,
                                color = Color.Black,
                                fontWeight = FontWeight.SemiBold
                            ) else SpanStyle(background = SEARCH_MATCH_SECONDARY_GOLD),
                            s,
                            e
                        )
                    }
                }
            }

            if (activeTtsSentenceRange != null && !activeTtsSentenceRange.isEmpty()) {
                val ts = activeTtsSentenceRange.first.coerceIn(0, combinedText.length)
                val te = (activeTtsSentenceRange.last + 1).coerceIn(ts, combinedText.length)
                if (te > ts) {
                    addStyle(SpanStyle(background = ttsHighlightColor), ts, te)
                }
            }
            if (activeTtsWordRange != null && !activeTtsWordRange.isEmpty()) {
                val ws = activeTtsWordRange.first.coerceIn(0, combinedText.length)
                val we = (activeTtsWordRange.last + 1).coerceIn(ws, combinedText.length)
                if (we > ws) {
                    addStyle(SpanStyle(background = TTS_WORD_ACTIVE_TEAL, color = Color.White), ws, we)
                }
            }

            if (selectionForThisBlock != null) {
                val s = selStart.coerceIn(0, combinedText.length)
                val e = selEnd.coerceIn(s, combinedText.length)
                if (e > s) {
                    val selColor = Color(selectionForThisBlock.colorArgb)
                    val selStyle = if (selectionForThisBlock.style == "SOLID") "HIGHLIGHT" else selectionForThisBlock.style
                    val selSpan = when (selStyle) {
                        "UNDERLINE" -> SpanStyle(textDecoration = TextDecoration.Underline, color = selColor, background = selColor.copy(alpha = 0.14f))
                        "WAVY" -> SpanStyle(color = selColor, background = selColor.copy(alpha = 0.12f))
                        "STRIKE" -> SpanStyle(textDecoration = TextDecoration.LineThrough, color = selColor, background = selColor.copy(alpha = 0.14f))
                        else -> SpanStyle(background = selColor.copy(alpha = 0.52f), color = Color.White)
                    }
                    addStyle(selSpan, s, e)
                }
            }
        }
    }

    val textIsLight = (0.299f * canvasTextColor.red + 0.587f * canvasTextColor.green + 0.114f * canvasTextColor.blue) > 0.5f
    val boxBgColor = block.backgroundColorArgb?.let { raw ->
        val c = Color(raw)
        val lum = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
        if (textIsLight && lum > 0.65f) Color.White.copy(alpha = 0.06f)
        else if (!textIsLight && lum < 0.25f) Color.Black.copy(alpha = 0.06f)
        else c.copy(alpha = c.alpha.coerceAtMost(0.24f))
    } ?: Color.Transparent
    val boxBorderColor = block.borderColorArgb?.let { raw ->
        adaptCssColorForCanvas(raw, canvasTextColor).copy(alpha = 0.68f)
    } ?: SCENARIO_BORDER_GRAY
    val boxBaseTextColor = block.textColorArgb?.let { raw ->
        adaptCssColorForCanvas(raw, canvasTextColor)
    } ?: canvasTextColor

    var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    var textRootPos by remember { mutableStateOf(Offset.Zero) }
    val latestSelection by rememberUpdatedState(activeSelection)
    val latestResolvedHighlights by rememberUpdatedState(resolvedHighlights)
    val latestAnnotated by rememberUpdatedState(annotated)
    val latestAllBlocks by rememberUpdatedState(allBlocks)
    val latestReplaceRules by rememberUpdatedState(compiledReplaceRules)
    val latestOnLongPressDragStateChange by rememberUpdatedState(onLongPressDragStateChange)
    val latestOnStartSelection by rememberUpdatedState(onStartSelection)
    val latestOnUpdateSelection by rememberUpdatedState(onUpdateSelection)
    val latestOnClearSelection by rememberUpdatedState(onClearSelection)
    val latestOnTapHighlight by rememberUpdatedState(onTapHighlight)
    val latestOnSelectExistingHighlight by rememberUpdatedState(onSelectExistingHighlight)
    val latestOnLinkClick by rememberUpdatedState(onLinkClick)
    val latestOnToggleOverlay by rememberUpdatedState(onToggleOverlayOrStopScroll)

    DisposableEffect(selectionRegistry, blockIndex) {
        onDispose { selectionRegistry?.unregister(blockIndex) }
    }

    val containerModifier = Modifier
        .fillMaxWidth()
        .then(
            if (isJumpFlashTarget) Modifier
                .background(SEARCH_MATCH_GOLD.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
                .drawBehind {
                    drawRect(color = Color(0xFFF3C64F), topLeft = Offset.Zero, size = Size(3.dp.toPx(), size.height))
                }
                .padding(start = 6.dp)
            else Modifier
        )
        .then(
            when {
                !settings.enableHtmlBoxStyling -> Modifier.padding(vertical = 4.dp)
                block.isLeftBorderOnly -> Modifier
                    .padding(horizontal = 4.dp, vertical = 8.dp)
                    .background(boxBgColor)
                    .drawBehind {
                        drawRect(
                            color = boxBorderColor,
                            topLeft = Offset.Zero,
                            size = Size(3.dp.toPx(), size.height)
                        )
                    }
                    .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)
                else -> Modifier
                    .padding(horizontal = 4.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(boxBgColor)
                    .border(1.dp, boxBorderColor, RoundedCornerShape(4.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            }
        )

    Box(modifier = containerModifier) {
        Text(
            text = annotated,
            style = TextStyle(
                color = boxBaseTextColor,
                fontSize = settings.fontSizeSp.sp,
                lineHeight = (settings.fontSizeSp * settings.lineHeightMultiplier).sp,
                fontFamily = if (settings.enableHtmlBoxStyling && !block.isLeftBorderOnly) FontFamily.Serif else bodyFontFamily,
                textAlign = if (block.isCentered) TextAlign.Center else TextAlign.Start
            ),
            onTextLayout = { layout ->
                textLayoutResult = layout
                selectionRegistry?.register(
                    BlockLayoutSnapshot(
                        blockIndex = blockIndex,
                        layout = layout,
                        rawText = combinedText,
                        offsetShift = 0,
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
                                rawText = combinedText,
                                offsetShift = 0,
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
                            val s = hl.startOffset.coerceIn(0, len)
                            val e = hl.endOffset.coerceIn(s, len)
                            if (e > s) drawWavyUnderline(layout, s, e, Color(hl.entity.colorArgb))
                        }
                    }
                    if (selectionForThisBlock != null && selectionForThisBlock.style == "WAVY") {
                        val s = selStart.coerceIn(0, len)
                        val e = selEnd.coerceIn(s, len)
                        if (e > s) drawWavyUnderline(layout, s, e, Color(selectionForThisBlock.colorArgb))
                    }
                }
                .pointerInput(blockIndex, combinedText) {
                    val touchSlop = viewConfiguration.touchSlop
                    val longPressTimeout = viewConfiguration.longPressTimeoutMillis
                    val linkHitRadiusPx = 24.dp.toPx()
                    val highlightHitPadPx = 18.dp.toPx()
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
                                if (hypot(change.position.x - downPos.x, change.position.y - downPos.y) > touchSlop) {
                                    cancelledOrDragged = true
                                    break
                                }
                            }
                        }

                        if (longPressResult != null) {
                            val tapPos = upEventPos
                            if (!cancelledOrDragged && tapPos != null) {
                                if (latestSelection != null) {
                                    latestOnClearSelection()
                                    return@awaitEachGesture
                                }
                                val layout = textLayoutResult
                                val ann = latestAnnotated
                                if (layout != null && ann.isNotEmpty()) {
                                    val hitLink = findClosestLinkHit(ann, layout, tapPos, linkHitRadiusPx)
                                    if (hitLink != null) {
                                        val (linkAnn, linkRect) = hitLink
                                        val label = ann.text.substring(
                                            linkAnn.start.coerceIn(0, ann.length),
                                            linkAnn.end.coerceIn(0, ann.length)
                                        ).trim()
                                        latestOnLinkClick(linkAnn.item, label, textRootPos + Offset((linkRect.left + linkRect.right) / 2f, linkRect.top))
                                        return@awaitEachGesture
                                    }
                                    val hit = findHighlightHitAt(
                                        highlights = latestResolvedHighlights,
                                        layout = layout,
                                        tapPos = tapPos,
                                        annotatedLength = ann.length,
                                        offsetShift = 0,
                                        highlightHitPadPx = highlightHitPadPx
                                    )
                                    if (hit != null) {
                                        val midIdx = ((hit.startOffset + hit.endOffset) / 2).coerceIn(0, (ann.length - 1).coerceAtLeast(0))
                                        val hitBox = runCatching { layout.getBoundingBox(midIdx) }.getOrNull()
                                        val hitAnchor = if (hitBox != null) textRootPos + Offset((hitBox.left + hitBox.right) / 2f, hitBox.top) else textRootPos + tapPos
                                        latestOnTapHighlight(hit.entity, hit.startOffset, hit.endOffset, combinedText, hitAnchor)
                                        return@awaitEachGesture
                                    }
                                }
                                latestOnToggleOverlay()
                            }
                            return@awaitEachGesture
                        }

                        val layout = textLayoutResult ?: return@awaitEachGesture
                        val annLen = latestAnnotated.length.coerceAtLeast(1)
                        val startChar = resolveCharIndexFromTouch(layout, downPos, annLen).coerceIn(0, (combinedText.length - 1).coerceAtLeast(0))
                        val existingHit = findExactHighlightAt(latestResolvedHighlights, startChar)
                        val dragAnchorStart: Int
                        val dragAnchorEnd: Int
                        var awaitingExpandAfterHighlight = false
                        if (existingHit != null) {
                            val startBox = runCatching { layout.getBoundingBox(existingHit.startOffset.coerceIn(0, annLen - 1)) }.getOrNull()
                            val anchor = if (startBox != null) textRootPos + Offset((startBox.left + startBox.right) / 2f, startBox.top) else textRootPos + downPos
                            latestOnSelectExistingHighlight(existingHit.entity, existingHit.startOffset, existingHit.endOffset, combinedText, anchor)
                            dragAnchorStart = existingHit.startOffset
                            dragAnchorEnd = existingHit.endOffset
                            awaitingExpandAfterHighlight = true
                        } else {
                            val (wordStart, wordEnd) = findWordBoundsAt(combinedText, startChar)
                            val startBox = runCatching { layout.getBoundingBox(wordStart.coerceIn(0, annLen - 1)) }.getOrNull()
                            val anchor = if (startBox != null) textRootPos + Offset((startBox.left + startBox.right) / 2f, startBox.top) else textRootPos + downPos
                            latestOnStartSelection(
                                ActiveInPlaceSelection(
                                    blockIndex = blockIndex,
                                    paragraphText = combinedText,
                                    startOffset = wordStart,
                                    endOffset = wordEnd,
                                    style = "HIGHLIGHT",
                                    colorArgb = PRESET_HIGHLIGHT_COLORS.first(),
                                    existingHighlight = null,
                                    anchorOffset = anchor
                                )
                            )
                            dragAnchorStart = wordStart
                            dragAnchorEnd = wordEnd
                        }
                        if (!awaitingExpandAfterHighlight) {
                            latestOnLongPressDragStateChange?.invoke(true, textRootPos + downPos)
                        }
                        try {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                change.consume()
                                if (awaitingExpandAfterHighlight) {
                                    if (hypot(change.position.x - downPos.x, change.position.y - downPos.y) <= touchSlop) {
                                        continue
                                    }
                                    awaitingExpandAfterHighlight = false
                                }
                                val curSel = latestSelection ?: continue
                                val rootTouch = textRootPos + change.position
                                latestOnLongPressDragStateChange?.invoke(true, rootTouch)
                                val crossHit = selectionRegistry?.resolveCharAtRootPos(rootTouch, blockIndex)
                                if (crossHit != null && crossHit.first != blockIndex && selectionRegistry != null) {
                                    latestOnUpdateSelection(
                                        selectionRegistry.buildSelectionBetween(
                                            anchorBlock = blockIndex,
                                            anchorOffset = dragAnchorStart,
                                            focusBlock = crossHit.first,
                                            focusOffset = crossHit.second,
                                            base = curSel,
                                            allBlocks = latestAllBlocks,
                                            compiledReplaceRules = latestReplaceRules
                                        )
                                    )
                                } else {
                                    val curChar = resolveCharIndexFromTouch(layout, change.position, annLen).coerceIn(0, combinedText.length)
                                    val newStart = minOf(dragAnchorStart, curChar)
                                    val newEnd = maxOf(dragAnchorEnd, curChar).coerceAtLeast((newStart + 1).coerceAtMost(combinedText.length))
                                    if (curSel.blockIndex != blockIndex || curSel.endBlockIndex != blockIndex ||
                                        newStart != curSel.startOffset || newEnd != curSel.endOffset
                                    ) {
                                        val newBox = runCatching { layout.getBoundingBox(newStart.coerceIn(0, annLen - 1)) }.getOrNull()
                                        val newAnchor = if (newBox != null) textRootPos + Offset((newBox.left + newBox.right) / 2f, newBox.top) else curSel.anchorOffset
                                        latestOnUpdateSelection(
                                            curSel.copy(
                                                blockIndex = blockIndex,
                                                paragraphText = combinedText,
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
                        } finally {
                            latestOnLongPressDragStateChange?.invoke(false, null)
                        }
                    }
                }
        )
    }
}
