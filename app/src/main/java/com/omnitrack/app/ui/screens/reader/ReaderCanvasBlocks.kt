package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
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

internal val LINK_NIGHT_BLUE = Color(0xFF8A94D6)
internal val NOTE_ACCENT_BAR = Color(0xFFC49A6C)
internal val SCENARIO_BORDER_GRAY = Color(0xFF666666)
internal val SELECTION_HANDLE_BLUE = Color(0xFF2196F3)
internal val SEARCH_MATCH_ACTIVE_GOLD = Color(0xFFB46900)
internal val SEARCH_MATCH_SECONDARY_GOLD = Color(0x45F3C64F)
internal val SEARCH_MATCH_GOLD = Color(0x99F3C64F)
internal val TTS_WORD_ACTIVE_TEAL = Color(0xFF1B8F8C)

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
            val headingTopPad = emToClampedDp(block.marginTopEm, settings.fontSizeSp, 42f).takeIf { it > 0f } ?: 14f
            val rawHeadingBottomDp = emToClampedDp(block.marginBottomEm, settings.fontSizeSp, 40f).takeIf { it > 0f } ?: 8f
            // In Custom spacing mode, collapse CSS heading bottom margin against ReaderCanvasHost's paragraphSpacingDp so it never double-stacks.
            val headingBottomPad = if (settings.usePublisherParagraphSpacing) {
                rawHeadingBottomDp
            } else {
                (rawHeadingBottomDp - settings.paragraphSpacingDp).coerceAtLeast(0f)
            }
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
                                        color = Color.White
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
            var headingRootPos by remember { mutableStateOf<Offset?>(null) }
            val headingTextMeasurer = rememberTextMeasurer()
            val headingDynamicBgCache = remember { DynamicTextBgLayoutCache() }
            val latestHeadingSelectionProvider by rememberUpdatedState(selectionProvider)
            val latestHeadingTtsSentenceProvider by rememberUpdatedState(ttsSentenceRangeProvider)
            val latestHeadingTtsWordProvider by rememberUpdatedState(ttsWordRangeProvider)
            val latestHeadingHighlights by rememberUpdatedState(resolvedHeadingHighlights)
            val latestHeadingAnnotated by rememberUpdatedState(headingAnnotated)
            val latestHeadingAllBlocks by rememberUpdatedState(allBlocks)
            val latestHeadingReplaceRules by rememberUpdatedState(compiledReplaceRules)
            val latestHeadingOnTapHl by rememberUpdatedState(onTapHighlight)
            val latestHeadingOnSelectHl by rememberUpdatedState(onSelectExistingHighlight)
            val latestHeadingOnStartSel by rememberUpdatedState(onStartSelection)
            val latestHeadingOnUpdateSel by rememberUpdatedState(onUpdateSelection)
            val latestHeadingOnClearSel by rememberUpdatedState(onClearSelection)
            val latestHeadingOnLinkClick by rememberUpdatedState(onLinkClick)
            val latestHeadingOnToggleOverlay by rememberUpdatedState(onToggleOverlayOrStopScroll)
            val latestHeadingOnLongPressDrag by rememberUpdatedState(onLongPressDragStateChange)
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
                    headingRootPos?.let { pos ->
                        selectionRegistry?.register(
                            BlockLayoutSnapshot(
                                blockIndex = blockIndex,
                                layout = layout,
                                rawText = headingText,
                                offsetShift = 0,
                                rootTopLeft = pos,
                                rootBottom = pos.y + layout.size.height.toFloat()
                            )
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isJumpFlashTarget) Modifier
                            .background(SEARCH_MATCH_GOLD.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
                            .drawBehind {
                                drawRect(
                                    color = Color(0xFFF3C64F),
                                    topLeft = Offset(-6.dp.toPx(), 0f),
                                    size = Size(3.dp.toPx(), size.height)
                                )
                            }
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
                        if (!coords.isAttached) return@onGloballyPositioned
                        val pos = coords.positionInRoot()
                        headingRootPos = pos
                        headingLayout?.let { layout ->
                            selectionRegistry?.register(
                                BlockLayoutSnapshot(
                                    blockIndex = blockIndex,
                                    layout = layout,
                                    rawText = headingText,
                                    offsetShift = 0,
                                    rootTopLeft = pos,
                                    rootBottom = pos.y + layout.size.height.toFloat()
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
                            ttsHighlightColor = ttsHighlightColor,
                            isDarkCanvas = ReaderPublisherColorAdapter.isDarkCanvas(canvasTextColor),
                            textMeasurer = headingTextMeasurer,
                            dynamicBgCache = headingDynamicBgCache
                        )
                    }
                    .pointerInput(blockIndex, headingText) {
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
                                    if (latestHeadingSelectionProvider() != null) {
                                        latestHeadingOnClearSel()
                                        return@awaitEachGesture
                                    }
                                    val l = headingLayout
                                    val ann = latestHeadingAnnotated
                                    if (l != null && ann.isNotEmpty()) {
                                        when (val action = resolveBlockTapAction(
                                            annotated = ann,
                                            highlights = latestHeadingHighlights,
                                            layout = l,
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
                                                val (annRange, rect) = action.range to action.rect
                                                val label = ann.text.substring(
                                                    annRange.start.coerceIn(0, ann.length),
                                                    annRange.end.coerceIn(0, ann.length)
                                                ).trim()
                                                val anchor = (headingRootPos ?: Offset.Zero) + Offset((rect.left + rect.right) / 2f, rect.top)
                                                latestHeadingOnLinkClick(annRange.item, label, anchor)
                                                return@awaitEachGesture
                                            }
                                            is ResolvedBlockTapAction.OpenHighlight -> {
                                                val hitHl = action.match.highlight
                                                val midIdx = ((hitHl.startOffset + hitHl.endOffset) / 2)
                                                    .coerceIn(0, (ann.length - 1).coerceAtLeast(0))
                                                val hitBox = runCatching { l.getBoundingBox(midIdx) }.getOrNull()
                                                val basePos = headingRootPos ?: Offset.Zero
                                                val hitAnchor = if (hitBox != null) {
                                                    basePos + Offset((hitBox.left + hitBox.right) / 2f, hitBox.top)
                                                } else basePos + tapPos
                                                latestHeadingOnTapHl(hitHl.entity, hitHl.startOffset, hitHl.endOffset, headingText, hitAnchor)
                                                return@awaitEachGesture
                                            }
                                            ResolvedBlockTapAction.ToggleOverlay -> Unit
                                        }
                                    }
                                    latestHeadingOnToggleOverlay()
                                }
                                return@awaitEachGesture
                            }

                            val l = headingLayout ?: return@awaitEachGesture
                            if (headingText.isBlank()) return@awaitEachGesture
                            val basePos = headingRootPos ?: Offset.Zero
                            val annLen = latestHeadingAnnotated.length.coerceAtLeast(1)
                            val charIdx = resolveCharIndexFromTouch(l, downPos, annLen)
                                .coerceIn(0, (headingText.length - 1).coerceAtLeast(0))
                            val (wordStart, wordEnd) = findWordBoundsAt(headingText, charIdx)
                            val startBox = runCatching { l.getBoundingBox(wordStart.coerceIn(0, annLen - 1)) }.getOrNull()
                            val endBox = runCatching { l.getBoundingBox((wordEnd - 1).coerceIn(0, annLen - 1)) }.getOrNull()
                            val anchor = if (startBox != null) {
                                basePos + Offset((startBox.left + startBox.right) / 2f, startBox.top)
                            } else basePos + downPos
                            val anchorBottomY = (endBox ?: startBox)?.let { basePos.y + it.bottom }
                            latestHeadingOnLongPressDrag?.invoke(true, basePos + downPos)
                            latestHeadingOnStartSel(
                                ActiveInPlaceSelection(
                                    blockIndex = blockIndex,
                                    paragraphText = headingText,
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
                                    val curSel = latestHeadingSelectionProvider() ?: continue
                                    val curBasePos = headingRootPos ?: basePos
                                    val rootTouch = curBasePos + change.position
                                    latestHeadingOnLongPressDrag?.invoke(true, rootTouch)
                                    val crossHit = selectionRegistry?.resolveCharAtRootPos(rootTouch, blockIndex)
                                    if (crossHit != null && crossHit.first != blockIndex && selectionRegistry != null) {
                                        val targetSnapText = selectionRegistry.snapshot(crossHit.first)?.rawText
                                        val snappedFocusOff = if (!targetSnapText.isNullOrEmpty()) {
                                            val (ws, we) = findWordBoundsAt(targetSnapText, crossHit.second)
                                            if (crossHit.first > blockIndex) we else ws
                                        } else crossHit.second
                                        latestHeadingOnUpdateSel(
                                            selectionRegistry.buildSelectionFromWordAnchor(
                                                anchorBlock = blockIndex,
                                                anchorWordStart = dragAnchorStart,
                                                anchorWordEnd = dragAnchorEnd,
                                                focusBlock = crossHit.first,
                                                focusOffset = snappedFocusOff,
                                                base = curSel,
                                                allBlocks = latestHeadingAllBlocks,
                                                compiledReplaceRules = latestHeadingReplaceRules
                                            )
                                        )
                                    } else {
                                        val curChar = resolveCharIndexFromTouch(l, change.position, annLen).coerceIn(0, (headingText.length - 1).coerceAtLeast(0))
                                        val (fwStart, fwEnd) = findWordBoundsAt(headingText, curChar)
                                        val focusWordOff = if (curChar < dragAnchorStart) fwStart else fwEnd
                                        val merged = mergeWordAnchorSelection(blockIndex, dragAnchorStart, dragAnchorEnd, blockIndex, focusWordOff)
                                        val newStart = merged.startOffset.coerceIn(0, headingText.length)
                                        val newEnd = merged.endOffset.coerceAtLeast((newStart + 1).coerceAtMost(headingText.length)).coerceAtMost(headingText.length)
                                        if (curSel.blockIndex != blockIndex || curSel.endBlockIndex != blockIndex ||
                                            newStart != curSel.startOffset || newEnd != curSel.endOffset
                                        ) {
                                            val newBox = runCatching { l.getBoundingBox(newStart.coerceIn(0, annLen - 1)) }.getOrNull()
                                            val newEndBox = runCatching { l.getBoundingBox((newEnd - 1).coerceIn(0, annLen - 1)) }.getOrNull()
                                            val newAnchor = if (newBox != null) {
                                                curBasePos + Offset((newBox.left + newBox.right) / 2f, newBox.top)
                                            } else curSel.anchorOffset
                                            val newBotY = (newEndBox ?: newBox)?.let { curBasePos.y + it.bottom } ?: curSel.anchorBottomY
                                            latestHeadingOnUpdateSel(
                                                curSel.copy(
                                                    blockIndex = blockIndex,
                                                    paragraphText = headingText,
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
                                latestHeadingOnLongPressDrag?.invoke(false, null)
                            }
                        }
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
            val indentMode = com.omnitrack.app.data.reader.ReaderTypographyPolicy.indentMode(settings)
            val resolvedIndentEm = com.omnitrack.app.data.reader.ReaderTypographyPolicy.resolveNativeFirstLineIndentEm(
                mode = indentMode,
                publisherTextIndentEm = effectiveBlock.textIndentEm,
                suppressAutoIndentAfter = suppressAutoIndentAfter,
                isStructuralNonIndentBlock = effectiveBlock.listPrefix != null ||
                    effectiveBlock.isFootnote ||
                    effectiveBlock.isBlockquote ||
                    effectiveBlock.preserveWhitespace,
                isCenteredOrRightOrDividerOrDropCap = effectiveBlock.isCentered ||
                    effectiveBlock.isRightAligned ||
                    effectiveBlock.isSceneDivider ||
                    effectiveBlock.isDropCap
            )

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
            val alignMode = com.omnitrack.app.data.reader.ReaderTypographyPolicy.alignmentMode(settings)
            val resolvedTextAlign = when (
                com.omnitrack.app.data.reader.ReaderTypographyPolicy.resolveNativeCanonicalAlign(
                    mode = alignMode,
                    explicitAlign = effectiveBlock.explicitAlign,
                    isSceneDivider = effectiveBlock.isSceneDivider,
                    isCentered = effectiveBlock.isCentered,
                    isRightAligned = effectiveBlock.isRightAligned,
                    preserveWhitespace = effectiveBlock.preserveWhitespace
                )
            ) {
                "center" -> TextAlign.Center
                "right" -> TextAlign.End
                "justify" -> TextAlign.Justify
                else -> TextAlign.Start
            }
            val effFontSize = com.omnitrack.app.data.reader.ReaderTypographyPolicy.resolveNativeParagraphFontSizeSp(
                baseFontSizeSp = settings.fontSizeSp,
                publisherFontSizeScale = effectiveBlock.fontSizeScale,
                isFootnote = effectiveBlock.isFootnote,
                isSceneDivider = effectiveBlock.isSceneDivider
            )
            val hasParaBoxDecor = (effectiveBlock.backgroundColorArgb != null || effectiveBlock.darkBackgroundColorArgb != null ||
                effectiveBlock.borderLeftWidthDp > 0.05f || effectiveBlock.borderTopWidthDp > 0.05f || effectiveBlock.borderBottomWidthDp > 0.05f)
            val useFloatedDropCap = effectiveBlock.isDropCap &&
                effectiveBlock.text.isNotEmpty() &&
                effectivePrefix.isEmpty() &&
                !hasParaBoxDecor &&
                !effectiveBlock.isBlockquote &&
                !effectiveBlock.preserveWhitespace &&
                !effectiveBlock.isSceneDivider &&
                !effectiveBlock.isFootnote
            val effLineHeightMul = com.omnitrack.app.data.reader.ReaderTypographyPolicy.resolveNativeLineHeightMultiplier(
                usePublisherLineHeight = settings.usePublisherLineHeight,
                customLineHeightMultiplier = settings.lineHeightMultiplier,
                publisherLineHeightScale = effectiveBlock.lineHeightScale,
                preserveWhitespace = effectiveBlock.preserveWhitespace,
                isFootnote = effectiveBlock.isFootnote
            )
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
                resolvedHighlights
            ) {
                buildParagraphAnnotatedString(
                    block = effectiveBlock,
                    indentPrefix = effectivePrefix,
                    canvasTextColor = canvasTextColor,
                    fontRegistry = fontRegistry,
                    fallbackFont = resolvedParaFont,
                    skipInlineDropCap = useFloatedDropCap,
                    resolvedHighlights = if (useFloatedDropCap) emptyList() else resolvedHighlights
                )
            }
            val searchMatchRanges = remember(
                effectiveBlock.text,
                activeSearchHighlightQuery,
                activeSearchCaseSensitive,
                activeSearchWholeWord
            ) {
                val sq = activeSearchHighlightQuery?.trim().orEmpty()
                if (sq.isEmpty()) emptyList()
                else ReaderAnnotationLocator.findSearchMatchesInText(
                    text = effectiveBlock.text,
                    query = sq,
                    caseSensitive = activeSearchCaseSensitive,
                    wholeWord = activeSearchWholeWord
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
                fontStyle = if (effectiveBlock.isItalic) FontStyle.Italic else baseFontStyle,
                fontFeatureSettings = if (effectiveBlock.isSmallCaps) "smcp" else null,
                letterSpacing = effLetterSpacing,
                textAlign = resolvedTextAlign,
                textIndent = if (resolvedIndentEm > 0.05f) TextIndent(firstLine = (effFontSize * resolvedIndentEm).sp) else TextIndent.None,
                lineBreak = if (effectiveBlock.preserveWhitespace) {
                    LineBreak.Simple
                } else {
                    LineBreak(
                        strategy = LineBreak.Strategy.HighQuality,
                        strictness = LineBreak.Strictness.Strict,
                        wordBreak = LineBreak.WordBreak.Default
                    )
                },
                hyphens = if (
                    com.omnitrack.app.data.reader.ReaderTypographyPolicy.resolveNativeShouldHyphenate(
                        mode = com.omnitrack.app.data.reader.ReaderTypographyPolicy.hyphenationMode(settings),
                        publisherHyphens = effectiveBlock.publisherHyphens,
                        preserveWhitespace = effectiveBlock.preserveWhitespace
                    )
                ) {
                    Hyphens.Auto
                } else {
                    Hyphens.None
                }
            )

            var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
            var textRootPos by remember { mutableStateOf<Offset?>(null) }
            val paraTextMeasurer = rememberTextMeasurer()
            val paraDynamicBgCache = remember { DynamicTextBgLayoutCache() }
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
                effectiveBlock.isSceneDivider -> emToClampedDp(effectiveBlock.marginTopEm, settings.fontSizeSp, 48f).takeIf { it > 0f } ?: 14f
                settings.usePublisherParagraphSpacing -> emToClampedDp(effectiveBlock.marginTopEm, settings.fontSizeSp, 48f)
                else -> emToClampedDp(effectiveBlock.marginTopEm, settings.fontSizeSp, 24f)
            }
            val paraBottomPad = if (settings.usePublisherParagraphSpacing) {
                com.omnitrack.app.data.reader.ReaderTypographyPolicy.resolveNativePublisherBottomMarginDp(
                    marginTopEm = effectiveBlock.marginTopEm,
                    marginBottomEm = effectiveBlock.marginBottomEm,
                    resolvedIndentEm = resolvedIndentEm,
                    fontSizeSp = settings.fontSizeSp,
                    isSceneDivider = effectiveBlock.isSceneDivider,
                    tightNext = effectiveBlock.tightNext
                )
            } else {
                // In Custom spacing mode, collapse CSS paragraph bottom margin against ReaderCanvasHost's paragraphSpacingDp so normal prose never double-spaces
                when {
                    effectiveBlock.isSceneDivider -> emToClampedDp(effectiveBlock.marginBottomEm, settings.fontSizeSp, 32f).takeIf { it > 0f } ?: 14f
                    hasParaBoxDecor || effectiveBlock.isBlockquote -> (emToClampedDp(effectiveBlock.marginBottomEm, settings.fontSizeSp, 24f) - settings.paragraphSpacingDp).coerceAtLeast(0f)
                    else -> (emToClampedDp(effectiveBlock.marginBottomEm, settings.fontSizeSp, 24f) - settings.paragraphSpacingDp).coerceIn(0f, 6f)
                }
            }
            val paraStartPad = emToClampedDp(effectiveBlock.marginStartEm, settings.fontSizeSp, 36f) + (effectiveBlock.indentLevel * 12f)
            val paraEndPad = emToClampedDp(effectiveBlock.marginEndEm, settings.fontSizeSp, 36f)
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
                            drawRect(
                                color = Color(0xFFF3C64F),
                                topLeft = Offset(-6.dp.toPx(), 0f),
                                size = Size(3.dp.toPx(), size.height)
                            )
                        }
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
                        effectiveBlock.isBlockquote -> {
                            // Standard HTML/EPUB blockquote indentation without forcing a left vertical bar
                            // (publisher border-left is already handled above by hasParaBoxDecor).
                            val defaultStartInset = if (effectiveBlock.marginStartEm == null) 18.dp else 0.dp
                            val defaultEndInset = if (effectiveBlock.marginEndEm == null) 12.dp else 0.dp
                            Modifier.padding(start = defaultStartInset, end = defaultEndInset, top = 4.dp, bottom = 4.dp)
                        }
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

            if (useFloatedDropCap) {
                ReaderDropCapParagraph(
                    blockIndex = blockIndex,
                    effectiveBlock = effectiveBlock,
                    annotated = annotated,
                    paragraphStyle = paragraphStyle,
                    effFontSize = effFontSize,
                    effLineHeightMul = effLineHeightMul,
                    resolvedParaFont = resolvedParaFont,
                    canvasTextColor = canvasTextColor,
                    blockModifier = blockModifier,
                    resolvedHighlights = resolvedHighlights,
                    selectionRegistry = selectionRegistry,
                    selectionProvider = selectionProvider,
                    ttsSentenceRangeProvider = ttsSentenceRangeProvider,
                    ttsWordRangeProvider = ttsWordRangeProvider,
                    ttsHighlightColor = ttsHighlightColor,
                    allBlocks = allBlocks,
                    compiledReplaceRules = compiledReplaceRules,
                    onStartSelection = onStartSelection,
                    onUpdateSelection = onUpdateSelection,
                    onClearSelection = onClearSelection,
                    onTapHighlight = onTapHighlight,
                    onLinkClick = onLinkClick,
                    onToggleOverlayOrStopScroll = onToggleOverlayOrStopScroll,
                    onLongPressDragStateChange = onLongPressDragStateChange
                )
            } else Box(modifier = blockModifier) {
                val noteTextMeasurer = rememberTextMeasurer()
                val noteLayerPaint = remember { Paint() }
                val noteUnderlinePair = remember(annotated, resolvedHighlights, offsetShift) {
                    buildNoteUnderlineOverlayPair(annotated, resolvedHighlights, offsetShift)
                }
                val noteUnderlineLayouts = remember(textLayoutResult, noteUnderlinePair) {
                    val baseLayout = textLayoutResult ?: return@remember null
                    val pair = noteUnderlinePair ?: return@remember null
                    val inp = baseLayout.layoutInput
                    val transparentStyle = inp.style.copy(color = Color.Transparent)
                    val ulLayout = noteTextMeasurer.measure(
                        text = pair.first,
                        style = transparentStyle,
                        overflow = inp.overflow,
                        softWrap = inp.softWrap,
                        maxLines = inp.maxLines,
                        constraints = inp.constraints,
                        layoutDirection = inp.layoutDirection,
                        density = inp.density,
                        fontFamilyResolver = inp.fontFamilyResolver
                    )
                    val maskLayout = noteTextMeasurer.measure(
                        text = pair.second,
                        style = transparentStyle,
                        overflow = inp.overflow,
                        softWrap = inp.softWrap,
                        maxLines = inp.maxLines,
                        constraints = inp.constraints,
                        layoutDirection = inp.layoutDirection,
                        density = inp.density,
                        fontFamilyResolver = inp.fontFamilyResolver
                    )
                    ulLayout to maskLayout
                }
                Text(
                    text = annotated,
                    style = paragraphStyle,
                    onTextLayout = { layout ->
                        textLayoutResult = layout
                        textRootPos?.let { pos ->
                            selectionRegistry?.register(
                                BlockLayoutSnapshot(
                                    blockIndex = blockIndex,
                                    layout = layout,
                                    rawText = effectiveBlock.text,
                                    offsetShift = offsetShift,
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
                                        rawText = effectiveBlock.text,
                                        offsetShift = offsetShift,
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
                                rawTextLength = effectiveBlock.text.length,
                                offsetShift = offsetShift,
                                blockIndex = blockIndex,
                                resolvedHighlights = resolvedHighlights,
                                activeSelection = latestSelectionProvider(),
                                ttsSentenceRange = latestTtsSentenceProvider(),
                                ttsWordRange = latestTtsWordProvider(),
                                ttsHighlightColor = ttsHighlightColor,
                                skipSavedHighlightFills = true,
                                isDarkCanvas = ReaderPublisherColorAdapter.isDarkCanvas(canvasTextColor),
                                textMeasurer = paraTextMeasurer,
                                dynamicBgCache = paraDynamicBgCache,
                                searchMatchRanges = searchMatchRanges,
                                searchPrimaryRange = activeSearchPrimaryRange
                            )
                        }
                        .drawWithContent {
                            drawContent()
                            val layouts = noteUnderlineLayouts
                            if (layouts != null && size.width > 0f && size.height > 0f) {
                                val (ulLayout, maskLayout) = layouts
                                drawIntoCanvas { canvas ->
                                    canvas.saveLayer(Rect(0f, 0f, size.width, size.height), noteLayerPaint)
                                    drawText(textLayoutResult = ulLayout)
                                    drawText(textLayoutResult = maskLayout, blendMode = BlendMode.DstOut)
                                    canvas.restore()
                                }
                            }
                        }
                        .pointerInput(blockIndex, effectiveBlock.text, offsetShift) {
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
                                            when (val action = resolveBlockTapAction(
                                                annotated = ann,
                                                highlights = latestResolvedHighlights,
                                                layout = layout,
                                                tapPos = tapPos,
                                                offsetShift = offsetShift,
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
                                                    val linkAnchor = basePos + Offset((linkRect.left + linkRect.right) / 2f, linkRect.top)
                                                    latestOnLinkClick(linkAnn.item, label, linkAnchor)
                                                    return@awaitEachGesture
                                                }
                                                is ResolvedBlockTapAction.OpenHighlight -> {
                                                    val hit = action.match.highlight
                                                    val midIdx = (((hit.startOffset + hit.endOffset) / 2) + offsetShift)
                                                        .coerceIn(0, (ann.length - 1).coerceAtLeast(0))
                                                    val hitBox = runCatching { layout.getBoundingBox(midIdx) }.getOrNull()
                                                    val basePos = textRootPos ?: Offset.Zero
                                                    val hitAnchor = if (hitBox != null) {
                                                        basePos + Offset((hitBox.left + hitBox.right) / 2f, hitBox.top)
                                                    } else basePos + tapPos
                                                    latestOnTapHighlight(hit.entity, hit.startOffset, hit.endOffset, effectiveBlock.text, hitAnchor)
                                                    return@awaitEachGesture
                                                }
                                                ResolvedBlockTapAction.ToggleOverlay -> Unit
                                            }
                                        }
                                        latestOnToggleOverlay()
                                    }
                                    return@awaitEachGesture
                                }

                                // Long-press fired! Select word at finger (even inside an existing highlight for independent sub-selection & color layering!)
                                val layout = textLayoutResult ?: return@awaitEachGesture
                                if (effectiveBlock.text.isBlank()) return@awaitEachGesture
                                val basePos = textRootPos ?: Offset.Zero
                                val annLen = latestAnnotated.length.coerceAtLeast(1)
                                val startChar = resolveCharIndexFromTouch(layout, downPos, annLen)
                                val rawIdx = (startChar - offsetShift).coerceIn(0, (effectiveBlock.text.length - 1).coerceAtLeast(0))
                                val (wordStart, wordEnd) = findWordBoundsAt(effectiveBlock.text, rawIdx)
                                val startBox = runCatching {
                                    layout.getBoundingBox((wordStart + offsetShift).coerceIn(0, annLen - 1))
                                }.getOrNull()
                                val endBox = runCatching {
                                    layout.getBoundingBox(((wordEnd - 1) + offsetShift).coerceIn(0, annLen - 1))
                                }.getOrNull()
                                val anchor = if (startBox != null) {
                                    basePos + Offset((startBox.left + startBox.right) / 2f, startBox.top)
                                } else {
                                    basePos + downPos
                                }
                                val anchorBottomY = (endBox ?: startBox)?.let { basePos.y + it.bottom }
                                // Mark dragging BEFORE publishing initial selection so toolbar never flashes for 1 frame!
                                latestOnLongPressDragStateChange?.invoke(true, basePos + downPos)
                                val initialSel = ActiveInPlaceSelection(
                                    blockIndex = blockIndex,
                                    paragraphText = effectiveBlock.text,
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

                                // Track smooth word-by-word multi-paragraph expansion while finger stays down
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
                                            val updated = selectionRegistry.buildSelectionFromWordAnchor(
                                                anchorBlock = blockIndex,
                                                anchorWordStart = dragAnchorStart,
                                                anchorWordEnd = dragAnchorEnd,
                                                focusBlock = crossHit.first,
                                                focusOffset = snappedFocusOff,
                                                base = curSel,
                                                allBlocks = latestAllBlocks,
                                                compiledReplaceRules = latestReplaceRules
                                            )
                                            latestOnUpdateSelection(updated)
                                        } else {
                                            val curChar = resolveCharIndexFromTouch(layout, change.position, annLen)
                                            val curRaw = (curChar - offsetShift).coerceIn(0, (effectiveBlock.text.length - 1).coerceAtLeast(0))
                                            val (fwStart, fwEnd) = findWordBoundsAt(effectiveBlock.text, curRaw)
                                            val focusWordOff = if (curRaw < dragAnchorStart) fwStart else fwEnd
                                            val merged = mergeWordAnchorSelection(blockIndex, dragAnchorStart, dragAnchorEnd, blockIndex, focusWordOff)
                                            val newStart = merged.startOffset.coerceIn(0, effectiveBlock.text.length)
                                            val newEnd = merged.endOffset.coerceAtLeast((newStart + 1).coerceAtMost(effectiveBlock.text.length)).coerceAtMost(effectiveBlock.text.length)
                                            if (curSel.blockIndex != blockIndex || curSel.endBlockIndex != blockIndex ||
                                                newStart != curSel.startOffset || newEnd != curSel.endOffset
                                            ) {
                                                val newBox = runCatching {
                                                    layout.getBoundingBox((newStart + offsetShift).coerceIn(0, annLen - 1))
                                                }.getOrNull()
                                                val newEndBox = runCatching {
                                                    layout.getBoundingBox(((newEnd - 1) + offsetShift).coerceIn(0, annLen - 1))
                                                }.getOrNull()
                                                val newAnchor = if (newBox != null) {
                                                    curBasePos + Offset((newBox.left + newBox.right) / 2f, newBox.top)
                                                } else curSel.anchorOffset
                                                val newBotY = (newEndBox ?: newBox)?.let { curBasePos.y + it.bottom } ?: curSel.anchorBottomY
                                                latestOnUpdateSelection(
                                                    curSel.copy(
                                                        blockIndex = blockIndex,
                                                        paragraphText = effectiveBlock.text,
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
