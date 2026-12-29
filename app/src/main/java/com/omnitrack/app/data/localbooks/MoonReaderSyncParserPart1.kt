package com.omnitrack.app.data.localbooks

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun MoonReaderSyncParser.syncFromMoonFolderImpl(
    context: Context,
    folderUriString: String,
    repository: MediaRepository,
    preferenceManager: PreferenceManager? = null
): MoonSyncResult { return withContext(Dispatchers.IO) {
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

    val records = mutableListOf<MoonReaderSyncParser.MoonProgressRecord>()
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
}

internal fun MoonReaderSyncParser.parseMrproZipImpl(
    context: Context,
    uri: Uri,
    modMs: Long
): MoonReaderSyncParser.MoonParsedBundle {
    val records = mutableListOf<MoonReaderSyncParser.MoonProgressRecord>()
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
    return MoonReaderSyncParser.MoonParsedBundle(records, shelfKeys, bookShelvesByKey, bookGroupsByKey, bookTitlesByKey, groupOrderByGroupName)
}
