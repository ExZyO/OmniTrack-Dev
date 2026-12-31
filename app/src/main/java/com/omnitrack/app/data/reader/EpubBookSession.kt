package com.omnitrack.app.data.reader

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.util.LinkedHashMap
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

/**
 * Instant-open lazy EPUB reading session.
 *
 * Opening a 90+ MB / 550+ chapter EPUB reads only metadata, hierarchical TOC, CSS rules,
 * embedded fonts, and cover art (< 150ms). Chapters are parsed on demand with a 12-chapter
 * LRU cache, while full-book search/word/illustration indexing runs asynchronously in the background.
 */
/**
 * Pure, Android-free EPUB spine href resolver shared by TOC jumps and in-book hyperlink resolution.
 *
 * Percent-decodes both spine hrefs and link paths symmetrically (handling mixed literal-space and
 * percent-encoded OPF/nav folders), resolves relative `..` / `.` segments, and NEVER falls back
 * unconditionally to basename-first-match when an explicit folder path does not exist (preventing
 * broken Calibre-merged front-matter links from teleporting to Volume 1 / page 1).
 */
object EpubHrefResolver {

    private val PERCENT_HEX_SEQ = Regex("""(?:%[0-9A-Fa-f]{2})+""")

    fun decodePercentPath(raw: String): String {
        if ('%' !in raw) return raw
        return PERCENT_HEX_SEQ.replace(raw) { m ->
            runCatching {
                java.net.URLDecoder.decode(m.value, "UTF-8")
            }.getOrDefault(m.value)
        }
    }

    fun normalizePath(raw: String): String {
        val stripped = raw.substringBefore('#').substringBefore('?')
        val decoded = decodePercentPath(stripped).replace('\\', '/').trim()
        if (decoded.isBlank()) return ""
        val stack = ArrayDeque<String>()
        for (seg in decoded.split('/')) {
            when (seg) {
                "", "." -> continue
                ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(seg)
            }
        }
        return stack.joinToString("/").lowercase(java.util.Locale.ROOT)
    }

    fun resolveRelativePath(baseChapterHref: String, rawFilePart: String): String {
        val cleanRel = decodePercentPath(
            rawFilePart.substringBefore('#').substringBefore('?')
        ).replace('\\', '/').trim()
        if (cleanRel.isBlank()) return ""
        if (cleanRel.startsWith("/")) return normalizePath(cleanRel)
        val normBase = normalizePath(baseChapterHref)
        val baseDir = if ('/' in normBase) normBase.substringBeforeLast('/') else ""
        val combined = if (baseDir.isBlank()) cleanRel else "$baseDir/$cleanRel"
        return normalizePath(combined)
    }

    /**
     * Resolves [resolvedOrRawPath] against [spineHrefs] (0-based indices):
     * 1. Exact normalized match (after symmetric percent-decoding + slash/dot collapse).
     * 2. `oebps/` prefix toggle exact match.
     * 3. Unique path-segment suffix match (`sp.endsWith("/$target")` or `target.endsWith("/$sp")`),
     *    which handles both container root prefixes (e.g. `OPS/Text/ch1.html` vs `Text/ch1.html`)
     *    and bare-filename links (`ch1.html`) ONLY when unambiguous in the spine.
     *
     * Explicit nonexistent folder paths (e.g. `1/2/index_split_001.html` when only
     * `1/1/index_split_001.html` exists) and ambiguous duplicate basenames return `null`.
     */
    fun resolveSpineChapterIndex(spineHrefs: List<String>, resolvedOrRawPath: String): Int? {
        val target = normalizePath(resolvedOrRawPath)
        if (target.isBlank() || spineHrefs.isEmpty()) return null
        val normSpine = spineHrefs.map { normalizePath(it) }

        // 1. Exact match
        normSpine.indexOfFirst { it == target }.takeIf { it >= 0 }?.let { return it }

        // 2. oebps/ prefix toggle exact match
        val noOebps = target.removePrefix("oebps/")
        if (noOebps != target) {
            normSpine.indexOfFirst { it == noOebps }.takeIf { it >= 0 }?.let { return it }
        } else {
            val withOebps = "oebps/$target"
            normSpine.indexOfFirst { it == withOebps }.takeIf { it >= 0 }?.let { return it }
        }

        // 3. Unique path-segment suffix match
        val suffixHits = normSpine.indices.filter { idx ->
            val sp = normSpine[idx]
            sp.isNotBlank() && (sp.endsWith("/$target") || target.endsWith("/$sp"))
        }
        if (suffixHits.size == 1) return suffixHits.first()

        // Ambiguous or nonexistent-folder target: stay put (never fall back to basename-first-match).
        return null
    }
}

