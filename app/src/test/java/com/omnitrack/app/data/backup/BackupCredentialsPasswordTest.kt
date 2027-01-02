package com.omnitrack.app.data.backup

import android.app.Application
import com.omnitrack.app.data.sync.TrackerTokenManager
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BackupCredentialsPasswordTest {

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    private fun buildEncryptedTokensDumpBytes(password: String, payload: Map<String, String>): ByteArray {
        val rawMapJson = json.encodeToString(payload)
        val encrypted = TrackerTokenManager.encryptWithPassword(rawMapJson, password.toCharArray())
        val dump = OmniTrackerTokensDump(
            formatVersion = 2,
            encryptedPayload = encrypted
        )
        return json.encodeToString(dump).toByteArray(StandardCharsets.UTF_8)
    }

    @Test
    fun prevalidateRestoredCredentials_succeedsWithCorrectPassword() {
        val secrets = mapOf(
            "token_anilist" to "secret-anilist-token",
            "api_key_tmdb" to "tmdb-demo-key"
        )
        val bytes = buildEncryptedTokensDumpBytes("Correct-Horse-Battery-42", secrets)
        val result = OmniBackupManager.prevalidateRestoredCredentialsImpl(
            options = BackupModuleOptions(includeCredentials = true),
            tokensBytes = bytes,
            credentialsPassword = "Correct-Horse-Battery-42"
        )
        assertEquals(secrets, result)
    }

    @Test
    fun prevalidateRestoredCredentials_rejectsWrongPasswordAndBlankPassword() {
        val bytes = buildEncryptedTokensDumpBytes("MyStrongPassword!", mapOf("token_mal" to "abc"))

        try {
            OmniBackupManager.prevalidateRestoredCredentialsImpl(
                options = BackupModuleOptions(includeCredentials = true),
                tokensBytes = bytes,
                credentialsPassword = "WrongPassword!"
            )
            fail("Expected wrong password to throw")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("Incorrect backup password", ignoreCase = true))
        }

        try {
            OmniBackupManager.prevalidateRestoredCredentialsImpl(
                options = BackupModuleOptions(includeCredentials = true),
                tokensBytes = bytes,
                credentialsPassword = "   "
            )
            fail("Expected blank password to throw")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("password", ignoreCase = true))
        }
    }

    @Test
    fun decryptWithPassword_rejectsTamperedCiphertext() {
        val blob = TrackerTokenManager.encryptWithPassword("{\"k\":\"v\"}", "pass1234".toCharArray())
        val tampered = blob.dropLast(4) + "AAAA"
        assertNull(TrackerTokenManager.decryptWithPassword(tampered, "pass1234".toCharArray()))
    }
}
