package com.omnitrack.app.data.reader

import android.content.ContentUris
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.db.entity.ReaderPendingPositionEntity
import com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity
import com.omnitrack.app.data.db.entity.ReaderSessionEntity
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.util.AppLogger
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

data class BackupScanSummary(
    val fileName: String,
    val totalBooksInBackup: Int,
    val matchedBooksInLibrary: Int,
    val bookmarksCount: Int,
    val highlightsCount: Int,
    val sessionBooksCount: Int,
    val positionsCount: Int,
    val replaceRulesCount: Int,
    val ttsFiltersCount: Int,
    val noteImageRefsCount: Int = 0
)

data class BackupImportOptions(
    val importBookmarks: Boolean = true,
    val importHighlights: Boolean = true,
    val importSessions: Boolean = true,
    val importPositions: Boolean = true,
    val onlyUpdateIfFurtherAhead: Boolean = true,
    val importReplaceRules: Boolean = true,
    val importTtsFilters: Boolean = true
)

data class BackupImportResult(
    val matchedBooksUpdated: Int,
    val pendingBooksSaved: Int,
    val bookmarksImported: Int,
    val highlightsImported: Int,
    val sessionsImported: Int,
    val positionsUpdated: Int,
    val replaceRulesImported: Int,
    val ttsFiltersImported: Int
)

data class ParsedDailyStatLine(
    val epochDay: Long,
    val durationSeconds: Int,
    val wordsRead: Int,
    val avgWpm: Int,
    val progressPercent: Float
)

data class ParsedPositionValue(
    val chapterIndex: Int,
    val charOffset: Int,
    val progressPercent: Float
)

/**
 * Pure parsing helpers for backup statistics & reading position formats (JVM unit-testable).
 */
object ReaderBackupLineParsers {

