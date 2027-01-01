package com.omnitrack.app.data.reader.tts

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

data class ModalCachedWindowMeta(
    val chunkDurationsMs: LongArray,
    val fileBytes: Long
)

/**
 * Atomic two-tier LRU disk cache for Modal Fish S2 Pro batch windows:
 * - Ephemeral windows live under `cacheDir` (`cacheDir/tts_modal/`) with a 100 MB **unpinned** LRU cap.
 * - Pinned windows live under `pinnedDir` (`filesDir/tts_pinned/tts_modal/`) when provided,
 *   exempt from OS cache sweeps and never counted against the unpinned LRU cap.
 */
class TtsModalDiskCache(
    private val cacheDir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val pinnedDir: File? = null,
    private val isPinnedKey: (String) -> Boolean = { false },
    private val isProtectedKey: (String) -> Boolean = { false },
    private val onEntryEvicted: (String) -> Unit = {}
) {
    private val lock = Any()
    private val ephemeralEntries = LinkedHashMap<String, Long>(64, 0.75f, true)
    private val pinnedEntries = LinkedHashMap<String, Long>(32, 0.75f, false)
    private var indexed = false

    fun maxBudgetBytes(): Long = maxBytes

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
        File(pDir, "$key.mcache").exists()
    }

    fun peekMeta(key: String, expectedChunkCount: Int): ModalCachedWindowMeta? = synchronized(lock) {
        ensureIndexedLocked()
        val (file, inPinned) = locateFileLocked(key) ?: run {
            ephemeralEntries.remove(key)
            pinnedEntries.remove(key)
            return@synchronized null
        }
        return@synchronized runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(file), 8 * 1024)).use { din ->
                val magic = din.readInt()
                val version = din.readInt()
                if (magic != MAGIC || version != VERSION) return@runCatching null
                val count = din.readInt()
                if (count != expectedChunkCount || count <= 0 || count > ModalTtsProtocol.MAX_BATCH_CHUNKS_SERVER) {
                    return@runCatching null
                }
                val durations = LongArray(count)
                val hdr = ByteArray(4)
                for (i in 0 until count) {
                    durations[i] = din.readLong()
                    val oggLen = din.readInt()
                    if (oggLen < 0 || oggLen > MAX_SINGLE_CHUNK_BYTES) return@runCatching null
                    if (oggLen > 0) {
                        if (oggLen < 4) return@runCatching null
                        din.readFully(hdr)
                        if (!ModalTtsProtocol.isOggHeader(hdr)) return@runCatching null
                        var remaining = (oggLen - 4).toLong()
                        while (remaining > 0L) {
                            val skipped = din.skip(remaining)
                            if (skipped > 0L) remaining -= skipped
                            else {
                                if (din.read() == -1) return@runCatching null
                                remaining -= 1L
                            }
                        }
                    }
                }
                val sz = file.length()
                if (inPinned) pinnedEntries[key] = sz else ephemeralEntries[key] = sz
                ModalCachedWindowMeta(chunkDurationsMs = durations, fileBytes = sz)
            }
        }.onFailure {
            file.delete()
            if (inPinned) pinnedEntries.remove(key) else ephemeralEntries.remove(key)
        }.getOrNull()
    }

    fun get(key: String, expectedChunkCount: Int): List<ModalValidatedChunk>? = synchronized(lock) {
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
                val count = din.readInt()
                if (count != expectedChunkCount || count <= 0 || count > ModalTtsProtocol.MAX_BATCH_CHUNKS_SERVER) {
                    return@runCatching null
                }
                val chunks = ArrayList<ModalValidatedChunk>(count)
                for (i in 0 until count) {
                    val durationMs = din.readLong()
                    val oggLen = din.readInt()
                    if (oggLen < 0 || oggLen > MAX_SINGLE_CHUNK_BYTES) return@runCatching null
                    val bytes = ByteArray(oggLen)
                    if (oggLen > 0) {
                        din.readFully(bytes)
                        if (!ModalTtsProtocol.isOggHeader(bytes)) return@runCatching null
                    }
                    chunks.add(ModalValidatedChunk(index = i, durationMs = durationMs, oggBytes = bytes))
                }
                val sz = file.length()
                if (inPinned) pinnedEntries[key] = sz else ephemeralEntries[key] = sz
                chunks
            }
        }.onFailure {
            file.delete()
            if (inPinned) pinnedEntries.remove(key) else ephemeralEntries.remove(key)
        }.getOrNull()
    }

    fun put(key: String, validatedChunks: List<ModalValidatedChunk>, pinned: Boolean = false): Long = synchronized(lock) {
        if (validatedChunks.isEmpty()) return@synchronized 0L
        val payloadEstimate = validatedChunks.sumOf { it.oggBytes.size.toLong() + 12L }
        if (!pinned && payloadEstimate > maxBytes) return@synchronized 0L
        ensureIndexedLocked()
        val writeToPinned = (pinned || isPinnedKey(key)) && pinnedDir != null
        val targetDir = if (writeToPinned) pinnedDir!! else cacheDir
        runCatching {
            targetDir.mkdirs()
            val tmp = File(targetDir, "$key.tmp")
            val dst = File(targetDir, "$key.mcache")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 32 * 1024)).use { dout ->
                dout.writeInt(MAGIC)
                dout.writeInt(VERSION)
                dout.writeInt(validatedChunks.size)
                for (chunk in validatedChunks) {
                    dout.writeLong(chunk.durationMs)
                    dout.writeInt(chunk.oggBytes.size)
                    if (chunk.oggBytes.isNotEmpty()) {
                        dout.write(chunk.oggBytes)
                    }
                }
                dout.flush()
            }
            if (dst.exists()) dst.delete()
            if (tmp.renameTo(dst)) {
                val sz = dst.length()
                if (writeToPinned) {
                    pinnedEntries[key] = sz
                    ephemeralEntries.remove(key)
                    runCatching { File(cacheDir, "$key.mcache").delete() }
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

    fun moveTier(key: String, toPinned: Boolean): Boolean = synchronized(lock) {
        val pDir = pinnedDir ?: return@synchronized false
        ensureIndexedLocked()
        val epFile = File(cacheDir, "$key.mcache")
        val pinFile = File(pDir, "$key.mcache")
        if (toPinned) {
            if (pinFile.exists()) {
                pinnedEntries[key] = pinFile.length()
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
                ephemeralEntries[key] = epFile.length()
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
        val file = File(dir, "$key.mcache")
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
            if (f.name.endsWith(".mcache")) {
                val key = f.name.removeSuffix(".mcache")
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
            val pFile = File(pDir, "$key.mcache")
            if (pFile.exists()) return pFile to true
        }
        val eFile = File(cacheDir, "$key.mcache")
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
                pDir.listFiles { f -> f.isFile && f.name.endsWith(".mcache") }?.forEach { f ->
                    pinnedEntries[f.name.removeSuffix(".mcache")] = f.length()
                }
            }
        }
        if (cacheDir.exists()) {
            cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".tmp") }?.forEach { runCatching { it.delete() } }
            val files = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".mcache") } ?: return
            files.sortedBy { it.lastModified() }.forEach { f ->
                val key = f.name.removeSuffix(".mcache")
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
            val file = File(cacheDir, "${oldest.key}.mcache")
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
        private const val MAX_SINGLE_CHUNK_BYTES = 10 * 1024 * 1024
        private const val MAGIC = 0x4D544348 // "MTCH"
        private const val VERSION = 1

        fun buildWindowCacheKey(
            ttsUrl: String,
            voice: String,
            bitrateKbps: Int,
            temperature: Float,
            topP: Float,
            maxNewTokens: Int,
            chunkTexts: List<String>
        ): String {
            val serverIdentityHash = sha256Hex(ModalTtsProtocol.normalizeBaseUrl(ttsUrl).lowercase())
            val md = MessageDigest.getInstance("SHA-256")
            fun feed(part: String) {
                md.update(part.toByteArray(Charsets.UTF_8))
                md.update(0.toByte())
            }
            feed("modal_fish_s2pro_v1")
            feed(serverIdentityHash)
            feed(voice.trim())
            feed(bitrateKbps.toString())
            feed(String.format(java.util.Locale.US, "%.3f", temperature))
            feed(String.format(java.util.Locale.US, "%.3f", topP))
            feed(maxNewTokens.toString())
            feed(chunkTexts.size.toString())
            chunkTexts.forEachIndexed { idx, text ->
                feed("$idx:${sha256Hex(text.trim())}")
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
