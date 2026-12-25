package com.omnitrack.app.data.backup

import android.content.Context
import com.omnitrack.app.util.AppLogger
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Lightweight persisted manifest of restored Library entry <-> EPUB filename/path links
 * created when a backup is restored before SAF folder permissions are re-granted.
 * Consumed automatically by LocalEpubScanner / LocalBookTreeScanner on the next folder sync
 * so restored entries relink cleanly without duplicates or lost reading positions.
 */
@Serializable
data class PendingEpubRelinkEntry(
    val mediaId: Long,
    val fileName: String,
    val displayTitle: String = "",
    val seriesTitle: String = "",
    val readablePath: String? = null,
    val oldUri: String = "",
    val readerChapterIndex: Int = 0,
    val readerBlockIndex: Int = 0,
    val readerScrollOffsetPx: Int = 0,
    val readerProgressPercent: Float = 0f,
    val readerLastOpenedMs: Long = 0L,
    val readerLocatorJson: String? = null,
    val progressMode: String = "AUTO",
    val chapterOffset: Int = 0,
    val manualProgressLocked: Boolean = false,
    val readerEngineOverride: Int? = null,
    val isPinned: Boolean = false,
    val moonProgressPercent: Float? = null,
    val moonChapterIndex: Int? = null,
    val moonLastReadMs: Long? = null
)

object PendingEpubRelinkStore {
    private const val FILE_NAME = "pending_epub_relinks_v1.json"
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = Any()

    private fun storeFile(context: Context): File {
        val dir = runCatching { context.applicationContext.noBackupFilesDir }.getOrNull()
            ?: context.applicationContext.filesDir
        return File(dir, FILE_NAME)
    }

    fun loadEntries(context: Context): List<PendingEpubRelinkEntry> = synchronized(lock) {
        val file = storeFile(context)
        if (!file.isFile || file.length() <= 2L) return emptyList()
        runCatching {
            json.decodeFromString(ListSerializer(PendingEpubRelinkEntry.serializer()), file.readText(Charsets.UTF_8))
        }.getOrElse { err ->
            AppLogger.w("PendingEpubRelink", "Failed to read relink manifest: ${err.message}")
            emptyList()
        }
    }

    fun saveEntries(
        context: Context,
        entries: List<PendingEpubRelinkEntry>,
        replace: Boolean
    ) = synchronized(lock) {
        val merged = if (replace) {
            entries
        } else {
            val existing = loadEntries(context)
            val byKey = LinkedHashMap<String, PendingEpubRelinkEntry>(existing.size + entries.size)
            existing.forEach { byKey["${it.mediaId}|${it.fileName.lowercase()}"] = it }
            entries.forEach { byKey["${it.mediaId}|${it.fileName.lowercase()}"] = it }
            byKey.values.toList()
        }
        writeAtomic(context, merged)
    }

    fun removeClaimed(
        context: Context,
        claimedMediaIds: Set<Long>,
        claimedFileNamesLower: Set<String>
    ) = synchronized(lock) {
        if (claimedMediaIds.isEmpty() && claimedFileNamesLower.isEmpty()) return
        val current = loadEntries(context)
        if (current.isEmpty()) return
        val remaining = current.filterNot { entry ->
            entry.mediaId in claimedMediaIds && entry.fileName.lowercase() in claimedFileNamesLower
        }
        if (remaining.size != current.size) {
            writeAtomic(context, remaining)
        }
    }

    private fun writeAtomic(context: Context, entries: List<PendingEpubRelinkEntry>) {
        val target = storeFile(context)
        if (entries.isEmpty()) {
            runCatching { if (target.exists()) target.delete() }
            return
        }
        runCatching {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "$FILE_NAME.tmp")
            val serialized = json.encodeToString(ListSerializer(PendingEpubRelinkEntry.serializer()), entries)
            tmp.writeText(serialized, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }.onFailure { err ->
            AppLogger.w("PendingEpubRelink", "Failed to write relink manifest: ${err.message}")
        }
    }
}
