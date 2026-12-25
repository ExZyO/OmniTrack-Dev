package com.omnitrack.app.data.reader

import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

enum class ReaderSearchDirection {
    ALL,
    AHEAD,
    BACKWARDS
}

data class SearchableChapterBlock(
    val blockIndex: Int,
    val text: String
) {
    fun normalized(normalizer: (String) -> String): String = normalizer(text)

    fun normalizedLower(normalizer: (String) -> String): String =
        normalizer(text).lowercase(Locale.ROOT)

    fun probeNormalizedLower(): String =
        ReaderAnnotationLocator.normalizeForProbeMatch(text).lowercase(Locale.ROOT)
}

data class SearchableChapter(
    val chapterIndex: Int,
    val chapterTitle: String,
    val blocks: List<SearchableChapterBlock>
)

data class ReaderSearchMatch(
    val chapterIndex: Int,
    val chapterTitle: String,
    val blockIndex: Int,
    val snippet: String,
    val matchStartInSnippet: Int,
    val matchEndInSnippet: Int,
    val progressPercent: Float,
    val isAhead: Boolean,
    val matchOccurrenceInChapter: Int = 0,
    val charStartInChapter: Int = 0
)

data class ReaderSearchStats(
    val engine: String,
    val asciiSkipped: Int,
    val totalChapters: Int,
    val firstBatchMs: Long,
    val totalMs: Long
)

/**
 * Pure, instant full-book search engine supporting Search Ahead / Search Backwards from the
 * user's exact current reading spot, Case-Sensitive search, and Whole-Word matching.
 */
object ReaderSearchEngine {

    fun search(
        chapters: List<SearchableChapter>,
        query: String,
        currentChapterIndex: Int,
        currentBlockIndex: Int,
        direction: ReaderSearchDirection,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false,
        maxResults: Int = 50_000,
        candidateChapterIndices: Set<Int>? = null,
        isCancelled: () -> Boolean = { false },
        totalChaptersOverride: Int = chapters.size
    ): List<ReaderSearchMatch> {
        val cleanQuery = normalizeForSearch(query.trim())
        if (cleanQuery.isEmpty() || chapters.isEmpty() || isCancelled()) return emptyList()
        if (candidateChapterIndices != null && candidateChapterIndices.isEmpty()) return emptyList()

        val cleanQueryLower = if (caseSensitive) cleanQuery else cleanQuery.lowercase(Locale.ROOT)
        val totalChapters = totalChaptersOverride.coerceAtLeast(1)
        val regex = if (wholeWord) {
            val escaped = Regex.escape(cleanQuery)
            val opts = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            Regex("""(?<![\p{L}\p{N}_])$escaped(?![\p{L}\p{N}_])""", opts)
        } else null

        val matches = ArrayList<ReaderSearchMatch>(minOf(maxResults, 256))

        fun scanBlockInto(
            ch: SearchableChapter,
            blk: SearchableChapterBlock,
            isAhead: Boolean,
            out: MutableList<ReaderSearchMatch>,
            occurrenceStart: Int,
            emitLimit: Int
        ): Int {
            var occ = occurrenceStart
            val text = blk.text
            if (text.length < cleanQuery.length || isCancelled()) return occ

            if (regex != null) {
                val normalizedText = blk.normalized(::normalizeForSearch)
                for (m in regex.findAll(normalizedText)) {
                    if (isCancelled()) break
                    if (out.size < emitLimit) {
                        out.add(
                            buildMatch(
                                chapter = ch,
                                block = blk,
                                start = m.range.first,
                                end = m.range.last + 1,
                                totalChapters = totalChapters,
                                isAhead = isAhead,
                                occurrenceInChapter = occ,
                                charStartInChapter = m.range.first
                            )
                        )
                    }
                    occ++
                    if (out.size >= emitLimit) break
                }
            } else {
                // Case-sensitive ART SIMD indexOf fast path (10–30x faster than ignoreCase = true)
                val haystack = if (caseSensitive) {
                    blk.normalized(::normalizeForSearch)
                } else {
                    blk.normalizedLower(::normalizeForSearch)
                }
                val needle = if (caseSensitive) cleanQuery else cleanQueryLower
                var fromIdx = 0
                val step = needle.length.coerceAtLeast(1)
                while (fromIdx <= haystack.length - needle.length && !isCancelled()) {
                    val found = haystack.indexOf(needle, startIndex = fromIdx)
                    if (found < 0) break
                    if (out.size < emitLimit) {
                        out.add(
                            buildMatch(
                                chapter = ch,
                                block = blk,
                                start = found,
                                end = found + needle.length,
                                totalChapters = totalChapters,
                                isAhead = isAhead,
                                occurrenceInChapter = occ,
                                charStartInChapter = found
                            )
                        )
                    }
                    occ++
                    if (out.size >= emitLimit) break
                    fromIdx = found + step
                }
            }
            return occ
        }

        when (direction) {
            ReaderSearchDirection.ALL -> {
                for (ch in chapters) {
                    if (matches.size >= maxResults || isCancelled()) break
                    if (candidateChapterIndices != null && ch.chapterIndex !in candidateChapterIndices) continue
                    var chOcc = 0
                    for (blk in ch.blocks) {
                        if (matches.size >= maxResults || isCancelled()) break
                        chOcc = scanBlockInto(ch, blk, isAhead = ch.chapterIndex >= currentChapterIndex, out = matches, occurrenceStart = chOcc, emitLimit = maxResults)
                    }
                }
            }
            ReaderSearchDirection.AHEAD -> {
                for (ch in chapters) {
                    if (matches.size >= maxResults || isCancelled()) break
                    if (ch.chapterIndex < currentChapterIndex) continue
                    if (candidateChapterIndices != null && ch.chapterIndex !in candidateChapterIndices) continue
                    var chOcc = 0
                    for (blk in ch.blocks) {
                        if (matches.size >= maxResults || isCancelled()) break
                        if (ch.chapterIndex == currentChapterIndex && blk.blockIndex < currentBlockIndex) {
                            val skipped = ArrayList<ReaderSearchMatch>(4)
                            chOcc = scanBlockInto(ch, blk, isAhead = false, out = skipped, occurrenceStart = chOcc, emitLimit = Int.MAX_VALUE)
                            continue
                        }
                        chOcc = scanBlockInto(ch, blk, isAhead = true, out = matches, occurrenceStart = chOcc, emitLimit = maxResults)
                    }
                }
            }
            ReaderSearchDirection.BACKWARDS -> {
                for (i in chapters.indices.reversed()) {
                    if (matches.size >= maxResults || isCancelled()) break
                    val ch = chapters[i]
                    if (ch.chapterIndex > currentChapterIndex) continue
                    if (candidateChapterIndices != null && ch.chapterIndex !in candidateChapterIndices) continue
                    val chapterMatches = ArrayList<ReaderSearchMatch>()
                    var chOcc = 0
                    for (blk in ch.blocks) {
                        if (isCancelled()) break
                        if (ch.chapterIndex == currentChapterIndex && blk.blockIndex > currentBlockIndex) continue
                        chOcc = scanBlockInto(ch, blk, isAhead = false, out = chapterMatches, occurrenceStart = chOcc, emitLimit = maxResults)
                    }
                    for (k in chapterMatches.indices.reversed()) {
                        if (matches.size >= maxResults) break
                        matches.add(chapterMatches[k])
                    }
                }
            }
        }

        return if (isCancelled()) emptyList() else matches
    }

