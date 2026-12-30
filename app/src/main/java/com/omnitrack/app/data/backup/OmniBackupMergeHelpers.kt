package com.omnitrack.app.data.backup

import android.content.Context
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.ReaderPendingPositionEntity
import com.omnitrack.app.data.model.TrackingStatus
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Locale

internal data class BackupDumpPresence(
    val backupEpubs: List<LocalEpubFileEntity> = emptyList(),
    val parsedMediaCount: Int = 0,
    val parsedCategoryCount: Int = 0,
    val hasLocalEpubs: Boolean = false,
    val hasBookmarks: Boolean = false,
    val hasHighlights: Boolean = false,
    val hasSessions: Boolean = false,
    val hasPendingPositions: Boolean = false,
    val hasReplaceRules: Boolean = false,
    val hasAudiobooks: Boolean = false,
    val hasAudiobookBookmarks: Boolean = false
)

/**
 * Pure semantic pre-delete validator for REPLACE restores:
 * rejects missing dumps, checksum mismatches, blank checksums, empty dumps when the manifest
 * promises entries, or partial/truncated dumps whose parsed row counts fall short of the manifest.
 */
internal fun validateReplaceRestorePrecondition(
    dbDumpExists: Boolean,
    dbDumpSizeBytes: Long,
    expectedChecksumSha256: String,
    actualChecksumSha256: String,
    manifestMediaCount: Int,
    manifestCategoryCount: Int,
    parsedMediaCount: Int,
    parsedCategoryCount: Int
): String? {
    if (!dbDumpExists) {
        return "Full Replace aborted: database_dump.json is missing from the backup archive"
    }
    if (dbDumpSizeBytes < 10L) {
        return "Full Replace aborted: backup database dump is empty or truncated"
    }
    if (expectedChecksumSha256.isBlank()) {
        return "Full Replace requires a verified backup checksum — use Merge mode or create a new backup first"
    }
    if (!expectedChecksumSha256.equals(actualChecksumSha256, ignoreCase = true)) {
        return "Integrity check failed: database checksum does not match manifest"
    }
    if (manifestMediaCount > 0 && parsedMediaCount == 0) {
        return "Full Replace aborted: backup claims $manifestMediaCount entries but database dump contained none"
    }
    if (manifestMediaCount > 0 && parsedMediaCount < manifestMediaCount) {
        return "Full Replace aborted: backup database dump is incomplete ($parsedMediaCount of $manifestMediaCount entries)"
    }
    if (manifestCategoryCount > 0 && parsedCategoryCount < manifestCategoryCount) {
        return "Full Replace aborted: backup categories are incomplete ($parsedCategoryCount of $manifestCategoryCount categories)"
    }
    return null
}

internal suspend fun prescanBackupDumpImpl(
    dbFileToRestore: File,
    json: Json
): BackupDumpPresence {
    val backupEpubs = ArrayList<LocalEpubFileEntity>()
    var parsedMediaCount = 0
    var parsedCategoryCount = 0
    var hasLocalEpubs = false
    var hasBookmarks = false
    var hasHighlights = false
    var hasSessions = false
    var hasPendingPositions = false
    var hasReplaceRules = false
    var hasAudiobooks = false
    var hasAudiobookBookmarks = false
    BufferedReader(InputStreamReader(FileInputStream(dbFileToRestore), StandardCharsets.UTF_8), 32 * 1024).use { reader ->
        OmniDatabaseJsonStreamReader.streamObjectOfArrays(reader, onArrayEnd = {}) { field, rawElem ->
            when (field) {
                "mediaItems" -> parsedMediaCount++
                "categories" -> parsedCategoryCount++
                "localEpubFiles" -> {
                    hasLocalEpubs = true
                    backupEpubs += json.decodeFromString(LocalEpubFileEntity.serializer(), rawElem)
                }
                "readerBookmarks" -> hasBookmarks = true
                "readerHighlights" -> hasHighlights = true
                "readerSessions" -> hasSessions = true
                "readerPendingPositions" -> hasPendingPositions = true
                "readerReplaceRules" -> hasReplaceRules = true
                "localAudiobooks" -> hasAudiobooks = true
                "audiobookBookmarks" -> hasAudiobookBookmarks = true
            }
        }
    }
    return BackupDumpPresence(
        backupEpubs = backupEpubs,
        parsedMediaCount = parsedMediaCount,
        parsedCategoryCount = parsedCategoryCount,
        hasLocalEpubs = hasLocalEpubs,
        hasBookmarks = hasBookmarks,
        hasHighlights = hasHighlights,
        hasSessions = hasSessions,
        hasPendingPositions = hasPendingPositions,
        hasReplaceRules = hasReplaceRules,
        hasAudiobooks = hasAudiobooks,
        hasAudiobookBookmarks = hasAudiobookBookmarks
    )
}

