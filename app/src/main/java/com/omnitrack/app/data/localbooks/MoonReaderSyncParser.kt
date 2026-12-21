package com.omnitrack.app.data.localbooks

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class MoonSyncResult(
    val matchedBooks: Int,
    val updatedEntries: Int,
    val sourceSummary: String,
    val shelfBooksFound: Int = 0
)

object MoonReaderSyncParser {

    private data class MoonParsedBundle(
        val records: List<MoonProgressRecord>,
        val shelfKeys: Set<String>,
        val bookShelvesByKey: Map<String, Set<String>>,
        val bookGroupsByKey: Map<String, Set<String>> = emptyMap(),
        val bookTitlesByKey: Map<String, String> = emptyMap(),
        val groupOrderByGroupName: Map<String, List<String>> = emptyMap()
    )

    /**
     * Parses Moon+ Reader's `bak1` / `groupBooks` newline-delimited list while preserving
     * exact manual order and stripping `#@#` (`MANUAL_SORT_TAG`) markers.
     */
    fun parseMoonGroupMemberOrder(rawList: String): List<String> {
        if (rawList.isBlank()) return emptyList()
        val tokens = if ('\n' in rawList) rawList.split('\n') else rawList.split('|', ';')
        val ordered = LinkedHashSet<String>()
        for (raw in tokens) {
            val cleaned = raw
                .replace("#@#", "")
                .trim()
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .trim()
            if (cleaned.isBlank()) continue
            val key = normalizeMoonBookKey(cleaned)
            if (key.isNotBlank() && !GENERIC_VOL_KEY_REGEX.matches(key)) {
                ordered.add(key)
            }
        }
        return ordered.toList()
    }

