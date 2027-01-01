package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import kotlin.math.hypot

/**
 * Zero-allocation per-line rounded pill highlight renderer executed inside `drawBehind`.
 * Draws saved highlights, TTS sentence/word bands, and active selection without rebuilding
 * `AnnotatedString` or triggering text relayouts during 120Hz handle dragging or Read Aloud.
 */
internal const val NOTE_UNDERLINE_YELLOW_ARGB: Int = 0xFFF3E58D.toInt()
internal const val DEFAULT_HIGHLIGHT_FALLBACK_ARGB: Int = 0xFFF3C64F.toInt()

internal fun isNoteHighlight(hl: ReaderHighlightEntity): Boolean =
    !hl.noteText.isNullOrBlank() || !hl.imagePath.isNullOrBlank()

/**
 * Normalizes highlight colors so imported notes/highlights with alpha=0, color=0,
 * or near-black RGB on a dark canvas never render as an invisible fill.
 */
internal fun resolveRenderHighlightColorArgb(
    rawColorArgb: Int,
    hasNote: Boolean,
    isDarkCanvas: Boolean = true
): Int {
    val alpha = (rawColorArgb ushr 24) and 0xFF
    val r = (rawColorArgb ushr 16) and 0xFF
    val g = (rawColorArgb ushr 8) and 0xFF
    val b = rawColorArgb and 0xFF
    val fallback = if (hasNote) NOTE_UNDERLINE_YELLOW_ARGB else DEFAULT_HIGHLIGHT_FALLBACK_ARGB
    if (r == 0 && g == 0 && b == 0) return fallback
    if (isDarkCanvas && r < 32 && g < 32 && b < 32) return fallback
    return if (alpha == 0) (0xFF shl 24) or (r shl 16) or (g shl 8) or b else rawColorArgb
}

/**
 * Resolves the fill alpha for a saved highlight:
 * - Legacy/default opaque colours (`alpha == 255` or `0`) preserve [defaultAlpha] (`0.44f`/`0.42f`/`0.30f`).
 * - Custom-transparency colours (`alpha in 1..254`) honour the user's chosen opacity directly.
 */
internal fun resolveHighlightFillAlpha(resolvedColorArgb: Int, defaultAlpha: Float): Float {
    val alphaByte = (resolvedColorArgb ushr 24) and 0xFF
    return if (alphaByte in 1..254) {
        (alphaByte / 255f).coerceIn(0.10f, 0.95f)
    } else {
        defaultAlpha
    }
}

internal data class HighlightFillLayer(
    val start: Int,
    val end: Int,
    val colorArgb: Int,
    val alpha: Float
)

internal data class CompositedHighlightSegment(
    val start: Int,
    val end: Int,
    val colorArgb: Int
)

/**
 * Pure Porter-Duff Source-Over alpha compositing of [srcRgbArgb] at [srcAlpha] over [dstArgb].
 * Single-layer overlays (`dstArgb == 0`) return the exact color with [srcAlpha] unchanged;
 * overlapping layers accumulate higher alpha and blended RGB so stacked highlights look visibly
 * brighter/more saturated instead of overwriting each other.
 */
