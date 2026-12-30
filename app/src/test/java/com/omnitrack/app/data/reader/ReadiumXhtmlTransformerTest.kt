package com.omnitrack.app.data.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadiumXhtmlTransformerTest {

    private fun rule(original: String, replacement: String) = CompiledReplaceRule(
        originalText = original,
        replacementText = replacement,
        isRegex = false,
        caseSensitive = true,
        regex = null
    )

    private fun config(
        rules: List<CompiledReplaceRule> = emptyList(),
        darkTheme: Boolean = false,
        scrollMode: Boolean = false,
        textAlignMode: ReaderAlignmentMode = ReaderAlignmentMode.PUBLISHER,
        paragraphIndentMode: ReaderIndentMode = ReaderIndentMode.PUBLISHER,
        hyphenationMode: ReaderHyphenationMode = ReaderHyphenationMode.PUBLISHER,
        usePublisherLineHeight: Boolean = true,
        usePublisherParagraphSpacing: Boolean = true
    ) = ReadiumTransformConfig(
        replaceRules = rules,
        lineHeight = 1.6,
        usePublisherLineHeight = usePublisherLineHeight,
        textAlignMode = textAlignMode,
        hyphenationMode = hyphenationMode,
        paragraphIndentMode = paragraphIndentMode,
        darkTheme = darkTheme,
        scrollMode = scrollMode,
        bgColorHex = if (darkTheme) "#121212" else "#FFFFFF",
        textColorHex = if (darkTheme) "#E8E8E8" else "#111111",
        usePublisherParagraphSpacing = usePublisherParagraphSpacing
    )

    private fun doc(body: String, head: String = "<title>foo title</title>") =
        "<html><head>$head</head><body>$body</body></html>"

    @Test
    fun replaceRules_applyToTextNodesOnly() {
        val input = doc(
            """<p title="foo" data-x="foo">foo and foo</p>""" +
                """<a href="foo.xhtml">foo link</a>""" +
                """<script>var foo = "foo";</script>""" +
                """<style>.foo{color:red}</style>""" +
                """<!-- foo comment --><p><![CDATA[foo cdata]]></p>"""
        )
        val result = ReadiumXhtmlTransformer.transformXhtml(
            input, config(rules = listOf(rule("foo", "bar")))
        )
        // Text nodes replaced.
        assertTrue(result.contains(">bar and bar</p>"))
        assertTrue(result.contains(">bar link</a>"))
        // Attributes, title, style, comment and CDATA untouched; publisher script stripped.
        assertTrue(result.contains("""title="foo""""))
        assertTrue(result.contains("""href="foo.xhtml""""))
        assertTrue(result.contains("<title>foo title</title>"))
        assertFalse(result.contains("""var foo = "foo";"""))
        assertTrue(result.contains(".foo{color:red}"))
        assertTrue(result.contains("<!-- foo comment -->"))
        assertTrue(result.contains("<![CDATA[foo cdata]]>"))
    }

    @Test
    fun publisherScripts_strippedWhileOmniTrackScriptPreserved() {
        val input = doc(
            body = """<p>hello</p><script>if (a > b) { alert("bad"); }</script>""" +
                """<!-- <script>commented</script> -->""",
            head = """<title>t</title><script type="text/javascript" src="../js/kobo.js"></script>""" +
                """<SCRIPT src="../js/self.js"/>"""
        )
        val result = ReadiumXhtmlTransformer.transformXhtml(input, config())
        assertFalse(result.contains("kobo.js"))
        assertFalse(result.contains("self.js"))
        assertFalse(result.contains("""alert("bad")"""))
        assertTrue(result.contains("<!-- <script>commented</script> -->"))
        assertTrue(result.contains("https://omnitrack.local/img?href="))
        assertTrue(result.contains("https://omnitrack.local/footnote?href="))
    }

    @Test
    fun transform_isIdempotent() {
        val once = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p>hello</p>"), config(rules = listOf(rule("hello", "hi")))
        )
        val twice = ReadiumXhtmlTransformer.transformXhtml(
            once, config(rules = listOf(rule("hi", "bye")))
        )
        assertEquals(once, twice)
        assertEquals(1, once.split(ReadiumXhtmlTransformer.MARKER).size - 1)
        assertTrue(once.contains("<p>hi</p>"))
    }

    @Test
    fun styleAndScript_injectedBeforeHeadAndBodyClose() {
        val result = ReadiumXhtmlTransformer.transformXhtml(doc("<p>x</p>"), config())
        val styleAt = result.indexOf("<style")
        val headCloseAt = result.indexOf("</head>")
        val scriptAt = result.indexOf("<script")
        val bodyCloseAt = result.indexOf("</body>")
        assertTrue(styleAt in 0 until headCloseAt)
        assertTrue(result.contains(ReadiumXhtmlTransformer.MARKER))
        assertTrue(scriptAt in 0 until bodyCloseAt)
        assertTrue(result.contains("https://omnitrack.local/img?href="))
        assertTrue(result.contains("encodeURIComponent"))
        assertTrue(result.contains("stopPropagation"))
        assertTrue(result.contains("preventDefault"))
    }

    @Test
    fun style_fallsBackAfterBodyOpenWhenNoHead() {
        val result = ReadiumXhtmlTransformer.transformXhtml(
            "<html><body class=\"c\"><p>x</p></body></html>", config()
        )
        assertTrue(result.indexOf("<style") > result.indexOf("<body"))
        assertTrue(result.indexOf("<style") < result.indexOf("<p>"))
    }

    @Test
    fun imageCap_onlyInScrollMode() {
        val scroll = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p>x</p>"), config(scrollMode = true)
        )
        assertTrue(scroll.contains("max-height:92vh"))
        assertTrue(scroll.contains("object-fit:contain"))
        assertTrue(scroll.contains("max-width:100%"))

        val paged = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p>x</p>"), config(scrollMode = false)
        )
        assertFalse(paged.contains("92vh"))
        assertFalse(paged.contains("object-fit"))
    }

    @Test
    fun darkTheme_preservesHeadingColorsAndGuardsUnreadableDarkText() {
        val dark = ReadiumXhtmlTransformer.transformXhtml(
            doc("<h1>Contents</h1><p>x</p>"), config(darkTheme = true)
        )
        assertTrue(dark.contains("background:#121212"))
        assertTrue(dark.contains("body h1,body h2,body h3,body h4,body h5,body h6{color:inherit;}"))
        assertFalse(dark.contains("body h6{color:#E8E8E8 !important"))
        assertTrue(dark.contains("body a{color:#6cb2f5"))
        val headingLinks = "body h1 a,body h2 a,body h3 a,body h4 a{color:inherit !important;}"
        assertTrue(dark.contains(headingLinks))
        assertTrue(dark.indexOf(headingLinks) > dark.indexOf("body a{color:#6cb2f5"))
        assertTrue(dark.contains("liftDark"))
        assertFalse(dark.contains("body blockquote:not"))

        val light = ReadiumXhtmlTransformer.transformXhtml(
            doc("<h1>Contents</h1><p>x</p>"), config(darkTheme = false)
        )
        assertFalse(light.contains("background:#121212"))
        assertFalse(light.contains("#6cb2f5"))
        assertFalse(light.contains("liftDark"))
        assertTrue(light.contains("background:#FFFFFF"))
        assertTrue(light.contains("body a{color:#0645ad"))
    }

    @Test
    fun opaqueCss_forcesPageBackgroundAndTextInBothThemes() {
        val light = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p class=\"copyright\">x</p>"),
            config(darkTheme = false)
        )
        assertTrue(light.contains("--USER__backgroundColor:#FFFFFF"))
        assertTrue(light.contains("--USER__textColor:#111111"))
        assertTrue(light.contains("background-color:#FFFFFF"))
        assertTrue(light.contains("color:#111111"))

        val dark = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p class=\"copyright\">x</p>"),
            config(darkTheme = true)
        )
        assertTrue(dark.contains("--USER__backgroundColor:#121212"))
        assertTrue(dark.contains("--USER__textColor:#E8E8E8"))
        assertTrue(dark.contains("background-color:#121212"))
        assertTrue(dark.contains("color:#E8E8E8"))
    }

    @Test
    fun entities_preservedAndReplacementMarkupEscaped() {
        val input = doc("<p>fish &amp; chips&nbsp;—&#160;dash&#x2014; foo</p>")
        val result = ReadiumXhtmlTransformer.transformXhtml(
            input, config(rules = listOf(rule("foo", "a & b <c>")))
        )
        assertTrue(result.contains("fish &amp; chips&nbsp;"))
        assertTrue(result.contains("&#160;dash&#x2014;"))
        assertFalse(result.contains("&amp;amp;"))
        assertTrue(result.contains("a &amp; b &lt;c>"))
    }

    @Test
    fun malformed_bareAmpersandBomControlCharsAndMissingClosuresRepaired() {
        val input = "\uFEFF<html><head></head><body><p>Tom & Jerry\u0001 and 3 < 5"
        val result = ReadiumXhtmlTransformer.transformXhtml(input, config())
        assertFalse(result.contains("\uFEFF"))
        assertFalse(result.contains("\u0001"))
        assertTrue(result.contains("Tom &amp; Jerry"))
        assertTrue(result.contains("3 &lt; 5"))
        assertTrue(result.endsWith("</body></html>"))
        assertTrue(result.indexOf("<script") < result.indexOf("</body>"))
    }

    @Test
    fun publisherDefaultsEmitNoTypographyOverrides_andCustomModesApplyIdentically() {
        val pub = ReadiumXhtmlTransformer.transformXhtml(doc("<p>x</p>"), config())
        assertFalse(pub.contains("line-height:"))
        assertFalse(pub.contains("text-align:justify"))
        assertFalse(pub.contains("text-align:left"))
        assertFalse(pub.contains("text-indent:"))
        assertFalse(pub.contains("margin-bottom:"))
        assertFalse(pub.contains("hyphens:"))

        val custom = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p>x</p>"),
            config(
                textAlignMode = ReaderAlignmentMode.JUSTIFY,
                paragraphIndentMode = ReaderIndentMode.ALWAYS,
                usePublisherLineHeight = false,
                usePublisherParagraphSpacing = false
            )
        )
        assertTrue(custom.contains("line-height:1.6 !important"))
        assertTrue(custom.contains("text-align:justify !important"))
        assertTrue(custom.contains("text-indent:1.5em !important"))
        assertTrue(custom.contains(":not([class*=\"center\"])"))
        assertTrue(custom.contains(":not(h1+p)"))
        assertTrue(custom.contains(":not(hr+p)"))
        assertTrue(custom.contains("body blockquote p,body li p{text-indent:0 !important;}"))
        assertTrue(custom.contains(
            "body li:not(nav li):not([class*=\"toc\"]),body blockquote{margin-bottom:"))

        val leftNever = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p>x</p>"),
            config(
                textAlignMode = ReaderAlignmentMode.LEFT,
                paragraphIndentMode = ReaderIndentMode.NEVER
            )
        )
        assertTrue(leftNever.contains("text-align:left !important"))
        assertTrue(leftNever.contains("body p,body blockquote p,body li p{text-indent:0 !important;}"))
    }

    @Test
    fun proseParagraphs_excludeFrontMatterAndNoIndentClasses() {
        val result = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p>x</p>"),
            config(
                textAlignMode = ReaderAlignmentMode.JUSTIFY,
                paragraphIndentMode = ReaderIndentMode.ALWAYS
            )
        )
        for (excluded in listOf(
            "center", "title", "heading", "caption",
            "copyright", "toc", "dedicat", "credit",
            "right", "noindent", "no-indent", "epigraph", "scene", "divider", "footnote", "dropcap"
        )) {
            assertTrue(
                "missing prose exclusion for $excluded",
                result.contains(":not([class*=\"$excluded\"])")
            )
        }
    }

    @Test
    fun imageHoldScript_tapFallsThroughHoldOpensViewer() {
        val result = ReadiumXhtmlTransformer.transformXhtml(doc("<p>x</p>"), config())
        assertTrue(result.contains("450"))
        assertTrue(result.contains("touchstart"))
        assertTrue(result.contains("omnitrack.local/footnote"))
        assertTrue(result.contains("-webkit-touch-callout:none"))
        assertTrue(result.contains("e.touches.length>1"))
        assertTrue(result.contains("getBoundingClientRect"))
    }

    @Test
    fun cinematicCss_overridesReadiumCssVariables() {
        val result = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p>x</p>"),
            config(darkTheme = true).copy(transparentBackground = true)
        )
        assertTrue(result.contains("--RS__backgroundColor:transparent"))
        assertTrue(result.contains("--USER__backgroundColor:transparent"))
        assertTrue(result.contains("--USER__textColor:#E8E8E8"))
        assertTrue(result.contains("background-color:transparent"))
        assertTrue(result.contains("body>div,body>section,body>article,body>main"))
        assertTrue(result.contains("body a{color:#6cb2f5"))
        assertTrue(result.contains("body h1 a"))
        assertTrue(result.contains("onScrollProgress"))
    }

    @Test
    fun selectionAndFootnoteHitboxCss_injectedWithImageSelectDisabled() {
        val result = ReadiumXhtmlTransformer.transformXhtml(doc("<p>x</p>"), config())
        val proseSelect = result.indexOf("user-select:text !important;")
        val imgNoSelect = result.indexOf("user-select:none !important;")
        assertTrue(proseSelect > 0)
        assertTrue(imgNoSelect > proseSelect)
        assertTrue(result.contains("body sup>a"))
        assertTrue(result.contains("""body a[epub\:type*="noteref"]"""))
        assertTrue(result.contains("""body a[*|type*="noteref"]"""))
        assertTrue(result.contains("padding:6px 7px !important;margin:-6px -7px !important;"))
        assertTrue(result.contains("selectionchange"))
        assertTrue(result.contains("OmniTrackSelectionBridge"))
        assertTrue(result.contains("onSelectionChanging"))
        assertTrue(result.contains("__otExpanding"))
        assertFalse(result.contains("payload!==lastSelSent"))
    }

    @Test
    fun hyphenationMode_controlsPublisherVsAutoVsNone() {
        val publisher = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p>Spectral</p>"),
            config(textAlignMode = ReaderAlignmentMode.JUSTIFY, hyphenationMode = ReaderHyphenationMode.PUBLISHER)
        )
        assertFalse(publisher.contains("hyphens:auto"))
        assertFalse(publisher.contains("hyphens:none"))

        val noSplit = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p>Spectral</p>"),
            config(textAlignMode = ReaderAlignmentMode.JUSTIFY, hyphenationMode = ReaderHyphenationMode.OFF)
        )
        assertTrue(noSplit.contains("hyphens:none !important;"))
        assertTrue(noSplit.contains("word-break:normal !important;"))
        assertFalse(noSplit.contains("hyphens:auto"))

        val withSplit = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p>Spectral</p>"),
            config(textAlignMode = ReaderAlignmentMode.LEFT, hyphenationMode = ReaderHyphenationMode.ON)
        )
        assertTrue(withSplit.contains("hyphens:auto !important;"))
    }

    @Test
    fun misnestedTags_repairedIntoWellFormedXhtml() {
        val broken = """<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>Ch 1</title></head><body>
<p><strong><em>Overlord</strong>: The great King of Terror.</em></p>
</body></html>"""
        val repaired = ReadiumXhtmlTransformer.transformXhtml(broken, config(darkTheme = true))
        // Must be valid XML without any misnested <strong><em>...</strong>...</em>
        val spf = javax.xml.parsers.SAXParserFactory.newInstance()
        spf.newSAXParser().parse(
            org.xml.sax.InputSource(java.io.StringReader(repaired)),
            org.xml.sax.helpers.DefaultHandler()
        )
        assertTrue(repaired.contains("Overlord"))
        assertTrue(repaired.contains("The great King of Terror."))
        assertFalse(repaired.contains("body blockquote:not"))
        assertTrue(repaired.contains("liftDark"))
    }

    @Test
    fun sanitizeContainerXml_stripsTrailingJunkAfterContainerClose() {
        val corrupt = """<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
   <rootfiles>
      <rootfile full-path="content.opf" media-type="application/oebps-package+xml"/>
   </rootfiles>
</container>
    ve"""
        val fixed = ReadiumEpubEngine.sanitizeContainerXml(corrupt)
        assertTrue(fixed != null && fixed.endsWith("</container>") && !fixed.contains("\n    ve"))
        // Verify sanitized XML parses cleanly
        javax.xml.parsers.SAXParserFactory.newInstance().newSAXParser().parse(
            org.xml.sax.InputSource(java.io.StringReader(fixed!!)),
            org.xml.sax.helpers.DefaultHandler()
        )
    }

    @Test
    fun isClosedZipThrowable_matchesDirectAndNestedClosedErrors() {
        assertTrue(isClosedZipThrowable(IllegalStateException("zip file closed")))
        assertTrue(isClosedZipThrowable(RuntimeException("wrap", IllegalStateException("Zip file closed"))))
        assertTrue(isClosedZipThrowable(java.io.IOException("Stream closed")))
        assertFalse(isClosedZipThrowable(IllegalStateException("other error")))
        assertFalse(isClosedZipThrowable(null))
    }

    @Test
    fun shouldRunEagerFullArtExtraction_skipsHugeArtHeavyEpubs() {
        assertTrue(EpubBookSession.shouldRunEagerFullArtExtraction(fileSizeBytes = 20L * 1024 * 1024, discoveredImageCount = 12))
        assertFalse(EpubBookSession.shouldRunEagerFullArtExtraction(fileSizeBytes = 20L * 1024 * 1024, discoveredImageCount = 0))
        assertFalse("1GB+ EPUB must skip eager extraction", EpubBookSession.shouldRunEagerFullArtExtraction(fileSizeBytes = 1024L * 1024 * 1024, discoveredImageCount = 40))
        assertFalse("150MB threshold must skip eager extraction", EpubBookSession.shouldRunEagerFullArtExtraction(fileSizeBytes = 150L * 1024 * 1024, discoveredImageCount = 5))
        assertFalse("80+ image book must skip eager extraction", EpubBookSession.shouldRunEagerFullArtExtraction(fileSizeBytes = 40L * 1024 * 1024, discoveredImageCount = 80))
    }
}

