package com.omnitrack.app.data.reader

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

data class CssClassStyleInfo(
    val fontFamily: String? = null,
    val hasBorder: Boolean = false,
    val hasBoxBackground: Boolean = false,
    val isCentered: Boolean = false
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

    private val CSS_RULE_REGEX = Regex("""\.([a-zA-Z0-9_-]+)\s*\{([^}]*)\}""")
    private val CSS_FONT_FAMILY_REGEX = Regex("""font-family\s*:\s*['"]?([^;'"]+)['"]?""", RegexOption.IGNORE_CASE)
    private val CSS_BORDER_REGEX = Regex("""border(?:-(?:top|bottom|left|right|style|width))?\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)
    private val CSS_BG_REGEX = Regex("""background(?:-color)?\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)
    private val CSS_CENTER_REGEX = Regex("""text-align\s*:\s*center""", RegexOption.IGNORE_CASE)
    private val WORD_SPLIT_REGEX = Regex("""\s+""")

    private val BOX_CLASS_HINTS = listOf(
        "box", "system", "window", "status", "scenario", "panel", "frame", "card", "message", "notice", "notification"
    )

    fun parseCssClassStyles(cssTexts: List<String>): Map<String, CssClassStyleInfo> {
        val map = HashMap<String, CssClassStyleInfo>()
        for (css in cssTexts) {
            CSS_RULE_REGEX.findAll(css).forEach { m ->
                val cls = m.groupValues[1]
                val body = m.groupValues[2]
                val ff = CSS_FONT_FAMILY_REGEX.find(body)?.groupValues?.get(1)
                    ?.split(',')?.firstOrNull()?.trim()?.trim('"', '\'')
                    ?.takeIf { it.isNotBlank() }
                val borderVal = CSS_BORDER_REGEX.find(body)?.groupValues?.get(1)?.trim()?.lowercase()
                val hasBorder = borderVal != null &&
                    borderVal != "none" &&
                    borderVal != "0" &&
                    borderVal != "0px" &&
                    !borderVal.startsWith("0 ")
                val bgVal = CSS_BG_REGEX.find(body)?.groupValues?.get(1)?.trim()?.lowercase()
                val hasBg = bgVal != null &&
                    bgVal != "none" &&
                    bgVal != "transparent" &&
                    bgVal != "inherit" &&
                    bgVal != "initial"
                val centered = CSS_CENTER_REGEX.containsMatchIn(body)
                val prev = map[cls]
                map[cls] = CssClassStyleInfo(
                    fontFamily = ff ?: prev?.fontFamily,
                    hasBorder = hasBorder || (prev?.hasBorder == true),
                    hasBoxBackground = hasBg || (prev?.hasBoxBackground == true),
                    isCentered = centered || (prev?.isCentered == true)
                )
            }
        }
        return map
    }

    fun isStyledBoxElement(el: Element, cssStyles: Map<String, CssClassStyleInfo>): Boolean {
        val tag = el.tagName().lowercase()
        if (tag !in setOf("div", "section", "aside", "blockquote", "fieldset")) return false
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
        onResolveImage: (rawSrc: String, altCaption: String) -> Pair<Int, String>? = { _, _ -> null }
    ): ParsedChapterContent {
        val doc = Jsoup.parse(html)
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

        val headingCandidate = body.selectFirst("h1, h2, h3")?.text()?.trim()
            ?.takeIf { it.isNotBlank() && it.length <= 120 }
        val chapterTitle = tocTitle
            ?: headingCandidate
            ?: doc.title().trim().takeIf { it.isNotBlank() && !it.equals("unknown", true) }
            ?: fallbackTitle

        val blocks = ArrayList<EpubBlock>(128)
        val footnotesById = HashMap<String, String>()
        val anchorToBlock = HashMap<String, Int>()
        var totalWords = 0
        var totalChars = 0

        // Pre-index element IDs that look like footnotes or internal anchors
        body.select("[id]").forEach { el ->
            val id = el.id().trim()
            if (id.isNotBlank()) {
                val txt = el.text().trim()
                if (txt.isNotBlank() && txt.length <= 1200) {
                    footnotesById[id] = txt
                }
            }
        }

        fun recordAnchors(el: Element, blockIdx: Int) {
            val ownId = el.id().trim()
            if (ownId.isNotBlank()) anchorToBlock.putIfAbsent(ownId, blockIdx)
            el.select("[id]").forEach { child ->
                val cid = child.id().trim()
                if (cid.isNotBlank()) anchorToBlock.putIfAbsent(cid, blockIdx)
            }
        }

        fun registerImage(rawSrc: String, altCaption: String) {
            if (rawSrc.isBlank() || rawSrc.startsWith("data:", true)) return
            val resolved = onResolveImage(rawSrc, altCaption) ?: return
            blocks.add(
                EpubBlock.Illustration(
                    chapterIndex = chapterIndex,
                    illustrationIndex = resolved.first,
                    filePath = resolved.second,
                    caption = altCaption.trim()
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
                cssStyles[cls]?.fontFamily?.let { return it }
            }
            return null
        }

        fun isCenteredElement(el: Element): Boolean {
            val style = el.attr("style").lowercase()
            if (CSS_CENTER_REGEX.containsMatchIn(style)) return true
            val clsLower = el.className().lowercase()
            if ("center" in clsLower || "title" in clsLower) return true
            return el.classNames().any { cssStyles[it]?.isCentered == true }
        }

        fun buildParagraphBlock(el: Element, defaultMonospace: Boolean = false): EpubBlock.Paragraph? {
            val (text, spans) = extractFormattedText(el, cssStyles, defaultMonospace)
            val trimmed = text.trim()
            if (trimmed.isBlank()) return null
            val leadingTrim = text.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            val adjustedSpans = spans.mapNotNull { sp ->
                val ns = (sp.start - leadingTrim).coerceIn(0, trimmed.length)
                val ne = (sp.end - leadingTrim).coerceIn(ns, trimmed.length)
                if (ne > ns) sp.copy(start = ns, end = ne) else null
            }
            return EpubBlock.Paragraph(
                chapterIndex = chapterIndex,
                text = trimmed,
                spans = adjustedSpans,
                fontFamily = resolveElementFont(el),
                isCentered = isCenteredElement(el)
            )
        }

        fun extractBoxParagraphs(boxEl: Element): List<EpubBlock.Paragraph> {
            val inner = ArrayList<EpubBlock.Paragraph>()
            val leafBlocks = boxEl.select("p, h1, h2, h3, h4, li, tr")
            if (leafBlocks.isNotEmpty()) {
                leafBlocks.forEach { child ->
                    buildParagraphBlock(child)?.let { inner.add(it) }
                }
            }
            if (inner.isEmpty()) {
                val (raw, spans) = extractFormattedText(boxEl, cssStyles, false)
                val trimmed = raw.trim()
                if (trimmed.isNotBlank()) {
                    val lines = trimmed.split('\n').map { it.trim() }.filter { it.isNotBlank() }
                    if (lines.size > 1) {
                        lines.forEach { ln ->
                            inner.add(EpubBlock.Paragraph(chapterIndex, ln, isCentered = isCenteredElement(boxEl)))
                        }
                    } else {
                        val leadingTrim = raw.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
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
                                isCentered = isCenteredElement(boxEl)
                            )
                        )
                    }
                }
            }
            return inner
        }

        fun walk(container: Element) {
            for (child in container.children()) {
                val tag = child.tagName().lowercase()
                when (tag) {
                    "h1", "h2", "h3", "h4" -> {
                        val txt = child.text().trim()
                        if (txt.isNotBlank()) {
                            val idx = blocks.size
                            recordAnchors(child, idx)
                            val level = tag.substring(1).toIntOrNull() ?: 2
                            blocks.add(EpubBlock.Heading(chapterIndex, level, txt, resolveElementFont(child)))
                            totalWords += countWords(txt)
                            totalChars += txt.length
                        }
                        child.select("img").forEach { img -> registerImage(img.attr("src"), img.attr("alt")) }
                    }
                    "hr" -> blocks.add(EpubBlock.Divider(chapterIndex))
                    "img" -> registerImage(child.attr("src"), child.attr("alt"))
                    "svg" -> child.select("image").forEach { img ->
                        registerImage(img.attr("xlink:href").ifBlank { img.attr("href") }, "")
                    }
                    "figure" -> {
                        val cap = child.selectFirst("figcaption")?.text().orEmpty()
                        child.select("img").forEach { img -> registerImage(img.attr("src"), cap.ifBlank { img.attr("alt") }) }
                        child.select("svg image").forEach { img ->
                            registerImage(img.attr("xlink:href").ifBlank { img.attr("href") }, cap)
                        }
                    }
                    "table" -> {
                        val trs = child.select("tr")
                        val parsedRows = trs.mapNotNull { tr ->
                            val cells = tr.select("th, td").map { it.text().trim() }.filter { it.isNotBlank() }
                            cells.takeIf { it.isNotEmpty() }
                        }
                        if (parsedRows.isNotEmpty()) {
                            val idx = blocks.size
                            recordAnchors(child, idx)
                            val maxCols = parsedRows.maxOfOrNull { it.size } ?: 1
                            if (maxCols == 1) {
                                // Single-column bordered table is commonly used for LitRPG System/Scenario boxes!
                                val boxLines = parsedRows.flatten().map {
                                    EpubBlock.Paragraph(chapterIndex, it, isCentered = isCenteredElement(child))
                                }
                                blocks.add(
                                    EpubBlock.StyledBox(
                                        chapterIndex = chapterIndex,
                                        title = null,
                                        lines = boxLines,
                                        isCentered = isCenteredElement(child)
                                    )
                                )
                            } else {
                                blocks.add(EpubBlock.Table(chapterIndex = chapterIndex, rows = parsedRows))
                            }
                            parsedRows.flatten().forEach { cell ->
                                totalWords += countWords(cell)
                                totalChars += cell.length
                            }
                        }
                    }
                    "p", "li", "pre", "dt", "dd" -> {
                        val imgs = child.select("img")
                        val svgImgs = child.select("svg image")
                        val para = buildParagraphBlock(child, defaultMonospace = tag == "pre")
                        if (para != null) {
                            val idx = blocks.size
                            recordAnchors(child, idx)
                            blocks.add(para)
                            totalWords += countWords(para.text)
                            totalChars += para.text.length
                        }
                        imgs.forEach { img -> registerImage(img.attr("src"), img.attr("alt")) }
                        svgImgs.forEach { img -> registerImage(img.attr("xlink:href").ifBlank { img.attr("href") }, "") }
                    }
                    "div", "section", "article", "main", "header", "footer", "aside", "blockquote", "fieldset", "ul", "ol", "dl" -> {
                        if (isStyledBoxElement(child, cssStyles) && child.select("img").isEmpty()) {
                            val boxLines = extractBoxParagraphs(child)
                            if (boxLines.isNotEmpty()) {
                                val idx = blocks.size
                                recordAnchors(child, idx)
                                blocks.add(
                                    EpubBlock.StyledBox(
                                        chapterIndex = chapterIndex,
                                        title = null,
                                        lines = boxLines,
                                        isCentered = isCenteredElement(child)
                                    )
                                )
                                boxLines.forEach { ln ->
                                    totalWords += countWords(ln.text)
                                    totalChars += ln.text.length
                                }
                                continue
                            }
                        }
                        val hasBlockChildren = child.children().any {
                            it.tagName().lowercase() in setOf(
                                "p", "div", "section", "article", "h1", "h2", "h3", "h4",
                                "blockquote", "ul", "ol", "dl", "dt", "dd", "li", "figure",
                                "hr", "img", "svg", "pre", "table", "fieldset"
                            )
                        }
                        if (hasBlockChildren) {
                            walk(child)
                        } else {
                            val para = buildParagraphBlock(child)
                            if (para != null) {
                                val idx = blocks.size
                                recordAnchors(child, idx)
                                blocks.add(para)
                                totalWords += countWords(para.text)
                                totalChars += para.text.length
                            }
                        }
                    }
                    else -> {
                        if (child.children().isNotEmpty()) walk(child)
                    }
                }
            }
        }

        walk(body)

        if (blocks.isEmpty()) {
            val rawText = body.text().trim()
            if (rawText.isNotBlank()) {
                blocks.add(EpubBlock.Paragraph(chapterIndex, rawText))
                totalWords += countWords(rawText)
                totalChars += rawText.length
            }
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
        defaultMonospace: Boolean = false
    ): Pair<String, List<EpubTextSpan>> {
        val sb = StringBuilder()
        val spans = ArrayList<EpubTextSpan>()

        fun walk(
            node: Node,
            italic: Boolean,
            bold: Boolean,
            underline: Boolean,
            mono: Boolean,
            ff: String?,
            linkHref: String?
        ) {
            when (node) {
                is TextNode -> {
                    val raw = node.wholeText.replace('\r', ' ').replace('\n', ' ')
                    if (raw.isEmpty()) return
                    val normalized = raw.replace(Regex("\\s+"), " ")
                    val start = sb.length
                    sb.append(normalized)
                    val end = sb.length
                    if (end > start && (italic || bold || underline || mono || ff != null || linkHref != null)) {
                        spans.add(EpubTextSpan(start, end, italic, bold, underline, mono, ff, linkHref))
                    }
                }
                is Element -> {
                    val tag = node.tagName().lowercase()
                    if (tag == "br") {
                        sb.append('\n')
                        return
                    }
                    if (tag in setOf("script", "style", "img", "svg", "rt", "rp")) return
                    val style = node.attr("style").lowercase()
                    val nextItalic = italic || tag == "em" || tag == "i" || tag == "cite" || "font-style:italic" in style || "font-style: italic" in style
                    val nextBold = bold || tag == "strong" || tag == "b" || "font-weight:bold" in style || "font-weight: bold" in style
                    val nextUnderline = underline || tag == "u" || "underline" in style
                    val nextMono = mono || tag == "code" || tag == "tt" || tag == "kbd" || tag == "pre"
                    val inlineFf = CSS_FONT_FAMILY_REGEX.find(style)?.groupValues?.get(1)
                        ?.split(',')?.firstOrNull()?.trim()?.trim('"', '\'')
                        ?.takeIf { it.isNotBlank() }
                    val classFf = node.classNames().firstNotNullOfOrNull { cssStyles[it]?.fontFamily }
                    val nextFf = inlineFf ?: classFf ?: ff
                    val nextLink = if (tag == "a") {
                        node.attr("href").trim().takeIf { it.isNotBlank() } ?: linkHref
                    } else linkHref
                    for (child in node.childNodes()) {
                        walk(child, nextItalic, nextBold, nextUnderline, nextMono, nextFf, nextLink)
                    }
                }
            }
        }

        walk(element, false, false, false, defaultMonospace, null, null)
        return sb.toString() to spans
    }

    fun countWords(text: String): Int {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0
        return WORD_SPLIT_REGEX.split(trimmed).count { it.isNotBlank() }
    }
}
