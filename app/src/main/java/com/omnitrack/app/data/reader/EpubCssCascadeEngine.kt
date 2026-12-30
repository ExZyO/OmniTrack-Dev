package com.omnitrack.app.data.reader

import org.jsoup.nodes.Element

/**
 * Full-featured, fast, pure-JVM W3C CSS cascade engine for OmniTrack's Native EPUB Reader.
 *
 * Supports:
 * - Balanced-brace parsing including nested `@media (prefers-color-scheme: dark)` blocks
 * - Selector specificity `(id, class/attr/pseudo, tag, order)` and `!important`
 * - Full CSS selectors via pre-indexed rightmost key + Jsoup DOM matcher (`tag`, `.cls`, `#id`,
 *   `tag.cls`, `A B`, `A > B`, `A + B`, `A ~ B`, `[attr]`, `:first-child`, `:not(...)`)
 * - `::first-letter` drop-cap selector detection
 * - Inheritance of typographic properties across DOM ancestors
 * - Complete box-model, border (per-side width/style/color + radius), alignment, indent,
 *   spacing, font-family, font-size (em/rem/%/px/pt/keywords), weight, style, small-caps,
 *   letter-spacing, line-height, text-transform, white-space, list-style, visibility, and width.
 */
data class CssBorderSide(
    val widthDp: Float = 0f,
    val style: String = "none", // none, solid, dashed, dotted, double
    val colorArgb: Int? = null
) {
    val isVisible: Boolean get() = widthDp > 0.05f && style != "none" && style != "hidden"
}

data class CssResolvedStyle(
    val display: String? = null, // none, block, inline, etc.
    val visibility: String? = null, // hidden, visible
    val fontFamily: String? = null,
    val fontSizeScale: Float? = null, // relative to body 1.0em
    val fontWeight: Int? = null, // 400 normal, 700 bold, etc.
    val isItalic: Boolean? = null,
    val isUnderline: Boolean? = null,
    val isStrikethrough: Boolean? = null,
    val isSuperscript: Boolean = false,
    val isSubscript: Boolean = false,
    val isSmallCaps: Boolean? = null,
    val textTransform: String? = null, // uppercase, lowercase, capitalize, none
    val letterSpacingEm: Float? = null,
    val lineHeightScale: Float? = null,
    val textAlign: String? = null, // left, right, center, justify
    val explicitTextAlign: Boolean = false,
    val textIndentEm: Float? = null, // 0f means explicitly suppressed indent
    val hyphens: String? = null, // auto, manual, none
    val whiteSpace: String? = null, // pre, pre-wrap, nowrap, normal
    val listStyleType: String? = null, // none, disc, circle, square, decimal, lower-roman, upper-roman, lower-alpha, upper-alpha
    val textColorArgb: Int? = null,
    val darkTextColorArgb: Int? = null,
    val backgroundColorArgb: Int? = null,
    val darkBackgroundColorArgb: Int? = null,
    val marginTopEm: Float? = null,
    val marginBottomEm: Float? = null,
    val marginLeftEm: Float? = null,
    val marginRightEm: Float? = null,
    val paddingTopEm: Float? = null,
    val paddingBottomEm: Float? = null,
    val paddingLeftEm: Float? = null,
    val paddingRightEm: Float? = null,
    val borderTop: CssBorderSide = CssBorderSide(),
    val borderBottom: CssBorderSide = CssBorderSide(),
    val borderLeft: CssBorderSide = CssBorderSide(),
    val borderRight: CssBorderSide = CssBorderSide(),
    val darkBorderColorArgb: Int? = null,
    val borderRadiusDp: Float = 0f,
    val widthFraction: Float? = null, // e.g., hr { width: 35% } -> 0.35f
    val hasDropCapFirstLetter: Boolean = false,
    val dropCapColorArgb: Int? = null,
    val dropCapDarkColorArgb: Int? = null,
    val dropCapFontSizeEm: Float? = null
) {
    val isHidden: Boolean get() = display == "none" || visibility == "hidden"
    val isBold: Boolean get() = (fontWeight ?: 400) >= 600
    val hasAnyBorder: Boolean get() = borderTop.isVisible || borderBottom.isVisible || borderLeft.isVisible || borderRight.isVisible
    val hasLeftBorderOnly: Boolean get() = borderLeft.isVisible && !borderTop.isVisible && !borderBottom.isVisible && !borderRight.isVisible
    val hasFullBoxBorder: Boolean get() = borderTop.isVisible && borderBottom.isVisible && borderLeft.isVisible && borderRight.isVisible
    val primaryBorderColorArgb: Int? get() =
        borderLeft.colorArgb ?: borderTop.colorArgb ?: borderBottom.colorArgb ?: borderRight.colorArgb
    val preservesWhitespace: Boolean get() = whiteSpace == "pre" || whiteSpace == "pre-wrap" || whiteSpace == "break-spaces"
}

data class CssDeclaration(
    val property: String,
    val value: String,
    val important: Boolean
)

data class CssRuleEntry(
    val selector: String,
    val specificity: Int, // packed (ids << 20) | (classes << 10) | tags
    val order: Int,
    val declarations: List<CssDeclaration>,
    val darkModeOnly: Boolean = false,
    val isFirstLetterPseudo: Boolean = false,
    val fastTagKey: String? = null,
    val fastClassKey: String? = null,
    val fastIdKey: String? = null
)

class EpubCssStylesheet(
    val rules: List<CssRuleEntry>,
    val legacyClassMap: Map<String, CssClassStyleInfo> = emptyMap()
) {
    private val rulesByTag = HashMap<String, MutableList<CssRuleEntry>>()
    private val rulesByClass = HashMap<String, MutableList<CssRuleEntry>>()
    private val rulesById = HashMap<String, MutableList<CssRuleEntry>>()
    private val universalRules = ArrayList<CssRuleEntry>()

    init {
        for (rule in rules) {
            when {
                rule.fastIdKey != null -> rulesById.getOrPut(rule.fastIdKey) { ArrayList() }.add(rule)
                rule.fastClassKey != null -> rulesByClass.getOrPut(rule.fastClassKey) { ArrayList() }.add(rule)
                rule.fastTagKey != null -> rulesByTag.getOrPut(rule.fastTagKey) { ArrayList() }.add(rule)
                else -> universalRules.add(rule)
            }
        }
    }

    val isEmpty: Boolean get() = rules.isEmpty()

    fun mergeWith(extra: EpubCssStylesheet): EpubCssStylesheet {
        if (extra.isEmpty) return this
        if (this.isEmpty) return extra
        val baseOffset = rules.size
        val shifted = extra.rules.map { it.copy(order = it.order + baseOffset) }
        val mergedLegacy = HashMap<String, CssClassStyleInfo>(legacyClassMap.size + extra.legacyClassMap.size).apply {
            putAll(legacyClassMap)
            putAll(extra.legacyClassMap)
        }
        return EpubCssStylesheet(rules + shifted, mergedLegacy)
    }

    internal fun candidateRulesFor(el: Element): List<CssRuleEntry> {
        if (rules.isEmpty()) return emptyList()
        val out = ArrayList<CssRuleEntry>(8)
        val id = el.id().trim()
        if (id.isNotEmpty()) rulesById[id]?.let { out.addAll(it) }
        for (cls in el.classNames()) {
            rulesByClass[cls]?.let { out.addAll(it) }
        }
        rulesByTag[el.tagName().lowercase()]?.let { out.addAll(it) }
        if (universalRules.isNotEmpty()) out.addAll(universalRules)
        return out
    }

    companion object {
        val EMPTY = EpubCssStylesheet(emptyList())
    }
}