internal fun mergeMediaItemForRestoreImpl(
    existing: MediaItemEntity,
    incoming: MediaItemEntity,
    includeCustomArtwork: Boolean,
    mappedEpubUri: String?
): MediaItemEntity {
    val localNewer = existing.lastUpdated >= incoming.lastUpdated
    val mergedCategories = (
        existing.categoryNames.split(",").map { it.trim() } +
            incoming.categoryNames.split(",").map { it.trim() }
        )
        .filter { it.isNotBlank() }
        .distinctBy { it.lowercase(Locale.ROOT) }
        .joinToString(", ")

    val mergedStatus = if (localNewer) existing.status else incoming.status
    val mergedProgress = if (localNewer) {
        if (existing.currentProgress > 0.0 || existing.status != TrackingStatus.PLAN_TO_TRACK) {
            existing.currentProgress
        } else {
            incoming.currentProgress
        }
    } else {
        maxOf(existing.currentProgress, incoming.currentProgress)
    }
    val mergedRating = if (localNewer) {
        existing.userRating ?: incoming.userRating
    } else {
        incoming.userRating ?: existing.userRating
    }
    val mergedPersonalNotes = if (localNewer) {
        existing.personalNotes?.takeIf { it.isNotBlank() } ?: incoming.personalNotes
    } else {
        incoming.personalNotes?.takeIf { it.isNotBlank() } ?: existing.personalNotes
    }
    val mergedCoverPath = when {
        !includeCustomArtwork -> existing.customCoverPath
        localNewer -> existing.customCoverPath ?: incoming.customCoverPath
        else -> incoming.customCoverPath ?: existing.customCoverPath
    }
    val mergedBannerPath = when {
        !includeCustomArtwork -> existing.customBannerPath
        localNewer -> existing.customBannerPath ?: incoming.customBannerPath
        else -> incoming.customBannerPath ?: existing.customBannerPath
    }

    val primary = if (localNewer) existing else incoming
    val secondary = if (localNewer) incoming else existing

    return primary.copy(
        id = existing.id,
        title = primary.title.ifBlank { secondary.title },
        nativeTitle = primary.nativeTitle?.takeIf { it.isNotBlank() } ?: secondary.nativeTitle,
        synopsis = primary.synopsis?.takeIf { it.isNotBlank() } ?: secondary.synopsis,
        coverUrl = primary.coverUrl.ifBlank { secondary.coverUrl },
        bannerUrl = primary.bannerUrl?.takeIf { it.isNotBlank() } ?: secondary.bannerUrl,
        status = mergedStatus,
        currentProgress = mergedProgress,
        totalProgress = primary.totalProgress?.takeIf { it > 0.0 } ?: secondary.totalProgress,
        volumesProgress = maxOf(existing.volumesProgress, incoming.volumesProgress),
        playtimeHours = maxOf(existing.playtimeHours, incoming.playtimeHours),
        rewatchCount = maxOf(existing.rewatchCount, incoming.rewatchCount),
        userRating = mergedRating,
        personalNotes = mergedPersonalNotes,
        isFavorite = existing.isFavorite || incoming.isFavorite,
        categoryNames = mergedCategories,
        startedAtMs = primary.startedAtMs ?: secondary.startedAtMs,
        finishedAtMs = primary.finishedAtMs ?: secondary.finishedAtMs,
        anilistId = existing.anilistId ?: incoming.anilistId,
        malId = existing.malId ?: incoming.malId,
        traktId = existing.traktId ?: incoming.traktId,
        simklId = existing.simklId ?: incoming.simklId,
        tmdbId = existing.tmdbId ?: incoming.tmdbId,
        imdbId = existing.imdbId?.takeIf { it.isNotBlank() } ?: incoming.imdbId,
        vndbId = existing.vndbId?.takeIf { it.isNotBlank() } ?: incoming.vndbId,
        comickId = existing.comickId?.takeIf { it.isNotBlank() } ?: incoming.comickId,
        hardcoverId = existing.hardcoverId?.takeIf { it.isNotBlank() } ?: incoming.hardcoverId,
        mangadexId = existing.mangadexId?.takeIf { it.isNotBlank() } ?: incoming.mangadexId,
        bangumiId = existing.bangumiId ?: incoming.bangumiId,
        igdbId = existing.igdbId ?: incoming.igdbId,
        steamAppId = existing.steamAppId ?: incoming.steamAppId,
        openLibraryId = existing.openLibraryId?.takeIf { it.isNotBlank() } ?: incoming.openLibraryId,
        isbn = existing.isbn?.takeIf { it.isNotBlank() } ?: incoming.isbn,
        comicVineId = existing.comicVineId ?: incoming.comicVineId,
        metronId = existing.metronId ?: incoming.metronId,
        mangaUpdatesId = existing.mangaUpdatesId?.takeIf { it.isNotBlank() } ?: incoming.mangaUpdatesId,
        kitsuId = existing.kitsuId ?: incoming.kitsuId,
        chimanewMangaId = existing.chimanewMangaId ?: incoming.chimanewMangaId,
        localEpubUri = existing.localEpubUri ?: mappedEpubUri,
        customCoverPath = mergedCoverPath,
        customBannerPath = mergedBannerPath,
        lastUpdated = maxOf(existing.lastUpdated, incoming.lastUpdated)
    )
}

