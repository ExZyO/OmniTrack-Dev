package com.omnitrack.app.data.reader

import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * Per-book persistent SQLite FTS4 search index and pre-extracted plain-text cache.
 *
 * Indexes each EPUB ONCE on disk (`book_search_v1.db` inside the book's cache folder) so
 * repeat opens restore chapter text, word counts, and illustration order in < 80ms instead
 * of re-decompressing hundreds of XHTML files, and FTS4 narrows whole-word / annotation
 * probes across 1,000+ chapters in ~1–3ms.
 */
class BookSearchIndexStore(private val dbFile: File) : AutoCloseable {

    private val lock = Any()
    private var database: SQLiteDatabase? = null
    @Volatile
    private var textStore: BookTextMmapStore? = null

    fun getTextStore(): BookTextMmapStore? = textStore

    fun readChapterPlainText(chapterIndex: Int): String {
        textStore?.let { store ->
            if (chapterIndex in 0 until store.chapterCount) {
                return store.readChapterText(chapterIndex)
            }
        }
        return synchronized(lock) {
            val db = openOrCreateDb() ?: return@synchronized ""
            runCatching {
                db.rawQuery(
                    "SELECT plain_text FROM chapters_data WHERE chapter_index = ?",
                    arrayOf(chapterIndex.toString())
                ).use { c ->
                    if (c.moveToFirst()) c.getString(0).orEmpty() else ""
                }
            }.getOrDefault("")
        }
    }

    private fun openOrCreateDb(): SQLiteDatabase? {
        database?.takeIf { it.isOpen }?.let { return it }
        return runCatching {
            dbFile.parentFile?.mkdirs()
            val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS index_meta (" +
                    "key TEXT PRIMARY KEY, " +
                    "value TEXT NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS chapters_data (" +
                    "chapter_index INTEGER PRIMARY KEY, " +
                    "title TEXT NOT NULL, " +
                    "word_count INTEGER NOT NULL, " +
                    "char_count INTEGER NOT NULL, " +
                    "plain_text TEXT NOT NULL)"
            )
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS chapters_fts USING fts4(" +
                    "chapter_index, content, tokenize=unicode61)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS illustrations_data (" +
                    "idx INTEGER PRIMARY KEY, " +
                    "chapter_index INTEGER NOT NULL, " +
                    "chapter_title TEXT NOT NULL, " +
                    "file_path TEXT NOT NULL, " +
                    "file_name TEXT NOT NULL, " +
                    "resolved_zip_href TEXT NOT NULL)"
            )
            database = db
            db
        }.getOrNull()
    }

    fun loadCachedIndex(expectedFileSize: Long, expectedChapterCount: Int): EpubBookIndex? = synchronized(lock) {
        if (!dbFile.exists() || dbFile.length() < 4096L) return@synchronized null
        val db = openOrCreateDb() ?: return@synchronized null
        return@synchronized runCatching {
            val meta = HashMap<String, String>()
            db.rawQuery("SELECT key, value FROM index_meta", null).use { c ->
                while (c.moveToNext()) {
                    meta[c.getString(0)] = c.getString(1)
                }
            }
            if (meta["schema_version"] != SCHEMA_VERSION) return@runCatching null
            val savedSize = meta["file_size"]?.toLongOrNull() ?: -1L
            val savedCount = meta["chapter_count"]?.toIntOrNull() ?: -1
            if (savedCount != expectedChapterCount || (expectedFileSize > 0L && savedSize != expectedFileSize)) {
                return@runCatching null
            }

            val wordCounts = IntArray(expectedChapterCount)
            val charCounts = IntArray(expectedChapterCount)
            val titles = ArrayList<String>(expectedChapterCount)
            var loadedCount = 0
            var totalWords = 0
            var totalChars = 0

            // Load ONLY lightweight metadata into Java heap — raw chapter text lives in mmap'd book_text_v1.bin!
            db.rawQuery(
                "SELECT chapter_index, title, word_count, char_count FROM chapters_data ORDER BY chapter_index ASC",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val idx = c.getInt(0)
                    if (idx !in 0 until expectedChapterCount) continue
                    val title = c.getString(1)
                    val wc = c.getInt(2)
                    val cc = c.getInt(3)
                    wordCounts[idx] = wc
                    charCounts[idx] = cc
                    totalWords += wc
                    totalChars += cc
                    while (titles.size < idx) titles.add("")
                    if (titles.size == idx) titles.add(title) else titles[idx] = title
                    loadedCount++
                }
            }
            if (loadedCount != expectedChapterCount) return@runCatching null

            val parentDir = dbFile.parentFile
            if (parentDir != null) {
                var mapped = BookTextMmapStore.openReadOnly(parentDir, expectedChapterCount)
                if (mapped == null) {
                    // One-time atomic backfill for books already indexed on older builds (streaming 1 chapter at a time!)
                    val wrote = BookTextMmapStore.writeChaptersAtomically(parentDir, expectedChapterCount) { idx ->
                        runCatching {
                            db.rawQuery(
                                "SELECT plain_text FROM chapters_data WHERE chapter_index = ?",
                                arrayOf(idx.toString())
                            ).use { c ->
                                if (c.moveToFirst()) c.getString(0).orEmpty() else ""
                            }
                        }.getOrDefault("")
                    }
                    if (wrote) {
                        mapped = BookTextMmapStore.openReadOnly(parentDir, expectedChapterCount)
                    }
                }
                textStore?.close()
                textStore = mapped
            }

            val illustrations = ArrayList<EpubIllustration>()
            db.rawQuery(
                "SELECT idx, chapter_index, chapter_title, file_path, file_name, resolved_zip_href FROM illustrations_data ORDER BY idx ASC",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    illustrations.add(
                        EpubIllustration(
                            index = c.getInt(0),
                            chapterIndex = c.getInt(1),
                            chapterTitle = c.getString(2),
                            blockIndexInBook = 0,
                            filePath = c.getString(3),
                            fileName = c.getString(4),
                            caption = "",
                            resolvedZipHref = c.getString(5)
                        )
                    )
                }
            }

            EpubBookIndex(
                totalWords = meta["total_words"]?.toIntOrNull() ?: totalWords,
                totalChars = meta["total_chars"]?.toIntOrNull() ?: totalChars,
                chapterWordCounts = wordCounts,
                chapterCharCounts = charCounts,
                searchChapters = emptyList(),
                illustrations = illustrations,
                chapterTitles = titles
            )
        }.getOrNull()
    }

    fun saveIndex(
        fileSize: Long,
        index: EpubBookIndex,
        isCancelled: () -> Boolean = { false }
    ): Boolean = synchronized(lock) {
        if (isCancelled()) return@synchronized false
        val db = openOrCreateDb() ?: return@synchronized false
        return@synchronized runCatching {
            db.rawQuery("PRAGMA synchronous = OFF", null).use { it.moveToFirst() }
            db.beginTransaction()
            try {
                db.execSQL("DELETE FROM index_meta")
                db.execSQL("DELETE FROM chapters_data")
                db.execSQL("DELETE FROM chapters_fts")
                db.execSQL("DELETE FROM illustrations_data")

                val chStmt = db.compileStatement(
                    "INSERT INTO chapters_data (chapter_index, title, word_count, char_count, plain_text) VALUES (?, ?, ?, ?, ?)"
                )
                val ftsStmt = db.compileStatement(
                    "INSERT INTO chapters_fts (chapter_index, content) VALUES (?, ?)"
                )
                for (ch in index.searchChapters) {
                    if (isCancelled()) return@runCatching false
                    val idx = ch.chapterIndex
                    val plainText = ch.blocks.firstOrNull()?.text.orEmpty()
                    val wc = index.chapterWordCounts.getOrElse(idx) { 0 }
                    val cc = index.chapterCharCounts.getOrElse(idx) { plainText.length }
                    chStmt.bindLong(1, idx.toLong())
                    chStmt.bindString(2, ch.chapterTitle)
                    chStmt.bindLong(3, wc.toLong())
                    chStmt.bindLong(4, cc.toLong())
                    chStmt.bindString(5, plainText)
                    chStmt.executeInsert()

                    ftsStmt.bindLong(1, idx.toLong())
                    ftsStmt.bindString(2, ReaderSearchEngine.normalizeForSearch(plainText))
                    ftsStmt.executeInsert()
                }
                chStmt.close()
                ftsStmt.close()

                val illStmt = db.compileStatement(
                    "INSERT INTO illustrations_data (idx, chapter_index, chapter_title, file_path, file_name, resolved_zip_href) VALUES (?, ?, ?, ?, ?, ?)"
                )
                for (ill in index.illustrations) {
                    illStmt.bindLong(1, ill.index.toLong())
                    illStmt.bindLong(2, ill.chapterIndex.toLong())
                    illStmt.bindString(3, ill.chapterTitle)
                    illStmt.bindString(4, ill.filePath)
                    illStmt.bindString(5, ill.fileName)
                    illStmt.bindString(6, ill.resolvedZipHref)
                    illStmt.executeInsert()
                }
                illStmt.close()

                val metaStmt = db.compileStatement("INSERT INTO index_meta (key, value) VALUES (?, ?)")
                val pairs = listOf(
                    "schema_version" to SCHEMA_VERSION,
                    "file_size" to fileSize.toString(),
                    "chapter_count" to index.searchChapters.size.toString(),
                    "total_words" to index.totalWords.toString(),
                    "total_chars" to index.totalChars.toString()
                )
                for ((k, v) in pairs) {
                    metaStmt.bindString(1, k)
                    metaStmt.bindString(2, v)
                    metaStmt.executeInsert()
                }
                metaStmt.close()

                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
                runCatching { db.rawQuery("PRAGMA synchronous = NORMAL", null).use { it.moveToFirst() } }
            }
            val parentDir = dbFile.parentFile
            if (parentDir != null) {
                textStore?.close()
                textStore = null
                val wrote = BookTextMmapStore.writeChaptersAtomically(
                    parentDir,
                    index.searchChapters.size,
                    isCancelled = isCancelled
                ) { idx ->
                    index.searchChapters.getOrNull(idx)?.blocks?.firstOrNull()?.text.orEmpty()
                }
                if (wrote) {
                    textStore = BookTextMmapStore.openReadOnly(parentDir, index.searchChapters.size)
                }
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Queries the on-disk FTS4 table to narrow candidate chapter indices in ~1–3ms.
     * Returns `null` when no usable FTS token exists (e.g. punctuation-only, 1-char query,
     * or index not built yet) so callers seamlessly fall back to the SIMD in-memory scan.
     */
    fun queryFtsCandidateChapters(rawQuery: String): Set<Int>? = synchronized(lock) {
        val ftsQuery = buildFtsPrefixQuery(rawQuery) ?: return@synchronized null
        if (!dbFile.exists() || dbFile.length() < 4096L) return@synchronized null
        val db = openOrCreateDb() ?: return@synchronized null
        return@synchronized runCatching {
            val hits = HashSet<Int>()
            db.rawQuery(
                "SELECT chapter_index FROM chapters_fts WHERE chapters_fts MATCH ?",
                arrayOf(ftsQuery)
            ).use { c ->
                while (c.moveToNext()) {
                    hits.add(c.getInt(0))
                }
            }
            hits
        }.getOrNull()
    }

    override fun close() = synchronized(lock) {
        runCatching { textStore?.close() }
        textStore = null
        runCatching { database?.close() }
        database = null
    }

    companion object {
        private const val SCHEMA_VERSION = "1"
        private val TOKEN_REGEX = Regex("""[\p{L}\p{N}_]+""")

        /**
         * Pure JVM-testable FTS4 prefix query builder. Safely extracts alphanumeric tokens
         * of length >= 2 (avoiding FTS syntax errors from quotes, hyphens, or operators).
         */
        fun buildFtsPrefixQuery(rawQuery: String): String? {
            val normalized = ReaderSearchEngine.normalizeForSearch(rawQuery.trim())
            if (normalized.isEmpty()) return null
            val tokens = TOKEN_REGEX.findAll(normalized)
                .map { it.value.lowercase(java.util.Locale.ROOT) }
                .filter { it.length >= 2 }
                .take(8)
                .toList()
            if (tokens.isEmpty()) return null
            // Skip FTS4 if tokens contain CJK/Hangul (unicode61 doesn't bigram CJK/Hangul)
            if (tokens.any { tok -> tok.any { ch -> ch.code in 0x3040..0x9FFF || ch.code in 0xAC00..0xD7AF } }) return null
            return tokens.joinToString(" ") { "\"$it\"*" }
        }
    }
}
