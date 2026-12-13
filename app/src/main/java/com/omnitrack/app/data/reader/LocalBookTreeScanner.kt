package com.omnitrack.app.data.reader

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.repository.MediaRepository
import java.util.LinkedHashMap
import kotlinx.coroutines.Dispatchers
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

    val SUPPORTED_BOOK_EXTENSIONS: Set<String> = setOf(
        "epub", "pdf", "txt", "md", "docx", "fb2", "mobi", "azw3", "html", "rtf", "cbz", "cbr"
    )

    suspend fun scanRootFolderTree(
        context: Context,
        rootTreeUri: Uri,
        supportedExtensions: Set<String> = SUPPORTED_BOOK_EXTENSIONS
    ): List<ScannedBookFolder> = withContext(Dispatchers.IO) {
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(rootTreeUri) }.getOrNull()
            ?: return@withContext emptyList()
        val filesByFolder = LinkedHashMap<String, MutableList<ScannedBookFile>>()

        fun walk(parentDocId: String, depth: Int, mainFolderName: String?, subSegments: List<String>) {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootTreeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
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
                            if (depth == 0) {
                                walk(docId, 1, name, emptyList())
                            } else if (depth < 6) {
                                walk(docId, depth + 1, mainFolderName ?: name, subSegments + name)
                            }
                        } else {
                            val ext = name.substringAfterLast('.', "").lowercase()
                            if (ext !in supportedExtensions) continue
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
                            filesByFolder.getOrPut(resolvedTitle) { mutableListOf() }.add(scanned)
                        }
                    }
                }
            }
        }

        walk(rootDocId, 0, null, emptyList())

        filesByFolder.entries.map { (title, files) ->
            val sortedFiles = files.sortedWith(
                compareBy<ScannedBookFile> { it.subfolderGroup ?: "" }
                    .thenBy { it.fileName.lowercase() }
            )
            ScannedBookFolder(
                title = title,
                relativePath = "/$title",
                latestModifiedMs = sortedFiles.maxOfOrNull { it.lastModifiedMs } ?: 0L,
                files = sortedFiles
            )
        }.sortedBy { it.title.lowercase() }
    }

    suspend fun importSelectedBooks(
        context: Context,
        rootFolderId: String,
        selectedFiles: List<ScannedBookFile>,
        repository: MediaRepository,
        onProgress: (Int, Int, String) -> Unit = { _, _, _ -> }
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        if (selectedFiles.isEmpty()) return@withContext (0 to 0)

        val existingLibrary = repository.getAllMediaOnce()
        val groupedByTitle = selectedFiles.groupBy { it.mainFolderTitle }
        var createdEntries = 0
        var importedFiles = 0
        val total = selectedFiles.size

        for ((folderTitle, files) in groupedByTitle) {
            val existing = existingLibrary.firstOrNull {
                it.title.equals(folderTitle, ignoreCase = true)
            }
            val firstEpub = files.firstOrNull { it.extension == "epub" } ?: files.first()
            val mediaId: Long = if (existing != null) {
                if (existing.localEpubUri.isNullOrBlank()) {
                    repository.updateMedia(
                        existing.copy(
                            localEpubUri = firstEpub.uri,
                            localEpubFolderId = existing.localEpubFolderId ?: rootFolderId
                        )
                    )
                }
                existing.id
            } else {
                val quickCover = if (firstEpub.extension == "epub") {
                    NativeEpubParser.extractQuickCoverAndWordCount(context, firstEpub.uri).coverPath
                } else null
                val newItem = MediaItemEntity(
                    title = folderTitle,
                    mediaType = MediaType.BOOK,
                    status = TrackingStatus.PLAN_TO_TRACK,
                    coverUrl = quickCover.orEmpty(),
                    customCoverPath = quickCover,
                    isCustomEntry = true,
                    localEpubUri = firstEpub.uri,
                    localEpubFolderId = rootFolderId,
                    platform = "Local Book"
                )
                createdEntries++
                repository.insertMedia(newItem)
            }

            val entitiesToUpsert = ArrayList<LocalEpubFileEntity>(files.size)
            files.forEach { file ->
                importedFiles++
                onProgress(importedFiles, total, file.fileName)
                val existingRow = repository.getLocalEpubByUri(file.uri)
                val quickInfo = if (file.extension == "epub" && (existingRow?.wordCount == null || existingRow.coverPath == null)) {
                    NativeEpubParser.extractQuickCoverAndWordCount(context, file.uri)
                } else {
                    QuickEpubInfo(existingRow?.coverPath, existingRow?.wordCount, existingRow?.chapterCount)
                }
                val cleanDisplay = file.fileName.substringBeforeLast('.').trim().ifBlank { file.fileName }
                entitiesToUpsert.add(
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
                        coverPath = quickInfo.coverPath ?: existingRow?.coverPath,
                        lastModifiedMs = file.lastModifiedMs,
                        fileSizeBytes = file.sizeBytes,
                        chapterCount = quickInfo.chapterCount ?: existingRow?.chapterCount,
                        subfolderGroup = file.subfolderGroup,
                        wordCount = quickInfo.wordCount ?: existingRow?.wordCount,
                        readablePath = file.relativePath
                    )
                )
            }
            repository.upsertLocalEpubs(entitiesToUpsert)
        }

        createdEntries to importedFiles
    }
}
