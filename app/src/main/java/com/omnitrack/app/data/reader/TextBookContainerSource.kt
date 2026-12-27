package com.omnitrack.app.data.reader

import java.util.Base64
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlin.text.Charsets

internal enum class TextBookFormat(val extension: String) {
    EPUB("epub"),
    TXT("txt"),
    MD("md"),
    HTML("html"),
    FB2("fb2"),
    RTF("rtf");

    val isEpub: Boolean get() = this == EPUB

    companion object {
        val SUPPORTED_EXTENSIONS: Set<String> = setOf("epub", "txt", "md", "html", "htm", "fb2", "rtf")

        fun fromExtension(ext: String?): TextBookFormat? = when (ext?.trim()?.lowercase()) {
            "epub" -> EPUB
            "txt" -> TXT
            "md", "markdown" -> MD
            "html", "htm", "xhtml" -> HTML
            "fb2" -> FB2
            "rtf" -> RTF
            else -> null
        }

        fun detectFromNameOrUri(displayFileName: String?, uriString: String?): TextBookFormat? {
            val candidates = listOfNotNull(displayFileName, uriString)
            for (raw in candidates) {
                val cleaned = raw.substringBefore('?').substringBefore('#')
                val decoded = runCatching { android.net.Uri.decode(cleaned) }.getOrDefault(cleaned)
                val ext = decoded.substringAfterLast('.', "").lowercase()
                if (ext.length in 2..8 && !ext.contains('/')) {
                    fromExtension(ext)?.let { return it }
                }
            }
            return null
        }

        fun detectFromFile(file: File, displayFileName: String?, uriString: String?): TextBookFormat {
            detectFromNameOrUri(displayFileName, uriString)?.let { return it }
            val head = runCatching {
                file.inputStream().use { inp ->
                    val buf = ByteArray(1024)
                    val n = inp.read(buf)
                    if (n > 0) buf.copyOf(n) else ByteArray(0)
                }
            }.getOrDefault(ByteArray(0))
            return detectFromBytes(head)
        }

        fun detectFromBytes(head: ByteArray): TextBookFormat {
            if (head.size >= 4 && head[0] == 0x50.toByte() && head[1] == 0x4B.toByte() &&
                (head[2] == 0x03.toByte() || head[2] == 0x05.toByte())
            ) {
                return EPUB
            }
            val textHead = String(head, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            val lower = textHead.lowercase()
            return when {
                lower.startsWith("{\\rtf") -> RTF
                "<fictionbook" in lower -> FB2
                lower.startsWith("<!doctype html") || lower.startsWith("<html") || "<body" in lower -> HTML
                else -> TXT
            }
        }
    }
}

/**
 * Lightweight, zero-extra-dependency [EpubContainerSource] adapter for plain text & rich document
 * formats (TXT, Markdown, HTML, FB2, RTF). Produces semantic HTML chapters so every existing
 * OmniTrack reader capability (themes, fonts, hyphenation, continuous scroll, bookmarks,
 * highlights, notes, NEON search, name replacements, and Read Aloud) works identically to EPUB.
 */
internal class TextBookContainerSource private constructor(
    override val title: String,
    override val author: String?,
    override val synopsis: String?,
    override val readingOrderHrefs: List<String>,
    override val tocTitleByHref: Map<String, String>,
    override val tocTree: List<EpubTocNode>,
    override val coverHref: String?,
    private val chapterHtmlByHref: Map<String, String>,
    private val binaryByHref: Map<String, ByteArray>
) : EpubContainerSource {

    override val cssHrefs: List<String> = emptyList()
    override val fontHrefs: List<String> = emptyList()

    override suspend fun readText(href: String): String? =
        chapterHtmlByHref[href] ?: chapterHtmlByHref[href.lowercase()]

    override suspend fun readBytes(href: String): ByteArray? =
        binaryByHref[href] ?: binaryByHref[href.lowercase()]

    override fun close() = Unit

    companion object {
        private const val TARGET_CHUNK_WORDS = 12_000
        private val CHAPTER_HEADING_REGEX = Regex(
            """^(?:chapter|ch\.?|prologue|epilogue|interlude|afterword|preface|introduction|part|book|volume|vol\.?|act|episode|ep\.?)\b.{0,120}$|^第\s*[0-9一二三四五六七八九十百千万零两〇]+\s*[章节回卷部].{0,80}$""",
            RegexOption.IGNORE_CASE
        )

        fun open(
            file: File,
            format: TextBookFormat,
            displayFileName: String
        ): TextBookContainerSource {
            val bytes = file.readBytes()
            val fallbackTitle = displayFileName.substringBeforeLast('.').trim().ifBlank { "Untitled" }
            return parseBytes(bytes, format, fallbackTitle)
        }

        internal fun parseBytes(
            bytes: ByteArray,
            format: TextBookFormat,
            fallbackTitle: String
        ): TextBookContainerSource = when (format) {
            TextBookFormat.TXT -> buildFromPlainText(decodeSmartText(bytes), fallbackTitle)
            TextBookFormat.MD -> buildFromMarkdown(decodeSmartText(bytes), fallbackTitle)
            TextBookFormat.HTML -> buildFromHtml(decodeSmartText(bytes), fallbackTitle)
            TextBookFormat.FB2 -> buildFromFb2(decodeFb2Xml(bytes), fallbackTitle)
            TextBookFormat.RTF -> buildFromRtf(bytes, fallbackTitle)
            TextBookFormat.EPUB -> throw IllegalArgumentException("EPUB must be opened by EPUB engine")
        }

        internal fun decodeSmartText(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
                return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            }
            if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            }
            if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            }
            // Strict UTF-8 validation first; fall back cleanly to Windows-1252 / GB18030 if legacy bytes appear
            try {
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                return decoder.decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: CharacterCodingException) {
                // Fall through to legacy charsets
            }
            val cp1252 = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)
            return String(bytes, cp1252)
        }

        private fun decodeFb2Xml(bytes: ByteArray): String {
            val asciiHead = String(bytes.copyOf(bytes.size.coerceAtMost(256)), Charsets.ISO_8859_1)
            val enc = Regex("""encoding\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(asciiHead)?.groupValues?.getOrNull(1)?.trim()
            if (!enc.isNullOrBlank()) {
                val cs = runCatching { Charset.forName(enc) }.getOrNull()
                if (cs != null) return String(bytes, cs)
            }
            return decodeSmartText(bytes)
        }

        private fun escapeHtml(text: String): String = buildString(text.length + 16) {
            for (ch in text) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    else -> append(ch)
                }
            }
        }

        private fun wrapHtmlDocument(title: String, bodyHtml: String): String =
            "<!DOCTYPE html><html><head><meta charset=\"utf-8\"/><title>${escapeHtml(title)}</title></head><body>$bodyHtml</body></html>"

        private fun paragraphsToHtml(heading: String?, paragraphs: List<String>): String = buildString {
            if (!heading.isNullOrBlank()) {
                append("<h1>").append(escapeHtml(heading)).append("</h1>\n")
            }
            for (p in paragraphs) {
                val trimmed = p.trim()
                if (trimmed.isEmpty()) continue
                if (trimmed == "***" || trimmed == "---" || trimmed == "* * *" || trimmed == "___") {
                    append("<hr/>\n")
                } else {
                    append("<p>").append(escapeHtml(trimmed).replace("\n", "<br/>")).append("</p>\n")
                }
            }
        }

        private fun splitPlainTextSections(rawText: String, fallbackTitle: String): List<Pair<String, List<String>>> {
            val normalized = rawText.replace("\r\n", "\n").replace("\r", "\n")
            val rawParagraphs = normalized.split(Regex("""\n\s*\n+"""))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (rawParagraphs.isEmpty()) {
                return listOf(fallbackTitle to listOf(""))
            }
            // Detect chapter heading lines (either standalone paragraphs or the first line of a paragraph)
            val chapters = ArrayList<Pair<String, MutableList<String>>>()
            var currentTitle: String? = null
            var currentBody = ArrayList<String>()

            fun flushCurrent() {
                if (currentBody.isNotEmpty() || currentTitle != null) {
                    val label = currentTitle ?: if (chapters.isEmpty()) fallbackTitle else "Section ${chapters.size + 1}"
                    chapters.add(label to currentBody)
                    currentTitle = null
                    currentBody = ArrayList()
                }
            }

            for (para in rawParagraphs) {
                val lines = para.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                if (lines.isEmpty()) continue
                val firstLine = lines.first()
                val looksLikeHeading = firstLine.length <= 120 && CHAPTER_HEADING_REGEX.matches(firstLine)
                if (looksLikeHeading) {
                    flushCurrent()
                    currentTitle = firstLine
                    if (lines.size > 1) {
                        currentBody.add(lines.drop(1).joinToString("\n"))
                    }
                } else {
                    currentBody.add(para)
                }
            }
            flushCurrent()

            // If no explicit chapter headings were found (or one giant blob > 15k words), chunk cleanly
            // so massive single-file TXT novels open fast and scroll smoothly at 120Hz.
            val finalSections = ArrayList<Pair<String, List<String>>>()
            for ((secTitle, secParas) in chapters) {
                val totalWords = secParas.sumOf { NativeEpubParser.countWords(it) }
                if (totalWords <= (TARGET_CHUNK_WORDS * 1.4).toInt()) {
                    finalSections.add(secTitle to secParas)
                } else {
                    var partIdx = 1
                    var accWords = 0
                    var bucket = ArrayList<String>()
                    for (p in secParas) {
                        val w = NativeEpubParser.countWords(p)
                        if (bucket.isNotEmpty() && accWords + w > TARGET_CHUNK_WORDS) {
                            val label = if (chapters.size == 1) "Part $partIdx" else "$secTitle (Part $partIdx)"
                            finalSections.add(label to bucket)
                            partIdx++
                            bucket = ArrayList()
                            accWords = 0
                        }
                        bucket.add(p)
                        accWords += w
                    }
                    if (bucket.isNotEmpty()) {
                        val label = if (partIdx == 1) secTitle
                        else if (chapters.size == 1) "Part $partIdx" else "$secTitle (Part $partIdx)"
                        finalSections.add(label to bucket)
                    }
                }
            }
            return finalSections.ifEmpty { listOf(fallbackTitle to rawParagraphs) }
        }

        private fun buildContainerFromChapters(
            bookTitle: String,
            author: String? = null,
            synopsis: String? = null,
            coverHref: String? = null,
            chapters: List<Triple<String, String, Int>>, // (title, bodyHtml, depth)
            binaries: Map<String, ByteArray> = emptyMap()
        ): TextBookContainerSource {
            val safeChapters = chapters.ifEmpty {
                listOf(Triple(bookTitle, "<p></p>", 0))
            }
            val hrefs = ArrayList<String>(safeChapters.size)
            val titleByHref = LinkedHashMap<String, String>(safeChapters.size)
            val htmlByHref = LinkedHashMap<String, String>(safeChapters.size)
            val tocNodes = ArrayList<EpubTocNode>(safeChapters.size)

            safeChapters.forEachIndexed { idx, (chTitle, bodyHtml, depth) ->
                val href = "chapter_%04d.xhtml".format(idx + 1)
                val cleanTitle = chTitle.trim().ifBlank { "Section ${idx + 1}" }
                hrefs.add(href)
                titleByHref[href.lowercase()] = cleanTitle
                htmlByHref[href] = wrapHtmlDocument(cleanTitle, bodyHtml)
                tocNodes.add(
                    EpubTocNode(
                        title = cleanTitle,
                        href = href,
                        chapterIndex = idx,
                        depth = depth.coerceIn(0, 3)
                    )
                )
            }

            return TextBookContainerSource(
                title = bookTitle,
                author = author,
                synopsis = synopsis,
                readingOrderHrefs = hrefs,
                tocTitleByHref = titleByHref,
                tocTree = tocNodes,
                coverHref = coverHref,
                chapterHtmlByHref = htmlByHref,
                binaryByHref = binaries
            )
        }

        private fun buildFromPlainText(raw: String, fallbackTitle: String): TextBookContainerSource {
            val sections = splitPlainTextSections(raw, fallbackTitle)
            val chapters = sections.map { (chTitle, paras) ->
                val showHeading = sections.size > 1 || !chTitle.equals(fallbackTitle, ignoreCase = true)
                Triple(chTitle, paragraphsToHtml(if (showHeading) chTitle else null, paras), 0)
            }
            return buildContainerFromChapters(bookTitle = fallbackTitle, chapters = chapters)
        }

        private fun buildFromMarkdown(raw: String, fallbackTitle: String): TextBookContainerSource {
            val normalized = raw.replace("\r\n", "\n").replace("\r", "\n")
            val lines = normalized.split('\n')
            val sections = ArrayList<Triple<String, MutableList<String>, Int>>()
            var curTitle = fallbackTitle
            var curDepth = 0
            var curLines = ArrayList<String>()
            var inFence = false
            var discoveredDocTitle: String? = null

            fun flush() {
                if (curLines.any { it.isNotBlank() } || sections.isNotEmpty()) {
                    sections.add(Triple(curTitle, curLines, curDepth))
                }
            }

            val headingRx = Regex("""^(#{1,6})\s+(.+?)\s*#*$""")
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                    inFence = !inFence
                    curLines.add(line)
                    continue
                }
                if (!inFence) {
                    val m = headingRx.matchEntire(trimmed)
                    if (m != null) {
                        val level = m.groupValues[1].length
                        val headingText = m.groupValues[2].trim()
                        if (level == 1 && discoveredDocTitle == null && sections.isEmpty() && curLines.none { it.isNotBlank() }) {
                            discoveredDocTitle = headingText
                            curTitle = headingText
                            curDepth = 0
                            curLines.add(line)
                            continue
                        }
                        if (level <= 2 && (curLines.any { it.isNotBlank() } || sections.isNotEmpty())) {
                            flush()
                            curTitle = headingText
                            curDepth = (level - 1).coerceAtLeast(0)
                            curLines = ArrayList()
                            curLines.add(line)
                            continue
                        }
                    }
                }
                curLines.add(line)
            }
            flush()

            val bookTitle = discoveredDocTitle?.ifBlank { null } ?: fallbackTitle
            val htmlChapters = if (sections.isEmpty()) {
                listOf(Triple(bookTitle, markdownToHtml(lines), 0))
            } else {
                sections.map { (t, secLines, d) -> Triple(t, markdownToHtml(secLines), d) }
            }
            return buildContainerFromChapters(bookTitle = bookTitle, chapters = htmlChapters)
        }

        internal fun markdownToHtml(lines: List<String>): String = buildString {
            var i = 0
            while (i < lines.size) {
                val raw = lines[i]
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) {
                    i++
                    continue
                }
                // Fenced code block
                if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                    val fence = trimmed.take(3)
                    val codeLines = ArrayList<String>()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith(fence)) {
                        codeLines.add(lines[i])
                        i++
                    }
                    if (i < lines.size) i++
                    append("<pre><code>").append(escapeHtml(codeLines.joinToString("\n"))).append("</code></pre>\n")
                    continue
                }
                // Horizontal rule
                if (Regex("""^([-*_])\s*\1\s*\1[\s\1]*$""").matches(trimmed)) {
                    append("<hr/>\n")
                    i++
                    continue
                }
                // Heading
                val hm = Regex("""^(#{1,6})\s+(.+?)\s*#*$""").matchEntire(trimmed)
                if (hm != null) {
                    val lvl = hm.groupValues[1].length
                    append("<h$lvl>").append(renderInlineMarkdown(hm.groupValues[2])).append("</h$lvl>\n")
                    i++
                    continue
                }
                // Blockquote
                if (trimmed.startsWith(">")) {
                    val qLines = ArrayList<String>()
                    while (i < lines.size && lines[i].trim().startsWith(">")) {
                        qLines.add(lines[i].trim().removePrefix(">").trimStart())
                        i++
                    }
                    append("<blockquote><p>").append(renderInlineMarkdown(qLines.joinToString("<br/>"))).append("</p></blockquote>\n")
                    continue
                }
                // Unordered list
                if (Regex("""^[-*+]\s+.*""").matches(trimmed)) {
                    append("<ul>\n")
                    while (i < lines.size && Regex("""^[-*+]\s+.*""").matches(lines[i].trim())) {
                        val item = lines[i].trim().replaceFirst(Regex("""^[-*+]\s+"""), "")
                        append("<li>").append(renderInlineMarkdown(item)).append("</li>\n")
                        i++
                    }
                    append("</ul>\n")
                    continue
                }
                // Ordered list
                if (Regex("""^\d+[.)]\s+.*""").matches(trimmed)) {
                    append("<ol>\n")
                    while (i < lines.size && Regex("""^\d+[.)]\s+.*""").matches(lines[i].trim())) {
                        val item = lines[i].trim().replaceFirst(Regex("""^\d+[.)]\s+"""), "")
                        append("<li>").append(renderInlineMarkdown(item)).append("</li>\n")
                        i++
                    }
                    append("</ol>\n")
                    continue
                }
                // Paragraph
                val pLines = ArrayList<String>()
                while (i < lines.size) {
                    val cur = lines[i].trim()
                    if (cur.isEmpty() ||
                        cur.startsWith("#") ||
                        cur.startsWith(">") ||
                        cur.startsWith("```") ||
                        cur.startsWith("~~~") ||
                        Regex("""^[-*+]\s+.*""").matches(cur) ||
                        Regex("""^\d+[.)]\s+.*""").matches(cur) ||
                        Regex("""^([-*_])\s*\1\s*\1[\s\1]*$""").matches(cur)
                    ) break
                    pLines.add(cur)
                    i++
                }
                append("<p>").append(renderInlineMarkdown(pLines.joinToString(" "))).append("</p>\n")
            }
        }

        private fun renderInlineMarkdown(text: String): String {
            var s = escapeHtml(text)
            // Inline code first
            s = s.replace(Regex("""`([^`]+)`""")) { "<code>${it.groupValues[1]}</code>" }
            // Bold + italic
            s = s.replace(Regex("""\*\*\*([^*]+)\*\*\*""")) { "<strong><em>${it.groupValues[1]}</em></strong>" }
            // Bold
            s = s.replace(Regex("""\*\*([^*]+)\*\*""")) { "<strong>${it.groupValues[1]}</strong>" }
            s = s.replace(Regex("""__([^_]+)__""")) { "<strong>${it.groupValues[1]}</strong>" }
            // Italic
            s = s.replace(Regex("""\*([^*]+)\*""")) { "<em>${it.groupValues[1]}</em>" }
            s = s.replace(Regex("""(?<!\w)_([^_]+)_(?!\w)""")) { "<em>${it.groupValues[1]}</em>" }
            // Strikethrough
            s = s.replace(Regex("""~~([^~]+)~~""")) { "<s>${it.groupValues[1]}</s>" }
            // Links [label](url)
            s = s.replace(Regex("""\[([^\]]+)]\(([^)]+)\)""")) {
                "<a href=\"${it.groupValues[2]}\">${it.groupValues[1]}</a>"
            }
            return s
        }

        private fun buildFromHtml(rawHtml: String, fallbackTitle: String): TextBookContainerSource {
            val doc: Document = Jsoup.parse(rawHtml)
            doc.select("script, style, noscript, iframe").remove()
            val docTitle = doc.title().trim().ifBlank { fallbackTitle }
            val author = doc.selectFirst("meta[name=author]")?.attr("content")?.trim()?.ifBlank { null }
            val body = doc.body() ?: return buildContainerFromChapters(docTitle, author, chapters = emptyList())

            // Extract embedded data: URI images into binary map so the illustration gallery & zoom work
            val binaries = LinkedHashMap<String, ByteArray>()
            var imgSeq = 0
            body.select("img[src]").forEach { img ->
                val src = img.attr("src").trim()
                if (src.startsWith("data:image/", ignoreCase = true) && ";base64," in src) {
                    val mimeExt = src.substringAfter("data:image/").substringBefore(';').lowercase()
                        .let { if (it == "jpeg") "jpg" else it }
                        .takeIf { it in setOf("jpg", "png", "webp", "gif") } ?: "png"
                    val b64 = src.substringAfter(";base64,")
                    val decoded = runCatching { Base64.getMimeDecoder().decode(b64) }.getOrNull()
                    if (decoded != null && decoded.size > 128) {
                        val href = "images/inline_${++imgSeq}.$mimeExt"
                        binaries[href] = decoded
                        img.attr("src", href)
                    }
                }
            }

            // Split on top-level h1/h2 if there are multiple major headings in a long HTML document
            val headings = body.children().filter { it.tagName().lowercase() in setOf("h1", "h2") }
            val chapters = ArrayList<Triple<String, String, Int>>()
            if (headings.size >= 2) {
                var curTitle = docTitle
                val curHtml = StringBuilder()
                for (child in body.children()) {
                    val tag = child.tagName().lowercase()
                    if (tag == "h1" || tag == "h2") {
                        if (curHtml.isNotBlank()) {
                            chapters.add(Triple(curTitle, curHtml.toString(), 0))
                            curHtml.setLength(0)
                        }
                        curTitle = child.text().trim().ifBlank { "Section ${chapters.size + 1}" }
                    }
                    curHtml.append(child.outerHtml()).append('\n')
                }
                if (curHtml.isNotBlank()) {
                    chapters.add(Triple(curTitle, curHtml.toString(), 0))
                }
            } else {
                chapters.add(Triple(docTitle, body.html(), 0))
            }

            return buildContainerFromChapters(
                bookTitle = docTitle,
                author = author,
                chapters = chapters,
                binaries = binaries
            )
        }

        private fun buildFromFb2(rawXml: String, fallbackTitle: String): TextBookContainerSource {
            val doc = Jsoup.parse(rawXml, "", Parser.xmlParser())
            val titleInfo = doc.selectFirst("description > title-info")
            val bookTitle = titleInfo?.selectFirst("book-title")?.text()?.trim()?.ifBlank { null } ?: fallbackTitle
            val author = titleInfo?.selectFirst("author")?.let { a ->
                listOfNotNull(
                    a.selectFirst("first-name")?.text()?.trim()?.ifBlank { null },
                    a.selectFirst("middle-name")?.text()?.trim()?.ifBlank { null },
                    a.selectFirst("last-name")?.text()?.trim()?.ifBlank { null }
                ).joinToString(" ").ifBlank {
                    a.selectFirst("nickname")?.text()?.trim()?.ifBlank { null }
                }
            }
            val synopsis = titleInfo?.selectFirst("annotation")?.text()?.trim()?.ifBlank { null }

            val binaries = LinkedHashMap<String, ByteArray>()
            val binaryHrefById = LinkedHashMap<String, String>()
            doc.select("binary").forEach { bin ->
                val id = bin.attr("id").trim()
                if (id.isBlank()) return@forEach
                val b64 = bin.text().replace(Regex("""\s+"""), "")
                val decoded = runCatching { Base64.getMimeDecoder().decode(b64) }.getOrNull()
                if (decoded != null && decoded.size > 64) {
                    val ext = id.substringAfterLast('.', "").lowercase()
                        .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") }
                        ?: when (bin.attr("content-type").lowercase()) {
                            "image/png" -> "png"
                            "image/webp" -> "webp"
                            else -> "jpg"
                        }
                    val safeName = id.replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
                    val href = if (safeName.endsWith(".$ext", ignoreCase = true)) "images/$safeName" else "images/$safeName.$ext"
                    binaries[href] = decoded
                    binaryHrefById[id] = href
                    binaryHrefById[id.lowercase()] = href
                }
            }

            val rawCoverRef = titleInfo?.selectFirst("coverpage image")?.let { img ->
                img.attr("l:href").ifBlank { img.attr("xlink:href") }.ifBlank { img.attr("href") }
            }?.trimStart('#')?.trim()
            val coverHref = rawCoverRef?.let { binaryHrefById[it] ?: binaryHrefById[it.lowercase()] }

            fun resolveImgHref(el: Element): String? {
                val ref = el.attr("l:href").ifBlank { el.attr("xlink:href") }.ifBlank { el.attr("href") }
                    .trimStart('#').trim()
                return binaryHrefById[ref] ?: binaryHrefById[ref.lowercase()]
            }

            fun renderFb2Inline(el: Element): String = buildString {
                for (node in el.childNodes()) {
                    when (node) {
                        is org.jsoup.nodes.TextNode -> append(escapeHtml(node.wholeText))
                        is Element -> when (node.tagName().lowercase()) {
                            "strong" -> append("<strong>").append(renderFb2Inline(node)).append("</strong>")
                            "emphasis" -> append("<em>").append(renderFb2Inline(node)).append("</em>")
                            "strikethrough" -> append("<s>").append(renderFb2Inline(node)).append("</s>")
                            "sub" -> append("<sub>").append(renderFb2Inline(node)).append("</sub>")
                            "sup" -> append("<sup>").append(renderFb2Inline(node)).append("</sup>")
                            "code" -> append("<code>").append(renderFb2Inline(node)).append("</code>")
                            "image" -> resolveImgHref(node)?.let { append("<img src=\"$it\"/>") }
                            else -> append(renderFb2Inline(node))
                        }
                    }
                }
            }

            fun renderFb2Blocks(container: Element, skipNestedSections: Boolean): String = buildString {
                for (child in container.children()) {
                    when (child.tagName().lowercase()) {
                        "section" -> if (!skipNestedSections) append(renderFb2Blocks(child, skipNestedSections = false))
                        "title" -> append("<h2>").append(escapeHtml(child.text().trim())).append("</h2>\n")
                        "subtitle" -> append("<h3>").append(renderFb2Inline(child)).append("</h3>\n")
                        "p" -> append("<p>").append(renderFb2Inline(child)).append("</p>\n")
                        "empty-line" -> append("<hr/>\n")
                        "epigraph", "cite" -> {
                            append("<blockquote>")
                            append(renderFb2Blocks(child, skipNestedSections = false))
                            append("</blockquote>\n")
                        }
                        "text-author" -> append("<p><em>").append(renderFb2Inline(child)).append("</em></p>\n")
                        "poem" -> {
                            append("<blockquote>")
                            child.select("stanza").forEach { stanza ->
                                val verses = stanza.select("v").joinToString("<br/>") { renderFb2Inline(it) }
                                if (verses.isNotBlank()) append("<p>").append(verses).append("</p>\n")
                            }
                            append("</blockquote>\n")
                        }
                        "image" -> resolveImgHref(child)?.let { append("<p><img src=\"$it\"/></p>\n") }
                    }
                }
            }

            val chapters = ArrayList<Triple<String, String, Int>>()
            fun walkSection(sec: Element, depth: Int) {
                val secTitle = sec.children().firstOrNull { it.tagName().equals("title", true) }
                    ?.text()?.trim()?.ifBlank { null } ?: "Section ${chapters.size + 1}"
                val nestedSections = sec.children().filter { it.tagName().equals("section", true) }
                if (nestedSections.isEmpty()) {
                    chapters.add(Triple(secTitle, renderFb2Blocks(sec, skipNestedSections = false), depth))
                } else {
                    val ownHtml = renderFb2Blocks(sec, skipNestedSections = true)
                    if (ownHtml.isNotBlank()) {
                        chapters.add(Triple(secTitle, ownHtml, depth))
                    }
                    nestedSections.forEach { walkSection(it, depth + 1) }
                }
            }

            val bodies = doc.select("body")
            for (b in bodies) {
                val topSections = b.children().filter { it.tagName().equals("section", true) }
                if (topSections.isNotEmpty()) {
                    topSections.forEach { walkSection(it, 0) }
                } else {
                    val html = renderFb2Blocks(b, skipNestedSections = false)
                    if (html.isNotBlank()) chapters.add(Triple(bookTitle, html, 0))
                }
            }

            return buildContainerFromChapters(
                bookTitle = bookTitle,
                author = author,
                synopsis = synopsis,
                coverHref = coverHref,
                chapters = chapters,
                binaries = binaries
            )
        }

        private fun buildFromRtf(bytes: ByteArray, fallbackTitle: String): TextBookContainerSource {
            val plainText = extractRtfPlainText(bytes)
            return buildFromPlainText(plainText, fallbackTitle)
        }

        internal fun extractRtfPlainText(bytes: ByteArray): String {
            val src = String(bytes, Charsets.ISO_8859_1)
            val cp1252 = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)
            val skipDestinations = setOf(
                "fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "datafield",
                "fldinst", "header", "footer", "headerl", "headerr", "headerf", "footerl",
                "footerr", "footerf", "footnote", "listtable", "listoverridetable",
                "revtbl", "rsidtbl", "generator", "xmlnstbl", "mmathPr", "themedata",
                "colorschememapping", "latentstyles", "datastore"
            )
            data class RtfState(var ucSkip: Int = 1, var skipGroup: Boolean = false)
            val stack = ArrayDeque<RtfState>()
            var state = RtfState()
            val out = StringBuilder(src.length / 2)
            var i = 0
            val len = src.length

            while (i < len) {
                when (val ch = src[i]) {
                    '{' -> {
                        stack.addLast(state.copy())
                        i++
                    }
                    '}' -> {
                        state = if (stack.isNotEmpty()) stack.removeLast() else RtfState()
                        i++
                    }
                    '\r', '\n' -> i++
                    '\\' -> {
                        i++
                        if (i >= len) break
                        val next = src[i]
                        when (next) {
                            '\\', '{', '}' -> {
                                if (!state.skipGroup) out.append(next)
                                i++
                            }
                            '~' -> {
                                if (!state.skipGroup) out.append('\u00A0')
                                i++
                            }
                            '_' -> {
                                if (!state.skipGroup) out.append('-')
                                i++
                            }
                            '-' -> i++
                            '*' -> {
                                state.skipGroup = true
                                i++
                            }
                            '\'' -> {
                                // Hex escape \'xx (Windows-1252 byte)
                                if (i + 2 < len) {
                                    val hex = src.substring(i + 1, i + 3)
                                    val byteVal = hex.toIntOrNull(16)
                                    if (byteVal != null && !state.skipGroup) {
                                        out.append(String(byteArrayOf(byteVal.toByte()), cp1252))
                                    }
                                    i += 3
                                } else i++
                            }
                            '\r', '\n' -> {
                                if (!state.skipGroup) out.append("\n\n")
                                i++
                            }
                            else -> if (next.isLetter()) {
                                val wordStart = i
                                while (i < len && src[i].isLetter()) i++
                                val word = src.substring(wordStart, i)
                                var neg = false
                                if (i < len && src[i] == '-') {
                                    neg = true
                                    i++
                                }
                                val numStart = i
                                while (i < len && src[i].isDigit()) i++
                                val param = if (i > numStart) {
                                    src.substring(numStart, i).toIntOrNull()?.let { if (neg) -it else it }
                                } else null
                                // Consume single space delimiter after control word
                                if (i < len && src[i] == ' ') i++

                                if (word in skipDestinations) {
                                    state.skipGroup = true
                                } else if (!state.skipGroup) {
                                    when (word) {
                                        "par" -> out.append("\n\n")
                                        "line" -> out.append('\n')
                                        "tab" -> out.append("    ")
                                        "emdash" -> out.append('\u2014')
                                        "endash" -> out.append('\u2013')
                                        "lquote" -> out.append('\u2018')
                                        "rquote" -> out.append('\u2019')
                                        "ldblquote" -> out.append('\u201C')
                                        "rdblquote" -> out.append('\u201D')
                                        "bullet" -> out.append('\u2022')
                                        "uc" -> if (param != null && param >= 0) state.ucSkip = param
                                        "u" -> if (param != null) {
                                            val codeUnit = if (param < 0) param + 65536 else param
                                            out.append(codeUnit.toChar())
                                            // Skip ucSkip ANSI replacement characters (each hex \'xx counts as 1)
                                            var toSkip = state.ucSkip
                                            while (toSkip > 0 && i < len) {
                                                if (src[i] == '\\' && i + 3 < len && src[i + 1] == '\'') {
                                                    i += 4
                                                } else if (src[i] == '{' || src[i] == '}') {
                                                    break
                                                } else {
                                                    i++
                                                }
                                                toSkip--
                                            }
                                        }
                                    }
                                }
                            } else {
                                i++
                            }
                        }
                    }
                    else -> {
                        if (!state.skipGroup) out.append(ch)
                        i++
                    }
                }
            }
            return out.toString()
        }
    }
}
