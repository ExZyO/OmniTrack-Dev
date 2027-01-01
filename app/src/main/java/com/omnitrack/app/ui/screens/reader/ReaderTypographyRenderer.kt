package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubEmbeddedFont
import com.omnitrack.app.data.reader.EpubTableCell
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Multi-weight embedded `@font-face` registry for the Native EPUB Reader.
 * Groups regular, bold, italic, and bold-italic font files into true Compose [FontFamily]
 * objects and maps CSS `font-family` names (including generic families) to them.
 */
@Immutable
class ReaderFontRegistry(
    val primaryBodyFont: FontFamily,
    private val familiesByNormName: Map<String, FontFamily>,
    private val userOverrodeBodyFont: Boolean,
    /** Normalized names that came from the book's own `@font-face`, not the custom-font folder. */
    private val embeddedNormNames: Set<String> = emptySet()
) {
    fun resolveFont(cssFamily: String?, fallback: FontFamily = primaryBodyFont): FontFamily {
        if (cssFamily.isNullOrBlank()) return fallback
        // CSS stacks ("Georgia, serif") may arrive unsplit from callers; try each
        // family in order so a generic later in the stack still resolves.
        val candidates = cssFamily.split(',')
            .map { it.trim().trim('"', '\'').lowercase() }
            .filter { it.isNotEmpty() && it !in setOf("inherit", "initial", "unset") }
        if (candidates.isEmpty()) return fallback
        fun isMonoSemantic(clean: String) = "mono" in clean || "courier" in clean ||
            "consolas" in clean || "menlo" in clean || "fira code" in clean
        // User-selected font always wins over publisher CSS, except monospace
        // semantic fonts still apply to code/terminal spans.
        if (userOverrodeBodyFont) {
            return if (candidates.any(::isMonoSemantic)) FontFamily.Monospace else fallback
        }
        for (clean in candidates) {
            resolveSingleFamily(clean, ::isMonoSemantic)?.let { return it }
        }
        return fallback
    }

    private fun resolveSingleFamily(clean: String, isMonoSemantic: (String) -> Boolean): FontFamily? {
        // Book @font-face exact match first, so a family whose name merely contains
        // "script"/"mono" is never remapped to Cursive/Monospace.
        if (clean in embeddedNormNames) familiesByNormName[clean]?.let { return it }
        // Generic CSS families before custom-folder exact matches, so a custom file
        // literally named serif.ttf/sans-serif.ttf/monospace.ttf cannot hijack them.
        when (clean) {
            "serif", "ui-serif" -> return FontFamily.Serif
            "sans-serif", "ui-sans-serif", "system-ui" -> return FontFamily.SansSerif
            "monospace", "ui-monospace" -> return FontFamily.Monospace
            "cursive" -> return FontFamily.Cursive
            "fantasy" -> return FontFamily.Serif
        }
        // Custom-folder exact match (CSS naming a custom family explicitly).
        familiesByNormName[clean]?.let { return it }
        if (isMonoSemantic(clean)) return FontFamily.Monospace
        // Partial match only against the book's own @font-face families (CSS names often
        // carry weight/style suffixes). Custom-folder fonts must never leak into
        // publisher rendering unless explicitly selected/named.
        familiesByNormName.entries
            .firstOrNull { (k, _) -> k in embeddedNormNames && (k in clean || clean in k) }
            ?.let { return it.value }
        // Well-known named families map to their generic class; anything else (including
        // "script"/"handwriting" names with no @font-face) returns null so the next
        // family in the CSS stack is tried, else the body-font fallback — never
        // Android's comic-style Cursive.
        return when {
            "sans" in clean || "helvetica" in clean || "arial" in clean || "roboto" in clean || "inter" in clean || "verdana" in clean ->
                FontFamily.SansSerif
            "serif" in clean || "georgia" in clean || "garamond" in clean || "palatino" in clean || "times" in clean || "cambria" in clean ->
                FontFamily.Serif
            else -> null
        }
    }

    companion object {
        val DEFAULT = ReaderFontRegistry(
            primaryBodyFont = FontFamily.Serif,
            familiesByNormName = emptyMap(),
            userOverrodeBodyFont = false
        )

        fun build(
            embeddedFonts: List<EpubEmbeddedFont>,
            overrideFontName: String?,
            useEmbeddedFonts: Boolean = true,
            customFonts: List<EpubEmbeddedFont> = emptyList()
        ): ReaderFontRegistry {
            val map = LinkedHashMap<String, FontFamily>()
            val embeddedNormNames = HashSet<String>()
            // Tag each source with its origin so embeddedNormNames is populated at the
            // exact point an embedded font loads into the map — identical normalization,
            // and a failed embedded load can never claim a same-named custom font.
            val combinedSources = buildList {
                if (useEmbeddedFonts) embeddedFonts.forEach { add(it to true) }
                customFonts.forEach { add(it to false) }
            }
            if (combinedSources.isNotEmpty()) {
                val grouped = combinedSources
                    .filter { (src, _) -> File(src.filePath).let { f -> f.exists() && f.length() > 128L } }
                    .groupBy { (src, _) -> src.familyName.trim().lowercase() }
                for ((normName, variants) in grouped) {
                    val fonts = ArrayList<Font>(variants.size)
                    val seenSlots = HashSet<Pair<FontWeight, FontStyle>>()
                    var embeddedLoaded = false
                    for ((v, isEmbedded) in variants) {
                        val w = if (v.isBold) FontWeight.Bold else FontWeight.Normal
                        val s = if (v.isItalic) FontStyle.Italic else FontStyle.Normal
                        if (seenSlots.add(w to s)) {
                            runCatching { Font(File(v.filePath), weight = w, style = s) }
                                .getOrNull()
                                ?.let {
                                    fonts.add(it)
                                    if (isEmbedded) embeddedLoaded = true
                                }
                        }
                    }
                    if (fonts.isNotEmpty()) {
                        map[normName] = FontFamily(fonts)
                        if (embeddedLoaded) embeddedNormNames.add(normName)
                    }
                }
            }
            val override = overrideFontName ?: "EPUB_DEFAULT"
            val (primary, isOverridden) = when (override) {
                "SERIF" -> FontFamily.Serif to true
                "SANS" -> FontFamily.SansSerif to true
                "MONOSPACE" -> FontFamily.Monospace to true
                else -> {
                    val exact = map[override.lowercase()]
                    if (exact != null && override != "EPUB_DEFAULT") {
                        // Explicitly selected custom/embedded family.
                        exact to true
                    } else {
                        // Publisher default: only the book's own embedded font may become
                        // the body font. A custom-folder font must never be picked just
                        // because it is first in the map — fontless EPUBs were rendering
                        // in whatever comic font sat first in the custom fonts folder.
                        selectPublisherPrimaryFont(map, embeddedNormNames) to false
                    }
                }
            }
            return ReaderFontRegistry(
                primaryBodyFont = primary,
                familiesByNormName = map,
                userOverrodeBodyFont = isOverridden,
                embeddedNormNames = embeddedNormNames
            )
        }
    }
}

