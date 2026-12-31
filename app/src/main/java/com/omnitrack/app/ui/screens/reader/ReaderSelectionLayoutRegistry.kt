package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.AnnotatedString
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
        // Strict bounds first so a tall drop-cap segment never steals drags inside side text lines.
        return snap.extraSegments.firstOrNull { seg ->
            val left = seg.rootTopLeft.x
            val top = seg.rootTopLeft.y
            val right = left + seg.layout.size.width.toFloat()
            val bottom = top + seg.layout.size.height.toFloat()
            rootPos.x in left..right && rootPos.y in top..bottom
        } ?: snap.extraSegments.firstOrNull { seg ->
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

    private fun justifiedCharBox(layout: TextLayoutResult, charIdx: Int, textLen: Int): Rect? {
        if (textLen <= 0 || layout.lineCount <= 0) return null
        val safeLen = minOf(textLen, layout.layoutInput.text.length).coerceAtLeast(1)
        val safeIdx = charIdx.coerceIn(0, safeLen - 1)
        val box = runCatching { layout.getBoundingBox(safeIdx) }.getOrNull() ?: return null
        val line = layout.getLineForOffset(safeIdx).coerceIn(0, layout.lineCount - 1)
        val lineStart = layout.getLineStart(line).coerceIn(0, safeLen - 1)
        val visEndExcl = layout.getLineEnd(line, visibleEnd = true).coerceIn(lineStart, safeLen)
        val rawEndExcl = layout.getLineEnd(line, visibleEnd = false).coerceIn(lineStart, safeLen)
        val textStr = layout.layoutInput.text.text
        val endsWithNewline = rawEndExcl in 1..textStr.length && textStr[rawEndExcl - 1] == '\n'
        if (!isLineJustificationCandidate(layout.layoutInput.style.textAlign, line, layout.lineCount, endsWithNewline)) {
            return box
        }
        val lastVis = ((if (visEndExcl > lineStart) visEndExcl else rawEndExcl) - 1).coerceIn(lineStart, safeLen - 1)
        val lsBox = runCatching { layout.getBoundingBox(lineStart) }.getOrNull() ?: return box
        val leBox = runCatching { layout.getBoundingBox(lastVis) }.getOrNull() ?: return box
        val (mappedL, mappedR) = scaleUnjustifiedHorizontalRange(
            segLeft = box.left,
            segRight = box.right,
            unjustLineLeft = minOf(lsBox.left, leBox.left),
            unjustLineRight = maxOf(lsBox.right, leBox.right),
            actualLineLeft = layout.getLineLeft(line),
            actualLineRight = layout.getLineRight(line),
            isAtLineStart = safeIdx == lineStart,
            isAtLineEnd = safeIdx >= lastVis
        )
        return Rect(mappedL, box.top, mappedR, box.bottom)
    }

    private fun visualBottomForChar(layout: TextLayoutResult, charIdx: Int, textLen: Int, fallbackBottom: Float): Float {
        if (textLen <= 0 || layout.lineCount <= 0) return fallbackBottom
        val safeLen = minOf(textLen, layout.layoutInput.text.length).coerceAtLeast(1)
        val safeIdx = charIdx.coerceIn(0, safeLen - 1)
        val line = layout.getLineForOffset(safeIdx).coerceIn(0, layout.lineCount - 1)
        val lineTop = layout.getLineTop(line)
        val lineBottom = layout.getLineBottom(line)
        val baseline = layout.getLineBaseline(line)
        val fontSize = layout.layoutInput.style.fontSize
        val fontSizePx = if (fontSize.isSp) {
            with(layout.layoutInput.density) { fontSize.toPx() }
        } else {
            0f
        }
        return computeHighlightVisualBottom(
            lineTop = lineTop,
            lineBottom = lineBottom,
            baseline = baseline,
            fontSizePx = fontSizePx
        )
    }

    private fun boundingBoxInRoot(snap: BlockLayoutSnapshot, rawCharIdx: Int): Pair<Offset, Rect>? {
        val seg = segmentForRawOffset(snap, rawCharIdx)
        if (seg != null) {
            val segLen = minOf(
                (seg.rawEndOffset - seg.rawStartOffset).coerceAtLeast(1),
                seg.layout.layoutInput.text.length.coerceAtLeast(1)
            )
            val localIdx = (rawCharIdx - seg.rawStartOffset + seg.offsetShift).coerceIn(0, segLen - 1)
            val box = justifiedCharBox(seg.layout, localIdx, segLen) ?: return null
            return seg.rootTopLeft to box
        }
        val annLen = (snap.rawText.length + snap.offsetShift).coerceAtLeast(1)
        val charIdx = (rawCharIdx + snap.offsetShift).coerceIn(0, annLen - 1)
        val box = justifiedCharBox(snap.layout, charIdx, annLen) ?: return null
        return snap.rootTopLeft to box
    }

    private fun handleBoxInRoot(snap: BlockLayoutSnapshot, rawCharIdx: Int): Pair<Offset, Rect>? {
        val seg = segmentForRawOffset(snap, rawCharIdx)
        if (seg != null) {
            val segLen = minOf(
                (seg.rawEndOffset - seg.rawStartOffset).coerceAtLeast(1),
                seg.layout.layoutInput.text.length.coerceAtLeast(1)
            )
            val localIdx = (rawCharIdx - seg.rawStartOffset + seg.offsetShift).coerceIn(0, segLen - 1)
            val box = justifiedCharBox(seg.layout, localIdx, segLen) ?: return null
            val visBottom = visualBottomForChar(seg.layout, localIdx, segLen, box.bottom)
            return seg.rootTopLeft to Rect(box.left, box.top, box.right, visBottom)
        }
        val annLen = (snap.rawText.length + snap.offsetShift).coerceAtLeast(1)
        val charIdx = (rawCharIdx + snap.offsetShift).coerceIn(0, annLen - 1)
        val box = justifiedCharBox(snap.layout, charIdx, annLen) ?: return null
        val visBottom = visualBottomForChar(snap.layout, charIdx, annLen, box.bottom)
        return snap.rootTopLeft to Rect(box.left, box.top, box.right, visBottom)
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

    /**
     * Returns start/end handle tip coordinates in root space, aligned to the painted highlight's
     * tight visual bottom (baseline + glyph descent) rather than full `lineHeight` leading so
     * handles kiss the highlight edge instead of overlapping the line below.
     */
    fun resolveHandleTipsInRoot(sel: ActiveInPlaceSelection): Pair<Offset?, Offset?> {
        val startTip = entries[sel.blockIndex]?.let { snap ->
            val (origin, box) = handleBoxInRoot(snap, sel.startOffset) ?: return@let null
            Offset(origin.x + box.left, origin.y + box.bottom)
        }
        val endTip = entries[sel.endBlockIndex]?.let { snap ->
            val (origin, box) = handleBoxInRoot(snap, (sel.endBlockOffset - 1).coerceAtLeast(0)) ?: return@let null
            Offset(origin.x + box.right, origin.y + box.bottom)
        }
        return startTip to endTip
    }

    /**
     * Returns start/end character vertical-center coordinates in root space for computing
     * `grabDelta` during handle drags. Anchoring drags to the glyph vertical center (using tight
     * visual bottom instead of `lineBottom` leading) prevents 1px of downward jitter from jumping
     * immediately to the next line or paragraph.
     */
    fun resolveHandleGrabCentersInRoot(sel: ActiveInPlaceSelection): Pair<Offset?, Offset?> {
        val startCenter = entries[sel.blockIndex]?.let { snap ->
            val (origin, box) = handleBoxInRoot(snap, sel.startOffset) ?: return@let null
            Offset(origin.x + box.left, origin.y + (box.top + box.bottom) * 0.5f)
        }
        val endCenter = entries[sel.endBlockIndex]?.let { snap ->
            val (origin, box) = handleBoxInRoot(snap, (sel.endBlockOffset - 1).coerceAtLeast(0)) ?: return@let null
            Offset(origin.x + box.right, origin.y + (box.top + box.bottom) * 0.5f)
        }
        return startCenter to endCenter
    }

    /** Returns vertical center of the active character at `(blockIndex, charOffset)` in root space for the magnifier loupe. */
    fun resolveMagnifierSourceInRoot(blockIndex: Int, charOffset: Int, isEnd: Boolean): Offset? {
        val snap = entries[blockIndex] ?: return null
        val adj = if (isEnd) (charOffset - 1).coerceAtLeast(0) else charOffset
        val (origin, box) = handleBoxInRoot(snap, adj) ?: return null
        val x = if (isEnd) box.right else box.left
        return Offset(origin.x + x, origin.y + (box.top + box.bottom) * 0.5f)
    }

    fun buildSelectionFromWordAnchor(
        anchorBlock: Int,
        anchorWordStart: Int,
        anchorWordEnd: Int,
        focusBlock: Int,
        focusOffset: Int,
        base: ActiveInPlaceSelection,
        allBlocks: List<EpubBlock> = emptyList(),
        compiledReplaceRules: List<CompiledReplaceRule> = emptyList()
    ): ActiveInPlaceSelection {
        val merged = mergeWordAnchorSelection(
            anchorBlock = anchorBlock,
            anchorWordStart = anchorWordStart,
            anchorWordEnd = anchorWordEnd,
            focusBlock = focusBlock,
            focusOffset = focusOffset
        )
        return buildSelectionBetween(
            anchorBlock = merged.startBlock,
            anchorOffset = merged.startOffset,
            focusBlock = merged.endBlock,
            focusOffset = merged.endOffset,
            base = base,
            allBlocks = allBlocks,
            compiledReplaceRules = compiledReplaceRules
        )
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
        var (sBlk, sOff, eBlk, eOff) = if (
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
        // Prevent empty boundary spill into an adjacent paragraph:
        // if selection ends at offset 0 of a later block, trim back to the end of the previous text block;
        // if selection starts at the very end of an earlier block, advance to offset 0 of the next text block.
        while (eBlk > sBlk && eOff <= 0) {
            eBlk--
            val prevText = rawTextForBlock(eBlk)
            if (prevText != null && prevText.isNotEmpty()) {
                eOff = prevText.length
                break
            }
        }
        while (sBlk < eBlk) {
            val curStartText = rawTextForBlock(sBlk)
            if (curStartText != null && sOff < curStartText.length) break
            sBlk++
            sOff = 0
        }
        val startText = rawTextForBlock(sBlk) ?: return base
        val endText = rawTextForBlock(eBlk) ?: startText
        val startSnap = entries[sBlk]
        val endSnap = entries[eBlk]
        if (sBlk == eBlk) {
            val safeS = sOff.coerceIn(0, startText.length)
            val safeE = eOff.coerceIn(safeS, startText.length).coerceAtLeast((safeS + 1).coerceAtMost(startText.length))
            val newAnchor = if (startSnap != null) {
                boundingBoxInRoot(startSnap, safeS)?.let { (origin, newBox) ->
                    origin + Offset((newBox.left + newBox.right) / 2f, newBox.top)
                } ?: base.anchorOffset
            } else base.anchorOffset
            val newAnchorBottomY = if (startSnap != null) {
                boundingBoxInRoot(startSnap, (safeE - 1).coerceAtLeast(safeS))?.let { (origin, endBox) ->
                    origin.y + endBox.bottom
                } ?: base.anchorBottomY
            } else base.anchorBottomY
            return base.copy(
                blockIndex = sBlk,
                paragraphText = startText,
                startOffset = safeS,
                endOffset = safeE,
                endBlockIndex = sBlk,
                endBlockOffset = safeE,
                multiParagraphText = null,
                anchorOffset = newAnchor,
                anchorBottomY = newAnchorBottomY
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
        val newAnchorBottomY = if (endSnap != null) {
            boundingBoxInRoot(endSnap, (lastEnd - 1).coerceAtLeast(0))?.let { (origin, endBox) ->
                origin.y + endBox.bottom
            } ?: base.anchorBottomY
        } else base.anchorBottomY
        return base.copy(
            blockIndex = sBlk,
            paragraphText = startText,
            startOffset = firstStart,
            endOffset = startText.length,
            endBlockIndex = eBlk,
            endBlockOffset = lastEnd,
            multiParagraphText = joined.ifBlank { null },
            anchorOffset = newAnchor,
            anchorBottomY = newAnchorBottomY
        )
    }
}

internal data class MergedSelectionSpan(
    val startBlock: Int,
    val startOffset: Int,
    val endBlock: Int,
    val endOffset: Int
)

/**
 * Pure bidirectional long-press drag merge keeping the initially snapped anchor word intact
 * whether the user drags forward (down/right) or backward (up/left), within one block or
 * across multiple paragraphs.
 */
internal fun mergeWordAnchorSelection(
    anchorBlock: Int,
    anchorWordStart: Int,
    anchorWordEnd: Int,
    focusBlock: Int,
    focusOffset: Int
): MergedSelectionSpan {
    val safeAnchorStart = anchorWordStart.coerceAtLeast(0)
    val safeAnchorEnd = anchorWordEnd.coerceAtLeast(safeAnchorStart)
    val safeFocus = focusOffset.coerceAtLeast(0)
    return when {
        focusBlock > anchorBlock -> MergedSelectionSpan(
            startBlock = anchorBlock,
            startOffset = safeAnchorStart,
            endBlock = focusBlock,
            endOffset = safeFocus
        )
        focusBlock < anchorBlock -> MergedSelectionSpan(
            startBlock = focusBlock,
            startOffset = safeFocus,
            endBlock = anchorBlock,
            endOffset = safeAnchorEnd
        )
        else -> {
            val s = minOf(safeAnchorStart, safeFocus)
            val e = maxOf(safeAnchorEnd, safeFocus)
            MergedSelectionSpan(
                startBlock = anchorBlock,
                startOffset = s,
                endBlock = anchorBlock,
                endOffset = e
            )
        }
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
            val isMultiLine = hl.selectedText.trim().contains('\n')
            val trimmedFull = hl.selectedText.trim()
            val sRaw = hl.startOffset.coerceIn(0, blockText.length)
            val eRawDirect = hl.endOffset.coerceIn(sRaw, blockText.length)
            if (isMultiLine && eRawDirect > sRaw && trimmedFull.isNotEmpty() &&
                blockText.substring(sRaw, eRawDirect).equals(trimmedFull, ignoreCase = true)
            ) {
                list.add(ResolvedBlockHighlight(hl, sRaw, eRawDirect))
                return@forEach
            }
            val needle = if (isMultiLine) {
                hl.selectedText.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            } else {
                trimmedFull
            }
            val eRaw = if (isMultiLine) blockText.length else eRawDirect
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
                }
            } else if (needle.isEmpty() && !isMultiLine && eRaw > sRaw && eRaw <= blockText.length) {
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

internal data class HighlightHitMatch(
    val highlight: ResolvedBlockHighlight,
    val isExact: Boolean,
    val distancePx: Float
)

internal enum class BlockTapWinner {
    NONE,
    HIGHLIGHT,
    LINK
}

/**
 * Pure JVM-testable link-vs-highlight tap arbiter:
 * 1. An exact hit INSIDE any highlight/note pill always wins over an overlapping/nearby link.
 * 2. Otherwise, an exact tap directly on a hyperlink (`<= exactLinkThresholdPx`) wins.
 * 3. Otherwise, a padded note hit competes with a padded link hit by nearest Euclidean distance
 *    (notes win ties).
 * 4. Otherwise, padded link hits beat tiny plain-highlight cushions, and normal plain highlights
 *    never expand into blank space.
 */
internal data class PurePillHitRect(
    val id: Long,
    val spanLength: Int,
    val isNote: Boolean,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
}

internal data class PurePillHitResult(
    val index: Int,
    val id: Long,
    val isNote: Boolean,
    val isExact: Boolean,
    val distancePx: Float
)

/**
 * Pure JVM-testable link-vs-highlight tap arbiter (entity-free overload):
 * 1. Exact hit INSIDE any highlight/note pill always wins over an overlapping/nearby link.
 * 2. Otherwise, an exact tap directly on a hyperlink (`<= exactLinkThresholdPx`) wins.
 * 3. Otherwise, a padded note hit competes with a padded link hit by nearest Euclidean distance
 *    (notes win ties).
 * 4. Otherwise, padded link hits beat tiny plain-highlight cushions, and normal plain highlights
 *    never expand into blank space.
 */
internal fun chooseLinkOrHighlightTapPure(
    hitIsExact: Boolean,
    hitIsNote: Boolean,
    hitDistPx: Float?,
    linkDistPx: Float?,
    exactLinkThresholdPx: Float
): BlockTapWinner {
    if (hitDistPx != null && hitIsExact) return BlockTapWinner.HIGHLIGHT
    if (linkDistPx != null && linkDistPx <= exactLinkThresholdPx) return BlockTapWinner.LINK
    if (hitDistPx != null && hitIsNote && linkDistPx != null) {
        return if (hitDistPx <= linkDistPx) BlockTapWinner.HIGHLIGHT else BlockTapWinner.LINK
    }
    if (hitDistPx != null && hitIsNote) return BlockTapWinner.HIGHLIGHT
    if (linkDistPx != null) return BlockTapWinner.LINK
    if (hitDistPx != null) return BlockTapWinner.HIGHLIGHT
    return BlockTapWinner.NONE
}

internal fun chooseLinkOrHighlightTap(
    highlightHit: HighlightHitMatch?,
    linkDistPx: Float?,
    exactLinkThresholdPx: Float
): BlockTapWinner = chooseLinkOrHighlightTapPure(
    hitIsExact = highlightHit?.isExact == true,
    hitIsNote = highlightHit != null && isNoteHighlight(highlightHit.highlight.entity),
    hitDistPx = highlightHit?.distancePx,
    linkDistPx = linkDistPx,
    exactLinkThresholdPx = exactLinkThresholdPx
)

/**
 * Pure JVM-testable pill hit-tester returning winning rect index, precision & distance:
 * 1. Exact visible rounded-pill rect match (shortest -> note -> newest id).
 * 2. Generous pad (`noteHitPadPx`, e.g. 24dp) for note/photo highlights, picking nearest note
 *    first (ties broken by shortest span -> newest id).
 * 3. Tight cushion (`tinyCushionPx`, e.g. 7dp) ONLY for tiny plain pills narrower than
 *    `tinyMaxWidthPx` (e.g. 20dp). Normal plain highlights never expand past their visible pill.
 */
internal fun pickBestPurePillHit(
    rects: List<PurePillHitRect>,
    tapX: Float,
    tapY: Float,
    tinyMaxWidthPx: Float,
    tinyCushionPx: Float,
    noteHitPadPx: Float = 0f
): PurePillHitResult? {
    if (rects.isEmpty()) return null
    val tapPt = Offset(tapX, tapY)
    val exactWinner = rects.withIndex()
        .filter { (_, r) -> tapX in r.left..r.right && tapY in r.top..r.bottom }
        .minWithOrNull(
            compareBy<IndexedValue<PurePillHitRect>> { it.value.spanLength }
                .thenByDescending { it.value.isNote }
                .thenByDescending { it.value.id }
        )
    if (exactWinner != null) {
        return PurePillHitResult(
            index = exactWinner.index,
            id = exactWinner.value.id,
            isNote = exactWinner.value.isNote,
            isExact = true,
            distancePx = 0f
        )
    }

    if (noteHitPadPx > 0f) {
        val noteWinner = rects.withIndex().mapNotNull { iv ->
            if (!iv.value.isNote) return@mapNotNull null
            val dist = distanceToRect(tapPt, Rect(iv.value.left, iv.value.top, iv.value.right, iv.value.bottom))
            if (dist <= noteHitPadPx) iv to dist else null
        }.minWithOrNull(
            compareBy<Pair<IndexedValue<PurePillHitRect>, Float>> { it.second }
                .thenBy { it.first.value.spanLength }
                .thenByDescending { it.first.value.id }
        )
        if (noteWinner != null) {
            return PurePillHitResult(
                index = noteWinner.first.index,
                id = noteWinner.first.value.id,
                isNote = true,
                isExact = false,
                distancePx = noteWinner.second
            )
        }
    }

    if (tinyCushionPx <= 0f || tinyMaxWidthPx <= 0f) return null
    val tinyWinner = rects.withIndex().mapNotNull { iv ->
        if (iv.value.width >= tinyMaxWidthPx) return@mapNotNull null
        val dist = distanceToRect(tapPt, Rect(iv.value.left, iv.value.top, iv.value.right, iv.value.bottom))
        if (dist <= tinyCushionPx) iv to dist else null
    }.minWithOrNull(
        compareBy<Pair<IndexedValue<PurePillHitRect>, Float>> { it.second }
            .thenBy { it.first.value.spanLength }
            .thenByDescending { it.first.value.isNote }
            .thenByDescending { it.first.value.id }
    )
    return tinyWinner?.let {
        PurePillHitResult(
            index = it.first.index,
            id = it.first.value.id,
            isNote = it.first.value.isNote,
            isExact = false,
            distancePx = it.second
        )
    }
}

internal fun pickHighlightMatchFromPillRects(
    rects: List<HighlightPillRect>,
    tapX: Float,
    tapY: Float,
    tinyMaxWidthPx: Float,
    tinyCushionPx: Float,
    noteHitPadPx: Float = 0f
): HighlightHitMatch? {
    if (rects.isEmpty()) return null
    val pureRects = rects.map { r ->
        PurePillHitRect(
            id = r.highlight.entity.id,
            spanLength = (r.highlight.endOffset - r.highlight.startOffset).coerceAtLeast(1),
            isNote = isNoteHighlight(r.highlight.entity),
            left = r.left,
            top = r.top,
            right = r.right,
            bottom = r.bottom
        )
    }
    val hit = pickBestPurePillHit(
        rects = pureRects,
        tapX = tapX,
        tapY = tapY,
        tinyMaxWidthPx = tinyMaxWidthPx,
        tinyCushionPx = tinyCushionPx,
        noteHitPadPx = noteHitPadPx
    ) ?: return null
    return HighlightHitMatch(
        highlight = rects[hit.index].highlight,
        isExact = hit.isExact,
        distancePx = hit.distancePx
    )
}

/** Backwards-compatible wrapper used by existing callers and JVM tests. */
internal fun pickHighlightFromPillRects(
    rects: List<HighlightPillRect>,
    tapX: Float,
    tapY: Float,
    tinyMaxWidthPx: Float,
    tinyCushionPx: Float,
    noteHitPadPx: Float = 0f
): ResolvedBlockHighlight? = pickHighlightMatchFromPillRects(
    rects = rects,
    tapX = tapX,
    tapY = tapY,
    tinyMaxWidthPx = tinyMaxWidthPx,
    tinyCushionPx = tinyCushionPx,
    noteHitPadPx = noteHitPadPx
)?.highlight

private fun buildPillRectsForTap(
    highlights: List<ResolvedBlockHighlight>,
    layout: TextLayoutResult,
    tappedLine: Int,
    annotatedLength: Int,
    offsetShift: Int,
    pillPadHPx: Float,
    pillPadVPx: Float,
    includeAllNoteLines: Boolean
): List<HighlightPillRect> {
    val lineRects = ArrayList<HighlightPillRect>(highlights.size * 2)
    for (hl in highlights) {
        val rawS = hl.startOffset + offsetShift
        val rawE = hl.endOffset + offsetShift
        // Reject highlights completely outside this segment (critical for floated DropCap segments!).
        if (rawE <= 0 || rawS >= annotatedLength) continue
        val s = rawS.coerceIn(0, annotatedLength - 1)
        val e = (rawE - 1).coerceIn(s, annotatedLength - 1)
        val sLine = layout.getLineForOffset(s)
        val eLine = layout.getLineForOffset(e)
        val isNote = isNoteHighlight(hl.entity)
        val linesToCheck = if (isNote && includeAllNoteLines) {
            sLine..eLine
        } else {
            if (tappedLine !in sLine..eLine) continue
            tappedLine..tappedLine
        }
        for (line in linesToCheck) {
            val lineTop = layout.getLineTop(line) + pillPadVPx
            val lineBottom = layout.getLineBottom(line) - pillPadVPx
            if (lineBottom <= lineTop) continue
            val lineStart = layout.getLineStart(line).coerceIn(0, annotatedLength - 1)
            val visibleEndExcl = layout.getLineEnd(line, visibleEnd = true).coerceIn(lineStart, annotatedLength)
            val rawEndExcl = layout.getLineEnd(line, visibleEnd = false).coerceIn(lineStart, annotatedLength)
            val lineEnd = ((if (visibleEndExcl > lineStart) visibleEndExcl else rawEndExcl) - 1).coerceIn(lineStart, annotatedLength - 1)
            val segStart = if (line == sLine) s else lineStart
            val segEnd = if (line == eLine) e else lineEnd
            val (segLeft, segRight) = measureLineSegmentHorizontalBounds(layout, segStart, segEnd, annotatedLength) ?: continue
            val minX = segLeft - pillPadHPx
            val maxX = segRight + pillPadHPx
            if (maxX > minX) {
                lineRects.add(HighlightPillRect(hl, minX, lineTop, maxX, lineBottom))
            }
        }
    }
    return lineRects
}

internal fun findHighlightHitMatchAt(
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
): HighlightHitMatch? {
    if (highlights.isEmpty() || annotatedLength <= 0 || layout.lineCount <= 0) return null
    val tappedLine = layout.getLineForVerticalPosition(tapPos.y.coerceIn(0f, (layout.size.height - 1).coerceAtLeast(0).toFloat()))
        .coerceIn(0, layout.lineCount - 1)
    val effectiveNotePad = highlightHitPadPx.coerceAtLeast(0f)
    val lineRects = buildPillRectsForTap(
        highlights = highlights,
        layout = layout,
        tappedLine = tappedLine,
        annotatedLength = annotatedLength,
        offsetShift = offsetShift,
        pillPadHPx = pillPadHPx,
        pillPadVPx = pillPadVPx,
        includeAllNoteLines = effectiveNotePad > 0f
    )
    val effectiveTinyCushion = if (tinyCushionPx > 0f) tinyCushionPx else effectiveNotePad.coerceAtMost(0f)
    val match = pickHighlightMatchFromPillRects(
        rects = lineRects,
        tapX = tapPos.x,
        tapY = tapPos.y,
        tinyMaxWidthPx = tinyMaxWidthPx,
        tinyCushionPx = effectiveTinyCushion,
        noteHitPadPx = effectiveNotePad
    )
    if (match != null && blockIndexForLog >= 0) {
        val picked = match.highlight
        AppLogger.d(
            "ReaderHighlight",
            "tap(pill) blk=$blockIndexForLog exact=${match.isExact} distPx=${match.distancePx.toInt()} cands=${lineRects.joinToString(",") { "${it.highlight.entity.id}:${it.highlight.endOffset - it.highlight.startOffset}" }} picked=${picked.entity.id}(${picked.startOffset}..${picked.endOffset})"
        )
    }
    return match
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
): ResolvedBlockHighlight? = findHighlightHitMatchAt(
    highlights = highlights,
    layout = layout,
    tapPos = tapPos,
    annotatedLength = annotatedLength,
    offsetShift = offsetShift,
    highlightHitPadPx = highlightHitPadPx,
    pillPadHPx = pillPadHPx,
    pillPadVPx = pillPadVPx,
    tinyMaxWidthPx = tinyMaxWidthPx,
    tinyCushionPx = tinyCushionPx,
    blockIndexForLog = blockIndexForLog
)?.highlight

internal sealed class ResolvedBlockTapAction {
    data class OpenLink(val range: AnnotatedString.Range<String>, val rect: Rect) : ResolvedBlockTapAction()
    data class OpenHighlight(val match: HighlightHitMatch) : ResolvedBlockTapAction()
    data object ToggleOverlay : ResolvedBlockTapAction()
}

/**
 * Shared tap resolver across Heading, Paragraph, StyledBox, and DropCap blocks.
 * Enforces exact-pill highlight/note priority over overlapping links, forgiving 24dp hit pad
 * for notes (nearest wins), preserved tiny-pill cushion for plain highlights, and `ReaderNote`
 * debug logging whenever a block contains notes.
 */
internal fun resolveBlockTapAction(
    annotated: AnnotatedString,
    highlights: List<ResolvedBlockHighlight>,
    layout: TextLayoutResult,
    tapPos: Offset,
    offsetShift: Int,
    linkHitRadiusPx: Float,
    exactLinkThresholdPx: Float,
    noteHitPadPx: Float,
    pillPadHPx: Float,
    pillPadVPx: Float,
    tinyMaxWidthPx: Float,
    tinyCushionPx: Float,
    blockIndexForLog: Int
): ResolvedBlockTapAction {
    if (annotated.isEmpty() || layout.lineCount <= 0) return ResolvedBlockTapAction.ToggleOverlay

    val hlMatch = findHighlightHitMatchAt(
        highlights = highlights,
        layout = layout,
        tapPos = tapPos,
        annotatedLength = annotated.length,
        offsetShift = offsetShift,
        highlightHitPadPx = noteHitPadPx,
        pillPadHPx = pillPadHPx,
        pillPadVPx = pillPadVPx,
        tinyMaxWidthPx = tinyMaxWidthPx,
        tinyCushionPx = tinyCushionPx,
        blockIndexForLog = blockIndexForLog
    )
    val linkHit = findClosestLinkHit(
        annotated = annotated,
        layout = layout,
        tapPos = tapPos,
        maxDistancePx = linkHitRadiusPx
    )
    val linkDist = linkHit?.let { (_, rect) -> distanceToRect(tapPos, rect) }
    val winner = chooseLinkOrHighlightTap(
        highlightHit = hlMatch,
        linkDistPx = linkDist,
        exactLinkThresholdPx = exactLinkThresholdPx
    )

    val noteHighlights = highlights.filter { isNoteHighlight(it.entity) }
    if (noteHighlights.isNotEmpty() && blockIndexForLog >= 0) {
        if (winner == BlockTapWinner.HIGHLIGHT && hlMatch != null && isNoteHighlight(hlMatch.highlight.entity)) {
            val hl = hlMatch.highlight
            AppLogger.d(
                "ReaderNote",
                "HIT blk=$blockIndexForLog id=${hl.entity.id} exact=${hlMatch.isExact} distPx=${hlMatch.distancePx.toInt()} style=${hl.entity.style} color=0x${hl.entity.colorArgb.toUInt().toString(16)} range=${hl.startOffset}..${hl.endOffset}"
            )
        } else {
            val tappedLine = layout.getLineForVerticalPosition(
                tapPos.y.coerceIn(0f, (layout.size.height - 1).coerceAtLeast(0).toFloat())
            ).coerceIn(0, layout.lineCount - 1)
            val noteRects = buildPillRectsForTap(
                highlights = noteHighlights,
                layout = layout,
                tappedLine = tappedLine,
                annotatedLength = annotated.length,
                offsetShift = offsetShift,
                pillPadHPx = pillPadHPx,
                pillPadVPx = pillPadVPx,
                includeAllNoteLines = true
            )
            val nearest = noteRects.minByOrNull { r ->
                distanceToRect(tapPos, Rect(r.left, r.top, r.right, r.bottom))
            }
            val nearestDist = nearest?.let { r ->
                distanceToRect(tapPos, Rect(r.left, r.top, r.right, r.bottom)).toInt()
            } ?: -1
            val reason = when (winner) {
                BlockTapWinner.LINK -> "link_won(dist=${linkDist?.toInt()})"
                BlockTapWinner.HIGHLIGHT -> "plain_hl_won(id=${hlMatch?.highlight?.entity?.id})"
                BlockTapWinner.NONE -> "outside_pad"
            }
            AppLogger.d(
                "ReaderNote",
                "MISS blk=$blockIndexForLog reason=$reason notes=${noteHighlights.size} tap=(${tapPos.x.toInt()},${tapPos.y.toInt()}) nearestNoteId=${nearest?.highlight?.entity?.id ?: -1} nearestDistPx=$nearestDist"
            )
        }
    }

    return when (winner) {
        BlockTapWinner.HIGHLIGHT -> hlMatch?.let { ResolvedBlockTapAction.OpenHighlight(it) }
            ?: ResolvedBlockTapAction.ToggleOverlay
        BlockTapWinner.LINK -> linkHit?.let { ResolvedBlockTapAction.OpenLink(it.first, it.second) }
            ?: ResolvedBlockTapAction.ToggleOverlay
        BlockTapWinner.NONE -> ResolvedBlockTapAction.ToggleOverlay
    }
}