internal fun compositeSrcOverArgb(dstArgb: Int, srcRgbArgb: Int, srcAlpha: Float): Int {
    val sa = srcAlpha.coerceIn(0f, 1f)
    val sr = ((srcRgbArgb ushr 16) and 0xFF) / 255f
    val sg = ((srcRgbArgb ushr 8) and 0xFF) / 255f
    val sb = (srcRgbArgb and 0xFF) / 255f
    val da = ((dstArgb ushr 24) and 0xFF) / 255f
    if (da <= 0.0001f) {
        val aInt = (sa * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (aInt shl 24) or (srcRgbArgb and 0x00FFFFFF)
    }
    val dr = ((dstArgb ushr 16) and 0xFF) / 255f
    val dg = ((dstArgb ushr 8) and 0xFF) / 255f
    val db = (dstArgb and 0xFF) / 255f
    val outA = (sa + da * (1f - sa)).coerceIn(0f, 1f)
    if (outA <= 0.0001f) return 0
    val invSa = 1f - sa
    val outR = ((sr * sa + dr * da * invSa) / outA).coerceIn(0f, 1f)
    val outG = ((sg * sa + dg * da * invSa) / outA).coerceIn(0f, 1f)
    val outB = ((sb * sa + db * da * invSa) / outA).coerceIn(0f, 1f)
    val aInt = (outA * 255f + 0.5f).toInt().coerceIn(0, 255)
    val rInt = (outR * 255f + 0.5f).toInt().coerceIn(0, 255)
    val gInt = (outG * 255f + 0.5f).toInt().coerceIn(0, 255)
    val bInt = (outB * 255f + 0.5f).toInt().coerceIn(0, 255)
    return (aInt shl 24) or (rInt shl 16) or (gInt shl 8) or bInt
}

/**
 * Splits overlapping [layers] into disjoint atomic character intervals and composites stacked
 * fills in order via [compositeSrcOverArgb]. Because Compose `SpanStyle(background)` overwrites
 * rather than blends overlapping spans, emitting these disjoint composited intervals makes
 * overlapping highlights brighten naturally while keeping single highlights pixel-identical.
 */
internal fun buildCompositedHighlightSegments(
    layers: List<HighlightFillLayer>,
    textLength: Int
): List<CompositedHighlightSegment> {
    if (layers.isEmpty() || textLength <= 0) return emptyList()
    val clamped = layers.mapNotNull { layer ->
        val s = layer.start.coerceIn(0, textLength)
        val e = layer.end.coerceIn(s, textLength)
        if (e > s && layer.alpha > 0f) layer.copy(start = s, end = e) else null
    }
    if (clamped.isEmpty()) return emptyList()
    if (clamped.size == 1) {
        val only = clamped[0]
        return listOf(
            CompositedHighlightSegment(
                start = only.start,
                end = only.end,
                colorArgb = compositeSrcOverArgb(0, only.colorArgb, only.alpha)
            )
        )
    }
    val points = IntArray(clamped.size * 2)
    for (i in clamped.indices) {
        points[i * 2] = clamped[i].start
        points[i * 2 + 1] = clamped[i].end
    }
    points.sort()
    val result = ArrayList<CompositedHighlightSegment>(clamped.size * 2)
    for (i in 0 until points.size - 1) {
        val segS = points[i]
        val segE = points[i + 1]
        if (segE <= segS) continue
        var accArgb = 0
        for (j in clamped.indices) {
            val l = clamped[j]
            if (l.start <= segS && l.end >= segE) {
                accArgb = compositeSrcOverArgb(accArgb, l.colorArgb, l.alpha)
            }
        }
        if (accArgb != 0) {
            result.add(CompositedHighlightSegment(segS, segE, accArgb))
        }
    }
    return result
}

/**
 * Builds a metric-identical `AnnotatedString` with transparent glyphs and a single
 * `SpanStyle(background)` on `[rangeStart, rangeEnd)` so Android's `TextLine.draw()` paints
 * active selection, TTS sentence fills, and TTS word fills at 0.0px glyph-exact bounds on
 * justified, indented, and hyphenated lines (never dropping line-final words).
 */
internal fun buildTextBgOverlayAnnotated(
    baseAnnotated: AnnotatedString,
    rangeStart: Int,
    rangeEnd: Int,
    bgColor: Color
): AnnotatedString {
    val len = baseAnnotated.length
    val s = rangeStart.coerceIn(0, len)
    val e = rangeEnd.coerceIn(s, len)
    return buildAnnotatedString {
        append(baseAnnotated.text)
        baseAnnotated.paragraphStyles.forEach { p ->
            addStyle(p.item, p.start.coerceIn(0, len), p.end.coerceIn(0, len))
        }
        baseAnnotated.spanStyles.forEach { sp ->
            val st = sp.item
            val hasMetrics = st.fontSize != TextUnit.Unspecified ||
                st.fontWeight != null ||
                st.fontStyle != null ||
                st.fontSynthesis != null ||
                st.fontFamily != null ||
                st.fontFeatureSettings != null ||
                st.letterSpacing != TextUnit.Unspecified ||
                st.baselineShift != null ||
                st.textGeometricTransform != null ||
                st.localeList != null
            if (hasMetrics) {
                addStyle(
                    SpanStyle(
                        fontSize = st.fontSize,
                        fontWeight = st.fontWeight,
                        fontStyle = st.fontStyle,
                        fontSynthesis = st.fontSynthesis,
                        fontFamily = st.fontFamily,
                        fontFeatureSettings = st.fontFeatureSettings,
                        letterSpacing = st.letterSpacing,
                        baselineShift = st.baselineShift,
                        textGeometricTransform = st.textGeometricTransform,
                        localeList = st.localeList
                    ),
                    sp.start.coerceIn(0, len),
                    sp.end.coerceIn(0, len)
                )
            }
        }
        addStyle(SpanStyle(color = Color.Transparent), 0, len)
        if (e > s) {
            addStyle(SpanStyle(background = bgColor), s, e)
        }
    }
}

private class SingleRangeTextBgSlot {
    private var lastBase: TextLayoutResult? = null
    private var lastStart: Int = -1
    private var lastEnd: Int = -1
    private var lastBgArgb: Int = 0
    private var cachedLayout: TextLayoutResult? = null

    fun resolve(
        baseLayout: TextLayoutResult,
        start: Int,
        end: Int,
        bgColor: Color,
        textMeasurer: TextMeasurer
    ): TextLayoutResult? {
        val baseAnnotated = baseLayout.layoutInput.text
        val len = baseAnnotated.length
        val s = start.coerceIn(0, len)
        val e = end.coerceIn(s, len)
        if (e <= s) return null
        val bgArgb = bgColor.toArgb()
        if (lastBase === baseLayout && lastStart == s && lastEnd == e && lastBgArgb == bgArgb) {
            return cachedLayout
        }
        val overlayAnn = buildTextBgOverlayAnnotated(baseAnnotated, s, e, bgColor)
        val inp = baseLayout.layoutInput
        val measured = runCatching {
            textMeasurer.measure(
                text = overlayAnn,
                style = inp.style.copy(
                    color = Color.Transparent,
                    background = Color.Unspecified,
                    textDecoration = TextDecoration.None
                ),
                overflow = inp.overflow,
                softWrap = inp.softWrap,
                maxLines = inp.maxLines,
                constraints = inp.constraints,
                layoutDirection = inp.layoutDirection,
                density = inp.density,
                fontFamilyResolver = inp.fontFamilyResolver
            )
        }.getOrNull() ?: return null
        lastBase = baseLayout
        lastStart = s
        lastEnd = e
        lastBgArgb = bgArgb
        cachedLayout = measured
        return measured
    }
}

/**
 * Per-block draw-phase cache holding separate measured `TextLayoutResult` overlays for TTS
 * sentence, TTS spoken word, and active selection so 120Hz handle dragging and Read Aloud
 * ticks repaint without recomposition or redundant measurements.
 */
internal class DynamicTextBgLayoutCache {
    private val ttsSentenceSlot = SingleRangeTextBgSlot()
    private val ttsWordSlot = SingleRangeTextBgSlot()
    private val selectionSlot = SingleRangeTextBgSlot()

    fun resolveTtsSentence(
        baseLayout: TextLayoutResult,
        start: Int,
        end: Int,
        bgColor: Color,
        textMeasurer: TextMeasurer
    ): TextLayoutResult? = ttsSentenceSlot.resolve(baseLayout, start, end, bgColor, textMeasurer)

    fun resolveTtsWord(
        baseLayout: TextLayoutResult,
        start: Int,
        end: Int,
        bgColor: Color,
        textMeasurer: TextMeasurer
    ): TextLayoutResult? = ttsWordSlot.resolve(baseLayout, start, end, bgColor, textMeasurer)

    fun resolveSelection(
        baseLayout: TextLayoutResult,
        start: Int,
        end: Int,
        bgColor: Color,
        textMeasurer: TextMeasurer
    ): TextLayoutResult? = selectionSlot.resolve(baseLayout, start, end, bgColor, textMeasurer)
}

/**
 * Estimates the tight painted bottom of a highlight span (baseline + glyph descent) so selection
 * handles hug the highlighted word instead of dropping into extra `lineHeight` leading below it.
 */
internal fun computeHighlightVisualBottom(
    lineTop: Float,
    lineBottom: Float,
    baseline: Float,
    fontSizePx: Float
): Float {
    if (fontSizePx <= 0f || baseline <= lineTop || lineBottom <= lineTop) return lineBottom
    val minBottom = (lineTop + fontSizePx * 0.5f).coerceAtMost(lineBottom)
    val estimatedDescent = fontSizePx * 0.24f
    return (baseline + estimatedDescent).coerceIn(minBottom, lineBottom)
}

/**
 * Android `StaticLayout` with `JUSTIFICATION_MODE_INTER_WORD` only stretches non-final lines
 * of a `TextAlign.Justify` paragraph (never centered/right/start lines, never the last line,
 * and never a line terminated by a hard newline).
 */
internal fun isLineJustificationCandidate(
    textAlign: TextAlign,
    line: Int,
    lineCount: Int,
    lineEndsWithNewline: Boolean
): Boolean = textAlign == TextAlign.Justify &&
    line >= 0 &&
    line < lineCount - 1 &&
    !lineEndsWithNewline

/**
 * Pure JVM-testable horizontal justification mapper: on Android `StaticLayout` with
 * `JUSTIFICATION_MODE_INTER_WORD`, `getPathForRange`/`getBoundingBox` can report unjustified
 * x-coordinates narrower than `getLineRight(line) - getLineLeft(line)`.
 *
 * Importantly, justification NEVER shifts `lineStart` left of its `TextIndent` — when Android
 * reports `actualLineLeft = 0f` on an indented first line while `unjustLineLeft` is already at
 * the indented position, we anchor left at `maxOf(actualLineLeft, unjustLineLeft)` so words near
 * the start of line 0 (like `"In"` / `"a"`) never drift left onto the indent margin.
 */
internal fun scaleUnjustifiedHorizontalRange(
    segLeft: Float,
    segRight: Float,
    unjustLineLeft: Float,
    unjustLineRight: Float,
    actualLineLeft: Float,
    actualLineRight: Float,
    isAtLineStart: Boolean,
    isAtLineEnd: Boolean
): Pair<Float, Float> {
    val effectiveLineLeft = if (unjustLineLeft > actualLineLeft + 2.5f) unjustLineLeft else actualLineLeft
    val actualSpan = actualLineRight - effectiveLineLeft
    val unjustSpan = unjustLineRight - unjustLineLeft
    if (actualSpan <= 1f || unjustSpan <= 1f) return segLeft to segRight
    if (actualSpan - unjustSpan <= 2.5f) return segLeft to segRight
    val scale = actualSpan / unjustSpan
    val mappedLeft = if (isAtLineStart) {
        effectiveLineLeft
    } else {
        (effectiveLineLeft + (segLeft - unjustLineLeft) * scale).coerceIn(effectiveLineLeft, actualLineRight)
    }
    val mappedRight = if (isAtLineEnd) {
        actualLineRight
    } else {
        (effectiveLineLeft + (segRight - unjustLineLeft) * scale).coerceIn(mappedLeft, actualLineRight)
    }
    return mappedLeft to mappedRight
}

/**
 * Exact mathematical inverse of [scaleUnjustifiedHorizontalRange]: maps a touch x-coordinate on a
 * justified line back into Android StaticLayout's unjustified coordinate space before calling
 * `getOffsetForPosition` / `getBoundingBox`, keeping selection handles glued 1:1 to words.
 */
internal fun unscaleJustifiedHorizontalX(
    touchX: Float,
    unjustLineLeft: Float,
    unjustLineRight: Float,
    actualLineLeft: Float,
    actualLineRight: Float
): Float {
    val effectiveLineLeft = if (unjustLineLeft > actualLineLeft + 2.5f) unjustLineLeft else actualLineLeft
    val actualSpan = actualLineRight - effectiveLineLeft
    val unjustSpan = unjustLineRight - unjustLineLeft
    if (actualSpan <= 1f || unjustSpan <= 1f) return touchX
    if (actualSpan - unjustSpan <= 2.5f) return touchX
    val frac = ((touchX - effectiveLineLeft) / actualSpan).coerceIn(0f, 1f)
    return unjustLineLeft + frac * unjustSpan
}

internal fun DrawScope.drawHighlightsSelectionAndTts(
    layout: TextLayoutResult,
    textLength: Int,
    rawTextLength: Int,
    offsetShift: Int,
    blockIndex: Int,
    resolvedHighlights: List<ResolvedBlockHighlight>,
    activeSelection: ActiveInPlaceSelection?,
    ttsSentenceRange: IntRange?,
    ttsWordRange: IntRange?,
    ttsHighlightColor: Color,
    skipSavedHighlightFills: Boolean = false,
    isDarkCanvas: Boolean = true,
    textMeasurer: TextMeasurer? = null,
    dynamicBgCache: DynamicTextBgLayoutCache? = null,
    searchMatchRanges: List<IntRange> = emptyList(),
    searchPrimaryRange: IntRange? = null
) {
    if (textLength <= 0 || layout.lineCount <= 0) return
    val cornerRadiusPx = 4.dp.toPx()
    val padHPx = 1.5.dp.toPx()
    val padVPx = 1.dp.toPx()
    val lineStrokePx = 1.5.dp.toPx()
    val noteUnderlineColor = Color(NOTE_UNDERLINE_YELLOW_ARGB)

    // 1. Saved highlights (sorted longest-first, notes above plain highlights of equal length).
    // When skipSavedHighlightFills=true, HIGHLIGHT/UNDERLINE/STRIKE fills are already baked into
    // AnnotatedString SpanStyle(background/textDecoration) so Android's TextLine.draw() paints
    // them at 0.0px glyph-exact coordinates even on Justified + Indented + Hyphenated lines!
    // Every note highlight ALWAYS receives a fill (normalized color) + warm yellow underline.
    // Pass 1A: Draw all translucent fills & plain line decorations so overlapping fills alpha-composite.
    for (i in resolvedHighlights.indices) {
        val hl = resolvedHighlights[i]
        val s = (hl.startOffset + offsetShift).coerceIn(0, textLength)
        val e = (hl.endOffset + offsetShift).coerceIn(s, textLength)
        if (e <= s) continue
        val hasNote = isNoteHighlight(hl.entity)
        val hlResolvedArgb = resolveRenderHighlightColorArgb(hl.entity.colorArgb, hasNote, isDarkCanvas)
        val hlColor = Color(hlResolvedArgb).copy(alpha = 1f)
        val style = if (hl.entity.style == "SOLID") "HIGHLIGHT" else hl.entity.style
        when (style) {
            "NOTE" -> Unit // Pure Note-only annotation: clean warm-gold note underline only, no highlight fill
            "UNDERLINE" -> if (!skipSavedHighlightFills) {
                if (hasNote) {
                    drawPerLineRoundedHighlight(layout, s, e, hlColor.copy(alpha = resolveHighlightFillAlpha(hlResolvedArgb, 0.30f)), cornerRadiusPx, padHPx, padVPx)
                } else {
                    drawPerLineUnderlineOrStrike(layout, s, e, hlColor, isStrike = false, strokeWidthPx = lineStrokePx)
                }
            }
            "WAVY" -> {
                if (!skipSavedHighlightFills && hasNote) {
                    drawPerLineRoundedHighlight(layout, s, e, hlColor.copy(alpha = resolveHighlightFillAlpha(hlResolvedArgb, 0.30f)), cornerRadiusPx, padHPx, padVPx)
                }
                if (!hasNote) drawWavyUnderline(layout, s, e, hlColor)
            }
            "STRIKE" -> if (!skipSavedHighlightFills) {
                if (hasNote) {
                    drawPerLineRoundedHighlight(layout, s, e, hlColor.copy(alpha = resolveHighlightFillAlpha(hlResolvedArgb, 0.30f)), cornerRadiusPx, padHPx, padVPx)
                }
                drawPerLineUnderlineOrStrike(layout, s, e, hlColor, isStrike = true, strokeWidthPx = lineStrokePx)
            }
            else -> if (!skipSavedHighlightFills) {
                val fillAlpha = resolveHighlightFillAlpha(hlResolvedArgb, if (hasNote) 0.42f else 0.44f)
                drawPerLineRoundedHighlight(layout, s, e, hlColor.copy(alpha = fillAlpha), cornerRadiusPx, padHPx, padVPx)
            }
        }
    }
    // Pass 1B: Draw warm yellow note underlines strictly on top of all stacked fills.
    // When skipSavedHighlightFills=true, straight note underlines are rendered via TextLine.draw()
    // in drawWithContent (0.0px parity with baked SpanStyle fills on Android 15+ justified lines);
    // WAVY note underlines still draw here.
    for (i in resolvedHighlights.indices) {
        val hl = resolvedHighlights[i]
        if (!isNoteHighlight(hl.entity)) continue
        val s = (hl.startOffset + offsetShift).coerceIn(0, textLength)
        val e = (hl.endOffset + offsetShift).coerceIn(s, textLength)
        if (e <= s) continue
        val style = if (hl.entity.style == "SOLID") "HIGHLIGHT" else hl.entity.style
        when (style) {
            "WAVY" -> drawWavyUnderline(layout, s, e, noteUnderlineColor)
            "UNDERLINE" -> if (!skipSavedHighlightFills) {
                drawPerLineUnderlineOrStrike(layout, s, e, noteUnderlineColor, isStrike = false, strokeWidthPx = lineStrokePx)
            }
            else -> if (!skipSavedHighlightFills) {
                drawPerLineUnderlineOrStrike(layout, s, e, noteUnderlineColor, isStrike = false, strokeWidthPx = 2.2.dp.toPx())
            }
        }
    }

    // 1C. Search match highlights drawn strictly in Canvas behind text (zero AnnotatedString
    // mutation, guaranteeing 0.0px line-break / justification reflow when searching or pressing Back).
    if (searchMatchRanges.isNotEmpty()) {
        for (i in searchMatchRanges.indices) {
            val r = searchMatchRanges[i]
            val s = (r.first + offsetShift).coerceIn(0, textLength)
            val e = (r.last + 1 + offsetShift).coerceIn(s, textLength)
            if (e <= s) continue
            val isActive = searchPrimaryRange != null &&
                r.first <= searchPrimaryRange.last &&
                r.last >= searchPrimaryRange.first
            val bgColor = if (isActive) SEARCH_MATCH_ACTIVE_GOLD else SEARCH_MATCH_SECONDARY_GOLD
            drawPerLineRoundedHighlight(layout, s, e, bgColor, cornerRadiusPx, padHPx, padVPx)
        }
    }

    // 2. Active TTS sentence background (TextLine.draw() overlay for 0.0px justified parity)
    if (ttsSentenceRange != null && !ttsSentenceRange.isEmpty()) {
        val ts = (ttsSentenceRange.first + offsetShift).coerceIn(0, textLength)
        val te = (ttsSentenceRange.last + 1 + offsetShift).coerceIn(ts, textLength)
        if (te > ts) {
            val ttsSentLayout = if (textMeasurer != null && dynamicBgCache != null) {
                dynamicBgCache.resolveTtsSentence(layout, ts, te, ttsHighlightColor, textMeasurer)
            } else null
            if (ttsSentLayout != null) {
                drawText(textLayoutResult = ttsSentLayout)
            } else {
                drawPerLineRoundedHighlight(layout, ts, te, ttsHighlightColor, cornerRadiusPx, padHPx, padVPx)
            }
        }
    }

    // 3. Active TTS spoken word background (TextLine.draw() overlay for 0.0px justified parity)
    if (ttsWordRange != null && !ttsWordRange.isEmpty()) {
        val ws = (ttsWordRange.first + offsetShift).coerceIn(0, textLength)
        val we = (ttsWordRange.last + 1 + offsetShift).coerceIn(ws, textLength)
        if (we > ws) {
            val ttsWordLayout = if (textMeasurer != null && dynamicBgCache != null) {
                dynamicBgCache.resolveTtsWord(layout, ws, we, TTS_WORD_ACTIVE_TEAL, textMeasurer)
            } else null
            if (ttsWordLayout != null) {
                drawText(textLayoutResult = ttsWordLayout)
            } else {
                drawPerLineRoundedHighlight(layout, ws, we, TTS_WORD_ACTIVE_TEAL, cornerRadiusPx, padHPx, padVPx)
            }
        }
    }

    // 4. Active selection (TextLine.draw() overlay on top of saved highlights & TTS)
    val sel = activeSelection?.takeIf { blockIndex in it.blockIndex..it.endBlockIndex } ?: return
    val rawS = if (blockIndex == sel.blockIndex) sel.startOffset else 0
    val rawE = if (blockIndex == sel.endBlockIndex) sel.endBlockOffset else rawTextLength
    val s = (rawS + offsetShift).coerceIn(0, textLength)
    val e = (rawE + offsetShift).coerceIn(s, textLength)
    if (e <= s) return
    val selColor = Color(sel.colorArgb)
    val selStyle = if (sel.style == "SOLID") "HIGHLIGHT" else sel.style
    val selFillAlpha = when (selStyle) {
        "UNDERLINE" -> 0.16f
        "WAVY" -> 0.14f
        "STRIKE" -> 0.16f
        else -> 0.78f
    }
    val selBgLayout = if (textMeasurer != null && dynamicBgCache != null) {
        dynamicBgCache.resolveSelection(
            baseLayout = layout,
            start = s,
            end = e,
            bgColor = selColor.copy(alpha = selFillAlpha),
            textMeasurer = textMeasurer
        )
    } else null
    if (selBgLayout != null) {
        drawText(textLayoutResult = selBgLayout)
    } else {
        drawPerLineRoundedHighlight(layout, s, e, selColor.copy(alpha = selFillAlpha), cornerRadiusPx, padHPx, padVPx)
    }
    when (selStyle) {
        "UNDERLINE" -> drawPerLineUnderlineOrStrike(layout, s, e, selColor, isStrike = false, strokeWidthPx = 2.dp.toPx())
        "WAVY" -> drawWavyUnderline(layout, s, e, selColor)
        "STRIKE" -> drawPerLineUnderlineOrStrike(layout, s, e, selColor, isStrike = true, strokeWidthPx = 2.dp.toPx())
        else -> Unit
    }
}

internal fun DrawScope.drawPerLineRoundedHighlight(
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
        val visibleEndExcl = layout.getLineEnd(line, visibleEnd = true).coerceIn(lineStart, len)
        val rawEndExcl = layout.getLineEnd(line, visibleEnd = false).coerceIn(lineStart, len)
        val effectiveEndExcl = if (visibleEndExcl > lineStart) visibleEndExcl else rawEndExcl
        val lineEnd = (effectiveEndExcl - 1).coerceIn(lineStart, len - 1)
        val segStart = if (line == sLine) s else lineStart
        val segEnd = if (line == eLine) e else lineEnd
        if (segEnd < segStart) continue
        val (segLeft, segRight) = measureLineSegmentHorizontalBounds(layout, segStart, segEnd, len) ?: continue
        val minX = segLeft - padHPx
        val maxX = segRight + padHPx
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

internal fun DrawScope.drawPerLineUnderlineOrStrike(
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
        val visibleEndExcl = layout.getLineEnd(line, visibleEnd = true).coerceIn(lineStart, len)
        val rawEndExcl = layout.getLineEnd(line, visibleEnd = false).coerceIn(lineStart, len)
        val effectiveEndExcl = if (visibleEndExcl > lineStart) visibleEndExcl else rawEndExcl
        val lineEnd = (effectiveEndExcl - 1).coerceIn(lineStart, len - 1)
        val segStart = if (line == sLine) s else lineStart
        val segEnd = if (line == eLine) e else lineEnd
        if (segEnd < segStart) continue
        val (minX, maxX) = measureLineSegmentHorizontalBounds(layout, segStart, segEnd, len) ?: continue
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

internal fun DrawScope.drawWavyUnderline(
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
        val (startX, endX) = measureLineSegmentHorizontalBounds(layout, lineStartOff, lineEndOff, layout.layoutInput.text.length) ?: continue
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

/**
 * Computes pixel-exact horizontal bounds `(minX, maxX)` for a single-line range `segStart..segEndInclusive`
 * using Android's native `StaticLayout.getSelectionPath` via `TextLayoutResult.getPathForRange`, eliminating
 * the 2-3 character drift that `getBoundingBox` can exhibit on justified, indented, or mixed-style lines.
 */
internal fun measureLineSegmentHorizontalBounds(
    layout: TextLayoutResult,
    segStart: Int,
    segEndInclusive: Int,
    textLength: Int
): Pair<Float, Float>? {
    if (textLength <= 0 || segStart < 0 || segEndInclusive < segStart) return null
    val s = segStart.coerceIn(0, textLength - 1)
    val eExcl = (segEndInclusive + 1).coerceIn(s + 1, textLength)
    val line = layout.getLineForOffset(s)
    val lineTop = layout.getLineTop(line)
    val lineBottom = layout.getLineBottom(line)
    // On Android StaticLayout, getPathForRange(s, eExcl) when eExcl == getLineStart(line + 1)
    // includes a vertex at x=0 on line+1, collapsing pathBounds.left to 0 (highlighting the
    // entire first line!). Guard both by checking line crossing and verifying vertical bounds.
    val crossesNextLine = eExcl < textLength && layout.getLineForOffset(eExcl) != line
    var rawLeft = Float.NaN
    var rawRight = Float.NaN
    var usedPath = false
    if (!crossesNextLine) {
        val pathBounds = runCatching { layout.getPathForRange(s, eExcl).getBounds() }.getOrNull()
        if (pathBounds != null &&
            !pathBounds.isEmpty &&
            pathBounds.right > pathBounds.left + 0.5f &&
            pathBounds.top >= lineTop - 2f &&
            pathBounds.bottom <= lineBottom + 2f
        ) {
            rawLeft = pathBounds.left
            rawRight = pathBounds.right
            usedPath = true
        }
    } else if (eExcl - 1 > s) {
        val prefixBounds = runCatching { layout.getPathForRange(s, eExcl - 1).getBounds() }.getOrNull()
        val lastBox = runCatching { layout.getBoundingBox(eExcl - 1) }.getOrNull()
        if (prefixBounds != null &&
            !prefixBounds.isEmpty &&
            prefixBounds.top >= lineTop - 2f &&
            prefixBounds.bottom <= lineBottom + 2f &&
            lastBox != null
        ) {
            val left = minOf(prefixBounds.left, lastBox.left)
            val right = maxOf(prefixBounds.right, lastBox.right)
            if (right > left + 0.5f) {
                rawLeft = left
                rawRight = right
            }
        }
    }
    if (rawLeft.isNaN() || rawRight.isNaN() || rawRight <= rawLeft) {
        val sBox = runCatching { layout.getBoundingBox(s) }.getOrNull() ?: return null
        val eBox = runCatching { layout.getBoundingBox(eExcl - 1) }.getOrNull() ?: return null
        rawLeft = minOf(sBox.left, eBox.left)
        rawRight = maxOf(sBox.right, eBox.right)
        if (rawRight <= rawLeft) return null
    }
    // Correct unjustified StaticLayout getPathForRange/getBoundingBox coordinates on justified lines
    // so multi-line segments never stop 1-2 words short of the right margin.
    val lineStart = layout.getLineStart(line).coerceIn(0, textLength - 1)
    val visEndExcl = layout.getLineEnd(line, visibleEnd = true).coerceIn(lineStart, textLength)
    val rawEndExcl = layout.getLineEnd(line, visibleEnd = false).coerceIn(lineStart, textLength)
    val textStr = layout.layoutInput.text.text
    val endsWithNewline = rawEndExcl in 1..textStr.length && textStr[rawEndExcl - 1] == '\n'
    if (!isLineJustificationCandidate(layout.layoutInput.style.textAlign, line, layout.lineCount, endsWithNewline)) {
        return rawLeft to rawRight
    }
    val lastVis = ((if (visEndExcl > lineStart) visEndExcl else rawEndExcl) - 1).coerceIn(lineStart, textLength - 1)
    val actualLineLeft = layout.getLineLeft(line)
    val actualLineRight = layout.getLineRight(line)
    var unjustLeft = Float.NaN
    var unjustRight = Float.NaN
    if (usedPath) {
        val fullEndExcl = (lastVis + 1).coerceIn(lineStart + 1, textLength)
        val fullCrosses = fullEndExcl < textLength && layout.getLineForOffset(fullEndExcl) != line
        if (!fullCrosses) {
            val fullPath = runCatching { layout.getPathForRange(lineStart, fullEndExcl).getBounds() }.getOrNull()
            if (fullPath != null && !fullPath.isEmpty && fullPath.top >= lineTop - 2f && fullPath.bottom <= lineBottom + 2f) {
                unjustLeft = fullPath.left
                unjustRight = fullPath.right
            }
        }
    }
    if (unjustLeft.isNaN() || unjustRight.isNaN()) {
        val lsBox = runCatching { layout.getBoundingBox(lineStart) }.getOrNull()
        val leBox = runCatching { layout.getBoundingBox(lastVis) }.getOrNull()
        if (lsBox != null && leBox != null) {
            unjustLeft = minOf(lsBox.left, leBox.left)
            unjustRight = maxOf(lsBox.right, leBox.right)
        }
    }
    if (!unjustLeft.isNaN() && !unjustRight.isNaN()) {
        val (scaledL, scaledR) = scaleUnjustifiedHorizontalRange(
            segLeft = rawLeft,
            segRight = rawRight,
            unjustLineLeft = unjustLeft,
            unjustLineRight = unjustRight,
            actualLineLeft = actualLineLeft,
            actualLineRight = actualLineRight,
            isAtLineStart = s <= lineStart,
            isAtLineEnd = (eExcl - 1) >= lastVis
        )
        if (scaledR > scaledL) return scaledL to scaledR
    }
    return rawLeft to rawRight
}

internal fun distanceToRect(point: Offset, rect: Rect): Float {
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

internal fun findClosestLinkHit(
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

internal fun adaptCssColorForCanvas(colorArgb: Int, canvasTextColor: Color): Color {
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

internal fun isWordPunctuation(c: Char): Boolean =
    c in ".,!?;:\"'()[]{}“”‘’—–…<>«»`~"

internal fun findWordBoundsAt(text: String, index: Int): Pair<Int, Int> {
    if (text.isEmpty()) return 0 to 0
    var safe = index.coerceIn(0, text.lastIndex)
    // If touch landed on whitespace (e.g. trailing space at the end of a wrapped line),
    // snap to the adjacent word on the left first (never straddle two words across the space).
    if (text[safe].isWhitespace()) {
        var left = safe - 1
        while (left >= 0 && text[left].isWhitespace() && text[left] != '\n') left--
        if (left >= 0 && !text[left].isWhitespace()) {
            safe = left
        } else {
            var right = safe + 1
            while (right < text.length && text[right].isWhitespace()) right++
            if (right < text.length) safe = right
        }
    }
    var s = safe
    var e = safe + 1
    while (s > 0 && !text[s - 1].isWhitespace()) s--
    while (e < text.length && !text[e].isWhitespace()) e++
    while (s < e - 1 && isWordPunctuation(text[s])) s++
    while (e > s + 1 && isWordPunctuation(text[e - 1])) e--
    return s to e.coerceAtLeast(s + 1).coerceAtMost(text.length)
}

internal fun buildParagraphAnnotatedString(
    block: EpubBlock.Paragraph,
    indentPrefix: String,
    canvasTextColor: Color = Color.White,
    fontRegistry: ReaderFontRegistry = ReaderFontRegistry.DEFAULT,
    fallbackFont: FontFamily = FontFamily.Serif,
    searchHighlightQuery: String? = null,
    searchCaseSensitive: Boolean = false,
    searchWholeWord: Boolean = false,
    searchPrimaryRange: IntRange? = null,
    skipInlineDropCap: Boolean = false,
    resolvedHighlights: List<ResolvedBlockHighlight> = emptyList()
): AnnotatedString {
    val offsetShift = indentPrefix.length
    val transformedBody = applyLengthSafeTextTransform(block.text, block.textTransform)
    val fullText = indentPrefix + transformedBody
    return buildAnnotatedString {
        append(fullText)
        if (!skipInlineDropCap && block.isDropCap && transformedBody.isNotEmpty()) {
            val firstLetterIdx = transformedBody.indexOfFirst { it.isLetterOrDigit() }
            if (firstLetterIdx in 0..2) {
                val dcStart = offsetShift + firstLetterIdx
                val dcEnd = (dcStart + 1).coerceAtMost(fullText.length)
                val dcColor = ReaderPublisherColorAdapter.resolveTextColor(
                    block.dropCapColorArgb, block.dropCapDarkColorArgb, canvasTextColor
                ) ?: Color.Unspecified
                addStyle(
                    SpanStyle(
                        fontSize = TextUnit(2.15f, TextUnitType.Em),
                        fontWeight = FontWeight.Bold,
                        color = dcColor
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

        // Bake saved highlights directly into SpanStyle(background/textDecoration) so Android's
        // native TextLine.draw() paints them at 0.0px glyph-exact bounds on justified, indented,
        // hyphenated, and mixed-style lines with zero horizontal drift.
        // Notes always receive a normalized translucent fill here; their warm yellow underline
        // is drawn in drawBehind so it is always yellow regardless of text color or style.
        val isDarkCanvas = ReaderPublisherColorAdapter.isDarkCanvas(canvasTextColor)
        val fillLayers = ArrayList<HighlightFillLayer>(resolvedHighlights.size)
        for (i in resolvedHighlights.indices) {
            val hl = resolvedHighlights[i]
            val s = (hl.startOffset + offsetShift).coerceIn(0, fullText.length)
            val e = (hl.endOffset + offsetShift).coerceIn(s, fullText.length)
            if (e <= s) continue
            val hasNote = isNoteHighlight(hl.entity)
            val resolvedArgb = resolveRenderHighlightColorArgb(hl.entity.colorArgb, hasNote, isDarkCanvas)
            val style = if (hl.entity.style == "SOLID") "HIGHLIGHT" else hl.entity.style
            when (style) {
                "UNDERLINE" -> if (hasNote) {
                    fillLayers.add(HighlightFillLayer(s, e, resolvedArgb, resolveHighlightFillAlpha(resolvedArgb, 0.30f)))
                } else {
                    addStyle(
                        SpanStyle(textDecoration = TextDecoration.Underline),
                        start = s,
                        end = e
                    )
                }
                "STRIKE" -> {
                    if (hasNote) {
                        fillLayers.add(HighlightFillLayer(s, e, resolvedArgb, resolveHighlightFillAlpha(resolvedArgb, 0.30f)))
                    }
                    addStyle(
                        SpanStyle(textDecoration = TextDecoration.LineThrough),
                        start = s,
                        end = e
                    )
                }
                "NOTE" -> Unit // Pure Note-only annotation: warm-gold underline only, no background fill
                "WAVY" -> if (hasNote) {
                    fillLayers.add(HighlightFillLayer(s, e, resolvedArgb, resolveHighlightFillAlpha(resolvedArgb, 0.30f)))
                }
                else -> {
                    val fillAlpha = resolveHighlightFillAlpha(resolvedArgb, if (hasNote) 0.42f else 0.44f)
                    fillLayers.add(HighlightFillLayer(s, e, resolvedArgb, fillAlpha))
                }
            }
        }
        // Emit alpha-composited disjoint background spans so overlapping highlights brighten naturally.
        val compositedFills = buildCompositedHighlightSegments(fillLayers, fullText.length)
        for (i in compositedFills.indices) {
            val seg = compositedFills[i]
            addStyle(
                SpanStyle(background = Color(seg.colorArgb)),
                start = seg.start,
                end = seg.end
            )
        }
    }
}


/**
 * Builds a metric-identical `(underlineAnnotated, glyphMaskAnnotated)` pair for rendering warm
 * yellow note underlines directly through Android's `TextLine.draw()` (matching baked
 * `SpanStyle(background)` fills at 0.0px even on justified + indented + hyphenated Android 15+
 * lines). Returns null when the paragraph has no non-WAVY note highlights.
 */
internal fun buildNoteUnderlineOverlayPair(
    baseAnnotated: AnnotatedString,
    resolvedHighlights: List<ResolvedBlockHighlight>,
    offsetShift: Int
): Pair<AnnotatedString, AnnotatedString>? {
    if (baseAnnotated.isEmpty() || resolvedHighlights.isEmpty()) return null
    val len = baseAnnotated.length
    val noteRanges = ArrayList<IntRange>(2)
    for (i in resolvedHighlights.indices) {
        val hl = resolvedHighlights[i]
        if (!isNoteHighlight(hl.entity)) continue
        val style = if (hl.entity.style == "SOLID") "HIGHLIGHT" else hl.entity.style
        if (style == "WAVY") continue
        val s = (hl.startOffset + offsetShift).coerceIn(0, len)
        val e = (hl.endOffset + offsetShift).coerceIn(s, len)
        if (e > s) noteRanges.add(s until e)
    }
    if (noteRanges.isEmpty()) return null

    fun buildOverlay(isUnderlinePass: Boolean): AnnotatedString = buildAnnotatedString {
        append(baseAnnotated.text)
        baseAnnotated.paragraphStyles.forEach { p ->
            addStyle(p.item, p.start.coerceIn(0, len), p.end.coerceIn(0, len))
        }
        // Preserve every metric-affecting span property so line wrapping, justification,
        // hyphenation, and glyph x-positions are bit-for-bit identical to the main Text.
        baseAnnotated.spanStyles.forEach { sp ->
            val st = sp.item
            val hasMetrics = st.fontSize != TextUnit.Unspecified ||
                st.fontWeight != null ||
                st.fontStyle != null ||
                st.fontSynthesis != null ||
                st.fontFamily != null ||
                st.fontFeatureSettings != null ||
                st.letterSpacing != TextUnit.Unspecified ||
                st.baselineShift != null ||
                st.textGeometricTransform != null ||
                st.localeList != null
            if (hasMetrics) {
                addStyle(
                    SpanStyle(
                        fontSize = st.fontSize,
                        fontWeight = st.fontWeight,
                        fontStyle = st.fontStyle,
                        fontSynthesis = st.fontSynthesis,
                        fontFamily = st.fontFamily,
                        fontFeatureSettings = st.fontFeatureSettings,
                        letterSpacing = st.letterSpacing,
                        baselineShift = st.baselineShift,
                        textGeometricTransform = st.textGeometricTransform,
                        localeList = st.localeList
                    ),
                    sp.start.coerceIn(0, len),
                    sp.end.coerceIn(0, len)
                )
            }
        }
        addStyle(SpanStyle(color = Color.Transparent), 0, len)
        val noteStyle = if (isUnderlinePass) {
            SpanStyle(
                color = Color(NOTE_UNDERLINE_YELLOW_ARGB),
                textDecoration = TextDecoration.Underline
            )
        } else {
            SpanStyle(
                color = Color.Black,
                textDecoration = TextDecoration.None
            )
        }
        for (i in noteRanges.indices) {
            val r = noteRanges[i]
            addStyle(noteStyle, r.first, r.last + 1)
        }
    }

    return buildOverlay(isUnderlinePass = true) to buildOverlay(isUnderlinePass = false)
}