/**
 * Publisher-default body font: the book's first embedded `@font-face` family, or
 * [FontFamily.Serif] when the book embeds none. Custom-folder families are ignored
 * here — they apply only when the user explicitly selects one.
 */
internal fun selectPublisherPrimaryFont(
    familiesByNormName: Map<String, FontFamily>,
    embeddedNormNames: Set<String>
): FontFamily =
    familiesByNormName.entries.firstOrNull { (k, _) -> k in embeddedNormNames }?.value
        ?: FontFamily.Serif

/**
 * Theme-aware WCAG contrast adaptation for publisher CSS colors (text, borders, callout surfaces).
 * Honors `@media (prefers-color-scheme: dark)` overrides when active on dark/OLED/cinematic themes,
 * and smoothly boosts luminance or darkens colors that would otherwise vanish against the canvas.
 */
internal object ReaderPublisherColorAdapter {
    fun isDarkCanvas(canvasTextColor: Color): Boolean {
        val textLum = 0.299f * canvasTextColor.red + 0.587f * canvasTextColor.green + 0.114f * canvasTextColor.blue
        return textLum > 0.5f
    }

    fun resolveTextColor(
        lightArgb: Int?,
        darkArgb: Int?,
        canvasTextColor: Color
    ): Color? {
        val dark = isDarkCanvas(canvasTextColor)
        val raw = (if (dark) darkArgb ?: lightArgb else lightArgb) ?: return null
        val c = Color(raw)
        val lum = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
        val sat = max(c.red, max(c.green, c.blue)) - min(c.red, min(c.green, c.blue))
        return if (dark) {
            // Near-black neutral publisher ink (e.g. #0f172a, #111827, #1e293b) on a light paper theme
            // should become crisp primary theme text on dark/OLED/cinematic canvases, not muddy grey.
            if (darkArgb == null && lum < 0.16f && sat < 0.14f) {
                null
            } else if (lum < 0.42f) {
                val boost = (0.64f - lum).coerceIn(0.20f, 0.58f)
                Color(
                    red = (c.red + (1f - c.red) * boost).coerceIn(0f, 1f),
                    green = (c.green + (1f - c.green) * boost).coerceIn(0f, 1f),
                    blue = (c.blue + (1f - c.blue) * boost).coerceIn(0f, 1f),
                    alpha = c.alpha
                )
            } else {
                c
            }
        } else {
            if (lum > 0.86f && sat < 0.10f) {
                null
            } else if (lum > 0.72f) {
                val scale = (0.42f / lum.coerceAtLeast(0.01f)).coerceIn(0.35f, 0.75f)
                Color(
                    red = (c.red * scale).coerceIn(0f, 1f),
                    green = (c.green * scale).coerceIn(0f, 1f),
                    blue = (c.blue * scale).coerceIn(0f, 1f),
                    alpha = c.alpha
                )
            } else {
                c
            }
        }
    }

