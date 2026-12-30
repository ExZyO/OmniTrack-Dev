package com.omnitrack.app.data.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.LinkedHashMap
import java.util.zip.Inflater
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser

data class EpubTextSpan(
    val start: Int,
    val end: Int,
    val italic: Boolean = false,
    val bold: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val monospace: Boolean = false,
    val isSuperscript: Boolean = false,
    val isSubscript: Boolean = false,
    val isSmallCaps: Boolean = false,
    val textColorArgb: Int? = null,
    val darkTextColorArgb: Int? = null,
    val backgroundColorArgb: Int? = null,
    val fontSizeScale: Float? = null,
    val letterSpacingEm: Float? = null,
    val textTransform: String? = null,
    val fontFamily: String? = null,
    val linkHref: String? = null
)

data class EpubTableCell(
    val text: String,
    val spans: List<EpubTextSpan> = emptyList(),
    val isHeader: Boolean = false,
    val textAlign: String? = null,
    val colSpan: Int = 1,
    val backgroundColorArgb: Int? = null,
    val textColorArgb: Int? = null
)

sealed interface EpubBlock {
    val chapterIndex: Int

    data class Heading(
        override val chapterIndex: Int,
        val level: Int,
        val text: String,
        val fontFamily: String? = null,
        val isCentered: Boolean = false,
        val spans: List<EpubTextSpan> = emptyList(),
        val textAlign: String? = null,
        val fontSizeScale: Float? = null,
        val letterSpacingEm: Float? = null,
        val textTransform: String? = null,
        val isItalic: Boolean = false,
        val textColorArgb: Int? = null,
        val darkTextColorArgb: Int? = null,
        val marginTopEm: Float? = null,
        val marginBottomEm: Float? = null,
        val borderBottomWidthDp: Float = 0f,
        val borderBottomColorArgb: Int? = null,
        val darkBorderColorArgb: Int? = null
    ) : EpubBlock

    data class Paragraph(
        override val chapterIndex: Int,
        val text: String,
        val spans: List<EpubTextSpan> = emptyList(),
        val tightNext: Boolean = false,
        val fontFamily: String? = null,
        val isCentered: Boolean = false,
        val isRightAligned: Boolean = false,
        val isFootnote: Boolean = false,
        val isBlockquote: Boolean = false,
        val listPrefix: String? = null,
        val defaultTextColorArgb: Int? = null,
        val darkTextColorArgb: Int? = null,
        val indentLevel: Int = 0,
        val explicitAlign: String? = null, // "left", "center", "right", "justify" when set by publisher CSS
        val suppressIndent: Boolean = false,
        val textIndentEm: Float? = null,
        val publisherHyphens: String? = null,
        val marginTopEm: Float? = null,
        val marginBottomEm: Float? = null,
        val marginStartEm: Float? = null,
        val marginEndEm: Float? = null,
        val fontSizeScale: Float? = null,
        val letterSpacingEm: Float? = null,
        val lineHeightScale: Float? = null,
        val isBold: Boolean = false,
        val isItalic: Boolean = false,
        val isSmallCaps: Boolean = false,
        val textTransform: String? = null,
        val preserveWhitespace: Boolean = false,
        val isDropCap: Boolean = false,
        val dropCapColorArgb: Int? = null,
        val dropCapDarkColorArgb: Int? = null,
        val dropCapFontSizeEm: Float? = null,
        val isSceneDivider: Boolean = false,
        val backgroundColorArgb: Int? = null,
        val darkBackgroundColorArgb: Int? = null,
        val borderLeftWidthDp: Float = 0f,
        val borderLeftColorArgb: Int? = null,
        val borderTopWidthDp: Float = 0f,
        val borderBottomWidthDp: Float = 0f,
        val borderColorArgb: Int? = null,
        val darkBorderColorArgb: Int? = null,
        val borderRadiusDp: Float = 0f
    ) : EpubBlock

    data class Illustration(
        override val chapterIndex: Int,
        val illustrationIndex: Int,
        val filePath: String,
        val caption: String = "",
        val isIcon: Boolean = false,
        val widthPx: Int = 0,
        val heightPx: Int = 0
    ) : EpubBlock

    data class StyledBox(
        override val chapterIndex: Int,
        val title: String? = null,
        val lines: List<Paragraph>,
        val isCentered: Boolean = false,
        val backgroundColorArgb: Int? = null,
        val darkBackgroundColorArgb: Int? = null,
        val borderColorArgb: Int? = null,
        val darkBorderColorArgb: Int? = null,
        val textColorArgb: Int? = null,
        val darkTextColorArgb: Int? = null,
        val isLeftBorderOnly: Boolean = false,
        val borderTopDp: Float = 1f,
        val borderBottomDp: Float = 1f,
        val borderLeftDp: Float = 1f,
        val borderRightDp: Float = 1f,
        val borderStyle: String = "solid", // solid, dashed, dotted, double
        val borderRadiusDp: Float = 4f,
        val fontFamily: String? = null,
        val isItalic: Boolean = false,
        val fontSizeScale: Float? = null,
        val marginTopEm: Float? = null,
        val marginBottomEm: Float? = null
    ) : EpubBlock {
        fun combinedPlainText(compiledReplaceRules: List<CompiledReplaceRule> = emptyList()): String {
            val sb = StringBuilder()
            if (!title.isNullOrBlank()) {
                val effTitle = if (compiledReplaceRules.isEmpty()) title else ReaderTextReplacer.apply(title, compiledReplaceRules)
                if (effTitle.isNotEmpty()) sb.append(effTitle)
            }
            for (ln in lines) {
                val effText = if (compiledReplaceRules.isEmpty()) ln.text else ReaderTextReplacer.applyToParagraph(ln, compiledReplaceRules).text
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(effText)
            }
            return sb.toString()
        }
    }

    data class Table(
        override val chapterIndex: Int,
        val rows: List<List<String>>,
        val caption: String? = null,
        val headerRowCount: Int = 0,
        val richRows: List<List<EpubTableCell>> = emptyList()
    ) : EpubBlock

    data class Divider(
        override val chapterIndex: Int,
        val widthFraction: Float = 0.65f,
        val borderStyle: String = "solid",
        val colorArgb: Int? = null
    ) : EpubBlock
}

data class EpubIllustration(
    val index: Int,
    val chapterIndex: Int,
    val chapterTitle: String,
    val blockIndexInBook: Int,
    val filePath: String,
    val fileName: String,
    val caption: String = "",
    val resolvedZipHref: String = ""
)

data class EpubEmbeddedFont(
    val familyName: String,
    val filePath: String,
    val isItalic: Boolean = false,
    val isBold: Boolean = false
)

data class EpubChapter(
    val index: Int,
    val title: String,
    val detectedChapterNumber: Int?,
    val isStoryChapter: Boolean,
    val startBlockIndex: Int,
    val blockCount: Int,
    val wordCount: Int,
    val cumulativeWordsBefore: Int
)

data class ParsedEpubBook(
    val uri: String,
    val title: String,
    val author: String?,
    val totalWords: Int,
    val chapters: List<EpubChapter>,
    val blocks: List<EpubBlock>,
    val illustrations: List<EpubIllustration>,
    val embeddedFonts: List<EpubEmbeddedFont>,
    val cacheDirPath: String,
    val synopsis: String? = null,
    val tocTree: List<EpubTocNode> = emptyList(),
    val totalChars: Int = 0,
    val coverPath: String? = null
)

sealed interface EpubLinkTarget {
    data class Footnote(
        val id: String,
        val text: String,
        val targetChapterIndex: Int? = null,
        val targetAnchorId: String? = null
    ) : EpubLinkTarget
    data class InternalChapter(val chapterIndex: Int, val anchorId: String?) : EpubLinkTarget
    data class ExternalUrl(val url: String) : EpubLinkTarget
}

data class EpubBookIndex(
    val totalWords: Int,
    val totalChars: Int,
    val chapterWordCounts: IntArray,
    val chapterCharCounts: IntArray,
    val searchChapters: List<SearchableChapter> = emptyList(),
    val illustrations: List<EpubIllustration>,
    val chapterTitles: List<String> = searchChapters.map { it.chapterTitle }
)

data class EpubChapterMeta(
    val index: Int,
    val href: String,
    val title: String,
    val detectedChapterNumber: Int?,
    val isStoryChapter: Boolean
)

data class QuickEpubInfo(
    val coverPath: String?,
    val wordCount: Int?,
    val chapterCount: Int?
)

object NativeEpubParser {

