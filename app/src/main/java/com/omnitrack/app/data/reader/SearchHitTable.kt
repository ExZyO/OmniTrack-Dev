package com.omnitrack.app.data.reader

/**
 * Flat primitive-array table holding up to [MAX_STORED_HITS] search hit coordinates with zero
 * per-hit object allocation (~2.0 MB flat for 100,000 hits vs ~80–120 MB of `ReaderSearchMatch`).
 *
 * [totalMatchCount] continues counting accurately even beyond [MAX_STORED_HITS].
 */
class SearchHitTable(
    initialCapacity: Int = 256,
    val maxStoredHits: Int = MAX_STORED_HITS
) {
    private var capacity: Int = initialCapacity.coerceIn(16, maxStoredHits.coerceAtLeast(16))
    var chapterIndices: IntArray = IntArray(capacity)
        private set
    var charStarts: IntArray = IntArray(capacity)
        private set
    var charEnds: IntArray = IntArray(capacity)
        private set
    var occurrencesInChapter: IntArray = IntArray(capacity)
        private set
    var flags: IntArray = IntArray(capacity)
        private set

    var size: Int = 0
        private set

    /** Exact count of all matching occurrences found, including matches past [maxStoredHits]. */
    var totalMatchCount: Int = 0
        private set

    val isTruncated: Boolean
        get() = totalMatchCount > size

    fun addHit(
        chapterIndex: Int,
        charStart: Int,
        charEnd: Int,
        occurrenceInChapter: Int,
        isAhead: Boolean
    ): Boolean {
        totalMatchCount++
        if (size >= maxStoredHits) return false
        ensureCapacity(size + 1)
        val i = size
        chapterIndices[i] = chapterIndex
        charStarts[i] = charStart
        charEnds[i] = charEnd
        occurrencesInChapter[i] = occurrenceInChapter
        flags[i] = if (isAhead) FLAG_IS_AHEAD else 0
        size = i + 1
        return true
    }

    fun addOverflowCount(extra: Int) {
        if (extra > 0) totalMatchCount += extra
    }

    fun isAheadAt(index: Int): Boolean = (flags[index] and FLAG_IS_AHEAD) != 0

    fun progressPercentAt(index: Int, totalChapters: Int): Float {
        val denom = totalChapters.coerceAtLeast(1).toFloat()
        return (((chapterIndices[index] + 0.5f) / denom) * 100f).coerceIn(0f, 100f)
    }

    /** Finds the stored index matching `(chapterIndex, occurrenceInChapter)`, or `0`. */
    fun indexOfOccurrence(chapterIndex: Int, occurrenceInChapter: Int): Int {
        for (i in 0 until size) {
            if (chapterIndices[i] == chapterIndex && occurrencesInChapter[i] == occurrenceInChapter) {
                return i
            }
        }
        return 0
    }

    /** Appends all stored entries from [other] in order (respecting [maxStoredHits]). */
    fun appendFrom(other: SearchHitTable) {
        for (i in 0 until other.size) {
            addHit(
                chapterIndex = other.chapterIndices[i],
                charStart = other.charStarts[i],
                charEnd = other.charEnds[i],
                occurrenceInChapter = other.occurrencesInChapter[i],
                isAhead = other.isAheadAt(i)
            )
        }
        val overflow = other.totalMatchCount - other.size
        if (overflow > 0) totalMatchCount += overflow
    }

    /** Creates an immutable-length snapshot copy safe to pass to Compose during progressive streaming. */
    fun snapshotCopy(): SearchHitTable {
        val snap = SearchHitTable(initialCapacity = size.coerceAtLeast(16), maxStoredHits = maxStoredHits)
        if (size > 0) {
            System.arraycopy(chapterIndices, 0, snap.chapterIndices, 0, size)
            System.arraycopy(charStarts, 0, snap.charStarts, 0, size)
            System.arraycopy(charEnds, 0, snap.charEnds, 0, size)
            System.arraycopy(occurrencesInChapter, 0, snap.occurrencesInChapter, 0, size)
            System.arraycopy(flags, 0, snap.flags, 0, size)
            snap.size = size
        }
        snap.totalMatchCount = totalMatchCount
        return snap
    }

    private fun ensureCapacity(needed: Int) {
        if (needed <= capacity) return
        val grown = minOf(maxStoredHits.coerceAtLeast(needed), maxOf(capacity * 2, needed))
        chapterIndices = chapterIndices.copyOf(grown)
        charStarts = charStarts.copyOf(grown)
        charEnds = charEnds.copyOf(grown)
        occurrencesInChapter = occurrencesInChapter.copyOf(grown)
        flags = flags.copyOf(grown)
        capacity = grown
    }

    companion object {
        const val MAX_STORED_HITS = 100_000
        const val FLAG_IS_AHEAD = 1
    }
}
