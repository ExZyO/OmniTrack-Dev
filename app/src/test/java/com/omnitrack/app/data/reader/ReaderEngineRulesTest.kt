package com.omnitrack.app.data.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderEngineRulesTest {

    @Test
    fun htmlBlockParser_rendersSystemBoxAndTablesAndLinks() {
        val css = listOf(
            ".scenario-box { border: 1px solid #fff; padding: 10px; text-align: center; }"
        )
        val styles = EpubHtmlBlockParser.parseCssClassStyles(css)
        val html = """
            <html><body>
              <h1>Chapter 1</h1>
              <div class="scenario-box">
                <p>[Main Scenario #1 — Proof of Value]</p>
                <p>Kill one or more living organisms.</p>
              </div>
              <p>See note <a href="#fn1">[1]</a> for details.</p>
              <table>
                <tr><th>Stat</th><th>Value</th></tr>
                <tr><td>Strength</td><td>12</td></tr>
              </table>
              <p id="fn1">Constellation sponsorship begins here.</p>
            </body></html>
        """.trimIndent()

        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "Chapter 1",
            tocTitle = "Chapter 1",
            cssStyles = styles
        )

        assertTrue(parsed.blocks.any { it is EpubBlock.StyledBox })
        assertTrue(parsed.blocks.any { it is EpubBlock.Table })
        val linkPara = parsed.blocks.filterIsInstance<EpubBlock.Paragraph>()
            .firstOrNull { p -> p.spans.any { it.linkHref == "#fn1" } }
        assertTrue(linkPara != null)
        assertEquals("Constellation sponsorship begins here.", parsed.footnotesById["fn1"])
    }

    @Test
    fun searchEngine_supportsAheadBackwardsCaseSensitiveAndWholeWord() {
        val chapters = listOf(
            SearchableChapter(0, "Ch 1", listOf(SearchableChapterBlock(0, "The star stream began in carriage 3807."))),
            SearchableChapter(1, "Ch 2", listOf(SearchableChapterBlock(0, "Star Stream scenarios started here. Starlight shone."))),
            SearchableChapter(2, "Ch 3", listOf(SearchableChapterBlock(0, "Later the STAR STREAM watched closely.")))
        )

        val ahead = ReaderSearchEngine.search(
            chapters = chapters,
            query = "star",
            currentChapterIndex = 1,
            currentBlockIndex = 0,
            direction = ReaderSearchDirection.AHEAD,
            caseSensitive = false,
            wholeWord = true
        )
        assertEquals(2, ahead.size)
        assertTrue(ahead.all { it.chapterIndex >= 1 })

        val backwards = ReaderSearchEngine.search(
            chapters = chapters,
            query = "star",
            currentChapterIndex = 1,
            currentBlockIndex = 0,
            direction = ReaderSearchDirection.BACKWARDS,
            caseSensitive = false,
            wholeWord = true
        )
        assertEquals(2, backwards.size)
        assertTrue(backwards.all { it.chapterIndex <= 1 })

        val caseSensitive = ReaderSearchEngine.search(
            chapters = chapters,
            query = "Star Stream",
            currentChapterIndex = 0,
            currentBlockIndex = 0,
            direction = ReaderSearchDirection.ALL,
            caseSensitive = true,
            wholeWord = false
        )
        assertEquals(1, caseSensitive.size)
        assertEquals(1, caseSensitive.first().chapterIndex)
    }

    @Test
    fun htmlBlockParser_handlesOrvFieldsetDirectLinksFootnotesListsCenteredHeadingsAndIcons() {
        val html = """
            <html><body>
              <img style="display:block;margin:auto" alt="icon" src="stigma.png"/>
              <h2 style="text-align:center;">Chapter 1</h2>
              <fieldset>
                <p style="text-align: center; margin: 0;">[Main Scenario #1]</p>
              </fieldset>
              <fieldset>
                <h3 style="text-align:center;">[Character Summary]</h3>
                <p>Name: Yoo Joonghyuk.</p>
              </fieldset>
              <ul>
                <li>Option A</li>
                <li>Option B</li>
              </ul>
              <a href="#note1" epub:type="noteref">[NOTE 1]</a>
              <aside id="note1" epub:type="footnote"><p>Note [1]: Official novel illustration</p></aside>
            </body></html>
        """.trimIndent()

        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "Chapter 1",
            tocTitle = "Chapter 1",
            cssStyles = emptyMap(),
            onResolveImage = { _, _ -> 0 to "/tmp/stigma.png" }
        )

        val icons = parsed.blocks.filterIsInstance<EpubBlock.Illustration>()
        assertEquals(1, icons.size)
        assertTrue(icons.first().isIcon)

        val headings = parsed.blocks.filterIsInstance<EpubBlock.Heading>()
        assertEquals(1, headings.size)
        assertTrue(headings.first().isCentered)

        val boxes = parsed.blocks.filterIsInstance<EpubBlock.StyledBox>()
        assertEquals(2, boxes.size)
        assertEquals("[Main Scenario #1]", boxes[0].lines.first().text)
        assertEquals("[Character Summary]", boxes[1].title)
        assertEquals(1, boxes[1].lines.size)

        val paras = parsed.blocks.filterIsInstance<EpubBlock.Paragraph>()
        assertEquals(2, paras.count { it.listPrefix == "• " })
        assertTrue(paras.any { p -> p.spans.any { it.linkHref == "#note1" } })
        assertTrue(paras.any { it.isFootnote })
        assertEquals("Note [1]: Official novel illustration", parsed.footnotesById["note1"])
    }

    @Test
    fun htmlBlockParser_resolvesCssClassTypographyColorsInheritedAlignAndNbspSpacers() {
        val css = listOf(
            """
            .s { text-align: center; }
            .s2 { text-align: right; }
            .it { font-style: italic; }
            .bd { font-weight: bold; }
            .ul { text-decoration: underline; }
            .st { text-decoration: line-through; color: #cc2222; }
            .sup { vertical-align: super; font-size: 0.75em; }
            .sub { vertical-align: sub; }
            .blk { color: #000; font-size: 1.33em; }
            """.trimIndent()
        )
        val styles = EpubHtmlBlockParser.parseCssClassStyles(css)
        val html = """
            <html>
              <head>
                <style>.accentBlue { color: blue; }</style>
              </head>
              <body>
                <div class="s"><p>&nbsp;</p><p><span class="ul">Introduction</span></p></div>
                <div class="s2"><p><span class="it">Signed, October 31</span></p></div>
                <p>
                  The <span class="accentBlue">house</span> and
                  <span class="st">Minotaur</span>
                  <span class="sup">42</span>
                  <span class="sub">a</span>
                  <span class="blk">Heading</span>
                </p>
              </body>
            </html>
        """.trimIndent()

        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "Intro",
            tocTitle = null,
            cssStyles = styles
        )

        val paras = parsed.blocks.filterIsInstance<EpubBlock.Paragraph>()
        // Blank &nbsp; spacer paragraph must be stripped
        assertEquals(3, paras.size)

        // Inherited center from parent <div class="s"> + underline class
        assertTrue(paras[0].isCentered)
        assertTrue(paras[0].spans.any { it.underline })

        // Inherited right alignment from parent <div class="s2"> + italic class
        assertTrue(paras[1].isRightAligned)
        assertTrue(paras[1].spans.any { it.italic })

        // Accent blue (from per-chapter <style>), red strikethrough, sup, sub, and #000 ignored for OLED legibility
        val bodySpans = paras[2].spans
        assertTrue(bodySpans.any { it.textColorArgb != null && !it.strikethrough })
        assertTrue(bodySpans.any { it.strikethrough && it.textColorArgb != null })
        assertTrue(bodySpans.any { it.isSuperscript })
        assertTrue(bodySpans.any { it.isSubscript })
        assertTrue(bodySpans.any { it.fontSizeScale != null && it.textColorArgb == null })
    }
}
