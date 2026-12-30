package com.omnitrack.app.security

import com.omnitrack.app.crash.CrashRedactor
import com.omnitrack.app.data.backup.OmniBackupManager
import com.omnitrack.app.data.backup.OmniDatabaseJsonStreamReader
import com.omnitrack.app.data.backup.validateReplaceRestorePrecondition
import com.omnitrack.app.data.chimanew.ChimanewBridgeReceiver
import com.omnitrack.app.data.sync.OAuthCallbackPolicy
import java.io.StringReader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SecurityAndHardeningTest {

    @Test
    fun oauthCallbackPolicy_strictRoutingRejectsSubstringSpoofs() {
        assertEquals("mal", OAuthCallbackPolicy.resolveService("omnitrack", "auth", "mal"))
        assertEquals("mal", OAuthCallbackPolicy.resolveService("omnitrack", "auth", "myanimelist"))
        assertEquals("bangumi", OAuthCallbackPolicy.resolveService("omnitrack", "auth", "bgm"))
        assertEquals("comick", OAuthCallbackPolicy.resolveService("app.mihon", "comick-auth", null))
        assertEquals("simkl", OAuthCallbackPolicy.resolveService("omnitrack", "simkl-auth", null))
        assertEquals("anilist", OAuthCallbackPolicy.resolveService("omnitrack", "anilist-auth", null))

        assertNull(OAuthCallbackPolicy.resolveService("https", "evil.example", "anilist"))
        assertNull(OAuthCallbackPolicy.resolveService("omnitrack", "evil-host", "anilist"))
        assertNull(OAuthCallbackPolicy.resolveService("omnitrack", "auth", "mal-evil"))
        assertNull(OAuthCallbackPolicy.resolveService("omnitrack", "auth", "mdblist-done"))
        assertNull(OAuthCallbackPolicy.resolveService("app.mihon", "mal-auth", null))
    }

    @Test
    fun oauthCallbackPolicy_serviceBoundStateRejectsTokenOnlyMissingAndCrossServiceReplay() {
        val anilistBound = OAuthCallbackPolicy.bindState("anilist", "nonce123")
        val malBound = OAuthCallbackPolicy.bindState("myanimelist", "nonce123")

        assertTrue(OAuthCallbackPolicy.isValidBoundOAuthState(anilistBound, "anilist", anilistBound))
        assertTrue(OAuthCallbackPolicy.isValidBoundOAuthState(malBound, "mal", malBound))
        assertFalse("Cross-service replay must be rejected", OAuthCallbackPolicy.isValidBoundOAuthState(malBound, "anilist", malBound))
        assertFalse("Missing state on implicit callback must fail closed", OAuthCallbackPolicy.isValidBoundOAuthState(anilistBound, "anilist", null))
        assertFalse("Blank expected state must fail closed", OAuthCallbackPolicy.isValidBoundOAuthState("", "anilist", anilistBound))
        assertFalse("Unbound legacy nonce must fail closed", OAuthCallbackPolicy.isValidBoundOAuthState("nonce123", "anilist", "nonce123"))
        assertTrue("AniList must require state", "anilist" in OAuthCallbackPolicy.STATE_REQUIRED_SERVICES)
        assertTrue("SIMKL must require state", "simkl" in OAuthCallbackPolicy.STATE_REQUIRED_SERVICES)
    }

    @Test
    fun replaceRestorePrecondition_blocksMissingTruncatedEmptyAndCountMismatch() {
        // Missing DB file
        assertNotNull(validateReplaceRestorePrecondition(false, 0L, "abc", "abc", 10, 2, 10, 2))
        // Empty / tiny DB dump
        assertNotNull(validateReplaceRestorePrecondition(true, 4L, "abc", "abc", 0, 0, 0, 0))
        // Missing checksum
        assertNotNull(validateReplaceRestorePrecondition(true, 1024L, "", "abc", 10, 2, 10, 2))
        // Mismatched checksum
        assertNotNull(validateReplaceRestorePrecondition(true, 1024L, "abc", "def", 10, 2, 10, 2))
        // Checksum-valid empty dump when manifest promises items
        assertNotNull(validateReplaceRestorePrecondition(true, 1024L, "abc", "abc", 10, 2, 0, 2))
        // Checksum-valid truncated/incomplete dump (only 8 of 10 media items)
        assertNotNull(validateReplaceRestorePrecondition(true, 1024L, "abc", "abc", 10, 2, 8, 2))
        // Incomplete categories
        assertNotNull(validateReplaceRestorePrecondition(true, 1024L, "abc", "abc", 10, 2, 10, 1))
        // Valid dump passes cleanly
        assertNull(validateReplaceRestorePrecondition(true, 1024L, "abc", "abc", 10, 2, 10, 2))
    }

    @Test
    fun backupStreamReader_throwsOnTruncatedOrMalformedJsonInsteadOfSilentStop() = runBlocking {
        try {
            OmniDatabaseJsonStreamReader.streamObjectOfArrays(
                StringReader("""{"mediaItems":[{"id":1}""")
            ) { _, _ -> }
            fail("Expected truncated backup JSON to throw")
        } catch (_: IllegalStateException) {
            // Expected
        }
        try {
            OmniDatabaseJsonStreamReader.streamObjectOfArrays(
                StringReader("""{"mediaItems":[{"id":1}]}""")
            ) { _, _ -> }
        } catch (e: Exception) {
            fail("Valid backup JSON should parse cleanly, got: ${e.message}")
        }
    }

    @Test
    fun backupSensitiveKeyCheck_protectsWebhooksTelegramCookiesSecretsAndTokens() {
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("release_alert_discord_webhook"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("release_alert_telegram_bot"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("release_alert_telegram_chat_id"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("token_anilist"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("fanfic_cookie_ao3"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("custom_api_key"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("mal_refresh_token"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("tmdb_session_id"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("future_oauth_secret"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("user_credential_blob"))

        assertFalse(OmniBackupManager.isSensitiveCredentialKey("release_alert_enabled"))
        assertFalse(OmniBackupManager.isSensitiveCredentialKey("theme_accent_color"))
        assertFalse(OmniBackupManager.isSensitiveCredentialKey("reader_theme_settings_json"))
    }

    @Test
    fun crashRedactor_scrubsTelegramTokensCookiesJsonSecretsAndWebhooks() {
        val sample = buildString {
            appendLine("POST https://api.telegram.org/bot123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw/sendMessage")
            appendLine("Hook: https://discord.com/api/webhooks/987654/secretTokenHere")
            appendLine("Set-Cookie: session=supersecret; HttpOnly")
            appendLine("""{"discordWebhookUrl":"https://discord.com/api/webhooks/1/2","telegramBotToken":"123:abc","access_token":"xyz"}""")
            appendLine("https://example.com/cb?code=mycode&state=mystate&api_key=k123")
        }
        val redacted = CrashRedactor.redact(sample)
        assertFalse(redacted.contains("AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw"))
        assertFalse(redacted.contains("secretTokenHere"))
        assertFalse(redacted.contains("supersecret"))
        assertFalse(redacted.contains("123:abc"))
        assertFalse(redacted.contains("\"xyz\""))
        assertFalse(redacted.contains("mycode"))
        assertFalse(redacted.contains("mystate"))
        assertFalse(redacted.contains("k123"))
        assertTrue(redacted.contains("[REDACTED]"))
    }

    @Test
    fun chimanewReceiver_allowlistContainsKnownChimanewPackages() {
        assertTrue("app.chimanew" in ChimanewBridgeReceiver.ALLOWED_SENDER_PACKAGES)
        assertTrue("app.chimanew.dev" in ChimanewBridgeReceiver.ALLOWED_SENDER_PACKAGES)
        assertFalse("com.evil.spoof" in ChimanewBridgeReceiver.ALLOWED_SENDER_PACKAGES)
    }
}