internal fun mergeLocalEpubForRestoreImpl(
    existing: LocalEpubFileEntity?,
    incoming: LocalEpubFileEntity,
    targetUri: String,
    resolvedFolderId: String,
    resolvedReadablePath: String?,
    resolvedMediaId: Long?,
    restoreMode: BackupRestoreMode
): LocalEpubFileEntity {
    val base = incoming.copy(
        uri = targetUri,
        folderId = resolvedFolderId,
        readablePath = resolvedReadablePath,
        mediaId = resolvedMediaId
    )
    if (restoreMode != BackupRestoreMode.MERGE || existing == null) return base
    val keepLocalProgress = existing.manualProgressLocked ||
        existing.readerLastOpenedMs > incoming.readerLastOpenedMs
    return if (keepLocalProgress) {
        base.copy(
            readerChapterIndex = existing.readerChapterIndex,
            readerBlockIndex = existing.readerBlockIndex,
            readerScrollOffsetPx = existing.readerScrollOffsetPx,
            readerProgressPercent = existing.readerProgressPercent,
            readerLastOpenedMs = existing.readerLastOpenedMs,
            readerLocatorJson = existing.readerLocatorJson ?: incoming.readerLocatorJson,
            progressMode = existing.progressMode,
            chapterOffset = existing.chapterOffset,
            manualProgressLocked = existing.manualProgressLocked,
            isPinned = existing.isPinned || incoming.isPinned,
            manualSortOrder = existing.manualSortOrder ?: incoming.manualSortOrder,
            coverPath = existing.coverPath ?: incoming.coverPath
        )
    } else {
        base.copy(
            isPinned = existing.isPinned || incoming.isPinned,
            manualSortOrder = incoming.manualSortOrder ?: existing.manualSortOrder,
            coverPath = incoming.coverPath ?: existing.coverPath
        )
    }
}

internal fun mergeLocalAudiobookForRestoreImpl(
    existing: LocalAudiobookEntity?,
    incoming: LocalAudiobookEntity,
    resolvedMediaId: Long?,
    resolvedEpubUri: String?,
    restoreMode: BackupRestoreMode
): LocalAudiobookEntity {
    val base = incoming.copy(
        mediaId = resolvedMediaId,
        epubUri = resolvedEpubUri
    )
    if (restoreMode != BackupRestoreMode.MERGE || existing == null) return base
    val keepLocalProgress = existing.lastPlayedMs > incoming.lastPlayedMs
    return if (keepLocalProgress) {
        base.copy(
            positionMs = existing.positionMs,
            chapterIndex = existing.chapterIndex,
            lastPlayedMs = existing.lastPlayedMs,
            playbackSpeed = existing.playbackSpeed,
            mediaId = existing.mediaId ?: resolvedMediaId,
            epubUri = existing.epubUri ?: resolvedEpubUri,
            coverPath = existing.coverPath ?: incoming.coverPath
        )
    } else {
        base.copy(
            mediaId = resolvedMediaId ?: existing.mediaId,
            epubUri = resolvedEpubUri ?: existing.epubUri,
            coverPath = incoming.coverPath ?: existing.coverPath
        )
    }
}

