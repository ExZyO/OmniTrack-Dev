package com.omnitrack.app.data.localbooks

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext


internal fun LocalEpubScanner.parseEpubFromUriImpl(
    context: Context,
    uri: Uri,
    fileName: String,
    coverDir: File,
    fileSizeBytes: Long = 0L
): LocalEpubScanner.ParsedEpubMeta {
    val fallback = parseFilenameHeuristics(fileName)
    var opfTitle: String? = null
    var opfAuthor: String? = null
    var opfSynopsis: String? = null
    var opfSeries: String? = null
    var opfSeriesIndex: Int? = null
    var coverPath: String? = null
    var parsedChapterCount: Int? = null

    runCatching {
        // Fast O(1) path: open via ParcelFileDescriptor + ZipFile (reads central directory only — instant even on 1GB+ EPUBs!)
        var opfPath: String? = null
        var opfXml: String? = null
        var ncxXml: String? = null
        var navXhtml: String? = null
        var usedRandomAccessZip = false
        var coverBytesFromZipFile: ByteArray? = null

        val zipFileAttempt = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                val fdFile = File("/proc/self/fd/${pfd.fd}")
                if (!fdFile.exists()) return@runCatching false
                ZipFile(fdFile).use { zf ->
                    usedRandomAccessZip = true
                    val containerEntry = zf.getEntry("META-INF/container.xml")
                        ?: zf.entries().asSequence().firstOrNull { it.name.equals("META-INF/container.xml", ignoreCase = true) }
                    if (containerEntry != null) {
                        val containerXml = zf.getInputStream(containerEntry).use { readZipEntryText(it, maxBytes = 64 * 1024) }
                        opfPath = Regex("""full-path\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                            .find(containerXml)?.groupValues?.getOrNull(1)
                    }
                    val allEntries = zf.entries().asSequence().toList()
                    val opfEntry = (opfPath?.let { p -> zf.getEntry(p) ?: allEntries.firstOrNull { it.name.equals(p, ignoreCase = true) } })
                        ?: allEntries.firstOrNull { it.name.endsWith(".opf", ignoreCase = true) }
                    if (opfEntry != null) {
                        opfPath = opfEntry.name
                        opfXml = zf.getInputStream(opfEntry).use { readZipEntryText(it, maxBytes = 256 * 1024) }
                    }
                    val ncxEntry = allEntries.firstOrNull { it.name.endsWith(".ncx", ignoreCase = true) }
                    if (ncxEntry != null) {
                        ncxXml = zf.getInputStream(ncxEntry).use { readZipEntryText(it, maxBytes = 512 * 1024) }
                    }
                    if (ncxXml == null) {
                        val navEntry = allEntries.firstOrNull {
                            val l = it.name.lowercase()
                            l.endsWith("nav.xhtml") || l.endsWith("toc.xhtml")
                        }
                        if (navEntry != null) {
                            navXhtml = zf.getInputStream(navEntry).use { readZipEntryText(it, maxBytes = 512 * 1024) }
                        }
                    }
                    // Extract cover directly from the same ZipFile handle in O(1)
                    val coverZipEntry = findBestCoverZipEntry(zf, allEntries, opfXml, opfPath)
                    if (coverZipEntry != null && !coverZipEntry.isDirectory) {
                        coverBytesFromZipFile = zf.getInputStream(coverZipEntry).use { readZipEntryBytes(it, maxBytes = 10 * 1024 * 1024) }
                    }
                    true
                }
            } ?: false
        }.getOrDefault(false)

        // Sequential ZipInputStream fallback ONLY when random-access ZipFile failed AND file is <= 64 MB
        if (!zipFileAttempt && !usedRandomAccessZip && (fileSizeBytes <= 0L || fileSizeBytes <= LocalEpubScanner.STREAM_FALLBACK_MAX_BYTES)) {
            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(raw.buffered()).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        val lower = name.lowercase()
                        if (name.equals("META-INF/container.xml", ignoreCase = true)) {
                            val containerXml = readZipEntryText(zis, maxBytes = 64 * 1024)
                            opfPath = Regex("""full-path\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                                .find(containerXml)?.groupValues?.getOrNull(1)
                        } else if (lower.endsWith(".opf") && (opfPath == null || name.equals(opfPath, ignoreCase = true))) {
                            opfPath = name
                            opfXml = readZipEntryText(zis, maxBytes = 256 * 1024)
                        } else if (ncxXml == null && lower.endsWith(".ncx")) {
                            ncxXml = readZipEntryText(zis, maxBytes = 512 * 1024)
                        } else if (navXhtml == null && (lower.endsWith("nav.xhtml") || lower.endsWith("toc.xhtml"))) {
                            navXhtml = readZipEntryText(zis, maxBytes = 512 * 1024)
                        }
                        if (opfXml != null && (ncxXml != null || navXhtml != null)) break
                        entry = zis.nextEntry
                    }
                }
            }

            if (opfXml == null && opfPath != null) {
                context.contentResolver.openInputStream(uri)?.use { raw ->
                    ZipInputStream(raw.buffered()).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            if (entry.name.equals(opfPath, ignoreCase = true)) {
                                opfXml = readZipEntryText(zis, maxBytes = 256 * 1024)
                                break
                            }
                            entry = zis.nextEntry
                        }
                    }
                }
            }
        }

        val xml = opfXml
        var coverHref: String? = null
        if (!xml.isNullOrBlank()) {
            opfTitle = extractXmlTag(xml, "dc:title")
                ?: extractXmlTag(xml, "title")
            opfAuthor = extractXmlTag(xml, "dc:creator")
                ?: extractXmlTag(xml, "creator")
            opfSynopsis = extractXmlTag(xml, "dc:description")
                ?: extractXmlTag(xml, "description")
            opfSeries = Regex("""name\s*=\s*["']calibre:series["'][^>]*content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(xml)?.groupValues?.getOrNull(1)
                ?: Regex("""property\s*=\s*["']belongs-to-collection["'][^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
                    .find(xml)?.groupValues?.getOrNull(1)?.trim()
            opfSeriesIndex = Regex("""name\s*=\s*["']calibre:series_index["'][^>]*content\s*=\s*["'](\d+)""", RegexOption.IGNORE_CASE)
                .find(xml)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: Regex("""property\s*=\s*["']group-position["'][^>]*>\s*(\d+)""", RegexOption.IGNORE_CASE)
                    .find(xml)?.groupValues?.getOrNull(1)?.toIntOrNull()

            // Locate cover image href from OPF manifest
            val coverMetaId = Regex("""name\s*=\s*["']cover["'][^>]*content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(xml)?.groupValues?.getOrNull(1)
                ?: Regex("""content\s*=\s*["']([^"']+)["'][^>]*name\s*=\s*["']cover["']""", RegexOption.IGNORE_CASE)
                    .find(xml)?.groupValues?.getOrNull(1)

            val itemTagRegex = Regex("""<item\b[^>]*>""", RegexOption.IGNORE_CASE)
            val items = itemTagRegex.findAll(xml).map { it.value }.toList()
            val coverItemTag = items.firstOrNull { tag ->
                tag.contains("cover-image", ignoreCase = true) ||
                    (coverMetaId != null && Regex("""id\s*=\s*["']${Regex.escape(coverMetaId)}["']""", RegexOption.IGNORE_CASE).containsMatchIn(tag))
            } ?: items.firstOrNull { tag ->
                tag.contains("image/", ignoreCase = true) && tag.contains("cover", ignoreCase = true)
            }
            coverHref = coverItemTag?.let { tag ->
                Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.getOrNull(1)
            }

            // Compute accurate internal chapter count from TOC (NCX / EPUB3 nav) or OPF <spine>
            val boilerplateRegex = Regex(
                """(?i)^\s*(cover|title\s*page|copyright|table\s*of\s*contents|contents|toc|illustrations?|gallery|credits?|colophon|acknowledgements?|about\s+the\s+author|newsletter|dedication|also\s+by|legal|information|info)\s*$"""
            )
            val ncxLabels = ncxXml?.let { ncx ->
                Regex("""<navLabel[^>]*>\s*<text[^>]*>(.*?)</text>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .findAll(ncx)
                    .map { it.groupValues[1].replace(Regex("<[^>]+>"), "").trim() }
                    .filter { it.isNotBlank() && !boilerplateRegex.matches(it) }
                    .toList()
            }.orEmpty()
            val navLabels = if (ncxLabels.isEmpty()) {
                navXhtml?.let { nav ->
                    val tocBlock = Regex("""<nav\b[^>]*toc[^>]*>(.*?)</nav>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                        .find(nav)?.groupValues?.getOrNull(1) ?: nav
                    Regex("""<a\b[^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                        .findAll(tocBlock)
                        .map { it.groupValues[1].replace(Regex("<[^>]+>"), "").trim() }
                        .filter { it.isNotBlank() && !boilerplateRegex.matches(it) }
                        .toList()
                }.orEmpty()
            } else emptyList()
            val spineCount = Regex("""<itemref\b[^>]*>""", RegexOption.IGNORE_CASE)
                .findAll(xml)
                .count { match ->
                    val tag = match.value
                    !tag.contains("linear=\"no\"", ignoreCase = true) &&
                        !Regex("""idref\s*=\s*["'](?:cover|title|toc|nav|copyright|colophon|insert)""", RegexOption.IGNORE_CASE).containsMatchIn(tag)
                }
            parsedChapterCount = when {
                ncxLabels.isNotEmpty() -> ncxLabels.size
                navLabels.isNotEmpty() -> navLabels.size
                spineCount > 0 -> spineCount
                else -> null
            }
        }

        // Pass 2: save cover from ZipFile bytes if available, else stream fallback only for <= 64 MB files
        if (coverBytesFromZipFile != null && coverBytesFromZipFile!!.isNotEmpty()) {
            coverPath = saveScaledCover(coverBytesFromZipFile!!, uri.toString(), coverDir)
        } else if (!usedRandomAccessZip && (fileSizeBytes <= 0L || fileSizeBytes <= LocalEpubScanner.STREAM_FALLBACK_MAX_BYTES)) {
            val opfDir = opfPath?.substringBeforeLast('/', "")?.takeIf { it.isNotBlank() }
            val resolvedCoverEntry = coverHref?.let { href ->
                val clean = Uri.decode(href).removePrefix("./")
                if (opfDir != null && !clean.startsWith(opfDir)) "$opfDir/$clean" else clean
            }
            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(raw.buffered()).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val n = entry.name
                        val isMatch = when {
                            resolvedCoverEntry != null -> n.equals(resolvedCoverEntry, ignoreCase = true) ||
                                n.endsWith("/" + resolvedCoverEntry.substringAfterLast('/'), ignoreCase = true)
                            else -> (n.contains("cover", ignoreCase = true) &&
                                (n.endsWith(".jpg", true) || n.endsWith(".jpeg", true) || n.endsWith(".png", true) || n.endsWith(".webp", true)))
                        }
                        if (isMatch && !entry.isDirectory) {
                            val bytes = readZipEntryBytes(zis, maxBytes = 6 * 1024 * 1024)
                            if (bytes.isNotEmpty()) {
                                coverPath = saveScaledCover(bytes, uri.toString(), coverDir)
                            }
                            break
                        }
                        entry = zis.nextEntry
                    }
                }
            }
        }
    }

    val rawTitle = opfTitle?.takeIf { it.isNotBlank() } ?: fallback.displayTitle
    val tokenFromTitle = extractVolumeToken(rawTitle) ?: extractVolumeToken(fileName)
    val inferredVol = opfSeriesIndex ?: tokenFromTitle?.volumeNumber ?: fallback.volumeNumber
    val inferredLabel = tokenFromTitle?.label
        ?: opfSeriesIndex?.let { "Vol. $it" }
        ?: fallback.volumeLabel
    val inferredSortKey = tokenFromTitle?.sortKey
        ?: opfSeriesIndex?.toFloat()
        ?: fallback.volumeSortKey
    val baseSeries = opfSeries?.takeIf { it.isNotBlank() }
        ?: stripVolumeSuffix(rawTitle).ifBlank { fallback.seriesTitle }
    // Auto-split multi-year light novel series (e.g. Classroom of the Elite: Year 1 / Year 2 / Year 3)
    val inferredSeries = if (tokenFromTitle?.yearNumber != null &&
        !Regex("""(?i)\byear\s*${tokenFromTitle.yearNumber}\b""").containsMatchIn(baseSeries)
    ) {
        "$baseSeries: Year ${tokenFromTitle.yearNumber}"
    } else {
        baseSeries
    }

    return LocalEpubScanner.ParsedEpubMeta(
        displayTitle = rawTitle,
        seriesTitle = inferredSeries,
        author = opfAuthor?.takeIf { it.isNotBlank() } ?: fallback.author,
        volumeNumber = inferredVol,
        volumeLabel = inferredLabel,
        volumeSortKey = inferredSortKey,
        synopsis = opfSynopsis?.takeIf { it.isNotBlank() },
        coverPath = coverPath,
        chapterCount = parsedChapterCount
    )
}

/**
 * Parses a single manually-picked EPUB file and binds it to [mediaId].
 */
internal suspend fun LocalEpubScanner.parseManualEpubForMediaImpl(
    context: Context,
    uri: Uri,
    mediaId: Long
): LocalEpubFileEntity? = withContext(Dispatchers.IO) {
    var fileName = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "Book.epub"
    var sizeBytes = 0L
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (nIdx >= 0) c.getString(nIdx)?.takeIf { it.isNotBlank() }?.let { fileName = it }
                if (sIdx >= 0) sizeBytes = c.getLong(sIdx)
            }
        }
    }
    val coverDir = File(context.filesDir, "covers/epub").apply { mkdirs() }
    val parsed = parseEpubFromUri(context, uri, fileName, coverDir)
    LocalEpubFileEntity(
        uri = uri.toString(),
        folderId = "manual",
        mediaId = mediaId,
        fileName = fileName,
        displayTitle = parsed.displayTitle,
        seriesTitle = parsed.seriesTitle,
        author = parsed.author,
        volumeNumber = parsed.volumeNumber,
        volumeLabel = parsed.volumeLabel,
        volumeSortKey = parsed.volumeSortKey,
        coverPath = parsed.coverPath,
        lastModifiedMs = System.currentTimeMillis(),
        fileSizeBytes = sizeBytes
    )
}

