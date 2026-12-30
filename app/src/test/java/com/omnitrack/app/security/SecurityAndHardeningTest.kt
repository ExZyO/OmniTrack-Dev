package com.omnitrack.app.security

import com.omnitrack.app.crash.CrashRedactor
import com.omnitrack.app.data.backup.OmniBackupManager
import com.omnitrack.app.data.chimanew.ChimanewBridgeReceiver
import com.omnitrack.app.data.sync.OAuthCallbackPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

        // Spoofed/unknown schemes or substring paths must be rejected
        assertNull(OAuthCallbackPolicy.resolveService("https", "evil.example", "anilist"))
        assertNull(OAuthCallbackPolicy.resolveService("omnitrack", "evil-host", "anilist"))
        assertNull(OAuthCallbackPolicy.resolveService("omnitrack", "auth", "mal-evil"))
        assertNull(OAuthCallbackPolicy.resolveService("omnitrack", "auth", "mdblist-done"))
        assertNull(OAuthCallbackPolicy.resolveService("app.mihon", "mal-auth", null))
    }

    @Test
    fun oauthCallbackPolicy_stateCheckFailsClosedForAllAuthCodeServices() {
        assertTrue(OAuthCallbackPolicy.isValidOAuthState("abc123XYZ", "abc123XYZ"))
        assertFalse("Missing expected state must fail closed", OAuthCallbackPolicy.isValidOAuthState(null, "abc"))
        assertFalse("Blank expected state must fail closed", OAuthCallbackPolicy.isValidOAuthState("  ", "abc"))
        assertFalse("Missing received state must fail closed", OAuthCallbackPolicy.isValidOAuthState("abc", null))
        assertFalse("Mismatched state must fail closed", OAuthCallbackPolicy.isValidOAuthState("abc123", "abc124"))
        assertFalse("Different-length state must fail closed", OAuthCallbackPolicy.isValidOAuthState("abc", "abcd"))
        assertTrue("SIMKL must be included in auth-code state checks", "simkl" in OAuthCallbackPolicy.AUTH_CODE_SERVICES)
    }

    @Test
    fun backupSensitiveKeyCheck_protectsWebhooksTelegramCookiesAndTokens() {
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("release_alert_discord_webhook"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("release_alert_telegram_bot"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("release_alert_telegram_chat_id"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("token_anilist"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("fanfic_cookie_ao3"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("custom_api_key"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("mal_refresh_token"))
        assertTrue(OmniBackupManager.isSensitiveCredentialKey("tmdb_session_id"))

        // Normal user presentation preferences must stay in standard settings backup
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
