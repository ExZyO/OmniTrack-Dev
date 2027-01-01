package com.omnitrack.app.data.reader.tts

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class TtsCacheProvider(
    val key: String,
    val label: String,
    val dirName: String,
    val extension: String
) {
    MODAL("MODAL", "Modal Fish", "tts_modal", ".mcache"),
    FISH_API("FISH_API", "Fish API", "tts_fish_api", ".fcache"),
    EDGE("EDGE", "Edge-TTS", "tts_edge", ".tcache");

    companion object {
        fun fromKey(raw: String?): TtsCacheProvider? =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) }
    }
}

/**
 * Explicit book/chapter identity passed from the reader when starting or advancing Read Aloud.
 * Never inferred from text hashes; when absent, cache rows fall back to `Unknown / Legacy`.
 */
data class TtsPlaybackContext(
    val bookId: String = "",
    val bookTitle: String = "",
    val chapterId: String = "",
    val chapterIndex: Int = -1,
    val chapterTitle: String = ""
) {
    val isKnown: Boolean
        get() = bookId.isNotBlank() && bookTitle.isNotBlank()

    companion object {
        fun create(
            mediaId: Long?,
            epubUri: String,
            mediaTitle: String?,
            sessionTitle: String,
            chapterIndex: Int,
            chapterHref: String?,
            chapterTitle: String?
        ): TtsPlaybackContext {
            val stableBookId = mediaId?.takeIf { it > 0L }?.let { "media:$it" }
                ?: epubUri.trim().takeIf { it.isNotEmpty() }?.let { uri ->
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                        .digest(uri.toByteArray(Charsets.UTF_8))
                    "uri:" + digest.joinToString("") { "%02x".format(it) }
                }
                ?: ""
            val resolvedBookTitle = mediaTitle?.trim()?.takeIf { it.isNotEmpty() }
                ?: sessionTitle.trim()
            val safeIdx = chapterIndex.coerceAtLeast(0)
            // index+href: repeated hrefs/spine entries stay distinct chapters.
            val stableChapterId = chapterHref?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { "idx:$safeIdx:$it" } ?: "idx:$safeIdx"
            val resolvedChapterTitle = chapterTitle?.trim()?.takeIf { it.isNotEmpty() }
                ?: "Chapter ${safeIdx + 1}"
            return TtsPlaybackContext(
                bookId = stableBookId,
                bookTitle = resolvedBookTitle,
                chapterId = stableChapterId,
                chapterIndex = safeIdx,
                chapterTitle = resolvedChapterTitle
            )
        }
    }
}

@Serializable
data class TtsCacheEntryRecord(
    val provider: String,
    val cacheKey: String,
    val fileName: String,
    val bookId: String = "",
    val bookTitle: String = "",
    val chapterId: String = "",
    val chapterIndex: Int = -1,
    val chapterTitle: String = "",
    val voice: String = "",
    val model: String = "",
    val settingsFingerprint: String = "",
    val settingsSummary: String = "",
    val bytes: Long = 0L,
    val durationMs: Long = 0L,
    val partIndex: Int = -1,
    val totalParts: Int = 0,
    val createdAtMs: Long = 0L,
    val lastUsedAtMs: Long = 0L,
    val pinned: Boolean = false,
    val isLegacy: Boolean = false
) {
    val entryId: String
        get() = TtsCacheMetadataIndex.entryId(provider, cacheKey)
}

@Serializable
private data class TtsCacheIndexEnvelope(
    val version: Int = 1,
    val entries: List<TtsCacheEntryRecord> = emptyList()
)

/**
 * Process-wide registry of cache keys currently being played, queued in AudioTrack,
 * or actively fetched/decoded so neither LRU eviction nor Cache Manager deletion
 * can remove in-use audio.
 */
object TtsActivePlaybackRegistry {
    private val activeByOwner = ConcurrentHashMap<String, Set<String>>()

    fun setActiveKeys(ownerId: String, provider: TtsCacheProvider, cacheKeys: Collection<String>) {
        if (cacheKeys.isEmpty()) {
            activeByOwner.remove(ownerId)
            return
        }
        val ids = HashSet<String>(cacheKeys.size)
        for (k in cacheKeys) {
            if (k.isNotBlank()) ids.add(TtsCacheMetadataIndex.entryId(provider.key, k))
        }
        if (ids.isEmpty()) activeByOwner.remove(ownerId) else activeByOwner[ownerId] = ids
    }

