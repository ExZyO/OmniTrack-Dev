package com.omnitrack.app.data.reader.tts

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.omnitrack.app.util.AppLogger
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class FishApiVoiceRecord(
    val id: String,
    val title: String,
    val state: String = "trained",
    val visibility: String = "private",
    val languages: List<String> = emptyList(),
    val isManual: Boolean = false,
    val description: String = "",
    val tags: List<String> = emptyList()
)

data class FishApiServerConfig(
    val apiKey: String = "",
    val cachedWorkspaceVoices: List<FishApiVoiceRecord> = emptyList(),
    val manualVoices: List<FishApiVoiceRecord> = emptyList(),
    val voicesUpdatedAtMs: Long = 0L
)

/**
 * Local-only storage for Fish Audio hosted API credentials, cached workspace voices,
 * and manually saved public/library voice IDs.
 *
 * Kept separate from DataStore, ReaderThemeSettings, and ModalTtsConfigStore so the
 * Fish API key is encrypted with its own Android Keystore AES-256-GCM key and excluded
 * from Android backups and reader exports.
 */
class FishApiConfigStore(context: Context) {

    private val appContext = context.applicationContext
    private val configPrefs by lazy {
        appContext.getSharedPreferences(CONFIG_PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val secretPrefs by lazy {
        appContext.getSharedPreferences(SECRET_PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): FishApiServerConfig {
        val workspaceRaw = configPrefs.getString(KEY_WORKSPACE_VOICES, "[]").orEmpty()
        val manualRaw = configPrefs.getString(KEY_MANUAL_VOICES, "[]").orEmpty()
        val workspace = runCatching {
            json.decodeFromString<List<FishApiVoiceRecord>>(workspaceRaw)
        }.getOrDefault(emptyList())
        val manual = runCatching {
            json.decodeFromString<List<FishApiVoiceRecord>>(manualRaw)
        }.getOrDefault(emptyList())
        val updatedAt = configPrefs.getLong(KEY_VOICES_UPDATED_MS, 0L)
        return FishApiServerConfig(
            apiKey = readApiKey(),
            cachedWorkspaceVoices = workspace,
            manualVoices = manual,
            voicesUpdatedAtMs = updatedAt
        )
    }

    fun saveWorkspaceVoices(voices: List<FishApiVoiceRecord>) {
        val cleaned = voices
            .filter { it.id.isNotBlank() }
            .distinctBy { it.id }
            .sortedWith(
                compareBy<FishApiVoiceRecord> { it.state != "trained" }
                    .thenBy { it.title.lowercase() }
            )
        configPrefs.edit()
            .putString(KEY_WORKSPACE_VOICES, json.encodeToString(cleaned))
            .putLong(KEY_VOICES_UPDATED_MS, System.currentTimeMillis())
            .apply()
    }

    fun saveManualVoices(voices: List<FishApiVoiceRecord>) {
        val cleaned = voices
            .filter { it.id.isNotBlank() }
            .map { it.copy(id = it.id.trim(), title = it.title.trim().ifBlank { it.id.trim() }, isManual = true) }
            .distinctBy { it.id }
        configPrefs.edit()
            .putString(KEY_MANUAL_VOICES, json.encodeToString(cleaned))
            .apply()
    }

    fun addManualVoice(referenceId: String, label: String): Result<List<FishApiVoiceRecord>> {
        val cleanId = referenceId.trim()
        FishApiProtocol.validateReferenceId(cleanId)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        val cleanLabel = label.trim().ifBlank { cleanId }.take(80)
        val existing = load().manualVoices.filterNot { it.id == cleanId }
        val updated = listOf(
            FishApiVoiceRecord(
                id = cleanId,
                title = cleanLabel,
                state = "manual",
                visibility = "manual",
                isManual = true
            )
        ) + existing
        saveManualVoices(updated)
        return Result.success(updated)
    }

    /**
     * Edit a manually saved voice in place (same list position). Cached audio
     * is keyed by voice ID, so a changed ID naturally misses old cache entries
     * instead of replaying the previous voice; old entries stay deletable in
     * the cache manager.
     */
    fun updateManualVoice(
        oldReferenceId: String,
        newReferenceId: String,
        label: String
    ): Result<List<FishApiVoiceRecord>> {
        val cleanId = newReferenceId.trim()
        FishApiProtocol.validateReferenceId(cleanId)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        val current = load().manualVoices
        val index = current.indexOfFirst { it.id == oldReferenceId }
        if (index < 0) {
            return Result.failure(IllegalStateException("Saved voice no longer exists."))
        }
        val cleanLabel = label.trim().ifBlank { cleanId }.take(80)
        val updated = current.mapIndexedNotNull { i, voice ->
            when {
                i == index -> voice.copy(id = cleanId, title = cleanLabel, isManual = true)
                voice.id == cleanId -> null // drop duplicate of the new ID
                else -> voice
            }
        }
        saveManualVoices(updated)
        return Result.success(updated)
    }

    fun removeManualVoice(referenceId: String): List<FishApiVoiceRecord> {
        val updated = load().manualVoices.filterNot { it.id == referenceId }
        saveManualVoices(updated)
        return updated
    }

    fun hasApiKey(): Boolean = readApiKey().isNotBlank()

    fun readApiKey(): String {
        val blob = secretPrefs.getString(KEY_API_KEY_ENC, null) ?: return ""
        return decryptSecret(blob).orEmpty()
    }

    fun saveApiKey(rawKey: String): Result<Unit> {
        val cleaned = FishApiProtocol.sanitizeApiKey(rawKey)
        if (cleaned.isEmpty()) {
            clearApiKey()
            return Result.success(Unit)
        }
        val validationError = FishApiProtocol.validateApiKey(cleaned)
        if (validationError != null) {
            return Result.failure(IllegalArgumentException(validationError))
        }
        val encrypted = encryptSecret(cleaned)
            ?: return Result.failure(IllegalStateException("Could not encrypt Fish API key using device keystore"))
        secretPrefs.edit().putString(KEY_API_KEY_ENC, encrypted).apply()
        return Result.success(Unit)
    }

    fun clearApiKey() {
        secretPrefs.edit().remove(KEY_API_KEY_ENC).apply()
    }

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return@runCatching existing

        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        gen.generateKey()
    }.onFailure { err ->
        AppLogger.w("FishApiTTS", "Keystore key init failed: ${err.javaClass.simpleName}")
    }.getOrNull()

    private fun encryptSecret(plaintext: String): String? = runCatching {
        val key = getOrCreateKey() ?: return@runCatching null
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + cipherBytes.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
        Base64.getEncoder().encodeToString(combined)
    }.onFailure { err ->
        AppLogger.w("FishApiTTS", "Secret encryption failed: ${err.javaClass.simpleName}")
    }.getOrNull()

    private fun decryptSecret(encoded: String): String? = runCatching {
        val key = getOrCreateKey() ?: return@runCatching null
        val combined = Base64.getDecoder().decode(encoded)
        if (combined.size < 14) return@runCatching null
        val ivLen = combined[0].toInt() and 0xFF
        if (ivLen < 12 || combined.size <= 1 + ivLen) return@runCatching null
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val cipherBytes = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }.onFailure { err ->
        AppLogger.w("FishApiTTS", "Secret decryption failed: ${err.javaClass.simpleName}")
    }.getOrNull()

    companion object {
        const val CONFIG_PREFS_NAME = "omnitrack_fish_api_prefs"
        const val SECRET_PREFS_NAME = "omnitrack_fish_api_secure_prefs"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "omnitrack_fish_api_key_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"

        private const val KEY_WORKSPACE_VOICES = "workspace_voices_json"
        private const val KEY_MANUAL_VOICES = "manual_voices_json"
        private const val KEY_VOICES_UPDATED_MS = "voices_updated_ms"
        private const val KEY_API_KEY_ENC = "fish_api_key_enc_v1"
    }
}
