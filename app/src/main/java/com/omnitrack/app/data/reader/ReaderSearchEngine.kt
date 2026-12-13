package com.omnitrack.app.data.reader

enum class ReaderSearchDirection {
    ALL,
    AHEAD,
    BACKWARDS
}

data class SearchableChapterBlock(
    val blockIndex: Int,
    val text: String
)

data class SearchableChapter(
    val chapterIndex: Int,
    val chapterTitle: String,
    val blocks: List<SearchableChapterBlock>
)

data class ReaderSearchMatch(
    val chapterIndex: Int,
    val chapterTitle: String,
    val blockIndex: Int,
    val snippet: String,
    val matchStartInSnippet: Int,
    val matchEndInSnippet: Int,
    val progressPercent: Float,
    val isAhead: Boolean
)

/**
 * Pure, instant full-book search engine supporting Search Ahead / Search Backwards from the
 * user's exact current reading spot, Case-Sensitive search, and Whole-Word matching.
 */
object ReaderSearchEngine {

    fun search(
        chapters: List<SearchableChapter>,
        query: String,
        currentChapterIndex: Int,
        currentBlockIndex: Int,
        direction: ReaderSearchDirection,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false,
        maxResults: Int = 250
    ): List<ReaderSearchMatch> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty() || chapters.isEmpty()) return emptyList()

        val totalChapters = chapters.size.coerceAtLeast(1)
        val regex = if (wholeWord) {
            val escaped = Regex.escape(cleanQuery)
            val opts = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            Regex("""(?<![\p{L}\p{N}_])$escaped(?![\p{L}\p{N}_])""", opts)
        } else null

        val matches = ArrayList<ReaderSearchMatch>(minOf(maxResults, 64))

        fun scanBlock(ch: SearchableChapter, blk: SearchableChapterBlock, isAhead: Boolean) {
            if (matches.size >= maxResults) return
            val text = blk.text
            if (text.length < cleanQuery.length) return

            if (regex != null) {
                for (m in regex.findAll(text)) {
                    if (matches.size >= maxResults) break
                    matches.add(buildMatch(ch, blk, m.range.first, m.range.last + 1, totalChapters, isAhead))
                }
            } else {
                var fromIdx = 0
                while (fromIdx <= text.length - cleanQuery.length && matches.size < maxResults) {
                    val found = text.indexOf(cleanQuery, startIndex = fromIdx, ignoreCase = !caseSensitive)
                    if (found < 0) break
                    matches.add(buildMatch(ch, blk, found, found + cleanQuery.length, totalChapters, isAhead))
                    fromIdx = found + cleanQuery.length.coerceAtLeast(1)
                }
            }
        }

        when (direction) {
            ReaderSearchDirection.ALL -> {
                for (ch in chapters) {
                    if (matches.size >= maxResults) break
                    for (blk in ch.blocks) {
                        if (matches.size >= maxResults) break
                        scanBlock(ch, blk, isAhead = ch.chapterIndex >= currentChapterIndex)
                    }
                }
            }
            ReaderSearchDirection.AHEAD -> {
                for (ch in chapters) {
                    if (matches.size >= maxResults) break
                    if (ch.chapterIndex < currentChapterIndex) continue
                    for (blk in ch.blocks) {
                        if (matches.size >= maxResults) break
                        if (ch.chapterIndex == currentChapterIndex && blk.blockIndex < currentBlockIndex) continue
                        scanBlock(ch, blk, isAhead = true)
                    }
                }
            }
            ReaderSearchDirection.BACKWARDS -> {
                for (i in chapters.indices.reversed()) {
                    if (matches.size >= maxResults) break
                    val ch = chapters[i]
                    if (ch.chapterIndex > currentChapterIndex) continue
                    for (j in ch.blocks.indices.reversed()) {
                        if (matches.size >= maxResults) break
                        val blk = ch.blocks[j]
                        if (ch.chapterIndex == currentChapterIndex && blk.blockIndex > currentBlockIndex) continue
                        scanBlock(ch, blk, isAhead = false)
                    }
                }
            }
        }

        return matches
    }

    private fun buildMatch(
        chapter: SearchableChapter,
        block: SearchableChapterBlock,
        start: Int,
        end: Int,
        totalChapters: Int,
        isAhead: Boolean
    ): ReaderSearchMatch {
        val text = block.text
        val ctxStart = (start - 48).coerceAtLeast(0)
        val ctxEnd = (end + 72).coerceAtMost(text.length)
        val prefix = if (ctxStart > 0) "…" else ""
        val suffix = if (ctxEnd < text.length) "…" else ""
        val rawSlice = text.substring(ctxStart, ctxEnd).replace('\n', ' ')
        val snippet = "$prefix$rawSlice$suffix"
        val hlStart = prefix.length + (start - ctxStart)
        val hlEnd = (hlStart + (end - start)).coerceAtMost(snippet.length)
        val pct = (((chapter.chapterIndex + 0.5f) / totalChapters.toFloat()) * 100f).coerceIn(0f, 100f)
        return ReaderSearchMatch(
            chapterIndex = chapter.chapterIndex,
            chapterTitle = chapter.chapterTitle,
            blockIndex = block.blockIndex,
            snippet = snippet,
            matchStartInSnippet = hlStart,
            matchEndInSnippet = hlEnd,
            progressPercent = pct,
            isAhead = isAhead
        )
    }
}
