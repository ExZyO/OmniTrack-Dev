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

    private val NATURAL_NUM_REGEX = Regex("""(\d+|\D+)""")

    private fun naturalSortKey(input: String): String {
        val lower = input.lowercase()
        return NATURAL_NUM_REGEX.findAll(lower).joinToString("") { m ->
            val tok = m.value
            if (tok.isNotEmpty() && tok[0].isDigit()) tok.padStart(10, '0') else tok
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
            fun resolveMoonRenamedTitle(fileName: String): String? {
                if (moonTitlesByKey.isEmpty()) return null
                val exact = ReaderBackupLineParsers.normalizeFileNameKey(fileName)
                val stem = ReaderBackupLineParsers.normalizeAlphanumericStem(fileName)
                return moonTitlesByKey[exact] ?: moonTitlesByKey[stem]
            }

            val allExistingMedia = repository.getAllMediaOnce()
            val existingById = allExistingMedia.associateBy { it.id }
            val existingEpubsByUri = repository.getAllLocalEpubsOnce().associateBy { it.uri }
            // Load restored backup relink manifest so picking a Books folder after restoring an
            // .omnibk backup re-attaches restored entries without duplicates or lost positions.
            val pendingRelinks = PendingEpubRelinkStore.loadEntries(context)
            val mediaIdsWithExistingEpub = existingEpubsByUri.values.mapNotNullTo(HashSet()) { it.mediaId }
            val relinkByPath = HashMap<String, PendingEpubRelinkEntry>()
            val relinkByFileName = HashMap<String, PendingEpubRelinkEntry>()
            val relinkByStem = HashMap<String, PendingEpubRelinkEntry>()
            val relinkFileNameCounts = HashMap<String, Int>()
            val relinkStemCounts = HashMap<String, Int>()
            for (entry in pendingRelinks) {
                if (existingById[entry.mediaId] == null) continue
                entry.readablePath?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { relinkByPath.putIfAbsent(it, entry) }
                val fnLower = entry.fileName.trim().lowercase()
                if (fnLower.isNotBlank()) {
                    relinkFileNameCounts[fnLower] = (relinkFileNameCounts[fnLower] ?: 0) + 1
                    relinkByFileName.putIfAbsent(fnLower, entry)
                }
                val stem = ReaderBackupLineParsers.normalizeAlphanumericStem(entry.fileName)
                if (stem.isNotBlank()) {
                    relinkStemCounts[stem] = (relinkStemCounts[stem] ?: 0) + 1
                    relinkByStem.putIfAbsent(stem, entry)
                }
            }
            val selectedFileNameCounts = HashMap<String, Int>()
            val selectedStemCounts = HashMap<String, Int>()
            for (f in selectedFiles) {
                val fnLower = f.fileName.trim().lowercase()
                if (fnLower.isNotBlank()) selectedFileNameCounts[fnLower] = (selectedFileNameCounts[fnLower] ?: 0) + 1
                val stem = ReaderBackupLineParsers.normalizeAlphanumericStem(f.fileName)
                if (stem.isNotBlank()) selectedStemCounts[stem] = (selectedStemCounts[stem] ?: 0) + 1
            }
            val claimedRelinkMediaIds = HashSet<Long>()
            val claimedRelinkFileNamesLower = HashSet<String>()
            fun findPendingRelink(file: ScannedBookFile): PendingEpubRelinkEntry? {
                if (pendingRelinks.isEmpty()) return null
                val pathKey = file.relativePath.trim().lowercase()
                val fnKey = file.fileName.trim().lowercase()
                val stemKey = ReaderBackupLineParsers.normalizeAlphanumericStem(file.fileName)
                val hit = relinkByPath[pathKey]
                    ?: relinkByFileName[fnKey]?.takeIf { relinkFileNameCounts[fnKey] == 1 && selectedFileNameCounts[fnKey] == 1 }
                    ?: relinkByStem[stemKey]?.takeIf { relinkStemCounts[stemKey] == 1 && selectedStemCounts[stemKey] == 1 }
                return hit?.takeIf {
                    it.mediaId !in claimedRelinkMediaIds && it.mediaId !in mediaIdsWithExistingEpub
                }
            }
            fun applyRelinkToEntity(entity: LocalEpubFileEntity, relink: PendingEpubRelinkEntry?): LocalEpubFileEntity {
                if (relink == null) return entity
                claimedRelinkMediaIds.add(relink.mediaId)
                claimedRelinkFileNamesLower.add(relink.fileName.lowercase())
                return entity.copy(
                    readerChapterIndex = if (entity.readerProgressPercent <= 0.1f && entity.readerChapterIndex == 0) relink.readerChapterIndex else entity.readerChapterIndex,
                    readerBlockIndex = if (entity.readerProgressPercent <= 0.1f && entity.readerBlockIndex == 0) relink.readerBlockIndex else entity.readerBlockIndex,
                    readerScrollOffsetPx = if (entity.readerProgressPercent <= 0.1f && entity.readerScrollOffsetPx == 0) relink.readerScrollOffsetPx else entity.readerScrollOffsetPx,
                    readerProgressPercent = maxOf(entity.readerProgressPercent, relink.readerProgressPercent),
                    readerLastOpenedMs = maxOf(entity.readerLastOpenedMs, relink.readerLastOpenedMs),
                    readerLocatorJson = entity.readerLocatorJson ?: relink.readerLocatorJson,
                    progressMode = relink.progressMode,
                    chapterOffset = relink.chapterOffset,
                    manualProgressLocked = relink.manualProgressLocked,
                    readerEngineOverride = entity.readerEngineOverride ?: relink.readerEngineOverride,
                    isPinned = entity.isPinned || relink.isPinned,
                    moonProgressPercent = entity.moonProgressPercent ?: relink.moonProgressPercent,
                    moonChapterIndex = entity.moonChapterIndex ?: relink.moonChapterIndex,
                    moonLastReadMs = entity.moonLastReadMs ?: relink.moonLastReadMs
                )
            }
            val existingByExactPath = HashMap<String, MediaItemEntity>().apply {
                existingEpubsByUri.values.forEach { epub ->
                    val media = existingById[epub.mediaId] ?: return@forEach
                    val pathKey = epub.readablePath?.trim()?.lowercase().orEmpty()
                    if (pathKey.isNotBlank()) {
                        putIfAbsent(pathKey, media)
                    }
                    val seriesKey = epub.seriesTitle?.trim()?.lowercase().orEmpty()
                    val subKey = epub.subfolderGroup?.trim()?.lowercase().orEmpty()
                    val fileKey = epub.fileName.trim().lowercase()
                    if (seriesKey.isNotBlank() && fileKey.isNotBlank()) {
                        putIfAbsent("$seriesKey|$subKey|$fileKey", media)
                    }
                }
            }
            // Track which mediaIds already own an EPUB in this import pass so two distinct files
            // (e.g. main folder + subfolder + fanfic subfolder) NEVER auto-merge onto one entry.
            val claimedMediaIds = HashSet<Long>()

            val existingTopGroupsByLowerName = repository.getAllLibraryGroupsOnce()
                .filter { it.parentGroupId == null }
                .associateBy { it.name.trim().lowercase() }
            val groupedByTitle = selectedFiles.groupBy { it.mainFolderTitle }
            var createdEntries = 0
            var importedFiles = 0
            val total = selectedFiles.size
            val allEntitiesToUpsert = ArrayList<LocalEpubFileEntity>(total)
            val coversToExtract = ArrayList<Pair<Long, String>>()
            var lastProgressEmitMs = 0L

            for ((folderTitle, rawFiles) in groupedByTitle) {
                val files = rawFiles.sortedWith(
                    compareBy<ScannedBookFile> { naturalSortKey(it.subfolderGroup.orEmpty()) }
                        .thenBy { naturalSortKey(it.fileName) }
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
                    val file = files.first()
                    val fileStemTitle = file.fileName.substringBeforeLast('.').trim().ifBlank { file.fileName }
                    val moonRenamedTitle = resolveMoonRenamedTitle(file.fileName)
                    val cleanDisplay = moonRenamedTitle ?: fileStemTitle
                    val volToken = com.omnitrack.app.data.localbooks.LocalEpubScanner.extractVolumeToken(fileStemTitle)
                    val exactPathKey = file.relativePath.trim().lowercase()
                    val strictFileKey = "${folderTitle.trim().lowercase()}||${file.fileName.trim().lowercase()}"
                    val existingByUri = existingEpubsByUri[file.uri]
                    val relink = if (existingByUri == null) findPendingRelink(file) else null
                    val candidateExisting = existingByUri?.mediaId?.let { existingById[it] }
                        ?: relink?.mediaId?.let { existingById[it] }
                        ?: existingByExactPath[exactPathKey]
                        ?: existingByExactPath[strictFileKey]
                    // Preserve manual volume links (isPinned / manualSortOrder != null); otherwise enforce 1 EPUB = 1 entry.
                    val isManuallyLinked = existingByUri != null && (existingByUri.isPinned || existingByUri.manualSortOrder != null)
                    val existing = candidateExisting?.takeIf { isManuallyLinked || it.id !in claimedMediaIds }
                    val mediaId: Long = if (existing != null) {
                        claimedMediaIds.add(existing.id)
                        val updatedTitle = if (moonRenamedTitle != null && existing.isCustomEntry && existing.title != moonRenamedTitle) {
                            moonRenamedTitle
                        } else existing.title
                        if (existing.localEpubUri.isNullOrBlank() || updatedTitle != existing.title) {
                            repository.updateMedia(
                                existing.copy(
                                    title = updatedTitle,
                                    localEpubUri = existing.localEpubUri ?: file.uri,
                                    localEpubFolderId = existing.localEpubFolderId ?: rootFolderId
                                )
                            )
                        }
                        if (file.extension == "epub") {
                            coversToExtract.add(existing.id to file.uri)
                        }
                        existing.id
                    } else {
                        val newItem = MediaItemEntity(
                            title = moonRenamedTitle ?: folderTitle,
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
                        claimedMediaIds.add(insertedId)
                        val saved = newItem.copy(id = insertedId)
                        if (exactPathKey.isNotBlank()) existingByExactPath[exactPathKey] = saved
                        existingByExactPath[strictFileKey] = saved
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
                    allEntitiesToUpsert.add(
                        applyRelinkToEntity(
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
                                volumeNumber = existingRow?.volumeNumber ?: volToken?.volumeNumber,
                                volumeLabel = existingRow?.volumeLabel ?: volToken?.label,
                                volumeSortKey = existingRow?.volumeSortKey ?: volToken?.sortKey,
                                lastModifiedMs = file.lastModifiedMs,
                                fileSizeBytes = file.sizeBytes,
                                subfolderGroup = null,
                                readablePath = file.relativePath
                            ),
                            relink
                        )
                    )
                } else {
                    // Smart Hybrid 1B: Folder with multiple ebooks or subfolders -> LibraryGroup + nested child groups,
                    // with every individual ebook imported as its own MediaType.BOOK entry scoped to its folder!
                    val parentGroupId = repository.createOrGetLibraryGroup(
                        name = folderTitle,
                        parentGroupId = null
                    )
                    val directMediaIds = ArrayList<Long>()
                    val childGroupMediaIds = LinkedHashMap<Long, MutableList<Long>>()

                    for (file in files) {
                        val fileStemTitle = file.fileName.substringBeforeLast('.').trim().ifBlank { file.fileName }
                        val moonRenamedTitle = resolveMoonRenamedTitle(file.fileName)
                        val cleanDisplay = moonRenamedTitle ?: fileStemTitle
                        val volToken = com.omnitrack.app.data.localbooks.LocalEpubScanner.extractVolumeToken(fileStemTitle)
                        val exactPathKey = file.relativePath.trim().lowercase()
                        val subKey = file.subfolderGroup?.trim()?.lowercase().orEmpty()
                        val strictFileKey = "${folderTitle.trim().lowercase()}|$subKey|${file.fileName.trim().lowercase()}"
                        val existingByUri = existingEpubsByUri[file.uri]
                        val relink = if (existingByUri == null) findPendingRelink(file) else null
                        // STRICT 1-EPUB-per-entry: match only by exact URI, restored relink manifest, or exact folder+subfolder+filename path.
                        // Never auto-merge separate EPUBs across main folder, subfolders, or fanfiction subfolders.
                        val candidateExisting = existingByUri?.mediaId?.let { existingById[it] }
                            ?: relink?.mediaId?.let { existingById[it] }
                            ?: existingByExactPath[exactPathKey]
                            ?: existingByExactPath[strictFileKey]
                        val isManuallyLinked = existingByUri != null && (existingByUri.isPinned || existingByUri.manualSortOrder != null)
                        val existing = candidateExisting?.takeIf { isManuallyLinked || it.id !in claimedMediaIds }
                        val mediaId: Long = if (existing != null) {
                            claimedMediaIds.add(existing.id)
                            if (existing.localEpubUri.isNullOrBlank()) {
                                repository.updateMedia(
                                    existing.copy(
                                        localEpubUri = file.uri,
                                        localEpubFolderId = existing.localEpubFolderId ?: rootFolderId
                                    )
                                )
                            }
                            if (file.extension == "epub") {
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
                            claimedMediaIds.add(insertedId)
                            val saved = newItem.copy(id = insertedId)
                            if (exactPathKey.isNotBlank()) existingByExactPath[exactPathKey] = saved
                            existingByExactPath[strictFileKey] = saved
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
                            applyRelinkToEntity(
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
                                    volumeNumber = existingRow?.volumeNumber ?: volToken?.volumeNumber,
                                    volumeLabel = existingRow?.volumeLabel ?: volToken?.label,
                                    volumeSortKey = existingRow?.volumeSortKey ?: volToken?.sortKey,
                                    lastModifiedMs = file.lastModifiedMs,
                                    fileSizeBytes = file.sizeBytes,
                                    subfolderGroup = file.subfolderGroup,
                                    readablePath = file.relativePath
                                ),
                                relink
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
                if (claimedRelinkMediaIds.isNotEmpty()) {
                    PendingEpubRelinkStore.removeClaimed(
                        context = context,
                        claimedMediaIds = claimedRelinkMediaIds,
                        claimedFileNamesLower = claimedRelinkFileNamesLower
                    )
                }
                // Apply Moon+ group member ordering if present in preferences
                if (moonGroupOrder.isNotEmpty() && prefManager != null) {
                    val allGroups = repository.getAllLibraryGroupsOnce()
                    val allMemberships = repository.getAllLibraryGroupMemberships().first()
                    val epubsByMedia = allEntitiesToUpsert.groupBy { it.mediaId }
                    for (grp in allGroups) {
                        val orderKeys = moonGroupOrder[grp.name]
                            ?: moonGroupOrder.entries.firstOrNull { it.key.equals(grp.name, ignoreCase = true) }?.value
                            ?: continue
                        val memberIds = allMemberships
                            .filter { it.groupId == grp.id }.map { it.mediaId }.distinct()
                        if (memberIds.size <= 1) continue
                        val indexByKey = orderKeys.withIndex().associate { (i, k) -> k to i }
                        val sortedIds = memberIds.sortedBy { mId ->
                            val keys = epubsByMedia[mId].orEmpty().flatMap { e ->
                                listOf(
                                    com.omnitrack.app.data.localbooks.MoonReaderSyncParser.normalizeMoonBookKey(e.fileName),
                                    com.omnitrack.app.data.localbooks.MoonReaderSyncParser.normalizeMoonBookKey(e.displayTitle)
                                )
                            }
                            keys.mapNotNull { indexByKey[it] }.minOrNull() ?: Int.MAX_VALUE
                        }
                        if (sortedIds != memberIds) {
                            runCatching {
                                repository.reorderLibraryGroupMembers(grp.id, sortedIds)
                                prefManager.updatePerGroupSettings(grp.id) { cur ->
                                    cur.copy(sortOption = "CUSTOM_ORDER", sortAscending = true)
                                }
                            }
                        }
                    }
                }
                // Batched pending reader-data claim (loads pending URIs & positions ONCE instead of N*4 SQLite queries!)
                val claimTargets = allEntitiesToUpsert.map { entity ->
                    MediaRepository.PendingClaimBookTarget(
                        epubUri = entity.uri,
                        fileName = entity.fileName,
                        displayTitle = entity.displayTitle,
                        // Series title is not a book identity: every volume would match
                        // the same pending key. Only filename/display/media titles claim.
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

            // Extract covers inline for the first 24 books so Library shows real covers right away,
            // and finish any remaining books in the background with frequent Room flushes.
            if (coversToExtract.isNotEmpty()) {
                val appCtx = context.applicationContext
                val inlineTargets = coversToExtract.take(24)
                val remainingTargets = coversToExtract.drop(24)
                val doneCount = AtomicInteger(0)
                val inlineTotal = inlineTargets.size
                extractCoversBatch(
                    appContext = appCtx,
                    targets = inlineTargets,
                    repository = repository,
                    onEachDone = {
                        val done = doneCount.incrementAndGet()
                        val frac = (done.toFloat() / inlineTotal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                        onProgress(done, inlineTotal, "Extracting covers $done / $inlineTotal")
                    }
                )
                if (remainingTargets.isNotEmpty()) {
                    extractCoversInBackground(appCtx, remainingTargets, repository)
                }
            }

            createdEntries to importedFiles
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
