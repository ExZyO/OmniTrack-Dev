package com.omnitrack.app.data.reader

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

data class CssClassStyleInfo(
    val fontFamily: String? = null,
    val hasBorder: Boolean = false,
    val hasBoxBackground: Boolean = false,
    val isCentered: Boolean = false,
    val textAlign: String? = null,
    val isItalic: Boolean = false,
    val isBold: Boolean = false,
    val isUnderline: Boolean = false,
    val isStrikethrough: Boolean = false,
    val isSuperscript: Boolean = false,
    val isSubscript: Boolean = false,
    val isSmallCaps: Boolean = false,
    val textColorArgb: Int? = null,
    val backgroundColorArgb: Int? = null,
    val borderColorArgb: Int? = null,
    val fontSizeScale: Float? = null,
    val hasLeftBorderOnly: Boolean = false,
    val hasIndent: Boolean = false
)

data class ParsedChapterContent(
    val chapterIndex: Int,
    val title: String,
    val blocks: List<EpubBlock>,
    val wordCount: Int,
    val charCount: Int,
    val footnotesById: Map<String, String>,
    val anchorToBlockIndex: Map<String, Int>
)

/**
 * Pure JVM-testable HTML/CSS chapter parser supporting HTML5/CSS System Boxes (such as LitRPG
 * scenario/status windows), multi-column tables, clickable <a href> hyperlinks, footnotes,
 * embedded font-family rules, and reading-order illustrations.
 */
object EpubHtmlBlockParser {

