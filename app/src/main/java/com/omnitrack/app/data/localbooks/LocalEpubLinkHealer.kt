package com.omnitrack.app.data.localbooks

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.omnitrack.app.data.db.OmniTrackDatabase
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.util.AppLogger
import java.io.File
import java.net.URLDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class LocalEpubHealAction {
    NONE,
    REASSIGN_EXISTING_ROW,
    INSERT_NEW_ROW,
    DISPLAY_SHARED_ROW_ONLY
}

/**
 * Pure decision planner for auto-healing a [MediaItemEntity.localEpubUri] that is missing
 * from `local_epub_files` for [mediaId]. Kept free of Android framework calls for JVM tests.
 */
internal fun planLocalEpubLinkHeal(
    mediaId: Long,
    localEpubUri: String?,
    existingForMedia: List<LocalEpubFileEntity>,
    rowByUri: LocalEpubFileEntity?,
    liveMediaIds: Set<Long>,
    isUriReadable: () -> Boolean
): LocalEpubHealAction {
    val uri = localEpubUri?.trim()?.takeIf { it.isNotBlank() } ?: return LocalEpubHealAction.NONE
    if (mediaId <= 0L) return LocalEpubHealAction.NONE
    if (existingForMedia.any { it.uri == uri }) return LocalEpubHealAction.NONE

    if (rowByUri != null) {
        val ownerId = rowByUri.mediaId
        return when {
            ownerId == mediaId -> LocalEpubHealAction.NONE
            ownerId == null || ownerId !in liveMediaIds -> LocalEpubHealAction.REASSIGN_EXISTING_ROW
            existingForMedia.isEmpty() -> LocalEpubHealAction.DISPLAY_SHARED_ROW_ONLY
            else -> LocalEpubHealAction.NONE
        }
    }

    return if (isUriReadable()) LocalEpubHealAction.INSERT_NEW_ROW else LocalEpubHealAction.NONE
}

object LocalEpubLinkHealer {

    private const val TAG = "LocalEpubLinkHealer"

    internal fun canReadUri(context: Context, uriStr: String): Boolean {
        val trimmed = uriStr.trim()
        if (trimmed.isBlank()) return false
        return runCatching {
            when {
                trimmed.startsWith("content://", ignoreCase = true) -> {
                    val uri = Uri.parse(trimmed)
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
                }
                trimmed.startsWith("file://", ignoreCase = true) -> {
                    val path = Uri.parse(trimmed).path ?: trimmed.removePrefix("file://")
                    val file = File(path)
                    file.exists() && file.isFile
                }
                trimmed.startsWith("/") -> {
                    val file = File(trimmed)
                    file.exists() && file.isFile
                }
                else -> false
            }
        }.getOrDefault(false)
    }

