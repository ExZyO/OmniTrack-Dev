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
}
