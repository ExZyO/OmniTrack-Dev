package com.omnitrack.app.data.reader

import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity

/**
 * Pure JVM-testable TXT & HTML exporter for reader bookmarks and highlights/notes.
 */
object ReaderAnnotationsExporter {

    fun formatBookmarksAsTxt(bookTitle: String, bookmarks: List<ReaderBookmarkEntity>): String {
        val sb = StringBuilder()
        sb.appendLine(bookTitle)
        sb.appendLine("Bookmarks (${bookmarks.size})")
        sb.appendLine("=".repeat(32))
        bookmarks.forEachIndexed { idx, bm ->
            sb.appendLine()
            sb.appendLine("${idx + 1}. ${bm.chapterTitle} (${(bm.progressPercent * 100f).toInt()}%)")
            if (bm.snippet.isNotBlank()) {
                sb.appendLine("   ${bm.snippet.trim()}")
            }
        }
        return sb.toString().trimEnd()
    }

    fun formatBookmarksAsHtml(bookTitle: String, bookmarks: List<ReaderBookmarkEntity>): String {
        val sb = StringBuilder()
        sb.appendLine("<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><title>${escapeHtml(bookTitle)} - Bookmarks</title>")
        sb.appendLine("<style>body{font-family:Georgia,serif;background:#111;color:#eee;max-width:740px;margin:24px auto;padding:0 16px;line-height:1.6}h1{font-size:1.4em}.item{border-bottom:1px solid #333;padding:12px 0}.meta{color:#aaa;font-size:0.85em}</style>")
        sb.appendLine("</head><body>")
        sb.appendLine("<h1>${escapeHtml(bookTitle)} — Bookmarks (${bookmarks.size})</h1>")
        bookmarks.forEach { bm ->
            sb.appendLine("<div class=\"item\">")
            sb.appendLine("<div class=\"meta\">${escapeHtml(bm.chapterTitle)} · ${(bm.progressPercent * 100f).toInt()}%</div>")
            if (bm.snippet.isNotBlank()) {
                sb.appendLine("<p>${escapeHtml(bm.snippet.trim())}</p>")
            }
            sb.appendLine("</div>")
        }
        sb.appendLine("</body></html>")
        return sb.toString()
    }

    fun formatHighlightsAsTxt(bookTitle: String, highlights: List<ReaderHighlightEntity>): String {
        val sb = StringBuilder()
        sb.appendLine(bookTitle)
        sb.appendLine("Highlights & Notes (${highlights.size})")
        sb.appendLine("=".repeat(32))
        highlights.forEachIndexed { idx, hl ->
            sb.appendLine()
            sb.appendLine("${idx + 1}. ${hl.chapterTitle.ifBlank { "Chapter ${hl.chapterIndex + 1}" }}")
            sb.appendLine("   \"${hl.selectedText.trim()}\"")
            if (!hl.noteText.isNullOrBlank()) {
                sb.appendLine("   Note: ${hl.noteText.trim()}")
            }
        }
        return sb.toString().trimEnd()
    }

    fun formatHighlightsAsHtml(bookTitle: String, highlights: List<ReaderHighlightEntity>): String {
        val sb = StringBuilder()
        sb.appendLine("<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><title>${escapeHtml(bookTitle)} - Highlights</title>")
        sb.appendLine("<style>body{font-family:Georgia,serif;background:#111;color:#eee;max-width:740px;margin:24px auto;padding:0 16px;line-height:1.6}h1{font-size:1.4em}.item{border-bottom:1px solid #333;padding:12px 0}.meta{color:#aaa;font-size:0.85em}blockquote{margin:6px 0;padding-left:12px;border-left:3px solid #a65c9c}.note{background:#222;padding:8px 12px;margin-top:6px}</style>")
        sb.appendLine("</head><body>")
        sb.appendLine("<h1>${escapeHtml(bookTitle)} — Highlights &amp; Notes (${highlights.size})</h1>")
        highlights.forEach { hl ->
            val hex = String.format("#%06X", hl.colorArgb and 0xFFFFFF)
            sb.appendLine("<div class=\"item\">")
            sb.appendLine("<div class=\"meta\">${escapeHtml(hl.chapterTitle.ifBlank { "Chapter ${hl.chapterIndex + 1}" })}</div>")
            sb.appendLine("<blockquote style=\"border-left-color:$hex\">${escapeHtml(hl.selectedText.trim())}</blockquote>")
            if (!hl.noteText.isNullOrBlank()) {
                sb.appendLine("<div class=\"note\">${escapeHtml(hl.noteText.trim())}</div>")
            }
            sb.appendLine("</div>")
        }
        sb.appendLine("</body></html>")
        return sb.toString()
    }

    private fun escapeHtml(raw: String): String {
        return raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }
}
