package com.omnitrack.app.data.localbooks

import android.content.Context
import android.net.Uri
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.InflaterInputStream
import kotlinx.coroutines.Dispatchers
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

    internal data class MoonParsedBundle(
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
    internal const val MAX_TEXT_BYTES = 2 * 1024 * 1024
    internal const val MAX_SYNC_BYTES = 4 * 1024 * 1024
    internal const val MAX_PO_BYTES = 32 * 1024

    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}]+""")
    private val PERCENT_REGEX = Regex("""(\d{1,3}(?:\.\d{1,2})?)%""")
    internal val STATS_PERCENT_REGEX = Regex("""#(\d{1,3}(?:\.\d{1,2})?)%""")
    private val EPUB_FILENAME_REGEX = Regex("""([^/\\:*?"<>|\r\n]+\.epub)""", RegexOption.IGNORE_CASE)
    private val CHAPTER_AT_REGEX = Regex("""(?:^|[#*:,@\s])(\d+)@\d+""")
    private val PO_CHAPTER_REGEX = Regex("""\*(\d+)@|^(\d+)[*@]""")
    private val XML_STRING_TAG_REGEX = Regex(
        """<string\s+name="([^"]+)"[^>]*>([^<]*)</string>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    internal val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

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

    internal fun isPrivacySensitiveEntry(path: String): Boolean {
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

    internal fun saveMoonShelfBooks(context: Context, names: Set<String>, replace: Boolean = false) {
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

    internal fun buildMoonMatchKeys(raw: String): List<String> {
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

    internal fun looksLikeBookRef(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isBlank()) return false
        val lower = clean.lowercase()
        return '/' in clean || '\\' in clean ||
            KNOWN_BOOK_EXT_REGEX.containsMatchIn(lower)
    }

    internal fun parsePopGroupXml(xml: String): Map<String, Set<String>> {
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

    internal data class MoonProgressRecord(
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
    ): MoonSyncResult = syncFromMoonFolderImpl(context = context, folderUriString = folderUriString, repository = repository, preferenceManager = preferenceManager)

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

    internal fun parseBooksSyncFile(
        context: Context,
        uri: Uri,
        modMs: Long
    ): Pair<List<MoonProgressRecord>, Set<String>> {
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { readBoundedBytes(it, MAX_SYNC_BYTES) }
        }.getOrNull() ?: return emptyList<MoonProgressRecord>() to emptySet()
        return parseBooksSyncBytes(bytes, modMs)
    }

    internal fun parseBooksSyncBytes(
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

    internal fun parsePoFile(context: Context, uri: Uri, poFileName: String, modMs: Long): MoonProgressRecord? {
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                readBoundedBytes(it, MAX_PO_BYTES).toString(Charsets.UTF_8)
            }.orEmpty()
        }.getOrDefault("")
        return parsePoContent(poFileName, text, modMs)
    }

    internal fun parsePoContent(poFileName: String, text: String, modMs: Long): MoonProgressRecord? {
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

    internal fun parsePositionsXml(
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
    internal fun parseMrproZip(
        context: Context,
        uri: Uri,
        modMs: Long
    ): MoonParsedBundle = parseMrproZipImpl(context = context, uri = uri, modMs = modMs)

    internal fun isLikelyMoonGroupLabel(raw: String, ignored: Set<String>): Boolean {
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

    internal fun readMoonSqliteReadOnly(dbFile: File, fallbackModMs: Long): MoonParsedBundle =
        readMoonSqliteReadOnlyImpl(dbFile = dbFile, fallbackModMs = fallbackModMs)

    internal fun parseFlexiblePercent(raw: String): Float? {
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

    internal fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray {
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

    internal fun readFullyUpTo(input: InputStream, dest: ByteArray): Int {
        var offset = 0
        while (offset < dest.size) {
            val r = input.read(dest, offset, dest.size - offset)
            if (r <= 0) break
            offset += r
        }
        return offset
    }

    internal fun copyStreamToFile(input: InputStream, dest: File) {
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

    internal fun lookupMoonTags(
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

    internal suspend fun applyRecordsToLibrary(
        records: List<MoonProgressRecord>,
        repository: MediaRepository,
        sourceSummary: String,
        shelfBooksFound: Int,
        bookShelvesByKey: Map<String, Set<String>> = emptyMap(),
        bookGroupsByKey: Map<String, Set<String>> = emptyMap(),
        bookTitlesByKey: Map<String, String> = emptyMap(),
        groupOrderByGroupName: Map<String, List<String>> = emptyMap(),
        preferenceManager: PreferenceManager? = null
    ): MoonSyncResult = applyRecordsToLibraryImpl(records = records, repository = repository, sourceSummary = sourceSummary, shelfBooksFound = shelfBooksFound, bookShelvesByKey = bookShelvesByKey, bookGroupsByKey = bookGroupsByKey, bookTitlesByKey = bookTitlesByKey, groupOrderByGroupName = groupOrderByGroupName, preferenceManager = preferenceManager)
}
