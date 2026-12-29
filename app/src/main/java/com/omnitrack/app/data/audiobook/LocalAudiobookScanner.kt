package com.omnitrack.app.data.audiobook

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

data class AudiobookScanSummary(
    val totalFound: Int,
    val autoLinkedCount: Int,
    val standaloneCount: Int
)

/**
 * Scans user-picked audiobook folders (and sibling EPUB folders) for `.m4b`, `.m4a`, `.mp3`,
 * `.opus`, `.ogg`, and `.flac` files, auto-linking matches to existing Library books & EPUBs
 * while supporting multi-file audiobook folders and standalone audiobooks cleanly.
 */
object LocalAudiobookScanner {

    private val AUDIO_EXTS = setOf("m4b", "m4a", "mp3", "opus", "ogg", "flac", "aac", "wav")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private data class AudioDoc(
        val uri: Uri,
        val displayName: String,
        val folderName: String,
        val folderDocId: String,
        val lastModifiedMs: Long,
        val sizeBytes: Long
    )

    suspend fun importSingleAudiobookFile(
        context: Context,
        uri: Uri,
        repository: MediaRepository,
        mediaId: Long? = null,
        epubUri: String? = null,
        replaceExistingLinks: Boolean = false
    ): LocalAudiobookEntity? = withContext(Dispatchers.IO) {
        val fileName = queryDisplayName(context, uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "audiobook.m4b"
        val parsed = AudiobookChapterParser.parseSingleAudioFile(context, uri, fileName)
        val existing = repository.getAudiobookByUri(uri.toString())
        val entity = (existing ?: LocalAudiobookEntity(
            uri = uri.toString(),
            fileName = fileName,
            displayTitle = parsed.title
        )).copy(
            mediaId = mediaId ?: existing?.mediaId,
            epubUri = epubUri ?: existing?.epubUri,
            fileName = fileName,
            displayTitle = parsed.title,
            author = parsed.author ?: existing?.author,
            coverPath = parsed.coverPath ?: existing?.coverPath,
            chaptersJson = json.encodeToString(ListSerializer(AudiobookChapter.serializer()), parsed.chapters),
            durationMs = parsed.durationMs
        )
        if (replaceExistingLinks) {
            repository.unlinkOtherAudiobooksForTarget(
                mediaId = entity.mediaId,
                epubUri = entity.epubUri,
                keepUri = entity.uri
            )
        }
        repository.upsertAudiobook(entity)
        entity
    }

    suspend fun scanFolder(
        context: Context,
        folder: AudiobookFolderConfig,
        repository: MediaRepository,
        dismissedAutoLinkUris: Set<String> = emptySet(),
        onProgress: (String) -> Unit = {}
    ): AudiobookScanSummary = withContext(Dispatchers.IO) {
        if (!com.omnitrack.app.data.localbooks.LocalEpubScanner.hasFolderReadPermission(context, folder.treeUri)) {
            throw SecurityException("Folder access needed (from backup or another device) — pick your Audiobooks folder again")
        }
        val treeUri = Uri.parse(folder.treeUri)
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return@withContext AudiobookScanSummary(0, 0, 0)

        onProgress("Scanning ${folder.displayName} for audiobooks...")
        val discovered = mutableListOf<AudioDoc>()
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add(rootDocId to folder.displayName)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE
        )

        var queryError = false
        while (queue.isNotEmpty()) {
            val (dirId, dirName) = queue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId)
            val ok = runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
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
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (!name.startsWith(".")) queue.add(docId to name)
                        } else {
                            val ext = name.substringAfterLast('.', "").lowercase()
                            if (ext in AUDIO_EXTS) {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                discovered.add(AudioDoc(docUri, name, dirName, dirId, mod, size))
                            }
                        }
                    }
                }
            }.isSuccess
            if (!ok) queryError = true
        }

        val allExisting = repository.getAllAudiobooksOnce()
        val existingByUri = allExisting.associateBy { it.uri }

        if (discovered.isEmpty()) {
            if (!queryError) {
                allExisting.filter { it.folderId == folder.id }.forEach { stale ->
                    repository.deleteAudiobookByUri(stale.uri)
                }
            }
            return@withContext AudiobookScanSummary(0, 0, 0)
        }

        val allMedia = repository.getAllMediaOnce()
        val allEpubs = repository.getAllLocalEpubsOnce()

        // Treat single .m4b/.m4a files as standalone books; group multi-file .mp3/.opus/.ogg folders into one chaptered book.
        val singleFiles = mutableListOf<AudioDoc>()
        val groupedByDir = LinkedHashMap<String, MutableList<AudioDoc>>()
        for (doc in discovered) {
            val ext = doc.displayName.substringAfterLast('.', "").lowercase()
            if (ext == "m4b" || ext == "m4a" || doc.folderDocId == rootDocId) {
                singleFiles += doc
            } else {
                groupedByDir.getOrPut(doc.folderDocId) { mutableListOf() }.add(doc)
            }
        }

        val resultEntities = mutableListOf<LocalAudiobookEntity>()
        var linkedCount = 0

        singleFiles.forEachIndexed { idx, doc ->
            onProgress("Reading audiobook ${idx + 1} / ${singleFiles.size + groupedByDir.size}...")
            val uriStr = doc.uri.toString()
            val cached = existingByUri[uriStr]
            val parsed = if (cached != null && cached.lastModifiedMs == doc.lastModifiedMs && cached.fileSizeBytes == doc.sizeBytes && !cached.chaptersJson.isNullOrBlank()) {
                null
            } else {
                AudiobookChapterParser.parseSingleAudioFile(context, doc.uri, doc.displayName)
            }
            val title = parsed?.title ?: cached?.displayTitle ?: doc.displayName.substringBeforeLast('.')
            val skipAutoLink = uriStr in dismissedAutoLinkUris
            val match = if (skipAutoLink) (null to null) else findBestLibraryMatch(title, doc.displayName, doc.folderName, allMedia, allEpubs)
            val resolvedMediaId = cached?.mediaId ?: match.first
            val resolvedEpubUri = cached?.epubUri ?: match.second
            if (resolvedMediaId != null || resolvedEpubUri != null) linkedCount++

            resultEntities += (cached ?: LocalAudiobookEntity(
                uri = uriStr,
                folderId = folder.id,
                fileName = doc.displayName,
                displayTitle = title
            )).copy(
                folderId = folder.id,
                mediaId = resolvedMediaId,
                epubUri = resolvedEpubUri,
                displayTitle = title,
                author = parsed?.author ?: cached?.author,
                coverPath = parsed?.coverPath ?: cached?.coverPath,
                chaptersJson = parsed?.let { json.encodeToString(ListSerializer(AudiobookChapter.serializer()), it.chapters) } ?: cached?.chaptersJson,
                durationMs = parsed?.durationMs ?: cached?.durationMs ?: 0L,
                fileSizeBytes = doc.sizeBytes,
                lastModifiedMs = doc.lastModifiedMs
            )
        }

        groupedByDir.values.forEachIndexed { idx, docs ->
            if (docs.isEmpty()) return@forEachIndexed
            onProgress("Indexing folder audiobook ${singleFiles.size + idx + 1} / ${singleFiles.size + groupedByDir.size}...")
            val sorted = docs.sortedWith(compareBy { naturalSortKey(it.displayName) })
            val firstDoc = sorted.first()
            val keyUri = "folder://${firstDoc.folderDocId}"
            val cached = existingByUri[keyUri]
            val chapters = mutableListOf<AudiobookChapter>()
            var runningMs = 0L
            sorted.forEachIndexed { tIdx, track ->
                val dur = readAudioDurationFast(context, track.uri)
                val chTitle = track.displayName.substringBeforeLast('.').replace('_', ' ').trim()
                chapters += AudiobookChapter(tIdx, chTitle.ifBlank { "Track ${tIdx + 1}" }, runningMs, runningMs + dur, tIdx)
                runningMs += dur
            }
            val title = firstDoc.folderName.trim().ifBlank { firstDoc.displayName.substringBeforeLast('.') }
            val skipAutoLink = keyUri in dismissedAutoLinkUris
            val match = if (skipAutoLink) (null to null) else findBestLibraryMatch(title, firstDoc.displayName, firstDoc.folderName, allMedia, allEpubs)
            val resolvedMediaId = cached?.mediaId ?: match.first
            val resolvedEpubUri = cached?.epubUri ?: match.second
            if (resolvedMediaId != null || resolvedEpubUri != null) linkedCount++

            resultEntities += (cached ?: LocalAudiobookEntity(
                uri = keyUri,
                folderId = folder.id,
                fileName = title,
                displayTitle = title
            )).copy(
                folderId = folder.id,
                mediaId = resolvedMediaId,
                epubUri = resolvedEpubUri,
                displayTitle = title,
                isMultiFileFolder = true,
                trackUrisJson = json.encodeToString(ListSerializer(String.serializer()), sorted.map { it.uri.toString() }),
                chaptersJson = json.encodeToString(ListSerializer(AudiobookChapter.serializer()), chapters),
                durationMs = runningMs,
                fileSizeBytes = sorted.sumOf { it.sizeBytes },
                lastModifiedMs = sorted.maxOfOrNull { it.lastModifiedMs } ?: 0L
            )
        }

        if (resultEntities.isNotEmpty()) {
            repository.upsertAudiobooks(resultEntities)
        }
        // Prune audiobooks from this folder that were deleted or renamed on disk
        if (!queryError) {
            val activeUris = resultEntities.mapTo(HashSet()) { it.uri }
            allExisting
                .filter { it.folderId == folder.id && it.uri !in activeUris }
                .forEach { stale -> repository.deleteAudiobookByUri(stale.uri) }
        }
        AppLogger.i("AudiobookScan", "Scanned ${folder.displayName}: total=${resultEntities.size} linked=$linkedCount")
        AudiobookScanSummary(
            totalFound = resultEntities.size,
            autoLinkedCount = linkedCount,
            standaloneCount = (resultEntities.size - linkedCount).coerceAtLeast(0)
        )
    }

    private fun findBestLibraryMatch(
        title: String,
        fileName: String,
        folderName: String,
        allMedia: List<MediaItemEntity>,
        allEpubs: List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>
    ): Pair<Long?, String?> {
        val candidates = listOf(
            normalizeKey(title),
            normalizeKey(fileName.substringBeforeLast('.')),
            normalizeKey(folderName)
        ).filter { it.length >= 3 }.distinct()
        if (candidates.isEmpty()) return null to null

        fun digitsSignature(k: String): String =
            Regex("\\d+").findAll(k).joinToString(",") { it.value.trimStart('0').ifEmpty { "0" } }

        fun isStrongContainment(a: String, b: String): Boolean {
            if (a == b) return true
            val shorter = if (a.length <= b.length) a else b
            val longer = if (a.length > b.length) a else b
            if (shorter.length < 6) return false
            if (!longer.contains(shorter)) return false
            val ratio = shorter.length.toFloat() / longer.length.toFloat()
            if (ratio < 0.72f) return false
            val dA = digitsSignature(a)
            val dB = digitsSignature(b)
            if ((dA.isNotEmpty() || dB.isNotEmpty()) && dA != dB) return false
            return true
        }

        // Pass 1: exact normalized match against local EPUBs, then library books
        for (ep in allEpubs) {
            val epKeys = listOf(normalizeKey(ep.displayTitle), normalizeKey(ep.fileName.substringBeforeLast('.')))
            if (candidates.any { c -> epKeys.any { it.isNotBlank() && it == c } }) {
                return ep.mediaId to ep.uri
            }
        }
        val bookMedia = allMedia.filter {
            it.mediaType == MediaType.BOOK || it.mediaType == MediaType.NOVEL || it.mediaType == MediaType.FANFICTION
        }
        for (m in bookMedia) {
            val mKey = normalizeKey(m.title)
            if (mKey.length >= 3 && candidates.any { c -> mKey == c }) {
                return m.id to m.localEpubUri
            }
        }

        // Pass 2: high-confidence similarity match (guards against short/sequel collisions like Dune vs Dune Messiah)
        for (ep in allEpubs) {
            val epKeys = listOf(normalizeKey(ep.displayTitle), normalizeKey(ep.fileName.substringBeforeLast('.')))
            if (candidates.any { c -> epKeys.any { it.isNotBlank() && isStrongContainment(it, c) } }) {
                return ep.mediaId to ep.uri
            }
        }
        for (m in bookMedia) {
            val mKey = normalizeKey(m.title)
            if (mKey.length >= 6 && candidates.any { c -> isStrongContainment(mKey, c) }) {
                return m.id to m.localEpubUri
            }
        }
        return null to null
    }

    private fun normalizeKey(raw: String): String =
        raw.lowercase()
            .replace(Regex("\\[[^\\]]*]"), " ")
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("^(the|a|an)\\s+"), "")
            .replace(Regex("[^a-z0-9]+"), "")

    private fun naturalSortKey(name: String): String =
        name.lowercase().replace(Regex("\\d+")) { m -> m.value.padStart(8, '0') }

    private fun readAudioDurationFast(context: Context, uri: Uri): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { r.release() }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
