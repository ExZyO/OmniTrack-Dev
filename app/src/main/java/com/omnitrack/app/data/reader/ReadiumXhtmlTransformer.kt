package com.omnitrack.app.data.reader

/**
 * Pure, Android-free XHTML transformation for the Readium navigator path.
 *
 * Applied per reading-order resource by [ReadiumEpubEngine] via its
 * XhtmlTransformingContainer; kept free of Readium/Android types so it is
 * unit-testable on the JVM.
 *
 * Known limitation: this layer only rewrites resource *bytes*. It cannot fix
 * container-level hrefs (e.g. spine/resource paths containing `[` / `]`),
 * because the container resolves entries by Url before any transformer runs.
 * Such books need a container/Url-level workaround, not an XHTML rewrite.
 */
data class ReadiumTransformConfig(
    val replaceRules: List<CompiledReplaceRule> = emptyList(),
    val lineHeight: Double = 1.6,
    val textJustified: Boolean = false,
    val paragraphIndent: Boolean = false,
    val darkTheme: Boolean = false,
    val scrollMode: Boolean = false,
    val bgColorHex: String = "#121212",
    val textColorHex: String = "#E8E8E8"
)

object ReadiumXhtmlTransformer {

    const val MARKER = "<!--omnitrack-readium-->"

    // Elements whose content is never rewritten (replace rules or repairs).
    private val RAW_ELEMENTS = setOf("script", "style")

    // Bare `&` not starting a named/numeric entity. Existing entities
    // (&amp; &nbsp; &#160; &#x2014;) are preserved verbatim: segments are
    // raw XHTML text, so blind XML-escaping would double-escape them.
    private val BARE_AMPERSAND =
        Regex("""&(?!(?:[A-Za-z][A-Za-z0-9]*|#[0-9]+|#x[0-9A-Fa-f]+);)""")

    private val HEX_COLOR = Regex("""#[0-9A-Fa-f]{3,8}""")

    /**
     * Transforms one XHTML document. Idempotent: a document already carrying
     * [MARKER] is returned unchanged, so a double-wrapped container (or a
     * re-read of cached bytes) never stacks styles/scripts.
     */
    fun transformXhtml(xhtml: String, config: ReadiumTransformConfig): String {
        if (xhtml.contains(MARKER)) return xhtml

        // Strip BOM and invalid XML control chars (keep tab/LF/CR).
        val cleaned = buildString(xhtml.length) {
            for (c in xhtml) {
                when {
                    c == '\uFEFF' -> Unit
                    c == '\uFFFE' || c == '\uFFFF' -> Unit
                    c < ' ' && c != '\t' && c != '\n' && c != '\r' -> Unit
                    else -> append(c)
                }
            }
        }

        var result = rewriteTextSegments(cleaned, config.replaceRules)
        result = injectStyle(result, config)
        result = repairClosures(result)
        result = injectScript(result)
        return result
    }

    /**
     * Applies replace rules to text segments only (between `>` and `<`).
     * Tags/attributes, comments, CDATA, processing instructions, DOCTYPE and
     * script/style content pass through untouched; <title> text is repaired
     * for bare `&` but not rule-replaced (rules target book prose, and a
     * rewritten title would desync from TOC/metadata).
     *
     * Escaping policy: rules run on the raw segment first (so a rule can
     * match `Tom & Jerry` or `&amp;` as written), then bare `&` is escaped
     * to `&amp;` and any `<` is escaped to `&lt;` — a `<` can only be
     * present post-replacement, since the scanner splits on tag starts, so
     * it was introduced by a replacement and must not become markup.
     * A literal `>` is valid XML text and is left alone, except the `]]>`
     * sequence which is escaped to `]]&gt;`.
     */
    private fun rewriteTextSegments(
        xhtml: String,
        rules: List<CompiledReplaceRule>
    ): String {
        val out = StringBuilder(xhtml.length + 256)
        var i = 0
        var rawElement: String? = null // inside <script>/<style>
        var inTitle = false

        while (i < xhtml.length) {
            val lt = xhtml.indexOf('<', i)
            if (lt < 0) {
                out.append(rewriteText(xhtml.substring(i), rules, rawElement, inTitle))
                break
            }
            if (lt > i) {
                out.append(rewriteText(xhtml.substring(i, lt), rules, rawElement, inTitle))
            }

            // Comment / CDATA / DOCTYPE / PI: copy verbatim.
            val verbatimEnd = when {
                xhtml.startsWith("<!--", lt) ->
                    xhtml.indexOf("-->", lt + 4).let { if (it < 0) xhtml.length else it + 3 }
                xhtml.startsWith("<![CDATA[", lt) ->
                    xhtml.indexOf("]]>", lt + 9).let { if (it < 0) xhtml.length else it + 3 }
                xhtml.startsWith("<?", lt) ->
                    xhtml.indexOf("?>", lt + 2).let { if (it < 0) xhtml.length else it + 2 }
                xhtml.startsWith("<!", lt) -> doctypeEnd(xhtml, lt)
                else -> -1
            }
            if (verbatimEnd >= 0) {
                out.append(xhtml, lt, verbatimEnd)
                i = verbatimEnd
                continue
            }

            val tagEnd = tagEnd(xhtml, lt)
            if (tagEnd < 0) {
                // Stray '<' that does not start a tag: literal text.
                out.append(if (rawElement != null) "<" else "&lt;")
                i = lt + 1
                continue
            }
            val tag = xhtml.substring(lt, tagEnd)
            out.append(tag)
            i = tagEnd

            val name = tagName(tag)
            val isClosing = tag.startsWith("</")
            val isSelfClosing = tag.endsWith("/>")
            when {
                name in RAW_ELEMENTS && !isSelfClosing ->
                    rawElement = when {
                        !isClosing -> name
                        rawElement == name -> null
                        else -> rawElement
                    }
                name == "title" && !isSelfClosing ->
                    inTitle = !isClosing
            }
        }
        return out.toString()
    }

