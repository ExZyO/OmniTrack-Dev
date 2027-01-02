package com.omnitrack.app.data.reader

import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderAnnotationsBackupCodecTest {

    @Test
    fun highlightsEncodeAndDecode_filtersOutNotesAndRemapsPerBookUri() {
        val plain = ReaderHighlightEntity(
            id = 42L,
            epubUri = "content://book/old",
            chapterIndex = 3,
            blockIndex = 7,
            startOffset = 5,
            endOffset = 22,
            selectedText = "The crimson moon rose.",
            style = "HIGHLIGHT",
            colorArgb = 0xFEE11D48.toInt(),
            progressPercent = 24.5f,
            chapterTitle = "Chapter 3"
        )
        val note = plain.copy(id = 43L, noteText = "Foreshadowing")

        val encoded = ReaderAnnotationsBackupCodec.encodeHighlights(
            highlights = listOf(plain, note),
            bookTitle = "Moonfall",
            epubUri = "content://book/old",
            exportedAtMs = 1_700_000_000_000L
        )

        val decoded = ReaderAnnotationsBackupCodec.decodeForKind(
            rawJson = encoded,
            expectedKind = ReaderAnnotationExportKind.HIGHLIGHTS,
            targetEpubUriOverride = "content://book/new-edition"
        ).getOrThrow()

        assertEquals(ReaderAnnotationExportKind.HIGHLIGHTS, decoded.kind)
        assertEquals(ReaderAnnotationsTransferFile.SCOPE_BOOK, decoded.scope)
        assertEquals(1, decoded.highlights.size)
        val restored = decoded.highlights.first()
        assertEquals(0L, restored.id)
        assertEquals("content://book/new-edition", restored.epubUri)
        assertEquals(plain.selectedText, restored.selectedText)
        assertEquals(plain.colorArgb, restored.colorArgb)
        assertNull(restored.noteText)
    }

    @Test
    fun notesEncodeAndDecode_keepsNotesAndDropsMissingLocalImages() {
        val plain = ReaderHighlightEntity(
            id = 1L,
            epubUri = "content://book/a",
            chapterIndex = 1,
            blockIndex = 2,
            selectedText = "Plain highlight only"
        )
        val textNote = ReaderHighlightEntity(
            id = 2L,
            epubUri = "content://book/a",
            chapterIndex = 1,
            blockIndex = 3,
            selectedText = "Important passage",
            noteText = "Remember this clue",
            imagePath = "/missing/local/photo.jpg",
            applyToEntireBook = true
        )
        val imageOnlyMissing = ReaderHighlightEntity(
            id = 3L,
            epubUri = "content://book/a",
            chapterIndex = 1,
            blockIndex = 4,
            selectedText = "Image only",
            noteText = null,
            imagePath = "/missing/local/only.jpg"
        )

        val encoded = ReaderAnnotationsBackupCodec.encodeNotes(
            notes = listOf(plain, textNote, imageOnlyMissing),
            exportedAtMs = 1_700_000_000_000L
        )

        val decoded = ReaderAnnotationsBackupCodec.decodeForKind(
            rawJson = encoded,
            expectedKind = ReaderAnnotationExportKind.NOTES,
            keepImagePath = { false }
        ).getOrThrow()

        assertEquals(ReaderAnnotationsTransferFile.SCOPE_GLOBAL, decoded.scope)
        assertEquals(1, decoded.highlights.size)
        assertEquals("Remember this clue", decoded.highlights.first().noteText)
        assertNull(decoded.highlights.first().imagePath)
        assertTrue(decoded.highlights.first().applyToEntireBook)
    }

    @Test
    fun bookmarksEncodeDecodeAndDedupe_skipsExistingAndIntraFileDuplicates() {
        val bm1 = ReaderBookmarkEntity(
            id = 9L,
            epubUri = "content://book/one",
            mediaId = 77L,
            chapterIndex = 4,
            blockIndex = 12,
            scrollOffsetPx = 120,
            progressPercent = 41.2f,
            chapterTitle = "Ch 4",
            snippet = "At dawn they marched."
        )
        val bm2 = bm1.copy(id = 10L, chapterIndex = 5, snippet = "The gates opened.")

        val encoded = ReaderAnnotationsBackupCodec.encodeBookmarks(listOf(bm1, bm1, bm2))
        val decoded = ReaderAnnotationsBackupCodec.decodeForKind(
            rawJson = encoded,
            expectedKind = ReaderAnnotationExportKind.BOOKMARKS
        ).getOrThrow()

        assertEquals(3, decoded.bookmarks.size)
        val filtered = ReaderAnnotationsBackupCodec.filterNewBookmarks(
            incoming = decoded.bookmarks,
            existing = listOf(bm1.copy(snippet = "  at dawn they marched.  "))
        )
        assertEquals(1, filtered.toInsert.size)
        assertEquals(2, filtered.skippedDuplicates)
        assertEquals("The gates opened.", filtered.toInsert.first().snippet)
    }

    @Test
    fun decodeForKind_rejectsMismatchedKindAndCorruptInput() {
        val bookmarksJson = ReaderAnnotationsBackupCodec.encodeBookmarks(
            listOf(
                ReaderBookmarkEntity(
                    epubUri = "content://book/x",
                    chapterIndex = 0,
                    blockIndex = 0,
                    snippet = "Start"
                )
            )
        )
        val wrongKind = ReaderAnnotationsBackupCodec.decodeForKind(
            rawJson = bookmarksJson,
            expectedKind = ReaderAnnotationExportKind.HIGHLIGHTS
        )
        assertTrue(wrongKind.isFailure)
        assertTrue(wrongKind.exceptionOrNull()?.message?.contains("Bookmarks") == true)

        assertTrue(
            ReaderAnnotationsBackupCodec.decodeForKind("", ReaderAnnotationExportKind.NOTES).isFailure
        )
        assertTrue(
            ReaderAnnotationsBackupCodec.decodeForKind("{not valid json", ReaderAnnotationExportKind.BOOKMARKS).isFailure
        )
    }

    @Test
    fun filterNewHighlights_dedupesExistingAndIncomingEntries() {
        val existing = ReaderHighlightEntity(
            epubUri = "content://book/z",
            chapterIndex = 2,
            blockIndex = 4,
            startOffset = 0,
            endOffset = 10,
            selectedText = "Hello world"
        )
        val incoming = listOf(
            existing.copy(selectedText = "  hello world "),
            existing.copy(selectedText = "Second quote", startOffset = 12, endOffset = 24),
            existing.copy(selectedText = "Second quote", startOffset = 12, endOffset = 24)
        )
        val batch = ReaderAnnotationsBackupCodec.filterNewHighlights(incoming, listOf(existing))
        assertEquals(1, batch.toInsert.size)
        assertEquals(2, batch.skippedDuplicates)
        assertEquals("Second quote", batch.toInsert.first().selectedText)
    }
}
