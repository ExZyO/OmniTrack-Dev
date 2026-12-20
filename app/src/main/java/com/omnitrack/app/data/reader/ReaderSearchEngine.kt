package com.omnitrack.app.data.reader

enum class ReaderSearchDirection {
    ALL,
    AHEAD,
    BACKWARDS
}

data class SearchableChapterBlock(
    val blockIndex: Int,
    val text: String
) {
    @Transient
    private var cachedNormalized: String? = null

    fun normalized(normalizer: (String) -> String): String {
        val existing = cachedNormalized
        if (existing != null) return existing
        val computed = normalizer(text)
        cachedNormalized = computed
        return computed
    }
}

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
        maxResults: Int = 250,
        isCancelled: () -> Boolean = { false }
    ): List<ReaderSearchMatch> {
        val cleanQuery = normalizeForSearch(query.trim())
        if (cleanQuery.isEmpty() || chapters.isEmpty() || isCancelled()) return emptyList()

        val totalChapters = chapters.size.coerceAtLeast(1)
        val regex = if (wholeWord) {
            val escaped = Regex.escape(cleanQuery)
            val opts = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            Regex("""(?<![\p{L}\p{N}_])$escaped(?![\p{L}\p{N}_])""", opts)
        } else null

        val matches = ArrayList<ReaderSearchMatch>(minOf(maxResults, 64))

        fun scanBlock(ch: SearchableChapter, blk: SearchableChapterBlock, isAhead: Boolean) {
            if (matches.size >= maxResults || isCancelled()) return
            val text = blk.text
            if (text.length < cleanQuery.length) return
            val normalizedText = blk.normalized(::normalizeForSearch)

            if (regex != null) {
                for (m in regex.findAll(normalizedText)) {
                    if (matches.size >= maxResults || isCancelled()) break
                    matches.add(buildMatch(ch, blk, m.range.first, m.range.last + 1, totalChapters, isAhead))
                }
            } else {
                var fromIdx = 0
                while (fromIdx <= normalizedText.length - cleanQuery.length && matches.size < maxResults && !isCancelled()) {
                    val found = normalizedText.indexOf(cleanQuery, startIndex = fromIdx, ignoreCase = !caseSensitive)
                    if (found < 0) break
                    matches.add(buildMatch(ch, blk, found, found + cleanQuery.length, totalChapters, isAhead))
                    fromIdx = found + cleanQuery.length.coerceAtLeast(1)
                }
            }
        }

        when (direction) {
            ReaderSearchDirection.ALL -> {
                for (ch in chapters) {
                    if (matches.size >= maxResults || isCancelled()) break
                    for (blk in ch.blocks) {
                        if (matches.size >= maxResults || isCancelled()) break
                        scanBlock(ch, blk, isAhead = ch.chapterIndex >= currentChapterIndex)
                    }
                }
            }
            ReaderSearchDirection.AHEAD -> {
                for (ch in chapters) {
                    if (matches.size >= maxResults || isCancelled()) break
                    if (ch.chapterIndex < currentChapterIndex) continue
                    for (blk in ch.blocks) {
                        if (matches.size >= maxResults || isCancelled()) break
                        if (ch.chapterIndex == currentChapterIndex && blk.blockIndex < currentBlockIndex) continue
                        scanBlock(ch, blk, isAhead = true)
                    }
                }
            }
            ReaderSearchDirection.BACKWARDS -> {
                for (i in chapters.indices.reversed()) {
                    if (matches.size >= maxResults || isCancelled()) break
                    val ch = chapters[i]
                    if (ch.chapterIndex > currentChapterIndex) continue
                    for (j in ch.blocks.indices.reversed()) {
                        if (matches.size >= maxResults || isCancelled()) break
                        val blk = ch.blocks[j]
                        if (ch.chapterIndex == currentChapterIndex && blk.blockIndex > currentBlockIndex) continue
                        scanBlock(ch, blk, isAhead = false)
                    }
                }
            }
        }

        return if (isCancelled()) emptyList() else matches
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

    private fun normalizeForSearch(input: String): String {
        var needsCopy = false
        for (i in input.indices) {
            val c = input[i]
            if (c == '\u2019' || c == '\u2018' || c == '\u02BC' || c == '\u201B' || c == '\u2032' ||
                c == '\u201C' || c == '\u201D' || c == '\u201E' || c == '\u201F' || c == '\u2033' ||
                c == '\u00A0' || c == '\u2009' || c == '\u202F' || c == '\u3000'
            ) {
                needsCopy = true
                break
            }
        }
        if (!needsCopy) return input
        val sb = StringBuilder(input.length)
        for (i in input.indices) {
            val c = input[i]
            sb.append(
                when (c) {
                    '\u2019', '\u2018', '\u02BC', '\u201B', '\u2032' -> '\''
                    '\u201C', '\u201D', '\u201E', '\u201F', '\u2033' -> '"'
                    '\u00A0', '\u2009', '\u202F', '\u3000' -> ' '
                    else -> c
                }
            )
        }
        return sb.toString()
    }
}
