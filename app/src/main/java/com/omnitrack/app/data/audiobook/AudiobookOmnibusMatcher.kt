package com.omnitrack.app.data.audiobook

import com.omnitrack.app.data.db.entity.LocalAudiobookEntity

/**
 * Pure multi-audiobook / omnibus matcher, reordering, and chapter-assignment helper.
 *
 * Sign convention matches [AudiobookTimeMath]:
 * - `audioChapterIndex = readerChapterIndex + chapterSyncOffset`
 * - `readerChapterIndex = audioChapterIndex - chapterSyncOffset`
 *
 * Therefore, for an omnibus EPUB where Book 1 starts at EPUB chapter 0 (`offset = 0`), Book 2
 * starts at EPUB chapter 40 (`offset = -40`), and Book 3 starts at EPUB chapter 85 (`offset = -85`),
 * a volume's starting EPUB chapter index is `-chapterSyncOffset`.
 */
object AudiobookOmnibusMatcher {

    /** Returns the 0-based EPUB chapter index where audio chapter 0 of [vol] begins. */
    fun startReaderChapterOf(vol: LocalAudiobookEntity): Int = -vol.chapterSyncOffset

    /**
     * Sorts linked volumes cleanly in omnibus reading order:
     * 1. If the user explicitly reordered volumes (distinct positive [LocalAudiobookEntity.sortOrder]),
     *    respect that exact manual order first.
     * 2. Otherwise sort by ascending starting EPUB chapter (`-chapterSyncOffset`), breaking ties
     *    by natural-number title order (e.g. "Book 1", "Book 2", ..., "Book 10").
     */
    fun sortVolumes(volumes: List<LocalAudiobookEntity>): List<LocalAudiobookEntity> {
        if (volumes.size <= 1) return volumes
        val hasManualOrder = volumes.any { it.sortOrder > 0 } &&
            volumes.map { it.sortOrder }.distinct().size > 1
        return if (hasManualOrder) {
            volumes.sortedWith(
                compareBy<LocalAudiobookEntity> { if (it.sortOrder > 0) it.sortOrder else Int.MAX_VALUE }
                    .thenBy { startReaderChapterOf(it) }
                    .thenBy { naturalSortKey(it.displayTitle) }
            )
        } else {
            volumes.sortedWith(
                compareBy<LocalAudiobookEntity> { startReaderChapterOf(it) }
                    .thenBy { naturalSortKey(it.displayTitle) }
                    .thenBy { naturalSortKey(it.fileName) }
            )
        }
    }

    /**
     * Computes sequential `chapterSyncOffset` values chaining [orderedVolumes] back-to-back
     * starting from [firstStartReaderChapter] (e.g. Vol 1: Ch 1..40 -> offset 0, Vol 2: Ch 41..85
     * -> offset -40, Vol 3: Ch 86..120 -> offset -85).
     */
    fun computeAutoAlignedOffsets(
        orderedVolumes: List<LocalAudiobookEntity>,
        firstStartReaderChapter: Int = 0
    ): Map<String, Int> {
        if (orderedVolumes.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Int>(orderedVolumes.size)
        var cursor = firstStartReaderChapter.coerceAtLeast(0)
        for (vol in orderedVolumes) {
            out[vol.uri] = (-cursor).coerceIn(-5000, 5000)
            cursor += chapterCountOf(vol).coerceAtLeast(1)
        }
        return out
    }

    /**
     * Picks the best linked audiobook volume for the reader's [readerChapterIndex]:
     * 1. Exact span match: a volume whose `[startReaderCh .. startReaderCh + chapterCount - 1]`
     *    contains [readerChapterIndex]. If multiple overlap, prefers the highest starting chapter
     *    <= readerChapterIndex, breaking ties by most recently played.
     * 2. Nearest preceding volume (`startReaderCh <= readerChapterIndex`) if the reader is slightly
     *    past a volume's last chapter.
     * 3. Fallback: most recently played volume, or the first sorted volume.
     */
    fun findBestVolumeForReaderChapter(
        volumes: List<LocalAudiobookEntity>,
        readerChapterIndex: Int
    ): LocalAudiobookEntity? {
        if (volumes.isEmpty()) return null
        if (volumes.size == 1) return volumes.first()
        val sorted = sortVolumes(volumes)
        val hasDistinctOffsets = sorted.map { it.chapterSyncOffset }.distinct().size > 1

        if (hasDistinctOffsets) {
            val containing = sorted.filter { vol ->
                val count = chapterCountOf(vol).coerceAtLeast(1)
                val start = startReaderChapterOf(vol)
                val end = start + count - 1
                readerChapterIndex in start..end
            }
            if (containing.isNotEmpty()) {
                return containing.maxWith(
                    compareBy<LocalAudiobookEntity> { startReaderChapterOf(it) }
                        .thenBy { it.lastPlayedMs }
                )
            }
            val preceding = sorted.filter { startReaderChapterOf(it) <= readerChapterIndex }
            if (preceding.isNotEmpty()) {
                return preceding.maxWith(
                    compareBy<LocalAudiobookEntity> { startReaderChapterOf(it) }
                        .thenBy { it.lastPlayedMs }
                )
            }
        }
        return sorted.maxByOrNull { it.lastPlayedMs }?.takeIf { it.lastPlayedMs > 0L }
            ?: sorted.first()
    }

    /**
     * Finds the next volume in an omnibus right after [currentUri] (used to auto-advance when
     * Book 1 finishes playing and Book 2 is linked to the same omnibus).
     */
    fun findNextVolume(
        volumes: List<LocalAudiobookEntity>,
        currentUri: String
    ): LocalAudiobookEntity? {
        if (volumes.size <= 1) return null
        val sorted = sortVolumes(volumes)
        val idx = sorted.indexOfFirst { it.uri == currentUri }
        if (idx < 0 || idx + 1 >= sorted.size) return null
        return sorted[idx + 1]
    }

    /**
     * Computes the exact `chapterSyncOffset` that aligns [audioChapterIndex] to
     * [readerChapterIndex] in one tap ("Match Current Chapter"), satisfying
     * `readerToAudioChapter(readerChapterIndex, offset) == audioChapterIndex`.
     */
    fun computeSyncOffsetForCurrentChapter(
        readerChapterIndex: Int,
        audioChapterIndex: Int
    ): Int = (audioChapterIndex - readerChapterIndex).coerceIn(-5000, 5000)

    /**
     * Human-readable chapter range badge for a volume in an omnibus (e.g. "EPUB Ch. 41–85" or "12 ch").
     */
    fun volumeChapterRangeLabel(vol: LocalAudiobookEntity, isMultiVolume: Boolean): String {
        val count = chapterCountOf(vol)
        val startIdx = startReaderChapterOf(vol)
        if (!isMultiVolume || (vol.chapterSyncOffset == 0 && count <= 1)) {
            return if (count > 1) "$count ch" else AudiobookTimeMath.formatDurationShort(vol.durationMs)
        }
        val startCh = (startIdx + 1).coerceAtLeast(1)
        val endCh = (startIdx + count.coerceAtLeast(1)).coerceAtLeast(startCh)
        return if (endCh > startCh) "EPUB Ch. $startCh–$endCh" else "EPUB Ch. $startCh"
    }

    fun chapterCountOf(vol: LocalAudiobookEntity): Int =
        AudiobookPlayerPersistence.decodeChapters(vol).size

    private fun naturalSortKey(name: String): String =
        name.lowercase().replace(Regex("\\d+")) { m -> m.value.padStart(8, '0') }
}