object EpubCssCascadeEngine {

    private val COMMENT_REGEX = Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL)
    private val RGB_REGEX = Regex("""rgba?\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})(?:\s*,\s*([0-9.]+))?\s*\)""", RegexOption.IGNORE_CASE)
    private val LENGTH_REGEX = Regex("""^(-?[0-9]*\.?[0-9]+)\s*(em|rem|px|pt|%|ex|ch)?$""", RegexOption.IGNORE_CASE)
    private val COLOR_TOKEN_REGEX = Regex("""#[0-9a-fA-F]{3,8}|rgba?\([^)]+\)|\b[a-zA-Z]{3,}\b""")
    private val ID_SEL_REGEX = Regex("""#[a-zA-Z_-][a-zA-Z0-9_-]*""")
    private val CLASS_ATTR_PSEUDO_REGEX = Regex("""\.[a-zA-Z_-][a-zA-Z0-9_-]*|\[[^\]]+\]|:[a-zA-Z-]+(?:\([^)]*\))?""")
    private val TAG_SEL_REGEX = Regex("""(?:^|[\s>+~])([a-zA-Z][a-zA-Z0-9_-]*)""")

    private val BORDER_STYLE_KEYWORDS = setOf("solid", "dashed", "dotted", "double", "groove", "ridge", "inset", "outset", "none", "hidden")
    private val BORDER_WIDTH_KEYWORDS = mapOf("thin" to 1f, "medium" to 1.5f, "thick" to 2.5f)

    private val NAMED_COLORS: Map<String, Int> = mapOf(
        "black" to 0xFF111111.toInt(),
        "white" to 0xFFF5F5F5.toInt(),
        "blue" to 0xFF3B82F6.toInt(),
        "royalblue" to 0xFF4169E1.toInt(),
        "dodgerblue" to 0xFF1E90FF.toInt(),
        "cornflowerblue" to 0xFF6495ED.toInt(),
        "steelblue" to 0xFF4682B4.toInt(),
        "deepskyblue" to 0xFF00BFFF.toInt(),
        "skyblue" to 0xFF87CEEB.toInt(),
        "navy" to 0xFF4F7CAC.toInt(),
        "darkblue" to 0xFF2B4C8C.toInt(),
        "indigo" to 0xFF6366F1.toInt(),
        "red" to 0xFFEF4444.toInt(),
        "crimson" to 0xFFDC143C.toInt(),
        "firebrick" to 0xFFB22222.toInt(),
        "darkred" to 0xFFC53030.toInt(),
        "maroon" to 0xFFB83240.toInt(),
        "coral" to 0xFFFF7F50.toInt(),
        "tomato" to 0xFFFF6347.toInt(),
        "salmon" to 0xFFFA8072.toInt(),
        "pink" to 0xFFF472B6.toInt(),
        "hotpink" to 0xFFFF69B4.toInt(),
        "deeppink" to 0xFFFF1493.toInt(),
        "green" to 0xFF22C55E.toInt(),
        "forestgreen" to 0xFF228B22.toInt(),
        "seagreen" to 0xFF2E8B57.toInt(),
        "limegreen" to 0xFF32CD32.toInt(),
        "darkgreen" to 0xFF2F855A.toInt(),
        "olive" to 0xFF808000.toInt(),
        "purple" to 0xFFA855F7.toInt(),
        "mediumpurple" to 0xFF9370DB.toInt(),
        "blueviolet" to 0xFF8A2BE2.toInt(),
        "violet" to 0xFF8B5CF6.toInt(),
        "plum" to 0xFFDDA0DD.toInt(),
        "orchid" to 0xFFDA70D6.toInt(),
        "orange" to 0xFFF97316.toInt(),
        "darkorange" to 0xFFFF8C00.toInt(),
        "gold" to 0xFFEAB308.toInt(),
        "goldenrod" to 0xFFDAA520.toInt(),
        "amber" to 0xFFF59E0B.toInt(),
        "yellow" to 0xFFEAB308.toInt(),
        "teal" to 0xFF14B8A6.toInt(),
        "darkcyan" to 0xFF008B8B.toInt(),
        "cyan" to 0xFF06B6D4.toInt(),
        "aqua" to 0xFF06B6D4.toInt(),
        "turquoise" to 0xFF40E0D0.toInt(),
        "magenta" to 0xFFD946EF.toInt(),
        "fuchsia" to 0xFFD946EF.toInt(),
        "brown" to 0xFFB45309.toInt(),
        "sienna" to 0xFFA0522D.toInt(),
        "chocolate" to 0xFFD2691E.toInt(),
        "peru" to 0xFFCD853F.toInt(),
        "tan" to 0xFFD2B48C.toInt(),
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
        "slategrey" to 0xFF8E9AAF.toInt(),
        "lightslategray" to 0xFF778899.toInt(),
        "darkslategray" to 0xFF475569.toInt(),
        "gainsboro" to 0xFFDCDCDC.toInt(),
        "whitesmoke" to 0xFFF5F5F5.toInt(),
        "ivory" to 0xFFFFFFF0.toInt(),
        "beige" to 0xFFF5F5DC.toInt(),
        "linen" to 0xFFFAF0E6.toInt(),
        "aliceblue" to 0xFFF0F8FF.toInt(),
        "lavender" to 0xFFE6E6FA.toInt(),
        "mintcream" to 0xFFF5FFFA.toInt()
    )

    fun parse(cssTexts: List<String>): EpubCssStylesheet {
        if (cssTexts.isEmpty()) return EpubCssStylesheet.EMPTY
        val rules = ArrayList<CssRuleEntry>(128)
        var orderCounter = 0
        for (rawCss in cssTexts) {
            if (rawCss.isBlank()) continue
            val clean = COMMENT_REGEX.replace(rawCss, " ")
            orderCounter = parseBlockIntoRules(clean, 0, clean.length, darkModeOnly = false, rules = rules, startOrder = orderCounter)
        }
        val legacy = EpubHtmlBlockParser.parseCssClassStyles(cssTexts)
        return EpubCssStylesheet(rules = rules, legacyClassMap = legacy)
    }

    private fun parseBlockIntoRules(
        css: String,
        from: Int,
        to: Int,
        darkModeOnly: Boolean,
        rules: MutableList<CssRuleEntry>,
        startOrder: Int
    ): Int {
        var order = startOrder
        var i = from
        val n = to.coerceAtMost(css.length)
        while (i < n) {
            // Skip whitespace and stray semicolons
            while (i < n && (css[i].isWhitespace() || css[i] == ';')) i++
            if (i >= n) break

            // Handle @-rules cleanly with balanced braces
            if (css[i] == '@') {
                val atStart = i
                var j = i
                var inQuote: Char? = null
                while (j < n) {
                    val ch = css[j]
                    if (inQuote != null) {
                        if (ch == '\\' && j + 1 < n) { j += 2; continue }
                        if (ch == inQuote) inQuote = null
                    } else {
                        if (ch == '"' || ch == '\'') inQuote = ch
                        else if (ch == ';' || ch == '{') break
                    }
                    j++
                }
                if (j >= n) break
                val header = css.substring(atStart, j).trim()
                if (css[j] == ';') {
                    // Statement @-rule (@charset, @namespace, @import)
                    i = j + 1
                    continue
                }
                val blockEnd = findMatchingBrace(css, j, n)
                val headerLower = header.lowercase()
                if (headerLower.startsWith("@media")) {
                    val isPrint = "print" in headerLower && "screen" !in headerLower && "all" !in headerLower
                    val isLightOnly = "prefers-color-scheme" in headerLower && "light" in headerLower && "dark" !in headerLower
                    val isDarkMedia = "prefers-color-scheme" in headerLower && "dark" in headerLower
                    if (!isPrint && !isLightOnly) {
                        order = parseBlockIntoRules(
                            css = css,
                            from = j + 1,
                            to = blockEnd,
                            darkModeOnly = darkModeOnly || isDarkMedia,
                            rules = rules,
                            startOrder = order
                        )
                    }
                } else if (headerLower.startsWith("@supports")) {
                    order = parseBlockIntoRules(
                        css = css,
                        from = j + 1,
                        to = blockEnd,
                        darkModeOnly = darkModeOnly,
                        rules = rules,
                        startOrder = order
                    )
                }
                // @font-face, @page, @keyframes are skipped here (fonts handled separately)
                i = (blockEnd + 1).coerceAtMost(n)
                continue
            }

            // Regular selector { declarations }
            val selStart = i
            var braceOpen = i
            var inQuote: Char? = null
            while (braceOpen < n) {
                val ch = css[braceOpen]
                if (inQuote != null) {
                    if (ch == '\\' && braceOpen + 1 < n) { braceOpen += 2; continue }
                    if (ch == inQuote) inQuote = null
                } else {
                    if (ch == '"' || ch == '\'') inQuote = ch
                    else if (ch == '{' || ch == '}') break
                }
                braceOpen++
            }
            if (braceOpen >= n) break
            if (css[braceOpen] == '}') {
                i = braceOpen + 1
                continue
            }
            val braceClose = findMatchingBrace(css, braceOpen, n)
            val rawSelectors = css.substring(selStart, braceOpen).trim()
            val body = css.substring(braceOpen + 1, braceClose)
            i = (braceClose + 1).coerceAtMost(n)

            if (rawSelectors.isBlank() || body.isBlank()) continue
            val declarations = parseDeclarations(body)
            if (declarations.isEmpty()) continue

            for (rawSel in splitSelectors(rawSelectors)) {
                val trimmed = rawSel.trim()
                if (trimmed.isBlank()) continue
                val isFirstLetter = trimmed.endsWith("::first-letter", true) || trimmed.endsWith(":first-letter", true)
                val cleanSel = when {
                    trimmed.endsWith("::first-letter", true) -> trimmed.dropLast("::first-letter".length).trim()
                    trimmed.endsWith(":first-letter", true) -> trimmed.dropLast(":first-letter".length).trim()
                    else -> stripUnsupportedPseudoElements(trimmed)
                }
                if (cleanSel.isBlank()) continue
                val (fId, fClass, fTag) = extractFastLookupKeys(cleanSel)
                rules.add(
                    CssRuleEntry(
                        selector = cleanSel,
                        specificity = computeSpecificity(cleanSel),
                        order = order++,
                        declarations = declarations,
                        darkModeOnly = darkModeOnly,
                        isFirstLetterPseudo = isFirstLetter,
                        fastTagKey = fTag,
                        fastClassKey = fClass,
                        fastIdKey = fId
                    )
                )
            }
        }
        return order
    }

    private fun findMatchingBrace(css: String, openIdx: Int, limit: Int): Int {
        var depth = 0
        var i = openIdx
        var inQuote: Char? = null
        while (i < limit) {
            val ch = css[i]
            if (inQuote != null) {
                if (ch == '\\' && i + 1 < limit) { i += 2; continue }
                if (ch == inQuote) inQuote = null
            } else {
                when (ch) {
                    '"', '\'' -> inQuote = ch
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            i++
        }
        return limit
    }

    private fun splitSelectors(raw: String): List<String> {
        val out = ArrayList<String>(4)
        var start = 0
        var parenDepth = 0
        var bracketDepth = 0
        var inQuote: Char? = null
        for (i in raw.indices) {
            val ch = raw[i]
            if (inQuote != null) {
                if (ch == inQuote && (i == 0 || raw[i - 1] != '\\')) inQuote = null
                continue
            }
            when (ch) {
                '"', '\'' -> inQuote = ch
                '(' -> parenDepth++
                ')' -> if (parenDepth > 0) parenDepth--
                '[' -> bracketDepth++
                ']' -> if (bracketDepth > 0) bracketDepth--
                ',' -> if (parenDepth == 0 && bracketDepth == 0) {
                    out.add(raw.substring(start, i))
                    start = i + 1
                }
            }
        }
        if (start < raw.length) out.add(raw.substring(start))
        return out
    }

    private fun stripUnsupportedPseudoElements(sel: String): String {
        val lower = sel.lowercase()
        if ("::before" in lower || "::after" in lower || ":before" in lower || ":after" in lower ||
            ":hover" in lower || ":active" in lower || ":focus" in lower || ":visited" in lower
        ) {
            // Keep `:not(:hover)` by stripping only top-level pseudo states, skip pure pseudo-element rules
            if ("::before" in lower || "::after" in lower || ":before" in lower || ":after" in lower) return ""
            if (Regex(""":(?:hover|active|focus|visited)\b""").containsMatchIn(lower) && ":not(" !in lower) return ""
        }
        // Normalize `:link` -> plain selector so `a:link` matches `a`
        return sel
            .replace(Regex(""":link\b""", RegexOption.IGNORE_CASE), "")
            .replace(Regex(""":not\(:hover\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^\*\|"""), "")
            .trim()
    }

    private fun extractFastLookupKeys(selector: String): Triple<String?, String?, String?> {
        // Inspect the rightmost simple-selector compound (after last space / > / + / ~)
        var splitIdx = -1
        var bracketDepth = 0
        var parenDepth = 0
        for (i in selector.indices) {
            when (selector[i]) {
                '[' -> bracketDepth++
                ']' -> if (bracketDepth > 0) bracketDepth--
                '(' -> parenDepth++
                ')' -> if (parenDepth > 0) parenDepth--
                ' ', '\t', '\n', '\r', '>', '+', '~' -> if (bracketDepth == 0 && parenDepth == 0) splitIdx = i
            }
        }
        val right = selector.substring(splitIdx + 1).trim()
        if (right.isEmpty() || right == "*") return Triple(null, null, null)
        // Strip :pseudo(...) and [attr] before extracting id/class/tag
        val stripped = right
            .replace(Regex("""\[[^\]]*\]"""), "")
            .replace(Regex("""::?[a-zA-Z-]+(?:\([^)]*\))?"""), "")
        val idMatch = Regex("""#([a-zA-Z_-][a-zA-Z0-9_-]*)""").find(stripped)
        if (idMatch != null) return Triple(idMatch.groupValues[1], null, null)
        val clsMatch = Regex("""\.([a-zA-Z_-][a-zA-Z0-9_-]*)""").find(stripped)
        if (clsMatch != null) return Triple(null, clsMatch.groupValues[1], null)
        val tagMatch = Regex("""^([a-zA-Z][a-zA-Z0-9_-]*)$""").matchEntire(stripped)
        if (tagMatch != null) return Triple(null, null, tagMatch.groupValues[1].lowercase())
        return Triple(null, null, null)
    }

    private fun computeSpecificity(selector: String): Int {
        val ids = ID_SEL_REGEX.findAll(selector).count().coerceAtMost(255)
        val classes = CLASS_ATTR_PSEUDO_REGEX.findAll(selector).count().coerceAtMost(255)
        val tags = TAG_SEL_REGEX.findAll(selector).count().coerceAtMost(255)
        return (ids shl 20) or (classes shl 10) or tags
    }

    fun parseDeclarations(body: String): List<CssDeclaration> {
        val out = ArrayList<CssDeclaration>(8)
        var start = 0
        var parenDepth = 0
        var inQuote: Char? = null
        fun emit(slice: String) {
            val colon = slice.indexOf(':')
            if (colon <= 0) return
            val prop = slice.substring(0, colon).trim().lowercase()
            if (prop.isEmpty() || prop.startsWith("--")) return
            var rawVal = slice.substring(colon + 1).trim()
            if (rawVal.isEmpty()) return
            var important = false
            val impIdx = rawVal.indexOf("!important", ignoreCase = true)
            if (impIdx >= 0) {
                important = true
                rawVal = rawVal.substring(0, impIdx).trim()
            }
            if (rawVal.isNotEmpty()) {
                out.add(CssDeclaration(prop, rawVal, important))
            }
        }
        for (i in body.indices) {
            val ch = body[i]
            if (inQuote != null) {
                if (ch == inQuote && (i == 0 || body[i - 1] != '\\')) inQuote = null
                continue
            }
            when (ch) {
                '"', '\'' -> inQuote = ch
                '(' -> parenDepth++
                ')' -> if (parenDepth > 0) parenDepth--
                ';' -> if (parenDepth == 0) {
                    emit(body.substring(start, i))
                    start = i + 1
                }
            }
        }
        if (start < body.length) emit(body.substring(start))
        return out
    }

    /**
     * Resolves the computed [CssResolvedStyle] for a DOM element given the book stylesheet
     * and the already-resolved [parentStyle] for inherited properties.
     */
    fun resolveElementStyle(
        el: Element,
        stylesheet: EpubCssStylesheet,
        parentStyle: CssResolvedStyle? = null
    ): CssResolvedStyle {
        val matchedBase = ArrayList<CssRuleEntry>(6)
        val matchedDark = ArrayList<CssRuleEntry>(4)
        val matchedFirstLetter = ArrayList<CssRuleEntry>(2)
        val matchedFirstLetterDark = ArrayList<CssRuleEntry>(2)

        val candidates = stylesheet.candidateRulesFor(el)
        for (rule in candidates) {
            val matches = matchesSelectorFast(el, rule)
            if (!matches) continue
            if (rule.isFirstLetterPseudo) {
                if (rule.darkModeOnly) matchedFirstLetterDark.add(rule) else matchedFirstLetter.add(rule)
                continue
            }
            if (rule.darkModeOnly) matchedDark.add(rule) else matchedBase.add(rule)
        }

        val comparator = compareBy<CssRuleEntry>({ it.specificity }, { it.order })
        if (matchedBase.size > 1) matchedBase.sortWith(comparator)
        if (matchedDark.size > 1) matchedDark.sortWith(comparator)
        if (matchedFirstLetter.size > 1) matchedFirstLetter.sortWith(comparator)
        if (matchedFirstLetterDark.size > 1) matchedFirstLetterDark.sortWith(comparator)

        var hasDropCap = false
        var dropCapColorArgb: Int? = null
        var dropCapDarkColorArgb: Int? = null
        var dropCapFontSizeEm: Float? = null
        for (rule in matchedFirstLetter) {
            for (d in rule.declarations) {
                when (d.property) {
                    "font-size" -> {
                        val sz = parseFontSizeEm(d.value, maxEm = 4.0f)
                        if (sz != null && sz >= 1.6f) {
                            hasDropCap = true
                            dropCapFontSizeEm = sz.coerceIn(1.8f, 4.0f)
                        }
                    }
                    "float" -> if (d.value.equals("left", true)) hasDropCap = true
                    "color" -> parseAnyColorArgb(d.value)?.let { dropCapColorArgb = it }
                }
            }
        }
        for (rule in matchedFirstLetterDark) {
            for (d in rule.declarations) {
                if (d.property == "color") {
                    parseAnyColorArgb(d.value)?.let { dropCapDarkColorArgb = it }
                }
            }
        }

        val inlineDecls = el.attr("style").takeIf { it.isNotBlank() }?.let(::parseDeclarations).orEmpty()

        // Start with inherited properties from parentStyle
        val acc = MutableResolvedStyle.fromInherited(parentStyle)
        acc.hasDropCapFirstLetter = hasDropCap
        acc.dropCapColorArgb = dropCapColorArgb
        acc.dropCapDarkColorArgb = dropCapDarkColorArgb
        acc.dropCapFontSizeEm = dropCapFontSizeEm

        // Apply HTML User-Agent defaults (lowest cascade priority, overridden by any author CSS or inline style)
        val tagLower = el.tagName().lowercase()
        when (tagLower) {
            "b", "strong" -> acc.fontWeight = 700
            "em", "i", "cite", "var", "dfn" -> acc.isItalic = true
            "u", "ins" -> acc.isUnderline = true
            "s", "del", "strike" -> acc.isStrikethrough = true
            "sup" -> { acc.isSuperscript = true; acc.isSubscript = false }
            "sub" -> { acc.isSubscript = true; acc.isSuperscript = false }
            "code", "tt", "kbd", "samp" -> if (acc.fontFamily == null) acc.fontFamily = "monospace"
            "pre" -> {
                if (acc.fontFamily == null) acc.fontFamily = "monospace"
                if (acc.whiteSpace == null) acc.whiteSpace = "pre"
            }
            "center" -> {
                acc.textAlign = "center"
                acc.explicitTextAlign = true
            }
        }
        val htmlAlign = el.attr("align").trim().lowercase()
        if (htmlAlign in setOf("left", "right", "center", "justify")) {
            acc.textAlign = htmlAlign
            acc.explicitTextAlign = true
        }

        // Two-pass cascade: normal declarations first, then !important declarations
        for (rule in matchedBase) {
            for (d in rule.declarations) {
                if (!d.important) applyDeclaration(acc, d, darkMode = false)
            }
        }
        for (d in inlineDecls) {
            if (!d.important) applyDeclaration(acc, d, darkMode = false)
        }
        for (rule in matchedBase) {
            for (d in rule.declarations) {
                if (d.important) applyDeclaration(acc, d, darkMode = false)
            }
        }
        for (d in inlineDecls) {
            if (d.important) applyDeclaration(acc, d, darkMode = false)
        }

        // Apply dark-mode @media overrides into dark-specific color slots
        for (rule in matchedDark) {
            for (d in rule.declarations) {
                if (!d.important) applyDeclaration(acc, d, darkMode = true)
            }
        }
        for (rule in matchedDark) {
            for (d in rule.declarations) {
                if (d.important) applyDeclaration(acc, d, darkMode = true)
            }
        }

        return acc.toImmutable()
    }

    private fun matchesSelectorFast(el: Element, rule: CssRuleEntry): Boolean {
        val sel = rule.selector
        // Ultra-fast paths for the 85% most common simple selectors (zero Jsoup query parser overhead!)
        if (rule.fastTagKey != null && sel.equals(rule.fastTagKey, ignoreCase = true)) {
            return el.tagName().equals(rule.fastTagKey, ignoreCase = true)
        }
        if (rule.fastClassKey != null && sel == ".${rule.fastClassKey}") {
            return el.hasClass(rule.fastClassKey)
        }
        if (rule.fastIdKey != null && sel == "#${rule.fastIdKey}") {
            return el.id() == rule.fastIdKey
        }
        if (rule.fastClassKey != null && !sel.contains(' ') && !sel.contains('>') && !sel.contains('+') && !sel.contains('~') && !sel.contains(':') && !sel.contains('[')) {
            val dotIdx = sel.indexOf('.')
            if (dotIdx > 0 && sel.indexOf('.', dotIdx + 1) < 0) {
                val expectedTag = sel.substring(0, dotIdx)
                val expectedCls = sel.substring(dotIdx + 1)
                return el.tagName().equals(expectedTag, ignoreCase = true) && el.hasClass(expectedCls)
            }
        }
        return runCatching { el.`is`(sel) }.getOrDefault(false)
    }

    private class MutableResolvedStyle {
        var display: String? = null
        var visibility: String? = null
        var fontFamily: String? = null
        var fontSizeScale: Float? = null
        var fontWeight: Int? = null
        var isItalic: Boolean? = null
        var isUnderline: Boolean? = null
        var isStrikethrough: Boolean? = null
        var isSuperscript: Boolean = false
        var isSubscript: Boolean = false
        var isSmallCaps: Boolean? = null
        var textTransform: String? = null
        var letterSpacingEm: Float? = null
        var lineHeightScale: Float? = null
        var textAlign: String? = null
        var explicitTextAlign: Boolean = false
        var textIndentEm: Float? = null
        var hyphens: String? = null
        var whiteSpace: String? = null
        var listStyleType: String? = null
        var textColorArgb: Int? = null
        var darkTextColorArgb: Int? = null
        var backgroundColorArgb: Int? = null
        var darkBackgroundColorArgb: Int? = null
        var marginTopEm: Float? = null
        var marginBottomEm: Float? = null
        var marginLeftEm: Float? = null
        var marginRightEm: Float? = null
        var paddingTopEm: Float? = null
        var paddingBottomEm: Float? = null
        var paddingLeftEm: Float? = null
        var paddingRightEm: Float? = null
        var borderTop: CssBorderSide = CssBorderSide()
        var borderBottom: CssBorderSide = CssBorderSide()
        var borderLeft: CssBorderSide = CssBorderSide()
        var borderRight: CssBorderSide = CssBorderSide()
        var darkBorderColorArgb: Int? = null
        var borderRadiusDp: Float = 0f
        var widthFraction: Float? = null
        var hasDropCapFirstLetter: Boolean = false
        var dropCapColorArgb: Int? = null
        var dropCapDarkColorArgb: Int? = null
        var dropCapFontSizeEm: Float? = null

        fun toImmutable(): CssResolvedStyle = CssResolvedStyle(
            display = display,
            visibility = visibility,
            fontFamily = fontFamily,
            fontSizeScale = fontSizeScale,
            fontWeight = fontWeight,
            isItalic = isItalic,
            isUnderline = isUnderline,
            isStrikethrough = isStrikethrough,
            isSuperscript = isSuperscript,
            isSubscript = isSubscript,
            isSmallCaps = isSmallCaps,
            textTransform = textTransform,
            letterSpacingEm = letterSpacingEm,
            lineHeightScale = lineHeightScale,
            textAlign = textAlign,
            explicitTextAlign = explicitTextAlign,
            textIndentEm = textIndentEm,
            hyphens = hyphens,
            whiteSpace = whiteSpace,
            listStyleType = listStyleType,
            textColorArgb = textColorArgb,
            darkTextColorArgb = darkTextColorArgb,
            backgroundColorArgb = backgroundColorArgb,
            darkBackgroundColorArgb = darkBackgroundColorArgb,
            marginTopEm = marginTopEm,
            marginBottomEm = marginBottomEm,
            marginLeftEm = marginLeftEm,
            marginRightEm = marginRightEm,
            paddingTopEm = paddingTopEm,
            paddingBottomEm = paddingBottomEm,
            paddingLeftEm = paddingLeftEm,
            paddingRightEm = paddingRightEm,
            borderTop = borderTop,
            borderBottom = borderBottom,
            borderLeft = borderLeft,
            borderRight = borderRight,
            darkBorderColorArgb = darkBorderColorArgb,
            borderRadiusDp = borderRadiusDp,
            widthFraction = widthFraction,
            hasDropCapFirstLetter = hasDropCapFirstLetter,
            dropCapColorArgb = dropCapColorArgb,
            dropCapDarkColorArgb = dropCapDarkColorArgb,
            dropCapFontSizeEm = dropCapFontSizeEm
        )

        companion object {
            fun fromInherited(parent: CssResolvedStyle?): MutableResolvedStyle {
                val s = MutableResolvedStyle()
                if (parent != null) {
                    s.fontFamily = parent.fontFamily
                    s.fontWeight = parent.fontWeight
                    s.isItalic = parent.isItalic
                    s.isSmallCaps = parent.isSmallCaps
                    s.textTransform = parent.textTransform
                    s.letterSpacingEm = parent.letterSpacingEm
                    s.lineHeightScale = parent.lineHeightScale
                    s.textAlign = parent.textAlign
                    s.explicitTextAlign = parent.explicitTextAlign
                    s.textIndentEm = parent.textIndentEm
                    s.hyphens = parent.hyphens
                    s.whiteSpace = parent.whiteSpace
                    s.listStyleType = parent.listStyleType
                    s.textColorArgb = parent.textColorArgb
                    s.darkTextColorArgb = parent.darkTextColorArgb
                    s.visibility = parent.visibility
                }
                return s
            }
        }
    }

    private fun applyDeclaration(acc: MutableResolvedStyle, decl: CssDeclaration, darkMode: Boolean) {
        val prop = decl.property
        val v = decl.value.trim()
        val vl = v.lowercase()
        if (darkMode) {
            when (prop) {
                "color" -> parseAnyColorArgb(v)?.let { acc.darkTextColorArgb = it }
                "background", "background-color" -> parseAnyColorArgb(v)?.let { acc.darkBackgroundColorArgb = it }
                "border-color", "border-left-color", "border-top-color", "border-bottom-color", "border-right-color",
                "border", "border-left", "border-top", "border-bottom", "border-right" -> {
                    extractColorToken(v)?.let { acc.darkBorderColorArgb = it }
                }
            }
            return
        }

        when (prop) {
            "display" -> acc.display = vl
            "visibility" -> acc.visibility = vl
            "font-family" -> {
                if (vl !in setOf("inherit", "initial", "unset")) {
                    val primary = v.split(',').firstOrNull()?.trim()?.trim('"', '\'')
                        ?.takeIf { it.isNotBlank() }
                    if (primary != null) acc.fontFamily = primary
                }
            }
            "font-size" -> parseFontSizeEm(v)?.let { acc.fontSizeScale = it }
            "font-weight" -> {
                when {
                    vl == "bold" || vl == "bolder" -> acc.fontWeight = 700
                    vl == "normal" || vl == "lighter" -> acc.fontWeight = 400
                    else -> vl.toIntOrNull()?.let { acc.fontWeight = it.coerceIn(100, 900) }
                }
            }
            "font-style" -> {
                when (vl) {
                    "italic", "oblique" -> acc.isItalic = true
                    "normal" -> acc.isItalic = false
                }
            }
            "font-variant", "font-variant-caps" -> {
                acc.isSmallCaps = "small-caps" in vl
            }
            "text-transform" -> {
                if (vl in setOf("uppercase", "lowercase", "capitalize", "none")) {
                    acc.textTransform = vl
                }
            }
            "text-decoration", "text-decoration-line" -> {
                if ("none" in vl) {
                    acc.isUnderline = false
                    acc.isStrikethrough = false
                } else {
                    if ("underline" in vl) acc.isUnderline = true
                    if ("line-through" in vl) acc.isStrikethrough = true
                }
            }
            "vertical-align" -> {
                when {
                    vl == "super" || vl == "text-top" -> { acc.isSuperscript = true; acc.isSubscript = false }
                    vl == "sub" || vl == "text-bottom" -> { acc.isSubscript = true; acc.isSuperscript = false }
                    vl == "baseline" || vl == "normal" -> { acc.isSuperscript = false; acc.isSubscript = false }
                    else -> {
                        val em = parseLengthToEm(vl)
                        if (em != null && em >= 0.2f) { acc.isSuperscript = true; acc.isSubscript = false }
                        else if (em != null && em <= -0.2f) { acc.isSubscript = true; acc.isSuperscript = false }
                    }
                }
            }
            "text-align" -> {
                val mapped = when (vl) {
                    "center", "-webkit-center" -> "center"
                    "right", "end" -> "right"
                    "left", "start" -> "left"
                    "justify" -> "justify"
                    else -> null
                }
                if (mapped != null) {
                    acc.textAlign = mapped
                    acc.explicitTextAlign = true
                }
            }
            "text-indent" -> {
                parseLengthToEm(vl)?.let { acc.textIndentEm = it }
            }
            "hyphens", "-webkit-hyphens", "epub-hyphens", "-epub-hyphens", "adobe-hyphenate" -> {
                when (vl) {
                    "auto" -> acc.hyphens = "auto"
                    "manual" -> acc.hyphens = "manual"
                    "none" -> acc.hyphens = "none"
                }
            }
            "letter-spacing" -> {
                if (vl == "normal") acc.letterSpacingEm = 0f
                else parseLengthToEm(vl)?.let { acc.letterSpacingEm = it.coerceIn(-0.06f, 0.5f) }
            }
            "line-height" -> {
                if (vl == "normal") acc.lineHeightScale = null
                else {
                    val unitless = vl.toFloatOrNull()
                    if (unitless != null && unitless in 0.9f..3.0f) {
                        acc.lineHeightScale = unitless
                    } else {
                        parseLengthToEm(vl)?.takeIf { it in 0.9f..3.0f }?.let { acc.lineHeightScale = it }
                    }
                }
            }
            "white-space" -> {
                if (vl in setOf("pre", "pre-wrap", "pre-line", "nowrap", "normal", "break-spaces")) {
                    acc.whiteSpace = vl
                }
            }
            "list-style", "list-style-type" -> {
                val tok = vl.split(Regex("\\s+")).firstOrNull {
                    it in setOf("none", "disc", "circle", "square", "decimal", "lower-roman", "upper-roman", "lower-alpha", "upper-alpha", "lower-latin", "upper-latin")
                }
                if (tok != null) acc.listStyleType = tok
            }
            "color" -> {
                if (vl !in setOf("inherit", "initial", "unset", "currentcolor")) {
                    parseAnyColorArgb(v)?.let { acc.textColorArgb = it }
                }
            }
            "background", "background-color" -> {
                if (vl in setOf("none", "transparent")) {
                    acc.backgroundColorArgb = null
                } else if (vl !in setOf("inherit", "initial", "unset")) {
                    parseAnyColorArgb(v)?.let { acc.backgroundColorArgb = it }
                }
            }
            "margin" -> applyBoxShorthand(vl) { t, r, b, l ->
                t?.let { acc.marginTopEm = it }
                r?.let { acc.marginRightEm = it }
                b?.let { acc.marginBottomEm = it }
                l?.let { acc.marginLeftEm = it }
            }
            "margin-top" -> parseLengthToEm(vl)?.let { acc.marginTopEm = it.coerceIn(0f, 5f) }
            "margin-bottom" -> parseLengthToEm(vl)?.let { acc.marginBottomEm = it.coerceIn(0f, 5f) }
            "margin-left" -> parseLengthToEm(vl)?.let { acc.marginLeftEm = it.coerceIn(0f, 5f) }
            "margin-right" -> parseLengthToEm(vl)?.let { acc.marginRightEm = it.coerceIn(0f, 5f) }
            "padding" -> applyBoxShorthand(vl) { t, r, b, l ->
                t?.let { acc.paddingTopEm = it }
                r?.let { acc.paddingRightEm = it }
                b?.let { acc.paddingBottomEm = it }
                l?.let { acc.paddingLeftEm = it }
            }
            "padding-top" -> parseLengthToEm(vl)?.let { acc.paddingTopEm = it.coerceIn(0f, 4f) }
            "padding-bottom" -> parseLengthToEm(vl)?.let { acc.paddingBottomEm = it.coerceIn(0f, 4f) }
            "padding-left" -> parseLengthToEm(vl)?.let { acc.paddingLeftEm = it.coerceIn(0f, 4f) }
            "padding-right" -> parseLengthToEm(vl)?.let { acc.paddingRightEm = it.coerceIn(0f, 4f) }
            "border" -> {
                val side = parseBorderShorthand(v)
                acc.borderTop = side
                acc.borderBottom = side
                acc.borderLeft = side
                acc.borderRight = side
            }
            "border-top" -> acc.borderTop = parseBorderShorthand(v)
            "border-bottom" -> acc.borderBottom = parseBorderShorthand(v)
            "border-left" -> acc.borderLeft = parseBorderShorthand(v)
            "border-right" -> acc.borderRight = parseBorderShorthand(v)
            "border-style" -> {
                val st = vl.split(Regex("\\s+")).firstOrNull { it in BORDER_STYLE_KEYWORDS } ?: return
                acc.borderTop = acc.borderTop.copy(style = st, widthDp = if (st != "none" && acc.borderTop.widthDp <= 0f) 1f else acc.borderTop.widthDp)
                acc.borderBottom = acc.borderBottom.copy(style = st, widthDp = if (st != "none" && acc.borderBottom.widthDp <= 0f) 1f else acc.borderBottom.widthDp)
                acc.borderLeft = acc.borderLeft.copy(style = st, widthDp = if (st != "none" && acc.borderLeft.widthDp <= 0f) 1f else acc.borderLeft.widthDp)
                acc.borderRight = acc.borderRight.copy(style = st, widthDp = if (st != "none" && acc.borderRight.widthDp <= 0f) 1f else acc.borderRight.widthDp)
            }
            "border-top-style" -> if (vl in BORDER_STYLE_KEYWORDS) acc.borderTop = acc.borderTop.copy(style = vl, widthDp = if (vl != "none" && acc.borderTop.widthDp <= 0f) 1f else acc.borderTop.widthDp)
            "border-bottom-style" -> if (vl in BORDER_STYLE_KEYWORDS) acc.borderBottom = acc.borderBottom.copy(style = vl, widthDp = if (vl != "none" && acc.borderBottom.widthDp <= 0f) 1f else acc.borderBottom.widthDp)
            "border-left-style" -> if (vl in BORDER_STYLE_KEYWORDS) acc.borderLeft = acc.borderLeft.copy(style = vl, widthDp = if (vl != "none" && acc.borderLeft.widthDp <= 0f) 1f else acc.borderLeft.widthDp)
            "border-right-style" -> if (vl in BORDER_STYLE_KEYWORDS) acc.borderRight = acc.borderRight.copy(style = vl, widthDp = if (vl != "none" && acc.borderRight.widthDp <= 0f) 1f else acc.borderRight.widthDp)
            "border-width" -> {
                val w = parseBorderWidthDp(vl) ?: return
                acc.borderTop = acc.borderTop.copy(widthDp = w)
                acc.borderBottom = acc.borderBottom.copy(widthDp = w)
                acc.borderLeft = acc.borderLeft.copy(widthDp = w)
                acc.borderRight = acc.borderRight.copy(widthDp = w)
            }
            "border-top-width" -> parseBorderWidthDp(vl)?.let { acc.borderTop = acc.borderTop.copy(widthDp = it) }
            "border-bottom-width" -> parseBorderWidthDp(vl)?.let { acc.borderBottom = acc.borderBottom.copy(widthDp = it) }
            "border-left-width" -> parseBorderWidthDp(vl)?.let { acc.borderLeft = acc.borderLeft.copy(widthDp = it) }
            "border-right-width" -> parseBorderWidthDp(vl)?.let { acc.borderRight = acc.borderRight.copy(widthDp = it) }
            "border-color" -> {
                val c = extractColorToken(v) ?: return
                acc.borderTop = acc.borderTop.copy(colorArgb = c)
                acc.borderBottom = acc.borderBottom.copy(colorArgb = c)
                acc.borderLeft = acc.borderLeft.copy(colorArgb = c)
                acc.borderRight = acc.borderRight.copy(colorArgb = c)
            }
            "border-top-color" -> extractColorToken(v)?.let { acc.borderTop = acc.borderTop.copy(colorArgb = it) }
            "border-bottom-color" -> extractColorToken(v)?.let { acc.borderBottom = acc.borderBottom.copy(colorArgb = it) }
            "border-left-color" -> extractColorToken(v)?.let { acc.borderLeft = acc.borderLeft.copy(colorArgb = it) }
            "border-right-color" -> extractColorToken(v)?.let { acc.borderRight = acc.borderRight.copy(colorArgb = it) }
            "border-radius" -> {
                val em = parseLengthToEm(vl.split(Regex("\\s+")).firstOrNull().orEmpty())
                if (em != null) acc.borderRadiusDp = (em * 16f).coerceIn(0f, 16f)
            }
            "width" -> {
                if (vl.endsWith("%")) {
                    vl.removeSuffix("%").trim().toFloatOrNull()?.let { pct ->
                        acc.widthFraction = (pct / 100f).coerceIn(0.1f, 1f)
                    }
                }
            }
        }
    }

    private fun applyBoxShorthand(
        value: String,
        onSides: (top: Float?, right: Float?, bottom: Float?, left: Float?) -> Unit
    ) {
        val parts = value.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (parts.isEmpty()) return
        fun p(idx: Int): Float? {
            val tok = parts.getOrNull(idx) ?: return null
            if (tok == "auto") return null
            return parseLengthToEm(tok)?.coerceIn(0f, 5f)
        }
        when (parts.size) {
            1 -> { val a = p(0); onSides(a, a, a, a) }
            2 -> { val v = p(0); val h = p(1); onSides(v, h, v, h) }
            3 -> { val t = p(0); val h = p(1); val b = p(2); onSides(t, h, b, h) }
            else -> onSides(p(0), p(1), p(2), p(3))
        }
    }

    private fun parseBorderShorthand(raw: String): CssBorderSide {
        val lower = raw.trim().lowercase()
        if (lower == "none" || lower == "0" || lower == "0px" || lower == "hidden") {
            return CssBorderSide(0f, "none", null)
        }
        val tokens = lower.split(Regex("\\s+")).filter { it.isNotBlank() }
        var style = "none"
        var widthDp = 0f
        var sawExplicitZero = false
        for (tok in tokens) {
            if (tok in BORDER_STYLE_KEYWORDS) {
                style = tok
            } else {
                val w = parseBorderWidthDp(tok)
                if (w != null) {
                    widthDp = w
                    if (w <= 0.01f) sawExplicitZero = true
                }
            }
        }
        if (style == "none" || style == "hidden" || sawExplicitZero) {
            return CssBorderSide(0f, "none", null)
        }
        if (widthDp <= 0f) widthDp = 1f
        val color = extractColorToken(raw)
        return CssBorderSide(widthDp = widthDp.coerceIn(0.5f, 6f), style = style, colorArgb = color)
    }

    private fun parseBorderWidthDp(tok: String): Float? {
        val clean = tok.trim().lowercase()
        BORDER_WIDTH_KEYWORDS[clean]?.let { return it }
        val m = LENGTH_REGEX.matchEntire(clean) ?: return null
        val num = m.groupValues[1].toFloatOrNull() ?: return null
        val unit = m.groupValues[2].lowercase()
        return when (unit) {
            "", "px" -> num.coerceIn(0f, 8f)
            "pt" -> (num * 1.33f).coerceIn(0f, 8f)
            "em", "rem" -> (num * 16f).coerceIn(0f, 8f)
            else -> null
        }
    }

    fun parseLengthToEm(raw: String): Float? {
        val clean = raw.trim().lowercase()
        if (clean == "0") return 0f
        val m = LENGTH_REGEX.matchEntire(clean) ?: return null
        val num = m.groupValues[1].toFloatOrNull() ?: return null
        val unit = m.groupValues[2].lowercase()
        return when (unit) {
            "em", "rem" -> num
            "ex", "ch" -> num * 0.55f
            "px" -> num / 16f
            "pt" -> num / 12f
            "%" -> num / 100f
            "" -> if (num == 0f) 0f else null
            else -> null
        }
    }

    fun parseFontSizeEm(raw: String, maxEm: Float = 2.2f): Float? {
        val clean = raw.trim().lowercase()
        when (clean) {
            "xx-small" -> return 0.65f
            "x-small" -> return 0.75f
            "small", "smaller" -> return 0.85f
            "medium" -> return 1.0f
            "large", "larger" -> return 1.2f
            "x-large" -> return 1.45f
            "xx-large" -> return 1.75f
        }
        val em = parseLengthToEm(clean) ?: return null
        if (em <= 0f) return null
        return em.coerceIn(0.65f, maxEm)
    }

    fun parseAnyColorArgb(raw: String): Int? {
        val cleaned = raw.trim().lowercase()
        if (cleaned.isBlank() || cleaned in setOf("inherit", "initial", "unset", "transparent", "none", "currentcolor")) {
            return null
        }
        return extractColorToken(cleaned)
    }

    fun extractColorToken(raw: String): Int? {
        val lower = raw.lowercase()
        for (match in COLOR_TOKEN_REGEX.findAll(lower)) {
            val tok = match.value.trim()
            if (tok in BORDER_STYLE_KEYWORDS || tok in BORDER_WIDTH_KEYWORDS ||
                tok in setOf("transparent", "inherit", "initial", "unset", "currentcolor", "auto", "url")
            ) {
                continue
            }
            NAMED_COLORS[tok]?.let { return it }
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
                } else if (hex.length == 8 && hex.all { it in '0'..'9' || it in 'a'..'f' }) {
                    val r = hex.substring(0, 2).toInt(16)
                    val g = hex.substring(2, 4).toInt(16)
                    val b = hex.substring(4, 6).toInt(16)
                    val a = hex.substring(6, 8).toInt(16)
                    if (a <= 2) continue
                    return (a shl 24) or (r shl 16) or (g shl 8) or b
                }
            } else if (tok.startsWith("rgb")) {
                val m = RGB_REGEX.find(tok) ?: continue
                val r = m.groupValues[1].toIntOrNull()?.coerceIn(0, 255) ?: continue
                val g = m.groupValues[2].toIntOrNull()?.coerceIn(0, 255) ?: continue
                val b = m.groupValues[3].toIntOrNull()?.coerceIn(0, 255) ?: continue
                val a = m.groupValues[4].toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f
                if (a <= 0.01f) continue
                val aInt = (a * 255f).toInt().coerceIn(0, 255)
                return (aInt shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return null
    }
}
