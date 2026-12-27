package com.omnitrack.app.data.reader

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextBookContainerSourceTest {

    @Test
    fun supportedExtensions_onlyContainsWorkingReaderFormats() {
        val supported = LocalBookTreeScanner.DEFAULT_SUPPORTED_EXTENSIONS
        assertTrue("epub" in supported)
        assertTrue("txt" in supported)
        assertTrue("md" in supported)
        assertTrue("html" in supported)
        assertTrue("fb2" in supported)
        assertTrue("rtf" in supported)
        // Unsupported formats removed until their engines are built
        assertFalse("pdf" in supported)
        assertFalse("docx" in supported)
        assertFalse("mobi" in supported)
        assertFalse("azw3" in supported)
        assertFalse("cbz" in supported)
        assertFalse("cbr" in supported)
    }

    @Test
    fun detectFromBytes_identifiesEpubRtfFb2HtmlAndTxt() {
        assertEquals(TextBookFormat.EPUB, TextBookFormat.detectFromBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04)))
        assertEquals(TextBookFormat.RTF, TextBookFormat.detectFromBytes("{\\rtf1\\ansi Hello}".toByteArray()))
        assertEquals(TextBookFormat.FB2, TextBookFormat.detectFromBytes("<?xml version=\"1.0\"?><FictionBook>".toByteArray()))
        assertEquals(TextBookFormat.HTML, TextBookFormat.detectFromBytes("<!DOCTYPE html><html><body>Hi</body></html>".toByteArray()))
        assertEquals(TextBookFormat.TXT, TextBookFormat.detectFromBytes("Just a plain novel.".toByteArray()))
    }

    @Test
    fun parseTxt_splitsChaptersAutomatically() = runBlocking {
        val txt = """
            Chapter 1: The Awakening

            Rain fell softly across the rooftops.

            Chapter 2: The Journey

            He picked up the lantern and stepped outside.
        """.trimIndent()
        val src = TextBookContainerSource.parseBytes(txt.toByteArray(), TextBookFormat.TXT, "My Novel")
        assertEquals("My Novel", src.title)
        assertEquals(2, src.readingOrderHrefs.size)
        assertEquals("Chapter 1: The Awakening", src.tocTree[0].title)
        assertEquals("Chapter 2: The Journey", src.tocTree[1].title)
        val ch1Html = src.readText(src.readingOrderHrefs[0]).orEmpty()
        assertTrue(ch1Html.contains("Rain fell softly"))
    }

    @Test
    fun parseMarkdown_splitsHeadingsAndRendersFormatting() = runBlocking {
        val md = """
            # Chronicles of Dawn

            ## Chapter 1

            A **bold** and *italic* sentence with ~~old~~ text.

            > A quiet quote.

            ## Chapter 2

            - First item
            - Second item
        """.trimIndent()
        val src = TextBookContainerSource.parseBytes(md.toByteArray(), TextBookFormat.MD, "Fallback")
        assertEquals("Chronicles of Dawn", src.title)
        assertTrue(src.readingOrderHrefs.size >= 2)
        val combined = src.readingOrderHrefs.map { src.readText(it).orEmpty() }.joinToString("\n")
        assertTrue(combined.contains("<strong>bold</strong>"))
        assertTrue(combined.contains("<em>italic</em>"))
        assertTrue(combined.contains("<s>old</s>"))
        assertTrue(combined.contains("<blockquote>"))
        assertTrue(combined.contains("<li>First item</li>"))
    }

    @Test
    fun parseHtml_extractsTitleAuthorAndSplitsSections() = runBlocking {
        val html = """
            <!DOCTYPE html>
            <html>
            <head><title>Web Story</title><meta name="author" content="Jane Doe"/><script>alert(1)</script></head>
            <body>
                <h1>Prologue</h1>
                <p>First line.</p>
                <h1>Chapter 1</h1>
                <p>Second line.</p>
            </body>
            </html>
        """.trimIndent()
        val src = TextBookContainerSource.parseBytes(html.toByteArray(), TextBookFormat.HTML, "Fallback")
        assertEquals("Web Story", src.title)
        assertEquals("Jane Doe", src.author)
        assertEquals(2, src.readingOrderHrefs.size)
        val ch1 = src.readText(src.readingOrderHrefs[0]).orEmpty()
        assertFalse(ch1.contains("alert(1)"))
        assertTrue(ch1.contains("First line."))
    }

    @Test
    fun parseFb2_extractsMetadataAndSections() = runBlocking {
        val fb2 = """
            <?xml version="1.0" encoding="utf-8"?>
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
              <description>
                <title-info>
                  <author><first-name>Leo</first-name><last-name>Tolstoy</last-name></author>
                  <book-title>Sample FB2</book-title>
                  <annotation><p>Short summary here.</p></annotation>
                </title-info>
              </description>
              <body>
                <section>
                  <title><p>Part One</p></title>
                  <p>Opening with <emphasis>style</emphasis> and <strong>weight</strong>.</p>
                </section>
                <section>
                  <title><p>Part Two</p></title>
                  <p>Second part text.</p>
                </section>
              </body>
            </FictionBook>
        """.trimIndent()
        val src = TextBookContainerSource.parseBytes(fb2.toByteArray(), TextBookFormat.FB2, "Fallback")
        assertEquals("Sample FB2", src.title)
        assertEquals("Leo Tolstoy", src.author)
        assertEquals("Short summary here.", src.synopsis)
        assertEquals(2, src.readingOrderHrefs.size)
        val ch1 = src.readText(src.readingOrderHrefs[0]).orEmpty()
        assertTrue(ch1.contains("<em>style</em>"))
        assertTrue(ch1.contains("<strong>weight</strong>"))
    }

    @Test
    fun parseRtf_stripsControlDestinationsAndDecodesText() = runBlocking {
        val rtf = """{\rtf1\ansi\deff0{\fonttbl{\f0 Times New Roman;}}Chapter 1\par Hello \ldblquote world\rdblquote \emdash nice!\par}"""
        val src = TextBookContainerSource.parseBytes(rtf.toByteArray(), TextBookFormat.RTF, "Notes")
        assertEquals(1, src.readingOrderHrefs.size)
        val html = src.readText(src.readingOrderHrefs[0]).orEmpty()
        assertFalse(html.contains("Times New Roman"))
        assertTrue(html.contains("Hello \u201Cworld\u201D\u2014nice!"))
    }

    @Test
    fun decodeSmartText_handlesUtf8BomAndUtf16Le() {
        val bomUtf8 = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Hello".toByteArray(Charsets.UTF_8)
        assertEquals("Hello", TextBookContainerSource.decodeSmartText(bomUtf8))
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "Hi".toByteArray(Charsets.UTF_16LE)
        assertEquals("Hi", TextBookContainerSource.decodeSmartText(utf16))
        assertNotNull(TextBookContainerSource.decodeSmartText(ByteArray(0)))
    }
}
