package com.omnitrack.app.data.repository

import com.omnitrack.app.data.db.dao.BookEntryDao
import com.omnitrack.app.data.db.dao.BookQuoteDao
import com.omnitrack.app.data.db.dao.CategoryDao
import com.omnitrack.app.data.db.dao.ComicIssueDao
import com.omnitrack.app.data.db.dao.EpisodeProgressDao
import com.omnitrack.app.data.db.dao.FanficChapterDao
import com.omnitrack.app.data.db.dao.GameEntryDao
import com.omnitrack.app.data.db.dao.LibraryGroupDao
import com.omnitrack.app.data.db.dao.LocalEpubDao
import com.omnitrack.app.data.db.dao.MediaDao
import com.omnitrack.app.data.db.dao.ReaderBookmarkDao
import com.omnitrack.app.data.db.dao.ReaderHighlightDao
import com.omnitrack.app.data.db.dao.ReaderPendingPositionDao
import com.omnitrack.app.data.db.dao.ReaderReplaceRuleDao
import com.omnitrack.app.data.db.dao.ReaderSessionDao
import com.omnitrack.app.data.db.dao.SeasonMetaDao
import com.omnitrack.app.data.db.dao.SyncQueueDao
import com.omnitrack.app.data.db.dao.VnRouteDao
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.BookEntryEntity
import com.omnitrack.app.data.db.entity.BookQuoteEntity
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.ComicIssueEntity
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.GameEntryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.db.entity.ReaderPendingPositionEntity
import com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity
import com.omnitrack.app.data.db.entity.ReaderSessionEntity
import com.omnitrack.app.data.db.entity.SeasonMetaEntity
import com.omnitrack.app.data.db.entity.SyncQueueEntity
import com.omnitrack.app.data.db.entity.VnRouteEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow

