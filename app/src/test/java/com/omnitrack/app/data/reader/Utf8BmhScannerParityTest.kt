package com.omnitrack.app.data.reader

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.StandardCharsets

class Utf8BmhScannerParityTest {

    private val mixedChapter = buildString {
        append("“Hello,” said Kim—testing\u00A0smart quotes ’ and CJK 日本語.\n")
        append("Emoji surrogate pair 🚀🔥 then Dokja met dokja and DOKJA!\n")
        append("Hyphenated dokja-kun and embedded xdokjay plus another Dokja at the end.\n")
        append("🎉✨ More 4-byte emoji before final DOKJA.")
    }

    private fun runReferenceUnicode(
        text: String,
        query: String,
        caseSensitive: Boolean,
        wholeWord: Boolean,
        reverse: Boolean
    ): List<Triple<Int, Int, Int>> {
        val hits = ArrayList<Triple<Int, Int, Int>>()
        val regex = if (wholeWord) {
            val escaped = Regex.escape(query)
            val opts = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            Regex("""(?<![\p{L}\p{N}_])$escaped(?![\p{L}\p{N}_])""", opts)
        } else null
        var occ = 0
        if (regex != null) {
            for (m in regex.findAll(text)) {
                hits.add(Triple(m.range.first, m.range.last + 1, occ++))
            }
        } else {
            val hay = if (caseSensitive) text else text.lowercase()
            val needle = if (caseSensitive) query else query.lowercase()
            var from = 0
            while (from <= hay.length - needle.length) {
                val found = hay.indexOf(needle, startIndex = from)
                if (found < 0) break
                hits.add(Triple(found, found + needle.length, occ++))
                from = found + needle.length
            }
        }
        return if (reverse) hits.reversed() else hits
    }

    @Test
    fun zeroDecodeBmhMatchesReferenceUtf16OffsetsAcrossAllModes() {
        val bytes = mixedChapter.toByteArray(StandardCharsets.UTF_8)
        assertEquals(mixedChapter.length, Utf8BmhScanner.countUtf16Chars(bytes, 0, bytes.size))

        for (caseSensitive in listOf(false, true)) {
            for (wholeWord in listOf(false, true)) {
                for (reverse in listOf(false, true)) {
                    val needle = BookTextMmapStore.toAsciiNeedleBytes("Dokja", caseSensitive)
                    val table = SearchHitTable(32)
                    Utf8BmhScanner.scanChapterBytes(
                        bytes = bytes,
                        length = bytes.size,
                        chapterIndex = 7,
                        asciiNeedle = needle,
                        caseSensitive = caseSensitive,
                        wholeWord = wholeWord,
                        isAhead = !reverse,
                        reverseEmit = reverse,
                        out = table
                    )
                    val actual = (0 until table.size).map {
                        Triple(table.charStarts[it], table.charEnds[it], table.occurrencesInChapter[it])
                    }
                    val expected = runReferenceUnicode(mixedChapter, "Dokja", caseSensitive, wholeWord, reverse)
                    assertEquals("cs=$caseSensitive ww=$wholeWord rev=$reverse", expected, actual)
                    assertEquals(expected.size, table.totalMatchCount)
                }
            }
        }
    }
}
