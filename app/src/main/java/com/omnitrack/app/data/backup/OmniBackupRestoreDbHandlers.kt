package com.omnitrack.app.data.backup

import android.content.Context
import androidx.room.withTransaction
import com.omnitrack.app.data.db.OmniTrackDatabase
import com.omnitrack.app.data.db.entity.AudiobookBookmarkEntity
import com.omnitrack.app.data.db.entity.BookEntryEntity
import com.omnitrack.app.data.db.entity.BookQuoteEntity
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.ComicIssueEntity
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.GameEntryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.db.entity.ReaderPendingPositionEntity
import com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity
import com.omnitrack.app.data.db.entity.ReaderSessionEntity
import com.omnitrack.app.data.db.entity.SeasonMetaEntity
import com.omnitrack.app.data.db.entity.SyncQueueEntity
import com.omnitrack.app.data.db.entity.VnRouteEntity
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Locale

internal suspend fun restoreDatabaseDumpTransactionImpl(
    context: Context,
    database: OmniTrackDatabase,
    json: Json,
    dbFileToRestore: File,
    dumpPresence: BackupDumpPresence,
    options: BackupModuleOptions,
    restoreMode: BackupRestoreMode,
    stagedFilesDir: File?,
    readerNoteImagesDir: File,
    pendingRelinks: MutableList<PendingEpubRelinkEntry>
): BackupDbRestoreSummary {
    val targetEpubsBeforeRestore = database.localEpubDao().getAllOnce()
    val epubMapCtx = OmniBackupManager.buildBackupEpubMappingImpl(context, dumpPresence.backupEpubs, targetEpubsBeforeRestore)
    var summary = BackupDbRestoreSummary(0, 0, 0, 0, emptyMap())
    database.withTransaction {
        clearBackupTablesForReplaceIfNeeded(
            database = database,
            options = options,
            restoreMode = restoreMode,
            dumpPresence = dumpPresence
        )
        val state = createBackupDbRestoreState(
            context = context,
            database = database,
            options = options,
            restoreMode = restoreMode,
            dumpPresence = dumpPresence,
            targetEpubsBeforeRestore = targetEpubsBeforeRestore,
            epubMapCtx = epubMapCtx,
            stagedFilesDir = stagedFilesDir,
            readerNoteImagesDir = readerNoteImagesDir,
            pendingRelinks = pendingRelinks
        )
        BufferedReader(InputStreamReader(FileInputStream(dbFileToRestore), StandardCharsets.UTF_8), 32 * 1024).use { reader ->
            OmniDatabaseJsonStreamReader.streamObjectOfArrays(
                reader = reader,
                onArrayEnd = { state.handleArrayEnd(it) }
            ) { field, rawElem ->
                when (field) {
                    "categories", "libraryGroups", "mediaItems", "libraryGroupItems", "syncQueue" ->
                        handleCoreBackupField(state, json, field, rawElem)
                    "episodeProgress", "comicIssues", "fanficChapters", "vnRoutes",
                    "gameEntries", "bookEntries", "bookQuotes", "seasonMeta" ->
                        handleSubEntryBackupField(state, json, field, rawElem)
                    else ->
                        handleReaderAndAudioBackupField(state, json, field, rawElem)
                }
            }
        }
        state.flushAllFinalBuffers()
        summary = state.toSummary()
    }
    return summary
}

