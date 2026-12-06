package com.omnitrack.app.data.localbooks

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.repository.MediaRepository
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MoonSyncResult(
    val matchedBooks: Int,
    val updatedEntries: Int,
    val sourceSummary: String
)

object MoonReaderSyncParser {

    private const val MOON_SHELF_CACHE_FILE = "moon_shelf_books.json"

    fun loadMoonShelfBooks(context: Context): Set<String> {
        val file = File(context.filesDir, MOON_SHELF_CACHE_FILE)
        if (!file.exists()) return emptySet()
        return runCatching {
            file.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        }.getOrDefault(emptySet())
    }

    private fun saveMoonShelfBooks(context: Context, names: Set<String>) {
        if (names.isEmpty()) return
        runCatching {
            val merged = loadMoonShelfBooks(context) + names
            File(context.filesDir, MOON_SHELF_CACHE_FILE).writeText(merged.joinToString("\n"))
        }
    }

    internal fun normalizeMoonBookKey(rawFileName: String): String =
        rawFileName.substringAfterLast('/')
            .substringAfterLast('\\')
            .substringBeforeLast('.')
            .lowercase()
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()

    private data class MoonProgressRecord(
        val fileName: String,
        val percent: Float,
        val chapterIndex: Int? = null,
        val lastReadMs: Long = System.currentTimeMillis()
    )

    /**
     * Reads progress from a Moon+ Reader Pro `.Moon+` folder (books.sync, .po files, and newest Backup .mrpro).
     */
    suspend fun syncFromMoonFolder(
        context: Context,
        folderUriString: String,
        repository: MediaRepository
    ): MoonSyncResult = withContext(Dispatchers.IO) {
        val treeUri = Uri.parse(folderUriString)
        val rootDocId = runCatching {
            if (DocumentsContract.isDocumentUri(context, treeUri)) {
                DocumentsContract.getDocumentId(treeUri)
            } else {
                DocumentsContract.getTreeDocumentId(treeUri)
            }
        }.getOrNull() ?: return@withContext MoonSyncResult(0, 0, "Invalid Moon+ folder")

        val records = mutableListOf<MoonProgressRecord>()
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
        var depth = 0
        while (queue.isNotEmpty() && depth < 4) {
            val levelCount = queue.size
            repeat(levelCount) {
                val dirId = queue.removeFirst()
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId)
                runCatching {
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
                            val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            when {
                                isDir -> {
                                    if (name.equals("Backup", ignoreCase = true) ||
                                        name.equals(".Moon+", ignoreCase = true) ||
                                        name.equals("Cache", ignoreCase = true)
                                    ) {
                                        queue.add(docId)
                                    }
                                }
                                name.equals("books.sync", ignoreCase = true) -> {
                                    val parsed = parseTextSyncFile(context, docUri, mod)
                                    if (parsed.isNotEmpty()) {
                                        records.addAll(parsed)
                                        sourcesUsed.add("books.sync")
                                    }
                                }
                                name.endsWith(".po", ignoreCase = true) -> {
                                    parsePoFile(context, docUri, name, mod)?.let { records.add(it) }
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
            }
            depth++
        }

        newestMrpro?.let { (mrproUri, mod) ->
            val fromBackup = parseMrproZip(context, mrproUri, mod)
            if (fromBackup.isNotEmpty()) {
                records.addAll(fromBackup)
                sourcesUsed.add("backup (.mrpro)")
            }
        }

        applyRecordsToLibrary(records, repository, sourcesUsed.distinct().joinToString(" + ").ifBlank { ".Moon+" })
    }

    /**
     * Reads progress directly from a user-selected `.mrpro` backup file (works with local storage or Google Drive!).
     */
    suspend fun syncFromMrproFile(
        context: Context,
        mrproUri: Uri,
        repository: MediaRepository
    ): MoonSyncResult = withContext(Dispatchers.IO) {
        val records = parseMrproZip(context, mrproUri, System.currentTimeMillis())
        applyRecordsToLibrary(records, repository, ".mrpro backup")
    }

    private fun parseTextSyncFile(context: Context, uri: Uri, modMs: Long): List<MoonProgressRecord> {
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        if (text.isBlank()) return emptyList()

        val out = mutableListOf<MoonProgressRecord>()
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isBlank()) return@forEach
            val epubMatch = Regex("""([^/\\:*?"<>|\r\n]+\.epub)""", RegexOption.IGNORE_CASE).find(line)
                ?: return@forEach
            val fileName = epubMatch.groupValues[1].trim()
            val pctMatch = Regex("""(\d{1,3}(?:\.\d{1,2})?)%""").find(line)
            val pct = pctMatch?.groupValues?.getOrNull(1)?.toFloatOrNull()?.coerceIn(0f, 100f)
                ?: return@forEach
            val chMatch = Regex("""(?:^|[#*:,\s])(\d+)@\d+""").find(line)
            val chIdx = chMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            out.add(MoonProgressRecord(fileName = fileName, percent = pct, chapterIndex = chIdx, lastReadMs = modMs))
        }
        return out
    }

    private fun parsePoFile(context: Context, uri: Uri, poFileName: String, modMs: Long): MoonProgressRecord? {
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        if (text.isBlank()) return null
        val bookName = poFileName.removeSuffix(".po").removeSuffix(".PO").trim()
        val pct = Regex("""(\d{1,3}(?:\.\d{1,2})?)%""").find(text)
            ?.groupValues?.getOrNull(1)?.toFloatOrNull()?.coerceIn(0f, 100f)
            ?: return null
        val chIdx = Regex("""^(\d+)[*@]""").find(text.trim())?.groupValues?.getOrNull(1)?.toIntOrNull()
        return MoonProgressRecord(fileName = bookName, percent = pct, chapterIndex = chIdx, lastReadMs = modMs)
    }

