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
            .filter { it.isEnabled && it.originalText.isNotEmpty() }
            .sortedWith(
                compareBy<ReaderReplaceRuleEntity> { if (it.scopeKey == GLOBAL_SCOPE) 1 else 0 }
                    .thenBy { it.sortOrder }
                    .thenBy { it.id }
            )

        return ordered.mapNotNull { rule ->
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

    fun apply(text: String, compiled: List<CompiledReplaceRule>): String {
        if (compiled.isEmpty() || text.isEmpty()) return text
        var current = text
        for (rule in compiled) {
            if (current.isEmpty()) break
            current = if (rule.isRegex && rule.regex != null) {
                runCatching { rule.regex.replace(current, rule.replacementText) }.getOrDefault(current)
            } else {
                current.replace(rule.originalText, rule.replacementText, ignoreCase = !rule.caseSensitive)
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
