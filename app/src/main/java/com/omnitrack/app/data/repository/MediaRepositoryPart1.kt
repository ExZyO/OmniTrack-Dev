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

// Split from MediaRepository.kt (pure move, no behaviour change).

internal fun MediaRepository.observeReaderReplaceRulesForBookImpl(
    bookKey: String,
    isTtsFilter: Boolean = false
): Flow<List<ReaderReplaceRuleEntity>> =
    (readerReplaceRuleDao?.observeBookAndGlobalRules(bookKey, isTtsFilter) ?: emptyFlow()).distinctUntilChanged()

internal fun MediaRepository.observeReaderReplaceRulesForScopeImpl(
    scopeKey: String,
    isTtsFilter: Boolean = false
): Flow<List<ReaderReplaceRuleEntity>> =
    (readerReplaceRuleDao?.observeForScope(scopeKey, isTtsFilter) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getReaderReplaceRulesForScopeOnceImpl(
    scopeKey: String,
    isTtsFilter: Boolean = false
): List<ReaderReplaceRuleEntity> =
    readerReplaceRuleDao?.getForScopeOnce(scopeKey, isTtsFilter).orEmpty()

internal suspend fun MediaRepository.saveReaderReplaceRulesForScopeImpl(
    scopeKey: String,
    isTtsFilter: Boolean,
    rules: List<ReaderReplaceRuleEntity>
) {
    readerReplaceRuleDao?.replaceScopeRules(scopeKey, isTtsFilter, rules)
}

internal suspend fun MediaRepository.upsertReaderReplaceRulesImpl(rules: List<ReaderReplaceRuleEntity>) {
    if (rules.isNotEmpty()) {
        rules.chunked(250).forEach { readerReplaceRuleDao?.upsertAll(it) }
    }
}

internal fun MediaRepository.tombstoneBookStemImpl(epubUri: String): String {
    val decoded = runCatching { android.net.Uri.decode(epubUri) }.getOrDefault(epubUri)
    val rawTail = decoded.removePrefix("pending://")
        .substringAfterLast('/')
        .substringAfterLast(':')
        .substringBeforeLast('.')
    return rawTail.lowercase().replace(Regex("[^a-z0-9]+"), "")
}

internal fun MediaRepository.bookmarkTombstoneKeysImpl(bm: ReaderBookmarkEntity): List<String> {
    val stem = tombstoneBookStem(bm.epubUri)
    val sn = bm.snippet.trim().lowercase().take(80)
    if (stem.isBlank() || sn.isBlank()) return emptyList()
    return buildList {
        add("bm|$stem|${bm.chapterIndex}|$sn")
        if (bm.createdAtMs > 0L) add("bmt|$stem|${bm.createdAtMs}|$sn")
    }
}

internal fun MediaRepository.highlightTombstoneKeysImpl(hl: ReaderHighlightEntity): List<String> {
    val stem = tombstoneBookStem(hl.epubUri)
    val sel = hl.selectedText.trim().lowercase().take(80)
    if (stem.isBlank() || sel.isBlank()) return emptyList()
    return buildList {
        add("hl|$stem|${hl.chapterIndex}|$sel")
        if (hl.createdAtMs > 0L) add("hlt|$stem|${hl.createdAtMs}|$sel")
    }
}

internal suspend fun MediaRepository.relinkSingleEpubUriImpl(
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

internal suspend fun MediaRepository.bulkInsertImportedReaderDataImpl(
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

internal suspend fun MediaRepository.claimBookmarksDedupedImpl(sourceUri: String, targetUri: String): Int {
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

internal suspend fun MediaRepository.claimHighlightsDedupedImpl(sourceUri: String, targetUri: String): Int {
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

internal suspend fun MediaRepository.claimSessionsDedupedImpl(sourceUri: String, targetUri: String): Int {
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

internal suspend fun MediaRepository.claimReplaceRulesDedupedImpl(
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

internal suspend fun MediaRepository.orphanAnnotationUrisImpl(): Set<String> {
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

internal suspend fun MediaRepository.stageReaderDataForRemovedEpubsImpl(rows: List<LocalEpubFileEntity>) {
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
