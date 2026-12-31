package com.omnitrack.app.data.localbooks

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.LocalBooksSettings
import com.omnitrack.app.data.preferences.LocalEpubFolderConfig
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.data.search.OmniSearchRepository
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull


internal suspend fun LocalEpubScanner.scanFolderImpl(
    context: Context,
    folder: LocalEpubFolderConfig,
    settings: LocalBooksSettings,
    repository: MediaRepository,
    skipIfUnchanged: Boolean = false,
    newEntriesOnly: Boolean = false,
    onProgress: (String) -> Unit = {}
): EpubScanResult = withContext(Dispatchers.IO) {
    val treeUri = Uri.parse(folder.treeUri)
    if (!hasFolderReadPermission(context, folder.treeUri)) {
        throw SecurityException("Missing persisted read permission for folder ${folder.displayName}")
    }
    val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        ?: throw IllegalStateException("Invalid tree URI for folder ${folder.displayName}")

    onProgress("Listing EPUBs in ${folder.displayName}...")
    val discovered = mutableListOf<LocalEpubScanner.DiscoveredDoc>()
    var detectedMoonUri: String? = null
    var rootQuerySucceeded = false
    val queue = ArrayDeque<String>()
    queue.add(rootDocId)

    val projection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_SIZE
    )

    while (queue.isNotEmpty()) {
        currentCoroutineContext().ensureActive()
        val dirId = queue.removeFirst()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId)
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                if (dirId == rootDocId) rootQuerySucceeded = true
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val mod = if (modIdx >= 0) cursor.getLong(modIdx) else 0L
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    if (isDir) {
                        if (name.equals(".Moon+", ignoreCase = true) || name.equals(".Moon", ignoreCase = true)) {
                            if (detectedMoonUri == null) {
                                detectedMoonUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString()
                            }
                            continue
                        }
                        if (name.startsWith(".")) continue
                        queue.add(docId)
                    } else if (name.endsWith(".epub", ignoreCase = true) || mime == "application/epub+zip") {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        discovered.add(LocalEpubScanner.DiscoveredDoc(docId, docUri, name, mod, size))
                    }
                }
            }
        }
    }
    if (!rootQuerySucceeded) {
        throw SecurityException("Folder ${folder.displayName} is unavailable or moved")
    }

    val appPrefs = (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.preferenceManager
    val filterByMoonShelf = appPrefs?.let {
        runCatching { it.localEpubFilterByMoonShelf.first() }.getOrDefault(false)
    } ?: false
    val moonShelfKeys = if (filterByMoonShelf) MoonReaderSyncParser.loadMoonShelfBooks(context) else emptySet()
    val existingRows = repository.getLocalEpubsForFolderOnce(folder.id).associateBy { it.uri }
    val effectiveDiscovered = if (filterByMoonShelf && moonShelfKeys.isNotEmpty()) {
        discovered.filter { doc ->
            val normFile = MoonReaderSyncParser.normalizeMoonBookKey(doc.displayName)
            if (normFile in moonShelfKeys) return@filter true
            val cachedTitle = existingRows[doc.uri.toString()]?.displayTitle
            cachedTitle != null && MoonReaderSyncParser.normalizeMoonBookKey(cachedTitle) in moonShelfKeys
        }
    } else {
        discovered
    }

    // Incremental mode: process ONLY files whose URI is not already known. Known files are
    // not reparsed, relinked, or updated, and missing files are never deleted (staleUris
    // stays empty, so the delete block below and every stale-based exclusion are inert).
    val scanDiscovered = if (newEntriesOnly) {
        effectiveDiscovered.filter { it.uri.toString() !in existingRows }
    } else {
        effectiveDiscovered
    }
    if (newEntriesOnly && scanDiscovered.isEmpty()) {
        return@withContext EpubScanResult(
            totalEpubs = existingRows.size,
            newlyParsed = 0,
            linkedEntries = 0,
            createdEntries = 0,
            detectedMoonFolderUri = detectedMoonUri
        )
    }
    if (newEntriesOnly) {
        onProgress("Found ${scanDiscovered.size} new book${if (scanDiscovered.size == 1) "" else "s"} in ${folder.displayName}...")
    }

    val discoveredUris = effectiveDiscovered.map { it.uri.toString() }.toSet()
    val staleUris = if (newEntriesOnly) {
        emptyList()
    } else {
        existingRows.keys.filter { it !in discoveredUris }
    }
    if (staleUris.isNotEmpty()) {
        val staleMediaIds = staleUris.mapNotNull { existingRows[it]?.mediaId }.distinct()
        repository.deleteLocalEpubsByUris(staleUris)
        if (filterByMoonShelf && moonShelfKeys.isNotEmpty() && staleMediaIds.isNotEmpty()) {
            for (mId in staleMediaIds) {
                val remaining = repository.getLocalEpubsForMediaOnce(mId)
                if (remaining.isEmpty()) {
                    val item = repository.getMediaByIdOnce(mId) ?: continue
                    val isPureUntouchedLocal = item.anilistId == null &&
                        item.malId == null &&
                        item.tmdbId == null &&
                        item.imdbId == null &&
                        item.hardcoverId == null &&
                        item.openLibraryId == null &&
                        item.currentProgress <= 0.0 &&
                        item.personalNotes.isNullOrBlank()
                    if (isPureUntouchedLocal) {
                        repository.deleteMedia(item)
                    }
                }
            }
        }
    }

    val newlyParsedCounter = AtomicInteger(0)
    val processedCounter = AtomicInteger(0)
    val coverDir = File(context.filesDir, "covers/epub").apply { mkdirs() }
    val parseGate = Semaphore(4)

    val scannedEntities: List<LocalEpubFileEntity> = coroutineScope {
        scanDiscovered.map { doc ->
            async(Dispatchers.IO) {
                val uriStr = doc.uri.toString()
                val cached = existingRows[uriStr]
                val coverStillExists = cached?.coverPath?.let { it.contains("_hq.") && File(it).exists() } ?: false
                if (cached != null &&
                    cached.lastModifiedMs == doc.lastModifiedMs &&
                    cached.fileSizeBytes == doc.sizeBytes &&
                    cached.chapterCount != null &&
                    coverStillExists
                ) {
                    processedCounter.incrementAndGet()
                    cached
                } else {
                    parseGate.withPermit {
                        val idx = processedCounter.incrementAndGet()
                        val totalCount = scanDiscovered.size
                        if (idx == 1 || idx % 5 == 0 || idx >= totalCount - 15) {
                            onProgress("Reading EPUB $idx / $totalCount...")
                        }
                        val parsed = withTimeoutOrNull(LocalEpubScanner.PER_EPUB_TIMEOUT_MS) {
                            parseEpubFromUri(context, doc.uri, doc.displayName, coverDir, doc.sizeBytes)
                        } ?: parseFilenameHeuristics(doc.displayName)
                        newlyParsedCounter.incrementAndGet()
                        LocalEpubFileEntity(
                            uri = uriStr,
                            folderId = folder.id,
                            mediaId = cached?.mediaId,
                            fileName = doc.displayName,
                            displayTitle = parsed.displayTitle,
                            seriesTitle = parsed.seriesTitle,
                            author = parsed.author,
                            volumeNumber = parsed.volumeNumber,
                            volumeLabel = parsed.volumeLabel,
                            volumeSortKey = parsed.volumeSortKey,
                            coverPath = parsed.coverPath,
                            lastModifiedMs = doc.lastModifiedMs,
                            fileSizeBytes = doc.sizeBytes,
                            moonProgressPercent = cached?.moonProgressPercent,
                            moonChapterIndex = cached?.moonChapterIndex,
                            moonLastReadMs = cached?.moonLastReadMs,
                            manualSortOrder = cached?.manualSortOrder,
                            chapterCount = parsed.chapterCount,
                            // Preserve reader state across a reparse;
                            // REPLACE upsert would otherwise reset it.
                            subfolderGroup = cached?.subfolderGroup,
                            isPinned = cached?.isPinned ?: false,
                            wordCount = cached?.wordCount,
                            readablePath = cached?.readablePath,
                            readerChapterIndex = cached?.readerChapterIndex ?: 0,
                            readerBlockIndex = cached?.readerBlockIndex ?: 0,
                            readerScrollOffsetPx = cached?.readerScrollOffsetPx ?: 0,
                            readerProgressPercent = cached?.readerProgressPercent ?: 0f,
                            readerLastOpenedMs = cached?.readerLastOpenedMs ?: 0L,
                            progressMode = cached?.progressMode ?: "AUTO",
                            chapterOffset = cached?.chapterOffset ?: 0,
                            manualProgressLocked = cached?.manualProgressLocked ?: false,
                            readerLocatorJson = cached?.readerLocatorJson,
                            readerEngineOverride = cached?.readerEngineOverride
                        )
                    }
                }
            }
        }.awaitAll()
    }
    val newlyParsed = newlyParsedCounter.get()
    if (skipIfUnchanged &&
        newlyParsed == 0 &&
        staleUris.isEmpty() &&
        scannedEntities.size == existingRows.size &&
        scannedEntities.all { it.mediaId != null } &&
        com.omnitrack.app.data.backup.PendingEpubRelinkStore.loadEntries(context).isEmpty()
    ) {
        return@withContext EpubScanResult(
            totalEpubs = scannedEntities.size,
            newlyParsed = 0,
            linkedEntries = 0,
            createdEntries = 0,
            detectedMoonFolderUri = detectedMoonUri
        )
    }

    // Group strictly per-file so each EPUB stays in its own entry unless manually linked.
    val groups: Map<String, List<LocalEpubFileEntity>> =
        scannedEntities.associate { it.uri to listOf(it) }

    onProgress("Organizing ${groups.size} book series...")
    val allLibrary = repository.getAllMediaOnce().toMutableList()
    val allExistingEpubs = repository.getAllLocalEpubsOnce()
    val mediaIdsWithOtherFolderEpubs = allExistingEpubs
        .filter { it.folderId != folder.id && it.uri !in staleUris }
        .mapNotNullTo(HashSet()) { it.mediaId }
    val mediaIdsWithAnySurvivingEpub = allExistingEpubs
        .filter { it.uri !in staleUris }
        .mapNotNullTo(HashSet()) { it.mediaId }

    val pendingRelinks = com.omnitrack.app.data.backup.PendingEpubRelinkStore.loadEntries(context)
    val relinkEntryByKey = HashMap<Pair<Long, String>, com.omnitrack.app.data.backup.PendingEpubRelinkEntry>(pendingRelinks.size * 2)
    pendingRelinks.forEach { r ->
        relinkEntryByKey.putIfAbsent(r.mediaId to r.fileName.trim().lowercase(), r)
    }
    val claimedRelinkMediaIds = HashSet<Long>()
    val claimedRelinkFileNamesLower = HashSet<String>()

    val mediaById = HashMap<Long, MediaItemEntity>(allLibrary.size * 2)
    val libraryCandidates = allLibrary.map { lib ->
        mediaById[lib.id] = lib
        val isBookLike = lib.mediaType == MediaType.NOVEL ||
            lib.mediaType == MediaType.BOOK ||
            lib.mediaType == MediaType.FANFICTION
        val keys = LinkedHashSet<String>()
        normalizeMatchKey(lib.title).takeIf { it.isNotBlank() }?.let(keys::add)
        lib.nativeTitle?.let { normalizeMatchKey(it) }?.takeIf { it.isNotBlank() }?.let(keys::add)
        lib.searchAliases?.split("|")?.forEach { alias ->
            normalizeMatchKey(alias).takeIf { it.isNotBlank() }?.let(keys::add)
        }
        lib.localEpubUri?.takeIf { it.isNotBlank() }?.let { rawUri ->
            val tail = runCatching { Uri.decode(rawUri) }.getOrDefault(rawUri)
                .substringAfterLast('/').substringAfterLast(':').substringBeforeLast('.')
            normalizeMatchKey(tail).takeIf { it.isNotBlank() }?.let(keys::add)
        }
        val hasSurvivingUri = !lib.localEpubUri.isNullOrBlank() && lib.localEpubUri !in staleUris
        LocalEpubAttachPlanner.LibraryEntryCandidate(
            id = lib.id,
            isBookLike = isBookLike,
            matchKeys = keys,
            hasExistingEpub = hasSurvivingUri || lib.id in mediaIdsWithAnySurvivingEpub
        )
    }

    val groupEntries = groups.entries.toList()
    val scanCandidates = groupEntries.map { (_, groupFiles) ->
        val primary = groupFiles.first()
        LocalEpubAttachPlanner.ScanFileCandidate(
            uri = primary.uri,
            fileName = primary.fileName,
            displayTitle = primary.displayTitle,
            readablePath = primary.readablePath,
            prevMediaId = groupFiles.firstNotNullOfOrNull { it.mediaId },
            isManuallyLinked = groupFiles.any { it.isPinned || it.manualSortOrder != null }
        )
    }
    val relinkCandidates = pendingRelinks.map { r ->
        LocalEpubAttachPlanner.PendingRelinkCandidate(
            mediaId = r.mediaId,
            fileName = r.fileName,
            displayTitle = r.displayTitle,
            readablePath = r.readablePath
        )
    }
    val decisionsByUri = LocalEpubAttachPlanner.planFolderMatches(
        files = scanCandidates,
        pendingRelinks = relinkCandidates,
        libraryEntries = libraryCandidates,
        mediaIdsWithOtherEpubs = mediaIdsWithOtherFolderEpubs
    ).associateBy { it.uri }

    val searchRepo = if (settings.autoLinkOnlineMetadata) OmniSearchRepository() else null
    var linkedCount = 0
    var createdCount = 0
    val finalEntities = mutableListOf<LocalEpubFileEntity>()
    val totalGroups = groupEntries.size
    var groupIdx = 0

    for ((_, groupFiles) in groupEntries) {
        currentCoroutineContext().ensureActive()
        groupIdx++
        if (groupIdx == 1 || groupIdx % 10 == 0 || groupIdx >= totalGroups - 5) {
            val verb = if (searchRepo != null) "Matching & saving books" else "Saving books"
            onProgress("$verb ($groupIdx/$totalGroups)...")
        }
        val primaryFile = groupFiles.first()
        val singleFileChapters = if (groupFiles.size == 1) primaryFile.chapterCount?.takeIf { it >= 15 } else null
        val isMultiVol = folder.combineSeries && (groupFiles.size > 1 || groupFiles.any { it.volumeNumber != null })
        val isCompiledWebNovel = !isMultiVol && singleFileChapters != null
        val entryTitle = primaryFile.displayTitle
        val targetMediaType = if (isMultiVol || isCompiledWebNovel) MediaType.NOVEL else MediaType.BOOK
        val targetPlatform = if (isCompiledWebNovel) "WEB_NOVEL" else "Local EPUB"
        val inferredTotalProgress = when {
            isCompiledWebNovel -> singleFileChapters!!.toDouble()
            isMultiVol -> groupFiles.size.toDouble()
            else -> null
        }
        val normalizedGroupKey = normalizeMatchKey(entryTitle)

        val decision = decisionsByUri[primaryFile.uri]
        val matchedItem = decision?.matchedMediaId?.let { mediaById[it] }
        val matchedRelink = decision?.matchedRelink?.let { rc ->
            relinkEntryByKey[rc.mediaId to rc.fileName.trim().lowercase()]
        }
        if (matchedItem != null && matchedRelink != null) {
            claimedRelinkMediaIds.add(matchedRelink.mediaId)
            claimedRelinkFileNamesLower.add(matchedRelink.fileName.lowercase())
        }

        val bestOpenFile = com.omnitrack.app.data.launcher.ExternalAppLauncher.selectBestLocalEpub(
            epubs = groupFiles,
            preferredUri = matchedItem?.localEpubUri
        ) ?: primaryFile
        val coverPath = groupFiles.firstNotNullOfOrNull { it.coverPath }

        val resolvedMediaId: Long = if (matchedItem != null) {
            linkedCount++
            val shouldReplaceLocalEpubCover = matchedItem.coverUrl.isBlank() ||
                (coverPath != null && matchedItem.coverUrl.contains("/covers/epub/") && matchedItem.coverUrl != coverPath)
            val updated = matchedItem.copy(
                localEpubUri = bestOpenFile.uri,
                localEpubFolderId = folder.id,
                coverUrl = if (shouldReplaceLocalEpubCover) coverPath.orEmpty() else matchedItem.coverUrl,
                bookAuthor = matchedItem.bookAuthor?.takeIf { it.isNotBlank() } ?: primaryFile.author,
                totalProgress = matchedItem.totalProgress?.takeIf { it > 0.0 }
                    ?: inferredTotalProgress
                    ?: matchedItem.totalProgress
            )
            if (updated != matchedItem) {
                repository.updateMedia(updated)
                mediaById[updated.id] = updated
            }
            matchedItem.id
        } else {
            var draft = MediaItemEntity(
                title = entryTitle,
                coverUrl = coverPath.orEmpty(),
                mediaType = targetMediaType,
                status = TrackingStatus.PLAN_TO_TRACK,
                totalProgress = inferredTotalProgress,
                bookAuthor = primaryFile.author,
                platform = targetPlatform,
                localEpubUri = bestOpenFile.uri,
                localEpubFolderId = folder.id
            )

            // Optional Auto-Link Online Metadata (OFF by default, strict 4s timeout per lookup)
            if (searchRepo != null && entryTitle.length >= 2) {
                runCatching {
                    val results = withTimeoutOrNull(4_000L) {
                        searchRepo.searchAll(query = entryTitle, filter = targetMediaType)
                    }.orEmpty()
                    val best = results.firstOrNull {
                        normalizeMatchKey(it.title) == normalizedGroupKey ||
                            normalizeMatchKey(it.title).contains(normalizedGroupKey) ||
                            normalizedGroupKey.contains(normalizeMatchKey(it.title))
                    }
                    if (best != null) {
                        draft = draft.copy(
                            title = best.title.ifBlank { draft.title },
                            nativeTitle = best.nativeTitle ?: draft.nativeTitle,
                            synopsis = best.synopsis ?: draft.synopsis,
                            coverUrl = draft.coverUrl.ifBlank { best.coverUrl },
                            bannerUrl = best.bannerUrl ?: draft.bannerUrl,
                            releaseYear = best.releaseYear ?: draft.releaseYear,
                            communityScore = best.communityScore ?: draft.communityScore,
                            anilistId = best.anilistId ?: draft.anilistId,
                            malId = best.malId ?: draft.malId,
                            hardcoverId = best.hardcoverId ?: draft.hardcoverId,
                            openLibraryId = best.openLibraryId ?: draft.openLibraryId,
                            searchAliases = best.searchAliases ?: draft.searchAliases
                        )
                    }
                }.onFailure { if (it is CancellationException) throw it }
            }

            val newId = repository.insertMedia(draft)
            createdCount++
            mediaById[newId] = draft.copy(id = newId)
            newId
        }

        val groupEntities = mutableListOf<LocalEpubFileEntity>()
        groupFiles.forEach { f ->
            val relinked = if (matchedRelink != null && f.readerProgressPercent <= 0f && f.readerChapterIndex == 0) {
                f.copy(
                    mediaId = resolvedMediaId,
                    readerChapterIndex = matchedRelink.readerChapterIndex,
                    readerBlockIndex = matchedRelink.readerBlockIndex,
                    readerScrollOffsetPx = matchedRelink.readerScrollOffsetPx,
                    readerProgressPercent = matchedRelink.readerProgressPercent,
                    readerLastOpenedMs = matchedRelink.readerLastOpenedMs,
                    readerLocatorJson = matchedRelink.readerLocatorJson ?: f.readerLocatorJson,
                    progressMode = matchedRelink.progressMode,
                    chapterOffset = matchedRelink.chapterOffset,
                    manualProgressLocked = matchedRelink.manualProgressLocked,
                    readerEngineOverride = matchedRelink.readerEngineOverride ?: f.readerEngineOverride,
                    isPinned = f.isPinned || matchedRelink.isPinned,
                    moonProgressPercent = f.moonProgressPercent ?: matchedRelink.moonProgressPercent,
                    moonChapterIndex = f.moonChapterIndex ?: matchedRelink.moonChapterIndex,
                    moonLastReadMs = f.moonLastReadMs ?: matchedRelink.moonLastReadMs
                )
            } else {
                f.copy(mediaId = resolvedMediaId)
            }
            finalEntities.add(relinked)
            groupEntities.add(relinked)
        }
        // Flush this group's EPUB links immediately: cancelling mid-save must not orphan
        // a just-inserted entry without its LocalEpubFileEntity rows.
        if (groupEntities.isNotEmpty()) {
            // NonCancellable: cancel must not land between insertMedia and link flush.
            withContext(NonCancellable) { repository.upsertLocalEpubs(groupEntities) }
        }
    }

    currentCoroutineContext().ensureActive()
    onProgress("Finalizing ${finalEntities.size} EPUB links...")
    finalEntities.chunked(250).forEach { chunk ->
        repository.upsertLocalEpubs(chunk)
    }
    if (claimedRelinkMediaIds.isNotEmpty()) {
        com.omnitrack.app.data.backup.PendingEpubRelinkStore.removeClaimed(
            context = context,
            claimedMediaIds = claimedRelinkMediaIds,
            claimedFileNamesLower = claimedRelinkFileNamesLower
        )
    }
    // Single batched pending-data claim (loads pending URIs & positions ONCE instead of N full-table scans that hung at 99%!)
    val claimTargets = finalEntities.map { entity ->
        MediaRepository.PendingClaimBookTarget(
            epubUri = entity.uri,
            fileName = entity.fileName,
            displayTitle = entity.displayTitle,
            mediaTitle = entity.mediaId?.let { mediaById[it]?.title }
        )
    }
    runCatching {
        repository.claimPendingReaderDataBatch(claimTargets) { done, total ->
            if (done == total || done % 25 == 0) {
                onProgress("Finalizing links ($done/$total)...")
            }
        }
    }
    EpubScanResult(
        totalEpubs = if (newEntriesOnly) existingRows.size + finalEntities.size else finalEntities.size,
        newlyParsed = newlyParsed,
        linkedEntries = linkedCount,
        createdEntries = createdCount,
        detectedMoonFolderUri = detectedMoonUri
    )
}

