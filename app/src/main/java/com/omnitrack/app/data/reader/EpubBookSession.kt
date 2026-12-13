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
    private val imagesDir: File,
    private val source: EpubContainerSource?,
    private val zipFile: ZipFile?
) : AutoCloseable {

    private val chapterCacheLock = Any()
    private val chapterCache = object : LinkedHashMap<Int, ParsedChapterContent>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ParsedChapterContent>?): Boolean {
            return size > 12
        }
    }

    private val imageCacheLock = Any()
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
    private var cachedIndex: EpubBookIndex? = null

    private val chapterIndexByHref: Map<String, Int> = HashMap<String, Int>(chapters.size * 2).apply {
        chapters.forEach { ch ->
            val norm = ch.href.trimStart('/').lowercase()
            putIfAbsent(norm, ch.index)
            val decoded = runCatching { Uri.decode(norm) }.getOrDefault(norm)
            putIfAbsent(decoded, ch.index)
            val tail = decoded.substringAfterLast('/')
            if (tail.isNotBlank()) putIfAbsent(tail, ch.index)
        }
    }

    fun getCachedIndex(): EpubBookIndex? = cachedIndex

    fun getCurrentIllustrationsSnapshot(): List<EpubIllustration> {
        val live = _illustrationsFlow.value
        if (live.isNotEmpty()) return live
        cachedIndex?.illustrations?.takeIf { it.isNotEmpty() }?.let { return it }
        return synchronized(imageCacheLock) { discoveredIllustrations.toList() }
    }

    suspend fun loadChapter(chapterIndex: Int): ParsedChapterContent = withContext(Dispatchers.IO) {
        if (chapters.isEmpty()) {
            return@withContext ParsedChapterContent(0, title, emptyList(), 0, 0, emptyMap(), emptyMap())
        }
        val safeIdx = chapterIndex.coerceIn(0, chapters.lastIndex)
        synchronized(chapterCacheLock) {
            chapterCache[safeIdx]?.let { return@withContext it }
        }

        val meta = chapters[safeIdx]
        val html = readEntryText(meta.href).orEmpty()
        val chapterDir = NativeEpubParser.parentDir(meta.href)

        // Pre-extract images referenced in this chapter on IO thread so the parser callback is non-suspending
        val chapterImagePaths = HashMap<String, Pair<Int, String>>()
        val doc = Jsoup.parse(html)
        val body = doc.body()
        if (body != null) {
            val rawSrcs = LinkedHashSet<String>()
            body.select("img").forEach { img ->
                val s = img.attr("src")
                if (s.isNotBlank() && !s.startsWith("data:", true)) rawSrcs.add(s)
            }
            body.select("svg image").forEach { img ->
                val s = img.attr("xlink:href").ifBlank { img.attr("href") }
                if (s.isNotBlank() && !s.startsWith("data:", true)) rawSrcs.add(s)
            }
            for (rawSrc in rawSrcs) {
                val resolved = NativeEpubParser.resolveZipPath(chapterDir, Uri.decode(rawSrc.substringBefore('#')))
                val filePath = extractImageOnDemand(resolved) ?: continue
                val illusIdx = registerDiscoveredIllustration(
                    resolvedHref = resolved,
                    filePath = filePath,
                    chapterIndex = safeIdx,
                    chapterTitle = meta.title
                )
                chapterImagePaths[resolved.lowercase()] = illusIdx to filePath
            }
        }

        val parsed = EpubHtmlBlockParser.parseChapterHtml(
            html = html,
            chapterIndex = safeIdx,
            fallbackTitle = meta.title,
            tocTitle = meta.title,
            cssStyles = cssStyles,
            onResolveImage = { rawSrc, _ ->
                val resolved = NativeEpubParser.resolveZipPath(chapterDir, Uri.decode(rawSrc.substringBefore('#')))
                chapterImagePaths[resolved.lowercase()]
            }
        )

        synchronized(chapterCacheLock) {
            chapterCache[safeIdx] = parsed
        }
        parsed
    }

    suspend fun prefetchAdjacent(chapterIndex: Int) = withContext(Dispatchers.IO) {
        if (chapters.isEmpty()) return@withContext
        val next = chapterIndex + 1
        if (next in chapters.indices) {
            runCatching { loadChapter(next) }
        }
        val prev = chapterIndex - 1
        if (prev in chapters.indices) {
            runCatching { loadChapter(prev) }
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
            val wordCounts = IntArray(total)
            val charCounts = IntArray(total)
            val searchList = ArrayList<SearchableChapter>(total)
            val imageRefs = ArrayList<DiscoveredImageRef>()
            val seenRefKeys = HashSet<String>()
            val hrefChapterOccurrences = HashMap<String, Int>()

            val scriptStyleRegex = Regex("""<(script|style)[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE)
            val tagStripRegex = Regex("""<[^>]+>""")
            val multiSpaceRegex = Regex("""\s+""")
            val imgTagRegex = Regex("""<(?:img|image)\b([^>]+)>""", RegexOption.IGNORE_CASE)
            val srcAttrRegex = Regex("""(?:src|xlink:href|href)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val altAttrRegex = Regex("""alt\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)

            var totalWords = 0
            var totalChars = 0

            for (idx in chapters.indices) {
                val meta = chapters[idx]
                val html = readEntryText(meta.href).orEmpty()
                val chapterDir = NativeEpubParser.parentDir(meta.href)

                // Ultra-fast plain text extraction (no full DOM overhead -> ~1s for 550+ chapters)
                val bodyStart = html.indexOf("<body", ignoreCase = true)
                val bodySlice = if (bodyStart >= 0) html.substring(bodyStart) else html
                val noScripts = scriptStyleRegex.replace(bodySlice, " ")
                val stripped = tagStripRegex.replace(noScripts, " ")
                val decodedText = stripped
                    .replace("&nbsp;", " ")
                    .replace("&amp;", "&")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
                    .replace("&#39;", "'")
                    .replace("&apos;", "'")
                val plainText = multiSpaceRegex.replace(decodedText, " ").trim()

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
                val chapterUniqueKeys = HashSet<String>()
                imgTagRegex.findAll(bodySlice).forEach { m ->
                    val attrs = m.groupValues[1]
                    val alt = altAttrRegex.find(attrs)?.groupValues?.get(1)?.trim()?.lowercase().orEmpty()
                    if (alt in setOf("icon", "divider", "ornament", "spacer", "separator")) return@forEach
                    val rawSrc = srcAttrRegex.find(attrs)?.groupValues?.get(1)?.trim().orEmpty()
                    if (rawSrc.isBlank() || rawSrc.startsWith("data:", true)) return@forEach
                    val cleanSrc = runCatching { Uri.decode(rawSrc.substringBefore('#').substringBefore('?')) }
                        .getOrDefault(rawSrc.substringBefore('#').substringBefore('?'))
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

                if (idx % 20 == 0 || idx == total - 1) {
                    onProgress(idx + 1, total)
                }
            }

            // Generically filter out any repeated chapter emblem/divider appearing in 3+ distinct chapters
            val filteredRefs = imageRefs.filter { ref ->
                (hrefChapterOccurrences[ref.resolvedZipHref.lowercase()] ?: 0) < 3
            }
            discoveredImageRefs = filteredRefs

            val initialIllus = ArrayList<EpubIllustration>()
            if (!coverPath.isNullOrBlank() && File(coverPath).exists()) {
                initialIllus.add(
                    EpubIllustration(
                        index = 0,
                        chapterIndex = 0,
                        chapterTitle = "Cover",
                        blockIndexInBook = 0,
                        filePath = coverPath,
                        fileName = File(coverPath).name,
                        caption = ""
                    )
                )
            }
            if (_illustrationsFlow.value.isEmpty() && initialIllus.isNotEmpty()) {
                _illustrationsFlow.value = initialIllus
            }

            val index = EpubBookIndex(
                totalWords = totalWords,
                totalChars = totalChars,
                chapterWordCounts = wordCounts,
                chapterCharCounts = charCounts,
                searchChapters = searchList,
                illustrations = initialIllus
            )
            cachedIndex = index
            index
        }
    }

    /**
     * Pass 2: Extracts all discovered illustrations in parallel (Semaphore(6)) after the fast
     * search index is ready, publishing live batches to illustrationsFlow without blocking search.
     */
    suspend fun extractAllIllustrationsInBackground() = artExtractMutex.withLock {
        if (artExtractionFinished) return@withLock
        val refs = discoveredImageRefs
        withContext(Dispatchers.IO) {
            val coverItem = if (!coverPath.isNullOrBlank() && File(coverPath).exists()) {
                EpubIllustration(
                    index = 0,
                    chapterIndex = 0,
                    chapterTitle = "Cover",
                    blockIndexInBook = 0,
                    filePath = coverPath,
                    fileName = File(coverPath).name,
                    caption = ""
                )
            } else null

            val results = arrayOfNulls<EpubIllustration>(refs.size)
            val sem = Semaphore(6)
            val batchSize = 18

            for (batchStart in refs.indices step batchSize) {
                val batchEnd = (batchStart + batchSize).coerceAtMost(refs.size)
                coroutineScope {
                    (batchStart until batchEnd).map { i ->
                        async(Dispatchers.IO) {
                            sem.withPermit {
                                val ref = refs[i]
                                val path = extractImageOnDemand(ref.resolvedZipHref) ?: return@withPermit
                                if (isDuplicateOfCover(ref.resolvedZipHref, path)) return@withPermit
                                results[i] = EpubIllustration(
                                    index = i,
                                    chapterIndex = ref.chapterIndex,
                                    chapterTitle = ref.chapterTitle,
                                    blockIndexInBook = 0,
                                    filePath = path,
                                    fileName = ref.fileName,
                                    caption = ""
                                )
                            }
                        }
                    }.awaitAll()
                }

                // Publish live progress batch in exact reading order
                val built = ArrayList<EpubIllustration>(refs.size + 1)
                val seenPaths = HashSet<String>()
                if (coverItem != null && seenPaths.add(coverItem.filePath)) {
                    built.add(coverItem.copy(index = 0))
                }
                for (item in results) {
                    if (item != null && seenPaths.add(item.filePath)) {
                        built.add(item.copy(index = built.size))
                    }
                }
                _illustrationsFlow.value = built
                cachedIndex = cachedIndex?.copy(illustrations = built)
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
        val chapterDir = NativeEpubParser.parentDir(currentMeta.href)

        val filePart = trimmed.substringBefore('#')
        val fragment = trimmed.substringAfter('#', "").takeIf { it.isNotBlank() }

        val targetChapterIdx = if (filePart.isBlank()) {
            fromChapterIndex
        } else {
            val resolved = NativeEpubParser.resolveZipPath(chapterDir, Uri.decode(filePart)).lowercase()
            chapterIndexByHref[resolved]
                ?: chapterIndexByHref[resolved.substringAfterLast('/')]
                ?: fromChapterIndex
        }

        if (fragment != null) {
            val targetChapter = loadChapter(targetChapterIdx)
            val footnoteText = targetChapter.footnotesById[fragment]
            val looksLikeFootnote = fragment.lowercase().let {
                it.startsWith("fn") || it.startsWith("note") || it.startsWith("endnote") ||
                    it.startsWith("foot") || it.contains("note") || it.contains("ref")
            }
            if (!footnoteText.isNullOrBlank() && (looksLikeFootnote || targetChapterIdx != fromChapterIndex && footnoteText.length <= 600)) {
                return EpubLinkTarget.Footnote(fragment, footnoteText)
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

    private suspend fun readEntryBytes(href: String): ByteArray? {
        source?.let { s ->
            s.readBytes(href)?.let { return it }
        }
        zipFile?.let { z ->
            val entry = z.getEntry(href)
                ?: z.entries().asSequence().firstOrNull { it.name.equals(href, ignoreCase = true) }
                ?: return null
            return runCatching { z.getInputStream(entry).use { it.readBytes() } }.getOrNull()
        }
        return null
    }

    private suspend fun extractImageOnDemand(resolvedHref: String): String? {
        val key = resolvedHref.lowercase()
        synchronized(imageCacheLock) {
            extractedImages[key]?.let { existing ->
                if (File(existing).exists()) return existing
            }
        }
        val bytes = readEntryBytes(resolvedHref) ?: return null
        if (bytes.size < 256) return null
        val ext = resolvedHref.substringAfterLast('.', "jpg").lowercase()
            .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") } ?: "jpg"
        val hash = NativeEpubParser.sha256(key).take(16)
        val outFile = File(imagesDir, "img_$hash.$ext")
        if (!outFile.exists() || outFile.length() < 256L) {
            runCatching { FileOutputStream(outFile).use { it.write(bytes) } }.onFailure { return null }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(outFile.absolutePath, bounds)
        if (bounds.outWidth in 1..47 && bounds.outHeight in 1..47) {
            outFile.delete()
            return null
        }
        synchronized(imageCacheLock) {
            extractedImages[key] = outFile.absolutePath
        }
        return outFile.absolutePath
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
                caption = ""
            )
        )
        idx
    }

    override fun close() {
        runCatching { source?.close() }
        runCatching { zipFile?.close() }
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

        val readiumSource = ReadiumEpubEngine.open(context, localEpubFile)
        if (readiumSource != null) {
            val session = runCatching {
                buildFromReadium(
                    uriString = uriString,
                    displayFileName = displayFileName,
                    displayLocation = displayLocation,
                    fileSizeBytes = fileSize,
                    source = readiumSource,
                    cacheRoot = cacheRoot,
                    fontsDir = fontsDir,
                    imagesDir = imagesDir
                )
            }.getOrNull()
            if (session != null) return@withContext session
            runCatching { readiumSource.close() }
        }

        val zip = ZipFile(localEpubFile)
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
            imagesDir = imagesDir,
            source = source,
            zipFile = null
        )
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
        manifestById.values.filter { it.mediaType.contains("css") || it.href.lowercase().endsWith(".css") }.forEach { item ->
            NativeEpubParser.readZipText(zip, item.href)?.let { cssTexts.add(it) }
        }
        val cssStyles = EpubHtmlBlockParser.parseCssClassStyles(cssTexts)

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
            }
        }
        extractedFontByPath.forEach { (zipPath, filePath) ->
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

        // Spine reading order
        val spineHrefs = opfDoc.select("spine > itemref").mapNotNull { ref ->
            manifestById[ref.attr("idref")]?.href
        }
        val chapterIndexByHref = HashMap<String, Int>(spineHrefs.size * 2).apply {
            spineHrefs.forEachIndexed { idx, href ->
                putIfAbsent(href.lowercase(), idx)
                putIfAbsent(href.substringAfterLast('/').lowercase(), idx)
            }
        }

        // Hierarchical TOC (EPUB3 nav or EPUB2 NCX)
        val tocTitleByHref = HashMap<String, String>()
        val tocTree = ArrayList<EpubTocNode>()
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
                        val rawHref = a?.attr("href")?.substringBefore('#').orEmpty()
                        val resolved = if (rawHref.isNotBlank()) NativeEpubParser.resolveZipPath(navDir, Uri.decode(rawHref)) else ""
                        if (resolved.isNotBlank() && label.isNotBlank()) {
                            tocTitleByHref.putIfAbsent(resolved.lowercase(), label)
                        }
                        val subOl = li.children().firstOrNull { it.tagName().equals("ol", true) }
                        val kids = if (subOl != null && depth < 5) walkOl(subOl, depth + 1) else emptyList()
                        val chIdx = chapterIndexByHref[resolved.lowercase()]
                            ?: chapterIndexByHref[resolved.substringAfterLast('/').lowercase()]
                            ?: kids.firstOrNull()?.chapterIndex
                            ?: 0
                        if (label.isBlank() && kids.isEmpty()) null
                        else EpubTocNode(label.ifBlank { "Section ${chIdx + 1}" }, resolved, chIdx, depth, kids)
                    }
                }
                navDoc.selectFirst("nav ol")?.let { tocTree.addAll(walkOl(it, 0)) }
            }
        }
        if (tocTree.isEmpty()) {
            val ncxItem = manifestById.values.firstOrNull { it.mediaType.contains("dtbncx") || it.href.lowercase().endsWith(".ncx") }
            if (ncxItem != null) {
                val ncxXml = NativeEpubParser.readZipText(zip, ncxItem.href)
                if (ncxXml != null) {
                    val ncxDir = NativeEpubParser.parentDir(ncxItem.href)
                    val ncxDoc = Jsoup.parse(ncxXml, "", Parser.xmlParser())
                    fun walkNavPoints(parent: Element, depth: Int): List<EpubTocNode> {
                        return parent.children().filter { it.tagName().equals("navPoint", true) }.mapNotNull { pt ->
                            val label = pt.selectFirst("navLabel > text")?.text()?.trim().orEmpty()
                            val src = pt.selectFirst("content")?.attr("src")?.substringBefore('#').orEmpty()
                            val resolved = if (src.isNotBlank()) NativeEpubParser.resolveZipPath(ncxDir, Uri.decode(src)) else ""
                            if (resolved.isNotBlank() && label.isNotBlank()) {
                                tocTitleByHref.putIfAbsent(resolved.lowercase(), label)
                            }
                            val kids = if (depth < 5) walkNavPoints(pt, depth + 1) else emptyList()
                            val chIdx = chapterIndexByHref[resolved.lowercase()]
                                ?: chapterIndexByHref[resolved.substringAfterLast('/').lowercase()]
                                ?: kids.firstOrNull()?.chapterIndex
                                ?: 0
                            if (label.isBlank() && kids.isEmpty()) null
                            else EpubTocNode(label.ifBlank { "Section ${chIdx + 1}" }, resolved, chIdx, depth, kids)
                        }
                    }
                    ncxDoc.selectFirst("navMap")?.let { tocTree.addAll(walkNavPoints(it, 0)) }
                }
            }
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
            imagesDir = imagesDir,
            source = null,
            zipFile = zip
        )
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
        val decoded = runCatching { Uri.decode(uriString) }.getOrDefault(uriString)
        val afterPrimary = decoded.substringAfter("primary:", "")
        val location = if (afterPrimary.isNotBlank()) {
            val dir = afterPrimary.substringBeforeLast('/', "")
            if (dir.isNotBlank()) "/sdcard/$dir" else "/sdcard"
        } else {
            "Device Storage"
        }
        val finalName = name?.takeIf { it.isNotBlank() }
            ?: afterPrimary.substringAfterLast('/').takeIf { it.isNotBlank() }
            ?: "book.epub"
        return finalName to location
    }
}
