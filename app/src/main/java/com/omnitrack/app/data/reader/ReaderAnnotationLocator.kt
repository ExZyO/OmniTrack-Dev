package com.omnitrack.app.data.reader

data class LocatedAnnotation(
    val blockIndex: Int,
    val startOffset: Int,
    val endOffset: Int
)

/**
 * Pure JVM-testable locator for reconciling imported bookmarks/highlights against parsed
 * chapter blocks, and matching local EPUB filenames against imported backup book lists.
 */
object ReaderAnnotationLocator {

    private val MULTI_SPACE_REGEX = Regex("""\s+""")
    private val PAGE_PREFIX_REGEX = Regex("""^\s*\(\s*\d+\s*/\s*\d+\s*\)\s*""")
    private val TRAILING_ELLIPSIS_REGEX = Regex("""(?:\.\.\.|…)+$""")
    private val CHAPTER_HEADER_PREFIX_REGEX = Regex(
        """^(?:chapter|ch\.?|prologue|epilogue|part|volume|vol\.?)\s*[^.?!\n]{0,80}(?:\s{2,}|\t|\n)""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Cleans imported bookmark/highlight text (stripping `(page/total)` prefixes, object
     * replacement characters `\uFFFC`, chapter header prefixes, trailing ellipses, and
     * splitting multi-paragraph snippets) into prioritized search probes.
     */
    fun cleanBookmarkOrHighlightProbes(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        var cleaned = raw
            .replace("\uFFFC", " ")
            .replace("\uFEFF", " ")
            .replace('\u00A0', ' ')
            .trim()
        cleaned = PAGE_PREFIX_REGEX.replace(cleaned, "").trim()
        val afterChapterHeader = CHAPTER_HEADER_PREFIX_REGEX.replace(cleaned, "").trim()

        val candidates = LinkedHashSet<String>()

        fun addSegments(text: String) {
            if (text.isBlank()) return
            val lines = text.split('\n', '\r')
                .map { normalizeWhitespace(TRAILING_ELLIPSIS_REGEX.replace(it.trim(), "").trim()) }
                .filter { it.length >= 3 }
            if (lines.size > 1) {
                lines.forEach { line ->
                    candidates.add(line)
                    if (line.length > 64) candidates.add(line.take(64).trim())
                    if (line.length > 36) candidates.add(line.take(36).trim())
                }
            }
            val joined = normalizeWhitespace(TRAILING_ELLIPSIS_REGEX.replace(text, "").trim())
            if (joined.length >= 3) {
                candidates.add(joined)
                if (joined.length > 64) candidates.add(joined.take(64).trim())
                if (joined.length > 36) candidates.add(joined.take(36).trim())
                if (joined.length > 20) candidates.add(joined.take(20).trim())
                // Also try the tail of the snippet in case a chapter title remained glued to the front
                if (joined.length > 48) {
                    val tail = joined.takeLast(44).trim()
                    if (tail.length >= 16) candidates.add(tail)
                }
            }
        }

        if (afterChapterHeader.isNotBlank() && afterChapterHeader != cleaned) {
            addSegments(afterChapterHeader)
        }
        addSegments(cleaned)
        // Fallback: check double-space separation after a heading before collapsing whitespace
        val doubleSpaceIdx = cleaned.indexOf("  ")
        if (doubleSpaceIdx in 4..100) {
            val afterGap = cleaned.substring(doubleSpaceIdx).trim()
            if (afterGap.length >= 8) addSegments(afterGap)
        }

        return candidates.filter { it.length >= 3 }
    }

    fun locateInBlocks(blocks: List<EpubBlock>, targetText: String): LocatedAnnotation? {
        val probes = cleanBookmarkOrHighlightProbes(targetText)
        if (probes.isEmpty()) return null

        for (probe in probes) {
            val probeLower = probe.lowercase()
            blocks.forEachIndexed { idx, block ->
                val rawText = when (block) {
                    is EpubBlock.Paragraph -> block.text
                    is EpubBlock.Heading -> block.text
                    else -> null
                } ?: return@forEachIndexed

                val directIdx = rawText.indexOf(probe, ignoreCase = true)
                if (directIdx >= 0) {
                    val end = (directIdx + probe.length).coerceAtMost(rawText.length)
                    return LocatedAnnotation(idx, directIdx, end)
                }

                // Normalized whitespace match mapped back to real string bounds
                val normText = normalizeWhitespace(rawText)
                val normIdx = normText.lowercase().indexOf(probeLower)
                if (normIdx >= 0) {
                    val mapped = mapNormalizedRangeToRaw(rawText, normIdx, normIdx + probe.length)
                    return LocatedAnnotation(idx, mapped.first, mapped.second)
                }
            }
        }
        return null
    }

    /**
     * Precomputes normalized alphanumeric stems once so filtering hundreds of local files
     * against hundreds of backup keys runs in O(1) per file instead of O(N*M).
     */
    fun buildBackupStemSet(backupKeys: Set<String>): Set<String> {
        if (backupKeys.isEmpty()) return emptySet()
        val stems = HashSet<String>(backupKeys.size * 2)
        for (key in backupKeys) {
            val stem = ReaderBackupLineParsers.normalizeAlphanumericStem(key)
            if (stem.isNotBlank()) stems.add(stem)
        }
        return stems
    }

    fun matchesBackupSets(
        fileName: String,
        exactBackupKeys: Set<String>,
        backupStemSet: Set<String>
    ): Boolean {
        if (exactBackupKeys.isEmpty()) return false
        val exact = ReaderBackupLineParsers.normalizeFileNameKey(fileName)
        if (exact in exactBackupKeys) return true
        if (backupStemSet.isEmpty()) return false
        val stem = ReaderBackupLineParsers.normalizeAlphanumericStem(fileName)
        return stem.isNotBlank() && stem in backupStemSet
    }

    fun matchesAnyBackupBookKey(fileName: String, backupKeys: Set<String>): Boolean {
        if (backupKeys.isEmpty()) return false
        return matchesBackupSets(fileName, backupKeys, buildBackupStemSet(backupKeys))
    }

    /**
     * Finds all case-insensitive word-boundary occurrences of [term] in [text] for
     * "Highlight this word everywhere in this book" notes, with zero regex allocation.
     */
    fun findBookWideHighlightRanges(text: String, term: String): List<IntRange> {
        val needle = term.trim()
        if (needle.length < 2 || text.length < needle.length) return emptyList()
        val results = ArrayList<IntRange>()
        var searchFrom = 0
        val needleStartsWithWord = needle.first().isLetterOrDigit()
        val needleEndsWithWord = needle.last().isLetterOrDigit()

        while (searchFrom <= text.length - needle.length) {
            val idx = text.indexOf(needle, startIndex = searchFrom, ignoreCase = true)
            if (idx < 0) break
            val endExclusive = idx + needle.length
            val leftOk = !needleStartsWithWord || idx == 0 || !text[idx - 1].isLetterOrDigit()
            val rightOk = !needleEndsWithWord || endExclusive >= text.length || !text[endExclusive].isLetterOrDigit()
            if (leftOk && rightOk) {
                results.add(idx until endExclusive)
            }
            searchFrom = endExclusive
        }
        return results
    }

    private fun normalizeWhitespace(raw: String): String {
        return MULTI_SPACE_REGEX.replace(raw.replace('\u00A0', ' ').trim(), " ")
    }

    private fun mapNormalizedRangeToRaw(raw: String, normStart: Int, normEnd: Int): Pair<Int, Int> {
        var rawStart = 0
        var rawEnd = raw.length
        var normCursor = 0
        var inSpace = true
        var foundStart = false

        for (i in raw.indices) {
            val ch = raw[i]
            val isWs = ch.isWhitespace() || ch == '\u00A0'
            if (isWs) {
                if (!inSpace && normCursor > 0) {
                    if (!foundStart && normCursor == normStart) {
                        rawStart = i
                        foundStart = true
                    }
                    normCursor++
                    if (normCursor >= normEnd) {
                        rawEnd = i
                        break
                    }
                }
                inSpace = true
            } else {
                if (!foundStart && normCursor >= normStart) {
                    rawStart = i
                    foundStart = true
                }
                normCursor++
                inSpace = false
                if (normCursor >= normEnd) {
                    rawEnd = i + 1
                    break
                }
            }
        }
        return rawStart.coerceIn(0, raw.length) to rawEnd.coerceIn(rawStart.coerceIn(0, raw.length), raw.length)
    }
}