    private val memoryCacheLock = Any()
    private val memoryCache = object : LinkedHashMap<String, ParsedEpubBook>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ParsedEpubBook>?): Boolean {
            return size > 2
        }
    }

    private val FRONT_BACK_MATTER_KEYWORDS = listOf(
        "cover", "title page", "titlepage", "copyright", "table of contents",
        "contents", "toc", "illustrations", "color illustrations", "frontispiece",
        "afterword", "postscript", "colophon", "acknowledg", "about the author",
        "newsletter", "also by", "dedication", "publisher", "credits", "glossary"
    )

    private val EXPLICIT_CHAPTER_NUM_REGEX = Regex(
        """(?i)(?:^|\b)(?:chapter|ch\.?|episode|ep\.?|act|part)\s*(\d{1,5})\b"""
    )
    private val LEADING_NUMBER_REGEX = Regex("""^\s*(\d{1,5})\s*[:.\-–—]""")
    private val FONT_FACE_BLOCK_REGEX = Regex("""@font-face\s*\{([^}]*)\}""", RegexOption.IGNORE_CASE)
    private val CSS_FONT_FAMILY_REGEX = Regex("""font-family\s*:\s*['"]?([^;'"]+)['"]?""", RegexOption.IGNORE_CASE)
    private val CSS_SRC_URL_REGEX = Regex("""url\(\s*['"]?([^)'"]+)['"]?\s*\)""", RegexOption.IGNORE_CASE)
    private val CSS_STYLE_ITALIC_REGEX = Regex("""font-style\s*:\s*italic""", RegexOption.IGNORE_CASE)
    private val CSS_WEIGHT_BOLD_REGEX = Regex("""font-weight\s*:\s*(?:bold|[6-9]00)""", RegexOption.IGNORE_CASE)
    private val WORD_SPLIT_REGEX = Regex("""\s+""")

    fun clearMemoryCache() {
        synchronized(memoryCacheLock) { memoryCache.clear() }
    }

    suspend fun parseEpub(context: Context, uriString: String): ParsedEpubBook = withContext(Dispatchers.IO) {
        synchronized(memoryCacheLock) {
            memoryCache[uriString]?.let { cached ->
                if (File(cached.cacheDirPath).exists()) return@withContext cached
            }
        }

        val uri = resolveReadableUri(context, uriString)
        val cacheKey = sha256(uriString).take(20)
        val cacheRoot = File(context.cacheDir, "omnitrack_epub_cache/$cacheKey").apply { mkdirs() }
        val localEpubFile = File(cacheRoot, "book.epub")
        val fontsDir = File(cacheRoot, "fonts").apply { mkdirs() }
        val imagesDir = File(cacheRoot, "images").apply { mkdirs() }

        val sourceSize = queryFileSize(context, uri)
        if (!localEpubFile.exists() || (sourceSize > 0L && localEpubFile.length() != sourceSize)) {
            openReadableStream(context, uriString, uri)?.use { input ->
                FileOutputStream(localEpubFile).use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            } ?: throw IllegalStateException("Cannot open EPUB file")
        }

        val readiumSource = ReadiumEpubEngine.open(context, localEpubFile)
        val parsed = if (readiumSource != null) {
            readiumSource.use { src ->
                runCatching {
                    parseFromContainerSource(
                        uriString = uriString,
                        source = src,
                        cacheRoot = cacheRoot,
                        fontsDir = fontsDir,
                        imagesDir = imagesDir
                    )
                }.getOrNull()
            }
        } else {
            null
        } ?: ZipFile(localEpubFile).use { zip ->
            parseOpenedZip(
                uriString = uriString,
                zip = zip,
                cacheRoot = cacheRoot,
                fontsDir = fontsDir,
                imagesDir = imagesDir
            )
        }

        synchronized(memoryCacheLock) {
            memoryCache[uriString] = parsed
        }
        parsed
    }

    data class FastOpfMeta(
        val title: String? = null,
        val author: String? = null,
        val coverPath: String? = null
    )

    private fun extractCleanOpfTitle(opfDoc: org.jsoup.nodes.Document): String? {
        val raw = opfDoc.allElements.firstOrNull { el ->
            el.tagName().substringAfter(':').equals("title", ignoreCase = true) &&
                el.parent()?.tagName()?.substringAfter(':')?.equals("metadata", ignoreCase = true) == true
        }?.text()
            ?.replace(Regex("""\s+"""), " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val lower = raw.lowercase()
        if (lower in setOf("unknown", "untitled", "book", "title", "none", "n/a")) return null
        return raw
    }

    private fun extractCleanOpfAuthor(opfDoc: org.jsoup.nodes.Document): String? {
        val raw = opfDoc.allElements.firstOrNull { el ->
            el.tagName().substringAfter(':').equals("creator", ignoreCase = true) &&
                el.parent()?.tagName()?.substringAfter(':')?.equals("metadata", ignoreCase = true) == true
        }?.text()
            ?.replace(Regex("""\s+"""), " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val lower = raw.lowercase()
        if (lower in setOf("unknown", "unknown author", "author", "none", "n/a")) return null
        return raw
    }

    private fun resolveXhtmlCoverImageHref(html: String, htmlPath: String): String? {
        val doc = runCatching { Jsoup.parse(html) }.getOrNull() ?: return null
        val baseDir = parentDir(htmlPath)
        val imgSrc = doc.selectFirst("img[src]")?.attr("src")?.trim()?.takeIf { it.isNotBlank() && !it.startsWith("data:", true) }
        if (imgSrc != null) {
            return resolveZipPath(baseDir, Uri.decode(imgSrc.substringBefore('#').substringBefore('?')))
        }
        val svgImg = doc.selectFirst("image, svg\\:image")
        val svgHref = svgImg?.let { el ->
            el.attr("xlink:href").ifBlank { el.attr("href") }.trim()
        }?.takeIf { it.isNotBlank() && !it.startsWith("data:", true) }
        if (svgHref != null) {
            return resolveZipPath(baseDir, Uri.decode(svgHref.substringBefore('#').substringBefore('?')))
        }
        return null
    }

    /**
     * Reads OPF `<dc:title>` / `<title>`, `<dc:creator>` / `<creator>`, AND extracts cover image
     * in a single fast zip open (~5ms via seekable FD).
     */
    private fun readApacheZipEntryText(
        zip: org.apache.commons.compress.archivers.zip.ZipFile,
        entriesSnapshot: List<org.apache.commons.compress.archivers.zip.ZipArchiveEntry>,
        path: String
    ): String? {
        val entry = zip.getEntry(path)
            ?: entriesSnapshot.firstOrNull { it.name.equals(path, ignoreCase = true) }
            ?: return null
        return runCatching {
            zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull()
    }

    private fun extractMetaFromApacheZip(
        zip: org.apache.commons.compress.archivers.zip.ZipFile,
        existingCover: String?,
        coverDir: File,
        cacheKey: String
    ): FastOpfMeta {
        val entriesSnapshot = zip.entries.toList()
        val containerXml = readApacheZipEntryText(zip, entriesSnapshot, "META-INF/container.xml")
        val opfPath = containerXml?.let {
            Jsoup.parse(it, "", Parser.xmlParser())
                .selectFirst("rootfile[full-path]")?.attr("full-path")?.trim()?.trimStart('/')
                ?.takeIf { p -> p.isNotBlank() }
        } ?: entriesSnapshot.firstOrNull { !it.isDirectory && it.name.lowercase().endsWith(".opf") }?.name
        var title: String? = null
        var author: String? = null
        var targetCoverEntry: String? = null
        if (opfPath != null) {
            val opfDir = parentDir(opfPath)
            val opfXml = readApacheZipEntryText(zip, entriesSnapshot, opfPath)
            if (opfXml != null) {
                val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())
                title = extractCleanOpfTitle(opfDoc)
                author = extractCleanOpfAuthor(opfDoc)
                if (existingCover == null) {
                    val manifestById = HashMap<String, Pair<String, String>>()
                    opfDoc.allElements.forEach { el ->
                        if (el.tagName().substringAfter(':').equals("item", ignoreCase = true) &&
                            el.parent()?.tagName()?.substringAfter(':')?.equals("manifest", ignoreCase = true) == true
                        ) {
                            val id = el.attr("id")
                            val href = resolveZipPath(opfDir, Uri.decode(el.attr("href")))
                            val mediaType = el.attr("media-type").lowercase()
                            if (id.isNotBlank() && href.isNotBlank()) manifestById[id] = href to mediaType
                        }
                    }
                    targetCoverEntry = findCoverHref(opfDoc, opfDir, manifestById)
                    val targetLower = targetCoverEntry?.lowercase().orEmpty()
                    if (targetCoverEntry != null && (targetLower.endsWith(".xhtml") || targetLower.endsWith(".html") || targetLower.endsWith(".htm"))) {
                        val coverHtml = readApacheZipEntryText(zip, entriesSnapshot, targetCoverEntry)
                        if (coverHtml != null) {
                            targetCoverEntry = resolveXhtmlCoverImageHref(coverHtml, targetCoverEntry) ?: targetCoverEntry
                        }
                    }
                }
            }
        }
        var coverPath = existingCover
        if (coverPath == null) {
            val candidates = ArrayList<String>(16)
            if (targetCoverEntry != null) candidates.add(targetCoverEntry)
            val otherImages = ArrayList<Pair<String, Long>>()
            for (e in entriesSnapshot) {
                if (e.isDirectory) continue
                val lower = e.name.lowercase()
                if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp")) {
                    if (lower.substringAfterLast('/').contains("cover")) {
                        if (e.name !in candidates) candidates.add(e.name)
                    } else {
                        otherImages.add(e.name to e.size)
                    }
                }
            }
            candidates.addAll(otherImages.sortedByDescending { it.second }.take(12).map { it.first })
            for (cand in candidates) {
                val entry = zip.getEntry(cand)
                    ?: entriesSnapshot.firstOrNull { it.name.equals(cand, ignoreCase = true) }
                    ?: continue
                if (entry.size > 12L * 1024L * 1024L) continue
                val ext = cand.substringAfterLast('.', "jpg").lowercase()
                    .takeIf { it in setOf("jpg", "jpeg", "png", "webp") } ?: "jpg"
                val outFile = File(coverDir, "$cacheKey.$ext")
                val copied = runCatching {
                    zip.getInputStream(entry).use { inp ->
                        FileOutputStream(outFile).use { out -> inp.copyTo(out, 32 * 1024) }
                    }
                    true
                }.getOrDefault(false)
                if (!copied || !outFile.exists() || outFile.length() < 512L) {
                    outFile.delete()
                    continue
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(outFile.absolutePath, bounds)
                if ((bounds.outWidth >= 120 && bounds.outHeight >= 120) ||
                    (cand == targetCoverEntry && bounds.outWidth > 0 && bounds.outHeight > 0)
                ) {
                    val savedPath = downscaleCoverIfNeeded(outFile, coverDir, cacheKey, bounds.outWidth, bounds.outHeight)
                    coverPath = savedPath
                    break
                }
                outFile.delete()
            }
        }
        return FastOpfMeta(title = title, author = author, coverPath = coverPath)
    }

    private fun downscaleCoverIfNeeded(
        srcFile: File,
        coverDir: File,
        cacheKey: String,
        srcW: Int,
        srcH: Int
    ): String {
        val maxEdge = maxOf(srcW, srcH)
        if (srcW <= 720 && srcH <= 1080 && srcFile.length() <= 260_000L) {
            return srcFile.absolutePath
        }
        return runCatching {
            var inSample = 1
            while (maxEdge / (inSample * 2) >= 800) {
                inSample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = inSample }
            val decoded = BitmapFactory.decodeFile(srcFile.absolutePath, opts) ?: return@runCatching srcFile.absolutePath
            val dw = decoded.width
            val dh = decoded.height
            val scale = 800f / maxOf(dw, dh).toFloat()
            val finalBmp = if (scale < 1f) {
                val tw = (dw * scale).toInt().coerceAtLeast(1)
                val th = (dh * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, tw, th, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else decoded
            val jpgFile = File(coverDir, "$cacheKey.jpg")
            val tmpFile = File(coverDir, "$cacheKey.jpg.tmp")
            FileOutputStream(tmpFile).use { out ->
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
            }
            finalBmp.recycle()
            if (tmpFile.exists() && tmpFile.length() > 512L) {
                if (srcFile.absolutePath != jpgFile.absolutePath) srcFile.delete()
                if (jpgFile.exists()) jpgFile.delete()
                tmpFile.renameTo(jpgFile)
                jpgFile.absolutePath
            } else {
                tmpFile.delete()
                srcFile.absolutePath
            }
        }.getOrElse { srcFile.absolutePath }
    }

    private val durableNoCoverEntries = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val sentinelPersistScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )

    fun hydrateNoCoverSentinels(entries: Set<String>) {
        durableNoCoverEntries.clear()
        if (entries.isNotEmpty()) durableNoCoverEntries.addAll(entries)
    }

    fun hasConfirmedNoCoverSentinel(
        context: Context,
        uriString: String,
        expectedFingerprint: String? = null
    ): Boolean {
        val cacheKey = sha256(uriString).take(20)
        val fp = expectedFingerprint?.trim().orEmpty()
        if (fp.isNotEmpty()) {
            if ("$cacheKey:$fp" in durableNoCoverEntries || "$cacheKey:" in durableNoCoverEntries) {
                return true
            }
        } else if (durableNoCoverEntries.any { it.startsWith("$cacheKey:") }) {
            return true
        }
        val coverDir = File(context.filesDir, "covers/epub")
        val sentinel = File(coverDir, "$cacheKey.nocover")
        if (!sentinel.exists()) return false
        if (fp.isEmpty()) return true
        val saved = runCatching { sentinel.readText().trim() }.getOrDefault("")
        // Empty sentinel written by older builds counts as checked until file changes
        return saved.isEmpty() || saved == fp
    }

    fun markNoCoverSentinel(context: Context, uriString: String, fingerprint: String = "") {
        val cacheKey = sha256(uriString).take(20)
        val fp = fingerprint.trim()
        val entry = "$cacheKey:$fp"
        durableNoCoverEntries.add(entry)
        val coverDir = File(context.filesDir, "covers/epub").apply { mkdirs() }
        val sentinel = File(coverDir, "$cacheKey.nocover")
        runCatching {
            if (fp.isNotEmpty()) sentinel.writeText(fp)
            else sentinel.createNewFile()
        }
        val pm = (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.preferenceManager
        if (pm != null) {
            sentinelPersistScope.launch {
                runCatching { pm.addNoCoverEpubSentinel(entry) }
            }
        }
    }

    suspend fun extractOpfMetaAndCoverFast(
        context: Context,
        uriString: String
    ): FastOpfMeta = withContext(Dispatchers.IO) {
        val resolvedUri = resolveReadableUri(context, uriString)
        val cacheKey = sha256(uriString).take(20)
        val coverDir = File(context.filesDir, "covers/epub").apply { mkdirs() }
        val existingCover = listOf("jpg", "jpeg", "png", "webp").firstNotNullOfOrNull { ext ->
            File(coverDir, "$cacheKey.$ext").takeIf { it.exists() && it.length() > 512L }?.absolutePath
        }
        val noCoverSentinel = File(coverDir, "$cacheKey.nocover")
        if (existingCover == null && noCoverSentinel.exists()) {
            return@withContext FastOpfMeta(coverPath = null)
        }

        val fast = runCatching {
            when {
                uriString.startsWith("/") && File(uriString).exists() ->
                    org.apache.commons.compress.archivers.zip.ZipFile.Builder()
                        .setFile(File(uriString)).get().use { extractMetaFromApacheZip(it, existingCover, coverDir, cacheKey) }
                resolvedUri.scheme == "file" && !resolvedUri.path.isNullOrBlank() && File(resolvedUri.path!!).exists() ->
                    org.apache.commons.compress.archivers.zip.ZipFile.Builder()
                        .setFile(File(resolvedUri.path!!)).get().use { extractMetaFromApacheZip(it, existingCover, coverDir, cacheKey) }
                else ->
                    context.contentResolver.openFileDescriptor(resolvedUri, "r")?.use { pfd ->
                        FileInputStream(pfd.fileDescriptor).use { fis ->
                            org.apache.commons.compress.archivers.zip.ZipFile.Builder()
                                .setSeekableByteChannel(fis.channel).get().use { extractMetaFromApacheZip(it, existingCover, coverDir, cacheKey) }
                        }
                    }
            }
        }.getOrNull()

        if (fast != null) {
            if (fast.coverPath == null && existingCover == null) {
                runCatching { noCoverSentinel.createNewFile() }
            } else if (fast.coverPath != null && noCoverSentinel.exists()) {
                runCatching { noCoverSentinel.delete() }
            }
            return@withContext fast
        }
        val fallbackCover = existingCover ?: extractCoverOnlyFast(context, uriString)
        if (fallbackCover == null && existingCover == null) {
            // Persist sentinel so unreadable / coverless EPUBs don't re-open on every cold launch
            runCatching { noCoverSentinel.createNewFile() }
        }
        FastOpfMeta(coverPath = fallbackCover)
    }

    suspend fun extractCoverOnlyFast(
        context: Context,
        uriString: String
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val cacheKey = sha256(uriString).take(20)
            val coverDir = File(context.filesDir, "covers/epub").apply { mkdirs() }
            listOf("jpg", "jpeg", "png", "webp").forEach { ext ->
                val existing = File(coverDir, "$cacheKey.$ext")
                if (existing.exists() && existing.length() > 512L) {
                    return@runCatching existing.absolutePath
                }
            }

            val resolvedUri = resolveReadableUri(context, uriString)

            // Fast path (~5ms): Open Zip Central Directory directly via ParcelFileDescriptor (no full-file streaming!)
            runCatching {
                extractCoverViaFastZipFd(context, uriString, resolvedUri, coverDir, cacheKey)
            }.getOrNull()?.let { fastPath ->
                return@runCatching fastPath
            }

            // Fallback: streaming ZipInputStream for providers that don't expose seekable FDs
            var containerXml: String? = null
            var opfPathHint: String? = null
            var opfXml: String? = null
            var fallbackCoverName: String? = null
            val imageCandidates = ArrayList<String>(4)

            openReadableStream(context, uriString, resolvedUri)?.use { raw ->
                ZipInputStream(raw.buffered(32 * 1024)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val name = entry.name
                            val lower = name.lowercase()
                            when {
                                lower == "meta-inf/container.xml" -> {
                                    containerXml = readBoundedZipEntryText(zis, 64 * 1024)
                                    val fullPath = Jsoup.parse(containerXml.orEmpty(), "", Parser.xmlParser())
                                        .selectFirst("rootfile[full-path]")?.attr("full-path")?.trim()?.trimStart('/')
                                    if (!fullPath.isNullOrBlank()) opfPathHint = fullPath
                                }
                                (opfPathHint != null && name.equals(opfPathHint, ignoreCase = true)) ||
                                    (opfXml == null && lower.endsWith(".opf")) -> {
                                    opfPathHint = name
                                    opfXml = readBoundedZipEntryText(zis, 512 * 1024)
                                }
                                lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp") -> {
                                    if (fallbackCoverName == null && lower.substringAfterLast('/').contains("cover")) {
                                        fallbackCoverName = name
                                    } else if (imageCandidates.size < 3) {
                                        imageCandidates.add(name)
                                    }
                                }
                            }
                        }
                        if (opfXml != null && fallbackCoverName != null) break
                        entry = zis.nextEntry
                    }
                }
            }

            var targetCoverEntry: String? = null
            val parsedOpf = opfXml
            if (parsedOpf != null) {
                val opfDir = parentDir(opfPathHint.orEmpty())
                val opfDoc = Jsoup.parse(parsedOpf, "", Parser.xmlParser())
                val manifestById = HashMap<String, Pair<String, String>>()
                opfDoc.select("manifest > item").forEach { el ->
                    val id = el.attr("id")
                    val href = resolveZipPath(opfDir, Uri.decode(el.attr("href")))
                    val mediaType = el.attr("media-type").lowercase()
                    if (id.isNotBlank() && href.isNotBlank()) {
                        manifestById[id] = href to mediaType
                    }
                }
                targetCoverEntry = findCoverHref(opfDoc, opfDir, manifestById)
            }
            val desiredEntry = targetCoverEntry ?: fallbackCoverName ?: imageCandidates.firstOrNull()
                ?: return@runCatching null

            // Pass 2: stream ONLY the single cover image out of the zip (max 6 MB)
            openReadableStream(context, uriString, resolvedUri)?.use { raw ->
                ZipInputStream(raw.buffered(32 * 1024)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && entry.name.equals(desiredEntry, ignoreCase = true)) {
                            val ext = desiredEntry.substringAfterLast('.', "jpg").lowercase()
                                .takeIf { it in setOf("jpg", "jpeg", "png", "webp") } ?: "jpg"
                            val outFile = File(coverDir, "$cacheKey.$ext")
                            val maxBytes = 6L * 1024L * 1024L
                            var written = 0L
                            val buf = ByteArray(16 * 1024)
                            FileOutputStream(outFile).use { out ->
                                while (true) {
                                    val n = zis.read(buf)
                                    if (n <= 0) break
                                    written += n
                                    if (written > maxBytes) break
                                    out.write(buf, 0, n)
                                }
                            }
                            if (written in 512L..maxBytes) {
                                return@runCatching outFile.absolutePath
                            } else {
                                outFile.delete()
                                return@runCatching null
                            }
                        }
                        entry = zis.nextEntry
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun extractCoverViaFastZipFd(
        context: Context,
        uriString: String,
        resolvedUri: Uri,
        coverDir: File,
        cacheKey: String
    ): String? {
        fun readApacheEntryText(zip: org.apache.commons.compress.archivers.zip.ZipFile, path: String): String? {
            val entry = zip.getEntry(path)
                ?: zip.entries.asSequence().firstOrNull { it.name.equals(path, ignoreCase = true) }
                ?: return null
            return runCatching {
                zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull()
        }

        fun extractFromApacheZip(zip: org.apache.commons.compress.archivers.zip.ZipFile): String? {
            val containerXml = readApacheEntryText(zip, "META-INF/container.xml")
            var opfPath: String? = containerXml?.let {
                Jsoup.parse(it, "", Parser.xmlParser())
                    .selectFirst("rootfile[full-path]")?.attr("full-path")?.trim()?.trimStart('/')
                    ?.takeIf { p -> p.isNotBlank() }
            }
            val entriesSnapshot = zip.entries.toList()
            if (opfPath == null) {
                opfPath = entriesSnapshot.firstOrNull { !it.isDirectory && it.name.lowercase().endsWith(".opf") }?.name
            }

            var targetCoverEntry: String? = null
            if (opfPath != null) {
                val opfDir = parentDir(opfPath)
                val opfXml = readApacheEntryText(zip, opfPath)
                if (opfXml != null) {
                    val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())
                    val manifestById = HashMap<String, Pair<String, String>>()
                    opfDoc.allElements.forEach { el ->
                        if (el.tagName().substringAfter(':').equals("item", ignoreCase = true) &&
                            el.parent()?.tagName()?.substringAfter(':')?.equals("manifest", ignoreCase = true) == true
                        ) {
                            val id = el.attr("id")
                            val href = resolveZipPath(opfDir, Uri.decode(el.attr("href")))
                            val mediaType = el.attr("media-type").lowercase()
                            if (id.isNotBlank() && href.isNotBlank()) {
                                manifestById[id] = href to mediaType
                            }
                        }
                    }
                    targetCoverEntry = findCoverHref(opfDoc, opfDir, manifestById)
                    val targetLower = targetCoverEntry?.lowercase().orEmpty()
                    if (targetCoverEntry != null && (targetLower.endsWith(".xhtml") || targetLower.endsWith(".html") || targetLower.endsWith(".htm"))) {
                        val coverHtml = readApacheEntryText(zip, targetCoverEntry)
                        if (coverHtml != null) {
                            targetCoverEntry = resolveXhtmlCoverImageHref(coverHtml, targetCoverEntry) ?: targetCoverEntry
                        }
                    }
                }
            }

            val candidates = ArrayList<String>(16)
            if (targetCoverEntry != null) candidates.add(targetCoverEntry)
            val otherImages = ArrayList<Pair<String, Long>>()
            for (e in entriesSnapshot) {
                if (e.isDirectory) continue
                val lower = e.name.lowercase()
                if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp")) {
                    if (lower.substringAfterLast('/').contains("cover")) {
                        if (e.name !in candidates) candidates.add(e.name)
                    } else {
                        otherImages.add(e.name to e.size)
                    }
                }
            }
            candidates.addAll(otherImages.sortedByDescending { it.second }.take(12).map { it.first })

            for (cand in candidates) {
                val entry = zip.getEntry(cand)
                    ?: entriesSnapshot.firstOrNull { it.name.equals(cand, ignoreCase = true) }
                    ?: continue
                if (entry.size > 12L * 1024L * 1024L) continue
                val ext = cand.substringAfterLast('.', "jpg").lowercase()
                    .takeIf { it in setOf("jpg", "jpeg", "png", "webp") } ?: "jpg"
                val outFile = File(coverDir, "$cacheKey.$ext")
                val copied = runCatching {
                    zip.getInputStream(entry).use { inp ->
                        FileOutputStream(outFile).use { out -> inp.copyTo(out, 32 * 1024) }
                    }
                    true
                }.getOrDefault(false)
                if (!copied || !outFile.exists() || outFile.length() < 512L) {
                    outFile.delete()
                    continue
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(outFile.absolutePath, bounds)
                if (bounds.outWidth >= 120 && bounds.outHeight >= 120) {
                    return outFile.absolutePath
                }
                if (cand == targetCoverEntry && bounds.outWidth > 0 && bounds.outHeight > 0) {
                    return outFile.absolutePath
                }
                outFile.delete()
            }
            return null
        }

        if (uriString.startsWith("/")) {
            val f = File(uriString)
            if (f.exists()) {
                return runCatching {
                    org.apache.commons.compress.archivers.zip.ZipFile.Builder()
                        .setFile(f)
                        .get()
                        .use { extractFromApacheZip(it) }
                }.getOrNull()
            }
        }
        if (resolvedUri.scheme == "file") {
            val p = resolvedUri.path
            if (!p.isNullOrBlank()) {
                val f = File(p)
                if (f.exists()) {
                    return runCatching {
                        org.apache.commons.compress.archivers.zip.ZipFile.Builder()
                            .setFile(f)
                            .get()
                            .use { extractFromApacheZip(it) }
                    }.getOrNull()
                }
            }
        }
        return runCatching {
            context.contentResolver.openFileDescriptor(resolvedUri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    org.apache.commons.compress.archivers.zip.ZipFile.Builder()
                        .setSeekableByteChannel(fis.channel)
                        .get()
                        .use { extractFromApacheZip(it) }
                }
            }
        }.getOrNull()
    }

    private fun readBoundedZipEntryText(zis: ZipInputStream, maxBytes: Int): String {
        val baos = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0
        while (total < maxBytes) {
            val n = zis.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (n <= 0) break
            baos.write(buf, 0, n)
            total += n
        }
        return baos.toString(Charsets.UTF_8.name())
    }

    suspend fun extractQuickCoverAndWordCount(
        context: Context,
        uriString: String
    ): QuickEpubInfo = withContext(Dispatchers.IO) {
        runCatching {
            val uri = resolveReadableUri(context, uriString)
            val cacheKey = sha256(uriString).take(20)
            val cacheRoot = File(context.cacheDir, "omnitrack_epub_cache/$cacheKey").apply { mkdirs() }
            val localEpubFile = File(cacheRoot, "book.epub")
            val sourceSize = queryFileSize(context, uri)
            if (!localEpubFile.exists() || (sourceSize > 0L && localEpubFile.length() != sourceSize)) {
                openReadableStream(context, uriString, uri)?.use { input ->
                    FileOutputStream(localEpubFile).use { out -> input.copyTo(out, 64 * 1024) }
                }
            }
            if (!localEpubFile.exists()) return@runCatching QuickEpubInfo(null, null, null)

            ZipFile(localEpubFile).use { zip ->
                val opfPath = findOpfPath(zip) ?: return@use QuickEpubInfo(null, null, null)
                val opfDir = parentDir(opfPath)
                val opfXml = readZipText(zip, opfPath) ?: return@use QuickEpubInfo(null, null, null)
                val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())

                val manifestById = HashMap<String, Pair<String, String>>()
                opfDoc.select("manifest > item").forEach { el ->
                    val id = el.attr("id")
                    val href = resolveZipPath(opfDir, Uri.decode(el.attr("href")))
                    val mediaType = el.attr("media-type").lowercase()
                    if (id.isNotBlank() && href.isNotBlank()) {
                        manifestById[id] = href to mediaType
                    }
                }

                // Cover extraction
                val coverHref = findCoverHref(opfDoc, opfDir, manifestById)
                var coverPath: String? = null
                if (coverHref != null) {
                    val coverEntry = zip.getEntry(coverHref)
                    if (coverEntry != null) {
                        val ext = coverHref.substringAfterLast('.', "jpg").lowercase().take(5)
                        val coverOut = File(cacheRoot, "cover.$ext")
                        if (!coverOut.exists()) {
                            zip.getInputStream(coverEntry).use { inp ->
                                FileOutputStream(coverOut).use { out -> inp.copyTo(out) }
                            }
                        }
                        coverPath = coverOut.absolutePath
                    }
                }

                // Fast word count & spine chapter count
                var words = 0
                var spineCount = 0
                opfDoc.select("spine > itemref").forEach { ref ->
                    val idref = ref.attr("idref")
                    val href = manifestById[idref]?.first ?: return@forEach
                    val html = readZipText(zip, href) ?: return@forEach
                    spineCount++
                    val text = Jsoup.parse(html).body()?.text().orEmpty()
                    words += countWords(text)
                }

                QuickEpubInfo(
                    coverPath = coverPath,
                    wordCount = words.takeIf { it > 0 },
                    chapterCount = spineCount.takeIf { it > 0 }
                )
            }
        }.getOrDefault(QuickEpubInfo(null, null, null))
    }

    private suspend fun parseFromContainerSource(
        uriString: String,
        source: EpubContainerSource,
        cacheRoot: File,
        fontsDir: File,
        imagesDir: File
    ): ParsedEpubBook {
        val extractedFontByPath = HashMap<String, String>()
        val embeddedFonts = ArrayList<EpubEmbeddedFont>()

        // 1. Extract embedded fonts via Readium (includes automatic IDPF & Adobe font de-obfuscation + WOFF1 conversion)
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
                        val sfnt = runCatching { decompressWoff1ToSfnt(rawBytes) }.getOrNull()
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

        // 2. Parse @font-face rules and class->font-family maps from all Readium CSS resources
        val mappedFontPaths = HashSet<String>()
        val cssClassFontMap = HashMap<String, String>()
        val classRuleRegex = Regex("""\.([a-zA-Z0-9_-]+)\s*\{([^}]*)\}""")
        for (cssHref in source.cssHrefs) {
            val cssText = source.readText(cssHref) ?: continue
            val cssDir = parentDir(cssHref)
            FONT_FACE_BLOCK_REGEX.findAll(cssText).forEach { match ->
                val block = match.groupValues[1]
                val family = CSS_FONT_FAMILY_REGEX.find(block)?.groupValues?.get(1)?.trim()?.trim('"', '\'') ?: return@forEach
                val isItalic = CSS_STYLE_ITALIC_REGEX.containsMatchIn(block)
                val isBold = CSS_WEIGHT_BOLD_REGEX.containsMatchIn(block)
                CSS_SRC_URL_REGEX.findAll(block).forEach { urlMatch ->
                    val rawUrl = Uri.decode(urlMatch.groupValues[1].trim().substringBefore('?').substringBefore('#'))
                    val resolved = resolveZipPath(cssDir, rawUrl).lowercase()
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
            classRuleRegex.findAll(cssText).forEach { m ->
                val cls = m.groupValues[1]
                val body = m.groupValues[2]
                val ff = CSS_FONT_FAMILY_REGEX.find(body)?.groupValues?.get(1)?.split(',')?.firstOrNull()?.trim()?.trim('"', '\'')
                if (!ff.isNullOrBlank()) {
                    cssClassFontMap[cls] = ff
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

        // 3. Walk Readium readingOrder in exact spine sequence
        val allBlocks = ArrayList<EpubBlock>(2048)
        val chapters = ArrayList<EpubChapter>()
        val illustrations = ArrayList<EpubIllustration>()
        val extractedImageCache = HashMap<String, String>()
        var cumulativeWords = 0

        suspend fun extractSourceImage(resolvedHref: String, seqNum: Int): String? {
            val key = resolvedHref.lowercase()
            extractedImageCache[key]?.let { return it }
            val bytes = source.readBytes(resolvedHref) ?: return null
            if (bytes.size < 256) return null
            val ext = resolvedHref.substringAfterLast('.', "jpg").lowercase().take(5)
            val outFile = File(imagesDir, "illus_${seqNum.toString().padStart(4, '0')}.$ext")
            runCatching { FileOutputStream(outFile).use { it.write(bytes) } }.onFailure { return null }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(outFile.absolutePath, bounds)
            if (bounds.outWidth in 1..47 && bounds.outHeight in 1..47) {
                outFile.delete()
                return null
            }
            extractedImageCache[key] = outFile.absolutePath
            return outFile.absolutePath
        }

        source.readingOrderHrefs.forEachIndexed { spineIdx, chapterHref ->
            val html = source.readText(chapterHref) ?: return@forEachIndexed
            val chapterDir = parentDir(chapterHref)
            val doc = Jsoup.parse(html)
            val body = doc.body() ?: return@forEachIndexed

            val headingCandidate = body.selectFirst("h1, h2, h3")?.text()?.trim()?.takeIf { it.isNotBlank() && it.length <= 120 }
            val decodedHref = runCatching { Uri.decode(chapterHref) }.getOrDefault(chapterHref)
            val tocTitle = source.tocTitleByHref[chapterHref.lowercase()]
                ?: source.tocTitleByHref[decodedHref.lowercase()]
            val chapterTitle = tocTitle
                ?: headingCandidate
                ?: doc.title().trim().takeIf { it.isNotBlank() && !it.equals("unknown", true) }
                ?: "Section ${spineIdx + 1}"

            val startBlockIdx = allBlocks.size
            val chapterIndex = chapters.size
            var chapterWords = 0

            // Pre-extract chapter images cleanly in suspend context before recursive DOM walk
            val pendingChapterImages = LinkedHashMap<String, String>()
            body.select("img").forEach { img ->
                val src = img.attr("src")
                if (src.isNotBlank() && !src.startsWith("data:", true)) {
                    val resolved = resolveZipPath(chapterDir, Uri.decode(src.substringBefore('#')))
                    if (resolved.lowercase() !in pendingChapterImages) {
                        val path = extractSourceImage(resolved, illustrations.size + pendingChapterImages.size + 1)
                        if (path != null) pendingChapterImages[resolved.lowercase()] = path
                    }
                }
            }
            body.select("svg image").forEach { img ->
                val src = img.attr("xlink:href").ifBlank { img.attr("href") }
                if (src.isNotBlank() && !src.startsWith("data:", true)) {
                    val resolved = resolveZipPath(chapterDir, Uri.decode(src.substringBefore('#')))
                    if (resolved.lowercase() !in pendingChapterImages) {
                        val path = extractSourceImage(resolved, illustrations.size + pendingChapterImages.size + 1)
                        if (path != null) pendingChapterImages[resolved.lowercase()] = path
                    }
                }
            }

            fun registerIllustration(rawSrc: String, altCaption: String) {
                if (rawSrc.isBlank() || rawSrc.startsWith("data:", true)) return
                val resolved = resolveZipPath(chapterDir, Uri.decode(rawSrc.substringBefore('#')))
                val imageFilePath = pendingChapterImages[resolved.lowercase()]
                    ?: extractedImageCache[resolved.lowercase()]
                    ?: return
                val illusIdx = illustrations.size
                val blockIdxInBook = allBlocks.size
                val fileName = resolved.substringAfterLast('/')
                illustrations.add(
                    EpubIllustration(
                        index = illusIdx,
                        chapterIndex = chapterIndex,
                        chapterTitle = chapterTitle,
                        blockIndexInBook = blockIdxInBook,
                        filePath = imageFilePath,
                        fileName = fileName,
                        caption = altCaption.trim()
                    )
                )
                allBlocks.add(
                    EpubBlock.Illustration(
                        chapterIndex = chapterIndex,
                        illustrationIndex = illusIdx,
                        filePath = imageFilePath,
                        caption = altCaption.trim()
                    )
                )
            }

            fun extractNodeBlocks(container: Element) {
                for (child in container.children()) {
                    val tag = child.tagName().lowercase()
                    when (tag) {
                        "h1", "h2", "h3", "h4" -> {
                            val txt = child.text().trim()
                            if (txt.isNotBlank()) {
                                val level = tag.substring(1).toIntOrNull() ?: 2
                                val ff = resolveElementFontFamily(child, cssClassFontMap)
                                allBlocks.add(EpubBlock.Heading(chapterIndex, level, txt, ff))
                                chapterWords += countWords(txt)
                            }
                            child.select("img").forEach { img -> registerIllustration(img.attr("src"), img.attr("alt")) }
                        }
                        "hr" -> allBlocks.add(EpubBlock.Divider(chapterIndex))
                        "img" -> registerIllustration(child.attr("src"), child.attr("alt"))
                        "svg" -> child.select("image").forEach { img ->
                            registerIllustration(img.attr("xlink:href").ifBlank { img.attr("href") }, "")
                        }
                        "figure" -> {
                            val cap = child.selectFirst("figcaption")?.text().orEmpty()
                            child.select("img").forEach { img -> registerIllustration(img.attr("src"), cap.ifBlank { img.attr("alt") }) }
                            child.select("svg image").forEach { img ->
                                registerIllustration(img.attr("xlink:href").ifBlank { img.attr("href") }, cap)
                            }
                        }
                        "p", "blockquote", "li", "pre", "dt", "dd" -> {
                            val imgs = child.select("img")
                            val svgImgs = child.select("svg image")
                            val (text, spans) = extractFormattedText(child, cssClassFontMap, defaultMonospace = tag == "pre")
                            val trimmed = text.trim()
                            if (trimmed.isNotBlank()) {
                                val leadingTrim = text.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                                val adjustedSpans = spans.mapNotNull { sp ->
                                    val ns = (sp.start - leadingTrim).coerceIn(0, trimmed.length)
                                    val ne = (sp.end - leadingTrim).coerceIn(ns, trimmed.length)
                                    if (ne > ns) sp.copy(start = ns, end = ne) else null
                                }
                                val styleAttr = child.attr("style").lowercase()
                                val clsLower = child.className().lowercase()
                                val centered = "text-align:center" in styleAttr || "text-align: center" in styleAttr ||
                                    "center" in clsLower || "title" in clsLower
                                val blockFf = resolveElementFontFamily(child, cssClassFontMap)
                                allBlocks.add(
                                    EpubBlock.Paragraph(
                                        chapterIndex = chapterIndex,
                                        text = trimmed,
                                        spans = adjustedSpans,
                                        isCentered = centered,
                                        fontFamily = blockFf
                                    )
                                )
                                chapterWords += countWords(trimmed)
                            }
                            imgs.forEach { img -> registerIllustration(img.attr("src"), img.attr("alt")) }
                            svgImgs.forEach { img -> registerIllustration(img.attr("xlink:href").ifBlank { img.attr("href") }, "") }
                        }
                        "div", "section", "article", "main", "header", "footer", "aside", "ul", "ol", "dl", "table", "tbody", "tr", "td", "th" -> {
                            val hasBlockChildren = child.children().any {
                                it.tagName().lowercase() in setOf(
                                    "p", "div", "section", "article", "h1", "h2", "h3", "h4",
                                    "blockquote", "ul", "ol", "dl", "dt", "dd", "li", "figure", "hr", "img", "svg", "pre", "table", "tr"
                                )
                            }
                            if (hasBlockChildren) {
                                extractNodeBlocks(child)
                            } else {
                                val (text, spans) = extractFormattedText(child, cssClassFontMap)
                                val trimmed = text.trim()
                                if (trimmed.isNotBlank()) {
                                    val leadingTrim = text.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                                    val adjustedSpans = spans.mapNotNull { sp ->
                                        val ns = (sp.start - leadingTrim).coerceIn(0, trimmed.length)
                                        val ne = (sp.end - leadingTrim).coerceIn(ns, trimmed.length)
                                        if (ne > ns) sp.copy(start = ns, end = ne) else null
                                    }
                                    val blockFf = resolveElementFontFamily(child, cssClassFontMap)
                                    allBlocks.add(
                                        EpubBlock.Paragraph(
                                            chapterIndex = chapterIndex,
                                            text = trimmed,
                                            spans = adjustedSpans,
                                            fontFamily = blockFf
                                        )
                                    )
                                    chapterWords += countWords(trimmed)
                                }
                            }
                        }
                        else -> {
                            if (child.children().isNotEmpty()) extractNodeBlocks(child)
                        }
                    }
                }
            }

            extractNodeBlocks(body)

            if (allBlocks.size == startBlockIdx) {
                val rawBodyText = body.text().trim()
                if (rawBodyText.isNotBlank()) {
                    allBlocks.add(EpubBlock.Paragraph(chapterIndex, rawBodyText))
                    chapterWords += countWords(rawBodyText)
                }
            }

            if (allBlocks.size > startBlockIdx) {
                val isStory = isStoryChapterTitle(chapterTitle, chapterWords, spineIdx)
                val detectedNum = detectChapterNumber(chapterTitle)
                chapters.add(
                    EpubChapter(
                        index = chapterIndex,
                        title = chapterTitle,
                        detectedChapterNumber = detectedNum,
                        isStoryChapter = isStory,
                        startBlockIndex = startBlockIdx,
                        blockCount = allBlocks.size - startBlockIdx,
                        wordCount = chapterWords,
                        cumulativeWordsBefore = cumulativeWords
                    )
                )
                cumulativeWords += chapterWords
            }
        }

        // Prepend cover illustration as #1 if not already included in spine
        val coverHref = source.coverHref
        if (coverHref != null && extractedImageCache[coverHref.lowercase()] == null) {
            val coverFile = extractSourceImage(coverHref, 0)
            if (coverFile != null) {
                val reindexed = ArrayList<EpubIllustration>(illustrations.size + 1)
                reindexed.add(
                    EpubIllustration(
                        index = 0,
                        chapterIndex = 0,
                        chapterTitle = "Cover",
                        blockIndexInBook = 0,
                        filePath = coverFile,
                        fileName = coverHref.substringAfterLast('/'),
                        caption = "Cover"
                    )
                )
                illustrations.forEachIndexed { idx, old ->
                    reindexed.add(old.copy(index = idx + 1))
                }
                for (i in allBlocks.indices) {
                    val b = allBlocks[i]
                    if (b is EpubBlock.Illustration) {
                        allBlocks[i] = b.copy(illustrationIndex = b.illustrationIndex + 1)
                    }
                }
                illustrations.clear()
                illustrations.addAll(reindexed)
            }
        }

        if (allBlocks.isEmpty()) {
            throw IllegalStateException("Readium parsed zero blocks; falling back to zip parser")
        }

        return ParsedEpubBook(
            uri = uriString,
            title = source.title,
            author = source.author,
            totalWords = cumulativeWords,
            chapters = chapters,
            blocks = allBlocks,
            illustrations = illustrations,
            embeddedFonts = embeddedFonts,
            cacheDirPath = cacheRoot.absolutePath
        )
    }

    private fun parseOpenedZip(
        uriString: String,
        zip: ZipFile,
        cacheRoot: File,
        fontsDir: File,
        imagesDir: File
    ): ParsedEpubBook {
        val opfPath = findOpfPath(zip)
            ?: throw IllegalStateException("Invalid EPUB: missing container.xml / OPF")
        val opfDir = parentDir(opfPath)
        val opfXml = readZipText(zip, opfPath)
            ?: throw IllegalStateException("Invalid EPUB: unreadable OPF")
        val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())

        val rawTitle = opfDoc.selectFirst("metadata > title, metadata > dc\\:title")?.text()?.trim()
            ?.takeIf { it.isNotBlank() } ?: "Untitled Book"
        val rawAuthor = opfDoc.selectFirst("metadata > creator, metadata > dc\\:creator")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }

        val manifestById = LinkedHashMap<String, ManifestItem>()
        val manifestByHref = LinkedHashMap<String, ManifestItem>()
        opfDoc.select("manifest > item").forEach { el ->
            val id = el.attr("id")
            val href = resolveZipPath(opfDir, Uri.decode(el.attr("href")))
            val mediaType = el.attr("media-type").lowercase()
            val properties = el.attr("properties").lowercase()
            if (id.isNotBlank() && href.isNotBlank()) {
                val item = ManifestItem(id, href, mediaType, properties)
                manifestById[id] = item
                manifestByHref[href.lowercase()] = item
            }
        }

        // 1. Extract all bundled .ttf / .otf fonts and parse @font-face CSS mappings
        val embeddedFonts = extractEmbeddedFonts(zip, manifestById.values, fontsDir)

        // 2. Parse TOC (EPUB3 nav or NCX)
        val tocTitleByHref = parseTocTitles(zip, opfDoc, opfDir, manifestById)

        // 3. Walk spine in exact reading order
        val allBlocks = ArrayList<EpubBlock>(2048)
        val chapters = ArrayList<EpubChapter>()
        val illustrations = ArrayList<EpubIllustration>()
        val extractedImageCache = HashMap<String, String>()
        var cumulativeWords = 0

        val spineItemRefs = opfDoc.select("spine > itemref")
        val coverHref = findCoverHref(opfDoc, opfDir, manifestById.mapValues { it.value.href to it.value.mediaType })

        // Pre-parse CSS class -> font-family map from bundled CSS files
        val cssClassFontMap = parseCssClassFontMap(zip, manifestById.values)

        spineItemRefs.forEachIndexed { spineIdx, ref ->
            val idref = ref.attr("idref")
            val mItem = manifestById[idref] ?: return@forEachIndexed
            val html = readZipText(zip, mItem.href) ?: return@forEachIndexed
            val chapterDir = parentDir(mItem.href)
            val doc = Jsoup.parse(html)
            val body = doc.body() ?: return@forEachIndexed

            val headingCandidate = body.selectFirst("h1, h2, h3")?.text()?.trim()?.takeIf { it.isNotBlank() && it.length <= 120 }
            val tocTitle = tocTitleByHref[mItem.href.lowercase()]
            val chapterTitle = tocTitle
                ?: headingCandidate
                ?: doc.title().trim().takeIf { it.isNotBlank() && !it.equals("unknown", true) }
                ?: "Section ${spineIdx + 1}"

            val startBlockIdx = allBlocks.size
            val chapterIndex = chapters.size
            var chapterWords = 0

            fun registerIllustration(rawSrc: String, altCaption: String) {
                if (rawSrc.isBlank() || rawSrc.startsWith("data:", true)) return
                val resolved = resolveZipPath(chapterDir, Uri.decode(rawSrc.substringBefore('#')))
                val imageFilePath = extractImageIfValid(zip, resolved, imagesDir, extractedImageCache, illustrations.size + 1)
                    ?: return
                val illusIdx = illustrations.size
                val blockIdxInBook = allBlocks.size
                val fileName = resolved.substringAfterLast('/')
                val illus = EpubIllustration(
                    index = illusIdx,
                    chapterIndex = chapterIndex,
                    chapterTitle = chapterTitle,
                    blockIndexInBook = blockIdxInBook,
                    filePath = imageFilePath,
                    fileName = fileName,
                    caption = altCaption.trim()
                )
                illustrations.add(illus)
                allBlocks.add(
                    EpubBlock.Illustration(
                        chapterIndex = chapterIndex,
                        illustrationIndex = illusIdx,
                        filePath = imageFilePath,
                        caption = altCaption.trim()
                    )
                )
            }

            fun extractNodeBlocks(container: Element) {
                for (child in container.children()) {
                    val tag = child.tagName().lowercase()
                    when (tag) {
                        "h1", "h2", "h3", "h4" -> {
                            val txt = child.text().trim()
                            if (txt.isNotBlank()) {
                                val level = tag.substring(1).toIntOrNull() ?: 2
                                val ff = resolveElementFontFamily(child, cssClassFontMap)
                                allBlocks.add(EpubBlock.Heading(chapterIndex, level, txt, ff))
                                chapterWords += countWords(txt)
                            }
                            child.select("img").forEach { img ->
                                registerIllustration(img.attr("src"), img.attr("alt"))
                            }
                        }
                        "hr" -> {
                            allBlocks.add(EpubBlock.Divider(chapterIndex))
                        }
                        "img" -> {
                            registerIllustration(child.attr("src"), child.attr("alt"))
                        }
                        "svg" -> {
                            child.select("image").forEach { img ->
                                val href = img.attr("xlink:href").ifBlank { img.attr("href") }
                                registerIllustration(href, "")
                            }
                        }
                        "figure" -> {
                            val cap = child.selectFirst("figcaption")?.text().orEmpty()
                            child.select("img").forEach { img ->
                                registerIllustration(img.attr("src"), cap.ifBlank { img.attr("alt") })
                            }
                            child.select("svg image").forEach { img ->
                                val href = img.attr("xlink:href").ifBlank { img.attr("href") }
                                registerIllustration(href, cap)
                            }
                        }
                        "p", "blockquote", "li", "pre", "dt", "dd" -> {
                            // Check for inline images inside paragraphs
                            val imgs = child.select("img")
                            val svgImgs = child.select("svg image")
                            val (text, spans) = extractFormattedText(child, cssClassFontMap, defaultMonospace = tag == "pre")
                            val cleanText = text.trim()
                            if (cleanText.isNotBlank()) {
                                val styleAttr = child.attr("style").lowercase()
                                val centered = styleAttr.contains("text-align:center") || styleAttr.contains("text-align: center")
                                val ff = resolveElementFontFamily(child, cssClassFontMap)
                                allBlocks.add(
                                    EpubBlock.Paragraph(
                                        chapterIndex = chapterIndex,
                                        text = cleanText,
                                        spans = spans,
                                        tightNext = false,
                                        fontFamily = ff,
                                        isCentered = centered
                                    )
                                )
                                chapterWords += countWords(cleanText)
                            }
                            imgs.forEach { img -> registerIllustration(img.attr("src"), img.attr("alt")) }
                            svgImgs.forEach { img ->
                                val href = img.attr("xlink:href").ifBlank { img.attr("href") }
                                registerIllustration(href, "")
                            }
                        }
                        "div", "section", "article", "main", "header", "footer", "ul", "ol", "dl", "table", "tbody", "tr", "td", "body" -> {
                            val hasBlockChildren = child.children().any { c ->
                                c.tagName().lowercase() in setOf(
                                    "p", "div", "section", "article", "h1", "h2", "h3", "h4",
                                    "blockquote", "figure", "ul", "ol", "li", "dl", "dt", "dd", "pre", "hr", "img", "svg", "table"
                                )
                            }
                            if (hasBlockChildren) {
                                extractNodeBlocks(child)
                            } else {
                                val (text, spans) = extractFormattedText(child, cssClassFontMap)
                                val cleanText = text.trim()
                                if (cleanText.isNotBlank()) {
                                    val ff = resolveElementFontFamily(child, cssClassFontMap)
                                    allBlocks.add(
                                        EpubBlock.Paragraph(
                                            chapterIndex = chapterIndex,
                                            text = cleanText,
                                            spans = spans,
                                            fontFamily = ff
                                        )
                                    )
                                    chapterWords += countWords(cleanText)
                                }
                            }
                        }
                        else -> {
                            val (text, spans) = extractFormattedText(child, cssClassFontMap)
                            val cleanText = text.trim()
                            if (cleanText.isNotBlank()) {
                                allBlocks.add(EpubBlock.Paragraph(chapterIndex, cleanText, spans))
                                chapterWords += countWords(cleanText)
                            }
                        }
                    }
                }
            }

            extractNodeBlocks(body)

            // Fallback if body had direct loose text nodes without block tags
            if (allBlocks.size == startBlockIdx) {
                val rawBodyText = body.text().trim()
                if (rawBodyText.isNotBlank()) {
                    allBlocks.add(EpubBlock.Paragraph(chapterIndex, rawBodyText))
                    chapterWords += countWords(rawBodyText)
                }
            }

            if (allBlocks.size > startBlockIdx) {
                val isStory = isStoryChapterTitle(chapterTitle, chapterWords, spineIdx)
                val detectedNum = detectChapterNumber(chapterTitle)
                chapters.add(
                    EpubChapter(
                        index = chapterIndex,
                        title = chapterTitle,
                        detectedChapterNumber = detectedNum,
                        isStoryChapter = isStory,
                        startBlockIndex = startBlockIdx,
                        blockCount = allBlocks.size - startBlockIdx,
                        wordCount = chapterWords,
                        cumulativeWordsBefore = cumulativeWords
                    )
                )
                cumulativeWords += chapterWords
            }
        }

        // If OPF cover image wasn't already inside the spine illustrations, prepend it as #1
        if (coverHref != null && extractedImageCache[coverHref.lowercase()] == null) {
            val coverFile = extractImageIfValid(zip, coverHref, imagesDir, extractedImageCache, 0)
            if (coverFile != null) {
                val reindexed = ArrayList<EpubIllustration>(illustrations.size + 1)
                reindexed.add(
                    EpubIllustration(
                        index = 0,
                        chapterIndex = 0,
                        chapterTitle = "Cover",
                        blockIndexInBook = 0,
                        filePath = coverFile,
                        fileName = coverHref.substringAfterLast('/'),
                        caption = "Cover"
                    )
                )
                illustrations.forEachIndexed { idx, old ->
                    reindexed.add(old.copy(index = idx + 1))
                }
                // Update illustration indices in blocks
                for (i in allBlocks.indices) {
                    val b = allBlocks[i]
                    if (b is EpubBlock.Illustration) {
                        allBlocks[i] = b.copy(illustrationIndex = b.illustrationIndex + 1)
                    }
                }
                illustrations.clear()
                illustrations.addAll(reindexed)
            }
        }

        return ParsedEpubBook(
            uri = uriString,
            title = rawTitle,
            author = rawAuthor,
            totalWords = cumulativeWords,
            chapters = chapters,
            blocks = allBlocks,
            illustrations = illustrations,
            embeddedFonts = embeddedFonts,
            cacheDirPath = cacheRoot.absolutePath
        )
    }

    private data class ManifestItem(
        val id: String,
        val href: String,
        val mediaType: String,
        val properties: String
    )

    private fun extractEmbeddedFonts(
        zip: ZipFile,
        manifestItems: Collection<ManifestItem>,
        fontsDir: File
    ): List<EpubEmbeddedFont> {
        val extractedByZipPath = HashMap<String, String>()
        val results = ArrayList<EpubEmbeddedFont>()

        // Extract all .ttf, .otf, and .woff font files present in the EPUB archive
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (entry.isDirectory) continue
            val lower = entry.name.lowercase()
            if (lower.endsWith(".ttf") || lower.endsWith(".otf")) {
                val safeName = entry.name.substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val outFile = File(fontsDir, safeName)
                if (!outFile.exists()) {
                    runCatching {
                        zip.getInputStream(entry).use { inp ->
                            FileOutputStream(outFile).use { out -> inp.copyTo(out) }
                        }
                    }
                }
                if (outFile.exists() && outFile.length() > 128L) {
                    extractedByZipPath[entry.name.lowercase()] = outFile.absolutePath
                }
            } else if (lower.endsWith(".woff")) {
                val baseSafe = entry.name.substringAfterLast('/').substringBeforeLast('.').replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val outFile = File(fontsDir, "$baseSafe.ttf")
                if (!outFile.exists()) {
                    runCatching {
                        val rawBytes = zip.getInputStream(entry).use { it.readBytes() }
                        val sfnt = decompressWoff1ToSfnt(rawBytes)
                        if (sfnt != null && sfnt.size > 128) {
                            FileOutputStream(outFile).use { it.write(sfnt) }
                        }
                    }
                }
                if (outFile.exists() && outFile.length() > 128L) {
                    extractedByZipPath[entry.name.lowercase()] = outFile.absolutePath
                }
            }
        }

        // Parse @font-face declarations from bundled CSS files
        val mappedPaths = HashSet<String>()
        manifestItems.filter { it.mediaType.contains("css") || it.href.lowercase().endsWith(".css") }.forEach { cssItem ->
            val cssText = readZipText(zip, cssItem.href) ?: return@forEach
            val cssDir = parentDir(cssItem.href)
            FONT_FACE_BLOCK_REGEX.findAll(cssText).forEach { match ->
                val block = match.groupValues[1]
                val family = CSS_FONT_FAMILY_REGEX.find(block)?.groupValues?.get(1)?.trim()?.trim('"', '\'') ?: return@forEach
                val isItalic = CSS_STYLE_ITALIC_REGEX.containsMatchIn(block)
                val isBold = CSS_WEIGHT_BOLD_REGEX.containsMatchIn(block)
                CSS_SRC_URL_REGEX.findAll(block).forEach { urlMatch ->
                    val rawUrl = Uri.decode(urlMatch.groupValues[1].trim().substringBefore('?').substringBefore('#'))
                    val resolved = resolveZipPath(cssDir, rawUrl).lowercase()
                    val filePath = extractedByZipPath[resolved]
                        ?: extractedByZipPath.entries.firstOrNull { it.key.endsWith("/${rawUrl.substringAfterLast('/').lowercase()}") }?.value
                    if (filePath != null) {
                        results.add(EpubEmbeddedFont(family, filePath, isItalic, isBold))
                        mappedPaths.add(filePath)
                    }
                }
            }
        }

        // Include any extracted .ttf/.otf font not explicitly declared in CSS
        extractedByZipPath.forEach { (zipPath, filePath) ->
            if (filePath !in mappedPaths) {
                val baseName = zipPath.substringAfterLast('/').substringBeforeLast('.')
                val lower = baseName.lowercase()
                results.add(
                    EpubEmbeddedFont(
                        familyName = baseName,
                        filePath = filePath,
                        isItalic = "italic" in lower || "oblique" in lower,
                        isBold = "bold" in lower
                    )
                )
            }
        }

        return results
    }

    private fun parseCssClassFontMap(
        zip: ZipFile,
        manifestItems: Collection<ManifestItem>
    ): Map<String, String> {
        val map = HashMap<String, String>()
        val ruleRegex = Regex("""\.([a-zA-Z0-9_-]+)\s*\{([^}]*)\}""")
        manifestItems.filter { it.mediaType.contains("css") || it.href.lowercase().endsWith(".css") }.forEach { cssItem ->
            val cssText = readZipText(zip, cssItem.href) ?: return@forEach
            ruleRegex.findAll(cssText).forEach { m ->
                val cls = m.groupValues[1]
                val body = m.groupValues[2]
                val ff = CSS_FONT_FAMILY_REGEX.find(body)?.groupValues?.get(1)?.split(',')?.firstOrNull()?.trim()?.trim('"', '\'')
                if (!ff.isNullOrBlank()) {
                    map[cls] = ff
                }
            }
        }
        return map
    }

    private fun resolveElementFontFamily(el: Element, cssClassFontMap: Map<String, String>): String? {
        val inline = el.attr("style")
        if (inline.isNotBlank()) {
            CSS_FONT_FAMILY_REGEX.find(inline)?.groupValues?.get(1)?.split(',')?.firstOrNull()?.trim()?.trim('"', '\'')
                ?.takeIf { it.isNotBlank() }?.let { return it }
        }
        for (cls in el.classNames()) {
            cssClassFontMap[cls]?.let { return it }
        }
        return null
    }

    private fun extractFormattedText(
        element: Element,
        cssClassFontMap: Map<String, String>,
        defaultMonospace: Boolean = false
    ): Pair<String, List<EpubTextSpan>> {
        val sb = StringBuilder()
        val spans = ArrayList<EpubTextSpan>()

        fun walk(node: Node, italic: Boolean, bold: Boolean, underline: Boolean, mono: Boolean, ff: String?) {
            when (node) {
                is TextNode -> {
                    val raw = node.wholeText.replace('\r', ' ').replace('\n', ' ')
                    if (raw.isEmpty()) return
                    val normalized = raw.replace(Regex("\\s+"), " ")
                    val start = sb.length
                    sb.append(normalized)
                    val end = sb.length
                    if (end > start && (italic || bold || underline || mono || ff != null)) {
                        spans.add(
                            EpubTextSpan(
                                start = start,
                                end = end,
                                italic = italic,
                                bold = bold,
                                underline = underline,
                                monospace = mono,
                                fontFamily = ff
                            )
                        )
                    }
                }
                is Element -> {
                    val tag = node.tagName().lowercase()
                    if (tag == "br") {
                        sb.append('\n')
                        return
                    }
                    if (tag in setOf("script", "style", "img", "svg", "rt", "rp")) return
                    val style = node.attr("style").lowercase()
                    val nextItalic = italic || tag == "em" || tag == "i" || tag == "cite" || "font-style:italic" in style || "font-style: italic" in style
                    val nextBold = bold || tag == "strong" || tag == "b" || "font-weight:bold" in style || "font-weight: bold" in style
                    val nextUnderline = underline || tag == "u" || "underline" in style
                    val nextMono = mono || tag == "code" || tag == "tt" || tag == "kbd" || tag == "pre"
                    val nextFf = resolveElementFontFamily(node, cssClassFontMap) ?: ff
                    for (child in node.childNodes()) {
                        walk(child, nextItalic, nextBold, nextUnderline, nextMono, nextFf)
                    }
                }
            }
        }

        walk(element, false, false, false, defaultMonospace, null)
        return sb.toString() to spans
    }

    private fun extractImageIfValid(
        zip: ZipFile,
        zipPath: String,
        imagesDir: File,
        cache: MutableMap<String, String>,
        seqNum: Int
    ): String? {
        val key = zipPath.lowercase()
        cache[key]?.let { return it }
        val entry = zip.getEntry(zipPath)
            ?: zip.entries().asSequence().firstOrNull { it.name.equals(zipPath, ignoreCase = true) }
            ?: return null
        val ext = zipPath.substringAfterLast('.', "jpg").lowercase().take(5)
        val outFile = File(imagesDir, "illus_${seqNum.toString().padStart(4, '0')}.$ext")
        runCatching {
            zip.getInputStream(entry).use { inp ->
                FileOutputStream(outFile).use { out -> inp.copyTo(out) }
            }
        }.onFailure { return null }
        if (!outFile.exists() || outFile.length() < 256L) {
            outFile.delete()
            return null
        }
        // Skip tiny 1x1 tracking pixels or tiny decorative icons (< 48px both sides)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(outFile.absolutePath, bounds)
        if (bounds.outWidth in 1..47 && bounds.outHeight in 1..47) {
            outFile.delete()
            return null
        }
        cache[key] = outFile.absolutePath
        return outFile.absolutePath
    }

    private fun parseTocTitles(
        zip: ZipFile,
        opfDoc: org.jsoup.nodes.Document,
        opfDir: String,
        manifestById: Map<String, ManifestItem>
    ): Map<String, String> {
        val map = HashMap<String, String>()
        // EPUB3 nav
        val navItem = manifestById.values.firstOrNull { "nav" in it.properties }
        if (navItem != null) {
            val navHtml = readZipText(zip, navItem.href)
            if (navHtml != null) {
                val navDir = parentDir(navItem.href)
                val navDoc = Jsoup.parse(navHtml)
                navDoc.select("nav a[href]").forEach { a ->
                    val href = resolveZipPath(navDir, Uri.decode(a.attr("href").substringBefore('#')))
                    val label = a.text().trim()
                    if (href.isNotBlank() && label.isNotBlank()) {
                        map.putIfAbsent(href.lowercase(), label)
                    }
                }
            }
        }
        // EPUB2 NCX fallback
        val ncxItem = manifestById.values.firstOrNull {
            it.mediaType.contains("dtbncx") || it.href.lowercase().endsWith(".ncx")
        }
        if (ncxItem != null) {
            val ncxXml = readZipText(zip, ncxItem.href)
            if (ncxXml != null) {
                val ncxDir = parentDir(ncxItem.href)
                val ncxDoc = Jsoup.parse(ncxXml, "", Parser.xmlParser())
                ncxDoc.select("navPoint").forEach { pt ->
                    val label = pt.selectFirst("navLabel > text")?.text()?.trim().orEmpty()
                    val src = pt.selectFirst("content")?.attr("src")?.substringBefore('#').orEmpty()
                    val href = resolveZipPath(ncxDir, Uri.decode(src))
                    if (href.isNotBlank() && label.isNotBlank()) {
                        map.putIfAbsent(href.lowercase(), label)
                    }
                }
            }
        }
        return map
    }

    internal fun findCoverHref(
        opfDoc: org.jsoup.nodes.Document,
        opfDir: String,
        manifestById: Map<String, Pair<String, String>>
    ): String? {
        opfDoc.allElements.firstOrNull { el ->
            el.tagName().substringAfter(':').equals("item", ignoreCase = true) &&
                el.parent()?.tagName()?.substringAfter(':')?.equals("manifest", ignoreCase = true) == true &&
                el.attr("properties").split(' ').any { p -> p.equals("cover-image", ignoreCase = true) }
        }?.attr("href")?.takeIf { it.isNotBlank() }?.let {
            return resolveZipPath(opfDir, Uri.decode(it))
        }
        val metaCoverId = opfDoc.allElements.firstOrNull { el ->
            el.tagName().substringAfter(':').equals("meta", ignoreCase = true) &&
                el.parent()?.tagName()?.substringAfter(':')?.equals("metadata", ignoreCase = true) == true &&
                el.attr("name").equals("cover", ignoreCase = true)
        }?.attr("content")?.trim()
        if (!metaCoverId.isNullOrBlank()) {
            manifestById[metaCoverId]?.first?.let { return it }
        }
        return manifestById.values.firstOrNull { (href, mime) ->
            mime.startsWith("image/") && href.substringAfterLast('/').lowercase().contains("cover")
        }?.first
    }

    private val OPF_ITEMREF_COUNT_REGEX = Regex("""<itemref\b""", RegexOption.IGNORE_CASE)

    /**
     * Counts `<itemref>` entries in the OPF spine (namespace-tolerant for merged EPUBs
     * whose `<itemref xmlns="" .../>` elements strict XML parsers may drop).
     */
    fun countOpfSpineItemsFromXml(opfXml: String): Int {
        if (opfXml.isBlank()) return 0
        return OPF_ITEMREF_COUNT_REGEX.findAll(opfXml).count()
    }

    internal fun countOpfSpineItems(zip: ZipFile): Int {
        val opfPath = findOpfPath(zip) ?: return 0
        val opfXml = readZipText(zip, opfPath) ?: return 0
        return countOpfSpineItemsFromXml(opfXml)
    }

    /**
     * Recursively counts every node inside a hierarchical [EpubTocNode] tree.
     */
    fun countTocNodes(nodes: List<EpubTocNode>): Int {
        var total = 0
        for (node in nodes) {
            total += 1 + countTocNodes(node.children)
        }
        return total
    }

    /**
     * Picks the master NCX href from an OPF manifest, preferring `<spine toc="...">` first
     * (critical for merged multi-volume EPUBs that bundle dozens of per-volume `*_toc.ncx` files),
     * then an unprefixed `toc.ncx`, then the first NCX entry.
     */
    fun resolvePreferredNcxHref(
        spineTocId: String?,
        manifestById: Map<String, Pair<String, String>>
    ): String? {
        val trimmedTocId = spineTocId?.trim().orEmpty()
        if (trimmedTocId.isNotBlank()) {
            manifestById[trimmedTocId]?.first?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val ncxCandidates = manifestById.values
            .filter { (href, mime) ->
                mime.contains("dtbncx", ignoreCase = true) || href.lowercase().endsWith(".ncx")
            }
            .map { it.first }
        if (ncxCandidates.isEmpty()) return null
        return ncxCandidates.firstOrNull { href ->
            href.substringAfterLast('/').equals("toc.ncx", ignoreCase = true)
        } ?: ncxCandidates.firstOrNull { href ->
            href.substringAfterLast('/').equals("index.ncx", ignoreCase = true)
        } ?: ncxCandidates.first()
    }

    /**
     * Collects all candidate NCX hrefs in priority order (`<spine toc="...">` first, then
     * unprefixed `toc.ncx`, then remaining NCX items).
     */
    fun resolveCandidateNcxHrefs(
        spineTocId: String?,
        manifestById: Map<String, Pair<String, String>>
    ): List<String> {
        val ordered = LinkedHashSet<String>()
        val trimmedTocId = spineTocId?.trim().orEmpty()
        if (trimmedTocId.isNotBlank()) {
            manifestById[trimmedTocId]?.first?.takeIf { it.isNotBlank() }?.let { ordered.add(it) }
        }
        val ncxCandidates = manifestById.values
            .filter { (href, mime) ->
                mime.contains("dtbncx", ignoreCase = true) || href.lowercase().endsWith(".ncx")
            }
            .map { it.first }
        ncxCandidates.firstOrNull { it.substringAfterLast('/').equals("toc.ncx", ignoreCase = true) }?.let { ordered.add(it) }
        ncxCandidates.firstOrNull { it.substringAfterLast('/').equals("index.ncx", ignoreCase = true) }?.let { ordered.add(it) }
        ordered.addAll(ncxCandidates)
        return ordered.toList()
    }

    /**
     * Resolved active reading location inside a hierarchical TOC tree using the exact same
     * key scheme (`"$prefix/$idx:${node.title}"` starting at `"root"`) as `ReaderNavigationScreen`.
     */
    data class ActiveTocPath(
        val activeNodeKey: String?,
        val activeNodeTitle: String?,
        val ancestorKeys: Set<String>
    )

    fun resolveActiveTocPath(tocTree: List<EpubTocNode>, currentChapterIndex: Int): ActiveTocPath {
        if (tocTree.isEmpty()) return ActiveTocPath(null, null, emptySet())

        data class Candidate(
            val key: String,
            val title: String,
            val chapterIndex: Int,
            val depth: Int,
            val ancestors: List<String>,
            val order: Int
        )

        var orderCounter = 0
        var bestExact: Candidate? = null
        var bestPreceding: Candidate? = null

        fun walk(nodes: List<EpubTocNode>, prefix: String, ancestors: List<String>) {
            nodes.forEachIndexed { idx, node ->
                val key = "$prefix/$idx:${node.title}"
                val order = orderCounter++
                val cand = Candidate(
                    key = key,
                    title = node.title,
                    chapterIndex = node.chapterIndex,
                    depth = node.depth,
                    ancestors = ancestors,
                    order = order
                )
                if (node.chapterIndex == currentChapterIndex) {
                    val prev = bestExact
                    if (prev == null ||
                        cand.depth > prev.depth ||
                        (cand.depth == prev.depth && cand.order > prev.order)
                    ) {
                        bestExact = cand
                    }
                } else if (node.chapterIndex < currentChapterIndex) {
                    val prev = bestPreceding
                    if (prev == null ||
                        cand.chapterIndex > prev.chapterIndex ||
                        (cand.chapterIndex == prev.chapterIndex && cand.depth > prev.depth) ||
                        (cand.chapterIndex == prev.chapterIndex && cand.depth == prev.depth && cand.order > prev.order)
                    ) {
                        bestPreceding = cand
                    }
                }
                if (node.children.isNotEmpty()) {
                    walk(node.children, key, ancestors + key)
                }
            }
        }

        walk(tocTree, "root", emptyList())
        val winner = bestExact ?: bestPreceding ?: return ActiveTocPath(null, null, emptySet())
        return ActiveTocPath(
            activeNodeKey = winner.key,
            activeNodeTitle = winner.title,
            ancestorKeys = winner.ancestors.toSet()
        )
    }

    internal fun findOpfPath(zip: ZipFile): String? {
        val containerXml = readZipText(zip, "META-INF/container.xml")
        if (containerXml != null) {
            val doc = Jsoup.parse(containerXml, "", Parser.xmlParser())
            val fullPath = doc.selectFirst("rootfile[full-path]")?.attr("full-path")?.trim()
            if (!fullPath.isNullOrBlank()) return fullPath.trimStart('/')
        }
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (!e.isDirectory && e.name.lowercase().endsWith(".opf")) return e.name
        }
        return null
    }

    internal const val MAX_ZIP_TEXT_BYTES = 16 * 1024 * 1024

    internal fun readZipText(zip: ZipFile, path: String): String? {
        val entry = zip.getEntry(path)
            ?: zip.entries().asSequence().firstOrNull { it.name.equals(path, ignoreCase = true) }
            ?: return null
        if (entry.size > MAX_ZIP_TEXT_BYTES.toLong()) return null
        return runCatching {
            zip.getInputStream(entry).use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_ZIP_TEXT_BYTES) return null
                    out.write(buf, 0, n)
                }
                out.toString(Charsets.UTF_8.name())
            }
        }.getOrNull()
    }

    internal fun parentDir(path: String): String {
        val clean = path.trimStart('/')
        val idx = clean.lastIndexOf('/')
        return if (idx >= 0) clean.substring(0, idx) else ""
    }

    internal fun resolveZipPath(baseDir: String, relative: String): String {
        val combined = if (baseDir.isBlank() || relative.startsWith("/")) {
            relative.trimStart('/')
        } else {
            "$baseDir/$relative"
        }
        val parts = ArrayDeque<String>()
        combined.split('/').forEach { seg ->
            when (seg) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(seg)
            }
        }
        return parts.joinToString("/")
    }

    internal fun isStoryChapterTitle(title: String, wordCount: Int, spineIdx: Int): Boolean {
        val lower = title.lowercase().trim()
        if (FRONT_BACK_MATTER_KEYWORDS.any { lower == it || lower.startsWith("$it ") || lower.contains(it) }) {
            return false
        }
        if (spineIdx <= 2 && wordCount < 60) return false
        return wordCount >= 30 || detectChapterNumber(title) != null
    }

    internal fun detectChapterNumber(title: String): Int? {
        EXPLICIT_CHAPTER_NUM_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        LEADING_NUMBER_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        return null
    }

    internal fun countWords(text: String): Int {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0
        return WORD_SPLIT_REGEX.split(trimmed).count { it.isNotBlank() }
    }

    internal fun resolveReadableUri(context: Context, uriString: String): Uri {
        val raw = Uri.parse(uriString)
        if (uriString.startsWith("/")) return Uri.fromFile(File(uriString))
        if (raw.scheme == "file") return raw
        val canReadDirect = runCatching {
            context.contentResolver.openInputStream(raw)?.use { true } ?: false
        }.getOrDefault(false)
        if (canReadDirect) return raw

        val docId = extractDocumentIdSafe(raw, uriString) ?: return raw
        val persisted = runCatching { context.contentResolver.persistedUriPermissions }.getOrDefault(emptyList())
        for (perm in persisted) {
            if (!perm.isReadPermission) continue
            val treeUri = perm.uri
            if (!DocumentsContract.isTreeUri(treeUri)) continue
            val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: continue
            val matches = docId == treeDocId ||
                docId.startsWith("$treeDocId/") ||
                docId.startsWith("$treeDocId:")
            if (!matches) continue
            val candidate = runCatching {
                DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            }.getOrNull() ?: continue
            val readable = runCatching {
                context.contentResolver.openInputStream(candidate)?.use { true } ?: false
            }.getOrDefault(false)
            if (readable) return candidate
        }
        return raw
    }

    internal fun openReadableStream(context: Context, uriString: String, resolvedUri: Uri): InputStream? {
        if (uriString.startsWith("/")) {
            val f = File(uriString)
            if (f.exists()) return FileInputStream(f)
        }
        if (resolvedUri.scheme == "file") {
            val p = resolvedUri.path
            if (!p.isNullOrBlank()) {
                val f = File(p)
                if (f.exists()) return FileInputStream(f)
            }
        }
        return context.contentResolver.openInputStream(resolvedUri)
    }

    private fun extractDocumentIdSafe(uri: Uri, uriString: String): String? {
        runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        val marker = "/document/"
        val idx = uriString.indexOf(marker)
        if (idx >= 0) {
            val tail = uriString.substring(idx + marker.length).substringBefore('?')
            val decoded = runCatching { Uri.decode(tail) }.getOrDefault(tail)
            if (decoded.isNotBlank()) return decoded
        }
        return null
    }

    internal fun queryFileSize(context: Context, uri: Uri): Long {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).takeIf(File::exists)?.length() } ?: -1L
        }
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else -1L
            } ?: -1L
        }.getOrDefault(-1L)
    }

    internal fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Unpacks standard WOFF 1.0 font data into an Android-native SFNT (TTF/OTF) byte array.
     */
    internal fun decompressWoff1ToSfnt(woff: ByteArray): ByteArray? {
        if (woff.size < 44) return null
        val header = ByteBuffer.wrap(woff).order(ByteOrder.BIG_ENDIAN)
        val signature = header.int
        if (signature != 0x774F4646) return null // "wOFF"
        val flavor = header.int
        header.int // length
        val numTables = header.short.toInt() and 0xFFFF
        header.short // reserved
        val totalSfntSize = header.int
        if (numTables <= 0 || totalSfntSize <= 12 || totalSfntSize > 32 * 1024 * 1024) return null
        if (44 + numTables * 20 > woff.size) return null

        val out = ByteBuffer.allocate(totalSfntSize).order(ByteOrder.BIG_ENDIAN)
        var entrySelector = 0
        var searchRange = 1
        while (searchRange * 2 <= numTables) {
            searchRange *= 2
            entrySelector++
        }
        searchRange *= 16
        val rangeShift = numTables * 16 - searchRange

        out.putInt(flavor)
        out.putShort(numTables.toShort())
        out.putShort(searchRange.toShort())
        out.putShort(entrySelector.toShort())
        out.putShort(rangeShift.toShort())

        var tableDataOffset = 12 + numTables * 16
        val dirBuf = ByteBuffer.wrap(woff, 44, numTables * 20).order(ByteOrder.BIG_ENDIAN)
        for (i in 0 until numTables) {
            val tag = dirBuf.int
            val offset = dirBuf.int
            val compLength = dirBuf.int
            val origLength = dirBuf.int
            val origChecksum = dirBuf.int
            if (offset < 0 || compLength < 0 || origLength < 0 || offset + compLength > woff.size) return null
            if (tableDataOffset + origLength > totalSfntSize) return null

            out.putInt(12 + i * 16, tag)
            out.putInt(12 + i * 16 + 4, origChecksum)
            out.putInt(12 + i * 16 + 8, tableDataOffset)
            out.putInt(12 + i * 16 + 12, origLength)

            val tableBytes = if (compLength < origLength) {
                val inflater = Inflater()
                try {
                    inflater.setInput(woff, offset, compLength)
                    val inflated = ByteArray(origLength)
                    val count = inflater.inflate(inflated)
                    if (count != origLength) return null
                    inflated
                } finally {
                    inflater.end()
                }
            } else {
                woff.copyOfRange(offset, offset + origLength)
            }

            System.arraycopy(tableBytes, 0, out.array(), tableDataOffset, origLength)
            tableDataOffset = (tableDataOffset + origLength + 3) and 3.inv()
        }
        return out.array()
    }
}