    fun resolveSurfaceColor(
        lightArgb: Int?,
        darkArgb: Int?,
        canvasTextColor: Color
    ): Color {
        val dark = isDarkCanvas(canvasTextColor)
        val raw = (if (dark) darkArgb ?: lightArgb else lightArgb) ?: return Color.Transparent
        val c = Color(raw)
        val lum = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
        val sat = max(c.red, max(c.green, c.blue)) - min(c.red, min(c.green, c.blue))
        return when {
            // Neutralize publisher dark slate-blue surfaces (e.g. #1e293b) on dark/OLED/cinematic themes
            dark && darkArgb != null && lum < 0.35f && sat < 0.22f -> Color.White.copy(alpha = 0.06f)
            dark && darkArgb != null && lum < 0.35f -> c.copy(alpha = c.alpha.coerceAtMost(0.45f))
            dark && lum > 0.62f && sat < 0.15f -> Color.White.copy(alpha = 0.06f)
            dark && lum > 0.50f -> c.copy(alpha = 0.14f)
            dark -> c.copy(alpha = c.alpha.coerceAtMost(0.32f))
            !dark && lum < 0.28f && sat < 0.15f -> Color.Black.copy(alpha = 0.06f)
            !dark -> c.copy(alpha = c.alpha.coerceAtMost(0.28f))
            else -> c.copy(alpha = 0.12f)
        }
    }

    fun resolveBorderColor(
        lightArgb: Int?,
        darkArgb: Int?,
        canvasTextColor: Color,
        fallback: Color = Color(0xFF666666)
    ): Color {
        val dark = isDarkCanvas(canvasTextColor)
        val raw = (if (dark) darkArgb ?: lightArgb else lightArgb) ?: return fallback
        val c = Color(raw)
        val lum = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
        return if (dark && lum < 0.42f) {
            val lift = (0.58f - lum).coerceIn(0.18f, 0.42f)
            Color(
                red = (c.red + (1f - c.red) * lift).coerceIn(0f, 1f),
                green = (c.green + (1f - c.green) * lift).coerceIn(0f, 1f),
                blue = (c.blue + (1f - c.blue) * lift).coerceIn(0f, 1f),
                alpha = 0.82f
            )
        } else if (!dark && lum > 0.85f) {
            Color(
                red = (c.red * 0.7f).coerceIn(0f, 1f),
                green = (c.green * 0.7f).coerceIn(0f, 1f),
                blue = (c.blue * 0.7f).coerceIn(0f, 1f),
                alpha = 0.72f
            )
        } else {
            c.copy(alpha = 0.82f)
        }
    }
}