class EpubBookSession internal constructor(
    val uri: String,
    val displayFileName: String,
    val displayLocation: String,
    val fileSizeBytes: Long,
    val title: String,
    val author: String?,
    val synopsis: String?,
    val coverPath: String?,
    val coverHref: String? = null,
    val chapters: List<EpubChapterMeta>,
    val tocTree: List<EpubTocNode>,
    val embeddedFonts: List<EpubEmbeddedFont>,
    val cacheDirPath: String,
    private val cssStyles: Map<String, CssClassStyleInfo>,
    private val cssStylesheet: EpubCssStylesheet = EpubCssStylesheet.EMPTY,
    private val imagesDir: File,
    private val source: EpubContainerSource?,
    private val zipFile: ZipFile?
) : AutoCloseable {

    private val chapterCacheLock = Any()
    private val chapterCache = object : LinkedHashMap<Int, ParsedChapterContent>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ParsedChapterContent>?): Boolean {
            return size > 24
        }
    }
    private val textOnlyChapterCache = object : LinkedHashMap<Int, ParsedChapterContent>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ParsedChapterContent>?): Boolean {
            return size > 24
        }
    }

    private class ZipEntryIndex(
        val exactLower: Map<String, java.util.zip.ZipEntry>,
        val uniqueTail: Map<String, java.util.zip.ZipEntry>,
        val uniqueNormName: Map<String, java.util.zip.ZipEntry>,
        val uniqueStem: Map<String, java.util.zip.ZipEntry>
    )

    @Volatile
    private var cachedZipEntryIndex: ZipEntryIndex? = null
    private val zipEntryIndexLock = Any()

    private val searchStore = BookSearchIndexStore(File(cacheDirPath, "book_search_v1.db"))
    @Volatile
    private var rulesMmapStore: BookTextMmapStore? = null
    @Volatile
    private var rulesMmapFingerprint: String = ""
    private val rulesMmapMutex = Mutex()

    private val imageCacheLock = Any()
    private val imageExtractMutexes = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private val failedImagePaths = java.util.Collections.synchronizedSet(HashSet<String>())
    private val extractedImages = HashMap<String, String>()
    private val illustrationIndexByPath = LinkedHashMap<String, Int>()
    private val discoveredIllustrations = ArrayList<EpubIllustration>()
    private val _illustrationsFlow = MutableStateFlow<List<EpubIllustration>>(emptyList())
    val illustrationsFlow: StateFlow<List<EpubIllustration>> = _illustrationsFlow.asStateFlow()

    private val normalizedCoverHref: String? = coverHref?.trimStart('/')?.let {
        runCatching { Uri.decode(it) }.getOrDefault(it).lowercase()
    }
    private val coverFileSizeBytes: Long = coverPath?.let { File(it).takeIf { f -> f.exists() }?.length() } ?: -1L

    private data class DiscoveredImageRef(
        val chapterIndex: Int,
        val chapterTitle: String,
        val resolvedZipHref: String,
        val fileName: String
    )

    @Volatile
    private var discoveredImageRefs: List<DiscoveredImageRef> = emptyList()

    private val indexMutex = Mutex()
    private val artExtractMutex = Mutex()
    @Volatile
    private var artExtractionFinished = false
    @Volatile
    private var closed = false
    @Volatile
    private var cachedIndex: EpubBookIndex? = null

    private val spineHrefs: List<String> = chapters.map { it.href }

    private val chapterIndexByExactHref: Map<String, Int> = HashMap<String, Int>(chapters.size * 2).apply {
        chapters.forEach { ch ->
            val norm = EpubHrefResolver.normalizePath(ch.href)
            if (norm.isNotBlank()) putIfAbsent(norm, ch.index)
        }
    }

    fun getCachedIndex(): EpubBookIndex? = cachedIndex

    fun getTextMmapStore(): BookTextMmapStore? = searchStore.getTextStore()

    /**
     * Returns `(store, rulesAlreadyApplied)`. When [compiledRules] is non-empty and the cached
     * `book_text_rules_v1.bin` matches the current rules fingerprint, returns that store with
     * `true` so NEON searches run with zero per-search replace-rule overhead.
     */
    fun getEffectiveTextMmapStore(compiledRules: List<CompiledReplaceRule>): Pair<BookTextMmapStore?, Boolean> {
        if (compiledRules.isEmpty()) return searchStore.getTextStore() to false
        val fp = ReaderTextReplacer.computeRulesFingerprint(compiledRules)
        val cached = rulesMmapStore
        if (cached != null && rulesMmapFingerprint == fp) {
            return cached to true
        }
        return searchStore.getTextStore() to false
    }

    /**
     * Lazily loads or atomically builds `book_text_rules_v1.bin` on `Dispatchers.IO` so books
     * with active text-replacement rules can run full C++ ARM64 NEON search at 0 rule overhead.
     */
    suspend fun ensureRulesMmapStore(compiledRules: List<CompiledReplaceRule>): BookTextMmapStore? =
        withContext(Dispatchers.IO) {
            rulesMmapMutex.withLock {
                val cacheDir = File(cacheDirPath)
                if (compiledRules.isEmpty()) {
                    rulesMmapStore?.close()
                    rulesMmapStore = null
                    rulesMmapFingerprint = ""
                    BookTextMmapStore.deleteRulesFiles(cacheDir)
                    return@withLock null
                }
                val baseStore = searchStore.getTextStore() ?: return@withLock null
                val fp = ReaderTextReplacer.computeRulesFingerprint(compiledRules)
                if (rulesMmapStore != null && rulesMmapFingerprint == fp) {
                    return@withLock rulesMmapStore
                }
                // Try fast open from disk if fingerprint matches
                if (BookTextMmapStore.readRulesFingerprint(cacheDir) == fp) {
                    val opened = BookTextMmapStore.openReadOnly(
                        dir = cacheDir,
                        expectedChapterCount = baseStore.chapterCount,
                        binFileName = BookTextMmapStore.RULES_BIN_FILE_NAME,
                        idxFileName = BookTextMmapStore.RULES_IDX_FILE_NAME
                    )
                    if (opened != null) {
                        rulesMmapStore?.close()
                        rulesMmapStore = opened
                        rulesMmapFingerprint = fp
                        com.omnitrack.app.util.AppLogger.d(
                            "ReaderSearch",
                            "Opened cached rules-applied mmap store chapters=${baseStore.chapterCount} rules=${compiledRules.size}"
                        )
                        return@withLock opened
                    }
                }
                // Build atomically in small chapter batches (low peak heap)
                val t0 = System.currentTimeMillis()
                val totalCh = baseStore.chapterCount
                val workerCount = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                val lookahead = workerCount * 2
                val executor = java.util.concurrent.Executors.newFixedThreadPool(workerCount)
                val futures = HashMap<Int, java.util.concurrent.Future<String>>(lookahead * 2)
                fun submitChapter(i: Int) {
                    if (i >= totalCh || futures.containsKey(i)) return
                    futures[i] = executor.submit<String> {
                        val raw = baseStore.readChapterText(i)
                        if (raw.isEmpty() && baseStore.byteLength(i) > 0) {
                            // Store was closed or read failed mid-build: abort so a blank cache is never committed.
                            throw IllegalStateException("Chapter $i unreadable during rules-store build")
                        }
                        if (raw.isEmpty()) "" else ReaderTextReplacer.apply(raw, compiledRules)
                    }
                }
                val wrote = try {
                    BookTextMmapStore.writeChaptersAtomicallyTo(
                        dir = cacheDir,
                        binFileName = BookTextMmapStore.RULES_BIN_FILE_NAME,
                        idxFileName = BookTextMmapStore.RULES_IDX_FILE_NAME,
                        chapterCount = totalCh,
                        rulesFingerprint = fp
                    ) { chIdx ->
                        for (k in chIdx..(chIdx + lookahead)) submitChapter(k)
                        futures.remove(chIdx)?.get().orEmpty()
                    }
                } finally {
                    executor.shutdownNow()
                    futures.clear()
                }
                if (!wrote) {
                    runCatching { File(cacheDir, "${BookTextMmapStore.RULES_BIN_FILE_NAME}.tmp").delete() }
                    runCatching { File(cacheDir, "${BookTextMmapStore.RULES_IDX_FILE_NAME}.tmp").delete() }
                    runCatching { File(cacheDir, "${BookTextMmapStore.RULES_FP_FILE_NAME}.tmp").delete() }
                }
                if (!wrote) {
                    com.omnitrack.app.util.AppLogger.w("ReaderSearch", "Failed to build rules-applied mmap store")
                    return@withLock null
                }
                val opened = BookTextMmapStore.openReadOnly(
                    dir = cacheDir,
                    expectedChapterCount = totalCh,
                    binFileName = BookTextMmapStore.RULES_BIN_FILE_NAME,
                    idxFileName = BookTextMmapStore.RULES_IDX_FILE_NAME
                )
                rulesMmapStore?.close()
                rulesMmapStore = opened
                rulesMmapFingerprint = if (opened != null) fp else ""
                com.omnitrack.app.util.AppLogger.i(
                    "ReaderSearch",
                    "Built rules-applied mmap store chapters=$totalCh rules=${compiledRules.size} ms=${System.currentTimeMillis() - t0}"
                )
                opened
            }
        }

    suspend fun readChapterPlainText(chapterIndex: Int): String = withContext(Dispatchers.IO) {
        searchStore.readChapterPlainText(chapterIndex)
    }

    fun getChapterTitleForSearch(chapterIndex: Int): String =
        cachedIndex?.chapterTitles?.getOrNull(chapterIndex)
            ?.takeIf { it.isNotBlank() }
            ?: chapters.getOrNull(chapterIndex)?.title
            ?: "Chapter ${chapterIndex + 1}"

    suspend fun queryFtsCandidateChapters(query: String): Set<Int>? = withContext(Dispatchers.IO) {
        searchStore.queryFtsCandidateChapters(query)
    }

    fun resolveChapterIndexByHref(rawHref: String): Int? {
        val norm = EpubHrefResolver.normalizePath(rawHref)
        if (norm.isBlank()) return null
        chapterIndexByExactHref[norm]?.let { return it }
        return EpubHrefResolver.resolveSpineChapterIndex(spineHrefs, norm)
    }

    fun getCurrentIllustrationsSnapshot(): List<EpubIllustration> {
        val live = _illustrationsFlow.value
        if (live.isNotEmpty()) return live
        cachedIndex?.illustrations?.takeIf { it.isNotEmpty() }?.let { return it }
        return synchronized(imageCacheLock) { discoveredIllustrations.toList() }
    }

    fun getCachedChapter(chapterIndex: Int): ParsedChapterContent? {
        if (chapterIndex !in chapters.indices) return null
        return synchronized(chapterCacheLock) { chapterCache[chapterIndex] ?: textOnlyChapterCache[chapterIndex] }
    }

    suspend fun loadChapter(chapterIndex: Int, extractImages: Boolean = true): ParsedChapterContent = withContext(Dispatchers.IO) {
        if (chapters.isEmpty()) {
            return@withContext ParsedChapterContent(0, title, emptyList(), 0, 0, emptyMap(), emptyMap())
        }
        val safeIdx = chapterIndex.coerceIn(0, chapters.lastIndex)
        synchronized(chapterCacheLock) {
            chapterCache[safeIdx]?.let { return@withContext it }
            if (!extractImages) {
                textOnlyChapterCache[safeIdx]?.let { return@withContext it }
            }
        }

        val meta = chapters[safeIdx]
        val rawHtml = readEntryText(meta.href)
        val html = rawHtml.orEmpty()
        val chapterDir = NativeEpubParser.parentDir(meta.href)
        val doc = Jsoup.parse(html)

        // Only extract chapter images on IO when Native rendering needs local files.
        // Readium serves art directly inside WebView, so Readium-mode metadata/annotation
        // calls skip image extraction completely for instant chapter opens even on 1GB+ EPUBs.
        val chapterImagePaths = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, String>>()
        if (extractImages) {
            val body = doc.body()
            if (body != null) {
                val rawSrcs = LinkedHashMap<String, Boolean>()
                body.select("img").forEach { img ->
                    val s = img.attr("src")
                    val alt = img.attr("alt").trim().lowercase()
                    val isDecorative = alt in DECORATIVE_ALT_NAMES
                    if (s.isNotBlank() && !s.startsWith("data:", true)) {
                        rawSrcs[s] = rawSrcs[s] ?: isDecorative
                    }
                }
                body.select("svg image").forEach { img ->
                    val s = img.attr("xlink:href").ifBlank { img.attr("href") }
                    if (s.isNotBlank() && !s.startsWith("data:", true)) {
                        rawSrcs[s] = rawSrcs[s] ?: false
                    }
                }
                if (rawSrcs.isNotEmpty()) {
                    val sem = Semaphore(4)
                    coroutineScope {
                        rawSrcs.entries.map { (rawSrc, isDecorative) ->
                            async(Dispatchers.IO) {
                                sem.withPermit {
                                    val resolved = NativeEpubParser.resolveZipPath(
                                        chapterDir,
                                        Uri.decode(rawSrc.substringBefore('#'))
                                    )
                                    val filePath = extractImageOnDemand(resolved) ?: return@withPermit
                                    val illusIdx = if (isDecorative || isDuplicateOfCover(resolved, filePath)) {
                                        -1
                                    } else {
                                        registerDiscoveredIllustration(
                                            resolvedHref = resolved,
                                            filePath = filePath,
                                            chapterIndex = safeIdx,
                                            chapterTitle = meta.title
                                        )
                                    }
                                    chapterImagePaths[resolved.lowercase()] = illusIdx to filePath
                                }
                            }
                        }.awaitAll()
                    }
                }
            }
        }

        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = html,
            chapterIndex = safeIdx,
            fallbackTitle = meta.title,
            tocTitle = meta.title,
            cssStyles = cssStyles,
            cssStylesheet = cssStylesheet,
            onResolveImage = if (extractImages) {
                { rawSrc, _ ->
                    val resolved = NativeEpubParser.resolveZipPath(chapterDir, Uri.decode(rawSrc.substringBefore('#')))
                    chapterImagePaths[resolved.lowercase()]
                }
            } else {
                { _, _ -> null }
            },
            preParsedDoc = doc
        )

        if (!rawHtml.isNullOrBlank()) {
            synchronized(chapterCacheLock) {
                if (extractImages) {
                    chapterCache[safeIdx] = parsed
                    textOnlyChapterCache.remove(safeIdx)
                } else {
                    textOnlyChapterCache[safeIdx] = parsed
                }
            }
        }
        parsed
    }

    suspend fun prefetchAdjacent(chapterIndex: Int, extractImages: Boolean = true) = withContext(Dispatchers.IO) {
        if (chapters.isEmpty()) return@withContext
        val next = chapterIndex + 1
        if (next in chapters.indices) {
            runCatching { loadChapter(next, extractImages = extractImages) }
        }
        val prev = chapterIndex - 1
        if (prev in chapters.indices) {
            runCatching { loadChapter(prev, extractImages = extractImages) }
        }
    }

    private fun isDuplicateOfCover(resolvedZipHref: String, extractedFilePath: String? = null): Boolean {
        val norm = runCatching { Uri.decode(resolvedZipHref.trimStart('/')) }
            .getOrDefault(resolvedZipHref.trimStart('/')).lowercase()
        if (normalizedCoverHref != null && (norm == normalizedCoverHref || norm.substringAfterLast('/') == normalizedCoverHref.substringAfterLast('/'))) {
            return true
        }
        if (extractedFilePath != null && coverFileSizeBytes > 256L) {
            val f = File(extractedFilePath)
            if (f.exists() && f.length() == coverFileSizeBytes) {
                val stem = norm.substringAfterLast('/').substringBeforeLast('.')
                if (stem == "cover" || stem == "titlepage") return true
            }
        }
        return false
    }

    suspend fun buildSearchAndStatsIndex(
        onProgress: (loaded: Int, total: Int) -> Unit = { _, _ -> }
    ): EpubBookIndex = indexMutex.withLock {
        cachedIndex?.let { return it }
        withContext(Dispatchers.IO) {
            val total = chapters.size

            // Instant <80ms warm load from per-book persistent SQLite FTS4 cache!
            val diskCached = searchStore.loadCachedIndex(fileSizeBytes, total)
            if (diskCached != null) {
                discoveredImageRefs = diskCached.illustrations
                    .filter { it.chapterTitle != "Cover" && it.resolvedZipHref.isNotBlank() }
                    .map {
                        DiscoveredImageRef(
                            chapterIndex = it.chapterIndex,
                            chapterTitle = it.chapterTitle,
                            resolvedZipHref = it.resolvedZipHref,
                            fileName = it.fileName
                        )
                    }
                _illustrationsFlow.value = diskCached.illustrations
                cachedIndex = diskCached
                onProgress(total, total)
                return@withContext diskCached
            }

            val wordCounts = IntArray(total)
            val charCounts = IntArray(total)
            val searchList = ArrayList<SearchableChapter>(total)
            val imageRefs = ArrayList<DiscoveredImageRef>()
            val seenRefKeys = HashSet<String>()
            val hrefChapterOccurrences = HashMap<String, Int>()

            val imgTagRegex = Regex("""<(?:img|image|svg:image)\b([^>]+)>""", RegexOption.IGNORE_CASE)
            val srcAttrRegex = Regex("""(?:src|xlink:href|href)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val altAttrRegex = Regex("""alt\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)

            var totalWords = 0
            var totalChars = 0

            for (idx in chapters.indices) {
                if (closed || !kotlin.coroutines.coroutineContext.isActive) {
                    throw kotlinx.coroutines.CancellationException("Book session closed during indexing")
                }
                val meta = chapters[idx]
                val html = runCatching { readEntryText(meta.href) }.getOrNull().orEmpty()
                val chapterDir = NativeEpubParser.parentDir(meta.href)

                // Zero-backtracking O(N) plain text extraction (immune to JVM Regex StackOverflowError)
                val bodyStart = html.indexOf("<body", ignoreCase = true)
                val bodySlice = if (bodyStart >= 0) html.substring(bodyStart) else html
                val plainText = stripHtmlToPlainTextFast(bodySlice)

                val wCount = EpubHtmlBlockParser.countWords(plainText)
                val cCount = plainText.length
                wordCounts[idx] = wCount
                charCounts[idx] = cCount
                totalWords += wCount
                totalChars += cCount

                searchList.add(
                    SearchableChapter(
                        chapterIndex = idx,
                        chapterTitle = meta.title,
                        blocks = listOf(SearchableChapterBlock(0, plainText))
                    )
                )

                // Fast lightweight illustration discovery in exact reading order (ZERO image I/O here!)
                runCatching {
                    val chapterUniqueKeys = HashSet<String>()
                    imgTagRegex.findAll(bodySlice).forEach { m ->
                        val attrs = m.groupValues[1]
                        val alt = altAttrRegex.find(attrs)?.groupValues?.get(1)?.trim()?.lowercase().orEmpty()
                        if (alt in DECORATIVE_ALT_NAMES) return@forEach
                        val rawSrc = srcAttrRegex.find(attrs)?.groupValues?.get(1)?.trim().orEmpty()
                        if (rawSrc.isBlank() || rawSrc.startsWith("data:", true)) return@forEach
                        val unescapedSrc = rawSrc
                            .replace("&amp;", "&")
                            .replace("&#39;", "'")
                            .replace("&apos;", "'")
                            .replace("&quot;", "\"")
                        val cleanSrc = runCatching { Uri.decode(unescapedSrc.substringBefore('#').substringBefore('?')) }
                            .getOrDefault(unescapedSrc.substringBefore('#').substringBefore('?'))
                        val resolved = NativeEpubParser.resolveZipPath(chapterDir, cleanSrc)
                        val normKey = resolved.lowercase()
                        if (isDuplicateOfCover(resolved)) return@forEach
                        if (chapterUniqueKeys.add(normKey)) {
                            hrefChapterOccurrences[normKey] = (hrefChapterOccurrences[normKey] ?: 0) + 1
                        }
                        if (seenRefKeys.add(normKey)) {
                            imageRefs.add(
                                DiscoveredImageRef(
                                    chapterIndex = idx,
                                    chapterTitle = meta.title,
                                    resolvedZipHref = resolved,
                                    fileName = resolved.substringAfterLast('/')
                                )
                            )
                        }
                    }
                }

                if (idx % 20 == 0 || idx == total - 1) {
                    onProgress(idx + 1, total)
                }
            }

            // Generically filter out any repeated chapter emblem/divider appearing in 3+ distinct chapters
            val filteredRefs = imageRefs.filter { ref ->
                (hrefChapterOccurrences[ref.resolvedZipHref.lowercase()] ?: 0) < 3
            }
            discoveredImageRefs = filteredRefs

            // Publish the COMPLETE stable reading-order illustration list ONCE with deterministic
            // target paths so the Art grid never flashes or reloads while images extract on demand.
            val stableIllustrations = ArrayList<EpubIllustration>(filteredRefs.size + 1)
            val seenPaths = HashSet<String>()
            if (!coverPath.isNullOrBlank() && File(coverPath).exists() && seenPaths.add(coverPath)) {
                stableIllustrations.add(
                    EpubIllustration(
                        index = 0,
                        chapterIndex = 0,
                        chapterTitle = "Cover",
                        blockIndexInBook = 0,
                        filePath = coverPath,
                        fileName = File(coverPath).name,
                        caption = "",
                        resolvedZipHref = coverHref.orEmpty()
                    )
                )
            }
            for (ref in filteredRefs) {
                val targetPath = targetImageFile(ref.resolvedZipHref).absolutePath
                if (seenPaths.add(targetPath)) {
                    stableIllustrations.add(
                        EpubIllustration(
                            index = stableIllustrations.size,
                            chapterIndex = ref.chapterIndex,
                            chapterTitle = ref.chapterTitle,
                            blockIndexInBook = 0,
                            filePath = targetPath,
                            fileName = ref.fileName,
                            caption = "",
                            resolvedZipHref = ref.resolvedZipHref
                        )
                    )
                }
            }
            _illustrationsFlow.value = stableIllustrations

            val fullIndex = EpubBookIndex(
                totalWords = totalWords,
                totalChars = totalChars,
                chapterWordCounts = wordCounts,
                chapterCharCounts = charCounts,
                searchChapters = searchList,
                illustrations = stableIllustrations,
                chapterTitles = searchList.map { it.chapterTitle }
            )
            if (closed || !kotlin.coroutines.coroutineContext.isActive) {
                throw kotlinx.coroutines.CancellationException("Book session closed before saving index")
            }
            // Persist to SQLite FTS4 + flat mmap'd book_text_v1.bin once, then drop raw chapter strings from Java heap!
            val saved = runCatching {
                searchStore.saveIndex(fileSizeBytes, fullIndex, isCancelled = { closed })
            }.getOrDefault(false)
            val lightweightIndex = if (saved && searchStore.getTextStore() != null) {
                fullIndex.copy(searchChapters = emptyList())
            } else {
                fullIndex
            }
            cachedIndex = lightweightIndex
            lightweightIndex
        }
    }

    /**
     * Ensures an illustration file exists on disk, extracting it on demand from the EPUB
     * if background extraction hasn't reached it yet.
     */
    suspend fun ensureIllustrationFile(illus: EpubIllustration): String? = withContext(Dispatchers.IO) {
        if (illus.filePath in failedImagePaths) return@withContext null
        val existing = File(illus.filePath)
        if (existing.exists() && existing.length() >= 256L) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(existing.absolutePath, bounds)
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                return@withContext existing.absolutePath
            }
            existing.delete()
        }
        if (illus.resolvedZipHref.isBlank()) {
            pruneFailedIllustrationPath(illus.filePath)
            return@withContext null
        }
        val result = extractImageOnDemand(illus.resolvedZipHref)
        if (result == null) {
            pruneFailedIllustrationPath(illus.filePath)
        }
        result
    }

    private fun pruneFailedIllustrationPath(filePath: String) {
        failedImagePaths.add(filePath)
        val cur = _illustrationsFlow.value
        if (cur.any { it.filePath == filePath }) {
            _illustrationsFlow.value = cur.filterNot { it.filePath == filePath }
        }
    }

    /**
     * Pass 2: Extracts discovered illustrations gently (`Semaphore(2)`) in the background for
     * modest EPUBs. For huge art-heavy EPUBs (150 MB+ or 80+ plates), eager extraction is skipped
     * so storage I/O and cache space are never saturated; images extract instantly on demand when
     * viewing a chapter or scrolling the Art gallery.
     */
    suspend fun extractAllIllustrationsInBackground(skipEagerExtraction: Boolean = false) = artExtractMutex.withLock {
        if (artExtractionFinished || skipEagerExtraction) return@withLock
        val refs = discoveredImageRefs
        if (!shouldRunEagerFullArtExtraction(fileSizeBytes, refs.size)) {
            artExtractionFinished = true
            return@withLock
        }
        withContext(Dispatchers.IO) {
            val sem = Semaphore(2)
            val batchSize = 12
            for (batchStart in refs.indices step batchSize) {
                val batchEnd = (batchStart + batchSize).coerceAtMost(refs.size)
                coroutineScope {
                    (batchStart until batchEnd).map { i ->
                        async(Dispatchers.IO) {
                            sem.withPermit {
                                val ref = refs[i]
                                extractImageOnDemand(ref.resolvedZipHref)
                            }
                        }
                    }.awaitAll()
                }
            }
            artExtractionFinished = true
        }
    }

    suspend fun resolveHrefToTarget(fromChapterIndex: Int, rawHref: String): EpubLinkTarget? {
        val trimmed = rawHref.trim()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) || trimmed.startsWith("mailto:", true)) {
            return EpubLinkTarget.ExternalUrl(trimmed)
        }
        val currentMeta = chapters.getOrNull(fromChapterIndex) ?: return null

        val filePart = trimmed.substringBefore('#').substringBefore('?').trim()
        val fragment = trimmed.substringAfter('#', "").substringBefore('?').takeIf { it.isNotBlank() }
        if (filePart.isBlank() && fragment == null) return null

        val resolvedFile = if (filePart.isNotBlank()) {
            EpubHrefResolver.resolveRelativePath(currentMeta.href, filePart)
        } else null

        val lookedUpChapterIdx: Int? = if (resolvedFile == null) {
            fromChapterIndex
        } else {
            chapterIndexByExactHref[resolvedFile]
                ?: EpubHrefResolver.resolveSpineChapterIndex(spineHrefs, resolvedFile)
        }

        val fileLower = resolvedFile?.lowercase().orEmpty()
        val fileLooksLikeFootnote = fileLower.contains("fn") || fileLower.contains("note") || fileLower.contains("foot")
        val fragLooksLikeFootnote = fragment?.lowercase()?.let {
            it.startsWith("fn") || it.startsWith("note") || it.startsWith("endnote") ||
                it.startsWith("foot") || it.contains("note") || it.contains("ref") || it.contains("fn")
        } == true

        // Handle non-spine footnote XHTML files directly from the EPUB archive (only when the link
        // actually looks like a footnote or carries a fragment; broken nonexistent front-matter links stay put).
        if (lookedUpChapterIdx == null && resolvedFile != null) {
            if (fileLooksLikeFootnote || fragLooksLikeFootnote || fragment != null) {
                val rawHtml = readEntryText(resolvedFile)
                val extracted = rawHtml?.let { html ->
                    if (fragment != null && !fileLooksLikeFootnote) {
                        val doc = Jsoup.parse(html)
                        val byId = doc.body()?.getElementById(fragment)
                        byId?.let { EpubHtmlBlockParser.extractFootnoteTextForElement(it) }
                            ?.takeIf { it.isNotBlank() && it.length <= 6000 }
                    } else {
                        EpubHtmlBlockParser.extractFootnoteFromHtml(html, fragment)
                    }
                }
                if (!extracted.isNullOrBlank()) {
                    return EpubLinkTarget.Footnote(fragment ?: "NOTE", extracted)
                }
            }
            return null
        }

        val targetChapterIdx = lookedUpChapterIdx ?: fromChapterIndex
        val targetChapter = loadChapter(targetChapterIdx)

        if (fragment != null) {
            val fragLower = fragment.lowercase()
            val fragLooksLikeTocOrChapter = fragLower.contains("toc") ||
                fragLower.startsWith("ch") ||
                fragLower.startsWith("sec") ||
                fragLower.startsWith("part") ||
                fragLower.startsWith("calibre") ||
                fragLower.startsWith("heading") ||
                fragLower.startsWith("h_") ||
                fragLower.startsWith("sigil_toc")
            val decodedFrag = EpubHrefResolver.decodePercentPath(fragment)
            val footnoteText = targetChapter.footnotesById[fragment]
                ?: targetChapter.footnotesById[decodedFrag]
                ?: targetChapter.footnotesById.entries.firstOrNull { (k, _) ->
                    k.equals(fragment, ignoreCase = true) || k.equals(decodedFrag, ignoreCase = true)
                }?.value
            if (!footnoteText.isNullOrBlank() && !fragLooksLikeTocOrChapter && (fragLooksLikeFootnote || fileLooksLikeFootnote)) {
                return EpubLinkTarget.Footnote(
                    id = fragment,
                    text = footnoteText,
                    targetChapterIndex = targetChapterIdx,
                    targetAnchorId = fragment
                )
            }
        }
        if (fileLooksLikeFootnote && targetChapterIdx != fromChapterIndex) {
            val combined = targetChapter.blocks.mapNotNull { b ->
                when (b) {
                    is EpubBlock.Paragraph -> b.text
                    is EpubBlock.Heading -> b.text
                    else -> null
                }
            }.joinToString("\n\n").trim()
            if (combined.isNotBlank() && combined.length <= 6000) {
                return EpubLinkTarget.Footnote(
                    id = fragment ?: "NOTE",
                    text = combined,
                    targetChapterIndex = targetChapterIdx,
                    targetAnchorId = fragment
                )
            }
        }
        return EpubLinkTarget.InternalChapter(targetChapterIdx, fragment)
    }

    private suspend fun readEntryText(href: String): String? {
        source?.let { s ->
            s.readText(href)?.let { return it }
        }
        zipFile?.let { z ->
            return NativeEpubParser.readZipText(z, href)
        }
        return null
    }

    private fun getOrBuildZipEntryIndex(z: ZipFile): ZipEntryIndex {
        cachedZipEntryIndex?.let { return it }
        return synchronized(zipEntryIndexLock) {
            cachedZipEntryIndex?.let { return it }
            val allEntries = synchronized(z) {
                buildList {
                    val en = z.entries()
                    while (en.hasMoreElements()) {
                        val e = en.nextElement()
                        if (!e.isDirectory) add(e)
                    }
                }
            }
            val exactLower = HashMap<String, java.util.zip.ZipEntry>(allEntries.size * 2)
            val tailCounts = HashMap<String, Int>(allEntries.size)
            val tailFirst = HashMap<String, java.util.zip.ZipEntry>(allEntries.size)
            val normCounts = HashMap<String, Int>(allEntries.size)
            val normFirst = HashMap<String, java.util.zip.ZipEntry>(allEntries.size)
            val stemCounts = HashMap<String, Int>(allEntries.size)
            val stemFirst = HashMap<String, java.util.zip.ZipEntry>(allEntries.size)

            for (e in allEntries) {
                val normPath = e.name.replace('\\', '/').trimStart('/').lowercase()
                exactLower.putIfAbsent(normPath, e)
                val tail = e.name.substringAfterLast('/').lowercase()
                if (tail.isNotBlank()) {
                    tailCounts[tail] = (tailCounts[tail] ?: 0) + 1
                    tailFirst.putIfAbsent(tail, e)
                }
                val nk = normalizeImageNameKey(e.name)
                if (nk.isNotBlank()) {
                    normCounts[nk] = (normCounts[nk] ?: 0) + 1
                    normFirst.putIfAbsent(nk, e)
                }
                val sk = normalizeImageStemKey(e.name)
                if (sk.isNotBlank()) {
                    stemCounts[sk] = (stemCounts[sk] ?: 0) + 1
                    stemFirst.putIfAbsent(sk, e)
                }
            }
            val built = ZipEntryIndex(
                exactLower = exactLower,
                uniqueTail = tailFirst.filter { (k, _) -> tailCounts[k] == 1 },
                uniqueNormName = normFirst.filter { (k, _) -> normCounts[k] == 1 },
                uniqueStem = stemFirst.filter { (k, _) -> stemCounts[k] == 1 }
            )
            cachedZipEntryIndex = built
            built
        }
    }

    private fun resolveZipEntry(z: ZipFile, href: String): java.util.zip.ZipEntry? {
        val norm = href.replace('\\', '/').trimStart('/')
        val decoded = runCatching { Uri.decode(norm) }.getOrDefault(norm)
        val candidates = listOf(norm, decoded, norm.removePrefix("OEBPS/"), decoded.removePrefix("OEBPS/"), "OEBPS/$norm", "OEBPS/$decoded")
            .distinct()
        candidates.firstNotNullOfOrNull { c -> runCatching { z.getEntry(c) }.getOrNull() }?.let { return it }

        // O(1) cached index lookup instead of re-enumerating all entries in a 1GB+ EPUB ZIP!
        val idx = getOrBuildZipEntryIndex(z)
        for (c in candidates) {
            idx.exactLower[c.lowercase()]?.let { return it }
        }
        val tail = decoded.substringAfterLast('/').lowercase()
        if (tail.isNotBlank()) {
            idx.uniqueTail[tail]?.let { return it }
        }
        val targetKey = normalizeImageNameKey(decoded)
        if (targetKey.isNotBlank()) {
            idx.uniqueNormName[targetKey]?.let { return it }
        }
        val targetStem = normalizeImageStemKey(decoded)
        if (targetStem.isNotBlank()) {
            idx.uniqueStem[targetStem]?.let { return it }
        }
        com.omnitrack.app.util.AppLogger.w("EpubImage", "Unresolved EPUB image entry: '$href'")
        return null
    }

    /**
     * Streams an EPUB image directly to [destFile] using a 64 KB buffer so huge 10-30 MB plates
     * in 1GB+ art-heavy EPUBs never allocate full multi-MB byte arrays on the Java heap.
     */
    private suspend fun streamEntryToFile(href: String, destFile: File): Long {
        val z = zipFile
        if (z != null) {
            val entry = resolveZipEntry(z, href)
            if (entry != null) {
                return runCatching {
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    z.getInputStream(entry).use { input ->
                        java.io.BufferedOutputStream(FileOutputStream(destFile), 64 * 1024).use { out ->
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                total += n
                            }
                        }
                    }
                    total
                }.getOrDefault(-1L)
            }
        }
        source?.let { s ->
            val bytes = s.readBytes(href) ?: return -1L
            if (bytes.isEmpty()) return -1L
            return runCatching {
                FileOutputStream(destFile).use { it.write(bytes) }
                bytes.size.toLong()
            }.getOrDefault(-1L)
        }
        return -1L
    }

    private fun targetImageFile(resolvedHref: String): File {
        val key = resolvedHref.lowercase()
        val ext = resolvedHref.substringAfterLast('.', "jpg").lowercase()
            .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") } ?: "jpg"
        val hash = NativeEpubParser.sha256(key).take(16)
        return File(imagesDir, "img_$hash.$ext")
    }

    private suspend fun extractImageOnDemand(resolvedHref: String): String? {
        val key = resolvedHref.lowercase()
        val outFile = targetImageFile(resolvedHref)
        if (outFile.absolutePath in failedImagePaths) return null

        val mutex = imageExtractMutexes.getOrPut(key) { Mutex() }
        return mutex.withLock {
            synchronized(imageCacheLock) {
                extractedImages[key]?.let { existing ->
                    val f = File(existing)
                    if (f.exists() && f.length() >= 256L) return@withLock existing
                }
            }
            if (outFile.exists() && outFile.length() >= 256L) {
                val existingBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(outFile.absolutePath, existingBounds)
                if (existingBounds.outWidth > 0 && existingBounds.outHeight > 0) {
                    if (existingBounds.outWidth in 1..47 && existingBounds.outHeight in 1..47) {
                        outFile.delete()
                        pruneFailedIllustrationPath(outFile.absolutePath)
                        return@withLock null
                    }
                    synchronized(imageCacheLock) {
                        extractedImages[key] = outFile.absolutePath
                    }
                    return@withLock outFile.absolutePath
                } else {
                    outFile.delete()
                }
            }

            val tmpFile = File(imagesDir, "${outFile.name}.tmp.${System.nanoTime()}")
            val writtenBytes = streamEntryToFile(resolvedHref, tmpFile)
            if (writtenBytes < 256L || !tmpFile.exists()) {
                tmpFile.delete()
                pruneFailedIllustrationPath(outFile.absolutePath)
                return@withLock null
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmpFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 ||
                (bounds.outWidth < 48 && bounds.outHeight < 48)
            ) {
                tmpFile.delete()
                pruneFailedIllustrationPath(outFile.absolutePath)
                return@withLock null
            }

            if (outFile.exists()) outFile.delete()
            val moved = tmpFile.renameTo(outFile) || runCatching {
                tmpFile.copyTo(outFile, overwrite = true)
                tmpFile.delete()
                true
            }.getOrDefault(false)
            if (!moved || !outFile.exists()) {
                tmpFile.delete()
                pruneFailedIllustrationPath(outFile.absolutePath)
                return@withLock null
            }

            synchronized(imageCacheLock) {
                extractedImages[key] = outFile.absolutePath
            }
            outFile.absolutePath
        }
    }

    private fun registerDiscoveredIllustration(
        resolvedHref: String,
        filePath: String,
        chapterIndex: Int,
        chapterTitle: String
    ): Int = synchronized(imageCacheLock) {
        illustrationIndexByPath[filePath]?.let { return it }
        val idx = discoveredIllustrations.size
        illustrationIndexByPath[filePath] = idx
        discoveredIllustrations.add(
            EpubIllustration(
                index = idx,
                chapterIndex = chapterIndex,
                chapterTitle = chapterTitle,
                blockIndexInBook = 0,
                filePath = filePath,
                fileName = resolvedHref.substringAfterLast('/'),
                caption = "",
                resolvedZipHref = resolvedHref
            )
        )
        idx
    }

    override fun close() {
        closed = true
        runCatching { rulesMmapStore?.close() }
        rulesMmapStore = null
        rulesMmapFingerprint = ""
        runCatching { searchStore.close() }
        runCatching { source?.close() }
        runCatching { zipFile?.close() }
    }

    companion object {
        internal const val EAGER_ART_EXTRACT_MAX_FILE_BYTES = 150L * 1024L * 1024L
        internal const val EAGER_ART_EXTRACT_MAX_IMAGES = 80

        /**
         * Pure JVM policy deciding whether to eagerly extract all EPUB plates in the background.
         * Skips eager extraction for large/art-heavy books (150 MB+ or 80+ images) so chapter
         * opening stays snappy and cache storage stays lean; plates still extract on demand.
         */
        internal fun shouldRunEagerFullArtExtraction(
            fileSizeBytes: Long,
            discoveredImageCount: Int
        ): Boolean = discoveredImageCount > 0 &&
            fileSizeBytes < EAGER_ART_EXTRACT_MAX_FILE_BYTES &&
            discoveredImageCount < EAGER_ART_EXTRACT_MAX_IMAGES

        /**
         * Normalizes image basenames (URL-decode, NFC unicode, curly vs straight quotes/apostrophes,
         * collapsed whitespace) so ORV-style apostrophe mismatches resolve cleanly inside EPUB ZIPs.
         */
        fun normalizeImageNameKey(raw: String): String {
            val leaf = raw.replace('\\', '/').substringAfterLast('/').trim()
            val decoded = if ('%' in leaf) {
                runCatching { java.net.URLDecoder.decode(leaf.replace("+", "%2B"), "UTF-8") }.getOrDefault(leaf)
            } else leaf
            val nfc = java.text.Normalizer.normalize(decoded, java.text.Normalizer.Form.NFC)
            val sb = StringBuilder(nfc.length)
            var lastSpace = false
            for (c in nfc.lowercase()) {
                val mapped = when (c) {
                    '\u2019', '\u2018', '\u02BC', '\u201B', '\u2032', '`' -> '\''
                    '\u201C', '\u201D', '\u201E', '\u201F', '\u2033' -> '"'
                    '\u00A0', '\u2009', '\u202F', '\u3000' -> ' '
                    else -> c
                }
                if (mapped.isWhitespace()) {
                    if (!lastSpace && sb.isNotEmpty()) { sb.append(' '); lastSpace = true }
                } else {
                    sb.append(mapped)
                    lastSpace = false
                }
            }
            return sb.toString().trim()
        }

        fun normalizeImageStemKey(raw: String): String {
            val norm = normalizeImageNameKey(raw)
            val ext = norm.substringAfterLast('.', "").lowercase()
            val base = norm.substringBeforeLast('.')
            val alphaNum = base.filter { it.isLetterOrDigit() }
            return if (alphaNum.isBlank()) "" else if (ext.isBlank()) alphaNum else "$alphaNum.$ext"
        }

        private val DECORATIVE_ALT_NAMES = setOf("icon", "divider", "ornament", "spacer", "separator")

        private val BLOCK_TAG_NAMES = setOf(
            "p", "div", "br", "hr", "h1", "h2", "h3", "h4", "h5", "h6",
            "li", "tr", "td", "th", "blockquote", "pre", "section", "article",
            "header", "footer", "nav", "aside", "figure", "figcaption",
            "dt", "dd", "table", "ul", "ol", "body", "title", "script", "style"
        )

        /**
         * Linear O(N), zero-backtracking HTML-to-plain-text stripper safe for arbitrarily large
         * EPUB chapters (avoids JVM Regex StackOverflowError on `<script>/<style>` blocks).
         */
        fun stripHtmlToPlainTextFast(html: String): String {
            if (html.isEmpty()) return ""
            val n = html.length
            val out = StringBuilder(n / 2 + 16)
            var i = 0
            var lastWasSpace = true

            fun appendSpace() {
                if (!lastWasSpace) {
                    out.append(' ')
                    lastWasSpace = true
                }
            }

            while (i < n) {
                val c = html[i]
                if (c == '<') {
                    // Check for <script or <style to skip entire block
                    val next1 = if (i + 1 < n) html[i + 1].lowercaseChar() else '\u0000'
                    if (next1 == 's') {
                        if (html.regionMatches(i, "<script", 0, 7, ignoreCase = true)) {
                            val closeIdx = html.indexOf("</script", startIndex = i + 7, ignoreCase = true)
                            if (closeIdx >= 0) {
                                val gt = html.indexOf('>', startIndex = closeIdx + 8)
                                i = if (gt >= 0) gt + 1 else n
                                appendSpace()
                                continue
                            }
                        } else if (html.regionMatches(i, "<style", 0, 6, ignoreCase = true)) {
                            val closeIdx = html.indexOf("</style", startIndex = i + 6, ignoreCase = true)
                            if (closeIdx >= 0) {
                                val gt = html.indexOf('>', startIndex = closeIdx + 7)
                                i = if (gt >= 0) gt + 1 else n
                                appendSpace()
                                continue
                            }
                        }
                    }
                    var nameStart = i + 1
                    if (nameStart < n && html[nameStart] == '/') nameStart++
                    var nameEnd = nameStart
                    while (nameEnd < n) {
                        val tc = html[nameEnd]
                        if (tc == '>' || tc == '/' || tc.isWhitespace()) break
                        nameEnd++
                    }
                    val tagName = if (nameEnd > nameStart) {
                        html.substring(nameStart, nameEnd).lowercase()
                    } else ""
                    val gt = html.indexOf('>', startIndex = i + 1)
                    i = if (gt >= 0) gt + 1 else n
                    if (tagName in BLOCK_TAG_NAMES) {
                        appendSpace()
                    }
                } else if (c == '&') {
                    val semi = html.indexOf(';', startIndex = i + 1)
                    if (semi in (i + 2)..(i + 10)) {
                        val ent = html.substring(i + 1, semi)
                        val decoded: Char? = when (ent.lowercase()) {
                            "nbsp", "ensp", "emsp", "thinsp" -> ' '
                            "amp" -> '&'
                            "lt" -> '<'
                            "gt" -> '>'
                            "quot" -> '"'
                            "apos", "#39" -> '\''
                            "rsquo" -> '\u2019'
                            "lsquo" -> '\u2018'
                            "rdquo" -> '\u201D'
                            "ldquo" -> '\u201C'
                            "mdash" -> '\u2014'
                            "ndash" -> '\u2013'
                            "hellip" -> '\u2026'
                            else -> if (ent.startsWith("#x", ignoreCase = true)) {
                                ent.substring(2).toIntOrNull(16)?.toChar()
                            } else if (ent.startsWith("#")) {
                                ent.substring(1).toIntOrNull()?.toChar()
                            } else null
                        }
                        if (decoded != null) {
                            if (decoded.isWhitespace() || decoded == '\u00A0') {
                                appendSpace()
                            } else {
                                out.append(decoded)
                                lastWasSpace = false
                            }
                            i = semi + 1
                            continue
                        }
                    }
                    out.append('&')
                    lastWasSpace = false
                    i++
                } else if (c.isWhitespace() || c == '\u00A0') {
                    appendSpace()
                    i++
                } else {
                    out.append(c)
                    lastWasSpace = false
                    i++
                }
            }
            if (out.isNotEmpty() && out[out.length - 1] == ' ') {
                out.setLength(out.length - 1)
            }
            return out.toString()
        }
    }
}