    private const val MOON_SHELF_CACHE_FILE = "moon_shelf_books.json"
    private const val MAX_TEXT_BYTES = 2 * 1024 * 1024
    private const val MAX_SYNC_BYTES = 4 * 1024 * 1024
    private const val MAX_PO_BYTES = 32 * 1024

    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}]+""")
    private val PERCENT_REGEX = Regex("""(\d{1,3}(?:\.\d{1,2})?)%""")
    private val STATS_PERCENT_REGEX = Regex("""#(\d{1,3}(?:\.\d{1,2})?)%""")
    private val EPUB_FILENAME_REGEX = Regex("""([^/\\:*?"<>|\r\n]+\.epub)""", RegexOption.IGNORE_CASE)
    private val CHAPTER_AT_REGEX = Regex("""(?:^|[#*:,@\s])(\d+)@\d+""")
    private val PO_CHAPTER_REGEX = Regex("""\*(\d+)@|^(\d+)[*@]""")
    private val XML_STRING_TAG_REGEX = Regex(
        """<string\s+name="([^"]+)"[^>]*>([^<]*)</string>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    private val PRIVACY_SENSITIVE_MARKERS = listOf(
        "dropbox.xml",
        "gdrive.xml",
        "webdav.xml",
        "ftp.xml",
        "options",
        "token",
        "auth",
        "oauth",
        "account",
        "credential",
        "password",
        "sync_account"
    )

    private fun isPrivacySensitiveEntry(path: String): Boolean {
        val lower = path.lowercase()
        return PRIVACY_SENSITIVE_MARKERS.any { lower.contains(it) }
    }

    fun loadMoonShelfBooks(context: Context): Set<String> {
        val file = File(context.filesDir, MOON_SHELF_CACHE_FILE)
        if (!file.exists()) return emptySet()
        return runCatching {
            file.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        }.getOrDefault(emptySet())
    }

    private fun saveMoonShelfBooks(context: Context, names: Set<String>, replace: Boolean = false) {
        if (names.isEmpty()) return
        runCatching {
            val existing = loadMoonShelfBooks(context)
            val target = if (replace) names else (existing + names)
            if (target == existing) return
            File(context.filesDir, MOON_SHELF_CACHE_FILE).writeText(target.joinToString("\n"))
        }
    }

    private val KNOWN_BOOK_EXT_REGEX = Regex(
        """\.(epub|pdf|mobi|azw3?|fb2|cbz|cbr|txt|djvu|docx?|rtf|html?|zip|rar|prc|lit|chm|po)$""",
        RegexOption.IGNORE_CASE
    )
    private val BRACKET_TAG_REGEX = Regex("""\[[^\]]*]|\([^)]*\)""")
    private val XML_SET_TAG_REGEX = Regex(
        """<set\s+name="([^"]+)"[^>]*>(.*?)</set>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val XML_PLAIN_STRING_REGEX = Regex(
        """<string[^>]*>([^<]*)</string>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val TRAILING_NUM_REGEX = Regex("""(\d+(?:\.\d+)?)\s*$""")

    internal fun normalizeMoonBookKey(rawFileName: String): String {
        val leaf = rawFileName.substringAfterLast('/').substringAfterLast('\\').trim()
        val decoded = if ('%' in leaf) {
            runCatching { java.net.URLDecoder.decode(leaf.replace("+", "%2B"), "UTF-8") }.getOrDefault(leaf)
        } else leaf
        var stripped = decoded.trim()
        repeat(2) {
            val next = KNOWN_BOOK_EXT_REGEX.replace(stripped, "").trim()
            if (next == stripped) return@repeat
            stripped = next
        }
        return stripped.lowercase().replace(NON_ALNUM_REGEX, " ").trim()
    }

    private fun buildMoonMatchKeys(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val primary = normalizeMoonBookKey(raw)
        if (primary.isBlank()) return emptyList()
        val keys = LinkedHashSet<String>()
        keys.add(primary)
        val compact = primary.replace(" ", "")
        if (compact.length >= 6) keys.add(compact)
        val noBracketsRaw = BRACKET_TAG_REGEX.replace(raw, " ")
        val noBrackets = normalizeMoonBookKey(noBracketsRaw)
        if (noBrackets.length >= 4 && noBrackets != primary) {
            keys.add(noBrackets)
            val nbCompact = noBrackets.replace(" ", "")
            if (nbCompact.length >= 6) keys.add(nbCompact)
        }
        return keys.toList()
    }

    private fun looksLikeBookRef(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isBlank()) return false
        val lower = clean.lowercase()
        return '/' in clean || '\\' in clean ||
            KNOWN_BOOK_EXT_REGEX.containsMatchIn(lower)
    }

    private fun parsePopGroupXml(xml: String): Map<String, Set<String>> {
        val ignored = setOf("", "null", "none", "unclassified", "default", "0", "all", "all books")
        val result = HashMap<String, MutableSet<String>>()
        var entryCount = 0

        XML_STRING_TAG_REGEX.findAll(xml).forEach { m ->
            entryCount++
            val name = unescapeXml(m.groupValues[1]).trim()
            val value = unescapeXml(m.groupValues[2]).trim()
            if (name.isBlank() || value.isBlank()) return@forEach
            if (looksLikeBookRef(name) && isLikelyMoonGroupLabel(value, ignored)) {
                val cleanGroup = value.trim().trim('#', '"', '\'').trim()
                buildMoonMatchKeys(name).forEach { k ->
                    result.getOrPut(k) { LinkedHashSet() }.add(cleanGroup)
                }
            } else if (looksLikeBookRef(value) && isLikelyMoonGroupLabel(name, ignored)) {
                val cleanGroup = name.trim().trim('#', '"', '\'').trim()
                value.split('\n', '|', ';', '#').forEach { part ->
                    val cleanPart = part.trim()
                    if (cleanPart.isNotBlank()) {
                        buildMoonMatchKeys(cleanPart).forEach { k ->
                            result.getOrPut(k) { LinkedHashSet() }.add(cleanGroup)
                        }
                    }
                }
            }
        }

        XML_SET_TAG_REGEX.findAll(xml).forEach { m ->
            entryCount++
            val setName = unescapeXml(m.groupValues[1]).trim()
            val body = m.groupValues[2]
            if (isLikelyMoonGroupLabel(setName, ignored)) {
                val cleanGroup = setName.trim().trim('#', '"', '\'').trim()
                XML_PLAIN_STRING_REGEX.findAll(body).forEach { itemMatch ->
                    val member = unescapeXml(itemMatch.groupValues[1]).trim()
                    if (member.isNotBlank()) {
                        buildMoonMatchKeys(member).forEach { k ->
                            result.getOrPut(k) { LinkedHashSet() }.add(cleanGroup)
                        }
                    }
                }
            }
        }

        com.omnitrack.app.util.AppLogger.i(
            "MoonReader",
            "pop_group.xml parsed: entries=$entryCount, mappedKeys=${result.size}"
        )
        return result
    }

    private data class MoonProgressRecord(
        val fileName: String,
        val percent: Float,
        val chapterIndex: Int? = null,
        val lastReadMs: Long = System.currentTimeMillis()
    )

    /**
     * Reads progress & shelf books from a Moon+ Reader Pro `.Moon+` folder
     * (ZLIB/JSON books.sync, Cache .po files, and newest Backup .mrpro / .backup).
     */
    suspend fun syncFromMoonFolder(
        context: Context,
        folderUriString: String,
        repository: MediaRepository,
        preferenceManager: PreferenceManager? = null
    ): MoonSyncResult = withContext(Dispatchers.IO) {
        com.omnitrack.app.data.sync.GlobalSyncStatusManager.start(
            id = "moon_reader_sync",
            label = "Syncing Moon+ Reader Pro"
        )
        try {
            val treeUri = Uri.parse(folderUriString)
            val rootDocId = runCatching {
                if (DocumentsContract.isDocumentUri(context, treeUri)) {
                    DocumentsContract.getDocumentId(treeUri)
                } else {
                    DocumentsContract.getTreeDocumentId(treeUri)
                }
            }.getOrNull() ?: return@withContext MoonSyncResult(0, 0, "Invalid Moon+ folder", 0)

        val records = mutableListOf<MoonProgressRecord>()
        val allShelfKeys = LinkedHashSet<String>()
        val allBookShelvesByKey = HashMap<String, MutableSet<String>>()
        val allBookGroupsByKey = HashMap<String, MutableSet<String>>()
        val allBookTitlesByKey = LinkedHashMap<String, String>()
        val allGroupOrderByGroupName = LinkedHashMap<String, MutableList<String>>()
        var newestMrpro: Pair<Uri, Long>? = null
        val sourcesUsed = mutableListOf<String>()

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        val queue = ArrayDeque<String>()
        queue.add(rootDocId)
        val skippedDirNames = setOf(
            "android", ".thumbnails", "dcim", "pictures", "movies",
            "music", "podcasts", "alarms", "notifications", "ringtones", ".trash", ".git"
        )
        var depth = 0
        var visitedDirs = 0
        var queryErrors = 0
        var lastError: String? = null
        while (queue.isNotEmpty() && depth < 5 && visitedDirs < 80) {
            val levelCount = queue.size
            repeat(levelCount) {
                if (visitedDirs >= 80) return@repeat
                val dirId = queue.removeFirst()
                visitedDirs++
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId)
                val queryOutcome = runCatching {
                    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                        val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                        while (cursor.moveToNext()) {
                            val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                            val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                            val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                            val mod = if (modIdx >= 0) cursor.getLong(modIdx) else 0L
                            val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR ||
                                mime.contains("folder", ignoreCase = true)
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            when {
                                isDir -> {
                                    if (name.lowercase() !in skippedDirNames && queue.size + visitedDirs < 80) {
                                        queue.add(docId)
                                    }
                                }
                                name.equals("books.sync", ignoreCase = true) -> {
                                    val (parsedRecs, parsedShelf) = parseBooksSyncFile(context, docUri, mod)
                                    if (parsedRecs.isNotEmpty() || parsedShelf.isNotEmpty()) {
                                        records.addAll(parsedRecs)
                                        allShelfKeys.addAll(parsedShelf)
                                        sourcesUsed.add("books.sync")
                                    }
                                }
                                name.equals("positions10.xml", ignoreCase = true) -> {
                                    val xml = runCatching {
                                        context.contentResolver.openInputStream(docUri)?.bufferedReader()?.use { it.readText() }
                                    }.getOrNull().orEmpty()
                                    val (xmlRecs, xmlShelf) = parsePositionsXml(xml, mod)
                                    if (xmlRecs.isNotEmpty() || xmlShelf.isNotEmpty()) {
                                        records.addAll(xmlRecs)
                                        allShelfKeys.addAll(xmlShelf)
                                        sourcesUsed.add("positions10.xml")
                                    }
                                }
                                name.equals("mrbooks.db", ignoreCase = true) -> {
                                    val tmpDb = File(context.cacheDir, "omnitrack_moon_loose_${System.currentTimeMillis()}.db")
                                    try {
                                        context.contentResolver.openInputStream(docUri)?.use { input ->
                                            tmpDb.outputStream().use { out -> input.copyTo(out) }
                                        }
                                        if (tmpDb.exists() && tmpDb.length() > 0L) {
                                            val dbBundle = readMoonSqliteReadOnly(tmpDb, mod)
                                            if (dbBundle.records.isNotEmpty() || dbBundle.shelfKeys.isNotEmpty()) {
                                                records.addAll(dbBundle.records)
                                                allShelfKeys.addAll(dbBundle.shelfKeys)
                                                dbBundle.bookShelvesByKey.forEach { (k, v) ->
                                                    allBookShelvesByKey.getOrPut(k) { LinkedHashSet() }.addAll(v)
                                                }
                                                dbBundle.bookGroupsByKey.forEach { (k, v) ->
                                                    allBookGroupsByKey.getOrPut(k) { LinkedHashSet() }.addAll(v)
                                                }
                                                sourcesUsed.add("mrbooks.db")
                                            }
                                        }
                                    } catch (_: Exception) {
                                    } finally {
                                        runCatching { tmpDb.delete() }
                                    }
                                }
                                name.endsWith(".po", ignoreCase = true) -> {
                                    parsePoFile(context, docUri, name, mod)?.let { rec ->
                                        records.add(rec)
                                        normalizeMoonBookKey(rec.fileName).takeIf { it.isNotBlank() }?.let { allShelfKeys.add(it) }
                                        sourcesUsed.add(".po")
                                    }
                                }
                                name.endsWith(".mrpro", ignoreCase = true) || name.endsWith(".backup", ignoreCase = true) -> {
                                    if (newestMrpro == null || mod > newestMrpro!!.second) {
                                        newestMrpro = docUri to mod
                                    }
                                }
                            }
                        }
                    }
                }
                queryOutcome.onFailure { err ->
                    queryErrors++
                    lastError = err.message ?: err.javaClass.simpleName
                }
            }
            depth++
        }

        newestMrpro?.let { (mrproUri, mod) ->
            val backupBundle = parseMrproZip(context, mrproUri, mod)
            if (backupBundle.records.isNotEmpty() || backupBundle.shelfKeys.isNotEmpty()) {
                records.addAll(backupBundle.records)
                allShelfKeys.addAll(backupBundle.shelfKeys)
                backupBundle.bookShelvesByKey.forEach { (k, v) ->
                    allBookShelvesByKey.getOrPut(k) { LinkedHashSet() }.addAll(v)
                }
                backupBundle.bookGroupsByKey.forEach { (k, v) ->
                    allBookGroupsByKey.getOrPut(k) { LinkedHashSet() }.addAll(v)
                }
                allBookTitlesByKey.putAll(backupBundle.bookTitlesByKey)
                backupBundle.groupOrderByGroupName.forEach { (g, list) ->
                    val existing = allGroupOrderByGroupName.getOrPut(g) { ArrayList() }
                    list.forEach { if (it !in existing) existing.add(it) }
                }
                sourcesUsed.add("backup (.mrpro)")
            }
        }

        if (records.isEmpty() && allShelfKeys.isEmpty() && queryErrors > 0) {
            return@withContext MoonSyncResult(
                matchedBooks = 0,
                updatedEntries = 0,
                sourceSummary = "Could not read folder (${lastError ?: "cloud/permission error"}). Try re-linking or importing your .mrpro / cloud.backup file directly.",
                shelfBooksFound = 0
            )
        }

        if (allShelfKeys.isNotEmpty()) {
            saveMoonShelfBooks(context, allShelfKeys, replace = true)
        }

            applyRecordsToLibrary(
                records = records,
                repository = repository,
                sourceSummary = sourcesUsed.distinct().joinToString(" + ").ifBlank { ".Moon+" },
                shelfBooksFound = allShelfKeys.size,
                bookShelvesByKey = allBookShelvesByKey,
                bookGroupsByKey = allBookGroupsByKey,
                bookTitlesByKey = allBookTitlesByKey,
                groupOrderByGroupName = allGroupOrderByGroupName,
                preferenceManager = preferenceManager
            )
        } finally {
            com.omnitrack.app.data.sync.GlobalSyncStatusManager.finish("moon_reader_sync")
        }
    }

    /**
     * Reads progress & shelf list directly from a user-selected `.mrpro` or `cloud.backup` file
     * (works with local storage or Google Drive). Privacy-sensitive preference XMLs are strictly skipped.
     */
    suspend fun syncFromMrproFile(
        context: Context,
        mrproUri: Uri,
        repository: MediaRepository,
        preferenceManager: PreferenceManager? = null
    ): MoonSyncResult = withContext(Dispatchers.IO) {
        com.omnitrack.app.data.sync.GlobalSyncStatusManager.start(
            id = "moon_reader_sync",
            label = "Importing Moon+ backup"
        )
        try {
            val bundle = parseMrproZip(context, mrproUri, System.currentTimeMillis())
            if (bundle.shelfKeys.isNotEmpty()) {
                saveMoonShelfBooks(context, bundle.shelfKeys, replace = true)
            }
            applyRecordsToLibrary(
                records = bundle.records,
                repository = repository,
                sourceSummary = ".mrpro backup",
                shelfBooksFound = bundle.shelfKeys.size,
                bookShelvesByKey = bundle.bookShelvesByKey,
                bookGroupsByKey = bundle.bookGroupsByKey,
                bookTitlesByKey = bundle.bookTitlesByKey,
                groupOrderByGroupName = bundle.groupOrderByGroupName,
                preferenceManager = preferenceManager
            )
        } finally {
            com.omnitrack.app.data.sync.GlobalSyncStatusManager.finish("moon_reader_sync")
        }
    }

    private fun parseBooksSyncFile(
        context: Context,
        uri: Uri,
        modMs: Long
    ): Pair<List<MoonProgressRecord>, Set<String>> {
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { readBoundedBytes(it, MAX_SYNC_BYTES) }
        }.getOrNull() ?: return emptyList<MoonProgressRecord>() to emptySet()
        return parseBooksSyncBytes(bytes, modMs)
    }

    private fun parseBooksSyncBytes(
        bytes: ByteArray,
        modMs: Long
    ): Pair<List<MoonProgressRecord>, Set<String>> {
        if (bytes.isEmpty()) return emptyList<MoonProgressRecord>() to emptySet()
        val text = runCatching {
            InflaterInputStream(bytes.inputStream()).use { inf ->
                readBoundedBytes(inf, MAX_SYNC_BYTES).toString(Charsets.UTF_8)
            }
        }.getOrElse {
            bytes.toString(Charsets.UTF_8)
        }.trim()
        if (text.isBlank()) return emptyList<MoonProgressRecord>() to emptySet()

        val records = mutableListOf<MoonProgressRecord>()
        val shelfKeys = LinkedHashSet<String>()

        if (text.startsWith("[") || text.startsWith("{")) {
            val parsedJson = runCatching {
                val arr: JSONArray? = when {
                    text.startsWith("[") -> JSONArray(text)
                    else -> {
                        val root = JSONObject(text)
                        root.optJSONArray("books") ?: root.optJSONArray("items") ?: JSONArray().put(root)
                    }
                }
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val rawFile = obj.optString("filename").ifBlank {
                            obj.optString("file").ifBlank { obj.optString("path") }
                        }.trim()
                        val bookTitle = obj.optString("bookName").ifBlank {
                            obj.optString("book").ifBlank { obj.optString("title") }
                        }.trim()
                        val cleanFile = rawFile.substringAfterLast('/').substringAfterLast('\\').trim()
                        if (cleanFile.isNotBlank()) {
                            normalizeMoonBookKey(cleanFile).takeIf { it.isNotBlank() }?.let { shelfKeys.add(it) }
                        }
                        if (bookTitle.isNotBlank()) {
                            normalizeMoonBookKey(bookTitle).takeIf { it.isNotBlank() }?.let { shelfKeys.add(it) }
                        }
                        val posRaw = obj.optString("lastPosition").ifBlank { obj.optString("percent") }
                        val pct = parseFlexiblePercent(posRaw)
                        val targetName = cleanFile.ifBlank { bookTitle }
                        if (pct != null && targetName.isNotBlank()) {
                            val ch = CHAPTER_AT_REGEX.find(posRaw)?.groupValues?.getOrNull(1)?.toIntOrNull()
                            records.add(MoonProgressRecord(targetName, pct, ch, modMs))
                        }
                    }
                }
                true
            }.getOrDefault(false)
            if (parsedJson && (shelfKeys.isNotEmpty() || records.isNotEmpty())) {
                return records to shelfKeys
            }
        }

        // Plain-text fallback
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isBlank()) return@forEach
            val epubMatch = EPUB_FILENAME_REGEX.find(line) ?: return@forEach
            val fileName = epubMatch.groupValues[1].trim()
            normalizeMoonBookKey(fileName).takeIf { it.isNotBlank() }?.let { shelfKeys.add(it) }
            val pctMatch = PERCENT_REGEX.find(line)
            val pct = pctMatch?.groupValues?.getOrNull(1)?.toFloatOrNull()?.coerceIn(0f, 100f)
                ?: return@forEach
            val chIdx = CHAPTER_AT_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()
            records.add(MoonProgressRecord(fileName = fileName, percent = pct, chapterIndex = chIdx, lastReadMs = modMs))
        }
        return records to shelfKeys
    }

    private fun parsePoFile(context: Context, uri: Uri, poFileName: String, modMs: Long): MoonProgressRecord? {
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                readBoundedBytes(it, MAX_PO_BYTES).toString(Charsets.UTF_8)
            }.orEmpty()
        }.getOrDefault("")
        return parsePoContent(poFileName, text, modMs)
    }

    private fun parsePoContent(poFileName: String, text: String, modMs: Long): MoonProgressRecord? {
        if (text.isBlank()) return null
        val bookName = poFileName.substringAfterLast('/')
            .removeSuffix(".po")
            .removeSuffix(".PO")
            .trim()
        if (bookName.isBlank()) return null
        val pct = PERCENT_REGEX.find(text)
            ?.groupValues?.getOrNull(1)?.toFloatOrNull()?.coerceIn(0f, 100f)
            ?: return null
        val chMatch = PO_CHAPTER_REGEX.find(text.trim())
        val chIdx = (chMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: chMatch?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() })?.toIntOrNull()
        return MoonProgressRecord(fileName = bookName, percent = pct, chapterIndex = chIdx, lastReadMs = modMs)
    }

    private fun parsePositionsXml(
        xml: String,
        modMs: Long
    ): Pair<List<MoonProgressRecord>, Set<String>> {
        if (xml.isBlank()) return emptyList<MoonProgressRecord>() to emptySet()
        val records = mutableListOf<MoonProgressRecord>()
        val shelfKeys = LinkedHashSet<String>()
        XML_STRING_TAG_REGEX.findAll(xml).forEach { m ->
            val rawName = unescapeXml(m.groupValues[1]).trim()
            val rawVal = unescapeXml(m.groupValues[2]).trim()
            if (rawName.isBlank() || rawVal.isBlank()) return@forEach
            val fileName = rawName.substringAfterLast('/').substringAfterLast('\\').trim()
            if (fileName.isBlank()) return@forEach
            val pct = PERCENT_REGEX.find(rawVal)
                ?.groupValues?.getOrNull(1)?.toFloatOrNull()?.coerceIn(0f, 100f)
                ?: return@forEach
            val chIdx = PO_CHAPTER_REGEX.find(rawVal)?.let { cm ->
                (cm.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: cm.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() })?.toIntOrNull()
            } ?: CHAPTER_AT_REGEX.find(rawVal)?.groupValues?.getOrNull(1)?.toIntOrNull()
            normalizeMoonBookKey(fileName).takeIf { it.isNotBlank() }?.let { shelfKeys.add(it) }
            records.add(MoonProgressRecord(fileName = fileName, percent = pct, chapterIndex = chIdx, lastReadMs = modMs))
        }
        return records to shelfKeys
    }

    private fun unescapeXml(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")

    /**
     * 2-pass `.mrpro` / `cloud.backup` ZIP reader matching Moon+ Reader's `MyZip_Java` format:
     * Pass 1 reads `*_names.list` (1-based line N -> `N.tag`).
     * Pass 2 resolves every entry via that map, skips all privacy-sensitive files, and extracts
     * `mrbooks.db`, `positions10.xml`, `books.sync`, and `.po` records.
     */
    private fun parseMrproZip(
        context: Context,
        uri: Uri,
        modMs: Long
    ): MoonParsedBundle {
        val records = mutableListOf<MoonProgressRecord>()
        val shelfKeys = LinkedHashSet<String>()
        val bookShelvesByKey = HashMap<String, MutableSet<String>>()
        val bookGroupsByKey = HashMap<String, MutableSet<String>>()
        val bookTitlesByKey = LinkedHashMap<String, String>()
        val groupOrderByGroupName = LinkedHashMap<String, MutableList<String>>()
        val tempDbFile = File(context.cacheDir, "omnitrack_mrpro_tmp_${System.currentTimeMillis()}.db")
        try {
            // Pass 1: read *_names.list mapping (1-based line N -> "N.tag")
            val tagToPath = HashMap<String, String>()
            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(BufferedInputStream(raw, 16384)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val lower = entry.name.lowercase()
                        if (!entry.isDirectory && (lower.endsWith("_names.list") || lower.endsWith("names.list"))) {
                            val listText = readBoundedBytes(zis, MAX_TEXT_BYTES).toString(Charsets.UTF_8)
                            var lineNum = 0
                            listText.lineSequence().forEach { line ->
                                lineNum++
                                val cleaned = line.trim()
                                if (cleaned.isNotEmpty()) {
                                    tagToPath["$lineNum.tag"] = cleaned
                                }
                            }
                            val nonSensitiveBasenames = tagToPath.values
                                .filterNot { isPrivacySensitiveEntry(it) }
                                .map { it.substringAfterLast('/').substringAfterLast('\\') }
                                .filter { b ->
                                    val l = b.lowercase()
                                    l.endsWith(".db") || l.endsWith(".xml") || l.endsWith(".json") || l.endsWith(".list") || l.endsWith(".sync")
                                }
                                .distinct()
                                .take(25)
                            if (nonSensitiveBasenames.isNotEmpty()) {
                                com.omnitrack.app.util.AppLogger.i(
                                    "MoonReader",
                                    "mrpro non-sensitive files: ${nonSensitiveBasenames.joinToString(", ")}"
                                )
                            }
                            break
                        }
                        entry = zis.nextEntry
                    }
                }
            }

            // Pass 2: extract mrbooks.db, positions10.xml, books.sync, and .po files (strictly skipping sensitive XMLs)
            var foundExactMrbooksDb = false
            var bestFallbackDbSize = 0L
            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(BufferedInputStream(raw, 16384)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val entryBase = entry.name.substringAfterLast('/')
                            val mappedPath = tagToPath[entryBase] ?: entry.name
                            if (!isPrivacySensitiveEntry(mappedPath)) {
                                val lower = mappedPath.lowercase()
                                when {
                                    lower.endsWith("mrbooks.db") -> {
                                        copyStreamToFile(zis, tempDbFile)
                                        foundExactMrbooksDb = true
                                    }
                                    lower.endsWith("positions10.xml") || lower.contains("shared_prefs/positions") -> {
                                        val xml = readBoundedBytes(zis, MAX_TEXT_BYTES).toString(Charsets.UTF_8)
                                        val (posRecs, posShelf) = parsePositionsXml(xml, modMs)
                                        records.addAll(posRecs)
                                        shelfKeys.addAll(posShelf)
                                    }
                                    lower.endsWith("pop_group.xml") -> {
                                        val xml = readBoundedBytes(zis, MAX_TEXT_BYTES).toString(Charsets.UTF_8)
                                        val popGroups = parsePopGroupXml(xml)
                                        popGroups.forEach { (k, groups) ->
                                            bookGroupsByKey.getOrPut(k) { LinkedHashSet() }.addAll(groups)
                                        }
                                    }
                                    lower.endsWith("books.sync") -> {
                                        val bytes = readBoundedBytes(zis, MAX_SYNC_BYTES)
                                        val (syncRecs, syncShelf) = parseBooksSyncBytes(bytes, modMs)
                                        records.addAll(syncRecs)
                                        shelfKeys.addAll(syncShelf)
                                    }
                                    lower.endsWith(".po") -> {
                                        val text = readBoundedBytes(zis, MAX_PO_BYTES).toString(Charsets.UTF_8)
                                        parsePoContent(mappedPath.substringAfterLast('/'), text, modMs)?.let { rec ->
                                            records.add(rec)
                                            normalizeMoonBookKey(rec.fileName).takeIf { it.isNotBlank() }?.let { shelfKeys.add(it) }
                                        }
                                    }
                                    !foundExactMrbooksDb && (lower.endsWith(".db") || entryBase.endsWith(".tag", ignoreCase = true)) -> {
                                        // Fallback if *_names.list was absent: inspect first 16 bytes for SQLite header
                                        val header = ByteArray(16)
                                        val readHeader = readFullyUpTo(zis, header)
                                        if (readHeader == 16 && header.contentEquals(SQLITE_HEADER)) {
                                            val candidate = File(context.cacheDir, "omnitrack_mrpro_cand_${System.currentTimeMillis()}.db")
                                            try {
                                                FileOutputStream(candidate).use { fos ->
                                                    fos.write(header, 0, readHeader)
                                                    val buf = ByteArray(8192)
                                                    while (true) {
                                                        val r = zis.read(buf)
                                                        if (r <= 0) break
                                                        fos.write(buf, 0, r)
                                                    }
                                                }
                                                if (candidate.length() > bestFallbackDbSize) {
                                                    bestFallbackDbSize = candidate.length()
                                                    if (tempDbFile.exists()) tempDbFile.delete()
                                                    candidate.renameTo(tempDbFile)
                                                }
                                            } finally {
                                                if (candidate.exists()) runCatching { candidate.delete() }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        entry = zis.nextEntry
                    }
                }
            }

            if (tempDbFile.exists() && tempDbFile.length() > 0L) {
                val dbBundle = readMoonSqliteReadOnly(tempDbFile, modMs)
                records.addAll(dbBundle.records)
                shelfKeys.addAll(dbBundle.shelfKeys)
                dbBundle.bookShelvesByKey.forEach { (k, v) ->
                    bookShelvesByKey.getOrPut(k) { LinkedHashSet() }.addAll(v)
                }
                dbBundle.bookGroupsByKey.forEach { (k, v) ->
                    bookGroupsByKey.getOrPut(k) { LinkedHashSet() }.addAll(v)
                }
                bookTitlesByKey.putAll(dbBundle.bookTitlesByKey)
                dbBundle.groupOrderByGroupName.forEach { (g, list) ->
                    val existing = groupOrderByGroupName.getOrPut(g) { ArrayList() }
                    list.forEach { if (it !in existing) existing.add(it) }
                }
            }
            for (rec in records) {
                normalizeMoonBookKey(rec.fileName).takeIf { it.isNotBlank() }?.let { shelfKeys.add(it) }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { tempDbFile.delete() }
        }
        return MoonParsedBundle(records, shelfKeys, bookShelvesByKey, bookGroupsByKey, bookTitlesByKey, groupOrderByGroupName)
    }

    private fun isLikelyMoonGroupLabel(raw: String, ignored: Set<String>): Boolean {
        val clean = raw.trim().trim('#', '"', '\'').trim()
        if (clean.length !in 2..80) return false
        val lower = clean.lowercase()
        if (lower in ignored || lower == "true" || lower == "false") return false
        if (clean.toDoubleOrNull() != null) return false
        if (clean.startsWith("/") || clean.contains(":/") || clean.contains('\\') || clean.contains('@')) return false
        if (lower.contains("/storage/") || lower.contains("/emulated/") || lower.contains("/sdcard/") || lower.contains("/android/")) return false
        if (lower.startsWith("http://") || lower.startsWith("https://")) return false
        if (clean.startsWith("{") || clean.startsWith("[") || clean.startsWith("<")) return false
        if (KNOWN_BOOK_EXT_REGEX.containsMatchIn(lower) || lower.endsWith(".jpg") || lower.endsWith(".png")) return false
        if (Regex("""^\d{4}[-/]\d{2}[-/]\d{2}""").containsMatchIn(clean)) return false
        return true
    }

    private fun readMoonSqliteReadOnly(dbFile: File, fallbackModMs: Long): MoonParsedBundle {
        val out = mutableListOf<MoonProgressRecord>()
        val shelfKeys = LinkedHashSet<String>()
        val bookShelvesByKey = HashMap<String, MutableSet<String>>()
        val bookGroupsByKey = HashMap<String, MutableSet<String>>()
        val bookTitlesByKey = LinkedHashMap<String, String>()
        val groupOrderByGroupName = LinkedHashMap<String, MutableList<String>>()
        var db: SQLiteDatabase? = null
        try {
            db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            val tables = mutableListOf<String>()
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                while (c.moveToNext()) tables.add(c.getString(0))
            }

            // Log non-sensitive table/column schema only (zero user data/paths/tokens)
            val schemaSummary = tables.mapNotNull { tbl ->
                runCatching {
                    val cols = mutableListOf<String>()
                    db.rawQuery("PRAGMA table_info(\"$tbl\")", null).use { ci ->
                        val nIdx = ci.getColumnIndex("name")
                        while (ci.moveToNext()) {
                            if (nIdx >= 0) cols.add(ci.getString(nIdx))
                        }
                    }
                    "$tbl(${cols.joinToString(",")})"
                }.getOrNull()
            }
            com.omnitrack.app.util.AppLogger.i(
                "MoonReader",
                "mrbooks.db schema: ${schemaSummary.joinToString(" | ")}"
            )

            val ignoredShelves = setOf("", "null", "none", "unclassified", "default", "0", "all", "all books")

            // 1. Explicit Moon+ `books` table: every book currently on the user's shelf + custom groups
            if (tables.any { it.equals("books", ignoreCase = true) }) {
                runCatching {
                    val bookCols = mutableListOf<String>()
                    db.rawQuery("PRAGMA table_info(\"books\")", null).use { ci ->
                        val nIdx = ci.getColumnIndex("name")
                        while (ci.moveToNext()) {
                            if (nIdx >= 0) bookCols.add(ci.getString(nIdx))
                        }
                    }
                    // Strictly read ONLY explicit user-created Moon+ group/bookshelf columns.
                    // Never read `category` or `tag`/`tags` — those contain raw embedded EPUB metadata/subject tags.
                    val shelfColNames = bookCols.filter { col ->
                        val lower = col.lowercase()
                        lower == "groupname" || lower == "bookshelf" ||
                            lower == "shelf" || lower == "shelves" || lower == "customshelf"
                    }
                    val colDistinctCounts = HashMap<String, MutableSet<String>>()
                    var bak2RowsCount = 0
                    val inspectCols = bookCols.filter { col ->
                        val l = col.lowercase()
                        l !in setOf("_id", "book", "filename", "lowerfilename", "author", "description", "thumbfile", "coverfile", "addtime", "lastchapter", "lastposition")
                    }
                    db.rawQuery("SELECT * FROM books", null).use { c ->
                        val bookIdx = c.getColumnIndex("book")
                        val fileIdx = c.getColumnIndex("filename")
                        val lowerIdx = c.getColumnIndex("lowerFilename")
                        val favIdx = c.getColumnIndex("favorite")
                        val bak1Idx = c.getColumnIndex("bak1")
                        val bak2Idx = c.getColumnIndex("bak2")
                        val groupNameIdx = c.getColumnIndex("groupName").takeIf { it >= 0 }
                            ?: c.getColumnIndex("groupname").takeIf { it >= 0 }
                            ?: -1
                        val groupBooksIdx = c.getColumnIndex("groupBooks").takeIf { it >= 0 }
                            ?: c.getColumnIndex("groupbooks").takeIf { it >= 0 }
                            ?: -1
                        val shelfColIndices = shelfColNames.mapNotNull { name ->
                            c.getColumnIndex(name).takeIf { it >= 0 }
                        }
                        val inspectColIndices = inspectCols.mapNotNull { name ->
                            c.getColumnIndex(name).takeIf { it >= 0 }?.let { name to it }
                        }
                        while (c.moveToNext()) {
                            for ((colName, cIdx) in inspectColIndices) {
                                val v = runCatching { c.getString(cIdx) }.getOrNull()?.trim().orEmpty()
                                if (v.isNotEmpty() && v != "0" && v != "null") {
                                    colDistinctCounts.getOrPut(colName) { HashSet() }.add(v.take(64))
                                }
                            }
                            val rawTitle = if (bookIdx >= 0) c.getString(bookIdx).orEmpty().trim() else ""
                            val rawFile = if (fileIdx >= 0) c.getString(fileIdx).orEmpty().trim() else ""
                            val rawLower = if (lowerIdx >= 0) c.getString(lowerIdx).orEmpty().trim() else ""
                            val bestFile = rawFile.ifBlank { rawLower }
                            val fileKey = bestFile.takeIf { it.isNotBlank() }?.let { normalizeMoonBookKey(it) }?.takeIf { it.isNotBlank() }
                            val titleKey = rawTitle.takeIf { it.isNotBlank() }?.let { normalizeMoonBookKey(it) }?.takeIf { it.isNotBlank() }
                            if (fileKey != null) shelfKeys.add(fileKey)
                            if (titleKey != null) shelfKeys.add(titleKey)
                            if (rawTitle.isNotBlank() && bestFile.isNotBlank()) {
                                val exactFnKey = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(bestFile)
                                val stemFnKey = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeAlphanumericStem(bestFile)
                                if (exactFnKey.isNotBlank()) bookTitlesByKey[exactFnKey] = rawTitle
                                if (stemFnKey.length >= 2) bookTitlesByKey[stemFnKey] = rawTitle
                            }

                            val rowKeys = LinkedHashSet<String>()
                            if (rawFile.isNotBlank()) rowKeys.addAll(buildMoonMatchKeys(rawFile))
                            if (rawLower.isNotBlank() && !rawLower.equals(rawFile, ignoreCase = true)) {
                                rowKeys.addAll(buildMoonMatchKeys(rawLower))
                            }
                            if (rawTitle.isNotBlank()) rowKeys.addAll(buildMoonMatchKeys(rawTitle))

                            // A. Moon+ Custom Shelves / Favorites (`favorite` column -> OmniTrack Categories)
                            if (favIdx >= 0 && rowKeys.isNotEmpty()) {
                                val rawFav = runCatching { c.getString(favIdx) }.getOrNull().orEmpty().trim()
                                if (rawFav.isNotBlank() && rawFav != "0" && !rawFav.equals("false", true) && !rawFav.equals("null", true)) {
                                    val favShelves = LinkedHashSet<String>()
                                    if (rawFav == "1" || rawFav.equals("true", true)) {
                                        favShelves.add("Favorites")
                                    } else {
                                        rawFav.split(',', ';', '|', '\n').forEach { part ->
                                            val clean = part.trim().trim('#').trim()
                                            if (clean.length >= 2 && clean.lowercase() !in ignoredShelves && !clean.all { it.isDigit() }) {
                                                favShelves.add(clean)
                                            }
                                        }
                                    }
                                    if (favShelves.isNotEmpty()) {
                                        rowKeys.forEach { k ->
                                            bookShelvesByKey.getOrPut(k) { LinkedHashSet() }.addAll(favShelves)
                                        }
                                    }
                                }
                            }

                            // B. Moon+ Book Groups (`bak2` column -> OmniTrack Library Groups; `bak1` stores ordered groupBooks list)
                            if (bak2Idx >= 0 && rowKeys.isNotEmpty()) {
                                val rawVal = runCatching { c.getString(bak2Idx) }.getOrNull().orEmpty().trim()
                                if (rawVal.isNotBlank()) {
                                    val parsedGroups = LinkedHashSet<String>()
                                    rawVal.split('\n', '|', ';', ',').forEach { part ->
                                        val clean = part.trim().trim('#', '"', '\'').trim()
                                        if (isLikelyMoonGroupLabel(clean, ignoredShelves)) {
                                            parsedGroups.add(clean)
                                        }
                                    }
                                    if (parsedGroups.isNotEmpty()) {
                                        bak2RowsCount++
                                        rowKeys.forEach { k ->
                                            bookGroupsByKey.getOrPut(k) { LinkedHashSet() }.addAll(parsedGroups)
                                        }
                                        // Preserve Moon+ Reader's exact manual item order from `bak1` (BookDb.java:314)
                                        if (bak1Idx >= 0) {
                                            val rawOrderList = runCatching { c.getString(bak1Idx) }.getOrNull().orEmpty().trim()
                                            val orderedKeys = parseMoonGroupMemberOrder(rawOrderList)
                                            if (orderedKeys.isNotEmpty()) {
                                                parsedGroups.forEach { gLabel ->
                                                    val dest = groupOrderByGroupName.getOrPut(gLabel) { ArrayList() }
                                                    orderedKeys.forEach { ok ->
                                                        if (ok !in dest) dest.add(ok)
                                                        bookGroupsByKey.getOrPut(ok) { LinkedHashSet() }.add(gLabel)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // C. Handle Moon+ virtual group container rows: groupName + delimited groupBooks list
                            if (groupNameIdx >= 0 && groupBooksIdx >= 0) {
                                val gName = c.getString(groupNameIdx).orEmpty().trim()
                                val gBooksRaw = c.getString(groupBooksIdx).orEmpty().trim()
                                if (gName.length >= 2 && gName.lowercase() !in ignoredShelves && gBooksRaw.isNotBlank()) {
                                    val orderedKeys = parseMoonGroupMemberOrder(gBooksRaw)
                                    val dest = groupOrderByGroupName.getOrPut(gName) { ArrayList() }
                                    orderedKeys.forEach { memberKey ->
                                        bookGroupsByKey.getOrPut(memberKey) { LinkedHashSet() }.add(gName)
                                        if (memberKey !in dest) dest.add(memberKey)
                                    }
                                }
                            }

                            if (shelfColIndices.isNotEmpty() && (fileKey != null || titleKey != null)) {
                                val parsedShelves = LinkedHashSet<String>()
                                for (sIdx in shelfColIndices) {
                                    val rawShelf = c.getString(sIdx).orEmpty().trim()
                                    if (rawShelf.isBlank()) continue
                                    rawShelf.split(',', ';', '|').forEach { part ->
                                        val clean = part.trim()
                                        if (clean.length >= 2 && clean.lowercase() !in ignoredShelves && !clean.all { it.isDigit() }) {
                                            parsedShelves.add(clean)
                                        }
                                    }
                                }
                                if (parsedShelves.isNotEmpty()) {
                                    if (fileKey != null) bookShelvesByKey.getOrPut(fileKey) { LinkedHashSet() }.addAll(parsedShelves)
                                    if (titleKey != null) bookShelvesByKey.getOrPut(titleKey) { LinkedHashSet() }.addAll(parsedShelves)
                                }
                            }
                        }
                    }
                    fun safeSample(col: String): String {
                        val vals = colDistinctCounts[col].orEmpty()
                            .filter { v -> !v.contains('@') && !v.contains('/') && !v.contains('\\') && !v.startsWith("http", true) }
                            .take(5)
                            .map { it.take(24) }
                        return "$col(distinct=${colDistinctCounts[col]?.size ?: 0}, samples=${vals.joinToString("|")})"
                    }
                    com.omnitrack.app.util.AppLogger.i(
                        "MoonReader",
                        "books col samples: ${safeSample("favorite")}; ${safeSample("bak1")}; ${safeSample("bak2")} | bak2Rows=$bak2RowsCount shelvesMapped=${bookShelvesByKey.size} groupsMapped=${bookGroupsByKey.size}"
                    )
                }
            }

            // 1b. Check any dedicated group/shelf/folder tables in mrbooks.db
            for (tbl in tables) {
                val tl = tbl.lowercase()
                if (tl == "books" || tl == "statistics" || tl == "notes" || tl == "android_metadata" || tl == "sqlite_sequence") continue
                if (tl.contains("group") || tl.contains("shelf") || tl.contains("folder") || tl.contains("collection")) {
                    runCatching {
                        db.rawQuery("SELECT * FROM \"$tbl\"", null).use { c ->
                            val names = c.columnNames
                            val groupCol = names.indexOfFirst {
                                val l = it.lowercase()
                                l.contains("group") || l.contains("shelf") || l == "name" || l == "title"
                            }
                            val bookCol = names.indexOfFirst {
                                val l = it.lowercase()
                                l.contains("file") || l.contains("book") || l.contains("path")
                            }
                            if (groupCol >= 0 && bookCol >= 0 && groupCol != bookCol) {
                                while (c.moveToNext()) {
                                    val gName = c.getString(groupCol).orEmpty().trim()
                                    val bRaw = c.getString(bookCol).orEmpty().trim()
                                    if (gName.length >= 2 && gName.lowercase() !in ignoredShelves && bRaw.isNotBlank()) {
                                        bRaw.split('\n', '|', ';', ',').forEach { part ->
                                            val k = normalizeMoonBookKey(part.substringAfterLast('/').substringAfterLast('\\'))
                                            if (k.isNotBlank()) {
                                                bookShelvesByKey.getOrPut(k) { LinkedHashSet() }.add(gName)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Explicit Moon+ `statistics` table: `dates` column stores `#42.5%` reading progress per session
            if (tables.any { it.equals("statistics", ignoreCase = true) }) {
                runCatching {
                    db.rawQuery("SELECT filename, dates FROM statistics", null).use { c ->
                        val fIdx = c.getColumnIndex("filename")
                        val dIdx = c.getColumnIndex("dates")
                        while (c.moveToNext()) {
                            val rawFile = if (fIdx >= 0) c.getString(fIdx).orEmpty().trim() else ""
                            if (rawFile.isBlank()) continue
                            val cleanName = rawFile.substringAfterLast('/').substringAfterLast('\\').trim()
                            if (cleanName.isNotBlank()) {
                                normalizeMoonBookKey(cleanName).takeIf { it.isNotBlank() }?.let { shelfKeys.add(it) }
                            }
                            val datesRaw = if (dIdx >= 0) c.getString(dIdx).orEmpty() else ""
                            if (datesRaw.isBlank()) continue
                            val maxPct = STATS_PERCENT_REGEX.findAll(datesRaw)
                                .mapNotNull { it.groupValues[1].toFloatOrNull()?.coerceIn(0f, 100f) }
                                .maxOrNull()
                            if (maxPct != null && cleanName.isNotBlank()) {
                                out.add(
                                    MoonProgressRecord(
                                        fileName = cleanName,
                                        percent = maxPct,
                                        chapterIndex = null,
                                        lastReadMs = fallbackModMs
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // 3. Generic fallback scan for any other tables carrying progress columns
            for (table in tables) {
                if (table.equals("books", ignoreCase = true) ||
                    table.equals("statistics", ignoreCase = true) ||
                    table.startsWith("sqlite_", ignoreCase = true) ||
                    table.equals("android_metadata", ignoreCase = true)
                ) continue
                val cols = mutableListOf<String>()
                db.rawQuery("PRAGMA table_info(\"$table\")", null).use { c ->
                    val nameCol = c.getColumnIndex("name")
                    while (c.moveToNext()) {
                        if (nameCol >= 0) cols.add(c.getString(nameCol))
                    }
                }
                val fileCol = cols.firstOrNull {
                    it.equals("filename", true) || it.equals("book", true) || it.equals("path", true) || it.equals("bookname", true)
                } ?: continue
                val pctCol = cols.firstOrNull {
                    it.contains("percent", true) || it.contains("progress", true) || it.equals("lastPosition", true)
                } ?: continue
                val chapCol = cols.firstOrNull { it.contains("chapter", true) }
                val timeCol = cols.firstOrNull { it.contains("time", true) || it.contains("date", true) }

                db.rawQuery("SELECT * FROM \"$table\"", null).use { c ->
                    val fIdx = c.getColumnIndex(fileCol)
                    val pIdx = c.getColumnIndex(pctCol)
                    val chIdx = chapCol?.let { c.getColumnIndex(it) } ?: -1
                    val tIdx = timeCol?.let { c.getColumnIndex(it) } ?: -1
                    while (c.moveToNext()) {
                        val rawFile = if (fIdx >= 0) c.getString(fIdx).orEmpty() else ""
                        if (rawFile.isBlank()) continue
                        val cleanName = rawFile.substringAfterLast('/').substringAfterLast('\\').trim()
                        if (cleanName.isNotBlank()) {
                            normalizeMoonBookKey(cleanName).takeIf { it.isNotBlank() }?.let { shelfKeys.add(it) }
                        }
                        if (pIdx < 0) continue
                        val rawPctStr = c.getString(pIdx).orEmpty()
                        val pct = parseFlexiblePercent(rawPctStr) ?: continue
                        val ch = if (chIdx >= 0) c.getString(chIdx)?.toIntOrNull() else null
                        val ts = if (tIdx >= 0) c.getLong(tIdx).takeIf { it > 1_000_000_000L } ?: fallbackModMs else fallbackModMs
                        out.add(MoonProgressRecord(fileName = cleanName, percent = pct, chapterIndex = ch, lastReadMs = ts))
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { db?.close() }
        }
        return MoonParsedBundle(out, shelfKeys, bookShelvesByKey, bookGroupsByKey, bookTitlesByKey, groupOrderByGroupName)
    }

    private fun parseFlexiblePercent(raw: String): Float? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val pctMatch = PERCENT_REGEX.find(trimmed)
        if (pctMatch != null) {
            return pctMatch.groupValues[1].toFloatOrNull()?.coerceIn(0f, 100f)
        }
        val num = trimmed.toFloatOrNull() ?: return null
        return when {
            num in 0f..1f && trimmed.contains('.') -> (num * 100f).coerceIn(0f, 100f)
            num in 0f..100f -> num
            else -> null
        }
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val r = input.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (r <= 0) break
            out.write(buf, 0, r)
            total += r
        }
        return out.toByteArray()
    }

    private fun readFullyUpTo(input: InputStream, dest: ByteArray): Int {
        var offset = 0
        while (offset < dest.size) {
            val r = input.read(dest, offset, dest.size - offset)
            if (r <= 0) break
            offset += r
        }
        return offset
    }

    private fun copyStreamToFile(input: InputStream, dest: File) {
        FileOutputStream(dest).use { fos ->
            val buf = ByteArray(16384)
            while (true) {
                val r = input.read(buf)
                if (r <= 0) break
                fos.write(buf, 0, r)
            }
        }
    }

    private val GENERIC_VOL_KEY_REGEX = Regex("""^(vol(ume)?|book|part|ch(apter)?|ep(isode)?)\s*\d+$|^\d+$""")

    private fun lookupMoonTags(
        candidateKeys: Collection<String>,
        map: Map<String, Set<String>>
    ): Set<String> {
        if (candidateKeys.isEmpty() || map.isEmpty()) return emptySet()
        // 1. Exact normalized match (skip overly generic volume-only keys like "volume 1")
        val specificKeys = candidateKeys.filter { !GENERIC_VOL_KEY_REGEX.matches(it) }
        for (k in specificKeys) {
            val hit = map[k]
            if (!hit.isNullOrEmpty()) return hit
        }

        // 2. Single best prefix/substring match (never merge tags from multiple partial matches!)
        val spacedCandidates = specificKeys.filter { it.length >= 10 && ' ' in it }
        if (spacedCandidates.isEmpty()) return emptySet()
        var bestTags: Set<String>? = null
        var bestRatio = 0f
        for (cand in spacedCandidates) {
            val candNum = TRAILING_NUM_REGEX.find(cand)?.groupValues?.getOrNull(1)
            for ((mk, tags) in map) {
                if (mk.length < 10 || ' ' !in mk || GENERIC_VOL_KEY_REGEX.matches(mk)) continue
                val shorter = minOf(cand.length, mk.length)
                val longer = maxOf(cand.length, mk.length)
                val ratio = shorter.toFloat() / longer.toFloat()
                if (ratio < 0.78f || ratio <= bestRatio) continue
                val mkNum = TRAILING_NUM_REGEX.find(mk)?.groupValues?.getOrNull(1)
                if (candNum != null && mkNum != null && candNum != mkNum) continue
                if (cand.startsWith(mk) || mk.startsWith(cand) || cand.contains(mk) || mk.contains(cand)) {
                    bestRatio = ratio
                    bestTags = tags
                }
            }
        }
        return bestTags.orEmpty()
    }

    private suspend fun applyRecordsToLibrary(
        records: List<MoonProgressRecord>,
        repository: MediaRepository,
        sourceSummary: String,
        shelfBooksFound: Int,
        bookShelvesByKey: Map<String, Set<String>> = emptyMap(),
        bookGroupsByKey: Map<String, Set<String>> = emptyMap(),
        bookTitlesByKey: Map<String, String> = emptyMap(),
        groupOrderByGroupName: Map<String, List<String>> = emptyMap(),
        preferenceManager: PreferenceManager? = null
    ): MoonSyncResult {
        if (preferenceManager != null) {
            if (bookTitlesByKey.isNotEmpty()) {
                runCatching { preferenceManager.setImportedBackupBookTitles(bookTitlesByKey) }
            }
            if (groupOrderByGroupName.isNotEmpty()) {
                runCatching { preferenceManager.setImportedMoonGroupOrder(groupOrderByGroupName) }
            }
        }
        val allLocal = repository.getAllLocalEpubsOnce()
        val allMedia = repository.getAllMediaOnce()
        if (allLocal.isEmpty() && allMedia.isEmpty()) return MoonSyncResult(0, 0, sourceSummary, shelfBooksFound)

        // Apply Moon+ Reader custom/renamed display titles immediately
        if (bookTitlesByKey.isNotEmpty() && allLocal.isNotEmpty()) {
            val mediaById = allMedia.associateBy { it.id }
            val mediaUpdates = ArrayList<com.omnitrack.app.data.db.entity.MediaItemEntity>()
            val epubUpdates = ArrayList<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>()
            for (epub in allLocal) {
                val ek = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(epub.fileName)
                val sk = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeAlphanumericStem(epub.fileName)
                val moonTitle = bookTitlesByKey[ek] ?: bookTitlesByKey[sk] ?: continue
                if (epub.displayTitle != moonTitle) {
                    epubUpdates.add(epub.copy(displayTitle = moonTitle))
                }
                val m = mediaById[epub.mediaId]
                if (m != null && m.isCustomEntry && m.title != moonTitle) {
                    mediaUpdates.add(m.copy(title = moonTitle, lastUpdated = System.currentTimeMillis()))
                }
            }
            if (epubUpdates.isNotEmpty()) runCatching { repository.upsertLocalEpubs(epubUpdates) }
            if (mediaUpdates.isNotEmpty()) runCatching { repository.updateMediaList(mediaUpdates) }
        }

        // Sync Moon+ custom shelves -> OmniTrack Categories, and Moon+ book groups -> OmniTrack Library Groups
        if (preferenceManager != null && (bookShelvesByKey.isNotEmpty() || bookGroupsByKey.isNotEmpty())) {
            val syncEnabled = runCatching {
                preferenceManager.localBooksSettings.first().syncMoonShelvesAsCategories
            }.getOrDefault(false)
            if (syncEnabled) {
                val mediaById = allMedia.associateBy { it.id }
                val shelvesByMediaId = HashMap<Long, MutableSet<String>>()
                val mediaIdsByGroupName = LinkedHashMap<String, MutableSet<Long>>()

                fun collectForMedia(mId: Long, rawCandidates: List<String?>) {
                    val keys = LinkedHashSet<String>()
                    rawCandidates.forEach { raw ->
                        if (!raw.isNullOrBlank()) keys.addAll(buildMoonMatchKeys(raw))
                    }
                    if (keys.isEmpty()) return
                    val foundShelves = lookupMoonTags(keys, bookShelvesByKey)
                    if (foundShelves.isNotEmpty()) {
                        shelvesByMediaId.getOrPut(mId) { LinkedHashSet() }.addAll(foundShelves)
                    }
                    val foundGroups = lookupMoonTags(keys, bookGroupsByKey)
                    if (foundGroups.isNotEmpty()) {
                        for (gName in foundGroups) {
                            mediaIdsByGroupName.getOrPut(gName) { LinkedHashSet() }.add(mId)
                        }
                    }
                }

                for (epub in allLocal) {
                    val mId = epub.mediaId ?: continue
                    val linkedMedia = mediaById[mId]
                    val uriLeaf = runCatching { Uri.decode(epub.uri).substringAfterLast('/') }.getOrNull()
                    collectForMedia(
                        mId = mId,
                        rawCandidates = listOf(
                            epub.fileName,
                            uriLeaf,
                            epub.displayTitle,
                            epub.seriesTitle,
                            linkedMedia?.title,
                            linkedMedia?.nativeTitle
                        )
                    )
                }

                val bookTypes = setOf(
                    com.omnitrack.app.data.model.MediaType.BOOK,
                    com.omnitrack.app.data.model.MediaType.NOVEL,
                    com.omnitrack.app.data.model.MediaType.FANFICTION
                )
                for (media in allMedia) {
                    val hasLocalUri = !media.localEpubUri.isNullOrBlank()
                    if (!hasLocalUri && media.mediaType !in bookTypes) continue
                    val uriLeaf = media.localEpubUri?.let { u ->
                        runCatching { Uri.decode(u).substringAfterLast('/') }.getOrNull()
                    }
                    collectForMedia(
                        mId = media.id,
                        rawCandidates = listOf(
                            uriLeaf,
                            media.title,
                            media.nativeTitle
                        )
                    )
                }

                for ((mediaId, shelves) in shelvesByMediaId) {
                    runCatching {
                        com.omnitrack.app.data.chimanew.ChimanewBridgeManager.syncMangaCategories(
                            mediaId = mediaId,
                            categoryNames = shelves.toList(),
                            repository = repository,
                            preferenceManager = preferenceManager
                        )
                    }
                }
                if (mediaIdsByGroupName.isNotEmpty()) {
                    val existingGroups = repository.getAllLibraryGroupsOnce()
                        .associateBy { it.name.trim().lowercase() }
                        .toMutableMap()
                    for ((groupName, mediaIds) in mediaIdsByGroupName) {
                        if (mediaIds.isEmpty()) continue
                        val normKey = groupName.trim().lowercase()
                        val groupId = existingGroups[normKey]?.id
                            ?: repository.createLibraryGroup(groupName.trim())?.also { newId ->
                                existingGroups[normKey] = com.omnitrack.app.data.db.entity.LibraryGroupEntity(
                                    id = newId,
                                    name = groupName.trim()
                                )
                            }
                        if (groupId != null && groupId > 0L) {
                            val groupOrderKeys = groupOrderByGroupName[groupName]
                                ?: groupOrderByGroupName.entries.firstOrNull { it.key.equals(groupName, ignoreCase = true) }?.value
                            val orderedIds = if (!groupOrderKeys.isNullOrEmpty()) {
                                val indexByKey = groupOrderKeys.withIndex().associate { (i, k) -> k to i }
                                val epubsByMedia = allLocal.groupBy { it.mediaId }
                                val mediaLookup = allMedia.associateBy { it.id }
                                mediaIds.sortedBy { mId ->
                                    val candidateKeys = buildList {
                                        epubsByMedia[mId]?.forEach { e ->
                                            addAll(buildMoonMatchKeys(e.fileName))
                                            addAll(buildMoonMatchKeys(e.displayTitle))
                                        }
                                        mediaLookup[mId]?.title?.let { addAll(buildMoonMatchKeys(it)) }
                                    }
                                    candidateKeys.mapNotNull { indexByKey[it] }.minOrNull() ?: Int.MAX_VALUE
                                }
                            } else {
                                mediaIds.toList()
                            }
                            runCatching {
                                repository.assignMediaListToLibraryGroup(orderedIds, groupId)
                                if (!groupOrderKeys.isNullOrEmpty() && orderedIds.size > 1) {
                                    repository.reorderLibraryGroupMembers(groupId, orderedIds)
                                    preferenceManager.updatePerGroupSettings(groupId) { cur ->
                                        cur.copy(sortOption = "CUSTOM_ORDER", sortAscending = true)
                                    }
                                }
                            }
                        }
                    }
                }
                val totalAssignedMedia = mediaIdsByGroupName.values.flatten().distinct().size
                com.omnitrack.app.util.AppLogger.i(
                    "MoonReader",
                    "Applied Moon+ organization: ${shelvesByMediaId.size} items -> Categories, $totalAssignedMedia items across ${mediaIdsByGroupName.size} groups -> Library Groups (allLocal=${allLocal.size})"
                )
            }
        }

        if (allLocal.isEmpty() || records.isEmpty()) return MoonSyncResult(0, 0, sourceSummary, shelfBooksFound)

        // Keep highest / most recent progress per normalized filename
        val bestByExactName = HashMap<String, MoonProgressRecord>()
        val bestByNormStem = HashMap<String, MoonProgressRecord>()
        for (rec in records) {
            val exactKey = rec.fileName.trim().lowercase()
            val prevExact = bestByExactName[exactKey]
            if (prevExact == null || rec.lastReadMs > prevExact.lastReadMs || rec.percent > prevExact.percent) {
                bestByExactName[exactKey] = rec
            }
            val stemKey = LocalEpubScanner.normalizeMatchKey(rec.fileName.substringBeforeLast('.'))
            if (stemKey.isNotBlank()) {
                val prevStem = bestByNormStem[stemKey]
                if (prevStem == null || rec.lastReadMs > prevStem.lastReadMs || rec.percent > prevStem.percent) {
                    bestByNormStem[stemKey] = rec
                }
            }
        }

        val updatedEpubs = mutableListOf<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>()
        val affectedMediaIds = LinkedHashSet<Long>()
        var matchedBooks = 0

        for (epub in allLocal) {
            val match = bestByExactName[epub.fileName.trim().lowercase()]
                ?: bestByNormStem[LocalEpubScanner.normalizeMatchKey(epub.fileName.substringBeforeLast('.'))]
                ?: bestByNormStem[LocalEpubScanner.normalizeMatchKey(epub.displayTitle)]
                ?: continue
            matchedBooks++
            val merged = epub.copy(
                moonProgressPercent = match.percent,
                moonChapterIndex = match.chapterIndex ?: epub.moonChapterIndex,
                moonLastReadMs = match.lastReadMs
            )
            updatedEpubs.add(merged)
            epub.mediaId?.let { affectedMediaIds.add(it) }
        }

        if (updatedEpubs.isNotEmpty()) {
            repository.upsertLocalEpubs(updatedEpubs)
        }

        var updatedEntries = 0
        for (mediaId in affectedMediaIds) {
            val item = repository.getMediaByIdOnce(mediaId) ?: continue
            val epubs = repository.getLocalEpubsForMediaOnce(mediaId)
            if (epubs.isEmpty()) continue

            val finishedVols = epubs.filter { (it.moonProgressPercent ?: 0f) >= 95f }
            val completedPairs = epubs.mapIndexedNotNull { idx, e ->
                if ((e.moonProgressPercent ?: 0f) < 95f) return@mapIndexedNotNull null
                val volNum = e.volumeNumber?.takeIf { it in 1..999 } ?: (idx + 1)
                1 to volNum
            }
            if (completedPairs.isNotEmpty()) {
                repository.markEpisodesWatchedAdditive(mediaId, completedPairs)
            }

            val anyStarted = epubs.any { (it.moonProgressPercent ?: 0f) >= 1f }
            val allDone = epubs.isNotEmpty() && finishedVols.size == epubs.size
            val nextStatus = when {
                allDone -> TrackingStatus.COMPLETED
                anyStarted && item.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                else -> item.status
            }
            val nextProgress = if (epubs.size > 1) {
                maxOf(item.currentProgress, finishedVols.size.toDouble())
            } else {
                val pct = epubs.first().moonProgressPercent ?: 0f
                if (pct >= 95f) maxOf(item.currentProgress, item.totalProgress ?: 1.0)
                else item.currentProgress
            }
            val activeEpub = epubs
                .filter { (it.moonProgressPercent ?: 0f) in 1f..94.9f }
                .maxByOrNull { it.moonLastReadMs ?: 0L }
                ?: epubs.firstOrNull { (it.moonProgressPercent ?: 0f) < 95f }
                ?: epubs.first()

            val updatedItem = item.copy(
                status = nextStatus,
                currentProgress = nextProgress,
                localEpubUri = activeEpub.uri,
                startedAtMs = item.startedAtMs ?: if (anyStarted) System.currentTimeMillis() else null,
                finishedAtMs = item.finishedAtMs ?: if (allDone) System.currentTimeMillis() else null,
                lastUpdated = System.currentTimeMillis()
            )
            if (updatedItem != item) {
                repository.updateMedia(updatedItem)
                updatedEntries++
            }
        }

        return MoonSyncResult(matchedBooks, updatedEntries, sourceSummary, shelfBooksFound)
    }
}
