package com.omnitrack.app.data.reader

data class LocatedAnnotation(
    val blockIndex: Int,
    val startOffset: Int,
    val endOffset: Int
)

/**
 * Pure JVM-testable locator for reconciling imported bookmarks/highlights against parsed
 * chapter blocks, and matching local EPUB filenames against imported backup book lists.
 */
object ReaderAnnotationLocator {

    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    fun locateInBlocks(blocks: List<EpubBlock>, targetText: String): LocatedAnnotation? {
        val cleanFull = normalizeWhitespace(targetText)
        if (cleanFull.length < 3) return null

        val probes = buildList {
            add(cleanFull)
            if (cleanFull.length > 64) add(cleanFull.take(64).trim())
            if (cleanFull.length > 36) add(cleanFull.take(36).trim())
            if (cleanFull.length > 20) add(cleanFull.take(20).trim())
        }.distinct().filter { it.length >= 3 }

        for (probe in probes) {
            val probeLower = probe.lowercase()
            blocks.forEachIndexed { idx, block ->
                val rawText = when (block) {
                    is EpubBlock.Paragraph -> block.text
                    is EpubBlock.Heading -> block.text
                    else -> null
                } ?: return@forEachIndexed

                val directIdx = rawText.indexOf(probe, ignoreCase = true)
                if (directIdx >= 0) {
                    val end = (directIdx + probe.length).coerceAtMost(rawText.length)
                    return LocatedAnnotation(idx, directIdx, end)
                }

                // Normalized whitespace match mapped back to real string bounds
                val normText = normalizeWhitespace(rawText)
                val normIdx = normText.lowercase().indexOf(probeLower)
                if (normIdx >= 0) {
                    val mapped = mapNormalizedRangeToRaw(rawText, normIdx, normIdx + probe.length)
                    return LocatedAnnotation(idx, mapped.first, mapped.second)
                }
            }
        }
        return null
    }

    fun matchesAnyBackupBookKey(fileName: String, backupKeys: Set<String>): Boolean {
        if (backupKeys.isEmpty()) return false
        val exact = ReaderBackupLineParsers.normalizeFileNameKey(fileName)
        if (exact in backupKeys) return true
        val stem = ReaderBackupLineParsers.normalizeAlphanumericStem(fileName)
        if (stem.isBlank()) return false
        return backupKeys.any { bk ->
            ReaderBackupLineParsers.normalizeAlphanumericStem(bk) == stem
        }
    }

    private fun normalizeWhitespace(raw: String): String {
        return MULTI_SPACE_REGEX.replace(raw.replace('\u00A0', ' ').trim(), " ")
    }

    private fun mapNormalizedRangeToRaw(raw: String, normStart: Int, normEnd: Int): Pair<Int, Int> {
        var rawStart = 0
        var rawEnd = raw.length
        var normCursor = 0
        var inSpace = true
        var foundStart = false

        for (i in raw.indices) {
            val ch = raw[i]
            val isWs = ch.isWhitespace() || ch == '\u00A0'
            if (isWs) {
                if (!inSpace && normCursor > 0) {
                    if (!foundStart && normCursor == normStart) {
                        rawStart = i
                        foundStart = true
                    }
                    normCursor++
                    if (normCursor >= normEnd) {
                        rawEnd = i
                        break
                    }
                }
                inSpace = true
            } else {
                if (!foundStart && normCursor >= normStart) {
                    rawStart = i
                    foundStart = true
                }
                normCursor++
                inSpace = false
                if (normCursor >= normEnd) {
                    rawEnd = i + 1
                    break
                }
            }
        }
        return rawStart.coerceIn(0, raw.length) to rawEnd.coerceIn(rawStart.coerceIn(0, raw.length), raw.length)
    }
}