object EpubSessionOpener {

    private val FONT_FACE_BLOCK_REGEX = Regex("""@font-face\s*\{([^}]*)\}""", RegexOption.IGNORE_CASE)
    private val CSS_FONT_FAMILY_REGEX = Regex("""font-family\s*:\s*['"]?([^;'"]+)['"]?""", RegexOption.IGNORE_CASE)
    private val CSS_SRC_URL_REGEX = Regex("""url\(\s*['"]?([^)'"]+)['"]?\s*\)""", RegexOption.IGNORE_CASE)
    private val CSS_STYLE_ITALIC_REGEX = Regex("""font-style\s*:\s*italic""", RegexOption.IGNORE_CASE)
    private val CSS_WEIGHT_BOLD_REGEX = Regex("""font-weight\s*:\s*(?:bold|[6-9]00)""", RegexOption.IGNORE_CASE)

    suspend fun openSession(context: Context, uriString: String): EpubBookSession = withContext(Dispatchers.IO) {
        val uri = NativeEpubParser.resolveReadableUri(context, uriString)
        val cacheKey = NativeEpubParser.sha256(uriString).take(20)
        val cacheRoot = File(context.cacheDir, "omnitrack_epub_cache/$cacheKey").apply { mkdirs() }
        val localEpubFile = File(cacheRoot, "book.epub")
        val fontsDir = File(cacheRoot, "fonts").apply { mkdirs() }
        val imagesDir = File(cacheRoot, "images").apply { mkdirs() }

        val sourceSize = NativeEpubParser.queryFileSize(context, uri)
        if (!localEpubFile.exists() || (sourceSize > 0L && localEpubFile.length() != sourceSize)) {
            NativeEpubParser.openReadableStream(context, uriString, uri)?.use { input ->
                FileOutputStream(localEpubFile).use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            } ?: throw IllegalStateException("Cannot open EPUB file")
        }

        val fileSize = localEpubFile.length().coerceAtLeast(sourceSize.coerceAtLeast(0L))
        val (displayFileName, displayLocation) = resolveDisplayFileInfo(context, uriString, uri)

        val detectedFormat = TextBookFormat.detectFromFile(localEpubFile, displayFileName, uriString)
        if (!detectedFormat.isEpub) {
            val textSource = TextBookContainerSource.open(
                file = localEpubFile,
                format = detectedFormat,
                displayFileName = displayFileName
            )
            return@withContext buildFromReadium(
                uriString = uriString,
                displayFileName = displayFileName,
                displayLocation = displayLocation,
                fileSizeBytes = fileSize,
                source = textSource,
                fallbackZip = null,
                cacheRoot = cacheRoot,
                fontsDir = fontsDir,
                imagesDir = imagesDir
            )
        }

        val readiumSource = ReadiumEpubEngine.open(context, localEpubFile)
        val fallbackZip = runCatching { ZipFile(localEpubFile) }.getOrNull()
        val opfSpineCount = fallbackZip?.let { NativeEpubParser.countOpfSpineItems(it) } ?: 0
        val readiumHasCompleteSpine = readiumSource != null &&
            (opfSpineCount <= 0 || readiumSource.readingOrderHrefs.size >= opfSpineCount)
        if (readiumSource != null && readiumHasCompleteSpine) {
            val session = runCatching {
                buildFromReadium(
                    uriString = uriString,
                    displayFileName = displayFileName,
                    displayLocation = displayLocation,
                    fileSizeBytes = fileSize,
                    source = readiumSource,
                    fallbackZip = fallbackZip,
                    cacheRoot = cacheRoot,
                    fontsDir = fontsDir,
                    imagesDir = imagesDir
                )
            }.getOrNull()
            if (session != null) return@withContext session
            runCatching { fallbackZip?.close() }
            runCatching { readiumSource.close() }
        } else if (readiumSource != null) {
            com.omnitrack.app.util.AppLogger.i(
                "ReaderTOC",
                "Readium readingOrder (${readiumSource.readingOrderHrefs.size}) < OPF spine ($opfSpineCount); using namespace-tolerant ZIP session"
            )
            runCatching { readiumSource.close() }
        }

        val zip = fallbackZip ?: ZipFile(localEpubFile)
        try {
            buildFromZip(
                uriString = uriString,
                displayFileName = displayFileName,
                displayLocation = displayLocation,
                fileSizeBytes = fileSize,
                zip = zip,
                cacheRoot = cacheRoot,
                fontsDir = fontsDir,
                imagesDir = imagesDir
            )
        } catch (t: Throwable) {
            runCatching { zip.close() }
            throw t
        }
    }

