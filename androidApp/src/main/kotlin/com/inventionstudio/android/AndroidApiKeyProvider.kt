package com.inventionstudio.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.inventionstudio.ai.ApiKeyProvider
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the BYOK Gemini API key encrypted with Android Keystore (`AES/GCM/NoPadding`)
 * inside private `SharedPreferences`.
 */
class AndroidApiKeyProvider(context: Context) : ApiKeyProvider {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var cachedKey: String? = null
    private var cacheLoaded: Boolean = false

    override fun getApiKey(): String? {
        if (cacheLoaded) return cachedKey
        cachedKey = loadDecryptedKey()
        cacheLoaded = true
        return cachedKey
    }

    override fun setApiKey(key: String) {
        val trimmed = key.trim().takeIf { it.isNotEmpty() }
        cachedKey = trimmed
        cacheLoaded = true
        if (trimmed == null) {
            prefs.edit().remove(KEY_CIPHERTEXT).remove(KEY_IV).apply()
            return
        }
        runCatching {
            val secretKey = getOrCreateSecretKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(trimmed.toByteArray(StandardCharsets.UTF_8))
            prefs.edit()
                .putString(KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .putString(KEY_CIPHERTEXT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
                .apply()
        }
    }

    override fun getSelectedModelId(): String? =
        prefs.getString(KEY_SELECTED_MODEL, null)?.trim()?.takeIf { it.isNotEmpty() }

    override fun setSelectedModelId(modelId: String) {
        val trimmed = modelId.trim().takeIf { it.isNotEmpty() }
        if (trimmed == null) {
            prefs.edit().remove(KEY_SELECTED_MODEL).apply()
        } else {
            prefs.edit().putString(KEY_SELECTED_MODEL, trimmed).apply()
        }
    }

    private fun loadDecryptedKey(): String? {
        val ivB64 = prefs.getString(KEY_IV, null) ?: return null
        val cipherB64 = prefs.getString(KEY_CIPHERTEXT, null) ?: return null
        return runCatching {
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val ciphertext = Base64.decode(cipherB64, Base64.NO_WRAP)
            val secretKey = getOrCreateSecretKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plain = cipher.doFinal(ciphertext)
            String(plain, StandardCharsets.UTF_8).trim().takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "invention_studio_gemini_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFS_NAME = "invention_studio_secure_prefs"
        private const val KEY_IV = "gemini_api_key_iv"
        private const val KEY_CIPHERTEXT = "gemini_api_key_cipher"
        private const val KEY_SELECTED_MODEL = "gemini_selected_model_id"
    }
}
