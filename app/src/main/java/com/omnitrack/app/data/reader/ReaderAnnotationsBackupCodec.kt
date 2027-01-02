package com.omnitrack.app.data.reader

import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class ReaderAnnotationExportKind(
    val wireValue: String,
    val label: String,
    val fileSuffix: String
) {
    HIGHLIGHTS("HIGHLIGHTS", "Highlights", "highlights"),
    BOOKMARKS("BOOKMARKS", "Bookmarks", "bookmarks"),
    NOTES("NOTES", "Notes", "notes");

    companion object {
        fun fromWireValue(raw: String): ReaderAnnotationExportKind? =
            entries.firstOrNull { it.wireValue.equals(raw.trim(), ignoreCase = true) }
    }
}

@Serializable
data class ReaderAnnotationsTransferFile(
    val format: String = FORMAT_V1,
    val kind: String,
    val scope: String = SCOPE_GLOBAL,
    val exportedAtMs: Long = 0L,
    val bookTitle: String? = null,
    val epubUri: String? = null,
    val bookmarks: List<ReaderBookmarkEntity> = emptyList(),
    val highlights: List<ReaderHighlightEntity> = emptyList()
) {
    companion object {
        const val FORMAT_V1 = "omnitrack_reader_transfer_v1"
        const val SCOPE_BOOK = "BOOK"
        const val SCOPE_GLOBAL = "GLOBAL"
    }
}

data class DecodedReaderAnnotations(
    val kind: ReaderAnnotationExportKind,
    val scope: String,
    val bookTitle: String?,
    val bookmarks: List<ReaderBookmarkEntity> = emptyList(),
    val highlights: List<ReaderHighlightEntity> = emptyList()
)

data class FilteredImportBatch<T>(
    val toInsert: List<T>,
    val skippedDuplicates: Int
)

/**
 * Pure JVM-testable JSON codec for modular per-book and global export/import of
 * Highlights, Bookmarks, and Notes as separate re-importable files.
 */
object ReaderAnnotationsBackupCodec {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun isNoteEntity(hl: ReaderHighlightEntity): Boolean =
        !hl.noteText.isNullOrBlank() || !hl.imagePath.isNullOrBlank()

    fun encodeBookmarks(
        bookmarks: List<ReaderBookmarkEntity>,
        bookTitle: String? = null,
        epubUri: String? = null,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val sanitized = bookmarks.map { it.copy(id = 0L) }
        val payload = ReaderAnnotationsTransferFile(
            format = ReaderAnnotationsTransferFile.FORMAT_V1,
            kind = ReaderAnnotationExportKind.BOOKMARKS.wireValue,
            scope = if (epubUri.isNullOrBlank()) {
                ReaderAnnotationsTransferFile.SCOPE_GLOBAL
            } else {
                ReaderAnnotationsTransferFile.SCOPE_BOOK
            },
            exportedAtMs = exportedAtMs,
            bookTitle = bookTitle,
            epubUri = epubUri,
            bookmarks = sanitized
        )
        return json.encodeToString(payload)
    }

    fun encodeHighlights(
        highlights: List<ReaderHighlightEntity>,
        bookTitle: String? = null,
        epubUri: String? = null,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val sanitized = highlights
            .filterNot(::isNoteEntity)
            .map { it.copy(id = 0L, noteText = null, imagePath = null) }
        val payload = ReaderAnnotationsTransferFile(
            format = ReaderAnnotationsTransferFile.FORMAT_V1,
            kind = ReaderAnnotationExportKind.HIGHLIGHTS.wireValue,
            scope = if (epubUri.isNullOrBlank()) {
                ReaderAnnotationsTransferFile.SCOPE_GLOBAL
            } else {
                ReaderAnnotationsTransferFile.SCOPE_BOOK
            },
            exportedAtMs = exportedAtMs,
            bookTitle = bookTitle,
            epubUri = epubUri,
            highlights = sanitized
        )
        return json.encodeToString(payload)
    }

    fun encodeNotes(
        notes: List<ReaderHighlightEntity>,
        bookTitle: String? = null,
        epubUri: String? = null,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val sanitized = notes
            .filter(::isNoteEntity)
            .map { it.copy(id = 0L) }
        val payload = ReaderAnnotationsTransferFile(
            format = ReaderAnnotationsTransferFile.FORMAT_V1,
            kind = ReaderAnnotationExportKind.NOTES.wireValue,
            scope = if (epubUri.isNullOrBlank()) {
                ReaderAnnotationsTransferFile.SCOPE_GLOBAL
            } else {
                ReaderAnnotationsTransferFile.SCOPE_BOOK
            },
            exportedAtMs = exportedAtMs,
            bookTitle = bookTitle,
            epubUri = epubUri,
            highlights = sanitized
        )
        return json.encodeToString(payload)
    }