    private val CSS_RULE_REGEX = Regex("""([^{}]+)\{([^}]*)\}""")
    private val CSS_FONT_FAMILY_REGEX = Regex("""font-family\s*:\s*['"]?([^;'"]+)['"]?""", RegexOption.IGNORE_CASE)
    private val CSS_BORDER_REGEX = Regex("""border(?:-(?:top|bottom|left|right|style|width))?\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)
    private val CSS_FULL_BORDER_REGEX = Regex("""(?:^|[;\s])border\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)
    private val CSS_BORDER_LEFT_REGEX = Regex("""border-left(?:-width)?\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)
    private val CSS_INDENT_REGEX = Regex("""(?:padding|margin)-left\s*:\s*([0-9.]+)\s*(em|rem|px|pt)""", RegexOption.IGNORE_CASE)
    private val CSS_BORDER_COLOR_REGEX = Regex("""border(?:-(?:top|bottom|left|right))?-color\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)
    private val CSS_COLOR_TOKEN_REGEX = Regex("""#[0-9a-fA-F]{3,6}|rgba?\([^)]+\)|\b[a-zA-Z]{3,}\b""")
    private val CSS_BG_REGEX = Regex("""background(?:-color)?\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)
    private val CSS_TEXT_ALIGN_REGEX = Regex("""text-align\s*:\s*([a-zA-Z-]+)""", RegexOption.IGNORE_CASE)
    private val CSS_FONT_STYLE_REGEX = Regex("""font-style\s*:\s*([a-zA-Z-]+)""", RegexOption.IGNORE_CASE)
    private val CSS_FONT_WEIGHT_REGEX = Regex("""font-weight\s*:\s*([a-zA-Z0-9-]+)""", RegexOption.IGNORE_CASE)
    private val CSS_TEXT_DEC_REGEX = Regex("""text-decoration(?:-line)?\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)
    private val CSS_VERT_ALIGN_REGEX = Regex("""vertical-align\s*:\s*([a-zA-Z0-9.%-]+)""", RegexOption.IGNORE_CASE)
    private val CSS_FONT_VARIANT_REGEX = Regex("""font-variant\s*:\s*([a-zA-Z-]+)""", RegexOption.IGNORE_CASE)
    private val CSS_COLOR_REGEX = Regex("""(?:^|[;\s])color\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)
    private val CSS_FONT_SIZE_REGEX = Regex("""font-size\s*:\s*([0-9.]+)\s*(em|rem|%)""", RegexOption.IGNORE_CASE)
    private val CSS_RGB_REGEX = Regex("""rgba?\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})(?:\s*,\s*([0-9.]+))?\s*\)""", RegexOption.IGNORE_CASE)
    private val WORD_SPLIT_REGEX = Regex("""\s+""")

    private val NAMED_ACCENT_COLORS = mapOf(
        "blue" to 0xFF3B82F6.toInt(),
        "royalblue" to 0xFF4169E1.toInt(),
        "dodgerblue" to 0xFF1E90FF.toInt(),
        "navy" to 0xFF4F7CAC.toInt(),
        "red" to 0xFFEF4444.toInt(),
        "crimson" to 0xFFDC143C.toInt(),
        "darkred" to 0xFFC53030.toInt(),
        "maroon" to 0xFFB83240.toInt(),
        "green" to 0xFF22C55E.toInt(),
        "darkgreen" to 0xFF2F855A.toInt(),
        "purple" to 0xFFA855F7.toInt(),
        "violet" to 0xFF8B5CF6.toInt(),
        "orange" to 0xFFF97316.toInt(),
        "gold" to 0xFFEAB308.toInt(),
        "teal" to 0xFF14B8A6.toInt(),
        "cyan" to 0xFF06B6D4.toInt(),
        "magenta" to 0xFFD946EF.toInt(),
        "brown" to 0xFFB45309.toInt(),
        "gray" to 0xFF9E9E9E.toInt(),
        "grey" to 0xFF9E9E9E.toInt(),
        "darkgray" to 0xFF888888.toInt(),
        "darkgrey" to 0xFF888888.toInt(),
        "dimgray" to 0xFF777777.toInt(),
        "dimgrey" to 0xFF777777.toInt(),
        "lightgray" to 0xFFB8B8B8.toInt(),
        "lightgrey" to 0xFFB8B8B8.toInt(),
        "silver" to 0xFFB8B8B8.toInt(),
        "slategray" to 0xFF8E9AAF.toInt(),
        "slategrey" to 0xFF8E9AAF.toInt()
    )

    private val BOX_CLASS_HINTS = listOf(
        "box", "system", "window", "status", "scenario", "panel", "frame", "card", "message", "notice", "notification",
        "note", "author-note", "callout", "letter", "afterword", "foreword"
    )
    private val DIVIDER_CLASS_HINTS = listOf("divider", "scenebreak", "scene-break", "asterism", "ornament", "separator", "break")
    private val DROPCAP_CLASS_HINTS = listOf("dropcap", "drop-cap", "first-letter", "initial")
    private val SCENE_DIVIDER_CHARS = setOf(
        '*', '•', '·', '✦', '✧', '❖', '◈', '◇', '◆', '★', '☆', '—', '–', '-', '~', '§', '⁂', '❧', '#', '=', '+', '×', 'x', 'X', ' ', '\u00A0', '\t'
    )

    private fun isOrnamentalSceneDivider(text: String, classNamesLower: String): Boolean {
        if (DIVIDER_CLASS_HINTS.any { it in classNamesLower } && text.length <= 48) return true
        if (text.length !in 1..24) return false
        val nonSpace = text.filter { !it.isWhitespace() && it != '\u00A0' }
        if (nonSpace.isEmpty()) return false
        if (nonSpace.all { it == 'x' || it == 'X' } && nonSpace.length < 3) return false
        if (nonSpace.length == 1 && nonSpace[0] in setOf('-', '+', '=', 'x', 'X', '#')) return false
        return text.all { it in SCENE_DIVIDER_CHARS }
    }

    private fun toRomanNumeral(num: Int, upper: Boolean): String {
        val vals = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val syms = arrayOf("m", "cm", "d", "cd", "c", "xc", "l", "xl", "x", "ix", "v", "iv", "i")
        var n = num.coerceIn(1, 3999)
        val sb = StringBuilder()
        for (i in vals.indices) {
            while (n >= vals[i]) {
                sb.append(syms[i])
                n -= vals[i]
            }
        }
        return if (upper) sb.toString().uppercase() else sb.toString()
    }

    private fun toAlphaMarker(num: Int, upper: Boolean): String {
        val idx = (num - 1).coerceAtLeast(0)
        val ch = ('a' + (idx % 26))
        return if (upper) ch.uppercase() else ch.toString()
    }

    private fun resolveListMarker(li: Element, parentTag: String?, listStyleType: String?): String? {
        val style = listStyleType?.lowercase()
        if (style == "none") return null
        val parentClasses = li.parent()?.classNames()?.map { it.lowercase() }.orEmpty()
        if ("none" in parentClasses || "no-mark" in parentClasses || "unstyled" in parentClasses || "toc" in parentClasses) {
            return null
        }
        val pos = li.elementSiblingIndex() + 1
        return when (style) {
            "decimal" -> "$pos. "
            "lower-roman" -> "${toRomanNumeral(pos, false)}. "
            "upper-roman" -> "${toRomanNumeral(pos, true)}. "
            "lower-alpha", "lower-latin" -> "${toAlphaMarker(pos, false)}. "
            "upper-alpha", "upper-latin" -> "${toAlphaMarker(pos, true)}. "
            "circle" -> "◦ "
            "square" -> "▪ "
            "disc" -> "• "
            else -> if (parentTag == "ol") "$pos. " else "• "
        }
    }

    private val INLINE_FOOTNOTE_ANCHOR_TAGS = setOf("a", "span", "sup", "sub", "em", "strong", "i", "b", "small")
    private val BLOCK_FOOTNOTE_CONTAINERS = setOf("p", "li", "dd", "aside", "blockquote", "td", "div")

    /**
     * Resolves the full footnote text for an element with an `id`.
     * When an EPUB puts `id="footnote-..."` on an inline anchor like `<a id="fn1">*</a>` inside
     * `<p class="footnote-text">`, climbs up to the enclosing block and strips the leading marker.
     */
    fun extractFootnoteTextForElement(el: Element): String {
        val ownText = el.text().trim()
        val tag = el.tagName().lowercase()
        val needsParent = tag in INLINE_FOOTNOTE_ANCHOR_TAGS || ownText.length <= 6
        if (!needsParent) return ownText

        var parent = el.parent()
        var depth = 0
        while (parent != null && depth < 4) {
            val pTag = parent.tagName().lowercase()
            if (pTag == "body" || pTag == "html") break
            if (pTag in BLOCK_FOOTNOTE_CONTAINERS) {
                val blockText = parent.text().trim()
                if (blockText.length > ownText.length && blockText.length <= 6000) {
                    val stripped = if (ownText.isNotEmpty() && ownText.length <= 10 && blockText.startsWith(ownText)) {
                        blockText.removePrefix(ownText).trimStart(' ', '\u00A0', '\t', ':', '.', '-', '–', '—')
                    } else {
                        blockText
                    }
                    return stripped.ifBlank { blockText }
                }
            }
            parent = parent.parent()
            depth++
        }
        return ownText
    }

    /**
     * Extracts footnote text directly from a standalone or non-spine footnote XHTML document.
     */
    fun extractFootnoteFromHtml(html: String, fragmentId: String?): String? {
        if (html.isBlank()) return null
        val doc = Jsoup.parse(html)
        val body = doc.body() ?: return null
        if (!fragmentId.isNullOrBlank()) {
            val byId = body.getElementById(fragmentId)
            if (byId != null) {
                val txt = extractFootnoteTextForElement(byId)
                if (txt.isNotBlank() && txt.length <= 6000) return txt
            }
        }
        val fullBody = body.text().trim()
        return fullBody.takeIf { it.isNotBlank() && it.length <= 6000 }
    }

    private fun isInvisibleTrimChar(c: Char): Boolean {
        return c.isWhitespace() || c == '\u00A0' || c == '\u200B' || c == '\uFEFF'
    }

    fun parseCssAccentColorArgb(raw: String): Int? {
        val cleaned = raw.trim().lowercase().substringBefore("!important").trim()
        if (cleaned.isBlank() || cleaned in setOf("inherit", "initial", "unset", "transparent", "currentcolor", "black", "white")) {
            return null
        }
        NAMED_ACCENT_COLORS[cleaned]?.let { return it }
        var r = -1
        var g = -1
        var b = -1
        if (cleaned.startsWith("#")) {
            val hex = cleaned.substring(1)
            if (hex.length == 3 && hex.all { it in '0'..'9' || it in 'a'..'f' }) {
                r = "${hex[0]}${hex[0]}".toInt(16)
                g = "${hex[1]}${hex[1]}".toInt(16)
                b = "${hex[2]}${hex[2]}".toInt(16)
            } else if (hex.length == 6 && hex.all { it in '0'..'9' || it in 'a'..'f' }) {
                r = hex.substring(0, 2).toInt(16)
                g = hex.substring(2, 4).toInt(16)
                b = hex.substring(4, 6).toInt(16)
            }
        } else {
            val m = CSS_RGB_REGEX.find(cleaned)
            if (m != null) {
                r = m.groupValues[1].toIntOrNull()?.coerceIn(0, 255) ?: -1
                g = m.groupValues[2].toIntOrNull()?.coerceIn(0, 255) ?: -1
                b = m.groupValues[3].toIntOrNull()?.coerceIn(0, 255) ?: -1
            }
        }
        if (r < 0 || g < 0 || b < 0) return null
        // Skip near-black and near-white so OLED/dark and light themes stay legible
        if (r < 35 && g < 35 && b < 35) return null
        if (r > 220 && g > 220 && b > 220) return null
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun parseCssAnyColorArgb(raw: String): Int? {
        val cleaned = raw.trim().lowercase().substringBefore("!important").trim()
        if (cleaned.isBlank() || cleaned in setOf("inherit", "initial", "unset", "transparent", "none", "currentcolor")) {
            return null
        }
        val token = extractColorTokenArgb(cleaned)
        if (token != null) return token
        return null
    }

    private fun extractColorTokenArgb(raw: String): Int? {
        val lower = raw.lowercase()
        for (match in CSS_COLOR_TOKEN_REGEX.findAll(lower)) {
            val tok = match.value.trim()
            if (tok in setOf("solid", "dashed", "dotted", "double", "groove", "ridge", "inset", "outset", "none", "hidden", "thin", "medium", "thick", "transparent", "inherit", "initial", "unset", "currentcolor")) {
                continue
            }
            when (tok) {
                "black" -> return 0xFF111111.toInt()
                "white" -> return 0xFFF5F5F5.toInt()
            }
            NAMED_ACCENT_COLORS[tok]?.let { return it }
            if (tok.startsWith("#")) {
                val hex = tok.substring(1)
                if (hex.length == 3 && hex.all { it in '0'..'9' || it in 'a'..'f' }) {
                    val r = "${hex[0]}${hex[0]}".toInt(16)
                    val g = "${hex[1]}${hex[1]}".toInt(16)
                    val b = "${hex[2]}${hex[2]}".toInt(16)
                    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                } else if (hex.length == 6 && hex.all { it in '0'..'9' || it in 'a'..'f' }) {
                    val r = hex.substring(0, 2).toInt(16)
                    val g = hex.substring(2, 4).toInt(16)
                    val b = hex.substring(4, 6).toInt(16)
                    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            } else if (tok.startsWith("rgb")) {
                val m = CSS_RGB_REGEX.find(tok)
                if (m != null) {
                    val r = m.groupValues[1].toIntOrNull()?.coerceIn(0, 255) ?: continue
                    val g = m.groupValues[2].toIntOrNull()?.coerceIn(0, 255) ?: continue
                    val b = m.groupValues[3].toIntOrNull()?.coerceIn(0, 255) ?: continue
                    val a = m.groupValues[4].toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f
                    if (a <= 0.01f) continue
                    val aInt = (a * 255f).toInt().coerceIn(0, 255)
                    return (aInt shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        return null
    }

    private fun parseCssFontSizeScale(cssBody: String): Float? {
        val m = CSS_FONT_SIZE_REGEX.find(cssBody) ?: return null
        val num = m.groupValues[1].toFloatOrNull() ?: return null
        val unit = m.groupValues[2].lowercase()
        val scale = if (unit == "%") num / 100f else num
        if (scale in 0.94f..1.06f) return null
        return scale.coerceIn(0.7f, 1.6f)
    }

    fun parseCssClassStyles(cssTexts: List<String>): Map<String, CssClassStyleInfo> {
        val map = HashMap<String, CssClassStyleInfo>()
        val tagSelectorRegex = Regex("""^([a-zA-Z][a-zA-Z0-9_-]*)$""")
        val classSelectorRegex = Regex("""\.([a-zA-Z0-9_-]+)""")
        for (css in cssTexts) {
            val noComments = css.replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
            CSS_RULE_REGEX.findAll(noComments).forEach { m ->
                val rawSelectors = m.groupValues[1]
                val body = m.groupValues[2]
                if (rawSelectors.trim().startsWith("@")) return@forEach
                val ff = CSS_FONT_FAMILY_REGEX.find(body)?.groupValues?.get(1)
                    ?.split(',')?.firstOrNull()?.trim()?.trim('"', '\'')
                    ?.takeIf { it.isNotBlank() }
                val fullBorderVal = CSS_FULL_BORDER_REGEX.find(body)?.groupValues?.get(1)?.trim()?.lowercase()
                val hasFullBorder = fullBorderVal != null &&
                    fullBorderVal != "none" &&
                    fullBorderVal != "0" &&
                    fullBorderVal != "0px" &&
                    !fullBorderVal.startsWith("0 ") &&
                    fullBorderVal != "hidden"
                val leftBorderVal = CSS_BORDER_LEFT_REGEX.find(body)?.groupValues?.get(1)?.trim()?.lowercase()
                val hasLeftBorder = leftBorderVal != null &&
                    leftBorderVal != "none" &&
                    leftBorderVal != "0" &&
                    leftBorderVal != "0px" &&
                    !leftBorderVal.startsWith("0 ") &&
                    leftBorderVal != "hidden"
                val hasLeftBorderOnly = hasLeftBorder && !hasFullBorder
                val indentMatch = CSS_INDENT_REGEX.find(body)
                val hasIndent = if (indentMatch != null) {
                    val v = indentMatch.groupValues[1].toFloatOrNull() ?: 0f
                    val u = indentMatch.groupValues[2].lowercase()
                    if (u == "px" || u == "pt") v >= 8f else v >= 0.5f
                } else false
                val borderVal = CSS_BORDER_REGEX.find(body)?.groupValues?.get(1)?.trim()?.lowercase()
                val hasBorder = borderVal != null &&
                    borderVal != "none" &&
                    borderVal != "0" &&
                    borderVal != "0px" &&
                    !borderVal.startsWith("0 ") &&
                    borderVal != "hidden"
                val bgVal = CSS_BG_REGEX.find(body)?.groupValues?.get(1)?.trim()?.lowercase()
                val hasBg = bgVal != null &&
                    bgVal != "none" &&
                    bgVal != "transparent" &&
                    bgVal != "inherit" &&
                    bgVal != "initial"
                val alignVal = CSS_TEXT_ALIGN_REGEX.find(body)?.groupValues?.get(1)?.trim()?.lowercase()
                    ?.takeIf { it in setOf("center", "right", "left", "justify") }
                val fontStyleVal = CSS_FONT_STYLE_REGEX.find(body)?.groupValues?.get(1)?.trim()?.lowercase()
                val isItalic = fontStyleVal == "italic" || fontStyleVal == "oblique"
                val fontWeightVal = CSS_FONT_WEIGHT_REGEX.find(body)?.groupValues?.get(1)?.trim()?.lowercase()
                val numericFontWeight = fontWeightVal?.toIntOrNull() ?: 0
                val isBold = fontWeightVal == "bold" || fontWeightVal == "bolder" ||
                    numericFontWeight >= 600
                val decVal = CSS_TEXT_DEC_REGEX.find(body)?.groupValues?.get(1)?.trim()?.lowercase().orEmpty()
                val isUnderline = "underline" in decVal && "none" !in decVal
                val isStrikethrough = "line-through" in decVal
                val vertVal = CSS_VERT_ALIGN_REGEX.find(body)?.groupValues?.get(1)?.trim()?.lowercase()
                val isSup = vertVal == "super" || vertVal == "top"
                val isSub = vertVal == "sub"
                val fontVariantVal = CSS_FONT_VARIANT_REGEX.find(body)?.groupValues?.get(1)?.trim()?.lowercase()
                val isSmallCaps = fontVariantVal == "small-caps"
                val colorArgb = CSS_COLOR_REGEX.find(body)?.groupValues?.get(1)?.let { parseCssAccentColorArgb(it) }
                val bgColorArgb = if (hasBg && bgVal != null) parseCssAnyColorArgb(bgVal) else null
                val rawBorderColor = CSS_BORDER_COLOR_REGEX.find(body)?.groupValues?.get(1)
                    ?: if (hasBorder) borderVal else null
                val borderColorArgb = rawBorderColor?.let { extractColorTokenArgb(it) }
                val sizeScale = parseCssFontSizeScale(body)

                val targetKeys = LinkedHashSet<String>()
                rawSelectors.split(',').forEach { selRaw ->
                    val sel = selRaw.trim().substringAfterLast(' ').substringAfterLast('>').trim()
                    if (sel.isBlank()) return@forEach
                    classSelectorRegex.findAll(sel).forEach { cm -> targetKeys.add(cm.groupValues[1]) }
                    if (!sel.contains('.') && !sel.contains('#') && !sel.contains(':')) {
                        tagSelectorRegex.matchEntire(sel)?.let { tm -> targetKeys.add("__tag__${tm.groupValues[1].lowercase()}") }
                    }
                }

                for (key in targetKeys) {
                    val prev = map[key]
                    map[key] = if (prev == null) {
                        CssClassStyleInfo(
                            fontFamily = ff,
                            hasBorder = hasBorder,
                            hasBoxBackground = hasBg,
                            isCentered = alignVal == "center",
                            textAlign = alignVal,
                            isItalic = isItalic,
                            isBold = isBold,
                            isUnderline = isUnderline,
                            isStrikethrough = isStrikethrough,
                            isSuperscript = isSup,
                            isSubscript = isSub,
                            isSmallCaps = isSmallCaps,
                            textColorArgb = colorArgb,
                            backgroundColorArgb = bgColorArgb,
                            borderColorArgb = borderColorArgb,
                            fontSizeScale = sizeScale,
                            hasLeftBorderOnly = hasLeftBorderOnly,
                            hasIndent = hasIndent
                        )
                    } else {
                        val mergedAlign = alignVal ?: prev.textAlign
                        CssClassStyleInfo(
                            fontFamily = ff ?: prev.fontFamily,
                            hasBorder = hasBorder || prev.hasBorder,
                            hasBoxBackground = hasBg || prev.hasBoxBackground,
                            isCentered = mergedAlign == "center" || prev.isCentered,
                            textAlign = mergedAlign,
                            isItalic = isItalic || prev.isItalic,
                            isBold = isBold || prev.isBold,
                            isUnderline = isUnderline || prev.isUnderline,
                            isStrikethrough = isStrikethrough || prev.isStrikethrough,
                            isSuperscript = isSup || prev.isSuperscript,
                            isSubscript = isSub || prev.isSubscript,
                            isSmallCaps = isSmallCaps || prev.isSmallCaps,
                            textColorArgb = colorArgb ?: prev.textColorArgb,
                            backgroundColorArgb = bgColorArgb ?: prev.backgroundColorArgb,
                            borderColorArgb = borderColorArgb ?: prev.borderColorArgb,
                            fontSizeScale = sizeScale ?: prev.fontSizeScale,
                            hasLeftBorderOnly = hasLeftBorderOnly || prev.hasLeftBorderOnly,
                            hasIndent = hasIndent || prev.hasIndent
                        )
                    }
                }
            }
        }
        return map
    }

    fun isStyledBoxElement(el: Element, cssStyles: Map<String, CssClassStyleInfo>): Boolean {
        val tag = el.tagName().lowercase()
        if (tag == "fieldset") return true
        if (tag !in setOf("div", "section", "aside", "blockquote")) return false
        if (tag == "aside" && (el.attr("epub:type").contains("footnote", true) ||
                el.id().startsWith("note", true) || el.id().startsWith("fn", true))
        ) {
            return false
        }
        val style = el.attr("style").lowercase()
        val inlineBorder = CSS_BORDER_REGEX.find(style)?.groupValues?.get(1)?.trim()
        val hasInlineBorder = inlineBorder != null &&
            inlineBorder != "none" &&
            inlineBorder != "0" &&
            inlineBorder != "0px" &&
            !inlineBorder.startsWith("0 ")
        if (hasInlineBorder) return true

        val inlineBg = CSS_BG_REGEX.find(style)?.groupValues?.get(1)?.trim()
        val hasInlineBg = inlineBg != null &&
            inlineBg != "none" &&
            inlineBg != "transparent" &&
            inlineBg != "inherit"
        if (hasInlineBg && el.text().trim().length in 1..2500) return true

        for (cls in el.classNames()) {
            val info = cssStyles[cls]
            if (info != null && (info.hasBorder || info.hasBoxBackground)) {
                if (el.text().trim().length in 1..4000) return true
            }
            val lowerCls = cls.lowercase()
            if (BOX_CLASS_HINTS.any { lowerCls.contains(it) } && el.text().trim().length in 1..3000) {
                return true
            }
        }
        return false
    }

    fun parseChapterHtml(
        html: String,
        chapterIndex: Int,
        fallbackTitle: String,
        tocTitle: String?,
        cssStyles: Map<String, CssClassStyleInfo>,
        onResolveImage: (rawSrc: String, altCaption: String) -> Pair<Int, String>? = { _, _ -> null },
        preParsedDoc: org.jsoup.nodes.Document? = null,
        cssStylesheet: EpubCssStylesheet? = null
    ): ParsedChapterContent {
        val doc = preParsedDoc ?: Jsoup.parse(html)
        val body = doc.body()
        if (body == null) {
            return ParsedChapterContent(
                chapterIndex = chapterIndex,
                title = tocTitle ?: fallbackTitle,
                blocks = emptyList(),
                wordCount = 0,
                charCount = 0,
                footnotesById = emptyMap(),
                anchorToBlockIndex = emptyMap()
            )
        }

        // Merge any per-chapter <style> tags on top of book-level CSS rules (both full cascade & legacy map)
        val inlineStyleBlocks = doc.select("style").mapNotNull { it.data().takeIf { d -> d.isNotBlank() } }
        val effectiveCssStyles = if (inlineStyleBlocks.isEmpty()) {
            cssStyles
        } else {
            HashMap(cssStyles).apply { putAll(parseCssClassStyles(inlineStyleBlocks)) }
        }
        val baseSheet = cssStylesheet ?: EpubCssStylesheet.EMPTY
        val effectiveSheet = if (inlineStyleBlocks.isEmpty()) {
            baseSheet
        } else {
            baseSheet.mergeWith(EpubCssCascadeEngine.parse(inlineStyleBlocks))
        }
        val bodyStyle = EpubCssCascadeEngine.resolveElementStyle(body, effectiveSheet, null)

        val headingCandidate = body.selectFirst("h1, h2, h3")?.text()?.trim()
            ?.takeIf { it.isNotBlank() && it.length <= 120 }
        val chapterTitle = tocTitle
            ?: headingCandidate
            ?: doc.title().trim().takeIf { it.isNotBlank() && !it.equals("unknown", true) }
            ?: fallbackTitle

        val blocks = ArrayList<EpubBlock>(128)
        val footnotesById = HashMap<String, String>()
        val anchorToBlock = HashMap<String, Int>()
        val pendingAnchorIds = ArrayList<String>()
        var totalWords = 0
        var totalChars = 0

        // Pre-index element IDs that look like footnotes or internal anchors
        body.select("[id]").forEach { el ->
            val id = el.id().trim()
            if (id.isNotBlank()) {
                val txt = extractFootnoteTextForElement(el)
                if (txt.isNotBlank() && txt.length <= 6000) {
                    footnotesById[id] = txt
                }
            }
        }

        fun queueElementAnchorIds(el: Element, includeDescendants: Boolean = false) {
            val ownId = el.id().trim()
            if (ownId.isNotBlank() && ownId !in anchorToBlock) pendingAnchorIds.add(ownId)
            val ownName = el.attr("name").trim()
            if (ownName.isNotBlank() && ownName != ownId && ownName !in anchorToBlock) {
                pendingAnchorIds.add(ownName)
            }
            if (includeDescendants) {
                el.select("[id], a[name]").forEach { desc ->
                    val did = desc.id().trim()
                    if (did.isNotBlank() && did !in anchorToBlock) pendingAnchorIds.add(did)
                    val dname = desc.attr("name").trim()
                    if (dname.isNotBlank() && dname != did && dname !in anchorToBlock) {
                        pendingAnchorIds.add(dname)
                    }
                }
            }
        }

        fun flushPendingAnchors(blockIdx: Int) {
            if (pendingAnchorIds.isEmpty()) return
            for (pid in pendingAnchorIds) {
                anchorToBlock.putIfAbsent(pid, blockIdx)
            }
            pendingAnchorIds.clear()
        }

        fun emitBlock(block: EpubBlock): Int {
            val idx = blocks.size
            flushPendingAnchors(idx)
            blocks.add(block)
            return idx
        }

        fun recordAnchors(el: Element, blockIdx: Int) {
            flushPendingAnchors(blockIdx)
            val ownId = el.id().trim()
            if (ownId.isNotBlank()) anchorToBlock.putIfAbsent(ownId, blockIdx)
            val ownName = el.attr("name").trim()
            if (ownName.isNotBlank()) anchorToBlock.putIfAbsent(ownName, blockIdx)
            el.select("[id], a[name]").forEach { child ->
                val cid = child.id().trim()
                if (cid.isNotBlank()) anchorToBlock.putIfAbsent(cid, blockIdx)
                val cname = child.attr("name").trim()
                if (cname.isNotBlank()) anchorToBlock.putIfAbsent(cname, blockIdx)
            }
        }

        fun registerImage(rawSrc: String, altCaption: String, styleAttr: String = "", widthAttr: String = "", heightAttr: String = "", explicitCaption: String = "") {
            if (rawSrc.isBlank() || rawSrc.startsWith("data:", true)) return
            val resolved = onResolveImage(rawSrc, altCaption) ?: return
            val lowerAlt = altCaption.trim().lowercase()
            val lowerStyle = styleAttr.lowercase()
            val smallCssMatch = Regex("""(?:width|height)\s*:\s*(\d{1,3})\s*px""").find(lowerStyle)
            val smallCssPixelsText = smallCssMatch?.groupValues?.getOrNull(1)
            val smallCssPixels = smallCssPixelsText?.toIntOrNull() ?: 0
            val isExplicitSmallCss = !lowerStyle.contains("height:100%") && !lowerStyle.contains("height: 100%") &&
                smallCssPixels in 1..140
            val wNum = widthAttr.trim().removeSuffix("px").toIntOrNull() ?: 0
            val hNum = heightAttr.trim().removeSuffix("px").toIntOrNull() ?: 0
            val isExplicitSmallAttr = (wNum in 1..140 && hNum in 1..140)
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching { android.graphics.BitmapFactory.decodeFile(resolved.second, bounds) }
            val pxW = bounds.outWidth.coerceAtLeast(0)
            val pxH = bounds.outHeight.coerceAtLeast(0)
            val isSmallBitmap = (pxW in 1..140 && pxH in 1..140)
            val isIcon = lowerAlt in setOf("icon", "divider", "ornament", "spacer", "separator") ||
                isExplicitSmallCss || isExplicitSmallAttr || isSmallBitmap
            emitBlock(
                EpubBlock.Illustration(
                    chapterIndex = chapterIndex,
                    illustrationIndex = resolved.first,
                    filePath = resolved.second,
                    caption = explicitCaption.trim(),
                    isIcon = isIcon,
                    widthPx = pxW,
                    heightPx = pxH
                )
            )
        }

        fun resolveElementFont(el: Element): String? {
            val inline = el.attr("style")
            if (inline.isNotBlank()) {
                CSS_FONT_FAMILY_REGEX.find(inline)?.groupValues?.get(1)
                    ?.split(',')?.firstOrNull()?.trim()?.trim('"', '\'')
                    ?.takeIf { it.isNotBlank() }?.let { return it }
            }
            for (cls in el.classNames()) {
                effectiveCssStyles[cls]?.fontFamily?.let { return it }
            }
            return null
        }

        fun resolveTextColor(el: Element): Int? {
            var cur: Element? = el
            var depth = 0
            while (cur != null && depth < 5) {
                val style = cur.attr("style")
                if (style.isNotBlank()) {
                    CSS_COLOR_REGEX.find(style)?.groupValues?.get(1)?.let { parseCssAccentColorArgb(it) }?.let { return it }
                }
                for (cls in cur.classNames()) {
                    effectiveCssStyles[cls]?.textColorArgb?.let { return it }
                }
                effectiveCssStyles["__tag__${cur.tagName().lowercase()}"]?.textColorArgb?.let { return it }
                cur = cur.parent()
                depth++
            }
            return null
        }

        fun resolveTextAlign(el: Element): String? {
            var cur: Element? = el
            var depth = 0
            while (cur != null && depth < 6) {
                val htmlAlign = cur.attr("align").trim().lowercase()
                if (htmlAlign in setOf("center", "right", "left", "justify")) return htmlAlign
                val style = cur.attr("style")
                if (style.isNotBlank()) {
                    val inlineAlign = CSS_TEXT_ALIGN_REGEX.find(style)?.groupValues?.get(1)?.trim()?.lowercase()
                    if (inlineAlign in setOf("center", "right", "left", "justify")) {
                        return inlineAlign
                    }
                }
                for (cls in cur.classNames()) {
                    val info = effectiveCssStyles[cls]
                    if (info?.textAlign != null) return info.textAlign
                    val classIsCentered = info != null && info.isCentered
                    if (classIsCentered) return "center"
                }
                val tagInfo = effectiveCssStyles["__tag__${cur.tagName().lowercase()}"]
                if (tagInfo?.textAlign != null) return tagInfo.textAlign
                val tagIsCentered = tagInfo != null && tagInfo.isCentered
                if (tagIsCentered) return "center"
                if (depth == 0) {
                    val clsLower = cur.className().lowercase()
                    if ("center" in clsLower || "title" in clsLower) return "center"
                }
                cur = cur.parent()
                depth++
            }
            return null
        }

        fun isCenteredElement(el: Element): Boolean = resolveTextAlign(el) == "center"

        fun isNeutralBlackOrWhite(argb: Int): Boolean {
            val r = ((argb ushr 16) and 0xFF) / 255f
            val g = ((argb ushr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            val sat = maxOf(r, g, b) - minOf(r, g, b)
            return (lum < 0.15f && sat < 0.14f) || (lum > 0.88f && sat < 0.10f)
        }

        fun buildParagraphBlock(
            el: Element,
            defaultMonospace: Boolean = false,
            isFootnote: Boolean = false,
            isBlockquote: Boolean = false,
            listPrefix: String? = null,
            resolvedStyle: CssResolvedStyle? = null
        ): EpubBlock.Paragraph? {
            val st = resolvedStyle ?: EpubCssCascadeEngine.resolveElementStyle(el, effectiveSheet, bodyStyle)
            if (st.isHidden) return null
            val preserveWs = defaultMonospace || st.preservesWhitespace
            val (text, spans) = extractFormattedText(
                element = el,
                cssStyles = effectiveCssStyles,
                defaultMonospace = defaultMonospace,
                stylesheet = effectiveSheet,
                parentStyle = st,
                preserveWhitespace = preserveWs
            )
            val trimmed = if (preserveWs) text.trimEnd('\r', '\n') else text.trim(::isInvisibleTrimChar)
            if (trimmed.isEmpty()) return null
            val leadingTrim = if (preserveWs) 0 else text.indexOfFirst { !isInvisibleTrimChar(it) }.coerceAtLeast(0)
            val adjustedSpans = spans.mapNotNull { sp ->
                val ns = (sp.start - leadingTrim).coerceIn(0, trimmed.length)
                val ne = (sp.end - leadingTrim).coerceIn(ns, trimmed.length)
                if (ne > ns) sp.copy(start = ns, end = ne) else null
            }
            val legacyAlign = resolveTextAlign(el)
            val align = if (st.explicitTextAlign && st.textAlign != null) st.textAlign else legacyAlign
            val inheritedColor = st.textColorArgb?.takeIf { !isNeutralBlackOrWhite(it) } ?: resolveTextColor(el)
            // Never strip explicit @media (prefers-color-scheme: dark) crisp light colors
            val darkColor = st.darkTextColorArgb
            val clsLower = el.className().lowercase()
            val sceneDivider = !isFootnote && !isBlockquote && listPrefix == null &&
                isOrnamentalSceneDivider(trimmed, clsLower)
            val firstChildEl = el.children().firstOrNull()
            val hasDropCapSpan = firstChildEl?.let { first ->
                val fCls = first.className().lowercase()
                DROPCAP_CLASS_HINTS.any { it in fCls }
            } == true
            val dropCapSpanStyle = if (hasDropCapSpan && firstChildEl != null) {
                EpubCssCascadeEngine.resolveElementStyle(firstChildEl, effectiveSheet, st)
            } else null
            val isDropCap = !sceneDivider && !isFootnote && trimmed.length >= 24 &&
                (st.hasDropCapFirstLetter || hasDropCapSpan)
            val explicitAlign = when {
                sceneDivider -> "center"
                st.explicitTextAlign && st.textAlign != null -> st.textAlign
                legacyAlign == "center" || legacyAlign == "right" -> legacyAlign
                else -> null
            }
            val suppressIndent = sceneDivider ||
                isDropCap ||
                isFootnote ||
                isBlockquote ||
                preserveWs ||
                listPrefix != null ||
                align == "center" ||
                align == "right" ||
                (st.textIndentEm != null && st.textIndentEm <= 0.05f)
            val effFontScale = st.fontSizeScale?.takeIf { it !in 0.94f..1.06f }
            val isBoxParagraph = st.hasAnyBorder || st.backgroundColorArgb != null
            return EpubBlock.Paragraph(
                chapterIndex = chapterIndex,
                text = trimmed,
                spans = adjustedSpans,
                fontFamily = st.fontFamily ?: resolveElementFont(el),
                isCentered = sceneDivider || align == "center",
                isRightAligned = !sceneDivider && align == "right",
                isFootnote = isFootnote,
                isBlockquote = isBlockquote,
                listPrefix = listPrefix,
                defaultTextColorArgb = inheritedColor,
                darkTextColorArgb = darkColor,
                explicitAlign = explicitAlign,
                suppressIndent = suppressIndent,
                textIndentEm = st.textIndentEm,
                publisherHyphens = st.hyphens,
                marginTopEm = st.marginTopEm,
                marginBottomEm = st.marginBottomEm,
                marginStartEm = st.marginLeftEm,
                marginEndEm = st.marginRightEm,
                fontSizeScale = effFontScale,
                letterSpacingEm = st.letterSpacingEm,
                lineHeightScale = st.lineHeightScale,
                isBold = st.isBold,
                isItalic = st.isItalic == true,
                isSmallCaps = st.isSmallCaps == true,
                textTransform = st.textTransform?.takeIf { it != "none" },
                preserveWhitespace = preserveWs,
                isDropCap = isDropCap,
                dropCapColorArgb = st.dropCapColorArgb ?: dropCapSpanStyle?.textColorArgb,
                dropCapDarkColorArgb = st.dropCapDarkColorArgb ?: dropCapSpanStyle?.darkTextColorArgb,
                dropCapFontSizeEm = st.dropCapFontSizeEm ?: dropCapSpanStyle?.fontSizeScale?.takeIf { it >= 1.6f },
                isSceneDivider = sceneDivider,
                backgroundColorArgb = if (isBoxParagraph) st.backgroundColorArgb else null,
                darkBackgroundColorArgb = if (isBoxParagraph) st.darkBackgroundColorArgb else null,
                borderLeftWidthDp = if (st.borderLeft.isVisible) st.borderLeft.widthDp else 0f,
                borderLeftColorArgb = st.borderLeft.colorArgb,
                borderTopWidthDp = if (st.borderTop.isVisible) st.borderTop.widthDp else 0f,
                borderBottomWidthDp = if (st.borderBottom.isVisible) st.borderBottom.widthDp else 0f,
                borderColorArgb = st.primaryBorderColorArgb,
                darkBorderColorArgb = st.darkBorderColorArgb,
                borderRadiusDp = st.borderRadiusDp
            )
        }

        fun resolveBoxColors(el: Element): Triple<Int?, Int?, Int?> {
            var bgColor: Int? = null
            var borderColor: Int? = null
            val textColor = resolveTextColor(el)
            val style = el.attr("style")
            if (style.isNotBlank()) {
                CSS_BG_REGEX.find(style)?.groupValues?.get(1)?.let { bg ->
                    bgColor = parseCssAnyColorArgb(bg)
                }
                val rawBdr = CSS_BORDER_COLOR_REGEX.find(style)?.groupValues?.get(1)
                    ?: CSS_BORDER_REGEX.find(style)?.groupValues?.get(1)
                if (rawBdr != null) {
                    borderColor = extractColorTokenArgb(rawBdr)
                }
            }
            for (cls in el.classNames()) {
                val info = effectiveCssStyles[cls] ?: continue
                if (bgColor == null) bgColor = info.backgroundColorArgb
                if (borderColor == null) borderColor = info.borderColorArgb
            }
            effectiveCssStyles["__tag__${el.tagName().lowercase()}"]?.let { tagInfo ->
                if (bgColor == null) bgColor = tagInfo.backgroundColorArgb
                if (borderColor == null) borderColor = tagInfo.borderColorArgb
            }
            return Triple(bgColor, borderColor, textColor)
        }

        fun isLeftBorderOnlyBox(el: Element): Boolean {
            val style = el.attr("style").lowercase()
            val inlineFull = CSS_FULL_BORDER_REGEX.find(style)?.groupValues?.get(1)?.trim()
            val hasInlineFull = inlineFull != null &&
                inlineFull != "none" && inlineFull != "0" && inlineFull != "0px" && !inlineFull.startsWith("0 ")
            if (hasInlineFull) return false
            val inlineLeft = CSS_BORDER_LEFT_REGEX.find(style)?.groupValues?.get(1)?.trim()
            val hasInlineLeft = inlineLeft != null &&
                inlineLeft != "none" && inlineLeft != "0" && inlineLeft != "0px" && !inlineLeft.startsWith("0 ")
            if (hasInlineLeft) return true

            var sawFull = false
            var sawLeftOnly = false
            for (cls in el.classNames()) {
                val info = effectiveCssStyles[cls] ?: continue
                if (info.hasBorder && !info.hasLeftBorderOnly) sawFull = true
                if (info.hasLeftBorderOnly) sawLeftOnly = true
            }
            return sawLeftOnly && !sawFull
        }

        val boxBlockTags = setOf(
            "div", "section", "article", "header", "footer", "p",
            "h1", "h2", "h3", "h4", "h5", "h6", "li", "tr",
            "blockquote", "dt", "dd", "pre", "ul", "ol", "dl"
        )

        fun extractBoxTitleAndParagraphs(boxEl: Element): Pair<String?, List<EpubBlock.Paragraph>> {
            val directKids = boxEl.children()
            var boxTitle: String? = null
            var skippedHeadingEl: Element? = null
            val firstKid = directKids.firstOrNull()
            if (firstKid != null) {
                val fkTag = firstKid.tagName().lowercase()
                val fkClasses = firstKid.className().lowercase()
                val fkHasBlockKids = firstKid.children().any { it.tagName().lowercase() in boxBlockTags }
                val isHeadingTitle = fkTag in setOf("legend", "h1", "h2", "h3", "h4")
                val isStyledHeaderDiv = !fkHasBlockKids &&
                    fkTag in setOf("div", "header") &&
                    ("header" in fkClasses || "title" in fkClasses)
                if (isHeadingTitle || isStyledHeaderDiv) {
                    val t = firstKid.text().trim()
                    if (t.isNotBlank() && t.length <= 140) {
                        boxTitle = t
                        skippedHeadingEl = firstKid
                    }
                }
            }

            val inner = ArrayList<EpubBlock.Paragraph>()

            fun shouldIndentContainer(el: Element): Boolean {
                val t = el.tagName().lowercase()
                if (t == "ul" || t == "ol") return true
                val clsLower = el.className().lowercase()
                if ("list" in clsLower || "indent" in clsLower || "sub" in clsLower) return true
                val style = el.attr("style")
                if (style.isNotBlank()) {
                    val im = CSS_INDENT_REGEX.find(style)
                    if (im != null) {
                        val v = im.groupValues[1].toFloatOrNull() ?: 0f
                        val u = im.groupValues[2].lowercase()
                        if (if (u == "px" || u == "pt") v >= 8f else v >= 0.5f) return true
                    }
                }
                return el.classNames().any { effectiveCssStyles[it]?.hasIndent == true }
            }

            fun flushInlineBuffer(nodes: MutableList<Node>, indentLevel: Int) {
                if (nodes.isEmpty()) return
                val wrapper = Element("p")
                nodes.forEach { wrapper.appendChild(it.clone()) }
                nodes.clear()
                buildParagraphBlock(wrapper)?.let { p ->
                    inner.add(if (indentLevel > 0) p.copy(indentLevel = indentLevel) else p)
                }
            }

            fun walkBox(container: Element, indentLevel: Int) {
                val inlineBuf = ArrayList<Node>()
                for (childNode in container.childNodes()) {
                    if (childNode is Element) {
                        val cTag = childNode.tagName().lowercase()
                        if (childNode === skippedHeadingEl) continue
                        if (cTag in setOf("script", "style")) continue
                        if (cTag in boxBlockTags) {
                            flushInlineBuffer(inlineBuf, indentLevel)
                            val hasBlockKids = childNode.children().any { it.tagName().lowercase() in boxBlockTags }
                            if (hasBlockKids) {
                                val nextIndent = (indentLevel + if (shouldIndentContainer(childNode)) 1 else 0).coerceAtMost(3)
                                if (cTag == "li") {
                                    val liHead = childNode.clone()
                                    liHead.children().filter { it.tagName().lowercase() in setOf("ol", "ul") }.forEach { it.remove() }
                                    val prefix = if (container.tagName().lowercase() == "ol") "${childNode.elementSiblingIndex() + 1}. " else "• "
                                    buildParagraphBlock(liHead, listPrefix = prefix)?.let { p ->
                                        inner.add(p.copy(indentLevel = indentLevel))
                                    }
                                    childNode.children().filter { it.tagName().lowercase() in setOf("ol", "ul") }.forEach {
                                        walkBox(it, (indentLevel + 1).coerceAtMost(3))
                                    }
                                } else {
                                    walkBox(childNode, nextIndent)
                                }
                            } else {
                                val prefix = if (cTag == "li") {
                                    if (container.tagName().lowercase() == "ol") "${childNode.elementSiblingIndex() + 1}. " else "• "
                                } else null
                                buildParagraphBlock(childNode, defaultMonospace = cTag == "pre", listPrefix = prefix)?.let { p ->
                                    inner.add(p.copy(indentLevel = indentLevel))
                                }
                            }
                        } else {
                            inlineBuf.add(childNode)
                        }
                    } else if (childNode is TextNode) {
                        if (childNode.wholeText.any { !isInvisibleTrimChar(it) } || inlineBuf.isNotEmpty()) {
                            inlineBuf.add(childNode)
                        }
                    }
                }
                flushInlineBuffer(inlineBuf, indentLevel)
            }

            walkBox(boxEl, 0)

            if (inner.isEmpty() && boxTitle == null) {
                val (raw, spans) = extractFormattedText(boxEl, effectiveCssStyles, false)
                val trimmed = raw.trim(::isInvisibleTrimChar)
                if (trimmed.isNotEmpty()) {
                    val leadingTrim = raw.indexOfFirst { !isInvisibleTrimChar(it) }.coerceAtLeast(0)
                    val parentColor = resolveTextColor(boxEl)
                    if (trimmed.contains('\n')) {
                        var cursor = 0
                        val fullTrimmed = raw.trim(::isInvisibleTrimChar)
                        val shiftedAll = spans.mapNotNull { sp ->
                            val ns = (sp.start - leadingTrim).coerceIn(0, fullTrimmed.length)
                            val ne = (sp.end - leadingTrim).coerceIn(ns, fullTrimmed.length)
                            if (ne > ns) sp.copy(start = ns, end = ne) else null
                        }
                        val rawLines = fullTrimmed.split('\n')
                        for (rawLn in rawLines) {
                            val lnTrim = rawLn.trim(::isInvisibleTrimChar)
                            val lnLead = rawLn.indexOfFirst { !isInvisibleTrimChar(it) }.coerceAtLeast(0)
                            val lineStart = cursor + lnLead
                            val lineEnd = lineStart + lnTrim.length
                            if (lnTrim.isNotEmpty()) {
                                val lineSpans = shiftedAll.mapNotNull { sp ->
                                    val s = maxOf(sp.start, lineStart) - lineStart
                                    val e = minOf(sp.end, lineEnd) - lineStart
                                    if (e > s) sp.copy(start = s, end = e) else null
                                }
                                inner.add(
                                    EpubBlock.Paragraph(
                                        chapterIndex = chapterIndex,
                                        text = lnTrim,
                                        spans = lineSpans,
                                        fontFamily = resolveElementFont(boxEl),
                                        isCentered = isCenteredElement(boxEl),
                                        defaultTextColorArgb = parentColor
                                    )
                                )
                            }
                            cursor += rawLn.length + 1
                        }
                    } else {
                        val adjusted = spans.mapNotNull { sp ->
                            val ns = (sp.start - leadingTrim).coerceIn(0, trimmed.length)
                            val ne = (sp.end - leadingTrim).coerceIn(ns, trimmed.length)
                            if (ne > ns) sp.copy(start = ns, end = ne) else null
                        }
                        inner.add(
                            EpubBlock.Paragraph(
                                chapterIndex = chapterIndex,
                                text = trimmed,
                                spans = adjusted,
                                fontFamily = resolveElementFont(boxEl),
                                isCentered = isCenteredElement(boxEl),
                                defaultTextColorArgb = parentColor
                            )
                        )
                    }
                }
            }
            return boxTitle to inner
        }

        fun walk(container: Element, parentStyle: CssResolvedStyle = bodyStyle) {
            for (child in container.children()) {
                val tag = child.tagName().lowercase()
                if (tag in setOf("script", "style", "noscript", "head", "meta", "link")) continue
                if (child.hasAttr("hidden") || child.hasClass("hidden-tag")) continue
                val childStyle = EpubCssCascadeEngine.resolveElementStyle(child, effectiveSheet, parentStyle)
                if (childStyle.isHidden) continue
                queueElementAnchorIds(child)
                val blocksBefore = blocks.size
                when (tag) {
                    "h1", "h2", "h3", "h4", "h5", "h6" -> {
                        val (rawTxt, rawSpans) = extractFormattedText(
                            element = child,
                            cssStyles = effectiveCssStyles,
                            defaultMonospace = false,
                            stylesheet = effectiveSheet,
                            parentStyle = childStyle,
                            preserveWhitespace = childStyle.preservesWhitespace
                        )
                        val txt = rawTxt.trim(::isInvisibleTrimChar)
                        if (txt.isNotBlank()) {
                            val lead = rawTxt.indexOfFirst { !isInvisibleTrimChar(it) }.coerceAtLeast(0)
                            val headingSpans = rawSpans.mapNotNull { sp ->
                                val ns = (sp.start - lead).coerceIn(0, txt.length)
                                val ne = (sp.end - lead).coerceIn(ns, txt.length)
                                if (ne > ns) sp.copy(start = ns, end = ne) else null
                            }
                            val idx = blocks.size
                            recordAnchors(child, idx)
                            val level = tag.substring(1).toIntOrNull() ?: 2
                            val hAlign = if (childStyle.explicitTextAlign && childStyle.textAlign != null) {
                                childStyle.textAlign
                            } else {
                                resolveTextAlign(child)
                            }
                            emitBlock(
                                EpubBlock.Heading(
                                    chapterIndex = chapterIndex,
                                    level = level,
                                    text = txt,
                                    fontFamily = childStyle.fontFamily ?: resolveElementFont(child),
                                    isCentered = hAlign == "center",
                                    spans = headingSpans,
                                    textAlign = hAlign,
                                    fontSizeScale = childStyle.fontSizeScale,
                                    letterSpacingEm = childStyle.letterSpacingEm,
                                    textTransform = childStyle.textTransform?.takeIf { it != "none" },
                                    isItalic = childStyle.isItalic == true,
                                    textColorArgb = childStyle.textColorArgb?.takeIf { !isNeutralBlackOrWhite(it) } ?: resolveTextColor(child),
                                    darkTextColorArgb = childStyle.darkTextColorArgb,
                                    marginTopEm = childStyle.marginTopEm,
                                    marginBottomEm = childStyle.marginBottomEm,
                                    borderBottomWidthDp = if (childStyle.borderBottom.isVisible) childStyle.borderBottom.widthDp else 0f,
                                    borderBottomColorArgb = childStyle.borderBottom.colorArgb,
                                    darkBorderColorArgb = childStyle.darkBorderColorArgb
                                )
                            )
                            totalWords += countWords(txt)
                            totalChars += txt.length
                        }
                        child.select("img").forEach { img -> registerImage(img.attr("src"), img.attr("alt"), img.attr("style"), img.attr("width"), img.attr("height")) }
                    }
                    "hr" -> emitBlock(
                        EpubBlock.Divider(
                            chapterIndex = chapterIndex,
                            widthFraction = childStyle.widthFraction ?: 0.65f,
                            borderStyle = if (childStyle.borderTop.isVisible) childStyle.borderTop.style else "solid",
                            colorArgb = childStyle.borderTop.colorArgb ?: childStyle.borderBottom.colorArgb ?: childStyle.textColorArgb
                        )
                    )
                    "img" -> registerImage(child.attr("src"), child.attr("alt"), child.attr("style"), child.attr("width"), child.attr("height"))
                    "svg" -> child.select("image").forEach { img ->
                        registerImage(img.attr("xlink:href").ifBlank { img.attr("href") }, "")
                    }
                    "figure" -> {
                        val cap = child.selectFirst("figcaption")?.text()?.trim().orEmpty()
                        child.select("img").forEach { img ->
                            registerImage(
                                rawSrc = img.attr("src"),
                                altCaption = cap.ifBlank { img.attr("alt") },
                                styleAttr = img.attr("style"),
                                widthAttr = img.attr("width"),
                                heightAttr = img.attr("height"),
                                explicitCaption = cap
                            )
                        }
                        child.select("svg image").forEach { img ->
                            registerImage(
                                rawSrc = img.attr("xlink:href").ifBlank { img.attr("href") },
                                altCaption = cap,
                                explicitCaption = cap
                            )
                        }
                    }
                    "table" -> {
                        val tableCaption = child.selectFirst("caption")?.text()?.trim()?.takeIf { it.isNotBlank() }
                        val trs = child.select("tr")
                        val parsedPlainRows = ArrayList<List<String>>()
                        val parsedRichRows = ArrayList<List<EpubTableCell>>()
                        var headerRows = 0
                        trs.forEachIndexed { rIdx, tr ->
                            val trStyle = EpubCssCascadeEngine.resolveElementStyle(tr, effectiveSheet, childStyle)
                            if (trStyle.isHidden) return@forEachIndexed
                            val inThead = tr.parent()?.tagName()?.equals("thead", ignoreCase = true) == true
                            val cellEls = tr.children().filter { it.tagName().equals("th", true) || it.tagName().equals("td", true) }
                            val plainRow = ArrayList<String>()
                            val richRow = ArrayList<EpubTableCell>()
                            var allHeader = cellEls.isNotEmpty()
                            for (cellEl in cellEls) {
                                val cellStyle = EpubCssCascadeEngine.resolveElementStyle(cellEl, effectiveSheet, trStyle)
                                val isTh = inThead || cellEl.tagName().equals("th", ignoreCase = true)
                                if (!isTh) allHeader = false
                                val (rawC, spansC) = extractFormattedText(
                                    element = cellEl,
                                    cssStyles = effectiveCssStyles,
                                    defaultMonospace = false,
                                    stylesheet = effectiveSheet,
                                    parentStyle = cellStyle,
                                    preserveWhitespace = cellStyle.preservesWhitespace
                                )
                                val trimmedC = rawC.trim(::isInvisibleTrimChar)
                                val leadC = rawC.indexOfFirst { !isInvisibleTrimChar(it) }.coerceAtLeast(0)
                                val adjSpans = spansC.mapNotNull { sp ->
                                    val ns = (sp.start - leadC).coerceIn(0, trimmedC.length)
                                    val ne = (sp.end - leadC).coerceIn(ns, trimmedC.length)
                                    if (ne > ns) sp.copy(start = ns, end = ne) else null
                                }
                                val colSpan = cellEl.attr("colspan").trim().toIntOrNull()?.coerceIn(1, 6) ?: 1
                                val cellAlign = if (cellStyle.explicitTextAlign) cellStyle.textAlign else null
                                if (trimmedC.isNotEmpty()) {
                                    plainRow.add(trimmedC)
                                    richRow.add(
                                        EpubTableCell(
                                            text = trimmedC,
                                            spans = adjSpans,
                                            isHeader = isTh,
                                            textAlign = cellAlign,
                                            colSpan = colSpan,
                                            backgroundColorArgb = cellStyle.backgroundColorArgb,
                                            textColorArgb = cellStyle.textColorArgb?.takeIf { !isNeutralBlackOrWhite(it) }
                                        )
                                    )
                                }
                            }
                            if (plainRow.isNotEmpty()) {
                                if (allHeader && parsedPlainRows.size == headerRows) headerRows++
                                parsedPlainRows.add(plainRow)
                                parsedRichRows.add(richRow)
                            }
                        }
                        if (parsedPlainRows.isNotEmpty()) {
                            val idx = blocks.size
                            recordAnchors(child, idx)
                            val maxCols = parsedPlainRows.maxOfOrNull { it.size } ?: 1
                            if (maxCols == 1) {
                                // Single-column bordered table is commonly used for LitRPG System/Scenario boxes!
                                val (boxBg, boxBorder, boxText) = resolveBoxColors(child)
                                val boxLines = parsedRichRows.flatten().map { cell ->
                                    EpubBlock.Paragraph(
                                        chapterIndex = chapterIndex,
                                        text = cell.text,
                                        spans = cell.spans,
                                        isCentered = cell.textAlign == "center" || isCenteredElement(child),
                                        isRightAligned = cell.textAlign == "right",
                                        explicitAlign = cell.textAlign,
                                        suppressIndent = true,
                                        isBold = cell.isHeader,
                                        defaultTextColorArgb = cell.textColorArgb
                                    )
                                }
                                emitBlock(
                                    EpubBlock.StyledBox(
                                        chapterIndex = chapterIndex,
                                        title = tableCaption,
                                        lines = boxLines,
                                        isCentered = childStyle.textAlign == "center" || isCenteredElement(child),
                                        backgroundColorArgb = childStyle.backgroundColorArgb ?: boxBg,
                                        darkBackgroundColorArgb = childStyle.darkBackgroundColorArgb,
                                        borderColorArgb = childStyle.primaryBorderColorArgb ?: boxBorder,
                                        darkBorderColorArgb = childStyle.darkBorderColorArgb,
                                        textColorArgb = childStyle.textColorArgb?.takeIf { !isNeutralBlackOrWhite(it) } ?: boxText,
                                        darkTextColorArgb = childStyle.darkTextColorArgb?.takeIf { !isNeutralBlackOrWhite(it) },
                                        borderRadiusDp = childStyle.borderRadiusDp.takeIf { it > 0f } ?: 4f
                                    )
                                )
                            } else {
                                emitBlock(
                                    EpubBlock.Table(
                                        chapterIndex = chapterIndex,
                                        rows = parsedPlainRows,
                                        caption = tableCaption,
                                        headerRowCount = headerRows,
                                        richRows = parsedRichRows
                                    )
                                )
                            }
                            parsedPlainRows.flatten().forEach { cell ->
                                totalWords += countWords(cell)
                                totalChars += cell.length
                            }
                        }
                    }
                    "p", "li", "pre", "dt", "dd" -> {
                        val nestedLists = if (tag == "li") {
                            child.children().filter { it.tagName().lowercase() in setOf("ol", "ul") }
                        } else emptyList()
                        val prefix = if (tag == "li") {
                            resolveListMarker(child, child.parent()?.tagName()?.lowercase(), childStyle.listStyleType)
                        } else null
                        if (nestedLists.isNotEmpty()) {
                            // Clone <li> without nested <ol>/<ul> so nested HTML TOC entries stay separate clickable rows!
                            val liHead = child.clone()
                            liHead.children().filter { it.tagName().lowercase() in setOf("ol", "ul") }.forEach { it.remove() }
                            val para = buildParagraphBlock(el = liHead, listPrefix = prefix, resolvedStyle = childStyle)
                            if (para != null) {
                                val idx = blocks.size
                                recordAnchors(liHead, idx)
                                emitBlock(para)
                                totalWords += countWords(para.text)
                                totalChars += para.text.length
                            }
                            nestedLists.forEach { walk(it, childStyle) }
                        } else {
                            val imgs = child.select("img")
                            val svgImgs = child.select("svg image")
                            val para = buildParagraphBlock(
                                el = child,
                                defaultMonospace = tag == "pre",
                                listPrefix = prefix,
                                resolvedStyle = childStyle
                            )
                            if (para != null) {
                                val idx = blocks.size
                                recordAnchors(child, idx)
                                emitBlock(para)
                                totalWords += countWords(para.text)
                                totalChars += para.text.length
                            }
                            imgs.forEach { img -> registerImage(img.attr("src"), img.attr("alt"), img.attr("style"), img.attr("width"), img.attr("height")) }
                            svgImgs.forEach { img -> registerImage(img.attr("xlink:href").ifBlank { img.attr("href") }, "") }
                        }
                    }
                    "a", "span", "strong", "b", "em", "i", "center" -> {
                        val nestedImgs = child.select("img")
                        val nestedSvgImgs = child.select("svg image, image")
                        if (nestedImgs.isNotEmpty() || nestedSvgImgs.isNotEmpty()) {
                            walk(child, childStyle)
                        } else {
                            val para = buildParagraphBlock(child, resolvedStyle = childStyle)
                            if (para != null) {
                                val idx = blocks.size
                                recordAnchors(child, idx)
                                emitBlock(para)
                                totalWords += countWords(para.text)
                                totalChars += para.text.length
                            }
                        }
                    }
                    "div", "section", "article", "main", "nav", "header", "footer", "aside", "blockquote", "fieldset", "ul", "ol", "dl" -> {
                        val isFootnoteAside = tag == "aside" && (
                            child.attr("epub:type").contains("footnote", true) ||
                                child.id().startsWith("note", true) ||
                                child.id().startsWith("fn", true)
                            )
                        if (isFootnoteAside) {
                            val fnParas = child.select("p").mapNotNull { p ->
                                buildParagraphBlock(p, isFootnote = true, resolvedStyle = EpubCssCascadeEngine.resolveElementStyle(p, effectiveSheet, childStyle))
                            }.ifEmpty {
                                listOfNotNull(buildParagraphBlock(child, isFootnote = true, resolvedStyle = childStyle))
                            }
                            fnParas.forEach { fp ->
                                val idx = blocks.size
                                recordAnchors(child, idx)
                                emitBlock(fp)
                                totalWords += countWords(fp.text)
                                totalChars += fp.text.length
                            }
                            continue
                        }
                        val cssDefinesBox = (childStyle.hasAnyBorder || childStyle.backgroundColorArgb != null) &&
                            tag in setOf("div", "section", "aside", "blockquote", "fieldset") &&
                            child.text().trim().length in 1..4500 &&
                            (childStyle.hasAnyBorder || child.select("p").size <= 20)
                        val treatAsStyledBox = isStyledBoxElement(child, effectiveCssStyles) || cssDefinesBox
                        if (tag == "blockquote" && !treatAsStyledBox && child.select("img, svg, image").isEmpty()) {
                            val bqParas = child.select("p").mapNotNull { p ->
                                buildParagraphBlock(p, isBlockquote = true, resolvedStyle = EpubCssCascadeEngine.resolveElementStyle(p, effectiveSheet, childStyle))
                            }.ifEmpty {
                                listOfNotNull(buildParagraphBlock(child, isBlockquote = true, resolvedStyle = childStyle))
                            }
                            if (bqParas.isNotEmpty()) {
                                bqParas.forEach { bp ->
                                    val idx = blocks.size
                                    recordAnchors(child, idx)
                                    emitBlock(bp)
                                    totalWords += countWords(bp.text)
                                    totalChars += bp.text.length
                                }
                                continue
                            }
                        }
                        if (treatAsStyledBox) {
                            val (boxTitle, boxLines) = extractBoxTitleAndParagraphs(child)
                            if (boxTitle != null || boxLines.isNotEmpty()) {
                                val idx = blocks.size
                                recordAnchors(child, idx)
                                val (boxBg, boxBorder, boxText) = resolveBoxColors(child)
                                val leftOnly = childStyle.hasLeftBorderOnly || (!childStyle.hasAnyBorder && isLeftBorderOnlyBox(child))
                                val effBorderStyle = listOf(
                                    childStyle.borderLeft.style,
                                    childStyle.borderTop.style,
                                    childStyle.borderBottom.style,
                                    childStyle.borderRight.style
                                ).firstOrNull { it != "none" && it != "hidden" } ?: "solid"
                                emitBlock(
                                    EpubBlock.StyledBox(
                                        chapterIndex = chapterIndex,
                                        title = boxTitle,
                                        lines = boxLines,
                                        isCentered = (childStyle.explicitTextAlign && childStyle.textAlign == "center") ||
                                            (!childStyle.explicitTextAlign && isCenteredElement(child)),
                                        backgroundColorArgb = childStyle.backgroundColorArgb ?: boxBg,
                                        darkBackgroundColorArgb = childStyle.darkBackgroundColorArgb,
                                        borderColorArgb = childStyle.primaryBorderColorArgb ?: boxBorder,
                                        darkBorderColorArgb = childStyle.darkBorderColorArgb,
                                        textColorArgb = childStyle.textColorArgb?.takeIf { !isNeutralBlackOrWhite(it) } ?: boxText,
                                        darkTextColorArgb = childStyle.darkTextColorArgb?.takeIf { !isNeutralBlackOrWhite(it) },
                                        isLeftBorderOnly = leftOnly,
                                        borderTopDp = if (childStyle.hasAnyBorder) childStyle.borderTop.widthDp else if (leftOnly) 0f else 1f,
                                        borderBottomDp = if (childStyle.hasAnyBorder) childStyle.borderBottom.widthDp else if (leftOnly) 0f else 1f,
                                        borderLeftDp = if (childStyle.hasAnyBorder) childStyle.borderLeft.widthDp else if (leftOnly) 3f else 1f,
                                        borderRightDp = if (childStyle.hasAnyBorder) childStyle.borderRight.widthDp else if (leftOnly) 0f else 1f,
                                        borderStyle = effBorderStyle,
                                        borderRadiusDp = childStyle.borderRadiusDp.takeIf { it > 0f } ?: if (leftOnly) 4f else 4f,
                                        fontFamily = childStyle.fontFamily ?: resolveElementFont(child),
                                        isItalic = childStyle.isItalic == true,
                                        fontSizeScale = childStyle.fontSizeScale?.takeIf { it !in 0.94f..1.06f },
                                        marginTopEm = childStyle.marginTopEm,
                                        marginBottomEm = childStyle.marginBottomEm
                                    )
                                )
                                if (boxTitle != null) {
                                    totalWords += countWords(boxTitle)
                                    totalChars += boxTitle.length
                                }
                                boxLines.forEach { ln ->
                                    totalWords += countWords(ln.text)
                                    totalChars += ln.text.length
                                }
                                // Preserve any embedded illustrations inside the box right after it
                                child.select("img").forEach { img -> registerImage(img.attr("src"), img.attr("alt"), img.attr("style"), img.attr("width"), img.attr("height")) }
                                child.select("svg image").forEach { img -> registerImage(img.attr("xlink:href").ifBlank { img.attr("href") }, "") }
                                continue
                            }
                        }
                        val hasBlockChildren = child.children().any {
                            it.tagName().lowercase() in setOf(
                                "p", "div", "section", "article", "main", "nav", "header", "footer", "aside",
                                "h1", "h2", "h3", "h4", "h5", "h6",
                                "blockquote", "ul", "ol", "dl", "dt", "dd", "li", "figure",
                                "hr", "img", "svg", "image", "pre", "table", "fieldset", "center"
                            )
                        } || child.selectFirst("img, svg, image") != null
                        if (hasBlockChildren) {
                            walk(child, childStyle)
                        } else {
                            val para = buildParagraphBlock(child, resolvedStyle = childStyle)
                            if (para != null) {
                                val idx = blocks.size
                                recordAnchors(child, idx)
                                emitBlock(para)
                                totalWords += countWords(para.text)
                                totalChars += para.text.length
                            }
                        }
                    }
                    else -> {
                        if (child.children().isNotEmpty()) walk(child, childStyle)
                    }
                }
                // Empty containers / <p><a id="..."/></p> that emitted no block still preserve
                // descendant anchor IDs so they bind to the very next emitted block.
                if (blocks.size == blocksBefore) {
                    queueElementAnchorIds(child, includeDescendants = true)
                }
            }
        }

        queueElementAnchorIds(body)
        walk(body, bodyStyle)

        if (blocks.isEmpty()) {
            val rawText = body.text().trim()
            if (rawText.isNotBlank()) {
                emitBlock(EpubBlock.Paragraph(chapterIndex, rawText))
                totalWords += countWords(rawText)
                totalChars += rawText.length
            }
        }
        if (pendingAnchorIds.isNotEmpty() && blocks.isNotEmpty()) {
            flushPendingAnchors(blocks.lastIndex)
        }

        return ParsedChapterContent(
            chapterIndex = chapterIndex,
            title = chapterTitle,
            blocks = blocks,
            wordCount = totalWords,
            charCount = totalChars,
            footnotesById = footnotesById,
            anchorToBlockIndex = anchorToBlock
        )
    }

    fun extractFormattedText(
        element: Element,
        cssStyles: Map<String, CssClassStyleInfo>,
        defaultMonospace: Boolean = false,
        stylesheet: EpubCssStylesheet = EpubCssStylesheet.EMPTY,
        parentStyle: CssResolvedStyle? = null,
        preserveWhitespace: Boolean = defaultMonospace
    ): Pair<String, List<EpubTextSpan>> {
        val sb = StringBuilder()
        val spans = ArrayList<EpubTextSpan>()

        fun walk(
            node: Node,
            italic: Boolean,
            bold: Boolean,
            underline: Boolean,
            strike: Boolean,
            mono: Boolean,
            isSup: Boolean,
            isSub: Boolean,
            isSmallCaps: Boolean,
            colorArgb: Int?,
            darkColorArgb: Int?,
            bgColorArgb: Int?,
            sizeScale: Float?,
            letterSpacingEm: Float?,
            textTransform: String?,
            ff: String?,
            linkHref: String?,
            keepWs: Boolean,
            curParentStyle: CssResolvedStyle?
        ) {
            when (node) {
                is TextNode -> {
                    val raw = if (keepWs) {
                        node.wholeText.replace("\r\n", "\n").replace('\r', '\n')
                    } else {
                        node.wholeText.replace('\r', ' ').replace('\n', ' ')
                    }
                    if (raw.isEmpty()) return
                    val normalized0 = if (keepWs) raw else raw.replace(Regex("\\s+"), " ")
                    val normalized = if (!keepWs && sb.isNotEmpty() && sb.last() == '\n') {
                        normalized0.trimStart(' ', '\t')
                    } else {
                        normalized0
                    }
                    if (normalized.isEmpty()) return
                    val start = sb.length
                    sb.append(normalized)
                    val end = sb.length
                    if (end > start && (italic || bold || underline || strike || mono || isSup || isSub || isSmallCaps || colorArgb != null || darkColorArgb != null || bgColorArgb != null || sizeScale != null || letterSpacingEm != null || textTransform != null || ff != null || linkHref != null)) {
                        spans.add(
                            EpubTextSpan(
                                start = start,
                                end = end,
                                italic = italic,
                                bold = bold,
                                underline = underline,
                                strikethrough = strike,
                                monospace = mono,
                                isSuperscript = isSup,
                                isSubscript = isSub,
                                isSmallCaps = isSmallCaps,
                                textColorArgb = colorArgb,
                                darkTextColorArgb = darkColorArgb,
                                backgroundColorArgb = bgColorArgb,
                                fontSizeScale = sizeScale,
                                letterSpacingEm = letterSpacingEm,
                                textTransform = textTransform,
                                fontFamily = ff,
                                linkHref = linkHref
                            )
                        )
                    }
                }
                is Element -> {
                    val tag = node.tagName().lowercase()
                    if (tag == "br") {
                        sb.append('\n')
                        return
                    }
                    if (tag in setOf("script", "style", "img", "svg", "rt", "rp")) return
                    val isRootEl = node === element
                    val nodeStyle = if (isRootEl && curParentStyle != null) {
                        curParentStyle
                    } else if (!stylesheet.isEmpty || node.hasAttr("style")) {
                        EpubCssCascadeEngine.resolveElementStyle(node, stylesheet, curParentStyle)
                    } else null
                    if (!isRootEl && nodeStyle?.isHidden == true) return

                    val style = node.attr("style")
                    val styleLower = style.lowercase()
                    val classInfos = node.classNames().mapNotNull { cssStyles[it] }

                    val nextItalic = (nodeStyle?.isItalic ?: (italic || tag == "em" || tag == "i" || tag == "cite" ||
                        "font-style:italic" in styleLower || "font-style: italic" in styleLower)) ||
                        classInfos.any { it.isItalic }
                    val nextBold = (if (nodeStyle?.fontWeight != null) nodeStyle.isBold else (bold || tag == "strong" || tag == "b" ||
                        "font-weight:bold" in styleLower || "font-weight: bold" in styleLower)) ||
                        classInfos.any { it.isBold }
                    val nextUnderline = (nodeStyle?.isUnderline ?: (underline || tag == "u" || tag == "ins" ||
                        ("underline" in styleLower && "none" !in styleLower))) ||
                        classInfos.any { it.isUnderline }
                    val nextStrike = (nodeStyle?.isStrikethrough ?: (strike || tag in setOf("s", "del", "strike") ||
                        "line-through" in styleLower)) ||
                        classInfos.any { it.isStrikethrough }
                    val nextMono = mono || tag == "code" || tag == "tt" || tag == "kbd" || tag == "pre" || tag == "samp"
                    val nextSup = isSup || tag == "sup" || nodeStyle?.isSuperscript == true ||
                        "vertical-align:super" in styleLower || "vertical-align: super" in styleLower ||
                        classInfos.any { it.isSuperscript }
                    val nextSub = isSub || tag == "sub" || nodeStyle?.isSubscript == true ||
                        "vertical-align:sub" in styleLower || "vertical-align: sub" in styleLower ||
                        classInfos.any { it.isSubscript }
                    val nextSmallCaps = (nodeStyle?.isSmallCaps ?: (isSmallCaps || tag == "small" ||
                        "small-caps" in styleLower)) ||
                        classInfos.any { it.isSmallCaps }
                    val inlineColor = CSS_COLOR_REGEX.find(style)?.groupValues?.get(1)?.let { parseCssAccentColorArgb(it) }
                    val sheetColor = if (!isRootEl) nodeStyle?.textColorArgb?.let { c ->
                        val r = (c ushr 16) and 0xFF; val g = (c ushr 8) and 0xFF; val b = c and 0xFF
                        if ((r < 35 && g < 35 && b < 35) || (r > 220 && g > 220 && b > 220)) null else c
                    } else null
                    val classColor = classInfos.firstNotNullOfOrNull { it.textColorArgb }
                    val nextColor = inlineColor ?: sheetColor ?: classColor ?: colorArgb
                    val nextDarkColor = if (!isRootEl) nodeStyle?.darkTextColorArgb ?: darkColorArgb else darkColorArgb
                    val nextBg = if (!isRootEl) {
                        nodeStyle?.backgroundColorArgb
                            ?: if (tag == "mark") 0x44F3C64F else if (tag == "code") 0x1A888888 else bgColorArgb
                    } else bgColorArgb
                    val inlineScale = parseCssFontSizeScale(style)
                    val sheetScale = if (!isRootEl) nodeStyle?.fontSizeScale?.takeIf { it !in 0.94f..1.06f } else null
                    val classScale = classInfos.firstNotNullOfOrNull { it.fontSizeScale }
                    val nextScale = inlineScale ?: sheetScale ?: classScale ?: sizeScale
                    val nextLetterSpacing = if (!isRootEl) nodeStyle?.letterSpacingEm ?: letterSpacingEm else letterSpacingEm
                    val nextTransform = nodeStyle?.textTransform?.takeIf { it != "none" } ?: textTransform
                    val inlineFf = CSS_FONT_FAMILY_REGEX.find(style)?.groupValues?.get(1)
                        ?.split(',')?.firstOrNull()?.trim()?.trim('"', '\'')
                        ?.takeIf { it.isNotBlank() }
                    val sheetFf = if (!isRootEl) nodeStyle?.fontFamily else null
                    val classFf = classInfos.firstNotNullOfOrNull { it.fontFamily }
                    val nextFf = inlineFf ?: sheetFf ?: classFf ?: ff
                    val nextLink = if (tag == "a") {
                        node.attr("href").trim().takeIf { it.isNotBlank() } ?: linkHref
                    } else linkHref
                    val nextKeepWs = keepWs || tag == "pre" || nodeStyle?.preservesWhitespace == true
                    val isBlockInlineChild = !isRootEl && nodeStyle?.display == "block"
                    if (isBlockInlineChild && sb.isNotEmpty() && sb.last() != '\n') {
                        while (sb.isNotEmpty() && sb.last() == ' ') sb.deleteCharAt(sb.length - 1)
                        if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                    }
                    val beforeLen = sb.length
                    for (child in node.childNodes()) {
                        walk(
                            child,
                            nextItalic,
                            nextBold,
                            nextUnderline,
                            nextStrike,
                            nextMono,
                            nextSup,
                            nextSub,
                            nextSmallCaps,
                            nextColor,
                            nextDarkColor,
                            nextBg,
                            nextScale,
                            nextLetterSpacing,
                            nextTransform,
                            nextFf,
                            nextLink,
                            nextKeepWs,
                            nodeStyle ?: curParentStyle
                        )
                    }
                    if (isBlockInlineChild && sb.length > beforeLen && sb.last() != '\n') {
                        sb.append('\n')
                    }
                }
            }
        }

        walk(
            element,
            false,
            false,
            false,
            false,
            defaultMonospace,
            false,
            false,
            false,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            preserveWhitespace,
            parentStyle
        )
        return sb.toString() to spans
    }

    fun countWords(text: String): Int {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0
        return WORD_SPLIT_REGEX.split(trimmed).count { it.isNotBlank() }
    }
}
