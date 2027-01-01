package com.omnitrack.app.data.reader.tts

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

data class CachedEdgeMp3Entry(
    val mp3Bytes: ByteArray,
    val wordTimings: List<TtsWordTiming>
)

/**
 * 50 MB LRU on-disk cache (~2+ hours of 48 kbps Edge-TTS speech) under `cacheDir/tts_edge/`.
 * Keyed by `SHA-256(voice | speed | pitch | normalizedText)` so revisiting pages, pausing,
 * or changing volume replays offline instantly with zero network latency.
 */
class TtsEdgeDiskCache(
    private val cacheDir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val isProtectedKey: (String) -> Boolean = { false },
    private val onEntryEvicted: (String) -> Unit = {}
) {
    private val lock = Any()
    private val entries = LinkedHashMap<String, Long>(128, 0.75f, true) // key -> file bytes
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

    fun get(key: String): CachedEdgeMp3Entry? = synchronized(lock) {
        ensureIndexedLocked()
        val file = File(cacheDir, "$key.tcache")
        if (!file.exists()) {
            entries.remove(key)?.let { totalBytes = (totalBytes - it).coerceAtLeast(0L) }
            return@synchronized null
        }
        return@synchronized runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(file), 16 * 1024)).use { din ->
                val magic = din.readInt()
                if (magic != MAGIC) return@runCatching null
                val timingCount = din.readInt()
                val timings = if (timingCount > 0 && timingCount < 20_000) {
                    ArrayList<TtsWordTiming>(timingCount).apply {
                        repeat(timingCount) {
                            val offMs = din.readLong()
                            val durMs = din.readLong()
                            val txt = din.readUTF()
                            add(TtsWordTiming(text = txt, offsetMs = offMs, durationMs = durMs))
                        }
                    }
                } else emptyList()
                val mp3Len = din.readInt()
                if (mp3Len <= 0 || mp3Len > 20 * 1024 * 1024) return@runCatching null
                val mp3 = ByteArray(mp3Len)
                din.readFully(mp3)
                entries[key] = file.length() // bump LRU order
                CachedEdgeMp3Entry(mp3Bytes = mp3, wordTimings = timings)
            }
        }.onFailure {
            file.delete()
            entries.remove(key)?.let { totalBytes = (totalBytes - it).coerceAtLeast(0L) }
        }.getOrNull()
    }

    fun put(key: String, mp3Bytes: ByteArray, wordTimings: List<TtsWordTiming>) = synchronized(lock) {
        if (mp3Bytes.isEmpty() || mp3Bytes.size > maxBytes) return@synchronized
        ensureIndexedLocked()
        runCatching {
            cacheDir.mkdirs()
            val tmp = File(cacheDir, "$key.tmp")
            val dst = File(cacheDir, "$key.tcache")
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 16 * 1024)).use { dout ->
                dout.writeInt(MAGIC)
                dout.writeInt(wordTimings.size)
                for (t in wordTimings) {
                    dout.writeLong(t.offsetMs)
                    dout.writeLong(t.durationMs)
                    dout.writeUTF(t.text)
                }
                dout.writeInt(mp3Bytes.size)
                dout.write(mp3Bytes)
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
            } else {
                tmp.delete()
            }
        }
    }

    fun deleteKeys(keys: Collection<String>): Long = synchronized(lock) {
        ensureIndexedLocked()
        var freed = 0L
        for (key in keys) {
            val file = File(cacheDir, "$key.tcache")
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

    private fun ensureIndexedLocked() {
        if (indexed) return
        indexed = true
        entries.clear()
        totalBytes = 0L
        if (!cacheDir.exists()) return
        val files = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".tcache") } ?: return
        // Seed access-ordered map oldest-first so LRU eviction matches disk recency
        files.sortedBy { it.lastModified() }.forEach { f ->
            val key = f.name.removeSuffix(".tcache")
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
            val file = File(cacheDir, "${oldest.key}.tcache")
            if (!file.exists() || runCatching { file.delete() }.getOrDefault(false)) {
                totalBytes = (totalBytes - oldest.value).coerceAtLeast(0L)
                it.remove()
                evicted.add(oldest.key)
            }
        }
        evicted.forEach { onEntryEvicted(it) }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 50L * 1024L * 1024L // 50 MB (~2+ hrs @ 48 kbps)
        private const val MAGIC = 0x54544348 // "TTCH"

        fun buildCacheKey(
            voiceShortName: String,
            speedInt: Int,
            pitchInt: Int,
            normalizedText: String
        ): String {
            val md = MessageDigest.getInstance("SHA-256")
            md.update(voiceShortName.toByteArray(Charsets.UTF_8))
            md.update('|'.code.toByte())
            md.update(speedInt.toString().toByteArray(Charsets.UTF_8))
            md.update('|'.code.toByte())
            md.update(pitchInt.toString().toByteArray(Charsets.UTF_8))
            md.update('|'.code.toByte())
            md.update(normalizedText.trim().toByteArray(Charsets.UTF_8))
            val digest = md.digest()
            val hex = CharArray(digest.size * 2)
            val chars = "0123456789abcdef"
            for (i in digest.indices) {
                val b = digest[i].toInt() and 0xFF
                hex[i * 2] = chars[b ushr 4]
                hex[i * 2 + 1] = chars[b and 0x0F]
            }
            return String(hex)
        }
    }
}
