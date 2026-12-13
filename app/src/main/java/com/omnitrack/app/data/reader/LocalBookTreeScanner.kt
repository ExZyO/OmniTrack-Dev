package com.omnitrack.app.data.reader

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.repository.MediaRepository
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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

    val DEFAULT_SUPPORTED_EXTENSIONS = setOf(
        "epub", "pdf", "txt", "md", "docx", "fb2", "mobi", "azw3", "cbz", "cbr", "html", "rtf"
    )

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
            val existingByLowerTitle = HashMap<String, MediaItemEntity>().apply {
                repository.getAllMediaOnce().forEach { item ->
                    putIfAbsent(item.title.trim().lowercase(), item)
                }
            }
            val existingEpubsByUri = repository.getAllLocalEpubsOnce().associateBy { it.uri }

            val groupedByTitle = selectedFiles.groupBy { it.mainFolderTitle }
            var createdEntries = 0
            var importedFiles = 0
            val total = selectedFiles.size
            val allEntitiesToUpsert = ArrayList<LocalEpubFileEntity>(total)
            val coversToExtract = ArrayList<Pair<Long, String>>()
            var lastProgressEmitMs = 0L

            for ((folderTitle, files) in groupedByTitle) {
                val isSingleDirectFile = files.size == 1 && files.first().subfolderGroup.isNullOrBlank()
                if (isSingleDirectFile) {
                    val file = files.first()
                    val existing = existingByLowerTitle[folderTitle.trim().lowercase()]
                    val mediaId: Long = if (existing != null) {
                        if (existing.localEpubUri.isNullOrBlank()) {
                            repository.updateMedia(
                                existing.copy(
                                    localEpubUri = file.uri,
                                    localEpubFolderId = existing.localEpubFolderId ?: rootFolderId
                                )
                            )
                        }
                        if (existing.coverUrl.isBlank() && existing.customCoverPath.isNullOrBlank() && file.extension == "epub") {
                            coversToExtract.add(existing.id to file.uri)
                        }
                        existing.id
                    } else {
                        val newItem = MediaItemEntity(
                            title = folderTitle,
                            mediaType = MediaType.BOOK,
                            status = TrackingStatus.PLAN_TO_TRACK,
                            coverUrl = "",
                            customCoverPath = null,
                            isCustomEntry = true,
                            localEpubUri = file.uri,
                            localEpubFolderId = rootFolderId,
                            platform = "Local Book"
                        )
                        createdEntries++
                        val insertedId = repository.insertMedia(newItem)
                        existingByLowerTitle[folderTitle.trim().lowercase()] = newItem.copy(id = insertedId)
                        if (file.extension == "epub") {
                            coversToExtract.add(insertedId to file.uri)
                        }
                        insertedId
                    }

                    importedFiles++
                    val now = System.currentTimeMillis()
                    if (now - lastProgressEmitMs >= 80L || importedFiles == total) {
                        lastProgressEmitMs = now
                        withContext(Dispatchers.Main.immediate) {
                            onProgress(importedFiles, total, file.fileName)
                        }
                    }
                    val existingRow = existingEpubsByUri[file.uri]
                    val cleanDisplay = file.fileName.substringBeforeLast('.').trim().ifBlank { file.fileName }
                    allEntitiesToUpsert.add(
                        (existingRow ?: LocalEpubFileEntity(
                            uri = file.uri,
                            folderId = rootFolderId,
                            mediaId = mediaId,
                            fileName = file.fileName,
                            displayTitle = cleanDisplay,
                            seriesTitle = folderTitle
                        )).copy(
                            folderId = rootFolderId,
                            mediaId = mediaId,
                            fileName = file.fileName,
                            displayTitle = existingRow?.displayTitle ?: cleanDisplay,
                            seriesTitle = folderTitle,
                            lastModifiedMs = file.lastModifiedMs,
                            fileSizeBytes = file.sizeBytes,
                            subfolderGroup = null,
                            readablePath = file.relativePath
                        )
                    )
                } else {
                    // Smart Hybrid 1B: Folder with multiple ebooks or subfolders -> LibraryGroup + nested child groups,
                    // with every individual ebook imported as its own MediaType.BOOK entry!
                    val parentGroupId = repository.createOrGetLibraryGroup(
                        name = folderTitle,
                        parentGroupId = null
                    )
                    val directMediaIds = ArrayList<Long>()
                    val childGroupMediaIds = LinkedHashMap<Long, MutableList<Long>>()

                    for (file in files) {
                        val cleanDisplay = file.fileName.substringBeforeLast('.').trim().ifBlank { file.fileName }
                        val existing = existingByLowerTitle[cleanDisplay.trim().lowercase()]
                        val mediaId: Long = if (existing != null) {
                            if (existing.localEpubUri.isNullOrBlank()) {
                                repository.updateMedia(
                                    existing.copy(
                                        localEpubUri = file.uri,
                                        localEpubFolderId = existing.localEpubFolderId ?: rootFolderId
                                    )
                                )
                            }
                            if (existing.coverUrl.isBlank() && existing.customCoverPath.isNullOrBlank() && file.extension == "epub") {
                                coversToExtract.add(existing.id to file.uri)
                            }
                            existing.id
                        } else {
                            val newItem = MediaItemEntity(
                                title = cleanDisplay,
                                mediaType = MediaType.BOOK,
                                status = TrackingStatus.PLAN_TO_TRACK,
                                coverUrl = "",
                                customCoverPath = null,
                                isCustomEntry = true,
                                localEpubUri = file.uri,
                                localEpubFolderId = rootFolderId,
                                platform = "Local Book"
                            )
                            createdEntries++
                            val insertedId = repository.insertMedia(newItem)
                            existingByLowerTitle[cleanDisplay.trim().lowercase()] = newItem.copy(id = insertedId)
                            if (file.extension == "epub") {
                                coversToExtract.add(insertedId to file.uri)
                            }
                            insertedId
                        }

                        val subPath = file.subfolderGroup?.trim().orEmpty()
                        if (subPath.isNotBlank()) {
                            var curParentId = parentGroupId
                            subPath.split('/').map { it.trim() }.filter { it.isNotBlank() }.forEach { seg ->
                                curParentId = repository.createOrGetLibraryGroup(
                                    name = seg,
                                    parentGroupId = curParentId
                                )
                            }
                            childGroupMediaIds.getOrPut(curParentId) { mutableListOf() }.add(mediaId)
                        } else {
                            directMediaIds.add(mediaId)
                        }

                        importedFiles++
                        val now = System.currentTimeMillis()
                        if (now - lastProgressEmitMs >= 80L || importedFiles == total) {
                            lastProgressEmitMs = now
                            withContext(Dispatchers.Main.immediate) {
                                onProgress(importedFiles, total, file.fileName)
                            }
                        }

                        val existingRow = existingEpubsByUri[file.uri]
                        allEntitiesToUpsert.add(
                            (existingRow ?: LocalEpubFileEntity(
                                uri = file.uri,
                                folderId = rootFolderId,
                                mediaId = mediaId,
                                fileName = file.fileName,
                                displayTitle = cleanDisplay,
                                seriesTitle = folderTitle
                            )).copy(
                                folderId = rootFolderId,
                                mediaId = mediaId,
                                fileName = file.fileName,
                                displayTitle = existingRow?.displayTitle ?: cleanDisplay,
                                seriesTitle = folderTitle,
                                lastModifiedMs = file.lastModifiedMs,
                                fileSizeBytes = file.sizeBytes,
                                subfolderGroup = file.subfolderGroup,
                                readablePath = file.relativePath
                            )
                        )
                    }

                    if (directMediaIds.isNotEmpty()) {
                        repository.assignMediaIdsToLibraryGroup(parentGroupId, directMediaIds)
                    }
                    childGroupMediaIds.forEach { (childGid, mIds) ->
                        repository.assignMediaIdsToLibraryGroup(childGid, mIds)
                    }
                }
            }

            // Single batched DB upsert instead of N separate writes
            if (allEntitiesToUpsert.isNotEmpty()) {
                allEntitiesToUpsert.chunked(250).forEach { chunk ->
                    repository.upsertLocalEpubs(chunk)
                }
                // Auto-attach any pending imported bookmarks, highlights, sessions, or positions by filename
                allEntitiesToUpsert.forEach { entity ->
                    runCatching {
                        repository.claimPendingReaderDataForBook(entity.uri, entity.fileName)
                    }
                }
            }

            // Quietly extract covers in the background after returning so import finishes in <1s
            if (coversToExtract.isNotEmpty()) {
                extractCoversInBackground(context.applicationContext, coversToExtract, repository)
            }

            createdEntries to importedFiles
        } finally {
            isBusy = false
        }
    }

    private fun extractCoversInBackground(
        appContext: Context,
        targets: List<Pair<Long, String>>,
        repository: MediaRepository
    ) {
        backgroundCoverScope.launch {
            val sem = Semaphore(6)
            val batchLock = Any()
            val pendingMediaUpdates = ArrayList<MediaItemEntity>(16)
            val pendingEpubUpdates = ArrayList<LocalEpubFileEntity>(16)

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
                }
                if (epubChunk.isNotEmpty()) {
                    runCatching { repository.upsertLocalEpubs(epubChunk) }
                }
            }

            targets.map { (mediaId, epubUri) ->
                async {
                    sem.withPermit {
                        runCatching {
                            val coverPath = NativeEpubParser.extractCoverOnlyFast(appContext, epubUri)
                            if (!coverPath.isNullOrBlank()) {
                                com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(coverPath)
                                val current = repository.getMediaByIdOnce(mediaId)
                                val epubRow = repository.getLocalEpubByUri(epubUri)
                                var shouldFlush = false
                                synchronized(batchLock) {
                                    if (current != null && current.coverUrl.isBlank() && current.customCoverPath.isNullOrBlank()) {
                                        pendingMediaUpdates.add(
                                            current.copy(
                                                coverUrl = coverPath,
                                                customCoverPath = coverPath
                                            )
                                        )
                                    }
                                    if (epubRow != null && epubRow.coverPath.isNullOrBlank()) {
                                        pendingEpubUpdates.add(epubRow.copy(coverPath = coverPath))
                                    }
                                    shouldFlush = pendingMediaUpdates.size >= 16 || pendingEpubUpdates.size >= 16
                                }
                                if (shouldFlush) {
                                    flushBatches()
                                }
                            }
                        }
                    }
                }
            }.awaitAll()
            flushBatches()
        }
    }
}