private suspend fun handleCoreBackupField(
    state: BackupDbRestoreState,
    json: Json,
    field: String,
    rawElem: String
) {
    val options = state.options
    val restoreMode = state.restoreMode
    val database = state.database
    when (field) {
        "categories" -> if (options.includeLibrary) {
            val source = json.decodeFromString(CategoryEntity.serializer(), rawElem)
            val existing = if (restoreMode == BackupRestoreMode.MERGE) {
                database.categoryDao().getAllCategories().first().firstOrNull {
                    it.name.trim().equals(source.name.trim(), true)
                }
            } else null
            val id = existing?.id ?: if (restoreMode == BackupRestoreMode.MERGE) {
                database.categoryDao().insertCategory(source.copy(id = 0L))
            } else source.id
            if (restoreMode == BackupRestoreMode.MERGE) {
                if (existing != null) database.categoryDao().updateCategory(source.copy(id = id))
            } else state.categoryBuf.add(source.copy(id = id))
            state.backupCategoryIdToTargetId[source.id] = id
            state.restoredCategoryCount++
            state.flushIfFull(state.categoryBuf) { database.categoryDao().insertAll(it) }
        }
        "libraryGroups" -> if (options.includeLibrary) {
            state.groupBuf.add(json.decodeFromString(LibraryGroupEntity.serializer(), rawElem))
        }
        "mediaItems" -> if (options.includeLibrary || options.includeSubEntries) {
            val source = json.decodeFromString(MediaItemEntity.serializer(), rawElem)
            val isLocalBook = source.localEpubUri != null || source.id in state.epubMapCtx.backupLocalBookMediaIds
            val mappedEpubUri = source.localEpubUri?.let { rawUri ->
                state.epubMapCtx.backupEpubUriToTargetUri[rawUri]
                    ?: rawUri.takeIf { restoreMode == BackupRestoreMode.REPLACE && state.canReadUri(it) }
                    ?: rawUri.takeIf { state.targetByLocalUri.containsKey(it) }
            }
            val matched = if (restoreMode == BackupRestoreMode.MERGE) {
                OmniBackupManager.findMergeTargetMedia(
                    source = source,
                    isLocalBook = isLocalBook,
                    mappedEpubUri = mappedEpubUri,
                    targetMediaForLookup = state.targetMediaForLookup,
                    targetByLocalUri = state.targetByLocalUri,
                    claimedTargetIds = state.claimedMergeTargetMediaIds
                )
            } else null
            val targetId = if (matched != null) matched.id else if (options.includeLibrary && restoreMode == BackupRestoreMode.MERGE) {
                database.mediaDao().insertMedia(source.copy(id = 0L, localEpubUri = mappedEpubUri))
            } else source.id
            if (restoreMode == BackupRestoreMode.MERGE && (options.includeLibrary || matched != null)) {
                state.claimedMergeTargetMediaIds.add(targetId)
            }
            if (options.includeLibrary) {
                val imported = if (matched != null && restoreMode == BackupRestoreMode.MERGE) {
                    mergeMediaItemForRestoreImpl(
                        existing = matched,
                        incoming = source,
                        includeCustomArtwork = options.includeCustomArtwork,
                        mappedEpubUri = mappedEpubUri
                    )
                } else {
                    source.copy(
                        id = targetId,
                        localEpubUri = matched?.localEpubUri ?: mappedEpubUri,
                        customCoverPath = if (!options.includeCustomArtwork && matched != null) matched.customCoverPath else source.customCoverPath,
                        customBannerPath = if (!options.includeCustomArtwork && matched != null) matched.customBannerPath else source.customBannerPath
                    )
                }
                if (matched != null) database.mediaDao().updateMedia(imported)
                else if (restoreMode == BackupRestoreMode.REPLACE) database.mediaDao().insertMedia(imported)
                if (restoreMode == BackupRestoreMode.MERGE) {
                    state.targetMediaForLookup.removeAll { it.id == targetId }
                    state.targetMediaForLookup.add(imported)
                    imported.localEpubUri?.let { state.targetByLocalUri[it] = imported }
                }
            }
            if (options.includeLibrary || matched != null) state.backupMediaIdToTargetId[source.id] = targetId
            if (options.includeLibrary) {
                state.restoredMediaIds.add(targetId)
                state.restoredMediaCount++
            }
        }
        "libraryGroupItems" -> if (options.includeLibrary) {
            val source = json.decodeFromString(LibraryGroupItemEntity.serializer(), rawElem)
            val mappedMediaId = state.backupMediaIdToTargetId[source.mediaId]
            val mappedGroupId = state.backupGroupIdToTargetId[source.groupId]
            if (restoreMode == BackupRestoreMode.MERGE && (mappedMediaId == null || mappedGroupId == null)) {
                state.skippedOrphanGroupItems++
            } else {
                state.groupItemBuf.add(
                    source.copy(
                        mediaId = mappedMediaId ?: source.mediaId,
                        groupId = mappedGroupId ?: source.groupId
                    )
                )
                state.flushGroupItemsFiltered(force = false)
            }
        }
        "syncQueue" -> if (options.includeLibrary) {
            val source = json.decodeFromString(SyncQueueEntity.serializer(), rawElem)
            val targetId = state.backupMediaIdToTargetId[source.mediaId]
            if (targetId != null) {
                val row = source.copy(id = 0L, mediaId = targetId)
                if (state.syncKeys.add("${row.mediaId}|${row.trackerType}|${row.action}|${row.timestamp}")) {
                    database.syncQueueDao().enqueue(row)
                }
            } else state.skippedUnmatchedChildren++
        }
    }
}

