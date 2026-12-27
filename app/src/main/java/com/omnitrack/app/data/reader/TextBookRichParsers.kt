package com.omnitrack.app.data.reader

import java.nio.charset.Charset
import java.util.Base64
import kotlin.text.Charsets
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

internal fun TextBookContainerSource.Companion.buildFromHtml(
    rawHtml: String,
    fallbackTitle: String
): TextBookContainerSource {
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

internal fun TextBookContainerSource.Companion.buildFromFb2(
    rawXml: String,
    fallbackTitle: String
): TextBookContainerSource {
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

internal fun TextBookContainerSource.Companion.buildFromRtf(
    bytes: ByteArray,
    fallbackTitle: String
): TextBookContainerSource {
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