    fun decodeForKind(
        rawJson: String,
        expectedKind: ReaderAnnotationExportKind,
        targetEpubUriOverride: String? = null,
        keepImagePath: (String) -> Boolean = { true }
    ): Result<DecodedReaderAnnotations> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("The selected file is empty."))
        }
        val parsed = runCatching { json.decodeFromString<ReaderAnnotationsTransferFile>(trimmed) }
            .getOrElse {
                return Result.failure(IllegalArgumentException("Could not read this file as an OmniTrack reader export."))
            }
        if (parsed.format != ReaderAnnotationsTransferFile.FORMAT_V1) {
            return Result.failure(IllegalArgumentException("Unsupported reader export format."))
        }
        val actualKind = ReaderAnnotationExportKind.fromWireValue(parsed.kind)
            ?: return Result.failure(IllegalArgumentException("Unknown reader export type."))
        if (actualKind != expectedKind) {
            return Result.failure(
                IllegalArgumentException("This file contains ${actualKind.label}, not ${expectedKind.label}.")
            )
        }
        val targetUri = targetEpubUriOverride?.takeIf { it.isNotBlank() }
        return when (expectedKind) {
            ReaderAnnotationExportKind.BOOKMARKS -> {
                val clean = parsed.bookmarks
                    .mapNotNull { bm ->
                        val resolvedUri = targetUri ?: bm.epubUri.trim()
                        if (resolvedUri.isBlank()) return@mapNotNull null
                        bm.copy(
                            id = 0L,
                            epubUri = resolvedUri,
                            mediaId = if (targetUri != null) null else bm.mediaId
                        )
                    }
                Result.success(
                    DecodedReaderAnnotations(
                        kind = expectedKind,
                        scope = parsed.scope,
                        bookTitle = parsed.bookTitle,
                        bookmarks = clean
                    )
                )
            }
            ReaderAnnotationExportKind.HIGHLIGHTS -> {
                val clean = parsed.highlights
                    .mapNotNull { hl ->
                        val resolvedUri = targetUri ?: hl.epubUri.trim()
                        if (resolvedUri.isBlank() || hl.selectedText.isBlank()) return@mapNotNull null
                        hl.copy(
                            id = 0L,
                            epubUri = resolvedUri,
                            noteText = null,
                            imagePath = null
                        )
                    }
                Result.success(
                    DecodedReaderAnnotations(
                        kind = expectedKind,
                        scope = parsed.scope,
                        bookTitle = parsed.bookTitle,
                        highlights = clean
                    )
                )
            }
            ReaderAnnotationExportKind.NOTES -> {
                val clean = parsed.highlights
                    .mapNotNull { hl ->
                        val resolvedUri = targetUri ?: hl.epubUri.trim()
                        val validImage = hl.imagePath?.takeIf { it.isNotBlank() && keepImagePath(it) }
                        if (resolvedUri.isBlank()) return@mapNotNull null
                        if (hl.noteText.isNullOrBlank() && validImage == null) return@mapNotNull null
                        hl.copy(
                            id = 0L,
                            epubUri = resolvedUri,
                            imagePath = validImage
                        )
                    }
                Result.success(
                    DecodedReaderAnnotations(
                        kind = expectedKind,
                        scope = parsed.scope,
                        bookTitle = parsed.bookTitle,
                        highlights = clean
                    )
                )
            }
        }
    }

    fun filterNewBookmarks(
        incoming: List<ReaderBookmarkEntity>,
        existing: List<ReaderBookmarkEntity>
    ): FilteredImportBatch<ReaderBookmarkEntity> {
        val seen = HashSet<String>(existing.size * 2 + incoming.size)
        existing.forEach { seen.add(bookmarkDedupeKey(it)) }
        val toInsert = ArrayList<ReaderBookmarkEntity>(incoming.size)
        var skipped = 0
        for (bm in incoming) {
            if (seen.add(bookmarkDedupeKey(bm))) {
                toInsert.add(bm)
            } else {
                skipped++
            }
        }
        return FilteredImportBatch(toInsert = toInsert, skippedDuplicates = skipped)
    }

    fun filterNewHighlights(
        incoming: List<ReaderHighlightEntity>,
        existing: List<ReaderHighlightEntity>
    ): FilteredImportBatch<ReaderHighlightEntity> {
        val seen = HashSet<String>(existing.size * 2 + incoming.size)
        existing.forEach { seen.add(highlightDedupeKey(it)) }
        val toInsert = ArrayList<ReaderHighlightEntity>(incoming.size)
        var skipped = 0
        for (hl in incoming) {
            if (seen.add(highlightDedupeKey(hl))) {
                toInsert.add(hl)
            } else {
                skipped++
            }
        }
        return FilteredImportBatch(toInsert = toInsert, skippedDuplicates = skipped)
    }

    private fun bookmarkDedupeKey(bm: ReaderBookmarkEntity): String =
        "${bm.epubUri.trim()}|${bm.chapterIndex}|${bm.blockIndex}|${bm.snippet.trim().lowercase()}"

    private fun highlightDedupeKey(hl: ReaderHighlightEntity): String =
        "${hl.epubUri.trim()}|${hl.chapterIndex}|${hl.blockIndex}|${hl.startOffset}|${hl.endOffset}|" +
            "${hl.selectedText.trim().lowercase()}|${hl.noteText.orEmpty().trim().lowercase()}|${hl.imagePath.orEmpty()}"
}