    private suspend fun buildFromReadium(
        uriString: String,
        displayFileName: String,
        displayLocation: String,
        fileSizeBytes: Long,
        source: EpubContainerSource,
        fallbackZip: ZipFile? = null,
        cacheRoot: File,
        fontsDir: File,
        imagesDir: File
    ): EpubBookSession {
        val extractedFontByPath = HashMap<String, String>()
        val embeddedFonts = ArrayList<EpubEmbeddedFont>()

        for (fontHref in source.fontHrefs) {
            val lower = fontHref.lowercase()
            if (lower.endsWith(".ttf") || lower.endsWith(".otf")) {
                val safeName = fontHref.substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val outFile = File(fontsDir, safeName)
                if (!outFile.exists()) {
                    val bytes = source.readBytes(fontHref)
                    if (bytes != null && bytes.size > 128) {
                        runCatching { FileOutputStream(outFile).use { it.write(bytes) } }
                    }
                }
                if (outFile.exists() && outFile.length() > 128L) {
                    extractedFontByPath[lower] = outFile.absolutePath
                }
            } else if (lower.endsWith(".woff")) {
                val baseSafe = fontHref.substringAfterLast('/').substringBeforeLast('.').replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val outFile = File(fontsDir, "$baseSafe.ttf")
                if (!outFile.exists()) {
                    val rawBytes = source.readBytes(fontHref)
                    if (rawBytes != null && rawBytes.size > 44) {
                        val sfnt = runCatching { NativeEpubParser.decompressWoff1ToSfnt(rawBytes) }.getOrNull()
                        if (sfnt != null && sfnt.size > 128) {
                            runCatching { FileOutputStream(outFile).use { it.write(sfnt) } }
                        }
                    }
                }
                if (outFile.exists() && outFile.length() > 128L) {
                    extractedFontByPath[lower] = outFile.absolutePath
                }
            }
        }

        val cssTexts = ArrayList<String>(source.cssHrefs.size)
        val mappedFontPaths = HashSet<String>()
        for (cssHref in source.cssHrefs) {
            val cssText = source.readText(cssHref) ?: continue
            cssTexts.add(cssText)
            val cssDir = NativeEpubParser.parentDir(cssHref)
            FONT_FACE_BLOCK_REGEX.findAll(cssText).forEach { match ->
                val block = match.groupValues[1]
                val family = CSS_FONT_FAMILY_REGEX.find(block)?.groupValues?.get(1)?.trim()?.trim('"', '\'') ?: return@forEach
                val isItalic = CSS_STYLE_ITALIC_REGEX.containsMatchIn(block)
                val isBold = CSS_WEIGHT_BOLD_REGEX.containsMatchIn(block)
                CSS_SRC_URL_REGEX.findAll(block).forEach { urlMatch ->
                    val rawUrl = Uri.decode(urlMatch.groupValues[1].trim().substringBefore('?').substringBefore('#'))
                    val resolved = NativeEpubParser.resolveZipPath(cssDir, rawUrl).lowercase()
                    val filePath = extractedFontByPath[resolved]
                        ?: extractedFontByPath.entries.firstOrNull {
                            it.key.endsWith("/${rawUrl.substringAfterLast('/').lowercase()}")
                        }?.value
                    if (filePath != null) {
                        embeddedFonts.add(EpubEmbeddedFont(family, filePath, isItalic, isBold))
                        mappedFontPaths.add(filePath)
                    }
                }
            }
        }
        extractedFontByPath.forEach { (fontPath, filePath) ->
            if (filePath !in mappedFontPaths) {
                val baseName = fontPath.substringAfterLast('/').substringBeforeLast('.')
                val lower = baseName.lowercase()
                embeddedFonts.add(
                    EpubEmbeddedFont(
                        familyName = baseName,
                        filePath = filePath,
                        isItalic = "italic" in lower || "oblique" in lower,
                        isBold = "bold" in lower
                    )
                )
            }
        }

        val cssStyles = EpubHtmlBlockParser.parseCssClassStyles(cssTexts)
        val cssStylesheet = EpubCssCascadeEngine.parse(cssTexts)

        // Cover extraction
        var coverPath: String? = null
        val coverHref = source.coverHref
        if (coverHref != null) {
            val ext = coverHref.substringAfterLast('.', "jpg").lowercase()
                .takeIf { it in setOf("jpg", "jpeg", "png", "webp") } ?: "jpg"
            val coverFile = File(cacheRoot, "cover.$ext")
            if (!coverFile.exists() || coverFile.length() < 256L) {
                val bytes = source.readBytes(coverHref)
                if (bytes != null && bytes.size > 256) {
                    runCatching { FileOutputStream(coverFile).use { it.write(bytes) } }
                }
            }
            if (coverFile.exists() && coverFile.length() > 256L) {
                coverPath = coverFile.absolutePath
            }
        }

        val chapters = source.readingOrderHrefs.mapIndexed { idx, href ->
            val decodedHref = runCatching { Uri.decode(href) }.getOrDefault(href)
            val label = source.tocTitleByHref[href.lowercase()]
                ?: source.tocTitleByHref[decodedHref.lowercase()]
                ?: "Section ${idx + 1}"
            EpubChapterMeta(
                index = idx,
                href = href,
                title = label,
                detectedChapterNumber = NativeEpubParser.detectChapterNumber(label),
                isStoryChapter = NativeEpubParser.isStoryChapterTitle(label, 500, idx)
            )
        }
        if (chapters.isEmpty()) throw IllegalStateException("Empty reading order")

        val tocTree = source.tocTree.ifEmpty {
            chapters.map { ch ->
                EpubTocNode(title = ch.title, href = ch.href, chapterIndex = ch.index, depth = 0)
            }
        }

        return EpubBookSession(
            uri = uriString,
            displayFileName = displayFileName,
            displayLocation = displayLocation,
            fileSizeBytes = fileSizeBytes,
            title = source.title,
            author = source.author,
            synopsis = source.synopsis,
            coverPath = coverPath,
            coverHref = coverHref,
            chapters = chapters,
            tocTree = tocTree,
            embeddedFonts = embeddedFonts,
            cacheDirPath = cacheRoot.absolutePath,
            cssStyles = cssStyles,
            cssStylesheet = cssStylesheet,
            imagesDir = imagesDir,
            source = source,
            zipFile = fallbackZip
        )
    }

