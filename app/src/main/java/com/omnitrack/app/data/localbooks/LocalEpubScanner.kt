package com.omnitrack.app.data.localbooks

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.LocalBooksSettings
import com.omnitrack.app.data.preferences.LocalEpubFolderConfig
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.data.search.OmniSearchRepository
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class EpubScanResult(
    val totalEpubs: Int,
    val newlyParsed: Int,
    val linkedEntries: Int,
    val createdEntries: Int,
    val detectedMoonFolderUri: String? = null
)

data class LocalEpubScanState(
    val isScanning: Boolean = false,
    val statusText: String? = null,
    val activeFolderId: String? = null
)

/**
 * Pure, Android-free matching planner for [LocalEpubScanner.scanFolder].
 *
 * Enforces strict 1-EPUB-per-entry attachment unless an EPUB was already manually linked
 * (`isPinned || manualSortOrder != null`):
 * 1. Already-linked rows keep their `mediaId` first (blocking any unlinked file from stealing it).
 * 2. Pending backup relinks match by exact path, unique exact filename, or unique normalized stem
 *    (unique on BOTH pending and scanned sides; title-only relink matching is dropped so series
 *    editions/side-stories with the same metadata title never collide). A relink's `mediaId` is
 *    checked against `claimedMediaIds`, `claimedRelinkMediaIds`, and `mediaIdsWithAnyEpub` BEFORE use.
 * 3. Title/stem matching against existing Library entries may ONLY attach to an entry that has no
 *    EPUB yet AND has not been claimed during this pass; otherwise `matchedMediaId` is `null` and
 *    the caller creates a separate entry.
 */
internal object LocalEpubAttachPlanner {

    data class ScanFileCandidate(
        val uri: String,
        val fileName: String,
        val displayTitle: String,
        val readablePath: String? = null,
        val prevMediaId: Long? = null,
        val isManuallyLinked: Boolean = false
    )

    data class PendingRelinkCandidate(
        val mediaId: Long,
        val fileName: String,
        val displayTitle: String,
        val readablePath: String? = null
    )

    data class LibraryEntryCandidate(
        val id: Long,
        val isBookLike: Boolean,
        val matchKeys: Set<String>,
        val hasExistingEpub: Boolean
    )

    data class MatchDecision(
        val uri: String,
        val matchedMediaId: Long?,
        val matchedRelink: PendingRelinkCandidate? = null
    )

    private fun normPath(raw: String?): String =
        raw?.replace('\\', '/')?.trim()?.trimStart('/')?.lowercase().orEmpty()

    private fun normFileName(raw: String): String =
        raw.substringAfterLast('/').trim().lowercase()

    private fun normStem(fileName: String): String =
        LocalEpubScanner.normalizeMatchKey(fileName.substringAfterLast('/').substringBeforeLast('.'))

    fun planFolderMatches(
        files: List<ScanFileCandidate>,
        pendingRelinks: List<PendingRelinkCandidate>,
        libraryEntries: List<LibraryEntryCandidate>,
        mediaIdsWithOtherEpubs: Set<Long> = emptySet()
    ): List<MatchDecision> {
        if (files.isEmpty()) return emptyList()

        val mediaById = libraryEntries.associateBy { it.id }
        val claimedMediaIds = HashSet<Long>()
        val claimedRelinkMediaIds = HashSet<Long>()
        val mediaIdsWithAnyEpub = HashSet<Long>(mediaIdsWithOtherEpubs)
        libraryEntries.forEach { if (it.hasExistingEpub) mediaIdsWithAnyEpub.add(it.id) }

        val validRelinks = pendingRelinks.filter { it.mediaId in mediaById }

        val relinkPathCounts = HashMap<String, Int>()
        val relinkExactFileCounts = HashMap<String, Int>()
        val relinkNormStemCounts = HashMap<String, Int>()
        val relinkByPath = HashMap<String, PendingRelinkCandidate>()
        val relinkByExactFile = HashMap<String, PendingRelinkCandidate>()
        val relinkByNormStem = HashMap<String, PendingRelinkCandidate>()
        for (r in validRelinks) {
            val p = normPath(r.readablePath)
            if (p.isNotBlank()) {
                relinkPathCounts[p] = (relinkPathCounts[p] ?: 0) + 1
                relinkByPath.putIfAbsent(p, r)
            }
            val fn = normFileName(r.fileName)
            if (fn.isNotBlank()) {
                relinkExactFileCounts[fn] = (relinkExactFileCounts[fn] ?: 0) + 1
                relinkByExactFile.putIfAbsent(fn, r)
            }
            val stem = normStem(r.fileName)
            if (stem.isNotBlank()) {
                relinkNormStemCounts[stem] = (relinkNormStemCounts[stem] ?: 0) + 1
                relinkByNormStem.putIfAbsent(stem, r)
            }
        }

        val scannedPathCounts = HashMap<String, Int>()
        val scannedExactFileCounts = HashMap<String, Int>()
        val scannedNormStemCounts = HashMap<String, Int>()
        for (f in files) {
            val p = normPath(f.readablePath)
            if (p.isNotBlank()) scannedPathCounts[p] = (scannedPathCounts[p] ?: 0) + 1
            val fn = normFileName(f.fileName)
            if (fn.isNotBlank()) scannedExactFileCounts[fn] = (scannedExactFileCounts[fn] ?: 0) + 1
            val stem = normStem(f.fileName)
            if (stem.isNotBlank()) scannedNormStemCounts[stem] = (scannedNormStemCounts[stem] ?: 0) + 1
        }

        val novelBookByNormKey = HashMap<String, MutableList<LibraryEntryCandidate>>()
        val anyMediaByNormKey = HashMap<String, MutableList<LibraryEntryCandidate>>()
        for (lib in libraryEntries) {
            val targetMap = if (lib.isBookLike) novelBookByNormKey else anyMediaByNormKey
            for (k in lib.matchKeys) {
                if (k.isNotBlank()) targetMap.getOrPut(k) { mutableListOf() }.add(lib)
            }
        }

        val decisions = arrayOfNulls<MatchDecision>(files.size)

        // Phase 1: Preserve valid existing mediaId assignments (manual omnibus links may share a mediaId).
        files.forEachIndexed { idx, file ->
            val prevId = file.prevMediaId ?: return@forEachIndexed
            if (prevId in mediaById && (file.isManuallyLinked || prevId !in claimedMediaIds)) {
                claimedMediaIds.add(prevId)
                mediaIdsWithAnyEpub.add(prevId)
                decisions[idx] = MatchDecision(uri = file.uri, matchedMediaId = prevId)
            }
        }

        // Phase 2: Match pending backup relinks strictly (path -> unique filename -> unique stem; NO title-only relink).
        // Check claim & existing-EPUB status BEFORE accepting a relink so one entry can never be claimed twice.
        files.forEachIndexed { idx, file ->
            if (decisions[idx] != null) return@forEachIndexed
            val p = normPath(file.readablePath)
            val fn = normFileName(file.fileName)
            val stem = normStem(file.fileName)

            val candidate = when {
                p.isNotBlank() && relinkPathCounts[p] == 1 && scannedPathCounts[p] == 1 -> relinkByPath[p]
                fn.isNotBlank() && relinkExactFileCounts[fn] == 1 && scannedExactFileCounts[fn] == 1 -> relinkByExactFile[fn]
                stem.isNotBlank() && relinkNormStemCounts[stem] == 1 && scannedNormStemCounts[stem] == 1 -> relinkByNormStem[stem]
                else -> null
            }
            if (candidate != null &&
                candidate.mediaId in mediaById &&
                candidate.mediaId !in claimedMediaIds &&
                candidate.mediaId !in claimedRelinkMediaIds &&
                candidate.mediaId !in mediaIdsWithAnyEpub
            ) {
                claimedMediaIds.add(candidate.mediaId)
                claimedRelinkMediaIds.add(candidate.mediaId)
                mediaIdsWithAnyEpub.add(candidate.mediaId)
                decisions[idx] = MatchDecision(
                    uri = file.uri,
                    matchedMediaId = candidate.mediaId,
                    matchedRelink = candidate
                )
            }
        }

        fun findEligibleLibraryEntry(normKey: String): LibraryEntryCandidate? {
            if (normKey.isBlank()) return null
            val bookHit = novelBookByNormKey[normKey]?.firstOrNull {
                it.id !in claimedMediaIds && it.id !in mediaIdsWithAnyEpub
            }
            if (bookHit != null) return bookHit
            return anyMediaByNormKey[normKey]?.firstOrNull {
                it.id !in claimedMediaIds && it.id !in mediaIdsWithAnyEpub
            }
        }

        // Phase 3a: Normalized filename stem match against unlinked, unclaimed library entries.
        files.forEachIndexed { idx, file ->
            if (decisions[idx] != null) return@forEachIndexed
            val stem = normStem(file.fileName)
            val hit = findEligibleLibraryEntry(stem)
            if (hit != null) {
                claimedMediaIds.add(hit.id)
                mediaIdsWithAnyEpub.add(hit.id)
                decisions[idx] = MatchDecision(uri = file.uri, matchedMediaId = hit.id)
            }
        }

        // Phase 3b: Normalized display title match against unlinked, unclaimed library entries.
        files.forEachIndexed { idx, file ->
            if (decisions[idx] != null) return@forEachIndexed
            val titleKey = LocalEpubScanner.normalizeMatchKey(file.displayTitle)
            val hit = findEligibleLibraryEntry(titleKey)
            if (hit != null) {
                claimedMediaIds.add(hit.id)
                mediaIdsWithAnyEpub.add(hit.id)
                decisions[idx] = MatchDecision(uri = file.uri, matchedMediaId = hit.id)
            }
        }

        return files.mapIndexed { idx, file ->
            decisions[idx] ?: MatchDecision(uri = file.uri, matchedMediaId = null)
        }
    }
}

