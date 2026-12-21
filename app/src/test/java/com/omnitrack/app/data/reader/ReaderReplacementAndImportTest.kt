package com.omnitrack.app.data.reader

import com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderReplacementAndImportTest {

    @Test
    fun textReplacer_appliesBookBeforeGlobalAndHandlesMalformedRegexSafely() {
        val rules = listOf(
            ReaderReplaceRuleEntity(
                scopeKey = ReaderTextReplacer.GLOBAL_SCOPE,
                originalText = "OceanofPDF.com",
                replacementText = ""
            ),
            ReaderReplaceRuleEntity(
                scopeKey = "orv.epub",
                originalText = "-ssi",
                replacementText = ""
            ),
            ReaderReplaceRuleEntity(
                scopeKey = "orv.epub",
                originalText = "([unclosed-regex",
                replacementText = "BROKEN",
                isRegex = true
            ),
            ReaderReplaceRuleEntity(
                scopeKey = "orv.epub",
                originalText = "Dokja\\s+Kim",
                replacementText = "Kim Dokja",
                isRegex = true,
                caseSensitive = true
            )
        )

        val compiled = ReaderTextReplacer.compile(rules)
        assertEquals(3, compiled.size) // Malformed regex safely skipped

        val result = ReaderTextReplacer.apply(
            "Dokja   Kim-ssi read OceanofPDF.com quietly.",
            compiled
        )
        assertEquals("Kim Dokja read  quietly.", result)
    }

    @Test
    fun textReplacer_deduplicatesAndSkipsNoOpsAndFiltersForSearch() {
        val rules = listOf(
            ReaderReplaceRuleEntity(scopeKey = "book.epub", originalText = "foo", replacementText = "bar"),
            ReaderReplaceRuleEntity(scopeKey = ReaderTextReplacer.GLOBAL_SCOPE, originalText = "foo", replacementText = "bar"),
            ReaderReplaceRuleEntity(scopeKey = ReaderTextReplacer.GLOBAL_SCOPE, originalText = "same", replacementText = "same"),
            ReaderReplaceRuleEntity(scopeKey = ReaderTextReplacer.GLOBAL_SCOPE, originalText = "zzx", replacementText = "qyw")
        )
        val compiled = ReaderTextReplacer.compile(rules)
        assertEquals(2, compiled.size) // duplicate + no-op dropped
        val filtered = ReaderTextReplacer.filterForSearchQuery(compiled, "hello")
        assertEquals(0, filtered.size)
        val kept = ReaderTextReplacer.filterForSearchQuery(compiled, "bar")
        assertEquals(1, kept.size)
        // Verify single-char overlap ("t") no longer pulls in unrelated rules
        val unrelated = ReaderTextReplacer.compile(
            listOf(ReaderReplaceRuleEntity(scopeKey = ReaderTextReplacer.GLOBAL_SCOPE, originalText = "abc", replacementText = "xyz_t"))
        )
        assertEquals(0, ReaderTextReplacer.filterForSearchQuery(unrelated, "test").size)
        // Verify long phrase queries don't fall back for unrelated short deletions
        val delRule = ReaderTextReplacer.compile(
            listOf(ReaderReplaceRuleEntity(scopeKey = ReaderTextReplacer.GLOBAL_SCOPE, originalText = "-ssi", replacementText = ""))
        )
        assertEquals(0, ReaderTextReplacer.filterForSearchQuery(delRule, "this is a very long phrase search").size)
        // Fingerprint determinism
        val fp1 = ReaderTextReplacer.computeRulesFingerprint(compiled)
        val fp2 = ReaderTextReplacer.computeRulesFingerprint(compiled)
        assertEquals(fp1, fp2)
        assertEquals(32, fp1.length)
    }

    @Test
    fun hashArrowFormat_roundTripsIncludingBlankDeletions() {
        val raw = """
            -ssi#->#
            meyour#->#me your
            Qing#->#Ching
        """.trimIndent()

        val parsed = ReaderTextReplacer.parseHashArrowFormat(raw, "orv.epub")
        assertEquals(3, parsed.size)
        assertEquals("-ssi", parsed[0].originalText)
        assertEquals("", parsed[0].replacementText)
        assertEquals("me your", parsed[1].replacementText)

        val exported = ReaderTextReplacer.exportHashArrowFormat(parsed)
        assertEquals(raw, exported)
    }

    @Test
    fun backupLineParsers_parseDailyStatsAndReadingPositions() {
        val stat = ReaderBackupLineParsers.parseDailyStatLine("20266|2596621@2694 #8.5%")
        assertNotNull(stat)
        assertEquals(20266L, stat!!.epochDay)
        assertEquals(2596, stat.durationSeconds)
        assertEquals(2694, stat.wordsRead)
        assertEquals(8.5f, stat.progressPercent, 0.01f)

        val fullPos = ReaderBackupLineParsers.parsePositionValue("229@0#2559:86.4%")
        assertNotNull(fullPos)
        assertEquals(229, fullPos!!.chapterIndex)
        assertEquals(2559, fullPos.charOffset)
        assertEquals(86.4f, fullPos.progressPercent, 0.01f)

        val simplePos = ReaderBackupLineParsers.parsePositionValue("12:42.5%")
        assertNotNull(simplePos)
        assertEquals(12, simplePos!!.chapterIndex)
        assertEquals(42.5f, simplePos.progressPercent, 0.01f)

        assertNull(ReaderBackupLineParsers.parsePositionValue("invalid"))
    }
}
