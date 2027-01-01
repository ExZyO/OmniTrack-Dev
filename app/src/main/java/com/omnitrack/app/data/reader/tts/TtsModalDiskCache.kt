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
 * 100 MB atomic LRU on-disk cache (~7+ hours of 32 kbps Opus speech) under `cacheDir/tts_modal/`.
 *
 * Each `.mcache` file stores a complete, validated batch window (written to `.tmp` and atomically
 * renamed ONLY after all chunks are verified). Keys hash provider, server URL identity, voice,
 * synthesis parameters, and ordered chunk texts — never the API key.
 */
class TtsModalDiskCache(
    private val cacheDir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val isProtectedKey: (String) -> Boolean = { false },
    private val onEntryEvicted: (String) -> Unit = {}
) {
    private val lock = Any()
    private val entries = LinkedHashMap<String, Long>(64, 0.75f, true)
    private var totalBytes: Long = 0L
    private var indexed = false

    fun maxBudgetBytes(): Long = maxBytes

    fun currentTotalBytes(): Long = synchronized(lock) {
        ensureIndexedLocked()
        totalBytes
    }

    fun currentEntryCount(): Int = synchronized(lock) {
        ensureIndexedLocked()
        entries.size
    }

    /**
     * Validates headers/chunk count and returns chunk durations + file size WITHOUT allocating
     * full OGG payloads in RAM. Used by the background chapter sprint to skip disk-cached windows
     * cleanly without waking the GPU or consuming heap.
     */
    fun peekMeta(key: String, expectedChunkCount: Int): ModalCachedWindowMeta? = synchronized(lock) {
        ensureIndexedLocked()
        val file = File(cacheDir, "$key.mcache")
        if (!file.exists()) {
            entries.remove(key)?.let { totalBytes = (totalBytes - it).coerceAtLeast(0L) }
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
                            if (skipped > 0L) {
                                remaining -= skipped
                            } else {
                                if (din.read() == -1) return@runCatching null
                                remaining -= 1L
                            }
                        }
                    }
                }
                val sz = file.length()
                entries[key] = sz // bump LRU recency
                ModalCachedWindowMeta(chunkDurationsMs = durations, fileBytes = sz)
            }
        }.onFailure {
            file.delete()
            entries.remove(key)?.let { totalBytes = (totalBytes - it).coerceAtLeast(0L) }
        }.getOrNull()
    }

    fun get(key: String, expectedChunkCount: Int): List<ModalValidatedChunk>? = synchronized(lock) {
        ensureIndexedLocked()
        val file = File(cacheDir, "$key.mcache")
        if (!file.exists()) {
            entries.remove(key)?.let { totalBytes = (totalBytes - it).coerceAtLeast(0L) }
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
                entries[key] = file.length()
                chunks
            }
        }.onFailure {
            file.delete()
            entries.remove(key)?.let { totalBytes = (totalBytes - it).coerceAtLeast(0L) }
        }.getOrNull()
    }

    /** Atomically persists a validated batch window and returns written bytes (or 0L on skip/failure). */
    fun put(key: String, validatedChunks: List<ModalValidatedChunk>): Long = synchronized(lock) {
        if (validatedChunks.isEmpty()) return@synchronized 0L
        val payloadEstimate = validatedChunks.sumOf { it.oggBytes.size.toLong() + 12L }
        if (payloadEstimate > maxBytes) return@synchronized 0L
        ensureIndexedLocked()
        runCatching {
            cacheDir.mkdirs()
            val tmp = File(cacheDir, "$key.tmp")
            val dst = File(cacheDir, "$key.mcache")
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
            val oldSize = entries.remove(key) ?: 0L
            totalBytes = (totalBytes - oldSize).coerceAtLeast(0L)
            if (dst.exists()) dst.delete()
            if (tmp.renameTo(dst)) {
                val sz = dst.length()
                entries[key] = sz
                totalBytes += sz
                evictOverflowLocked()
                sz
            } else {
                tmp.delete()
                0L
            }
        }.getOrDefault(0L)
    }

    fun deleteKeys(keys: Collection<String>): Long = synchronized(lock) {
        ensureIndexedLocked()
        var freed = 0L
        for (key in keys) {
            val file = File(cacheDir, "$key.mcache")
            val fileLen = if (file.exists()) file.length() else 0L
            val deleted = !file.exists() || runCatching { file.delete() }.getOrDefault(false)
            if (deleted) {
                val tracked = entries.remove(key) ?: fileLen
                totalBytes = (totalBytes - tracked).coerceAtLeast(0L)
                freed += maxOf(fileLen, tracked)
            }
        }
        freed
    }

    fun clearAll() = synchronized(lock) {
        ensureIndexedLocked()
        val evicted = ArrayList<String>()
        if (cacheDir.exists()) {
            cacheDir.listFiles()?.forEach { f ->
                if (f.name.endsWith(".mcache")) {
                    val key = f.name.removeSuffix(".mcache")
                    if (isProtectedKey(key)) return@forEach
                    if (runCatching { f.delete() }.getOrDefault(false)) {
                        entries.remove(key)?.let { totalBytes = (totalBytes - it).coerceAtLeast(0L) }
                        evicted.add(key)
                    }
                } else {
                    runCatching { f.delete() }
                }
            }
        }
        evicted.forEach { onEntryEvicted(it) }
    }

    private fun ensureIndexedLocked() {
        if (indexed) return
        indexed = true
        entries.clear()
        totalBytes = 0L
        if (!cacheDir.exists()) return
        cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".tmp") }?.forEach {
            runCatching { it.delete() }
        }
        val files = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".mcache") } ?: return
        files.sortedBy { it.lastModified() }.forEach { f ->
            val key = f.name.removeSuffix(".mcache")
            val sz = f.length()
            entries[key] = sz
            totalBytes += sz
        }
        evictOverflowLocked()
    }

    private fun evictOverflowLocked() {
        if (totalBytes <= maxBytes) return
        val it = entries.entries.iterator()
        val evicted = ArrayList<String>()
        while (totalBytes > maxBytes && it.hasNext()) {
            val oldest = it.next()
            if (isProtectedKey(oldest.key)) continue
            val file = File(cacheDir, "${oldest.key}.mcache")
            if (!file.exists() || runCatching { file.delete() }.getOrDefault(false)) {
                totalBytes = (totalBytes - oldest.value).coerceAtLeast(0L)
                it.remove()
                evicted.add(oldest.key)
            }
        }
        evicted.forEach { onEntryEvicted(it) }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 100L * 1024L * 1024L // 100 MB (~7+ hrs @ 32 kbps Opus)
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