object LocalEpubScanner {

    private const val STREAM_FALLBACK_MAX_BYTES = 64L * 1024L * 1024L
    private const val PER_EPUB_TIMEOUT_MS = 12_000L

    private val scannerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _scanState = MutableStateFlow(LocalEpubScanState())
    val scanState: StateFlow<LocalEpubScanState> = _scanState.asStateFlow()
    @Volatile
    private var hasRunLegacyCoverUpgrade: Boolean = false
    @Volatile
    private var hasRunStartupAutoScan: Boolean = false

    fun hasFolderReadPermission(context: Context, treeUriStr: String): Boolean {
        val target = treeUriStr.trim()
        if (target.isBlank()) return false
        return runCatching {
            context.contentResolver.persistedUriPermissions.any { perm ->
                perm.isReadPermission && perm.uri.toString() == target
            }
        }.getOrDefault(false)
    }

    fun startScanFoldersInBackground(
        context: Context,
        folders: List<LocalEpubFolderConfig>,
        settings: LocalBooksSettings,
        repository: MediaRepository,
        prefManager: com.omnitrack.app.data.preferences.PreferenceManager
    ) {
        if (folders.isEmpty() || _scanState.value.isScanning) return
        val appCtx = context.applicationContext
        val accessibleFolders = folders.filter { hasFolderReadPermission(appCtx, it.treeUri) }
        if (accessibleFolders.isEmpty()) {
            _scanState.value = LocalEpubScanState(
                isScanning = false,
                statusText = "Folder access needed (restored from backup or another device) — pick your Books folder to relink",
                activeFolderId = null
            )
            return
        }
        val skippedNoPermCount = folders.size - accessibleFolders.size
        val pendingBefore = com.omnitrack.app.data.backup.PendingEpubRelinkStore.loadEntries(appCtx).size
        _scanState.value = LocalEpubScanState(
            isScanning = true,
            statusText = "Scanning ${accessibleFolders.first().displayName}...",
            activeFolderId = accessibleFolders.first().id
        )
        com.omnitrack.app.data.sync.GlobalSyncStatusManager.start(
            id = "local_epub_scan",
            label = "Scanning local books",
            detail = accessibleFolders.first().displayName
        )
        scannerScope.launch {
            var totalEpubsAll = 0
            var totalCreatedAll = 0
            var totalLinkedAll = 0
            var anySucceeded = false
            try {
                for (folder in accessibleFolders) {
                    _scanState.value = LocalEpubScanState(
                        isScanning = true,
                        statusText = "Scanning ${folder.displayName}...",
                        activeFolderId = folder.id
                    )
                    com.omnitrack.app.data.sync.GlobalSyncStatusManager.update(
                        id = "local_epub_scan",
                        label = "Scanning local books",
                        detail = folder.displayName
                    )
                    val result = runCatching {
                        scanFolder(
                            context = appCtx,
                            folder = folder,
                            settings = settings,
                            repository = repository,
                            onProgress = { msg ->
                                _scanState.value = _scanState.value.copy(statusText = msg)
                                val fracMatch = Regex("(\\d+)\\s*/\\s*(\\d+)").find(msg)
                                val rawRatio = fracMatch?.let { m ->
                                    val cur = m.groupValues[1].toFloatOrNull() ?: 0f
                                    val tot = m.groupValues[2].toFloatOrNull() ?: 0f
                                    if (tot > 0f) (cur / tot).coerceIn(0f, 1f) else null
                                }
                                val scaledPct = when {
                                    msg.startsWith("Finalizing", ignoreCase = true) -> 0.99f
                                    msg.startsWith("Saving", ignoreCase = true) ||
                                        msg.startsWith("Matching", ignoreCase = true) ||
                                        msg.startsWith("Organizing", ignoreCase = true) -> {
                                        if (rawRatio != null) 0.75f + (rawRatio * 0.23f) else 0.76f
                                    }
                                    rawRatio != null -> rawRatio * 0.75f
                                    else -> null
                                }
                                com.omnitrack.app.data.sync.GlobalSyncStatusManager.update(
                                    id = "local_epub_scan",
                                    label = "Scanning local books",
                                    detail = msg,
                                    progress = scaledPct
                                )
                            }
                        )
                    }.getOrNull()
                    if (result != null) {
                        anySucceeded = true
                        totalEpubsAll += result.totalEpubs
                        totalCreatedAll += result.createdEntries
                        totalLinkedAll += result.linkedEntries
                        prefManager.updateLocalBooksSettings { cur ->
                            cur.copy(
                                folders = cur.folders.map { f ->
                                    if (f.id == folder.id) f.copy(
                                        lastScannedMs = System.currentTimeMillis(),
                                        epubCount = result.totalEpubs
                                    ) else f
                                },
                                moonSyncFolderUri = cur.moonSyncFolderUri ?: result.detectedMoonFolderUri,
                                moonSyncFolderName = cur.moonSyncFolderName
                                    ?: result.detectedMoonFolderUri?.let { "${folder.displayName} / .Moon+" }
                            )
                        }
                    }
                }
                val pendingAfter = com.omnitrack.app.data.backup.PendingEpubRelinkStore.loadEntries(appCtx).size
                val relinkedFromBackup = (pendingBefore - pendingAfter).coerceAtLeast(0)
                val permSuffix = if (skippedNoPermCount > 0) " · $skippedNoPermCount folder(s) need access" else ""
                val finalSummary = when {
                    !anySucceeded -> "Could not read folder — check folder access permission"
                    pendingBefore > 0 && relinkedFromBackup == 0 && totalLinkedAll == 0 ->
                        "0 of $pendingBefore restored books matched in ${accessibleFolders.first().displayName} — your Library entries are safe. Try picking your main Books folder."
                    relinkedFromBackup > 0 && pendingAfter > 0 ->
                        "Relinked $relinkedFromBackup books ($pendingAfter still unlinked — may not be on this device)$permSuffix"
                    relinkedFromBackup > 0 ->
                        "Relinked $relinkedFromBackup restored books cleanly ($totalEpubsAll EPUBs scanned)$permSuffix"
                    accessibleFolders.size == 1 ->
                        "Found $totalEpubsAll EPUBs ($totalCreatedAll added, $totalLinkedAll linked)$permSuffix"
                    else ->
                        "Rescanned ${accessibleFolders.size} folders · $totalEpubsAll EPUBs ($totalCreatedAll added, $totalLinkedAll linked)$permSuffix"
                }
                _scanState.value = LocalEpubScanState(isScanning = false, statusText = finalSummary, activeFolderId = null)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _scanState.value = LocalEpubScanState(isScanning = false, statusText = "Scan interrupted", activeFolderId = null)
            } finally {
                com.omnitrack.app.data.sync.GlobalSyncStatusManager.finish("local_epub_scan")
            }
        }
    }