/**
 * Applies CSS `text-transform` (`uppercase`, `lowercase`, `capitalize`) strictly when it preserves
 * exact UTF-16 character length so saved highlight, bookmark, search, and TTS offsets never drift.
 */
internal fun applyLengthSafeTextTransform(text: String, transform: String?): String {
    if (text.isEmpty() || transform.isNullOrBlank() || transform == "none") return text
    val out = when (transform.lowercase()) {
        "uppercase" -> text.uppercase()
        "lowercase" -> text.lowercase()
        "capitalize" -> buildString(text.length) {
            var capNext = true
            for (ch in text) {
                if (ch.isLetter()) {
                    append(if (capNext) ch.uppercaseChar() else ch)
                    capNext = false
                } else {
                    append(ch)
                    if (ch.isWhitespace() || ch == '-' || ch == '—' || ch == '(' || ch == '"' || ch == '“') {
                        capNext = true
                    }
                }
            }
        }
        else -> return text
    }
    return if (out.length == text.length) out else text
}

/**
 * Draws per-side publisher borders (`solid`, `dashed`, `dotted`, `double`) with optional rounded corners.
 */
internal fun Modifier.drawPublisherBorders(
    topDp: Float,
    bottomDp: Float,
    leftDp: Float,
    rightDp: Float,
    borderStyle: String,
    borderColor: Color,
    cornerRadiusDp: Float
): Modifier = this.drawBehind {
    val hasTop = topDp > 0.05f
    val hasBottom = bottomDp > 0.05f
    val hasLeft = leftDp > 0.05f
    val hasRight = rightDp > 0.05f
    if (!hasTop && !hasBottom && !hasLeft && !hasRight) return@drawBehind

    val effect = when (borderStyle.lowercase()) {
        "dashed" -> PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
        "dotted" -> PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()), 0f)
        else -> null
    }
    val allFourUniform = hasTop && hasBottom && hasLeft && hasRight &&
        kotlin.math.abs(topDp - leftDp) < 0.3f && kotlin.math.abs(topDp - bottomDp) < 0.3f
    if (allFourUniform) {
        val strokePx = topDp.coerceIn(0.8f, 4f).dp.toPx()
        val r = cornerRadiusDp.coerceAtLeast(0f).dp.toPx()
        drawRoundRect(
            color = borderColor,
            topLeft = Offset(strokePx * 0.5f, strokePx * 0.5f),
            size = Size((size.width - strokePx).coerceAtLeast(0f), (size.height - strokePx).coerceAtLeast(0f)),
            cornerRadius = CornerRadius(r, r),
            style = Stroke(width = strokePx, pathEffect = effect)
        )
        if (borderStyle.equals("double", ignoreCase = true)) {
            val inset = strokePx + 2.5.dp.toPx()
            drawRoundRect(
                color = borderColor.copy(alpha = borderColor.alpha * 0.85f),
                topLeft = Offset(inset, inset),
                size = Size((size.width - inset * 2f).coerceAtLeast(0f), (size.height - inset * 2f).coerceAtLeast(0f)),
                cornerRadius = CornerRadius((r - 2.dp.toPx()).coerceAtLeast(0f), (r - 2.dp.toPx()).coerceAtLeast(0f)),
                style = Stroke(width = (strokePx * 0.8f).coerceAtLeast(1f))
            )
        }
        return@drawBehind
    }

    if (hasLeft) {
        val w = leftDp.coerceIn(1f, 5f).dp.toPx()
        drawLine(borderColor, Offset(w * 0.5f, 0f), Offset(w * 0.5f, size.height), strokeWidth = w, pathEffect = effect)
    }
    if (hasRight) {
        val w = rightDp.coerceIn(1f, 5f).dp.toPx()
        drawLine(borderColor, Offset(size.width - w * 0.5f, 0f), Offset(size.width - w * 0.5f, size.height), strokeWidth = w, pathEffect = effect)
    }
    if (hasTop) {
        val w = topDp.coerceIn(0.8f, 4f).dp.toPx()
        drawLine(borderColor, Offset(0f, w * 0.5f), Offset(size.width, w * 0.5f), strokeWidth = w, pathEffect = effect)
    }
    if (hasBottom) {
        val w = bottomDp.coerceIn(0.8f, 4f).dp.toPx()
        drawLine(borderColor, Offset(0f, size.height - w * 0.5f), Offset(size.width, size.height - w * 0.5f), strokeWidth = w, pathEffect = effect)
    }
}