private suspend fun handleSubEntryBackupField(
    state: BackupDbRestoreState,
    json: Json,
    field: String,
    rawElem: String
) {
    if (!state.options.includeSubEntries) return
    val restoreMode = state.restoreMode
    val database = state.database
    when (field) {
        "episodeProgress" -> {
            val source = json.decodeFromString(EpisodeProgressEntity.serializer(), rawElem)
            val targetId = state.backupMediaIdToTargetId[source.mediaId]
            if (targetId != null || restoreMode == BackupRestoreMode.REPLACE) {
                state.epProgressBuf.add(source.copy(mediaId = targetId ?: source.mediaId))
            } else state.skippedUnmatchedChildren++
            state.restoredEpisodeCount++
            state.flushIfFull(state.epProgressBuf) { database.episodeProgressDao().insertOrUpdateAll(it) }
        }
        "comicIssues" -> {
            val source = json.decodeFromString(ComicIssueEntity.serializer(), rawElem)
            val targetId = state.backupMediaIdToTargetId[source.mediaId]
            if (restoreMode == BackupRestoreMode.MERGE && targetId != null) {
                val row = source.copy(mediaId = targetId)
                val key = state.childKey(targetId.toString(), row.entryType.lowercase(Locale.ROOT), row.issueNumber.trim().lowercase(Locale.ROOT))
                val id = database.comicIssueDao().insertIssue(row.copy(id = state.comicIds[key] ?: 0L))
                state.comicIds[key] = id
                state.restoredComicCount++
            } else if (restoreMode == BackupRestoreMode.REPLACE) {
                state.comicBuf.add(source)
                state.restoredComicCount++
                state.flushIfFull(state.comicBuf) { database.comicIssueDao().insertIssues(it) }
            } else state.skippedUnmatchedChildren++
        }
        "fanficChapters" -> {
            val source = json.decodeFromString(FanficChapterEntity.serializer(), rawElem)
            val targetId = state.backupMediaIdToTargetId[source.mediaId]
            if (restoreMode == BackupRestoreMode.MERGE && targetId != null) {
                val row = source.copy(mediaId = targetId)
                val key = state.childKey(targetId.toString(), row.chapterNumber.toString(), row.category.lowercase(Locale.ROOT))
                val id = database.fanficChapterDao().insertChapter(row.copy(id = state.fanficIds[key] ?: 0L))
                state.fanficIds[key] = id
            } else if (restoreMode == BackupRestoreMode.REPLACE) {
                state.fanficBuf.add(source)
                state.flushIfFull(state.fanficBuf) { database.fanficChapterDao().insertChapters(it) }
            } else state.skippedUnmatchedChildren++
        }
        "vnRoutes" -> {
            val source = json.decodeFromString(VnRouteEntity.serializer(), rawElem)
            val targetId = state.backupMediaIdToTargetId[source.mediaId]
            if (restoreMode == BackupRestoreMode.MERGE && targetId != null) {
                val row = source.copy(mediaId = targetId)
                val key = state.childKey(targetId.toString(), row.routeName.trim().lowercase(Locale.ROOT), row.routeType.lowercase(Locale.ROOT))
                val id = database.vnRouteDao().insertRoute(row.copy(id = state.vnIds[key] ?: 0L))
                state.vnIds[key] = id
            } else if (restoreMode == BackupRestoreMode.REPLACE) {
                state.vnBuf.add(source)
                state.flushIfFull(state.vnBuf) { database.vnRouteDao().insertRoutes(it) }
            } else state.skippedUnmatchedChildren++
        }
        "gameEntries" -> {
            val source = json.decodeFromString(GameEntryEntity.serializer(), rawElem)
            val targetId = state.backupMediaIdToTargetId[source.mediaId]
            if (restoreMode == BackupRestoreMode.MERGE && targetId != null) {
                val row = source.copy(mediaId = targetId)
                val key = state.childKey(targetId.toString(), row.entryName.trim().lowercase(Locale.ROOT), row.entryType.lowercase(Locale.ROOT), row.igdbExpansionId?.toString().orEmpty())
                val id = database.gameEntryDao().insertEntry(row.copy(id = state.gameIds[key] ?: 0L))
                state.gameIds[key] = id
            } else if (restoreMode == BackupRestoreMode.REPLACE) {
                state.gameBuf.add(source)
                state.flushIfFull(state.gameBuf) { database.gameEntryDao().insertEntries(it) }
            } else state.skippedUnmatchedChildren++
        }
        "bookEntries" -> {
            val source = json.decodeFromString(BookEntryEntity.serializer(), rawElem)
            val targetId = state.backupMediaIdToTargetId[source.mediaId]
            if (restoreMode == BackupRestoreMode.MERGE && targetId != null) {
                val row = source.copy(mediaId = targetId)
                val key = state.childKey(targetId.toString(), row.entryName.trim().lowercase(Locale.ROOT), row.entryType.lowercase(Locale.ROOT))
                val id = database.bookEntryDao().insertEntry(row.copy(id = state.bookIds[key] ?: 0L))
                state.bookIds[key] = id
            } else if (restoreMode == BackupRestoreMode.REPLACE) {
                state.bookBuf.add(source)
                state.flushIfFull(state.bookBuf) { database.bookEntryDao().insertEntries(it) }
            } else state.skippedUnmatchedChildren++
        }
        "bookQuotes" -> {
            val source = json.decodeFromString(BookQuoteEntity.serializer(), rawElem)
            val targetId = state.backupMediaIdToTargetId[source.mediaId]
            if (restoreMode == BackupRestoreMode.MERGE && targetId != null) {
                val row = source.copy(mediaId = targetId)
                val key = state.childKey(targetId.toString(), row.quoteText.trim().lowercase(Locale.ROOT), row.locationRef.orEmpty().trim().lowercase(Locale.ROOT), row.createdAtMs.toString())
                val id = database.bookQuoteDao().insertQuote(row.copy(id = state.quoteIds[key] ?: 0L))
                state.quoteIds[key] = id
            } else if (restoreMode == BackupRestoreMode.REPLACE) {
                state.quoteBuf.add(source)
                state.flushIfFull(state.quoteBuf) { database.bookQuoteDao().insertQuotes(it) }
            } else state.skippedUnmatchedChildren++
        }
        "seasonMeta" -> {
            val source = json.decodeFromString(SeasonMetaEntity.serializer(), rawElem)
            val targetId = state.backupMediaIdToTargetId[source.mediaId]
            if (targetId != null || restoreMode == BackupRestoreMode.REPLACE) {
                state.seasonBuf.add(source.copy(mediaId = targetId ?: source.mediaId))
            } else state.skippedUnmatchedChildren++
            state.flushIfFull(state.seasonBuf) { database.seasonMetaDao().upsertAll(it) }
        }
    }
}

