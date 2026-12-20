package com.omnitrack.app.data.reader

import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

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
    @Volatile
    private var cachedNormalized: String? = null

    @Transient
    @Volatile
    private var cachedNormalizedLower: String? = null

    @Transient
    @Volatile
    private var cachedProbeNormalizedLower: String? = null

    fun normalized(normalizer: (String) -> String): String {
        val existing = cachedNormalized
        if (existing != null) return existing
        val computed = normalizer(text)
        cachedNormalized = computed
        return computed
    }

    fun normalizedLower(normalizer: (String) -> String): String {
        val existing = cachedNormalizedLower
        if (existing != null) return existing
        val computed = normalized(normalizer).lowercase(Locale.ROOT)
        cachedNormalizedLower = computed
        return computed
    }

    fun probeNormalizedLower(): String {
        val existing = cachedProbeNormalizedLower
        if (existing != null) return existing
        val computed = ReaderAnnotationLocator.normalizeForProbeMatch(text).lowercase(Locale.ROOT)
        cachedProbeNormalizedLower = computed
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
        candidateChapterIndices: Set<Int>? = null,
        isCancelled: () -> Boolean = { false }
    ): List<ReaderSearchMatch> {
        val cleanQuery = normalizeForSearch(query.trim())
        if (cleanQuery.isEmpty() || chapters.isEmpty() || isCancelled()) return emptyList()
        if (candidateChapterIndices != null && candidateChapterIndices.isEmpty()) return emptyList()

        val cleanQueryLower = if (caseSensitive) cleanQuery else cleanQuery.lowercase(Locale.ROOT)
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

            if (regex != null) {
                val normalizedText = blk.normalized(::normalizeForSearch)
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
                // Case-sensitive ART SIMD indexOf fast path (10–30x faster than ignoreCase = true)
                val haystack = if (caseSensitive) {
                    blk.normalized(::normalizeForSearch)
                } else {
                    blk.normalizedLower(::normalizeForSearch)
                }
                val needle = if (caseSensitive) cleanQuery else cleanQueryLower
                var fromIdx = 0
                val step = needle.length.coerceAtLeast(1)
                while (fromIdx <= haystack.length - needle.length && !isCancelled()) {
                    val found = haystack.indexOf(needle, startIndex = fromIdx)
                    if (found < 0) break
                    if (out.size < emitLimit) {
                        out.add(
                            buildMatch(
                                chapter = ch,
                                block = blk,
                                start = found,
                                end = found + needle.length,
                                totalChapters = totalChapters,
                                isAhead = isAhead,
                                occurrenceInChapter = occ,
                                charStartInChapter = found
                            )
                        )
                    }
                    occ++
                    if (out.size >= emitLimit) break
                    fromIdx = found + step
                }
            }
            return occ
        }

        when (direction) {
            ReaderSearchDirection.ALL -> {
                for (ch in chapters) {
                    if (matches.size >= maxResults || isCancelled()) break
                    if (candidateChapterIndices != null && ch.chapterIndex !in candidateChapterIndices) continue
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
                    if (candidateChapterIndices != null && ch.chapterIndex !in candidateChapterIndices) continue
                    var chOcc = 0
                    for (blk in ch.blocks) {
                        if (matches.size >= maxResults || isCancelled()) break
                        if (ch.chapterIndex == currentChapterIndex && blk.blockIndex < currentBlockIndex) {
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
                    if (candidateChapterIndices != null && ch.chapterIndex !in candidateChapterIndices) continue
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

    /**
     * Parallelized search across CPU cores preserving exact reading order and occurrence counts.
     */
    suspend fun searchFast(
        chapters: List<SearchableChapter>,
        query: String,
        currentChapterIndex: Int,
        currentBlockIndex: Int,
        direction: ReaderSearchDirection,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false,
        maxResults: Int = 50_000,
        candidateChapterIndices: Set<Int>? = null,
        isCancelled: () -> Boolean = { false }
    ): List<ReaderSearchMatch> {
        val eligibleCount = if (candidateChapterIndices != null) candidateChapterIndices.size else chapters.size
        if (eligibleCount < 60 || direction != ReaderSearchDirection.ALL || isCancelled()) {
            return search(
                chapters = chapters,
                query = query,
                currentChapterIndex = currentChapterIndex,
                currentBlockIndex = currentBlockIndex,
                direction = direction,
                caseSensitive = caseSensitive,
                wholeWord = wholeWord,
                maxResults = maxResults,
                candidateChapterIndices = candidateChapterIndices,
                isCancelled = isCancelled
            )
        }
        val filtered = if (candidateChapterIndices != null) {
            chapters.filter { it.chapterIndex in candidateChapterIndices }
        } else chapters
        val totalChapters = chapters.size.coerceAtLeast(1)
        val workers = minOf(4, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
        val chunkSize = (filtered.size + workers - 1) / workers
        val chunks = filtered.chunked(chunkSize)
        return coroutineScope {
            val partials = chunks.map { chunk ->
                async(Dispatchers.Default) {
                    val res = search(
                        chapters = chunk,
                        query = query,
                        currentChapterIndex = currentChapterIndex,
                        currentBlockIndex = currentBlockIndex,
                        direction = ReaderSearchDirection.ALL,
                        caseSensitive = caseSensitive,
                        wholeWord = wholeWord,
                        maxResults = maxResults,
                        isCancelled = isCancelled
                    )
                    // Fix progressPercent against full book chapter count (not chunk size)
                    res.map { m ->
                        val pct = (((m.chapterIndex + 0.5f) / totalChapters.toFloat()) * 100f).coerceIn(0f, 100f)
                        if (m.progressPercent == pct) m else m.copy(progressPercent = pct)
                    }
                }
            }.awaitAll()
            if (isCancelled()) return@coroutineScope emptyList()
            val merged = ArrayList<ReaderSearchMatch>(minOf(maxResults, partials.sumOf { it.size }))
            for (part in partials) {
                val room = maxResults - merged.size
                if (room <= 0) break
                if (part.size <= room) merged.addAll(part) else merged.addAll(part.subList(0, room))
            }
            merged
        }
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
