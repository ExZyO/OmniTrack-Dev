package com.omnitrack.app.data.reader

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.db.entity.ReaderPendingPositionEntity
import com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity
import com.omnitrack.app.data.db.entity.ReaderSessionEntity
import com.omnitrack.app.data.repository.MediaRepository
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
    val ttsFiltersCount: Int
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
        val noTail = base.substringBefore(" -- ").trim()
        val stripped = BRACKET_TAG_REGEX.replace(noTail, " ")
        return NON_ALNUM_REGEX.replace(stripped, "")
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
        val bookTitlesByKey: Map<String, String>,
        val bookmarks: List<Pair<String, ReaderBookmarkEntity>>,
        val highlights: List<Pair<String, ReaderHighlightEntity>>,
        val sessions: List<Pair<String, ReaderSessionEntity>>,
        val positions: Map<String, ParsedPositionValue>,
        val replaceRules: List<ReaderReplaceRuleEntity>,
        val ttsFilters: List<ReaderReplaceRuleEntity>
    )

    suspend fun inspectMrproBackup(
        context: Context,
        uri: Uri,
        repository: MediaRepository
    ): BackupScanSummary = withContext(Dispatchers.IO) {
        val payload = extractPayloadFromUri(context, uri)
        val prefs = (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.preferenceManager
        if (payload.distinctBookKeys.isNotEmpty()) {
            runCatching { prefs?.setImportedBackupBookKeys(payload.distinctBookKeys) }
        }
        if (payload.bookTitlesByKey.isNotEmpty()) {
            runCatching { prefs?.setImportedBackupBookTitles(payload.bookTitlesByKey) }
        }
        val localEpubs = repository.getAllLocalEpubsOnce()
        val exactMap = localEpubs.associateBy { ReaderBackupLineParsers.normalizeFileNameKey(it.fileName) }
        val stemMap = localEpubs.associateBy { ReaderBackupLineParsers.normalizeAlphanumericStem(it.fileName) }

        val matchedCount = payload.distinctBookKeys.count { bk ->
            exactMap.containsKey(bk) || stemMap.containsKey(ReaderBackupLineParsers.normalizeAlphanumericStem(bk))
        }

        BackupScanSummary(
            fileName = payload.fileName,
            totalBooksInBackup = payload.distinctBookKeys.size,
            matchedBooksInLibrary = matchedCount,
            bookmarksCount = payload.bookmarks.size,
            highlightsCount = payload.highlights.size,
            sessionBooksCount = payload.sessions.map { it.first }.distinct().size,
            positionsCount = payload.positions.size,
            replaceRulesCount = payload.replaceRules.size,
            ttsFiltersCount = payload.ttsFilters.size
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
        val payload = extractPayloadFromUri(context, uri)
        val prefs = (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.preferenceManager
        if (payload.distinctBookKeys.isNotEmpty()) {
            runCatching { prefs?.setImportedBackupBookKeys(payload.distinctBookKeys) }
        }
        if (payload.bookTitlesByKey.isNotEmpty()) {
            runCatching { prefs?.setImportedBackupBookTitles(payload.bookTitlesByKey) }
        }

        onProgress("Matching books with your Library…", 0.40f)
        val localEpubs = repository.getAllLocalEpubsOnce()
        val exactMap = localEpubs.associateBy { ReaderBackupLineParsers.normalizeFileNameKey(it.fileName) }
        val stemMap = localEpubs.associateBy { ReaderBackupLineParsers.normalizeAlphanumericStem(it.fileName) }

        // Apply Moon+ Reader custom/renamed display titles to already-imported local books immediately
        if (payload.bookTitlesByKey.isNotEmpty() && localEpubs.isNotEmpty()) {
            val allMediaById = repository.getAllMediaOnce().associateBy { it.id }.toMutableMap()
            val mediaUpdates = ArrayList<com.omnitrack.app.data.db.entity.MediaItemEntity>()
            val epubUpdates = ArrayList<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>()
            for (epub in localEpubs) {
                val exactKey = ReaderBackupLineParsers.normalizeFileNameKey(epub.fileName)
                val stemKey = ReaderBackupLineParsers.normalizeAlphanumericStem(epub.fileName)
                val moonTitle = payload.bookTitlesByKey[exactKey] ?: payload.bookTitlesByKey[stemKey] ?: continue
                if (epub.displayTitle != moonTitle) {
                    epubUpdates.add(epub.copy(displayTitle = moonTitle))
                }
                val media = allMediaById[epub.mediaId]
                if (media != null && media.isCustomEntry && media.title != moonTitle) {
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
            val matched = exactMap[normFileName]
                ?: stemMap[ReaderBackupLineParsers.normalizeAlphanumericStem(normFileName)]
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
                val targetUri = resolveTargetUri(bk)
                val matchedMediaId = exactMap[bk]?.mediaId
                    ?: stemMap[ReaderBackupLineParsers.normalizeAlphanumericStem(bk)]?.mediaId
                entity.copy(epubUri = targetUri, mediaId = matchedMediaId)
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
                val matched = exactMap[bk] ?: stemMap[ReaderBackupLineParsers.normalizeAlphanumericStem(bk)]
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
                            progressPercent = pos.progressPercent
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

    private fun extractPayloadFromUri(context: Context, uri: Uri): RawBackupPayload {
        val tempDir = File(context.cacheDir, "omnitrack_mrpro_import_${System.currentTimeMillis()}").apply { mkdirs() }
        val zipTempFile = File(tempDir, "backup.mrpro")
        val displayName = queryDisplayName(context, uri) ?: "backup.mrpro"
        try {
            context.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(zipTempFile).use { out -> inp.copyTo(out, 64 * 1024) }
            } ?: throw IllegalStateException("Cannot read selected backup file")

            val distinctBooks = HashSet<String>()
            val bookTitlesByKey = LinkedHashMap<String, String>()
            val bookmarks = ArrayList<Pair<String, ReaderBookmarkEntity>>()
            val highlights = ArrayList<Pair<String, ReaderHighlightEntity>>()
            val sessions = ArrayList<Pair<String, ReaderSessionEntity>>()
            val positions = LinkedHashMap<String, ParsedPositionValue>()
            val replaceRules = ArrayList<ReaderReplaceRuleEntity>()
            val ttsFilters = ArrayList<ReaderReplaceRuleEntity>()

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
                    readMrbooksDatabase(dbFile, distinctBooks, bookTitlesByKey, bookmarks, highlights, sessions)
                }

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
            }

            return RawBackupPayload(
                fileName = displayName,
                distinctBookKeys = distinctBooks,
                bookTitlesByKey = bookTitlesByKey,
                bookmarks = bookmarks,
                highlights = highlights,
                sessions = sessions,
                positions = positions,
                replaceRules = replaceRules,
                ttsFilters = ttsFilters
            )
        } finally {
            runCatching { tempDir.deleteRecursively() }
        }
    }

    private fun readMrbooksDatabase(
        dbFile: File,
        distinctBooks: MutableSet<String>,
        bookTitleByKey: MutableMap<String, String>,
        bookmarks: MutableList<Pair<String, ReaderBookmarkEntity>>,
        highlights: MutableList<Pair<String, ReaderHighlightEntity>>,
        sessions: MutableList<Pair<String, ReaderSessionEntity>>
    ) {
        val db = runCatching {
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        }.getOrElse {
            runCatching {
                SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            }.getOrNull()
        } ?: return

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
                            distinctBooks.add(key)
                            if (title.isNotBlank()) {
                                bookTitleByKey[key] = title
                                bookTitleByKey[ReaderBackupLineParsers.normalizeAlphanumericStem(key)] = title
                                val titleKey = ReaderBackupLineParsers.normalizeFileNameKey(title)
                                if (titleKey.isNotBlank()) distinctBooks.add(titleKey)
                            }
                        }
                    }
                }
            }

            // Notes table (Bookmarks + Highlights + Notes) — resilient across all Moon+ schema versions
            runCatching {
                db.rawQuery("SELECT * FROM notes", null).use { c ->
                    val colMap = HashMap<String, Int>(c.columnCount * 2)
                    for (i in 0 until c.columnCount) {
                        colMap[c.getColumnName(i).lowercase()] = i
                    }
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
                        distinctBooks.add(key)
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
                        val noteText = ReaderBackupLineParsers.normalizeMoonMultilineText(getStr("note"))
                        val origText = ReaderBackupLineParsers.normalizeMoonMultilineText(getStr("original"))
                        val underline = getIntOrZero("underline")
                        val strike = getIntOrZero("strikethrough")

                        if (bmText.isNotEmpty()) {
                            bookmarks.add(
                                key to ReaderBookmarkEntity(
                                    epubUri = "pending://$key",
                                    chapterIndex = chIdx,
                                    blockIndex = 0,
                                    scrollOffsetPx = posOffset,
                                    chapterTitle = "Chapter ${chIdx + 1}",
                                    snippet = bmText,
                                    createdAtMs = timeMs
                                )
                            )
                        }
                        if (origText.isNotEmpty() || noteText.isNotEmpty()) {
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
                                    selectedText = origText.ifBlank { noteText },
                                    style = style,
                                    colorArgb = colorArgb,
                                    noteText = noteText.takeIf { it.isNotBlank() },
                                    chapterTitle = "Chapter ${chIdx + 1}",
                                    createdAtMs = timeMs
                                )
                            )
                        }
                    }
                }
            }

            // Statistics table (Daily Reading History)
            runCatching {
                db.rawQuery("SELECT filename, dates FROM statistics", null).use { c ->
                    while (c.moveToNext()) {
                        val fn = c.getString(0).orEmpty()
                        val key = ReaderBackupLineParsers.normalizeFileNameKey(fn)
                        if (key.isBlank()) continue
                        distinctBooks.add(key)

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
            }
        } finally {
            runCatching { db.close() }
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