/**
 * Publication-grade native table renderer with header shading, `colSpan` weights,
 * rich inline spans, captions, and automatic horizontal scrolling for wide 5+ column tables.
 */
@Composable
internal fun ReaderRichTableBlock(
    block: EpubBlock.Table,
    settings: ReaderThemeSettings,
    canvasTextColor: Color,
    fontRegistry: ReaderFontRegistry
) {
    val isDark = ReaderPublisherColorAdapter.isDarkCanvas(canvasTextColor)
    val borderColor = if (isDark) Color.White.copy(alpha = 0.26f) else Color.Black.copy(alpha = 0.22f)
    val headerBg = if (isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.06f)
    val zebraBg = if (isDark) Color.White.copy(alpha = 0.03f) else Color.Black.copy(alpha = 0.025f)

    val richRows: List<List<EpubTableCell>> = if (block.richRows.isNotEmpty()) {
        block.richRows
    } else {
        block.rows.mapIndexed { rIdx, r ->
            r.map { cellText -> EpubTableCell(text = cellText, isHeader = rIdx == 0) }
        }
    }
    val maxCols = richRows.maxOfOrNull { row -> row.sumOf { it.colSpan } } ?: 1
    val needsHorizontalScroll = maxCols >= 5
    val cellFontSize = (settings.fontSizeSp - 2f).coerceAtLeast(12f).sp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        if (!block.caption.isNullOrBlank()) {
            Text(
                text = block.caption,
                color = canvasTextColor.copy(alpha = 0.78f),
                fontSize = (settings.fontSizeSp - 2.5f).coerceAtLeast(12f).sp,
                fontStyle = FontStyle.Italic,
                fontFamily = fontRegistry.primaryBodyFont,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            )
        }
        val tableContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .then(if (needsHorizontalScroll) Modifier.widthIn(min = (maxCols * 92).dp) else Modifier.fillMaxWidth())
                    .clip(RoundedCornerShape(4.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(4.dp))
            ) {
                richRows.forEachIndexed { rIdx, rowCells ->
                    val isHeaderRow = rIdx < block.headerRowCount || rowCells.all { it.isHeader }
                    val rowBg = when {
                        isHeaderRow -> headerBg
                        rIdx % 2 == 1 -> zebraBg
                        else -> Color.Transparent
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(rowBg)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        rowCells.forEach { cell ->
                            val cellColor = ReaderPublisherColorAdapter.resolveTextColor(
                                cell.textColorArgb, null, canvasTextColor
                            ) ?: canvasTextColor
                            val cellAnnotated = buildAnnotatedString {
                                append(cell.text)
                                cell.spans.forEach { sp ->
                                    val s = sp.start.coerceIn(0, cell.text.length)
                                    val e = sp.end.coerceIn(s, cell.text.length)
                                    if (e > s) {
                                        addStyle(
                                            SpanStyle(
                                                fontStyle = if (sp.italic) FontStyle.Italic else null,
                                                fontWeight = if (sp.bold) FontWeight.Bold else null,
                                                fontFamily = if (sp.monospace) FontFamily.Monospace else null,
                                                textDecoration = when {
                                                    sp.underline && sp.strikethrough -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                                                    sp.underline -> TextDecoration.Underline
                                                    sp.strikethrough -> TextDecoration.LineThrough
                                                    else -> null
                                                },
                                                color = ReaderPublisherColorAdapter.resolveTextColor(sp.textColorArgb, sp.darkTextColorArgb, canvasTextColor) ?: Color.Unspecified
                                            ),
                                            s,
                                            e
                                        )
                                    }
                                }
                            }
                            Text(
                                text = cellAnnotated,
                                color = cellColor,
                                fontSize = cellFontSize,
                                lineHeight = (cellFontSize.value * 1.32f).sp,
                                fontFamily = fontRegistry.primaryBodyFont,
                                fontWeight = if (cell.isHeader || isHeaderRow) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = when (cell.textAlign) {
                                    "center" -> TextAlign.Center
                                    "right" -> TextAlign.End
                                    else -> TextAlign.Start
                                },
                                modifier = Modifier.weight(cell.colSpan.coerceIn(1, 6).toFloat())
                            )
                        }
                    }
                    if (rIdx < richRows.lastIndex) {
                        HorizontalDivider(color = borderColor.copy(alpha = 0.65f))
                    }
                }
            }
        }
        if (needsHorizontalScroll) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                tableContent()
            }
        } else {
            tableContent()
        }
    }
}