internal fun LocalEpubScanner.parseFilenameHeuristicsImpl(fileName: String): LocalEpubScanner.ParsedEpubMeta {
    val stem = fileName.substringBeforeLast('.').trim()
    // Handle "Title -- Author -- Year -- Publisher" format (e.g. Anna's Archive / Calibre exports)
    val parts = stem.split("--").map { it.trim() }.filter { it.isNotEmpty() }
    val cleanTitle = (parts.firstOrNull() ?: stem).replace('_', ' ').trim()
    val author = parts.getOrNull(1)?.takeIf { !it.all { ch -> ch.isDigit() } }
    val token = extractVolumeToken(cleanTitle)
    val series = stripVolumeSuffix(cleanTitle).ifBlank { cleanTitle }
    return LocalEpubScanner.ParsedEpubMeta(
        displayTitle = cleanTitle,
        seriesTitle = series,
        author = author,
        volumeNumber = token?.volumeNumber,
        volumeLabel = token?.label,
        volumeSortKey = token?.sortKey,
        synopsis = null,
        coverPath = null
    )
}

internal fun LocalEpubScanner.extractVolumeTokenImpl(text: String): LocalEpubScanner.VolumeToken? {
    // 1. Year + Volume shorthand: Y2V5, Y1V11.5, Y2 Vol. 5
    val yvShort = Regex("""(?i)\bY0*(\d{1,2})\s*V(?:ol\.?)?\s*0*(\d{1,3}(?:\.\d)?)\b""").find(text)
    if (yvShort != null) {
        val year = yvShort.groupValues[1].toIntOrNull() ?: 1
        val volStr = yvShort.groupValues[2]
        val volFloat = volStr.toFloatOrNull() ?: return null
        val sortKey = year * 1000f + volFloat
        val cleanVol = if (volFloat % 1f == 0f) volFloat.toInt().toString() else volStr
        return LocalEpubScanner.VolumeToken(
            volumeNumber = volFloat.toInt(),
            label = "Y$year Vol. $cleanVol",
            sortKey = sortKey,
            yearNumber = year
        )
    }

    // 2. Spelled-out Year + Volume: Year 2 Vol. 5, Year 2 Volume 4.5
    val yvLong = Regex("""(?i)\bYear\s*0*(\d{1,2})\s*[-:,]?\s*(?:Vol(?:ume)?\.?|Book|V)\s*0*(\d{1,3}(?:\.\d)?)\b""").find(text)
    if (yvLong != null) {
        val year = yvLong.groupValues[1].toIntOrNull() ?: 1
        val volStr = yvLong.groupValues[2]
        val volFloat = volStr.toFloatOrNull() ?: return null
        val sortKey = year * 1000f + volFloat
        val cleanVol = if (volFloat % 1f == 0f) volFloat.toInt().toString() else volStr
        return LocalEpubScanner.VolumeToken(
            volumeNumber = volFloat.toInt(),
            label = "Y$year Vol. $cleanVol",
            sortKey = sortKey,
            yearNumber = year
        )
    }

    // 3. Standard Volume / Book / Part / Tome / short V4 / V4.5 / #4 / [04]
    val stdPatterns = listOf(
        Regex("""(?i)\b(?:vol(?:ume)?|book|part|tome)\.?\s*0*(\d{1,3}(?:\.\d)?)\b"""),
        Regex("""(?i)\bV0*(\d{1,3}(?:\.\d)?)\b"""),
        Regex("""#0*(\d{1,3}(?:\.\d)?)\b"""),
        Regex("""\[0*(\d{1,3}(?:\.\d)?)\]""")
    )
    for (p in stdPatterns) {
        val m = p.find(text)
        if (m != null) {
            val volStr = m.groupValues[1]
            val volFloat = volStr.toFloatOrNull()?.takeIf { it > 0f } ?: continue
            val cleanVol = if (volFloat % 1f == 0f) volFloat.toInt().toString() else volStr
            return LocalEpubScanner.VolumeToken(
                volumeNumber = volFloat.toInt(),
                label = "Vol. $cleanVol",
                sortKey = volFloat
            )
        }
    }
    return null
}

