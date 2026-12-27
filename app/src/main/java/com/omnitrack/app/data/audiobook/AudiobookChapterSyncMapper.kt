package com.omnitrack.app.data.audiobook

import com.omnitrack.app.data.reader.EpubChapterMeta

/**
 * Smart chapter-aware alignment between an EPUB's spine ([EpubChapterMeta]) and an audiobook's
 * chapters ([AudiobookChapter]).
 *
 * Solves the real-world mismatch where EPUBs include extra non-chapter files (front matter,
 * epigraphs, maps, Dramatis Personae, "BOOK ONE / PART TWO" dividers, glossaries) that audiobooks
 * fold into adjacent tracks or omit completely:
 * 1. Non-chapter dividers/front-matter pages NEVER yank the audiobook forward or backward
 *    (unless the audiobook itself explicitly has a track with that matching title).
 * 2. When the audiobook has real descriptive chapter titles (e.g., "Prologue", "Chapter 1: ..."),
 *    matches directly by normalized title / chapter number.
 * 3. Otherwise aligns strictly across real story chapters (ignoring Part/Book dividers & front
 *    matter) while remaining 100% compatible with Omnibus `-chapterSyncOffset` start anchors.
 */
object AudiobookChapterSyncMapper {

    private val NON_CHAPTER_EXACT_OR_PREFIX = setOf(
        "cover",
        "title",
        "title page",
        "half title",
        "copyright",
        "copyright page",
        "about the author",
        "about author",
        "acclaim",
        "praise",
        "table of contents",
        "contents",
        "dedication",
        "acknowledgements",
        "acknowledgments",
        "preface",
        "foreword",
        "dramatis personae",
        "cast of characters",
        "characters",
        "map",
        "maps",
        "epigraph",
        "epigraphs",
        "glossary",
        "appendix",
        "appendices",
        "afterword",
        "preview",
        "excerpt",
        "also by",
        "colophon",
        "illustration",
        "illustrations",
        "frontispiece",
        "others",
        "blank"
    )

    private val PART_DIVIDER_REGEX = Regex(
        """^(?:book|part|act|volume|vol\.?|section)\s+(?:\d+|[ivxlcdm]+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty)\b""",
        RegexOption.IGNORE_CASE
    )

    private val GENERIC_AUDIO_TRACK_REGEX = Regex(
        """^(?:chapter|chap\.?|ch\.?|track|part|section|file|cd|disc|disk|audio|segment)?\s*0*(\d+)$""",
        RegexOption.IGNORE_CASE
    )