    private fun rewriteText(
        segment: String,
        rules: List<CompiledReplaceRule>,
        rawElement: String?,
        inTitle: Boolean
    ): String {
        if (segment.isEmpty() || rawElement != null) return segment
        val replaced = if (inTitle || rules.isEmpty()) segment
            else ReaderTextReplacer.apply(segment, rules)
        return BARE_AMPERSAND.replace(replaced, "&amp;")
            .replace("<", "&lt;")
            .replace("]]>", "]]&gt;")
    }

    /** Index just past the `>` of the tag starting at [lt], respecting quoted attribute values; -1 if not a tag. */
    private fun tagEnd(xhtml: String, lt: Int): Int {
        // Tag must start with a letter, '/' + letter.
        val first = xhtml.getOrNull(lt + 1) ?: return -1
        val nameStart = if (first == '/') lt + 2 else lt + 1
        if (xhtml.getOrNull(nameStart)?.isLetter() != true) return -1
        var quote: Char? = null
        var i = lt + 1
        while (i < xhtml.length) {
            val c = xhtml[i]
            when {
                quote != null -> if (c == quote) quote = null
                c == '"' || c == '\'' -> quote = c
                c == '>' -> return i + 1
                c == '<' -> return -1
            }
            i++
        }
        return -1
    }

    private fun doctypeEnd(xhtml: String, lt: Int): Int {
        var bracketDepth = 0
        var i = lt + 2
        while (i < xhtml.length) {
            when (xhtml[i]) {
                '[' -> bracketDepth++
                ']' -> if (bracketDepth > 0) bracketDepth--
                '>' -> if (bracketDepth == 0) return i + 1
            }
            i++
        }
        return xhtml.length
    }

    private fun tagName(tag: String): String {
        val start = if (tag.startsWith("</")) 2 else 1
        var end = start
        while (end < tag.length && (tag[end].isLetterOrDigit() || tag[end] == '-' || tag[end] == ':')) end++
        return tag.substring(start, end).lowercase()
    }

    // ------------------------------------------------------------------ CSS

    private fun injectStyle(xhtml: String, config: ReadiumTransformConfig): String {
        val block = MARKER + "<style type=\"text/css\">" + buildCss(config) + "</style>"
        val headClose = xhtml.indexOf("</head>", ignoreCase = true)
        if (headClose >= 0) {
            return xhtml.substring(0, headClose) + block + xhtml.substring(headClose)
        }
        // Fallback: right after the opening <body ...> tag.
        val bodyOpen = Regex("""<body\b[^>]*>""", RegexOption.IGNORE_CASE).find(xhtml)
        if (bodyOpen != null) {
            val at = bodyOpen.range.last + 1
            return xhtml.substring(0, at) + block + xhtml.substring(at)
        }
        return block + xhtml
    }

