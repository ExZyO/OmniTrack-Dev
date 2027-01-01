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
 * Two-tier LRU disk cache for Edge-TTS chunks:
 * - Ephemeral chunks live under `cacheDir` (`cacheDir/tts_edge/`) with a 50 MB **unpinned** LRU cap.
 * - Pinned chunks live under `pinnedDir` (`filesDir/tts_pinned/tts_edge/`) when provided.
 */
class TtsEdgeDiskCache(
    private val cacheDir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val pinnedDir: File? = null,
    private val isPinnedKey: (String) -> Boolean = { false },
    private val isProtectedKey: (String) -> Boolean = { false },
    private val onEntryEvicted: (String) -> Unit = {}
) {
    private val lock = Any()
    private val ephemeralEntries = LinkedHashMap<String, Long>(128, 0.75f, true)
    private val pinnedEntries = LinkedHashMap<String, Long>(32, 0.75f, false)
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
        File(pDir, "$key.tcache").exists()
    }

    fun get(key: String): CachedEdgeMp3Entry? = synchronized(lock) {
        ensureIndexedLocked()
        val (file, inPinned) = locateFileLocked(key) ?: run {
            ephemeralEntries.remove(key)
            pinnedEntries.remove(key)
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
                val sz = file.length()
                if (inPinned) pinnedEntries[key] = sz else ephemeralEntries[key] = sz
                CachedEdgeMp3Entry(mp3Bytes = mp3, wordTimings = timings)
            }
        }.onFailure {
            file.delete()
            if (inPinned) pinnedEntries.remove(key) else ephemeralEntries.remove(key)
        }.getOrNull()
    }

    fun put(key: String, mp3Bytes: ByteArray, wordTimings: List<TtsWordTiming>, pinned: Boolean = false) =
        synchronized(lock) {
            if (mp3Bytes.isEmpty()) return@synchronized
            if (!pinned && mp3Bytes.size.toLong() > maxBytes) return@synchronized
            ensureIndexedLocked()
            val writeToPinned = (pinned || isPinnedKey(key)) && pinnedDir != null
            val targetDir = if (writeToPinned) pinnedDir!! else cacheDir
            runCatching {
                targetDir.mkdirs()
                val tmp = File(targetDir, "$key.tmp")
                val dst = File(targetDir, "$key.tcache")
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
                if (dst.exists()) dst.delete()
                if (tmp.renameTo(dst)) {
                    val sz = dst.length()
                    if (writeToPinned) {
                        pinnedEntries[key] = sz
                        ephemeralEntries.remove(key)
                        runCatching { File(cacheDir, "$key.tcache").delete() }
                    } else {
                        ephemeralEntries[key] = sz
                        evictOverflowLocked()
                    }
                } else {
                    tmp.delete()
                }
            }
        }

    fun moveTier(key: String, toPinned: Boolean): Boolean = synchronized(lock) {
        val pDir = pinnedDir ?: return@synchronized false
        ensureIndexedLocked()
        val epFile = File(cacheDir, "$key.tcache")
        val pinFile = File(pDir, "$key.tcache")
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
        val file = File(dir, "$key.tcache")
        val fileLen = if (file.exists()) file.length() else 0L
        val deleted = !file.exists() || runCatching { file.delete() }.getOrDefault(false)
        if (!deleted) return 0L
        val tracked = map.remove(key) ?: 0L
        return maxOf(fileLen, tracked)
    }

    private fun locateFileLocked(key: String): Pair<File, Boolean>? {
        pinnedDir?.let { pDir ->
            val pFile = File(pDir, "$key.tcache")
            if (pFile.exists()) return pFile to true
        }
        val eFile = File(cacheDir, "$key.tcache")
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
                pDir.listFiles { f -> f.isFile && f.name.endsWith(".tcache") }?.forEach { f ->
                    pinnedEntries[f.name.removeSuffix(".tcache")] = f.length()
                }
            }
        }
        if (cacheDir.exists()) {
            cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".tmp") }?.forEach { runCatching { it.delete() } }
            val files = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".tcache") } ?: return
            files.sortedBy { it.lastModified() }.forEach { f ->
                val key = f.name.removeSuffix(".tcache")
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
            val file = File(cacheDir, "${oldest.key}.tcache")
            if (!file.exists() || runCatching { file.delete() }.getOrDefault(false)) {
                unpinnedBytes = (unpinnedBytes - oldest.value).coerceAtLeast(0L)
                it.remove()
                evicted.add(oldest.key)
            }
        }
        evicted.forEach { onEntryEvicted(it) }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 50L * 1024L * 1024L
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
