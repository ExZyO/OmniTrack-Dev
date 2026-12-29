package com.omnitrack.app.util

import org.jsoup.parser.Parser

/**
 * Decodes HTML5 named, decimal (`&#160;`), hex (`&#xa0;`, `&#x2019;`), and double-encoded
 * (`&amp;#xa0;`) entities cleanly across metadata, synopses, comments, and local book text,
 * normalizing non-breaking spaces to normal spaces while preserving paragraph breaks.
 */
object HtmlEntityDecoder {
    private val NBSP_SPACES_REGEX = Regex("""[\u00A0\u2007\u202F]""")
    private val HORIZONTAL_SPACES_REGEX = Regex("""[ \t]{2,}""")
    private val ENTITY_HINT_REGEX = Regex("""&(?:#\d+|#x[0-9a-fA-F]+|[a-zA-Z]{2,12});""")

    fun decode(raw: String): String {
        if (raw.isEmpty()) return raw
        var current = raw
        // Run up to 2 passes to safely decode double-encoded entities (e.g. "&amp;#xa0;" -> "&#xa0;" -> " ")
        repeat(2) {
            if (!current.contains('&')) return@repeat
            val unescaped = Parser.unescapeEntities(current, false)
            if (unescaped == current) return@repeat
            current = unescaped
            if (!ENTITY_HINT_REGEX.containsMatchIn(current)) return@repeat
        }
        return current
            .replace(NBSP_SPACES_REGEX, " ")
            .replace(HORIZONTAL_SPACES_REGEX, " ")
    }
}