class MediaRepository(
    private val mediaDao: MediaDao,
    private val categoryDao: CategoryDao,
    private val syncQueueDao: SyncQueueDao? = null,
    private val episodeProgressDao: EpisodeProgressDao? = null,
    private val vnRouteDao: VnRouteDao? = null,
    private val gameEntryDao: GameEntryDao? = null,
    private val bookEntryDao: BookEntryDao? = null,
    private val bookQuoteDao: BookQuoteDao? = null,
    private val comicIssueDao: ComicIssueDao? = null,
    private val fanficChapterDao: FanficChapterDao? = null,
    private val seasonMetaDao: SeasonMetaDao? = null,
    private val libraryGroupDao: LibraryGroupDao? = null,
    private val localEpubDao: LocalEpubDao? = null,
    private val readerBookmarkDao: ReaderBookmarkDao? = null,
    private val readerHighlightDao: ReaderHighlightDao? = null,
    private val readerSessionDao: ReaderSessionDao? = null,
    private val readerReplaceRuleDao: ReaderReplaceRuleDao? = null,
    private val readerPendingPositionDao: ReaderPendingPositionDao? = null
) {

    fun observeReaderReplaceRulesForBook(
        bookKey: String,
        isTtsFilter: Boolean = false
    ): Flow<List<ReaderReplaceRuleEntity>> =
        (readerReplaceRuleDao?.observeBookAndGlobalRules(bookKey, isTtsFilter) ?: emptyFlow()).distinctUntilChanged()

    fun observeReaderReplaceRulesForScope(
        scopeKey: String,
        isTtsFilter: Boolean = false
    ): Flow<List<ReaderReplaceRuleEntity>> =
        (readerReplaceRuleDao?.observeForScope(scopeKey, isTtsFilter) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getReaderReplaceRulesForScopeOnce(
        scopeKey: String,
        isTtsFilter: Boolean = false
    ): List<ReaderReplaceRuleEntity> =
        readerReplaceRuleDao?.getForScopeOnce(scopeKey, isTtsFilter).orEmpty()

    suspend fun saveReaderReplaceRulesForScope(
        scopeKey: String,
        isTtsFilter: Boolean,
        rules: List<ReaderReplaceRuleEntity>
    ) {
        readerReplaceRuleDao?.replaceScopeRules(scopeKey, isTtsFilter, rules)
    }

    suspend fun upsertReaderReplaceRules(rules: List<ReaderReplaceRuleEntity>) {
        if (rules.isNotEmpty()) {
            rules.chunked(250).forEach { readerReplaceRuleDao?.upsertAll(it) }
        }
    }

    suspend fun bulkInsertImportedReaderData(
        bookmarks: List<ReaderBookmarkEntity>,
        highlights: List<ReaderHighlightEntity>,
        sessions: List<ReaderSessionEntity>,
        pendingPositions: List<ReaderPendingPositionEntity>,
        replaceRules: List<ReaderReplaceRuleEntity>
    ) {
        if (bookmarks.isNotEmpty()) {
            val existingBmKeys = readerBookmarkDao?.getAllOnce()
                ?.mapTo(HashSet()) { "${it.epubUri}|${it.chapterIndex}|${it.snippet.trim().lowercase()}" }
                ?: HashSet()
            val uniqueBookmarks = bookmarks.filter { bm ->
                existingBmKeys.add("${bm.epubUri}|${bm.chapterIndex}|${bm.snippet.trim().lowercase()}")
            }
            uniqueBookmarks.chunked(250).forEach { readerBookmarkDao?.upsertAll(it) }
        }
        if (highlights.isNotEmpty()) {
            val existingHlKeys = HashSet<String>()
            val hlDao = readerHighlightDao
            if (hlDao != null) {
                var afterId = Long.MIN_VALUE
                val pageSize = 500
                while (true) {
                    val page = hlDao.getPageAfterId(afterId, pageSize)
                    if (page.isEmpty()) break
                    for (it in page) {
                        existingHlKeys.add(
                            "${it.epubUri}|${it.chapterIndex}|${it.selectedText.trim().lowercase()}|${it.noteText.orEmpty().trim().lowercase()}|${it.imagePath.orEmpty()}"
                        )
                    }
                    val lastId = page.last().id
                    if (page.size < pageSize || lastId <= afterId) break
                    afterId = lastId
                }
            }
            val uniqueHighlights = highlights.filter { hl ->
                existingHlKeys.add(
                    "${hl.epubUri}|${hl.chapterIndex}|${hl.selectedText.trim().lowercase()}|${hl.noteText.orEmpty().trim().lowercase()}|${hl.imagePath.orEmpty()}"
                )
            }
            uniqueHighlights.chunked(250).forEach { hlDao?.upsertAll(it) }
        }
        if (sessions.isNotEmpty()) {
            sessions.chunked(250).forEach { readerSessionDao?.upsertAll(it) }
        }
        if (pendingPositions.isNotEmpty()) {
            pendingPositions.chunked(250).forEach { readerPendingPositionDao?.upsertAll(it) }
        }
        if (replaceRules.isNotEmpty()) {
            replaceRules.chunked(250).forEach { readerReplaceRuleDao?.upsertAll(it) }
        }
    }

    suspend fun claimPendingReaderDataForBook(
        epubUri: String,
        fileName: String,
        displayTitle: String? = null,
        mediaTitle: String? = null
    ) {
        val candidateRawNames = listOfNotNull(fileName, displayTitle, mediaTitle)
            .map { it.trim() }
            .filter { it.isNotBlank() }
        if (candidateRawNames.isEmpty()) return

        val exactKeys = LinkedHashSet<String>()
        val stemKeys = LinkedHashSet<String>()
        val strippedStemKeys = LinkedHashSet<String>()
        val authorStrippedStemKeys = LinkedHashSet<String>()
        candidateRawNames.forEach { raw ->
            val key = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(raw)
            if (key.isNotBlank()) exactKeys.add(key)
            val stem = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeAlphanumericStem(raw)
            if (stem.length >= 2) stemKeys.add(stem)
            val stripped = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeBracketStrippedStem(raw)
            if (stripped.length >= 2) strippedStemKeys.add(stripped)
            val authorStripped = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeAuthorStrippedStem(raw)
            if (authorStripped.length >= 2) authorStrippedStemKeys.add(authorStripped)
        }
        if (exactKeys.isEmpty() && stemKeys.isEmpty()) return

        fun extractDigitsToken(s: String): String = s.filter { it.isDigit() }

        fun matchesPendingKey(rawPendingKey: String): Boolean {
            val normKey = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(rawPendingKey)
            if (normKey in exactKeys) return true
            val stem = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeAlphanumericStem(rawPendingKey)
            if (stem.length >= 2 && stem in stemKeys) return true
            val stripped = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeBracketStrippedStem(rawPendingKey)
            if (stripped.length >= 2 && stripped in strippedStemKeys) return true
            val authorStripped = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeAuthorStrippedStem(rawPendingKey)
            if (authorStripped.length >= 2 && authorStripped in authorStrippedStemKeys) return true
            if (authorStripped.length >= 6) {
                val pDigits = extractDigitsToken(authorStripped)
                val matchCandidate = authorStrippedStemKeys.any { cand ->
                    cand.length >= 6 &&
                        extractDigitsToken(cand) == pDigits &&
                        (cand.startsWith(authorStripped) || authorStripped.startsWith(cand))
                }
                if (matchCandidate) return true
            }
            return false
        }

        val matchingPendingUris = LinkedHashSet<String>()
        exactKeys.forEach { matchingPendingUris.add("pending://$it") }
        val allPendingUris = buildSet {
            addAll(readerBookmarkDao?.getDistinctPendingUris().orEmpty())
            addAll(readerHighlightDao?.getDistinctPendingUris().orEmpty())
            addAll(readerSessionDao?.getDistinctPendingUris().orEmpty())
        }
        allPendingUris.forEach { pUri ->
            val keyPart = pUri.removePrefix("pending://")
            if (matchesPendingKey(keyPart)) matchingPendingUris.add(pUri)
        }
        var totalBm = 0
        var totalHl = 0
        var totalSess = 0
        matchingPendingUris.forEach { pUri ->
            totalBm += readerBookmarkDao?.reassignEpubUri(pUri, epubUri) ?: 0
            totalHl += readerHighlightDao?.reassignEpubUri(pUri, epubUri) ?: 0
            totalSess += readerSessionDao?.reassignEpubUri(pUri, epubUri) ?: 0
        }
        if (totalBm > 0 || totalHl > 0 || totalSess > 0) {
            com.omnitrack.app.util.AppLogger.d(
                "ReaderClaim",
                "Claimed bm=$totalBm hl=$totalHl sess=$totalSess for '$fileName'"
            )
        }

        val allPendingPositions = readerPendingPositionDao?.getAllOnce().orEmpty()
        val matchedPositions = allPendingPositions.filter { matchesPendingKey(it.normalizedFileName) }
        val bestPos = matchedPositions.maxByOrNull { it.progressPercent }
        if (bestPos != null) {
            val current = localEpubDao?.getByUri(epubUri)
            val pct = bestPos.progressPercent.coerceIn(0f, 100f)
            val shouldApply = current == null ||
                (current.readerProgressPercent <= 0.1f && current.readerChapterIndex == 0) ||
                pct > current.readerProgressPercent
            if (shouldApply) {
                localEpubDao?.updateReaderPosition(
                    uri = epubUri,
                    chapterIndex = bestPos.chapterIndex,
                    blockIndex = 0,
                    scrollOffsetPx = 0,
                    progressPercent = pct,
                    lastOpenedMs = bestPos.updatedAtMs
                )
            }
            if (current != null && (current.moonProgressPercent == null || current.moonProgressPercent <= 0.1f) && pct > 0f) {
                localEpubDao?.updateMoonProgressPercent(epubUri, pct)
            }
            val ownerMediaId = current?.mediaId
            if (ownerMediaId != null && ownerMediaId > 0L) {
                val media = mediaDao.getMediaByIdOnce(ownerMediaId)
                if (media != null && media.status == TrackingStatus.PLAN_TO_TRACK) {
                    val targetStatus = when {
                        pct >= 95f -> TrackingStatus.COMPLETED
                        pct >= 1f -> TrackingStatus.IN_PROGRESS
                        else -> media.status
                    }
                    if (targetStatus != media.status) {
                        mediaDao.updateMedia(media.copy(status = targetStatus, lastUpdated = System.currentTimeMillis()))
                    }
                }
            }
            matchedPositions.forEach { pos ->
                readerPendingPositionDao?.deleteByFileName(pos.normalizedFileName)
            }
        }
    }

    data class PendingClaimBookTarget(
        val epubUri: String,
        val fileName: String,
        val displayTitle: String? = null,
        val mediaTitle: String? = null
    )

    suspend fun claimPendingReaderDataBatch(
        books: List<PendingClaimBookTarget>,
        onProgress: suspend (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Int {
        if (books.isEmpty()) return 0
        val allPendingUris = buildSet {
            addAll(readerBookmarkDao?.getDistinctPendingUris().orEmpty())
            addAll(readerHighlightDao?.getDistinctPendingUris().orEmpty())
            addAll(readerSessionDao?.getDistinctPendingUris().orEmpty())
        }
        val allPendingPositions = readerPendingPositionDao?.getAllOnce().orEmpty()
        if (allPendingUris.isEmpty() && allPendingPositions.isEmpty()) {
            onProgress(books.size, books.size)
            return 0
        }

        val pendingUrisByExact = HashMap<String, MutableSet<String>>()
        val pendingUrisByStem = HashMap<String, MutableSet<String>>()
        val pendingUrisByStripped = HashMap<String, MutableSet<String>>()
        val pendingUrisByAuthorStripped = HashMap<String, MutableSet<String>>()
        val allAuthorStrippedEntries = ArrayList<Triple<String, String, String>>()
        allPendingUris.forEach { pUri ->
            val keyPart = pUri.removePrefix("pending://")
            val norm = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(keyPart)
            if (norm.isNotBlank()) pendingUrisByExact.getOrPut(norm) { HashSet() }.add(pUri)
            val stem = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeAlphanumericStem(keyPart)
            if (stem.length >= 2) pendingUrisByStem.getOrPut(stem) { HashSet() }.add(pUri)
            val stripped = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeBracketStrippedStem(keyPart)
            if (stripped.length >= 2) pendingUrisByStripped.getOrPut(stripped) { HashSet() }.add(pUri)
            val authorStripped = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeAuthorStrippedStem(keyPart)
            if (authorStripped.length >= 2) {
                pendingUrisByAuthorStripped.getOrPut(authorStripped) { HashSet() }.add(pUri)
                if (authorStripped.length >= 6) {
                    allAuthorStrippedEntries.add(Triple(authorStripped, authorStripped.filter { it.isDigit() }, pUri))
                }
            }
        }

        val posByExact = HashMap<String, MutableList<com.omnitrack.app.data.db.entity.ReaderPendingPositionEntity>>()
        val posByStem = HashMap<String, MutableList<com.omnitrack.app.data.db.entity.ReaderPendingPositionEntity>>()
        val posByStripped = HashMap<String, MutableList<com.omnitrack.app.data.db.entity.ReaderPendingPositionEntity>>()
        val posByAuthorStripped = HashMap<String, MutableList<com.omnitrack.app.data.db.entity.ReaderPendingPositionEntity>>()
        allPendingPositions.forEach { pos ->
            val norm = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(pos.normalizedFileName)
            if (norm.isNotBlank()) posByExact.getOrPut(norm) { ArrayList() }.add(pos)
            val stem = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeAlphanumericStem(pos.normalizedFileName)
            if (stem.length >= 2) posByStem.getOrPut(stem) { ArrayList() }.add(pos)
            val stripped = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeBracketStrippedStem(pos.normalizedFileName)
            if (stripped.length >= 2) posByStripped.getOrPut(stripped) { ArrayList() }.add(pos)
            val authorStripped = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeAuthorStrippedStem(pos.normalizedFileName)
            if (authorStripped.length >= 2) posByAuthorStripped.getOrPut(authorStripped) { ArrayList() }.add(pos)
        }

        val epubByUri = localEpubDao?.getAllOnce()?.associateBy { it.uri }.orEmpty()
        var claimedBooks = 0
        val total = books.size
        books.forEachIndexed { idx, book ->
            val candidates = listOfNotNull(book.fileName, book.displayTitle, book.mediaTitle)
                .map { it.trim() }.filter { it.isNotBlank() }
            if (candidates.isNotEmpty()) {
                val matchedUris = LinkedHashSet<String>()
                val matchedPos = ArrayList<com.omnitrack.app.data.db.entity.ReaderPendingPositionEntity>()
                candidates.forEach { raw ->
                    val norm = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(raw)
                    pendingUrisByExact[norm]?.let { matchedUris.addAll(it) }
                    posByExact[norm]?.let { matchedPos.addAll(it) }
                    val stem = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeAlphanumericStem(raw)
                    if (stem.length >= 2) {
                        pendingUrisByStem[stem]?.let { matchedUris.addAll(it) }
                        posByStem[stem]?.let { matchedPos.addAll(it) }
                    }
                    val stripped = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeBracketStrippedStem(raw)
                    if (stripped.length >= 2) {
                        pendingUrisByStripped[stripped]?.let { matchedUris.addAll(it) }
                        posByStripped[stripped]?.let { matchedPos.addAll(it) }
                    }
                    val authorStripped = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeAuthorStrippedStem(raw)
                    if (authorStripped.length >= 2) {
                        pendingUrisByAuthorStripped[authorStripped]?.let { matchedUris.addAll(it) }
                        posByAuthorStripped[authorStripped]?.let { matchedPos.addAll(it) }
                    }
                    if (authorStripped.length >= 6) {
                        val cDigits = authorStripped.filter { it.isDigit() }
                        for ((pStem, pDigits, pUri) in allAuthorStrippedEntries) {
                            if (pDigits == cDigits && (authorStripped.startsWith(pStem) || pStem.startsWith(authorStripped))) {
                                matchedUris.add(pUri)
                            }
                        }
                    }
                }
                var touched = false
                if (matchedUris.isNotEmpty()) {
                    var totalBm = 0
                    var totalHl = 0
                    var totalSess = 0
                    matchedUris.forEach { pUri ->
                        totalBm += readerBookmarkDao?.reassignEpubUri(pUri, book.epubUri) ?: 0
                        totalHl += readerHighlightDao?.reassignEpubUri(pUri, book.epubUri) ?: 0
                        totalSess += readerSessionDao?.reassignEpubUri(pUri, book.epubUri) ?: 0
                    }
                    if (totalBm > 0 || totalHl > 0 || totalSess > 0) {
                        touched = true
                        com.omnitrack.app.util.AppLogger.d(
                            "ReaderClaim",
                            "Batch claimed bm=$totalBm hl=$totalHl sess=$totalSess for '${book.fileName}'"
                        )
                    }
                }
                val bestPos = matchedPos.maxByOrNull { it.progressPercent }
                if (bestPos != null) {
                    val current = epubByUri[book.epubUri]
                    val pct = bestPos.progressPercent.coerceIn(0f, 100f)
                    val shouldApply = current == null ||
                        (current.readerProgressPercent <= 0.1f && current.readerChapterIndex == 0) ||
                        pct > current.readerProgressPercent
                    if (shouldApply) {
                        touched = true
                        localEpubDao?.updateReaderPosition(
                            uri = book.epubUri,
                            chapterIndex = bestPos.chapterIndex,
                            blockIndex = 0,
                            scrollOffsetPx = 0,
                            progressPercent = pct,
                            lastOpenedMs = bestPos.updatedAtMs
                        )
                    }
                    if (current != null && (current.moonProgressPercent == null || current.moonProgressPercent <= 0.1f) && pct > 0f) {
                        localEpubDao?.updateMoonProgressPercent(book.epubUri, pct)
                    }
                    val ownerMediaId = current?.mediaId
                    if (ownerMediaId != null && ownerMediaId > 0L) {
                        val media = mediaDao.getMediaByIdOnce(ownerMediaId)
                        if (media != null && media.status == TrackingStatus.PLAN_TO_TRACK) {
                            val targetStatus = when {
                                pct >= 95f -> TrackingStatus.COMPLETED
                                pct >= 1f -> TrackingStatus.IN_PROGRESS
                                else -> media.status
                            }
                            if (targetStatus != media.status) {
                                mediaDao.updateMedia(media.copy(status = targetStatus, lastUpdated = System.currentTimeMillis()))
                            }
                        }
                    }
                    matchedPos.forEach { pos ->
                        readerPendingPositionDao?.deleteByFileName(pos.normalizedFileName)
                    }
                }
                if (touched) claimedBooks++
            }
            if ((idx + 1) % 25 == 0 || idx + 1 == total) {
                onProgress(idx + 1, total)
            }
        }
        return claimedBooks
    }

    fun observeTotalWordsReadAllBooks(): Flow<Long> =
        (readerSessionDao?.observeTotalWordsReadAllBooks() ?: emptyFlow()).distinctUntilChanged()

    fun observeReaderHighlights(epubUri: String): Flow<List<ReaderHighlightEntity>> =
        (readerHighlightDao?.observeForEpub(epubUri) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getReaderHighlightsOnce(epubUri: String): List<ReaderHighlightEntity> =
        readerHighlightDao?.getForEpubOnce(epubUri).orEmpty()

    suspend fun upsertReaderHighlight(highlight: ReaderHighlightEntity): Long =
        readerHighlightDao?.upsert(highlight) ?: 0L

    suspend fun updateReaderHighlightStyleAndNote(id: Long, style: String, colorArgb: Int, noteText: String?) {
        readerHighlightDao?.updateStyleAndNote(id, style, colorArgb, noteText)
    }

    suspend fun deleteReaderHighlight(id: Long) {
        readerHighlightDao?.deleteById(id)
    }

    /**
     * Opt-in cleanup of exact stacked duplicate highlight rows (same book, chapter, block, offsets,
     * and normalized text). Keeps the row carrying a note/image first, otherwise the newest `id`.
     */
    suspend fun deduplicateReaderHighlights(): Int {
        val dao = readerHighlightDao ?: return 0
        val toDelete = ArrayList<Long>()
        val bestByKey = HashMap<String, ReaderHighlightEntity>()
        var afterId = Long.MIN_VALUE
        val pageSize = 500
        while (true) {
            val page = dao.getPageAfterId(afterId, pageSize)
            if (page.isEmpty()) break
            for (hl in page) {
                val key = "${hl.epubUri}|${hl.chapterIndex}|${hl.blockIndex}|${hl.startOffset}|${hl.endOffset}|${hl.selectedText.trim().lowercase()}"
                val prev = bestByKey[key]
                if (prev == null) {
                    bestByKey[key] = hl
                } else {
                    val hlHasContent = !hl.noteText.isNullOrBlank() || !hl.imagePath.isNullOrBlank()
                    val prevHasContent = !prev.noteText.isNullOrBlank() || !prev.imagePath.isNullOrBlank()
                    val keepNew = when {
                        hlHasContent && !prevHasContent -> true
                        !hlHasContent && prevHasContent -> false
                        else -> hl.id > prev.id
                    }
                    if (keepNew) {
                        toDelete.add(prev.id)
                        bestByKey[key] = hl
                    } else {
                        toDelete.add(hl.id)
                    }
                }
            }
            val lastId = page.last().id
            if (page.size < pageSize || lastId <= afterId) break
            afterId = lastId
        }
        toDelete.chunked(400).forEach { dao.deleteByIds(it) }
        return toDelete.size
    }

    data class ReaderDeduplicationResult(
        val highlightsRemoved: Int = 0,
        val bookmarksRemoved: Int = 0,
        val sessionsRemoved: Int = 0,
        val replaceRulesRemoved: Int = 0
    ) {
        val totalRemoved: Int
            get() = highlightsRemoved + bookmarksRemoved + sessionsRemoved + replaceRulesRemoved
    }

    /**
     * Opt-in cleanup of exact duplicate rows across reader_highlights, reader_bookmarks,
     * reader_sessions, and reader_replace_rules. Uses keyset pagination for large tables.
     */
    data class ReaderDataCounts(
        val highlightsCount: Int = 0,
        val bookmarksCount: Int = 0,
        val sessionsCount: Int = 0,
        val replaceRulesCount: Int = 0,
        val pendingPositionsCount: Int = 0
    )

    suspend fun getReaderDataCounts(): ReaderDataCounts {
        return ReaderDataCounts(
            highlightsCount = readerHighlightDao?.countAll() ?: 0,
            bookmarksCount = readerBookmarkDao?.countAll() ?: 0,
            sessionsCount = readerSessionDao?.countAll() ?: 0,
            replaceRulesCount = readerReplaceRuleDao?.getAllOnce()?.size ?: 0,
            pendingPositionsCount = readerPendingPositionDao?.getAllOnce()?.size ?: 0
        )
    }

    suspend fun clearReaderData(
        clearHighlightsAndNotes: Boolean,
        clearBookmarks: Boolean,
        clearSessions: Boolean,
        clearReplaceRules: Boolean,
        clearPendingPositions: Boolean
    ) {
        if (clearHighlightsAndNotes) readerHighlightDao?.deleteAll()
        if (clearBookmarks) readerBookmarkDao?.deleteAll()
        if (clearSessions) readerSessionDao?.deleteAll()
        if (clearReplaceRules) readerReplaceRuleDao?.deleteAll()
        if (clearPendingPositions) readerPendingPositionDao?.deleteAll()
    }

    suspend fun deduplicateAllReaderData(): ReaderDeduplicationResult {
        val hlRemoved = deduplicateReaderHighlights()
        val bmRemoved = deduplicateReaderBookmarks()
        val ssRemoved = deduplicateReaderSessions()
        val rrRemoved = deduplicateReaderReplaceRules()
        return ReaderDeduplicationResult(
            highlightsRemoved = hlRemoved,
            bookmarksRemoved = bmRemoved,
            sessionsRemoved = ssRemoved,
            replaceRulesRemoved = rrRemoved
        )
    }

    private suspend fun deduplicateReaderBookmarks(): Int {
        val dao = readerBookmarkDao ?: return 0
        val toDelete = ArrayList<Long>()
        val bestByKey = HashMap<String, ReaderBookmarkEntity>()
        var afterId = Long.MIN_VALUE
        val pageSize = 500
        while (true) {
            val page = dao.getPageAfterId(afterId, pageSize)
            if (page.isEmpty()) break
            for (bm in page) {
                val key = "${bm.epubUri}|${bm.chapterIndex}|${bm.blockIndex}|${bm.scrollOffsetPx}|${bm.snippet.trim().lowercase()}"
                val prev = bestByKey[key]
                if (prev == null) {
                    bestByKey[key] = bm
                } else if (bm.id > prev.id) {
                    toDelete.add(prev.id)
                    bestByKey[key] = bm
                } else {
                    toDelete.add(bm.id)
                }
            }
            val lastId = page.last().id
            if (page.size < pageSize || lastId <= afterId) break
            afterId = lastId
        }
        toDelete.chunked(400).forEach { dao.deleteByIds(it) }
        return toDelete.size
    }

    private suspend fun deduplicateReaderSessions(): Int {
        val dao = readerSessionDao ?: return 0
        val toDelete = ArrayList<Long>()
        val bestByKey = HashMap<String, ReaderSessionEntity>()
        val mergedUpdates = HashMap<Long, ReaderSessionEntity>()
        var afterId = Long.MIN_VALUE
        val pageSize = 500
        while (true) {
            val page = dao.getPageAfterId(afterId, pageSize)
            if (page.isEmpty()) break
            for (ss in page) {
                val key = "${ss.epubUri}|${ss.dateEpochDay}"
                val prev = bestByKey[key]
                if (prev == null) {
                    bestByKey[key] = ss
                } else {
                    val keep = if (ss.id > prev.id) ss else prev
                    val drop = if (ss.id > prev.id) prev else ss
                    val currentKeep = mergedUpdates[keep.id] ?: keep
                    val currentDrop = mergedUpdates.remove(drop.id) ?: drop
                    val maxDur = maxOf(currentKeep.durationSeconds, currentDrop.durationSeconds)
                    val maxWords = maxOf(currentKeep.wordsRead, currentDrop.wordsRead)
                    val maxPct = maxOf(currentKeep.progressPercent, currentDrop.progressPercent)
                    val avgWpm = if (maxDur >= 10 && maxWords > 0) {
                        ((maxWords.toDouble() / maxDur.toDouble()) * 60.0).toInt().coerceIn(40, 1500)
                    } else maxOf(currentKeep.avgWpm, currentDrop.avgWpm)
                    mergedUpdates[keep.id] = currentKeep.copy(
                        durationSeconds = maxDur,
                        wordsRead = maxWords,
                        avgWpm = avgWpm,
                        progressPercent = maxPct,
                        updatedAtMs = maxOf(currentKeep.updatedAtMs, currentDrop.updatedAtMs)
                    )
                    bestByKey[key] = keep
                    toDelete.add(drop.id)
                }
            }
            val lastId = page.last().id
            if (page.size < pageSize || lastId <= afterId) break
            afterId = lastId
        }
        if (mergedUpdates.isNotEmpty()) {
            mergedUpdates.values.chunked(250).forEach { dao.upsertAll(it) }
        }
        toDelete.chunked(400).forEach { dao.deleteByIds(it) }
        return toDelete.size
    }

    private suspend fun deduplicateReaderReplaceRules(): Int {
        val dao = readerReplaceRuleDao ?: return 0
        val rules = dao.getAllOnce()
        if (rules.isEmpty()) return 0
        val toDelete = ArrayList<Long>()
        val bestByKey = HashMap<String, ReaderReplaceRuleEntity>(rules.size)
        for (rule in rules) {
            val key = "${rule.scopeKey}|${rule.isTtsFilter}|${rule.isRegex}|${rule.caseSensitive}|${rule.originalText}|${rule.replacementText}"
            val prev = bestByKey[key]
            if (prev == null) {
                bestByKey[key] = rule
            } else {
                val keepNew = when {
                    rule.isEnabled && !prev.isEnabled -> true
                    !rule.isEnabled && prev.isEnabled -> false
                    else -> rule.id < prev.id
                }
                if (keepNew) {
                    toDelete.add(prev.id)
                    bestByKey[key] = rule
                } else {
                    toDelete.add(rule.id)
                }
            }
        }
        toDelete.chunked(400).forEach { dao.deleteByIds(it) }
        return toDelete.size
    }

    fun observeReaderSessions(epubUri: String): Flow<List<ReaderSessionEntity>> =
        (readerSessionDao?.observeForEpub(epubUri) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getReaderSessionsOnce(epubUri: String): List<ReaderSessionEntity> =
        readerSessionDao?.getForEpubOnce(epubUri).orEmpty()

    suspend fun recordReaderSession(
        epubUri: String,
        durationSecondsDelta: Int,
        wordsReadDelta: Int,
        progressPercent: Float
    ) {
        val dao = readerSessionDao ?: return
        if (durationSecondsDelta <= 0 && wordsReadDelta <= 0) return
        val epochDay = System.currentTimeMillis() / 86_400_000L
        val existing = dao.getForEpubAndDay(epubUri, epochDay)
        val totalSec = (existing?.durationSeconds ?: 0) + durationSecondsDelta.coerceAtLeast(0)
        val totalWords = (existing?.wordsRead ?: 0) + wordsReadDelta.coerceAtLeast(0)
        val avgWpm = if (totalSec >= 10 && totalWords > 0) {
            ((totalWords.toDouble() / totalSec.toDouble()) * 60.0).toInt().coerceIn(40, 1500)
        } else {
            existing?.avgWpm ?: 0
        }
        dao.upsert(
            ReaderSessionEntity(
                id = existing?.id ?: 0L,
                epubUri = epubUri,
                dateEpochDay = epochDay,
                durationSeconds = totalSec,
                wordsRead = totalWords,
                avgWpm = avgWpm,
                progressPercent = progressPercent.coerceIn(0f, 100f),
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    fun observeChildGroups(parentId: Long): Flow<List<LibraryGroupEntity>> =
        (libraryGroupDao?.observeChildGroups(parentId) ?: emptyFlow()).distinctUntilChanged()

    suspend fun createOrGetLibraryGroup(name: String, parentGroupId: Long? = null): Long {
        val dao = libraryGroupDao ?: return 0L
        val trimmed = name.trim()
        val existing = dao.getAllGroupsOnce().firstOrNull {
            it.name.equals(trimmed, ignoreCase = true) && it.parentGroupId == parentGroupId
        }
        if (existing != null) return existing.id
        return dao.insertGroup(
            LibraryGroupEntity(
                name = trimmed,
                parentGroupId = parentGroupId
            )
        )
    }

    suspend fun assignMediaIdsToLibraryGroup(groupId: Long, mediaIds: List<Long>) {
        if (groupId <= 0L || mediaIds.isEmpty()) return
        libraryGroupDao?.assignMediaIdsToGroup(groupId, mediaIds)
    }
    fun observeLocalEpubsForMedia(mediaId: Long): Flow<List<LocalEpubFileEntity>> =
        (localEpubDao?.observeForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getLocalEpubsForMediaOnce(mediaId: Long): List<LocalEpubFileEntity> =
        localEpubDao?.getForMediaOnce(mediaId).orEmpty()

    suspend fun getLocalEpubsForFolderOnce(folderId: String): List<LocalEpubFileEntity> =
        localEpubDao?.getForFolderOnce(folderId).orEmpty()

    suspend fun getAllLocalEpubsOnce(): List<LocalEpubFileEntity> =
        localEpubDao?.getAllOnce().orEmpty()

    suspend fun upsertLocalEpubs(items: List<LocalEpubFileEntity>) {
        if (items.isNotEmpty()) localEpubDao?.upsertAll(items)
    }

    suspend fun deleteLocalEpubsForFolder(folderId: String) {
        localEpubDao?.deleteByFolder(folderId)
    }

    suspend fun deleteLocalEpubsByUris(uris: List<String>) {
        if (uris.isNotEmpty()) localEpubDao?.deleteByUris(uris)
    }

    suspend fun reassignLocalEpubsMediaId(oldMediaId: Long, newMediaId: Long) {
        localEpubDao?.reassignMediaId(oldMediaId, newMediaId)
    }

    suspend fun updateLocalEpubVolumeLabel(uri: String, label: String?, sortKey: Float?) {
        localEpubDao?.updateVolumeLabel(uri, label, sortKey)
    }

    suspend fun updateLocalEpubMoonProgress(uri: String, percent: Float?) {
        localEpubDao?.updateMoonProgressPercent(uri, percent)
    }

    suspend fun updateLocalEpubSortOrders(orderedUris: List<String>) {
        orderedUris.forEachIndexed { idx, uri ->
            localEpubDao?.updateManualSortOrder(uri, idx)
        }
    }

    suspend fun reassignSingleLocalEpub(uri: String, newMediaId: Long) {
        localEpubDao?.reassignSingleUriMediaId(uri, newMediaId)
    }

    suspend fun deleteLocalEpubByUri(uri: String) {
        localEpubDao?.deleteByUri(uri)
    }

    suspend fun getLocalEpubByUri(uri: String): LocalEpubFileEntity? =
        localEpubDao?.getByUri(uri)

    suspend fun updateLocalEpubPinState(uri: String, isPinned: Boolean) {
        localEpubDao?.updatePinState(uri, isPinned)
    }

    suspend fun updateLocalEpubReaderPosition(
        uri: String,
        chapterIndex: Int,
        blockIndex: Int,
        scrollOffsetPx: Int,
        progressPercent: Float,
        lastOpenedMs: Long = System.currentTimeMillis()
    ) {
        localEpubDao?.updateReaderPosition(
            uri = uri,
            chapterIndex = chapterIndex,
            blockIndex = blockIndex,
            scrollOffsetPx = scrollOffsetPx,
            progressPercent = progressPercent,
            lastOpenedMs = lastOpenedMs
        )
    }

    suspend fun updateLocalEpubWordCountAndPath(uri: String, wordCount: Int?, readablePath: String?) {
        localEpubDao?.updateWordCountAndPath(uri, wordCount, readablePath)
    }

    suspend fun updateLocalEpubProgressSettings(
        uri: String,
        progressMode: String,
        chapterOffset: Int,
        manualProgressLocked: Boolean
    ) {
        localEpubDao?.updateProgressSettings(uri, progressMode, chapterOffset, manualProgressLocked)
    }

    fun observeReaderBookmarks(epubUri: String): Flow<List<ReaderBookmarkEntity>> =
        (readerBookmarkDao?.observeForEpub(epubUri) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getReaderBookmarksOnce(epubUri: String): List<ReaderBookmarkEntity> =
        readerBookmarkDao?.getForEpubOnce(epubUri).orEmpty()

    suspend fun insertReaderBookmark(bookmark: ReaderBookmarkEntity): Long =
        readerBookmarkDao?.insert(bookmark) ?: -1L

    suspend fun deleteReaderBookmarkById(id: Long) {
        readerBookmarkDao?.deleteById(id)
    }
    fun getFanficChapters(mediaId: Long): Flow<List<FanficChapterEntity>> =
        (fanficChapterDao?.getChaptersForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getFanficChaptersOnce(mediaId: Long): List<FanficChapterEntity> =
        fanficChapterDao?.getChaptersForMediaOnce(mediaId) ?: emptyList()

    suspend fun insertFanficChapter(chapter: FanficChapterEntity): Long? =
        fanficChapterDao?.insertChapter(chapter)

    suspend fun insertFanficChapters(chapters: List<FanficChapterEntity>) {
        if (chapters.isNotEmpty()) fanficChapterDao?.insertChapters(chapters)
    }

    suspend fun updateFanficChapter(chapter: FanficChapterEntity) {
        fanficChapterDao?.updateChapter(chapter)
    }

    suspend fun deleteFanficChapterById(chapterId: Long) {
        fanficChapterDao?.deleteChapterById(chapterId)
    }

    suspend fun upsertFanficChaptersPreservingReadState(
        mediaId: Long,
        incomingChapters: List<FanficChapterEntity>
    ) {
        val dao = fanficChapterDao ?: return
        if (mediaId <= 0L || incomingChapters.isEmpty()) return
        val existing = dao.getChaptersForMediaOnce(mediaId)
        val byUrl = existing.filter { !it.chapterUrl.isNullOrBlank() }.associateBy { it.chapterUrl!!.trim() }
        val byKey = existing.associateBy { it.category to it.chapterNumber }

        val merged = incomingChapters.mapIndexed { idx, inc ->
            val old = inc.chapterUrl?.trim()?.let { byUrl[it] } ?: byKey[inc.category to inc.chapterNumber]
            inc.copy(
                id = old?.id ?: 0L,
                mediaId = mediaId,
                isRead = old?.isRead ?: inc.isRead,
                readAtMs = old?.readAtMs ?: inc.readAtMs,
                userRating = old?.userRating ?: inc.userRating,
                userNote = old?.userNote ?: inc.userNote,
                isBookmarked = old?.isBookmarked ?: inc.isBookmarked,
                sortOrder = if (inc.sortOrder != 0) inc.sortOrder else idx
            )
        }
        dao.deleteChaptersForMedia(mediaId)
        dao.insertChapters(merged)
    }
    fun getComicIssues(mediaId: Long): Flow<List<ComicIssueEntity>> =
        (comicIssueDao?.getIssuesForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getComicIssuesOnce(mediaId: Long): List<ComicIssueEntity> =
        comicIssueDao?.getIssuesForMediaOnce(mediaId) ?: emptyList()

    suspend fun insertComicIssue(issue: ComicIssueEntity): Long? = comicIssueDao?.insertIssue(issue)

    suspend fun insertComicIssues(issues: List<ComicIssueEntity>) {
        if (issues.isNotEmpty()) comicIssueDao?.insertIssues(issues)
    }

    suspend fun updateComicIssue(issue: ComicIssueEntity) {
        comicIssueDao?.updateIssue(issue)
    }

    suspend fun deleteComicIssueById(issueId: Long) {
        comicIssueDao?.deleteIssueById(issueId)
    }
    fun getBookEntries(mediaId: Long): Flow<List<BookEntryEntity>> =
        (bookEntryDao?.getEntriesForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getBookEntriesOnce(mediaId: Long): List<BookEntryEntity> =
        bookEntryDao?.getEntriesForMediaOnce(mediaId) ?: emptyList()

    suspend fun insertBookEntry(entry: BookEntryEntity): Long? = bookEntryDao?.insertEntry(entry)

    suspend fun insertBookEntries(entries: List<BookEntryEntity>) {
        if (entries.isNotEmpty()) bookEntryDao?.insertEntries(entries)
    }

    suspend fun updateBookEntry(entry: BookEntryEntity) {
        bookEntryDao?.updateEntry(entry)
    }

    suspend fun deleteBookEntryById(entryId: Long) {
        bookEntryDao?.deleteEntryById(entryId)
    }

    fun getBookQuotes(mediaId: Long): Flow<List<BookQuoteEntity>> =
        (bookQuoteDao?.getQuotesForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getBookQuotesOnce(mediaId: Long): List<BookQuoteEntity> =
        bookQuoteDao?.getQuotesForMediaOnce(mediaId) ?: emptyList()

    suspend fun insertBookQuote(quote: BookQuoteEntity): Long? = bookQuoteDao?.insertQuote(quote)

    suspend fun insertBookQuotes(quotes: List<BookQuoteEntity>) {
        if (quotes.isNotEmpty()) bookQuoteDao?.insertQuotes(quotes)
    }

    suspend fun updateBookQuote(quote: BookQuoteEntity) {
        bookQuoteDao?.updateQuote(quote)
    }

    suspend fun deleteBookQuoteById(quoteId: Long) {
        bookQuoteDao?.deleteQuoteById(quoteId)
    }
    fun getGameEntries(mediaId: Long): Flow<List<GameEntryEntity>> =
        (gameEntryDao?.getEntriesForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getGameEntriesOnce(mediaId: Long): List<GameEntryEntity> =
        gameEntryDao?.getEntriesForMediaOnce(mediaId) ?: emptyList()

    suspend fun insertGameEntry(entry: GameEntryEntity): Long? = gameEntryDao?.insertEntry(entry)

    suspend fun insertGameEntries(entries: List<GameEntryEntity>) {
        if (entries.isNotEmpty()) gameEntryDao?.insertEntries(entries)
    }

    suspend fun updateGameEntry(entry: GameEntryEntity) {
        gameEntryDao?.updateEntry(entry)
    }

    suspend fun deleteGameEntryById(entryId: Long) {
        gameEntryDao?.deleteEntryById(entryId)
    }

    fun getVnRoutes(mediaId: Long): Flow<List<VnRouteEntity>> =
        (vnRouteDao?.getRoutesForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getVnRoutesOnce(mediaId: Long): List<VnRouteEntity> =
        vnRouteDao?.getRoutesForMediaOnce(mediaId) ?: emptyList()

    suspend fun insertVnRoute(route: VnRouteEntity): Long? = vnRouteDao?.insertRoute(route)

    suspend fun insertVnRoutes(routes: List<VnRouteEntity>) {
        if (routes.isNotEmpty()) vnRouteDao?.insertRoutes(routes)
    }

    suspend fun updateVnRoute(route: VnRouteEntity) {
        vnRouteDao?.updateRoute(route)
    }

    suspend fun deleteVnRouteById(routeId: Long) {
        vnRouteDao?.deleteRouteById(routeId)
    }
    fun getEpisodeProgress(mediaId: Long): Flow<List<EpisodeProgressEntity>> =
        (episodeProgressDao?.getProgressForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getEpisodeProgressOnce(mediaId: Long): List<EpisodeProgressEntity> =
        episodeProgressDao?.getAllProgressForMediaOnce(mediaId) ?: emptyList()

    /**
     * Merges watched episode pairs into Room without clearing existing local watched states or metadata.
     */
    suspend fun markEpisodesWatchedAdditive(mediaId: Long, episodes: List<Pair<Int, Int>>) {
        if (episodeProgressDao == null || mediaId <= 0L || episodes.isEmpty()) return
        val now = System.currentTimeMillis()
        val existingMap = episodeProgressDao.getAllProgressForMediaOnce(mediaId)
            .associateBy { it.seasonNumber to it.episodeNumber }
        val toUpsert = episodes.distinct().mapNotNull { (s, e) ->
            val existing = existingMap[s to e]
            if (existing?.isWatched == true) {
                null
            } else {
                EpisodeProgressEntity(
                    mediaId = mediaId,
                    seasonNumber = s,
                    episodeNumber = e,
                    isWatched = true,
                    watchedAtMs = existing?.watchedAtMs ?: now,
                    userRating = existing?.userRating,
                    userNote = existing?.userNote,
                    isBookmarked = existing?.isBookmarked ?: false,
                    customLabel = existing?.customLabel
                )
            }
        }
        if (toUpsert.isNotEmpty()) {
            episodeProgressDao.insertOrUpdateAll(toUpsert)
        }
    }

    suspend fun findLinkedChildren(parentId: Long): List<MediaItemEntity> =
        if (parentId <= 0L) emptyList() else mediaDao.findLinkedChildren(parentId)

    suspend fun updateLinkedParent(id: Long, parentId: Long?, seasonNumber: Int?) {
        if (id > 0L) mediaDao.updateLinkedParent(id, parentId, seasonNumber)
    }

    fun observeSeasonMeta(mediaId: Long): Flow<List<SeasonMetaEntity>> =
        (seasonMetaDao?.observeForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getSeasonMetaOnce(mediaId: Long): List<SeasonMetaEntity> =
        seasonMetaDao?.getForMediaOnce(mediaId).orEmpty()

    suspend fun upsertSeasonMeta(mediaId: Long, seasonNumber: Int, rating: Float?, note: String?) {
        if (seasonMetaDao == null || mediaId <= 0L) return
        val normalizedNote = note?.trim()?.takeIf { it.isNotBlank() }
        seasonMetaDao.upsert(
            SeasonMetaEntity(
                mediaId = mediaId,
                seasonNumber = seasonNumber,
                userRating = rating,
                userNote = normalizedNote,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    fun observeCrossMediumEditions(groupId: String?): Flow<List<MediaItemEntity>> =
        if (groupId.isNullOrBlank()) emptyFlow() else mediaDao.observeByCrossMediumGroup(groupId).distinctUntilChanged()

    suspend fun linkCrossMediumEditions(primaryId: Long, targetId: Long): String? {
        if (primaryId <= 0L || targetId <= 0L || primaryId == targetId) return null
        val a = mediaDao.getMediaByIdOnce(primaryId) ?: return null
        val b = mediaDao.getMediaByIdOnce(targetId) ?: return null
        val existingGroup = a.crossMediumGroupId?.takeIf { it.isNotBlank() }
            ?: b.crossMediumGroupId?.takeIf { it.isNotBlank() }
        val groupId = existingGroup ?: "grp_${minOf(a.id, b.id)}_${System.currentTimeMillis()}"
        if (a.crossMediumGroupId != groupId) {
            mediaDao.updateCrossMediumGroupId(a.id, groupId)
        }
        val oldBGroup = b.crossMediumGroupId?.takeIf { it.isNotBlank() && it != groupId }
        if (oldBGroup != null) {
            val siblings = mediaDao.getByCrossMediumGroupOnce(oldBGroup)
            siblings.forEach { s -> mediaDao.updateCrossMediumGroupId(s.id, groupId) }
        } else {
            mediaDao.updateCrossMediumGroupId(b.id, groupId)
        }
        return groupId
    }

    suspend fun unlinkCrossMediumEdition(itemId: Long) {
        if (itemId <= 0L) return
        val item = mediaDao.getMediaByIdOnce(itemId) ?: return
        val groupId = item.crossMediumGroupId?.takeIf { it.isNotBlank() } ?: return
        mediaDao.updateCrossMediumGroupId(itemId, null)
        val remaining = mediaDao.getByCrossMediumGroupOnce(groupId)
        if (remaining.size <= 1) {
            remaining.forEach { r -> mediaDao.updateCrossMediumGroupId(r.id, null) }
        }
    }

    suspend fun findMediaByAnilistIds(ids: List<Long>): List<MediaItemEntity> =
        if (ids.isEmpty()) emptyList() else mediaDao.findByAnilistIds(ids.distinct())

    suspend fun findMediaByMalIds(ids: List<Long>): List<MediaItemEntity> =
        if (ids.isEmpty()) emptyList() else mediaDao.findByMalIds(ids.distinct())

    fun getWatchedTimestampsSince(sinceMs: Long): Flow<List<Long>> =
        (episodeProgressDao?.getWatchedTimestampsSince(sinceMs) ?: emptyFlow()).distinctUntilChanged()

    suspend fun setEpisodeWatched(mediaId: Long, seasonNumber: Int, episodeNumber: Int, isWatched: Boolean) {
        if (episodeProgressDao == null) return
        val existing = episodeProgressDao.getEpisodeProgressOnce(mediaId, seasonNumber, episodeNumber)
        val entity = EpisodeProgressEntity(
            mediaId = mediaId,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            isWatched = isWatched,
            watchedAtMs = if (isWatched) (existing?.watchedAtMs ?: System.currentTimeMillis()) else null,
            userRating = existing?.userRating,
            userNote = existing?.userNote,
            isBookmarked = existing?.isBookmarked ?: false,
            customLabel = existing?.customLabel
        )
        episodeProgressDao.insertOrUpdate(entity)
    }

    suspend fun setMultipleEpisodesWatched(mediaId: Long, episodes: List<Pair<Int, Int>>, isWatched: Boolean) {
        if (episodeProgressDao == null) return
        val now = System.currentTimeMillis()
        val existingMap = episodeProgressDao.getAllProgressForMediaOnce(mediaId)
            .associateBy { it.seasonNumber to it.episodeNumber }
        val list = episodes.map { (s, e) ->
            val existing = existingMap[s to e]
            EpisodeProgressEntity(
                mediaId = mediaId,
                seasonNumber = s,
                episodeNumber = e,
                isWatched = isWatched,
                watchedAtMs = if (isWatched) (existing?.watchedAtMs ?: now) else null,
                userRating = existing?.userRating,
                userNote = existing?.userNote,
                isBookmarked = existing?.isBookmarked ?: false,
                customLabel = existing?.customLabel
            )
        }
        episodeProgressDao.insertOrUpdateAll(list)
    }

    suspend fun updateEpisodeMetadata(
        mediaId: Long,
        seasonNumber: Int,
        episodeNumber: Int,
        userRating: Float?,
        userNote: String?,
        isBookmarked: Boolean,
        customLabel: String?,
        isNoteSpoiler: Boolean? = null
    ) {
        if (episodeProgressDao == null || mediaId <= 0L) return
        val existing = episodeProgressDao.getEpisodeProgressOnce(mediaId, seasonNumber, episodeNumber)
        val entity = EpisodeProgressEntity(
            mediaId = mediaId,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            isWatched = existing?.isWatched ?: false,
            watchedAtMs = existing?.watchedAtMs,
            userRating = userRating,
            userNote = userNote?.trim()?.takeIf { it.isNotBlank() },
            isNoteSpoiler = isNoteSpoiler ?: existing?.isNoteSpoiler ?: false,
            isBookmarked = isBookmarked,
            customLabel = customLabel?.trim()?.takeIf { it.isNotBlank() }
        )
        episodeProgressDao.insertOrUpdate(entity)
    }
    fun getAllMedia(): Flow<List<MediaItemEntity>> = mediaDao.getAllMedia().distinctUntilChanged()

    fun getAllMediaSummaries(): Flow<List<MediaCardSummary>> = mediaDao.getAllMediaSummaries().distinctUntilChanged()

    fun getMediaById(id: Long): Flow<MediaItemEntity?> = mediaDao.getMediaById(id).distinctUntilChanged()

    suspend fun getMediaByIdOnce(id: Long): MediaItemEntity? = mediaDao.getMediaByIdOnce(id)

    suspend fun getAllMediaOnce(): List<MediaItemEntity> = mediaDao.getAllMediaOnce()

    suspend fun deleteMediaById(id: Long) {
        localEpubDao?.deleteByMediaId(id)
        mediaDao.deleteMediaById(id)
    }

    suspend fun deletePendingSyncTasksFor(mediaId: Long, trackerType: String) {
        syncQueueDao?.deletePendingFor(mediaId, trackerType)
    }

    fun getFilteredMedia(type: MediaType, status: TrackingStatus): Flow<List<MediaItemEntity>> =
        (if (type == MediaType.ALL && status == TrackingStatus.ALL) {
            mediaDao.getAllMedia()
        } else {
            mediaDao.getFilteredMedia(type, status)
        }).distinctUntilChanged()

    fun searchMedia(query: String): Flow<List<MediaItemEntity>> = mediaDao.searchMedia(query).distinctUntilChanged()

    suspend fun findExistingMedia(
        anilistId: Long? = null,
        malId: Long? = null,
        tmdbId: Long? = null,
        vndbId: String? = null,
        igdbId: Long? = null,
        steamAppId: Long? = null,
        openLibraryId: String? = null,
        hardcoverId: String? = null,
        isbn: String? = null,
        comicVineId: Long? = null,
        metronId: Long? = null,
        fanficWorkId: String? = null,
        fanficSourceUrl: String? = null,
        title: String? = null,
        mediaType: MediaType? = null
    ): MediaItemEntity? {
        if (!fanficWorkId.isNullOrBlank()) {
            val found = mediaDao.findByFanficWorkId(fanficWorkId.trim())
            if (found != null) return found
        }
        if (!fanficSourceUrl.isNullOrBlank()) {
            val found = mediaDao.findByFanficUrl(fanficSourceUrl.trim())
            if (found != null) return found
        }
        if (!vndbId.isNullOrBlank()) {
            val found = mediaDao.findByVndbId(vndbId.trim())
            if (found != null) return found
        }
        if (mediaType == MediaType.COMIC) {
            if (comicVineId != null && comicVineId > 0) {
                val found = mediaDao.findByComicVineId(comicVineId, MediaType.COMIC)
                if (found != null) return found
            }
            if (metronId != null && metronId > 0) {
                val found = mediaDao.findByMetronId(metronId, MediaType.COMIC)
                if (found != null) return found
            }
        }
        if (mediaType == MediaType.BOOK) {
            if (!hardcoverId.isNullOrBlank()) {
                val found = mediaDao.findByHardcoverId(hardcoverId.trim(), MediaType.BOOK)
                if (found != null) return found
            }
            if (!openLibraryId.isNullOrBlank()) {
                val found = mediaDao.findByOpenLibraryId(openLibraryId.trim(), MediaType.BOOK)
                if (found != null) return found
            }
            if (!isbn.isNullOrBlank()) {
                val found = mediaDao.findByIsbn(isbn.trim(), MediaType.BOOK)
                if (found != null) return found
            }
        }
        if (igdbId != null && igdbId > 0 && mediaType == MediaType.GAME) {
            val found = mediaDao.findByIgdbId(igdbId, MediaType.GAME)
            if (found != null) return found
        }
        if (steamAppId != null && steamAppId > 0 && mediaType == MediaType.GAME) {
            val found = mediaDao.findBySteamAppId(steamAppId, MediaType.GAME)
            if (found != null) return found
        }
        if (anilistId != null && anilistId > 0) {
            val found = mediaDao.findByAnilistId(anilistId)
            if (found != null) return found
        }
        if (malId != null && malId > 0) {
            val found = mediaDao.findByMalId(malId)
            if (found != null) return found
        }
        if (tmdbId != null && tmdbId > 0) {
            val found = mediaDao.findByTmdbId(tmdbId)
            if (found != null) return found
        }
        if (!title.isNullOrBlank() && mediaType != null) {
            val found = mediaDao.findByTitleAndType(title.trim(), mediaType)
            if (found != null) return found
        }
        return null
    }

    fun getVisibleCategories(): Flow<List<CategoryEntity>> = categoryDao.getVisibleCategories().distinctUntilChanged()

    fun getAllCategories(): Flow<List<CategoryEntity>> = categoryDao.getAllCategories().distinctUntilChanged()

    suspend fun insertMedia(item: MediaItemEntity): Long = mediaDao.insertMedia(item)

    suspend fun insertAllMedia(items: List<MediaItemEntity>) = mediaDao.insertAll(items)

    suspend fun updateMedia(item: MediaItemEntity) = mediaDao.updateMedia(item)

    suspend fun updateMediaList(items: List<MediaItemEntity>) {
        if (items.isNotEmpty()) mediaDao.updateMediaList(items)
    }

    suspend fun updateProgress(id: Long, progress: Double) = mediaDao.updateProgress(id, progress)

    suspend fun updateCover(id: Long, coverUrl: String) = mediaDao.updateCover(id, coverUrl)

    suspend fun updateBanner(id: Long, bannerUrl: String?) = mediaDao.updateBanner(id, bannerUrl)

    suspend fun updateCustomCover(id: Long, path: String?) = mediaDao.updateCustomCoverPath(id, path)

    suspend fun updateCustomBanner(id: Long, path: String?) = mediaDao.updateCustomBannerPath(id, path)

    suspend fun updateArtworkRole(id: Long, role: String) = mediaDao.updateArtworkRole(id, role)

    suspend fun updateBannerFraming(id: Long, focalX: Float, focalY: Float, zoom: Float) =
        mediaDao.updateBannerFraming(id, focalX, focalY, zoom)

    suspend fun updateEnrichment(id: Long, clearart: String?, score: Float?, imdb: Float?, rt: Int?, meta: Int?, trakt: Int? = null, audience: Int? = null) =
        mediaDao.updateEnrichment(id, clearart, score, imdb, rt, meta, trakt, audience)

    suspend fun deleteMedia(item: MediaItemEntity) {
        localEpubDao?.deleteByMediaId(item.id)
        mediaDao.deleteMedia(item)
    }

    suspend fun insertCategory(category: CategoryEntity): Long = categoryDao.insertCategory(category)

    suspend fun insertAllCategories(categories: List<CategoryEntity>) = categoryDao.insertAll(categories)

    suspend fun updateCategory(category: CategoryEntity) = categoryDao.updateCategory(category)

    suspend fun deleteCategory(category: CategoryEntity) = categoryDao.deleteCategory(category)

    fun getPendingSyncTasks(): Flow<List<SyncQueueEntity>> = syncQueueDao?.getPendingTasks() ?: emptyFlow()

    suspend fun getPendingSyncTasksSnapshot(): List<SyncQueueEntity> = syncQueueDao?.getPendingTasksSnapshot() ?: emptyList()

    suspend fun enqueueSyncTask(task: SyncQueueEntity): Long? = syncQueueDao?.enqueue(task)

    suspend fun deleteSyncTask(id: Long) = syncQueueDao?.deleteTask(id)

    suspend fun incrementSyncTaskRetryCount(id: Long) = syncQueueDao?.incrementRetryCount(id)

    suspend fun deleteAllSyncTasksForTracker(trackerType: String) = syncQueueDao?.deleteAllForTracker(trackerType)

    suspend fun getAllEpisodeProgressOnce(mediaId: Long): List<EpisodeProgressEntity> =
        episodeProgressDao?.getAllProgressForMediaOnce(mediaId) ?: emptyList()

    suspend fun clearSyncQueue() = syncQueueDao?.clearQueue()

    suspend fun unbindAllTrackersInLibrary(): Int {
        val all = mediaDao.getAllMediaOnce()
        val toUpdate = all.mapNotNull { item ->
            val hasAnyBinding = item.anilistId != null ||
                item.malId != null ||
                item.traktId != null ||
                item.simklId != null ||
                item.tmdbId != null ||
                !item.imdbId.isNullOrBlank() ||
                !item.vndbId.isNullOrBlank() ||
                !item.comickId.isNullOrBlank() ||
                !item.hardcoverId.isNullOrBlank() ||
                !item.mangadexId.isNullOrBlank() ||
                item.bangumiId != null ||
                item.igdbId != null ||
                item.steamAppId != null ||
                !item.openLibraryId.isNullOrBlank() ||
                item.comicVineId != null ||
                item.metronId != null ||
                !item.mangaUpdatesId.isNullOrBlank() ||
                item.kitsuId != null
            if (!hasAnyBinding) null
            else item.copy(
                anilistId = null,
                malId = null,
                traktId = null,
                simklId = null,
                tmdbId = null,
                imdbId = null,
                vndbId = null,
                comickId = null,
                hardcoverId = null,
                mangadexId = null,
                bangumiId = null,
                igdbId = null,
                steamAppId = null,
                openLibraryId = null,
                comicVineId = null,
                metronId = null,
                mangaUpdatesId = null,
                kitsuId = null,
                isSimklStatusLocked = false,
                simklStatus = null,
                isAnilistStatusLocked = false,
                anilistStatus = null,
                isMalStatusLocked = false,
                malStatus = null,
                isBangumiStatusLocked = false,
                bangumiStatus = null,
                isTraktStatusLocked = false,
                traktStatus = null,
                isComickStatusLocked = false,
                comickStatus = null,
                matchedTrackerMetaJson = null,
                trackerOverridesJson = null,
                trackerProgressOverrides = null,
                lastUpdated = System.currentTimeMillis()
            )
        }
        if (toUpdate.isNotEmpty()) {
            mediaDao.updateMediaList(toUpdate)
            syncQueueDao?.clearQueue()
        }
        return toUpdate.size
    }

    // Library Groups (Room v27 multi-group membership)
    fun getAllLibraryGroups(): Flow<List<LibraryGroupEntity>> =
        (libraryGroupDao?.getAllGroups() ?: emptyFlow()).distinctUntilChanged()

    suspend fun getAllLibraryGroupsOnce(): List<LibraryGroupEntity> =
        libraryGroupDao?.getAllGroupsOnce() ?: emptyList()

    fun observeLibraryGroupById(groupId: Long): Flow<LibraryGroupEntity?> =
        (libraryGroupDao?.observeGroupById(groupId) ?: emptyFlow()).distinctUntilChanged()

    fun getAllLibraryGroupMemberships(): Flow<List<LibraryGroupItemEntity>> =
        (libraryGroupDao?.getAllMemberships() ?: emptyFlow()).distinctUntilChanged()

    fun observeMembershipsForGroup(groupId: Long): Flow<List<LibraryGroupItemEntity>> =
        (libraryGroupDao?.observeMembershipsForGroup(groupId) ?: emptyFlow()).distinctUntilChanged()

    fun observeGroupMembershipForMedia(mediaId: Long): Flow<LibraryGroupItemEntity?> =
        (libraryGroupDao?.observeMembershipForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

    suspend fun createLibraryGroup(name: String, parentGroupId: Long? = null): Long? {
        val clean = name.trim()
        if (clean.isBlank()) return null
        val now = System.currentTimeMillis()
        return libraryGroupDao?.insertGroup(
            LibraryGroupEntity(
                name = clean,
                parentGroupId = parentGroupId,
                createdAtMs = now,
                updatedAtMs = now
            )
        )
    }

    suspend fun renameLibraryGroup(groupId: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isNotBlank()) libraryGroupDao?.renameGroup(groupId, clean)
    }

    suspend fun deleteLibraryGroups(
        groupIds: Collection<Long>,
        deleteContainedMedia: Boolean
    ) {
        if (groupIds.isEmpty()) return
        val dao = libraryGroupDao ?: return
        val visited = HashSet<Long>()
        val queue = ArrayDeque<Long>()
        groupIds.forEach { if (it > 0L) queue.add(it) }
        val toDelete = ArrayList<Long>()
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (!visited.add(cur)) continue
            toDelete.add(cur)
            dao.getChildGroupIdsOnce(cur).forEach { childId ->
                if (childId !in visited) queue.add(childId)
            }
        }
        if (toDelete.isEmpty()) return
        val containedMediaIds = if (deleteContainedMedia) {
            val ids = LinkedHashSet<Long>()
            toDelete.forEach { gid ->
                ids.addAll(dao.getMemberIdsForGroupOnce(gid))
            }
            ids
        } else {
            emptySet()
        }
        toDelete.asReversed().forEach { gid ->
            dao.deleteGroupById(gid)
        }
        if (containedMediaIds.isNotEmpty()) {
            val mediaList = containedMediaIds.toList()
            mediaList.chunked(250).forEach { chunk ->
                dao.removeMediaIdsFromGroups(chunk)
            }
            containedMediaIds.forEach { mid ->
                deleteMediaById(mid)
            }
        }
    }

    suspend fun deleteLibraryGroup(groupId: Long) {
        deleteLibraryGroups(listOf(groupId), deleteContainedMedia = false)
    }

    suspend fun assignMediaToLibraryGroup(mediaId: Long, groupId: Long?) {
        if (mediaId <= 0L) return
        val dao = libraryGroupDao ?: return
        if (groupId == null || groupId <= 0L) {
            dao.removeMediaFromGroup(mediaId)
        } else {
            dao.assignMediaIdsToGroup(groupId, listOf(mediaId))
        }
    }

    suspend fun assignMediaListToLibraryGroup(mediaIds: List<Long>, groupId: Long?) {
        val validIds = mediaIds.filter { it > 0L }.distinct()
        if (validIds.isEmpty()) return
        val dao = libraryGroupDao ?: return
        if (groupId == null || groupId <= 0L) {
            dao.removeMediaIdsFromGroups(validIds)
        } else {
            dao.assignMediaIdsToGroup(groupId, validIds)
        }
    }

    suspend fun setLibraryGroupsForMedia(mediaId: Long, groupIds: Set<Long>) {
        if (mediaId <= 0L) return
        libraryGroupDao?.setGroupsForMedia(mediaId, groupIds)
    }

    suspend fun updateBatchMediaGroups(
        mediaIds: List<Long>,
        addGroupIds: Set<Long>,
        removeGroupIds: Set<Long>
    ) {
        libraryGroupDao?.updateGroupsForMediaList(mediaIds, addGroupIds, removeGroupIds)
    }

    suspend fun removeMediaFromSpecificGroup(groupId: Long, mediaId: Long) {
        if (groupId <= 0L || mediaId <= 0L) return
        val dao = libraryGroupDao ?: return
        dao.removeMediaFromSpecificGroup(groupId, mediaId)
        dao.touchGroup(groupId)
    }

    suspend fun removeMediaListFromSpecificGroup(groupId: Long, mediaIds: List<Long>) {
        val cleanIds = mediaIds.filter { it > 0L }.distinct()
        if (groupId <= 0L || cleanIds.isEmpty()) return
        val dao = libraryGroupDao ?: return
        dao.removeMediaIdsFromSpecificGroup(groupId, cleanIds)
        dao.touchGroup(groupId)
    }

    suspend fun reorderLibraryGroupMembers(groupId: Long, orderedMediaIds: List<Long>) {
        if (groupId <= 0L || orderedMediaIds.isEmpty()) return
        libraryGroupDao?.reorderGroupMembers(groupId, orderedMediaIds)
    }

    /**
     * Saves a parsed fanfiction work into the library or merges its metadata + chapters
     * with an existing matched entry (deduped by workId, canonical URL, or title).
     * Returns (savedEntity, wasNewlyCreated).
     */
    suspend fun saveOrUpdateFanficWork(
        work: com.omnitrack.app.data.fanfic.FanficParsedWork,
        initialStatus: TrackingStatus = TrackingStatus.PLAN_TO_TRACK,
        targetMediaType: MediaType = MediaType.FANFICTION,
        forceTargetMediaType: Boolean = false
    ): Pair<MediaItemEntity, Boolean> {
        val existing = findExistingMedia(
            fanficWorkId = work.workId,
            fanficSourceUrl = work.canonicalUrl,
            title = work.title,
            mediaType = targetMediaType
        )
        return if (existing != null) {
            val merged = work.toMediaItemEntity(
                status = existing.status,
                existing = existing,
                targetMediaType = if (forceTargetMediaType) targetMediaType else existing.mediaType,
                forceTargetMediaType = forceTargetMediaType
            )
            updateMedia(merged)
            val chaps = work.toChapterEntities(existing.id)
            if (chaps.isNotEmpty()) {
                upsertFanficChaptersPreservingReadState(existing.id, chaps)
            }
            merged to false
        } else {
            val draft = work.toMediaItemEntity(
                status = initialStatus,
                existing = null,
                targetMediaType = targetMediaType
            )
            val newId = insertMedia(draft)
            val saved = draft.copy(id = newId)
            val chaps = work.toChapterEntities(newId)
            if (chaps.isNotEmpty()) {
                upsertFanficChaptersPreservingReadState(newId, chaps)
            }
            saved to true
        }
    }
}