    private data class DiscoveredDoc(
        val documentId: String,
        val uri: Uri,
        val displayName: String,
        val lastModifiedMs: Long,
        val sizeBytes: Long
    )

    data class VolumeToken(
        val volumeNumber: Int?,
        val label: String,
        val sortKey: Float,
        val yearNumber: Int? = null
    )

    private data class ParsedEpubMeta(
        val displayTitle: String,
        val seriesTitle: String,
        val author: String?,
        val volumeNumber: Int?,
        val volumeLabel: String?,
        val volumeSortKey: Float?,
        val synopsis: String?,
        val coverPath: String?,
        val chapterCount: Int? = null
    )

    suspend fun autoScanNewEpubsSilently(
        context: Context,
        folders: List<LocalEpubFolderConfig>,
        settings: LocalBooksSettings,
        repository: MediaRepository,
        prefManager: com.omnitrack.app.data.preferences.PreferenceManager
    ): Int = withContext(Dispatchers.IO) {
        if (hasRunStartupAutoScan || folders.isEmpty() || _scanState.value.isScanning) return@withContext 0
        hasRunStartupAutoScan = true
        val appCtx = context.applicationContext
        var totalCreated = 0
        for (folder in folders) {
            if (!hasFolderReadPermission(appCtx, folder.treeUri)) continue
            val result = runCatching {
                scanFolder(
                    context = appCtx,
                    folder = folder,
                    settings = settings,
                    repository = repository,
                    skipIfUnchanged = true,
                    onProgress = {}
                )
            }.getOrNull() ?: continue
            totalCreated += result.createdEntries
            if (result.createdEntries > 0 || result.newlyParsed > 0 || result.totalEpubs != folder.epubCount) {
                prefManager.updateLocalBooksSettings { cur ->
                    cur.copy(
                        folders = cur.folders.map { f ->
                            if (f.id == folder.id) f.copy(
                                lastScannedMs = System.currentTimeMillis(),
                                epubCount = result.totalEpubs
                            ) else f
                        },
                        moonSyncFolderUri = cur.moonSyncFolderUri ?: result.detectedMoonFolderUri,
                        moonSyncFolderName = cur.moonSyncFolderName
                            ?: result.detectedMoonFolderUri?.let { "${folder.displayName} / .Moon+" }
                    )
                }
            }
        }
        totalCreated
    }

