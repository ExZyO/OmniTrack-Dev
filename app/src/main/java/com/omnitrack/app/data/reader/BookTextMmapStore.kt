package com.omnitrack.app.data.reader

import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Per-book zero-heap flat binary chapter text store (`book_text_v1.bin` + `book_text_v1.idx`).
 *
 * Maps the flat UTF-8 file read-only into the OS page cache via `MappedByteBuffer` so a
 * 5M-word book occupies **0 bytes on Android's 256 MB Java heap**. Provides:
 * - Zero-alloc pure-ASCII raw byte scanning (byte offsets == UTF-16 `Char` offsets).
 * - Zero-alloc UTF-8 self-synchronizing chapter-skip pre-scan for non-ASCII chapters when
 *   searching ASCII queries without `'`/`"` (skips 80–99% of chapters without decoding).
 * - Single-chapter O(1) slice decoding for lazy snippet rendering and Unicode/replace-rule search.
 */
class BookTextMmapStore private constructor(
    val chapterCount: Int,
    private val byteOffsets: LongArray,
    private val byteLengths: IntArray,
    private val charLengths: IntArray,
    private val pureAsciiFlags: BooleanArray,
    private var channel: FileChannel?,
    private var mapped: MappedByteBuffer?
) : AutoCloseable {

    private val lock = Any()

    fun isPureAscii(chapterIndex: Int): Boolean =
        chapterIndex in 0 until chapterCount && pureAsciiFlags[chapterIndex]

    fun charLength(chapterIndex: Int): Int =
        if (chapterIndex in 0 until chapterCount) charLengths[chapterIndex] else 0

    fun byteLength(chapterIndex: Int): Int =
        if (chapterIndex in 0 until chapterCount) byteLengths[chapterIndex] else 0

    fun byteOffset(chapterIndex: Int): Long =
        if (chapterIndex in 0 until chapterCount) byteOffsets[chapterIndex] else 0L

    internal fun rawMappedBuffer(): ByteBuffer? = synchronized(lock) { mapped }

    internal fun rawByteOffsets(): LongArray = byteOffsets

    internal fun rawByteLengths(): IntArray = byteLengths

    /**
     * Copies a chapter's raw UTF-8 bytes into a caller-owned reusable [ByteArray] scratch buffer
     * so ART runs tight `ByteArray` BMH loops instead of per-byte `MappedByteBuffer.get(i)`.
     */
    fun copyChapterBytesInto(
        chapterIndex: Int,
        scratchBytes: ByteArray
    ): Pair<ByteArray, Int> {
        val slice = duplicateChapterBytes(chapterIndex) ?: return scratchBytes to 0
        val len = slice.remaining()
        val out = if (scratchBytes.size >= len) scratchBytes else ByteArray(maxOf(len, scratchBytes.size * 2))
        slice.get(out, 0, len)
        return out to len
    }

    /**
     * Thread-safe slice view of the chapter's raw UTF-8 bytes in the OS page cache.
     * Returns `null` for empty/missing chapters or after [close].
     */
    fun duplicateChapterBytes(chapterIndex: Int): ByteBuffer? {
        if (chapterIndex !in 0 until chapterCount) return null
        val len = byteLengths[chapterIndex]
        if (len <= 0) return null
        val buf = synchronized(lock) { mapped } ?: return null
        val off = byteOffsets[chapterIndex]
        if (off < 0L || off + len > buf.capacity().toLong()) return null
        return buf.duplicate().apply {
            position(off.toInt())
            limit(off.toInt() + len)
        }
    }

    /**
     * Zero-allocation UTF-8 byte pre-scan. Safe for ANY chapter (including `isPureAscii == false`)
     * as long as [asciiNeedle] is strictly pure ASCII (`<= 0x7F`) without `'`/`"`, because UTF-8
     * multi-byte sequences never contain bytes in `0x00..0x7F`.
     */
    fun chapterContainsAsciiBytes(
        chapterIndex: Int,
        asciiNeedle: ByteArray,
        caseSensitive: Boolean
    ): Boolean {
        val slice = duplicateChapterBytes(chapterIndex) ?: return false
        val start = slice.position()
        val end = slice.limit()
        val m = asciiNeedle.size
        if (m == 0 || end - start < m) return false
        val first = asciiNeedle[0]
        val lastStart = end - m
        var i = start
        while (i <= lastStart) {
            val b = slice.get(i)
            val fb = if (caseSensitive) b else foldAsciiLower(b)
            if (fb == first) {
                var j = 1
                var matched = true
                while (j < m) {
                    val cb = slice.get(i + j)
                    val fcb = if (caseSensitive) cb else foldAsciiLower(cb)
                    if (fcb != asciiNeedle[j]) {
                        matched = false
                        break
                    }
                    j++
                }
                if (matched) return true
            }
            i++
        }
        return false
    }

    /**
     * Decodes a single chapter's UTF-8 bytes into a fresh `String` on demand (for O(1) lazy
     * snippet rendering or single-chapter annotation probes).
     */
    fun readChapterText(chapterIndex: Int): String {
        val slice = duplicateChapterBytes(chapterIndex) ?: return ""
        val bytes = ByteArray(slice.remaining())
        slice.get(bytes)
        return String(bytes, StandardCharsets.UTF_8)
    }

    /**
     * Decodes a single chapter's UTF-8 bytes into a caller-owned reusable [CharBuffer] scratch
     * buffer (growing only when necessary for mega-chapters), avoiding per-chapter `String` churn.
     *
     * For chapters larger than 2 MB, callers should pass `isCancelled` checks between chapters;
     * this decoder resets cleanly per call and never retains memory inside the store.
     */
    private val threadLocalDecoder = object : ThreadLocal<java.nio.charset.CharsetDecoder>() {
        override fun initialValue(): java.nio.charset.CharsetDecoder =
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE)
    }

    fun decodeChapterInto(
        chapterIndex: Int,
        scratchChars: CharArray
    ): Pair<CharArray, Int> {
        val slice = duplicateChapterBytes(chapterIndex) ?: return scratchChars to 0
        val expectedChars = charLengths[chapterIndex].coerceAtLeast(1)
        val out = if (scratchChars.size >= expectedChars) scratchChars else CharArray(maxOf(expectedChars, scratchChars.size * 2))
        val decoder = (threadLocalDecoder.get() ?: StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)).apply { reset() }
        val cb = CharBuffer.wrap(out)
        val res = decoder.decode(slice, cb, true)
        if (res.isOverflow) {
            // Fallback growth if index charLength underestimated replacement characters
            val bigger = CharArray(maxOf(out.size * 2, slice.limit() - slice.position() + out.size))
            System.arraycopy(out, 0, bigger, 0, cb.position())
            val cb2 = CharBuffer.wrap(bigger, cb.position(), bigger.size - cb.position())
            decoder.decode(slice, cb2, true)
            decoder.flush(cb2)
            return bigger to cb2.position()
        }
        decoder.flush(cb)
        return out to cb.position()
    }

    override fun close() {
        synchronized(lock) {
            mapped = null
            runCatching { channel?.close() }
            channel = null
        }
    }

    companion object {
        const val BIN_FILE_NAME = "book_text_v1.bin"
        const val IDX_FILE_NAME = "book_text_v1.idx"
        const val RULES_BIN_FILE_NAME = "book_text_rules_v1.bin"
        const val RULES_IDX_FILE_NAME = "book_text_rules_v1.idx"
        const val RULES_FP_FILE_NAME = "book_text_rules_v1.fp"
        private const val IDX_MAGIC = 0x4F545458 // "OTTX"
        private const val IDX_VERSION = 1

        fun readRulesFingerprint(dir: File): String? = runCatching {
            val fpFile = File(dir, RULES_FP_FILE_NAME)
            if (!fpFile.exists() || fpFile.length() == 0L) null else fpFile.readText(StandardCharsets.UTF_8).trim()
        }.getOrNull()

        fun deleteRulesFiles(dir: File) {
            runCatching { File(dir, RULES_BIN_FILE_NAME).delete() }
            runCatching { File(dir, RULES_IDX_FILE_NAME).delete() }
            runCatching { File(dir, RULES_FP_FILE_NAME).delete() }
            runCatching { File(dir, "$RULES_BIN_FILE_NAME.tmp").delete() }
            runCatching { File(dir, "$RULES_IDX_FILE_NAME.tmp").delete() }
            runCatching { File(dir, "$RULES_FP_FILE_NAME.tmp").delete() }
        }

        fun foldAsciiLower(b: Byte): Byte {
            val v = b.toInt()
            return if (v in 65..90) (v + 32).toByte() else b
        }

        fun isAsciiPureBytes(bytes: ByteArray): Boolean {
            for (b in bytes) {
                if ((b.toInt() and 0x80) != 0) return false
            }
            return true
        }

        fun canUseAsciiBytePreScan(query: String): Boolean {
            if (query.isEmpty()) return false
            for (c in query) {
                val code = c.code
                if (code > 0x7F || c == '\'' || c == '"') return false
            }
            return true
        }

        fun toAsciiNeedleBytes(query: String, caseSensitive: Boolean): ByteArray {
            val out = ByteArray(query.length)
            for (i in query.indices) {
                val b = query[i].code.toByte()
                out[i] = if (caseSensitive) b else foldAsciiLower(b)
            }
            return out
        }

        /**
         * Atomically writes `book_text_v1.bin` and `book_text_v1.idx` using `.tmp` files +
         * `renameTo` so app crashes mid-write never leave a corrupted cache behind.
         */
        fun writeChaptersAtomically(
            dir: File,
            chapterCount: Int,
            isCancelled: () -> Boolean = { false },
            chapterTextProvider: (Int) -> String
        ): Boolean = writeChaptersAtomicallyTo(
            dir = dir,
            binFileName = BIN_FILE_NAME,
            idxFileName = IDX_FILE_NAME,
            chapterCount = chapterCount,
            rulesFingerprint = null,
            isCancelled = isCancelled,
            chapterTextProvider = chapterTextProvider
        )

        fun writeChaptersAtomicallyTo(
            dir: File,
            binFileName: String,
            idxFileName: String,
            chapterCount: Int,
            rulesFingerprint: String? = null,
            isCancelled: () -> Boolean = { false },
            chapterTextProvider: (Int) -> String
        ): Boolean = runCatching {
            if (isCancelled()) return@runCatching false
            dir.mkdirs()
            val binTmp = File(dir, "$binFileName.tmp")
            val idxTmp = File(dir, "$idxFileName.tmp")
            val fpTmp = if (rulesFingerprint != null) File(dir, "$RULES_FP_FILE_NAME.tmp") else null
            val binDst = File(dir, binFileName)
            val idxDst = File(dir, idxFileName)
            val fpDst = if (rulesFingerprint != null) File(dir, RULES_FP_FILE_NAME) else null

            val offsets = LongArray(chapterCount)
            val lengths = IntArray(chapterCount)
            val charLens = IntArray(chapterCount)
            val asciiFlags = BooleanArray(chapterCount)

            var cursor = 0L
            BufferedOutputStream(FileOutputStream(binTmp), 64 * 1024).use { binOut ->
                for (i in 0 until chapterCount) {
                    if (isCancelled()) {
                        binTmp.delete()
                        idxTmp.delete()
                        fpTmp?.delete()
                        return@runCatching false
                    }
                    val text = chapterTextProvider(i)
                    val utf8 = text.toByteArray(StandardCharsets.UTF_8)
                    offsets[i] = cursor
                    lengths[i] = utf8.size
                    charLens[i] = text.length
                    asciiFlags[i] = isAsciiPureBytes(utf8)
                    if (utf8.isNotEmpty()) {
                        binOut.write(utf8)
                        cursor += utf8.size.toLong()
                    }
                }
                binOut.flush()
            }

            DataOutputStream(BufferedOutputStream(FileOutputStream(idxTmp), 16 * 1024)).use { idxOut ->
                idxOut.writeInt(IDX_MAGIC)
                idxOut.writeInt(IDX_VERSION)
                idxOut.writeInt(chapterCount)
                idxOut.writeLong(cursor)
                for (i in 0 until chapterCount) {
                    idxOut.writeLong(offsets[i])
                    idxOut.writeInt(lengths[i])
                    idxOut.writeInt(charLens[i])
                    idxOut.writeByte(if (asciiFlags[i]) 1 else 0)
                }
                idxOut.flush()
            }

            if (fpTmp != null && rulesFingerprint != null) {
                fpTmp.writeText(rulesFingerprint, StandardCharsets.UTF_8)
            }

            val binOk = binTmp.renameTo(binDst)
            val idxOk = idxTmp.renameTo(idxDst)
            val fpOk = fpTmp == null || fpDst == null || fpTmp.renameTo(fpDst)
            if (!binOk || !idxOk || !fpOk) {
                binTmp.delete()
                idxTmp.delete()
                fpTmp?.delete()
                return@runCatching false
            }
            true
        }.getOrDefault(false)

        /**
         * Opens a flat binary text store + index read-only into OS page cache.
         * Safely guards `fileLen == 0L` so blank books never crash `FileChannel.map`.
         */
        fun openReadOnly(
            dir: File,
            expectedChapterCount: Int,
            binFileName: String = BIN_FILE_NAME,
            idxFileName: String = IDX_FILE_NAME
        ): BookTextMmapStore? = runCatching {
            val binFile = File(dir, binFileName)
            val idxFile = File(dir, idxFileName)
            if (!binFile.exists() || !idxFile.exists()) return@runCatching null

            val offsets: LongArray
            val lengths: IntArray
            val charLens: IntArray
            val asciiFlags: BooleanArray
            val totalBytes: Long
            DataInputStream(FileInputStream(idxFile).buffered(16 * 1024)).use { din ->
                if (din.readInt() != IDX_MAGIC) return@runCatching null
                if (din.readInt() != IDX_VERSION) return@runCatching null
                val count = din.readInt()
                if (count != expectedChapterCount) return@runCatching null
                totalBytes = din.readLong()
                offsets = LongArray(count)
                lengths = IntArray(count)
                charLens = IntArray(count)
                asciiFlags = BooleanArray(count)
                for (i in 0 until count) {
                    offsets[i] = din.readLong()
                    lengths[i] = din.readInt()
                    charLens[i] = din.readInt()
                    asciiFlags[i] = din.readByte().toInt() != 0
                }
            }

            val fileLen = binFile.length()
            if (fileLen != totalBytes) return@runCatching null
            if (fileLen == 0L) {
                return@runCatching BookTextMmapStore(
                    chapterCount = expectedChapterCount,
                    byteOffsets = offsets,
                    byteLengths = lengths,
                    charLengths = charLens,
                    pureAsciiFlags = asciiFlags,
                    channel = null,
                    mapped = null
                )
            }
            val raf = RandomAccessFile(binFile, "r")
            val fc = raf.channel
            val mapped = fc.map(FileChannel.MapMode.READ_ONLY, 0L, fileLen)
            BookTextMmapStore(
                chapterCount = expectedChapterCount,
                byteOffsets = offsets,
                byteLengths = lengths,
                charLengths = charLens,
                pureAsciiFlags = asciiFlags,
                channel = fc,
                mapped = mapped
            )
        }.getOrNull()
    }
}