    private fun resolveDisplayNameAndSize(context: Context, uriStr: String, fallbackTitle: String): Pair<String, Long> {
        var displayName: String? = null
        var sizeBytes = 0L

        if (uriStr.startsWith("content://", ignoreCase = true)) {
            runCatching {
                val uri = Uri.parse(uriStr)
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) {
                            displayName = cursor.getString(nameIdx)?.trim()?.takeIf { it.isNotBlank() }
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            sizeBytes = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                        }
                    }
                }
            }
        } else {
            runCatching {
                val path = if (uriStr.startsWith("file://", ignoreCase = true)) {
                    Uri.parse(uriStr).path ?: uriStr.removePrefix("file://")
                } else {
                    uriStr
                }
                val file = File(path)
                if (file.name.isNotBlank()) displayName = file.name
                if (file.exists() && file.isFile) sizeBytes = file.length().coerceAtLeast(0L)
            }
        }

        val resolvedName = displayName ?: runCatching {
            val decoded = URLDecoder.decode(Uri.parse(uriStr).lastPathSegment.orEmpty(), "UTF-8")
            decoded.substringAfterLast('/').substringAfterLast(':').trim().takeIf { it.isNotBlank() }
        }.getOrNull() ?: "${fallbackTitle.trim().ifBlank { "Book" }}.epub"

        return resolvedName to sizeBytes
    }

    internal fun buildHealedEntity(
        context: Context,
        item: MediaItemEntity,
        uriStr: String
    ): LocalEpubFileEntity {
        val (fileName, sizeBytes) = resolveDisplayNameAndSize(context, uriStr, item.title)
        val parsed = LocalEpubScanner.parseFilenameHeuristics(fileName)
        val cleanTitle = parsed.displayTitle.ifBlank { item.title.trim().ifBlank { fileName.substringBeforeLast('.') } }
        val cleanSeries = parsed.seriesTitle.ifBlank { item.title.trim().ifBlank { cleanTitle } }
        val readablePath = when {
            uriStr.startsWith("file://", ignoreCase = true) -> Uri.parse(uriStr).path ?: uriStr.removePrefix("file://")
            uriStr.startsWith("/") -> uriStr
            else -> null
        }
        return LocalEpubFileEntity(
            uri = uriStr,
            folderId = item.localEpubFolderId?.trim()?.takeIf { it.isNotBlank() } ?: "manual",
            mediaId = item.id,
            fileName = fileName,
            displayTitle = cleanTitle,
            seriesTitle = cleanSeries,
            author = parsed.author?.takeIf { it.isNotBlank() } ?: item.bookAuthor?.takeIf { it.isNotBlank() },
            volumeNumber = parsed.volumeNumber,
            volumeLabel = parsed.volumeLabel,
            volumeSortKey = parsed.volumeSortKey,
            lastModifiedMs = System.currentTimeMillis(),
            fileSizeBytes = sizeBytes,
            readablePath = readablePath
        )
    }

    /**
     * Auto-heals a single item's missing `local_epub_files` attachment on IO.
     * - Reassigns orphaned/unlinked rows preserving reading progress and locators.
     * - Inserts a clean row when the URI is readable and absent from `local_epub_files`.
     * - Never steals a row owned by another live library entry (returns it read-only for display fallback).
     */
    suspend fun healForItem(
        context: Context,
        repository: MediaRepository,
        item: MediaItemEntity
    ): LocalEpubFileEntity? = withContext(Dispatchers.IO) {
        val uri = item.localEpubUri?.trim()?.takeIf { it.isNotBlank() } ?: return@withContext null
        if (item.id <= 0L) return@withContext null

        val existingForMedia = repository.getLocalEpubsForMediaOnce(item.id)
        val rowByUri = repository.getLocalEpubByUri(uri)
        val liveIds = buildSet {
            add(item.id)
            val ownerId = rowByUri?.mediaId
            if (ownerId != null && ownerId != item.id && repository.getMediaByIdOnce(ownerId) != null) {
                add(ownerId)
            }
        }

        when (
            planLocalEpubLinkHeal(
                mediaId = item.id,
                localEpubUri = uri,
                existingForMedia = existingForMedia,
                rowByUri = rowByUri,
                liveMediaIds = liveIds,
                isUriReadable = { canReadUri(context, uri) }
            )
        ) {
            LocalEpubHealAction.NONE -> null
            LocalEpubHealAction.REASSIGN_EXISTING_ROW -> {
                val target = rowByUri ?: return@withContext null
                repository.reassignSingleLocalEpub(uri, item.id)
                AppLogger.i(TAG, "Reattached unlinked local EPUB row to mediaId=${item.id}")
                target.copy(mediaId = item.id, manualSortOrder = null)
            }
            LocalEpubHealAction.INSERT_NEW_ROW -> {
                val entity = buildHealedEntity(context, item, uri)
                repository.upsertLocalEpubs(listOf(entity))
                AppLogger.i(TAG, "Created missing local EPUB attachment row for mediaId=${item.id}")
                entity
            }
            LocalEpubHealAction.DISPLAY_SHARED_ROW_ONLY -> rowByUri
        }
    }

    suspend fun countHealableMissingLinks(
        context: Context,
        database: OmniTrackDatabase
    ): Int = withContext(Dispatchers.IO) {
        val allMedia = database.mediaDao().getAllMediaOnce()
        val liveMediaIds = allMedia.mapTo(HashSet()) { it.id }
        val allEpubs = database.localEpubDao().getAllOnce()
        val epubsByMedia = allEpubs.groupBy { it.mediaId }
        val epubByUri = allEpubs.associateBy { it.uri }
        val claimedUris = HashSet<String>()

        var count = 0
        for (item in allMedia) {
            val uri = item.localEpubUri?.trim()?.takeIf { it.isNotBlank() } ?: continue
            if (uri in claimedUris) continue
            val action = planLocalEpubLinkHeal(
                mediaId = item.id,
                localEpubUri = uri,
                existingForMedia = epubsByMedia[item.id].orEmpty(),
                rowByUri = epubByUri[uri],
                liveMediaIds = liveMediaIds,
                isUriReadable = { canReadUri(context, uri) }
            )
            if (action == LocalEpubHealAction.REASSIGN_EXISTING_ROW || action == LocalEpubHealAction.INSERT_NEW_ROW) {
                claimedUris.add(uri)
                count += 1
            }
        }
        count
    }

    suspend fun healAllMissingLinks(
        context: Context,
        database: OmniTrackDatabase
    ): Int = withContext(Dispatchers.IO) {
        val allMedia = database.mediaDao().getAllMediaOnce()
        val liveMediaIds = allMedia.mapTo(HashSet()) { it.id }
        val allEpubs = database.localEpubDao().getAllOnce()
        val epubsByMedia = allEpubs.groupBy { it.mediaId }
        val epubByUri = allEpubs.associateBy { it.uri }
        val claimedUris = HashSet<String>()

        var reassignedCount = 0
        val toInsert = mutableListOf<LocalEpubFileEntity>()

        for (item in allMedia) {
            val uri = item.localEpubUri?.trim()?.takeIf { it.isNotBlank() } ?: continue
            if (uri in claimedUris) continue
            val action = planLocalEpubLinkHeal(
                mediaId = item.id,
                localEpubUri = uri,
                existingForMedia = epubsByMedia[item.id].orEmpty(),
                rowByUri = epubByUri[uri],
                liveMediaIds = liveMediaIds,
                isUriReadable = { canReadUri(context, uri) }
            )
            when (action) {
                LocalEpubHealAction.REASSIGN_EXISTING_ROW -> {
                    claimedUris.add(uri)
                    database.localEpubDao().reassignSingleUriMediaId(uri, item.id)
                    reassignedCount += 1
                }
                LocalEpubHealAction.INSERT_NEW_ROW -> {
                    claimedUris.add(uri)
                    toInsert.add(buildHealedEntity(context, item, uri))
                }
                LocalEpubHealAction.DISPLAY_SHARED_ROW_ONLY,
                LocalEpubHealAction.NONE -> Unit
            }
        }

        if (toInsert.isNotEmpty()) {
            database.localEpubDao().upsertAll(toInsert)
        }

        val totalHealed = reassignedCount + toInsert.size
        if (totalHealed > 0) {
            AppLogger.i(TAG, "Healed $totalHealed local EPUB link(s) (reassigned=$reassignedCount, created=${toInsert.size})")
        }
        totalHealed
    }
}
