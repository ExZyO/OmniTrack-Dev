package com.omnitrack.app.data.localbooks

import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import java.io.File
import kotlinx.coroutines.flow.first

internal fun MoonReaderSyncParser.readMoonSqliteReadOnlyImpl(dbFile: File, fallbackModMs: Long): MoonReaderSyncParser.MoonParsedBundle {
    val out = mutableListOf<MoonReaderSyncParser.MoonProgressRecord>()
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
                                MoonReaderSyncParser.MoonProgressRecord(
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
                    out.add(MoonReaderSyncParser.MoonProgressRecord(fileName = cleanName, percent = pct, chapterIndex = ch, lastReadMs = ts))
                }
            }
        }
    } catch (_: Exception) {
    } finally {
        runCatching { db?.close() }
    }
    return MoonReaderSyncParser.MoonParsedBundle(out, shelfKeys, bookShelvesByKey, bookGroupsByKey, bookTitlesByKey, groupOrderByGroupName)
}

internal suspend fun MoonReaderSyncParser.applyRecordsToLibraryImpl(
    records: List<MoonReaderSyncParser.MoonProgressRecord>,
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
    val bestByExactName = HashMap<String, MoonReaderSyncParser.MoonProgressRecord>()
    val bestByNormStem = HashMap<String, MoonReaderSyncParser.MoonProgressRecord>()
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