internal fun commitStagedRestoreFilesImpl(
    stagedDir: File?,
    restoreMode: BackupRestoreMode,
    customDir: File,
    epubCoverDir: File,
    audiobookCoverDir: File,
    readerNoteImagesDir: File,
    cacheDir: File,
    filesDir: File
): Pair<Int, HashMap<String, File>> {
    val committedCustomByName = HashMap<String, File>()
    if (stagedDir == null || !stagedDir.exists()) return 0 to committedCustomByName
    var committedCount = 0

    fun moveOrCopyFile(src: File, dst: File) {
        dst.parentFile?.mkdirs()
        if (dst.exists()) dst.delete()
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
    }

    File(stagedDir, "custom").listFiles()?.filter { it.isFile }?.forEach { staged ->
        val requested = File(customDir, staged.name)
        val target = if (restoreMode == BackupRestoreMode.MERGE && requested.exists()) {
            val ext = requested.extension.takeIf { it.isNotBlank() }?.let { ".$it" }.orEmpty()
            File(customDir, "${requested.nameWithoutExtension}_restore_${System.currentTimeMillis()}$ext")
        } else {
            requested
        }
        moveOrCopyFile(staged, target)
        committedCustomByName[staged.name] = target
        committedCount++
    }

    File(stagedDir, "epub").listFiles()?.filter { it.isFile }?.forEach { staged ->
        val target = File(epubCoverDir, staged.name)
        if (restoreMode == BackupRestoreMode.REPLACE || !target.exists()) {
            moveOrCopyFile(staged, target)
        }
        committedCount++
    }

    File(stagedDir, "audiobooks").listFiles()?.filter { it.isFile }?.forEach { staged ->
        val target = File(audiobookCoverDir, staged.name)
        if (restoreMode == BackupRestoreMode.REPLACE || !target.exists()) {
            moveOrCopyFile(staged, target)
        }
        committedCount++
    }

    File(stagedDir, "note_images").listFiles()?.filter { it.isFile }?.forEach { staged ->
        val target = File(readerNoteImagesDir, staged.name)
        if (restoreMode == BackupRestoreMode.REPLACE || !target.exists()) {
            moveOrCopyFile(staged, target)
        }
        committedCount++
    }

    File(stagedDir, "cache").listFiles()?.filter { it.isFile }?.forEach { staged ->
        val target = File(cacheDir, staged.name)
        if (restoreMode == BackupRestoreMode.REPLACE || !target.exists()) {
            moveOrCopyFile(staged, target)
        }
        committedCount++
    }

    File(stagedDir, "sidecars").listFiles()?.filter { it.isFile }?.forEach { staged ->
        if (staged.name == "chimanew_duplicates_cache.json" || staged.name == "moon_shelf_books.json") {
            runCatching {
                val target = File(filesDir, staged.name)
                if (restoreMode == BackupRestoreMode.REPLACE || !target.exists()) {
                    moveOrCopyFile(staged, target)
                }
            }
        }
    }

    return committedCount to committedCustomByName
}

internal data class BackupEpubMappingContext(
    val targetEpubByUri: Map<String, LocalEpubFileEntity>,
    val backupEpubByUri: Map<String, LocalEpubFileEntity>,
    val backupLocalBookMediaIds: Set<Long>,
    val backupEpubUriToTargetUri: MutableMap<String, String>,
    val backupEpubUriToTargetFolderId: MutableMap<String, String>
)

