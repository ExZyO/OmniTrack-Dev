package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.ReaderTextReplacer
import kotlin.math.hypot

@Composable
internal fun ReaderStyledBoxBlock(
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
        resolvedHighlights,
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
                                color = Color.White
                            ) else SpanStyle(background = SEARCH_MATCH_SECONDARY_GOLD),
                            s,
                            e
                        )
                    }
                }
            }
            // Keep highlighted text inside gray/tinted quote & status boxes crisp pure white on
            // dark themes (pure black on light themes) so publisher muted colors stay readable.
            val isLightTextTheme = (0.299f * canvasTextColor.red + 0.587f * canvasTextColor.green + 0.114f * canvasTextColor.blue) > 0.5f
            val crispHighlightTextColor = if (isLightTextTheme) Color.White else Color.Black
            for (hl in resolvedHighlights) {
                val styleKey = if (hl.entity.style == "SOLID") "HIGHLIGHT" else hl.entity.style
                if (styleKey == "HIGHLIGHT" || isNoteHighlight(hl.entity)) {
                    val hs = hl.startOffset.coerceIn(0, length)
                    val he = hl.endOffset.coerceIn(hs, length)
                    if (he > hs) {
                        addStyle(SpanStyle(color = crispHighlightTextColor), hs, he)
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
    var textRootPos by remember { mutableStateOf<Offset?>(null) }
    val boxTextMeasurer = rememberTextMeasurer()
    val boxDynamicBgCache = remember { DynamicTextBgLayoutCache() }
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
                lineHeight = (boxFontSizeSp * com.omnitrack.app.data.reader.ReaderTypographyPolicy.effectiveLineHeightForMetrics(settings)).sp,
                fontFamily = boxFontFamily,
                fontStyle = if (block.isItalic) FontStyle.Italic else FontStyle.Normal,
                textAlign = if (block.isCentered) TextAlign.Center else TextAlign.Start,
                lineBreak = LineBreak.Paragraph
            ),
            onTextLayout = { layout ->
                textLayoutResult = layout
                textRootPos?.let { pos ->
                    selectionRegistry?.register(
                        BlockLayoutSnapshot(
                            blockIndex = blockIndex,
                            layout = layout,
                            rawText = combinedText,
                            offsetShift = 0,
                            rootTopLeft = pos,
                            rootBottom = pos.y + layout.size.height.toFloat()
                        )
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    if (!coords.isAttached) return@onGloballyPositioned
                    val pos = coords.positionInRoot()
                    textRootPos = pos
                    val layout = textLayoutResult
                    if (layout != null) {
                        selectionRegistry?.register(
                            BlockLayoutSnapshot(
                                blockIndex = blockIndex,
                                layout = layout,
                                rawText = combinedText,
                                offsetShift = 0,
                                rootTopLeft = pos,
                                rootBottom = pos.y + layout.size.height.toFloat()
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
                        ttsHighlightColor = ttsHighlightColor,
                        isDarkCanvas = ReaderPublisherColorAdapter.isDarkCanvas(canvasTextColor),
                        textMeasurer = boxTextMeasurer,
                        dynamicBgCache = boxDynamicBgCache
                    )
                }
                .pointerInput(blockIndex, combinedText) {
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
                                val layout = textLayoutResult
                                val ann = latestAnnotated
                                if (layout != null && ann.isNotEmpty()) {
                                    when (val action = resolveBlockTapAction(
                                        annotated = ann,
                                        highlights = latestResolvedHighlights,
                                        layout = layout,
                                        tapPos = tapPos,
                                        offsetShift = 0,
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
                                            val basePos = textRootPos ?: Offset.Zero
                                            latestOnLinkClick(linkAnn.item, label, basePos + Offset((linkRect.left + linkRect.right) / 2f, linkRect.top))
                                            return@awaitEachGesture
                                        }
                                        is ResolvedBlockTapAction.OpenHighlight -> {
                                            val hit = action.match.highlight
                                            val midIdx = ((hit.startOffset + hit.endOffset) / 2).coerceIn(0, (ann.length - 1).coerceAtLeast(0))
                                            val hitBox = runCatching { layout.getBoundingBox(midIdx) }.getOrNull()
                                            val basePos = textRootPos ?: Offset.Zero
                                            val hitAnchor = if (hitBox != null) basePos + Offset((hitBox.left + hitBox.right) / 2f, hitBox.top) else basePos + tapPos
                                            latestOnTapHighlight(hit.entity, hit.startOffset, hit.endOffset, combinedText, hitAnchor)
                                            return@awaitEachGesture
                                        }
                                        ResolvedBlockTapAction.ToggleOverlay -> Unit
                                    }
                                }
                                latestOnToggleOverlay()
                            }
                            return@awaitEachGesture
                        }

                        val layout = textLayoutResult ?: return@awaitEachGesture
                        val basePos = textRootPos ?: Offset.Zero
                        val annLen = latestAnnotated.length.coerceAtLeast(1)
                        val startChar = resolveCharIndexFromTouch(layout, downPos, annLen).coerceIn(0, (combinedText.length - 1).coerceAtLeast(0))
                        val (wordStart, wordEnd) = findWordBoundsAt(combinedText, startChar)
                        val startBox = runCatching { layout.getBoundingBox(wordStart.coerceIn(0, annLen - 1)) }.getOrNull()
                        val endBox = runCatching { layout.getBoundingBox((wordEnd - 1).coerceIn(0, annLen - 1)) }.getOrNull()
                        val anchor = if (startBox != null) basePos + Offset((startBox.left + startBox.right) / 2f, startBox.top) else basePos + downPos
                        val anchorBottomY = (endBox ?: startBox)?.let { basePos.y + it.bottom }
                        latestOnLongPressDragStateChange?.invoke(true, basePos + downPos)
                        latestOnStartSelection(
                            ActiveInPlaceSelection(
                                blockIndex = blockIndex,
                                paragraphText = combinedText,
                                startOffset = wordStart,
                                endOffset = wordEnd,
                                style = "HIGHLIGHT",
                                colorArgb = PRESET_HIGHLIGHT_COLORS.first(),
                                existingHighlight = null,
                                anchorOffset = anchor,
                                anchorBottomY = anchorBottomY
                            )
                        )
                        val dragAnchorStart = wordStart
                        val dragAnchorEnd = wordEnd
                        try {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val change = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                change.consume()
                                val curSel = latestSelectionProvider() ?: continue
                                val curBasePos = textRootPos ?: basePos
                                val rootTouch = curBasePos + change.position
                                latestOnLongPressDragStateChange?.invoke(true, rootTouch)
                                val crossHit = selectionRegistry?.resolveCharAtRootPos(rootTouch, blockIndex)
                                if (crossHit != null && crossHit.first != blockIndex && selectionRegistry != null) {
                                    val targetSnapText = selectionRegistry.snapshot(crossHit.first)?.rawText
                                    val snappedFocusOff = if (!targetSnapText.isNullOrEmpty()) {
                                        val (ws, we) = findWordBoundsAt(targetSnapText, crossHit.second)
                                        if (crossHit.first > blockIndex) we else ws
                                    } else crossHit.second
                                    latestOnUpdateSelection(
                                        selectionRegistry.buildSelectionFromWordAnchor(
                                            anchorBlock = blockIndex,
                                            anchorWordStart = dragAnchorStart,
                                            anchorWordEnd = dragAnchorEnd,
                                            focusBlock = crossHit.first,
                                            focusOffset = snappedFocusOff,
                                            base = curSel,
                                            allBlocks = latestAllBlocks,
                                            compiledReplaceRules = latestReplaceRules
                                        )
                                    )
                                } else {
                                    val curChar = resolveCharIndexFromTouch(layout, change.position, annLen).coerceIn(0, (combinedText.length - 1).coerceAtLeast(0))
                                    val (fwStart, fwEnd) = findWordBoundsAt(combinedText, curChar)
                                    val focusWordOff = if (curChar < dragAnchorStart) fwStart else fwEnd
                                    val merged = mergeWordAnchorSelection(blockIndex, dragAnchorStart, dragAnchorEnd, blockIndex, focusWordOff)
                                    val newStart = merged.startOffset.coerceIn(0, combinedText.length)
                                    val newEnd = merged.endOffset.coerceAtLeast((newStart + 1).coerceAtMost(combinedText.length)).coerceAtMost(combinedText.length)
                                    if (curSel.blockIndex != blockIndex || curSel.endBlockIndex != blockIndex ||
                                        newStart != curSel.startOffset || newEnd != curSel.endOffset
                                    ) {
                                        val newBox = runCatching { layout.getBoundingBox(newStart.coerceIn(0, annLen - 1)) }.getOrNull()
                                        val newEndBox = runCatching { layout.getBoundingBox((newEnd - 1).coerceIn(0, annLen - 1)) }.getOrNull()
                                        val newAnchor = if (newBox != null) curBasePos + Offset((newBox.left + newBox.right) / 2f, newBox.top) else curSel.anchorOffset
                                        val newBotY = (newEndBox ?: newBox)?.let { curBasePos.y + it.bottom } ?: curSel.anchorBottomY
                                        latestOnUpdateSelection(
                                            curSel.copy(
                                                blockIndex = blockIndex,
                                                paragraphText = combinedText,
                                                startOffset = newStart,
                                                endOffset = newEnd,
                                                endBlockIndex = blockIndex,
                                                endBlockOffset = newEnd,
                                                multiParagraphText = null,
                                                anchorOffset = newAnchor,
                                                anchorBottomY = newBotY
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