    private val EXPLICIT_CHAPTER_REGEX = Regex(
        """\b(?:chapter|chap\.?|ch\.?)\s+([a-z0-9-]+(?:\s+[a-z]+)?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val INTERLUDE_REGEX = Regex(
        """\binterlude(?:\s+([a-z0-9-]+))?\b""",
        RegexOption.IGNORE_CASE
    )

    private val WORD_NUMBERS: Map<String, Int> = mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
        "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
        "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15,
        "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90
    )

    /**
     * Returns `true` when [meta] is a front-matter page, back-matter page, epigraph, map,
     * character list, or Part/Book/Act divider rather than a real narrative chapter.
     */
    fun isDividerOrFrontMatter(meta: EpubChapterMeta): Boolean {
        val norm = normalizeTitle(meta.title)
        if (norm.contains("prologue") || norm.contains("epilogue")) return false
        if (extractChapterNumber(meta.title) != null || meta.detectedChapterNumber != null) {
            // Guard against filenames like "chapter01.html" whose title is actually "BOOK ONE"
            if (!PART_DIVIDER_REGEX.containsMatchIn(norm)) return false
        }
        if (PART_DIVIDER_REGEX.containsMatchIn(norm) && !norm.contains("chapter")) return true
        if (NON_CHAPTER_EXACT_OR_PREFIX.any { kw -> norm == kw || norm.startsWith("$kw ") || norm.startsWith("$kw:") }) {
            return true
        }
        val hrefLower = meta.href.substringAfterLast('/').lowercase()
        if (hrefLower.contains("part") && !hrefLower.contains("chapter")) return true
        if (hrefLower.contains("epigraph") || hrefLower.contains("copyright") ||
            hrefLower.contains("titlepage") || hrefLower.contains("dedication") ||
            hrefLower.contains("acknowledg") || hrefLower.contains("dramatis") ||
            hrefLower.contains("glossary") || hrefLower.contains("toc")
        ) {
            return true
        }
        return !meta.isStoryChapter
    }

    /**
     * Resolves which audiobook chapter index should play when the reader moves to [readerChapterIndex].
     *
     * Returns `null` when the reader landed on a non-chapter divider / front-matter page that has
     * no matching track in the audiobook, telling the player to keep playing untouched instead of
     * accidentally jumping ahead or back!
     */
    fun resolveAudioChapterForReader(
        readerChapterIndex: Int,
        epubChapters: List<EpubChapterMeta>,
        audioChapters: List<AudiobookChapter>,
        chapterSyncOffset: Int
    ): Int? {
        if (audioChapters.isEmpty()) return null
        if (epubChapters.isEmpty()) {
            return AudiobookTimeMath.readerToAudioChapter(readerChapterIndex, chapterSyncOffset, audioChapters.size)
        }
        val meta = epubChapters.getOrNull(readerChapterIndex)
            ?: return AudiobookTimeMath.readerToAudioChapter(readerChapterIndex, chapterSyncOffset, audioChapters.size)

        val audioHasDescriptiveTitles = hasDescriptiveAudioTitles(audioChapters)
        val directMatch = findDirectAudioMatch(meta, audioChapters, allowGenericChapterNumbers = audioHasDescriptiveTitles)
        if (directMatch != null && chapterSyncOffset == 0) {
            return directMatch
        }

        val isDivider = isDividerOrFrontMatter(meta)
        if (isDivider) {
            // Only jump on a divider if the audiobook literally has a track with that exact title
            return findExactTitleAudioMatch(meta.title, audioChapters)
        }

        val storyIndices = buildStoryChapterIndices(epubChapters)
        if (storyIndices.isEmpty()) {
            return AudiobookTimeMath.readerToAudioChapter(readerChapterIndex, chapterSyncOffset, audioChapters.size)
        }
        val storyPos = storyIndices.indexOf(readerChapterIndex)
        if (storyPos < 0) return null

        val anchorStoryPos = anchorStoryPositionForOffset(chapterSyncOffset, storyIndices)
        return (storyPos - anchorStoryPos).coerceIn(0, audioChapters.lastIndex)
    }

    /**
     * Inverse mapping: resolves which EPUB chapter index corresponds to [audioChapterIndex] when
     * the audiobook advances (Follow Audio / Two-Way sync), landing cleanly on real story chapters
     * instead of stopping on Part/Book dividers.
     */
    fun resolveReaderChapterForAudio(
        audioChapterIndex: Int,
        epubChapters: List<EpubChapterMeta>,
        audioChapters: List<AudiobookChapter>,
        chapterSyncOffset: Int
    ): Int {
        if (epubChapters.isEmpty()) {
            return AudiobookTimeMath.audioToReaderChapter(audioChapterIndex, chapterSyncOffset, epubChapters.size)
        }
        val audioCh = audioChapters.getOrNull(audioChapterIndex)
        if (audioCh != null && chapterSyncOffset == 0 && hasDescriptiveAudioTitles(audioChapters)) {
            val direct = findDirectReaderMatch(audioCh, epubChapters)
            if (direct != null) return direct
        }
        val storyIndices = buildStoryChapterIndices(epubChapters)
        if (storyIndices.isEmpty()) {
            return AudiobookTimeMath.audioToReaderChapter(audioChapterIndex, chapterSyncOffset, epubChapters.size)
        }
        val anchorStoryPos = anchorStoryPositionForOffset(chapterSyncOffset, storyIndices)
        val targetStoryPos = (audioChapterIndex + anchorStoryPos).coerceIn(0, storyIndices.lastIndex)
        return storyIndices[targetStoryPos]
    }

    /**
     * Computes a `chapterSyncOffset` for "Match to Current Book Chapter" that aligns the current
     * [readerChapterIndex] (or the upcoming story chapter if sitting on a pre-chapter epigraph/divider)
     * cleanly to [audioChapterIndex].
     */
    fun computeAlignedOffset(
        readerChapterIndex: Int,
        audioChapterIndex: Int,
        epubChapters: List<EpubChapterMeta>
    ): Int {
        if (epubChapters.isEmpty()) {
            return AudiobookOmnibusMatcher.computeSyncOffsetForCurrentChapter(readerChapterIndex, audioChapterIndex)
        }
        val storyIndices = buildStoryChapterIndices(epubChapters)
        if (storyIndices.isEmpty()) {
            return AudiobookOmnibusMatcher.computeSyncOffsetForCurrentChapter(readerChapterIndex, audioChapterIndex)
        }
        val storyPos = storyIndices.indexOfFirst { it >= readerChapterIndex }
            .takeIf { it >= 0 } ?: storyIndices.lastIndex
        val anchorStoryPos = storyPos - audioChapterIndex
        return if (anchorStoryPos >= 0) {
            (-storyIndices[anchorStoryPos.coerceAtMost(storyIndices.lastIndex)]).coerceIn(-5000, 5000)
        } else {
            // Positive offset means the audiobook has extra leading tracks (e.g., Opening Credits)
            (-anchorStoryPos).coerceIn(-5000, 5000)
        }
    }

    internal fun buildStoryChapterIndices(epubChapters: List<EpubChapterMeta>): List<Int> =
        epubChapters.filter { !isDividerOrFrontMatter(it) }.map { it.index }

    private fun anchorStoryPositionForOffset(chapterSyncOffset: Int, storyIndices: List<Int>): Int {
        val startReaderIdx = -chapterSyncOffset
        return if (startReaderIdx < 0) {
            // Positive chapterSyncOffset (e.g. +1 for Opening Credits before Story #0)
            startReaderIdx
        } else {
            storyIndices.indexOfFirst { it >= startReaderIdx }
                .takeIf { it >= 0 } ?: storyIndices.lastIndex
        }
    }

    /**
     * Returns `false` when the audiobook's chapter list is just generic sequential numbering
     * ("Chapter 1", "Chapter 2", ... or "Track 1", "Track 2", ...) with no Prologue/Credits/subtitles.
     */
    internal fun hasDescriptiveAudioTitles(audioChapters: List<AudiobookChapter>): Boolean {
        if (audioChapters.size <= 1) return false
        val allGenericSequential = audioChapters.withIndex().all { (idx, ch) ->
            val m = GENERIC_AUDIO_TRACK_REGEX.matchEntire(ch.title.trim())
            val num = m?.groupValues?.getOrNull(1)?.toIntOrNull()
            num != null && (num == idx + 1 || num == idx)
        }
        return !allGenericSequential
    }

    private fun findExactTitleAudioMatch(readerTitle: String, audioChapters: List<AudiobookChapter>): Int? {
        val normReader = normalizeTitle(readerTitle)
        if (normReader.length < 3) return null
        return audioChapters.firstOrNull { ch ->
            val normAudio = normalizeTitle(ch.title)
            normAudio.isNotBlank() && normAudio == normReader
        }?.index
    }

    private fun findDirectAudioMatch(
        meta: EpubChapterMeta,
        audioChapters: List<AudiobookChapter>,
        allowGenericChapterNumbers: Boolean
    ): Int? {
        val key = semanticChapterKey(meta.title) ?: return null
        if (!allowGenericChapterNumbers && key.startsWith("chapter:")) return null
        return audioChapters.firstOrNull { ch -> semanticChapterKey(ch.title) == key }?.index
    }

    private fun findDirectReaderMatch(
        audioCh: AudiobookChapter,
        epubChapters: List<EpubChapterMeta>
    ): Int? {
        val key = semanticChapterKey(audioCh.title) ?: return null
        return epubChapters.firstOrNull { meta ->
            !isDividerOrFrontMatter(meta) && semanticChapterKey(meta.title) == key
        }?.index
    }

    internal fun semanticChapterKey(title: String): String? {
        val norm = normalizeTitle(title)
        if (norm.isBlank()) return null
        if (norm == "prologue" || norm.startsWith("prologue ")) return "prologue"
        if (norm == "epilogue" || norm.startsWith("epilogue ")) return "epilogue"
        val chNum = extractChapterNumber(title)
        if (chNum != null) return "chapter:$chNum"
        val interlude = INTERLUDE_REGEX.find(norm)
        if (interlude != null) {
            val n = interlude.groupValues.getOrNull(1)?.let(::parseFlexibleNumber)
            return if (n != null) "interlude:$n" else "interlude"
        }
        return null
    }

    internal fun extractChapterNumber(title: String): Int? {
        val m = EXPLICIT_CHAPTER_REGEX.find(title) ?: return null
        val token = m.groupValues.getOrNull(1)?.trim().orEmpty()
        return parseFlexibleNumber(token)
    }

    internal fun parseFlexibleNumber(raw: String): Int? {
        val cleaned = raw.lowercase().replace('-', ' ').trim()
        if (cleaned.isBlank()) return null
        cleaned.toIntOrNull()?.let { return it }
        val tokens = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null
        // Pure first-token numeric (e.g. "1 the" from "Chapter 1 The Old Stones")
        tokens[0].toIntOrNull()?.let { return it }
        // English words (e.g. "one", "twenty four")
        WORD_NUMBERS[tokens[0]]?.let { first ->
            val second = tokens.getOrNull(1)?.let { WORD_NUMBERS[it] }
            return if (second != null && first >= 20 && second in 1..9) first + second else first
        }
        // Roman numeral (I..XL)
        return parseRoman(tokens[0])
    }

    private fun parseRoman(token: String): Int? {
        if (token.isBlank() || !token.all { it in "ivxlcdm" }) return null
        val values = mapOf('i' to 1, 'v' to 5, 'x' to 10, 'l' to 50, 'c' to 100, 'd' to 500, 'm' to 1000)
        var total = 0
        var prev = 0
        for (c in token.reversed()) {
            val v = values[c] ?: return null
            if (v < prev) total -= v else {
                total += v
                prev = v
            }
        }
        return total.takeIf { it in 1..200 }
    }

    private fun normalizeTitle(raw: String): String =
        raw.lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s:]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
}
