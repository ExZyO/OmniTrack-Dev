package com.omnitrack.app.data.reader.tts

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

data class FishCachedChunkMeta(
    val format: String,
    val durationMs: Long,
    val fileBytes: Long
)

/**
 * Atomic two-tier LRU disk cache for Fish Audio hosted API chunks:
 * - Ephemeral chunks live under `cacheDir` (`cacheDir/tts_fish_api/`) with a 100 MB **unpinned** LRU cap.
 * - Pinned chunks live under `pinnedDir` (`filesDir/tts_pinned/tts_fish_api/`) when provided,
 *   exempt from OS cache sweeps and never counted against the unpinned LRU cap.
 */
class TtsFishApiDiskCache(
    private val cacheDir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val pinnedDir: File? = null,
    private val isPinnedKey: (String) -> Boolean = { false },
    private val isProtectedKey: (String) -> Boolean = { false },
    private val onEntryEvicted: (String) -> Unit = {}
) {
    private val lock = Any()
    private val ephemeralEntries = LinkedHashMap<String, Long>(128, 0.75f, true)
    private val pinnedEntries = LinkedHashMap<String, Long>(64, 0.75f, false)
    private var indexed = false

    fun currentTotalBytes(): Long = synchronized(lock) {
        ensureIndexedLocked()
        ephemeralEntries.values.sum() + pinnedEntries.values.sum()
    }

    fun currentUnpinnedBytes(): Long = synchronized(lock) {
        ensureIndexedLocked()
        unpinnedEphemeralBytesLocked()
    }

    fun currentEntryCount(): Int = synchronized(lock) {
        ensureIndexedLocked()
        ephemeralEntries.size + pinnedEntries.size
    }

    fun isStoredInPinnedDir(key: String): Boolean = synchronized(lock) {
        val pDir = pinnedDir ?: return@synchronized false
        File(pDir, "$key.fcache").exists()
    }

    fun peekMeta(key: String, expectedFormat: String): FishCachedChunkMeta? = synchronized(lock) {
        ensureIndexedLocked()
        val (file, inPinned) = locateFileLocked(key) ?: run {
            ephemeralEntries.remove(key)
            pinnedEntries.remove(key)
            return@synchronized null
        }
        return@synchronized runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(file), 4 * 1024)).use { din ->
                val magic = din.readInt()
                val version = din.readInt()
                if (magic != MAGIC || version != VERSION) return@runCatching null
                val storedFormat = din.readUTF()
                if (storedFormat != FishApiProtocol.normalizeFormat(expectedFormat)) return@runCatching null
                val durationMs = din.readLong()
                val audioLen = din.readInt()
                if (durationMs <= 0L || audioLen < 4 || audioLen > MAX_SINGLE_CHUNK_BYTES) {
                    return@runCatching null
                }
                val hdr = ByteArray(4)
                din.readFully(hdr)
                if (!FishApiProtocol.isValidContainer(hdr, storedFormat)) return@runCatching null
                val sz = file.length()
                if (inPinned) pinnedEntries[key] = sz else ephemeralEntries[key] = sz
                FishCachedChunkMeta(storedFormat, durationMs, sz)
            }
        }.onFailure {
            file.delete()
            if (inPinned) pinnedEntries.remove(key) else ephemeralEntries.remove(key)
        }.getOrNull()
    }

    fun get(key: String, expectedFormat: String): FishCachedChunk? = synchronized(lock) {
        ensureIndexedLocked()
        val (file, inPinned) = locateFileLocked(key) ?: run {
            ephemeralEntries.remove(key)
            pinnedEntries.remove(key)
            return@synchronized null
        }
        return@synchronized runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(file), 32 * 1024)).use { din ->
                val magic = din.readInt()
                val version = din.readInt()
                if (magic != MAGIC || version != VERSION) return@runCatching null
                val storedFormat = din.readUTF()
                if (storedFormat != FishApiProtocol.normalizeFormat(expectedFormat)) return@runCatching null
                val durationMs = din.readLong()
                val audioLen = din.readInt()
                if (durationMs <= 0L || audioLen < 4 || audioLen > MAX_SINGLE_CHUNK_BYTES) {
                    return@runCatching null
                }
                val bytes = ByteArray(audioLen)
                din.readFully(bytes)
                if (!FishApiProtocol.isValidContainer(bytes, storedFormat)) return@runCatching null
                val sz = file.length()
                if (inPinned) pinnedEntries[key] = sz else ephemeralEntries[key] = sz
                FishCachedChunk(storedFormat, durationMs, bytes)
            }
        }.onFailure {
            file.delete()
            if (inPinned) pinnedEntries.remove(key) else ephemeralEntries.remove(key)
        }.getOrNull()
    }

    fun put(key: String, chunk: FishCachedChunk, pinned: Boolean = false): Long = synchronized(lock) {
        if (chunk.audioBytes.size < 4 || chunk.durationMs <= 0L) return@synchronized 0L
        if (!pinned && chunk.audioBytes.size.toLong() > maxBytes) return@synchronized 0L
        val fmt = FishApiProtocol.normalizeFormat(chunk.format)
        if (!FishApiProtocol.isValidContainer(chunk.audioBytes, fmt)) return@synchronized 0L
        ensureIndexedLocked()
        val writeToPinned = (pinned || isPinnedKey(key)) && pinnedDir != null
        val targetDir = if (writeToPinned) pinnedDir!! else cacheDir
        runCatching {
            targetDir.mkdirs()
            val tmp = File(targetDir, "$key.tmp")
            val dst = File(targetDir, "$key.fcache")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 32 * 1024)).use { dout ->
                dout.writeInt(MAGIC)
                dout.writeInt(VERSION)
                dout.writeUTF(fmt)
                dout.writeLong(chunk.durationMs)
                dout.writeInt(chunk.audioBytes.size)
                dout.write(chunk.audioBytes)
                dout.flush()
            }
            if (dst.exists()) dst.delete()
            if (tmp.renameTo(dst)) {
                val sz = dst.length()
                if (writeToPinned) {
                    pinnedEntries[key] = sz
                    ephemeralEntries.remove(key)
                    runCatching { File(cacheDir, "$key.fcache").delete() }
                } else {
                    ephemeralEntries[key] = sz
                    evictOverflowLocked()
                }
                sz
            } else {
                tmp.delete()
                0L
            }
        }.getOrDefault(0L)
    }

    /** Moves a cached entry between ephemeral (`cacheDir`) and pinned (`pinnedDir`). */
    fun moveTier(key: String, toPinned: Boolean): Boolean = synchronized(lock) {
        val pDir = pinnedDir ?: return@synchronized false
        ensureIndexedLocked()
        val epFile = File(cacheDir, "$key.fcache")
        val pinFile = File(pDir, "$key.fcache")
        if (toPinned) {
            if (pinFile.exists()) {
                val sz = pinFile.length()
                pinnedEntries[key] = sz
                ephemeralEntries.remove(key)
                if (epFile.exists()) runCatching { epFile.delete() }
                return@synchronized true
            }
            if (!epFile.exists()) return@synchronized false
            if (!TtsCacheTierFileOps.moveFileSafely(epFile, pinFile)) return@synchronized false
            ephemeralEntries.remove(key)
            pinnedEntries[key] = pinFile.length()
            true
        } else {
            if (epFile.exists()) {
                val sz = epFile.length()
                ephemeralEntries[key] = sz
                pinnedEntries.remove(key)
                if (pinFile.exists()) runCatching { pinFile.delete() }
                evictOverflowLocked()
                return@synchronized true
            }
            if (!pinFile.exists()) return@synchronized false
            if (!TtsCacheTierFileOps.moveFileSafely(pinFile, epFile)) return@synchronized false
            pinnedEntries.remove(key)
            ephemeralEntries[key] = epFile.length()
            evictOverflowLocked()
            true
        }
    }

    fun deleteKeys(keys: Collection<String>): Long = synchronized(lock) {
        ensureIndexedLocked()
        var freed = 0L
        for (key in keys) {
            freed += deleteSingleFromDirLocked(cacheDir, ephemeralEntries, key)
            pinnedDir?.let { freed += deleteSingleFromDirLocked(it, pinnedEntries, key) }
        }
        freed
    }

    private fun deleteSingleFromDirLocked(dir: File, map: MutableMap<String, Long>, key: String): Long {
        val file = File(dir, "$key.fcache")
        val fileLen = if (file.exists()) file.length() else 0L
        val deleted = !file.exists() || runCatching { file.delete() }.getOrDefault(false)
        if (!deleted) return 0L
        val tracked = map.remove(key) ?: 0L
        return maxOf(fileLen, tracked)
    }

    fun clearAll() = synchronized(lock) {
        ensureIndexedLocked()
        val evicted = ArrayList<String>()
        clearDirLocked(cacheDir, ephemeralEntries, evicted)
        pinnedDir?.let { clearDirLocked(it, pinnedEntries, evicted) }
        evicted.distinct().forEach { onEntryEvicted(it) }
    }

    private fun clearDirLocked(dir: File, map: MutableMap<String, Long>, evicted: MutableList<String>) {
        if (!dir.exists()) return
        dir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".fcache")) {
                val key = f.name.removeSuffix(".fcache")
                if (isProtectedKey(key) || isPinnedKey(key)) return@forEach
                if (runCatching { f.delete() }.getOrDefault(false)) {
                    map.remove(key)
                    evicted.add(key)
                }
            } else {
                runCatching { f.delete() }
            }
        }
    }

    private fun locateFileLocked(key: String): Pair<File, Boolean>? {
        pinnedDir?.let { pDir ->
            val pFile = File(pDir, "$key.fcache")
            if (pFile.exists()) return pFile to true
        }
        val eFile = File(cacheDir, "$key.fcache")
        if (eFile.exists()) return eFile to false
        return null
    }

    private fun ensureIndexedLocked() {
        if (indexed) return
        indexed = true
        ephemeralEntries.clear()
        pinnedEntries.clear()
        pinnedDir?.let { pDir ->
            if (pDir.exists()) {
                pDir.listFiles { f -> f.isFile && f.name.endsWith(".tmp") }?.forEach { runCatching { it.delete() } }
                pDir.listFiles { f -> f.isFile && f.name.endsWith(".fcache") }?.forEach { f ->
                    pinnedEntries[f.name.removeSuffix(".fcache")] = f.length()
                }
            }
        }
        if (cacheDir.exists()) {
            cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".tmp") }?.forEach { runCatching { it.delete() } }
            val files = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".fcache") } ?: return
            files.sortedBy { it.lastModified() }.forEach { f ->
                val key = f.name.removeSuffix(".fcache")
                if (key !in pinnedEntries) {
                    ephemeralEntries[key] = f.length()
                }
            }
        }
        evictOverflowLocked()
    }

    private fun unpinnedEphemeralBytesLocked(): Long {
        var sum = 0L
        for ((k, sz) in ephemeralEntries) {
            if (!isPinnedKey(k)) sum += sz
        }
        return sum
    }

    private fun evictOverflowLocked() {
        var unpinnedBytes = unpinnedEphemeralBytesLocked()
        if (unpinnedBytes <= maxBytes) return
        val it = ephemeralEntries.entries.iterator()
        val evicted = ArrayList<String>()
        while (unpinnedBytes > maxBytes && it.hasNext()) {
            val oldest = it.next()
            if (isPinnedKey(oldest.key) || isProtectedKey(oldest.key)) continue
            val file = File(cacheDir, "${oldest.key}.fcache")
            if (!file.exists() || runCatching { file.delete() }.getOrDefault(false)) {
                unpinnedBytes = (unpinnedBytes - oldest.value).coerceAtLeast(0L)
                it.remove()
                evicted.add(oldest.key)
            }
        }
        evicted.forEach { onEntryEvicted(it) }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 100L * 1024L * 1024L
        private const val MAX_SINGLE_CHUNK_BYTES = 15 * 1024 * 1024
        private const val MAGIC = 0x46544348 // "FTCH"
        private const val VERSION = 1

        fun buildChunkCacheKey(
            params: FishRequestParams,
            orderedTexts: List<String>
        ): String {
            val md = MessageDigest.getInstance("SHA-256")
            fun feed(part: String) {
                md.update(part.toByteArray(Charsets.UTF_8))
                md.update(0.toByte())
            }
            feed("fish_api_hosted_v1")
            feed(FishApiProtocol.BASE_URL)
            feed(params.model.id)
            feed(params.referenceId.trim())
            feed(FishApiProtocol.normalizeFormat(params.format))
            feed(params.effectiveBitrate.toString())
            feed(params.effectiveTemperatureKey)
            feed(params.effectiveTopPKey)
            feed(params.effectiveChunkLengthKey)
            feed(params.normalize.toString())
            feed(FishApiProtocol.normalizeLanguage(params.language))
            feed(params.effectiveLatency)
            feed(params.maxNewTokens.toString())
            feed(String.format(java.util.Locale.US, "%.3f", params.repetitionPenalty))
            feed(params.minChunkLength.toString())
            feed(params.conditionOnPreviousChunks.toString())
            feed(String.format(java.util.Locale.US, "%.3f", params.earlyStopThreshold))
            feed(orderedTexts.size.toString())
            orderedTexts.forEachIndexed { idx, txt ->
                feed("$idx:${sha256Hex(txt.trim())}")
            }
            return toHex(md.digest())
        }

        private fun sha256Hex(value: String): String {
            val md = MessageDigest.getInstance("SHA-256")
            return toHex(md.digest(value.toByteArray(Charsets.UTF_8)))
        }

        private fun toHex(bytes: ByteArray): String {
            val hex = CharArray(bytes.size * 2)
            val chars = "0123456789abcdef"
            for (i in bytes.indices) {
                val b = bytes[i].toInt() and 0xFF
                hex[i * 2] = chars[b ushr 4]
                hex[i * 2 + 1] = chars[b and 0x0F]
            }
            return String(hex)
        }
    }
}
