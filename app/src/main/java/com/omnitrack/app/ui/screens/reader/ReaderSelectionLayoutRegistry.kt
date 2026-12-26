package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextLayoutResult
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.ReaderTextReplacer
import com.omnitrack.app.util.AppLogger

data class BlockLayoutSegment(
    val layout: TextLayoutResult,
    val rawStartOffset: Int,
    val rawEndOffset: Int,
    val offsetShift: Int,
    val rootTopLeft: Offset
)

data class BlockLayoutSnapshot(
    val blockIndex: Int,
    val layout: TextLayoutResult,
    val rawText: String,
    val offsetShift: Int,
    val rootTopLeft: Offset,
    val rootBottom: Float,
    val extraSegments: List<BlockLayoutSegment> = emptyList()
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

    private fun segmentForRawOffset(snap: BlockLayoutSnapshot, rawOffset: Int): BlockLayoutSegment? {
        if (snap.extraSegments.isEmpty()) return null
        return snap.extraSegments.firstOrNull { rawOffset in it.rawStartOffset until it.rawEndOffset }
            ?: snap.extraSegments.lastOrNull()
    }

    private fun segmentForRootPos(snap: BlockLayoutSnapshot, rootPos: Offset): BlockLayoutSegment? {
        if (snap.extraSegments.isEmpty()) return null
        return snap.extraSegments.firstOrNull { seg ->
            val left = seg.rootTopLeft.x
            val top = seg.rootTopLeft.y
            val right = left + seg.layout.size.width.toFloat()
            val bottom = top + seg.layout.size.height.toFloat()
            rootPos.x in (left - 12f)..(right + 12f) && rootPos.y in (top - 8f)..(bottom + 8f)
        } ?: snap.extraSegments.minByOrNull { seg ->
            val left = seg.rootTopLeft.x
            val top = seg.rootTopLeft.y
            val right = left + seg.layout.size.width.toFloat()
            val bottom = top + seg.layout.size.height.toFloat()
            val dx = when {
                rootPos.x < left -> left - rootPos.x
                rootPos.x > right -> rootPos.x - right
                else -> 0f
            }
            val dy = when {
                rootPos.y < top -> top - rootPos.y
                rootPos.y > bottom -> rootPos.y - bottom
                else -> 0f
            }
            dx * dx + dy * dy
        }
    }

    private fun boundingBoxInRoot(snap: BlockLayoutSnapshot, rawCharIdx: Int): Pair<Offset, Rect>? {
        val seg = segmentForRawOffset(snap, rawCharIdx)
        if (seg != null) {
            val segLen = (seg.rawEndOffset - seg.rawStartOffset).coerceAtLeast(1)
            val localIdx = (rawCharIdx - seg.rawStartOffset + seg.offsetShift).coerceIn(0, segLen - 1)
            val box = runCatching { seg.layout.getBoundingBox(localIdx) }.getOrNull() ?: return null
            return seg.rootTopLeft to box
        }
        val maxIdx = (snap.rawText.length + snap.offsetShift - 1).coerceAtLeast(0)
        val charIdx = (rawCharIdx + snap.offsetShift).coerceIn(0, maxIdx)
        val box = runCatching { snap.layout.getBoundingBox(charIdx) }.getOrNull() ?: return null
        return snap.rootTopLeft to box
    }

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
        val seg = segmentForRootPos(candidate, rootPos)
        val rawIdx = if (seg != null) {
            val localPos = Offset(
                x = (rootPos.x - seg.rootTopLeft.x).coerceAtLeast(0f),
                y = (rootPos.y - seg.rootTopLeft.y).coerceIn(0f, (seg.layout.size.height - 1).coerceAtLeast(0).toFloat())
            )
            val segLen = (seg.rawEndOffset - seg.rawStartOffset + seg.offsetShift).coerceAtLeast(1)
            val annIdx = resolveCharIndexFromTouch(
                layout = seg.layout,
                pos = localPos,
                textLength = segLen,
                isStartHandle = isStartHandle,
                snapMarginPx = snapMarginPx
            )
            (seg.rawStartOffset + annIdx - seg.offsetShift).coerceIn(0, candidate.rawText.length)
        } else {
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
            (annIdx - candidate.offsetShift).coerceIn(0, candidate.rawText.length)
        }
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
            val (origin, box) = boundingBoxInRoot(snap, sel.startOffset) ?: return@let null
            Offset(origin.x + box.left, origin.y + box.bottom)
        }
        val endTip = entries[sel.endBlockIndex]?.let { snap ->
            val (origin, box) = boundingBoxInRoot(snap, (sel.endBlockOffset - 1).coerceAtLeast(0)) ?: return@let null
            Offset(origin.x + box.right, origin.y + box.bottom)
        }
        return startTip to endTip
    }

    /** Returns vertical center of the active character at `(blockIndex, charOffset)` in root space for the magnifier loupe. */
    fun resolveMagnifierSourceInRoot(blockIndex: Int, charOffset: Int, isEnd: Boolean): Offset? {
        val snap = entries[blockIndex] ?: return null
        val adj = if (isEnd) (charOffset - 1).coerceAtLeast(0) else charOffset
        val (origin, box) = boundingBoxInRoot(snap, adj) ?: return null
        val x = if (isEnd) box.right else box.left
        return Offset(origin.x + x, origin.y + (box.top + box.bottom) * 0.5f)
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
                boundingBoxInRoot(startSnap, safeS)?.let { (origin, newBox) ->
                    origin + Offset((newBox.left + newBox.right) / 2f, newBox.top)
                } ?: base.anchorOffset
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
            boundingBoxInRoot(startSnap, firstStart)?.let { (origin, newBox) ->
                origin + Offset((newBox.left + newBox.right) / 2f, newBox.top)
            } ?: base.anchorOffset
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