    private fun buildCss(config: ReadiumTransformConfig): String {
        val lineHeight = config.lineHeight.coerceIn(1.0, 2.5)
        val lineHeightText = if (lineHeight % 1.0 == 0.0) {
            lineHeight.toInt().toString()
        } else {
            // Locale-independent, trailing zeros trimmed (1.60 -> 1.6).
            "%.2f".format(java.util.Locale.US, lineHeight).trimEnd('0').trimEnd('.')
        }
        val align = if (config.textJustified) "justify" else "left"
        // Prose paragraphs only: keep publisher centering/titles/captions,
        // and leave front/back matter (copyright, TOC, dedication, credits,
        // right-aligned lines) and explicitly unindented paragraphs alone.
        // Substring matches are intentional: "dedicat" covers
        // dedication/dedicatory, "credit" covers credits, "right" covers
        // right-aligned classes (and copyright again, harmlessly).
        val proseP = "body p:not([class*=\"center\"]):not([class*=\"title\"])" +
            ":not([class*=\"heading\"]):not([class*=\"caption\"]):not([align=\"center\"])" +
            ":not([class*=\"copyright\"]):not([class*=\"toc\"])" +
            ":not([class*=\"dedicat\"]):not([class*=\"credit\"])" +
            ":not([class*=\"right\"]):not([class*=\"noindent\"])" +
            ":not([class*=\"no-indent\"])"
        val css = StringBuilder()
        css.append(proseP)
            .append(",body li,body blockquote{line-height:").append(lineHeightText)
            .append(" !important;}")
        css.append(proseP).append("{text-align:").append(align).append(" !important;}")
        if (config.paragraphIndent) {
            // :first-of-type approximates "first paragraph after a heading /
            // scene break" within its parent, which stays unindented.
            css.append(proseP).append(":not(:first-of-type){text-indent:1.2em !important;}")
        }
        if (config.scrollMode) {
            // Cap full-page illustrations to the viewport in scroll mode.
            // No forced width:auto — that would blow up small inline
            // ornaments scaled down by publisher CSS/attributes; max-height
            // + max-width + object-fit only shrink oversized images.
            css.append("body img{max-width:100% !important;height:auto;}")
            css.append(
                "body figure img,body .image_full img,body div>img,body p>img" +
                    "{max-height:92vh !important;object-fit:contain;}"
            )
            css.append("body svg{max-width:100%;max-height:92vh;}")
        }
        if (config.darkTheme) {
            val bg = config.bgColorHex.takeIf { HEX_COLOR.matches(it) } ?: "#121212"
            val text = config.textColorHex.takeIf { HEX_COLOR.matches(it) } ?: "#E8E8E8"
            // Compromise: force page + headings + links, let body color
            // inherit into prose. Forcing p/div/li color would kill
            // publisher accent spans; not forcing headings leaves
            // dark-on-black "Contents" headings unreadable.
            css.append("html,body{background:").append(bg)
                .append(" !important;color:").append(text).append(" !important;}")
            css.append("body h1,body h2,body h3,body h4,body h5,body h6{color:")
                .append(text).append(" !important;}")
            css.append("body a{color:#6cb2f5 !important;}")
            // Heading links (e.g. TOC/chapter-title anchors) keep the text
            // colour instead of link blue; after the body a rule so it wins
            // at equal-or-higher specificity.
            css.append("body h1 a,body h2 a,body h3 a,body h4 a{color:")
                .append(text).append(" !important;}")
        }
        return css.toString()
    }

    // --------------------------------------------------------------- script

    private fun injectScript(xhtml: String): String {
        // Capture phase + stopPropagation so the navigator's own tap
        // handling does not also fire; navigation to omnitrack.local is
        // intercepted by the host screen to open the image viewer.
        // Tiny images (both natural dimensions < 120px: ornaments, rules,
        // drop-cap glyphs) are skipped BEFORE preventDefault, so the tap
        // falls through to the navigator and toggles the overlay instead
        // of opening the viewer on a decorative speck.
        val script = "<script type=\"text/javascript\">//<![CDATA[\n" +
            "(function(){document.addEventListener('click',function(e){" +
            "var t=e.target;var img=(t&&t.closest)?t.closest('img'):null;" +
            "if(!img)return;" +
            "if(img.naturalWidth<120&&img.naturalHeight<120)return;" +
            "e.preventDefault();e.stopPropagation();" +
            "var href=img.getAttribute('src')||img.src||'';" +
            "if(href){location.href='https://omnitrack.local/img?href='" +
            "+encodeURIComponent(href);}},true);})();\n//]]></script>"
        val bodyClose = xhtml.indexOf("</body>", ignoreCase = true)
        if (bodyClose >= 0) {
            return xhtml.substring(0, bodyClose) + script + xhtml.substring(bodyClose)
        }
        val htmlClose = xhtml.indexOf("</html>", ignoreCase = true)
        if (htmlClose >= 0) {
            return xhtml.substring(0, htmlClose) + script + xhtml.substring(htmlClose)
        }
        return xhtml + script
    }

    /** Appends missing </body>/</html> closures for elements that were opened. */
    private fun repairClosures(xhtml: String): String {
        val hasBodyOpen = Regex("""<body\b""", RegexOption.IGNORE_CASE).containsMatchIn(xhtml)
        val hasHtmlOpen = Regex("""<html\b""", RegexOption.IGNORE_CASE).containsMatchIn(xhtml)
        val hasBodyClose = xhtml.contains("</body>", ignoreCase = true)
        val hasHtmlClose = xhtml.contains("</html>", ignoreCase = true)
        var result = xhtml
        if (hasBodyOpen && !hasBodyClose) {
            result = if (hasHtmlClose) {
                val at = result.indexOf("</html>", ignoreCase = true)
                result.substring(0, at) + "</body>" + result.substring(at)
            } else {
                result + "</body>"
            }
        }
        if (hasHtmlOpen && !hasHtmlClose) {
            result += "</html>"
        }
        return result
    }
}