internal fun LocalEpubScanner.extractVolumeNumberImpl(text: String): Int? = extractVolumeToken(text)?.volumeNumber

internal fun LocalEpubScanner.stripVolumeSuffixImpl(text: String): String {
    var cleaned = text
    val patterns = listOf(
        Regex("""(?i)\s*[-:–—,]?\s*\bY0*\d{1,2}\s*V(?:ol\.?)?\s*0*\d{1,3}(?:\.\d)?\b.*$"""),
        Regex("""(?i)\s*[-:–—,]?\s*\bYear\s*0*\d{1,2}\s*[-:,]?\s*(?:Vol(?:ume)?\.?|Book|V)\s*0*\d{1,3}(?:\.\d)?\b.*$"""),
        Regex("""(?i)\s*[-:–—,]?\s*\b(?:vol(?:ume)?|book|part|tome)\.?\s*0*\d{1,3}(?:\.\d)?\b.*$"""),
        Regex("""(?i)\s*[-:–—,]?\s*\bV0*\d{1,3}(?:\.\d)?\b.*$"""),
        Regex("""\s*[-:–—,]?\s*#0*\d{1,3}(?:\.\d)?\b.*$"""),
        Regex("""\s*\[0*\d{1,3}(?:\.\d)?\]\s*$""")
    )
    for (p in patterns) {
        cleaned = p.replace(cleaned, "").trim()
    }
    return cleaned.trimEnd('-', ':', '–', '—', ',', ' ')
}

internal fun LocalEpubScanner.normalizeMatchKeyImpl(raw: String): String =
    raw.lowercase()
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
        .trim()

internal fun LocalEpubScanner.extractXmlTagImpl(xml: String, tagName: String): String? {
    val regex = Regex("""<$tagName\b[^>]*>(.*?)</$tagName>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val raw = regex.find(xml)?.groupValues?.getOrNull(1) ?: return null
    return raw.replace(Regex("""<[^>]+>"""), " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .takeIf { it.isNotBlank() }
}

internal fun LocalEpubScanner.readZipEntryTextImpl(zis: java.io.InputStream, maxBytes: Int): String =
    readZipEntryBytes(zis, maxBytes).toString(Charsets.UTF_8)

internal fun LocalEpubScanner.readZipEntryBytesImpl(zis: java.io.InputStream, maxBytes: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (total < maxBytes) {
        val r = zis.read(buf, 0, minOf(buf.size, maxBytes - total))
        if (r <= 0) break
        out.write(buf, 0, r)
        total += r
    }
    return out.toByteArray()
}