internal fun OmniBackupManager.buildBackupEpubMappingImpl(
    context: Context,
    backupEpubs: List<LocalEpubFileEntity>,
    targetEpubsBeforeRestore: List<LocalEpubFileEntity>
): BackupEpubMappingContext {
    fun epubPathKey(epub: LocalEpubFileEntity): String = restoreEpubPathKeyImpl(epub = epub)
    val targetEpubsByPath = targetEpubsBeforeRestore.groupBy(::epubPathKey)
    val targetEpubsByNameSize = targetEpubsBeforeRestore.groupBy {
        "${android.net.Uri.decode(it.fileName.substringAfterLast('/')).trim().lowercase(Locale.ROOT)}|${it.fileSizeBytes}"
    }
    val targetEpubByUri = targetEpubsBeforeRestore.associateBy { it.uri }
    val backupEpubByUri = backupEpubs.associateBy { it.uri }
    val backupLocalBookMediaIds = backupEpubs.mapNotNullTo(HashSet()) { it.mediaId }
    val backupEpubUriToTargetUri = backupEpubs.mapNotNull { source ->
        val exact = targetEpubsByPath[epubPathKey(source)].orEmpty().singleOrNull()
        val fallback = if (exact == null) {
            targetEpubsByNameSize["${android.net.Uri.decode(source.fileName.substringAfterLast('/')).trim().lowercase(Locale.ROOT)}|${source.fileSizeBytes}"].orEmpty().singleOrNull()
        } else null
        (exact ?: fallback)?.let { target -> source.uri to target.uri }
    }.toMap().toMutableMap()
    val backupEpubUriToTargetFolderId = backupEpubs.mapNotNull { source ->
        val target = targetEpubsByPath[epubPathKey(source)].orEmpty().singleOrNull()
            ?: targetEpubsByNameSize["${android.net.Uri.decode(source.fileName.substringAfterLast('/')).trim().lowercase(Locale.ROOT)}|${source.fileSizeBytes}"].orEmpty().singleOrNull()
        target?.let { source.uri to it.folderId }
    }.toMap().toMutableMap()
    val duplicateTargetFileNames = targetEpubsBeforeRestore
        .groupBy { com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(it.fileName) }
        .filterValues { it.size > 1 }
        .keys
    val duplicateBackupFileNames = backupEpubs
        .groupBy { com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(it.fileName) }
        .filterValues { it.size > 1 }
        .keys
    backupEpubs.forEach { source ->
        if (source.uri !in backupEpubUriToTargetUri) {
            restoreResolveReadableEpubInGrantedTreesImpl(
                context = context,
                source = source,
                duplicateTargetFileNames = duplicateTargetFileNames,
                duplicateBackupFileNames = duplicateBackupFileNames
            )?.let { (readableUri, folderId) ->
                backupEpubUriToTargetUri[source.uri] = readableUri
                backupEpubUriToTargetFolderId[source.uri] = folderId
            }
        }
    }
    return BackupEpubMappingContext(
        targetEpubByUri = targetEpubByUri,
        backupEpubByUri = backupEpubByUri,
        backupLocalBookMediaIds = backupLocalBookMediaIds,
        backupEpubUriToTargetUri = backupEpubUriToTargetUri,
        backupEpubUriToTargetFolderId = backupEpubUriToTargetFolderId
    )
}

internal fun LocalEpubFileEntity.toPendingEpubRelinkEntry(resolvedMediaId: Long): PendingEpubRelinkEntry =
    PendingEpubRelinkEntry(
        mediaId = resolvedMediaId,
        fileName = fileName,
        displayTitle = displayTitle,
        seriesTitle = seriesTitle,
        readablePath = readablePath,
        oldUri = uri,
        readerChapterIndex = readerChapterIndex,
        readerBlockIndex = readerBlockIndex,
        readerScrollOffsetPx = readerScrollOffsetPx,
        readerProgressPercent = readerProgressPercent,
        readerLastOpenedMs = readerLastOpenedMs,
        readerLocatorJson = readerLocatorJson,
        progressMode = progressMode,
        chapterOffset = chapterOffset,
        manualProgressLocked = manualProgressLocked,
        readerEngineOverride = readerEngineOverride,
        isPinned = isPinned,
        moonProgressPercent = moonProgressPercent,
        moonChapterIndex = moonChapterIndex,
        moonLastReadMs = moonLastReadMs
    )

internal fun LocalEpubFileEntity.toPendingReaderPositionOrNull(): ReaderPendingPositionEntity? {
    val normKey = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(fileName)
    if (normKey.isBlank() || (readerProgressPercent <= 0f && readerChapterIndex <= 0 && readerLocatorJson.isNullOrBlank())) {
        return null
    }
    return ReaderPendingPositionEntity(
        normalizedFileName = normKey,
        chapterIndex = readerChapterIndex,
        charOffset = readerBlockIndex,
        progressPercent = readerProgressPercent,
        updatedAtMs = readerLastOpenedMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
        locatorJson = readerLocatorJson
    )
}
