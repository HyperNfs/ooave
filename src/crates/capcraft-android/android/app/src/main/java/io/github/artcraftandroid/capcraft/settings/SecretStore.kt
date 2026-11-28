package io.github.artcraftandroid.capcraft.settings

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/** Stores API keys in SharedPreferences encrypted with an Android Keystore AES-GCM key. */
class SecretStore(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        AiProviderSettings.PREFS + "-secrets", Context.MODE_PRIVATE,
    )

    fun save(id: String, secret: String) {
        if (secret.isBlank()) {
            prefs.edit().remove(id).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val bytes = cipher.doFinal(secret.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(id + "_iv", Base64.encodeToString(iv, Base64.DEFAULT))
            .putString(id + "_value", Base64.encodeToString(bytes, Base64.DEFAULT))
            .apply()
    }

    fun load(id: String): String {
        val iv = prefs.getString(id + "_iv", null) ?: return ""
        val value = prefs.getString(id + "_value", null) ?: return ""
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, Base64.decode(iv, Base64.DEFAULT)))
        return String(cipher.doFinal(Base64.decode(value, Base64.DEFAULT)), Charsets.UTF_8)
    }

    fun delete(id: String) = prefs.edit().remove(id + "_iv").remove(id + "_value").apply()

    private fun key() = keyStore().getKey(KEY_ALIAS, null) as? javax.crypto.SecretKey ?: generateKey()

    private fun generateKey(): javax.crypto.SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyGenParameterSpec.PURPOSE_ENCRYPT or KeyGenParameterSpec.PURPOSE_DECRYPT,
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build())
        return generator.generateKey()
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "ooave-ai-provider-key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}
