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
        textJustified: Boolean = false,
        paragraphIndent: Boolean = false
    ) = ReadiumTransformConfig(
        replaceRules = rules,
        lineHeight = 1.6,
        textJustified = textJustified,
        paragraphIndent = paragraphIndent,
        darkTheme = darkTheme,
        scrollMode = scrollMode,
        bgColorHex = "#121212",
        textColorHex = "#E8E8E8"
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
        // Attributes, title, script, style, comment and CDATA untouched.
        assertTrue(result.contains("""title="foo""""))
        assertTrue(result.contains("""href="foo.xhtml""""))
        assertTrue(result.contains("<title>foo title</title>"))
        assertTrue(result.contains("""var foo = "foo";"""))
        assertTrue(result.contains(".foo{color:red}"))
        assertTrue(result.contains("<!-- foo comment -->"))
        assertTrue(result.contains("<![CDATA[foo cdata]]>"))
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
    fun darkTheme_forcesBackgroundHeadingsAndLinksOnlyWhenDark() {
        val dark = ReadiumXhtmlTransformer.transformXhtml(
            doc("<h1>Contents</h1><p>x</p>"), config(darkTheme = true)
        )
        assertTrue(dark.contains("background:#121212"))
        assertTrue(dark.contains("body h1"))
        assertTrue(dark.contains("body h6{color:#E8E8E8"))
        assertTrue(dark.contains("body a{color:#6cb2f5"))
        // Heading links keep text colour, emitted after the body a rule.
        val headingLinks = "body h1 a,body h2 a,body h3 a,body h4 a{color:#E8E8E8 !important;}"
        assertTrue(dark.contains(headingLinks))
        assertTrue(dark.indexOf(headingLinks) > dark.indexOf("body a{color:#6cb2f5"))

        val light = ReadiumXhtmlTransformer.transformXhtml(
            doc("<h1>Contents</h1><p>x</p>"), config(darkTheme = false)
        )
        assertFalse(light.contains("background:#121212"))
        assertFalse(light.contains("#6cb2f5"))
        assertFalse(light.contains("body h1 a"))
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
        // Markup introduced by a replacement is escaped, not injected.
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
        // Script still lands inside the repaired body.
        assertTrue(result.indexOf("<script") < result.indexOf("</body>"))
    }

    @Test
    fun justifiedAndIndent_scopedToProseParagraphs() {
        val result = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p>x</p>"),
            config(textJustified = true, paragraphIndent = true)
        )
        assertTrue(result.contains("line-height:1.6"))
        assertTrue(result.contains("text-align:justify"))
        assertTrue(result.contains("text-indent:1.2em"))
        assertTrue(result.contains(":not([class*=\"center\"])"))
        assertTrue(result.contains(":not(:first-of-type)"))

        val plain = ReadiumXhtmlTransformer.transformXhtml(doc("<p>x</p>"), config())
        assertTrue(plain.contains("text-align:left"))
        assertFalse(plain.contains("text-indent"))
    }

    @Test
    fun proseParagraphs_excludeFrontMatterAndNoIndentClasses() {
        val result = ReadiumXhtmlTransformer.transformXhtml(
            doc("<p>x</p>"),
            config(textJustified = true, paragraphIndent = true)
        )
        for (excluded in listOf(
            "center", "title", "heading", "caption",
            "copyright", "toc", "dedicat", "credit",
            "right", "noindent", "no-indent"
        )) {
            assertTrue(
                "missing prose exclusion for $excluded",
                result.contains(":not([class*=\"$excluded\"])")
            )
        }
    }

    @Test
    fun imageTapScript_skipsTinyOrnamentsBeforePreventDefault() {
        val result = ReadiumXhtmlTransformer.transformXhtml(doc("<p>x</p>"), config())
        val guard = "if(img.naturalWidth<120&&img.naturalHeight<120)return;"
        assertTrue(result.contains(guard))
        // Guard returns before preventDefault/stopPropagation so a tap on a
        // tiny ornament falls through to the navigator overlay toggle.
        assertTrue(result.indexOf(guard) < result.indexOf("e.preventDefault()"))
        assertTrue(result.indexOf(guard) < result.indexOf("e.stopPropagation()"))
    }
}