/**
 * Unlinks online metadata (AniList/MAL/Hardcover/OpenLibrary/etc.) from local EPUB entries
 * while preserving all linked EPUB files and reading progress.
 * Pass [targetMediaIds] = null to unlink all local EPUB entries in the library.
 */
internal suspend fun LocalEpubScanner.unlinkOnlineMetadataForLocalEpubsImpl(
    repository: MediaRepository,
    targetMediaIds: Set<Long>? = null
): Int = withContext(Dispatchers.IO) {
    val candidates = if (targetMediaIds != null) {
        targetMediaIds.mapNotNull { repository.getMediaByIdOnce(it) }
    } else {
        repository.getAllMediaOnce().filter {
            it.mediaType != MediaType.FANFICTION && (
                !it.localEpubUri.isNullOrBlank() ||
                    it.mediaType == MediaType.BOOK ||
                    it.mediaType == MediaType.NOVEL
                )
        }
    }
    var unlinkedCount = 0
    for (item in candidates) {
        val epubs = repository.getLocalEpubsForMediaOnce(item.id)
        if (targetMediaIds == null && epubs.isEmpty() && item.localEpubUri.isNullOrBlank()) continue
        val hasOnlineMeta = item.anilistId != null ||
            item.malId != null ||
            item.bangumiId != null ||
            !item.hardcoverId.isNullOrBlank() ||
            !item.openLibraryId.isNullOrBlank() ||
            !item.mangaUpdatesId.isNullOrBlank() ||
            item.tmdbId != null ||
            !item.imdbId.isNullOrBlank() ||
            !item.bannerUrl.isNullOrBlank() ||
            !item.clearartUrl.isNullOrBlank() ||
            item.communityScore != null
        if (!hasOnlineMeta) continue

        val primary = epubs.firstOrNull()
        val localTitle = primary?.seriesTitle?.takeIf { it.isNotBlank() } ?: item.title
        val localCover = epubs.firstNotNullOfOrNull { it.coverPath } ?: ""
        val localAuthor = primary?.author?.takeIf { it.isNotBlank() } ?: item.bookAuthor
        val localTotal = when {
            epubs.size > 1 -> epubs.size.toDouble()
            primary?.chapterCount != null && primary.chapterCount >= 15 -> primary.chapterCount.toDouble()
            epubs.isNotEmpty() -> null
            else -> item.totalProgress
        }
        val updated = item.copy(
            title = localTitle,
            nativeTitle = null,
            synopsis = null,
            coverUrl = localCover,
            bannerUrl = null,
            customCoverPath = null,
            customBannerPath = null,
            clearartUrl = null,
            bookAuthor = localAuthor,
            anilistId = null,
            malId = null,
            bangumiId = null,
            hardcoverId = null,
            openLibraryId = null,
            mangaUpdatesId = null,
            tmdbId = null,
            imdbId = null,
            communityScore = null,
            totalProgress = localTotal,
            platform = if (epubs.size == 1 && (primary?.chapterCount ?: 0) >= 15) "WEB_NOVEL" else "Local EPUB",
            lastUpdated = System.currentTimeMillis()
        )
        repository.updateMedia(updated)
        com.omnitrack.app.data.artwork.CoverAutoHealManager.clearHealedForItem(
            url1 = item.customCoverPath,
            url2 = item.coverUrl,
            itemKey = com.omnitrack.app.data.artwork.CoverAutoHealManager.itemKeyForEntity(item)
        )
        unlinkedCount++
    }
    unlinkedCount
}