/**
 * Renders `<hr>` honoring publisher CSS width percentage, border style (`solid`/`dashed`/`dotted`/`double`),
 * and theme-adapted stroke color.
 */
@Composable
internal fun ReaderPublisherDivider(
    block: EpubBlock.Divider,
    canvasTextColor: Color
) {
    val lineColor = ReaderPublisherColorAdapter.resolveBorderColor(
        lightArgb = block.colorArgb,
        darkArgb = null,
        canvasTextColor = canvasTextColor,
        fallback = canvasTextColor.copy(alpha = 0.24f)
    )
    val frac = block.widthFraction.coerceIn(0.15f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth(frac)
                .height(if (block.borderStyle.equals("double", true)) 5.dp else 2.dp)
        ) {
            val effect = when (block.borderStyle.lowercase()) {
                "dashed" -> PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                "dotted" -> PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()), 0f)
                else -> null
            }
            if (block.borderStyle.equals("double", true)) {
                drawLine(lineColor, Offset(0f, 1.dp.toPx()), Offset(size.width, 1.dp.toPx()), strokeWidth = 1.dp.toPx())
                drawLine(lineColor, Offset(0f, size.height - 1.dp.toPx()), Offset(size.width, size.height - 1.dp.toPx()), strokeWidth = 1.dp.toPx())
            } else {
                drawLine(lineColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = 1.dp.toPx(), pathEffect = effect)
            }
        }
    }
}

/**
 * Filters out junk alt attributes (raw filenames like "img_01.jpg" or generic "cover"/"illustration")
 * so only genuine publisher captions render beneath illustrations.
 */
internal fun sanitizeIllustrationCaption(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.length < 3 || trimmed.length > 260) return null
    val lower = trimmed.lowercase()
    if (lower in setOf("image", "img", "illustration", "cover", "picture", "photo", "figure", "icon", "divider", "ornament")) return null
    if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".svg")) return null
    return trimmed
}

internal fun resolveHeadingEmSize(level: Int, cssScale: Float?, baseFontSizeSp: Float): Float {
    if (cssScale != null && cssScale > 0.7f) {
        return (baseFontSizeSp * cssScale.coerceIn(0.95f, 2.0f)).coerceIn(baseFontSizeSp, baseFontSizeSp + 16f)
    }
    return when (level) {
        1 -> baseFontSizeSp + 7f
        2 -> baseFontSizeSp + 4.5f
        3 -> baseFontSizeSp + 2.5f
        4 -> baseFontSizeSp + 1f
        else -> baseFontSizeSp
    }
}

internal fun emToClampedDp(em: Float?, baseFontSizeSp: Float, maxDp: Float = 36f): Float {
    if (em == null || em <= 0f) return 0f
    return (em * baseFontSizeSp * 0.85f).coerceIn(0f, maxDp)
}

internal fun resolveSpanFontSize(scale: Float?, isSuperOrSub: Boolean): TextUnit {
    val eff = when {
        isSuperOrSub -> scale ?: 0.78f
        else -> scale
    }
    return if (eff != null) TextUnit(eff, TextUnitType.Em) else TextUnit.Unspecified
}
