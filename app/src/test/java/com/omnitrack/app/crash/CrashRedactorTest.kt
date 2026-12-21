package com.omnitrack.app.crash

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashRedactorTest {

    @Test
    fun redact_stripsTokensEmailsPathsAndUrisWhileKeepingStackTrace() {
        val raw = """
            java.lang.IllegalStateException: Failed for user alice@example.com
            Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NSJ9.signature123
            api_key=secret_live_key_9988776655
            file=/storage/emulated/0/Sync/Books/MyPrivateBook.epub
            uri=content://com.android.externalstorage.documents/document/primary%3ASync%2FBooks%2FTest.epub
                at com.omnitrack.app.ui.screens.reader.OmniReaderScreen.invoke(OmniReaderScreen.kt:42)
        """.trimIndent()

        val cleaned = CrashRedactor.redact(raw)

        assertFalse(cleaned.contains("alice@example.com"))
        assertFalse(cleaned.contains("eyJhbGciOiJIUzI1Ni"))
        assertFalse(cleaned.contains("secret_live_key_9988776655"))
        assertFalse(cleaned.contains("MyPrivateBook.epub"))
        assertFalse(cleaned.contains("com.android.externalstorage.documents"))
        assertTrue(cleaned.contains("OmniReaderScreen.kt:42"))
        assertTrue(cleaned.contains("IllegalStateException"))
    }

    @Test
    fun redactWebhookUrls_masksDiscordWebhookIdAndToken() {
        val url = "https://discord.com/api/webhooks/123456789012345678/abcDEF_123-secretToken?wait=true"
        val cleaned = CrashRedactor.redactWebhookUrls(url)
        assertFalse(cleaned.contains("123456789012345678"))
        assertFalse(cleaned.contains("abcDEF_123-secretToken"))
        assertTrue(cleaned.contains("https://discord.com/api/webhooks/[REDACTED]"))

        val ptb = CrashRedactor.redact("POST https://ptb.discordapp.com/api/v10/webhooks/999/xyz")
        assertFalse(ptb.contains("999/xyz"))
        assertTrue(ptb.contains("https://discord.com/api/webhooks/[REDACTED]"))
    }
}