    /**
     * Lightweight chapter-title extractor for Details page (reads TOC/spine titles
     * without parsing chapter HTML bodies).
     */
    suspend fun extractChapterTitlesFast(context: Context, uriString: String): List<String> =
        withContext(Dispatchers.IO) {
            try {
                val uri = NativeEpubParser.resolveReadableUri(context, uriString)
                val cacheKey = NativeEpubParser.sha256(uriString).take(20)
                val localFile = File(context.cacheDir, "omnitrack_epub_cache/$cacheKey/book.epub")
                val targetFile = if (localFile.exists() && localFile.length() > 512L) {
                    localFile
                } else {
                    val tempDir = File(context.cacheDir, "omnitrack_epub_titles").apply { mkdirs() }
                    val tmp = File(tempDir, "$cacheKey.epub")
                    if (!tmp.exists() || tmp.length() < 512L) {
                        NativeEpubParser.openReadableStream(context, uriString, uri)?.use { inp ->
                            FileOutputStream(tmp).use { out -> inp.copyTo(out, 64 * 1024) }
                        } ?: return@withContext emptyList()
                    }
                    tmp
                }
                val (fastFileName, _) = resolveDisplayFileInfo(context, uriString, uri)
                val fastFormat = TextBookFormat.detectFromFile(targetFile, fastFileName, uriString)
                if (!fastFormat.isEpub) {
                    val src = TextBookContainerSource.open(targetFile, fastFormat, fastFileName)
                    return@withContext src.tocTree.map { it.title }.filter { it.isNotBlank() }
                }
                val zipFallback = runCatching { ZipFile(targetFile) }.getOrNull()
                val opfSpineCount = zipFallback?.let { NativeEpubParser.countOpfSpineItems(it) } ?: 0
                val readium = ReadiumEpubEngine.open(context, targetFile)
                if (readium != null && (opfSpineCount <= 0 || readium.readingOrderHrefs.size >= opfSpineCount)) {
                    runCatching { zipFallback?.close() }
                    return@withContext try {
                        readium.readingOrderHrefs.mapIndexedNotNull { idx, href ->
                            val dec = runCatching { Uri.decode(href) }.getOrDefault(href)
                            val title = readium.tocTitleByHref[href.lowercase()]
                                ?: readium.tocTitleByHref[dec.lowercase()]
                                ?: return@mapIndexedNotNull null
                            title.trim().takeIf { it.isNotBlank() } ?: "Chapter ${idx + 1}"
                        }
                    } finally {
                        runCatching { readium.close() }
                    }
                }
                runCatching { readium?.close() }
                if (zipFallback != null) {
                    return@withContext try {
                        val opfPath = NativeEpubParser.findOpfPath(zipFallback) ?: return@withContext emptyList()
                        val opfDir = NativeEpubParser.parentDir(opfPath)
                        val opfXml = NativeEpubParser.readZipText(zipFallback, opfPath) ?: return@withContext emptyList()
                        val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())
                        val manifestHrefs = HashMap<String, String>()
                        val manifestTypes = HashMap<String, String>()
                        val manifestProps = HashMap<String, String>()
                        opfDoc.select("manifest > item").forEach { el ->
                            val id = el.attr("id")
                            val href = NativeEpubParser.resolveZipPath(opfDir, Uri.decode(el.attr("href")))
                            if (id.isNotBlank() && href.isNotBlank()) {
                                manifestHrefs[id] = href
                                manifestTypes[id] = el.attr("media-type").lowercase()
                                manifestProps[id] = el.attr("properties").lowercase()
                            }
                        }
                        val navTitles = HashMap<String, String>()
                        val navId = manifestProps.entries.firstOrNull { "nav" in it.value }?.key
                        if (navId != null) {
                            val navHref = manifestHrefs[navId]
                            val navHtml = navHref?.let { NativeEpubParser.readZipText(zipFallback, it) }
                            if (navHref != null && navHtml != null) {
                                val navDir = NativeEpubParser.parentDir(navHref)
                                Jsoup.parse(navHtml).select("nav a[href]").forEach { a ->
                                    val label = a.text().trim()
                                    val raw = a.attr("href").substringBefore('#').substringBefore('?')
                                    if (label.isNotBlank() && raw.isNotBlank()) {
                                        val res = NativeEpubParser.resolveZipPath(navDir, Uri.decode(raw)).lowercase()
                                        navTitles.putIfAbsent(res, label)
                                        navTitles.putIfAbsent(runCatching { Uri.decode(res) }.getOrDefault(res), label)
                                    }
                                }
                            }
                        }
                        val ncxTitles = HashMap<String, String>()
                        val spineTocId = opfDoc.selectFirst("spine")?.attr("toc")
                        val manifestPairs = manifestHrefs.mapValues { (id, href) -> href to (manifestTypes[id] ?: "") }
                        val ncxCandidates = NativeEpubParser.resolveCandidateNcxHrefs(spineTocId, manifestPairs)
                        val preferredNcxHref = ncxCandidates.firstOrNull()
                        val bestNcxHref = if (ncxCandidates.size <= 1) {
                            preferredNcxHref
                        } else {
                            val prefXml = preferredNcxHref?.let { NativeEpubParser.readZipText(zipFallback, it) }
                            val prefCount = prefXml?.let { Regex("""<navPoint\b""", RegexOption.IGNORE_CASE).findAll(it).count() } ?: 0
                            if (prefCount >= 10) preferredNcxHref else ncxCandidates.maxByOrNull { cand ->
                                val xml = NativeEpubParser.readZipText(zipFallback, cand).orEmpty()
                                Regex("""<navPoint\b""", RegexOption.IGNORE_CASE).findAll(xml).count()
                            } ?: preferredNcxHref
                        }
                        if (bestNcxHref != null) {
                            val ncxXml = NativeEpubParser.readZipText(zipFallback, bestNcxHref)
                            if (ncxXml != null) {
                                val ncxDir = NativeEpubParser.parentDir(bestNcxHref)
                                Jsoup.parse(ncxXml, "", Parser.xmlParser()).select("navPoint").forEach { pt ->
                                    val label = pt.selectFirst("navLabel > text")?.text()?.trim().orEmpty()
                                    val raw = pt.selectFirst("content")?.attr("src")?.substringBefore('#')?.substringBefore('?').orEmpty()
                                    if (label.isNotBlank() && raw.isNotBlank()) {
                                        val res = NativeEpubParser.resolveZipPath(ncxDir, Uri.decode(raw)).lowercase()
                                        ncxTitles.putIfAbsent(res, label)
                                        ncxTitles.putIfAbsent(runCatching { Uri.decode(res) }.getOrDefault(res), label)
                                    }
                                }
                            }
                        }
                        val titleByHref = HashMap<String, String>()
                        if (ncxTitles.size > navTitles.size) {
                            titleByHref.putAll(ncxTitles)
                            navTitles.forEach { (k, v) -> titleByHref.putIfAbsent(k, v) }
                        } else {
                            titleByHref.putAll(navTitles)
                            ncxTitles.forEach { (k, v) -> titleByHref.putIfAbsent(k, v) }
                        }
                        opfDoc.select("spine > itemref").mapIndexedNotNull { idx, ref ->
                            val href = manifestHrefs[ref.attr("idref")] ?: return@mapIndexedNotNull null
                            val dec = runCatching { Uri.decode(href) }.getOrDefault(href)
                            titleByHref[href.lowercase()]
                                ?: titleByHref[dec.lowercase()]
                                ?: "Chapter ${idx + 1}"
                        }
                    } finally {
                        runCatching { zipFallback.close() }
                    }
                }
                emptyList()
            } catch (_: Throwable) {
                emptyList()
            }
        }

    private fun buildFromZip(
        uriString: String,
        displayFileName: String,
        displayLocation: String,
        fileSizeBytes: Long,
        zip: ZipFile,
        cacheRoot: File,
        fontsDir: File,
        imagesDir: File
    ): EpubBookSession {
        val opfPath = NativeEpubParser.findOpfPath(zip)
            ?: throw IllegalStateException("Invalid EPUB: missing container.xml / OPF")
        val opfDir = NativeEpubParser.parentDir(opfPath)
        val opfXml = NativeEpubParser.readZipText(zip, opfPath)
            ?: throw IllegalStateException("Invalid EPUB: unreadable OPF")
        val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())

        val rawTitle = opfDoc.selectFirst("metadata > title, metadata > dc\\:title")?.text()?.trim()
            ?.takeIf { it.isNotBlank() } ?: displayFileName.substringBeforeLast('.')
        val rawAuthor = opfDoc.selectFirst("metadata > creator, metadata > dc\\:creator")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
        val rawSynopsis = opfDoc.selectFirst("metadata > description, metadata > dc\\:description")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }

        data class ZipManifestItem(val id: String, val href: String, val mediaType: String, val properties: String)
        val manifestById = LinkedHashMap<String, ZipManifestItem>()
        opfDoc.select("manifest > item").forEach { el ->
            val id = el.attr("id")
            val href = NativeEpubParser.resolveZipPath(opfDir, Uri.decode(el.attr("href")))
            val mediaType = el.attr("media-type").lowercase()
            val properties = el.attr("properties").lowercase()
            if (id.isNotBlank() && href.isNotBlank()) {
                manifestById[id] = ZipManifestItem(id, href, mediaType, properties)
            }
        }

        // CSS & fonts
        val cssTexts = ArrayList<String>()
        val cssHrefPairs = ArrayList<Pair<String, String>>()
        manifestById.values.filter { it.mediaType.contains("css") || it.href.lowercase().endsWith(".css") }.forEach { item ->
            NativeEpubParser.readZipText(zip, item.href)?.let {
                cssTexts.add(it)
                cssHrefPairs.add(item.href to it)
            }
        }
        val cssStyles = EpubHtmlBlockParser.parseCssClassStyles(cssTexts)
        val cssStylesheet = EpubCssCascadeEngine.parse(cssTexts)

        val extractedFontByPath = HashMap<String, String>()
        val embeddedFonts = ArrayList<EpubEmbeddedFont>()
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (e.isDirectory) continue
            val lower = e.name.lowercase()
            if (lower.endsWith(".ttf") || lower.endsWith(".otf")) {
                val safeName = e.name.substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val outFile = File(fontsDir, safeName)
                if (!outFile.exists()) {
                    runCatching {
                        zip.getInputStream(e).use { inp -> FileOutputStream(outFile).use { out -> inp.copyTo(out) } }
                    }
                }
                if (outFile.exists() && outFile.length() > 128L) {
                    extractedFontByPath[lower] = outFile.absolutePath
                }
            } else if (lower.endsWith(".woff")) {
                val baseSafe = e.name.substringAfterLast('/').substringBeforeLast('.').replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val outFile = File(fontsDir, "$baseSafe.ttf")
                if (!outFile.exists()) {
                    runCatching {
                        val rawBytes = zip.getInputStream(e).use { it.readBytes() }
                        if (rawBytes.size > 44) {
                            val sfnt = NativeEpubParser.decompressWoff1ToSfnt(rawBytes)
                            if (sfnt != null && sfnt.size > 128) {
                                FileOutputStream(outFile).use { it.write(sfnt) }
                            }
                        }
                    }
                }
                if (outFile.exists() && outFile.length() > 128L) {
                    extractedFontByPath[lower] = outFile.absolutePath
                }
            }
        }
        val mappedFontPaths = HashSet<String>()
        for ((cssHref, cssText) in cssHrefPairs) {
            val cssDir = NativeEpubParser.parentDir(cssHref)
            FONT_FACE_BLOCK_REGEX.findAll(cssText).forEach { match ->
                val block = match.groupValues[1]
                val family = CSS_FONT_FAMILY_REGEX.find(block)?.groupValues?.get(1)?.trim()?.trim('"', '\'') ?: return@forEach
                val isItalic = CSS_STYLE_ITALIC_REGEX.containsMatchIn(block)
                val isBold = CSS_WEIGHT_BOLD_REGEX.containsMatchIn(block)
                CSS_SRC_URL_REGEX.findAll(block).forEach { urlMatch ->
                    val rawUrl = Uri.decode(urlMatch.groupValues[1].trim().substringBefore('?').substringBefore('#'))
                    val resolved = NativeEpubParser.resolveZipPath(cssDir, rawUrl).lowercase()
                    val filePath = extractedFontByPath[resolved]
                        ?: extractedFontByPath.entries.firstOrNull {
                            it.key.endsWith("/${rawUrl.substringAfterLast('/').lowercase()}")
                        }?.value
                    if (filePath != null) {
                        embeddedFonts.add(EpubEmbeddedFont(family, filePath, isItalic, isBold))
                        mappedFontPaths.add(filePath)
                    }
                }
            }
        }
        extractedFontByPath.forEach { (zipPath, filePath) ->
            if (filePath !in mappedFontPaths) {
                val baseName = zipPath.substringAfterLast('/').substringBeforeLast('.')
                val lower = baseName.lowercase()
                embeddedFonts.add(
                    EpubEmbeddedFont(
                        familyName = baseName,
                        filePath = filePath,
                        isItalic = "italic" in lower || "oblique" in lower,
                        isBold = "bold" in lower
                    )
                )
            }
        }

        // Spine reading order
        val spineHrefs = opfDoc.select("spine > itemref").mapNotNull { ref ->
            manifestById[ref.attr("idref")]?.href
        }
        val normSpine = spineHrefs.map { runCatching { Uri.decode(it) }.getOrDefault(it).replace('\\', '/').trimStart('/').lowercase() }
        val chapterIndexByExactHref = HashMap<String, Int>(spineHrefs.size * 2).apply {
            spineHrefs.forEachIndexed { idx, href ->
                putIfAbsent(href.replace('\\', '/').trimStart('/').lowercase(), idx)
                putIfAbsent(normSpine[idx], idx)
            }
        }
        val uniqueTailCounts = HashMap<String, Int>()
        val uniqueTailFirst = HashMap<String, Int>()
        normSpine.forEachIndexed { idx, norm ->
            val tail = norm.substringAfterLast('/')
            if (tail.isNotBlank()) {
                uniqueTailCounts[tail] = (uniqueTailCounts[tail] ?: 0) + 1
                uniqueTailFirst.putIfAbsent(tail, idx)
            }
        }
        val uniqueTailToIdx = uniqueTailFirst.filter { (tail, _) -> uniqueTailCounts[tail] == 1 }
        fun resolveZipTocChapterIndex(resolvedPath: String): Int? {
            if (resolvedPath.isBlank()) return null
            val rawLower = resolvedPath.replace('\\', '/').trimStart('/').lowercase()
            val norm = runCatching { Uri.decode(rawLower) }.getOrDefault(rawLower)
            chapterIndexByExactHref[rawLower]?.let { return it }
            chapterIndexByExactHref[norm]?.let { return it }
            val noPrefix = norm.removePrefix("oebps/")
            chapterIndexByExactHref[noPrefix]?.let { return it }
            chapterIndexByExactHref["oebps/$noPrefix"]?.let { return it }
            val opfResolved = NativeEpubParser.resolveZipPath(opfDir, Uri.decode(resolvedPath)).replace('\\', '/').trimStart('/').lowercase()
            chapterIndexByExactHref[opfResolved]?.let { return it }
            val suffixHits = normSpine.withIndex().filter { (_, sp) -> sp.endsWith("/$norm") || norm.endsWith("/$sp") }
            if (suffixHits.size == 1) return suffixHits.first().index
            return uniqueTailToIdx[norm.substringAfterLast('/')]
        }

        // Hierarchical TOC: parse BOTH EPUB3 nav and preferred master NCX (<spine toc="...">)
        // and pick whichever covers more chapters/entries (fixes merged multi-volume Calibre EPUBs).
        val navTocTitles = HashMap<String, String>()
        val navTocTree = ArrayList<EpubTocNode>()
        val navItem = manifestById.values.firstOrNull { "nav" in it.properties }
        if (navItem != null) {
            val navHtml = NativeEpubParser.readZipText(zip, navItem.href)
            if (navHtml != null) {
                val navDir = NativeEpubParser.parentDir(navItem.href)
                val navDoc = Jsoup.parse(navHtml)
                fun walkOl(ol: Element, depth: Int): List<EpubTocNode> {
                    return ol.children().filter { it.tagName().equals("li", true) }.mapNotNull { li ->
                        val a = li.children().firstOrNull { it.tagName().equals("a", true) }
                            ?: li.selectFirst("a[href]")
                        val label = a?.text()?.trim().orEmpty()
                        val fullAttr = a?.attr("href").orEmpty()
                        val anchorId = fullAttr.substringAfter('#', "").substringBefore('?').takeIf { it.isNotBlank() }
                        val rawHref = fullAttr.substringBefore('#').substringBefore('?')
                        val resolved = if (rawHref.isNotBlank()) NativeEpubParser.resolveZipPath(navDir, Uri.decode(rawHref)) else ""
                        if (resolved.isNotBlank() && label.isNotBlank()) {
                            val lower = resolved.lowercase()
                            navTocTitles.putIfAbsent(lower, label)
                            navTocTitles.putIfAbsent(runCatching { Uri.decode(lower) }.getOrDefault(lower), label)
                        }
                        val subOl = li.children().firstOrNull { it.tagName().equals("ol", true) }
                        val kids = if (subOl != null && depth < 8) walkOl(subOl, depth + 1) else emptyList()
                        val chIdx = resolveZipTocChapterIndex(resolved)
                            ?: kids.firstOrNull()?.chapterIndex
                            ?: 0
                        if (label.isBlank() && kids.isEmpty()) null
                        else EpubTocNode(label.ifBlank { "Section ${chIdx + 1}" }, resolved, chIdx, depth, kids, anchorId)
                    }
                }
                navDoc.selectFirst("nav ol")?.let { navTocTree.addAll(walkOl(it, 0)) }
            }
        }

        val ncxTocTitles = HashMap<String, String>()
        val ncxTocTree = ArrayList<EpubTocNode>()
        val spineTocId = opfDoc.selectFirst("spine")?.attr("toc")
        val manifestPairs = manifestById.mapValues { (_, item) -> item.href to item.mediaType }
        val ncxCandidates = NativeEpubParser.resolveCandidateNcxHrefs(spineTocId, manifestPairs)
        val navPointCountRegex = Regex("""<navPoint\b""", RegexOption.IGNORE_CASE)
        val chosenNcxHref = when {
            ncxCandidates.isEmpty() -> null
            ncxCandidates.size == 1 -> ncxCandidates.first()
            else -> {
                val first = ncxCandidates.first()
                val firstXml = NativeEpubParser.readZipText(zip, first)
                val firstCount = firstXml?.let { navPointCountRegex.findAll(it).count() } ?: 0
                if (firstCount >= 10) {
                    first
                } else {
                    ncxCandidates.maxByOrNull { cand ->
                        val xml = NativeEpubParser.readZipText(zip, cand).orEmpty()
                        navPointCountRegex.findAll(xml).count()
                    } ?: first
                }
            }
        }
        if (chosenNcxHref != null) {
            val ncxXml = NativeEpubParser.readZipText(zip, chosenNcxHref)
            if (ncxXml != null) {
                val ncxDir = NativeEpubParser.parentDir(chosenNcxHref)
                val ncxDoc = Jsoup.parse(ncxXml, "", Parser.xmlParser())
                fun walkNavPoints(parent: Element, depth: Int): List<EpubTocNode> {
                    return parent.children().filter { it.tagName().equals("navPoint", true) }.mapNotNull { pt ->
                        val label = pt.selectFirst("navLabel > text")?.text()?.trim().orEmpty()
                        val fullSrc = pt.selectFirst("content")?.attr("src").orEmpty()
                        val anchorId = fullSrc.substringAfter('#', "").substringBefore('?').takeIf { it.isNotBlank() }
                        val src = fullSrc.substringBefore('#').substringBefore('?')
                        val resolved = if (src.isNotBlank()) NativeEpubParser.resolveZipPath(ncxDir, Uri.decode(src)) else ""
                        if (resolved.isNotBlank() && label.isNotBlank()) {
                            val lower = resolved.lowercase()
                            ncxTocTitles.putIfAbsent(lower, label)
                            ncxTocTitles.putIfAbsent(runCatching { Uri.decode(lower) }.getOrDefault(lower), label)
                        }
                        val kids = if (depth < 8) walkNavPoints(pt, depth + 1) else emptyList()
                        val chIdx = resolveZipTocChapterIndex(resolved)
                            ?: kids.firstOrNull()?.chapterIndex
                            ?: 0
                        if (label.isBlank() && kids.isEmpty()) null
                        else EpubTocNode(label.ifBlank { "Section ${chIdx + 1}" }, resolved, chIdx, depth, kids, anchorId)
                    }
                }
                ncxDoc.selectFirst("navMap")?.let { ncxTocTree.addAll(walkNavPoints(it, 0)) }
            }
        }

        val navCount = NativeEpubParser.countTocNodes(navTocTree)
        val ncxCount = NativeEpubParser.countTocNodes(ncxTocTree)
        val tocTree: List<EpubTocNode>
        val tocTitleByHref = HashMap<String, String>()
        if (ncxCount > navCount) {
            tocTree = ncxTocTree
            tocTitleByHref.putAll(ncxTocTitles)
            navTocTitles.forEach { (k, v) -> tocTitleByHref.putIfAbsent(k, v) }
        } else {
            tocTree = navTocTree
            tocTitleByHref.putAll(navTocTitles)
            ncxTocTitles.forEach { (k, v) -> tocTitleByHref.putIfAbsent(k, v) }
        }

        // Cover
        var coverPath: String? = null
        val coverHref = NativeEpubParser.findCoverHref(opfDoc, opfDir, manifestById.mapValues { it.value.href to it.value.mediaType })
        if (coverHref != null) {
            val entry = zip.getEntry(coverHref)
                ?: zip.entries().asSequence().firstOrNull { it.name.equals(coverHref, ignoreCase = true) }
            if (entry != null) {
                val ext = coverHref.substringAfterLast('.', "jpg").lowercase()
                    .takeIf { it in setOf("jpg", "jpeg", "png", "webp") } ?: "jpg"
                val outFile = File(cacheRoot, "cover.$ext")
                if (!outFile.exists() || outFile.length() < 256L) {
                    runCatching { zip.getInputStream(entry).use { inp -> FileOutputStream(outFile).use { out -> inp.copyTo(out) } } }
                }
                if (outFile.exists() && outFile.length() > 256L) coverPath = outFile.absolutePath
            }
        }

        val chapters = spineHrefs.mapIndexed { idx, href ->
            val label = tocTitleByHref[href.lowercase()] ?: "Section ${idx + 1}"
            EpubChapterMeta(
                index = idx,
                href = href,
                title = label,
                detectedChapterNumber = NativeEpubParser.detectChapterNumber(label),
                isStoryChapter = NativeEpubParser.isStoryChapterTitle(label, 500, idx)
            )
        }

        val finalToc = tocTree.ifEmpty {
            chapters.map { ch -> EpubTocNode(ch.title, ch.href, ch.index, 0) }
        }

        return EpubBookSession(
            uri = uriString,
            displayFileName = displayFileName,
            displayLocation = displayLocation,
            fileSizeBytes = fileSizeBytes,
            title = rawTitle,
            author = rawAuthor,
            synopsis = rawSynopsis,
            coverPath = coverPath,
            coverHref = coverHref,
            chapters = chapters,
            tocTree = finalToc,
            embeddedFonts = embeddedFonts,
            cacheDirPath = cacheRoot.absolutePath,
            cssStyles = cssStyles,
            cssStylesheet = cssStylesheet,
            imagesDir = imagesDir,
            source = null,
            zipFile = zip
        )
    }

    fun formatExactEpubLocation(uriString: String, fallbackRelativePath: String? = null): String {
        val raw = uriString.trim()
        if (raw.startsWith("/")) return raw
        if (raw.startsWith("file://", ignoreCase = true)) {
            return runCatching { Uri.parse(raw).path }.getOrNull()?.takeIf { it.isNotBlank() } ?: raw
        }
        var decoded = raw
        repeat(2) {
            if (!decoded.contains('%')) return@repeat
            val next = runCatching { Uri.decode(decoded) }.getOrNull() ?: return@repeat
            if (next == decoded) return@repeat
            decoded = next
        }
        val docPart = decoded.substringAfter("/document/", decoded).substringBefore('?')
        val primaryIdx = docPart.indexOf("primary:", ignoreCase = true)
        if (primaryIdx >= 0) {
            val rel = docPart.substring(primaryIdx + "primary:".length).trimStart('/')
            return if (rel.isNotBlank()) "/sdcard/$rel" else "/sdcard"
        }
        val colonIdx = docPart.indexOf(':')
        if (colonIdx > 0 && colonIdx < docPart.lastIndex) {
            val vol = docPart.substring(0, colonIdx).substringAfterLast('/')
            val rest = docPart.substring(colonIdx + 1).trimStart('/')
            if (vol.isNotBlank() && !vol.equals("content", ignoreCase = true) && !vol.equals("document", ignoreCase = true)) {
                return "/storage/$vol/$rest"
            }
        }
        return fallbackRelativePath?.takeIf { it.isNotBlank() }?.let { "/${it.trimStart('/')}" } ?: "Device Storage"
    }

    private fun resolveDisplayFileInfo(context: Context, uriString: String, resolvedUri: Uri): Pair<String, String> {
        if (uriString.startsWith("/")) {
            val f = File(uriString)
            return f.name to (f.parent ?: "/")
        }
        if (resolvedUri.scheme == "file") {
            val f = File(resolvedUri.path.orEmpty())
            return f.name to (f.parent ?: "/")
        }
        var name: String? = null
        runCatching {
            context.contentResolver.query(resolvedUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0)
            }
        }
        val exactPath = formatExactEpubLocation(uriString)
        val location = if (exactPath.startsWith("/")) {
            exactPath.substringBeforeLast('/', exactPath).ifBlank { "/" }
        } else {
            exactPath
        }
        val finalName = name?.takeIf { it.isNotBlank() }
            ?: exactPath.substringAfterLast('/').takeIf { it.isNotBlank() && exactPath.startsWith("/") }
            ?: "book.epub"
        return finalName to location
    }
}
