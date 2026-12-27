package com.omnitrack.app.data.reader

import com.omnitrack.app.ui.screens.reader.resolveAnchorBlockIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class EpubHrefAndAnchorResolutionTest {

    @Test
    fun nonexistentFolderFrontMatterLink_returnsNullInsteadOfPage1() {
        val spine = listOf(
            "Lord of Mysteries 2/1/1/index_split_001.html",
            "Lord of Mysteries 2/1/1/chapter_001.html",
            "Lord of Mysteries 2/1/2/toc.html",
            "Lord of Mysteries 2/1/2/chapter_214.html"
        )
        // Broken Calibre-merged link in Volume 2 pointing to index_split_001.html in 1/2/
        val brokenResolved = EpubHrefResolver.resolveRelativePath(
            baseChapterHref = "Lord of Mysteries 2/1/2/toc.html",
            rawFilePart = "index_split_001.html"
        )
        assertNull(EpubHrefResolver.resolveSpineChapterIndex(spine, brokenResolved))

        // Valid chapter link in the same folder still resolves cleanly
        val validResolved = EpubHrefResolver.resolveRelativePath(
            baseChapterHref = "Lord of Mysteries 2/1/2/toc.html",
            rawFilePart = "chapter_214.html"
        )
        assertEquals(3, EpubHrefResolver.resolveSpineChapterIndex(spine, validResolved))
    }

    @Test
    fun duplicateBasenames_ambiguousBareLinkReturnsNullWhileRelativePathResolves() {
        val spine = listOf(
            "OEBPS/vol1/chapter_01.xhtml",
            "OEBPS/vol1/toc.xhtml",
            "OEBPS/vol2/chapter_01.xhtml",
            "OEBPS/vol2/toc.xhtml"
        )
        // Bare duplicate basename is ambiguous -> stay put
        assertNull(EpubHrefResolver.resolveSpineChapterIndex(spine, "chapter_01.xhtml"))

        // Explicit ../ relative link resolves unambiguously
        val relToVol1 = EpubHrefResolver.resolveRelativePath(
            baseChapterHref = "OEBPS/vol2/toc.xhtml",
            rawFilePart = "../vol1/chapter_01.xhtml"
        )
        assertEquals(0, EpubHrefResolver.resolveSpineChapterIndex(spine, relToVol1))
    }

    @Test
    fun percentEncodedNavAndOpfPaths_resolveSymmetrically() {
        val spine = listOf(
            "Lord of Mysteries 2/1/1/chapter_214.html",
            "Lord%20of%20Mysteries%202/1/8/chapter%201394.html"
        )
        // Percent-encoded nav link -> literal-space spine entry
        assertEquals(
            0,
            EpubHrefResolver.resolveSpineChapterIndex(
                spine,
                "Lord%20of%20Mysteries%202/1/1/chapter_214.html"
            )
        )
        // Literal-space link -> percent-encoded OPF spine entry with %20 in filename
        assertEquals(
            1,
            EpubHrefResolver.resolveSpineChapterIndex(
                spine,
                "Lord of Mysteries 2/1/8/chapter 1394.html"
            )
        )
        // Relative link inside a percent-encoded OPF folder
        val rel = EpubHrefResolver.resolveRelativePath(
            baseChapterHref = "Lord%20of%20Mysteries%202/1/8/toc.html",
            rawFilePart = "chapter%201394.html"
        )
        assertEquals(1, EpubHrefResolver.resolveSpineChapterIndex(spine, rel))
    }

    @Test
    fun containerIdAndEmptyAnchor_bindToNextEmittedBlock() {
        val html = """
            <html>
            <body>
                <p>Opening paragraph</p>
                <div id="sec_container">
                    <a name="legacy_anchor"></a>
                    <section id="nested_section">
                        <p id="p_empty"><a id="inner_empty"></a></p>
                        <p>Target paragraph after container and empty anchors</p>
                    </section>
                </div>
            </body>
            </html>
        """.trimIndent()

        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "Ch",
            tocTitle = null,
            cssStyles = emptyMap()
        )

        assertEquals(2, parsed.blocks.size)
        assertEquals(1, parsed.anchorToBlockIndex["sec_container"])
        assertEquals(1, parsed.anchorToBlockIndex["legacy_anchor"])
        assertEquals(1, parsed.anchorToBlockIndex["nested_section"])
        assertEquals(1, parsed.anchorToBlockIndex["p_empty"])
        assertEquals(1, parsed.anchorToBlockIndex["inner_empty"])
    }

    @Test
    fun resolveAnchorBlockIndex_supportsRawDecodedLowercaseAndRejectsMissing() {
        val anchors = mapOf(
            "id_Toc124017704" to 5,
            "Part 2" to 12
        )
        assertEquals(5, resolveAnchorBlockIndex(anchors, "id_Toc124017704"))
        assertEquals(5, resolveAnchorBlockIndex(anchors, "id_toc124017704"))
        assertEquals(12, resolveAnchorBlockIndex(anchors, "Part%202"))
        assertEquals(12, resolveAnchorBlockIndex(anchors, "part%202"))
        assertNull(resolveAnchorBlockIndex(anchors, "nonexistent_fragment"))
        assertNotNull(resolveAnchorBlockIndex(anchors, "ID_TOC124017704"))
    }
}

