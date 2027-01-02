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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class ModalTtsServerConfig(
    val ttsUrl: String = "",
    val voicesUrl: String = "",
    val apiKey: String = "",
    val cachedVoices: List<String> = emptyList(),
    val voiceAliases: Map<String, String> = emptyMap(),
    val voicesUpdatedAtMs: Long = 0L
) {
    fun displayNameFor(serverVoiceName: String): String =
        voiceAliases[serverVoiceName]?.trim()?.takeIf { it.isNotBlank() } ?: serverVoiceName
}

/**
 * Local-only storage for Modal Fish TTS server URLs, cached voice names, and the encrypted API key.
 *
 * Kept intentionally outside DataStore and ReaderThemeSettings so private endpoint URLs (which can
 * wake the GPU if leaked) and the Bearer API key are never exported in reader backups.
 * Uses Android Keystore AES-256-GCM (built into API 23+, zero extra Gradle dependencies).
 */
class ModalTtsConfigStore(context: Context) {

    private val appContext = context.applicationContext
    private val configPrefs by lazy {
        appContext.getSharedPreferences(CONFIG_PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val secretPrefs by lazy {
        appContext.getSharedPreferences(SECRET_PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): ModalTtsServerConfig {
        cachedConfig?.let { return it }
        val ttsUrl = configPrefs.getString(KEY_TTS_URL, "").orEmpty()
        val voicesUrl = configPrefs.getString(KEY_VOICES_URL, "").orEmpty()
        val voicesRaw = configPrefs.getString(KEY_CACHED_VOICES, "[]").orEmpty()
        val cachedVoices = runCatching {
            json.decodeFromString<List<String>>(voicesRaw)
        }.getOrDefault(emptyList())
        val aliasesRaw = configPrefs.getString(KEY_VOICE_ALIASES, "{}").orEmpty()
        val voiceAliases = runCatching {
            json.decodeFromString<Map<String, String>>(aliasesRaw)
        }.getOrDefault(emptyMap())
        val updatedAt = configPrefs.getLong(KEY_VOICES_UPDATED_MS, 0L)
        val apiKey = readApiKey()
        return ModalTtsServerConfig(
            ttsUrl = ttsUrl,
            voicesUrl = voicesUrl,
            apiKey = apiKey,
            cachedVoices = cachedVoices,
            voiceAliases = voiceAliases,
            voicesUpdatedAtMs = updatedAt
        ).also { cachedConfig = it }
    }

    suspend fun loadAsync(): ModalTtsServerConfig {
        cachedConfig?.let { return it }
        return withContext(Dispatchers.IO) { load() }
    }

    fun saveUrls(ttsUrl: String, voicesUrl: String) {
        configPrefs.edit()
            .putString(KEY_TTS_URL, ModalTtsProtocol.normalizeBaseUrl(ttsUrl))
            .putString(KEY_VOICES_URL, ModalTtsProtocol.normalizeBaseUrl(voicesUrl))
            .apply()
        cachedConfig = null
    }

    fun saveCachedVoices(voices: List<String>) {
        val cleaned = voices.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        configPrefs.edit()
            .putString(KEY_CACHED_VOICES, json.encodeToString(cleaned))
            .putLong(KEY_VOICES_UPDATED_MS, System.currentTimeMillis())
            .apply()
        cachedConfig = null
    }

    fun saveVoiceAlias(serverVoiceName: String, customDisplayName: String): Map<String, String> {
        val key = serverVoiceName.trim()
        if (key.isEmpty()) return load().voiceAliases
        val current = load().voiceAliases.toMutableMap()
        val cleanAlias = customDisplayName.trim()
        if (cleanAlias.isEmpty() || cleanAlias == key) current.remove(key)
        else current[key] = cleanAlias
        configPrefs.edit().putString(KEY_VOICE_ALIASES, json.encodeToString(current)).apply()
        cachedConfig = null
        return current
    }

    fun hasApiKey(): Boolean = readApiKey().isNotBlank()

    fun readApiKey(): String {
        val blob = secretPrefs.getString(KEY_API_KEY_ENC, null) ?: return ""
        return decryptSecret(blob).orEmpty()
    }

    fun saveApiKey(rawKey: String): Result<Unit> {
        val cleaned = ModalTtsProtocol.sanitizeApiKey(rawKey)
        if (cleaned.isEmpty()) {
            clearApiKey()
            return Result.success(Unit)
        }
        val validationError = ModalTtsProtocol.validateApiKey(cleaned)
        if (validationError != null) {
            return Result.failure(IllegalArgumentException(validationError))
        }
        val encrypted = encryptSecret(cleaned)
            ?: return Result.failure(IllegalStateException("Could not encrypt API key using device keystore"))
        secretPrefs.edit().putString(KEY_API_KEY_ENC, encrypted).apply()
        cachedConfig = null
        return Result.success(Unit)
    }

    fun clearApiKey() {
        secretPrefs.edit().remove(KEY_API_KEY_ENC).apply()
        cachedConfig = null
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
        AppLogger.w("ModalTTS", "Keystore key init failed: ${err.javaClass.simpleName}")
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
        AppLogger.w("ModalTTS", "Secret encryption failed: ${err.javaClass.simpleName}")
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
        AppLogger.w("ModalTTS", "Secret decryption failed: ${err.javaClass.simpleName}")
    }.getOrNull()

    companion object {
        const val CONFIG_PREFS_NAME = "omnitrack_modal_tts_prefs"
        const val SECRET_PREFS_NAME = "omnitrack_modal_tts_secure_prefs"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "omnitrack_modal_tts_api_key_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"

        @Volatile
        private var cachedConfig: ModalTtsServerConfig? = null

        private const val KEY_TTS_URL = "tts_url"
        private const val KEY_VOICES_URL = "voices_url"
        private const val KEY_VOICE_ALIASES = "voice_aliases_json"
        private const val KEY_CACHED_VOICES = "cached_voices_json"
        private const val KEY_VOICES_UPDATED_MS = "voices_updated_ms"
        private const val KEY_API_KEY_ENC = "api_key_enc_v1"
    }
}
