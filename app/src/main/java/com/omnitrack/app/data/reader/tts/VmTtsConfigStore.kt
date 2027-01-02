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

data class VmTtsLocalConfig(
    val baseUrl: String = "",
    val bearerToken: String = "",
    val downloadMode: VmTtsDownloadMode = VmTtsDownloadMode.AUTO_WIFI,
    val chargingOnlyDownload: Boolean = false,
    val defaultPinCompletedAudio: Boolean = true,
    val autoPollWhileOpen: Boolean = true
) {
    val isConfigured: Boolean
        get() = baseUrl.isNotBlank() && bearerToken.isNotBlank() &&
            VmTtsPayloadBuilder.validateWorkerBaseUrl(baseUrl) == null
}

/**
 * Local-only encrypted storage for the Remote VM TTS worker base URL, per-device bearer token,
 * and phone download preferences.
 *
 * Uses its own Android Keystore AES-256-GCM key and dedicated SharedPreferences files excluded
 * from Android backups, device transfers, and `.omnibk` backups. Nothing is ever hardcoded.
 * Caches the decrypted snapshot in memory (invalidated on write/clear) so repeated reads never
 * trigger main-thread Keystore decryption stalls or StrictMode disk-read alerts.
 */
class VmTtsConfigStore(context: Context) {

    private val appContext = context.applicationContext
    private val configPrefs by lazy {
        appContext.getSharedPreferences(CONFIG_PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val secretPrefs by lazy {
        appContext.getSharedPreferences(SECRET_PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun load(): VmTtsLocalConfig {
        cachedConfig?.let { return it }
        return synchronized(cacheLock) {
            cachedConfig?.let { return@synchronized it }
            VmTtsLocalConfig(
                baseUrl = readSecret(KEY_ENC_BASE_URL),
                bearerToken = readSecret(KEY_ENC_BEARER_TOKEN),
                downloadMode = VmTtsDownloadMode.fromWire(configPrefs.getString(KEY_DOWNLOAD_MODE, null)),
                chargingOnlyDownload = configPrefs.getBoolean(KEY_CHARGING_ONLY, false),
                defaultPinCompletedAudio = configPrefs.getBoolean(KEY_DEFAULT_PIN, true),
                autoPollWhileOpen = configPrefs.getBoolean(KEY_AUTO_POLL, true)
            ).also { cachedConfig = it }
        }
    }

    suspend fun loadAsync(): VmTtsLocalConfig =
        cachedConfig ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { load() }

    fun saveConnection(baseUrl: String, bearerToken: String): Result<VmTtsLocalConfig> {
        val cleanUrl = VmTtsPayloadBuilder.normalizeBaseUrl(baseUrl)
        if (cleanUrl.isNotEmpty()) {
            VmTtsPayloadBuilder.validateWorkerBaseUrl(cleanUrl)?.let {
                return Result.failure(IllegalArgumentException(it))
            }
        }
        val cleanToken = bearerToken.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
        if (cleanToken.isNotEmpty() && (cleanToken.length < 16 || cleanToken.any { it.isWhitespace() })) {
            return Result.failure(IllegalArgumentException("Enter a valid VM device bearer token."))
        }
        synchronized(cacheLock) {
            writeSecret(KEY_ENC_BASE_URL, cleanUrl)
            writeSecret(KEY_ENC_BEARER_TOKEN, cleanToken)
            cachedConfig = null
        }
        return Result.success(load())
    }

    fun clearConnection() {
        synchronized(cacheLock) {
            secretPrefs.edit().remove(KEY_ENC_BASE_URL).remove(KEY_ENC_BEARER_TOKEN).apply()
            cachedConfig = null
        }
    }

    fun saveDownloadOptions(
        downloadMode: VmTtsDownloadMode,
        chargingOnlyDownload: Boolean,
        defaultPinCompletedAudio: Boolean,
        autoPollWhileOpen: Boolean
    ): VmTtsLocalConfig {
        synchronized(cacheLock) {
            configPrefs.edit()
                .putString(KEY_DOWNLOAD_MODE, downloadMode.wireValue)
                .putBoolean(KEY_CHARGING_ONLY, chargingOnlyDownload)
                .putBoolean(KEY_DEFAULT_PIN, defaultPinCompletedAudio)
                .putBoolean(KEY_AUTO_POLL, autoPollWhileOpen)
                .apply()
            cachedConfig = null
        }
        return load()
    }

    private fun writeSecret(key: String, plainValue: String) {
        if (plainValue.isEmpty()) {
            secretPrefs.edit().remove(key).apply()
            return
        }
        val encrypted = encryptValue(plainValue)
        if (encrypted != null) {
            secretPrefs.edit().putString(key, encrypted).apply()
        } else {
            AppLogger.w(TAG, "Keystore unavailable; refusing to persist VM secret in plaintext.")
        }
    }

    private fun readSecret(key: String): String {
        val blob = secretPrefs.getString(key, null) ?: return ""
        return decryptValue(blob).orEmpty()
    }

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            gen.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            gen.generateKey()
        }
    }.getOrNull()

    private fun encryptValue(plain: String): String? = runCatching {
        val key = getOrCreateKey() ?: return null
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ct.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ct, 0, combined, 1 + iv.size, ct.size)
        "v1:" + Base64.getEncoder().encodeToString(combined)
    }.getOrNull()

    private fun decryptValue(blob: String): String? = runCatching {
        if (!blob.startsWith("v1:")) return null
        val key = getOrCreateKey() ?: return null
        val raw = Base64.getDecoder().decode(blob.removePrefix("v1:"))
        if (raw.size < 16) return null
        val ivLen = raw[0].toInt() and 0xFF
        if (ivLen <= 0 || 1 + ivLen >= raw.size) return null
        val iv = raw.copyOfRange(1, 1 + ivLen)
        val ct = raw.copyOfRange(1 + ivLen, raw.size)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        String(cipher.doFinal(ct), Charsets.UTF_8)
    }.getOrNull()

    companion object {
        private const val TAG = "VmTtsConfigStore"
        private val cacheLock = Any()
        @Volatile
        private var cachedConfig: VmTtsLocalConfig? = null
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "omnitrack_vm_tts_secret_v1"
        private const val AES_GCM = "AES/GCM/NoPadding"

        const val CONFIG_PREFS_NAME = "omnitrack_vm_tts_prefs"
        const val SECRET_PREFS_NAME = "omnitrack_vm_tts_secure_prefs"

        private const val KEY_ENC_BASE_URL = "vm_tts_enc_base_url"
        private const val KEY_ENC_BEARER_TOKEN = "vm_tts_enc_bearer_token"
        private const val KEY_DOWNLOAD_MODE = "vm_tts_download_mode"
        private const val KEY_CHARGING_ONLY = "vm_tts_charging_only"
        private const val KEY_DEFAULT_PIN = "vm_tts_default_pin"
        private const val KEY_AUTO_POLL = "vm_tts_auto_poll"
    }
}
