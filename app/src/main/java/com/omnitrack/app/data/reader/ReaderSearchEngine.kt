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
    val isAhead: Boolean,
    val matchOccurrenceInChapter: Int = 0,
    val charStartInChapter: Int = 0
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
        maxResults: Int = 50_000,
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

        val matches = ArrayList<ReaderSearchMatch>(minOf(maxResults, 256))

        fun scanBlockInto(
            ch: SearchableChapter,
            blk: SearchableChapterBlock,
            isAhead: Boolean,
            out: MutableList<ReaderSearchMatch>,
            occurrenceStart: Int,
            emitLimit: Int
        ): Int {
            var occ = occurrenceStart
            val text = blk.text
            if (text.length < cleanQuery.length || isCancelled()) return occ
            val normalizedText = blk.normalized(::normalizeForSearch)

            if (regex != null) {
                for (m in regex.findAll(normalizedText)) {
                    if (isCancelled()) break
                    if (out.size < emitLimit) {
                        out.add(
                            buildMatch(
                                chapter = ch,
                                block = blk,
                                start = m.range.first,
                                end = m.range.last + 1,
                                totalChapters = totalChapters,
                                isAhead = isAhead,
                                occurrenceInChapter = occ,
                                charStartInChapter = m.range.first
                            )
                        )
                    }
                    occ++
                    if (out.size >= emitLimit) break
                }
            } else {
                var fromIdx = 0
                while (fromIdx <= normalizedText.length - cleanQuery.length && !isCancelled()) {
                    val found = normalizedText.indexOf(cleanQuery, startIndex = fromIdx, ignoreCase = !caseSensitive)
                    if (found < 0) break
                    if (out.size < emitLimit) {
                        out.add(
                            buildMatch(
                                chapter = ch,
                                block = blk,
                                start = found,
                                end = found + cleanQuery.length,
                                totalChapters = totalChapters,
                                isAhead = isAhead,
                                occurrenceInChapter = occ,
                                charStartInChapter = found
                            )
                        )
                    }
                    occ++
                    if (out.size >= emitLimit) break
                    fromIdx = found + cleanQuery.length.coerceAtLeast(1)
                }
            }
            return occ
        }

        when (direction) {
            ReaderSearchDirection.ALL -> {
                for (ch in chapters) {
                    if (matches.size >= maxResults || isCancelled()) break
                    var chOcc = 0
                    for (blk in ch.blocks) {
                        if (matches.size >= maxResults || isCancelled()) break
                        chOcc = scanBlockInto(ch, blk, isAhead = ch.chapterIndex >= currentChapterIndex, out = matches, occurrenceStart = chOcc, emitLimit = maxResults)
                    }
                }
            }
            ReaderSearchDirection.AHEAD -> {
                for (ch in chapters) {
                    if (matches.size >= maxResults || isCancelled()) break
                    if (ch.chapterIndex < currentChapterIndex) continue
                    var chOcc = 0
                    for (blk in ch.blocks) {
                        if (matches.size >= maxResults || isCancelled()) break
                        if (ch.chapterIndex == currentChapterIndex && blk.blockIndex < currentBlockIndex) {
                            // Count skipped occurrences so matchOccurrenceInChapter stays 0-based for the full chapter
                            val skipped = ArrayList<ReaderSearchMatch>(4)
                            chOcc = scanBlockInto(ch, blk, isAhead = false, out = skipped, occurrenceStart = chOcc, emitLimit = Int.MAX_VALUE)
                            continue
                        }
                        chOcc = scanBlockInto(ch, blk, isAhead = true, out = matches, occurrenceStart = chOcc, emitLimit = maxResults)
                    }
                }
            }
            ReaderSearchDirection.BACKWARDS -> {
                for (i in chapters.indices.reversed()) {
                    if (matches.size >= maxResults || isCancelled()) break
                    val ch = chapters[i]
                    if (ch.chapterIndex > currentChapterIndex) continue
                    val chapterMatches = ArrayList<ReaderSearchMatch>()
                    var chOcc = 0
                    for (blk in ch.blocks) {
                        if (isCancelled()) break
                        if (ch.chapterIndex == currentChapterIndex && blk.blockIndex > currentBlockIndex) continue
                        chOcc = scanBlockInto(ch, blk, isAhead = false, out = chapterMatches, occurrenceStart = chOcc, emitLimit = maxResults)
                    }
                    for (k in chapterMatches.indices.reversed()) {
                        if (matches.size >= maxResults) break
                        matches.add(chapterMatches[k])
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
        isAhead: Boolean,
        occurrenceInChapter: Int,
        charStartInChapter: Int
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
            isAhead = isAhead,
            matchOccurrenceInChapter = occurrenceInChapter,
            charStartInChapter = charStartInChapter
        )
    }

    internal fun normalizeForSearch(input: String): String {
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