    fun clearOwner(ownerId: String) {
        activeByOwner.remove(ownerId)
    }

    fun isKeyActive(provider: TtsCacheProvider, cacheKey: String): Boolean {
        if (cacheKey.isBlank()) return false
        val target = TtsCacheMetadataIndex.entryId(provider.key, cacheKey)
        return activeByOwner.values.any { target in it }
    }

    fun activeEntryIdsSnapshot(): Set<String> {
        val out = HashSet<String>()
        activeByOwner.values.forEach { out.addAll(it) }
        return out
    }

    fun clearAllForTests() {
        activeByOwner.clear()
    }
}

/**
 * Durable, atomic local metadata index for Modal, Fish API, and Edge TTS disk caches.
 *
 * Stored in `cacheRootDir/tts_cache_index_v1.json` (excluded from Android Auto Backup and
 * reader exports). Contains NO API keys, NO server URLs, and NO chapter text.
 * Recovers automatically from corruption by rescanning provider cache directories into
 * `Unknown / Legacy` records without guessing book/chapter titles.
 */
class TtsCacheMetadataIndex(
    private val cacheRootDir: File,
    private val activeKeyChecker: (TtsCacheProvider, String) -> Boolean = TtsActivePlaybackRegistry::isKeyActive,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    private val lock = Any()
    private val records = LinkedHashMap<String, TtsCacheEntryRecord>(128)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private var loaded = false
    private var dirty = false
    private var lastPersistMs = 0L

    private val indexFile: File get() = File(cacheRootDir, INDEX_FILE_NAME)
    private val indexTmpFile: File get() = File(cacheRootDir, "$INDEX_FILE_NAME.tmp")

    fun recordWrite(
        provider: TtsCacheProvider,
        cacheKey: String,
        playbackContext: TtsPlaybackContext?,
        voice: String,
        model: String,
        settingsFingerprint: String,
        settingsSummary: String,
        bytes: Long,
        durationMs: Long,
        partIndex: Int,
        totalParts: Int
    ) = synchronized(lock) {
        ensureLoadedLocked()
        val id = entryId(provider.key, cacheKey)
        val now = clockMs()
        val existing = records[id]
        val known = playbackContext != null && playbackContext.isKnown
        val rec = TtsCacheEntryRecord(
            provider = provider.key,
            cacheKey = cacheKey,
            fileName = "$cacheKey${provider.extension}",
            bookId = if (known) playbackContext!!.bookId else existing?.bookId.orEmpty(),
            bookTitle = if (known) playbackContext!!.bookTitle else existing?.bookTitle.orEmpty(),
            chapterId = if (known) playbackContext!!.chapterId else existing?.chapterId.orEmpty(),
            chapterIndex = if (known) playbackContext!!.chapterIndex else (existing?.chapterIndex ?: -1),
            chapterTitle = if (known) playbackContext!!.chapterTitle else existing?.chapterTitle.orEmpty(),
            voice = voice.trim().ifBlank { existing?.voice.orEmpty() },
            model = model.trim().ifBlank { existing?.model.orEmpty() },
            settingsFingerprint = settingsFingerprint.ifBlank { existing?.settingsFingerprint.orEmpty() },
            settingsSummary = settingsSummary.trim().ifBlank { existing?.settingsSummary.orEmpty() },
            bytes = bytes.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            partIndex = if (partIndex >= 0) partIndex else (existing?.partIndex ?: -1),
            totalParts = if (totalParts > 0) totalParts else (existing?.totalParts ?: 0),
            createdAtMs = existing?.createdAtMs?.takeIf { it > 0L } ?: now,
            lastUsedAtMs = now,
            pinned = existing?.pinned ?: false,
            isLegacy = !(known || (existing != null && !existing.isLegacy && existing.bookId.isNotBlank()))
        )
        records[id] = rec
        persistLocked()
    }

    /**
     * Records a cache hit, updating `lastUsedAtMs`. If the hit was previously a `Legacy` orphan
     * and we now have verified `playbackContext` matching the exact SHA-256 cache key, upgrades
     * its metadata cleanly without guessing.
     */
    fun recordRead(
        provider: TtsCacheProvider,
        cacheKey: String,
        playbackContext: TtsPlaybackContext? = null,
        voice: String = "",
        model: String = "",
        settingsFingerprint: String = "",
        settingsSummary: String = "",
        bytes: Long = 0L,
        durationMs: Long = 0L,
        partIndex: Int = -1,
        totalParts: Int = 0
    ) = synchronized(lock) {
        ensureLoadedLocked()
        val id = entryId(provider.key, cacheKey)
        val now = clockMs()
        val existing = records[id]
        val known = playbackContext != null && playbackContext.isKnown
        var upgraded = false
        val updated = if (existing == null) {
            upgraded = true
            val file = File(File(cacheRootDir, provider.dirName), "$cacheKey${provider.extension}")
            TtsCacheEntryRecord(
                provider = provider.key,
                cacheKey = cacheKey,
                fileName = "$cacheKey${provider.extension}",
                bookId = if (known) playbackContext!!.bookId else "",
                bookTitle = if (known) playbackContext!!.bookTitle else "",
                chapterId = if (known) playbackContext!!.chapterId else "",
                chapterIndex = if (known) playbackContext!!.chapterIndex else -1,
                chapterTitle = if (known) playbackContext!!.chapterTitle else "",
                voice = voice.trim(),
                model = model.trim(),
                settingsFingerprint = settingsFingerprint,
                settingsSummary = settingsSummary.trim(),
                bytes = if (bytes > 0L) bytes else if (file.exists()) file.length() else 0L,
                durationMs = durationMs.coerceAtLeast(0L),
                partIndex = partIndex,
                totalParts = totalParts,
                createdAtMs = if (file.exists() && file.lastModified() > 0L) file.lastModified() else now,
                lastUsedAtMs = now,
                pinned = false,
                isLegacy = !known
            )
        } else {
            val shouldUpgradeLegacy = existing.isLegacy && known
            if (shouldUpgradeLegacy) upgraded = true
            existing.copy(
                bookId = if (shouldUpgradeLegacy) playbackContext!!.bookId else existing.bookId,
                bookTitle = if (shouldUpgradeLegacy) playbackContext!!.bookTitle else existing.bookTitle,
                chapterId = if (shouldUpgradeLegacy) playbackContext!!.chapterId else existing.chapterId,
                chapterIndex = if (shouldUpgradeLegacy) playbackContext!!.chapterIndex else existing.chapterIndex,
                chapterTitle = if (shouldUpgradeLegacy) playbackContext!!.chapterTitle else existing.chapterTitle,
                voice = if (shouldUpgradeLegacy && voice.isNotBlank()) voice.trim() else existing.voice,
                model = if (shouldUpgradeLegacy && model.isNotBlank()) model.trim() else existing.model,
                settingsFingerprint = if (shouldUpgradeLegacy && settingsFingerprint.isNotBlank()) settingsFingerprint else existing.settingsFingerprint,
                settingsSummary = if (shouldUpgradeLegacy && settingsSummary.isNotBlank()) settingsSummary.trim() else existing.settingsSummary,
                bytes = if (bytes > 0L) bytes else existing.bytes,
                durationMs = if (durationMs > 0L) durationMs else existing.durationMs,
                partIndex = if (partIndex >= 0) partIndex else existing.partIndex,
                totalParts = if (totalParts > 0) totalParts else existing.totalParts,
                lastUsedAtMs = now,
                isLegacy = if (shouldUpgradeLegacy) false else existing.isLegacy
            )
        }
        records[id] = updated
        dirty = true
        if (upgraded || now - lastPersistMs >= READ_FLUSH_INTERVAL_MS) {
            persistLocked()
        }
    }

    fun isProtectedFromEviction(provider: TtsCacheProvider, cacheKey: String): Boolean {
        if (activeKeyChecker(provider, cacheKey)) return true
        return synchronized(lock) {
            ensureLoadedLocked()
            records[entryId(provider.key, cacheKey)]?.pinned == true
        }
    }

    fun isPinned(provider: TtsCacheProvider, cacheKey: String): Boolean = synchronized(lock) {
        ensureLoadedLocked()
        records[entryId(provider.key, cacheKey)]?.pinned == true
    }

    fun setPinned(entryIds: Collection<String>, pinned: Boolean): Int = synchronized(lock) {
        ensureLoadedLocked()
        var changed = 0
        for (id in entryIds) {
            val existing = records[id] ?: continue
            if (existing.pinned != pinned) {
                records[id] = existing.copy(pinned = pinned)
                changed++
            }
        }
        if (changed > 0) persistLocked()
        changed
    }

    fun removeEvicted(provider: TtsCacheProvider, cacheKey: String) = synchronized(lock) {
        ensureLoadedLocked()
        if (records.remove(entryId(provider.key, cacheKey)) != null) {
            persistLocked()
        }
    }

    fun removeEntries(entryIds: Collection<String>): Int = synchronized(lock) {
        ensureLoadedLocked()
        var removed = 0
        for (id in entryIds) {
            if (records.remove(id) != null) removed++
        }
        if (removed > 0) persistLocked()
        removed
    }

    fun snapshotRecords(): List<TtsCacheEntryRecord> = synchronized(lock) {
        ensureLoadedLocked()
        records.values.toList()
    }

    fun getRecordsByIds(entryIds: Collection<String>): List<TtsCacheEntryRecord> = synchronized(lock) {
        ensureLoadedLocked()
        entryIds.mapNotNull { records[it] }
    }

    fun flushIfDirty() = synchronized(lock) {
        if (dirty) persistLocked()
    }

    /**
     * Reconciles the metadata index against actual files in all provider cache directories:
     * - Removes index rows whose backing files no longer exist.
     * - Refreshes byte sizes when disk size differs.
     * - Adds unindexed/orphan files as `Unknown / Legacy` records without guessing titles.
     * - Cleans up abandoned `.tmp` files.
     */
    fun reconcile(): List<TtsCacheEntryRecord> = synchronized(lock) {
        ensureLoadedLocked()
        var changed = false
        val seenIds = HashSet<String>()

        for (provider in TtsCacheProvider.entries) {
            val dir = File(cacheRootDir, provider.dirName)
            if (!dir.exists()) continue
            val files = dir.listFiles() ?: continue
            for (file in files) {
                if (!file.isFile) continue
                if (file.name.endsWith(".tmp")) {
                    // Clean abandoned temp files older than 2 minutes so active writes aren't disturbed.
                    if (clockMs() - file.lastModified() > 120_000L) {
                        runCatching { file.delete() }
                    }
                    continue
                }
                if (!file.name.endsWith(provider.extension)) continue
                val key = file.name.removeSuffix(provider.extension)
                if (key.isBlank()) continue
                val id = entryId(provider.key, key)
                seenIds.add(id)
                val fileSize = file.length()
                val existing = records[id]
                if (existing == null) {
                    val mtime = file.lastModified().takeIf { it > 0L } ?: clockMs()
                    val peekedDuration = peekDurationSafe(provider, file)
                    records[id] = TtsCacheEntryRecord(
                        provider = provider.key,
                        cacheKey = key,
                        fileName = file.name,
                        bookId = LEGACY_BOOK_ID,
                        bookTitle = LEGACY_BOOK_TITLE,
                        chapterId = "legacy_${provider.key.lowercase()}",
                        chapterIndex = -1,
                        chapterTitle = "${provider.label} · Legacy cache",
                        voice = "Unknown",
                        model = "",
                        settingsFingerprint = "legacy",
                        settingsSummary = "Pre-index or unlabelled cache",
                        bytes = fileSize,
                        durationMs = peekedDuration,
                        partIndex = -1,
                        totalParts = 0,
                        createdAtMs = mtime,
                        lastUsedAtMs = mtime,
                        pinned = false,
                        isLegacy = true
                    )
                    changed = true
                } else if (existing.bytes != fileSize || existing.fileName != file.name) {
                    records[id] = existing.copy(bytes = fileSize, fileName = file.name)
                    changed = true
                }
            }
        }

        val staleIds = records.keys.filterNot { it in seenIds }
        if (staleIds.isNotEmpty()) {
            staleIds.forEach { records.remove(it) }
            changed = true
        }

        if (changed || dirty) {
            persistLocked()
        }
        records.values.toList()
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        records.clear()
        val file = indexFile
        if (!file.exists()) return
        val parsed = runCatching {
            val raw = file.readText(Charsets.UTF_8)
            json.decodeFromString<TtsCacheIndexEnvelope>(raw)
        }.onFailure {
            // Corrupt index file: delete and allow reconcile() to rebuild from disk files.
            runCatching { file.delete() }
        }.getOrNull() ?: return

        if (parsed.version != INDEX_VERSION) return
        for (rec in parsed.entries) {
            if (rec.provider.isNotBlank() && rec.cacheKey.isNotBlank()) {
                records[entryId(rec.provider, rec.cacheKey)] = rec
            }
        }
    }

    private fun persistLocked() {
        runCatching {
            cacheRootDir.mkdirs()
            val envelope = TtsCacheIndexEnvelope(
                version = INDEX_VERSION,
                entries = records.values.toList()
            )
            val payload = json.encodeToString(envelope).toByteArray(Charsets.UTF_8)
            FileOutputStream(indexTmpFile).use { fos ->
                fos.write(payload)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (indexFile.exists() && !indexTmpFile.renameTo(indexFile)) {
                indexFile.delete()
                if (!indexTmpFile.renameTo(indexFile)) {
                    indexTmpFile.delete()
                    return@runCatching
                }
            } else if (!indexFile.exists()) {
                if (!indexTmpFile.renameTo(indexFile)) {
                    indexTmpFile.delete()
                    return@runCatching
                }
            }
            dirty = false
            lastPersistMs = clockMs()
        }.onFailure {
            runCatching { indexTmpFile.delete() }
        }
    }

    /**
     * Reads only binary headers for legacy `.mcache` / `.fcache` files to recover duration
     * without allocating full audio payloads. For `.tcache` (48 kbps MP3), uses size estimate.
     */
    private fun peekDurationSafe(provider: TtsCacheProvider, file: File): Long = runCatching {
        when (provider) {
            TtsCacheProvider.MODAL -> {
                DataInputStream(BufferedInputStream(FileInputStream(file), 8 * 1024)).use { din ->
                    val magic = din.readInt()
                    val version = din.readInt()
                    if (magic != 0x4D544348 || version != 1) return@runCatching 0L
                    val count = din.readInt()
                    if (count <= 0 || count > ModalTtsProtocol.MAX_BATCH_CHUNKS_SERVER) return@runCatching 0L
                    var sum = 0L
                    for (i in 0 until count) {
                        val dur = din.readLong()
                        val len = din.readInt()
                        if (dur > 0L) sum += dur
                        if (len > 0) skipFully(din, len.toLong())
                    }
                    sum
                }
            }
            TtsCacheProvider.FISH_API -> {
                DataInputStream(BufferedInputStream(FileInputStream(file), 4 * 1024)).use { din ->
                    val magic = din.readInt()
                    val version = din.readInt()
                    if (magic != 0x46544348 || version != 1) return@runCatching 0L
                    din.readUTF() // format
                    din.readLong().coerceAtLeast(0L)
                }
            }
            TtsCacheProvider.EDGE -> {
                // 48 kbps MP3 ~= 6,000 bytes/sec
                ((file.length() * 1000L) / 6_000L).coerceAtLeast(0L)
            }
        }
    }.getOrDefault(0L)

    private fun skipFully(din: DataInputStream, bytes: Long) {
        var remaining = bytes
        while (remaining > 0L) {
            val skipped = din.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (din.read() == -1) break
                remaining -= 1L
            }
        }
    }

    companion object {
        const val INDEX_FILE_NAME = "tts_cache_index_v1.json"
        const val LEGACY_BOOK_ID = "__legacy__"
        const val LEGACY_BOOK_TITLE = "Unknown / Legacy"
        private const val INDEX_VERSION = 1
        private const val READ_FLUSH_INTERVAL_MS = 5_000L

        fun entryId(providerKey: String, cacheKey: String): String =
            "${providerKey.uppercase()}:$cacheKey"
    }
}
