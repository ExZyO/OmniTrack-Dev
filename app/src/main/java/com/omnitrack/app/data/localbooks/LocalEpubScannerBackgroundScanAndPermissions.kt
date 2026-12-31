package com.omnitrack.app.data.localbooks

import android.content.Context
import com.omnitrack.app.data.preferences.LocalBooksSettings
import com.omnitrack.app.data.preferences.LocalEpubFolderConfig
import com.omnitrack.app.data.repository.MediaRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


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

internal fun LocalEpubScanner.hasFolderReadPermissionImpl(context: Context, treeUriStr: String): Boolean {
    val target = treeUriStr.trim()
    if (target.isBlank()) return false
    return runCatching {
        context.contentResolver.persistedUriPermissions.any { perm ->
            perm.isReadPermission && perm.uri.toString() == target
        }
    }.getOrDefault(false)
}

internal fun LocalEpubScanner.startScanFoldersInBackgroundImpl(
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

internal suspend fun LocalEpubScanner.autoScanNewEpubsSilentlyImpl(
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

private fun showScanToastOnMain(context: Context, message: String) {
    // Callers may be on Dispatchers.IO; Toast.show() off the main thread crashes.
    android.os.Handler(android.os.Looper.getMainLooper()).post {
        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
    }
}

internal fun LocalEpubScanner.cancelScanNewEntriesImpl() {
    // Only the incremental task is cancellable here; never disturb a Settings full scan
    // that happens to share scanState.
    if (!com.omnitrack.app.data.sync.GlobalSyncStatusManager.isRunning(NEW_ENTRIES_SCAN_TASK_ID)) return
    // Bump generation first so the dying coroutine's late catch/completion cannot
    // clobber a restarted scan's state, then release the claim for an immediate restart.
    newEntriesScanGeneration.incrementAndGet()
    com.omnitrack.app.data.sync.GlobalSyncStatusManager.cancelTask(NEW_ENTRIES_SCAN_TASK_ID)
    newEntriesScanClaim.set(false)
    if (_scanState.value.isScanning) {
        _scanState.value = LocalEpubScanState(
            isScanning = false,
            statusText = "Scan cancelled",
            activeFolderId = null
        )
    }
}

/**
 * Incremental "Scan Library for New Entries": lists every configured local-book folder but
 * only parses/links/creates files whose URI is not already known (see scanFolder
 * newEntriesOnly). Never deletes, reparses, or updates known entries. Runs as a cancellable
 * GlobalSyncStatusManager task so the global banner shows progress and the Library button
 * (or banner) can cancel it; double-taps while any scan is running are ignored.
 */
internal fun LocalEpubScanner.startScanNewEntriesInBackgroundImpl(
    context: Context,
    folders: List<LocalEpubFolderConfig>,
    settings: LocalBooksSettings,
    repository: MediaRepository,
    prefManager: com.omnitrack.app.data.preferences.PreferenceManager
) {
    // Atomic claim first: two overlapping IO calls cannot both start a scan.
    if (!newEntriesScanClaim.compareAndSet(false, true)) return
    val generation = newEntriesScanGeneration.incrementAndGet()
    fun isCurrent() = newEntriesScanGeneration.get() == generation
    fun releaseClaim() { if (isCurrent()) newEntriesScanClaim.set(false) }
    if (_scanState.value.isScanning) { releaseClaim(); return }
    val appCtx = context.applicationContext
    if (folders.isEmpty()) {
        _scanState.value = LocalEpubScanState(
            isScanning = false,
            statusText = "No local book folders set up yet",
            activeFolderId = null
        )
        showScanToastOnMain(appCtx, "No local book folders set up — add one in Settings → Local Books, Reader & Audiobooks (Beta)")
        releaseClaim()
        return
    }
    val accessibleFolders = folders.filter { hasFolderReadPermission(appCtx, it.treeUri) }
    if (accessibleFolders.isEmpty()) {
        _scanState.value = LocalEpubScanState(
            isScanning = false,
            statusText = "Folder access needed — pick your Books folder to relink",
            activeFolderId = null
        )
        showScanToastOnMain(appCtx, "Folder access needed — pick your Books folder in Settings to relink")
        releaseClaim()
        return
    }
    val skippedNoPermCount = folders.size - accessibleFolders.size
    // NOTE: isScanning=true is written inside the launchTask lambda, not here: if
    // launchTask rejects a duplicate id (cancel -> immediate restart while the old
    // coroutine unwinds), no state was written, so the spinner cannot stick.
    val launched = com.omnitrack.app.data.sync.GlobalSyncStatusManager.launchTask(
        id = NEW_ENTRIES_SCAN_TASK_ID,
        label = "Scanning for new books",
        initialDetail = accessibleFolders.first().displayName,
        toastContext = appCtx
    ) { onProgress ->
        var totalCreated = 0
        var totalLinked = 0
        var foldersDone = 0
        try {
            if (isCurrent()) _scanState.value = LocalEpubScanState(
                isScanning = true,
                statusText = "Checking ${accessibleFolders.first().displayName} for new books...",
                activeFolderId = accessibleFolders.first().id
            )
            for (folder in accessibleFolders) {
                if (isCurrent()) _scanState.value = LocalEpubScanState(
                    isScanning = true,
                    statusText = "Checking ${folder.displayName} for new books...",
                    activeFolderId = folder.id
                )
                onProgress(folder.displayName, foldersDone.toFloat() / accessibleFolders.size)
                val result = scanFolder(
                    context = appCtx,
                    folder = folder,
                    settings = settings,
                    repository = repository,
                    newEntriesOnly = true,
                    onProgress = { msg ->
                        if (isCurrent()) _scanState.value = _scanState.value.copy(statusText = msg)
                        val fracMatch = Regex("(\\d+)\\s*/\\s*(\\d+)").find(msg)
                        val folderRatio = fracMatch?.let { m ->
                            val cur = m.groupValues[1].toFloatOrNull() ?: 0f
                            val tot = m.groupValues[2].toFloatOrNull() ?: 0f
                            if (tot > 0f) (cur / tot).coerceIn(0f, 1f) else null
                        }
                        val overall = if (folderRatio != null) {
                            (foldersDone + folderRatio) / accessibleFolders.size
                        } else {
                            foldersDone.toFloat() / accessibleFolders.size
                        }
                        onProgress(msg, overall.coerceIn(0f, 1f))
                    }
                )
                totalCreated += result.createdEntries
                totalLinked += result.linkedEntries
                foldersDone++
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
            // Completion state published inside try, before finally releases claim.
            val permSuffix = if (skippedNoPermCount > 0) " · $skippedNoPermCount folder(s) need access" else ""
            val summary = when {
                totalCreated == 0 && totalLinked == 0 -> "No new books found$permSuffix"
                totalLinked == 0 -> "Added $totalCreated new book${if (totalCreated == 1) "" else "s"}$permSuffix"
                totalCreated == 0 -> "Linked $totalLinked new book${if (totalLinked == 1) "" else "s"} to existing entries$permSuffix"
                else -> "Added $totalCreated new, linked $totalLinked book${if (totalLinked == 1) "" else "s"}$permSuffix"
            }
            if (isCurrent()) _scanState.value = LocalEpubScanState(isScanning = false, statusText = summary, activeFolderId = null)
            com.omnitrack.app.data.sync.GlobalSyncResult(
                taskId = NEW_ENTRIES_SCAN_TASK_ID,
                message = summary
            )
        } catch (e: CancellationException) {
            if (isCurrent()) _scanState.value = LocalEpubScanState(
                isScanning = false,
                statusText = "Scan cancelled — books already added were kept",
                activeFolderId = null
            )
            throw e
        } catch (e: Exception) {
            if (isCurrent()) _scanState.value = LocalEpubScanState(
                isScanning = false,
                statusText = "Scan failed — check folder access permission",
                activeFolderId = null
            )
            throw e
        } finally {
            releaseClaim()
        }
    }
    if (!launched) {
        // Duplicate task id rejected: lambda never ran, isScanning was never set
        // by this call, so nothing to restore; just release our claim.
        releaseClaim()
        return
    }
}
