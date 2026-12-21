package com.omnitrack.app.data.reader

import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun annotationLocator_findsExactBlockAndOffsetsAndMatchesBackupKeys() {
        val blocks = listOf(
            EpubBlock.Heading(0, 2, "Chapter 1: Prologue"),
            EpubBlock.Paragraph(0, "There are three ways to survive in a ruined world."),
            EpubBlock.Paragraph(0, "I have forgotten some of them now. However, one thing is certain.")
        )
        val located = ReaderAnnotationLocator.locateInBlocks(blocks, "forgotten   some of them now.")
        assertNotNull(located)
        assertEquals(2, located!!.blockIndex)
        assertEquals(7, located.startOffset)

        val backupKeys = setOf("omniscient reader's viewpoint (orv).epub", "house_of_leaves.epub")
        assertTrue(ReaderAnnotationLocator.matchesAnyBackupBookKey("Omniscient Reader's Viewpoint (ORV).epub", backupKeys))
        assertTrue(ReaderAnnotationLocator.matchesAnyBackupBookKey("House of Leaves.epub", backupKeys))
        assertFalse(ReaderAnnotationLocator.matchesAnyBackupBookKey("Completely Different Book.epub", backupKeys))
    }

    @Test
    fun annotationsExporter_formatsTxtAndHtmlCleanly() {
        val bms = listOf(
            ReaderBookmarkEntity(
                id = 1L,
                epubUri = "content://book",
                chapterIndex = 0,
                blockIndex = 2,
                progressPercent = 0.25f,
                chapterTitle = "Ch 1",
                snippet = "Important scene"
            )
        )
        val hls = listOf(
            ReaderHighlightEntity(
                id = 2L,
                epubUri = "content://book",
                chapterIndex = 1,
                blockIndex = 4,
                selectedText = "Three ways to survive",
                noteText = "Core quote",
                chapterTitle = "Ch 2"
            )
        )
        val bmTxt = ReaderAnnotationsExporter.formatBookmarksAsTxt("ORV", bms)
        val bmHtml = ReaderAnnotationsExporter.formatBookmarksAsHtml("ORV", bms)
        val hlTxt = ReaderAnnotationsExporter.formatHighlightsAsTxt("ORV", hls)
        val hlHtml = ReaderAnnotationsExporter.formatHighlightsAsHtml("ORV", hls)

        assertTrue(bmTxt.contains("Important scene"))
        assertTrue(bmHtml.contains("<h1>ORV"))
        assertTrue(hlTxt.contains("Core quote"))
        assertTrue(hlHtml.contains("Three ways to survive</blockquote>"))
    }

    @Test
    fun annotationLocator_stripsPagePrefixObjectReplacementAndChapterHeader() {
        val blocks = listOf(
            EpubBlock.Heading(0, 2, "Chapter 213: Ep. 40 - Hatching, IV"),
            EpubBlock.Paragraph(0, "Yoo Joonghyuk's wrinkles deepened as he stared at the screen.")
        )
        val importedSnippet = "(3086/8559) \uFFFC  Chapter 213: Ep. 40 - Hatching, IV  Yoo Joonghyuk's wrinkles deepened as he stared..."
        val located = ReaderAnnotationLocator.locateInBlocks(blocks, importedSnippet)
        assertNotNull(located)
        assertEquals(1, located!!.blockIndex)
        assertEquals(0, located.startOffset)
    }

    @Test
    fun annotationLocator_findBookWideHighlightRanges_respectsWordBoundaries() {
        val text = "Kim Dokja smiled. dokja knew Dokjas wouldn't count, only Dokja."
        val ranges = ReaderAnnotationLocator.findBookWideHighlightRanges(text, "Dokja")
        assertEquals(3, ranges.size)
        assertEquals("Dokja", text.substring(ranges[0]))
        assertEquals("dokja", text.substring(ranges[1]))
        assertEquals("Dokja", text.substring(ranges[2]))
    }

    @Test
    fun annotationLocator_precomputedBackupStemSetMatchesInO1() {
        val keys = setOf("omniscient reader's viewpoint (orv).epub", "shadow_slave.epub")
        val stems = ReaderAnnotationLocator.buildBackupStemSet(keys)
        assertTrue(ReaderAnnotationLocator.matchesBackupSets("Omniscient Reader's Viewpoint (ORV).epub", keys, stems))
        assertTrue(ReaderAnnotationLocator.matchesBackupSets("Shadow Slave.epub", keys, stems))
        assertFalse(ReaderAnnotationLocator.matchesBackupSets("Other Book.epub", keys, stems))
    }

    @Test
    fun epubSession_stripHtmlToPlainTextFast_handlesLargeScriptAndEntities() {
        val hugeScript = "<script>" + "var x = 1;\n".repeat(12000) + "</script>"
        val html = "<body>$hugeScript<style>.a{color:red}</style><p>Hello&nbsp;<b>World</b> &amp; &#39;Friends&#39;!</p></body>"
        val plain = EpubBookSession.stripHtmlToPlainTextFast(html)
        assertEquals("Hello World & 'Friends'!", plain)
    }

    @Test
    fun htmlBlockParser_resolvesInlineAnchorFootnoteTextFromEnclosingParagraph() {
        val fnHtml = """
            <html><body>
            <div class="footnote">
              <p class="x14-Footnote-Text"><a class="footnote-anchor" href="ch4.xhtml#footnote-122225-1-backlink" id="footnote-122225-1">*</a> Dates are Old Style, following the Julian calendar.</p>
            </div>
            </body></html>
        """.trimIndent()
        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = fnHtml,
            chapterIndex = 0,
            fallbackTitle = "Footnote",
            tocTitle = null,
            cssStyles = emptyMap()
        )
        assertEquals(
            "Dates are Old Style, following the Julian calendar.",
            parsed.footnotesById["footnote-122225-1"]
        )
        assertEquals(
            "Dates are Old Style, following the Julian calendar.",
            EpubHtmlBlockParser.extractFootnoteFromHtml(fnHtml, "footnote-122225-1")
        )
    }

    @Test
    fun htmlBlockParser_resolvesEmptyAnchorEndnoteFromEnclosingParagraph() {
        val endnotesHtml = """
            <html><body>
            <p class="x13-BM-End-Notes"><span class="Old-style-figures"> <a id="EndnoteNumber0"/></span><a href="ch12.xhtml#SuperscriptNumber0"><span>1</span></a><span>. </span><em>S—y Lane</em>: Concealed place names in St Petersburg.</p>
            </body></html>
        """.trimIndent()
        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = endnotesHtml,
            chapterIndex = 58,
            fallbackTitle = "Notes",
            tocTitle = null,
            cssStyles = emptyMap()
        )
        val note = parsed.footnotesById["EndnoteNumber0"]
        assertNotNull(note)
        assertTrue(note!!.contains("Concealed place names in St Petersburg."))
    }

    @Test
    fun searchIndexAndEngine_handlesInlineTagsEntitiesAndSmartQuotes() {
        val html = "<p><span class=\"drop\">K</span>iyotaka didn&rsquo;t hesitate.</p><p>Next line</p>"
        val plain = EpubBookSession.stripHtmlToPlainTextFast(html)
        assertEquals("Kiyotaka didn\u2019t hesitate. Next line", plain)

        val chapters = listOf(
            SearchableChapter(
                chapterIndex = 0,
                chapterTitle = "Chapter 1",
                blocks = listOf(SearchableChapterBlock(0, plain))
            )
        )
        val wordMatches = ReaderSearchEngine.search(
            chapters = chapters,
            query = "Kiyotaka",
            currentChapterIndex = 0,
            currentBlockIndex = 0,
            direction = ReaderSearchDirection.ALL
        )
        assertEquals(1, wordMatches.size)
        assertTrue(wordMatches[0].snippet.contains("Kiyotaka"))

        val quoteMatches = ReaderSearchEngine.search(
            chapters = chapters,
            query = "didn't",
            currentChapterIndex = 0,
            currentBlockIndex = 0,
            direction = ReaderSearchDirection.ALL
        )
        assertEquals(1, quoteMatches.size)
        assertTrue(quoteMatches[0].snippet.contains("didn\u2019t"))
    }

    @Test
    fun backupLineParsers_stripSafPrefixAndAuthorTail() {
        assertEquals(
            "your story.epub",
            ReaderBackupLineParsers.normalizeFileNameKey("primary:Your Story.epub")
        )
        assertEquals(
            "yourstory",
            ReaderBackupLineParsers.normalizeAuthorStrippedStem(
                "Your Story -- Miaki, Sugaru -- 2018 -- Hayakawa Publishing.epub"
            )
        )
    }

    @Test
    fun pendingKeyMatcher_matchesFilenameTitleAndStemForms() {
        val candidates = listOf("AB.epub", "Alpha Beta", "Alpha Beta")
        // Moon+ stored the full filename; the scanned file was renamed to initials.
        assertTrue(
            ReaderBackupLineParsers.pendingKeyMatchesCandidates(
                "alpha beta.epub",
                candidates
            )
        )
        // Title-fallback pending key (Moon+ filename blank).
        assertTrue(
            ReaderBackupLineParsers.pendingKeyMatchesCandidates(
                "alpha beta",
                candidates
            )
        )
        // Exact filename key.
        assertTrue(ReaderBackupLineParsers.pendingKeyMatchesCandidates("ab.epub", candidates))
        // Bracket-tag variant of the same book.
        assertTrue(
            ReaderBackupLineParsers.pendingKeyMatchesCandidates(
                "alpha beta [EN].epub",
                candidates
            )
        )
        // A different book must not match.
        assertFalse(
            ReaderBackupLineParsers.pendingKeyMatchesCandidates(
                "gamma delta.epub",
                candidates
            )
        )
        // Filename drops "the" but the media title keeps it:
        // Moon+ key with "the" must still match via the media-title candidate.
        assertTrue(
            ReaderBackupLineParsers.pendingKeyMatchesCandidates(
                "the silent harbor.epub",
                listOf("Silent Harbor.epub", "Silent Harbor", "The Silent Harbor")
            )
        )
        // The sequel must not match the first book's pending key.
        assertFalse(
            ReaderBackupLineParsers.pendingKeyMatchesCandidates(
                "silent harbor.epub",
                listOf("Silent Harbor 2.epub", "Silent Harbor 2", "Silent Harbor 2")
            )
        )
        assertFalse(ReaderBackupLineParsers.pendingKeyMatchesCandidates("ab.epub", emptyList()))
        assertFalse(ReaderBackupLineParsers.pendingKeyMatchesCandidates("", candidates))
    }

    @Test
    fun pendingKeyMatcher_prefixIsWeakAndExactIdentityWins() {
        val exact = ReaderBackupLineParsers.PendingMatchStrength.EXACT
        val prefix = ReaderBackupLineParsers.PendingMatchStrength.PREFIX
        val none = ReaderBackupLineParsers.PendingMatchStrength.NONE
        // Main book exact-matches its staged key.
        assertEquals(
            exact,
            ReaderBackupLineParsers.pendingKeyMatchStrength(
                "silent harbor.epub",
                listOf("Silent Harbor.epub", "Silent Harbor", "The Silent Harbor")
            )
        )
        // A digitless same-prefix side story only prefix-matches, so batch claim
        // must prefer the exact owner and single-book claim must check other books.
        assertEquals(
            prefix,
            ReaderBackupLineParsers.pendingKeyMatchStrength(
                "silent harbor.epub",
                listOf("Silent Harbor Side Story.epub", "Silent Harbor Side Story")
            )
        )
        // Subtitle-suffix variant of the same book is also only a prefix match.
        assertEquals(
            prefix,
            ReaderBackupLineParsers.pendingKeyMatchStrength(
                "silent harbor a novel.epub",
                listOf("Silent Harbor.epub", "Silent Harbor")
            )
        )
        // Different digits never prefix-match (sequel protection).
        assertEquals(
            none,
            ReaderBackupLineParsers.pendingKeyMatchStrength(
                "silent harbor 2 side story.epub",
                listOf("Silent Harbor.epub", "Silent Harbor")
            )
        )
    }

    @Test
    fun uniqueByKey_dropsAmbiguousDuplicatesInsteadOfLastWins() {
        val copies = listOf("content://a/AB.epub", "content://b/AB.epub", "content://c/Other.epub")
        val unique = ReaderBackupLineParsers.uniqueByKey(copies) { uri ->
            ReaderBackupLineParsers.normalizeFileNameKey(uri)
        }
        assertEquals(mapOf("other.epub" to "content://c/Other.epub"), unique)
    }

    @Test
    fun backupLineParsers_normalizeMoonMultilineText_preservesParagraphs() {
        val raw = "First paragraph<BR>Second paragraph<br/>Third paragraph<br>Fourth\r\nFifth\rSixth"
        val normalized = ReaderBackupLineParsers.normalizeMoonMultilineText(raw)
        assertEquals(
            "First paragraph\nSecond paragraph\nThird paragraph\nFourth\nFifth\nSixth",
            normalized
        )
    }

    @Test
    fun annotationLocator_projectHighlightRangesForBlockText_supportsSingleAndMultiParagraph() {
        // Single-paragraph projection
        val singleRanges = ReaderAnnotationLocator.projectHighlightRangesForBlockText(
            targetBlockText = "There are three ways to survive.",
            targetBlockIndex = 2,
            startBlockIndex = 2,
            startOffset = 10,
            endOffset = 20,
            selectedText = "three ways"
        )
        assertEquals(listOf(10 until 20), singleRanges)
        assertTrue(
            ReaderAnnotationLocator.projectHighlightRangesForBlockText(
                targetBlockText = "Another paragraph.",
                targetBlockIndex = 3,
                startBlockIndex = 2,
                startOffset = 10,
                endOffset = 20,
                selectedText = "three ways"
            ).isEmpty()
        )

        // Multi-paragraph projection (OmniTrack \n\n and Moon+ \n)
        listOf("\n\n", "\n").forEach { sep ->
            val selected = listOf("ways to survive.", "Middle paragraph line.", "The beginning").joinToString(sep)
            val startRanges = ReaderAnnotationLocator.projectHighlightRangesForBlockText(
                targetBlockText = "Three ways to survive.",
                targetBlockIndex = 5,
                startBlockIndex = 5,
                startOffset = 6,
                endOffset = 22,
                selectedText = selected
            )
            assertEquals(listOf(6 until 22), startRanges)

            val midRanges = ReaderAnnotationLocator.projectHighlightRangesForBlockText(
                targetBlockText = "Middle paragraph line.",
                targetBlockIndex = 6,
                startBlockIndex = 5,
                startOffset = 6,
                endOffset = 22,
                selectedText = selected
            )
            assertEquals(listOf(0 until 22), midRanges)

            val endRanges = ReaderAnnotationLocator.projectHighlightRangesForBlockText(
                targetBlockText = "The beginning of the end.",
                targetBlockIndex = 7,
                startBlockIndex = 5,
                startOffset = 6,
                endOffset = 22,
                selectedText = selected
            )
            assertEquals(listOf(0 until 13), endRanges)
        }
    }

    @Test
    fun htmlBlockParser_extractsIllustrationsInsideNestedAnchorsAndSpans() {
        val html = """
            <html><body>
              <div><a href="img.jpg"><img src="cover.jpg"/></a></div>
              <div><span><img src="art.png"/></span></div>
            </body></html>
        """.trimIndent()
        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "Gallery",
            tocTitle = null,
            cssStyles = emptyMap(),
            onResolveImage = { src, _ -> 0 to "/tmp/$src" }
        )
        val illustrations = parsed.blocks.filterIsInstance<EpubBlock.Illustration>()
        assertEquals(2, illustrations.size)
        assertTrue(illustrations.any { it.filePath == "/tmp/cover.jpg" })
        assertTrue(illustrations.any { it.filePath == "/tmp/art.png" })
    }

    @Test
    fun moonReaderSyncParser_parseMoonGroupMemberOrder_preservesOrderAndStripsDelimiter() {
        val raw = "Book Three.epub#@#\nBook One.epub#@#\nBook Two.epub\nBook One.epub#@#"
        val ordered = com.omnitrack.app.data.localbooks.MoonReaderSyncParser.parseMoonGroupMemberOrder(raw)
        assertEquals(listOf("book three", "book one", "book two"), ordered)
    }

    @Test
    fun annotationLocator_matchesSmartQuotesAndStyledBoxes() {
        val blocks = listOf(
            EpubBlock.Paragraph(0, "Kim Dokja didn\u2019t hesitate for a second."),
            EpubBlock.StyledBox(0, "[System]", listOf(EpubBlock.Paragraph(0, "Constellation \u201CDemon-like Judge\u201D nodded.")))
        )
        val smartHit = ReaderAnnotationLocator.locateInBlocks(blocks, "didn't hesitate")
        assertNotNull(smartHit)
        assertEquals(0, smartHit!!.blockIndex)

        val boxHit = ReaderAnnotationLocator.locateInBlocks(blocks, "Demon-like Judge")
        assertNotNull(boxHit)
        assertEquals(1, boxHit!!.blockIndex)
    }

    @Test
    fun searchEngine_respectsCancellationAndCachesNormalizedText() {
        val chapters = listOf(
            SearchableChapter(0, "Ch 1", listOf(SearchableChapterBlock(0, "Didn\u2019t Yoo Joonghyuk say so?")))
        )
        val cancelled = ReaderSearchEngine.search(
            chapters = chapters,
            query = "Didn't",
            currentChapterIndex = 0,
            currentBlockIndex = 0,
            direction = ReaderSearchDirection.ALL,
            isCancelled = { true }
        )
        assertTrue(cancelled.isEmpty())

        val matches = ReaderSearchEngine.search(
            chapters = chapters,
            query = "Didn't",
            currentChapterIndex = 0,
            currentBlockIndex = 0,
            direction = ReaderSearchDirection.ALL
        )
        assertEquals(1, matches.size)
    }

    @Test
    fun epubImageKeyNormalization_matchesCurlyAndStraightApostrophes() {
        val straight = "OEBPS/images/521 - Han Sooyoung grabbed Yoo Sangah's collars.jpg"
        val curly = "images/521 - Han Sooyoung grabbed Yoo Sangah\u2019s collars.jpg"
        assertEquals(
            EpubBookSession.normalizeImageNameKey(straight),
            EpubBookSession.normalizeImageNameKey(curly)
        )
        assertEquals(
            EpubBookSession.normalizeImageStemKey(straight),
            EpubBookSession.normalizeImageStemKey(curly)
        )
    }

    @Test
    fun preferenceManager_resolveEpisodeLayoutMode_respectsEntryCategoryGlobalPriority() {
        val global = com.omnitrack.app.data.preferences.EpisodeLayoutMode.HORIZONTAL
        val byCategory = mapOf(
            com.omnitrack.app.data.model.MediaType.ANIME.name to com.omnitrack.app.data.preferences.EpisodeLayoutMode.LIST,
            com.omnitrack.app.data.model.MediaType.NOVEL.name to com.omnitrack.app.data.preferences.EpisodeLayoutMode.TEXT_ONLY
        )
        val byEntry = mapOf(
            42L to com.omnitrack.app.data.preferences.EpisodeLayoutMode.POSTER_GRID
        )

        // Per-entry pin overrides category & global
        assertEquals(
            com.omnitrack.app.data.preferences.EpisodeLayoutMode.POSTER_GRID,
            com.omnitrack.app.data.preferences.PreferenceManager.resolveEpisodeLayoutMode(
                mediaId = 42L,
                mediaType = com.omnitrack.app.data.model.MediaType.NOVEL,
                perEntryMap = byEntry,
                perCategoryMap = byCategory,
                globalDefault = global
            )
        )
        // Category overrides global when entry isn't pinned
        assertEquals(
            com.omnitrack.app.data.preferences.EpisodeLayoutMode.TEXT_ONLY,
            com.omnitrack.app.data.preferences.PreferenceManager.resolveEpisodeLayoutMode(
                mediaId = 99L,
                mediaType = com.omnitrack.app.data.model.MediaType.NOVEL,
                perEntryMap = byEntry,
                perCategoryMap = byCategory,
                globalDefault = global
            )
        )
        // Falls back to global default
        assertEquals(
            com.omnitrack.app.data.preferences.EpisodeLayoutMode.HORIZONTAL,
            com.omnitrack.app.data.preferences.PreferenceManager.resolveEpisodeLayoutMode(
                mediaId = 99L,
                mediaType = com.omnitrack.app.data.model.MediaType.SHOW,
                perEntryMap = byEntry,
                perCategoryMap = byCategory,
                globalDefault = global
            )
        )
    }

    @Test
    fun backupLineParsers_extractNoteImageTag_stripsTagAndKeepsMultilineNote() {
        val raw1 = """<img src="/sdcard/Download/GeminiTranslator/IMG_0285.JPG">"""
        val (clean1, src1) = ReaderBackupLineParsers.extractNoteImageTag(raw1)
        assertEquals("", clean1)
        assertEquals("/sdcard/Download/GeminiTranslator/IMG_0285.JPG", src1)

        val raw2 = "Song Zi Xing who has the Blood Bat:\n<img src=\"/sdcard/backgrounds/1776763891499.png\">\n\nSecond line."
        val (clean2, src2) = ReaderBackupLineParsers.extractNoteImageTag(raw2)
        assertEquals("Song Zi Xing who has the Blood Bat:\n\nSecond line.", clean2)
        assertEquals("/sdcard/backgrounds/1776763891499.png", src2)
    }

    @Test
    fun nativeEpubParser_countOpfSpineItemsFromXml_countsEmptyNamespaceMergedItems() {
        val opf = """
            <package xmlns="http://www.idpf.org/2007/opf">
              <spine>
                <itemref idref="cover"/>
                <itemref xmlns="" idref="b23_content-22"/>
                <itemref xmlns="" idref="b23_content-23"/>
                <itemref xmlns="" idref="b23_content-24"/>
              </spine>
            </package>
        """.trimIndent()
        assertEquals(4, NativeEpubParser.countOpfSpineItemsFromXml(opf))
    }

    @Test
    fun searchEngine_supportsMoreThan300MatchesAndAccurateOccurrenceIndices() {
        val repeated = List(420) { "Dokja's plan worked in turn $it." }.joinToString(" ")
        val chapters = listOf(
            SearchableChapter(
                chapterIndex = 0,
                chapterTitle = "Ch 1",
                blocks = listOf(SearchableChapterBlock(0, repeated))
            )
        )
        val allMatches = ReaderSearchEngine.search(
            chapters = chapters,
            query = "Dokja",
            currentChapterIndex = 0,
            currentBlockIndex = 0,
            direction = ReaderSearchDirection.ALL
        )
        assertEquals(420, allMatches.size)
        assertEquals(0, allMatches[0].matchOccurrenceInChapter)
        assertEquals(350, allMatches[350].matchOccurrenceInChapter)

        val backMatches = ReaderSearchEngine.search(
            chapters = chapters,
            query = "Dokja",
            currentChapterIndex = 0,
            currentBlockIndex = 0,
            direction = ReaderSearchDirection.BACKWARDS
        )
        assertEquals(420, backMatches.size)
        assertEquals(419, backMatches.first().matchOccurrenceInChapter)

        val blocks = listOf(
            EpubBlock.Paragraph(0, "First Dokja’s quote here."),
            EpubBlock.Paragraph(0, "Second Dokja's quote and third Dokja’s quote.")
        )
        val second = ReaderAnnotationLocator.locateSearchOccurrenceInBlocks(
            blocks = blocks,
            query = "Dokja's",
            targetOccurrenceInChapter = 1
        )
        assertNotNull(second)
        assertEquals(1, second!!.blockIndex)
        assertEquals(7, second.startOffset)

        val third = ReaderAnnotationLocator.locateSearchOccurrenceInBlocks(
            blocks = blocks,
            query = "Dokja's",
            targetOccurrenceInChapter = 2
        )
        assertNotNull(third)
        assertEquals(1, third!!.blockIndex)
        assertEquals(31, third.startOffset)
    }

    @Test
    fun externalAppLauncher_isReadableBookType_strictlyExcludesNonBookMedia() {
        assertTrue(com.omnitrack.app.data.launcher.ExternalAppLauncher.isReadableBookType(com.omnitrack.app.data.model.MediaType.BOOK))
        assertTrue(com.omnitrack.app.data.launcher.ExternalAppLauncher.isReadableBookType(com.omnitrack.app.data.model.MediaType.NOVEL))
        assertTrue(com.omnitrack.app.data.launcher.ExternalAppLauncher.isReadableBookType(com.omnitrack.app.data.model.MediaType.FANFICTION))
        assertFalse(com.omnitrack.app.data.launcher.ExternalAppLauncher.isReadableBookType(com.omnitrack.app.data.model.MediaType.SHOW))
        assertFalse(com.omnitrack.app.data.launcher.ExternalAppLauncher.isReadableBookType(com.omnitrack.app.data.model.MediaType.MOVIE))
        assertFalse(com.omnitrack.app.data.launcher.ExternalAppLauncher.isReadableBookType(com.omnitrack.app.data.model.MediaType.ANIME))
        assertFalse(com.omnitrack.app.data.launcher.ExternalAppLauncher.isReadableBookType(com.omnitrack.app.data.model.MediaType.MANGA))
        assertFalse(com.omnitrack.app.data.launcher.ExternalAppLauncher.isReadableBookType(com.omnitrack.app.data.model.MediaType.GAME))
    }

    @Test
    fun nativeEpubParser_resolvePreferredNcxHref_prefersSpineTocOverVolumeNcx() {
        val manifest = linkedMapOf(
            "b12_ncx" to ("OEBPS/b12_toc.ncx" to "application/x-dtbncx+xml"),
            "b13_ncx" to ("OEBPS/b13_toc.ncx" to "application/x-dtbncx+xml"),
            "ncx" to ("OEBPS/toc.ncx" to "application/x-dtbncx+xml")
        )
        assertEquals("OEBPS/toc.ncx", NativeEpubParser.resolvePreferredNcxHref("ncx", manifest))
        assertEquals("OEBPS/toc.ncx", NativeEpubParser.resolvePreferredNcxHref(null, manifest))
        val candidates = NativeEpubParser.resolveCandidateNcxHrefs("ncx", manifest)
        assertEquals("OEBPS/toc.ncx", candidates.first())
        assertEquals(3, candidates.size)
    }

    @Test
    fun nativeEpubParser_resolveActiveTocPath_tracksCollapsedAncestorsAndIntermediateSpine() {
        val tree = listOf(
            EpubTocNode(
                title = "Year 1, Volume 1",
                href = "y1v1.xhtml",
                chapterIndex = 0,
                depth = 0,
                children = listOf(
                    EpubTocNode("Chapter 1", "ch1.xhtml", chapterIndex = 1, depth = 1),
                    EpubTocNode("Chapter 2", "ch2.xhtml", chapterIndex = 5, depth = 1)
                )
            ),
            EpubTocNode(
                title = "Year 2, Volume 1",
                href = "y2v1.xhtml",
                chapterIndex = 20,
                depth = 0,
                children = listOf(
                    EpubTocNode("Prologue", "y2_pro.xhtml", chapterIndex = 20, depth = 1),
                    EpubTocNode("Chapter 1: True Ability", "y2_c1.xhtml", chapterIndex = 24, depth = 1)
                )
            )
        )

        // Exact match on a nested chapter sharing chapterIndex with its parent volume picks the child!
        val prologue = NativeEpubParser.resolveActiveTocPath(tree, 20)
        assertEquals("Prologue", prologue.activeNodeTitle)
        assertEquals(setOf("root/1:Year 2, Volume 1"), prologue.ancestorKeys)

        // Intermediate spine file (chapter 26 between 24 and end) falls back to nearest preceding chapter
        val mid = NativeEpubParser.resolveActiveTocPath(tree, 26)
        assertEquals("Chapter 1: True Ability", mid.activeNodeTitle)
        assertEquals(setOf("root/1:Year 2, Volume 1"), mid.ancestorKeys)
        assertTrue(mid.activeNodeKey == "root/1:Year 2, Volume 1/1:Chapter 1: True Ability")
    }

    @Test
    fun htmlBlockParser_parsesNestedDivCardsAndLeftBorderNotesAndCombinedOffsetsMatch() {
        val css = listOf(
            """
            .rules_card { border: 1px solid #e0e0e0; padding: 1em; }
            .token-rules_list { padding-left: 1.4em; }
            .translator-note { border-left: 3px solid #ccc; padding: 0.5em 1em; }
            """.trimIndent()
        )
        val styles = EpubHtmlBlockParser.parseCssClassStyles(css)
        val html = """
            <html><body>
              <div class="rules_card token-rules">
                <div class="token-rules_header"><strong>Token Distribution Rules</strong></div>
                <div class="roster__class"><b>Individual Assignments:</b></div>
                <div class="token-rules_list">
                  <div>• All tokens earned personally are front-side.</div>
                </div>
              </div>
              <div class="translator-note"><b>Translator's Note:</b> Dogeza is a formal apology.</div>
            </body></html>
        """.trimIndent()

        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "Ch 2",
            tocTitle = "Ch 2",
            cssStyles = styles
        )
        val boxes = parsed.blocks.filterIsInstance<EpubBlock.StyledBox>()
        assertEquals(2, boxes.size)

        val rulesBox = boxes[0]
        assertFalse(rulesBox.isLeftBorderOnly)
        assertEquals("Token Distribution Rules", rulesBox.title)
        assertEquals(2, rulesBox.lines.size)
        assertEquals(0, rulesBox.lines[0].indentLevel)
        assertEquals(1, rulesBox.lines[1].indentLevel)
        assertTrue(rulesBox.lines[0].spans.any { it.bold })

        val noteBox = boxes[1]
        assertTrue(noteBox.isLeftBorderOnly)

        // Verify combinedPlainText matches ReaderAnnotationLocator offsets 1:1
        val located = ReaderAnnotationLocator.locateInBlocks(parsed.blocks, "front-side")
        assertNotNull(located)
        assertEquals(0, located!!.blockIndex)
        val combined = rulesBox.combinedPlainText()
        assertEquals("front-side", combined.substring(located.startOffset, located.endOffset))

        val occ = ReaderAnnotationLocator.locateSearchOccurrenceInBlocks(parsed.blocks, "front-side", 0)
        assertNotNull(occ)
        assertEquals(located.startOffset, occ!!.startOffset)
        assertEquals(located.endOffset, occ.endOffset)
    }

    @Test
    fun bookSearchIndexStore_buildFtsPrefixQueryAndCandidateFilterWorkSafely() {
        assertEquals("\"main\"* \"scenario\"*", BookSearchIndexStore.buildFtsPrefixQuery("Main Scenario #1"))
        assertEquals("\"dokja\"*", BookSearchIndexStore.buildFtsPrefixQuery("  \"Dokja's\"! "))
        assertEquals(null, BookSearchIndexStore.buildFtsPrefixQuery("a"))
        assertEquals(null, BookSearchIndexStore.buildFtsPrefixQuery("!!!"))
        assertEquals(null, BookSearchIndexStore.buildFtsPrefixQuery("김독자"))

        val chapters = listOf(
            SearchableChapter(0, "Ch 1", listOf(SearchableChapterBlock(0, "Kim Dokja opened the book."))),
            SearchableChapter(1, "Ch 2", listOf(SearchableChapterBlock(0, "Yoo Joonghyuk stood on the bridge."))),
            SearchableChapter(2, "Ch 3", listOf(SearchableChapterBlock(0, "Kim DOKJA smiled calmly.")))
        )
        val filtered = ReaderSearchEngine.search(
            chapters = chapters,
            query = "dokja",
            currentChapterIndex = 0,
            currentBlockIndex = 0,
            direction = ReaderSearchDirection.ALL,
            caseSensitive = false,
            wholeWord = false,
            candidateChapterIndices = setOf(2)
        )
        assertEquals(1, filtered.size)
        assertEquals(2, filtered.first().chapterIndex)
        assertEquals(0, filtered.first().matchOccurrenceInChapter)
        assertTrue(filtered.first().snippet.contains("DOKJA"))
    }

    @Test
    fun edgeTtsDrm_generateSecMsGecV2_matchesExactReferenceVectors() {
        val v1 = com.omnitrack.app.data.reader.tts.EdgeTtsDrm.generateSecMsGecV2(1700000000.0)
        val v2 = com.omnitrack.app.data.reader.tts.EdgeTtsDrm.generateSecMsGecV2(1760000000.0)
        assertEquals(
            "2CD23A2CA0B2595A-F3C846C370E05F9CC83ACC5F995C5F5D87A4D0F14CE8936A0F902E64099E38A2",
            v1
        )
        assertEquals(
            "6D50DDDB91812C33-DD68EFB01898B0750C9797D51A5FF93471DFDAE6888A1039D532CBDCCE54545D",
            v2
        )
    }

    @Test
    fun pcmAudioPipeline_trimSilencePcm_stripsLeadingAndTrailingDeadAirAndReportsLeadingMs() {
        val sampleRate = 24000
        val leadSilence = 4800 // 200ms
        val activeLen = 2400 // 100ms
        val tailSilence = 4800 // 200ms
        val total = leadSilence + activeLen + tailSilence
        val pcm = ShortArray(total) { idx ->
            if (idx in leadSilence until (leadSilence + activeLen)) 2000 else 20
        }
        val trimmed = com.omnitrack.app.data.reader.tts.PcmAudioPipeline.trimSilencePcm(
            samples = pcm,
            sampleRate = sampleRate,
            thresholdAmplitude = 260,
            fadeMs = 10
        )
        // Expected keep margin = 240 samples (10ms) on each side -> leadingTrimmedMs ~ 190ms
        assertEquals(190L, trimmed.leadingTrimmedMs)
        assertEquals(activeLen + 480, trimmed.samples.size)
        // Fade edges must start/end at 0
        assertEquals(0, trimmed.samples.first().toInt())
        assertEquals(0, trimmed.samples.last().toInt())
    }

    @Test
    fun readerTtsSegmenter_respectsDivideModesAbbreviationsAndTtsCharFilters() {
        val blocks = listOf(
            EpubBlock.Paragraph(
                chapterIndex = 0,
                text = "Dr. Kim arrived early. Wait, I think he smiled! Yes."
            )
        )
        val ttsRules = ReaderTextReplacer.compile(
            listOf(
                com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity(
                    scopeKey = ReaderTextReplacer.GLOBAL_SCOPE,
                    originalText = "Kim",
                    replacementText = "Keem",
                    isRegex = false,
                    isTtsFilter = true,
                    sortOrder = 0
                )
            )
        )

        val fullStop = com.omnitrack.app.data.reader.tts.ReaderTtsSegmenter.buildSegments(
            blocks = blocks,
            divideMode = com.omnitrack.app.data.reader.tts.TtsDivideMode.FULL_STOP,
            compiledTtsFilters = ttsRules
        )
        assertEquals(3, fullStop.size)
        assertEquals("Dr. Kim arrived early.", fullStop[0].displayText)
        assertEquals("Dr. Keem arrived early.", fullStop[0].speakText)
        assertEquals(0, fullStop[0].startOffsetInBlock)
        assertEquals("Wait, I think he smiled!", fullStop[1].displayText)
        assertEquals("Yes.", fullStop[2].displayText)

        val comma = com.omnitrack.app.data.reader.tts.ReaderTtsSegmenter.buildSegments(
            blocks = blocks,
            divideMode = com.omnitrack.app.data.reader.tts.TtsDivideMode.COMMA,
            compiledTtsFilters = ttsRules
        )
        assertEquals(3, comma.size) // "Wait," is only 5 chars (< 12 min comma threshold), so it stays attached

        val paragraph = com.omnitrack.app.data.reader.tts.ReaderTtsSegmenter.buildSegments(
            blocks = blocks,
            divideMode = com.omnitrack.app.data.reader.tts.TtsDivideMode.PARAGRAPH,
            compiledTtsFilters = ttsRules
        )
        assertEquals(1, paragraph.size)
        assertTrue(paragraph[0].speakText.contains("Keem"))
        assertTrue(paragraph[0].displayText.contains("Kim"))

        val wordRange = com.omnitrack.app.data.reader.tts.ReaderTtsSegmenter.matchWordRangeInSegment(
            segmentDisplayText = fullStop[0].displayText,
            wordText = "arrived",
            searchFrom = 0
        )
        assertNotNull(wordRange)
        assertEquals("arrived", fullStop[0].displayText.substring(wordRange!!.first, wordRange.last + 1))
    }

    @Test
    fun resolveHighlightSpan_and_buildChapterHighlightIndex_recoverExactSingleAndMultiParagraphSpans() {
        val blocks = listOf(
            EpubBlock.Heading(chapterIndex = 0, level = 2, text = "Prologue: The Beginning"),
            EpubBlock.Paragraph(chapterIndex = 0, text = "First sentence here. The hidden phrase lives inside this paragraph."),
            EpubBlock.Illustration(chapterIndex = 0, illustrationIndex = 0, filePath = "images/art1.png", caption = ""),
            EpubBlock.Paragraph(chapterIndex = 0, text = "Second paragraph continues the quoted thought smoothly.")
        )

        // Drifted single-paragraph highlight recovers exact offsets
        val singleHl = com.omnitrack.app.data.db.entity.ReaderHighlightEntity(
            id = 10L,
            epubUri = "content://book.epub",
            chapterIndex = 0,
            blockIndex = 1,
            startOffset = 0,
            endOffset = 5,
            selectedText = "The hidden phrase"
        )
        val singleSpan = ReaderAnnotationLocator.resolveHighlightSpan(blocks, singleHl)
        assertNotNull(singleSpan)
        assertEquals(1, singleSpan!!.startBlockIndex)
        assertEquals(1, singleSpan.endBlockIndex)
        assertEquals("The hidden phrase", singleSpan.fullText)
        assertEquals(21, singleSpan.startOffset)
        assertEquals(38, singleSpan.endOffset)

        // Multi-paragraph highlight skips intervening illustration cleanly
        val multiHl = com.omnitrack.app.data.db.entity.ReaderHighlightEntity(
            id = 20L,
            epubUri = "content://book.epub",
            chapterIndex = 0,
            blockIndex = 1,
            startOffset = 21,
            endOffset = 24,
            selectedText = "The hidden phrase lives inside this paragraph.\n\nSecond paragraph continues"
        )
        val multiSpan = ReaderAnnotationLocator.resolveHighlightSpan(blocks, multiHl)
        assertNotNull(multiSpan)
        assertEquals(1, multiSpan!!.startBlockIndex)
        assertEquals(3, multiSpan.endBlockIndex)
        assertEquals(2, multiSpan.perBlockRanges.size)
        assertTrue(multiSpan.perBlockRanges.containsKey(1))
        assertTrue(multiSpan.perBlockRanges.containsKey(3))
        assertEquals(0, multiSpan.perBlockRanges[3]!!.first)
        assertEquals("Second paragraph continues".length - 1, multiSpan.perBlockRanges[3]!!.last)

        // Heading highlight & chapter index O(1) lookups
        val headingHl = com.omnitrack.app.data.db.entity.ReaderHighlightEntity(
            id = 30L,
            epubUri = "content://book.epub",
            chapterIndex = 0,
            blockIndex = 0,
            startOffset = 10,
            endOffset = 23,
            selectedText = "The Beginning"
        )
        val index = ReaderAnnotationLocator.buildChapterHighlightIndex(blocks, listOf(singleHl, multiHl, headingHl))
        assertEquals(3, index.spanById.size)
        assertEquals(1, index.projectedByBlock[0]?.size)
        assertEquals(2, index.projectedByBlock[1]?.size)
        assertNull(index.projectedByBlock[2])
        assertEquals(1, index.projectedByBlock[3]?.size)
    }

    @Test
    fun nestedHighlight_saveSemanticsAndInnermostHitTesting() {
        val original = ReaderHighlightEntity(
            id = 42L,
            epubUri = "content://book.epub",
            chapterIndex = 1,
            blockIndex = 3,
            startOffset = 0,
            endOffset = 50,
            selectedText = "The quick brown fox jumps over the lazy sleeping.",
            noteText = "Original note",
            imagePath = "/img/note.jpg",
            applyToEntireBook = false,
            colorArgb = 0xFFAD9654.toInt(),
            style = "HIGHLIGHT",
            progressPercent = 12.5f,
            chapterTitle = "Ch 1"
        )
        val baseSel = com.omnitrack.app.ui.screens.reader.ActiveInPlaceSelection(
            blockIndex = 3,
            paragraphText = original.selectedText,
            startOffset = 0,
            endOffset = 50,
            style = original.style,
            colorArgb = original.colorArgb,
            existingHighlight = original
        )

        // 1. Shrinking handles creates a NEW layered row (id = 0L) without inheriting note/image
        val shrunk = baseSel.copy(startOffset = 10, endOffset = 19, endBlockOffset = 19)
        assertFalse(shrunk.matchesSourceHighlightBounds())
        val saveShrunk = com.omnitrack.app.ui.screens.reader.resolveSelectionHighlightSave(
            selection = shrunk,
            epubUri = original.epubUri,
            chapterIndex = 1,
            chapterTitle = "Ch 1 Updated",
            overallProgressFraction = 0.25f,
            style = "HIGHLIGHT",
            colorArgb = 0xFF4A90A4.toInt()
        )
        assertFalse(saveShrunk.isUpdatingExisting)
        assertEquals(0L, saveShrunk.entity.id)
        assertNull(saveShrunk.entity.noteText)
        assertNull(saveShrunk.entity.imagePath)
        assertFalse(saveShrunk.entity.applyToEntireBook)
        assertEquals("brown fox", saveShrunk.entity.selectedText)

        // 2. Dragging out and BACK to exact original bounds STILL updates original in-place!
        val backToOriginal = shrunk.copy(startOffset = 0, endOffset = 50, endBlockOffset = 50)
        assertTrue(backToOriginal.matchesSourceHighlightBounds())
        val saveBack = com.omnitrack.app.ui.screens.reader.resolveSelectionHighlightSave(
            selection = backToOriginal,
            epubUri = original.epubUri,
            chapterIndex = 1,
            chapterTitle = "Ch 1 Updated",
            overallProgressFraction = 0.25f,
            style = "UNDERLINE",
            colorArgb = 0xFF5C946E.toInt()
        )
        assertTrue(saveBack.isUpdatingExisting)
        assertEquals(42L, saveBack.entity.id)
        assertEquals("Original note", saveBack.entity.noteText)
        assertEquals("/img/note.jpg", saveBack.entity.imagePath)
        assertEquals(12.5f, saveBack.entity.progressPercent, 0.001f)
        assertEquals("Ch 1", saveBack.entity.chapterTitle)

        // 3. Multi-paragraph highlight shrunk to single paragraph creates NEW row (id = 0L)
        val multiOrig = original.copy(id = 55L, blockIndex = 2, startOffset = 5, endOffset = 20, selectedText = "Alpha\n\nBeta")
        val multiSel = com.omnitrack.app.ui.screens.reader.ActiveInPlaceSelection(
            blockIndex = 2,
            paragraphText = "01234Alpha",
            startOffset = 5,
            endOffset = 10,
            endBlockIndex = 4,
            endBlockOffset = 20,
            multiParagraphText = "Alpha\n\nBeta",
            existingHighlight = multiOrig
        )
        val multiShrunk = multiSel.copy(endBlockIndex = 2, endOffset = 8, endBlockOffset = 8, multiParagraphText = null)
        assertFalse(multiShrunk.matchesSourceHighlightBounds())
        val multiSave = com.omnitrack.app.ui.screens.reader.resolveSelectionHighlightSave(
            selection = multiShrunk,
            epubUri = original.epubUri,
            chapterIndex = 1,
            chapterTitle = "Ch 1",
            overallProgressFraction = 0.5f,
            style = "HIGHLIGHT",
            colorArgb = 0xFFA65C9C.toInt()
        )
        assertFalse(multiSave.isUpdatingExisting)
        assertEquals(0L, multiSave.entity.id)

        // 4. Innermost-first tap hit-testing picks shorter nested highlight over outer note,
        // and note wins when spans have identical length
        val outerNote = com.omnitrack.app.ui.screens.reader.ResolvedBlockHighlight(original, 0, 50)
        val innerPlain = com.omnitrack.app.ui.screens.reader.ResolvedBlockHighlight(
            original.copy(id = 99L, startOffset = 10, endOffset = 20, noteText = null, imagePath = null),
            10,
            20
        )
        val sameSpanNote = com.omnitrack.app.ui.screens.reader.ResolvedBlockHighlight(
            original.copy(id = 100L, startOffset = 10, endOffset = 20, noteText = "Inner note"),
            10,
            20
        )
        assertEquals(99L, com.omnitrack.app.ui.screens.reader.findExactHighlightAt(listOf(outerNote, innerPlain), 15)?.entity?.id)
        assertEquals(42L, com.omnitrack.app.ui.screens.reader.findExactHighlightAt(listOf(outerNote, innerPlain), 2)?.entity?.id)
        assertEquals(100L, com.omnitrack.app.ui.screens.reader.findExactHighlightAt(listOf(outerNote, innerPlain, sameSpanNote), 15)?.entity?.id)
    }

    @Test
    fun selectionHandles_asymmetricHitTestZeroJumpAndSurrogateSafety() {
        val math = com.omnitrack.app.ui.screens.reader.ReaderSelectionHandleMath
        val density = 3.0f

        // 1. Overlapping 72x72dp hit zones on a 1-char selection (e.g. a single period `.`)
        val startTip = androidx.compose.ui.geometry.Offset(300f, 500f)
        val endTip = androidx.compose.ui.geometry.Offset(312f, 500f)
        assertEquals(true, math.hitTestHandle(androidx.compose.ui.geometry.Offset(280f, 540f), startTip, endTip, density))
        assertEquals(false, math.hitTestHandle(androidx.compose.ui.geometry.Offset(332f, 540f), startTip, endTip, density))
        // Touch well outside both zones passes through to LazyColumn scrolling
        assertNull(math.hitTestHandle(androidx.compose.ui.geometry.Offset(100f, 500f), startTip, endTip, density))
        assertNull(math.hitTestHandle(androidx.compose.ui.geometry.Offset(306f, 200f), startTip, endTip, density))

        // 2. Asymmetric bottom/outward reach (thumb resting 55dp below and 40dp outside tip)
        assertEquals(true, math.hitTestHandle(androidx.compose.ui.geometry.Offset(300f - 40f * density, 500f + 55f * density), startTip, endTip, density))
        assertEquals(false, math.hitTestHandle(androidx.compose.ui.geometry.Offset(312f + 40f * density, 500f + 55f * density), startTip, endTip, density))

        // 3. Zero touch-down cursor jump via grabDelta
        val cornerDown = androidx.compose.ui.geometry.Offset(312f + 38f * density, 500f + 52f * density)
        val delta = math.computeGrabDelta(endTip, cornerDown)
        val targetOnDown = math.computeTargetTip(cornerDown, delta)
        assertEquals(endTip.x, targetOnDown.x, 0.001f)
        assertEquals(endTip.y, targetOnDown.y, 0.001f)
        val moved = cornerDown + androidx.compose.ui.geometry.Offset(15f, -3f)
        val targetAfterMove = math.computeTargetTip(moved, delta)
        assertEquals(endTip.x + 15f, targetAfterMove.x, 0.001f)
        assertEquals(endTip.y - 3f, targetAfterMove.y, 0.001f)

        // 4. UTF-16 surrogate pair & zero-width / soft-hyphen guards
        val emojiText = "A\uD83D\uDE00B" // A + 😀 (indices 1,2) + B (index 3)
        assertEquals(3, math.snapCharOffsetSafe(emojiText, 2, preferForward = true))
        assertEquals(1, math.snapCharOffsetSafe(emojiText, 2, preferForward = false))
        val zwText = "foo\u200B\u00ADbar"
        assertEquals(5, math.snapCharOffsetSafe(zwText, 3, preferForward = true))
        assertEquals(3, math.snapCharOffsetSafe(zwText, 4, preferForward = false))
    }

    @Test
    fun mmapSearch_asciiPreScanUnicodeOffsetsDirectionsAndCap() = kotlinx.coroutines.runBlocking {
        val tmpDir = kotlin.io.path.createTempDirectory("ot_mmap_test").toFile()
        try {
            val chapters = listOf(
                "Pure ASCII chapter with Hero and hero inside.",
                "Unicode \u2014 chapter \u201CHero\u201D didn\u2019t hesitate \u2605 Hero.",
                "No match here, just filler text \u2014 nothing.",
                "CJK \u300C\u82F1\u96C4\u300D and heroic Hero again.",
                "Repeat " + "Hero ".repeat(50)
            )
            assertTrue(BookTextMmapStore.writeChaptersAtomically(tmpDir, chapters.size) { chapters[it] })
            val store = BookTextMmapStore.openReadOnly(tmpDir, chapters.size)
            assertNotNull(store)
            store!!.use { s ->
                assertTrue(s.isPureAscii(0))
                assertFalse(s.isPureAscii(1))
                assertFalse(s.chapterContainsAsciiBytes(2, BookTextMmapStore.toAsciiNeedleBytes("hero", false), false))
                assertTrue(s.chapterContainsAsciiBytes(1, BookTextMmapStore.toAsciiNeedleBytes("hero", false), false))

                // 1. ALL (case-insensitive) preserves exact UTF-16 Char offsets across ASCII + Unicode
                val allTable = ReaderSearchEngine.searchMapped(
                    store = s,
                    query = "hero",
                    currentChapterIndex = 1,
                    direction = ReaderSearchDirection.ALL,
                    caseSensitive = false,
                    wholeWord = false
                )
                assertTrue(allTable.totalMatchCount >= 55)
                assertEquals(0, allTable.chapterIndices[0])
                assertEquals("Hero", chapters[0].substring(allTable.charStarts[0], allTable.charEnds[0]))
                assertFalse(allTable.isAheadAt(0))
                // Verify Unicode chapter UTF-16 offset points strictly to "Hero" (not shifted by em-dash/smart quotes!)
                val uniIdx = (0 until allTable.size).first { allTable.chapterIndices[it] == 1 }
                assertEquals("Hero", chapters[1].substring(allTable.charStarts[uniIdx], allTable.charEnds[uniIdx]))
                assertTrue(allTable.isAheadAt(uniIdx))

                // 2. Smart quote query bypasses byte pre-filter cleanly and matches curly apostrophe
                val quoteTable = ReaderSearchEngine.searchMapped(
                    store = s,
                    query = "didn't",
                    currentChapterIndex = 0,
                    direction = ReaderSearchDirection.ALL
                )
                assertEquals(1, quoteTable.totalMatchCount)
                assertEquals(1, quoteTable.chapterIndices[0])

                // 3. wholeWord + caseSensitive
                val wholeCs = ReaderSearchEngine.searchMapped(
                    store = s,
                    query = "Hero",
                    currentChapterIndex = 0,
                    direction = ReaderSearchDirection.ALL,
                    caseSensitive = true,
                    wholeWord = true
                )
                assertEquals(54, wholeCs.totalMatchCount) // 1 + 2 + 0 + 1 + 50 (excludes lowercase "hero" & "heroic")

                // 4. AHEAD & BACKWARDS directions
                val ahead = ReaderSearchEngine.searchMapped(
                    store = s,
                    query = "Hero",
                    currentChapterIndex = 3,
                    direction = ReaderSearchDirection.AHEAD,
                    caseSensitive = true,
                    wholeWord = true
                )
                assertEquals(51, ahead.totalMatchCount)
                assertEquals(3, ahead.chapterIndices[0])

                val back = ReaderSearchEngine.searchMapped(
                    store = s,
                    query = "Hero",
                    currentChapterIndex = 1,
                    direction = ReaderSearchDirection.BACKWARDS,
                    caseSensitive = true,
                    wholeWord = true
                )
                assertEquals(3, back.totalMatchCount)
                assertEquals(1, back.chapterIndices[0])
                assertEquals(0, back.chapterIndices[back.size - 1])

                // 5. Storage cap keeps exact totalMatchCount past maxStoredHits without dropping early chapters
                val capped = ReaderSearchEngine.searchMapped(
                    store = s,
                    query = "Hero",
                    currentChapterIndex = 0,
                    direction = ReaderSearchDirection.ALL,
                    caseSensitive = true,
                    wholeWord = true,
                    maxStoredHits = 10
                )
                assertEquals(10, capped.size)
                assertEquals(54, capped.totalMatchCount)
                assertTrue(capped.isTruncated)
                assertEquals(0, capped.chapterIndices[0])
                assertEquals(1, capped.chapterIndices[1])

                // 6. Replace rules bypass FTS/byte pre-filter and scan post-replace text
                val rules = ReaderTextReplacer.compile(
                    listOf(
                        com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity(
                            originalText = "Hero",
                            replacementText = "Champion",
                            caseSensitive = true
                        )
                    )
                )
                val replaced = ReaderSearchEngine.searchMapped(
                    store = s,
                    query = "Champion",
                    currentChapterIndex = 0,
                    direction = ReaderSearchDirection.ALL,
                    compiledReplaceRules = rules
                )
                assertEquals(54, replaced.totalMatchCount)
            }

            // 7. Empty book (fileLen == 0L) maps safely without crashing
            val emptyDir = kotlin.io.path.createTempDirectory("ot_mmap_empty").toFile()
            try {
                assertTrue(BookTextMmapStore.writeChaptersAtomically(emptyDir, 2) { "" })
                val emptyStore = BookTextMmapStore.openReadOnly(emptyDir, 2)
                assertNotNull(emptyStore)
                emptyStore!!.use { assertEquals("", it.readChapterText(0)) }
            } finally {
                emptyDir.deleteRecursively()
            }
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun ttsBufferPolicy_andDiskCacheLruAndKeys() {
        val policy = com.omnitrack.app.data.reader.tts.ReaderTtsBufferPolicy
        // 1. Short lines expand well past 12 chunks to hit >= 4,000 chars ahead (clamped at chapter end)
        val shortLines = IntArray(40) { 100 }
        val aheadEnd = policy.computeAheadWindowEnd(playIdx = 2, segmentCharLengths = shortLines)
        assertTrue(aheadEnd >= 14) // >= 12 chunks AND ~4,000 chars -> index ~39
        assertEquals(39, policy.computeAheadWindowEnd(playIdx = 38, segmentCharLengths = shortLines))

        // 2. Prev window protects ~2,000 chars back
        val prevStart = policy.computePrevWindowStart(playIdx = 25, segmentCharLengths = shortLines)
        assertEquals(5, prevStart)

        // 3. Eviction always drops furthest key outside protected prev..ahead window first
        val victim = policy.pickEvictionKey(
            keys = listOf(0, 5, 10, 12, 20, 35, 39),
            playIdx = 12,
            protectedStart = 5,
            protectedEnd = 35
        )
        assertEquals(39, victim)

        // 4. Disk cache keys separate voice, speed, and pitch cleanly
        val k1 = com.omnitrack.app.data.reader.tts.TtsEdgeDiskCache.buildCacheKey("en-US-AndrewMultilingualNeural", 10, 10, "Hello world")
        val k2 = com.omnitrack.app.data.reader.tts.TtsEdgeDiskCache.buildCacheKey("en-US-AndrewMultilingualNeural", 15, 10, "Hello world")
        val k3 = com.omnitrack.app.data.reader.tts.TtsEdgeDiskCache.buildCacheKey("en-US-AndrewMultilingualNeural", 10, 12, "Hello world")
        val k4 = com.omnitrack.app.data.reader.tts.TtsEdgeDiskCache.buildCacheKey("en-US-AvaNeural", 10, 10, "Hello world")
        assertTrue(setOf(k1, k2, k3, k4).size == 4)

        // 5. Disk LRU evicts oldest entry when exceeding maxBytes and preserves word timings
        val tmpDir = kotlin.io.path.createTempDirectory("ot_tts_cache").toFile()
        try {
            val cache = com.omnitrack.app.data.reader.tts.TtsEdgeDiskCache(tmpDir, maxBytes = 2_500L)
            val timings = listOf(com.omnitrack.app.data.reader.tts.TtsWordTiming(offsetMs = 120L, durationMs = 250L, text = "Hello"))
            val payload = ByteArray(1_000) { it.toByte() }
            cache.put(k1, payload, timings)
            cache.put(k2, payload, timings)
            // Access k1 so k2 becomes the oldest
            assertNotNull(cache.get(k1))
            cache.put(k3, payload, timings)
            assertNull(cache.get(k2)) // evicted
            val hit1 = cache.get(k1)
            assertNotNull(hit1)
            assertEquals(1_000, hit1!!.mp3Bytes.size)
            assertEquals("Hello", hit1.wordTimings.first().text)
            assertEquals(120L, hit1.wordTimings.first().offsetMs)
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
