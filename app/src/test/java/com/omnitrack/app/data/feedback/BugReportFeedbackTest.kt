package com.omnitrack.app.data.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BugReportFeedbackTest {

    private fun diagnostics() = BugReportDiagnostics(
        appVersion = "1.2.3", build = "637", android = "16 (SDK 36)",
        device = "Google Pixel", reader = "unknown",
        routes = listOf("home", "detail/{mediaId}"), logs = "line"
    )

    @Test
    fun scrub_removesPathsUrisFilenamesTokensEmailsAndTitles() {
        val raw = """
            Failed title='My Secret Book' file=/storage/emulated/0/Books/My Secret Book.epub
            uri=content://com.android.externalstorage.documents/document/primary%3ABooks
            user alice@example.com token=abc123secret Bearer abcdefghijklmnopqrstuvwxyz
            ghp_1234567890abcdefghijklmnopqrstuv
            https://example.com/api?api_key=secretvalue&page=2
                at com.omnitrack.app.ui.Reader.invoke(Reader.kt:42)
        """.trimIndent()
        val cleaned = BugReportScrubber.scrub(raw)
        assertFalse(cleaned.contains("My Secret Book"))
        assertFalse(cleaned.contains("/storage/emulated"))
        assertFalse(cleaned.contains("externalstorage.documents"))
        assertFalse(cleaned.contains("alice@example.com"))
        assertFalse(cleaned.contains("abc123secret"))
        assertFalse(cleaned.contains("ghp_"))
        assertFalse(cleaned.contains("secretvalue"))
        assertTrue(cleaned.contains("Reader.kt:42"))
    }

    @Test
    fun scrub_removesSpacedFilenamesAndUnquotedMultiWordTitles() {
        val raw = """
            Opening My Secret Book.epub failed
            title=My Secret Book
            name: Another Hidden Title
            file=/storage/emulated/0/Books/My Secret Book.epub
            C:\\Books\\My Secret Book.epub
                at com.omnitrack.app.ui.Reader.invoke(Reader.kt:42)
        """.trimIndent()
        val cleaned = BugReportScrubber.scrub(raw)
        assertFalse(cleaned.contains("My Secret"))
        assertFalse(cleaned.contains("Secret Book"))
        assertFalse(cleaned.contains("Another Hidden Title"))
        assertFalse(cleaned.contains("Hidden Title"))
        assertTrue(cleaned.contains("Reader.kt:42"))
    }

    @Test
    fun scrubLogs_capsLinesAndChars() {
        val raw = (1..400).joinToString("\n") { "line $it " + "x".repeat(400) }
        val cleaned = BugReportScrubber.scrubLogs(raw)
        assertTrue(cleaned.lines().size <= 250)
        assertTrue(cleaned.length <= 80_000)
    }

    @Test
    fun routeSanitizer_stripsIdsQueriesAndEncodedPayloads() {
        assertEquals("detail/{mediaId}", RouteBreadcrumbs.sanitizeRoute("detail/{mediaId}"))
        assertEquals("detail/{id}", RouteBreadcrumbs.sanitizeRoute("detail/12345"))
        assertEquals(
            "discover_search",
            RouteBreadcrumbs.sanitizeRoute("discover_search?query=secret%20title")
        )
        assertEquals(
            "reader/{value}",
            RouteBreadcrumbs.sanitizeRoute("reader/" + "A".repeat(80))
        )
        assertNull(RouteBreadcrumbs.sanitizeRoute(null))
        assertNull(RouteBreadcrumbs.sanitizeRoute("  "))
    }

    @Test
    fun payload_hasExactWorkerFieldsAndEscapes() {
        val draft = BugReportDraft(
            area = BugReportArea.READER,
            description = "It said \"broken\"\nsecond line",
            diagnostics = diagnostics()
        )
        val json = BugReportPayload.buildJson(draft, "QUJD")
        assertTrue(json.contains("\"area\":\"Reader\""))
        assertTrue(json.contains("\"description\":\"It said \\\"broken\\\"\\nsecond line\""))
        assertTrue(json.contains("\"screenshotBase64\":\"QUJD\""))
        assertTrue(json.contains("\"appVersion\":\"1.2.3\""))
        assertTrue(json.contains("\"build\":\"637\""))
        assertTrue(json.contains("\"routes\":[\"home\",\"detail/{mediaId}\"]"))
        assertFalse(json.contains("issueUrl"))
    }

    @Test
    fun payload_escapesControlCharacters() {
        val draft = BugReportDraft(
            area = BugReportArea.UI,
            description = "form\u000Cfeed and \u0001control chars here",
            diagnostics = diagnostics()
        )
        val json = BugReportPayload.buildJson(draft, null)
        assertFalse(json.contains("\u000C"))
        assertFalse(json.contains("\u0001"))
        assertTrue(json.contains("form"))
    }

    @Test
    fun payload_nullScreenshotWhenAbsent() {
        val draft = BugReportDraft(BugReportArea.UI, "Something looks wrong here", null, diagnostics())
        assertTrue(BugReportPayload.buildJson(draft, null).contains("\"screenshotBase64\":null"))
    }

    @Test
    fun validate_rejectsShortLongAndHugeScreenshot() {
        assertNotNull(
            BugReportPayload.validate(
                BugReportDraft(BugReportArea.UI, "short", null, diagnostics())
            )
        )
        assertNotNull(
            BugReportPayload.validate(
                BugReportDraft(BugReportArea.UI, "x".repeat(2001), null, diagnostics())
            )
        )
        assertNotNull(
            BugReportPayload.validate(
                BugReportDraft(
                    BugReportArea.UI, "valid description here",
                    ByteArray(BugReportPayload.MAX_SCREENSHOT_BYTES + 1), diagnostics()
                )
            )
        )
        assertNull(
            BugReportPayload.validate(
                BugReportDraft(BugReportArea.UI, "valid description here", null, diagnostics())
            )
        )
    }
}
