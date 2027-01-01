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
 * 100 MB atomic LRU on-disk cache under `cacheDir/tts_fish_api/` dedicated exclusively to
 * Fish Audio hosted API chunks.
 *
 * Each `.fcache` file stores a validated audio container + measured duration, written to `.tmp`
 * and atomically renamed ONLY after container validation and PCM decode verification succeed.
 * Cache keys include provider, model, voice reference_id, all synthesis settings, and ordered
 * segment text hashes — NEVER the API key.
 */
class TtsFishApiDiskCache(
    private val cacheDir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val isProtectedKey: (String) -> Boolean = { false },
    private val onEntryEvicted: (String) -> Unit = {}
) {
    private val lock = Any()
    private val entries = LinkedHashMap<String, Long>(128, 0.75f, true)
    private var totalBytes: Long = 0L
    private var indexed = false

    fun currentTotalBytes(): Long = synchronized(lock) {
        ensureIndexedLocked()
        totalBytes
    }

    fun currentEntryCount(): Int = synchronized(lock) {
        ensureIndexedLocked()
        entries.size
    }

    fun peekMeta(key: String, expectedFormat: String): FishCachedChunkMeta? = synchronized(lock) {
        ensureIndexedLocked()
        val file = File(cacheDir, "$key.fcache")
        if (!file.exists()) {
            entries.remove(key)?.let { totalBytes = (totalBytes - it).coerceAtLeast(0L) }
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
                entries[key] = sz
                FishCachedChunkMeta(storedFormat, durationMs, sz)
            }
        }.onFailure {
            file.delete()
            entries.remove(key)?.let { totalBytes = (totalBytes - it).coerceAtLeast(0L) }
        }.getOrNull()
    }

    fun get(key: String, expectedFormat: String): FishCachedChunk? = synchronized(lock) {
        ensureIndexedLocked()
        val file = File(cacheDir, "$key.fcache")
        if (!file.exists()) {
            entries.remove(key)?.let { totalBytes = (totalBytes - it).coerceAtLeast(0L) }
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
                entries[key] = file.length()
                FishCachedChunk(storedFormat, durationMs, bytes)
            }
        }.onFailure {
            file.delete()
            entries.remove(key)?.let { totalBytes = (totalBytes - it).coerceAtLeast(0L) }
        }.getOrNull()
    }

    fun put(key: String, chunk: FishCachedChunk): Long = synchronized(lock) {
        if (chunk.audioBytes.size < 4 || chunk.durationMs <= 0L) return@synchronized 0L
        if (chunk.audioBytes.size.toLong() > maxBytes) return@synchronized 0L
        val fmt = FishApiProtocol.normalizeFormat(chunk.format)
        if (!FishApiProtocol.isValidContainer(chunk.audioBytes, fmt)) return@synchronized 0L
        ensureIndexedLocked()
        runCatching {
            cacheDir.mkdirs()
            val tmp = File(cacheDir, "$key.tmp")
            val dst = File(cacheDir, "$key.fcache")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 32 * 1024)).use { dout ->
                dout.writeInt(MAGIC)
                dout.writeInt(VERSION)
                dout.writeUTF(fmt)
                dout.writeLong(chunk.durationMs)
                dout.writeInt(chunk.audioBytes.size)
                dout.write(chunk.audioBytes)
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
            val file = File(cacheDir, "$key.fcache")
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
                if (f.name.endsWith(".fcache")) {
                    val key = f.name.removeSuffix(".fcache")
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
        val files = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".fcache") } ?: return
        files.sortedBy { it.lastModified() }.forEach { f ->
            val key = f.name.removeSuffix(".fcache")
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
            val file = File(cacheDir, "${oldest.key}.fcache")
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
