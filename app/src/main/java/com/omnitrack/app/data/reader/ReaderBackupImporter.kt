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
        val leaf = decoded.replace('\\', '/').substringAfterLast('/').trim()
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
        if (payload.distinctBookKeys.isNotEmpty()) {
            runCatching {
                (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)
                    ?.preferenceManager
                    ?.setImportedBackupBookKeys(payload.distinctBookKeys)
            }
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
        if (payload.distinctBookKeys.isNotEmpty()) {
            runCatching {
                (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)
                    ?.preferenceManager
                    ?.setImportedBackupBookKeys(payload.distinctBookKeys)
            }
        }

        onProgress("Matching books with your Library…", 0.40f)
        val localEpubs = repository.getAllLocalEpubsOnce()
        val exactMap = localEpubs.associateBy { ReaderBackupLineParsers.normalizeFileNameKey(it.fileName) }
        val stemMap = localEpubs.associateBy { ReaderBackupLineParsers.normalizeAlphanumericStem(it.fileName) }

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

                // 1. SQLite mrbooks.db -> books, notes (bookmarks + highlights), statistics
                val dbEntry = findEntryBySuffix("databases/mrbooks.db")
                if (dbEntry != null) {
                    val dbFile = File(tempDir, "mrbooks.db")
                    zip.getInputStream(dbEntry).use { inp ->
                        FileOutputStream(dbFile).use { out -> inp.copyTo(out, 64 * 1024) }
                    }
                    readMrbooksDatabase(dbFile, distinctBooks, bookmarks, highlights, sessions)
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
        bookmarks: MutableList<Pair<String, ReaderBookmarkEntity>>,
        highlights: MutableList<Pair<String, ReaderHighlightEntity>>,
        sessions: MutableList<Pair<String, ReaderSessionEntity>>
    ) {
        val db = runCatching {
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        }.getOrNull() ?: return

        try {
            // Books table for accurate book count
            runCatching {
                db.rawQuery("SELECT filename FROM books", null).use { c ->
                    while (c.moveToNext()) {
                        val fn = c.getString(0).orEmpty()
                        val key = ReaderBackupLineParsers.normalizeFileNameKey(fn)
                        if (key.isNotBlank()) distinctBooks.add(key)
                    }
                }
            }

            // Build filename -> book title lookup from books table so renamed/abbreviated files still match
            val bookTitleByKey = HashMap<String, String>()
            runCatching {
                db.rawQuery("SELECT filename, lowerFilename, book FROM books", null).use { c ->
                    while (c.moveToNext()) {
                        val fn = c.getString(0).orEmpty()
                        val lfn = c.getString(1).orEmpty()
                        val title = c.getString(2).orEmpty().trim()
                        val key = ReaderBackupLineParsers.normalizeFileNameKey(fn.ifBlank { lfn })
                        if (key.isNotBlank() && title.isNotBlank()) {
                            bookTitleByKey[key] = title
                            bookTitleByKey[ReaderBackupLineParsers.normalizeAlphanumericStem(key)] = title
                        }
                    }
                }
            }

            // Notes table (Bookmarks + Highlights + Notes)
            runCatching {
                val notesCols = HashSet<String>()
                runCatching {
                    db.rawQuery("PRAGMA table_info(notes)", null).use { ti ->
                        val nameIdx = ti.getColumnIndex("name")
                        while (ti.moveToNext()) {
                            if (nameIdx >= 0) notesCols.add(ti.getString(nameIdx).orEmpty().lowercase())
                        }
                    }
                }
                val hasBookCol = "book" in notesCols
                val hasLowerFnCol = "lowerfilename" in notesCols
                val hasBakCol = "bak" in notesCols
                val selectSql = buildString {
                    append("SELECT filename, lastChapter, lastPosition, highlightLength, highlightColor, time, bookmark, note, original, underline, strikethrough")
                    if (hasBookCol) append(", book")
                    if (hasLowerFnCol) append(", lowerFilename")
                    if (hasBakCol) append(", bak")
                    append(" FROM notes")
                }
                db.rawQuery(selectSql, null).use { c ->
                    while (c.moveToNext()) {
                        var colIdx = 11
                        val bookCol = if (hasBookCol) c.getString(colIdx++).orEmpty().trim() else ""
                        val lowerFnCol = if (hasLowerFnCol) c.getString(colIdx++).orEmpty() else ""
                        val bakCol = if (hasBakCol) c.getString(colIdx).orEmpty().trim() else ""
                        val fn = c.getString(0).orEmpty().ifBlank { lowerFnCol }
                        val resolvedBookTitle = bookCol.ifBlank {
                            val k = ReaderBackupLineParsers.normalizeFileNameKey(fn)
                            bookTitleByKey[k] ?: bookTitleByKey[ReaderBackupLineParsers.normalizeAlphanumericStem(k)].orEmpty()
                        }
                        val key = ReaderBackupLineParsers.normalizeFileNameKey(fn.ifBlank { resolvedBookTitle })
                        if (key.isBlank()) continue
                        distinctBooks.add(key)

                        val chIdx = c.getInt(1).coerceAtLeast(0)
                        val posOffset = c.getInt(2).coerceAtLeast(0)
                        val hlLen = c.getInt(3).coerceAtLeast(0)
                        val rawColor = c.getLong(4).toInt()
                        val colorArgb = if ((rawColor ushr 24) == 0) (rawColor or 0xFF000000.toInt()) else rawColor
                        val timeMs = c.getLong(5).takeIf { it > 0L } ?: System.currentTimeMillis()
                        val bmText = c.getString(6)?.trim().orEmpty()
                        val noteText = c.getString(7)?.trim().orEmpty()
                        val origText = c.getString(8)?.trim().orEmpty()
                        val underline = c.getInt(9)
                        val strike = c.getInt(10)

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