    suspend fun scanFolder(
        context: Context,
        folder: LocalEpubFolderConfig,
        settings: LocalBooksSettings,
        repository: MediaRepository,
        skipIfUnchanged: Boolean = false,
        onProgress: (String) -> Unit = {}
    ): EpubScanResult = withContext(Dispatchers.IO) {
        val treeUri = Uri.parse(folder.treeUri)
        if (!hasFolderReadPermission(context, folder.treeUri)) {
            throw SecurityException("Missing persisted read permission for folder ${folder.displayName}")
        }
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: throw IllegalStateException("Invalid tree URI for folder ${folder.displayName}")

        onProgress("Listing EPUBs in ${folder.displayName}...")
        val discovered = mutableListOf<DiscoveredDoc>()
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
                            discovered.add(DiscoveredDoc(docId, docUri, name, mod, size))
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

        val discoveredUris = effectiveDiscovered.map { it.uri.toString() }.toSet()
        val staleUris = existingRows.keys.filter { it !in discoveredUris }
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
            effectiveDiscovered.map { doc ->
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
                            val totalCount = effectiveDiscovered.size
                            if (idx == 1 || idx % 5 == 0 || idx >= totalCount - 15) {
                                onProgress("Reading EPUB $idx / $totalCount...")
                            }
                            val parsed = withTimeoutOrNull(PER_EPUB_TIMEOUT_MS) {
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
                    }
                }

                val newId = repository.insertMedia(draft)
                createdCount++
                mediaById[newId] = draft.copy(id = newId)
                newId
            }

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
            }
        }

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
            totalEpubs = finalEntities.size,
            newlyParsed = newlyParsed,
            linkedEntries = linkedCount,
            createdEntries = createdCount,
            detectedMoonFolderUri = detectedMoonUri
        )
    }

    private fun parseEpubFromUri(
        context: Context,
        uri: Uri,
        fileName: String,
        coverDir: File,
        fileSizeBytes: Long = 0L
    ): ParsedEpubMeta {
        val fallback = parseFilenameHeuristics(fileName)
        var opfTitle: String? = null
        var opfAuthor: String? = null
        var opfSynopsis: String? = null
        var opfSeries: String? = null
        var opfSeriesIndex: Int? = null
        var coverPath: String? = null
        var parsedChapterCount: Int? = null

        runCatching {
            // Fast O(1) path: open via ParcelFileDescriptor + ZipFile (reads central directory only — instant even on 1GB+ EPUBs!)
            var opfPath: String? = null
            var opfXml: String? = null
            var ncxXml: String? = null
            var navXhtml: String? = null
            var usedRandomAccessZip = false
            var coverBytesFromZipFile: ByteArray? = null

            val zipFileAttempt = runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    val fdFile = File("/proc/self/fd/${pfd.fd}")
                    if (!fdFile.exists()) return@runCatching false
                    ZipFile(fdFile).use { zf ->
                        usedRandomAccessZip = true
                        val containerEntry = zf.getEntry("META-INF/container.xml")
                            ?: zf.entries().asSequence().firstOrNull { it.name.equals("META-INF/container.xml", ignoreCase = true) }
                        if (containerEntry != null) {
                            val containerXml = zf.getInputStream(containerEntry).use { readZipEntryText(it, maxBytes = 64 * 1024) }
                            opfPath = Regex("""full-path\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                                .find(containerXml)?.groupValues?.getOrNull(1)
                        }
                        val allEntries = zf.entries().asSequence().toList()
                        val opfEntry = (opfPath?.let { p -> zf.getEntry(p) ?: allEntries.firstOrNull { it.name.equals(p, ignoreCase = true) } })
                            ?: allEntries.firstOrNull { it.name.endsWith(".opf", ignoreCase = true) }
                        if (opfEntry != null) {
                            opfPath = opfEntry.name
                            opfXml = zf.getInputStream(opfEntry).use { readZipEntryText(it, maxBytes = 256 * 1024) }
                        }
                        val ncxEntry = allEntries.firstOrNull { it.name.endsWith(".ncx", ignoreCase = true) }
                        if (ncxEntry != null) {
                            ncxXml = zf.getInputStream(ncxEntry).use { readZipEntryText(it, maxBytes = 512 * 1024) }
                        }
                        if (ncxXml == null) {
                            val navEntry = allEntries.firstOrNull {
                                val l = it.name.lowercase()
                                l.endsWith("nav.xhtml") || l.endsWith("toc.xhtml")
                            }
                            if (navEntry != null) {
                                navXhtml = zf.getInputStream(navEntry).use { readZipEntryText(it, maxBytes = 512 * 1024) }
                            }
                        }
                        // Extract cover directly from the same ZipFile handle in O(1)
                        val coverZipEntry = findBestCoverZipEntry(zf, allEntries, opfXml, opfPath)
                        if (coverZipEntry != null && !coverZipEntry.isDirectory) {
                            coverBytesFromZipFile = zf.getInputStream(coverZipEntry).use { readZipEntryBytes(it, maxBytes = 10 * 1024 * 1024) }
                        }
                        true
                    }
                } ?: false
            }.getOrDefault(false)

            // Sequential ZipInputStream fallback ONLY when random-access ZipFile failed AND file is <= 64 MB
            if (!zipFileAttempt && !usedRandomAccessZip && (fileSizeBytes <= 0L || fileSizeBytes <= STREAM_FALLBACK_MAX_BYTES)) {
                context.contentResolver.openInputStream(uri)?.use { raw ->
                    ZipInputStream(raw.buffered()).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            val name = entry.name
                            val lower = name.lowercase()
                            if (name.equals("META-INF/container.xml", ignoreCase = true)) {
                                val containerXml = readZipEntryText(zis, maxBytes = 64 * 1024)
                                opfPath = Regex("""full-path\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                                    .find(containerXml)?.groupValues?.getOrNull(1)
                            } else if (lower.endsWith(".opf") && (opfPath == null || name.equals(opfPath, ignoreCase = true))) {
                                opfPath = name
                                opfXml = readZipEntryText(zis, maxBytes = 256 * 1024)
                            } else if (ncxXml == null && lower.endsWith(".ncx")) {
                                ncxXml = readZipEntryText(zis, maxBytes = 512 * 1024)
                            } else if (navXhtml == null && (lower.endsWith("nav.xhtml") || lower.endsWith("toc.xhtml"))) {
                                navXhtml = readZipEntryText(zis, maxBytes = 512 * 1024)
                            }
                            if (opfXml != null && (ncxXml != null || navXhtml != null)) break
                            entry = zis.nextEntry
                        }
                    }
                }

                if (opfXml == null && opfPath != null) {
                    context.contentResolver.openInputStream(uri)?.use { raw ->
                        ZipInputStream(raw.buffered()).use { zis ->
                            var entry = zis.nextEntry
                            while (entry != null) {
                                if (entry.name.equals(opfPath, ignoreCase = true)) {
                                    opfXml = readZipEntryText(zis, maxBytes = 256 * 1024)
                                    break
                                }
                                entry = zis.nextEntry
                            }
                        }
                    }
                }
            }

            val xml = opfXml
            var coverHref: String? = null
            if (!xml.isNullOrBlank()) {
                opfTitle = extractXmlTag(xml, "dc:title")
                    ?: extractXmlTag(xml, "title")
                opfAuthor = extractXmlTag(xml, "dc:creator")
                    ?: extractXmlTag(xml, "creator")
                opfSynopsis = extractXmlTag(xml, "dc:description")
                    ?: extractXmlTag(xml, "description")
                opfSeries = Regex("""name\s*=\s*["']calibre:series["'][^>]*content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(xml)?.groupValues?.getOrNull(1)
                    ?: Regex("""property\s*=\s*["']belongs-to-collection["'][^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
                        .find(xml)?.groupValues?.getOrNull(1)?.trim()
                opfSeriesIndex = Regex("""name\s*=\s*["']calibre:series_index["'][^>]*content\s*=\s*["'](\d+)""", RegexOption.IGNORE_CASE)
                    .find(xml)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: Regex("""property\s*=\s*["']group-position["'][^>]*>\s*(\d+)""", RegexOption.IGNORE_CASE)
                        .find(xml)?.groupValues?.getOrNull(1)?.toIntOrNull()

                // Locate cover image href from OPF manifest
                val coverMetaId = Regex("""name\s*=\s*["']cover["'][^>]*content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(xml)?.groupValues?.getOrNull(1)
                    ?: Regex("""content\s*=\s*["']([^"']+)["'][^>]*name\s*=\s*["']cover["']""", RegexOption.IGNORE_CASE)
                        .find(xml)?.groupValues?.getOrNull(1)

                val itemTagRegex = Regex("""<item\b[^>]*>""", RegexOption.IGNORE_CASE)
                val items = itemTagRegex.findAll(xml).map { it.value }.toList()
                val coverItemTag = items.firstOrNull { tag ->
                    tag.contains("cover-image", ignoreCase = true) ||
                        (coverMetaId != null && Regex("""id\s*=\s*["']${Regex.escape(coverMetaId)}["']""", RegexOption.IGNORE_CASE).containsMatchIn(tag))
                } ?: items.firstOrNull { tag ->
                    tag.contains("image/", ignoreCase = true) && tag.contains("cover", ignoreCase = true)
                }
                coverHref = coverItemTag?.let { tag ->
                    Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.getOrNull(1)
                }

                // Compute accurate internal chapter count from TOC (NCX / EPUB3 nav) or OPF <spine>
                val boilerplateRegex = Regex(
                    """(?i)^\s*(cover|title\s*page|copyright|table\s*of\s*contents|contents|toc|illustrations?|gallery|credits?|colophon|acknowledgements?|about\s+the\s+author|newsletter|dedication|also\s+by|legal|information|info)\s*$"""
                )
                val ncxLabels = ncxXml?.let { ncx ->
                    Regex("""<navLabel[^>]*>\s*<text[^>]*>(.*?)</text>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                        .findAll(ncx)
                        .map { it.groupValues[1].replace(Regex("<[^>]+>"), "").trim() }
                        .filter { it.isNotBlank() && !boilerplateRegex.matches(it) }
                        .toList()
                }.orEmpty()
                val navLabels = if (ncxLabels.isEmpty()) {
                    navXhtml?.let { nav ->
                        val tocBlock = Regex("""<nav\b[^>]*toc[^>]*>(.*?)</nav>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                            .find(nav)?.groupValues?.getOrNull(1) ?: nav
                        Regex("""<a\b[^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                            .findAll(tocBlock)
                            .map { it.groupValues[1].replace(Regex("<[^>]+>"), "").trim() }
                            .filter { it.isNotBlank() && !boilerplateRegex.matches(it) }
                            .toList()
                    }.orEmpty()
                } else emptyList()
                val spineCount = Regex("""<itemref\b[^>]*>""", RegexOption.IGNORE_CASE)
                    .findAll(xml)
                    .count { match ->
                        val tag = match.value
                        !tag.contains("linear=\"no\"", ignoreCase = true) &&
                            !Regex("""idref\s*=\s*["'](?:cover|title|toc|nav|copyright|colophon|insert)""", RegexOption.IGNORE_CASE).containsMatchIn(tag)
                    }
                parsedChapterCount = when {
                    ncxLabels.isNotEmpty() -> ncxLabels.size
                    navLabels.isNotEmpty() -> navLabels.size
                    spineCount > 0 -> spineCount
                    else -> null
                }
            }

            // Pass 2: save cover from ZipFile bytes if available, else stream fallback only for <= 64 MB files
            if (coverBytesFromZipFile != null && coverBytesFromZipFile!!.isNotEmpty()) {
                coverPath = saveScaledCover(coverBytesFromZipFile!!, uri.toString(), coverDir)
            } else if (!usedRandomAccessZip && (fileSizeBytes <= 0L || fileSizeBytes <= STREAM_FALLBACK_MAX_BYTES)) {
                val opfDir = opfPath?.substringBeforeLast('/', "")?.takeIf { it.isNotBlank() }
                val resolvedCoverEntry = coverHref?.let { href ->
                    val clean = Uri.decode(href).removePrefix("./")
                    if (opfDir != null && !clean.startsWith(opfDir)) "$opfDir/$clean" else clean
                }
                context.contentResolver.openInputStream(uri)?.use { raw ->
                    ZipInputStream(raw.buffered()).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            val n = entry.name
                            val isMatch = when {
                                resolvedCoverEntry != null -> n.equals(resolvedCoverEntry, ignoreCase = true) ||
                                    n.endsWith("/" + resolvedCoverEntry.substringAfterLast('/'), ignoreCase = true)
                                else -> (n.contains("cover", ignoreCase = true) &&
                                    (n.endsWith(".jpg", true) || n.endsWith(".jpeg", true) || n.endsWith(".png", true) || n.endsWith(".webp", true)))
                            }
                            if (isMatch && !entry.isDirectory) {
                                val bytes = readZipEntryBytes(zis, maxBytes = 6 * 1024 * 1024)
                                if (bytes.isNotEmpty()) {
                                    coverPath = saveScaledCover(bytes, uri.toString(), coverDir)
                                }
                                break
                            }
                            entry = zis.nextEntry
                        }
                    }
                }
            }
        }

        val rawTitle = opfTitle?.takeIf { it.isNotBlank() } ?: fallback.displayTitle
        val tokenFromTitle = extractVolumeToken(rawTitle) ?: extractVolumeToken(fileName)
        val inferredVol = opfSeriesIndex ?: tokenFromTitle?.volumeNumber ?: fallback.volumeNumber
        val inferredLabel = tokenFromTitle?.label
            ?: opfSeriesIndex?.let { "Vol. $it" }
            ?: fallback.volumeLabel
        val inferredSortKey = tokenFromTitle?.sortKey
            ?: opfSeriesIndex?.toFloat()
            ?: fallback.volumeSortKey
        val baseSeries = opfSeries?.takeIf { it.isNotBlank() }
            ?: stripVolumeSuffix(rawTitle).ifBlank { fallback.seriesTitle }
        // Auto-split multi-year light novel series (e.g. Classroom of the Elite: Year 1 / Year 2 / Year 3)
        val inferredSeries = if (tokenFromTitle?.yearNumber != null &&
            !Regex("""(?i)\byear\s*${tokenFromTitle.yearNumber}\b""").containsMatchIn(baseSeries)
        ) {
            "$baseSeries: Year ${tokenFromTitle.yearNumber}"
        } else {
            baseSeries
        }

        return ParsedEpubMeta(
            displayTitle = rawTitle,
            seriesTitle = inferredSeries,
            author = opfAuthor?.takeIf { it.isNotBlank() } ?: fallback.author,
            volumeNumber = inferredVol,
            volumeLabel = inferredLabel,
            volumeSortKey = inferredSortKey,
            synopsis = opfSynopsis?.takeIf { it.isNotBlank() },
            coverPath = coverPath,
            chapterCount = parsedChapterCount
        )
    }

    /**
     * Parses a single manually-picked EPUB file and binds it to [mediaId].
     */
    suspend fun parseManualEpubForMedia(
        context: Context,
        uri: Uri,
        mediaId: Long
    ): LocalEpubFileEntity? = withContext(Dispatchers.IO) {
        var fileName = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "Book.epub"
        var sizeBytes = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nIdx >= 0) c.getString(nIdx)?.takeIf { it.isNotBlank() }?.let { fileName = it }
                    if (sIdx >= 0) sizeBytes = c.getLong(sIdx)
                }
            }
        }
        val coverDir = File(context.filesDir, "covers/epub").apply { mkdirs() }
        val parsed = parseEpubFromUri(context, uri, fileName, coverDir)
        LocalEpubFileEntity(
            uri = uri.toString(),
            folderId = "manual",
            mediaId = mediaId,
            fileName = fileName,
            displayTitle = parsed.displayTitle,
            seriesTitle = parsed.seriesTitle,
            author = parsed.author,
            volumeNumber = parsed.volumeNumber,
            volumeLabel = parsed.volumeLabel,
            volumeSortKey = parsed.volumeSortKey,
            coverPath = parsed.coverPath,
            lastModifiedMs = System.currentTimeMillis(),
            fileSizeBytes = sizeBytes
        )
    }

    private fun parseFilenameHeuristics(fileName: String): ParsedEpubMeta {
        val stem = fileName.substringBeforeLast('.').trim()
        // Handle "Title -- Author -- Year -- Publisher" format (e.g. Anna's Archive / Calibre exports)
        val parts = stem.split("--").map { it.trim() }.filter { it.isNotEmpty() }
        val cleanTitle = (parts.firstOrNull() ?: stem).replace('_', ' ').trim()
        val author = parts.getOrNull(1)?.takeIf { !it.all { ch -> ch.isDigit() } }
        val token = extractVolumeToken(cleanTitle)
        val series = stripVolumeSuffix(cleanTitle).ifBlank { cleanTitle }
        return ParsedEpubMeta(
            displayTitle = cleanTitle,
            seriesTitle = series,
            author = author,
            volumeNumber = token?.volumeNumber,
            volumeLabel = token?.label,
            volumeSortKey = token?.sortKey,
            synopsis = null,
            coverPath = null
        )
    }

    fun extractVolumeToken(text: String): VolumeToken? {
        // 1. Year + Volume shorthand: Y2V5, Y1V11.5, Y2 Vol. 5
        val yvShort = Regex("""(?i)\bY0*(\d{1,2})\s*V(?:ol\.?)?\s*0*(\d{1,3}(?:\.\d)?)\b""").find(text)
        if (yvShort != null) {
            val year = yvShort.groupValues[1].toIntOrNull() ?: 1
            val volStr = yvShort.groupValues[2]
            val volFloat = volStr.toFloatOrNull() ?: return null
            val sortKey = year * 1000f + volFloat
            val cleanVol = if (volFloat % 1f == 0f) volFloat.toInt().toString() else volStr
            return VolumeToken(
                volumeNumber = volFloat.toInt(),
                label = "Y$year Vol. $cleanVol",
                sortKey = sortKey,
                yearNumber = year
            )
        }

        // 2. Spelled-out Year + Volume: Year 2 Vol. 5, Year 2 Volume 4.5
        val yvLong = Regex("""(?i)\bYear\s*0*(\d{1,2})\s*[-:,]?\s*(?:Vol(?:ume)?\.?|Book|V)\s*0*(\d{1,3}(?:\.\d)?)\b""").find(text)
        if (yvLong != null) {
            val year = yvLong.groupValues[1].toIntOrNull() ?: 1
            val volStr = yvLong.groupValues[2]
            val volFloat = volStr.toFloatOrNull() ?: return null
            val sortKey = year * 1000f + volFloat
            val cleanVol = if (volFloat % 1f == 0f) volFloat.toInt().toString() else volStr
            return VolumeToken(
                volumeNumber = volFloat.toInt(),
                label = "Y$year Vol. $cleanVol",
                sortKey = sortKey,
                yearNumber = year
            )
        }

        // 3. Standard Volume / Book / Part / Tome / short V4 / V4.5 / #4 / [04]
        val stdPatterns = listOf(
            Regex("""(?i)\b(?:vol(?:ume)?|book|part|tome)\.?\s*0*(\d{1,3}(?:\.\d)?)\b"""),
            Regex("""(?i)\bV0*(\d{1,3}(?:\.\d)?)\b"""),
            Regex("""#0*(\d{1,3}(?:\.\d)?)\b"""),
            Regex("""\[0*(\d{1,3}(?:\.\d)?)\]""")
        )
        for (p in stdPatterns) {
            val m = p.find(text)
            if (m != null) {
                val volStr = m.groupValues[1]
                val volFloat = volStr.toFloatOrNull()?.takeIf { it > 0f } ?: continue
                val cleanVol = if (volFloat % 1f == 0f) volFloat.toInt().toString() else volStr
                return VolumeToken(
                    volumeNumber = volFloat.toInt(),
                    label = "Vol. $cleanVol",
                    sortKey = volFloat
                )
            }
        }
        return null
    }

    fun extractVolumeNumber(text: String): Int? = extractVolumeToken(text)?.volumeNumber

    fun stripVolumeSuffix(text: String): String {
        var cleaned = text
        val patterns = listOf(
            Regex("""(?i)\s*[-:–—,]?\s*\bY0*\d{1,2}\s*V(?:ol\.?)?\s*0*\d{1,3}(?:\.\d)?\b.*$"""),
            Regex("""(?i)\s*[-:–—,]?\s*\bYear\s*0*\d{1,2}\s*[-:,]?\s*(?:Vol(?:ume)?\.?|Book|V)\s*0*\d{1,3}(?:\.\d)?\b.*$"""),
            Regex("""(?i)\s*[-:–—,]?\s*\b(?:vol(?:ume)?|book|part|tome)\.?\s*0*\d{1,3}(?:\.\d)?\b.*$"""),
            Regex("""(?i)\s*[-:–—,]?\s*\bV0*\d{1,3}(?:\.\d)?\b.*$"""),
            Regex("""\s*[-:–—,]?\s*#0*\d{1,3}(?:\.\d)?\b.*$"""),
            Regex("""\s*\[0*\d{1,3}(?:\.\d)?\]\s*$""")
        )
        for (p in patterns) {
            cleaned = p.replace(cleaned, "").trim()
        }
        return cleaned.trimEnd('-', ':', '–', '—', ',', ' ')
    }

    fun normalizeMatchKey(raw: String): String =
        raw.lowercase()
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()

    private fun extractXmlTag(xml: String, tagName: String): String? {
        val regex = Regex("""<$tagName\b[^>]*>(.*?)</$tagName>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val raw = regex.find(xml)?.groupValues?.getOrNull(1) ?: return null
        return raw.replace(Regex("""<[^>]+>"""), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .takeIf { it.isNotBlank() }
    }

    private fun readZipEntryText(zis: java.io.InputStream, maxBytes: Int): String =
        readZipEntryBytes(zis, maxBytes).toString(Charsets.UTF_8)

    private fun readZipEntryBytes(zis: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val r = zis.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (r <= 0) break
            out.write(buf, 0, r)
            total += r
        }
        return out.toByteArray()
    }

    /**
     * Unlinks online metadata (AniList/MAL/Hardcover/OpenLibrary/etc.) from local EPUB entries
     * while preserving all linked EPUB files and reading progress.
     * Pass [targetMediaIds] = null to unlink all local EPUB entries in the library.
     */
    suspend fun unlinkOnlineMetadataForLocalEpubs(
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

    private fun isImageEntryName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".png") || lower.endsWith(".webp") ||
            lower.endsWith(".gif") || lower.endsWith(".bmp")
    }

    private fun resolveRelativeZipPath(baseDir: String?, rawHref: String): String {
        val clean = Uri.decode(rawHref.substringBefore('#').substringBefore('?')).trim().removePrefix("/")
        val combined = if (!baseDir.isNullOrBlank() && !clean.startsWith("$baseDir/")) "$baseDir/$clean" else clean
        val stack = ArrayDeque<String>()
        for (seg in combined.split('/')) {
            when (seg) {
                "", "." -> continue
                ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(seg)
            }
        }
        return stack.joinToString("/")
    }

    private fun findBestCoverZipEntry(
        zf: ZipFile,
        allEntries: List<java.util.zip.ZipEntry>,
        opfXml: String?,
        opfPath: String?
    ): java.util.zip.ZipEntry? {
        fun findEntryByPath(target: String): java.util.zip.ZipEntry? {
            zf.getEntry(target)?.takeIf { !it.isDirectory }?.let { return it }
            val fileName = target.substringAfterLast('/')
            return allEntries.firstOrNull { !it.isDirectory && it.name.equals(target, ignoreCase = true) }
                ?: allEntries.firstOrNull {
                    !it.isDirectory && (it.name.equals(fileName, ignoreCase = true) ||
                        it.name.endsWith("/$fileName", ignoreCase = true))
                }
        }

        val opfDir = opfPath?.substringBeforeLast('/', "")?.takeIf { it.isNotBlank() }
        if (!opfXml.isNullOrBlank()) {
            val coverMetaId = Regex("""name\s*=\s*["']cover["'][^>]*content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(opfXml)?.groupValues?.getOrNull(1)?.trim()
                ?: Regex("""content\s*=\s*["']([^"']+)["'][^>]*name\s*=\s*["']cover["']""", RegexOption.IGNORE_CASE)
                    .find(opfXml)?.groupValues?.getOrNull(1)?.trim()

            val items = Regex("""<item\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(opfXml).map { it.value }.toList()
            fun extractHref(tag: String): String? =
                Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.getOrNull(1)
            fun isImageItem(tag: String): Boolean {
                val href = extractHref(tag).orEmpty()
                return tag.contains("image/", ignoreCase = true) || isImageEntryName(href)
            }

            // 1. Direct image item matching properties="cover-image" or meta cover id/href
            val directImageTag = items.firstOrNull { tag ->
                isImageItem(tag) && (
                    tag.contains("cover-image", ignoreCase = true) ||
                        (coverMetaId != null && (
                            Regex("""id\s*=\s*["']${Regex.escape(coverMetaId)}["']""", RegexOption.IGNORE_CASE).containsMatchIn(tag) ||
                                extractHref(tag)?.substringAfterLast('/')?.equals(coverMetaId.substringAfterLast('/'), ignoreCase = true) == true
                            ))
                    )
            }
            directImageTag?.let(::extractHref)?.let { href ->
                findEntryByPath(resolveRelativeZipPath(opfDir, href))?.takeIf { isImageEntryName(it.name) }?.let { return it }
            }

            // 2. If meta cover pointed directly to a filename in the zip (without matching <item id>)
            if (coverMetaId != null && isImageEntryName(coverMetaId)) {
                findEntryByPath(resolveRelativeZipPath(opfDir, coverMetaId))?.let { return it }
            }

            // 3. If meta cover pointed to an XHTML cover page (e.g. cover.xhtml), extract its first <img> / <image>
            val xhtmlCoverTag = if (coverMetaId != null) {
                items.firstOrNull { tag ->
                    !isImageItem(tag) &&
                        Regex("""id\s*=\s*["']${Regex.escape(coverMetaId)}["']""", RegexOption.IGNORE_CASE).containsMatchIn(tag)
                }
            } else null
            val xhtmlHref = xhtmlCoverTag?.let(::extractHref)
                ?: items.firstOrNull { tag ->
                    !isImageItem(tag) &&
                        (tag.contains("xhtml", ignoreCase = true) || tag.contains("html", ignoreCase = true)) &&
                        (tag.contains("cover", ignoreCase = true) || tag.contains("titlepage", ignoreCase = true))
                }?.let(::extractHref)
            if (xhtmlHref != null) {
                val xhtmlPath = resolveRelativeZipPath(opfDir, xhtmlHref)
                val xhtmlEntry = findEntryByPath(xhtmlPath)
                if (xhtmlEntry != null) {
                    val xhtmlText = runCatching {
                        zf.getInputStream(xhtmlEntry).use { readZipEntryText(it, maxBytes = 64 * 1024) }
                    }.getOrNull()
                    if (!xhtmlText.isNullOrBlank()) {
                        val imgSrc = Regex("""(?:src|xlink:href|href)\s*=\s*["']([^"']+\.(?:jpe?g|png|webp|gif|bmp))["']""", RegexOption.IGNORE_CASE)
                            .find(xhtmlText)?.groupValues?.getOrNull(1)
                        if (!imgSrc.isNullOrBlank()) {
                            val xhtmlDir = xhtmlEntry.name.substringBeforeLast('/', "").takeIf { it.isNotBlank() }
                            findEntryByPath(resolveRelativeZipPath(xhtmlDir, imgSrc))?.let { return it }
                        }
                    }
                }
            }

            // 4. Image item in OPF manifest with cover/jacket/front/title in id or href
            val namedImageTag = items.firstOrNull { tag ->
                isImageItem(tag) && (
                    tag.contains("cover", ignoreCase = true) ||
                        tag.contains("jacket", ignoreCase = true) ||
                        tag.contains("front", ignoreCase = true) ||
                        tag.contains("title", ignoreCase = true)
                    )
            }
            namedImageTag?.let(::extractHref)?.let { href ->
                findEntryByPath(resolveRelativeZipPath(opfDir, href))?.let { return it }
            }

            // 5. First image declared in the OPF manifest (matches Moon+ Reader Pro fallback)
            val firstManifestImage = items.firstOrNull { tag ->
                isImageItem(tag) && !tag.contains("logo", ignoreCase = true) && !tag.contains("icon", ignoreCase = true)
            }
            firstManifestImage?.let(::extractHref)?.let { href ->
                findEntryByPath(resolveRelativeZipPath(opfDir, href))?.let { return it }
            }
        }

        // 6. Final archive fallback: named cover image, else first non-icon image in the archive
        return allEntries.firstOrNull {
            !it.isDirectory && isImageEntryName(it.name) && it.name.contains("cover", ignoreCase = true)
        } ?: allEntries.firstOrNull {
            !it.isDirectory && isImageEntryName(it.name) &&
                !it.name.contains("favicon", ignoreCase = true) &&
                !it.name.contains("logo", ignoreCase = true) &&
                !it.name.contains("icon", ignoreCase = true)
        }
    }

    private fun extractCoverOnlyFromUri(
        context: Context,
        uri: Uri,
        coverDir: File
    ): String? = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            val fdFile = File("/proc/self/fd/${pfd.fd}")
            if (!fdFile.exists()) return@runCatching null
            ZipFile(fdFile).use { zf ->
                val allEntries = zf.entries().asSequence().toList()
                var opfPath: String? = null
                val containerEntry = zf.getEntry("META-INF/container.xml")
                    ?: allEntries.firstOrNull { it.name.equals("META-INF/container.xml", ignoreCase = true) }
                if (containerEntry != null) {
                    val containerXml = zf.getInputStream(containerEntry).use { readZipEntryText(it, maxBytes = 64 * 1024) }
                    opfPath = Regex("""full-path\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                        .find(containerXml)?.groupValues?.getOrNull(1)
                }
                val opfEntry = (opfPath?.let { p -> zf.getEntry(p) ?: allEntries.firstOrNull { it.name.equals(p, ignoreCase = true) } })
                    ?: allEntries.firstOrNull { it.name.endsWith(".opf", ignoreCase = true) }
                val opfXml = opfEntry?.let { entry ->
                    opfPath = entry.name
                    zf.getInputStream(entry).use { readZipEntryText(it, maxBytes = 256 * 1024) }
                }
                val coverEntry = findBestCoverZipEntry(zf, allEntries, opfXml, opfPath) ?: return@use null
                val bytes = zf.getInputStream(coverEntry).use { readZipEntryBytes(it, maxBytes = 10 * 1024 * 1024) }
                if (bytes.isNotEmpty()) saveScaledCover(bytes, uri.toString(), coverDir) else null
            }
        }
    }.getOrNull()

    /**
     * Quietly upgrades legacy low-res or missed local EPUB covers to full lossless quality
     * in the background without requiring a manual folder rescan.
     */
    suspend fun upgradeLegacyEpubCoversIfNeeded(
        context: Context,
        repository: MediaRepository
    ) = withContext(Dispatchers.IO) {
        if (hasRunLegacyCoverUpgrade) return@withContext
        hasRunLegacyCoverUpgrade = true
        val allEpubs = runCatching { repository.getAllLocalEpubsOnce() }.getOrDefault(emptyList())
        val targets = allEpubs.filter { epub ->
            val p = epub.coverPath
            p.isNullOrBlank() || !p.contains("_hq.") || !File(p).exists()
        }
        if (targets.isEmpty()) return@withContext

        val coverDir = File(context.filesDir, "covers/epub").apply { mkdirs() }
        val gate = Semaphore(4)
        val updatedEpubs = mutableListOf<LocalEpubFileEntity>()
        val mediaCoverUpgrades = java.util.concurrent.ConcurrentHashMap<Long, String>()

        coroutineScope {
            targets.map { epub ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        val newPath = withTimeoutOrNull(PER_EPUB_TIMEOUT_MS) {
                            extractCoverOnlyFromUri(context, Uri.parse(epub.uri), coverDir)
                        } ?: return@withPermit
                        val oldPath = epub.coverPath
                        if (!oldPath.isNullOrBlank() && oldPath != newPath) {
                            runCatching { File(oldPath).delete() }
                            com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(oldPath)
                        }
                        synchronized(updatedEpubs) {
                            updatedEpubs.add(epub.copy(coverPath = newPath))
                        }
                        epub.mediaId?.let { mId -> mediaCoverUpgrades.putIfAbsent(mId, newPath) }
                    }
                }
            }.awaitAll()
        }

        if (updatedEpubs.isNotEmpty()) {
            repository.upsertLocalEpubs(updatedEpubs)
        }
        for ((mediaId, newPath) in mediaCoverUpgrades) {
            val media = repository.getMediaByIdOnce(mediaId) ?: continue
            val canUpgradeCover = media.coverUrl.isBlank() ||
                (media.coverUrl.contains("/covers/epub/") && media.coverUrl != newPath)
            if (canUpgradeCover) {
                repository.updateMedia(media.copy(coverUrl = newPath))
            }
        }
    }

    private fun saveScaledCover(bytes: ByteArray, key: String, coverDir: File): String? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
                .take(12).joinToString("") { "%02x".format(it) }
            val ext = when (bounds.outMimeType?.lowercase()) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> "jpg"
            }

            // Lossless zero-decode fast path: preserve exact original EPUB cover quality (identical to Moon+ Reader Pro)
            if (bounds.outWidth <= 1800 && bounds.outHeight <= 2600 && bytes.size <= 3_500_000) {
                val outFile = File(coverDir, "${digest}_hq.$ext")
                FileOutputStream(outFile).use { fos -> fos.write(bytes) }
                com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(outFile.absolutePath)
                return outFile.absolutePath
            }

            // Oversized image path: conservative downsample keeping high sharpness
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 1200 && bounds.outHeight / (sample * 2) >= 1800) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val finalBmp = if (decoded.width > 1800) {
                val targetH = ((decoded.height.toLong() * 1800L) / decoded.width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, 1800, targetH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }
            val outFile = File(coverDir, "${digest}_hq.jpg")
            FileOutputStream(outFile).use { fos ->
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 94, fos)
            }
            finalBmp.recycle()
            com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(outFile.absolutePath)
            outFile.absolutePath
        }.getOrNull()
    }
}
