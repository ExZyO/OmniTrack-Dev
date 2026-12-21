package com.omnitrack.app.data.reader

import androidx.annotation.Keep
import java.nio.ByteBuffer

/**
 * Stateless JNI bridge to the ARM64 NEON book-text search library (`libomnitrack_search.so`).
 * All threading, cancellation, and `MappedByteBuffer` lifecycle stay in Kotlin.
 * Falls back transparently to pure-Kotlin zero-decode BMH when unavailable (e.g. JVM unit tests).
 */
@Keep
object NativeBookSearchBridge {

    val isAvailable: Boolean = try {
        System.loadLibrary("omnitrack_search")
        true
    } catch (_: Throwable) {
        false
    }

    /**
     * Scans a batch of chapters inside [mappedBuffer].
     *
     * Output layout in [outPackedHits]: 4 ints per stored hit:
     * `[chapterIndex, charStart, charEnd, occurrenceInChapter, ...]`.
     *
     * Returns `(storedHitsWritten shl 32) or (totalMatchesInBatch and 0xFFFFFFFFL)`,
     * or `-1L` on invalid arguments/bounds.
     */
    external fun scanBatchAscii(
        mappedBuffer: ByteBuffer,
        chapterOffsets: LongArray,
        chapterLengths: IntArray,
        chapterIndices: IntArray,
        queryLowerBytes: ByteArray,
        caseSensitive: Boolean,
        wholeWord: Boolean,
        maxNewHits: Int,
        outPackedHits: IntArray
    ): Long

    /** Hints the kernel to asynchronously prefetch the mmap'd file into OS page cache. */
    external fun prefetchMappedBuffer(mappedBuffer: ByteBuffer)

    fun prefetchSafely(mappedBuffer: ByteBuffer?) {
        if (!isAvailable || mappedBuffer == null) return
        runCatching { prefetchMappedBuffer(mappedBuffer) }
    }
}
