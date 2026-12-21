package com.omnitrack.app.data.backup

import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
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

    @Test
    fun streamReaderFlushesParentArraysBeforeChildMemberships() = runBlocking {
        // Reproduces b405 FK failure: 2,302 mediaItems, 76 libraryGroups (< 500), 577 libraryGroupItems (> 500)
        val mediaItems = (1..2302).map { i ->
            MediaItemEntity(
                id = i.toLong(),
                title = "Item $i",
                coverUrl = "",
                mediaType = MediaType.NOVEL,
                status = TrackingStatus.IN_PROGRESS
            )
        }
        val groups = (1..76).map { g ->
            LibraryGroupEntity(id = g.toLong(), name = "Group $g")
        }
        val groupItems = (1..577).map { idx ->
            LibraryGroupItemEntity(
                groupId = ((idx - 1) % 76 + 1).toLong(),
                mediaId = ((idx - 1) % 2302 + 1).toLong()
            )
        }

        val baos = ByteArrayOutputStream()
        OmniDatabaseJsonStreamWriter(baos, json).use { writer ->
            writer.writeArray("mediaItems", MediaItemEntity.serializer(), mediaItems)
            writer.writeArray("libraryGroups", LibraryGroupEntity.serializer(), groups)
            writer.writeArray("libraryGroupItems", LibraryGroupItemEntity.serializer(), groupItems)
            writer.finish()
        }
        val dumped = baos.toString(StandardCharsets.UTF_8.name())

        val batchSize = 500
        val committedMediaIds = HashSet<Long>()
        val committedGroupIds = HashSet<Long>()
        val mediaBuf = ArrayList<MediaItemEntity>()
        val groupBuf = ArrayList<LibraryGroupEntity>()
        val itemBuf = ArrayList<LibraryGroupItemEntity>()
        var committedItemsCount = 0

        fun flushMedia() {
            mediaBuf.forEach { committedMediaIds.add(it.id) }
            mediaBuf.clear()
        }
        fun flushGroups() {
            groupBuf.forEach { committedGroupIds.add(it.id) }
            groupBuf.clear()
        }
        fun flushItems() {
            for (item in itemBuf) {
                assertTrue("Missing parent groupId=${item.groupId}", item.groupId in committedGroupIds)
                assertTrue("Missing parent mediaId=${item.mediaId}", item.mediaId in committedMediaIds)
                committedItemsCount++
            }
            itemBuf.clear()
        }

        OmniDatabaseJsonStreamReader.streamObjectOfArrays(
            reader = StringReader(dumped),
            onArrayEnd = { field ->
                when (field) {
                    "mediaItems" -> flushMedia()
                    "libraryGroups" -> flushGroups()
                    "libraryGroupItems" -> flushItems()
                }
            }
        ) { field, raw ->
            when (field) {
                "mediaItems" -> {
                    mediaBuf.add(json.decodeFromString(MediaItemEntity.serializer(), raw))
                    if (mediaBuf.size >= batchSize) flushMedia()
                }
                "libraryGroups" -> {
                    groupBuf.add(json.decodeFromString(LibraryGroupEntity.serializer(), raw))
                    if (groupBuf.size >= batchSize) flushGroups()
                }
                "libraryGroupItems" -> {
                    itemBuf.add(json.decodeFromString(LibraryGroupItemEntity.serializer(), raw))
                    if (itemBuf.size >= batchSize) flushItems()
                }
            }
        }

        assertEquals(2302, committedMediaIds.size)
        assertEquals(76, committedGroupIds.size)
        assertEquals(577, committedItemsCount)
    }
}
