package com.omnitrack.app.data.backup

import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

class OmniBackupStreamCodecTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = false
        encodeDefaults = true
    }

    @Test
    fun streamWriterMatchesFullSerializationAndRoundTripsWithEscapes() = runBlocking {
        val highlights = listOf(
            ReaderHighlightEntity(
                id = 1L,
                epubUri = "content://book/1.epub",
                chapterIndex = 2,
                blockIndex = 5,
                startOffset = 3,
                endOffset = 19,
                selectedText = "Quote with \"braces { }\" and \\backslash\\ and newline\nline2",
                noteText = "Unicode test: 「」 ’ “” [nested]",
                colorArgb = 0xFFA65C9C.toInt(),
                style = "HIGHLIGHT",
                chapterTitle = "Ch 2: Test"
            ),
            ReaderHighlightEntity(
                id = 2L,
                epubUri = "content://book/1.epub",
                chapterIndex = 3,
                blockIndex = 0,
                startOffset = 0,
                endOffset = 12,
                selectedText = "Plain text.",
                style = "UNDERLINE"
            )
        )
        val bookmarks = listOf(
            ReaderBookmarkEntity(
                id = 10L,
                epubUri = "content://book/1.epub",
                chapterIndex = 1,
                blockIndex = 4,
                snippet = "Bookmark snippet {here}"
            )
        )

        val baos = ByteArrayOutputStream()
        val result = OmniDatabaseJsonStreamWriter(baos, json).use { writer ->
            writer.writePagedArray(
                fieldName = "readerHighlights",
                serializer = ReaderHighlightEntity.serializer(),
                pageSize = 1,
                idOf = { it.id },
                fetchPage = { afterId, limit ->
                    highlights.filter { it.id > afterId }.take(limit)
                }
            )
            writer.writeArray("readerBookmarks", ReaderBookmarkEntity.serializer(), bookmarks)
            writer.finish()
        }

        val streamedJson = baos.toString(StandardCharsets.UTF_8.name())
        val expectedSha = MessageDigest.getInstance("SHA-256")
            .digest(streamedJson.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals(expectedSha, result.sha256Hex)
        assertEquals(2, result.tableStats.first { it.name == "readerHighlights" }.rowCount)
        assertTrue(result.tableStats.first { it.name == "readerHighlights" }.maxRowBytes > 0L)

        // Verify byte compatibility with full OmniDatabaseDump decoding
        val fullDecoded = json.decodeFromString<OmniDatabaseDump>(streamedJson)
        assertEquals(highlights, fullDecoded.readerHighlights)
        assertEquals(bookmarks, fullDecoded.readerBookmarks)

        // Verify streaming element-by-element decode
        val decodedHighlights = ArrayList<ReaderHighlightEntity>()
        val decodedBookmarks = ArrayList<ReaderBookmarkEntity>()
        OmniDatabaseJsonStreamReader.streamObjectOfArrays(StringReader(streamedJson)) { field, raw ->
            when (field) {
                "readerHighlights" -> decodedHighlights.add(json.decodeFromString(ReaderHighlightEntity.serializer(), raw))
                "readerBookmarks" -> decodedBookmarks.add(json.decodeFromString(ReaderBookmarkEntity.serializer(), raw))
            }
        }
        assertEquals(highlights, decodedHighlights)
        assertEquals(bookmarks, decodedBookmarks)
    }

    @Test
    fun streamReaderSkipsUnknownFutureFieldsAndReadsOldDumpFormat() = runBlocking {
        val oldDump = OmniDatabaseDump(
            readerHighlights = listOf(
                ReaderHighlightEntity(
                    id = 42L,
                    epubUri = "content://legacy.epub",
                    chapterIndex = 0,
                    blockIndex = 1,
                    startOffset = 0,
                    endOffset = 5,
                    selectedText = "Hello"
                )
            )
        )
        val raw = json.encodeToString(oldDump).dropLast(1) +
            """, "futureObj":{"nested":{"arr":[1,2,3]}}, "futureNum":99, "futureStr":"abc\"def"}"""
        val decoded = ArrayList<ReaderHighlightEntity>()
        OmniDatabaseJsonStreamReader.streamObjectOfArrays(StringReader(raw)) { field, elem ->
            if (field == "readerHighlights") {
                decoded.add(json.decodeFromString(ReaderHighlightEntity.serializer(), elem))
            }
        }
        assertEquals(1, decoded.size)
        assertEquals(42L, decoded[0].id)
        assertEquals("Hello", decoded[0].selectedText)
    }
}
