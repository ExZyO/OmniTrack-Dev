package com.omnitrack.app.data.reader

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.omnitrack.app.data.backup.PendingEpubRelinkEntry
import com.omnitrack.app.data.backup.PendingEpubRelinkStore
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.util.AppLogger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class ScannedBookFile(
    val uri: String,
    val fileName: String,
    val extension: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mainFolderTitle: String,
    val subfolderGroup: String?,
    val relativePath: String,
    val duplicateKey: String
)

data class ScannedBookFolder(
    val title: String,
    val relativePath: String,
    val latestModifiedMs: Long,
    val files: List<ScannedBookFile>
)

object LocalBookTreeScanner {

    @Volatile
    var isBusy: Boolean = false
        private set

    private val backgroundCoverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // ONE shared global concurrency gate across launch, import, and rescan so multiple batches
    // never hammer disk/Inflater with 4 parallel threads or re-check the same URI simultaneously.
    private val globalCoverHealSemaphore = Semaphore(1)
    private val inFlightCoverUris = ConcurrentHashMap.newKeySet<String>()
    private val healPassRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    val DEFAULT_SUPPORTED_EXTENSIONS = TextBookFormat.SUPPORTED_EXTENSIONS

    suspend fun scanRootFolderTree(
        context: Context,
        rootTreeUri: Uri,
        supportedExtensions: Set<String> = DEFAULT_SUPPORTED_EXTENSIONS
    ): List<ScannedBookFolder> = withContext(Dispatchers.IO) {
        isBusy = true
        try {
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(rootTreeUri) }.getOrNull()
                ?: return@withContext emptyList()
            val filesByFolder = ConcurrentHashMap<String, MutableList<ScannedBookFile>>()

            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )

            fun recordFile(
                docId: String,
                name: String,
                size: Long,
                modMs: Long,
                mainFolderName: String?,
                subSegments: List<String>
            ) {
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext !in supportedExtensions) return
                val docUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, docId).toString()
                val resolvedTitle = mainFolderName ?: name.substringBeforeLast('.').trim().ifBlank { name }
                val subGroup = subSegments.takeIf { it.isNotEmpty() }?.joinToString(" / ")
                val relPath = buildList {
                    add(resolvedTitle)
                    addAll(subSegments)
                    add(name)
                }.joinToString("/")
                val dupKey = "${name.lowercase().trim()}|$size"
                val scanned = ScannedBookFile(
                    uri = docUri,
                    fileName = name,
                    extension = ext,
                    sizeBytes = size,
                    lastModifiedMs = modMs,
                    mainFolderTitle = resolvedTitle,
                    subfolderGroup = subGroup,
                    relativePath = relPath,
                    duplicateKey = dupKey
                )
                val bucket = filesByFolder.getOrPut(resolvedTitle) {
                    java.util.Collections.synchronizedList(mutableListOf())
                }
                bucket.add(scanned)
            }

            fun walkSubtree(parentDocId: String, depth: Int, mainFolderName: String, subSegments: List<String>) {
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, parentDocId)
                runCatching {
                    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                        val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                        val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                        while (cursor.moveToNext()) {
                            val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                            val name = (if (nameIdx >= 0) cursor.getString(nameIdx) else null)?.trim().orEmpty()
                            if (name.isBlank() || name.startsWith(".")) continue
                            val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                            val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                            val modMs = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L

                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                if (depth < 6) {
                                    walkSubtree(docId, depth + 1, mainFolderName, subSegments + name)
                                }
                            } else {
                                recordFile(docId, name, size, modMs, mainFolderName, subSegments)
                            }
                        }
                    }
                }
            }

            // Read top-level children first, then scan top-level book folders in parallel (6 workers)
            val topDirs = mutableListOf<Pair<String, String>>()
            val folderModByTitle = ConcurrentHashMap<String, Long>()
            val rootChildrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, rootDocId)
            runCatching {
                context.contentResolver.query(rootChildrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext()) {
                        val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                        val name = (if (nameIdx >= 0) cursor.getString(nameIdx) else null)?.trim().orEmpty()
                        if (name.isBlank() || name.startsWith(".")) continue
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        val modMs = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            topDirs.add(docId to name)
                            folderModByTitle[name] = maxOf(folderModByTitle[name] ?: 0L, modMs)
                        } else {
                            recordFile(docId, name, size, modMs, null, emptyList())
                        }
                    }
                }
            }

            if (topDirs.isNotEmpty()) {
                val sem = Semaphore(6)
                coroutineScope {
                    topDirs.map { (docId, folderName) ->
                        async(Dispatchers.IO) {
                            sem.withPermit {
                                walkSubtree(docId, 1, folderName, emptyList())
                            }
                        }
                    }.awaitAll()
                }
            }

            filesByFolder.entries.map { (title, files) ->
                val sortedFiles = files.sortedWith(
                    compareBy<ScannedBookFile> { it.subfolderGroup ?: "" }
                        .thenBy { it.fileName.lowercase() }
                )
                ScannedBookFolder(
                    title = title,
                    relativePath = "/$title",
                    latestModifiedMs = maxOf(
                        folderModByTitle[title] ?: 0L,
                        sortedFiles.maxOfOrNull { it.lastModifiedMs } ?: 0L
                    ),
                    files = sortedFiles
                )
            }.sortedBy { it.title.lowercase() }
        } finally {
            isBusy = false
        }
    }

    suspend fun importSelectedBooks(
        context: Context,
        rootFolderId: String,
        selectedFiles: List<ScannedBookFile>,
        repository: MediaRepository,
        onProgress: (Int, Int, String) -> Unit = { _, _, _ -> }
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        if (selectedFiles.isEmpty()) return@withContext (0 to 0)
        isBusy = true
        try {
            val prefManager = (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.preferenceManager
            val moonTitlesByKey = runCatching { prefManager?.importedBackupBookTitles?.first() }.getOrNull().orEmpty()
            val moonGroupOrder = runCatching { prefManager?.importedMoonGroupOrder?.first() }.getOrNull().orEmpty()
            val existingById = repository.getAllMediaOnce().associateBy { it.id }
            val existingEpubsByUri = repository.getAllLocalEpubsOnce().associateBy { it.uri }
            val existingByExactPath = HashMap<String, MediaItemEntity>().apply {
                existingEpubsByUri.values.forEach { epub ->
                    val media = existingById[epub.mediaId] ?: return@forEach
                    epub.readablePath?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { putIfAbsent(it, media) }
                    val seriesKey = epub.seriesTitle?.trim()?.lowercase().orEmpty()
                    val subKey = epub.subfolderGroup?.trim()?.lowercase().orEmpty()
                    val fileKey = epub.fileName.trim().lowercase()
                    if (seriesKey.isNotBlank() && fileKey.isNotBlank()) putIfAbsent("$seriesKey|$subKey|$fileKey", media)
                }
            }
            val session = LocalBookImportSession(
                rootFolderId = rootFolderId,
                repository = repository,
                existingById = existingById,
                existingEpubsByUri = existingEpubsByUri,
                existingByExactPath = existingByExactPath,
                moonTitlesByKey = moonTitlesByKey,
                pendingRelinks = PendingEpubRelinkStore.loadEntries(context),
                selectedFiles = selectedFiles,
                onProgress = onProgress
            )
            val existingTopGroupsByLowerName = repository.getAllLibraryGroupsOnce()
                .filter { it.parentGroupId == null }
                .associateBy { it.name.trim().lowercase() }
            val groupedByTitle = selectedFiles.groupBy { it.mainFolderTitle }

            for ((folderTitle, rawFiles) in groupedByTitle) {
                val files = rawFiles.sortedWith(
                    compareBy<ScannedBookFile> { treeNaturalSortKey(it.subfolderGroup.orEmpty()) }
                        .thenBy { treeNaturalSortKey(it.fileName) }
                )
                val singleFile = files.singleOrNull()
                val singleFileIsRootLevel = singleFile != null && !singleFile.relativePath.contains('/')
                val singleFileMatchesFolderName = singleFile != null &&
                    singleFile.fileName.substringBeforeLast('.').trim().equals(folderTitle.trim(), ignoreCase = true)
                val folderGroupAlreadyExists = existingTopGroupsByLowerName.containsKey(folderTitle.trim().lowercase())
                val isSingleDirectFile = singleFile != null &&
                    singleFile.subfolderGroup.isNullOrBlank() &&
                    !folderGroupAlreadyExists &&
                    (singleFileIsRootLevel || singleFileMatchesFolderName)
                if (isSingleDirectFile) {
                    session.importSingleDirectFile(folderTitle, files.first())
                } else {
                    session.importFolderGroupedFiles(folderTitle, files)
                }
            }

            if (session.allEntitiesToUpsert.isNotEmpty()) {
                session.allEntitiesToUpsert.chunked(250).forEach { chunk ->
                    repository.upsertLocalEpubs(chunk)
                }
                if (session.claimedRelinkMediaIds.isNotEmpty()) {
                    PendingEpubRelinkStore.removeClaimed(
                        context = context,
                        claimedMediaIds = session.claimedRelinkMediaIds,
                        claimedFileNamesLower = session.claimedRelinkFileNamesLower
                    )
                }
                applyMoonGroupOrderIfNeeded(repository, prefManager, moonGroupOrder, session.allEntitiesToUpsert)
                val claimTargets = session.allEntitiesToUpsert.map { entity ->
                    MediaRepository.PendingClaimBookTarget(
                        epubUri = entity.uri,
                        fileName = entity.fileName,
                        displayTitle = entity.displayTitle,
                        mediaTitle = null
                    )
                }
                runCatching {
                    repository.claimPendingReaderDataBatch(claimTargets) { done, claimTotal ->
                        withContext(Dispatchers.Main.immediate) {
                            onProgress(done, claimTotal, "Linking bookmarks & notes ($done/$claimTotal)…")
                        }
                    }
                }
            }

            if (session.coversToExtract.isNotEmpty()) {
                val appCtx = context.applicationContext
                val inlineTargets = session.coversToExtract.take(24)
                val remainingTargets = session.coversToExtract.drop(24)
                val doneCount = AtomicInteger(0)
                val inlineTotal = inlineTargets.size
                extractCoversBatch(
                    appContext = appCtx,
                    targets = inlineTargets,
                    repository = repository,
                    onEachDone = {
                        val done = doneCount.incrementAndGet()
                        onProgress(done, inlineTotal, "Extracting covers $done / $inlineTotal")
                    }
                )
                if (remainingTargets.isNotEmpty()) {
                    extractCoversInBackground(appCtx, remainingTargets, repository)
                }
            }

            session.createdEntries to session.importedFiles
        } finally {
            isBusy = false
        }
    }

    fun healMissingLocalBookCovers(appContext: Context, repository: MediaRepository) {
        if (!healPassRunning.compareAndSet(false, true)) {
            AppLogger.d("LocalBookCover", "Skipping duplicate cover-heal pass (already running)")
            return
        }
        backgroundCoverScope.launch {
            try {
                runCatching {
                    val prefManager = (appContext.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.preferenceManager
                    if (prefManager != null) {
                        val savedSentinels = runCatching { prefManager.noCoverEpubSentinels.first() }.getOrNull().orEmpty()
                        if (savedSentinels.isNotEmpty()) {
                            NativeEpubParser.hydrateNoCoverSentinels(savedSentinels)
                        }
                    }
                    val allEpubs = repository.getAllLocalEpubsOnce()
                    if (allEpubs.isEmpty()) return@runCatching
                    val allMedia = repository.getAllMediaOnce().associateBy { it.id }
                    val missing = ArrayList<Pair<Long, String>>()
                    for (epub in allEpubs) {
                        if (!epub.fileName.lowercase().endsWith(".epub")) continue
                        val media = allMedia[epub.mediaId] ?: continue
                        val needsCover = (media.coverUrl.isBlank() && media.customCoverPath.isNullOrBlank()) ||
                            epub.coverPath.isNullOrBlank()
                        val fp = "${epub.fileSizeBytes}"
                        if (needsCover && !NativeEpubParser.hasConfirmedNoCoverSentinel(appContext, epub.uri, fp)) {
                            missing.add(media.id to epub.uri)
                        }
                    }
                    if (missing.isNotEmpty()) {
                        AppLogger.d("LocalBookCover", "Healing ${missing.size} local EPUB cover(s)")
                        runCatching { extractCoversBatch(appContext, missing, repository) }
                            .onFailure { err ->
                                AppLogger.w("LocalBookCover", "Cover heal failed (claim still runs): ${err.message}")
                            }
                    }
                    val claimTargets = allEpubs.map { epub ->
                        val media = allMedia[epub.mediaId]
                        MediaRepository.PendingClaimBookTarget(
                            epubUri = epub.uri,
                            fileName = epub.fileName,
                            displayTitle = epub.displayTitle,
                            mediaTitle = media?.title
                        )
                    }
                    runCatching { repository.claimPendingReaderDataBatch(claimTargets) }
                }.onFailure { err ->
                    AppLogger.w("LocalBookCover", "Background local cover heal failed: ${err.message}")
                }
            } finally {
                healPassRunning.set(false)
            }
        }
    }

    private fun extractCoversInBackground(
        appContext: Context,
        targets: List<Pair<Long, String>>,
        repository: MediaRepository
    ) {
        backgroundCoverScope.launch {
            extractCoversBatch(appContext, targets, repository)
        }
    }

    private suspend fun extractCoversBatch(
        appContext: Context,
        targets: List<Pair<Long, String>>,
        repository: MediaRepository,
        onEachDone: (suspend () -> Unit)? = null
    ) = coroutineScope {
        // Strictly serialize background cover extraction globally (1 at a time across ALL callers)
        // to prevent parallel Inflater / native bitmap LOS storms and skip URIs already in flight.
        val uniqueTargets = targets.filter { (_, uri) -> inFlightCoverUris.add(uri) }
        if (uniqueTargets.isEmpty()) return@coroutineScope
        val batchLock = Any()
        val pendingMediaUpdates = ArrayList<MediaItemEntity>(8)
        val pendingEpubUpdates = ArrayList<LocalEpubFileEntity>(8)
        val mediaById = repository.getAllMediaOnce().associateBy { it.id }
        val epubByUri = repository.getAllLocalEpubsOnce().associateBy { it.uri }
        val moonTitlesByKey = runCatching {
            (appContext.applicationContext as? com.omnitrack.app.OmniTrackApplication)
                ?.preferenceManager?.importedBackupBookTitles?.first()
        }.getOrNull().orEmpty()

        suspend fun flushBatches() {
            val mediaChunk: List<MediaItemEntity>
            val epubChunk: List<LocalEpubFileEntity>
            synchronized(batchLock) {
                mediaChunk = pendingMediaUpdates.toList()
                epubChunk = pendingEpubUpdates.toList()
                pendingMediaUpdates.clear()
                pendingEpubUpdates.clear()
            }
            if (mediaChunk.isNotEmpty()) {
                runCatching { repository.updateMediaList(mediaChunk) }
                    .onFailure { AppLogger.w("LocalBookCover", "updateMediaList failed: ${it.message}") }
            }
            if (epubChunk.isNotEmpty()) {
                runCatching { repository.upsertLocalEpubs(epubChunk) }
                    .onFailure { AppLogger.w("LocalBookCover", "upsertLocalEpubs failed: ${it.message}") }
            }
        }

        try {
            globalCoverHealSemaphore.withPermit {
                for ((mediaId, epubUri) in uniqueTargets) {
                    com.omnitrack.app.util.BackgroundWorkGate.awaitClear()
                    val fp = epubByUri[epubUri]?.fileSizeBytes?.toString().orEmpty()
                    if (NativeEpubParser.hasConfirmedNoCoverSentinel(appContext, epubUri, fp)) {
                        if (onEachDone != null) {
                            withContext(Dispatchers.Main.immediate) { onEachDone() }
                        }
                        continue
                    }
                    runCatching {
                        val meta = NativeEpubParser.extractOpfMetaAndCoverFast(appContext, epubUri)
                        val coverPath = meta.coverPath
                        if (!coverPath.isNullOrBlank()) {
                            com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(coverPath)
                        } else {
                            NativeEpubParser.markNoCoverSentinel(appContext, epubUri, fp)
                            AppLogger.w("LocalBookCover", "No cover extracted for $epubUri (marked checked)")
                        }
                        val current = mediaById[mediaId]
                        val epubRow = epubByUri[epubUri]
                        val hasMoonTitle = epubRow != null && moonTitlesByKey.isNotEmpty() && (
                            moonTitlesByKey.containsKey(ReaderBackupLineParsers.normalizeFileNameKey(epubRow.fileName)) ||
                                moonTitlesByKey.containsKey(ReaderBackupLineParsers.normalizeAlphanumericStem(epubRow.fileName))
                            )
                        var shouldFlush = false
                        var resolvedTitleForClaim: String? = null
                        synchronized(batchLock) {
                            if (current != null) {
                                val fileStem = epubRow?.fileName?.substringBeforeLast('.')?.trim().orEmpty()
                                val shouldUpdateTitle = !hasMoonTitle && !meta.title.isNullOrBlank() &&
                                    current.isCustomEntry &&
                                    current.title.isNotBlank() &&
                                    (current.title.equals(fileStem, ignoreCase = true) ||
                                        current.title.equals(epubRow?.displayTitle, ignoreCase = true))
                                val nextCover = if (current.coverUrl.isBlank() && current.customCoverPath.isNullOrBlank() && !coverPath.isNullOrBlank()) coverPath else current.coverUrl
                                val nextCustomCover = if (current.coverUrl.isBlank() && current.customCoverPath.isNullOrBlank() && !coverPath.isNullOrBlank()) coverPath else current.customCoverPath
                                val nextTitle = if (shouldUpdateTitle) meta.title!! else current.title
                                val nextAuthor = if (current.bookAuthor.isNullOrBlank() && !meta.author.isNullOrBlank()) meta.author else current.bookAuthor
                                if (nextCover != current.coverUrl || nextCustomCover != current.customCoverPath || nextTitle != current.title || nextAuthor != current.bookAuthor) {
                                    pendingMediaUpdates.add(
                                        current.copy(
                                            title = nextTitle,
                                            bookAuthor = nextAuthor,
                                            coverUrl = nextCover,
                                            customCoverPath = nextCustomCover
                                        )
                                    )
                                }
                                resolvedTitleForClaim = meta.title ?: current.title
                            }
                            if (epubRow != null) {
                                val fileStem = epubRow.fileName.substringBeforeLast('.').trim()
                                val nextDisplay = if (!hasMoonTitle && !meta.title.isNullOrBlank() && epubRow.displayTitle.equals(fileStem, ignoreCase = true)) meta.title else epubRow.displayTitle
                                val nextCover = if (epubRow.coverPath.isNullOrBlank() && !coverPath.isNullOrBlank()) coverPath else epubRow.coverPath
                                if (nextDisplay != epubRow.displayTitle || nextCover != epubRow.coverPath) {
                                    pendingEpubUpdates.add(epubRow.copy(displayTitle = nextDisplay, coverPath = nextCover))
                                }
                            }
                            shouldFlush = pendingMediaUpdates.size >= 8 || pendingEpubUpdates.size >= 8
                        }
                        if (epubRow != null && !meta.title.isNullOrBlank()) {
                            runCatching {
                                repository.claimPendingReaderDataForBook(
                                    epubUri = epubUri,
                                    fileName = epubRow.fileName,
                                    displayTitle = meta.title,
                                    mediaTitle = resolvedTitleForClaim
                                )
                            }
                        }
                        if (shouldFlush) {
                            flushBatches()
                        }
                    }.onFailure { err ->
                        NativeEpubParser.markNoCoverSentinel(appContext, epubUri, fp)
                        AppLogger.w("LocalBookCover", "Cover extract failed for $epubUri (marked checked): ${err.message}")
                    }
                    if (onEachDone != null) {
                        withContext(Dispatchers.Main.immediate) { onEachDone() }
                    }
                }
            }
            flushBatches()
        } finally {
            for ((_, uri) in uniqueTargets) {
                inFlightCoverUris.remove(uri)
            }
        }
    }
}