    private val DAILY_STAT_REGEX = Regex("""^\s*(\d+)\|(\d+)@(\d+)\s*#([\d.]+)%?\s*$""")
    private val FULL_POS_REGEX = Regex("""^\s*(\d+)@\d+#(\d+):([\d.]+)%?\s*$""")
    private val SIMPLE_POS_REGEX = Regex("""^\s*(\d+):([\d.]+)%?\s*$""")
    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}]+""")
    private val BRACKET_TAG_REGEX = Regex("""\s*[\[\(][^\]\)]*[\]\)]\s*""")

    private fun safeUrlDecode(input: String): String {
        var cur = input
        repeat(2) {
            if (!cur.contains('%')) return cur
            val next = runCatching { android.net.Uri.decode(cur) }.getOrNull() ?: return cur
            if (next == cur) return cur
            cur = next
        }
        return cur
    }

    fun parseDailyStatLine(line: String): ParsedDailyStatLine? {
        val m = DAILY_STAT_REGEX.matchEntire(line) ?: return null
        val epochDay = m.groupValues[1].toLongOrNull() ?: return null
        val durationMs = m.groupValues[2].toLongOrNull() ?: return null
        val words = m.groupValues[3].toIntOrNull() ?: 0
        val pct = m.groupValues[4].toFloatOrNull()?.coerceIn(0f, 100f) ?: 0f
        val sec = (durationMs / 1000L).toInt().coerceAtLeast(0)
        val wpm = if (sec >= 10 && words > 0) {
            ((words.toDouble() / sec.toDouble()) * 60.0).toInt().coerceIn(40, 1500)
        } else 0
        return ParsedDailyStatLine(
            epochDay = epochDay,
            durationSeconds = sec,
            wordsRead = words,
            avgWpm = wpm,
            progressPercent = pct
        )
    }

    fun parsePositionValue(raw: String): ParsedPositionValue? {
        FULL_POS_REGEX.matchEntire(raw)?.let { m ->
            return ParsedPositionValue(
                chapterIndex = (m.groupValues[1].toIntOrNull() ?: 0).coerceAtLeast(0),
                charOffset = (m.groupValues[2].toIntOrNull() ?: 0).coerceAtLeast(0),
                progressPercent = (m.groupValues[3].toFloatOrNull() ?: 0f).coerceIn(0f, 100f)
            )
        }
        SIMPLE_POS_REGEX.matchEntire(raw)?.let { m ->
            return ParsedPositionValue(
                chapterIndex = (m.groupValues[1].toIntOrNull() ?: 0).coerceAtLeast(0),
                charOffset = 0,
                progressPercent = (m.groupValues[2].toFloatOrNull() ?: 0f).coerceIn(0f, 100f)
            )
        }
        return null
    }

    fun normalizeFileNameKey(rawPathOrName: String): String {
        val decoded = safeUrlDecode(rawPathOrName)
        val afterSlash = decoded.replace('\\', '/').substringAfterLast('/').trim()
        val leaf = if (afterSlash.contains(':')) afterSlash.substringAfterLast(':').trim() else afterSlash
        val nfc = java.text.Normalizer.normalize(leaf, java.text.Normalizer.Form.NFC)
        return nfc
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .replace('\u2013', '-')
            .replace('\u2014', '-')
            .lowercase()
    }

    fun normalizeAlphanumericStem(rawPathOrName: String): String {
        val base = normalizeFileNameKey(rawPathOrName).substringBeforeLast('.')
        return NON_ALNUM_REGEX.replace(base, "")
    }

    fun normalizeBracketStrippedStem(rawPathOrName: String): String {
        val base = normalizeFileNameKey(rawPathOrName).substringBeforeLast('.')
        val stripped = BRACKET_TAG_REGEX.replace(base, " ")
        return NON_ALNUM_REGEX.replace(stripped, "")
    }

    private val BR_TAG_REGEX = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val IMG_TAG_REGEX = Regex("""<img\b[^>]*\bsrc\s*=\s*(?:["']([^"']+)["']|([^\s>]+))[^>]*>""", RegexOption.IGNORE_CASE)
    private val ANY_IMG_TAG_REGEX = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val MULTI_BLANK_LINES_REGEX = Regex("""\n{3,}""")

    /**
     * Extracts the first `<img src="...">` path from a note and returns `(cleanedNoteText, imageSrcOrNull)`.
     * Strips all `<img ...>` tags from the displayed note text and collapses excess blank lines.
     */
    fun extractNoteImageTag(rawNote: String): Pair<String, String?> {
        if (rawNote.isEmpty() || !rawNote.contains("<img", ignoreCase = true)) {
            return rawNote to null
        }
        val match = IMG_TAG_REGEX.find(rawNote)
        val rawSrc = match?.let { m ->
            m.groupValues[1].ifBlank { m.groupValues[2] }
        }?.trim()
            ?.replace("&amp;", "&")
            ?.replace("&#39;", "'")
            ?.replace("&apos;", "'")
            ?.replace("&quot;", "\"")
            ?.takeIf { it.isNotBlank() }
        val stripped = ANY_IMG_TAG_REGEX.replace(rawNote, "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        val cleaned = MULTI_BLANK_LINES_REGEX.replace(stripped, "\n\n").trim()
        return cleaned to rawSrc
    }

    /**
     * Normalizes Moon+ Reader multi-paragraph text (converting `<br>` / `<BR>` / `<br/>`
     * tags and CRLF sequences into clean `\n` line breaks without dropping paragraphs).
     */
    fun normalizeMoonMultilineText(raw: String): String {
        if (raw.isEmpty()) return ""
        return BR_TAG_REGEX.replace(raw, "\n")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
    }

    fun normalizeAuthorStrippedStem(rawPathOrName: String): String {
        val base = normalizeFileNameKey(rawPathOrName).substringBeforeLast('.')
        val noTail = base.substringBefore(" -- ").substringBefore(" - by ").trim()
        val stripped = BRACKET_TAG_REGEX.replace(noTail, " ")
        return NON_ALNUM_REGEX.replace(stripped, "")
    }

    private val ARTICLE_WORDS_REGEX = Regex("""\b(?:the|a|an)\b""", RegexOption.IGNORE_CASE)

    /**
     * Article-tolerant stem so e.g. `"Lord of the Mysteries.epub"` and `"Lord of Mysteries.epub"`
     * match cleanly without false positives on unrelated titles.
     */
    fun normalizeArticleStrippedStem(rawPathOrName: String): String {
        val base = normalizeFileNameKey(rawPathOrName).substringBeforeLast('.')
        val noTail = base.substringBefore(" -- ").trim()
        val stripped = BRACKET_TAG_REGEX.replace(noTail, " ")
        val noArticles = ARTICLE_WORDS_REGEX.replace(stripped, " ")
        return NON_ALNUM_REGEX.replace(noArticles, "")
    }

    /**
     * Extracts subtitle segment after `:` or ` - ` when present (e.g. `"Lord of Mysteries 2: Circle of Inevitability"`
     * -> `"circleofinevitability"`).
     */
    fun normalizeSubtitleStem(rawPathOrName: String): String {
        val base = normalizeFileNameKey(rawPathOrName).substringBeforeLast('.')
        val stripped = BRACKET_TAG_REGEX.replace(base, " ").trim()
        val sub = when {
            stripped.contains(": ") -> stripped.substringAfter(": ").trim()
            stripped.contains(" - ") -> stripped.substringAfter(" - ").trim()
            else -> ""
        }
        if (sub.length < 6) return ""
        return NON_ALNUM_REGEX.replace(ARTICLE_WORDS_REGEX.replace(sub, " "), "")
    }

    /** Normalized forms of a staged `pending://` key, computed once for batch matching. */
    data class PendingKeyForms(
        val exact: String,
        val stem: String,
        val bracketStrippedStem: String,
        val authorStrippedStem: String,
        val articleStrippedStem: String = "",
        val subtitleStem: String = ""
    )

    fun pendingKeyForms(pendingKey: String): PendingKeyForms = PendingKeyForms(
        exact = normalizeFileNameKey(pendingKey),
        stem = normalizeAlphanumericStem(pendingKey),
        bracketStrippedStem = normalizeBracketStrippedStem(pendingKey),
        authorStrippedStem = normalizeAuthorStrippedStem(pendingKey),
        articleStrippedStem = normalizeArticleStrippedStem(pendingKey),
        subtitleStem = normalizeSubtitleStem(pendingKey)
    )

    /**
     * How strongly a staged key identifies a book. [EXACT] means a normalized
     * filename/title form agrees outright. [PREFIX] is the weak subtitle/suffix
     * heuristic (one author-stripped stem is a prefix of the other): it must never
     * outrank an exact match on another book, and on its own it only claims when
     * no other scanned book matches the same staged key.
     */
    enum class PendingMatchStrength { NONE, PREFIX, EXACT }

    /**
     * Precomputed candidate keys for one book (file name, display title, media title).
     * A staged `pending://` key matches when any normalized form agrees, so import, restore,
     * scan and reader-open all share one definition of "same book".
     */
    class PendingKeyMatcher(candidates: List<String>) {
        private val rawCandidates = candidates.map { it.trim() }.filter { it.isNotBlank() }
        private val exactKeys = rawCandidates.mapTo(HashSet()) { normalizeFileNameKey(it) }
        private val stemKeys = rawCandidates.mapTo(HashSet()) { normalizeAlphanumericStem(it) }
            .filterTo(HashSet()) { it.length >= 2 }
        private val strippedKeys = rawCandidates.mapTo(HashSet()) { normalizeBracketStrippedStem(it) }
            .filterTo(HashSet()) { it.length >= 2 }
        private val authorKeys = rawCandidates.mapTo(HashSet()) { normalizeAuthorStrippedStem(it) }
            .filterTo(HashSet()) { it.length >= 2 }
        private val articleKeys = rawCandidates.mapTo(HashSet()) { normalizeArticleStrippedStem(it) }
            .filterTo(HashSet()) { it.length >= 4 }
        private val subtitleKeys = rawCandidates.mapTo(HashSet()) { normalizeSubtitleStem(it) }
            .filterTo(HashSet()) { it.length >= 6 }

        fun matches(pendingKey: String): Boolean =
            matchStrength(pendingKey) != PendingMatchStrength.NONE

        fun matches(forms: PendingKeyForms): Boolean =
            matchStrength(forms) != PendingMatchStrength.NONE

        fun matchStrength(pendingKey: String): PendingMatchStrength =
            if (pendingKey.isBlank()) PendingMatchStrength.NONE
            else matchStrength(pendingKeyForms(pendingKey))

        fun matchStrength(forms: PendingKeyForms): PendingMatchStrength {
            if (rawCandidates.isEmpty()) return PendingMatchStrength.NONE
            if (forms.exact in exactKeys) return PendingMatchStrength.EXACT
            if (forms.stem.length >= 2 && forms.stem in stemKeys) return PendingMatchStrength.EXACT
            if (forms.bracketStrippedStem.length >= 2 && forms.bracketStrippedStem in strippedKeys) {
                return PendingMatchStrength.EXACT
            }
            if (forms.authorStrippedStem.length >= 2 && forms.authorStrippedStem in authorKeys) {
                return PendingMatchStrength.EXACT
            }
            if (forms.articleStrippedStem.length >= 4 && forms.articleStrippedStem in articleKeys) {
                return PendingMatchStrength.EXACT
            }
            if (forms.subtitleStem.length >= 6 &&
                (forms.subtitleStem in articleKeys || forms.subtitleStem in subtitleKeys)
            ) {
                return PendingMatchStrength.EXACT
            }
            if (forms.articleStrippedStem.length >= 6 && forms.articleStrippedStem in subtitleKeys) {
                return PendingMatchStrength.EXACT
            }
            if (forms.authorStrippedStem.length >= 6) {
                val pendingDigits = forms.authorStrippedStem.filter { it.isDigit() }
                val prefixMatch = authorKeys.any { cand ->
                    cand.length >= 6 &&
                        cand.filter { it.isDigit() } == pendingDigits &&
                        (cand.startsWith(forms.authorStrippedStem) || forms.authorStrippedStem.startsWith(cand))
                }
                if (prefixMatch) return PendingMatchStrength.PREFIX
            }
            return PendingMatchStrength.NONE
        }
    }

    fun pendingKeyMatchesCandidates(pendingKey: String, candidates: List<String>): Boolean =
        PendingKeyMatcher(candidates).matches(pendingKey)

    fun pendingKeyMatchStrength(
        pendingKey: String,
        candidates: List<String>
    ): PendingMatchStrength = PendingKeyMatcher(candidates).matchStrength(pendingKey)

    /**
     * Index [items] by [keyOf], keeping only keys that map to exactly one distinct item.
     * Duplicate filenames/stems are deliberately dropped instead of last-wins, so annotations
     * stage as `pending://` (claimable by explicitly opening the right copy) rather than
     * silently attaching to an arbitrary duplicate.
     */
    fun <T> uniqueByKey(items: List<T>, keyOf: (T) -> String): Map<String, T> {
        val grouped = HashMap<String, MutableSet<T>>()
        for (item in items) {
            val key = keyOf(item)
            if (key.isBlank()) continue
            grouped.getOrPut(key) { LinkedHashSet() }.add(item)
        }
        val out = HashMap<String, T>()
        for ((key, values) in grouped) {
            if (values.size == 1) out[key] = values.first()
        }
        return out
    }
}

/**
 * Full .mrpro Reader Backup Importer using Android's native ZipFile and SQLiteDatabase.
 * Preserves bookmarks, highlights/notes (with colors & styles), daily reading history,
 * reading positions, global/per-book name replacement rules, and pronunciation filters.
 * Unmatched books are stored cleanly under pending://<normalizedFileName> and auto-attach
 * the moment those EPUBs are added to OmniTrack.
 */
object ReaderBackupImporter {

    private data class RawBackupPayload(
        val fileName: String,
        val distinctBookKeys: Set<String>,
        val primaryBookKeys: Set<String>,
        val bookTitlesByKey: Map<String, String>,
        val bookmarks: List<Pair<String, ReaderBookmarkEntity>>,
        val highlights: List<Pair<String, ReaderHighlightEntity>>,
        val sessions: List<Pair<String, ReaderSessionEntity>>,
        val positions: Map<String, ParsedPositionValue>,
        val replaceRules: List<ReaderReplaceRuleEntity>,
        val ttsFilters: List<ReaderReplaceRuleEntity>,
        val noteImageRefsCount: Int = 0
    )

    /**
     * Matches a Moon+ book key to a scanned local EPUB. Filename exact/stem/bracket/author
     * forms first, then the Moon+ book title against display/media titles (covers renamed
     * files like `RI.epub`). Every index keeps only unambiguous keys: duplicate copies stage
     * as `pending://` instead of attaching to an arbitrary duplicate.
     */
    private class LocalEpubMatcher(
        localEpubs: List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
        mediaTitleById: Map<Long, String>,
        private val bookTitlesByKey: Map<String, String>
    ) {
        private val parsers = ReaderBackupLineParsers

        private fun uniqueEpubBy(
            localEpubs: List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
            keysOf: (com.omnitrack.app.data.db.entity.LocalEpubFileEntity) -> List<String>
        ): Map<String, com.omnitrack.app.data.db.entity.LocalEpubFileEntity> {
            val grouped = HashMap<String, MutableSet<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>>()
            for (epub in localEpubs) {
                for (key in keysOf(epub)) {
                    if (key.isBlank()) continue
                    grouped.getOrPut(key) { LinkedHashSet() }.add(epub)
                }
            }
            val out = HashMap<String, com.omnitrack.app.data.db.entity.LocalEpubFileEntity>()
            for ((key, values) in grouped) {
                if (values.size == 1) out[key] = values.first()
            }
            return out
        }

        private val byExactFileName = uniqueEpubBy(localEpubs) {
            listOf(parsers.normalizeFileNameKey(it.fileName))
        }
        private val byStem = uniqueEpubBy(localEpubs) {
            listOf(parsers.normalizeAlphanumericStem(it.fileName).takeIf { stem -> stem.length >= 2 }.orEmpty())
        }
        private val byBracketStrippedStem = uniqueEpubBy(localEpubs) {
            listOf(parsers.normalizeBracketStrippedStem(it.fileName).takeIf { stem -> stem.length >= 2 }.orEmpty())
        }
        private val byAuthorStrippedStem = uniqueEpubBy(localEpubs) {
            listOf(parsers.normalizeAuthorStrippedStem(it.fileName).takeIf { stem -> stem.length >= 2 }.orEmpty())
        }
        private val byArticleStrippedStem = uniqueEpubBy(localEpubs) {
            listOf(parsers.normalizeArticleStrippedStem(it.fileName).takeIf { stem -> stem.length >= 4 }.orEmpty())
        }
        private val byTitleExact = uniqueEpubBy(localEpubs) { epub ->
            listOfNotNull(epub.displayTitle, epub.mediaId?.let { mediaTitleById[it] })
                .map { parsers.normalizeFileNameKey(it) }
        }
        private val byTitleStem = uniqueEpubBy(localEpubs) { epub ->
            listOfNotNull(epub.displayTitle, epub.mediaId?.let { mediaTitleById[it] })
                .flatMap { listOf(parsers.normalizeAlphanumericStem(it), parsers.normalizeArticleStrippedStem(it)) }
                .filter { it.length >= 4 }
        }

        fun resolve(normFileName: String): com.omnitrack.app.data.db.entity.LocalEpubFileEntity? {
            byExactFileName[normFileName]?.let { return it }
            val stem = parsers.normalizeAlphanumericStem(normFileName)
            if (stem.length >= 2) {
                byStem[stem]?.let { return it }
                byBracketStrippedStem[parsers.normalizeBracketStrippedStem(normFileName)]?.let { return it }
                byAuthorStrippedStem[parsers.normalizeAuthorStrippedStem(normFileName)]?.let { return it }
                val articleStem = parsers.normalizeArticleStrippedStem(normFileName)
                if (articleStem.length >= 4) byArticleStrippedStem[articleStem]?.let { return it }
            }
            val moonTitle = bookTitlesByKey[normFileName]
                ?: if (stem.isNotBlank()) bookTitlesByKey[stem] else null
            if (!moonTitle.isNullOrBlank()) {
                byTitleExact[parsers.normalizeFileNameKey(moonTitle)]?.let { return it }
                val titleStem = parsers.normalizeAlphanumericStem(moonTitle)
                if (titleStem.length >= 4) byTitleStem[titleStem]?.let { return it }
                val titleArticleStem = parsers.normalizeArticleStrippedStem(moonTitle)
                if (titleArticleStem.length >= 4) byTitleStem[titleArticleStem]?.let { return it }
                val titleSubStem = parsers.normalizeSubtitleStem(moonTitle)
                if (titleSubStem.length >= 6) byTitleStem[titleSubStem]?.let { return it }
            }
            // Title-fallback key (Moon+ filename was blank): the key itself is the title.
            byTitleExact[normFileName]?.let { return it }
            if (stem.length >= 4) byTitleStem[stem]?.let { return it }
            val keyArticle = parsers.normalizeArticleStrippedStem(normFileName)
            if (keyArticle.length >= 4) byTitleStem[keyArticle]?.let { return it }
            return null
        }
    }

    suspend fun inspectMrproBackup(
        context: Context,
        uri: Uri,
        repository: MediaRepository
    ): BackupScanSummary = withContext(Dispatchers.IO) {
        val payload = extractPayloadFromUri(context, uri, copyNoteImages = false)
        val prefs = (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.preferenceManager
        if (payload.distinctBookKeys.isNotEmpty()) {
            runCatching { prefs?.setImportedBackupBookKeys(payload.distinctBookKeys) }
        }
        if (payload.bookTitlesByKey.isNotEmpty()) {
            runCatching { prefs?.setImportedBackupBookTitles(payload.bookTitlesByKey) }
        }
        val localEpubs = repository.getAllLocalEpubsOnce()
        val mediaTitleById = repository.getAllMediaOnce().associate { it.id to it.title }
        val matcher = LocalEpubMatcher(localEpubs, mediaTitleById, payload.bookTitlesByKey)
        val matchedCount = payload.primaryBookKeys.count { bk -> matcher.resolve(bk) != null }

        BackupScanSummary(
            fileName = payload.fileName,
            totalBooksInBackup = payload.primaryBookKeys.size,
            matchedBooksInLibrary = matchedCount,
            bookmarksCount = payload.bookmarks.size,
            highlightsCount = payload.highlights.size,
            sessionBooksCount = payload.sessions.map { it.first }.distinct().size,
            positionsCount = payload.positions.size,
            replaceRulesCount = payload.replaceRules.size,
            ttsFiltersCount = payload.ttsFilters.size,
            noteImageRefsCount = payload.noteImageRefsCount
        )
    }

    suspend fun executeImport(
        context: Context,
        uri: Uri,
        options: BackupImportOptions,
        repository: MediaRepository,
        onProgress: (String, Float) -> Unit = { _, _ -> }
    ): BackupImportResult = withContext(Dispatchers.IO) {
        onProgress("Reading backup archive…", 0.15f)
        val payload = extractPayloadFromUri(context, uri, copyNoteImages = options.importHighlights)
        val prefs = (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.preferenceManager
        if (payload.distinctBookKeys.isNotEmpty()) {
            runCatching { prefs?.setImportedBackupBookKeys(payload.distinctBookKeys) }
        }
        if (payload.bookTitlesByKey.isNotEmpty()) {
            runCatching { prefs?.setImportedBackupBookTitles(payload.bookTitlesByKey) }
        }

        onProgress("Matching books with your Library…", 0.40f)
        val localEpubs = repository.getAllLocalEpubsOnce()
        val mediaTitleById = repository.getAllMediaOnce().associate { it.id to it.title }
        val matcher = LocalEpubMatcher(localEpubs, mediaTitleById, payload.bookTitlesByKey)

        // Apply Moon+ Reader custom/renamed display titles to already-imported local books immediately
        if (payload.bookTitlesByKey.isNotEmpty() && localEpubs.isNotEmpty()) {
            val allMediaById = repository.getAllMediaOnce().associateBy { it.id }.toMutableMap()
            val mediaUpdates = ArrayList<com.omnitrack.app.data.db.entity.MediaItemEntity>()
            val epubUpdates = ArrayList<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>()
            for (epub in localEpubs) {
                val exactKey = ReaderBackupLineParsers.normalizeFileNameKey(epub.fileName)
                if (matcher.resolve(exactKey)?.uri != epub.uri) continue
                val stemKey = ReaderBackupLineParsers.normalizeAlphanumericStem(epub.fileName)
                val moonTitle = payload.bookTitlesByKey[exactKey] ?: payload.bookTitlesByKey[stemKey] ?: continue
                if (epub.displayTitle != moonTitle) {
                    epubUpdates.add(epub.copy(displayTitle = moonTitle))
                }
                val media = allMediaById[epub.mediaId]
                val rawFileStem = epub.fileName.substringBeforeLast('.').trim()
                val looksAutoNamed = media != null && (
                    media.title.trim().equals(rawFileStem, ignoreCase = true) ||
                        media.title.trim().equals(epub.displayTitle.trim(), ignoreCase = true)
                    )
                if (media != null && media.isCustomEntry && looksAutoNamed && media.title != moonTitle) {
                    val updated = media.copy(title = moonTitle, lastUpdated = System.currentTimeMillis())
                    allMediaById[media.id] = updated
                    mediaUpdates.add(updated)
                }
            }
            if (epubUpdates.isNotEmpty()) {
                runCatching { repository.upsertLocalEpubs(epubUpdates) }
            }
            if (mediaUpdates.isNotEmpty()) {
                runCatching { repository.updateMediaList(mediaUpdates) }
            }
        }

        val matchedBookKeys = HashSet<String>()
        val pendingBookKeys = HashSet<String>()

        fun resolveTargetUri(normFileName: String): String {
            val matched = matcher.resolve(normFileName)
            return if (matched != null) {
                matchedBookKeys.add(normFileName)
                matched.uri
            } else {
                pendingBookKeys.add(normFileName)
                "pending://$normFileName"
            }
        }

        val finalBookmarks = if (options.importBookmarks) {
            payload.bookmarks.map { (bk, entity) ->
                val matched = matcher.resolve(bk)
                val targetUri = resolveTargetUri(bk)
                entity.copy(epubUri = targetUri, mediaId = matched?.mediaId)
            }
        } else emptyList()

        val finalHighlights = if (options.importHighlights) {
            payload.highlights.map { (bk, entity) ->
                entity.copy(epubUri = resolveTargetUri(bk))
            }
        } else emptyList()

        val finalSessions = if (options.importSessions) {
            payload.sessions.map { (bk, entity) ->
                entity.copy(epubUri = resolveTargetUri(bk))
            }
        } else emptyList()

        onProgress("Applying reading positions…", 0.65f)
        val pendingPositions = ArrayList<ReaderPendingPositionEntity>()
        var updatedPositionsCount = 0
        if (options.importPositions) {
            for ((bk, pos) in payload.positions) {
                val matched = matcher.resolve(bk)
                if (matched != null) {
                    matchedBookKeys.add(bk)
                    val shouldUpdate = !options.onlyUpdateIfFurtherAhead ||
                        pos.progressPercent > matched.readerProgressPercent ||
                        (matched.readerProgressPercent <= 0.1f && pos.chapterIndex > matched.readerChapterIndex)
                    if (shouldUpdate) {
                        repository.updateLocalEpubReaderPosition(
                            uri = matched.uri,
                            chapterIndex = pos.chapterIndex,
                            blockIndex = 0,
                            scrollOffsetPx = 0,
                            progressPercent = pos.progressPercent,
                            // Clear any stale older Readium locator so Readium opens at the imported position
                            locatorJson = ""
                        )
                        updatedPositionsCount++
                    }
                } else {
                    pendingBookKeys.add(bk)
                    pendingPositions.add(
                        ReaderPendingPositionEntity(
                            normalizedFileName = bk,
                            chapterIndex = pos.chapterIndex,
                            charOffset = pos.charOffset,
                            progressPercent = pos.progressPercent
                        )
                    )
                }
            }
        }

        val finalRules = buildList {
            if (options.importReplaceRules) addAll(payload.replaceRules)
            if (options.importTtsFilters) addAll(payload.ttsFilters)
        }

        onProgress("Saving imported reader data…", 0.85f)
        repository.bulkInsertImportedReaderData(
            bookmarks = finalBookmarks,
            highlights = finalHighlights,
            sessions = finalSessions,
            pendingPositions = pendingPositions,
            replaceRules = finalRules
        )
        // Attach anything staged as pending:// that matches a scanned book by title/stem
        // right away, instead of waiting for a rescan or reader open.
        runCatching { repository.claimPendingReaderDataForAllLocalBooks() }
            .onFailure { err ->
                AppLogger.w("ReaderBackupImporter", "Post-import pending claim failed: ${err.message}")
            }
        fun matchedOf(uris: List<String>) = uris.count { !it.startsWith("pending://") }
        AppLogger.i(
            "ReaderBackupImporter",
            "Import matchedBooks=${matchedBookKeys.size} pendingBooks=${pendingBookKeys.size} pendingSample=${pendingBookKeys.take(5)} " +
                "options(bookmarks=${options.importBookmarks},highlights=${options.importHighlights}) " +
                "bookmarks(payload=${payload.bookmarks.size},saved=${finalBookmarks.size},matched=${matchedOf(finalBookmarks.map { it.epubUri })}) " +
                "highlights(payload=${payload.highlights.size},saved=${finalHighlights.size},matched=${matchedOf(finalHighlights.map { it.epubUri })}) " +
                "notes(payload=${payload.highlights.count { !it.second.noteText.isNullOrBlank() || !it.second.imagePath.isNullOrBlank() }}," +
                "saved=${finalHighlights.count { !it.noteText.isNullOrBlank() || !it.imagePath.isNullOrBlank() }}," +
                "matched=${finalHighlights.count { !it.epubUri.startsWith("pending://") && (!it.noteText.isNullOrBlank() || !it.imagePath.isNullOrBlank()) }})"
        )

        onProgress("Import complete", 1.0f)
        BackupImportResult(
            matchedBooksUpdated = matchedBookKeys.size,
            pendingBooksSaved = pendingBookKeys.size,
            bookmarksImported = finalBookmarks.size,
            highlightsImported = finalHighlights.size,
            sessionsImported = finalSessions.size,
            positionsUpdated = updatedPositionsCount + pendingPositions.size,
            replaceRulesImported = if (options.importReplaceRules) payload.replaceRules.size else 0,
            ttsFiltersImported = if (options.importTtsFilters) payload.ttsFilters.size else 0
        )
    }

    private fun extractPayloadFromUri(
        context: Context,
        uri: Uri,
        copyNoteImages: Boolean = true
    ): RawBackupPayload {
        val tempDir = File(context.cacheDir, "omnitrack_mrpro_import_${System.currentTimeMillis()}").apply { mkdirs() }
        val zipTempFile = File(tempDir, "backup.mrpro")
        val displayName = queryDisplayName(context, uri) ?: "backup.mrpro"
        try {
            context.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(zipTempFile).use { out -> inp.copyTo(out, 64 * 1024) }
            } ?: throw IllegalStateException("Cannot read selected backup file")

            val distinctBooks = HashSet<String>()
            val primaryBooks = HashSet<String>()
            val bookTitlesByKey = LinkedHashMap<String, String>()
            val bookmarks = ArrayList<Pair<String, ReaderBookmarkEntity>>()
            val highlights = ArrayList<Pair<String, ReaderHighlightEntity>>()
            val sessions = ArrayList<Pair<String, ReaderSessionEntity>>()
            val positions = LinkedHashMap<String, ParsedPositionValue>()
            val replaceRules = ArrayList<ReaderReplaceRuleEntity>()
            val ttsFilters = ArrayList<ReaderReplaceRuleEntity>()
            var noteImageRefsCount = 0

            ZipFile(zipTempFile).use { zip ->
                val entriesList = zip.entries().toList()
                val namesEntry = entriesList.firstOrNull { it.name.endsWith("_names.list", ignoreCase = true) }
                val tagPrefix = namesEntry?.name?.substringBeforeLast('/', "")?.let { if (it.isBlank()) "" else "$it/" }.orEmpty()

                val pathToZipEntryName = HashMap<String, String>()
                if (namesEntry != null) {
                    val namesLines = zip.getInputStream(namesEntry).bufferedReader(Charsets.UTF_8).use { it.readLines() }
                    namesLines.forEachIndexed { idx, originalPath ->
                        val tagName = "${tagPrefix}${idx + 1}.tag"
                        pathToZipEntryName[originalPath.trim()] = tagName
                    }
                }

                fun findEntryBySuffix(suffix: String) =
                    pathToZipEntryName.entries.firstOrNull { it.key.endsWith(suffix, ignoreCase = true) }
                        ?.value?.let { zip.getEntry(it) }
                        ?: entriesList.firstOrNull { it.name.endsWith(suffix, ignoreCase = true) }

                // 1. SQLite mrbooks.db (+ any WAL/SHM/journal sidecars) -> books, notes (bookmarks + highlights), statistics
                val dbEntry = findEntryBySuffix("databases/mrbooks.db")
                if (dbEntry == null) {
                    AppLogger.e(
                        "ReaderBackupImporter",
                        "mrbooks.db not found in .mrpro (namesList=${namesEntry != null} mappedPaths=${pathToZipEntryName.size}); books/notes/statistics will be empty"
                    )
                }
                val hashToBookKey = HashMap<Int, String>()
                if (dbEntry != null) {
                    val dbFile = File(tempDir, "mrbooks.db")
                    zip.getInputStream(dbEntry).use { inp ->
                        FileOutputStream(dbFile).use { out -> inp.copyTo(out, 64 * 1024) }
                    }
                    listOf("-wal", "-shm", "-journal").forEach { suffix ->
                        val sideEntry = findEntryBySuffix("databases/mrbooks.db$suffix")
                        if (sideEntry != null) {
                            val sideFile = File(tempDir, "mrbooks.db$suffix")
                            runCatching {
                                zip.getInputStream(sideEntry).use { inp ->
                                    FileOutputStream(sideFile).use { out -> inp.copyTo(out, 64 * 1024) }
                                }
                            }
                        }
                    }
                    noteImageRefsCount = readMrbooksDatabase(
                        context = context,
                        dbFile = dbFile,
                        zip = zip,
                        pathToZipEntryName = pathToZipEntryName,
                        copyNoteImages = copyNoteImages,
                        distinctBooks = distinctBooks,
                        primaryBooks = primaryBooks,
                        bookTitleByKey = bookTitlesByKey,
                        hashToBookKey = hashToBookKey,
                        bookmarks = bookmarks,
                        highlights = highlights,
                        sessions = sessions
                    )
                }

                // 1b. Moon+ per-book "Highlight Everywhere" XMLs (shared_prefs/<pathHash>_highlight.xml)
                applyMoonBookWideHighlightXmls(
                    zip = zip,
                    pathToZipEntryName = pathToZipEntryName,
                    hashToBookKey = hashToBookKey,
                    highlights = highlights
                )

                // 2. positions10.xml
                val posEntry = findEntryBySuffix("shared_prefs/positions10.xml")
                if (posEntry != null) {
                    val xml = zip.getInputStream(posEntry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val doc = Jsoup.parse(xml, "", Parser.xmlParser())
                    doc.select("string[name]").forEach { el ->
                        val rawKey = el.attr("name")
                        val rawVal = el.text()
                        if (rawKey.lowercase().endsWith(".epub")) {
                            val parsed = ReaderBackupLineParsers.parsePositionValue(rawVal) ?: return@forEach
                            val normKey = ReaderBackupLineParsers.normalizeFileNameKey(rawKey)
                            if (normKey.isNotBlank()) {
                                distinctBooks.add(normKey)
                                primaryBooks.add(normKey)
                                positions[normKey] = parsed
                            }
                        }
                    }
                }

                // 3. Global names_replacement
                val globalReplaceEntry = findEntryBySuffix("shared_prefs/names_replacement")
                if (globalReplaceEntry != null) {
                    val txt = zip.getInputStream(globalReplaceEntry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                    replaceRules.addAll(
                        ReaderTextReplacer.parseHashArrowFormat(
                            rawText = txt,
                            scopeKey = ReaderTextReplacer.GLOBAL_SCOPE,
                            isTtsFilter = false
                        )
                    )
                }

                // 4. Per-book *.epub.r replacement files
                pathToZipEntryName.forEach { (origPath, tagName) ->
                    if (origPath.lowercase().endsWith(".epub.r")) {
                        val entry = zip.getEntry(tagName) ?: return@forEach
                        val txt = runCatching {
                            zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                        }.getOrNull() ?: return@forEach
                        val bookFileName = origPath.substringAfterLast('/').removeSuffix(".r")
                        val bookKey = ReaderTextReplacer.normalizeBookRuleKey(bookFileName)
                        if (bookKey.isNotBlank()) {
                            replaceRules.addAll(
                                ReaderTextReplacer.parseHashArrowFormat(
                                    rawText = txt,
                                    scopeKey = bookKey,
                                    isTtsFilter = false
                                )
                            )
                        }
                    }
                }

                // 5. Global tts_filter
                val ttsEntry = findEntryBySuffix("shared_prefs/tts_filter")
                if (ttsEntry != null) {
                    val txt = zip.getInputStream(ttsEntry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                    ttsFilters.addAll(
                        ReaderTextReplacer.parseHashArrowFormat(
                            rawText = txt,
                            scopeKey = ReaderTextReplacer.GLOBAL_SCOPE,
                            isTtsFilter = true
                        )
                    )
                }

                if (dbEntry == null && posEntry == null && globalReplaceEntry == null && ttsEntry == null && replaceRules.isEmpty()) {
                    throw IllegalArgumentException(
                        "The selected file ($displayName) is not a valid reader backup archive."
                    )
                }
            }

            return RawBackupPayload(
                fileName = displayName,
                distinctBookKeys = distinctBooks,
                primaryBookKeys = primaryBooks,
                bookTitlesByKey = bookTitlesByKey,
                bookmarks = bookmarks,
                highlights = highlights,
                sessions = sessions,
                positions = positions,
                replaceRules = replaceRules,
                ttsFilters = ttsFilters,
                noteImageRefsCount = noteImageRefsCount
            )
        } finally {
            runCatching { tempDir.deleteRecursively() }
        }
    }

    /**
     * Resolves a local note image path (e.g. `/sdcard/Download/GeminiTranslator/IMG_0285.JPG`
     * or `/sdcard/backgrounds/1776763891499.png`) and copies it privately into OmniTrack's
     * internal `reader_note_images/` directory so gallery edits or deletions never break notes.
     */
    fun resolveAndCopyNoteImage(
        context: Context,
        rawSrc: String,
        zip: ZipFile? = null,
        pathToZipEntryName: Map<String, String> = emptyMap(),
        lookupFailures: MutableList<String>? = null
    ): String? {
        val cleaned = rawSrc.trim()
        if (cleaned.isBlank()) return null
        val decoded = runCatching { Uri.decode(cleaned) }.getOrDefault(cleaned)
        val normalized = decoded.replace('\\', '/')
        val fileName = normalized.substringAfterLast('/').trim()
        if (fileName.isBlank()) return null
        val ext = fileName.substringAfterLast('.', "jpg").lowercase()
            .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") } ?: "jpg"
        val outDir = File(context.filesDir, "reader_note_images").apply { mkdirs() }
        val outFile = File(outDir, "note_${NativeEpubParser.sha256(normalized.lowercase()).take(16)}.$ext")
        if (outFile.exists() && outFile.length() > 128L) {
            return outFile.absolutePath
        }

        val tmpFile = File(outDir, "${outFile.name}.tmp")
        fun commitStream(copyBlock: (FileOutputStream) -> Unit): String? {
            return runCatching {
                FileOutputStream(tmpFile).use(copyBlock)
                if (tmpFile.exists() && tmpFile.length() > 128L) {
                    if (outFile.exists()) outFile.delete()
                    val moved = tmpFile.renameTo(outFile) || runCatching {
                        tmpFile.copyTo(outFile, overwrite = true)
                        tmpFile.delete()
                        true
                    }.getOrDefault(false)
                    if (moved && outFile.exists() && outFile.length() > 128L) {
                        return outFile.absolutePath
                    }
                }
                tmpFile.delete()
                null
            }.getOrElse {
                runCatching { tmpFile.delete() }
                null
            }
        }

        // 1. Direct filesystem path (/sdcard/... or /storage/emulated/0/...)
        val fileCandidates = listOf(
            normalized,
            normalized.replaceFirst(Regex("^/sdcard/", RegexOption.IGNORE_CASE), "/storage/emulated/0/"),
            cleaned
        ).distinct()
        for (cand in fileCandidates) {
            val f = File(cand)
            if (f.exists() && f.isFile && f.canRead() && f.length() > 128L) {
                commitStream { out -> f.inputStream().use { inp -> inp.copyTo(out, 32 * 1024) } }?.let { return it }
            }
        }
        lookupFailures?.add("file:no readable file candidate")

        // 2. Embedded inside the .mrpro zip archive
        if (zip != null) {
            val tail = fileName.lowercase()
            val entry = pathToZipEntryName.entries.firstOrNull { (orig, _) ->
                orig.replace('\\', '/').equals(normalized, ignoreCase = true) ||
                    orig.replace('\\', '/').substringAfterLast('/').equals(tail, ignoreCase = true)
            }?.value?.let { zip.getEntry(it) }
                ?: zip.entries().asSequence().firstOrNull { e ->
                    !e.isDirectory && e.name.replace('\\', '/').substringAfterLast('/').equals(tail, ignoreCase = true)
                }
            if (entry != null) {
                commitStream { out -> zip.getInputStream(entry).use { inp -> inp.copyTo(out, 32 * 1024) } }?.let { return it }
                lookupFailures?.add("zip:matching entry could not be copied")
            } else {
                lookupFailures?.add("zip:no matching entry")
            }
        } else {
            lookupFailures?.add("zip:archive unavailable")
        }

        // 3. Android MediaStore query (works on Android 13-15 with READ_MEDIA_IMAGES)
        val parentFolder = normalized.substringBeforeLast('/', "").substringAfterLast('/').lowercase()
        val mediaUri = runCatching {
            val projection = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.RELATIVE_PATH
            )
            val selection = "${MediaStore.Images.Media.DISPLAY_NAME} = ?"
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                arrayOf(fileName),
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Images.Media._ID)
                val relCol = cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                var bestId: Long? = null
                var fallbackId: Long? = null
                while (cursor.moveToNext()) {
                    if (idCol < 0) continue
                    val id = cursor.getLong(idCol)
                    val rel = if (relCol >= 0) cursor.getString(relCol).orEmpty().lowercase() else ""
                    if (fallbackId == null) fallbackId = id
                    if (parentFolder.isNotBlank() && rel.contains(parentFolder)) {
                        bestId = id
                        break
                    }
                }
                val chosenId = bestId ?: fallbackId
                chosenId?.let { ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, it) }
            }
        }.getOrNull()
        if (mediaUri != null) {
            commitStream { out ->
                context.contentResolver.openInputStream(mediaUri)?.use { inp -> inp.copyTo(out, 32 * 1024) }
            }?.let { return it }
            lookupFailures?.add("mediaStore:matched item could not be copied")
        } else {
            lookupFailures?.add("mediaStore:no matching image")
        }

        // 4. Persisted SAF tree permissions fallback
        val relAfterRoot = normalized
            .replaceFirst(Regex("^/storage/emulated/0/", RegexOption.IGNORE_CASE), "")
            .replaceFirst(Regex("^/sdcard/", RegexOption.IGNORE_CASE), "")
            .trimStart('/')
        if (relAfterRoot.isNotBlank()) {
            var attemptedSafLookup = false
            for (perm in context.contentResolver.persistedUriPermissions) {
                if (!perm.isReadPermission) continue
                attemptedSafLookup = true
                val foundUri = runCatching {
                    val treeId = DocumentsContract.getTreeDocumentId(perm.uri)
                    val treeRel = treeId.substringAfter(':', "").replace('\\', '/').trim('/')
                    val rootVol = treeId.substringBefore(':', "primary")
                    val candidateDocIds = LinkedHashSet<String>()
                    // Direct relative path inside the granted tree
                    if (treeRel.isNotBlank() && relAfterRoot.startsWith("$treeRel/", ignoreCase = true)) {
                        candidateDocIds.add("$rootVol:$relAfterRoot")
                    } else if (treeRel.isNotBlank()) {
                        candidateDocIds.add("$rootVol:$treeRel/$fileName")
                        if (parentFolder.isNotBlank() && !treeRel.endsWith("/$parentFolder", ignoreCase = true) && !treeRel.equals(parentFolder, ignoreCase = true)) {
                            candidateDocIds.add("$rootVol:$treeRel/$parentFolder/$fileName")
                        }
                        candidateDocIds.add("$rootVol:$treeRel/$relAfterRoot")
                    } else {
                        candidateDocIds.add("$rootVol:$relAfterRoot")
                        candidateDocIds.add("$rootVol:$fileName")
                    }
                    for (docId in candidateDocIds) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(perm.uri, docId)
                        commitStream { out ->
                            context.contentResolver.openInputStream(docUri)?.use { inp -> inp.copyTo(out, 32 * 1024) }
                        }?.let { return@runCatching it }
                    }
                    // Fallback: scan direct children (and one matching subfolder level) in the granted tree by filename
                    fun findInDir(dirDocId: String, depth: Int): Uri? {
                        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(perm.uri, dirDocId)
                        val proj = arrayOf(
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE
                        )
                        val subDirs = ArrayList<String>()
                        context.contentResolver.query(childrenUri, proj, null, null, null)?.use { c ->
                            val idCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                            val nameCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                            val mimeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                            while (c.moveToNext()) {
                                val cId = if (idCol >= 0) c.getString(idCol) else continue
                                val cName = if (nameCol >= 0) c.getString(nameCol).orEmpty() else ""
                                val cMime = if (mimeCol >= 0) c.getString(mimeCol).orEmpty() else ""
                                if (cMime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                    if (depth < 2 && (parentFolder.isBlank() || cName.equals(parentFolder, ignoreCase = true) || depth == 0)) {
                                        subDirs.add(cId)
                                    }
                                } else if (cName.equals(fileName, ignoreCase = true)) {
                                    return DocumentsContract.buildDocumentUriUsingTree(perm.uri, cId)
                                }
                            }
                        }
                        for (sub in subDirs) {
                            findInDir(sub, depth + 1)?.let { return it }
                        }
                        return null
                    }
                    findInDir(treeId, 0)?.let { matchedUri ->
                        commitStream { out ->
                            context.contentResolver.openInputStream(matchedUri)?.use { inp -> inp.copyTo(out, 32 * 1024) }
                        }
                    }
                }.getOrNull()
                if (foundUri != null) return foundUri
            }
            lookupFailures?.add(if (attemptedSafLookup) "saf:no readable matching document" else "saf:no readable persisted tree")
        } else {
            lookupFailures?.add("saf:source path is empty")
        }
        return null
    }

    /**
     * Retroactively heals already-imported highlights/notes whose noteText still holds raw
     * `<img src="...">` markup by extracting the tag, copying the image into private storage
     * (when readable), and updating the Room row.
     */
    suspend fun healExistingInlineNoteImages(
        context: Context,
        repository: MediaRepository,
        epubUri: String
    ) = withContext(Dispatchers.IO) {
        val list = repository.getReaderHighlightsOnce(epubUri)
        if (list.isEmpty()) return@withContext
        healHighlightListInlineImages(context, repository, list)
    }

    /**
     * Retroactively heals ALL highlights/notes across the entire database whose noteText still
     * holds raw `<img src="...">` markup (e.g. after granting folder access to Download/GeminiTranslator).
     * Returns Pair(healedCount, remainingUnresolvedCount).
     */
    suspend fun healAllInlineNoteImages(
        context: Context,
        repository: MediaRepository
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val list = repository.getAllReaderHighlightsOnce()
        if (list.isEmpty()) return@withContext 0 to 0
        healHighlightListInlineImages(context, repository, list)
    }

    private suspend fun healHighlightListInlineImages(
        context: Context,
        repository: MediaRepository,
        list: List<ReaderHighlightEntity>
    ): Pair<Int, Int> {
        var healed = 0
        var remaining = 0
        val cache = HashMap<String, String?>()
        for (hl in list) {
            val rawNote = hl.noteText ?: continue
            if (!rawNote.contains("<img", ignoreCase = true)) continue
            val (cleanedNote, imgSrc) = ReaderBackupLineParsers.extractNoteImageTag(rawNote)
            val resolvedPath = if (hl.imagePath.isNullOrBlank() && !imgSrc.isNullOrBlank()) {
                cache.getOrPut(imgSrc) { resolveAndCopyNoteImage(context, imgSrc) }
            } else {
                hl.imagePath
            }
            if (!resolvedPath.isNullOrBlank()) {
                repository.upsertReaderHighlight(
                    hl.copy(
                        noteText = cleanedNote.takeIf { it.isNotBlank() },
                        imagePath = resolvedPath
                    )
                )
                healed++
            } else {
                remaining++
            }
        }
        return healed to remaining
    }

    private fun readMrbooksDatabase(
        context: Context,
        dbFile: File,
        zip: ZipFile?,
        pathToZipEntryName: Map<String, String>,
        copyNoteImages: Boolean,
        distinctBooks: MutableSet<String>,
        primaryBooks: MutableSet<String>,
        bookTitleByKey: MutableMap<String, String>,
        hashToBookKey: MutableMap<Int, String>,
        bookmarks: MutableList<Pair<String, ReaderBookmarkEntity>>,
        highlights: MutableList<Pair<String, ReaderHighlightEntity>>,
        sessions: MutableList<Pair<String, ReaderSessionEntity>>
    ): Int {
        var noteImageRefsCount = 0
        // Counts-only annotation breakdown, so a missing notes/bookmarks tab can be
        // diagnosed from an on-phone diagnostics export (no note/bookmark text logged).
        var notesRowsTotal = 0
        var bookmarkNonEmpty = 0
        var originalNonEmpty = 0
        var noteNonEmpty = 0
        var highlightWithNote = 0
        var bookmarkOnlyRows = 0
        var notesColumns = ""
        var noteImagesCopiedCount = 0
        var noteImagesFailedCount = 0
        val noteImageFailureSamples = ArrayList<String>(5)
        val db = runCatching {
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        }.getOrElse {
            runCatching {
                SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            }.getOrNull()
        } ?: run {
            AppLogger.e("ReaderBackupImporter", "Could not open extracted mrbooks.db; no books/notes imported")
            return 0
        }

        val seenBookmarkKeys = HashSet<String>()
        val seenHighlightKeys = HashSet<String>()
        val resolvedImageCache = HashMap<String, String?>()
        val imageFailureCache = HashMap<String, List<String>>()

        try {
            // Books table for accurate book count and filename -> title lookup
            runCatching {
                db.rawQuery("SELECT * FROM books", null).use { c ->
                    val fnIdx = c.getColumnIndex("filename")
                    val lfnIdx = c.getColumnIndex("lowerFilename").takeIf { it >= 0 } ?: c.getColumnIndex("lowerfilename")
                    val bookIdx = c.getColumnIndex("book")
                    while (c.moveToNext()) {
                        val fn = if (fnIdx >= 0) c.getString(fnIdx).orEmpty() else ""
                        val lfn = if (lfnIdx >= 0) c.getString(lfnIdx).orEmpty() else ""
                        val title = if (bookIdx >= 0) c.getString(bookIdx).orEmpty().trim() else ""
                        val key = ReaderBackupLineParsers.normalizeFileNameKey(fn.ifBlank { lfn })
                        if (key.isNotBlank()) {
                            if (fn.isNotBlank()) hashToBookKey.putIfAbsent(fn.hashCode(), key)
                            if (lfn.isNotBlank()) hashToBookKey.putIfAbsent(lfn.hashCode(), key)
                            distinctBooks.add(key)
                            primaryBooks.add(key)
                            if (title.isNotBlank()) {
                                bookTitleByKey[key] = title
                                bookTitleByKey[ReaderBackupLineParsers.normalizeAlphanumericStem(key)] = title
                                val titleKey = ReaderBackupLineParsers.normalizeFileNameKey(title)
                                if (titleKey.isNotBlank()) distinctBooks.add(titleKey)
                            }
                        }
                    }
                }
            }.onFailure { err ->
                AppLogger.e("ReaderBackupImporter", "Reading Moon+ books table failed: ${err.message}", err)
            }

            // Notes table (Bookmarks + Highlights + Notes) — resilient across all Moon+ schema versions
            runCatching {
                db.rawQuery("SELECT * FROM notes", null).use { c ->
                    val colMap = HashMap<String, Int>(c.columnCount * 2)
                    for (i in 0 until c.columnCount) {
                        colMap[c.getColumnName(i).lowercase()] = i
                    }
                    notesColumns = colMap.keys.sorted().joinToString(",")
                    fun getStr(name: String): String {
                        val idx = colMap[name.lowercase()] ?: return ""
                        return if (c.isNull(idx)) "" else c.getString(idx).orEmpty()
                    }
                    fun getIntOrZero(name: String): Int {
                        val idx = colMap[name.lowercase()] ?: return 0
                        return if (c.isNull(idx)) 0 else c.getInt(idx)
                    }
                    fun getLongOrZero(name: String): Long {
                        val idx = colMap[name.lowercase()] ?: return 0L
                        return if (c.isNull(idx)) 0L else c.getLong(idx)
                    }
                    while (c.moveToNext()) {
                        val bookCol = getStr("book").trim()
                        val lowerFnCol = getStr("lowerfilename")
                        val bakCol = getStr("bak").trim()
                        val fn = getStr("filename").ifBlank { lowerFnCol }
                        val resolvedBookTitle = bookCol.ifBlank {
                            val k = ReaderBackupLineParsers.normalizeFileNameKey(fn)
                            bookTitleByKey[k] ?: bookTitleByKey[ReaderBackupLineParsers.normalizeAlphanumericStem(k)].orEmpty()
                        }
                        val key = ReaderBackupLineParsers.normalizeFileNameKey(fn.ifBlank { resolvedBookTitle })
                        if (key.isBlank()) continue
                        if (fn.isNotBlank()) hashToBookKey.putIfAbsent(fn.hashCode(), key)
                        if (lowerFnCol.isNotBlank()) hashToBookKey.putIfAbsent(lowerFnCol.hashCode(), key)
                        distinctBooks.add(key)
                        primaryBooks.add(key)
                        if (resolvedBookTitle.isNotBlank()) {
                            val titleKey = ReaderBackupLineParsers.normalizeFileNameKey(resolvedBookTitle)
                            if (titleKey.isNotBlank()) distinctBooks.add(titleKey)
                        }

                        val chIdx = getIntOrZero("lastchapter").coerceAtLeast(0)
                        val posOffset = getIntOrZero("lastposition").coerceAtLeast(0)
                        val hlLen = getIntOrZero("highlightlength").coerceAtLeast(0)
                        val rawColor = getLongOrZero("highlightcolor").toInt()
                        val colorArgb = if ((rawColor ushr 24) == 0) (rawColor or 0xFF000000.toInt()) else rawColor
                        val timeMs = getLongOrZero("time").takeIf { it > 0L } ?: System.currentTimeMillis()
                        val bmText = ReaderBackupLineParsers.normalizeMoonMultilineText(getStr("bookmark"))
                        val rawNoteText = ReaderBackupLineParsers.normalizeMoonMultilineText(getStr("note"))
                        val (strippedNoteText, noteImageSrc) = ReaderBackupLineParsers.extractNoteImageTag(rawNoteText)
                        val resolvedNoteImagePath = if (!noteImageSrc.isNullOrBlank()) {
                            noteImageRefsCount++
                            if (copyNoteImages) {
                                val imageKey = noteImageSrc.lowercase()
                                val resolved = if (resolvedImageCache.containsKey(imageKey)) {
                                    resolvedImageCache[imageKey]
                                } else {
                                    val lookupFailures = ArrayList<String>(4)
                                    resolveAndCopyNoteImage(context, noteImageSrc, zip, pathToZipEntryName, lookupFailures)
                                        .also { path ->
                                            resolvedImageCache[imageKey] = path
                                            if (path == null) imageFailureCache[imageKey] = lookupFailures
                                        }
                                }
                                if (resolved.isNullOrBlank()) {
                                    noteImagesFailedCount++
                                    if (noteImageFailureSamples.size < 5 && noteImageFailureSamples.none { it.startsWith("src=$noteImageSrc ") }) {
                                        noteImageFailureSamples.add(
                                            "src=$noteImageSrc failed=${imageFailureCache[imageKey].orEmpty().joinToString(",")}"
                                        )
                                    }
                                } else {
                                    noteImagesCopiedCount++
                                }
                                resolved
                            } else null
                        } else null
                        val effectiveNoteText = when {
                            resolvedNoteImagePath != null -> strippedNoteText
                            else -> rawNoteText
                        }
                        val origText = ReaderBackupLineParsers.normalizeMoonMultilineText(getStr("original"))
                        notesRowsTotal++
                        if (bmText.isNotEmpty()) bookmarkNonEmpty++
                        if (origText.isNotEmpty()) originalNonEmpty++
                        if (rawNoteText.isNotEmpty()) noteNonEmpty++
                        if (origText.isNotEmpty() && effectiveNoteText.isNotEmpty()) highlightWithNote++
                        if (bmText.isNotEmpty() && origText.isEmpty() && effectiveNoteText.isEmpty()) bookmarkOnlyRows++
                        val underline = getIntOrZero("underline")
                        val strike = getIntOrZero("strikethrough")

                        if (bmText.isNotEmpty()) {
                            val bmDedupKey = "$key|$chIdx|${bmText.trim().lowercase()}"
                            if (seenBookmarkKeys.add(bmDedupKey)) {
                                bookmarks.add(
                                    key to ReaderBookmarkEntity(
                                        epubUri = "pending://$key",
                                        chapterIndex = chIdx,
                                        blockIndex = 0,
                                        scrollOffsetPx = 0,
                                        chapterTitle = "Chapter ${chIdx + 1}",
                                        snippet = bmText,
                                        createdAtMs = timeMs,
                                        locatorJson = if (posOffset > 0) "{\"moonPos\":$posOffset}" else null
                                    )
                                )
                            }
                        }
                        if (origText.isNotEmpty() || effectiveNoteText.isNotEmpty() || resolvedNoteImagePath != null) {
                            val hlDedupKey = "$key|$chIdx|${origText.trim().lowercase()}|${effectiveNoteText.trim().lowercase()}|${resolvedNoteImagePath.orEmpty()}"
                            if (seenHighlightKeys.add(hlDedupKey)) {
                                val style = when {
                                    strike == 1 -> "STRIKE"
                                    bakCol == "1" || underline == 2 -> "WAVY"
                                    underline == 1 -> "UNDERLINE"
                                    else -> "HIGHLIGHT"
                                }
                                highlights.add(
                                    key to ReaderHighlightEntity(
                                        epubUri = "pending://$key",
                                        chapterIndex = chIdx,
                                        blockIndex = 0,
                                        startOffset = 0,
                                        endOffset = (origText.length.takeIf { it > 0 } ?: hlLen).coerceAtLeast(1),
                                        selectedText = origText.ifBlank { effectiveNoteText.ifBlank { "Image note" } },
                                        style = style,
                                        colorArgb = colorArgb,
                                        noteText = effectiveNoteText.takeIf { it.isNotBlank() },
                                        imagePath = resolvedNoteImagePath,
                                        chapterTitle = "Chapter ${chIdx + 1}",
                                        createdAtMs = timeMs,
                                        locatorJson = when {
                                            posOffset > 0 && hlLen > 0 -> "{\"moonPos\":$posOffset,\"moonLen\":$hlLen}"
                                            posOffset > 0 -> "{\"moonPos\":$posOffset}"
                                            else -> null
                                        }
                                    )
                                )
                            }
                        }
                    }
                }
            }.onFailure { err ->
                AppLogger.e("ReaderBackupImporter", "Reading Moon+ notes table failed: ${err.message}", err)
            }

            // Statistics table (Daily Reading History)
            runCatching {
                db.rawQuery("SELECT filename, dates FROM statistics", null).use { c ->
                    while (c.moveToNext()) {
                        val fn = c.getString(0).orEmpty()
                        val key = ReaderBackupLineParsers.normalizeFileNameKey(fn)
                        if (key.isBlank()) continue
                        distinctBooks.add(key)
                        primaryBooks.add(key)

                        val datesRaw = c.getString(1).orEmpty()
                        datesRaw.lineSequence().forEach { line ->
                            val parsed = ReaderBackupLineParsers.parseDailyStatLine(line) ?: return@forEach
                            sessions.add(
                                key to ReaderSessionEntity(
                                    epubUri = "pending://$key",
                                    dateEpochDay = parsed.epochDay,
                                    durationSeconds = parsed.durationSeconds,
                                    wordsRead = parsed.wordsRead,
                                    avgWpm = parsed.avgWpm,
                                    progressPercent = parsed.progressPercent,
                                    updatedAtMs = parsed.epochDay * 86_400_000L
                                )
                            )
                        }
                    }
                }
            }.onFailure { err ->
                AppLogger.e("ReaderBackupImporter", "Reading Moon+ statistics table failed: ${err.message}", err)
            }
        } finally {
            runCatching { db.close() }
        }
        AppLogger.i(
            "ReaderBackupImporter",
            "notesTable rows=$notesRowsTotal bookmarkNonEmpty=$bookmarkNonEmpty " +
                "originalNonEmpty=$originalNonEmpty noteNonEmpty=$noteNonEmpty " +
                "highlightWithNote=$highlightWithNote bookmarkOnly=$bookmarkOnlyRows " +
                "parsedBookmarks=${bookmarks.size} parsedHighlights=${highlights.size} " +
                "parsedNotes=${highlights.count { !it.second.noteText.isNullOrBlank() || !it.second.imagePath.isNullOrBlank() }} " +
                "columns=$notesColumns"
        )
        if (copyNoteImages) {
            AppLogger.i(
                "ReaderBackupImporter",
                "noteImagesFound=$noteImageRefsCount noteImagesCopied=$noteImagesCopiedCount noteImagesFailed=$noteImagesFailedCount"
            )
            noteImageFailureSamples.forEach { AppLogger.w("ReaderBackupImporter", "note image lookup failed: $it") }
        }
        return noteImageRefsCount
    }

    internal data class ParsedMoonBookWideEntry(
        val term: String,
        val style: String,
        val colorArgb: Int
    )

    private val HIGHLIGHT_XML_HASH_REGEX = Regex("""(-?\d+)_highlight\.xml$""", RegexOption.IGNORE_CASE)

    internal fun parseMoonBookWideHighlightXml(xml: String): List<ParsedMoonBookWideEntry> {
        if (xml.isBlank()) return emptyList()
        val doc = runCatching { Jsoup.parse(xml, "", Parser.xmlParser()) }.getOrNull() ?: return emptyList()
        val out = ArrayList<ParsedMoonBookWideEntry>()
        val seen = HashSet<String>()
        doc.select("string[name]").forEach { el ->
            val term = el.attr("name").trim()
            val rawVal = el.text().trim()
            if (term.length < 2 || rawVal.isBlank() || !rawVal.contains('|')) return@forEach
            val parts = rawVal.split('|', limit = 2)
            val styleCode = parts[0].trim().toIntOrNull() ?: 0
            val rawColor = parts[1].trim().toLongOrNull()?.toInt() ?: 0x6100FFFF
            val colorArgb = if ((rawColor ushr 24) == 0) (rawColor or 0xFF000000.toInt()) else rawColor
            val style = when (styleCode) {
                1 -> "UNDERLINE"
                2 -> "WAVY"
                3 -> "STRIKE"
                else -> "HIGHLIGHT"
            }
            if (seen.add(term.lowercase())) {
                out.add(ParsedMoonBookWideEntry(term = term, style = style, colorArgb = colorArgb))
            }
        }
        return out
    }

    private fun applyMoonBookWideHighlightXmls(
        zip: ZipFile,
        pathToZipEntryName: Map<String, String>,
        hashToBookKey: Map<Int, String>,
        highlights: MutableList<Pair<String, ReaderHighlightEntity>>
    ) {
        if (pathToZipEntryName.isEmpty()) return
        var promotedCount = 0
        var addedStandaloneCount = 0

        pathToZipEntryName.forEach { (origPath, tagName) ->
            val hashMatch = HIGHLIGHT_XML_HASH_REGEX.find(origPath) ?: return@forEach
            val hash = hashMatch.groupValues[1].toIntOrNull() ?: return@forEach
            val entry = zip.getEntry(tagName) ?: return@forEach
            val xml = runCatching {
                zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull() ?: return@forEach
            val parsedEntries = parseMoonBookWideHighlightXml(xml)
            if (parsedEntries.isEmpty()) return@forEach

            val termMap = parsedEntries.associateBy { it.term.lowercase() }
            val resolvedBookKey = hashToBookKey[hash] ?: run {
                val counts = HashMap<String, Int>()
                for ((bk, hl) in highlights) {
                    val keyLower = hl.selectedText.trim().lowercase()
                    if (keyLower in termMap) {
                        counts[bk] = (counts[bk] ?: 0) + 1
                    }
                }
                counts.entries.maxByOrNull { it.value }?.takeIf { it.value >= 2 }?.key
            } ?: return@forEach

            val matchedTerms = HashSet<String>()
            for (i in highlights.indices) {
                val (bk, hl) = highlights[i]
                if (bk != resolvedBookKey) continue
                val keyLower = hl.selectedText.trim().lowercase()
                if (keyLower in termMap) {
                    matchedTerms.add(keyLower)
                    if (!hl.applyToEntireBook) {
                        highlights[i] = bk to hl.copy(applyToEntireBook = true)
                        promotedCount++
                    }
                }
            }
            for (item in parsedEntries) {
                if (item.term.lowercase() in matchedTerms) continue
                highlights.add(
                    resolvedBookKey to ReaderHighlightEntity(
                        epubUri = "pending://$resolvedBookKey",
                        chapterIndex = 0,
                        blockIndex = 0,
                        startOffset = 0,
                        endOffset = item.term.length.coerceAtLeast(1),
                        selectedText = item.term,
                        style = item.style,
                        colorArgb = item.colorArgb,
                        applyToEntireBook = true,
                        chapterTitle = "Book-wide"
                    )
                )
                addedStandaloneCount++
            }
        }
        if (promotedCount > 0 || addedStandaloneCount > 0) {
            AppLogger.i(
                "ReaderBackupImporter",
                "Applied Moon+ Highlight-Everywhere XMLs: promotedNotes=$promotedCount addedTerms=$addedStandaloneCount"
            )
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