    private fun parseMrproZip(context: Context, uri: Uri, modMs: Long): List<MoonProgressRecord> {
        val records = mutableListOf<MoonProgressRecord>()
        val tempDbFile = File(context.cacheDir, "omnitrack_mrpro_tmp_${System.currentTimeMillis()}.db")
        try {
            var extractedDb = false
            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(raw.buffered()).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        val lower = name.lowercase()
                        when {
                            !entry.isDirectory && (lower.endsWith("mrbooks.db") || lower.endsWith(".db")) -> {
                                FileOutputStream(tempDbFile).use { fos ->
                                    val buf = ByteArray(8192)
                                    while (true) {
                                        val r = zis.read(buf)
                                        if (r <= 0) break
                                        fos.write(buf, 0, r)
                                    }
                                }
                                extractedDb = true
                            }
                            !entry.isDirectory && (lower.endsWith(".po") || lower.endsWith("books.sync")) -> {
                                val text = zis.bufferedReader().readText()
                                val baseName = name.substringAfterLast('/')
                                if (lower.endsWith(".po")) {
                                    val pct = Regex("""(\d{1,3}(?:\.\d{1,2})?)%""").find(text)
                                        ?.groupValues?.getOrNull(1)?.toFloatOrNull()?.coerceIn(0f, 100f)
                                    if (pct != null) {
                                        records.add(
                                            MoonProgressRecord(
                                                fileName = baseName.removeSuffix(".po"),
                                                percent = pct,
                                                lastReadMs = modMs
                                            )
                                        )
                                    }
                                } else {
                                    text.lineSequence().forEach { line ->
                                        val fn = Regex("""([^/\\:*?"<>|\r\n]+\.epub)""", RegexOption.IGNORE_CASE)
                                            .find(line)?.groupValues?.getOrNull(1) ?: return@forEach
                                        val pct = Regex("""(\d{1,3}(?:\.\d{1,2})?)%""").find(line)
                                            ?.groupValues?.getOrNull(1)?.toFloatOrNull()?.coerceIn(0f, 100f)
                                            ?: return@forEach
                                        records.add(MoonProgressRecord(fileName = fn, percent = pct, lastReadMs = modMs))
                                    }
                                }
                            }
                        }
                        entry = zis.nextEntry
                    }
                }
            }

            if (extractedDb && tempDbFile.exists() && tempDbFile.length() > 0L) {
                val (dbRecords, shelfKeys) = readMoonSqliteReadOnly(tempDbFile, modMs)
                records.addAll(dbRecords)
                if (shelfKeys.isNotEmpty()) {
                    saveMoonShelfBooks(context, shelfKeys)
                }
            }
            if (records.isNotEmpty()) {
                val keysFromProgress = records.mapNotNull { r ->
                    normalizeMoonBookKey(r.fileName).takeIf { it.isNotBlank() }
                }.toSet()
                if (keysFromProgress.isNotEmpty()) {
                    saveMoonShelfBooks(context, keysFromProgress)
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { tempDbFile.delete() }
        }
        return records
    }

    private fun readMoonSqliteReadOnly(dbFile: File, fallbackModMs: Long): Pair<List<MoonProgressRecord>, Set<String>> {
        val out = mutableListOf<MoonProgressRecord>()
        val shelfKeys = mutableSetOf<String>()
        var db: SQLiteDatabase? = null
        try {
            db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            val tables = mutableListOf<String>()
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                while (c.moveToNext()) tables.add(c.getString(0))
            }
            for (table in tables) {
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
                }
                val chapCol = cols.firstOrNull { it.contains("chapter", true) }
                val timeCol = cols.firstOrNull { it.contains("time", true) || it.contains("date", true) }

                db.rawQuery("SELECT * FROM \"$table\"", null).use { c ->
                    val fIdx = c.getColumnIndex(fileCol)
                    val pIdx = pctCol?.let { c.getColumnIndex(it) } ?: -1
                    val chIdx = chapCol?.let { c.getColumnIndex(it) } ?: -1
                    val tIdx = timeCol?.let { c.getColumnIndex(it) } ?: -1
                    while (c.moveToNext()) {
                        val rawFile = if (fIdx >= 0) c.getString(fIdx).orEmpty() else ""
                        if (rawFile.isBlank()) continue
                        val cleanName = rawFile.substringAfterLast('/').substringAfterLast('\\').trim()
                        if (cleanName.isNotBlank()) {
                            val norm = normalizeMoonBookKey(cleanName)
                            if (norm.isNotBlank()) shelfKeys.add(norm)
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
        return out to shelfKeys
    }

    private fun parseFlexiblePercent(raw: String): Float? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val pctMatch = Regex("""(\d{1,3}(?:\.\d{1,2})?)%""").find(trimmed)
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

    private suspend fun applyRecordsToLibrary(
        records: List<MoonProgressRecord>,
        repository: MediaRepository,
        sourceSummary: String
    ): MoonSyncResult {
        if (records.isEmpty()) return MoonSyncResult(0, 0, sourceSummary)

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

        val allLocal = repository.getAllLocalEpubsOnce()
        if (allLocal.isEmpty()) return MoonSyncResult(0, 0, sourceSummary)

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
            val completedPairs = finishedVols.mapNotNull { e ->
                e.volumeNumber?.takeIf { it > 0 }?.let { 1 to it }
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

        return MoonSyncResult(matchedBooks, updatedEntries, sourceSummary)
    }
}
