package com.omnitrack.app.data.reader

import com.omnitrack.app.data.db.entity.ReaderHighlightEntity

data class LocatedAnnotation(
    val blockIndex: Int,
    val startOffset: Int,
    val endOffset: Int
)

data class ResolvedHighlightSpan(
    val highlight: ReaderHighlightEntity,
    val startBlockIndex: Int,
    val startOffset: Int,
    val endBlockIndex: Int,
    val endOffset: Int,
    val fullText: String,
    val perBlockRanges: Map<Int, IntRange>
)

data class ChapterHighlightIndex(
    val spanById: Map<Long, ResolvedHighlightSpan>,
    val projectedByBlock: Map<Int, List<Pair<ReaderHighlightEntity, IntRange>>>,
    val blockHighlightsByBlock: Map<Int, List<ReaderHighlightEntity>>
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
        """^(?:chapter|ch\.?|prologue|epilogue|part|volume|vol\.?)\s*[^\n]{0,100}?(?:\s{2,}|\t|\n)""",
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

    fun normalizeForProbeMatch(input: String): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        var lastSpace = false
        for (c in input) {
            val mapped = when (c) {
                '\u2019', '\u2018', '\u02BC', '\u201B', '\u2032' -> '\''
                '\u201C', '\u201D', '\u201E', '\u201F', '\u2033' -> '"'
                '\u00A0', '\u2009', '\u202F', '\u3000', '\uFEFF', '\uFFFC' -> ' '
                else -> c
            }
            if (mapped.isWhitespace()) {
                if (!lastSpace && sb.isNotEmpty()) {
                    sb.append(' ')
                    lastSpace = true
                }
            } else {
                sb.append(mapped)
                lastSpace = false
            }
        }
        return sb.toString().trim()
    }

    fun locateInBlocks(
        blocks: List<EpubBlock>,
        targetText: String,
        moonPosHint: Int? = null,
        compiledReplaceRules: List<CompiledReplaceRule> = emptyList()
    ): LocatedAnnotation? {
        val probes = cleanBookmarkOrHighlightProbes(targetText)
        if (probes.isEmpty()) return null
        val wantPos = moonPosHint?.takeIf { it > 0 }

        for (probe in probes) {
            val probeLower = probe.lowercase()
            val probeSmartLower = normalizeForProbeMatch(probe).lowercase()
            val preferWholeWord = wantPos != null || (!probe.contains('\n') && probe.length <= 48)
            var bestLoc: LocatedAnnotation? = null
            var bestWhole = false
            var bestDist = Int.MAX_VALUE
            var cumChars = 0

            for (idx in blocks.indices) {
                val rawText = blockPlainText(blocks[idx], compiledReplaceRules)
                    ?.takeIf { it.isNotBlank() }
                if (rawText == null) continue

                val ranges = findAllRangesInBlockText(rawText, probe).ifEmpty {
                    if (probeSmartLower.length >= 3) {
                        findAllSmartNormalizedRangesInRaw(rawText, probeSmartLower)
                    } else emptyList()
                }.ifEmpty {
                    val normText = normalizeWhitespace(rawText)
                    val normIdx = normText.lowercase().indexOf(probeLower)
                    if (normIdx >= 0) {
                        val mapped = mapNormalizedRangeToRaw(rawText, normIdx, normIdx + probe.length)
                        if (mapped.second > mapped.first) listOf(mapped.first until mapped.second) else emptyList()
                    } else emptyList()
                }

                for (r in ranges) {
                    val s = r.first.coerceIn(0, rawText.length)
                    val e = (r.last + 1).coerceIn(s, rawText.length)
                    if (e <= s) continue
                    val whole = isWholeWordAt(rawText, s, e)
                    if (!preferWholeWord && wantPos == null) {
                        return LocatedAnnotation(idx, s, e)
                    }
                    if (wantPos == null) {
                        if (whole) return LocatedAnnotation(idx, s, e)
                        if (bestLoc == null) bestLoc = LocatedAnnotation(idx, s, e)
                    } else {
                        val dist = kotlin.math.abs((cumChars + s) - wantPos)
                        val better = bestLoc == null ||
                            (whole && !bestWhole) ||
                            (whole == bestWhole && dist < bestDist)
                        if (better) {
                            bestLoc = LocatedAnnotation(idx, s, e)
                            bestWhole = whole
                            bestDist = dist
                        }
                    }
                }
                cumChars += rawText.length + 1
            }
            if (bestLoc != null) return bestLoc
        }
        return null
    }

    /**
     * Finds all matching raw character ranges in [text] for [query], preserving 1:1 indices
     * while normalizing curly quotes/apostrophes and non-breaking spaces.
     */
    fun findSearchMatchesInText(
        text: String,
        query: String,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false
    ): List<IntRange> {
        val cleanQuery = ReaderSearchEngine.normalizeForSearch(query.trim())
        if (cleanQuery.isEmpty() || text.length < cleanQuery.length) return emptyList()
        val normText = ReaderSearchEngine.normalizeForSearch(text)
        val results = ArrayList<IntRange>()
        if (wholeWord) {
            val escaped = Regex.escape(cleanQuery)
            val opts = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            val regex = Regex("""(?<![\p{L}\p{N}_])$escaped(?![\p{L}\p{N}_])""", opts)
            for (m in regex.findAll(normText)) {
                results.add(m.range.first..(m.range.last))
            }
        } else {
            var from = 0
            while (from <= normText.length - cleanQuery.length) {
                val hit = normText.indexOf(cleanQuery, startIndex = from, ignoreCase = !caseSensitive)
                if (hit < 0) break
                results.add(hit until (hit + cleanQuery.length))
                from = hit + cleanQuery.length.coerceAtLeast(1)
            }
        }
        return results
    }

    /**
     * Locates the exact [targetOccurrenceInChapter]-th occurrence of [query] across [blocks],
     * falling back to [snippetFallback] or the first match if HTML whitespace slightly shifted counts.
     */
    fun locateSearchOccurrenceInBlocks(
        blocks: List<EpubBlock>,
        query: String,
        targetOccurrenceInChapter: Int,
        snippetFallback: String = "",
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false
    ): LocatedAnnotation? {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty() || blocks.isEmpty()) return null
        val wantIdx = targetOccurrenceInChapter.coerceAtLeast(0)
        var seen = 0
        var firstHit: LocatedAnnotation? = null
        var lastHit: LocatedAnnotation? = null
        blocks.forEachIndexed { blkIdx, block ->
            val rawText = when (block) {
                is EpubBlock.Paragraph -> block.text
                is EpubBlock.Heading -> block.text
                is EpubBlock.StyledBox -> block.combinedPlainText().takeIf { it.isNotBlank() }
                else -> null
            } ?: return@forEachIndexed
            val hits = findSearchMatchesInText(rawText, cleanQuery, caseSensitive, wholeWord)
            for (r in hits) {
                val loc = LocatedAnnotation(blkIdx, r.first, (r.last + 1).coerceAtMost(rawText.length))
                if (firstHit == null) firstHit = loc
                lastHit = loc
                if (seen == wantIdx) return loc
                seen++
            }
        }
        if (snippetFallback.isNotBlank()) {
            locateInBlocks(blocks, snippetFallback)?.let { return it }
        }
        return lastHit ?: firstHit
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

    /**
     * Projects a single- or multi-paragraph highlight onto [targetBlockIndex], returning
     * clamped local character ranges within that block's raw text.
     * Works for both OmniTrack multi-paragraph selections (`\n\n`) and imported Moon+
     * multi-paragraph highlights (`\n`).
     */
    fun projectHighlightRangesForBlockText(
        targetBlockText: String,
        targetBlockIndex: Int,
        startBlockIndex: Int,
        startOffset: Int,
        endOffset: Int,
        selectedText: String
    ): List<IntRange> {
        if (targetBlockText.isEmpty()) return emptyList()
        if (!selectedText.contains('\n')) {
            if (targetBlockIndex != startBlockIndex) return emptyList()
            val s = startOffset.coerceIn(0, targetBlockText.length)
            val e = endOffset.coerceIn(s, targetBlockText.length)
            return if (e > s) listOf(s until e) else emptyList()
        }
        // Single block containing internal line breaks (<br> / StyledBox): check exact block match first!
        if (targetBlockIndex == startBlockIndex && targetBlockText.contains('\n')) {
            val s = startOffset.coerceIn(0, targetBlockText.length)
            val e = endOffset.coerceIn(s, targetBlockText.length)
            val trimmedSel = selectedText.trim()
            if (e > s && trimmedSel.isNotEmpty()) {
                val slice = targetBlockText.substring(s, e)
                if (slice.equals(trimmedSel, ignoreCase = true) ||
                    normalizeForProbeMatch(slice).equals(normalizeForProbeMatch(trimmedSel), ignoreCase = true)
                ) {
                    return listOf(s until e)
                }
            }
            val directWhole = targetBlockText.indexOf(trimmedSel, startIndex = 0, ignoreCase = true)
            if (directWhole >= 0) {
                return listOf(directWhole until (directWhole + trimmedSel.length).coerceAtMost(targetBlockText.length))
            }
        }
        val segments = selectedText.split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (segments.isEmpty()) return emptyList()
        val relIdx = targetBlockIndex - startBlockIndex
        if (relIdx < 0 || relIdx >= segments.size) return emptyList()
        val seg = segments[relIdx]
        return when (relIdx) {
            0 -> {
                val s = startOffset.coerceIn(0, targetBlockText.length)
                val direct = targetBlockText.indexOf(seg, startIndex = s, ignoreCase = true)
                if (direct >= 0) {
                    listOf(direct until (direct + seg.length).coerceAtMost(targetBlockText.length))
                } else {
                    val end = targetBlockText.length
                    if (end > s) listOf(s until end) else emptyList()
                }
            }
            segments.lastIndex -> {
                val direct = findRangeInBlockText(targetBlockText, seg, 0)
                if (direct != null) listOf(direct) else emptyList()
            }
            else -> {
                val direct = findRangeInBlockText(targetBlockText, seg, 0)
                if (direct != null) listOf(direct) else emptyList()
            }
        }
    }

    fun projectHighlightForBlock(
        blocks: List<EpubBlock>,
        targetBlockIndex: Int,
        highlight: com.omnitrack.app.data.db.entity.ReaderHighlightEntity
    ): List<IntRange> {
        val rawText = when (val b = blocks.getOrNull(targetBlockIndex)) {
            is EpubBlock.Paragraph -> b.text
            is EpubBlock.Heading -> b.text
            is EpubBlock.StyledBox -> b.combinedPlainText()
            else -> return emptyList()
        }
        return projectHighlightRangesForBlockText(
            targetBlockText = rawText,
            targetBlockIndex = targetBlockIndex,
            startBlockIndex = highlight.blockIndex,
            startOffset = highlight.startOffset,
            endOffset = highlight.endOffset,
            selectedText = highlight.selectedText
        )
    }

    fun blockPlainText(
        block: EpubBlock,
        compiledReplaceRules: List<CompiledReplaceRule> = emptyList()
    ): String? = when (block) {
        is EpubBlock.Paragraph -> ReaderTextReplacer.applyToParagraph(block, compiledReplaceRules).text
        is EpubBlock.Heading -> ReaderTextReplacer.apply(block.text, compiledReplaceRules)
        is EpubBlock.StyledBox -> block.combinedPlainText(compiledReplaceRules)
        else -> null
    }

    private val MOON_POS_REGEX = Regex("""\"moonPos\"\s*:\s*(\d+)""")

    fun extractMoonPosHint(locatorJson: String?): Int? {
        val raw = locatorJson?.takeIf { it.isNotBlank() } ?: return null
        return MOON_POS_REGEX.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
    }

    private fun isWholeWordAt(text: String, start: Int, endExclusive: Int): Boolean {
        if (start < 0 || endExclusive > text.length || endExclusive <= start) return false
        val firstChar = text[start]
        val lastChar = text[endExclusive - 1]
        val leftOk = !firstChar.isLetterOrDigit() || start == 0 || !text[start - 1].isLetterOrDigit()
        val rightOk = !lastChar.isLetterOrDigit() || endExclusive >= text.length || !text[endExclusive].isLetterOrDigit()
        return leftOk && rightOk
    }

    private fun findAllRangesInBlockText(rawText: String, needle: String): List<IntRange> {
        val cleanNeedle = needle.trim()
        if (cleanNeedle.isEmpty() || rawText.isEmpty()) return emptyList()
        val hits = ArrayList<IntRange>(4)
        var from = 0
        while (from <= rawText.length - cleanNeedle.length) {
            val idx = rawText.indexOf(cleanNeedle, startIndex = from, ignoreCase = true)
            if (idx < 0) break
            val endExcl = (idx + cleanNeedle.length).coerceAtMost(rawText.length)
            if (endExcl > idx) hits.add(idx until endExcl)
            from = idx + 1
        }
        if (hits.isNotEmpty()) return hits
        val smartNeedle = normalizeForProbeMatch(cleanNeedle).lowercase()
        if (smartNeedle.length >= 2) {
            val smartHits = findAllSmartNormalizedRangesInRaw(rawText, smartNeedle)
            if (smartHits.isNotEmpty()) return smartHits
        }
        findRangeInBlockText(rawText, cleanNeedle, 0)?.let { hits.add(it) }
        return hits
    }

    private fun findRangeInBlockText(rawText: String, needle: String, startHint: Int = 0): IntRange? {
        val cleanNeedle = needle.trim()
        if (cleanNeedle.isEmpty() || rawText.isEmpty()) return null
        val safeHint = startHint.coerceIn(0, rawText.length)
        if (safeHint > 0) {
            var from = safeHint
            var firstSubFromHint: IntRange? = null
            while (from <= rawText.length - cleanNeedle.length) {
                val hit = rawText.indexOf(cleanNeedle, startIndex = from, ignoreCase = true)
                if (hit < 0) break
                val endExcl = (hit + cleanNeedle.length).coerceAtMost(rawText.length)
                val r = hit until endExcl
                if (isWholeWordAt(rawText, hit, endExcl)) return r
                if (firstSubFromHint == null) firstSubFromHint = r
                from = hit + 1
            }
            if (firstSubFromHint != null) return firstSubFromHint
        }
        // Prefer exact whole-word match before substring match (prevents "Jester" matching inside "Jesters")
        var from = 0
        var firstSubstring: IntRange? = null
        while (from <= rawText.length - cleanNeedle.length) {
            val idx = rawText.indexOf(cleanNeedle, startIndex = from, ignoreCase = true)
            if (idx < 0) break
            val endExcl = (idx + cleanNeedle.length).coerceAtMost(rawText.length)
            val range = idx until endExcl
            if (isWholeWordAt(rawText, idx, endExcl)) return range
            if (firstSubstring == null) firstSubstring = range
            from = idx + 1
        }
        if (firstSubstring != null) return firstSubstring
        val normNeedle = normalizeWhitespace(cleanNeedle).lowercase()
        val normText = normalizeWhitespace(rawText)
        if (normNeedle.length >= 2) {
            val normIdx = normText.lowercase().indexOf(normNeedle)
            if (normIdx >= 0) {
                val mapped = mapNormalizedRangeToRaw(rawText, normIdx, normIdx + normNeedle.length)
                if (mapped.second > mapped.first) return mapped.first until mapped.second
            }
            val smartNeedle = normalizeForProbeMatch(cleanNeedle).lowercase()
            if (smartNeedle.length >= 2) {
                val smartMapped = findSmartNormalizedRangeInRaw(rawText, smartNeedle)
                if (smartMapped != null) return smartMapped
            }
            // Fuzzy head+tail anchor for long highlights across minor EPUB typo/spacing revisions
            // (e.g. "thank me" vs "thankme" or "ounce of" vs "ounceof" in updated webnovel EPUBs).
            if (smartNeedle.length >= 24) {
                val fuzzyMapped = findFuzzyHeadTailRangeInRaw(rawText, smartNeedle)
                if (fuzzyMapped != null) return fuzzyMapped
            }
        }
        return null
    }

    private fun findFuzzyHeadTailRangeInRaw(rawText: String, smartNeedleLower: String): IntRange? {
        val headLen = minOf(26, smartNeedleLower.length / 2).coerceAtLeast(10)
        val tailLen = minOf(26, smartNeedleLower.length / 2).coerceAtLeast(10)
        val headProbe = smartNeedleLower.take(headLen).trim()
        val tailProbe = smartNeedleLower.takeLast(tailLen).trim()
        if (headProbe.length < 8) return null
        val headRanges = findAllSmartNormalizedRangesInRaw(rawText, headProbe)
        if (headRanges.isEmpty()) return null
        val minExpectedLen = (smartNeedleLower.length * 0.65f).toInt().coerceAtLeast(headProbe.length)
        val maxExpectedLen = (smartNeedleLower.length * 1.40f).toInt() + 48
        if (tailProbe.length >= 8) {
            for (headRange in headRanges) {
                val start = headRange.first
                val tailSearchStart = (headRange.last + 1).coerceAtMost(rawText.length)
                val maxWindowEnd = (start + maxExpectedLen).coerceAtMost(rawText.length)
                if (maxWindowEnd > tailSearchStart + 4) {
                    val sub = rawText.substring(tailSearchStart, maxWindowEnd)
                    val tailHits = findAllSmartNormalizedRangesInRaw(sub, tailProbe)
                    val bestTail = tailHits.minByOrNull { tr ->
                        val spanLen = (tailSearchStart + tr.last + 1) - start
                        kotlin.math.abs(spanLen - smartNeedleLower.length)
                    }
                    if (bestTail != null) {
                        val end = (tailSearchStart + bestTail.last + 1).coerceIn(start + 1, rawText.length)
                        if (end - start >= minExpectedLen) {
                            return start until end
                        }
                    }
                }
            }
        }
        // Fallback when tail didn't match (e.g. edited ending): snap approxEnd to a word boundary
        // instead of cutting blindly into the middle of a word.
        val firstHead = headRanges.firstOrNull { isWholeWordAt(rawText, it.first, it.last + 1) } ?: headRanges.first()
        val start = firstHead.first
        var approxEnd = (start + smartNeedleLower.length).coerceIn(start + 1, rawText.length)
        while (approxEnd < rawText.length && rawText[approxEnd].isLetterOrDigit() && approxEnd - start < maxExpectedLen) {
            approxEnd++
        }
        return start until approxEnd
    }

    /**
     * Maps every occurrence of `smartNeedleLower` inside `normalizeForProbeMatch(rawText)` back
     * to its exact character range in `rawText`, preserving all repeated occurrences in a block
     * so `moonPosHint` and whole-word disambiguation always see every candidate.
     */
    private fun findAllSmartNormalizedRangesInRaw(rawText: String, smartNeedleLower: String): List<IntRange> {
        if (rawText.isEmpty() || smartNeedleLower.isEmpty()) return emptyList()
        val sb = StringBuilder(rawText.length)
        val rawIdxMap = IntArray(rawText.length)
        var lastSpace = false
        for (i in rawText.indices) {
            val c = rawText[i]
            val mapped = when (c) {
                '\u2019', '\u2018', '\u02BC', '\u201B', '\u2032' -> '\''
                '\u201C', '\u201D', '\u201E', '\u201F', '\u2033' -> '"'
                '\u00A0', '\u2009', '\u202F', '\u3000', '\uFEFF', '\uFFFC' -> ' '
                else -> c
            }
            if (mapped.isWhitespace()) {
                if (!lastSpace && sb.isNotEmpty()) {
                    rawIdxMap[sb.length] = i
                    sb.append(' ')
                    lastSpace = true
                }
            } else {
                rawIdxMap[sb.length] = i
                sb.append(mapped.lowercaseChar())
                lastSpace = false
            }
        }
        val normStr = sb.toString().trimEnd()
        if (normStr.length < smartNeedleLower.length) return emptyList()
        val out = ArrayList<IntRange>(4)
        var from = 0
        while (from <= normStr.length - smartNeedleLower.length) {
            val idx = normStr.indexOf(smartNeedleLower, startIndex = from)
            if (idx < 0) break
            val endNorm = (idx + smartNeedleLower.length - 1).coerceAtMost(normStr.length - 1)
            val rawStart = rawIdxMap[idx].coerceIn(0, rawText.length - 1)
            val rawEnd = (rawIdxMap[endNorm] + 1).coerceIn(rawStart + 1, rawText.length)
            if (rawEnd > rawStart) out.add(rawStart until rawEnd)
            from = idx + 1
        }
        return out
    }

    private fun findSmartNormalizedRangeInRaw(rawText: String, smartNeedleLower: String): IntRange? {
        val all = findAllSmartNormalizedRangesInRaw(rawText, smartNeedleLower)
        if (all.isEmpty()) return null
        return all.firstOrNull { isWholeWordAt(rawText, it.first, it.last + 1) } ?: all.first()
    }

    /**
     * Resolves a single- or multi-paragraph highlight/note to exact block and character bounds.
     * Skips intervening non-text blocks (illustrations, dividers, tables) for multi-paragraph highlights
     * so selecting a highlight or note always captures the exact full span.
     */
    fun resolveHighlightSpan(
        blocks: List<EpubBlock>,
        highlight: ReaderHighlightEntity,
        compiledReplaceRules: List<CompiledReplaceRule> = emptyList()
    ): ResolvedHighlightSpan? {
        if (blocks.isEmpty()) return null
        val startBlkHint = highlight.blockIndex.coerceIn(0, blocks.lastIndex)
        val trimmedSelected = highlight.selectedText.trim()

        // ALWAYS check whether the saved block itself contains the full highlight text first —
        // even when `selectedText` contains `\n` (from `<br>` inside a single paragraph or
        // multi-line StyledBox). Require an exact (non-fuzzy) match inside a block that actually
        // contains `\n` so true multi-paragraph highlights never collapse onto block 0 via head-only fuzzy fallback.
        val singleBlockText = blockPlainText(blocks[startBlkHint], compiledReplaceRules)
        if (!singleBlockText.isNullOrEmpty() && trimmedSelected.contains('\n') && singleBlockText.contains('\n')) {
            val replacedFull = if (compiledReplaceRules.isNotEmpty()) {
                ReaderTextReplacer.apply(trimmedSelected, compiledReplaceRules).trim()
            } else ""
            val sRaw = highlight.startOffset.coerceIn(0, singleBlockText.length)
            val eRaw = highlight.endOffset.coerceIn(sRaw, singleBlockText.length)
            val rawSlice = if (eRaw > sRaw) singleBlockText.substring(sRaw, eRaw) else ""
            val exactInSingleBlock = eRaw > sRaw && (
                rawSlice.equals(trimmedSelected, ignoreCase = true) ||
                    (replacedFull.isNotEmpty() && rawSlice.equals(replacedFull, ignoreCase = true)) ||
                    normalizeForProbeMatch(rawSlice).equals(normalizeForProbeMatch(trimmedSelected), ignoreCase = true)
                )
            if (exactInSingleBlock) {
                return ResolvedHighlightSpan(
                    highlight = highlight,
                    startBlockIndex = startBlkHint,
                    startOffset = sRaw,
                    endBlockIndex = startBlkHint,
                    endOffset = eRaw,
                    fullText = rawSlice,
                    perBlockRanges = mapOf(startBlkHint to (sRaw until eRaw))
                )
            }
            val directIdx = singleBlockText.indexOf(trimmedSelected, startIndex = 0, ignoreCase = true)
                .takeIf { it >= 0 }
                ?: replacedFull.takeIf { it.isNotEmpty() && !it.equals(trimmedSelected, ignoreCase = true) }
                    ?.let { singleBlockText.indexOf(it, startIndex = 0, ignoreCase = true).takeIf { i -> i >= 0 } }
            if (directIdx != null) {
                val matchLen = if (singleBlockText.regionMatches(directIdx, trimmedSelected, 0, trimmedSelected.length, ignoreCase = true)) {
                    trimmedSelected.length
                } else {
                    replacedFull.length
                }
                val fe = (directIdx + matchLen).coerceIn(directIdx, singleBlockText.length)
                if (fe > directIdx) {
                    return ResolvedHighlightSpan(
                        highlight = highlight,
                        startBlockIndex = startBlkHint,
                        startOffset = directIdx,
                        endBlockIndex = startBlkHint,
                        endOffset = fe,
                        fullText = singleBlockText.substring(directIdx, fe),
                        perBlockRanges = mapOf(startBlkHint to (directIdx until fe))
                    )
                }
            }
        }

        if (!trimmedSelected.contains('\n')) {
            val needle = trimmedSelected
            val replacedNeedle = if (needle.isNotEmpty() && compiledReplaceRules.isNotEmpty()) {
                ReaderTextReplacer.apply(needle, compiledReplaceRules).trim()
            } else ""
            val moonPosHint = extractMoonPosHint(highlight.locatorJson)

            // Fast exact match at saved block/offsets when already anchored in OmniTrack
            val hintText = blockPlainText(blocks[startBlkHint], compiledReplaceRules)
            if (!hintText.isNullOrEmpty()) {
                val sRaw = highlight.startOffset.coerceIn(0, hintText.length)
                val eRaw = highlight.endOffset.coerceIn(sRaw, hintText.length)
                val rawSlice = if (eRaw > sRaw) hintText.substring(sRaw, eRaw) else ""
                val rawMatches = eRaw > sRaw && (
                    needle.isEmpty() ||
                        rawSlice.equals(needle, ignoreCase = true) ||
                        (replacedNeedle.isNotEmpty() && rawSlice.equals(replacedNeedle, ignoreCase = true)) ||
                        normalizeForProbeMatch(rawSlice).equals(normalizeForProbeMatch(needle), ignoreCase = true)
                    )
                if (rawMatches) {
                    return ResolvedHighlightSpan(
                        highlight = highlight,
                        startBlockIndex = startBlkHint,
                        startOffset = sRaw,
                        endBlockIndex = startBlkHint,
                        endOffset = eRaw,
                        fullText = hintText.substring(sRaw, eRaw),
                        perBlockRanges = mapOf(startBlkHint to (sRaw until eRaw))
                    )
                }
            }

            // Imported highlight with Moon+ chapter offset hint: pick the whole-word match closest to moonPosHint!
            if (moonPosHint != null && needle.isNotEmpty()) {
                var bestBlk = -1
                var bestRange: IntRange? = null
                var bestWholeWord = false
                var bestDist = Int.MAX_VALUE
                var cumChars = 0
                for (blockIndex in blocks.indices) {
                    val blockText = blockPlainText(blocks[blockIndex], compiledReplaceRules)
                    if (blockText.isNullOrEmpty()) continue
                    val ranges = findAllRangesInBlockText(blockText, needle).ifEmpty {
                        if (replacedNeedle.isNotEmpty() && !replacedNeedle.equals(needle, ignoreCase = true)) {
                            findAllRangesInBlockText(blockText, replacedNeedle)
                        } else emptyList()
                    }
                    for (r in ranges) {
                        val s = r.first.coerceIn(0, blockText.length)
                        val e = (r.last + 1).coerceIn(s, blockText.length)
                        if (e <= s) continue
                        val whole = isWholeWordAt(blockText, s, e)
                        val dist = kotlin.math.abs((cumChars + s) - moonPosHint)
                        val better = bestRange == null ||
                            (whole && !bestWholeWord) ||
                            (whole == bestWholeWord && dist < bestDist)
                        if (better) {
                            bestBlk = blockIndex
                            bestRange = s until e
                            bestWholeWord = whole
                            bestDist = dist
                        }
                    }
                    cumChars += blockText.length + 1
                }
                if (bestBlk >= 0 && bestRange != null) {
                    val blockText = blockPlainText(blocks[bestBlk], compiledReplaceRules).orEmpty()
                    val s = bestRange.first.coerceIn(0, blockText.length)
                    val e = (bestRange.last + 1).coerceIn(s, blockText.length)
                    if (e > s) {
                        return ResolvedHighlightSpan(
                            highlight = highlight,
                            startBlockIndex = bestBlk,
                            startOffset = s,
                            endBlockIndex = bestBlk,
                            endOffset = e,
                            fullText = blockText.substring(s, e),
                            perBlockRanges = mapOf(bestBlk to (s until e))
                        )
                    }
                }
            }

            val blockOrder = sequenceOf(startBlkHint) + (blocks.indices.asSequence().filter { it != startBlkHint })
            var firstSubstringFallback: ResolvedHighlightSpan? = null
            for (blockIndex in blockOrder) {
                val blockText = blockPlainText(blocks[blockIndex], compiledReplaceRules) ?: continue
                if (blockText.isEmpty()) continue
                val sRaw = if (blockIndex == startBlkHint) highlight.startOffset.coerceIn(0, blockText.length) else 0
                val eRaw = if (blockIndex == startBlkHint) highlight.endOffset.coerceIn(sRaw, blockText.length) else 0
                val resolvedRange = when {
                    needle.isNotEmpty() -> findRangeInBlockText(blockText, needle, sRaw)
                        ?: replacedNeedle.takeIf { it.isNotEmpty() && !it.equals(needle, ignoreCase = true) }
                            ?.let { findRangeInBlockText(blockText, it, sRaw) }
                    blockIndex == startBlkHint && eRaw > sRaw -> sRaw until eRaw
                    else -> null
                } ?: continue
                val s = resolvedRange.first.coerceIn(0, blockText.length)
                val e = (resolvedRange.last + 1).coerceIn(s, blockText.length)
                if (e <= s) continue
                val candidate = ResolvedHighlightSpan(
                    highlight = highlight,
                    startBlockIndex = blockIndex,
                    startOffset = s,
                    endBlockIndex = blockIndex,
                    endOffset = e,
                    fullText = blockText.substring(s, e),
                    perBlockRanges = mapOf(blockIndex to (s until e))
                )
                if (needle.isEmpty() || isWholeWordAt(blockText, s, e)) {
                    return candidate
                }
                if (firstSubstringFallback == null) {
                    firstSubstringFallback = candidate
                }
            }
            return firstSubstringFallback
        }

        val segments = highlight.selectedText.split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null

        val perBlock = LinkedHashMap<Int, IntRange>(segments.size)
        val joinedParts = ArrayList<String>(segments.size)
        var cursorBlk = startBlkHint
        var segIdx = 0
        while (cursorBlk <= blocks.lastIndex && segIdx < segments.size) {
            val blockText = blockPlainText(blocks[cursorBlk], compiledReplaceRules)
            if (blockText.isNullOrBlank()) {
                cursorBlk++
                continue
            }
            val seg = segments[segIdx]
            val replacedSeg = if (compiledReplaceRules.isNotEmpty()) {
                ReaderTextReplacer.apply(seg, compiledReplaceRules).trim()
            } else ""
            val startHint = if (segIdx == 0) highlight.startOffset.coerceIn(0, blockText.length) else 0
            val firstRange = findRangeInBlockText(blockText, seg, startHint)
                ?: replacedSeg.takeIf { it.isNotEmpty() && !it.equals(seg, ignoreCase = true) }
                    ?.let { findRangeInBlockText(blockText, it, startHint) }
            if (firstRange == null) {
                if (segIdx == 0) {
                    cursorBlk++
                    continue
                }
                if (segIdx < segments.lastIndex) {
                    perBlock[cursorBlk] = 0 until blockText.length
                    joinedParts.add(blockText)
                    segIdx++
                    cursorBlk++
                    continue
                }
                // Never blindly highlight an unmatched final block (prevents next-paragraph bleed).
                break
            }
            val blockStart = firstRange.first.coerceIn(0, blockText.length)
            var blockEnd = (firstRange.last + 1).coerceIn(blockStart, blockText.length)
            segIdx++

            // Consume any subsequent newline-separated lines that live inside this SAME block
            // (e.g. `<br>` line breaks or multi-line StyledBox lines within one EpubBlock)
            // instead of jumping to the next paragraph and dropping or bleeding them!
            while (segIdx < segments.size && blockEnd < blockText.length) {
                val nextSeg = segments[segIdx]
                val nextReplaced = if (compiledReplaceRules.isNotEmpty()) {
                    ReaderTextReplacer.apply(nextSeg, compiledReplaceRules).trim()
                } else ""
                val nextRange = findRangeInBlockText(blockText, nextSeg, blockEnd)
                    ?: nextReplaced.takeIf { it.isNotEmpty() && !it.equals(nextSeg, ignoreCase = true) }
                        ?.let { findRangeInBlockText(blockText, it, blockEnd) }
                if (nextRange != null && nextRange.first >= blockEnd) {
                    blockEnd = (nextRange.last + 1).coerceIn(blockEnd, blockText.length)
                    segIdx++
                } else {
                    break
                }
            }

            if (blockEnd > blockStart) {
                perBlock[cursorBlk] = blockStart until blockEnd
                joinedParts.add(blockText.substring(blockStart, blockEnd))
            }
            cursorBlk++
        }
        if (perBlock.isEmpty()) return null
        val firstEntry = perBlock.entries.first()
        val lastEntry = perBlock.entries.last()
        return ResolvedHighlightSpan(
            highlight = highlight,
            startBlockIndex = firstEntry.key,
            startOffset = firstEntry.value.first,
            endBlockIndex = lastEntry.key,
            endOffset = (lastEntry.value.last + 1),
            fullText = joinedParts.joinToString("\n\n"),
            perBlockRanges = perBlock
        )
    }

    /**
     * Precomputes exact resolved spans and O(1) per-block lookup maps once per chapter/highlight update
     * so `LazyColumn` items avoid scanning and filtering all chapter highlights on every scroll/TTS tick.
     */
    fun buildChapterHighlightIndex(
        blocks: List<EpubBlock>,
        chapterHighlights: List<ReaderHighlightEntity>,
        compiledReplaceRules: List<CompiledReplaceRule> = emptyList()
    ): ChapterHighlightIndex {
        if (blocks.isEmpty() || chapterHighlights.isEmpty()) {
            return ChapterHighlightIndex(emptyMap(), emptyMap(), emptyMap())
        }
        val spanById = HashMap<Long, ResolvedHighlightSpan>(chapterHighlights.size)
        val projected = HashMap<Int, MutableList<Pair<ReaderHighlightEntity, IntRange>>>()
        val byBlock = HashMap<Int, MutableList<ReaderHighlightEntity>>()
        for (hl in chapterHighlights) {
            val span = resolveHighlightSpan(blocks, hl, compiledReplaceRules)
            if (span == null) continue
            if (hl.id > 0L) spanById[hl.id] = span
            for ((blkIdx, range) in span.perBlockRanges) {
                projected.getOrPut(blkIdx) { ArrayList(2) }.add(hl to range)
                byBlock.getOrPut(blkIdx) { ArrayList(2) }.add(hl)
            }
        }
        return ChapterHighlightIndex(spanById, projected, byBlock)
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
