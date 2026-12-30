package com.omnitrack.app.data.reader

import com.omnitrack.app.data.backup.PendingEpubRelinkEntry
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.localbooks.LocalEpubScanner
import com.omnitrack.app.data.localbooks.MoonReaderSyncParser
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val TREE_NATURAL_NUM_REGEX = Regex("""(\d+|\D+)""")

internal fun treeNaturalSortKey(input: String): String {
    val lower = input.lowercase()
    return TREE_NATURAL_NUM_REGEX.findAll(lower).joinToString("") { m ->
        val tok = m.value
        if (tok.isNotEmpty() && tok[0].isDigit()) tok.padStart(10, '0') else tok
    }
}

internal class LocalBookImportSession(
    val rootFolderId: String,
    val repository: MediaRepository,
    val existingById: Map<Long, MediaItemEntity>,
    val existingEpubsByUri: Map<String, LocalEpubFileEntity>,
    val existingByExactPath: HashMap<String, MediaItemEntity>,
    val moonTitlesByKey: Map<String, String>,
    val pendingRelinks: List<PendingEpubRelinkEntry>,
    val selectedFiles: List<ScannedBookFile>,
    val onProgress: (Int, Int, String) -> Unit
) {
    private val mediaIdsWithExistingEpub = existingEpubsByUri.values.mapNotNullTo(HashSet()) { it.mediaId }
    private val relinkByPath = HashMap<String, PendingEpubRelinkEntry>()
    private val relinkByFileName = HashMap<String, PendingEpubRelinkEntry>()
    private val relinkByStem = HashMap<String, PendingEpubRelinkEntry>()
    private val relinkFileNameCounts = HashMap<String, Int>()
    private val relinkStemCounts = HashMap<String, Int>()
    private val selectedFileNameCounts = HashMap<String, Int>()
    private val selectedStemCounts = HashMap<String, Int>()

    val claimedMediaIds = HashSet<Long>()
    val claimedRelinkMediaIds = HashSet<Long>()
    val claimedRelinkFileNamesLower = HashSet<String>()
    val allEntitiesToUpsert = ArrayList<LocalEpubFileEntity>(selectedFiles.size)
    val coversToExtract = ArrayList<Pair<Long, String>>()
    var createdEntries = 0
    var importedFiles = 0
    private var lastProgressEmitMs = 0L

    init {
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
        for (f in selectedFiles) {
            val fnLower = f.fileName.trim().lowercase()
            if (fnLower.isNotBlank()) selectedFileNameCounts[fnLower] = (selectedFileNameCounts[fnLower] ?: 0) + 1
            val stem = ReaderBackupLineParsers.normalizeAlphanumericStem(f.fileName)
            if (stem.isNotBlank()) selectedStemCounts[stem] = (selectedStemCounts[stem] ?: 0) + 1
        }
    }

    fun resolveMoonRenamedTitle(fileName: String): String? {
        if (moonTitlesByKey.isEmpty()) return null
        val exact = ReaderBackupLineParsers.normalizeFileNameKey(fileName)
        val stem = ReaderBackupLineParsers.normalizeAlphanumericStem(fileName)
        return moonTitlesByKey[exact] ?: moonTitlesByKey[stem]
    }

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

    suspend fun emitProgressIfDue(fileName: String) {
        importedFiles++
        val total = selectedFiles.size
        val now = System.currentTimeMillis()
        if (now - lastProgressEmitMs >= 80L || importedFiles == total) {
            lastProgressEmitMs = now
            withContext(Dispatchers.Main.immediate) { onProgress(importedFiles, total, fileName) }
        }
    }

    suspend fun importSingleDirectFile(folderTitle: String, file: ScannedBookFile) {
        val fileStemTitle = file.fileName.substringBeforeLast('.').trim().ifBlank { file.fileName }
        val moonRenamedTitle = resolveMoonRenamedTitle(file.fileName)
        val cleanDisplay = moonRenamedTitle ?: fileStemTitle
        val volToken = LocalEpubScanner.extractVolumeToken(fileStemTitle)
        val exactPathKey = file.relativePath.trim().lowercase()
        val strictFileKey = "${folderTitle.trim().lowercase()}||${file.fileName.trim().lowercase()}"
        val existingByUri = existingEpubsByUri[file.uri]
        val relink = if (existingByUri == null) findPendingRelink(file) else null
        val candidateExisting = existingByUri?.mediaId?.let { existingById[it] }
            ?: relink?.mediaId?.let { existingById[it] }
            ?: existingByExactPath[exactPathKey]
            ?: existingByExactPath[strictFileKey]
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
            if (file.extension == "epub") coversToExtract.add(existing.id to file.uri)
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
            if (file.extension == "epub") coversToExtract.add(insertedId to file.uri)
            insertedId
        }
        emitProgressIfDue(file.fileName)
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
    }

    suspend fun importFolderGroupedFiles(folderTitle: String, files: List<ScannedBookFile>) {
        val parentGroupId = repository.createOrGetLibraryGroup(name = folderTitle, parentGroupId = null)
        val directMediaIds = ArrayList<Long>()
        val childGroupMediaIds = LinkedHashMap<Long, MutableList<Long>>()

        for (file in files) {
            val fileStemTitle = file.fileName.substringBeforeLast('.').trim().ifBlank { file.fileName }
            val moonRenamedTitle = resolveMoonRenamedTitle(file.fileName)
            val cleanDisplay = moonRenamedTitle ?: fileStemTitle
            val volToken = LocalEpubScanner.extractVolumeToken(fileStemTitle)
            val exactPathKey = file.relativePath.trim().lowercase()
            val subKey = file.subfolderGroup?.trim()?.lowercase().orEmpty()
            val strictFileKey = "${folderTitle.trim().lowercase()}|$subKey|${file.fileName.trim().lowercase()}"
            val existingByUri = existingEpubsByUri[file.uri]
            val relink = if (existingByUri == null) findPendingRelink(file) else null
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
                        existing.copy(localEpubUri = file.uri, localEpubFolderId = existing.localEpubFolderId ?: rootFolderId)
                    )
                }
                if (file.extension == "epub") coversToExtract.add(existing.id to file.uri)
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
                if (file.extension == "epub") coversToExtract.add(insertedId to file.uri)
                insertedId
            }

            val subPath = file.subfolderGroup?.trim().orEmpty()
            if (subPath.isNotBlank()) {
                var curParentId = parentGroupId
                subPath.split('/').map { it.trim() }.filter { it.isNotBlank() }.forEach { seg ->
                    curParentId = repository.createOrGetLibraryGroup(name = seg, parentGroupId = curParentId)
                }
                childGroupMediaIds.getOrPut(curParentId) { mutableListOf() }.add(mediaId)
            } else {
                directMediaIds.add(mediaId)
            }

            emitProgressIfDue(file.fileName)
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