    /**
     * Parallelized search across CPU cores preserving exact reading order and occurrence counts.
     */
    suspend fun searchFast(
        chapters: List<SearchableChapter>,
        query: String,
        currentChapterIndex: Int,
        currentBlockIndex: Int,
        direction: ReaderSearchDirection,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false,
        maxResults: Int = 50_000,
        candidateChapterIndices: Set<Int>? = null,
        isCancelled: () -> Boolean = { false },
        totalChaptersOverride: Int = chapters.size
    ): List<ReaderSearchMatch> {
        val eligibleCount = if (candidateChapterIndices != null) candidateChapterIndices.size else chapters.size
        if (eligibleCount < 60 || direction != ReaderSearchDirection.ALL || isCancelled()) {
            return search(
                chapters = chapters,
                query = query,
                currentChapterIndex = currentChapterIndex,
                currentBlockIndex = currentBlockIndex,
                direction = direction,
                caseSensitive = caseSensitive,
                wholeWord = wholeWord,
                maxResults = maxResults,
                candidateChapterIndices = candidateChapterIndices,
                isCancelled = isCancelled
            )
        }
        val filtered = if (candidateChapterIndices != null) {
            chapters.filter { it.chapterIndex in candidateChapterIndices }
        } else chapters
        val totalChapters = totalChaptersOverride.coerceAtLeast(1)
        val workers = minOf(4, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
        val chunkSize = (filtered.size + workers - 1) / workers
        val chunks = filtered.chunked(chunkSize)
        return coroutineScope {
            val partials = chunks.map { chunk ->
                async(Dispatchers.Default) {
                    search(
                        chapters = chunk,
                        query = query,
                        currentChapterIndex = currentChapterIndex,
                        currentBlockIndex = currentBlockIndex,
                        direction = ReaderSearchDirection.ALL,
                        caseSensitive = caseSensitive,
                        wholeWord = wholeWord,
                        maxResults = maxResults,
                        isCancelled = isCancelled,
                        totalChaptersOverride = totalChapters
                    )
                }
            }.awaitAll()
            if (isCancelled()) return@coroutineScope emptyList()
            val merged = ArrayList<ReaderSearchMatch>(minOf(maxResults, partials.sumOf { it.size }))
            for (part in partials) {
                val room = maxResults - merged.size
                if (room <= 0) break
                if (part.size <= room) merged.addAll(part) else merged.addAll(part.subList(0, room))
            }
            merged
        }
    }

    /**
     * Zero-heap memory-mapped full-book search returning a compact primitive [SearchHitTable]
     * (capped at [maxStoredHits] = 100,000 hits / ~2 MB flat, with exact `totalMatchCount` past cap).
     *
     * Strategy per chapter:
     * 1. Pure-ASCII query without `'`/`"` + no replace rules + `isPureAscii == true`:
     *    direct zero-alloc byte scan on `MappedByteBuffer` (byte offset == UTF-16 `Char` offset).
     * 2. Pure-ASCII query without `'`/`"` + no replace rules + `isPureAscii == false`:
     *    zero-alloc UTF-8 self-synchronizing byte pre-scan to skip 80–99% of chapters immediately,
     *    decoding only matching chapters into a reused thread-local `CharArray` for exact UTF-16 offsets.
     * 3. Unicode / quote / replace-rule queries:
     *    single-chapter decode into reused thread-local `CharArray` with mega-chapter cancellation checks.
     *
     * Processes ordered batches of 16 chapters across up to 4 workers and merges each batch in
     * strict chapter order before checking [maxStoredHits], preventing missing early chapters.
     */
    suspend fun searchMapped(
        store: BookTextMmapStore,
        query: String,
        currentChapterIndex: Int,
        direction: ReaderSearchDirection,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false,
        compiledReplaceRules: List<CompiledReplaceRule> = emptyList(),
        candidateChapterIndices: Set<Int>? = null,
        maxStoredHits: Int = SearchHitTable.MAX_STORED_HITS,
        isCancelled: () -> Boolean = { false },
        onBatchUpdate: (suspend (snapshot: SearchHitTable, isFinal: Boolean) -> Unit)? = null,
        onStats: ((asciiSkipped: Int, totalChapters: Int, elapsedMs: Long) -> Unit)? = null,
        onDetailedStats: ((ReaderSearchStats) -> Unit)? = null
    ): SearchHitTable {
        val t0 = System.currentTimeMillis()
        var firstBatchMs = -1L
        var lastEmitMs = 0L
        var emittedOnce = false
        val result = SearchHitTable(initialCapacity = 256, maxStoredHits = maxStoredHits)
        val cleanQuery = normalizeForSearch(query.trim())
        if (cleanQuery.isEmpty() || store.chapterCount <= 0 || isCancelled()) {
            onBatchUpdate?.invoke(result, true)
            return result
        }
        if (candidateChapterIndices != null && candidateChapterIndices.isEmpty()) {
            onBatchUpdate?.invoke(result, true)
            return result
        }

        val hasReplaceRules = compiledReplaceRules.isNotEmpty()
        val canBytePreScan = !hasReplaceRules && BookTextMmapStore.canUseAsciiBytePreScan(cleanQuery)
        val asciiNeedle = if (canBytePreScan) {
            BookTextMmapStore.toAsciiNeedleBytes(cleanQuery, caseSensitive)
        } else null
        val useNativeNeon = asciiNeedle != null &&
            !hasReplaceRules &&
            direction != ReaderSearchDirection.BACKWARDS &&
            NativeBookSearchBridge.isAvailable &&
            store.rawMappedBuffer() != null
        val engineName = when {
            useNativeNeon -> "neon"
            asciiNeedle != null -> "kotlin_bmh"
            else -> "unicode"
        }
        val cleanQueryLower = if (caseSensitive) cleanQuery else cleanQuery.lowercase(Locale.ROOT)
        val needleStr = if (caseSensitive) cleanQuery else cleanQueryLower
        val wholeWordRegex = if (wholeWord) {
            val escaped = Regex.escape(cleanQuery)
            val opts = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            Regex("""(?<![\p{L}\p{N}_])$escaped(?![\p{L}\p{N}_])""", opts)
        } else null

        val orderedChapters = buildList(store.chapterCount) {
            val iter = when (direction) {
                ReaderSearchDirection.ALL -> 0 until store.chapterCount
                ReaderSearchDirection.AHEAD -> currentChapterIndex.coerceIn(0, store.chapterCount) until store.chapterCount
                ReaderSearchDirection.BACKWARDS -> currentChapterIndex.coerceIn(0, store.chapterCount - 1) downTo 0
            }
            for (chIdx in iter) {
                if (candidateChapterIndices != null && chIdx !in candidateChapterIndices) continue
                add(chIdx)
            }
        }
        if (orderedChapters.isEmpty()) {
            onBatchUpdate?.invoke(result, true)
            return result
        }

        val workers = minOf(4, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
        val batches = orderedChapters.chunked(16)
        val asciiSkipped = AtomicInteger(0)
        val workerLocalScratch = object : ThreadLocal<CharArray>() {
            override fun initialValue(): CharArray = CharArray(32 * 1024)
        }
        val workerLocalBytes = object : ThreadLocal<ByteArray>() {
            override fun initialValue(): ByteArray = ByteArray(64 * 1024)
        }

        return coroutineScope {
            val allOffsets = if (useNativeNeon) store.rawByteOffsets() else null
            val allLengths = if (useNativeNeon) store.rawByteLengths() else null
            val rawMapped = if (useNativeNeon) store.rawMappedBuffer() else null
            for (batch in batches) {
                if (isCancelled()) return@coroutineScope SearchHitTable(16, maxStoredHits)
                val neonUsedForBatch = if (useNativeNeon && rawMapped != null && allOffsets != null && allLengths != null && asciiNeedle != null) {
                    val remainingBudget = (maxStoredHits - result.size).coerceAtLeast(0)
                    val chIdxArr = IntArray(batch.size) { batch[it] }
                    val offArr = LongArray(batch.size) { allOffsets[batch[it]] }
                    val lenArr = IntArray(batch.size) { allLengths[batch[it]] }
                    val packCap = minOf(remainingBudget, 32_768)
                    val packedOut = IntArray(packCap.coerceAtLeast(1) * 4)
                    val ret = NativeBookSearchBridge.scanBatchAscii(
                        mappedBuffer = rawMapped,
                        chapterOffsets = offArr,
                        chapterLengths = lenArr,
                        chapterIndices = chIdxArr,
                        queryLowerBytes = asciiNeedle,
                        caseSensitive = caseSensitive,
                        wholeWord = wholeWord,
                        maxNewHits = packCap,
                        outPackedHits = packedOut
                    )
                    if (ret >= 0L) {
                        val stored = (ret ushr 32).toInt()
                        val totalInBatch = (ret and 0xFFFFFFFFL).toInt()
                        for (k in 0 until stored) {
                            val base = k * 4
                            val chIdx = packedOut[base]
                            result.addHit(
                                chapterIndex = chIdx,
                                charStart = packedOut[base + 1],
                                charEnd = packedOut[base + 2],
                                occurrenceInChapter = packedOut[base + 3],
                                isAhead = chIdx >= currentChapterIndex
                            )
                        }
                        val overflow = totalInBatch - stored
                        if (overflow > 0) result.addOverflowCount(overflow)
                        true
                    } else false
                } else false

                if (!neonUsedForBatch) {
                    val partials = if (batch.size < 4 || workers <= 1) {
                        listOf(
                            scanChapterBatch(
                                store = store,
                                batch = batch,
                                direction = direction,
                                currentChapterIndex = currentChapterIndex,
                                needleStr = needleStr,
                                asciiNeedle = asciiNeedle,
                                caseSensitive = caseSensitive,
                                wholeWord = wholeWord,
                                wholeWordRegex = wholeWordRegex,
                                compiledReplaceRules = compiledReplaceRules,
                                maxHitsPerChapter = maxStoredHits,
                                scratchProvider = { workerLocalScratch.get() ?: CharArray(32 * 1024) },
                                scratchSaver = { workerLocalScratch.set(it) },
                                byteScratchProvider = { workerLocalBytes.get() ?: ByteArray(64 * 1024) },
                                byteScratchSaver = { workerLocalBytes.set(it) },
                                isCancelled = isCancelled,
                                asciiSkipped = asciiSkipped
                            )
                        )
                    } else {
                        val subSize = (batch.size + workers - 1) / workers
                        batch.chunked(subSize).map { sub ->
                            async(Dispatchers.Default) {
                                scanChapterBatch(
                                    store = store,
                                    batch = sub,
                                    direction = direction,
                                    currentChapterIndex = currentChapterIndex,
                                    needleStr = needleStr,
                                    asciiNeedle = asciiNeedle,
                                    caseSensitive = caseSensitive,
                                    wholeWord = wholeWord,
                                    wholeWordRegex = wholeWordRegex,
                                    compiledReplaceRules = compiledReplaceRules,
                                    maxHitsPerChapter = maxStoredHits,
                                    scratchProvider = { workerLocalScratch.get() ?: CharArray(32 * 1024) },
                                    scratchSaver = { workerLocalScratch.set(it) },
                                    byteScratchProvider = { workerLocalBytes.get() ?: ByteArray(64 * 1024) },
                                    byteScratchSaver = { workerLocalBytes.set(it) },
                                    isCancelled = isCancelled,
                                    asciiSkipped = asciiSkipped
                                )
                            }
                        }.awaitAll()
                    }
                    if (isCancelled()) return@coroutineScope SearchHitTable(16, maxStoredHits)
                    // Strict chapter-order merge before cap check guarantees early chapters are never dropped
                    for (part in partials) {
                        result.appendFrom(part)
                    }
                }
                val now = System.currentTimeMillis()
                if (firstBatchMs < 0L && result.size > 0) {
                    firstBatchMs = now - t0
                }
                if (onBatchUpdate != null && !isCancelled()) {
                    val shouldEmitFirst = !emittedOnce && (result.size >= 64 || batch === batches.first())
                    val shouldThrottleEmit = emittedOnce && (now - lastEmitMs) >= 50L
                    if (shouldEmitFirst || shouldThrottleEmit) {
                        emittedOnce = true
                        lastEmitMs = now
                        onBatchUpdate(result.snapshotCopy(), false)
                    }
                }
            }
            val totalMs = System.currentTimeMillis() - t0
            if (firstBatchMs < 0L) firstBatchMs = totalMs
            onBatchUpdate?.invoke(result.snapshotCopy(), true)
            onStats?.invoke(asciiSkipped.get(), orderedChapters.size, totalMs)
            onDetailedStats?.invoke(
                ReaderSearchStats(
                    engine = engineName,
                    asciiSkipped = asciiSkipped.get(),
                    totalChapters = orderedChapters.size,
                    firstBatchMs = firstBatchMs,
                    totalMs = totalMs
                )
            )
            result
        }
    }

    private fun scanChapterBatch(
        store: BookTextMmapStore,
        batch: List<Int>,
        direction: ReaderSearchDirection,
        currentChapterIndex: Int,
        needleStr: String,
        asciiNeedle: ByteArray?,
        caseSensitive: Boolean,
        wholeWord: Boolean,
        wholeWordRegex: Regex?,
        compiledReplaceRules: List<CompiledReplaceRule>,
        maxHitsPerChapter: Int,
        scratchProvider: () -> CharArray,
        scratchSaver: (CharArray) -> Unit,
        byteScratchProvider: () -> ByteArray,
        byteScratchSaver: (ByteArray) -> Unit,
        isCancelled: () -> Boolean,
        asciiSkipped: AtomicInteger? = null
    ): SearchHitTable {
        val local = SearchHitTable(initialCapacity = 64, maxStoredHits = maxHitsPerChapter)
        var scratch = scratchProvider()
        var byteScratch = byteScratchProvider()
        val hasRules = compiledReplaceRules.isNotEmpty()
        for (chIdx in batch) {
            if (isCancelled()) break
            if (store.byteLength(chIdx) < needleStr.length) continue
            val isAhead = chIdx >= currentChapterIndex

            // Zero-decode ByteArray BMH fast path (handles both pure-ASCII AND mixed UTF-8 chapters
            // with exact UTF-16 Char offsets and zero String/CharArray allocation!)
            if (asciiNeedle != null && store.byteLength(chIdx) <= MEGA_CHAPTER_BYTES) {
                val (copiedBytes, byteLen) = store.copyChapterBytesInto(chIdx, byteScratch)
                byteScratch = copiedBytes
                val hitsBefore = local.totalMatchCount
                Utf8BmhScanner.scanChapterBytes(
                    bytes = copiedBytes,
                    length = byteLen,
                    chapterIndex = chIdx,
                    asciiNeedle = asciiNeedle,
                    caseSensitive = caseSensitive,
                    wholeWord = wholeWord,
                    isAhead = isAhead,
                    reverseEmit = direction == ReaderSearchDirection.BACKWARDS,
                    out = local,
                    isCancelled = isCancelled
                )
                if (local.totalMatchCount == hitsBefore) {
                    asciiSkipped?.incrementAndGet()
                }
                continue
            }

            // Decode single chapter into reused thread-local CharArray (exact UTF-16 Char offsets)
            val byteLen = store.byteLength(chIdx)
            val (decodedChars, charLen) = store.decodeChapterInto(chIdx, scratch)
            scratch = decodedChars
            if (charLen < needleStr.length || isCancelled()) continue

            val rawChapter = String(decodedChars, 0, charLen)
            val effective = if (hasRules) ReaderTextReplacer.apply(rawChapter, compiledReplaceRules) else rawChapter
            val normalized = normalizeForSearch(effective)
            val chapterHits = if (direction == ReaderSearchDirection.BACKWARDS) SearchHitTable(32, maxHitsPerChapter) else local
            var occ = 0
            if (wholeWordRegex != null) {
                // Chunk mega-chapters (> 2 MB) softly with overlap for cancellation responsiveness
                if (byteLen > MEGA_CHAPTER_BYTES) {
                    val stepChunk = 512 * 1024
                    var chunkStart = 0
                    while (chunkStart < normalized.length && !isCancelled()) {
                        val chunkEnd = (chunkStart + stepChunk).coerceAtMost(normalized.length)
                        val sub = normalized.substring(chunkStart, chunkEnd)
                        for (m in wholeWordRegex.findAll(sub)) {
                            if (isCancelled()) break
                            val absS = chunkStart + m.range.first
                            val absE = chunkStart + m.range.last + 1
                            chapterHits.addHit(chIdx, absS, absE, occ, isAhead)
                            occ++
                        }
                        chunkStart = chunkEnd
                    }
                } else {
                    for (m in wholeWordRegex.findAll(normalized)) {
                        if (isCancelled()) break
                        chapterHits.addHit(chIdx, m.range.first, m.range.last + 1, occ, isAhead)
                        occ++
                    }
                }
            } else {
                val haystack = if (caseSensitive) normalized else normalized.lowercase(Locale.ROOT)
                var fromIdx = 0
                val step = needleStr.length.coerceAtLeast(1)
                var iterGuard = 0
                while (fromIdx <= haystack.length - needleStr.length) {
                    if ((++iterGuard and 0x3FF) == 0 && isCancelled()) break
                    val found = haystack.indexOf(needleStr, startIndex = fromIdx)
                    if (found < 0) break
                    chapterHits.addHit(chIdx, found, found + needleStr.length, occ, isAhead)
                    occ++
                    fromIdx = found + step
                }
            }
            if (direction == ReaderSearchDirection.BACKWARDS && !isCancelled()) {
                for (k in chapterHits.size - 1 downTo 0) {
                    local.addHit(
                        chapterIndex = chapterHits.chapterIndices[k],
                        charStart = chapterHits.charStarts[k],
                        charEnd = chapterHits.charEnds[k],
                        occurrenceInChapter = chapterHits.occurrencesInChapter[k],
                        isAhead = false
                    )
                }
                val overflow = chapterHits.totalMatchCount - chapterHits.size
                if (overflow > 0) local.addOverflowCount(overflow)
            }
        }
        scratchSaver(scratch)
        byteScratchSaver(byteScratch)
        return local
    }

    private fun scanPureAsciiBytesInto(
        store: BookTextMmapStore,
        chapterIndex: Int,
        asciiNeedle: ByteArray,
        caseSensitive: Boolean,
        isAhead: Boolean,
        reverseEmit: Boolean,
        out: SearchHitTable,
        isCancelled: () -> Boolean
    ) {
        val slice = store.duplicateChapterBytes(chapterIndex) ?: return
        val base = slice.position()
        val limit = slice.limit()
        val m = asciiNeedle.size
        if (m == 0 || limit - base < m) return
        val first = asciiNeedle[0]
        val lastStart = limit - m
        val temp = if (reverseEmit) SearchHitTable(32, out.maxStoredHits) else out
        var occ = 0
        var i = base
        var iterGuard = 0
        while (i <= lastStart) {
            if ((++iterGuard and 0x3FFF) == 0 && isCancelled()) break
            val b = slice.get(i)
            val fb = if (caseSensitive) b else BookTextMmapStore.foldAsciiLower(b)
            if (fb == first) {
                var j = 1
                var matched = true
                while (j < m) {
                    val cb = slice.get(i + j)
                    val fcb = if (caseSensitive) cb else BookTextMmapStore.foldAsciiLower(cb)
                    if (fcb != asciiNeedle[j]) {
                        matched = false
                        break
                    }
                    j++
                }
                if (matched) {
                    val charStart = i - base
                    temp.addHit(chapterIndex, charStart, charStart + m, occ, isAhead)
                    occ++
                    i += m
                    continue
                }
            }
            i++
        }
        if (reverseEmit && !isCancelled()) {
            for (k in temp.size - 1 downTo 0) {
                out.addHit(
                    chapterIndex = temp.chapterIndices[k],
                    charStart = temp.charStarts[k],
                    charEnd = temp.charEnds[k],
                    occurrenceInChapter = temp.occurrencesInChapter[k],
                    isAhead = false
                )
            }
            val overflow = temp.totalMatchCount - temp.size
            if (overflow > 0) out.addOverflowCount(overflow)
        }
    }

    /** Builds a single [ReaderSearchMatch] snippet lazily from raw chapter text (zero retained list cost). */
    fun buildMatchFromChapterText(
        chapterIndex: Int,
        chapterTitle: String,
        text: String,
        charStart: Int,
        charEnd: Int,
        totalChapters: Int,
        isAhead: Boolean,
        occurrenceInChapter: Int
    ): ReaderSearchMatch {
        val safeS = charStart.coerceIn(0, text.length)
        val safeE = charEnd.coerceIn(safeS, text.length)
        var ctxStart = (safeS - 54).coerceAtLeast(0)
        if (ctxStart > 0) {
            // Snap forward to a clean word boundary so previews don't start mid-word.
            val limit = (ctxStart + 18).coerceAtMost(safeS)
            var idx = ctxStart
            while (idx < limit && !text[idx].isWhitespace()) idx++
            while (idx < safeS && text[idx].isWhitespace()) idx++
            if (idx < safeS) ctxStart = idx
        }
        var ctxEnd = (safeE + 84).coerceAtMost(text.length)
        if (ctxEnd < text.length) {
            // Snap backward to a clean word boundary so previews don't end mid-word.
            val limit = (ctxEnd - 18).coerceAtLeast(safeE)
            var idx = ctxEnd
            while (idx > limit && !text[idx - 1].isWhitespace()) idx--
            while (idx > safeE && text[idx - 1].isWhitespace()) idx--
            if (idx > safeE) ctxEnd = idx
        }
        val prefix = if (ctxStart > 0) "…" else ""
        val suffix = if (ctxEnd < text.length) "…" else ""
        val sb = StringBuilder(ctxEnd - ctxStart + 4)
        sb.append(prefix)
        var hlStart = sb.length
        var hlEnd = sb.length
        var prevSpace = false
        for (i in ctxStart until ctxEnd) {
            if (i == safeS) hlStart = sb.length
            val ch = text[i]
            if (ch.isWhitespace()) {
                if (!prevSpace && sb.length > prefix.length) {
                    sb.append(' ')
                    prevSpace = true
                }
            } else {
                sb.append(ch)
                prevSpace = false
            }
            if (i + 1 == safeE) hlEnd = sb.length
        }
        while (sb.length > prefix.length && sb[sb.length - 1] == ' ') {
            sb.setLength(sb.length - 1)
        }
        sb.append(suffix)
        val snippet = sb.toString()
        val safeHlStart = hlStart.coerceIn(0, snippet.length)
        val safeHlEnd = hlEnd.coerceIn(safeHlStart, snippet.length)
        val pct = (((chapterIndex + 0.5f) / totalChapters.coerceAtLeast(1).toFloat()) * 100f).coerceIn(0f, 100f)
        return ReaderSearchMatch(
            chapterIndex = chapterIndex,
            chapterTitle = chapterTitle,
            blockIndex = 0,
            snippet = snippet,
            matchStartInSnippet = safeHlStart,
            matchEndInSnippet = safeHlEnd,
            progressPercent = pct,
            isAhead = isAhead,
            matchOccurrenceInChapter = occurrenceInChapter,
            charStartInChapter = safeS
        )
    }

    /**
     * Incrementally narrows a previous completed, non-truncated [SearchHitTable] when [newQuery]
     * strictly extends [prevQuery] (prefix extension) under the same search options.
     * Avoids rescanning the entire book when typing additional characters.
     */
    fun narrowSearchHits(
        store: BookTextMmapStore,
        prevTable: SearchHitTable,
        prevQuery: String,
        newQuery: String,
        caseSensitive: Boolean,
        wholeWord: Boolean,
        isCancelled: () -> Boolean = { false }
    ): SearchHitTable? {
        if (prevTable.isTruncated || prevTable.size == 0) return null
        val normPrev = normalizeForSearch(prevQuery.trim())
        val normNew = normalizeForSearch(newQuery.trim())
        if (normPrev.isEmpty() || normNew.length <= normPrev.length) return null
        val isPrefixExtension = normNew.startsWith(normPrev, ignoreCase = !caseSensitive)
        if (!isPrefixExtension) return null

        val needle = if (caseSensitive) normNew else normNew.lowercase(Locale.ROOT)
        val nLen = needle.length
        val out = SearchHitTable(initialCapacity = minOf(prevTable.size, 256), maxStoredHits = prevTable.maxStoredHits)
        var cachedChIdx = -1
        var cachedChText = ""
        var lastChIdx = -1
        var occ = 0
        for (i in 0 until prevTable.size) {
            if ((i and 0x3FF) == 0 && isCancelled()) return null
            val chIdx = prevTable.chapterIndices[i]
            if (chIdx != cachedChIdx) {
                cachedChIdx = chIdx
                cachedChText = normalizeForSearch(store.readChapterText(chIdx))
            }
            if (chIdx != lastChIdx) {
                lastChIdx = chIdx
                occ = 0
            }
            val start = prevTable.charStarts[i]
            val end = start + nLen
            if (start < 0 || end > cachedChText.length) continue
            val sliceMatch = cachedChText.regionMatches(
                thisOffset = start,
                other = needle,
                otherOffset = 0,
                length = nLen,
                ignoreCase = !caseSensitive
            )
            if (!sliceMatch) continue
            if (wholeWord) {
                val leftOk = start == 0 || !isSearchWordChar(cachedChText[start - 1])
                val rightOk = end >= cachedChText.length || !isSearchWordChar(cachedChText[end])
                if (!leftOk || !rightOk) continue
            }
            out.addHit(
                chapterIndex = chIdx,
                charStart = start,
                charEnd = end,
                occurrenceInChapter = occ,
                isAhead = prevTable.isAheadAt(i)
            )
            occ++
        }
        return out
    }

    private fun isSearchWordChar(c: Char): Boolean = c == '_' || c.isLetterOrDigit()

    private const val MEGA_CHAPTER_BYTES = 2 * 1024 * 1024

    private fun buildMatch(
        chapter: SearchableChapter,
        block: SearchableChapterBlock,
        start: Int,
        end: Int,
        totalChapters: Int,
        isAhead: Boolean,
        occurrenceInChapter: Int,
        charStartInChapter: Int
    ): ReaderSearchMatch {
        val text = block.text
        val ctxStart = (start - 48).coerceAtLeast(0)
        val ctxEnd = (end + 72).coerceAtMost(text.length)
        val prefix = if (ctxStart > 0) "…" else ""
        val suffix = if (ctxEnd < text.length) "…" else ""
        val rawSlice = text.substring(ctxStart, ctxEnd).replace('\n', ' ')
        val snippet = "$prefix$rawSlice$suffix"
        val hlStart = prefix.length + (start - ctxStart)
        val hlEnd = (hlStart + (end - start)).coerceAtMost(snippet.length)
        val pct = (((chapter.chapterIndex + 0.5f) / totalChapters.toFloat()) * 100f).coerceIn(0f, 100f)
        return ReaderSearchMatch(
            chapterIndex = chapter.chapterIndex,
            chapterTitle = chapter.chapterTitle,
            blockIndex = block.blockIndex,
            snippet = snippet,
            matchStartInSnippet = hlStart,
            matchEndInSnippet = hlEnd,
            progressPercent = pct,
            isAhead = isAhead,
            matchOccurrenceInChapter = occurrenceInChapter,
            charStartInChapter = charStartInChapter
        )
    }

    internal fun normalizeForSearch(input: String): String {
        var needsCopy = false
        for (i in input.indices) {
            val c = input[i]
            if (c == '\u2019' || c == '\u2018' || c == '\u02BC' || c == '\u201B' || c == '\u2032' ||
                c == '\u201C' || c == '\u201D' || c == '\u201E' || c == '\u201F' || c == '\u2033' ||
                c == '\u00A0' || c == '\u2009' || c == '\u202F' || c == '\u3000'
            ) {
                needsCopy = true
                break
            }
        }
        if (!needsCopy) return input
        val sb = StringBuilder(input.length)
        for (i in input.indices) {
            val c = input[i]
            sb.append(
                when (c) {
                    '\u2019', '\u2018', '\u02BC', '\u201B', '\u2032' -> '\''
                    '\u201C', '\u201D', '\u201E', '\u201F', '\u2033' -> '"'
                    '\u00A0', '\u2009', '\u202F', '\u3000' -> ' '
                    else -> c
                }
            )
        }
        return sb.toString()
    }
}
