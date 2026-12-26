package com.omnitrack.app.data.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubCssCascadeEngineTest {

    @Test
    fun parsesNestedMediaDarkModeAndSpecificityCascade() {
        val css = """
            @charset "UTF-8";
            body { font-size: 1em; color: #1a1a1a; }
            h1 { font-size: 1.65em; text-align: center; border-bottom: 1px solid #e2e8f0; margin-top: 2em; }
            p { text-align: justify; text-indent: 1.5em; }
            h1 + p, p.first { text-indent: 0 !important; }
            h1 + p::first-letter { font-size: 3.2em; float: left; font-weight: 700; }
            p.divider { text-align: center; text-indent: 0; letter-spacing: 0.35em; color: #94a3b8; }
            blockquote { border-left: 3px solid #cbd5e1; font-style: italic; background-color: #f8fafc; text-align: left !important; }
            blockquote.author-note { border-left: 4px solid #6366f1; font-style: normal; border-radius: 6px; }
            @media (prefers-color-scheme: dark) {
                h1 { border-bottom-color: #334155; }
                blockquote.author-note { border-left-color: #818cf8; background-color: #1e293b; color: #e2e8f0; }
            }
            @media print {
                p { display: none; }
            }
        """.trimIndent()

        val sheet = EpubCssCascadeEngine.parse(listOf(css))
        val html = """
            <html><body>
              <h1>Volume 4 - Chapter 14: The Worksite</h1>
              <p>When they got back to the inn, Suirei was waiting for them quietly by the door.</p>
              <p>Regular second paragraph should still allow normal user indentation.</p>
              <p class="divider">* * *</p>
              <blockquote class="author-note"><p>Translator note about the imperial court.</p></blockquote>
            </body></html>
        """.trimIndent()

        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "Ch 14",
            tocTitle = "Ch 14",
            cssStyles = sheet.legacyClassMap,
            cssStylesheet = sheet
        )

        assertEquals(5, parsed.blocks.size)

        val h1 = parsed.blocks[0] as EpubBlock.Heading
        assertTrue(h1.isCentered)
        assertEquals(1.65f, h1.fontSizeScale ?: 0f, 0.01f)
        assertTrue(h1.borderBottomWidthDp >= 0.9f)
        assertEquals(0xFF334155.toInt(), h1.darkBorderColorArgb)

        val p1 = parsed.blocks[1] as EpubBlock.Paragraph
        assertTrue("h1 + p must suppress indent", p1.suppressIndent)
        assertTrue("h1 + p::first-letter must activate drop cap", p1.isDropCap)
        assertEquals(
            "h1 + p::first-letter font-size: 3.2em must not be clamped to 2.2em",
            3.2f,
            p1.dropCapFontSizeEm ?: 0f,
            0.01f
        )

        val p2 = parsed.blocks[2] as EpubBlock.Paragraph
        assertFalse("Second paragraph must not suppress indent", p2.suppressIndent)
        assertFalse("Second paragraph must not be drop cap", p2.isDropCap)

        val div = parsed.blocks[3] as EpubBlock.Paragraph
        assertTrue("p.divider must be detected as scene divider", div.isSceneDivider)
        assertTrue(div.isCentered)
        assertEquals(0.35f, div.letterSpacingEm ?: 0f, 0.01f)

        val noteBox = parsed.blocks[4] as EpubBlock.StyledBox
        assertTrue("author-note should be left-border-only callout", noteBox.isLeftBorderOnly)
        assertEquals(4f, noteBox.borderLeftDp, 0.1f)
        assertEquals(0xFF6366F1.toInt(), noteBox.borderColorArgb)
        assertEquals(0xFF818CF8.toInt(), noteBox.darkBorderColorArgb)
        assertEquals(0xFF1E293B.toInt(), noteBox.darkBackgroundColorArgb)
        assertFalse("blockquote.author-note overrides italic to normal", noteBox.isItalic)
        assertEquals(6f, noteBox.borderRadiusDp, 0.1f)
    }

    @Test
    fun skipsDisplayNoneAndRespectsListStyleNoneAndPreWhitespace() {
        val css = """
            .sr-only { display: none; }
            #TOC li { list-style: none; }
            hr { width: 35%; border-top: 1px dashed #888888; }
        """.trimIndent()
        val sheet = EpubCssCascadeEngine.parse(listOf(css))
        // NOTE: the <pre> newline/indent must stay outside trimIndent(), which
        // runs after interpolation and would treat the 4-space indent as the
        // common minimal indent and strip it before the parser sees it.
        val html = """
            <html><body>
              <p class="sr-only">Hidden screen reader text</p>
              <nav id="TOC"><ul><li><a href="ch1.xhtml">Chapter 1</a></li></ul></nav>
              <pre>  Line 1""".trimIndent() +
            "\n    Indented Line 2</pre>\n              <hr/>\n            </body></html>"

        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "Test",
            tocTitle = "Test",
            cssStyles = sheet.legacyClassMap,
            cssStylesheet = sheet
        )

        assertEquals(3, parsed.blocks.size)
        val tocItem = parsed.blocks[0] as EpubBlock.Paragraph
        assertEquals("Chapter 1", tocItem.text)
        assertNull("list-style: none must omit bullet marker", tocItem.listPrefix)

        val preBlock = parsed.blocks[1] as EpubBlock.Paragraph
        assertTrue(preBlock.preserveWhitespace)
        assertTrue("Preserves leading indentation inside <pre>", preBlock.text.contains("    Indented Line 2"))

        val hr = parsed.blocks[2] as EpubBlock.Divider
        assertEquals(0.35f, hr.widthFraction, 0.01f)
        assertEquals("dashed", hr.borderStyle)
    }

    @Test
    fun parsesRichMultiColumnTableWithCaptionHeadersColspanAndInlineSpans() {
        val html = """
            <html><body>
              <table>
                <caption>Character Status</caption>
                <thead>
                  <tr><th>Stat</th><th style="text-align:right">Value</th></tr>
                </thead>
                <tbody>
                  <tr><td><strong>Strength</strong></td><td style="text-align:right;color:#ef4444">99</td></tr>
                  <tr><td colspan="2" style="text-align:center"><em>Awakened</em></td></tr>
                </tbody>
              </table>
            </body></html>
        """.trimIndent()

        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "Status",
            tocTitle = "Status",
            cssStyles = emptyMap()
        )

        assertEquals(1, parsed.blocks.size)
        val tbl = parsed.blocks[0] as EpubBlock.Table
        assertEquals("Character Status", tbl.caption)
        assertEquals(1, tbl.headerRowCount)
        assertEquals(3, tbl.richRows.size)
        assertTrue(tbl.richRows[0][0].isHeader)
        assertEquals("right", tbl.richRows[0][1].textAlign)
        assertTrue(tbl.richRows[1][0].spans.any { it.bold })
        assertEquals(0xFFEF4444.toInt(), tbl.richRows[1][1].textColorArgb)
        assertEquals(2, tbl.richRows[2][0].colSpan)
        assertEquals("center", tbl.richRows[2][0].textAlign)
        assertTrue(tbl.richRows[2][0].spans.any { it.italic })
    }

    @Test
    fun preservesExplicitAlignmentOverGlobalJustifyAndInlineCodeBackground() {
        val css = """
            p.epilogue { text-align: center; }
            p.letter-sig { text-align: right; font-style: italic; }
            code { font-family: monospace; background-color: #e5e7eb; }
        """.trimIndent()
        val sheet = EpubCssCascadeEngine.parse(listOf(css))
        val html = """
            <html><body>
              <p class="epilogue">This story is for just that one reader.</p>
              <p class="letter-sig">— Han Sooyoung</p>
              <p>Run <code>unlock()</code> now.</p>
            </body></html>
        """.trimIndent()

        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "Epilogue",
            tocTitle = "Epilogue",
            cssStyles = sheet.legacyClassMap,
            cssStylesheet = sheet
        )

        val p0 = parsed.blocks[0] as EpubBlock.Paragraph
        assertEquals("center", p0.explicitAlign)
        assertTrue(p0.isCentered)
        assertTrue(p0.suppressIndent)

        val p1 = parsed.blocks[1] as EpubBlock.Paragraph
        assertEquals("right", p1.explicitAlign)
        assertTrue(p1.isRightAligned)
        assertTrue(p1.isItalic)

        val p2 = parsed.blocks[2] as EpubBlock.Paragraph
        val codeSpan = p2.spans.firstOrNull { it.monospace }
        assertNotNull(codeSpan)
        assertEquals("unlock()", p2.text.substring(codeSpan!!.start, codeSpan.end))
        assertNotNull(codeSpan.backgroundColorArgb)
    }

    @Test
    fun parsesEpub3SectionNavTocAsSeparateRowsAndSkipsHiddenLandmarksAndAltCaptions() {
        val html = """
            <html><body>
              <div class="galley-rw">
                <section id="toc" epub:type="bodymatter chapter">
                  <nav epub:type="toc">
                    <h1 class="toc-title">Contents</h1>
                    <ol class="none" epub:type="list">
                      <li><a href="cover.xhtml">Cover</a></li>
                      <li><a href="insert001.xhtml">Insert</a></li>
                      <li><a href="preface001.xhtml">Begin Reading</a></li>
                    </ol>
                  </nav>
                  <nav epub:type="landmarks" class="hidden-tag" hidden="hidden">
                    <h1>Navigation</h1>
                    <ol class="none"><li><a href="toc.xhtml">Table of Contents</a></li></ol>
                  </nav>
                </section>
              </div>
              <div class="image_full"><img alt="Book Title Page" src="images/Art_insert001.jpg"/></div>
            </body></html>
        """.trimIndent()

        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "Table of Contents",
            tocTitle = "Table of Contents",
            cssStyles = emptyMap(),
            onResolveImage = { _, _ -> 0 to "/tmp/Art_insert001.jpg" }
        )

        val headings = parsed.blocks.filterIsInstance<EpubBlock.Heading>()
        val paras = parsed.blocks.filterIsInstance<EpubBlock.Paragraph>()
        val imgs = parsed.blocks.filterIsInstance<EpubBlock.Illustration>()

        assertEquals("Only visible Contents heading (landmarks hidden)", 1, headings.size)
        assertEquals("Contents", headings[0].text)
        assertEquals("Each TOC <li> must be its own separate block", 3, paras.size)
        assertEquals("Cover", paras[0].text)
        assertEquals("Insert", paras[1].text)
        assertEquals("Begin Reading", paras[2].text)
        assertNull("ol.none must omit bullets/numbers", paras[0].listPrefix)
        assertEquals(1, imgs.size)
        assertEquals("Bare img alt must not render as visible caption", "", imgs[0].caption)
    }
}