private suspend fun handleReaderAndAudioBackupField(
    state: BackupDbRestoreState,
    json: Json,
    field: String,
    rawElem: String
) {
    val options = state.options
    val restoreMode = state.restoreMode
    val database = state.database
    when (field) {
        "localEpubFiles" -> {
            if (restoreMode == BackupRestoreMode.REPLACE && !state.clearedLocalEpubsForSubOnly) {
                database.localEpubDao().deleteAll()
                state.clearedLocalEpubsForSubOnly = true
            }
            val source = json.decodeFromString(LocalEpubFileEntity.serializer(), rawElem)
            val mappedUri = state.epubMapCtx.backupEpubUriToTargetUri[source.uri]
                ?: source.uri.takeIf { restoreMode == BackupRestoreMode.REPLACE && state.canReadUri(it) }
            val resolvedMediaId = source.mediaId?.let {
                state.backupMediaIdToTargetId[it] ?: if (restoreMode == BackupRestoreMode.REPLACE) it else null
            }
            if (mappedUri == null) {
                if (resolvedMediaId != null) {
                    state.pendingRelinks.add(source.toPendingEpubRelinkEntry(resolvedMediaId))
                }
                source.toPendingReaderPositionOrNull()?.let { pendingPos ->
                    state.pendingPosBuf.add(pendingPos)
                    state.flushIfFull(state.pendingPosBuf) { database.readerPendingPositionDao().upsertAll(it) }
                }
                state.skippedUnmatchedChildren++
                return
            }
            val targetEpub = state.epubMapCtx.targetEpubByUri[mappedUri]
            state.allRestoredMappedUris.add(mappedUri)
            if (resolvedMediaId != null) {
                state.restoredMappedUrisByTargetMediaId.getOrPut(resolvedMediaId) { HashSet() }.add(mappedUri)
            }
            state.epubBuf.add(
                mergeLocalEpubForRestoreImpl(
                    existing = targetEpub,
                    incoming = source,
                    targetUri = mappedUri,
                    resolvedFolderId = targetEpub?.folderId ?: state.epubMapCtx.backupEpubUriToTargetFolderId[source.uri] ?: source.folderId,
                    resolvedReadablePath = targetEpub?.readablePath ?: source.readablePath,
                    resolvedMediaId = resolvedMediaId,
                    restoreMode = restoreMode
                )
            )
            state.flushIfFull(state.epubBuf) { database.localEpubDao().upsertAll(it) }
        }
        "readerBookmarks" -> {
            if (restoreMode == BackupRestoreMode.REPLACE && !state.clearedBookmarksForSubOnly) {
                database.readerBookmarkDao().deleteAll()
                state.clearedBookmarksForSubOnly = true
            }
            val source = json.decodeFromString(ReaderBookmarkEntity.serializer(), rawElem)
            val epubUri = state.mappedReaderUri(source.epubUri)
            if (epubUri == null) {
                state.skippedUnmatchedChildren++
            } else {
                val mappedMediaId = source.mediaId?.let { state.backupMediaIdToTargetId[it] ?: if (restoreMode == BackupRestoreMode.REPLACE) it else null }
                val row = source.copy(epubUri = epubUri, mediaId = mappedMediaId)
                val key = "${row.epubUri}|${row.chapterIndex}|${row.blockIndex}|${row.createdAtMs}"
                if (restoreMode == BackupRestoreMode.MERGE) {
                    val id = database.readerBookmarkDao().insert(row.copy(id = state.bookmarkKeys[key] ?: 0L))
                    state.bookmarkKeys[key] = id
                } else {
                    state.bookmarkBuf.add(row)
                    state.flushIfFull(state.bookmarkBuf) { database.readerBookmarkDao().upsertAll(it) }
                }
            }
        }
        "readerHighlights" -> {
            if (restoreMode == BackupRestoreMode.REPLACE && !state.clearedHighlightsForSubOnly) {
                database.readerHighlightDao().deleteAll()
                state.clearedHighlightsForSubOnly = true
            }
            val source = json.decodeFromString(ReaderHighlightEntity.serializer(), rawElem)
            val epubUri = state.mappedReaderUri(source.epubUri)
            if (epubUri == null) {
                state.skippedUnmatchedChildren++
            } else {
                val rawImage = source.imagePath
                val imageFile = rawImage?.let { File(it.removePrefix("file://")) }
                val stagedNoteImage = imageFile?.let { img ->
                    state.stagedFilesDir?.let { stage ->
                        File(File(stage, "note_images"), img.name).takeIf { it.exists() && it.length() > 0L }
                    }
                }
                val localImage = imageFile?.takeIf { it.exists() && it.length() > 0L }
                    ?: imageFile?.let { File(state.readerNoteImagesDir, it.name).takeIf { file -> file.exists() && file.length() > 0L } }
                    ?: if (stagedNoteImage != null && imageFile != null) File(state.readerNoteImagesDir, imageFile.name) else null
                val stalePrivateImagePath = localImage == null && rawImage?.removePrefix("file://")?.let {
                    it.startsWith("/data/user/") || it.startsWith("/data/data/")
                } == true
                val row = source.copy(
                    epubUri = epubUri,
                    imagePath = localImage?.absolutePath ?: if (stalePrivateImagePath) null else source.imagePath
                )
                if (restoreMode == BackupRestoreMode.MERGE) {
                    val key = state.highlightKey(row)
                    val id = database.readerHighlightDao().upsert(row.copy(id = state.highlightKeys[key] ?: 0L))
                    state.highlightKeys[key] = id
                } else {
                    state.highlightBuf.add(row)
                    state.flushIfFull(state.highlightBuf) { database.readerHighlightDao().upsertAll(it) }
                }
            }
        }
        "readerSessions" -> {
            if (restoreMode == BackupRestoreMode.REPLACE && !state.clearedSessionsForSubOnly) {
                database.readerSessionDao().deleteAll()
                state.clearedSessionsForSubOnly = true
            }
            val source = json.decodeFromString(ReaderSessionEntity.serializer(), rawElem)
            val epubUri = state.mappedReaderUri(source.epubUri)
            if (epubUri == null) {
                state.skippedUnmatchedChildren++
            } else {
                val row = source.copy(epubUri = epubUri)
                if (restoreMode == BackupRestoreMode.MERGE) {
                    val key = "${row.epubUri}|${row.dateEpochDay}"
                    val id = database.readerSessionDao().upsert(row.copy(id = state.sessionKeys[key] ?: 0L))
                    state.sessionKeys[key] = id
                } else {
                    state.sessionBuf.add(row)
                    state.flushIfFull(state.sessionBuf) { database.readerSessionDao().upsertAll(it) }
                }
            }
        }
        "readerPendingPositions" -> {
            if (restoreMode == BackupRestoreMode.REPLACE && !state.clearedPendingPosForSubOnly) {
                database.readerPendingPositionDao().deleteAll()
                state.clearedPendingPosForSubOnly = true
            }
            state.pendingPosBuf.add(json.decodeFromString(ReaderPendingPositionEntity.serializer(), rawElem))
            state.flushIfFull(state.pendingPosBuf) { database.readerPendingPositionDao().upsertAll(it) }
        }
        "readerReplaceRules" -> if (options.includeLibrary || options.includeSubEntries || options.includeSettings) {
            if (restoreMode == BackupRestoreMode.REPLACE && !state.clearedReplaceRules) {
                database.readerReplaceRuleDao().deleteAll()
                state.clearedReplaceRules = true
            }
            val source = json.decodeFromString(ReaderReplaceRuleEntity.serializer(), rawElem)
            val mappedScope = if (source.scopeKey.startsWith("content://", ignoreCase = true)) {
                val mapped = state.mappedReaderUri(source.scopeKey)
                when {
                    mapped == null -> source.scopeKey
                    mapped.startsWith("pending://", ignoreCase = true) -> mapped
                    else -> {
                        val targetFileName = state.epubMapCtx.targetEpubByUri[mapped]?.fileName
                            ?: state.epubMapCtx.backupEpubByUri[source.scopeKey]?.fileName
                        if (!targetFileName.isNullOrBlank()) {
                            com.omnitrack.app.data.reader.ReaderTextReplacer.normalizeBookRuleKey(targetFileName)
                        } else mapped
                    }
                }
            } else source.scopeKey
            val row = source.copy(scopeKey = mappedScope)
            if (restoreMode == BackupRestoreMode.MERGE) {
                val key = "${row.scopeKey}|${row.originalText}|${row.isTtsFilter}|${row.isRegex}|${row.caseSensitive}"
                val id = database.readerReplaceRuleDao().upsert(row.copy(id = state.ruleKeys[key] ?: 0L))
                state.ruleKeys[key] = id
            } else {
                state.replaceRuleBuf.add(row)
                state.flushIfFull(state.replaceRuleBuf) { database.readerReplaceRuleDao().upsertAll(it) }
            }
        }
        "localAudiobooks" -> if (options.includeLibrary || options.includeSubEntries) {
            if (restoreMode == BackupRestoreMode.REPLACE && !state.clearedAudiobooksForSubOnly) {
                database.localAudiobookDao().deleteAll()
                state.clearedAudiobooksForSubOnly = true
            }
            val source = json.decodeFromString(LocalAudiobookEntity.serializer(), rawElem)
            val resolvedMediaId = source.mediaId?.let {
                state.backupMediaIdToTargetId[it] ?: if (restoreMode == BackupRestoreMode.REPLACE) it else null
            }
            val resolvedEpubUri = source.epubUri?.let { rawEpub ->
                state.epubMapCtx.backupEpubUriToTargetUri[rawEpub] ?: rawEpub.takeIf { restoreMode == BackupRestoreMode.REPLACE }
            }
            state.audiobookBuf.add(
                mergeLocalAudiobookForRestoreImpl(
                    existing = state.targetAudiobookByUri[source.uri],
                    incoming = source,
                    resolvedMediaId = resolvedMediaId,
                    resolvedEpubUri = resolvedEpubUri,
                    restoreMode = restoreMode
                )
            )
            state.flushIfFull(state.audiobookBuf) { database.localAudiobookDao().upsertAll(it) }
        }
        "audiobookBookmarks" -> if (options.includeLibrary || options.includeSubEntries) {
            if (restoreMode == BackupRestoreMode.REPLACE && !state.clearedAudiobookBookmarksForSubOnly) {
                database.audiobookBookmarkDao().deleteAll()
                state.clearedAudiobookBookmarksForSubOnly = true
            }
            val source = json.decodeFromString(AudiobookBookmarkEntity.serializer(), rawElem)
            val mappedMediaId = source.mediaId?.let {
                state.backupMediaIdToTargetId[it] ?: if (restoreMode == BackupRestoreMode.REPLACE) it else null
            }
            val row = source.copy(mediaId = mappedMediaId)
            if (restoreMode == BackupRestoreMode.MERGE) {
                val key = "${row.audiobookUri}|${row.positionMs}|${row.createdAtMs}"
                val id = database.audiobookBookmarkDao().upsert(row.copy(id = state.audiobookBookmarkKeys[key] ?: 0L))
                state.audiobookBookmarkKeys[key] = id
            } else {
                state.audiobookBookmarkBuf.add(row)
                state.flushIfFull(state.audiobookBookmarkBuf) { database.audiobookBookmarkDao().upsertAll(it) }
            }
        }
    }
}
