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

internal suspend fun MediaRepository.claimPendingReaderDataForBookImpl(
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

internal suspend fun MediaRepository.claimPendingReaderDataBatchImpl(
    books: List<MediaRepository.PendingClaimBookTarget>,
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
        val book: MediaRepository.PendingClaimBookTarget,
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

internal suspend fun MediaRepository.claimPendingReaderDataForAllLocalBooksImpl(): Int {
    val epubs = getAllLocalEpubsOnce()
    if (epubs.isEmpty()) return 0
    val mediaById = getAllMediaOnce().associateBy { it.id }
    return claimPendingReaderDataBatch(
        epubs.map { epub ->
            MediaRepository.PendingClaimBookTarget(
                epubUri = epub.uri,
                fileName = epub.fileName,
                displayTitle = epub.displayTitle,
                mediaTitle = mediaById[epub.mediaId]?.title
            )
        }
    )
}

internal fun MediaRepository.observeTotalWordsReadAllBooksImpl(): Flow<Long> =
    (readerSessionDao?.observeTotalWordsReadAllBooks() ?: emptyFlow()).distinctUntilChanged()

internal fun MediaRepository.observeReaderHighlightsImpl(epubUri: String): Flow<List<ReaderHighlightEntity>> =
    (readerHighlightDao?.observeForEpub(epubUri) ?: emptyFlow()).distinctUntilChanged()

internal suspend fun MediaRepository.getReaderHighlightsOnceImpl(epubUri: String): List<ReaderHighlightEntity> =
    readerHighlightDao?.getForEpubOnce(epubUri).orEmpty()

internal suspend fun MediaRepository.getAllReaderHighlightsOnceImpl(): List<ReaderHighlightEntity> =
    readerHighlightDao?.getAllOnce().orEmpty()

internal suspend fun MediaRepository.upsertReaderHighlightImpl(highlight: ReaderHighlightEntity): Long {
    val keys = highlightTombstoneKeys(highlight)
    if (keys.isNotEmpty() && com.omnitrack.app.data.preferences.PreferenceManager.cachedDeletedReaderAnnotationKeys.any { it in keys }) {
        runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager.removeDeletedReaderAnnotationKeys(keys) }
    }
    return readerHighlightDao?.upsert(highlight) ?: 0L
}

internal suspend fun MediaRepository.updateReaderHighlightStyleAndNoteImpl(id: Long, style: String, colorArgb: Int, noteText: String?) {
    readerHighlightDao?.updateStyleAndNote(id, style, colorArgb, noteText)
}

internal suspend fun MediaRepository.deleteReaderHighlightImpl(id: Long) {
    val existing = runCatching { readerHighlightDao?.getByIdOnce(id) }.getOrNull()
    if (existing != null) {
        val keys = highlightTombstoneKeys(existing)
        if (keys.isNotEmpty()) {
            runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager.addDeletedReaderAnnotationKeys(keys) }
        }
    }
    readerHighlightDao?.deleteById(id)
}

internal suspend fun MediaRepository.deduplicateReaderHighlightsImpl(): Int {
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

internal suspend fun MediaRepository.getReaderDataCountsImpl(): MediaRepository.ReaderDataCounts {
    return MediaRepository.ReaderDataCounts(
        highlightsCount = readerHighlightDao?.countAll() ?: 0,
        bookmarksCount = readerBookmarkDao?.countAll() ?: 0,
        sessionsCount = readerSessionDao?.countAll() ?: 0,
        replaceRulesCount = readerReplaceRuleDao?.getAllOnce()?.size ?: 0,
        pendingPositionsCount = readerPendingPositionDao?.getAllOnce()?.size ?: 0
    )
}

internal suspend fun MediaRepository.clearReaderDataImpl(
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
