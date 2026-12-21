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
     * Filters compiled rules to only those that could possibly change whether [query] matches in text.
     * Preserves regex rules (conservative), deletion rules, and any literal rule whose original or
     * replacement text shares a match or overlaps a boundary with [query].
     */
    fun filterForSearchQuery(
        compiled: List<CompiledReplaceRule>,
        query: String
    ): List<CompiledReplaceRule> {
        if (compiled.isEmpty() || query.isEmpty()) return compiled
        val qLower = query.lowercase()
        val qFirst = qLower[0]
        val qLast = qLower[qLower.length - 1]
        return compiled.filter { rule ->
            if (rule.isRegex) return@filter true
            val repl = rule.replacementText
            if (repl.isEmpty()) return@filter true
            val origLower = rule.originalText.lowercase()
            val replLower = repl.lowercase()
            if (origLower.contains(qLower) || qLower.contains(origLower)) return@filter true
            if (replLower.contains(qLower) || qLower.contains(replLower)) return@filter true
            // Boundary check: rule replacement could form a prefix or suffix of the query
            for (c in replLower) {
                if (c == qFirst || c == qLast) return@filter true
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
