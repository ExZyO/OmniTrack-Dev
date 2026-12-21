package com.omnitrack.app.data.reader

import com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity

data class CompiledReplaceRule(
    val originalText: String,
    val replacementText: String,
    val isRegex: Boolean,
    val caseSensitive: Boolean,
    val regex: Regex?
)

/**
 * Pure JVM-testable text replacement engine supporting per-book and global rules,
 * case-sensitive matching, safe regex compilation (malformed patterns are skipped gracefully),
 * and #-># rule list import/export.
 */
object ReaderTextReplacer {

    const val GLOBAL_SCOPE = "GLOBAL"
    private const val HASH_ARROW = "#->#"

    fun normalizeBookRuleKey(fileNameOrTitle: String): String {
        return fileNameOrTitle.substringAfterLast('/').trim().lowercase()
    }

    fun compile(rules: List<ReaderReplaceRuleEntity>): List<CompiledReplaceRule> {
        if (rules.isEmpty()) return emptyList()
        val ordered = rules
            .filter { it.isEnabled && it.originalText.isNotEmpty() && (it.isRegex || it.originalText != it.replacementText) }
            .sortedWith(
                compareBy<ReaderReplaceRuleEntity> { if (it.scopeKey == GLOBAL_SCOPE) 1 else 0 }
                    .thenBy { it.sortOrder }
                    .thenBy { it.id }
            )

        val seen = HashSet<String>(ordered.size)
        return ordered.mapNotNull { rule ->
            val dedupKey = "${if (rule.isRegex) 'R' else 'L'}|${if (rule.caseSensitive) 'S' else 'I'}|${rule.originalText}|${rule.replacementText}"
            if (!seen.add(dedupKey)) return@mapNotNull null
            if (rule.isRegex) {
                val opts = if (rule.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                val compiled = runCatching { Regex(rule.originalText, opts) }.getOrNull()
                    ?: return@mapNotNull null
                CompiledReplaceRule(
                    originalText = rule.originalText,
                    replacementText = rule.replacementText,
                    isRegex = true,
                    caseSensitive = rule.caseSensitive,
                    regex = compiled
                )
            } else {
                CompiledReplaceRule(
                    originalText = rule.originalText,
                    replacementText = rule.replacementText,
                    isRegex = false,
                    caseSensitive = rule.caseSensitive,
                    regex = null
                )
            }
        }
    }

    /**
     * Computes a deterministic SHA-256 fingerprint over the ordered enabled compiled rules.
     * Used to validate cached `book_text_rules_v1.bin` files against rule edits.
     */
    fun computeRulesFingerprint(compiled: List<CompiledReplaceRule>): String {
        if (compiled.isEmpty()) return ""
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val sep = byteArrayOf(0)
        for (rule in compiled) {
            md.update(if (rule.isRegex) byteArrayOf(1) else byteArrayOf(0))
            md.update(if (rule.caseSensitive) byteArrayOf(1) else byteArrayOf(0))
            md.update(rule.originalText.toByteArray(Charsets.UTF_8))
            md.update(sep)
            md.update(rule.replacementText.toByteArray(Charsets.UTF_8))
            md.update(sep)
        }
        return md.digest().joinToString("") { "%02x".format(it) }.take(32)
    }

    /**
     * Filters compiled rules to only those that could possibly change whether [query] matches in text.
     * Uses exact prefix/suffix overlap (not single-char matching) so unrelated rules don't force
     * the slow Unicode fallback when searching with large rule lists.
     */
    fun filterForSearchQuery(
        compiled: List<CompiledReplaceRule>,
        query: String
    ): List<CompiledReplaceRule> {
        if (compiled.isEmpty() || query.isEmpty()) return compiled
        val qLower = query.lowercase()
        val qLen = qLower.length
        return compiled.filter { rule ->
            if (rule.isRegex) return@filter true
            val repl = rule.replacementText
            val origLower = rule.originalText.lowercase()
            if (origLower.contains(qLower) || qLower.contains(origLower)) return@filter true
            if (repl.isEmpty()) {
                // Only keep deletion rules if the query is short-to-medium; long phrase queries
                // shouldn't fall back to slow Unicode scanning for unrelated deletions.
                return@filter qLen in 3..18 && origLower.length <= 12
            }
            val replLower = repl.lowercase()
            if (replLower.contains(qLower) || qLower.contains(replLower)) return@filter true
            // Exact boundary overlap: repl ends with a proper prefix of q (len >= 2) or starts with a proper suffix of q (len >= 2)
            val maxOverlap = minOf(qLen - 1, replLower.length)
            for (k in maxOverlap downTo 2) {
                if (replLower.endsWith(qLower.substring(0, k)) || replLower.startsWith(qLower.substring(qLen - k))) {
                    return@filter true
                }
            }
            false
        }
    }

    fun apply(text: String, compiled: List<CompiledReplaceRule>): String {
        if (compiled.isEmpty() || text.isEmpty()) return text
        var current = text
        for (rule in compiled) {
            if (current.isEmpty()) break
            current = if (rule.isRegex && rule.regex != null) {
                runCatching {
                    if (rule.regex.containsMatchIn(current)) rule.regex.replace(current, rule.replacementText)
                    else current
                }.getOrDefault(current)
            } else {
                val ignoreCase = !rule.caseSensitive
                if (current.indexOf(rule.originalText, ignoreCase = ignoreCase) < 0) {
                    current
                } else {
                    current.replace(rule.originalText, rule.replacementText, ignoreCase = ignoreCase)
                }
            }
        }
        return current
    }

    fun applyToParagraph(
        block: EpubBlock.Paragraph,
        compiled: List<CompiledReplaceRule>
    ): EpubBlock.Paragraph {
        if (compiled.isEmpty() || block.text.isEmpty()) return block
        val replaced = apply(block.text, compiled)
        if (replaced == block.text) return block
        val maxLen = replaced.length
        val clampedSpans = block.spans.mapNotNull { sp ->
            val s = sp.start.coerceIn(0, maxLen)
            val e = sp.end.coerceIn(s, maxLen)
            if (e > s) sp.copy(start = s, end = e) else null
        }
        return block.copy(text = replaced, spans = clampedSpans)
    }

    fun parseHashArrowFormat(
        rawText: String,
        scopeKey: String,
        isTtsFilter: Boolean = false,
        caseSensitive: Boolean = false,
        isRegex: Boolean = false
    ): List<ReaderReplaceRuleEntity> {
        if (rawText.isBlank()) return emptyList()
        val results = ArrayList<ReaderReplaceRuleEntity>()
        rawText.lineSequence().forEachIndexed { idx, line ->
            val arrowIdx = line.indexOf(HASH_ARROW)
            if (arrowIdx <= 0) return@forEachIndexed
            val orig = line.substring(0, arrowIdx)
            val repl = line.substring(arrowIdx + HASH_ARROW.length)
            if (orig.isNotEmpty()) {
                results.add(
                    ReaderReplaceRuleEntity(
                        scopeKey = scopeKey,
                        originalText = orig,
                        replacementText = repl,
                        isRegex = isRegex,
                        caseSensitive = caseSensitive,
                        isTtsFilter = isTtsFilter,
                        isEnabled = true,
                        sortOrder = idx
                    )
                )
            }
        }
        return results
    }

    fun exportHashArrowFormat(rules: List<ReaderReplaceRuleEntity>): String {
        return rules
            .filter { it.originalText.isNotEmpty() }
            .joinToString("\n") { "${it.originalText}$HASH_ARROW${it.replacementText}" }
    }
}
