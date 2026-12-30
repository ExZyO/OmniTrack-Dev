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
    val usePublisherLineHeight: Boolean = true,
    val textAlignMode: ReaderAlignmentMode = ReaderAlignmentMode.PUBLISHER,
    val hyphenationMode: ReaderHyphenationMode = ReaderHyphenationMode.PUBLISHER,
    val paragraphIndentMode: ReaderIndentMode = ReaderIndentMode.PUBLISHER,
    val darkTheme: Boolean = false,
    val scrollMode: Boolean = false,
    val bgColorHex: String = "#121212",
    val textColorHex: String = "#E8E8E8",
    val paragraphSpacingDp: Float = 18f,
    val usePublisherParagraphSpacing: Boolean = true,
    val fontSizeSp: Float = 21f,
    val italicBody: Boolean = false,
    // SERIF / SANS / MONOSPACE override only; null keeps publisher fonts.
    val fontFamilyOverride: String? = null,
    // Inline @font-face CSS for user-selected custom .ttf/.otf font files.
    val customFontFaceCss: String? = null,
    // Cinematic backdrop: html/body must not paint an opaque page.
    val transparentBackground: Boolean = false,
    // Active text selection highlight color (matches Normal reader).
    val selectionColorArgb: Int = 0xFFA65C9C.toInt()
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

    private val SCRIPT_CLOSE = Regex("""</script\b[^>]*>""", RegexOption.IGNORE_CASE)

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

        // Remove publisher <script> tags (e.g. broken kobo.js refs) before
        // prose rewrite and before OmniTrack's own script is injected.
        var result = stripPublisherScripts(cleaned)
        result = repairVoidTags(result)
        result = rewriteTextSegments(result, config.replaceRules)
        result = repairClosures(result)
        // If chapter XHTML still contains misnested or broken tags (e.g. `<strong><em>...</strong>...</em>`),
        // Chromium's strict `application/xhtml+xml` parser halts with a red XML error banner.
        // Fast-check well-formedness (~0.2ms on valid chapters) and repair via Jsoup only when invalid.
        if (!isWellFormedXml(result)) {
            result = repairMalformedXmlWithJsoup(result)
        }
        result = injectStyle(result, config)
        result = injectScript(result, config)
        return result
    }

    private val NON_XML_NAMED_ENTITY = Regex("""&(?!(?:amp|lt|gt|quot|apos);)[A-Za-z][A-Za-z0-9]*;""")

    private fun isWellFormedXml(xhtml: String): Boolean {
        return try {
            // Standard HTML named entities like &nbsp; or &mdash; are common in EPUBs without
            // an inline DTD; neutralize them only for the SAX tag-structure well-formedness check
            // so clean chapters don't unnecessarily go through Jsoup re-serialization.
            val checkInput = if (xhtml.indexOf('&') >= 0) {
                NON_XML_NAMED_ENTITY.replace(xhtml, " ")
            } else {
                xhtml
            }
            val spf = javax.xml.parsers.SAXParserFactory.newInstance().apply {
                isNamespaceAware = false
                isValidating = false
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            }
            val parser = spf.newSAXParser()
            parser.parse(
                org.xml.sax.InputSource(java.io.StringReader(checkInput)),
                org.xml.sax.helpers.DefaultHandler()
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun repairMalformedXmlWithJsoup(xhtml: String): String {
        return runCatching {
            val doc = org.jsoup.Jsoup.parse(xhtml)
            doc.outputSettings()
                .syntax(org.jsoup.nodes.Document.OutputSettings.Syntax.xml)
                .escapeMode(org.jsoup.nodes.Entities.EscapeMode.xhtml)
                .charset(Charsets.UTF_8)
                .prettyPrint(false)
            val htmlEl = doc.selectFirst("html")
            if (htmlEl != null && htmlEl.attr("xmlns").isBlank()) {
                htmlEl.attr("xmlns", "http://www.w3.org/1999/xhtml")
            }
            val serialized = doc.outerHtml()
            if (serialized.startsWith("<?xml", ignoreCase = true)) {
                serialized
            } else {
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n$serialized"
            }
        }.getOrDefault(xhtml)
    }

    // HTML void elements that must be self-closed (`/>`) in strict XHTML/XML mode;
    // unclosed `<br>` / `<hr>` / `<img>` otherwise trigger Chromium's XML parser error
    // ("Opening and ending tag mismatch: br ... and p").
    private val VOID_ELEMENTS = setOf(
        "area", "base", "br", "col", "embed", "hr", "img", "input",
        "link", "meta", "param", "source", "track", "wbr"
    )

    private fun repairVoidTags(xhtml: String): String {
        val out = StringBuilder(xhtml.length + 64)
        var i = 0
        var rawElement: String? = null
        while (i < xhtml.length) {
            val lt = xhtml.indexOf('<', i)
            if (lt < 0) {
                out.append(xhtml, i, xhtml.length)
                break
            }
            if (lt > i) out.append(xhtml, i, lt)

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
                out.append('<')
                i = lt + 1
                continue
            }
            val tag = xhtml.substring(lt, tagEnd)
            val isClosing = tag.startsWith("</")
            val name = tagName(tag)
            if (rawElement != null) {
                if (isClosing && name == rawElement) rawElement = null
                out.append(tag)
                i = tagEnd
                continue
            }
            if (!isClosing && name in RAW_ELEMENTS && !tag.trimEnd().endsWith("/>")) {
                rawElement = name
                out.append(tag)
                i = tagEnd
                continue
            }
            if (!isClosing && name in VOID_ELEMENTS && !tag.trimEnd().endsWith("/>")) {
                // Only self-close if not immediately closed by a matching `</name>` (rare XHTML)
                val closePrefix = "</$name>"
                val hasImmediateClose = xhtml.regionMatches(tagEnd, closePrefix, 0, closePrefix.length, ignoreCase = true)
                if (hasImmediateClose) {
                    out.append(tag)
                } else {
                    out.append(tag, 0, tag.length - 1).append("/>")
                }
                i = tagEnd
                continue
            }
            // Drop stray orphan closing tags for void elements (e.g. `</br>`) that would also fail XML parsing
            if (isClosing && name in VOID_ELEMENTS) {
                val alreadyWritten = out.length >= 2 && out[out.length - 2] == '/' && out[out.length - 1] == '>'
                if (!alreadyWritten) {
                    out.append(tag)
                }
                i = tagEnd
                continue
            }
            out.append(tag)
            i = tagEnd
        }
        return out.toString()
    }

    /**
     * Removes publisher `<script>...</script>` and self-closing `<script .../>`
     * tags while keeping comments, CDATA, PIs, and DOCTYPEs verbatim.
     */
    private fun stripPublisherScripts(xhtml: String): String {
        if (!xhtml.contains("script", ignoreCase = true)) return xhtml
        val out = StringBuilder(xhtml.length)
        var i = 0
        while (i < xhtml.length) {
            val lt = xhtml.indexOf('<', i)
            if (lt < 0) {
                out.append(xhtml, i, xhtml.length)
                break
            }
            if (lt > i) {
                out.append(xhtml, i, lt)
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
                out.append('<')
                i = lt + 1
                continue
            }
            val tag = xhtml.substring(lt, tagEnd)
            val name = tagName(tag)
            if (name == "script" && !tag.startsWith("</")) {
                if (tag.trimEnd().endsWith("/>")) {
                    i = tagEnd
                } else {
                    val closeMatch = SCRIPT_CLOSE.find(xhtml, tagEnd)
                    i = closeMatch?.let { it.range.last + 1 } ?: xhtml.length
                }
                continue
            }
            out.append(tag)
            i = tagEnd
        }
        return out.toString()
    }

    /**
     * Applies replace rules to text segments only (between `>` and `<`).
     * Tags/attributes, comments, CDATA, processing instructions, DOCTYPE and
     * script/style content pass through untouched; <title> text is repaired
     * for bare `&` but not rule-replaced (rules target book prose, and a
     * rewritten title would desync from TOC/metadata).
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
        val proseP = "body p:not([class*=\"center\"]):not([class*=\"title\"])" +
            ":not([class*=\"heading\"]):not([class*=\"caption\"]):not([align=\"center\"])" +
            ":not([align=\"right\"]):not([style*=\"text-align:center\"]):not([style*=\"text-align: center\"])" +
            ":not([style*=\"text-align:right\"]):not([style*=\"text-align: right\"])" +
            ":not([class*=\"copyright\"]):not([class*=\"toc\"])" +
            ":not([class*=\"dedicat\"]):not([class*=\"credit\"])" +
            ":not([class*=\"right\"]):not([class*=\"epigraph\"])" +
            ":not([class*=\"scene\"]):not([class*=\"divider\"])" +
            ":not([class*=\"footnote\"]):not([class*=\"dropcap\"])"
        val css = StringBuilder()
        if (!config.usePublisherLineHeight) {
            val lineHeight = config.lineHeight.coerceIn(1.0, 2.5)
            val lineHeightText = if (lineHeight % 1.0 == 0.0) {
                lineHeight.toInt().toString()
            } else {
                // Locale-independent, trailing zeros trimmed (1.60 -> 1.6).
                "%.2f".format(java.util.Locale.US, lineHeight).trimEnd('0').trimEnd('.')
            }
            css.append(proseP)
                .append(",body li,body blockquote{line-height:").append(lineHeightText)
                .append(" !important;}")
        }
        when (config.textAlignMode) {
            ReaderAlignmentMode.PUBLISHER -> Unit
            ReaderAlignmentMode.LEFT ->
                css.append(proseP).append("{text-align:left !important;}")
            ReaderAlignmentMode.JUSTIFY ->
                css.append(proseP).append("{text-align:justify !important;}")
        }
        when (config.hyphenationMode) {
            ReaderHyphenationMode.PUBLISHER ->
                css.append("body,body p,body li,body blockquote,body div{overflow-wrap:break-word;}")
            ReaderHyphenationMode.ON ->
                css.append(proseP).append(",body li,body blockquote{hyphens:auto !important;-webkit-hyphens:auto !important;}")
            ReaderHyphenationMode.OFF ->
                css.append("body,body p,body li,body blockquote,body h1,body h2,body h3,body h4,body div,body span")
                    .append("{hyphens:none !important;-webkit-hyphens:none !important;word-break:normal !important;overflow-wrap:break-word !important;}")
        }
        when (config.paragraphIndentMode) {
            ReaderIndentMode.PUBLISHER -> Unit
            ReaderIndentMode.ALWAYS -> {
                val indentEmText = "%.2f".format(java.util.Locale.US, ReaderTypographyPolicy.DEFAULT_CUSTOM_INDENT_EM)
                    .trimEnd('0').trimEnd('.')
                val proseIndentP = proseP +
                    ":not([class*=\"noindent\"]):not([class*=\"no-indent\"])" +
                    ":not([class*=\"first\"]):not(:first-child):not(:first-of-type)" +
                    ":not(h1+p):not(h2+p):not(h3+p):not(h4+p):not(h5+p):not(h6+p):not(hr+p)"
                css.append(proseIndentP).append("{text-indent:").append(indentEmText).append("em !important;}")
                css.append("body blockquote p,body li p{text-indent:0 !important;}")
            }
            ReaderIndentMode.NEVER ->
                css.append("body p,body blockquote p,body li p{text-indent:0 !important;}")
        }
        if (config.scrollMode) {
            css.append("body img{max-width:100% !important;height:auto;}")
            css.append(
                "body figure img,body .image_full img,body div>img,body p>img" +
                    "{display:block;margin:0 auto;max-height:92vh !important;object-fit:contain;}"
            )
            css.append("body svg{max-width:100%;max-height:92vh;}")
            // Keep consecutive in-chapter illustrations seamless without forced page breaks or huge gaps.
            css.append(
                "body figure,body .image_full,body p:has(>img:only-child),body div:has(>img:only-child)," +
                    "body p:has(>svg:only-child),body div:has(>svg:only-child)" +
                    "{page-break-before:auto !important;page-break-after:auto !important;" +
                    "break-before:auto !important;break-after:auto !important;" +
                    "margin-top:0 !important;margin-bottom:0 !important;padding:0 !important;" +
                    "min-height:0 !important;height:auto !important;text-indent:0 !important;}"
            )
        }
        if (!config.usePublisherParagraphSpacing) {
            val spacingEm = ReadiumParityLogic.paragraphSpacingEm(
                config.paragraphSpacingDp, config.fontSizeSp
            )
            val spacingText = "%.3f".format(java.util.Locale.US, spacingEm)
                .trimEnd('0').trimEnd('.')
            css.append(proseP)
                .append(",body li:not(nav li):not([class*=\"toc\"]),body blockquote{margin-bottom:")
                .append(spacingText).append("em !important;}")
        }
        if (config.italicBody) {
            css.append(proseP).append(",body li,body blockquote{font-style:italic !important;}")
        }
        val fontTargetSelectors = "html,body,body p,body li,body div,body span,body blockquote,body em,body strong,body i,body b,body a,body td,body th,body h1,body h2,body h3,body h4,body h5,body h6"
        if (!config.customFontFaceCss.isNullOrBlank()) {
            css.append(config.customFontFaceCss)
            css.append(fontTargetSelectors)
                .append("{font-family:\"OmniTrackUserFont\",serif !important;}")
            css.append("body code,body pre{font-family:monospace !important;}")
        } else {
            when (config.fontFamilyOverride?.uppercase()) {
                "SERIF" -> css.append(fontTargetSelectors).append("{font-family:serif !important;}")
                "SANS" -> css.append(fontTargetSelectors).append("{font-family:sans-serif !important;}")
                "MONOSPACE", "MONO" -> css.append(fontTargetSelectors).append("{font-family:monospace !important;}")
            }
        }
        // Force selectable text in prose/cards/headings while keeping
        // images/SVGs un-selectable for long-press fullscreen viewing.
        css.append("body p,body li,body blockquote,body div,body span,body td,body th,")
            .append("body h1,body h2,body h3,body h4,body h5,body h6{")
            .append("-webkit-user-select:text !important;user-select:text !important;}")
        // Generous invisible tap padding on tiny footnote markers (*, 1, 2)
        // without shifting surrounding inline text layout.
        css.append("body a[class*=\"noteref\"],body a[class*=\"footnote\"],")
            .append("body a[type*=\"noteref\"],body a[epub\\:type*=\"noteref\"],body a[*|type*=\"noteref\"],body sup>a,")
            .append("body a[href*=\"#fn\"],body a[href*=\"#note\"],")
            .append("body a[href*=\"#endnote\"],body a[href*=\"#foot\"]{")
            .append("padding:6px 7px !important;margin:-6px -7px !important;")
            .append("position:relative !important;z-index:2 !important;}")
        // Image long-press viewer must not trigger selection/callout.
        css.append("body img,body svg{-webkit-touch-callout:none !important;")
            .append("-webkit-user-select:none !important;user-select:none !important;}")
        // Style active text selection with the user's chosen highlight color instead of pale unreadable blue.
        css.append("::selection{background-color:")
            .append(ReadiumParityLogic.cssColorRgba(config.selectionColorArgb, 0.56))
            .append(" !important;color:#FFFFFF !important;}")
        if (config.transparentBackground) {
            val text = config.textColorHex.takeIf { HEX_COLOR.matches(it) } ?: "#E8E8E8"
            css.append(":root,html,body{--RS__backgroundColor:transparent !important;")
                .append("--USER__backgroundColor:transparent !important;")
                .append("--RS__textColor:").append(text).append(" !important;")
                .append("--USER__textColor:").append(text).append(" !important;")
                .append("background:transparent !important;")
                .append("background-color:transparent !important;color:")
                .append(text).append(" !important;}")
            // Clear opaque chapter-wrapper backgrounds so the blurred cinematic cover shows through.
            css.append("body>div,body>section,body>article,body>main{background:transparent !important;background-color:transparent !important;}")
            // Inherit theme color on unstyled headings without flattening explicit publisher heading colors.
            css.append("body h1,body h2,body h3,body h4,body h5,body h6{color:inherit;}")
            if (config.darkTheme) {
                css.append("body a{color:#6cb2f5 !important;}")
                css.append("body h1 a,body h2 a,body h3 a,body h4 a{color:inherit !important;}")
            }
        } else {
            val bg = config.bgColorHex.takeIf { HEX_COLOR.matches(it) }
                ?: if (config.darkTheme) "#121212" else "#FFFFFF"
            val text = config.textColorHex.takeIf { HEX_COLOR.matches(it) }
                ?: if (config.darkTheme) "#E8E8E8" else "#111111"
            // Force ReadiumCSS variables + root/html/body in BOTH opaque
            // themes so a freshly inflated WebView never pairs Chromium's
            // default white canvas with light user text (white-on-white).
            css.append(":root,html,body{--RS__backgroundColor:").append(bg)
                .append(" !important;--USER__backgroundColor:").append(bg)
                .append(" !important;--RS__textColor:").append(text)
                .append(" !important;--USER__textColor:").append(text)
                .append(" !important;background:").append(bg)
                .append(" !important;background-color:").append(bg)
                .append(" !important;color:").append(text).append(" !important;}")
            // Inherit theme color on unstyled headings without flattening explicit publisher heading colors.
            css.append("body h1,body h2,body h3,body h4,body h5,body h6{color:inherit;}")
            css.append("body a{color:")
                .append(if (config.darkTheme) "#6cb2f5" else "#0645ad")
                .append(" !important;}")
            css.append("body h1 a,body h2 a,body h3 a,body h4 a{color:inherit !important;}")
        }
        return css.toString()
    }

    // --------------------------------------------------------------- script

    private fun injectScript(xhtml: String, config: ReadiumTransformConfig): String {
        val safeTextHex = config.textColorHex.takeIf { HEX_COLOR.matches(it) }
            ?: if (config.darkTheme) "#E8E8E8" else "#111111"
        val darkContrastGuardJs = if (config.darkTheme) {
            "try{var fg='$safeTextHex';function liftDark(){var els=document.querySelectorAll('h1,h2,h3,h4,h5,h6,blockquote');" +
                "for(var i=0;i<els.length;i++){var c=getComputedStyle(els[i]).color||'';" +
                "var m=c.match(/rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)/);" +
                "if(!m)continue;var r=+m[1]/255,g=+m[2]/255,b=+m[3]/255;" +
                "var lum=0.299*r+0.587*g+0.114*b,sat=Math.max(r,g,b)-Math.min(r,g,b);" +
                "if(lum<0.18&&sat<0.16){els[i].style.setProperty('color',fg,'important');}}}" +
                "if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',liftDark,{once:true});}else{liftDark();}}catch(e){}"
        } else ""
        val script = "<script type=\"text/javascript\">//<![CDATA[\n" +
            "(function(){" +
            darkContrastGuardJs +
            "var timer=null,held=false,sx=0,sy=0;" +
            "function imgOf(t){if(!t||!t.closest)return null;" +
            "var i=t.closest('img');if(i)return i;" +
            "var v=t.closest('svg');if(v){var im=v.querySelector('image');" +
            "if(im)return im;}return null;}" +
            "function hrefOf(i){return i.getAttribute('src')||" +
            "i.getAttribute('xlink:href')||i.getAttribute('href')||i.src||'';}" +
            "function bigEnough(i){var r=i.getBoundingClientRect?" +
            "i.getBoundingClientRect():null;" +
            "var w=i.naturalWidth||i.clientWidth||(r?r.width:0)||0;" +
            "var h=i.naturalHeight||i.clientHeight||(r?r.height:0)||0;" +
            "return !(w<120&&h<120);}" +
            "document.addEventListener('touchstart',function(e){" +
            "if(e.touches&&e.touches.length>1){" +
            "if(timer)clearTimeout(timer);timer=null;held=false;return;}" +
            "var img=imgOf(e.target);held=false;if(!img||!bigEnough(img))return;" +
            "var t=e.touches&&e.touches[0];sx=t?t.clientX:0;sy=t?t.clientY:0;" +
            "timer=setTimeout(function(){held=true;var href=hrefOf(img);" +
            "if(href){location.href='https://omnitrack.local/img?href='" +
            "+encodeURIComponent(href);}},450);},true);" +
            "document.addEventListener('touchmove',function(e){" +
            "if(e.touches&&e.touches.length>1){" +
            "if(timer)clearTimeout(timer);timer=null;return;}" +
            "var t=e.touches&&e.touches[0];if(!t)return;" +
            "if(Math.abs(t.clientX-sx)>12||Math.abs(t.clientY-sy)>12){" +
            "if(timer)clearTimeout(timer);timer=null;}},true);" +
            "function endTouch(){if(timer)clearTimeout(timer);timer=null;}" +
            "document.addEventListener('touchend',endTouch,true);" +
            "document.addEventListener('touchcancel',endTouch,true);" +
            "document.addEventListener('click',function(e){" +
            "if(held){e.preventDefault();e.stopPropagation();held=false;return;}" +
            "var a=(e.target&&e.target.closest)?e.target.closest('a'):null;" +
            "if(!a)return;var href=a.getAttribute('href')||'';" +
            "var type=a.getAttribute('epub:type')||a.getAttribute('type')||'';" +
            "var cls=a.getAttribute('class')||'';" +
            "var frag=href.indexOf('#')>=0?href.split('#')[1]:'';" +
            "var isNote=type.indexOf('noteref')>=0||" +
            "cls.indexOf('noteref')>=0||cls.indexOf('footnote')>=0||" +
            "/^(fn|note|endnote|foot)/i.test(frag);" +
            "if(isNote&&href){e.preventDefault();e.stopPropagation();" +
            "location.href='https://omnitrack.local/footnote?href='" +
            "+encodeURIComponent(href)+'&label='" +
            "+encodeURIComponent((a.textContent||'').trim());}" +
            "},true);" +
            "var selTimer=null,lastSelSent='',prevSN=null,prevSO=-1,prevEN=null,prevEO=-1;" +
            "function emitSel(forceClear){" +
            "var br=window.OmniTrackSelectionBridge;" +
            "if(!br||!br.onSelectionChanged)return;" +
            "if(forceClear){if(lastSelSent!==''){lastSelSent='';br.onSelectionChanged('');}return;}" +
            "var s=window.getSelection();" +
            "if(!s||s.rangeCount===0||s.isCollapsed){if(lastSelSent!==''){lastSelSent='';br.onSelectionChanged('');}return;}" +
            "var t=s.toString();if(!t||!t.trim()){if(lastSelSent!==''){lastSelSent='';br.onSelectionChanged('');}return;}" +
            "var r=s.getRangeAt(0);var rect=r.getBoundingClientRect();" +
            "var c=r.commonAncestorContainer;var root=(c.nodeType===3?c.parentNode:c);" +
            "var pre=document.createRange();pre.selectNodeContents(root);pre.setEnd(r.startContainer,r.startOffset);" +
            "var post=document.createRange();post.selectNodeContents(root);post.setStart(r.endContainer,r.endOffset);" +
            "var payload=JSON.stringify({t:t,b:pre.toString().slice(-80),a:post.toString().slice(0,80)," +
            "l:rect.left,tp:rect.top,rt:rect.right,bt:rect.bottom," +
            "vw:window.innerWidth||0,vh:window.innerHeight||0," +
            "r:(typeof window.readium!=='undefined'?1:0)});" +
            "lastSelSent=payload;br.onSelectionChanged(payload);}" +
            "function otVp(){" +
            "var vv=window.visualViewport;" +
            "var vw=(vv&&vv.width>0)?vv.width:(window.innerWidth||document.documentElement.clientWidth||0);" +
            "var vh=(vv&&vv.height>0)?vv.height:(window.innerHeight||document.documentElement.clientHeight||0);" +
            "return {w:vw,h:vh};}" +
            "function otScrollEl(vh){" +
            "var cands=[document.scrollingElement,document.documentElement,document.body];" +
            "for(var i=0;i<cands.length;i++){var c=cands[i];if(c&&c.scrollHeight>vh+2)return c;}" +
            "return document.scrollingElement||document.documentElement||document.body;}" +
            "function otValidEndRect(r,movedEnd){" +
            "var rects=r.getClientRects();var valid=[];" +
            "if(rects){for(var i=0;i<rects.length;i++){var rc=rects[i];if(rc&&rc.width>0.5&&rc.height>0.5)valid.push(rc);}}" +
            "if(valid.length>0)return (movedEnd==='start')?valid[0]:valid[valid.length-1];" +
            "return r.getBoundingClientRect();}" +
            "function otCaretTextAt(px,py){" +
            "var cr=null;" +
            "if(document.caretRangeFromPoint){cr=document.caretRangeFromPoint(px,py);}" +
            "else if(document.caretPositionFromPoint){var cp=document.caretPositionFromPoint(px,py);" +
            "if(cp&&cp.offsetNode){cr=document.createRange();cr.setStart(cp.offsetNode,cp.offset);cr.collapse(true);}}" +
            "return (cr&&cr.startContainer&&cr.startContainer.nodeType===3)?cr:null;}" +
            "function otFindCaretNear(tx,ty,vw,vh,dir){" +
            "var pts=[[tx,ty],[vw*0.5,ty],[tx,ty+dir*12],[vw*0.5,ty+dir*12],[tx,ty-dir*14],[vw*0.5,ty-dir*14],[vw*0.25,ty],[vw*0.75,ty],[vw*0.5,ty-dir*28]];" +
            "for(var i=0;i<pts.length;i++){" +
            "var px=Math.min(Math.max(pts[i][0],12),vw-12);" +
            "var py=Math.min(Math.max(pts[i][1],8),vh-8);" +
            "var hit=otCaretTextAt(px,py);if(hit)return hit;}" +
            "return null;}" +
            "window.__otEmitSettledSel=function(){if(selTimer){clearTimeout(selTimer);selTimer=null;}emitSel(false);};" +
            "window.__otExtendSelectionAt=function(xFrac,yFrac,movedEnd,dir){" +
            "try{var vp=otVp();if(vp.w<=0||vp.h<=0)return 0;" +
            "var s=window.getSelection();if(!s||s.rangeCount===0||s.isCollapsed)return 0;" +
            "var r=s.getRangeAt(0);" +
            "var fixN=(movedEnd==='start')?r.endContainer:r.startContainer;" +
            "var fixO=(movedEnd==='start')?r.endOffset:r.startOffset;" +
            "if(!fixN||!document.body||!document.body.contains(fixN))return 0;" +
            "var tx=Math.min(Math.max(xFrac*vp.w,12),vp.w-12);" +
            "var ty=Math.min(Math.max(yFrac*vp.h,12),vp.h-12);" +
            "var cr=otFindCaretNear(tx,ty,vp.w,vp.h,dir||1);" +
            "if(!cr||(cr.startContainer===fixN&&cr.startOffset===fixO))return 0;" +
            "s.setBaseAndExtent(fixN,fixO,cr.startContainer,cr.startOffset);" +
            "if(s.rangeCount>0&&!s.isCollapsed){var nr=s.getRangeAt(0);" +
            "prevSN=nr.startContainer;prevSO=nr.startOffset;prevEN=nr.endContainer;prevEO=nr.endOffset;" +
            "window.__otSyntheticSel={sn:nr.startContainer,so:nr.startOffset,en:nr.endContainer,eo:nr.endOffset};" +
            "return 1;}return 0;}catch(e){return 0;}};" +
            "window.__otAutoScrollExtend=function(stepPx,xFrac,yFrac,movedEnd,allowExtend){" +
            "try{var vp=otVp();if(vp.w<=0||vp.h<=0)return 'edge:vp0';" +
            "var el=otScrollEl(vp.h);if(!el)return 'edge:noel';" +
            "var curTop=(el.scrollTop||window.scrollY||0),sh=el.scrollHeight||0;" +
            "if(stepPx<0&&curTop<=1)return 'edge:top';" +
            "if(stepPx>0&&curTop+vp.h>=sh-2)return 'edge:bot';" +
            "var s=window.getSelection();if(!s||s.rangeCount===0||s.isCollapsed)return 'none';" +
            "window.scrollBy(0,stepPx);" +
            "var afterTop=(el.scrollTop||window.scrollY||0);" +
            "if(Math.abs(afterTop-curTop)<0.5){el.scrollTop=curTop+stepPx;afterTop=(el.scrollTop||window.scrollY||0);}" +
            "if(Math.abs(afterTop-curTop)<0.5){return 'stuck:'+Math.round(curTop)+'|sh='+Math.round(sh)+'|vh='+Math.round(vp.h)+'|tag='+el.tagName;}" +
            // During touch-tracked long-press drag (allowExtend=true), actively extend the
            // selection into newly revealed lines as the page scrolls. During Chromium PopupWindow
            // handle drag (allowExtend=false), scroll only so Chromium never aborts the active handle drag.
            "if(allowExtend&&typeof window.__otExtendSelectionAt==='function'){" +
            "window.__otExtendSelectionAt(xFrac,yFrac,movedEnd,stepPx>0?1:-1);}" +
            "return 'ok:'+Math.round(curTop)+'->'+Math.round(afterTop)+'|sh='+Math.round(sh);}" +
            "catch(e){return 'err';}};" +
            "function sendEdge(br,dir,prox,xf,yf,end,diag){" +
            "if(br.onSelectionDragEdgeDiag){br.onSelectionDragEdgeDiag(dir,prox,xf,yf,end,diag||'');}" +
            "else if(br.onSelectionDragEdge){br.onSelectionDragEdge(dir,prox,xf,yf,end);}}" +
            "document.addEventListener('selectionchange',function(){" +
            "if(window.__otExpanding)return;" +
            "var br=window.OmniTrackSelectionBridge;" +
            "if(!br||!br.onSelectionChanged)return;" +
            "var s=window.getSelection();" +
            "if(!s||s.rangeCount===0||s.isCollapsed){" +
            "window.__otSyntheticSel=null;prevSN=null;prevSO=-1;prevEN=null;prevEO=-1;" +
            "sendEdge(br,0,0,0.5,0.5,'end','collapsed');" +
            "if(selTimer)clearTimeout(selTimer);selTimer=null;emitSel(true);return;}" +
            "var r=s.getRangeAt(0);" +
            "var syn=window.__otSyntheticSel;" +
            "if(syn&&r.startContainer===syn.sn&&r.startOffset===syn.so&&r.endContainer===syn.en&&r.endOffset===syn.eo){" +
            "window.__otSyntheticSel=null;return;}" +
            "if(br.onSelectionChanging){br.onSelectionChanging();}" +
            "try{var vp=otVp();" +
            "if(vp.w>0&&vp.h>0){" +
            "var startMoved=(prevSN!==null)&&(r.startContainer!==prevSN||r.startOffset!==prevSO);" +
            "var endMoved=(prevEN!==null)&&(r.endContainer!==prevEN||r.endOffset!==prevEO);" +
            "var movedEnd=(startMoved&&!endMoved)?'start':'end';" +
            "prevSN=r.startContainer;prevSO=r.startOffset;prevEN=r.endContainer;prevEO=r.endOffset;" +
            "if(startMoved||endMoved){" +
            "var er=otValidEndRect(r,movedEnd);" +
            // Account for Chromium's ~45px blue teardrop handle hanging BELOW er.bottom plus
            // paragraph spacing so dragging either handle near the screen edge reliably scrolls.
            "var ezTop=Math.max(88,Math.min(136,vp.h*0.16));" +
            "var ezBot=Math.max(112,Math.min(176,vp.h*0.22));" +
            "var dir=0,prox=0,ax=vp.w*0.5,ay=vp.h*0.5;" +
            "if(er&&er.height>0){" +
            "ax=(movedEnd==='start')?er.left:er.right;" +
            "if(er.top<ezTop){dir=-1;prox=Math.min(1,Math.max(0.15,(ezTop-er.top)/ezTop));ay=Math.max(12,er.top);}" +
            "else if(vp.h-er.bottom<ezBot){dir=1;prox=Math.min(1,Math.max(0.15,(ezBot-(vp.h-er.bottom))/ezBot));ay=Math.min(vp.h-12,er.bottom);}}" +
            "var sc=otScrollEl(vp.h);var st=sc?(sc.scrollTop||window.scrollY||0):0;var sh=sc?(sc.scrollHeight||0):0;" +
            "var diag='t='+Math.round(er?er.top:-1)+',b='+Math.round(er?er.bottom:-1)+',vh='+Math.round(vp.h)+',ezt='+Math.round(ezTop)+',ezb='+Math.round(ezBot)+',st='+Math.round(st)+',sh='+Math.round(sh)+',tag='+(sc?sc.tagName:'none');" +
            "sendEdge(br,dir,prox,ax/vp.w,ay/vp.h,movedEnd,diag);}" +
            "else{sendEdge(br,0,0,0.5,0.5,'end','init');}" +
            "}}catch(e){}" +
            "if(selTimer)clearTimeout(selTimer);" +
            "selTimer=setTimeout(function(){selTimer=null;emitSel(false);},90);" +
            "},true);" +
            "var scrollThrottle=0;" +
            "window.addEventListener('scroll',function(){" +
            "var br=window.OmniTrackSelectionBridge;" +
            "if(!br||!br.onScrollProgress)return;" +
            "var el=document.scrollingElement||document.documentElement;" +
            "if(!el)return;" +
            "var st=el.scrollTop||window.scrollY||0,sh=el.scrollHeight||0,ih=window.innerHeight||0;" +
            "var atEdge=(st<=2)||(st+ih>=sh-6);" +
            "var now=Date.now();if(!atEdge&&now-scrollThrottle<40)return;scrollThrottle=now;" +
            "br.onScrollProgress(st,sh,ih);" +
            "},{passive:true});})();\n//]]></script>"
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
