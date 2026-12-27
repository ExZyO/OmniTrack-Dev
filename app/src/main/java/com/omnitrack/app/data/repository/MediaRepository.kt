package com.omnitrack.app.data.repository

import com.omnitrack.app.data.db.dao.AudiobookBookmarkDao
import com.omnitrack.app.data.db.dao.BookEntryDao
import com.omnitrack.app.data.db.dao.BookQuoteDao
import com.omnitrack.app.data.db.dao.CategoryDao
import com.omnitrack.app.data.db.dao.ComicIssueDao
import com.omnitrack.app.data.db.dao.EpisodeProgressDao
import com.omnitrack.app.data.db.dao.FanficChapterDao
import com.omnitrack.app.data.db.dao.GameEntryDao
import com.omnitrack.app.data.db.dao.LibraryGroupDao
import com.omnitrack.app.data.db.dao.LocalAudiobookDao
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
import com.omnitrack.app.data.db.entity.AudiobookBookmarkEntity
import com.omnitrack.app.data.db.entity.BookEntryEntity
import com.omnitrack.app.data.db.entity.BookQuoteEntity
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.ComicIssueEntity
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.GameEntryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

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
    private val readerPendingPositionDao: ReaderPendingPositionDao? = null,
    private val localAudiobookDao: LocalAudiobookDao? = null,
    private val audiobookBookmarkDao: AudiobookBookmarkDao? = null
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

    private fun tombstoneBookStem(epubUri: String): String {
        val decoded = runCatching { android.net.Uri.decode(epubUri) }.getOrDefault(epubUri)
        val rawTail = decoded.removePrefix("pending://")
            .substringAfterLast('/')
            .substringAfterLast(':')
            .substringBeforeLast('.')
        return rawTail.lowercase().replace(Regex("[^a-z0-9]+"), "")
    }

    private fun bookmarkTombstoneKeys(bm: ReaderBookmarkEntity): List<String> {
        val stem = tombstoneBookStem(bm.epubUri)
        val sn = bm.snippet.trim().lowercase().take(80)
        if (stem.isBlank() || sn.isBlank()) return emptyList()
        return buildList {
            add("bm|$stem|${bm.chapterIndex}|$sn")
            if (bm.createdAtMs > 0L) add("bmt|$stem|${bm.createdAtMs}|$sn")
        }
    }

    private fun highlightTombstoneKeys(hl: ReaderHighlightEntity): List<String> {
        val stem = tombstoneBookStem(hl.epubUri)
        val sel = hl.selectedText.trim().lowercase().take(80)
        if (stem.isBlank() || sel.isBlank()) return emptyList()
        return buildList {
            add("hl|$stem|${hl.chapterIndex}|$sel")
            if (hl.createdAtMs > 0L) add("hlt|$stem|${hl.createdAtMs}|$sel")
        }
    }

    suspend fun relinkSingleEpubUri(
        oldUri: String,
        newUri: String,
        mediaId: Long,
        newFileName: String? = null
    ) {
        if (newUri.isBlank()) return
        if (oldUri.isNotBlank() && oldUri != newUri) {
            runCatching { claimBookmarksDeduped(oldUri, newUri) }
            runCatching { claimHighlightsDeduped(oldUri, newUri) }
            runCatching { claimSessionsDeduped(oldUri, newUri) }
            val oldRow = localEpubDao?.getByUri(oldUri)
            val existingNew = localEpubDao?.getByUri(newUri)
            if (oldRow != null) {
                val migrated = (existingNew ?: oldRow).copy(
                    uri = newUri,
                    mediaId = existingNew?.mediaId ?: oldRow.mediaId ?: mediaId.takeIf { it > 0L },
                    fileName = newFileName?.takeIf { it.isNotBlank() } ?: existingNew?.fileName ?: oldRow.fileName,
                    readerChapterIndex = maxOf(existingNew?.readerChapterIndex ?: 0, oldRow.readerChapterIndex),
                    readerBlockIndex = if ((existingNew?.readerProgressPercent ?: 0f) >= oldRow.readerProgressPercent && existingNew != null) existingNew.readerBlockIndex else oldRow.readerBlockIndex,
                    readerScrollOffsetPx = if ((existingNew?.readerProgressPercent ?: 0f) >= oldRow.readerProgressPercent && existingNew != null) existingNew.readerScrollOffsetPx else oldRow.readerScrollOffsetPx,
                    readerProgressPercent = maxOf(existingNew?.readerProgressPercent ?: 0f, oldRow.readerProgressPercent),
                    readerLastOpenedMs = maxOf(existingNew?.readerLastOpenedMs ?: 0L, oldRow.readerLastOpenedMs),
                    readerLocatorJson = existingNew?.readerLocatorJson ?: oldRow.readerLocatorJson,
                    progressMode = existingNew?.progressMode ?: oldRow.progressMode,
                    chapterOffset = existingNew?.chapterOffset ?: oldRow.chapterOffset,
                    manualProgressLocked = existingNew?.manualProgressLocked ?: oldRow.manualProgressLocked,
                    readerEngineOverride = existingNew?.readerEngineOverride ?: oldRow.readerEngineOverride
                )
                localEpubDao?.upsert(migrated)
                localEpubDao?.deleteByUri(oldUri)
            }
        }
        if (mediaId > 0L) {
            val existingMedia = mediaDao.getMediaByIdOnce(mediaId)
            if (existingMedia != null && existingMedia.localEpubUri != newUri) {
                mediaDao.updateMedia(existingMedia.copy(localEpubUri = newUri))
            }
            readerBookmarkDao?.assignMediaIdIfMissing(newUri, mediaId)
        }
    }

    suspend fun bulkInsertImportedReaderData(
        bookmarks: List<ReaderBookmarkEntity>,
        highlights: List<ReaderHighlightEntity>,
        sessions: List<ReaderSessionEntity>,
        pendingPositions: List<ReaderPendingPositionEntity>,
        replaceRules: List<ReaderReplaceRuleEntity>
    ) {
        val tombstones = com.omnitrack.app.data.preferences.PreferenceManager.cachedDeletedReaderAnnotationKeys
        if (bookmarks.isNotEmpty()) {
            val existingBms = readerBookmarkDao?.getAllOnce().orEmpty()
            val existingBmByExact = HashMap<String, ReaderBookmarkEntity>(existingBms.size * 2)
            val existingBmByTs = HashMap<String, ReaderBookmarkEntity>(existingBms.size)
            for (it in existingBms) {
                val sn = it.snippet.trim().lowercase()
                existingBmByExact.putIfAbsent("${it.epubUri}|${it.chapterIndex}|$sn", it)
                if (it.createdAtMs > 0L) existingBmByTs.putIfAbsent("${it.epubUri}|${it.createdAtMs}|$sn", it)
            }
            val backfilledBookmarks = ArrayList<ReaderBookmarkEntity>()
            val backfilledBmIds = HashSet<Long>()
            val uniqueBookmarks = bookmarks.filter { bm ->
                if (tombstones.isNotEmpty() && bookmarkTombstoneKeys(bm).any { it in tombstones }) {
                    return@filter false
                }
                val sn = bm.snippet.trim().lowercase()
                val exactKey = "${bm.epubUri}|${bm.chapterIndex}|$sn"
                val tsKey = if (bm.createdAtMs > 0L) "${bm.epubUri}|${bm.createdAtMs}|$sn" else null
                val existing = (if (tsKey != null) existingBmByTs[tsKey] else null) ?: existingBmByExact[exactKey]
                if (existing != null) {
                    // Backfill moonPos locator & clear stale char-offset scrollOffsetPx without duplicating.
                    if (existing.id > 0L &&
                        existing.locatorJson.isNullOrBlank() &&
                        !bm.locatorJson.isNullOrBlank() &&
                        backfilledBmIds.add(existing.id)
                    ) {
                        val cleanedScroll = if (existing.scrollOffsetPx > 120) 0 else existing.scrollOffsetPx
                        backfilledBookmarks.add(
                            existing.copy(
                                scrollOffsetPx = cleanedScroll,
                                locatorJson = bm.locatorJson
                            )
                        )
                    }
                    false
                } else {
                    existingBmByExact[exactKey] = bm
                    if (tsKey != null) existingBmByTs[tsKey] = bm
                    true
                }
            }
            if (backfilledBookmarks.isNotEmpty()) {
                backfilledBookmarks.chunked(250).forEach { readerBookmarkDao?.upsertAll(it) }
            }
            uniqueBookmarks.chunked(250).forEach { readerBookmarkDao?.upsertAll(it) }
        }
        if (highlights.isNotEmpty()) {
            val existingHlByExactKey = HashMap<String, ReaderHighlightEntity>()
            val existingHlByTsKey = HashMap<String, ReaderHighlightEntity>()
            val hlDao = readerHighlightDao
            if (hlDao != null) {
                var afterId = Long.MIN_VALUE
                val pageSize = 500
                while (true) {
                    val page = hlDao.getPageAfterId(afterId, pageSize)
                    if (page.isEmpty()) break
                    for (it in page) {
                        val sel = it.selectedText.trim().lowercase()
                        // Match by (epubUri, chapterIndex, selectedText) OR (epubUri, createdAtMs, selectedText)
                        // so editing a note, healing a note photo, or repairing chapter index never duplicates on re-import.
                        existingHlByExactKey.putIfAbsent("${it.epubUri}|${it.chapterIndex}|$sel", it)
                        if (it.createdAtMs > 0L) {
                            existingHlByTsKey.putIfAbsent("${it.epubUri}|${it.createdAtMs}|$sel", it)
                        }
                    }
                    val lastId = page.last().id
                    if (page.size < pageSize || lastId <= afterId) break
                    afterId = lastId
                }
            }
            val backfilledHighlights = ArrayList<ReaderHighlightEntity>()
            val backfilledIds = HashSet<Long>()
            val uniqueHighlights = highlights.filter { hl ->
                if (tombstones.isNotEmpty() && highlightTombstoneKeys(hl).any { it in tombstones }) {
                    return@filter false
                }
                val sel = hl.selectedText.trim().lowercase()
                val exactKey = "${hl.epubUri}|${hl.chapterIndex}|$sel"
                val tsKey = if (hl.createdAtMs > 0L) "${hl.epubUri}|${hl.createdAtMs}|$sel" else null
                val existing = (if (tsKey != null) existingHlByTsKey[tsKey] else null) ?: existingHlByExactKey[exactKey]
                if (existing != null) {
                    // Safely backfill newly supported position anchors (e.g. moonPos) and book-wide flags
                    // onto already-imported highlights on re-import without duplicates or losing user edits.
                    val needsLocator = existing.locatorJson.isNullOrBlank() && !hl.locatorJson.isNullOrBlank()
                    val needsBookWide = !existing.applyToEntireBook && hl.applyToEntireBook
                    if (existing.id > 0L && (needsLocator || needsBookWide) && backfilledIds.add(existing.id)) {
                        backfilledHighlights.add(
                            existing.copy(
                                locatorJson = if (needsLocator) hl.locatorJson else existing.locatorJson,
                                applyToEntireBook = existing.applyToEntireBook || hl.applyToEntireBook
                            )
                        )
                    }
                    false
                } else {
                    existingHlByExactKey[exactKey] = hl
                    if (tsKey != null) existingHlByTsKey[tsKey] = hl
                    true
                }
            }
            if (backfilledHighlights.isNotEmpty()) {
                backfilledHighlights.chunked(250).forEach { hlDao?.upsertAll(it) }
            }
            uniqueHighlights.chunked(250).forEach { hlDao?.upsertAll(it) }
        }
        if (sessions.isNotEmpty()) {
            val existingSessions = readerSessionDao?.getAllOnce().orEmpty()
            val byKey = LinkedHashMap<String, ReaderSessionEntity>(existingSessions.size + sessions.size)
            for (s in existingSessions) {
                val key = "${s.epubUri}|${s.dateEpochDay}"
                val prev = byKey[key]
                if (prev == null) {
                    byKey[key] = s
                } else {
                    byKey[key] = prev.copy(
                        durationSeconds = maxOf(prev.durationSeconds, s.durationSeconds),
                        wordsRead = maxOf(prev.wordsRead, s.wordsRead),
                        progressPercent = maxOf(prev.progressPercent, s.progressPercent),
                        updatedAtMs = maxOf(prev.updatedAtMs, s.updatedAtMs)
                    )
                }
            }
            val toUpsert = LinkedHashMap<String, ReaderSessionEntity>()
            for (s in sessions) {
                val key = "${s.epubUri}|${s.dateEpochDay}"
                val cur = toUpsert[key] ?: byKey[key]
                if (cur == null) {
                    val fresh = s.copy(id = 0L)
                    byKey[key] = fresh
                    toUpsert[key] = fresh
                } else {
                    val merged = cur.copy(
                        durationSeconds = maxOf(cur.durationSeconds, s.durationSeconds),
                        wordsRead = maxOf(cur.wordsRead, s.wordsRead),
                        progressPercent = maxOf(cur.progressPercent, s.progressPercent),
                        updatedAtMs = maxOf(cur.updatedAtMs, s.updatedAtMs)
                    )
                    if (merged != cur) {
                        byKey[key] = merged
                        toUpsert[key] = merged
                    }
                }
            }
            toUpsert.values.toList().chunked(250).forEach { readerSessionDao?.upsertAll(it) }
        }
        if (pendingPositions.isNotEmpty()) {
            val existingPending = readerPendingPositionDao?.getAllOnce()
                ?.associateBy { it.normalizedFileName }
                .orEmpty()
            val mergedPending = pendingPositions.mapNotNull { incoming ->
                val cur = existingPending[incoming.normalizedFileName]
                if (cur == null || incoming.progressPercent >= cur.progressPercent ||
                    (cur.progressPercent <= 0.1f && incoming.chapterIndex > cur.chapterIndex)
                ) {
                    incoming
                } else {
                    null
                }
            }
            mergedPending.chunked(250).forEach { readerPendingPositionDao?.upsertAll(it) }
        }
        if (replaceRules.isNotEmpty()) {
            val existingRuleKeys = readerReplaceRuleDao?.getAllOnce()
                ?.mapTo(HashSet()) { r ->
                    "${r.scopeKey}|${r.isTtsFilter}|${r.isRegex}|${r.caseSensitive}|${r.originalText}|${r.replacementText}"
                }
                ?: HashSet()
            val uniqueRules = replaceRules.filter { r ->
                existingRuleKeys.add(
                    "${r.scopeKey}|${r.isTtsFilter}|${r.isRegex}|${r.caseSensitive}|${r.originalText}|${r.replacementText}"
                )
            }
            uniqueRules.chunked(250).forEach { readerReplaceRuleDao?.upsertAll(it) }
        }
    }

    private suspend fun claimBookmarksDeduped(sourceUri: String, targetUri: String): Int {
        val dao = readerBookmarkDao ?: return 0
        if (sourceUri == targetUri) return 0
        val sourceRows = dao.getForEpubOnce(sourceUri)
        if (sourceRows.isEmpty()) return 0
        val targetRows = dao.getForEpubOnce(targetUri)
        val knownExact = HashSet<String>(targetRows.size * 2)
        val knownTs = HashSet<String>(targetRows.size)
        for (bm in targetRows) {
            val sn = bm.snippet.trim().lowercase()
            knownExact.add("${bm.chapterIndex}|$sn")
            if (bm.createdAtMs > 0L) knownTs.add("${bm.createdAtMs}|$sn")
        }
        val duplicateIds = ArrayList<Long>()
        var kept = 0
        for (bm in sourceRows) {
            val sn = bm.snippet.trim().lowercase()
            val exactKey = "${bm.chapterIndex}|$sn"
            val tsKey = if (bm.createdAtMs > 0L) "${bm.createdAtMs}|$sn" else null
            if (exactKey in knownExact || (tsKey != null && tsKey in knownTs)) {
                duplicateIds.add(bm.id)
            } else {
                knownExact.add(exactKey)
                if (tsKey != null) knownTs.add(tsKey)
                kept++
            }
        }
        if (duplicateIds.isNotEmpty()) dao.deleteByIds(duplicateIds)
        return if (kept > 0) dao.reassignEpubUri(sourceUri, targetUri) else 0
    }

    private suspend fun claimHighlightsDeduped(sourceUri: String, targetUri: String): Int {
        val dao = readerHighlightDao ?: return 0
        if (sourceUri == targetUri) return 0
        val sourceRows = dao.getForEpubOnce(sourceUri)
        if (sourceRows.isEmpty()) return 0
        val targetRows = dao.getForEpubOnce(targetUri)
        val knownExact = HashSet<String>(targetRows.size * 2)
        val knownTs = HashSet<String>(targetRows.size)
        for (hl in targetRows) {
            val sel = hl.selectedText.trim().lowercase()
            knownExact.add("${hl.chapterIndex}|$sel")
            if (hl.createdAtMs > 0L) knownTs.add("${hl.createdAtMs}|$sel")
        }
        val duplicateIds = ArrayList<Long>()
        var kept = 0
        for (hl in sourceRows) {
            val sel = hl.selectedText.trim().lowercase()
            val exactKey = "${hl.chapterIndex}|$sel"
            val tsKey = if (hl.createdAtMs > 0L) "${hl.createdAtMs}|$sel" else null
            if (exactKey in knownExact || (tsKey != null && tsKey in knownTs)) {
                duplicateIds.add(hl.id)
            } else {
                knownExact.add(exactKey)
                if (tsKey != null) knownTs.add(tsKey)
                kept++
            }
        }
        if (duplicateIds.isNotEmpty()) dao.deleteByIds(duplicateIds)
        return if (kept > 0) dao.reassignEpubUri(sourceUri, targetUri) else 0
    }

    private suspend fun claimSessionsDeduped(sourceUri: String, targetUri: String): Int {
        val dao = readerSessionDao ?: return 0
        if (sourceUri == targetUri) return 0
        val sourceRows = dao.getForEpubOnce(sourceUri)
        if (sourceRows.isEmpty()) return 0
        val targetByDay = dao.getForEpubOnce(targetUri).associateBy { it.dateEpochDay }.toMutableMap()
        val duplicateIds = ArrayList<Long>()
        val updates = ArrayList<ReaderSessionEntity>()
        var moved = 0
        for (s in sourceRows) {
            val existing = targetByDay[s.dateEpochDay]
            if (existing != null) {
                val merged = existing.copy(
                    durationSeconds = maxOf(existing.durationSeconds, s.durationSeconds),
                    wordsRead = maxOf(existing.wordsRead, s.wordsRead),
                    progressPercent = maxOf(existing.progressPercent, s.progressPercent),
                    updatedAtMs = maxOf(existing.updatedAtMs, s.updatedAtMs)
                )
                if (merged != existing) {
                    targetByDay[s.dateEpochDay] = merged
                    updates.add(merged)
                }
                duplicateIds.add(s.id)
            } else {
                targetByDay[s.dateEpochDay] = s.copy(epubUri = targetUri)
                moved++
            }
        }
        if (updates.isNotEmpty()) dao.upsertAll(updates)
        if (duplicateIds.isNotEmpty()) dao.deleteByIds(duplicateIds)
        return if (moved > 0) dao.reassignEpubUri(sourceUri, targetUri) else 0
    }

    /**
     * Move replace rules from [sourceScopeKey] to [targetScopeKey], dropping rules
     * that already exist at the target (or twice at the source) instead of leaving
     * duplicates behind on every restore/claim cycle. Returns rows moved.
     */
    private suspend fun claimReplaceRulesDeduped(
        sourceScopeKey: String,
        targetScopeKey: String
    ): Int {
        val dao = readerReplaceRuleDao ?: return 0
        if (sourceScopeKey.isBlank() || targetScopeKey.isBlank() || sourceScopeKey == targetScopeKey) {
            return 0
        }
        fun identity(rule: ReaderReplaceRuleEntity): String =
            "${rule.originalText}|${rule.replacementText}|${rule.isRegex}|${rule.caseSensitive}|${rule.isEnabled}"
        var moved = 0
        var dropped = 0
        for (isTtsFilter in listOf(false, true)) {
            val sourceRules = dao.getForScopeOnce(sourceScopeKey, isTtsFilter)
            if (sourceRules.isEmpty()) continue
            val known = dao.getForScopeOnce(targetScopeKey, isTtsFilter)
                .mapTo(HashSet()) { identity(it) }
            val duplicateIds = ArrayList<Long>()
            for (rule in sourceRules) {
                if (known.add(identity(rule))) moved++ else duplicateIds.add(rule.id)
            }
            if (duplicateIds.isNotEmpty()) {
                dao.deleteByIds(duplicateIds)
                dropped += duplicateIds.size
            }
        }
        if (moved > 0) dao.reassignScopeKey(sourceScopeKey, targetScopeKey)
        if (dropped > 0) {
            com.omnitrack.app.util.AppLogger.d(
                "ReaderClaim",
                "Dropped $dropped duplicate replace rule(s) claiming '$sourceScopeKey' -> '$targetScopeKey'"
            )
        }
        return moved
    }

    /**
     * Annotation URIs that no longer have a local EPUB row: the file was renamed,
     * moved, unlinked, or its folder was removed before staging existed. They are
     * claimable by exact filename/title match only, never by the weak prefix rule.
     */
    private suspend fun orphanAnnotationUris(): Set<String> {
        val knownUris = localEpubDao?.getAllOnce()?.mapTo(HashSet()) { it.uri }
            ?: return emptySet()
        return buildSet {
            addAll(readerBookmarkDao?.getDistinctEpubUris().orEmpty())
            addAll(readerHighlightDao?.getDistinctEpubUris().orEmpty())
            addAll(readerSessionDao?.getDistinctEpubUris().orEmpty())
        }.filterTo(LinkedHashSet()) { uri ->
            !uri.startsWith("pending://") && uri !in knownUris
        }
    }

    /**
     * Stage a removed EPUB's reader data as `pending://` before its row is deleted
     * (unlink, folder removal, stale scan row after a rename/move), so relinking or
     * rescanning the same book — same place, new name, or new folder — reattaches
     * highlights, bookmarks, notes, sessions, replace rules, and reading position
     * through the normal claim path instead of orphaning them under a dead URI.
     */
    private suspend fun stageReaderDataForRemovedEpubs(rows: List<LocalEpubFileEntity>) {
        if (rows.isEmpty()) return
        val parsers = com.omnitrack.app.data.reader.ReaderBackupLineParsers
        for (row in rows) {
            if (row.uri.startsWith("pending://")) continue
            // A very short/generic filename ("AB.epub") identifies nothing after a
            // rename; stage under the display title so the relinked file can claim
            // by title. Normal filenames stage under the filename itself.
            val fileStem = parsers.normalizeAlphanumericStem(row.fileName)
            val titleLeaf = row.displayTitle.trim()
                .takeIf { parsers.normalizeAlphanumericStem(it).length >= 6 }
                ?.let { parsers.normalizeFileNameKey(it) }
            val leaf = if (fileStem.length < 6 && titleLeaf != null) {
                titleLeaf
            } else {
                parsers.normalizeFileNameKey(row.fileName)
            }
            if (leaf.isBlank()) continue
            val pendingUri = "pending://$leaf"
            val totalBm = readerBookmarkDao?.reassignEpubUri(row.uri, pendingUri) ?: 0
            val totalHl = readerHighlightDao?.reassignEpubUri(row.uri, pendingUri) ?: 0
            val totalSess = readerSessionDao?.reassignEpubUri(row.uri, pendingUri) ?: 0
            val oldRuleScope =
                com.omnitrack.app.data.reader.ReaderTextReplacer.normalizeBookRuleKey(row.fileName)
            val totalRules = claimReplaceRulesDeduped(oldRuleScope, pendingUri)
            val moonPct = row.moonProgressPercent ?: 0f
            val pct = maxOf(row.readerProgressPercent, moonPct).coerceIn(0f, 100f)
            var stagedPosition = false
            if (pct > 0.1f || row.readerChapterIndex > 0 || !row.readerLocatorJson.isNullOrBlank()) {
                val existing = readerPendingPositionDao?.getByFileName(leaf)
                if (existing == null || pct > existing.progressPercent) {
                    readerPendingPositionDao?.upsertAll(
                        listOf(
                            ReaderPendingPositionEntity(
                                normalizedFileName = leaf,
                                chapterIndex = if (row.readerProgressPercent >= moonPct) {
                                    row.readerChapterIndex
                                } else {
                                    row.moonChapterIndex ?: row.readerChapterIndex
                                },
                                charOffset = 0,
                                progressPercent = pct,
                                updatedAtMs = row.readerLastOpenedMs.takeIf { it > 0L }
                                    ?: System.currentTimeMillis(),
                                // The locator belongs to the reader position; only
                                // carry it when that position (not Moon's) is staged.
                                locatorJson = if (row.readerProgressPercent >= moonPct) {
                                    row.readerLocatorJson
                                } else {
                                    null
                                }
                            )
                        )
                    )
                    stagedPosition = true
                }
            }
            if (totalBm > 0 || totalHl > 0 || totalSess > 0 || totalRules > 0 || stagedPosition) {
                com.omnitrack.app.util.AppLogger.d(
                    "ReaderClaim",
                    "Staged removed EPUB '${row.fileName}' as $pendingUri " +
                        "(bm=$totalBm hl=$totalHl sess=$totalSess rules=$totalRules pos=$stagedPosition)"
                )
            }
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

        val parsers = com.omnitrack.app.data.reader.ReaderBackupLineParsers
        val matcher = com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingKeyMatcher(candidateRawNames)

        val allPendingUris = buildSet {
            addAll(readerBookmarkDao?.getDistinctPendingUris().orEmpty())
            addAll(readerHighlightDao?.getDistinctPendingUris().orEmpty())
            addAll(readerSessionDao?.getDistinctPendingUris().orEmpty())
            addAll(readerReplaceRuleDao?.getDistinctPendingScopeKeys().orEmpty())
        }
        // Source URI (pending:// key or orphaned dead URI) -> match strength.
        // Orphans from a rename/move/unlink claim on exact identity only.
        val backupTitles = runCatching {
            com.omnitrack.app.OmniTrackApplication.instance.preferenceManager.importedBackupBookTitles.first()
        }.getOrDefault(emptyMap())
        fun matchPendingKeyWithTitle(rawPendingKey: String): com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength {
            val direct = matcher.matchStrength(rawPendingKey)
            if (direct == com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.EXACT) return direct
            val stem = parsers.normalizeAlphanumericStem(rawPendingKey)
            val title = backupTitles[rawPendingKey] ?: backupTitles[stem]
            if (!title.isNullOrBlank()) {
                val titleMatch = matcher.matchStrength(title)
                if (titleMatch.ordinal > direct.ordinal) return titleMatch
            }
            return direct
        }
        val sourceStrengths = LinkedHashMap<String, com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength>()
        allPendingUris.forEach { pUri ->
            val s = matchPendingKeyWithTitle(pUri.removePrefix("pending://"))
            if (s != com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.NONE) {
                sourceStrengths[pUri] = s
            }
        }
        orphanAnnotationUris().forEach { orphanUri ->
            if (orphanUri == epubUri) return@forEach
            val key = parsers.normalizeFileNameKey(orphanUri)
            if (matcher.matchStrength(key) ==
                com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.EXACT
            ) {
                sourceStrengths[orphanUri] =
                    com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.EXACT
            }
        }
        val allPendingPositions = readerPendingPositionDao?.getAllOnce().orEmpty()
        val positionStrengths = allPendingPositions.mapNotNull { pos ->
            val s = matchPendingKeyWithTitle(pos.normalizedFileName)
            if (s == com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.NONE) {
                null
            } else {
                pos to s
            }
        }

        // The weak prefix rule (subtitle/side-story suffix) only claims when no
        // other scanned book matches the same staged key at any strength. That
        // stops opening a same-prefix side story first from stealing the main
        // book's rows, while still letting a uniquely-matching renamed file claim.
        val prefixPendingKeys = buildSet {
            sourceStrengths.forEach { (uri, s) ->
                if (s == com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.PREFIX) {
                    add(uri.removePrefix("pending://"))
                }
            }
            positionStrengths.forEach { (pos, s) ->
                if (s == com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.PREFIX) {
                    add(pos.normalizedFileName)
                }
            }
        }
        val blockedPrefixKeys: Set<String> = if (prefixPendingKeys.isEmpty()) {
            emptySet()
        } else {
            val otherEpubs = localEpubDao?.getAllOnce()?.filter { it.uri != epubUri }
            if (otherEpubs == null) {
                // Cannot verify uniqueness: leave prefix-only rows staged.
                prefixPendingKeys
            } else {
                val mediaById = getAllMediaOnce().associateBy { it.id }
                val otherMatchers = otherEpubs.map { other ->
                    com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingKeyMatcher(
                        listOfNotNull(other.fileName, other.displayTitle, mediaById[other.mediaId]?.title)
                    )
                }
                prefixPendingKeys.filterTo(HashSet()) { key ->
                    otherMatchers.any { it.matches(key) }
                }
            }
        }
        if (blockedPrefixKeys.isNotEmpty()) {
            com.omnitrack.app.util.AppLogger.d(
                "ReaderClaim",
                "Skipped prefix-only claim for '$fileName': another scanned book also matches $blockedPrefixKeys"
            )
        }
        fun claimable(s: com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength, key: String): Boolean =
            s == com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.EXACT ||
                key !in blockedPrefixKeys

        var totalBm = 0
        var totalHl = 0
        var totalSess = 0
        var totalRules = 0
        val ruleScopeKey = com.omnitrack.app.data.reader.ReaderTextReplacer.normalizeBookRuleKey(fileName)
        sourceStrengths.forEach { (sourceUri, s) ->
            if (!claimable(s, sourceUri.removePrefix("pending://"))) return@forEach
            totalBm += claimBookmarksDeduped(sourceUri, epubUri)
            totalHl += claimHighlightsDeduped(sourceUri, epubUri)
            totalSess += claimSessionsDeduped(sourceUri, epubUri)
            if (sourceUri.startsWith("pending://") && ruleScopeKey.isNotBlank()) {
                totalRules += claimReplaceRulesDeduped(sourceUri, ruleScopeKey)
            }
        }
        if (totalBm > 0) {
            val ownerMediaId = localEpubDao?.getByUri(epubUri)?.mediaId
            if (ownerMediaId != null && ownerMediaId > 0L) {
                readerBookmarkDao?.assignMediaIdIfMissing(epubUri, ownerMediaId)
            }
        }
        if (totalBm > 0 || totalHl > 0 || totalSess > 0 || totalRules > 0) {
            com.omnitrack.app.util.AppLogger.d(
                "ReaderClaim",
                "Claimed bm=$totalBm hl=$totalHl sess=$totalSess rules=$totalRules for '$fileName'"
            )
        } else {
            // Cross-URI same-book recovery: if this opened copy (e.g. from Downloads or a newly
            // re-linked folder) still has 0 bookmarks and 0 highlights while another copy of the
            // exact same book in Room already claimed the imported backup data, mirror those
            // annotations onto this copy so opening the book never appears empty.
            val existingBm = readerBookmarkDao?.getForEpubOnce(epubUri).orEmpty()
            val existingHl = readerHighlightDao?.getForEpubOnce(epubUri).orEmpty()
            if (existingBm.isEmpty() && existingHl.isEmpty()) {
                val siblingEpubs = localEpubDao?.getAllOnce().orEmpty()
                    .filter { other ->
                        other.uri != epubUri &&
                            matcher.matchStrength(other.fileName) ==
                                com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.EXACT
                    }
                var clonedBm = 0
                var clonedHl = 0
                val ownerMediaId = localEpubDao?.getByUri(epubUri)?.mediaId
                for (sib in siblingEpubs) {
                    val sibBms = readerBookmarkDao?.getForEpubOnce(sib.uri).orEmpty()
                    val sibHls = readerHighlightDao?.getForEpubOnce(sib.uri).orEmpty()
                    if (sibBms.isEmpty() && sibHls.isEmpty()) continue
                    if (sibBms.isNotEmpty()) {
                        readerBookmarkDao?.upsertAll(
                            sibBms.map { it.copy(id = 0L, epubUri = epubUri, mediaId = ownerMediaId ?: it.mediaId) }
                        )
                        clonedBm += sibBms.size
                    }
                    if (sibHls.isNotEmpty()) {
                        readerHighlightDao?.upsertAll(
                            sibHls.map { it.copy(id = 0L, epubUri = epubUri) }
                        )
                        clonedHl += sibHls.size
                    }
                    break
                }
                if (clonedBm > 0 || clonedHl > 0) {
                    com.omnitrack.app.util.AppLogger.i(
                        "ReaderClaim",
                        "Mirrored bm=$clonedBm hl=$clonedHl from sibling copy onto '$fileName'"
                    )
                } else if (allPendingUris.isNotEmpty()) {
                    com.omnitrack.app.util.AppLogger.d(
                        "ReaderClaim",
                        "No pending match for candidates=$candidateRawNames pendingKeys=${allPendingUris.size} sample=${allPendingUris.take(5)}"
                    )
                }
            } else if (allPendingUris.isNotEmpty()) {
                com.omnitrack.app.util.AppLogger.d(
                    "ReaderClaim",
                    "No pending match for candidates=$candidateRawNames pendingKeys=${allPendingUris.size} sample=${allPendingUris.take(5)}"
                )
            }
        }

        val matchedPositions = positionStrengths
            .filter { (pos, s) -> claimable(s, pos.normalizedFileName) }
            .map { it.first }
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
                    lastOpenedMs = bestPos.updatedAtMs,
                    locatorJson = bestPos.locatorJson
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
            if (current != null) {
                matchedPositions.forEach { pos ->
                    readerPendingPositionDao?.deleteByFileName(pos.normalizedFileName)
                }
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
        val parsers = com.omnitrack.app.data.reader.ReaderBackupLineParsers
        val exact = com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.EXACT
        val prefix = com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.PREFIX
        val none = com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.NONE

        val allPendingUris = buildSet {
            addAll(readerBookmarkDao?.getDistinctPendingUris().orEmpty())
            addAll(readerHighlightDao?.getDistinctPendingUris().orEmpty())
            addAll(readerSessionDao?.getDistinctPendingUris().orEmpty())
            addAll(readerReplaceRuleDao?.getDistinctPendingScopeKeys().orEmpty())
        }
        // Orphaned annotation URIs (renamed/moved/unlinked before staging existed)
        // join the same claim pass, exact identity only.
        val orphanUris = orphanAnnotationUris()
        val allPendingPositions = readerPendingPositionDao?.getAllOnce().orEmpty()
        if (allPendingUris.isEmpty() && orphanUris.isEmpty() && allPendingPositions.isEmpty()) {
            onProgress(books.size, books.size)
            return 0
        }

        // First pass: compute matches for every book before claiming anything.
        // Exact identity beats the weak prefix rule: a staged key that exact-matches
        // one book is never prefix-claimed by a same-prefix side story, a key that
        // exact-matches two copies stays staged until the intended copy is opened,
        // and a prefix-only key claims only when exactly one book matches it.
        data class BookMatches(
            val book: PendingClaimBookTarget,
            val uriStrengths: Map<String, com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength>,
            val positionStrengths: Map<String, com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength>
        )
        val backupTitles = runCatching {
            com.omnitrack.app.OmniTrackApplication.instance.preferenceManager.importedBackupBookTitles.first()
        }.getOrDefault(emptyMap())
        val pendingUriForms = allPendingUris.associateWith { pUri ->
            parsers.pendingKeyForms(pUri.removePrefix("pending://"))
        }
        val pendingUriTitleForms = allPendingUris.mapNotNull { pUri ->
            val rawKey = pUri.removePrefix("pending://")
            val title = backupTitles[rawKey] ?: backupTitles[parsers.normalizeAlphanumericStem(rawKey)]
            if (!title.isNullOrBlank()) pUri to parsers.pendingKeyForms(title) else null
        }.toMap()
        val orphanUriForms = orphanUris.associateWith { orphanUri ->
            parsers.pendingKeyForms(parsers.normalizeFileNameKey(orphanUri))
        }
        val pendingPosForms = allPendingPositions.associateWith { pos ->
            parsers.pendingKeyForms(pos.normalizedFileName)
        }
        val pendingPosTitleForms = allPendingPositions.mapNotNull { pos ->
            val title = backupTitles[pos.normalizedFileName]
                ?: backupTitles[parsers.normalizeAlphanumericStem(pos.normalizedFileName)]
            if (!title.isNullOrBlank()) pos to parsers.pendingKeyForms(title) else null
        }.toMap()
        val matchesByBook = books.map { book ->
            val candidates = listOfNotNull(book.fileName, book.displayTitle, book.mediaTitle)
                .map { it.trim() }.filter { it.isNotBlank() }
            if (candidates.isEmpty()) {
                BookMatches(book, emptyMap(), emptyMap())
            } else {
                val matcher = com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingKeyMatcher(candidates)
                val uriStrengths = LinkedHashMap<String, com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength>()
                allPendingUris.forEach { pUri ->
                    var strength = matcher.matchStrength(pendingUriForms.getValue(pUri))
                    if (strength != exact) {
                        val titleForms = pendingUriTitleForms[pUri]
                        if (titleForms != null) {
                            val ts = matcher.matchStrength(titleForms)
                            if (ts.ordinal > strength.ordinal) strength = ts
                        }
                    }
                    if (strength != none) uriStrengths[pUri] = strength
                }
                orphanUris.forEach { orphanUri ->
                    if (orphanUri == book.epubUri) return@forEach
                    if (matcher.matchStrength(orphanUriForms.getValue(orphanUri)) == exact) {
                        uriStrengths[orphanUri] = exact
                    }
                }
                val positionStrengths = LinkedHashMap<String, com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength>()
                allPendingPositions.forEach { pos ->
                    var strength = matcher.matchStrength(pendingPosForms.getValue(pos))
                    if (strength != exact) {
                        val titleForms = pendingPosTitleForms[pos]
                        if (titleForms != null) {
                            val ts = matcher.matchStrength(titleForms)
                            if (ts.ordinal > strength.ordinal) strength = ts
                        }
                    }
                    if (strength != none) positionStrengths[pos.normalizedFileName] = strength
                }
                BookMatches(book, uriStrengths, positionStrengths)
            }
        }

        // A batch may cover only a subset of the library (tree import). Books
        // outside the batch still count as owners: an exact match out there
        // outranks a prefix match in here, and a duplicate exact match out
        // there makes the key ambiguous instead of first-batch-wins.
        val allEpubRows = localEpubDao?.getAllOnce().orEmpty()
        val targetUris = books.mapTo(HashSet()) { it.epubUri }
        val nonTargetRows = allEpubRows.filter { it.uri !in targetUris }
        val externalMatchers = if (nonTargetRows.isEmpty()) {
            emptyList()
        } else {
            val mediaById = getAllMediaOnce().associateBy { it.id }
            nonTargetRows.map { other ->
                com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingKeyMatcher(
                    listOfNotNull(other.fileName, other.displayTitle, mediaById[other.mediaId]?.title)
                )
            }
        }
        fun externalStrength(
            key: String
        ): com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength =
            externalMatchers
                .map { it.matchStrength(key) }
                .maxByOrNull { it.ordinal }
                ?: none
        val matchedSourceUris = matchesByBook.flatMapTo(LinkedHashSet()) { it.uriStrengths.keys }
        val externalExactUris = matchedSourceUris.filterTo(HashSet()) { sourceUri ->
            val key = if (sourceUri.startsWith("pending://")) {
                sourceUri.removePrefix("pending://")
            } else {
                parsers.normalizeFileNameKey(sourceUri)
            }
            externalStrength(key) == exact
        }
        val externalAnyUris = matchedSourceUris.filterTo(HashSet()) { sourceUri ->
            val key = if (sourceUri.startsWith("pending://")) {
                sourceUri.removePrefix("pending://")
            } else {
                parsers.normalizeFileNameKey(sourceUri)
            }
            // Without a local-EPUB table, prefix uniqueness cannot be verified.
            localEpubDao == null || externalStrength(key) != none
        }
        val matchedPositionNames =
            matchesByBook.flatMapTo(LinkedHashSet()) { it.positionStrengths.keys }
        val externalExactPositions = matchedPositionNames.filterTo(HashSet()) { name ->
            externalStrength(name) == exact
        }
        val externalAnyPositions = matchedPositionNames.filterTo(HashSet()) { name ->
            localEpubDao == null || externalStrength(name) != none
        }

        fun <K> claimableKeys(
            strengthsByBook: List<Map<K, com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength>>,
            externalExact: Set<K>,
            externalAny: Set<K>
        ): Pair<List<Set<K>>, Set<K>> {
            val exactOwners = HashMap<K, MutableSet<Int>>()
            val prefixOwners = HashMap<K, MutableSet<Int>>()
            strengthsByBook.forEachIndexed { idx, strengths ->
                strengths.forEach { (key, strength) ->
                    val owners = if (strength == exact) exactOwners else prefixOwners
                    owners.getOrPut(key) { HashSet() }.add(idx)
                }
            }
            val ambiguous = HashSet<K>()
            (exactOwners.keys + prefixOwners.keys).forEach { key ->
                val exactCount = exactOwners[key]?.size ?: 0
                val prefixCount = prefixOwners[key]?.size ?: 0
                if (exactCount > 1 ||
                    (exactCount == 1 && key in externalExact) ||
                    (exactCount == 0 && prefixCount > 1)
                ) {
                    ambiguous.add(key)
                }
            }
            val claimable = strengthsByBook.map { strengths ->
                strengths.filter { (key, strength) ->
                    when (strength) {
                        com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.EXACT ->
                            exactOwners[key]?.size == 1 && key !in externalExact
                        com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.PREFIX ->
                            exactOwners[key].isNullOrEmpty() &&
                                prefixOwners[key]?.size == 1 &&
                                key !in externalAny
                        com.omnitrack.app.data.reader.ReaderBackupLineParsers.PendingMatchStrength.NONE -> false
                    }
                }.keys
            }
            return claimable to ambiguous
        }
        val (claimableUrisByBook, ambiguousUris) = claimableKeys(
            matchesByBook.map { it.uriStrengths },
            externalExactUris,
            externalAnyUris
        )
        val (claimablePositionsByBook, ambiguousPositions) = claimableKeys(
            matchesByBook.map { it.positionStrengths },
            externalExactPositions,
            externalAnyPositions
        )
        if (ambiguousUris.isNotEmpty() || ambiguousPositions.isNotEmpty()) {
            com.omnitrack.app.util.AppLogger.w(
                "ReaderClaim",
                "Batch claim skipped ambiguous staged keys (duplicate books): uris=${ambiguousUris.size} sample=${ambiguousUris.take(5)} positions=${ambiguousPositions.size}"
            )
        }

        val epubByUri = allEpubRows.associateBy { it.uri }
        val positionsByName = allPendingPositions.associateBy { it.normalizedFileName }
        var claimedBooks = 0
        var totalClaimedRows = 0
        val total = books.size
        matchesByBook.forEachIndexed { idx, match ->
            val book = match.book
            var touched = false
            val claimableUris = claimableUrisByBook[idx]
            if (claimableUris.isNotEmpty()) {
                var totalBm = 0
                var totalHl = 0
                var totalSess = 0
                var totalRules = 0
                val ruleScopeKey =
                    com.omnitrack.app.data.reader.ReaderTextReplacer.normalizeBookRuleKey(book.fileName)
                claimableUris.forEach { sourceUri ->
                    totalBm += claimBookmarksDeduped(sourceUri, book.epubUri)
                    totalHl += claimHighlightsDeduped(sourceUri, book.epubUri)
                    totalSess += claimSessionsDeduped(sourceUri, book.epubUri)
                    if (sourceUri.startsWith("pending://") && ruleScopeKey.isNotBlank()) {
                        totalRules += claimReplaceRulesDeduped(sourceUri, ruleScopeKey)
                    }
                }
                if (totalBm > 0) {
                    val ownerMediaId = epubByUri[book.epubUri]?.mediaId
                    if (ownerMediaId != null && ownerMediaId > 0L) {
                        readerBookmarkDao?.assignMediaIdIfMissing(book.epubUri, ownerMediaId)
                    }
                }
                totalClaimedRows += totalBm + totalHl + totalSess + totalRules
                if (totalBm > 0 || totalHl > 0 || totalSess > 0 || totalRules > 0) {
                    touched = true
                    com.omnitrack.app.util.AppLogger.d(
                        "ReaderClaim",
                        "Batch claimed bm=$totalBm hl=$totalHl sess=$totalSess rules=$totalRules for '${book.fileName}'"
                    )
                }
            }
            val claimablePositions = claimablePositionsByBook[idx]
                .mapNotNull { positionsByName[it] }
            val bestPos = claimablePositions.maxByOrNull { it.progressPercent }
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
                        lastOpenedMs = bestPos.updatedAtMs,
                        locatorJson = bestPos.locatorJson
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
                claimablePositions.forEach { pos ->
                    readerPendingPositionDao?.deleteByFileName(pos.normalizedFileName)
                }
            }
            if (touched) claimedBooks++
            if ((idx + 1) % 25 == 0 || idx + 1 == total) {
                onProgress(idx + 1, total)
            }
        }
        com.omnitrack.app.util.AppLogger.d(
            "ReaderClaim",
            "Batch claim done: books=$total claimedBooks=$claimedBooks claimedRows=$totalClaimedRows pendingKeys=${allPendingUris.size} orphans=${orphanUris.size} ambiguous=${ambiguousUris.size}"
        )
        return claimedBooks
    }

    /**
     * Claim staged `pending://` reader data against every scanned local EPUB.
     * Called after `.mrpro` import and `.omnibk` restore so annotations attach immediately
     * instead of waiting for a rescan, reader open, or the next app-start heal pass.
     */
    suspend fun claimPendingReaderDataForAllLocalBooks(): Int {
        val epubs = getAllLocalEpubsOnce()
        if (epubs.isEmpty()) return 0
        val mediaById = getAllMediaOnce().associateBy { it.id }
        return claimPendingReaderDataBatch(
            epubs.map { epub ->
                PendingClaimBookTarget(
                    epubUri = epub.uri,
                    fileName = epub.fileName,
                    displayTitle = epub.displayTitle,
                    mediaTitle = mediaById[epub.mediaId]?.title
                )
            }
        )
    }

    fun observeTotalWordsReadAllBooks(): Flow<Long> =
        (readerSessionDao?.observeTotalWordsReadAllBooks() ?: emptyFlow()).distinctUntilChanged()

    fun observeReaderHighlights(epubUri: String): Flow<List<ReaderHighlightEntity>> =
        (readerHighlightDao?.observeForEpub(epubUri) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getReaderHighlightsOnce(epubUri: String): List<ReaderHighlightEntity> =
        readerHighlightDao?.getForEpubOnce(epubUri).orEmpty()

    suspend fun getAllReaderHighlightsOnce(): List<ReaderHighlightEntity> =
        readerHighlightDao?.getAllOnce().orEmpty()

    suspend fun upsertReaderHighlight(highlight: ReaderHighlightEntity): Long {
        val keys = highlightTombstoneKeys(highlight)
        if (keys.isNotEmpty() && com.omnitrack.app.data.preferences.PreferenceManager.cachedDeletedReaderAnnotationKeys.any { it in keys }) {
            runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager.removeDeletedReaderAnnotationKeys(keys) }
        }
        return readerHighlightDao?.upsert(highlight) ?: 0L
    }

    suspend fun updateReaderHighlightStyleAndNote(id: Long, style: String, colorArgb: Int, noteText: String?) {
        readerHighlightDao?.updateStyleAndNote(id, style, colorArgb, noteText)
    }

    suspend fun deleteReaderHighlight(id: Long) {
        val existing = runCatching { readerHighlightDao?.getByIdOnce(id) }.getOrNull()
        if (existing != null) {
            val keys = highlightTombstoneKeys(existing)
            if (keys.isNotEmpty()) {
                runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager.addDeletedReaderAnnotationKeys(keys) }
            }
        }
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
        stageReaderDataForRemovedEpubs(localEpubDao?.getForFolderOnce(folderId).orEmpty())
        localEpubDao?.deleteByFolder(folderId)
    }

    suspend fun deleteLocalEpubsByUris(uris: List<String>) {
        if (uris.isEmpty()) return
        val uriSet = uris.toHashSet()
        stageReaderDataForRemovedEpubs(
            localEpubDao?.getAllOnce()?.filter { it.uri in uriSet }.orEmpty()
        )
        localEpubDao?.deleteByUris(uris)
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
        localEpubDao?.getByUri(uri)?.let { stageReaderDataForRemovedEpubs(listOf(it)) }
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
        lastOpenedMs: Long = System.currentTimeMillis(),
        // null keeps the stored Readium locator; pass JSON to replace it.
        locatorJson: String? = null
    ) {
        localEpubDao?.updateReaderPosition(
            uri = uri,
            chapterIndex = chapterIndex,
            blockIndex = blockIndex,
            scrollOffsetPx = scrollOffsetPx,
            progressPercent = progressPercent,
            lastOpenedMs = lastOpenedMs,
            locatorJson = locatorJson
        )
    }

    /** Per-book engine override: null inherit global, 1 Readium, 0 Native. */
    suspend fun updateReaderEngineOverride(uri: String, engineOverride: Int?) {
        localEpubDao?.updateReaderEngineOverride(uri, engineOverride)
    }

    /** Clears all per-book engine overrides so every book follows the global Settings switch. */
    suspend fun clearAllReaderEngineOverrides() {
        localEpubDao?.clearAllReaderEngineOverrides()
    }

    /** Per-book engine override for [uri], or null to inherit the global setting. */
    suspend fun getReaderEngineOverride(uri: String): Int? =
        localEpubDao?.getByUri(uri)?.readerEngineOverride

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

    suspend fun insertReaderBookmark(bookmark: ReaderBookmarkEntity): Long {
        val keys = bookmarkTombstoneKeys(bookmark)
        if (keys.isNotEmpty() && com.omnitrack.app.data.preferences.PreferenceManager.cachedDeletedReaderAnnotationKeys.any { it in keys }) {
            runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager.removeDeletedReaderAnnotationKeys(keys) }
        }
        return readerBookmarkDao?.insert(bookmark) ?: -1L
    }

    suspend fun deleteReaderBookmarkById(id: Long) {
        val existing = runCatching { readerBookmarkDao?.getByIdOnce(id) }.getOrNull()
        if (existing != null) {
            val keys = bookmarkTombstoneKeys(existing)
            if (keys.isNotEmpty()) {
                runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager.addDeletedReaderAnnotationKeys(keys) }
            }
        }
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

    private suspend fun cleanupOrphanedDataForDeletedMedia(mediaId: Long) {
        val existingMedia = mediaDao.getMediaByIdOnce(mediaId)
        val linkedChimanewId = existingMedia?.chimanewMangaId
        if (linkedChimanewId != null && linkedChimanewId > 0L) {
            runCatching {
                com.omnitrack.app.OmniTrackApplication.instance.preferenceManager
                    .addDismissedChimanewMangaId(linkedChimanewId)
            }
        }
        val epubs = localEpubDao?.getForMediaOnce(mediaId).orEmpty()
        for (epub in epubs) {
            readerBookmarkDao?.deleteForEpub(epub.uri)
            readerHighlightDao?.deleteAllForEpub(epub.uri)
            readerSessionDao?.deleteAllForEpub(epub.uri)
            val ruleKey = com.omnitrack.app.data.reader.ReaderTextReplacer.normalizeBookRuleKey(epub.fileName)
            if (ruleKey.isNotBlank()) {
                readerReplaceRuleDao?.deleteScope(ruleKey, isTtsFilter = false)
            }
            val normKey = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(epub.fileName)
            if (normKey.isNotBlank()) {
                readerPendingPositionDao?.deleteByFileName(normKey)
            }
        }
        syncQueueDao?.deleteForMedia(mediaId)
        val linkedAudiobooks = localAudiobookDao?.getForMediaOnce(mediaId).orEmpty()
        for (ab in linkedAudiobooks) {
            audiobookBookmarkDao?.deleteForAudiobook(ab.uri)
        }
        localAudiobookDao?.deleteByMediaId(mediaId)
        runCatching {
            val ctrl = com.omnitrack.app.OmniTrackApplication.instance.audiobookController
            if (ctrl.uiState.value.mediaId == mediaId) {
                ctrl.stopAndClose()
            }
        }
    }

    suspend fun deleteMediaById(id: Long) {
        cleanupOrphanedDataForDeletedMedia(id)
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
        cleanupOrphanedDataForDeletedMedia(item.id)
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
        val existingSibling = libraryGroupDao?.getAllGroupsOnce()
            ?.firstOrNull { it.parentGroupId == parentGroupId && it.name.trim().equals(clean, ignoreCase = true) }
        if (existingSibling != null) return existingSibling.id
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
        if (clean.isBlank()) return
        val current = libraryGroupDao?.getGroupByIdOnce(groupId)
        val duplicateSibling = libraryGroupDao?.getAllGroupsOnce()?.any {
            it.id != groupId &&
                it.parentGroupId == current?.parentGroupId &&
                it.name.trim().equals(clean, ignoreCase = true)
        } == true
        if (!duplicateSibling) {
            libraryGroupDao?.renameGroup(groupId, clean)
        }
    }

    suspend fun updateLibraryGroupCover(groupId: Long, coverPath: String?) {
        val oldPath = libraryGroupDao?.getGroupByIdOnce(groupId)?.customCoverPath
        libraryGroupDao?.updateGroupCover(groupId, coverPath?.takeIf { it.isNotBlank() }, System.currentTimeMillis())
        if (!oldPath.isNullOrBlank() && oldPath != coverPath && oldPath.contains("group_covers")) {
            runCatching { java.io.File(oldPath).delete() }
        }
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
        toDelete.forEach { gid ->
            val oldCover = dao.getGroupByIdOnce(gid)?.customCoverPath
            if (!oldCover.isNullOrBlank() && oldCover.contains("group_covers")) {
                runCatching { java.io.File(oldCover).delete() }
            }
        }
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

    // --- Local Audiobooks & Timestamped Audio Bookmarks ---

    fun observeAllAudiobooks(): Flow<List<LocalAudiobookEntity>> =
        (localAudiobookDao?.observeAll() ?: emptyFlow()).distinctUntilChanged()

    suspend fun getAllAudiobooksOnce(): List<LocalAudiobookEntity> =
        localAudiobookDao?.getAllOnce().orEmpty()

    suspend fun getAudiobookByUri(uri: String): LocalAudiobookEntity? =
        localAudiobookDao?.getByUri(uri)

    fun observeAudiobooksForMedia(mediaId: Long): Flow<List<LocalAudiobookEntity>> =
        (localAudiobookDao?.observeAllForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

    fun observeAudiobookForMedia(mediaId: Long): Flow<LocalAudiobookEntity?> =
        (localAudiobookDao?.observeForMedia(mediaId) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getAudiobooksForMediaOnce(mediaId: Long): List<LocalAudiobookEntity> =
        localAudiobookDao?.getForMediaOnce(mediaId).orEmpty()

    fun observeAudiobooksForEpub(epubUri: String): Flow<List<LocalAudiobookEntity>> =
        (localAudiobookDao?.observeAllForEpub(epubUri) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getAudiobooksForEpubOnce(epubUri: String): List<LocalAudiobookEntity> =
        localAudiobookDao?.getAllForEpubOnce(epubUri).orEmpty()

    fun observeAudiobookForEpub(epubUri: String): Flow<LocalAudiobookEntity?> =
        (localAudiobookDao?.observeForEpub(epubUri) ?: emptyFlow()).distinctUntilChanged()

    suspend fun getAudiobookForEpubOnce(epubUri: String): LocalAudiobookEntity? =
        localAudiobookDao?.getForEpubOnce(epubUri)

    fun observeAudiobookLinkedMediaIds(): Flow<Set<Long>> =
        (localAudiobookDao?.observeLinkedMediaIds() ?: emptyFlow())
            .map { it.toSet() }
            .distinctUntilChanged()

    suspend fun upsertAudiobook(item: LocalAudiobookEntity) {
        localAudiobookDao?.upsert(item)
    }

    suspend fun upsertAudiobooks(items: List<LocalAudiobookEntity>) {
        if (items.isNotEmpty()) localAudiobookDao?.upsertAll(items)
    }

    suspend fun updateAudiobookPosition(uri: String, positionMs: Long, chapterIndex: Int, lastPlayedMs: Long) {
        localAudiobookDao?.updatePosition(uri, positionMs, chapterIndex, lastPlayedMs)
    }

    suspend fun updateAudiobookProfile(
        uri: String,
        speed: Float,
        skipSilence: Boolean?,
        voiceBoostDb: Int?,
        nightLeveling: Boolean?,
        usePerBookProfile: Boolean
    ) {
        localAudiobookDao?.updateAudioProfile(uri, speed, skipSilence, voiceBoostDb, nightLeveling, usePerBookProfile)
    }

    suspend fun updateAudiobookSyncSettings(uri: String, offset: Int, syncMode: String?) {
        localAudiobookDao?.updateSyncSettings(uri, offset, syncMode)
    }

    suspend fun updateAudiobookStartChapterOffset(uri: String, offset: Int) {
        localAudiobookDao?.updateChapterSyncOffset(uri, offset.coerceIn(-5000, 5000))
    }

    suspend fun reorderAudiobooks(orderedUris: List<String>) {
        orderedUris.forEachIndexed { idx, uri ->
            localAudiobookDao?.updateSortOrder(uri, idx + 1)
        }
    }

    suspend fun updateAudiobookLinks(uri: String, mediaId: Long?, epubUri: String?) {
        localAudiobookDao?.updateLinks(uri, mediaId, epubUri)
    }

    suspend fun updateAudiobookDuration(uri: String, durationMs: Long) {
        if (durationMs > 0L) localAudiobookDao?.updateDuration(uri, durationMs)
    }

    suspend fun unlinkOtherAudiobooksForTarget(mediaId: Long?, epubUri: String?, keepUri: String) {
        if (mediaId != null && mediaId > 0L) {
            localAudiobookDao?.unlinkMediaIdExcept(mediaId, keepUri)
        }
        if (!epubUri.isNullOrBlank()) {
            localAudiobookDao?.unlinkEpubUriExcept(epubUri, keepUri)
        }
    }

    suspend fun relinkAudiobookUri(
        oldUri: String,
        newUri: String,
        newFileName: String? = null
    ): LocalAudiobookEntity? {
        if (oldUri.isBlank() || newUri.isBlank()) return null
        val oldRow = localAudiobookDao?.getByUri(oldUri) ?: return null
        if (oldUri == newUri) return oldRow
        val existingNew = localAudiobookDao?.getByUri(newUri)
        val migrated = (existingNew ?: oldRow).copy(
            uri = newUri,
            fileName = newFileName?.takeIf { it.isNotBlank() } ?: existingNew?.fileName ?: oldRow.fileName,
            mediaId = existingNew?.mediaId ?: oldRow.mediaId,
            epubUri = existingNew?.epubUri ?: oldRow.epubUri,
            positionMs = maxOf(existingNew?.positionMs ?: 0L, oldRow.positionMs),
            chapterIndex = if ((existingNew?.positionMs ?: 0L) >= oldRow.positionMs && existingNew != null) existingNew.chapterIndex else oldRow.chapterIndex,
            playbackSpeed = oldRow.playbackSpeed,
            chapterSyncOffset = oldRow.chapterSyncOffset,
            syncMode = oldRow.syncMode,
            skipSilence = oldRow.skipSilence,
            voiceBoostDb = oldRow.voiceBoostDb,
            nightLeveling = oldRow.nightLeveling,
            usePerBookProfile = oldRow.usePerBookProfile,
            lastPlayedMs = maxOf(existingNew?.lastPlayedMs ?: 0L, oldRow.lastPlayedMs)
        )
        localAudiobookDao?.upsert(migrated)
        audiobookBookmarkDao?.reassignAudiobookUri(oldUri, newUri)
        localAudiobookDao?.deleteByUri(oldUri)
        return migrated
    }

    suspend fun deleteAudiobookByUri(uri: String) {
        audiobookBookmarkDao?.deleteForAudiobook(uri)
        localAudiobookDao?.deleteByUri(uri)
    }

    fun observeAudiobookBookmarks(audiobookUri: String): Flow<List<AudiobookBookmarkEntity>> =
        (audiobookBookmarkDao?.observeForAudiobook(audiobookUri) ?: emptyFlow()).distinctUntilChanged()

    suspend fun upsertAudiobookBookmark(bookmark: AudiobookBookmarkEntity): Long =
        audiobookBookmarkDao?.upsert(bookmark) ?: -1L

    suspend fun deleteAudiobookBookmarkById(id: Long) {
        audiobookBookmarkDao?.deleteById(id)
    }
}
