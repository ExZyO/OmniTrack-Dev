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
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.geometry.CornerRadius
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
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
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
import com.omnitrack.app.util.AppLogger
import java.io.File
import kotlin.math.hypot
import kotlin.math.roundToInt

private val LINK_NIGHT_BLUE = Color(0xFF8A94D6)
private val NOTE_ACCENT_BAR = Color(0xFFC49A6C)
private val SCENARIO_BORDER_GRAY = Color(0xFF666666)
private val SELECTION_HANDLE_BLUE = Color(0xFF2196F3)
private val SEARCH_MATCH_ACTIVE_GOLD = Color(0xFFB46900)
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
        viewportBottom: Float = Float.POSITIVE_INFINITY,
        isStartHandle: Boolean? = null,
        snapMarginPx: Float = 0f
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
        val annIdx = resolveCharIndexFromTouch(
            layout = candidate.layout,
            pos = localPos,
            textLength = annLen,
            isStartHandle = isStartHandle,
            snapMarginPx = snapMarginPx
        )
        val rawIdx = (annIdx - candidate.offsetShift).coerceIn(0, candidate.rawText.length)
        val safeIdx = ReaderSelectionHandleMath.snapCharOffsetSafe(
            text = candidate.rawText,
            offset = rawIdx,
            preferForward = isStartHandle == false
        )
        return candidate.blockIndex to safeIdx
    }

    /** Returns start/end handle tip coordinates in root space for the active selection. */
    fun resolveHandleTipsInRoot(sel: ActiveInPlaceSelection): Pair<Offset?, Offset?> {
        val startTip = entries[sel.blockIndex]?.let { snap ->
            val maxIdx = (snap.rawText.length + snap.offsetShift - 1).coerceAtLeast(0)
            val charIdx = (sel.startOffset + snap.offsetShift).coerceIn(0, maxIdx)
            val box = runCatching { snap.layout.getBoundingBox(charIdx) }.getOrNull() ?: return@let null
            Offset(snap.rootTopLeft.x + box.left, snap.rootTopLeft.y + box.bottom)
        }
        val endTip = entries[sel.endBlockIndex]?.let { snap ->
            val maxIdx = (snap.rawText.length + snap.offsetShift - 1).coerceAtLeast(0)
            val charIdx = (sel.endBlockOffset + snap.offsetShift - 1).coerceIn(0, maxIdx)
            val box = runCatching { snap.layout.getBoundingBox(charIdx) }.getOrNull() ?: return@let null
            Offset(snap.rootTopLeft.x + box.right, snap.rootTopLeft.y + box.bottom)
        }
        return startTip to endTip
    }

    /** Returns vertical center of the active character at `(blockIndex, charOffset)` in root space for the magnifier loupe. */
    fun resolveMagnifierSourceInRoot(blockIndex: Int, charOffset: Int, isEnd: Boolean): Offset? {
        val snap = entries[blockIndex] ?: return null
        val maxIdx = (snap.rawText.length + snap.offsetShift - 1).coerceAtLeast(0)
        val adj = if (isEnd) charOffset - 1 else charOffset
        val charIdx = (adj + snap.offsetShift).coerceIn(0, maxIdx)
        val box = runCatching { snap.layout.getBoundingBox(charIdx) }.getOrNull() ?: return null
        val x = if (isEnd) box.right else box.left
        return Offset(snap.rootTopLeft.x + x, snap.rootTopLeft.y + (box.top + box.bottom) * 0.5f)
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

internal data class ResolvedBlockHighlight(
    val entity: ReaderHighlightEntity,
    val startOffset: Int,
    val endOffset: Int
)

internal fun resolveBlockHighlightsForText(
    blockText: String,
    blockHighlights: List<ReaderHighlightEntity>,
    projectedBlockHighlights: List<Pair<ReaderHighlightEntity, IntRange>>?,
    bookWideHighlights: List<ReaderHighlightEntity>
): List<ResolvedBlockHighlight> {
    if (blockText.isEmpty() ||
        (blockHighlights.isEmpty() && projectedBlockHighlights.isNullOrEmpty() && bookWideHighlights.isEmpty())
    ) return emptyList()
    val list = ArrayList<ResolvedBlockHighlight>(blockHighlights.size + (projectedBlockHighlights?.size ?: 0) + 4)
    val coveredIds = HashSet<Long>(blockHighlights.size + (projectedBlockHighlights?.size ?: 0) + 4)
    if (projectedBlockHighlights != null) {
        projectedBlockHighlights.forEach { (hl, range) ->
            val s = range.first.coerceIn(0, blockText.length)
            val e = (range.last + 1).coerceIn(s, blockText.length)
            if (e > s) {
                list.add(ResolvedBlockHighlight(hl, s, e))
                if (hl.id > 0L) coveredIds.add(hl.id)
            }
        }
    }
    // Always merge any blockHighlights whose ID was missing/unprojected (e.g. inner highlight
    // that failed span projection) with strict bounds validation.
    if (blockHighlights.isNotEmpty()) {
        blockHighlights.forEach { hl ->
            if (hl.id > 0L && hl.id in coveredIds) return@forEach
            val isMultiLine = hl.selectedText.contains('\n')
            val needle = if (isMultiLine) {
                hl.selectedText.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            } else {
                hl.selectedText.trim()
            }
            val sRaw = hl.startOffset.coerceIn(0, blockText.length)
            val eRaw = if (isMultiLine) blockText.length else hl.endOffset.coerceIn(sRaw, blockText.length)
            val rawMatches = eRaw > sRaw && (needle.isEmpty() || (
                if (isMultiLine) blockText.substring(sRaw, eRaw).contains(needle, ignoreCase = true)
                else blockText.substring(sRaw, eRaw).equals(needle, ignoreCase = true)
                ))
            if (rawMatches) {
                list.add(ResolvedBlockHighlight(hl, sRaw, eRaw))
            } else if (needle.length >= 2) {
                val foundIdx = blockText.indexOf(needle, ignoreCase = true)
                if (foundIdx >= 0) {
                    list.add(ResolvedBlockHighlight(hl, foundIdx, (foundIdx + needle.length).coerceAtMost(blockText.length)))
                } else if (!isMultiLine && eRaw > sRaw && eRaw <= blockText.length) {
                    list.add(ResolvedBlockHighlight(hl, sRaw, eRaw))
                }
            } else if (!isMultiLine && eRaw > sRaw && eRaw <= blockText.length) {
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
    return list.sortedWith(
        compareByDescending<ResolvedBlockHighlight> { it.endOffset - it.startOffset }
            .thenBy { !it.entity.noteText.isNullOrBlank() || !it.entity.imagePath.isNullOrBlank() }
    )
}

internal fun selectBestHighlightCandidate(candidates: List<ResolvedBlockHighlight>): ResolvedBlockHighlight? {
    if (candidates.isEmpty()) return null
    // Strictly innermost/shortest first -> notes/images -> newest id
    return candidates.minWithOrNull(
        compareBy<ResolvedBlockHighlight> { it.endOffset - it.startOffset }
            .thenByDescending { !it.entity.noteText.isNullOrBlank() || !it.entity.imagePath.isNullOrBlank() }
            .thenByDescending { it.entity.id }
    )
}

internal fun findExactHighlightAt(
    highlights: List<ResolvedBlockHighlight>,
    rawCharIdx: Int
): ResolvedBlockHighlight? {
    if (highlights.isEmpty()) return null
    return selectBestHighlightCandidate(
        highlights.filter { rawCharIdx >= it.startOffset && rawCharIdx < it.endOffset }
    )
}

internal data class HighlightPillRect(
    val highlight: ResolvedBlockHighlight,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
}

/**
 * Pure JVM-testable tight pill hit-tester:
 * 1. Exact visible rounded-pill rect match (shortest -> note -> newest id).
 * 2. Tight cushion (`tinyCushionPx`, e.g. 7dp) ONLY for tiny pills narrower than `tinyMaxWidthPx` (e.g. 20dp).
 * Normal highlights never expand past their visible pill, so gaps between highlights, stacked lines,
 * paragraph gaps, and margins always pass through to the reader menu/tap handler.
 */
internal fun pickHighlightFromPillRects(
    rects: List<HighlightPillRect>,
    tapX: Float,
    tapY: Float,
    tinyMaxWidthPx: Float,
    tinyCushionPx: Float
): ResolvedBlockHighlight? {
    if (rects.isEmpty()) return null
    val exactHits = rects
        .filter { tapX in it.left..it.right && tapY in it.top..it.bottom }
        .map { it.highlight }
    selectBestHighlightCandidate(exactHits)?.let { return it }

    if (tinyCushionPx <= 0f || tinyMaxWidthPx <= 0f) return null
    val tinyHits = rects
        .filter { r ->
            r.width < tinyMaxWidthPx &&
                distanceToRect(Offset(tapX, tapY), Rect(r.left, r.top, r.right, r.bottom)) <= tinyCushionPx
        }
        .map { it.highlight }
    return selectBestHighlightCandidate(tinyHits)
}

internal fun findHighlightHitAt(
    highlights: List<ResolvedBlockHighlight>,
    layout: TextLayoutResult,
    tapPos: Offset,
    annotatedLength: Int,
    offsetShift: Int,
    highlightHitPadPx: Float,
    pillPadHPx: Float = 0f,
    pillPadVPx: Float = 0f,
    tinyMaxWidthPx: Float = 0f,
    tinyCushionPx: Float = 0f,
    blockIndexForLog: Int = -1
): ResolvedBlockHighlight? {
    if (highlights.isEmpty() || annotatedLength <= 0 || layout.lineCount <= 0) return null
    val tappedLine = layout.getLineForVerticalPosition(tapPos.y.coerceIn(0f, (layout.size.height - 1).coerceAtLeast(0).toFloat()))
        .coerceIn(0, layout.lineCount - 1)
    val lineTop = layout.getLineTop(tappedLine) + pillPadVPx
    val lineBottom = layout.getLineBottom(tappedLine) - pillPadVPx
    if (lineBottom <= lineTop) return null

    val lineRects = ArrayList<HighlightPillRect>(highlights.size)
    for (hl in highlights) {
        val s = (hl.startOffset + offsetShift).coerceIn(0, annotatedLength - 1)
        val e = (hl.endOffset + offsetShift - 1).coerceIn(s, annotatedLength - 1)
        val sLine = layout.getLineForOffset(s)
        val eLine = layout.getLineForOffset(e)
        if (tappedLine !in sLine..eLine) continue
        val lineStart = layout.getLineStart(tappedLine).coerceIn(0, annotatedLength - 1)
        val lineEnd = (layout.getLineEnd(tappedLine, visibleEnd = false) - 1).coerceIn(lineStart, annotatedLength - 1)
        val segStart = if (tappedLine == sLine) s else lineStart
        val segEnd = if (tappedLine == eLine) e else lineEnd
        val sBox = runCatching { layout.getBoundingBox(segStart) }.getOrNull() ?: continue
        val eBox = runCatching { layout.getBoundingBox(segEnd) }.getOrNull() ?: continue
        val minX = minOf(sBox.left, eBox.left) - pillPadHPx
        val maxX = maxOf(sBox.right, eBox.right) + pillPadHPx
        if (maxX > minX) {
            lineRects.add(HighlightPillRect(hl, minX, lineTop, maxX, lineBottom))
        }
    }
    val effectiveTinyCushion = if (tinyCushionPx > 0f) tinyCushionPx else minOf(highlightHitPadPx, 0f)
    val picked = pickHighlightFromPillRects(
        rects = lineRects,
        tapX = tapPos.x,
        tapY = tapPos.y,
        tinyMaxWidthPx = tinyMaxWidthPx,
        tinyCushionPx = effectiveTinyCushion
    )
    if (picked != null && blockIndexForLog >= 0) {
        AppLogger.d(
            "ReaderHighlight",
            "tap(pill) blk=$blockIndexForLog cands=${lineRects.joinToString(",") { "${it.highlight.entity.id}:${it.highlight.endOffset - it.highlight.startOffset}" }} picked=${picked.entity.id}(${picked.startOffset}..${picked.endOffset})"
        )
    }
    return picked
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReaderChapterBlockItem(
    block: EpubBlock,
    blockIndex: Int,
    settings: ReaderThemeSettings,
    canvasTextColor: Color,
    bodyFontFamily: FontFamily,
    fontRegistry: ReaderFontRegistry = ReaderFontRegistry.DEFAULT,
    suppressAutoIndentAfter: Boolean = false,
    baseFontStyle: FontStyle,
    textAlign: TextAlign,
    indentPrefix: String,
    compiledReplaceRules: List<CompiledReplaceRule>,
    blockHighlights: List<ReaderHighlightEntity>,
    bookWideHighlights: List<ReaderHighlightEntity> = emptyList(),
    activeSelection: ActiveInPlaceSelection? = null,
    selectionProvider: () -> ActiveInPlaceSelection? = { activeSelection },
    selectionRegistry: ReaderSelectionLayoutRegistry? = null,
    activeSearchHighlightQuery: String? = null,
    activeSearchCaseSensitive: Boolean = false,
    activeSearchWholeWord: Boolean = false,
    activeSearchPrimaryRange: IntRange? = null,
    activeTtsSentenceRange: IntRange? = null,
    activeTtsWordRange: IntRange? = null,
    ttsSentenceRangeProvider: () -> IntRange? = { activeTtsSentenceRange },
    ttsWordRangeProvider: () -> IntRange? = { activeTtsWordRange },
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
            val rawHeadingText = remember(block.text, compiledReplaceRules) {
                ReaderTextReplacer.apply(block.text, compiledReplaceRules)
            }
            val headingText = remember(rawHeadingText, block.textTransform) {
                applyLengthSafeTextTransform(rawHeadingText, block.textTransform)
            }
            val headingSize = resolveHeadingEmSize(block.level, block.fontSizeScale, settings.fontSizeSp)
            val headingFont = remember(block.fontFamily, fontRegistry, bodyFontFamily) {
                fontRegistry.resolveFont(block.fontFamily, bodyFontFamily)
            }
            val headingColor = ReaderPublisherColorAdapter.resolveTextColor(
                block.textColorArgb, block.darkTextColorArgb, canvasTextColor
            ) ?: canvasTextColor
            val headingAlign = when (block.textAlign) {
                "center" -> TextAlign.Center
                "right" -> TextAlign.End
                "left" -> TextAlign.Start
                else -> if (block.isCentered) TextAlign.Center else TextAlign.Start
            }
            val headingTopPad = emToClampedDp(block.marginTopEm, settings.fontSizeSp, 42f).takeIf { it > 0f } ?: 18f
            val headingBottomPad = emToClampedDp(block.marginBottomEm, settings.fontSizeSp, 28f).takeIf { it > 0f } ?: 10f
            val hasHeadingBottomBorder = block.borderBottomWidthDp > 0.05f
            val headingBorderColor = if (hasHeadingBottomBorder) {
                ReaderPublisherColorAdapter.resolveBorderColor(
                    block.borderBottomColorArgb, block.darkBorderColorArgb, canvasTextColor,
                    fallback = canvasTextColor.copy(alpha = 0.24f)
                )
            } else Color.Transparent
            val resolvedHeadingHighlights = remember(headingText, blockHighlights, projectedBlockHighlights, bookWideHighlights) {
                resolveBlockHighlightsForText(headingText, blockHighlights, projectedBlockHighlights, bookWideHighlights)
            }
            val headingAnnotated = remember(
                headingText,
                block.spans,
                canvasTextColor,
                fontRegistry,
                activeSearchHighlightQuery,
                activeSearchCaseSensitive,
                activeSearchWholeWord,
                activeSearchPrimaryRange
            ) {
                buildAnnotatedString {
                    append(headingText)
                    block.spans.forEach { sp ->
                        val s = sp.start.coerceIn(0, headingText.length)
                        val e = sp.end.coerceIn(s, headingText.length)
                        if (e > s) {
                            val isLink = !sp.linkHref.isNullOrBlank()
                            addStyle(
                                SpanStyle(
                                    fontStyle = if (sp.italic) FontStyle.Italic else null,
                                    fontWeight = if (sp.bold) FontWeight.Bold else null,
                                    fontFamily = if (sp.monospace) FontFamily.Monospace else sp.fontFamily?.let { fontRegistry.resolveFont(it, headingFont) },
                                    fontSize = resolveSpanFontSize(sp.fontSizeScale, sp.isSuperscript || sp.isSubscript),
                                    baselineShift = when {
                                        sp.isSuperscript -> BaselineShift.Superscript
                                        sp.isSubscript -> BaselineShift.Subscript
                                        else -> null
                                    },
                                    fontFeatureSettings = if (sp.isSmallCaps) "smcp" else null,
                                    color = when {
                                        isLink -> LINK_NIGHT_BLUE
                                        else -> ReaderPublisherColorAdapter.resolveTextColor(sp.textColorArgb, sp.darkTextColorArgb, canvasTextColor) ?: Color.Unspecified
                                    },
                                    textDecoration = if (isLink || sp.underline) TextDecoration.Underline else if (sp.strikethrough) TextDecoration.LineThrough else null
                                ),
                                start = s,
                                end = e
                            )
                            if (isLink) addStringAnnotation("EPUB_LINK", sp.linkHref!!, s, e)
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
                                        color = Color.White,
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
                }
            }
            var headingLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
            var headingRootPos by remember { mutableStateOf(Offset.Zero) }
            val latestHeadingSelectionProvider by rememberUpdatedState(selectionProvider)
            val latestHeadingTtsSentenceProvider by rememberUpdatedState(ttsSentenceRangeProvider)
            val latestHeadingTtsWordProvider by rememberUpdatedState(ttsWordRangeProvider)
            val latestHeadingHighlights by rememberUpdatedState(resolvedHeadingHighlights)
            val latestHeadingOnTapHl by rememberUpdatedState(onTapHighlight)
            val latestHeadingOnSelectHl by rememberUpdatedState(onSelectExistingHighlight)
            DisposableEffect(selectionRegistry, blockIndex) {
                onDispose { selectionRegistry?.unregister(blockIndex) }
            }
            Text(
                text = headingAnnotated,
                style = TextStyle(
                    color = headingColor,
                    fontSize = headingSize.sp,
                    lineHeight = (headingSize * 1.24f).sp,
                    fontWeight = FontWeight.Bold,
                    fontStyle = if (block.isItalic) FontStyle.Italic else FontStyle.Normal,
                    fontFamily = headingFont,
                    letterSpacing = block.letterSpacingEm?.let { TextUnit(it, TextUnitType.Em) } ?: TextUnit.Unspecified,
                    textAlign = headingAlign,
                    lineBreak = LineBreak(
                        strategy = LineBreak.Strategy.Balanced,
                        strictness = LineBreak.Strictness.Strict,
                        wordBreak = LineBreak.WordBreak.Default
                    )
                ),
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
                    .padding(top = headingTopPad.dp, bottom = headingBottomPad.dp)
                    .then(
                        if (hasHeadingBottomBorder) Modifier
                            .drawPublisherBorders(
                                topDp = 0f,
                                bottomDp = block.borderBottomWidthDp,
                                leftDp = 0f,
                                rightDp = 0f,
                                borderStyle = "solid",
                                borderColor = headingBorderColor,
                                cornerRadiusDp = 0f
                            )
                            .padding(bottom = 8.dp)
                        else Modifier
                    )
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
                        drawHighlightsSelectionAndTts(
                            layout = layout,
                            textLength = headingAnnotated.length,
                            rawTextLength = headingText.length,
                            offsetShift = 0,
                            blockIndex = blockIndex,
                            resolvedHighlights = resolvedHeadingHighlights,
                            activeSelection = latestHeadingSelectionProvider(),
                            ttsSentenceRange = latestHeadingTtsSentenceProvider(),
                            ttsWordRange = latestHeadingTtsWordProvider(),
                            ttsHighlightColor = ttsHighlightColor
                        )
                    }
                    .pointerInput(blockIndex, headingAnnotated) {
                        val highlightHitPadPx = 18.dp.toPx()
                        detectTapGestures(
                            onTap = { tapPos ->
                                if (latestHeadingSelectionProvider() != null) {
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
                                        highlightHitPadPx = 0f,
                                        pillPadHPx = 1.5.dp.toPx(),
                                        pillPadVPx = 1.dp.toPx(),
                                        tinyMaxWidthPx = 20.dp.toPx(),
                                        tinyCushionPx = 7.dp.toPx(),
                                        blockIndexForLog = blockIndex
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
                else -> indentPrefix
            }
            val offsetShift = effectivePrefix.length
            val usePrintFirstLineIndent = settings.paragraphIndent &&
                effectiveBlock.listPrefix == null &&
                !effectiveBlock.suppressIndent &&
                !suppressAutoIndentAfter &&
                !effectiveBlock.isCentered &&
                !effectiveBlock.isRightAligned &&
                !effectiveBlock.isFootnote &&
                !effectiveBlock.isBlockquote &&
                !effectiveBlock.preserveWhitespace &&
                !effectiveBlock.isSceneDivider &&
                !effectiveBlock.isDropCap

            // Combine exact + multi-paragraph projected block highlights + book-wide word highlights
            val resolvedHighlights = remember(effectiveBlock.text, blockHighlights, projectedBlockHighlights, bookWideHighlights) {
                resolveBlockHighlightsForText(effectiveBlock.text, blockHighlights, projectedBlockHighlights, bookWideHighlights)
            }

            val resolvedParaFont = remember(effectiveBlock.fontFamily, effectiveBlock.preserveWhitespace, fontRegistry, bodyFontFamily) {
                when {
                    effectiveBlock.preserveWhitespace -> FontFamily.Monospace
                    else -> fontRegistry.resolveFont(effectiveBlock.fontFamily, bodyFontFamily)
                }
            }
            val resolvedTextAlign = when {
                effectiveBlock.isSceneDivider -> TextAlign.Center
                effectiveBlock.explicitAlign == "center" || effectiveBlock.isCentered -> TextAlign.Center
                effectiveBlock.explicitAlign == "right" || effectiveBlock.isRightAligned -> TextAlign.End
                effectiveBlock.explicitAlign == "left" || effectiveBlock.preserveWhitespace -> TextAlign.Start
                else -> textAlign
            }
            val effFontSize = when {
                effectiveBlock.isFootnote -> (settings.fontSizeSp - 2.5f).coerceAtLeast(13f)
                effectiveBlock.isSceneDivider -> (settings.fontSizeSp * 0.90f).coerceAtLeast(13f)
                effectiveBlock.fontSizeScale != null -> (settings.fontSizeSp * effectiveBlock.fontSizeScale.coerceIn(0.75f, 1.55f))
                else -> settings.fontSizeSp
            }
            val effLineHeightMul = effectiveBlock.lineHeightScale?.coerceIn(1.15f, 2.2f) ?: settings.lineHeightMultiplier
            val effectiveTextColor = when {
                effectiveBlock.isFootnote -> canvasTextColor.copy(alpha = 0.80f)
                effectiveBlock.isSceneDivider -> (
                    ReaderPublisherColorAdapter.resolveTextColor(
                        effectiveBlock.defaultTextColorArgb, effectiveBlock.darkTextColorArgb, canvasTextColor
                    ) ?: canvasTextColor.copy(alpha = 0.62f)
                )
                else -> ReaderPublisherColorAdapter.resolveTextColor(
                    effectiveBlock.defaultTextColorArgb, effectiveBlock.darkTextColorArgb, canvasTextColor
                ) ?: canvasTextColor
            }

            val annotated = remember(
                effectiveBlock,
                effectivePrefix,
                canvasTextColor,
                fontRegistry,
                resolvedParaFont,
                activeSearchHighlightQuery,
                activeSearchCaseSensitive,
                activeSearchWholeWord,
                activeSearchPrimaryRange
            ) {
                buildParagraphAnnotatedString(
                    block = effectiveBlock,
                    indentPrefix = effectivePrefix,
                    canvasTextColor = canvasTextColor,
                    fontRegistry = fontRegistry,
                    fallbackFont = resolvedParaFont,
                    searchHighlightQuery = activeSearchHighlightQuery,
                    searchCaseSensitive = activeSearchCaseSensitive,
                    searchWholeWord = activeSearchWholeWord,
                    searchPrimaryRange = activeSearchPrimaryRange
                )
            }

            val effLetterSpacing = when {
                effectiveBlock.letterSpacingEm != null -> TextUnit(effectiveBlock.letterSpacingEm, TextUnitType.Em)
                effectiveBlock.isSceneDivider -> TextUnit(0.30f, TextUnitType.Em)
                else -> TextUnit.Unspecified
            }
            val paragraphStyle = TextStyle(
                color = effectiveTextColor,
                fontSize = effFontSize.sp,
                lineHeight = (effFontSize * effLineHeightMul).sp,
                fontFamily = resolvedParaFont,
                fontWeight = if (effectiveBlock.isBold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (effectiveBlock.isBlockquote || effectiveBlock.isItalic) FontStyle.Italic else baseFontStyle,
                fontFeatureSettings = if (effectiveBlock.isSmallCaps) "smcp" else null,
                letterSpacing = effLetterSpacing,
                textAlign = resolvedTextAlign,
                textIndent = if (usePrintFirstLineIndent) TextIndent(firstLine = (effFontSize * 1.55f).sp) else TextIndent.None,
                lineBreak = if (effectiveBlock.preserveWhitespace) {
                    LineBreak.Simple
                } else {
                    LineBreak(
                        strategy = LineBreak.Strategy.HighQuality,
                        strictness = LineBreak.Strictness.Strict,
                        wordBreak = LineBreak.WordBreak.Default
                    )
                },
                hyphens = if (resolvedTextAlign == TextAlign.Justify && !effectiveBlock.preserveWhitespace && effectiveBlock.text.length >= 60) {
                    Hyphens.Auto
                } else {
                    Hyphens.None
                }
            )

            var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
            var textRootPos by remember { mutableStateOf(Offset.Zero) }
            val latestSelectionProvider by rememberUpdatedState(selectionProvider)
            val latestTtsSentenceProvider by rememberUpdatedState(ttsSentenceRangeProvider)
            val latestTtsWordProvider by rememberUpdatedState(ttsWordRangeProvider)
            val latestResolvedHighlights by rememberUpdatedState(resolvedHighlights)
            val latestAnnotated by rememberUpdatedState(annotated)
            val latestAllBlocks by rememberUpdatedState(allBlocks)
            val latestReplaceRules by rememberUpdatedState(compiledReplaceRules)
            val latestOnLongPressDragStateChange by rememberUpdatedState(onLongPressDragStateChange)
            DisposableEffect(selectionRegistry, blockIndex) {
                onDispose { selectionRegistry?.unregister(blockIndex) }
            }

            val paraTopPad = when {
                effectiveBlock.isSceneDivider -> emToClampedDp(effectiveBlock.marginTopEm, settings.fontSizeSp, 32f).takeIf { it > 0f } ?: 14f
                else -> emToClampedDp(effectiveBlock.marginTopEm, settings.fontSizeSp, 28f)
            }
            val paraBottomPad = when {
                effectiveBlock.isSceneDivider -> emToClampedDp(effectiveBlock.marginBottomEm, settings.fontSizeSp, 32f).takeIf { it > 0f } ?: 14f
                else -> emToClampedDp(effectiveBlock.marginBottomEm, settings.fontSizeSp, 24f)
            }
            val paraStartPad = emToClampedDp(effectiveBlock.marginStartEm, settings.fontSizeSp, 36f) + (effectiveBlock.indentLevel * 12f)
            val paraEndPad = emToClampedDp(effectiveBlock.marginEndEm, settings.fontSizeSp, 36f)
            val hasParaBoxDecor = (effectiveBlock.backgroundColorArgb != null || effectiveBlock.darkBackgroundColorArgb != null ||
                effectiveBlock.borderLeftWidthDp > 0.05f || effectiveBlock.borderTopWidthDp > 0.05f || effectiveBlock.borderBottomWidthDp > 0.05f)
            val paraBoxBg = if (hasParaBoxDecor) {
                ReaderPublisherColorAdapter.resolveSurfaceColor(
                    effectiveBlock.backgroundColorArgb, effectiveBlock.darkBackgroundColorArgb, canvasTextColor
                )
            } else Color.Transparent
            val paraBoxBorderColor = if (hasParaBoxDecor) {
                ReaderPublisherColorAdapter.resolveBorderColor(
                    effectiveBlock.borderLeftColorArgb ?: effectiveBlock.borderColorArgb,
                    effectiveBlock.darkBorderColorArgb,
                    canvasTextColor
                )
            } else Color.Transparent

            val blockModifier = Modifier
                .fillMaxWidth()
                .padding(
                    top = paraTopPad.dp,
                    bottom = paraBottomPad.dp,
                    start = paraStartPad.dp,
                    end = paraEndPad.dp
                )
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
                        effectiveBlock.preserveWhitespace -> Modifier
                            .padding(vertical = 6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (ReaderPublisherColorAdapter.isDarkCanvas(canvasTextColor)) Color.White.copy(alpha = 0.05f) else Color.Black.copy(alpha = 0.04f))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                        hasParaBoxDecor && settings.enableHtmlBoxStyling -> Modifier
                            .clip(RoundedCornerShape(effectiveBlock.borderRadiusDp.coerceAtLeast(0f).dp))
                            .background(paraBoxBg)
                            .drawPublisherBorders(
                                topDp = effectiveBlock.borderTopWidthDp,
                                bottomDp = effectiveBlock.borderBottomWidthDp,
                                leftDp = effectiveBlock.borderLeftWidthDp,
                                rightDp = 0f,
                                borderStyle = "solid",
                                borderColor = paraBoxBorderColor,
                                cornerRadiusDp = effectiveBlock.borderRadiusDp
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                        effectiveBlock.isBlockquote -> Modifier
                            .padding(vertical = 4.dp)
                            .drawBehind {
                                drawRect(
                                    color = canvasTextColor.copy(alpha = 0.35f),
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
                            drawHighlightsSelectionAndTts(
                                layout = layout,
                                textLength = annotated.length,
                                rawTextLength = effectiveBlock.text.length,
                                offsetShift = offsetShift,
                                blockIndex = blockIndex,
                                resolvedHighlights = resolvedHighlights,
                                activeSelection = latestSelectionProvider(),
                                ttsSentenceRange = latestTtsSentenceProvider(),
                                ttsWordRange = latestTtsWordProvider(),
                                ttsHighlightColor = ttsHighlightColor
                            )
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
                                var upChange: androidx.compose.ui.input.pointer.PointerInputChange? = null
                                val longPressResult = withTimeoutOrNull(longPressTimeout) {
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (change.changedToUpIgnoreConsumed()) {
                                            upEventPos = change.position
                                            upChange = change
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
                                        upChange?.consume()
                                        if (latestSelectionProvider() != null) {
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
                                                highlightHitPadPx = 0f,
                                                pillPadHPx = 1.5.dp.toPx(),
                                                pillPadVPx = 1.dp.toPx(),
                                                tinyMaxWidthPx = 20.dp.toPx(),
                                                tinyCushionPx = 7.dp.toPx(),
                                                blockIndexForLog = blockIndex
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

                                // Long-press fired! Select word at finger (even inside an existing highlight for independent sub-selection & color layering!)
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
                                val dragAnchorStart = wordStart
                                val dragAnchorEnd = wordEnd

                                // Track smooth multi-paragraph expansion while finger stays down
                                latestOnLongPressDragStateChange?.invoke(true, textRootPos + downPos)
                                try {
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        change.consume()
                                        val curSel = latestSelectionProvider() ?: continue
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
                fontRegistry = fontRegistry,
                compiledReplaceRules = compiledReplaceRules,
                blockHighlights = blockHighlights,
                bookWideHighlights = bookWideHighlights,
                projectedBlockHighlights = projectedBlockHighlights,
                activeSelection = activeSelection,
                selectionProvider = selectionProvider,
                selectionRegistry = selectionRegistry,
                activeSearchHighlightQuery = activeSearchHighlightQuery,
                activeSearchCaseSensitive = activeSearchCaseSensitive,
                activeSearchWholeWord = activeSearchWholeWord,
                activeSearchPrimaryRange = activeSearchPrimaryRange,
                activeTtsSentenceRange = activeTtsSentenceRange,
                activeTtsWordRange = activeTtsWordRange,
                ttsSentenceRangeProvider = ttsSentenceRangeProvider,
                ttsWordRangeProvider = ttsWordRangeProvider,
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
            ReaderRichTableBlock(
                block = block,
                settings = settings,
                canvasTextColor = canvasTextColor,
                fontRegistry = fontRegistry
            )
        }

        is EpubBlock.Illustration -> {
            val cleanCaption = remember(block.caption) { sanitizeIllustrationCaption(block.caption) }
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            top = if (compactPrevImage) 0.dp else 8.dp,
                            bottom = if (compactNextImage) 0.dp else 8.dp
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AsyncImage(
                        model = File(block.filePath),
                        contentDescription = cleanCaption,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 560.dp)
                            .then(aspectModifier)
                            .clip(RoundedCornerShape(if (compactPrevImage || compactNextImage) 0.dp else 4.dp))
                            .combinedClickable(
                                onClick = {
                                    if (selectionProvider() != null) onClearSelection() else onToggleOverlayOrStopScroll()
                                },
                                onLongClick = { onOpenIllustration(block.filePath) }
                            )
                    )
                    if (cleanCaption != null) {
                        Text(
                            text = cleanCaption,
                            color = canvasTextColor.copy(alpha = 0.72f),
                            fontSize = (settings.fontSizeSp - 2.5f).coerceAtLeast(12f).sp,
                            lineHeight = ((settings.fontSizeSp - 2.5f).coerceAtLeast(12f) * 1.35f).sp,
                            fontStyle = FontStyle.Italic,
                            fontFamily = fontRegistry.primaryBodyFont,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, start = 12.dp, end = 12.dp)
                        )
                    }
                }
            }
        }

        is EpubBlock.Divider -> {
            ReaderPublisherDivider(
                block = block,
                canvasTextColor = canvasTextColor
            )
        }
    }
}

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
    var magnifierSourceInParent by mutableStateOf<Offset?>(null)
    var lastHapticKey by mutableStateOf<Pair<Int, Int>?>(null)

    fun reset() {
        activeHandle = null
        grabDelta = Offset.Zero
        lastTargetRootPos = null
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
    val edgeZonePx = with(density) { 110.dp.toPx() }
    val snapMarginPx = with(density) { 12.dp.toPx() }
    val minScrollStepPx = with(density) { 2.5.dp.toPx() }
    val maxScrollStepPx = with(density) { 14.dp.toPx() }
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
        while (dragState.activeHandle != null) {
            val finger = dragState.lastTargetRootPos
            val topY = overlayRootPos.y
            val botY = overlayRootPos.y + overlayHeightPx
            val isStart = dragState.activeHandle == true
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
                        val hit = selectionRegistry.resolveCharAtRootPos(
                            rootPos = finger,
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
                            val magRoot = selectionRegistry.resolveMagnifierSourceInRoot(hit.first, hit.second, isEnd = !isStart)
                            if (magRoot != null) {
                                dragState.magnifierSourceInParent = magRoot - overlayRootPos
                            }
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
    if (snapMarginPx > 0f) {
        if (pos.x >= lineRight + snapMarginPx) {
            return layout.getLineEnd(line, visibleEnd = false).coerceIn(0, textLength)
        }
        if (pos.x <= lineLeft - snapMarginPx) {
            return layout.getLineStart(line).coerceIn(0, textLength)
        }
    }
    val midY = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
    val rawOffset = layout.getOffsetForPosition(Offset(pos.x, midY)).coerceIn(0, textLength)
    if (isStartHandle == null) return rawOffset
    val lineEnd = layout.getLineEnd(line, visibleEnd = false).coerceIn(0, textLength)
    val lineStart = layout.getLineStart(line).coerceIn(0, lineEnd)
    val probeIdx = rawOffset.coerceIn(lineStart, (lineEnd - 1).coerceAtLeast(lineStart))
    val box = runCatching { layout.getBoundingBox(probeIdx) }.getOrNull() ?: return rawOffset
    val midX = (box.left + box.right) * 0.5f
    return if (isStartHandle) {
        // Start handle maps strictly to left boundary of the targeted glyph (selects `.` / `' '` accurately)
        if (pos.x > midX && probeIdx + 1 <= lineEnd) probeIdx + 1 else probeIdx
    } else {
        // End handle maps using right boundary (`endOffset - 1` box.right) so narrow punctuation is included cleanly
        when {
            pos.x >= box.left + (box.right - box.left) * 0.35f -> (probeIdx + 1).coerceAtMost(lineEnd)
            else -> probeIdx
        }
    }.coerceIn(0, textLength)
}

/**
 * Zero-allocation per-line rounded pill highlight renderer executed inside `drawBehind`.
 * Draws saved highlights, TTS sentence/word bands, and active selection without rebuilding
 * `AnnotatedString` or triggering text relayouts during 120Hz handle dragging or Read Aloud.
 */
private fun DrawScope.drawHighlightsSelectionAndTts(
    layout: TextLayoutResult,
    textLength: Int,
    rawTextLength: Int,
    offsetShift: Int,
    blockIndex: Int,
    resolvedHighlights: List<ResolvedBlockHighlight>,
    activeSelection: ActiveInPlaceSelection?,
    ttsSentenceRange: IntRange?,
    ttsWordRange: IntRange?,
    ttsHighlightColor: Color
) {
    if (textLength <= 0 || layout.lineCount <= 0) return
    val cornerRadiusPx = 4.dp.toPx()
    val padHPx = 1.5.dp.toPx()
    val padVPx = 1.dp.toPx()
    val lineStrokePx = 1.5.dp.toPx()

    // 1. Saved highlights (sorted longest-first, notes above plain highlights of equal length).
    // Translucent alpha causes overlapping same-color nested highlights to composite brighter naturally.
    for (i in resolvedHighlights.indices) {
        val hl = resolvedHighlights[i]
        val s = (hl.startOffset + offsetShift).coerceIn(0, textLength)
        val e = (hl.endOffset + offsetShift).coerceIn(s, textLength)
        if (e <= s) continue
        val hlColor = Color(hl.entity.colorArgb)
        val style = if (hl.entity.style == "SOLID") "HIGHLIGHT" else hl.entity.style
        val hasNote = !hl.entity.noteText.isNullOrBlank() || !hl.entity.imagePath.isNullOrBlank()
        when (style) {
            "UNDERLINE" -> drawPerLineUnderlineOrStrike(layout, s, e, hlColor, isStrike = false, strokeWidthPx = lineStrokePx)
            "WAVY" -> drawWavyUnderline(layout, s, e, hlColor)
            "STRIKE" -> drawPerLineUnderlineOrStrike(layout, s, e, hlColor, isStrike = true, strokeWidthPx = lineStrokePx)
            else -> {
                val fillAlpha = if (hasNote) 0.42f else 0.44f
                drawPerLineRoundedHighlight(layout, s, e, hlColor.copy(alpha = fillAlpha), cornerRadiusPx, padHPx, padVPx)
                if (hasNote) {
                    drawPerLineUnderlineOrStrike(layout, s, e, Color(0xFFF3E58D), isStrike = false, strokeWidthPx = 1.4.dp.toPx())
                }
            }
        }
    }

    // 2. Active TTS sentence background
    if (ttsSentenceRange != null && !ttsSentenceRange.isEmpty()) {
        val ts = (ttsSentenceRange.first + offsetShift).coerceIn(0, textLength)
        val te = (ttsSentenceRange.last + 1 + offsetShift).coerceIn(ts, textLength)
        if (te > ts) {
            drawPerLineRoundedHighlight(layout, ts, te, ttsHighlightColor, cornerRadiusPx, padHPx, padVPx)
        }
    }

    // 3. Active TTS spoken word background
    if (ttsWordRange != null && !ttsWordRange.isEmpty()) {
        val ws = (ttsWordRange.first + offsetShift).coerceIn(0, textLength)
        val we = (ttsWordRange.last + 1 + offsetShift).coerceIn(ws, textLength)
        if (we > ws) {
            drawPerLineRoundedHighlight(layout, ws, we, TTS_WORD_ACTIVE_TEAL, cornerRadiusPx, padHPx, padVPx)
        }
    }

    // 4. Active selection (on top of saved highlights & TTS)
    val sel = activeSelection?.takeIf { blockIndex in it.blockIndex..it.endBlockIndex } ?: return
    val rawS = if (blockIndex == sel.blockIndex) sel.startOffset else 0
    val rawE = if (blockIndex == sel.endBlockIndex) sel.endBlockOffset else rawTextLength
    val s = (rawS + offsetShift).coerceIn(0, textLength)
    val e = (rawE + offsetShift).coerceIn(s, textLength)
    if (e <= s) return
    val selColor = Color(sel.colorArgb)
    val selStyle = if (sel.style == "SOLID") "HIGHLIGHT" else sel.style
    when (selStyle) {
        "UNDERLINE" -> {
            drawPerLineRoundedHighlight(layout, s, e, selColor.copy(alpha = 0.16f), cornerRadiusPx, padHPx, padVPx)
            drawPerLineUnderlineOrStrike(layout, s, e, selColor, isStrike = false, strokeWidthPx = 2.dp.toPx())
        }
        "WAVY" -> {
            drawPerLineRoundedHighlight(layout, s, e, selColor.copy(alpha = 0.14f), cornerRadiusPx, padHPx, padVPx)
            drawWavyUnderline(layout, s, e, selColor)
        }
        "STRIKE" -> {
            drawPerLineRoundedHighlight(layout, s, e, selColor.copy(alpha = 0.16f), cornerRadiusPx, padHPx, padVPx)
            drawPerLineUnderlineOrStrike(layout, s, e, selColor, isStrike = true, strokeWidthPx = 2.dp.toPx())
        }
        else -> {
            drawPerLineRoundedHighlight(layout, s, e, selColor.copy(alpha = 0.78f), cornerRadiusPx, padHPx, padVPx)
        }
    }
}

private fun DrawScope.drawPerLineRoundedHighlight(
    layout: TextLayoutResult,
    startOffset: Int,
    endOffset: Int,
    color: Color,
    cornerRadiusPx: Float,
    padHPx: Float,
    padVPx: Float
) {
    val len = layout.layoutInput.text.length
    if (len <= 0 || startOffset >= endOffset || layout.lineCount <= 0) return
    val s = startOffset.coerceIn(0, len - 1)
    val e = (endOffset - 1).coerceIn(s, len - 1)
    val sLine = layout.getLineForOffset(s)
    val eLine = layout.getLineForOffset(e)
    val corner = CornerRadius(cornerRadiusPx, cornerRadiusPx)
    for (line in sLine..eLine) {
        val lineStart = layout.getLineStart(line).coerceIn(0, len - 1)
        val lineEnd = (layout.getLineEnd(line, visibleEnd = false) - 1).coerceIn(lineStart, len - 1)
        val segStart = if (line == sLine) s else lineStart
        val segEnd = if (line == eLine) e else lineEnd
        if (segEnd < segStart) continue
        val sBox = layout.getBoundingBox(segStart)
        val eBox = layout.getBoundingBox(segEnd)
        val minX = minOf(sBox.left, eBox.left) - padHPx
        val maxX = maxOf(sBox.right, eBox.right) + padHPx
        if (maxX <= minX) continue
        val top = layout.getLineTop(line) + padVPx
        val bottom = layout.getLineBottom(line) - padVPx
        if (bottom <= top) continue
        drawRoundRect(
            color = color,
            topLeft = Offset(minX, top),
            size = Size(maxX - minX, bottom - top),
            cornerRadius = corner
        )
    }
}

private fun DrawScope.drawPerLineUnderlineOrStrike(
    layout: TextLayoutResult,
    startOffset: Int,
    endOffset: Int,
    color: Color,
    isStrike: Boolean,
    strokeWidthPx: Float
) {
    val len = layout.layoutInput.text.length
    if (len <= 0 || startOffset >= endOffset || layout.lineCount <= 0) return
    val s = startOffset.coerceIn(0, len - 1)
    val e = (endOffset - 1).coerceIn(s, len - 1)
    val sLine = layout.getLineForOffset(s)
    val eLine = layout.getLineForOffset(e)
    for (line in sLine..eLine) {
        val lineStart = layout.getLineStart(line).coerceIn(0, len - 1)
        val lineEnd = (layout.getLineEnd(line, visibleEnd = true) - 1).coerceIn(lineStart, len - 1)
        val segStart = if (line == sLine) s else lineStart
        val segEnd = if (line == eLine) e else lineEnd
        if (segEnd < segStart) continue
        val sBox = layout.getBoundingBox(segStart)
        val eBox = layout.getBoundingBox(segEnd)
        val minX = minOf(sBox.left, eBox.left)
        val maxX = maxOf(sBox.right, eBox.right)
        if (maxX <= minX) continue
        val lineTop = layout.getLineTop(line)
        val lineBottom = layout.getLineBottom(line)
        val y = if (isStrike) (lineTop + lineBottom) * 0.52f else lineBottom - strokeWidthPx
        drawLine(
            color = color,
            start = Offset(minX, y),
            end = Offset(maxX, y),
            strokeWidth = strokeWidthPx,
            cap = StrokeCap.Round
        )
    }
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
    canvasTextColor: Color = Color.White,
    fontRegistry: ReaderFontRegistry = ReaderFontRegistry.DEFAULT,
    fallbackFont: FontFamily = FontFamily.Serif,
    searchHighlightQuery: String? = null,
    searchCaseSensitive: Boolean = false,
    searchWholeWord: Boolean = false,
    searchPrimaryRange: IntRange? = null
): AnnotatedString {
    val offsetShift = indentPrefix.length
    val transformedBody = applyLengthSafeTextTransform(block.text, block.textTransform)
    val fullText = indentPrefix + transformedBody
    return buildAnnotatedString {
        append(fullText)
        if (block.isDropCap && transformedBody.isNotEmpty()) {
            val firstLetterIdx = transformedBody.indexOfFirst { it.isLetterOrDigit() }
            if (firstLetterIdx in 0..2) {
                val dcStart = offsetShift + firstLetterIdx
                val dcEnd = (dcStart + 1).coerceAtMost(fullText.length)
                addStyle(
                    SpanStyle(
                        fontSize = TextUnit(2.15f, TextUnitType.Em),
                        fontWeight = FontWeight.Bold
                    ),
                    start = dcStart,
                    end = dcEnd
                )
            }
        }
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
                val resolvedColor = when {
                    isLink -> LINK_NIGHT_BLUE
                    else -> ReaderPublisherColorAdapter.resolveTextColor(sp.textColorArgb, sp.darkTextColorArgb, canvasTextColor)
                        ?: Color.Unspecified
                }
                val resolvedBg = sp.backgroundColorArgb?.let {
                    ReaderPublisherColorAdapter.resolveSurfaceColor(it, null, canvasTextColor)
                } ?: Color.Unspecified
                val resolvedSpanFont = when {
                    sp.monospace -> FontFamily.Monospace
                    !sp.fontFamily.isNullOrBlank() -> fontRegistry.resolveFont(sp.fontFamily, fallbackFont)
                    else -> null
                }
                addStyle(
                    SpanStyle(
                        fontStyle = if (sp.italic) FontStyle.Italic else null,
                        fontWeight = if (sp.bold) FontWeight.Bold else null,
                        textDecoration = textDec,
                        fontFamily = resolvedSpanFont,
                        fontSize = resolveSpanFontSize(sp.fontSizeScale, sp.isSuperscript || sp.isSubscript),
                        letterSpacing = sp.letterSpacingEm?.let { TextUnit(it, TextUnitType.Em) } ?: TextUnit.Unspecified,
                        baselineShift = when {
                            sp.isSuperscript -> BaselineShift.Superscript
                            sp.isSubscript -> BaselineShift.Subscript
                            else -> null
                        },
                        fontFeatureSettings = if (sp.isSmallCaps) "smcp" else null,
                        color = resolvedColor,
                        background = resolvedBg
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
                            color = Color.White,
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
    }
}

@Composable
private fun ReaderStyledBoxBlock(
    block: EpubBlock.StyledBox,
    blockIndex: Int,
    settings: ReaderThemeSettings,
    canvasTextColor: Color,
    bodyFontFamily: FontFamily,
    fontRegistry: ReaderFontRegistry = ReaderFontRegistry.DEFAULT,
    compiledReplaceRules: List<CompiledReplaceRule>,
    blockHighlights: List<ReaderHighlightEntity>,
    bookWideHighlights: List<ReaderHighlightEntity>,
    projectedBlockHighlights: List<Pair<ReaderHighlightEntity, IntRange>>?,
    activeSelection: ActiveInPlaceSelection?,
    selectionProvider: () -> ActiveInPlaceSelection? = { activeSelection },
    selectionRegistry: ReaderSelectionLayoutRegistry?,
    activeSearchHighlightQuery: String?,
    activeSearchCaseSensitive: Boolean,
    activeSearchWholeWord: Boolean,
    activeSearchPrimaryRange: IntRange?,
    activeTtsSentenceRange: IntRange? = null,
    activeTtsWordRange: IntRange? = null,
    ttsSentenceRangeProvider: () -> IntRange? = { activeTtsSentenceRange },
    ttsWordRangeProvider: () -> IntRange? = { activeTtsWordRange },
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

    val annotated = remember(
        effTitle,
        effLines,
        combinedText,
        block.isCentered,
        canvasTextColor,
        activeSearchHighlightQuery,
        activeSearchCaseSensitive,
        activeSearchWholeWord,
        activeSearchPrimaryRange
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
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            ) else SpanStyle(background = SEARCH_MATCH_SECONDARY_GOLD),
                            s,
                            e
                        )
                    }
                }
            }
        }
    }

    val boxBgColor = ReaderPublisherColorAdapter.resolveSurfaceColor(
        block.backgroundColorArgb, block.darkBackgroundColorArgb, canvasTextColor
    )
    val boxBorderColor = ReaderPublisherColorAdapter.resolveBorderColor(
        block.borderColorArgb, block.darkBorderColorArgb, canvasTextColor, fallback = SCENARIO_BORDER_GRAY
    )
    val boxBaseTextColor = ReaderPublisherColorAdapter.resolveTextColor(
        block.textColorArgb, block.darkTextColorArgb, canvasTextColor
    ) ?: canvasTextColor
    val boxFontFamily = remember(block.fontFamily, block.isLeftBorderOnly, settings.enableHtmlBoxStyling, fontRegistry, bodyFontFamily) {
        when {
            !block.fontFamily.isNullOrBlank() -> fontRegistry.resolveFont(block.fontFamily, bodyFontFamily)
            settings.enableHtmlBoxStyling && !block.isLeftBorderOnly -> bodyFontFamily
            else -> bodyFontFamily
        }
    }
    val boxFontSizeSp = block.fontSizeScale?.let { (settings.fontSizeSp * it.coerceIn(0.8f, 1.3f)) } ?: settings.fontSizeSp
    val boxTopPad = emToClampedDp(block.marginTopEm, settings.fontSizeSp, 24f).takeIf { it > 0f } ?: if (block.isLeftBorderOnly) 8f else 10f
    val boxBotPad = emToClampedDp(block.marginBottomEm, settings.fontSizeSp, 24f).takeIf { it > 0f } ?: if (block.isLeftBorderOnly) 8f else 10f
    val boxCorner = block.borderRadiusDp.coerceIn(0f, 14f)

    var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    var textRootPos by remember { mutableStateOf(Offset.Zero) }
    val latestSelectionProvider by rememberUpdatedState(selectionProvider)
    val latestTtsSentenceProvider by rememberUpdatedState(ttsSentenceRangeProvider)
    val latestTtsWordProvider by rememberUpdatedState(ttsWordRangeProvider)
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
                    .padding(start = 4.dp, end = 4.dp, top = boxTopPad.dp, bottom = boxBotPad.dp)
                    .clip(RoundedCornerShape(boxCorner.dp))
                    .background(boxBgColor)
                    .drawPublisherBorders(
                        topDp = block.borderTopDp,
                        bottomDp = block.borderBottomDp,
                        leftDp = block.borderLeftDp.coerceAtLeast(3f),
                        rightDp = block.borderRightDp,
                        borderStyle = block.borderStyle,
                        borderColor = boxBorderColor,
                        cornerRadiusDp = boxCorner
                    )
                    .padding(start = 15.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)
                else -> Modifier
                    .padding(start = 4.dp, end = 4.dp, top = boxTopPad.dp, bottom = boxBotPad.dp)
                    .clip(RoundedCornerShape(boxCorner.dp))
                    .background(boxBgColor)
                    .drawPublisherBorders(
                        topDp = block.borderTopDp,
                        bottomDp = block.borderBottomDp,
                        leftDp = block.borderLeftDp,
                        rightDp = block.borderRightDp,
                        borderStyle = block.borderStyle,
                        borderColor = boxBorderColor,
                        cornerRadiusDp = boxCorner
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            }
        )

    Box(modifier = containerModifier) {
        Text(
            text = annotated,
            style = TextStyle(
                color = boxBaseTextColor,
                fontSize = boxFontSizeSp.sp,
                lineHeight = (boxFontSizeSp * settings.lineHeightMultiplier).sp,
                fontFamily = boxFontFamily,
                fontStyle = if (block.isItalic) FontStyle.Italic else FontStyle.Normal,
                textAlign = if (block.isCentered) TextAlign.Center else TextAlign.Start,
                lineBreak = LineBreak.Paragraph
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
                    drawHighlightsSelectionAndTts(
                        layout = layout,
                        textLength = annotated.length,
                        rawTextLength = combinedText.length,
                        offsetShift = 0,
                        blockIndex = blockIndex,
                        resolvedHighlights = resolvedHighlights,
                        activeSelection = latestSelectionProvider(),
                        ttsSentenceRange = latestTtsSentenceProvider(),
                        ttsWordRange = latestTtsWordProvider(),
                        ttsHighlightColor = ttsHighlightColor
                    )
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
                        var upChange: androidx.compose.ui.input.pointer.PointerInputChange? = null
                        val longPressResult = withTimeoutOrNull(longPressTimeout) {
                            while (true) {
                                val ev = awaitPointerEvent()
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
                                        highlightHitPadPx = 0f,
                                        pillPadHPx = 1.5.dp.toPx(),
                                        pillPadVPx = 1.dp.toPx(),
                                        tinyMaxWidthPx = 20.dp.toPx(),
                                        tinyCushionPx = 7.dp.toPx(),
                                        blockIndexForLog = blockIndex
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
                        val dragAnchorStart = wordStart
                        val dragAnchorEnd = wordEnd
                        latestOnLongPressDragStateChange?.invoke(true, textRootPos + downPos)
                        try {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                change.consume()
                                val curSel = latestSelectionProvider() ?: continue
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