internal suspend fun applyMoonGroupOrderIfNeeded(
    repository: MediaRepository,
    prefManager: PreferenceManager?,
    moonGroupOrder: Map<String, List<String>>,
    allEntitiesToUpsert: List<LocalEpubFileEntity>
) {
    if (moonGroupOrder.isEmpty() || prefManager == null) return
    val allGroups = repository.getAllLibraryGroupsOnce()
    val allMemberships = repository.getAllLibraryGroupMemberships().first()
    val epubsByMedia = allEntitiesToUpsert.groupBy { it.mediaId }
    for (grp in allGroups) {
        val orderKeys = moonGroupOrder[grp.name]
            ?: moonGroupOrder.entries.firstOrNull { it.key.equals(grp.name, ignoreCase = true) }?.value
            ?: continue
        val memberIds = allMemberships.filter { it.groupId == grp.id }.map { it.mediaId }.distinct()
        if (memberIds.size <= 1) continue
        val indexByKey = orderKeys.withIndex().associate { (i, k) -> k to i }
        val sortedIds = memberIds.sortedBy { mId ->
            val keys = epubsByMedia[mId].orEmpty().flatMap { e ->
                listOf(
                    MoonReaderSyncParser.normalizeMoonBookKey(e.fileName),
                    MoonReaderSyncParser.normalizeMoonBookKey(e.displayTitle)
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
