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
}
